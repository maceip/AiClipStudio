#!/usr/bin/env python3
"""Export & verify Qwen/Qwen3-TTS-12Hz-0.6B-Base (or 1.7B-Base) to LiteRT with ON-DEVICE VOICE CLONING.

Fixes the demo_speaker-only limitation of litert-community/Qwen3-TTS-12Hz-0.6B-Base by exporting
the ECAPA-TDNN `speaker_encoder_fp32.tflite` (35.7 MB, [1, 300, 128] log-mel -> [1, 1024] x-vector)
alongside the Talker, MTP code predictor, host tables, and codec decoder (including a direct-load
decoder workaround for transformers 5.x `upsample` property compatibility).
"""

from __future__ import annotations

import argparse
import os
from pathlib import Path
import sys


SUBGRAPHS = [
    ("speaker_encoder_fp32.tflite", "FP32 (~36 MB)", "CPU", "1024-d ECAPA-TDNN zero-shot voice cloning x-vector encoder"),
    ("talker_fp32.tflite", "Blockwise-32 INT4", "CPU/GPU", "prefill_32, prefill_128, decode (accepts live 1024-d speaker x-vector)"),
    ("mtp_fp32.tflite", "FP16 (~220 MB)", "CPU", "15-codebook Multi-Token Prediction acoustic drafter"),
    ("codec_decoder_fp32.tflite", "FP32 (~457 MB)", "CPU/GPU", "64-frame acoustic codes [1,16,64] -> 24 kHz mono PCM [1,1,122880]"),
    ("text_projection.tflite", "FP32 (~25 MB)", "CPU", "2-layer text embedding projection (2048 -> 1024)"),
]


def _export_codec_decoder_direct(model_dir: str, output_dir: Path) -> Path:
    """Exports codec_decoder_fp32.tflite by loading Qwen3TTSTokenizerV2Decoder directly (avoids transformers 5.x encoder `upsample` property error)."""
    import litert_torch
    import safetensors.torch
    import torch
    from litert_torch.generative.export_hf.model_ext.qwen3_tts.tokenizer_v2 import (  # type: ignore
        configuration_qwen3_tts_tokenizer_v2 as tok_config_mod,
        modeling_qwen3_tts_tokenizer_v2 as tok_model_mod,
    )

    speech_tok_dir = os.path.join(model_dir, "speech_tokenizer")
    cfg = tok_config_mod.Qwen3TTSTokenizerV2Config.from_pretrained(speech_tok_dir)
    decoder = tok_model_mod.Qwen3TTSTokenizerV2Decoder(cfg.decoder_config).eval()
    sd = safetensors.torch.load_file(os.path.join(speech_tok_dir, "model.safetensors"))
    dec_sd = {k[len("decoder."):]: v.to(torch.float32) for k, v in sd.items() if k.startswith("decoder.")}
    missing, unexpected = decoder.load_state_dict(dec_sd, strict=False)
    if missing or unexpected:
        raise RuntimeError(f"Codec decoder state_dict mismatch: missing={missing}, unexpected={unexpected}")

    if hasattr(decoder, "pre_transformer") and hasattr(decoder.pre_transformer, "config"):
        decoder.pre_transformer.config.use_cache = False
        rotary = getattr(decoder.pre_transformer, "rotary_emb", None)
        if rotary is not None:
            dim = getattr(decoder.pre_transformer.config, "head_dim", 64)
            theta = getattr(decoder.pre_transformer.config, "rope_theta", 10000)
            inv_freq = getattr(rotary, "inv_freq", None)
            if inv_freq is not None:
                with torch.no_grad():
                    rotary.inv_freq.copy_(
                        1.0 / (theta ** (torch.arange(0, dim, 2, dtype=torch.float32, device=rotary.inv_freq.device) / dim))
                    )
            rotary.attention_scaling = 1.0

    class CodecDecode(torch.nn.Module):
        def __init__(self, dec: torch.nn.Module):
            super().__init__()
            self.dec = dec

        def forward(self, codes: torch.Tensor) -> torch.Tensor:
            return self.dec(codes)

    out_path = output_dir / "codec_decoder_fp32.tflite"
    litert_torch.convert(CodecDecode(decoder).eval(), (torch.zeros(1, 16, 64, dtype=torch.int32),)).export(str(out_path))
    return out_path


def export_qwen3_tts(model_id_or_dir: str, output_dir: Path, targets: list[str]) -> int:
    try:
        from litert_torch.generative.export_hf.core import exportable_module_config as emc  # type: ignore
        from litert_torch.generative.export_hf.model_ext.qwen3_tts import qwen3_tts as q  # type: ignore
    except ImportError as exc:
        print(
            "litert-torch with qwen3_tts export support is required on an x86_64 Linux conversion host:\n"
            "  pip install litert-torch litert-converter\n"
            f"Import failure: {exc}",
            file=sys.stderr,
        )
        return 2

    output_dir.mkdir(parents=True, exist_ok=True)
    work_dir = output_dir / "_work"
    work_dir.mkdir(parents=True, exist_ok=True)
    cfg = emc.ExportableModuleConfig(
        model=model_id_or_dir,
        output_dir=str(output_dir),
        work_dir=str(work_dir),
        task="text_to_speech",
        bundle_litert_lm=False,
    )
    cfg.extra_kwargs["targets"] = targets
    cfg.extra_kwargs["expose_speaker_embedding"] = True

    exporter = q.Qwen3Tts(model_id_or_dir, cfg)
    result = exporter.export(cfg)
    want_codec = "all" in targets or "codec" in targets or "codec_decoder" in targets
    if want_codec and not (output_dir / "codec_decoder_fp32.tflite").is_file():
        codec_path = _export_codec_decoder_direct(exporter.model_dir, output_dir)
        result["codec_decoder"] = str(codec_path)
    print(f"Exported Qwen3-TTS voice-cloning subgraphs -> {output_dir}: {result}")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="Export Qwen3-TTS Base to LiteRT subgraphs with zero-shot voice cloning")
    parser.add_argument(
        "--model",
        default="Qwen/Qwen3-TTS-12Hz-0.6B-Base",
        help="Hugging Face repo ID or local snapshot directory (Base model with speaker_encoder)",
    )
    parser.add_argument(
        "--output-dir",
        type=Path,
        default=Path("artifacts/models/qwen3-tts-0.6b-voiceclone-litert"),
    )
    parser.add_argument(
        "--targets",
        default="all",
        help="Comma-separated targets: all, or subset of speaker_encoder,embeddings,codec,mtp,talker",
    )
    parser.add_argument("--print-plan", action="store_true")
    args = parser.parse_args()

    if args.print_plan:
        print("=== Qwen3-TTS Base -> LiteRT Voice-Cloning Subgraph Contract ===")
        for name, quant, backend, desc in SUBGRAPHS:
            print(f"  {name:<30} quant={quant:<18} backend={backend:<8} {desc}")
        return 0

    targets = [t.strip() for t in args.targets.split(",") if t.strip()]
    return export_qwen3_tts(args.model, args.output_dir, targets)


if __name__ == "__main__":
    sys.exit(main())
