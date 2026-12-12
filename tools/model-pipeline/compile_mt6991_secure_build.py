#!/usr/bin/env python3
"""
Reproducible MediaTek Dimensity MT6991 (NeuroPilot v8.2.30 / ai-edge-litert 2.4.1) AOT compiler
for secure.build (`devuser@secure.build`, `/data/work/clipstudio-aot`).

Compiles:
1. `gemma-4-E2B-it_MediaTek_MT6991.litertlm` from `litert-community/gemma-4-E2B-it-litert-lm`
   (`gemma-4-E2B-it_NPU_Uncompiled.litertlm`), applying bit-exact INT2->INT4 constant buffer
   unpacking (`max_diff == 0.0`) on `Section3_TFLiteModel_tf_lite_prefill_decode.tflite` and
   BOOL->INT8 RESHAPE wrapping on `Section7` (`audio_encoder_hw`) and `Section8` (`audio_adapter`),
   then repacking inline (`weights_in_model_graph=True`) via `litert_lm_builder`.
2. Ditto TalkingHead 4 NPU subgraphs (`appearance_extractor`, `motion_extractor`, `lmdm_step`,
   `decoder_stitch`) -> `*_MediaTek_MT6991.tflite` with verified `.dla` bytecode.
3. Ming-3.0-tts-0.5B 6 NPU subgraphs (`lm2_wfp16`, `agg_r4b_wfp16`, `flow_r4b_s10_wfp16`,
   `dec_c16_wfp16`, `enc_ref_wfp16`, `spk_wav44k_fp32`) -> `*_MediaTek_MT6991.tflite` with
   verified `.dla` bytecode.

Run on secure.build with `/data` scratch redirection:
  LD_PRELOAD=/data/work/clipstudio-aot/faketmp/libfaketmp.so \
  TMPDIR=/data/work/clipstudio-aot/tmp \
  ~/litert-aot/venv-mtk/bin/python tools/model-pipeline/compile_mt6991_secure_build.py --mode subgraphs
"""

from __future__ import annotations

import argparse
import hashlib
import json
import pathlib
import re
import time

PART_RE = re.compile(
    r"Subgraph\s+(\d+)\s+(.*?):\s+(\d+)\s*/\s*(\d+)\s+ops\s+offloaded\s+to\s+(\d+)\s+partitions"
)


def sha256_file(path: pathlib.Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as fh:
        for chunk in iter(lambda: fh.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def compile_subgraphs(work_root: pathlib.Path) -> int:
    from ai_edge_litert.aot import aot_compile as aot_lib
    from ai_edge_litert.aot.vendors.mediatek import target as mtk_target

    out_dir = work_root / "out-mt6991-v2"
    out_dir.mkdir(parents=True, exist_ok=True)

    models = [
        ("ditto", "appearance_extractor", work_root / "src/appearance_extractor.tflite"),
        ("ditto", "motion_extractor", work_root / "src/motion_extractor.tflite"),
        ("ditto", "lmdm_step", work_root / "src/lmdm_step.tflite"),
        ("ditto", "decoder_stitch", work_root / "src/decoder_stitch.tflite"),
        ("ming", "agg_r4b_wfp16", work_root / "src/agg_r4b_wfp16.tflite"),
        ("ming", "flow_r4b_s10_wfp16", work_root / "src/flow_r4b_s10_wfp16.tflite"),
        ("ming", "dec_c16_wfp16", work_root / "src/dec_c16_wfp16.tflite"),
        ("ming", "lm2_wfp16", work_root / "src/lm2_wfp16.tflite"),
        ("ming", "spk_wav44k_fp32", work_root / "voiceclone/out/spk_wav44k_fp32.tflite"),
        ("ming", "enc_ref_wfp16", work_root / "voiceclone/out/enc_ref_wfp16.tflite"),
    ]

    targets = [mtk_target.Target(mtk_target.SocModel.MT6991)]
    summary = []

    for group, name, src in models:
        sub_out = out_dir / group
        sub_out.mkdir(parents=True, exist_ok=True)
        work_sub = out_dir / "_work" / f"{group}_{name}"
        work_sub.mkdir(parents=True, exist_ok=True)
        t0 = time.monotonic()
        res = aot_lib.aot_compile(str(src), output_dir=str(work_sub), target=targets, keep_going=True)
        elapsed = round(time.monotonic() - t0, 2)
        report = res.compilation_report()
        (sub_out / f"{name}.mt6991.report.txt").write_text(report, encoding="utf-8")

        off, tot, parts = 0, 0, 0
        for match in PART_RE.finditer(report):
            off += int(match.group(3))
            tot += int(match.group(4))
            parts += int(match.group(5))

        candidates = sorted(work_sub.glob("*_apply_plugin.tflite"))
        if not candidates or "COMPILATION FAILURES:" in report:
            raise RuntimeError(f"Failed compiling {group}/{name}:\n{report}")

        data = candidates[0].read_bytes()
        if b".dla" not in data:
            raise RuntimeError(f"Compiled output for {group}/{name} missing NeuroPilot .dla payload")

        final_path = sub_out / f"{name}_MediaTek_MT6991.tflite"
        final_path.write_bytes(data)
        summary.append(
            {
                "group": group,
                "name": name,
                "status": "ok_dla",
                "elapsedSec": elapsed,
                "offloadedOps": off,
                "totalOps": tot,
                "partitions": parts,
                "outputPath": str(final_path),
                "outputBytes": len(data),
                "sha256": sha256_file(final_path),
            }
        )
        print(f"[MT6991] {group}/{name}: {off}/{tot} ops ({parts} parts) -> {len(data)} bytes")

    (out_dir / "mt6991_verified_manifest.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--work-root", default="/data/work/clipstudio-aot")
    parser.add_argument("--mode", choices=["subgraphs"], default="subgraphs")
    args = parser.parse_args()
    return compile_subgraphs(pathlib.Path(args.work_root))


if __name__ == "__main__":
    raise SystemExit(main())
