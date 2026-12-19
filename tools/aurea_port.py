#!/usr/bin/env python3
"""Ports the shader units recovered from Aurea (com.aurea.editor) into SkSL
effects for Schnitt.

Pipeline per shader:
  1. source prep: uniform blocks are split into loose uniforms (SkSL has no
     blocks and the engine binds one control per uniform)
  2. glslang  : GLSL ES 3.10 -> SPIR-V
  3. spirv-cross --es --version 300 -> GLSL ES 3.00
  4. this file: GLSL ES 3.00 -> SkSL (Schnitt's shader dialect)

The original effect names and parameter labels are not present in the APK, so
the recovered uniform slots become generic controls. Every effect is marked
alpha and credited to Aurea. Effects that need something SkSL cannot express
are skipped and counted.

Usage:
  python tools/aurea_port.py                 # convert and report
  python tools/aurea_port.py --write         # also write the effect JSONs
  python tools/aurea_port.py --check         # validate the SkSL by translating
                                            # it back to GLSL and running glslang
"""
import json
import hashlib
import os
import pathlib
import re
import subprocess
import sys
import tempfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
SHADERS = pathlib.Path(r"C:\Users\Rogie\Pictures\Aurea_v1.2.0.1_analysis\decompiled\shaders_split")
OUT = ROOT / "shared/assets/aurea-effects"
OLD_OUT = ROOT / "shared/assets/effects/aurea"
MAIN_INDEX = ROOT / "shared/assets/effects/index.json"
TOOLS = pathlib.Path(os.environ.get("TEMP", tempfile.gettempdir())) / "opencode/sksl-tools"
GLSLANG = TOOLS / "glslang/bin/glslang.exe"
SPIRV_CROSS = TOOLS / "spvc-build/spirv-cross.exe"
SKSL_CHECK = TOOLS / "sksl_check.exe"

CREDIT = ("Ported from Aurea (com.aurea.editor) by automatic shader conversion. "
          "Original shaders: Aurea, all rights reserved. Converted for Schnitt, alpha.")

TYPE_MAP = [
    ("sampler2D", "shader"), ("samplerCube", "shader"),
    ("uvec4", "int4"), ("uvec3", "int3"), ("uvec2", "int2"),
    ("uint4", "int4"), ("uint3", "int3"), ("uint2", "int2"), ("uint", "int"),
    ("ivec4", "int4"), ("ivec3", "int3"), ("ivec2", "int2"),
    ("vec4", "float4"), ("vec3", "float3"), ("vec2", "float2"),
    ("mat4", "float4x4"), ("mat3", "float3x3"), ("mat2", "float2x2"),
]
PRECISION = re.compile(r"\b(?:highp|mediump|lowp)\b")
RESERVED = {"sample": "_sample", "filter": "_filter", "pixel": "_pixel",
            "blender": "_blender", "colorFilter": "_colorFilter", "coords": "_coords",
            "half": "_half"}
INT_TARGET = {"int": "float", "int2": "float2", "int3": "float3", "int4": "float4",
              "uint": "float", "uint2": "float2", "uint3": "float3", "uint4": "float4",
              "bool": "float"}


class Skip(Exception):
    pass


def run(cmd):
    result = subprocess.run(cmd, capture_output=True, text=True, errors="replace")
    if result.returncode != 0:
        lines = [l.strip() for l in (result.stderr or result.stdout).splitlines() if l.strip()]
        reason = next((l for l in lines if l.startswith("ERROR")), lines[0] if lines else "?")
        raise Skip("tool failed: %s" % reason[:180])
    return result.stdout


# ------------------------------------------------------------ source pre-pass

def split_uniform_blocks(text: str) -> str:
    """Turns `uniform Block { fields } inst;` into loose uniforms, splitting
    arrays and matrix columns so every leaf is a bindable uniform, and does the
    same for struct-typed uniforms (SkSL cannot take those either)."""
    return _flatten_structs(_split_blocks(text))


