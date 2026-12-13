"""Compare motion timing in retained Ditto proofs with Oxford SyncNet v2, offline.

Put upstream SyncNetModel.py on PYTHONPATH. No media is sent to a service.
The same portrait crop and audio windows are used for all variants. This is
a relative offset diagnostic, not a likeness score or an acceptance threshold.
"""

import argparse
import json
import subprocess
from pathlib import Path
from zipfile import ZipFile

import numpy as np
import torch
from ai_edge_litert.interpreter import Interpreter
from PIL import Image
from python_speech_features import mfcc
from SyncNetModel import S

from compare_lip_geometry import landmarks


def crop_box(proof, task):
    with ZipFile(task) as archive:
        mesh = Interpreter(model_content=archive.read("face_landmarks_detector.tflite"))
    mesh.allocate_tensors()
    with Image.open(proof / "cropped_256.png") as photo:
        points = landmarks(mesh, photo)
    # Use a single reference face box and SyncNet's 0.4 lateral/downward margins.
    low, high = points.min(axis=0), points.max(axis=0)
    cx, cy = (low + high) / 2
    radius = max(high - low) / 2
    return np.array([cx - 1.4 * radius, cy - radius, cx + 1.4 * radius, cy + 1.8 * radius])


def read_frames(directory, box, count):
    files = sorted(directory.glob("*.png"))
    if [p.stem for p in files] != [f"{i:05d}" for i in range(count)]:
        raise ValueError(f"Expected {count} consecutive 25 fps images in {directory}")
    result = []
    for file in files:
        with Image.open(file) as image:
            if image.size != (512, 512):
                raise ValueError("Use native 512 frames")
            rgb = image.convert("RGB")
            canvas = Image.new("RGB", (1024, 1024), (110, 110, 110))
            canvas.paste(rgb, (256, 256))
            face = canvas.crop(tuple(np.rint(box * 2 + 256).astype(int)))
            result.append(np.asarray(face.resize((224, 224), Image.Resampling.BILINEAR))[:, :, ::-1])
    return np.stack(result)


def offsets(lip, sound, radius=15):
    # Equal support across offsets: no padded samples at the ends of the recording.
    if len(lip) != len(sound) or len(lip) <= 2 * radius:
        raise ValueError("Use a longer matched proof")
    n = len(sound)
    distances = torch.stack([
        torch.linalg.vector_norm(lip[radius:n-radius] - sound[radius-k:n-radius-k], dim=1).mean()
        for k in range(-radius, radius + 1)
    ])
    if not torch.isfinite(distances).all():
        raise ValueError("Invalid sync embeddings")
    return dict(video_lag_frames=int(distances.argmin()) - radius,
                distance_at_zero=distances[radius].item(),
                minimum=distances.min().item(),
                median_minus_min=(distances.median() - distances.min()).item(),
                distances=distances.tolist())


@torch.inference_mode()
def measure(proof, model_path, task, modes):
    model = S()
    model.load_state_dict(torch.load(model_path, weights_only=True, map_location="cpu"))
    model.eval()
    raw = subprocess.check_output(["ffmpeg", "-v", "error", "-i", str(proof / "speech.wav"),
                                   "-ar", "16000", "-ac", "1", "-f", "s16le", "-"])
    samples = np.frombuffer(raw, "<i2")
    count, extra = divmod(samples.size, 640)
    if extra or count < 50:
        raise ValueError("Need at least two seconds and exact 25 fps audio")
    box = crop_box(proof, task)
    coeffs = torch.tensor(mfcc(samples, 16000).T, dtype=torch.float32)
    windows = torch.stack([coeffs[:, 4*i:4*i+20] for i in range(count - 5)])
    sound = torch.cat([model.forward_aud(x[:, None]) for x in windows.split(16)])
    report = {}
    for mode in modes:
        frames = read_frames(proof / mode, box, count)
        video = torch.from_numpy(frames).permute(3, 0, 1, 2).float()
        clips = video.unfold(1, 5, 1).permute(1, 0, 4, 2, 3)[:-1]
        lip = torch.cat([model.forward_lip(x.contiguous()) for x in clips.split(8)])
        report[mode] = offsets(lip, sound)
        # Delay the video features by three frames to check offset sign and sensitivity.
        report[mode]["delayed_control"] = offsets(lip[:-3], sound[3:])["video_lag_frames"]
    return report


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("proof", type=Path)
    cli.add_argument("model", type=Path)
    cli.add_argument("task", type=Path)
    cli.add_argument("modes", nargs="+")
    args = cli.parse_args()
    print(json.dumps(measure(args.proof, args.model, args.task, args.modes), indent=2))
