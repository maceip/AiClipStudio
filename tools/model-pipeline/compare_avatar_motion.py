"""Compare matched 25 fps mouth geometry and raw pixels, without judging identity."""

import argparse
import csv
from pathlib import Path
from zipfile import ZipFile

import numpy as np
from ai_edge_litert.interpreter import Interpreter
from PIL import Image

from compare_lip_geometry import align, landmarks


def measure(mesh, path, source):
    with Image.open(path) as frame:
        if frame.size != (512, 512):
            raise ValueError("Compare only native-size predictions")
        points = landmarks(mesh, frame)
        pixels = np.asarray(frame.convert("RGB"), dtype=np.float32)
    scale, _ = align(points, source)
    # Remove in-plane rotation and head scale using rigid landmarks, not moving lips.
    pairs = [(13, 14), (61, 291), (0, 17)]
    sizes = [np.linalg.norm(points[a] - points[b]) * abs(scale) for a, b in pairs]
    return pixels, np.asarray(sizes)


def compare(reference, candidate, task, output):
    for filename in ("speech.wav", "cropped_256.png", "source_portrait.jpg", "crop_rect.txt"):
        if (reference.parent / filename).read_bytes() != (candidate.parent / filename).read_bytes():
            raise ValueError(f"Different {filename}; unmatched comparison")
    with ZipFile(task) as z:
        mesh = Interpreter(model_content=z.read("face_landmarks_detector.tflite"), num_threads=2)
    mesh.allocate_tensors()
    with Image.open(reference.parent / "cropped_256.png") as photo:
        source = landmarks(mesh, photo)
    first, second = [sorted(p.glob("*.png")) for p in (reference, candidate)]
    if not first or [p.stem for p in first] != [f"{i:05d}" for i in range(len(first))]:
        raise ValueError("Missing reference frames")
    if [p.name for p in first] != [p.name for p in second]:
        raise ValueError("Mismatched frame counts or indices")
    rows = []
    for i, (left, right) in enumerate(zip(first, second, strict=True)):
        a, ref = measure(mesh, left, source)
        b, test = measure(mesh, right, source)
        error = np.abs(a - b)
        rows.append([i, error.mean(), error.max(), *ref, *test])
    with output.open("x", newline="") as file:
        writer = csv.writer(file)
        columns = ("inner_gap", "width", "outer_height")
        writer.writerow(["frame", "rgb_mae", "rgb_max", *("ref_" + c for c in columns), *columns])
        writer.writerows(rows)
    data = np.asarray(rows)
    print("Frames:", len(data), "RGB MAE:", data[:, 1].mean(), "max:", data[:, 2].max())
    for start in (3, 6):
        print("Gap, width, outer height in reference 256px coordinates, min / median / max:")
        print(np.percentile(data[:, start:start + 3], [0, 50, 100], axis=0).round(3))
    print("Largest absolute changes:", np.abs(data[:, 3:6] - data[:, 6:]).max(axis=0))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("reference", "candidate", "task", "output"):
        parser.add_argument(name, type=Path)
    args = parser.parse_args()
    compare(args.reference, args.candidate, args.task, args.output)