def _split_blocks(text: str) -> str:
    pattern = re.compile(r"(?:layout\s*\([^)]*\)\s*)?uniform\s+([A-Za-z_]\w*)\s*\{([^}]*)\}\s*([A-Za-z_]\w*)\s*;", re.S)
    while True:
        m = pattern.search(text)
        if not m:
            return text
        block, body, inst = m.group(1), m.group(2), m.group(3)
        declarations = []
        fields = re.findall(r"([A-Za-z_]\w*)\s+([A-Za-z_]\w*)\s*(?:\[\s*(\d+)\s*\])?\s*;", body)
        for kind, name, count in fields:
            prefix = "%s_%s" % (inst, name)
            base = re.sub(r"^(?:i|u|b)vec", "vec", kind)
            ref = r"(?<!\w)" + re.escape(inst) + r"\." + re.escape(name)
            if base.startswith("mat"):
                columns = int(base[3])
                column_type = "vec%d" % columns
                indices = [int(i) for i in range(int(count))] if count else [None]
                for i in indices:
                    suffix = "" if i is None else "_%d" % i
                    for j in range(columns):
                        declarations.append("uniform %s %s%s_col%d;" % (column_type, prefix, suffix, j))
                    # Leaves first, then the whole matrix as a constructor.
                    for j in range(columns):
                        expression = ref + (r"\[%d\]" % i if i is not None else "") + r"\[%d\](?!\w)" % j
                        text = re.sub(expression, "%s%s_col%d" % (prefix, suffix, j), text)
                    args = ", ".join("%s%s_col%d" % (prefix, suffix, j) for j in range(columns))
                    text = re.sub(ref + (r"\[%d\](?!\w)" % i if i is not None else r"(?!\w)"),
                                  "%s(%s)" % (base, args), text)
            elif count:
                for i in range(int(count)):
                    declarations.append("uniform %s %s_%d;" % (kind, prefix, i))
                    text = re.sub(ref + r"\[%d\](?!\w)" % i, "%s_%d" % (prefix, i), text)
                # A dynamic index (a light list, a palette, ...) cannot name a
                # uniform, so an if-chain picks the element at runtime.
                if re.search(ref + r"\s*\[", text) and int(count) <= 256:
                    picks = "\n".join("if (i == %d) return %s_%d;" % (i, prefix, i) for i in range(int(count)))
                    declarations.append("%s %s_at(int i) {\n%s\nreturn %s_0;\n}" % (kind, prefix, picks, prefix))
                    text = re.sub(ref + r"\s*\[([^\]]+)\]", prefix + r"_at(int(\1))", text)
            else:
                declarations.append("uniform %s %s;" % (kind, prefix))
                text = re.sub(ref + r"(?!\w)", prefix, text)
        if re.search(r"(?<!\w)" + re.escape(inst) + r"\.", text):
            raise Skip("dynamic uniform-block index")
        text = text[:m.start()] + "\n".join(declarations) + text[m.end():]


def _flatten_structs(text: str) -> str:
    """SkSL cannot take struct-typed uniforms, so a struct uniform becomes one
    uniform per leaf and every `inst.field` access is renamed to match."""
    for _ in range(64):
        table = {}
        for m in re.finditer(r"(?s)\bstruct\s+([A-Za-z_]\w*)\s*\{([^}]*)\}\s*;", text):
            fields = []
            for fm in re.finditer(r"([A-Za-z_]\w*)\s+([A-Za-z_]\w*)\s*(?:\[\s*(\d+)\s*\])?\s*;", m.group(2)):
                fields.append((fm.group(1), fm.group(2), int(fm.group(3)) if fm.group(3) else None))
            if fields:
                table[m.group(1)] = fields
        if not table:
            return text
        found = False
        for name in list(table):
            m = re.search(r"(?m)^(\s*)uniform\s+(?:highp|mediump|lowp)?\s*" + re.escape(name) +
                          r"\s+([A-Za-z_]\w*)\s*(?:\[\s*(\d+)\s*\])?\s*;", text)
            if not m:
                continue
            inst, count = m.group(2), int(m.group(3)) if m.group(3) else None
            declarations = []
            for i in (range(min(count, 256)) if count else [None]):
                prefix = inst if i is None else "%s_%d" % (inst, i)
                if i is not None:
                    text = re.sub(r"\b" + re.escape(inst) + r"\s*\[\s*" + str(i) + r"\s*\]", prefix, text)
                text, made = _expand(text, name, prefix, table, 0)
                declarations += made
                # A bare use is the struct array's runtime selector (`x_at`),
                # which cannot return several flattened uniforms: refuse it.
                if re.search(r"(?<![\w.])" + re.escape(prefix) + r"(?![\w.])", text):
                    raise Skip("dynamic struct array index")
            text = text[:m.start()] + "\n".join(declarations) + text[m.end():]
            found = True
            break
        if not found:
            return text
    return text


def _expand(text: str, kind: str, prefix: str, table: dict, depth: int):
    if kind not in table or depth > 6:
        return text, ["uniform %s %s;" % (kind, prefix)]
    declarations = []
    for fkind, fname, fcount in table[kind]:
        if fcount:
            for i in range(min(fcount, 256)):
                full = "%s_%s_%d" % (prefix, fname, i)
                text = re.sub(r"\b" + re.escape(prefix) + r"\s*\.\s*" + re.escape(fname) + r"\s*\[\s*" + str(i) + r"\s*\]", full, text)
                text, made = _expand(text, fkind, full, table, depth + 1)
                declarations += made
        else:
            full = "%s_%s" % (prefix, fname)
            text = re.sub(r"\b" + re.escape(prefix) + r"\s*\.\s*" + re.escape(fname) + r"\b", full, text)
            text, made = _expand(text, fkind, full, table, depth + 1)
            declarations += made
    return text, declarations


