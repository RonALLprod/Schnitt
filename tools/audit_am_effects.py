#!/usr/bin/env python3
"""Compare bundled Alight Motion shaders with SkSL 100 and opt-in SkSL 300.

ShaderDumpTest writes translated shaders to SCHNITT_SCREENSHOT_DIR/sksl. This
script compiles the same files using the Skia revision pinned by the project.
It records pass-level and effect-level failures, including the effect subset
requested for the first QA pass.
"""
from __future__ import annotations

import argparse
import json
import os
import re
import subprocess
import tempfile
from collections import defaultdict
from pathlib import Path


def effect_name(path: Path) -> str:
    match = re.match(r"^(.*)\.(\d+)\.sksl$", path.name)
    return match.group(1) if match else path.stem


def compile_batch(checker: Path, files: list[Path], mode: str) -> tuple[set[str], list[str]]:
    failed: set[str] = set()
    details: list[str] = []
    flag = {"es2": ["--es2"], "es3": ["--es3"], "auto": []}[mode]
    for batch_start in range(0, len(files), 80):
        batch = files[batch_start:batch_start + 80]
        command = [str(checker)] + flag + [str(p) for p in batch]
        process = subprocess.run(command, text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, check=False)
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
    targets = {
        "glow": ["glow"],
        "bloom": [name for name in sorted({effect_name(p) for p in files}) if "bloom" in name.lower()],
        "fisheye": ["fisheye"],
    }
    results = []
    with tempfile.TemporaryDirectory(prefix="schnitt-sksl-audit-") as temp:
        temp_dir = Path(temp)
        for label, mode, prefix in (
            ("SkSL 100 (runtime default)", "es2", False),
            ("SkSL 300 (no directive)", "es3", False),
            ("SkSL 300 + #version 300 (auto runtime)", "auto", True),
            ("SkSL 100 + #version 300 (forced ES2)", "es2", True),
        ):
            copies = []
            for original in files:
                content = original.read_text(encoding="utf-8")
                if prefix and not content.lstrip().startswith("#version"):
                    content = "#version 300\n" + content
                target = temp_dir / (label.replace(" ", "_").replace("#", "v") + "_" + original.name)
                target.write_text(content, encoding="utf-8")
                copies.append(target)
            failed, details = compile_batch(checker, copies, mode)
            result = summarize(label, copies, failed)
            results.append(result)
            result["failure_details"] = details[:40]

    doc = {
        "skia_checker": str(checker),
        "shader_directory": str(shader_dir),
        "results": results,
    }
    text = json.dumps(doc, indent=2)
    if args.json_out:
        args.json_out.parent.mkdir(parents=True, exist_ok=True)
        args.json_out.write_text(text + "\n", encoding="utf-8")

    print("SkSL shader audit against the repository-pinned Skia build")
    for result in results:
        print(
            f'{result["mode"]}: {result["failed_effects"]}/{result["effects_with_shader"]} effects fail; '
            f'{result["failed_shader_passes"]}/{result["shader_passes"]} shader passes fail'
        )
        print("  failed effects: " + (", ".join(result["failed_effect_names"][:30]) or "none"))
    for result in results:
        print(f'[{result["mode"]}] requested focus')
        for key, names in targets.items():
            known = set(effect_name(p) for p in files)
            present = [name for name in names if name in known]
            matching = [name for name in known if key == "bloom" and "bloom" in name.lower()] if key == "bloom" else present
            fails = sorted(set(matching) & set(result["failed_effect_names"]))
            if not matching:
                print(f"  {key}: not found in shader dump")
            else:
                print(f"  {key}: {len(fails)}/{len(matching)} failing ({', '.join(fails) if fails else 'none'})")

    summary_path = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary_path:
        lines = [
            "## Alight Motion shader audit",
            "",
            "Counts below come from the Skia revision built by this repository, not skia-python.",
            "",
            "| Compile mode | Effects failing | Shader passes failing |",
            "|---|---:|---:|",
        ]
        for result in results:
            lines.append(
                f'| {result["mode"]} | {result["failed_effects"]}/{result["effects_with_shader"]} | '
                f'{result["failed_shader_passes"]}/{result["shader_passes"]} |'
            )
        lines += ["", "**Priority effects**"]
        focus = results[-2]
        for key, names in targets.items():
            known = set(effect_name(p) for p in files)
            matching = [name for name in known if (name == "glow" if key == "glow" else
                          ("bloom" in name.lower() if key == "bloom" else name == "fisheye"))]
            fails = sorted(set(matching) & set(focus["failed_effect_names"]))
            joined = ", ".join(fails) if fails else "none"
            lines.append(f"- {key}: {len(fails)}/{len(matching)} failing ({joined})")
        with open(summary_path, "a", encoding="utf-8") as handle:
            handle.write("\n".join(lines) + "\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
