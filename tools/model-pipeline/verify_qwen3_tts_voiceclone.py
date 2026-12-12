#!/usr/bin/env python3
"""Zero-shot voice cloning enrollment & LiteRT synthesis verifier for Qwen/Qwen3-TTS-12Hz-0.6B-Base.

Uses the exported ECAPA-TDNN `speaker_encoder_fp32.tflite` (35.7 MB, [1, 300, 128] -> [1, 1024])
with the exact Qwen3-TTS Slaney 128-mel spectrogram contract (24 kHz, n_fft=1024, hop=256, fmax=12000)
to enroll any creator WAV into a 1024-d x-vector (.npy) and synthesize speech via LiteRT without
relying on the locked female `demo_speaker.npy`.
"""

from __future__ import annotations

import argparse
from pathlib import Path
import sys
import time
import wave

import numpy as np


def _hz_to_mel_slaney(freqs: np.ndarray | float) -> np.ndarray | float:
    f_min, f_sp = 0.0, 200.0 / 3.0
    min_log_hz = 1000.0
    min_log_mel = (min_log_hz - f_min) / f_sp
    logstep = np.log(6.4) / 27.0
    if np.ndim(freqs):
        arr = np.asarray(freqs, dtype=np.float64)
        mels = (arr - f_min) / f_sp
        mask = arr >= min_log_hz
        mels[mask] = min_log_mel + np.log(arr[mask] / min_log_hz) / logstep
        return mels
    val = float(freqs)
    if val >= min_log_hz:
        return min_log_mel + np.log(val / min_log_hz) / logstep
    return (val - f_min) / f_sp


def _mel_to_hz_slaney(mels: np.ndarray) -> np.ndarray:
    f_min, f_sp = 0.0, 200.0 / 3.0
    min_log_hz = 1000.0
    min_log_mel = (min_log_hz - f_min) / f_sp
    logstep = np.log(6.4) / 27.0
    freqs = f_min + f_sp * mels
    mask = mels >= min_log_mel
    freqs[mask] = min_log_hz * np.exp(logstep * (mels[mask] - min_log_mel))
    return freqs