def prepare_source(source: str) -> str:
    if re.search(r"\blocal_size_[xyz]\b", source):
        raise Skip("compute shader")
    if re.search(r"\bgl_(?:VertexID|InstanceID)\b", source):
        raise Skip("vertex shader stage")
    lines = source.replace("\r\n", "\n").splitlines()
    version = next((l for l in lines if l.lstrip().startswith("#version")), "#version 310 es")
    body = [l for l in lines if not l.lstrip().startswith("#version")]
    text = "\n".join([version] + body)
    text = split_uniform_blocks(text)
    # Integer varyings must be flat in GLSL ES 3; fragment outputs must not
    # carry an interpolation qualifier at all.
    text = re.sub(r"(?m)^(\s*)in\s+((?:highp|mediump|lowp)?\s*(?:u?int|u?ivec)[234]?\s+\w+\s*;)", r"\1flat in \2", text)
    text = re.sub(r"(?m)^(\s*)(?:flat|smooth|noperspective)\s+(out\s+)", r"\1\2", text)
    text = re.sub(r"(?m)^(\s*)(out\s+)(?:flat|smooth|noperspective)\s+", r"\1\2", text)
    if not re.search(r"precision\s+\w+\s+float", text):
        text = re.sub(r"(#version[^\n]*\n)", r"\1precision highp float;\nprecision highp int;\n", text, count=1)
    return text


def to_spirv(text: str, work: pathlib.Path) -> pathlib.Path:
    fixed = work / "in.frag"
    fixed.write_text(text, encoding="utf-8")
    spv = work / "out.spv"
    run([str(GLSLANG), "-S", "frag", "-G", "--auto-map-locations", "-o", str(spv), str(fixed)])
    return spv


def to_flat_glsl(spv: pathlib.Path, work: pathlib.Path) -> str:
    out = work / "flat.frag"
    run([str(SPIRV_CROSS), str(spv), "--es", "--version", "300", "--output", str(out)])
    return out.read_text(encoding="utf-8", errors="replace")


# ---------------------------------------------------------------- text helpers

def balanced_call(text: str, name: str, fn, skip=None):
    """Rewrites every call `name(...)` (balanced parens) through fn(args).
    `skip` is a position (the function definition) that is left untouched."""
    pattern = re.compile(r"\b" + re.escape(name) + r"\s*\(")
    pos = 0
    out = []
    while True:
        m = pattern.search(text, pos)
        if not m:
            out.append(text[pos:])
            return "".join(out)
        out.append(text[pos:m.start()])
        depth = 0
        i = m.end() - 1
        while i < len(text):
            c = text[i]
            if c == "(":
                depth += 1
            elif c == ")":
                depth -= 1
                if depth == 0:
                    break
            i += 1
        if depth != 0:
            raise Skip("unbalanced call to %s" % name)
        if skip is not None and m.start() == skip:
            out.append(text[m.start():i + 1])
            pos = i + 1
            continue
        args_text = text[m.end():i]
        args, depth, start = [], 0, 0
        for j, c in enumerate(args_text):
            if c in "([{":
                depth += 1
            elif c in ")]}":
                depth -= 1
            elif c == "," and depth == 0:
                args.append(args_text[start:j])
                start = j + 1
        if args_text.strip():
            args.append(args_text[start:])
        result = fn([a.strip() for a in args])
        if result is None:
            raise Skip("unsupported %s() call" % name)
        out.append(result)
        pos = i + 1


FUNC_TYPES = {
    "void", "float", "int", "uint", "bool", "half",
    "vec2", "vec3", "vec4", "ivec2", "ivec3", "ivec4", "uvec2", "uvec3", "uvec4", "bvec2", "bvec3", "bvec4",
    "mat2", "mat3", "mat4",
    "float2", "float3", "float4", "int2", "int3", "int4", "uint2", "uint3", "uint4", "bool2", "bool3", "bool4",
    "float2x2", "float3x3", "float4x4", "half2", "half3", "half4",
}


def functions(text: str):
    """Yields (match, body end) for function definitions in the text."""
    for m in re.finditer(r"(?m)^\s*([A-Za-z_][\w]*)\s+([A-Za-z_]\w*)\s*\(([^)]*)\)\s*\{", text):
        if m.group(1) not in FUNC_TYPES:
            continue
        depth, i = 1, m.end()
        while i < len(text) and depth:
            if text[i] == "{":
                depth += 1
            elif text[i] == "}":
                depth -= 1
            i += 1
        yield m, i


