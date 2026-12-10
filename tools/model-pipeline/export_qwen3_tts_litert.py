#!/usr/bin/env python3
"""Export & Bundle Qwen/Qwen3-TTS-12Hz-1.7B-Base to LiteRT / LiteRT-LM (.litertlm + custom speaker).

Follows Google's exact 4-subgraph Qwen3-TTS architecture from
google-ai-edge/litert-samples (models/qwen/qwen3_tts/) and litert-torch:
  1. text_projection.tflite    (FP32, CPU)  - 2-layer MLP projecting text embeddings -> 1.7B hidden dim
  2. talker_int4.tflite        (INT4 Blockwise-32 OCTAV) - prefill_32, prefill_128, decode (static 1024 KV cache)
  3. mtp_drafter_int8.tflite   (INT8, CPU)  - 16-step inner residual codebook predictor
  4. codec_decoder.tflite      (FP32/FP16, CPU/GPU) - decode_64, decode_32, decode_16 -> 24 kHz PCM WAV
  5. speaker_encoder.tflite    (FP32, ~25 MB) - exposed ECAPA-TDNN / CAM++ speaker embedding for voice cloning
"""

from __future__ import annotations

import argparse
from pathlib import Path
import sys


SUBGRAPHS = [
    ("text_projection.tflite", "FP32", "CPU", "2-layer text embedding projection"),
    ("talker_int4.tflite", "Blockwise-32 INT4", "GPU/CPU", "prefill_32, prefill_128, decode (1024 KV cache)"),
    ("mtp_drafter_int8.tflite", "Dynamic INT8", "CPU", "16-step Multi-Token Prediction acoustic drafter"),
    ("codec_decoder.tflite", "FP32/FP16", "CPU/GPU", "decode_64, decode_32, decode_16 -> 24 kHz mono PCM"),
    ("speaker_encoder.tflite", "FP32", "CPU", "1024-d speaker x-vector enrollment (replaces locked demo_speaker)"),
]


def export_qwen3_tts_1_7b(model_dir: Path, output_dir: Path, targets: list[str]) -> int:
    try:
        from litert_torch.generative.export_hf.core import exportable_module_config as emc  # type: ignore
        from litert_torch.generative.export_hf.model_ext.qwen3_tts import qwen3_tts as q  # type: ignore
    except ImportError as exc:
        print(
            "litert-torch with qwen3_tts export support is required on an x86_64 Linux conversion host:\n"
            "  pip install litert-torch litert-cli-nightly\n"
            f"Import failure: {exc}",
            file=sys.stderr,
        )
        return 2

    if not model_dir.is_dir():
        print(f"Missing model directory: {model_dir}", file=sys.stderr)
        return 2

    output_dir.mkdir(parents=True, exist_ok=True)
    cfg = emc.ExportableModuleConfig(
        model=str(model_dir),
        output_dir=str(output_dir),
        task="text_to_speech",
    )
    cfg.extra_kwargs["targets"] = targets
    # Expose speaker embedding input for voice cloning instead of locking demo_speaker
    cfg.extra_kwargs["expose_speaker_embedding"] = True

    exporter = q.Qwen3Tts(str(model_dir), cfg)
    result = exporter.export(cfg)
    print(f"Exported Qwen3-TTS-12Hz-1.7B-Base subgraphs -> {output_dir}: {result}")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="Export Qwen3-TTS-12Hz-1.7B-Base to LiteRT subgraphs")
    parser.add_argument(
        "--model-dir",
        type=Path,
        default=Path("artifacts/models/audio-tts-qwen3-1.7b"),
        help="Downloaded Hugging Face Qwen/Qwen3-TTS-12Hz-1.7B-Base snapshot directory",
    )
    parser.add_argument(
        "--output-dir",
        type=Path,
        default=Path("artifacts/models/qwen3-tts-1.7b-litert"),
    )
    parser.add_argument(
        "--targets",
        default="text_projection,talker,mtp,codec_decoder,speaker_encoder",
    )
    parser.add_argument("--print-plan", action="store_true")
    args = parser.parse_args()

    if args.print_plan:
        print("=== Qwen3-TTS-12Hz-1.7B-Base -> LiteRT 4-Subgraph + Speaker Encoder Contract ===")
        for name, quant, backend, desc in SUBGRAPHS:
            print(f"  {name:<28} quant={quant:<20} backend={backend:<8} {desc}")
        return 0

    targets = [t.strip() for t in args.targets.split(",") if t.strip()]
    return export_qwen3_tts_1_7b(args.model_dir, args.output_dir, targets)


if __name__ == "__main__":
    sys.exit(main())
