"""Hold out odd frames from a full-rate native proof. Compare two ways to reconstruct them.

The midpoint predictor has no access to the held-out images or their landmarks.
This measures agreement with full-rate Ditto, not with real speech or identity.
"""

import argparse
import csv
from pathlib import Path
from zipfile import ZipFile

import numpy as np
from ai_edge_litert.interpreter import Interpreter
from PIL import Image
from scipy.interpolate import LinearNDInterpolator

from compare_lip_geometry import INNER, OUTER, landmarks, sample


def midpoint(left, right, a, b):
    if left.size != (512, 512) or right.size != left.size:
        raise ValueError("Expected native 512px frame pair")
    # Keep the background fixed. Interpolate the mesh first, then sample each
    # endpoint in its own coordinates so the teeth don't appear twice.
    corners = np.array([[0, 0], [512, 0], [512, 512], [0, 512]])
    border = np.linspace(corners, np.roll(corners, -1, axis=0), 16, endpoint=False).reshape(-1, 2)
    field = LinearNDInterpolator(np.vstack([a + b, border]), np.vstack([b - a, np.zeros_like(border)]))
    y, x = np.mgrid[:512, :512] + 0.5
    dx, dy = field(x, y).transpose(2, 0, 1)
    if not np.isfinite(dx).all() or not np.isfinite(dy).all():
        raise ValueError("Incomplete warp field")
    l = sample(left, (x - dx) + 1j * (y - dy)).astype(np.float32)
    r = sample(right, (x + dx) + 1j * (y + dy)).astype(np.float32)
    return (l + r) / 2


def compare(proof, task):
    with ZipFile(task) as archive:
        model = Interpreter(model_content=archive.read("face_landmarks_detector.tflite"), num_threads=2)
    model.allocate_tensors()
    frames = sorted((proof / "native").glob("*.png"))
    if len(frames) < 3 or [p.stem for p in frames] != [f"{i:05d}" for i in range(len(frames))]:
        raise ValueError("Expected a complete 25 fps native proof")
    out = proof / "midpoints"
    out.mkdir()
    left = Image.open(frames[0]).convert("RGB")
    a = landmarks(model, left)
    with (out / "errors.csv").open("x", newline="") as f:
        writer = csv.writer(f)
        writer.writerow(["frame", "blend_lip_mae", "mesh_lip_mae"])
        for i in range(1, len(frames) - 1, 2):
            right = Image.open(frames[i + 1]).convert("RGB")
            b = landmarks(model, right)
            aligned = midpoint(left, right, a, b)
            blend = (np.asarray(left, dtype=np.float32) + np.asarray(right)) / 2
            truth = np.asarray(Image.open(frames[i]).convert("RGB"), dtype=np.float32)
            # Evaluate the same rectangle for both predictors, including lip edges.
            points = np.vstack([a[INNER + OUTER], b[INNER + OUTER]]) * 2
            x, y = np.floor(points.min(axis=0) - 4).astype(int).clip(0, 512)
            r, s = np.ceil(points.max(axis=0) + 4).astype(int).clip(0, 512)
            if r <= x or s <= y:
                raise ValueError("Mouth outside the prediction")
            writer.writerow([i, *(np.abs(p[y:s, x:r] - truth[y:s, x:r]).mean() for p in (blend, aligned))])
            Image.fromarray(np.rint(aligned).astype(np.uint8)).save(out / frames[i].name)
            left, a = right, b


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("proof", type=Path)
    parser.add_argument("task", type=Path)
    args = parser.parse_args()
    compare(args.proof, args.task)