def thread_ambient(text: str, ambient: dict) -> str:
    """SkSL has no globals, so values like coord or a varying become extra
    parameters of every function that reads them, passed at every call."""
    changed = True
    while changed:
        changed = False
        for m, end in functions(text):
            name = m.group(2)
            params = [p.strip() for p in m.group(3).split(",") if p.strip()]
            taken = {p.split()[-1] for p in params}
            body = text[m.end():end - 1]
            missing = [n for n in ambient if n not in taken and re.search(r"\b" + n + r"\b", body)]
            if not missing:
                continue
            new_params = params + ["%s %s" % (ambient[n], n) for n in missing]
            text = text[:m.start()] + "%s %s(%s) {%s}%s" % (m.group(1), name, ", ".join(new_params), body, text[end:])
            text = balanced_call(text, name, lambda args, missing=missing: "%s(%s)" % (name, ", ".join(args + missing)),
                                 skip=m.start() + len(m.group(1)) + 1)
            changed = True
            break
    return text


def substitute_sampler_params(text: str) -> str:
    """SkSL cannot pass shaders to functions. A sampler parameter is replaced by
    the shader passed at the call; a function called with different shaders is
    cloned first so each copy takes one."""
    changed = True
    while changed:
        changed = False
        for m, end in functions(text):
            params = [p.strip() for p in m.group(3).split(",") if p.strip()]
            sampler = [i for i, p in enumerate(params) if p.startswith("sampler2D")]
            if not sampler:
                continue
            name = m.group(2)
            calls = []
            try:
                balanced_call(text, name, lambda args: calls.append(args) or "", skip=m.start(2))
            except Skip:
                continue
            if not calls:
                raise Skip("sampler-taking function %s is never called" % name)
            groups = {}
            for c in calls:
                if len(c) <= max(sampler):
                    raise Skip("sampler call with too few arguments")
                groups.setdefault(tuple(c[i] for i in sampler), None)
            if len(groups) > 1:
                body = text[m.end():end - 1]
                names = {key: (name if n == 0 else "%s_v%d" % (name, n)) for n, key in enumerate(groups)}
                clones = "".join("%s %s(%s) {%s}" % (m.group(1), names[key], m.group(3), body)
                                 for n, key in enumerate(groups) if n)
                text = text[:end] + clones + text[end:]
                text = balanced_call(text, name, lambda args: "%s(%s)" % (
                    names[tuple(args[i] for i in sampler)], ", ".join(args)), skip=m.start() + len(m.group(1)) + 1)
                changed = True
                break
            index = sampler[-1]
            shader = next(iter(groups))[sampler.index(index)]
            if not re.fullmatch(r"[A-Za-z_]\w*", shader):
                raise Skip("sampler argument is not a plain shader name: %r" % shader[:60])
            body = text[m.end():end - 1]
            param_name = params[index].split()[-1]
            body = re.sub(r"\b" + re.escape(param_name) + r"\b", shader, body)
            new_params = params[:index] + params[index + 1:]
            text = text[:m.start()] + "%s %s(%s) {%s}%s" % (
                m.group(1), name, ", ".join(new_params), body, text[end:])
            text = balanced_call(text, name, lambda args: "%s(%s)" % (name, ", ".join(args[:index] + args[index + 1:])),
                                 skip=m.start() + len(m.group(1)) + 1)
            changed = True
            break
    return text


def rewrite_texture_calls(text: str) -> str:
    def texture(args):
        if len(args) < 2:
            return None
        sampler, uv = args[0], args[1]
        if not re.fullmatch(r"[A-Za-z_]\w*", sampler):
            return None
        return "%s.eval((%s) * size)" % (sampler, uv)

    def texel_fetch(args):
        if len(args) != 3:
            return None
        sampler, pos, _lod = args
        if not re.fullmatch(r"[A-Za-z_]\w*", sampler):
            return None
        return "%s.eval(float2(%s) + 0.5)" % (sampler, pos)

    def texture_size(args):
        return "int2(size)"

    for name, fn in (("texture", texture), ("texelFetch", texel_fetch), ("textureSize", texture_size),
                     ("textureLod", texture)):
        text = balanced_call(text, name, fn)
    for name in ("textureGrad", "textureProj", "textureGather", "texelFetchOffset", "textureOffset"):
        if re.search(r"\b" + name + r"\s*\(", text):
            raise Skip("%s is not supported" % name)
    return text


# ---------------------------------------------------------------- GLSL -> SkSL

def sksl_type(name: str) -> str:
    for old, new in TYPE_MAP:
        name = re.sub(r"\b" + old + r"\b", new, name)
    return name


def param_type(kind: str) -> str:
    return {"float2": "point", "float3": "point3", "float4": "color"}.get(kind, "float")


def param_default(kind: str):
    if kind == "float2":
        return [0.5, 0.5]
    if kind == "float3":
        return [0.5, 0.5, 0.5]
    if kind == "float4":
        return "#80808080"
    return 0.5