def build_slaney_mel_basis(sr: int = 24000, n_fft: int = 1024, n_mels: int = 128, fmin: float = 0.0, fmax: float = 12000.0) -> np.ndarray:
    fftfreqs = np.linspace(0.0, sr / 2.0, n_fft // 2 + 1)
    mel_f = _mel_to_hz_slaney(np.linspace(_hz_to_mel_slaney(fmin), _hz_to_mel_slaney(fmax), n_mels + 2))
    fdiff = np.diff(mel_f)
    ramps = mel_f[:, None] - fftfreqs[None, :]
    weights = np.zeros((n_mels, n_fft // 2 + 1), dtype=np.float32)
    for i in range(n_mels):
        lower = -ramps[i] / fdiff[i]
        upper = ramps[i + 2] / fdiff[i + 1]
        weights[i] = np.maximum(0.0, np.minimum(lower, upper))
    enorm = 2.0 / (mel_f[2 : n_mels + 2] - mel_f[:n_mels])
    weights *= enorm[:, None]
    return weights


def load_and_condition_wav_24k(wav_path: Path) -> np.ndarray:
    import torch

    with wave.open(str(wav_path), "rb") as wf:
        sr = wf.getframerate()
        ch = wf.getnchannels()
        raw = np.frombuffer(wf.readframes(wf.getnframes()), dtype=np.int16).astype(np.float32) / 32768.0
        if ch > 1:
            raw = raw.reshape(-1, ch).mean(axis=1)

    win = max(1, int(sr * 0.05))
    if len(raw) >= win * 4:
        rms_w = np.array([np.sqrt(np.mean(raw[i : i + win] ** 2)) for i in range(0, len(raw) - win, win)])
        active = np.where(rms_w >= rms_w.max() * 0.12)[0]
        if len(active) > 0:
            raw = raw[max(0, (active[0] - 1) * win) : min(len(raw), (active[-1] + 2) * win)]

    peak = float(np.max(np.abs(raw))) if len(raw) else 0.0
    if peak < 0.005:
        raise ValueError(f"Reference WAV is silent (peak={peak:.5f}): {wav_path}")
    raw = np.clip(raw * min(0.80 / peak, 20.0), -0.99, 0.99)
    n24 = int(round(len(raw) * 24000 / sr))
    pcm24 = torch.nn.functional.interpolate(
        torch.from_numpy(raw)[None, None, :], size=n24, mode="linear", align_corners=False
    )[0, 0]
    return pcm24.numpy()


def enroll_xvector_tflite(speaker_encoder_path: Path, wav_path: Path) -> np.ndarray:
    import torch
    from ai_edge_litert.interpreter import Interpreter

    pcm24 = torch.from_numpy(load_and_condition_wav_24k(wav_path))
    weights = build_slaney_mel_basis(sr=24000, n_fft=1024, n_mels=128, fmin=0.0, fmax=12000.0)
    pad = (1024 - 256) // 2
    y = torch.nn.functional.pad(pcm24[None, None, :], (pad, pad), mode="reflect")[0, 0]
    spec = torch.stft(
        y,
        n_fft=1024,
        hop_length=256,
        win_length=1024,
        window=torch.hann_window(1024),
        center=False,
        normalized=False,
        onesided=True,
        return_complex=True,
    )
    mag = torch.sqrt(torch.view_as_real(spec).pow(2).sum(-1) + 1e-9)
    mel_spec = torch.log(torch.clamp(torch.from_numpy(weights) @ mag, min=1e-5)).T.numpy()

    ip = Interpreter(model_path=str(speaker_encoder_path))
    ip.allocate_tensors()
    in_i = ip.get_input_details()[0]["index"]
    out_i = ip.get_output_details()[0]["index"]
    embs = []
    for start in range(0, max(1, mel_spec.shape[0] - 299), 150):
        chunk = mel_spec[start : start + 300]
        if chunk.shape[0] < 300:
            chunk = np.pad(chunk, ((0, 300 - chunk.shape[0]), (0, 0)), mode="edge")
        ip.set_tensor(in_i, chunk[None].astype(np.float32))
        ip.invoke()
        embs.append(ip.get_tensor(out_i).copy().ravel())
    return np.mean(embs, axis=0).astype(np.float32)


def main() -> int:
    parser = argparse.ArgumentParser(description="Enroll speaker x-vector via LiteRT speaker_encoder_fp32.tflite")
    parser.add_argument("--speaker-encoder", type=Path, required=True)
    parser.add_argument("--ref-wav", type=Path, required=True)
    parser.add_argument("--out-npy", type=Path, required=True)
    parser.add_argument("--model-dir", type=Path, default=None, help="Optional litert-community Qwen3-TTS dir to synthesize")
    parser.add_argument("--pipeline-dir", type=Path, default=None, help="Optional directory containing qwen3_tts_pipeline.py")
    parser.add_argument("--text", default="Buttered toast falls down. Carpet lint sticks to the jam. Five-second rule fails.")
    parser.add_argument("--out-wav", type=Path, default=None)
    args = parser.parse_args()

    t0 = time.monotonic()
    emb = enroll_xvector_tflite(args.speaker_encoder, args.ref_wav)
    args.out_npy.parent.mkdir(parents=True, exist_ok=True)
    np.save(args.out_npy, emb)
    print(f"Enrolled x-vector {args.out_npy}: shape={emb.shape} norm={np.linalg.norm(emb):.3f} in {time.monotonic()-t0:.2f}s")

    if args.model_dir and args.out_wav:
        if args.pipeline_dir:
            sys.path.insert(0, str(args.pipeline_dir))
        import qwen3_tts_pipeline  # type: ignore

        pipe = qwen3_tts_pipeline.Qwen3TtsPipeline(str(args.model_dir), num_threads=8)
        t1 = time.monotonic()
        res = pipe.synthesize(args.text, speaker_embedding=emb, language="english", seed=42)
        wav = np.asarray(res.waveform, dtype=np.float32).ravel()
        args.out_wav.parent.mkdir(parents=True, exist_ok=True)
        pcm16 = np.clip(wav * 32767.0, -32768, 32767).astype(np.int16)
        with wave.open(str(args.out_wav), "wb") as wf:
            wf.setnchannels(1)
            wf.setsampwidth(2)
            wf.setframerate(res.sample_rate)
            wf.writeframes(pcm16.tobytes())
        print(f"Synthesized {args.out_wav}: {len(wav)/res.sample_rate:.2f}s in {time.monotonic()-t1:.1f}s")
    return 0


if __name__ == "__main__":
    sys.exit(main())
