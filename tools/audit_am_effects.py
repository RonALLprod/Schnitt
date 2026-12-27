#!/usr/bin/env python3
"""Compare bundled Alight shaders in ES2, ES3, and the runtime #version policy."""
from __future__ import annotations

import argparse
import json
import os
import re
import subprocess
import tempfile
from collections import defaultdict
from pathlib import Path


VERSION = re.compile(r"^\\s*#version[^\\n]*\\n")


def effect_name(path: Path) -> str:
    match = re.match(r"^(.*)\\.(\\d+)\\.sksl$", path.name)
    return match.group(1) if match else path.stem


def shader_without_version(source: str) -> str:
    return VERSION.sub("", source, count=1)


def compile_batch(checker: Path, files: list[Path], mode: str) -> tuple[set[str], list[str]]:
    failed: set[str] = set()
    details: list[str] = []
    flag = {"es2": ["--es2"], "es3": ["--es3"], "auto": []}[mode]
    for batch_start in range(0, len(files), 80):
        batch = files[batch_start:batch_start + 80]
        command = [str(checker)] + flag + [str(p) for p in batch]
        process = subprocess.run(command, text=True, stdout=subprocess.PIPE,
                                 stderr=subprocess.STDOUT, check=False)
        output = process.stdout.splitlines()
        index = 0
        while index < len(output):
            line = output[index]
            if line.startswith("ERR "):
                failed.add(Path(line[4:].strip()).name)
                block = [line.strip()]
                index += 1
                while index < len(output) and not output[index].startswith(("ERR ", "OK ")):
                    if output[index].strip():
                        block.append(output[index].rstrip())
                    index += 1
                details.append("\\n".join(block))
            else:
                index += 1
        if process.returncode and not any(line.startswith("ERR ") for line in output):
            details.append(process.stdout[-2000:])
    return failed, details


def summarize(label: str, files: list[Path], failed_files: set[str]) -> dict:
    failed_by_effect: dict[str, list[str]] = defaultdict(list)
    for file in files:
        if file.name in failed_files:
            failed_by_effect[effect_name(file)].append(file.name)
    effects = sorted({effect_name(p) for p in files})
    return {
        "mode": label,
        "shader_passes": len(files),
        "failed_shader_passes": len(failed_files),
        "effects_with_shader": len(effects),
        "failed_effects": len(failed_by_effect),
        "failed_effect_names": sorted(failed_by_effect),
        "failed_passes_by_effect": dict(sorted(failed_by_effect.items())),
    }


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("shader_dir", type=Path)
    parser.add_argument("--checker", type=Path, required=True)
    parser.add_argument("--json-out", type=Path)
    args = parser.parse_args()
    shader_dir = args.shader_dir
    checker = args.checker
    if not checker.is_file() or not os.access(checker, os.X_OK):
        raise SystemExit(f"SkSL checker missing or not executable: {checker}")
    files = sorted(shader_dir.glob("*.sksl")) if shader_dir.is_dir() else []
    if not files:
        raise SystemExit(f"No dumped shaders at {shader_dir}; ShaderDumpTest did not export them")

    known_names = sorted({effect_name(p) for p in files})
    targets = {
        "glow": [name for name in known_names if "glow" in name.lower()],
        "bloom": [name for name in known_names if "bloom" in name.lower()],
        "fisheye": [name for name in known_names if "fisheye" in name.lower()],
    }
    modes = [
        # This is the engine's normal mode for shaders without a version directive.
        ("ES2 · sin directiva", "es2", "none"),
        ("ES3 · sin directiva", "es3", "none"),
        # This is the engine's automatic mode: #version 300 selects ES3Options.
        ("ES3 · #version 300 · modo real", "auto", "es3"),
        # Negative control: ES2 must reject a shader that explicitly requests ES3.
        ("ES2 forzado · #version 300 · control negativo", "es2", "es3"),
    ]

    results = []
    with tempfile.TemporaryDirectory(prefix="schnitt-sksl-audit-") as temp:
        root = Path(temp)
        for label, mode, version in modes:
            mode_dir = root / re.sub(r"[^a-z0-9]+", "_", label.lower())
            mode_dir.mkdir(parents=True, exist_ok=True)
            copies = []
            for original in files:
                source = shader_without_version(original.read_text(encoding="utf-8"))
                if version == "es3":
                    source = "#version 300\\n" + source
                target = mode_dir / original.name
                target.write_text(source, encoding="utf-8")
                copies.append(target)
            failed, details = compile_batch(checker, copies, mode)
            result = summarize(label, copies, failed)
            result["failure_details"] = details[:40]
            results.append(result)

    doc = {
        "skia_checker": str(checker),
        "shader_directory": str(shader_dir),
        "results": results,
    }
    rendered = json.dumps(doc, indent=2, ensure_ascii=False)
    if args.json_out:
        args.json_out.parent.mkdir(parents=True, exist_ok=True)
        args.json_out.write_text(rendered + "\\n", encoding="utf-8")

    print("Auditoría de shaders Alight con la versión de Skia fijada en el proyecto")
    for result in results:
        print(
            f'{result["mode"]}: {result["failed_effects"]}/{result["effects_with_shader"]} efectos fallan; '
            f'{result["failed_shader_passes"]}/{result["shader_passes"]} pases fallan'
        )
    runtime = results[2]
    print()
    print("Efectos prioritarios en modo real (#version 300):")
    for label, names in targets.items():
        failing = sorted(set(names) & set(runtime["failed_effect_names"]))
        print(f'  {label}: {len(failing)}/{len(names)} fallan ({", ".join(failing) if failing else "ninguno"})')

    summary_path = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary_path:
        lines = [
            "## Auditoría SkSL Alight",
            "",
            "| Modo | Efectos con error | Pases con error |",
            "|---|---:|---:|",
        ]
        for result in results:
            lines.append(
                f'| {result["mode"]} | {result["failed_effects"]}/{result["effects_with_shader"]} | '
                f'{result["failed_shader_passes"]}/{result["shader_passes"]} |'
            )
        lines += ["", "**Efectos prioritarios en modo real**"]
        for label, names in targets.items():
            failing = sorted(set(names) & set(runtime["failed_effect_names"]))
            lines.append(f'- {label}: {len(failing)}/{len(names)} fallan ({", ".join(failing) if failing else "ninguno"})')
        with open(summary_path, "a", encoding="utf-8") as handle:
            handle.write("\\n".join(lines) + "\\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