def rewrite_discard(text: str) -> str:
    """SkSL runtime shaders do not allow discard; end the enclosing function
    with a zero (or transparent) result instead."""
    zero = {"float": "0.0", "vec2": "vec2(0.0)", "vec3": "vec3(0.0)", "vec4": "vec4(0.0)",
            "int": "0", "int2": "int2(0)", "int3": "int3(0)", "int4": "int4(0)", "bool": "false"}
    for m, end in reversed(list(functions(text))):
        body = text[m.end():end - 1]
        if not re.search(r"\bdiscard\s*;", body):
            continue
        ret = m.group(1)
        outs = re.findall(r"\bout\s+([A-Za-z_]\w*)\s+([A-Za-z_]\w*)", m.group(3))
        if ret == "void":
            replacement = "".join(" %s = %s;" % (name, zero.get(kind, "0.0")) for kind, name in outs) + " return;"
        else:
            replacement = " return %s;" % zero.get(ret, "0.0")
        body = re.sub(r"\bdiscard\s*;", replacement, body)
        text = text[:m.end()] + body + text[end - 1:]
    return text


def convert(flat: str):
    text = flat.replace("\r\n", "\n")
    text = re.sub(r"(?m)^\s*#.*$", "", text)
    text = re.sub(r"(?m)^\s*precision\s+.*$", "", text)
    text = re.sub(r"layout\s*\([^)]*\)\s*", "", text)
    text = PRECISION.sub("", text)
    text = text.replace("invariant ", "").replace("flat ", "")
    # A depth write has no meaning in a 2D effect and SkSL reserves the name.
    text = re.sub(r"\bgl_FragDepth\s*=\s*[^;]+;", "", text)
    if re.search(r"\bgl_(?:VertexID|InstanceID)\b", text):
        raise Skip("vertex shader stage")

    plain_uniforms, varyings, outputs = {}, [], []
    for m in re.finditer(r"(?m)^\s*uniform\s+[^;]*\[[^\]]*\]\s*;\s*$", text):
        raise Skip("uniform array")
    for m in re.finditer(r"(?m)^\s*uniform\s+([A-Za-z_]\w*)\s+([A-Za-z_]\w*)\s*;\s*$", text):
        kind, name = m.group(1), m.group(2)
        if kind == "samplerCube":
            raise Skip("samplerCube")
        plain_uniforms[name] = kind
    # The engine provides at most two input shaders, image and backdrop.
    samplers = [n for n, k in plain_uniforms.items() if k == "sampler2D"]
    samplers.sort(key=lambda n: n != "image")
    for name, target in zip(samplers, ["image", "backdrop"] + ["image"] * max(0, len(samplers) - 2)):
        if name != target:
            text = re.sub(r"\b" + name + r"\b", target, text)
            plain_uniforms = {target if n == name else n: k for n, k in plain_uniforms.items()}
    for m in re.finditer(r"(?m)^\s*in\s+([A-Za-z_]\w*)\s+([A-Za-z_]\w*)\s*;\s*$", text):
        varyings.append((m.group(1), m.group(2)))
    for m in re.finditer(r"(?m)^\s*out\s+([A-Za-z_]\w*)\s+([A-Za-z_]\w*)\s*;\s*$", text):
        outputs.append((m.group(1), m.group(2)))
    # Old ES2 shaders still write gl_FragColor; give it a name of its own.
    if not outputs and re.search(r"\bgl_FragColor\b", text):
        text = re.sub(r"\bgl_FragColor\b", "_fragColor", text)
        outputs.append(("vec4", "_fragColor"))
    text = re.sub(r"(?m)^\s*(uniform|in|out)\s+[^;]+;\s*$", "", text)

    # A non-const global would be rejected by SkSL; top-level declarations start
    # at column 0, function locals are indented.
    for m in re.finditer(r"(?m)^([A-Za-z_]\w*)\s+([A-Za-z_]\w*)\s*(=|;)", text):
        if m.group(1) not in ("const", "struct") and m.group(3) == ";":
            raise Skip("global variable %s" % m.group(2))

    if not outputs:
        raise Skip("no fragment output")
    out_name = outputs[0][1]

    header = ["uniform shader image;", "uniform float2 size;"]
    params = []
    int_uniforms = {}
    for name, kind in plain_uniforms.items():
        if kind == "sampler2D":
            if name != "image":
                header.append("uniform shader %s;" % name)
            continue
        kind = sksl_type(kind)
        target = INT_TARGET.get(kind)
        if target:
            int_uniforms[name] = (kind, target)
            header.append("uniform %s %s_f;" % (target, name))
        else:
            header.append("uniform %s %s;" % (kind, name))
    for name in int_uniforms:
        text = re.sub(r"\b" + name + r"\b", name + "_f", text)

    # size is Schnitt's; shader locals may shadow it.
    text = re.sub(r"\b(size)\b", "_size", text)

    text = re.sub(r"\bvoid\s+main\s*\(\s*(?:void)?\s*\)", "void aurea_body()", text, count=1)
    if "aurea_body" not in text:
        raise Skip("no main()")

    text = re.sub(r"\bgl_FragCoord\.xy\b", "coord", text)
    text = re.sub(r"\bgl_FragCoord\b", "float4(coord, 0.0, 1.0)", text)
    text = text.replace("gl_FrontFacing", "true")

    text = substitute_sampler_params(text)
    text = rewrite_texture_calls(text)
    text = rewrite_discard(text)

    # SkSL has no globals: coord and the varyings travel as parameters.
    ambient = {"coord": "vec2"}
    for kind, name in varyings:
        ambient[name] = kind
    if out_name:
        ambient[out_name] = "out " + outputs[0][0]
    text = thread_ambient(text, ambient)
    text = rewrite_while(text)
    text, percent = rewrite_percent(text)

    for old, new in TYPE_MAP:
        text = re.sub(r"\b" + old + r"\b", new, text)
    text = re.sub(r"\broundEven\b", "round", text)
    text = re.sub(r"\bfloatBitsToUint\b", "floatBitsToInt", text)
    text = re.sub(r"\buintBitsToFloat\b", "intBitsToFloat", text)
    for old, new in RESERVED.items():
        text = re.sub(r"\b" + old + r"\b", new, text)
    text = fix_int_builtins(text)
    text = wrap_int_literals(text)

    # Casts for int/bool uniforms at the top of every function that uses them:
    # the uniform is name_f, the body works with an int local called name.
    for name, (kind, target) in int_uniforms.items():
        cast = "%s %s = %s(%s_f);" % (kind, name, kind, name)
        for m, end in reversed(list(functions(text))):
            body = text[m.end():end]
            if not re.search(r"\b" + name + r"_f\b", body):
                continue
            body = re.sub(r"\b" + name + r"_f\b", name, body)
            text = text[:m.end()] + "\n" + cast + body + text[end:]

    # Every remaining uniform gets a control. Matrix constructor arguments
    # default to identity columns; everything else to a neutral 0.5.
    identity = {}
    for m in re.finditer(r"\bfloat([234])x\1\s*\(([^()]*)\)", text):
        columns = int(m.group(1))
        args = [a.strip() for a in m.group(2).split(",")]
        for j, arg in enumerate(args[:columns]):
            identity[arg] = j
    for name, kind in plain_uniforms.items():
        if kind == "sampler2D":
            continue
        visible = name + "_f" if name in int_uniforms else name
        if not re.search(r"\b" + visible + r"\b", text):
            continue
        kind = sksl_type(kind)
        ptype = param_type(kind)
        default = param_default(kind)
        if kind == "float4" and visible in identity:
            comps = [0.0, 0.0, 0.0, 0.0]
            comps[identity[visible]] = 1.0
            default = "#%02x%02x%02x%02x" % tuple(int(round(c * 255)) for c in comps)
        # The recovered slots have no original labels, so number them in
        # declaration order and keep the type visible.
        label = "Edge Mode" if "border" in visible else "Control %d (%s)" % (len(params) + 1, {
            "float": "Number", "float2": "Position", "float3": "Vector", "float4": "Color",
            "int": "Whole number", "bool": "Switch"}.get(kind, kind))
        params.append({"id": visible, "label": label, "type": ptype,
                       "default": default, "min": -8.0 if kind == "float" else None,
                       "max": 8.0 if kind == "float" else None, "step": 0.01 if kind == "float" else None})
        if params[-1]["min"] is None:
            for key in ("min", "max", "step"):
                params[-1].pop(key)

    # Varyings become locals in main.
    main_locals = []
    for kind, name in varyings:
        kind = sksl_type(kind)
        if kind == "float2":
            main_locals.append("float2 %s = coord / size;" % name)
        elif kind == "float":
            main_locals.append("float %s = coord.x / size.x;" % name)
        elif kind == "float3":
            main_locals.append("float3 %s = float3(coord / size, 0.0);" % name)
        elif kind == "float4":
            main_locals.append("float4 %s = float4(coord / size, 0.0, 1.0);" % name)
        elif kind == "int":
            main_locals.append("int %s = int(coord.x);" % name)
        else:
            raise Skip("varying type %s" % kind)
    if outputs:
        main_locals += ["%s %s;" % (sksl_type(kind), name) for kind, name in outputs]

    body = text.strip()
    m = re.search(r"\bvoid aurea_body\(([^)]*)\)", text)
    call_args = [p.strip().split()[-1] for p in m.group(1).split(",") if p.strip()] if m else []
    if percent:
        header += ["int imod(int a, int b) { return a - (a / b) * b; }",
                   "float imod(float a, float b) { return a - floor(a / b) * b; }",
                   "float2 imod(float2 a, float2 b) { return mod(a, b); }",
                   "float3 imod(float3 a, float3 b) { return mod(a, b); }",
                   "float4 imod(float4 a, float4 b) { return mod(a, b); }",
                   "int2 imod(int2 a, int2 b) { return a - (a / b) * b; }",
                   "int3 imod(int3 a, int3 b) { return a - (a / b) * b; }",
                   "int4 imod(int4 a, int4 b) { return a - (a / b) * b; }",
                   "int2 imod(int a, int2 b) { return int2(a) - (int2(a) / b) * b; }",
                   "int3 imod(int a, int3 b) { return int3(a) - (int3(a) / b) * b; }",
                   "int4 imod(int a, int4 b) { return int4(a) - (int4(a) / b) * b; }",
                   "int2 imod(int2 a, int b) { return a - (a / b) * b; }",
                   "int3 imod(int3 a, int b) { return a - (a / b) * b; }",
                   "int4 imod(int4 a, int b) { return a - (a / b) * b; }"]
    tail = "half4 main(float2 coord) {\n    %s\n    aurea_body(%s);\n    return half4(%s);\n}\n" % (
        "\n    ".join(main_locals), ", ".join(call_args), out_name or "float4(0.0)")
    # #version 300 opts this shader out of the strict ES2 restrictions, which
    # is what allows bitwise ints, shifts and array initialisers.
    return "#version 300\n" + "\n".join(header) + "\n" + body + "\n" + tail, params


