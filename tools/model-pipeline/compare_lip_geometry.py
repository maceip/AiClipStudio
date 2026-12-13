"""Offline identity experiment on real FacePipelineBenchmark frames, not an app filter.

Hold the photographed face still, articulate its lips with the tracked contours,
and take only the inside of the mouth from the decoder. This cannot recover hidden
teeth. Keep both outputs for visual comparison, including rapid lip closures.
"""

import argparse
import csv
from pathlib import Path
from zipfile import ZipFile

import numpy as np
from ai_edge_litert.interpreter import Interpreter
from PIL import Image, ImageDraw, ImageFilter
from scipy.interpolate import LinearNDInterpolator
from scipy.ndimage import map_coordinates


# MediaPipe Face Mesh loops, clockwise in image space.
INNER = [78, 191, 80, 81, 82, 13, 312, 311, 310, 415, 308, 324, 318, 402, 317, 14, 87, 178, 88, 95]
OUTER = [61, 185, 40, 39, 37, 0, 267, 269, 270, 409, 291, 375, 321, 405, 314, 17, 84, 181, 91, 146]
ANCHORS = [33, 133, 362, 263, 168, 6, 197, 195, 5, 4]


def landmarks(model, image):
    rgb = np.asarray(image.convert("RGB").resize((256, 256), Image.Resampling.BOX), dtype=np.float32)
    model.set_tensor(model.get_input_details()[0]["index"], rgb[None] / 255)
    model.invoke()
    outputs = {t["name"]: model.get_tensor(t["index"]) for t in model.get_output_details()}
    points = outputs["Identity"].reshape(478, 3)[:, :2].astype(np.float64)
    if not np.isfinite(points).all() or not outputs["Identity_1"].item() > 0:
        raise ValueError("No reliable face mesh in the supplied crop")
    return points


def align(src, dst):
    # Least-squares similarity transform, excluding moving mouth and jaw points.
    a, b = [p[ANCHORS].copy().view(np.complex128).ravel() for p in (src, dst)]
    ac = a - a.mean()
    scale = np.vdot(ac, b - b.mean()) / np.vdot(ac, ac)
    offset = b.mean() - a.mean() * scale
    if not np.isfinite(scale) or abs(scale) < 1e-6:
        raise ValueError("Degenerate pose")
    return scale, offset


def sample(image, xy):
    data = np.asarray(image)
    coords = (xy.imag - 0.5, xy.real - 0.5)
    return np.stack([map_coordinates(data[:, :, c], coords, order=1, mode="nearest")
                     for c in range(3)], axis=-1)


def articulate(photo, source, frame, motion):
    scale, offset = align(motion, source)
    posed = (motion.copy().view(np.complex128) * scale + offset).view(np.float64)
    lips = INNER + OUTER
    factor = photo.width / 256
    mouth = np.vstack([source[lips], posed[lips]])
    margin = np.linalg.norm(source[61] - source[291]) / 3
    left, top = np.floor((mouth.min(axis=0) - margin) * factor).astype(int)
    right, bottom = np.ceil((mouth.max(axis=0) + margin) * factor).astype(int)
    if min(left, top) < 0 or max(right, bottom) > photo.width:
        raise ValueError("Mouth extends beyond approved framing")
    # Fixed boundary vertices prevent the lip displacement from moving the chin.
    corners = np.array([[left, top], [right, top], [right, bottom], [left, bottom]])
    border = np.linspace(corners, np.roll(corners, -1, axis=0), 10, endpoint=False).reshape(-1, 2)
    displacement = LinearNDInterpolator(
        np.vstack([posed[lips] * factor, border]),
        np.vstack([(source[lips] - posed[lips]) * factor, np.zeros_like(border)]),
    )
    y, x = np.mgrid[top:bottom, left:right] + 0.5
    xy = x + 1j * y
    dx, dy = displacement(x, y).transpose(2, 0, 1)
    skin = sample(photo, xy + dx + 1j * dy)
    interior = sample(frame, ((xy / factor - offset) / scale) * frame.width / 256)
    mask = Image.new("L", (right - left, bottom - top))
    contour = posed[INNER] * factor - [left, top]
    ImageDraw.Draw(mask).polygon([tuple(point) for point in contour], fill=255)
    alpha = np.asarray(mask.filter(ImageFilter.GaussianBlur(factor * 0.55)))[..., None] / 255
    patch = np.rint(interior * alpha + skin * (1 - alpha)).astype(np.uint8)
    return Image.fromarray(patch), (left, top), np.linalg.norm(posed[13] - posed[14])


def compare(proof, mode, task):
    with ZipFile(task) as archive:
        model = Interpreter(model_content=archive.read("face_landmarks_detector.tflite"), num_threads=2)
    model.allocate_tensors()
    l, t, r, b, w, h = map(int, (proof / "crop_rect.txt").read_text().split(","))
    portrait = Image.open(proof / "source_portrait.jpg").convert("RGB")
    if portrait.size != (w, h) or r - l != b - t or not (0 <= l < r <= w and 0 <= t < b <= h):
        raise ValueError("Invalid portrait metadata")
    photo = portrait.crop((l, t, r, b))
    source = landmarks(model, photo)
    frames = sorted((proof / mode).glob("*.png"))
    if not frames or [f.stem for f in frames] != [f"{i:05d}" for i in range(len(frames))]:
        raise ValueError("Missing or unordered input frames")
    out = proof / f"{mode}-articulated"
    out.mkdir()
    with (out / "geometry.csv").open("x", newline="") as f:
        rows = csv.writer(f)
        rows.writerow(["frame", "time_ms", "aligned_inner_lip_gap_px_at_256"])
        for i, path in enumerate(frames):
            frame = Image.open(path).convert("RGB")
            patch, (x, y), gap = articulate(photo, source, frame, landmarks(model, frame))
            result = portrait.copy()
            result.paste(patch, (l + x, t + y))
            result.save(out / f"{i:05d}.jpg", quality=96, subsampling=0)
            rows.writerow([i, i * 40, gap])


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("proof", type=Path)
    parser.add_argument("mode", choices=["native", "fast", "half", "base"])
    parser.add_argument("task", type=Path)
    args = parser.parse_args()
    compare(args.proof, args.mode, args.task)