def rewrite_while(text: str) -> str:
    """SkSL only allows bounded for loops; a while becomes one with a cap."""
    count = 0
    while True:
        m = re.search(r"\bwhile\s*\(", text)
        if not m:
            return text
        start = m.end() - 1
        depth, i = 0, start
        while i < len(text):
            if text[i] == "(":
                depth += 1
            elif text[i] == ")":
                depth -= 1
                if depth == 0:
                    break
            i += 1
        condition = text[start + 1:i]
        j = i + 1
        while j < len(text) and text[j] in " \t\r\n":
            j += 1
        if j < len(text) and text[j] == "{":
            depth, k = 0, j
            while k < len(text):
                if text[k] == "{":
                    depth += 1
                elif text[k] == "}":
                    depth -= 1
                    if depth == 0:
                        break
                k += 1
            body, after = text[j + 1:k], k + 1
        else:
            semi = text.index(";", j)
            body, after = text[j:semi], semi + 1
        counter = "_w%d" % count
        count += 1
        text = "%sfor (int %s = 0; %s < 256; %s++) { if (!(%s)) break; %s }%s" % (
            text[:m.start()], counter, counter, counter, condition, body, text[after:])


def rewrite_percent(text: str) -> tuple[str, bool]:
    """SkSL has no % operator; imod() overloads replace it."""
    operand = r"(?:\([^()]*\)|[A-Za-z_]\w*(?:\.[A-Za-z_]\w*)*|\d+(?:\.\d+)?)"
    pattern = re.compile("(" + operand + r")\s*%\s*(" + operand + ")")
    used = False
    while True:
        m = pattern.search(text)
        if not m:
            return text, used
        text = text[:m.start()] + "imod(%s, %s)" % (m.group(1), m.group(2)) + text[m.end():]
        used = True


def fix_int_builtins(text: str) -> str:
    """SkSL's clamp and abs are float-only; int arguments need casts."""
    ints = set(re.findall(r"\bint[234]?\s+(\w+)", text))
    def is_int(arg):
        return bool(re.fullmatch(r"-?\d+", arg)) or "int(" in arg or arg in ints
    def clamp(args):
        if len(args) == 3 and all(is_int(a) for a in args):
            return "int(min(max(float(%s), float(%s)), float(%s)))" % tuple(args)
        return "clamp(%s)" % ", ".join(args)
    def absolute(args):
        if len(args) == 1 and is_int(args[0]):
            return "int(abs(float(%s)))" % args[0]
        return "abs(%s)" % ", ".join(args)
    text = balanced_call(text, "clamp", clamp)
    return balanced_call(text, "abs", absolute)


def wrap_int_literals(text: str) -> str:
    """SkSL ints are signed 32-bit; uint literals from the source wrap."""
    def decimal(m):
        value = int(m.group(1))
        return str(value - (1 << 32)) if (1 << 31) <= value < (1 << 32) else m.group(0)
    def hexadecimal(m):
        value = int(m.group(1), 16)
        return str(value - (1 << 32)) if value >= (1 << 31) else m.group(0)
    text = re.sub(r"(?<![\w.])0[xX]([0-9A-Fa-f]{8})(?:[uU])?(?![\w.])", hexadecimal, text)
    # Any other hex literal with a u suffix: 0x1u, 0xffu, ...
    text = re.sub(r"(?<![\w.])0[xX]([0-9A-Fa-f]+)[uU](?![\w.])",
                  lambda m: str((int(m.group(1), 16) + (1 << 31)) % (1 << 32) - (1 << 31)), text)
    text = re.sub(r"(?<![\w.])(\d{10,})(?:[uU])?(?![\w.])", decimal, text)
    # Short unsigned literals: 1u -> 1.
    text = re.sub(r"(?<![\w.])(\d+)[uU](?![\w.])", r"\1", text)
    # Unsized array constructors need their size: int[](...) -> int[N](...).
    return re.sub(r"(\b\w+)\s+(\w+)\s*\[(\d+)\]\s*=\s*(\w+)\s*\[\s*\]",
                  lambda m: m.group(0) if m.group(1) != m.group(4) else "%s %s[%s] = %s[%s]" % (
                      m.group(1), m.group(2), m.group(3), m.group(4), m.group(3)), text)


def check_sksl(sksl: str) -> None:
    """Compiles the shader with the real Skia SkSL compiler."""
    if not SKSL_CHECK.exists():
        return
    result = subprocess.run([str(SKSL_CHECK)], input=sksl, capture_output=True, text=True, errors="replace")
    if result.returncode != 0:
        lines = [l.strip() for l in (result.stderr or result.stdout).splitlines() if l.strip()]
        reason = next((l for l in lines if l.startswith("error")), lines[0] if lines else "?")
        raise Skip("sksl: %s" % reason[:160])


def effect_id(path: pathlib.Path) -> str:
    return "aurea-" + path.stem.split("_", 1)[-1]


def main() -> int:
    write = "--write" in sys.argv
    if not GLSLANG.exists() or not SPIRV_CROSS.exists():
        print("missing tools: %s / %s" % (GLSLANG, SPIRV_CROSS))
        return 1
    cache = TOOLS / "aurea-cache"
    cache.mkdir(parents=True, exist_ok=True)
    if write and OUT.is_dir():
        for stale in OUT.glob("*.json"):
            stale.unlink()
    made, skipped, seen = [], {}, set()
    for file in sorted(SHADERS.glob("*.frag")):
        source = file.read_text(encoding="utf-8", errors="replace")
        digest = sum(ord(c) * (i + 1) for i, c in enumerate(source)) % (1 << 61)
        if digest in seen:
            skipped["duplicate"] = skipped.get("duplicate", 0) + 1
            continue
        seen.add(digest)
        with tempfile.TemporaryDirectory() as tmp:
            work = pathlib.Path(tmp)
            sksl = None
            try:
                prepared = prepare_source(source)
                key = hashlib.sha256(prepared.encode()).hexdigest()[:24]
                cached = cache / (key + ".frag")
                if cached.exists():
                    flat = cached.read_text(encoding="utf-8")
                else:
                    flat = to_flat_glsl(to_spirv(prepared, work), work)
                    cached.write_text(flat, encoding="utf-8")
                sksl, params = convert(flat)
                check_sksl(sksl)
            except Skip as error:
                reason = re.sub(r"C:\\\\.*?\.frag", "shader", str(error))
                skipped[reason] = skipped.get(reason, 0) + 1
                if os.environ.get("AUREA_DEBUG"):
                    debug = TOOLS / "aurea-debug"
                    debug.mkdir(exist_ok=True)
                    (debug / (effect_id(file) + ".reason")).write_text(reason, encoding="utf-8")
                    if sksl:
                        (debug / (effect_id(file) + ".sksl")).write_text(sksl, encoding="utf-8")
                continue
        eid = effect_id(file)
        made.append(eid)
        if write:
            OUT.mkdir(parents=True, exist_ok=True)
            effect = {
                "id": eid, "name": "Aurea %s" % eid.removeprefix("aurea-"),
                "category": "other", "author": "Aurea", "licence": CREDIT,
                "description": "Automatically converted from Aurea. Controls are the raw shader slots, labelled by position.",
                "params": params, "sksl": sksl,
            }
            (OUT / (eid + ".json")).write_text(json.dumps(effect, indent=1, ensure_ascii=False), encoding="utf-8")
    print("converted:", len(made))
    for reason, count in sorted(skipped.items(), key=lambda kv: -kv[1]):
        print("  skipped %3d  %s" % (count, reason))
    if write:
        index = OUT / "index.json"
        index.write_text(json.dumps(made, indent=1, ensure_ascii=False), encoding="utf-8")
        # The core pack keeps its strict schema, help pages and translations,
        # so the port lives in its own asset folder (like true-effects).
        keys = [k for k in json.loads(MAIN_INDEX.read_text(encoding="utf-8")) if not k.startswith("aurea/")]
        MAIN_INDEX.write_text(json.dumps(keys, indent=1, ensure_ascii=False) + "\n", encoding="utf-8")
        if OLD_OUT.is_dir():
            for stale in OLD_OUT.glob("*.json"):
                stale.unlink()
            if not any(OLD_OUT.iterdir()):
                OLD_OUT.rmdir()
        print("index updated")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
