#!/usr/bin/env python3
"""Generate the Compose design-system glyph table from the editor SVG glyphs.

Source of truth : docs/super-story/system/icons/*.svg  (48 files, 24x24 viewBox)
Generated output: core/designsystem/src/main/kotlin/com/clipstudio/core/designsystem/icons/StudioGlyphs.kt

Usage (from the repo root):

    python3 tools/design-system/generate_icons.py          # write StudioGlyphs.kt
    python3 tools/design-system/generate_icons.py --check  # verify StudioGlyphs.kt is in sync

The generator is deterministic: the same sources always produce a byte-identical
StudioGlyphs.kt (no timestamps, sorted inputs, fixed float formatting).

Layers
------
Every glyph SVG holds exactly two stroked paths: #F6F6F1 is the "object" layer
(drawn in the ink colour) and #DFFF00 is the "operation" layer (drawn in the
accent colour).

Dashed paths
------------
Compose ImageVector and Android VectorDrawable cannot express stroke-dasharray,
so a path that carries a dash pattern is flattened to a polyline and re-emitted
as a series of short "M ... L ..." sub-paths, one per "on" run of the pattern.
Flattening parameters:

  * FLATNESS_TOLERANCE (0.01 user units, the viewBox is 24x24): the maximum
    perpendicular deviation allowed between the flattened polyline and the true
    curve. A curve is split (de Casteljau) until every control point is within
    this tolerance of its own chord, which is a rigorous upper bound for the
    deviation of the curve.
  * MAX_SEGMENT_LENGTH (1.0 user unit): the maximum length of a single emitted
    chord of a flattened curve. Longer curves are split further so that the dash
    boundaries land on a faithful polyline. Exactly straight segments are never
    subdivided - one chord is already exact for them.
  * COORD_DECIMALS (3): decimals kept when emitting flattened coordinates, i.e.
    a maximum rounding error of 0.0005 user units (two orders of magnitude below
    FLATNESS_TOLERANCE).

Paths without a dash pattern are copied byte-for-byte out of the source SVG, so
their "d" strings in the generated Kotlin are identical to the SVG.
"""

from __future__ import annotations

import argparse
import math
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path
from typing import Dict, List, Optional, Sequence, Tuple

Point = Tuple[float, float]

REPO_ROOT = Path(__file__).resolve().parents[2]
ICON_DIR = REPO_ROOT / "docs" / "super-story" / "system" / "icons"
OUTPUT_FILE = (
    REPO_ROOT
    / "core"
    / "designsystem"
    / "src"
    / "main"
    / "kotlin"
    / "com"
    / "clipstudio"
    / "core"
    / "designsystem"
    / "icons"
    / "StudioGlyphs.kt"
)

INK_STROKE = "#F6F6F1"
ACCENT_STROKE = "#DFFF00"

EXPECTED_GLYPH_COUNT = 48
EXPECTED_VIEW_BOX = "0 0 24 24"
EXPECTED_ROOT_ATTRS = {
    "fill": "none",
    "stroke-width": "2",
    "stroke-linecap": "round",
    "stroke-linejoin": "round",
    "width": "24",
    "height": "24",
}

FLATNESS_TOLERANCE = 0.01
MAX_SEGMENT_LENGTH = 1.0
COORD_DECIMALS = 3
MAX_FLATTEN_DEPTH = 24
EPSILON = 1e-9

# Spoken names that read poorly when derived mechanically from the file name.
SPOKEN_NAME_OVERRIDES = {
    "logo": "Studio logo",
}

_NUMBER_RE = re.compile(r"[+-]?(?:\d*\.\d+|\d+\.?)(?:[eE][+-]?\d+)?")
_TAG_RE = re.compile(r"<path\b([^>]*?)/?>", re.DOTALL)
_ATTR_RE = re.compile(r"""([A-Za-z_:][-A-Za-z0-9_:.]*)\s*=\s*(?:"([^"]*)"|'([^']*)')""")

_COMMAND_ARG_COUNT = {
    "M": 2, "L": 2, "T": 2,
    "H": 1, "V": 1,
    "C": 6, "S": 4, "Q": 4, "A": 7,
    "Z": 0,
}


# --------------------------------------------------------------------------- #
# SVG reading
# --------------------------------------------------------------------------- #

def _attributes_of(tag_body: str) -> Dict[str, str]:
    attributes: Dict[str, str] = {}
    for match in _ATTR_RE.finditer(tag_body):
        name = match.group(1)
        value = match.group(2) if match.group(2) is not None else match.group(3)
        attributes[name] = value
    return attributes


def _strip_namespace(tag: str) -> str:
    return tag.split("}", 1)[-1]


def _validate_structure(svg_path: Path, text: str) -> None:
    """Fail loudly on anything the flattener cannot represent faithfully."""
    try:
        root = ET.fromstring(text)
    except ET.ParseError as error:
        raise SystemExit(f"{svg_path.name}: not well-formed XML ({error})")

    if _strip_namespace(root.tag) != "svg":
        raise SystemExit(f"{svg_path.name}: unexpected root element <{_strip_namespace(root.tag)}>")

    view_box = root.get("viewBox")
    if view_box != EXPECTED_VIEW_BOX:
        raise SystemExit(
            f"{svg_path.name}: unsupported viewBox {view_box!r} (expected {EXPECTED_VIEW_BOX!r})"
        )

    for name, expected in EXPECTED_ROOT_ATTRS.items():
        actual = root.get(name)
        if actual != expected:
            raise SystemExit(
                f"{svg_path.name}: unexpected root attribute {name}={actual!r} (expected {expected!r})"
            )

    for element in root.iter():
        tag = _strip_namespace(element.tag)
        if tag not in ("svg", "path"):
            raise SystemExit(
                f"{svg_path.name}: unsupported element <{tag}> (only <path> is supported)"
            )
        if element.get("transform") is not None:
            raise SystemExit(f"{svg_path.name}: unsupported transform attribute")
        if element.get("style") is not None:
            raise SystemExit(f"{svg_path.name}: unsupported style attribute")


def _parse_dasharray(value: str) -> Tuple[float, float]:
    numbers = [float(part) for part in re.split(r"[\s,]+", value.strip()) if part]
    if not numbers:
        raise SystemExit("empty stroke-dasharray")
    if len(numbers) % 2 == 1:
        numbers = numbers + numbers
    on, off = numbers[0], numbers[1]
    if on <= 0 or off <= 0:
        raise SystemExit(f"unsupported stroke-dasharray {value!r}")
    return on, off


# --------------------------------------------------------------------------- #
# SVG path data: tokenising and parsing
# --------------------------------------------------------------------------- #

class _TokenStream:
    """Token reader with push-back so SVG arc flags can be split apart.

    Arc flags are single digits and may be written without a separator
    ("A4 4 0 101 5 5"), which a plain number tokeniser would swallow.
    """

    def __init__(self, tokens: Sequence[str]) -> None:
        self._tokens = list(tokens)
        self._index = 0
        self._pushback: List[str] = []

    def peek(self) -> Optional[str]:
        if self._pushback:
            return self._pushback[-1]
        if self._index >= len(self._tokens):
            return None
        return self._tokens[self._index]

    def take(self) -> Optional[str]:
        token = self.peek()
        if token is None:
            return None
        if self._pushback:
            self._pushback.pop()
        else:
            self._index += 1
        return token

    def push(self, token: str) -> None:
        self._pushback.append(token)

    def number(self) -> float:
        token = self.take()
        if token is None:
            raise ValueError("unexpected end of path data")
        return float(token)

    def flag(self) -> float:
        token = self.take()
        if token is None:
            raise ValueError("unexpected end of path data while reading an arc flag")
        if token in ("0", "1"):
            return float(token)
        if len(token) > 1 and all(char in "01" for char in token):
            self.push(token[1:])
            return float(token[0])
        raise ValueError(f"invalid arc flag {token!r}")


def _tokenize_path_data(d: str) -> List[str]:
    tokens: List[str] = []
    index = 0
    length = len(d)
    while index < length:
        char = d[index]
        if char in " \t\r\n\f,":
            index += 1
            continue
        if char.isalpha():
            tokens.append(char)
            index += 1
            continue
        match = _NUMBER_RE.match(d, index)
        if match is None:
            raise ValueError(f"cannot parse path data at offset {index}: {d!r}")
        tokens.append(match.group(0))
        index = match.end()
    return tokens


class _SubPath:
    """One subpath: a start point, a list of segments and a closed flag."""

    __slots__ = ("start", "segments", "closed")

    def __init__(self, start: Point) -> None:
        self.start = start
        self.segments: List[Tuple] = []
        self.closed = False


def _lerp(a: Point, b: Point, t: float) -> Point:
    return (a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t)


def _quadratic_to_cubic(p0: Point, control: Point, p1: Point) -> Tuple[Point, Point]:
    c1 = (p0[0] + 2.0 / 3.0 * (control[0] - p0[0]), p0[1] + 2.0 / 3.0 * (control[1] - p0[1]))
    c2 = (p1[0] + 2.0 / 3.0 * (control[0] - p1[0]), p1[1] + 2.0 / 3.0 * (control[1] - p1[1]))
    return c1, c2


def _arc_to_cubics(
    p0: Point,
    p1: Point,
    rx: float,
    ry: float,
    rotation_degrees: float,
    large_arc: float,
    sweep: float,
) -> List[Tuple]:
    """Convert an SVG elliptical arc into cubic Bezier segments (SVG 1.1 F.6)."""
    if p0 == p1:
        return []
    rx = abs(rx)
    ry = abs(ry)
    if rx == 0.0 or ry == 0.0:
        return [("L", p1)]

    phi = math.radians(rotation_degrees)
    cos_phi = math.cos(phi)
    sin_phi = math.sin(phi)

    dx = (p0[0] - p1[0]) / 2.0
    dy = (p0[1] - p1[1]) / 2.0
    x1p = cos_phi * dx + sin_phi * dy
    y1p = -sin_phi * dx + cos_phi * dy

    lam = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry)
    if lam > 1.0:
        scale = math.sqrt(lam)
        rx *= scale
        ry *= scale

    numerator = rx * rx * ry * ry - rx * rx * y1p * y1p - ry * ry * x1p * x1p
    denominator = rx * rx * y1p * y1p + ry * ry * x1p * x1p
    coefficient = math.sqrt(max(0.0, numerator / denominator)) if denominator > 0 else 0.0
    if large_arc == sweep:
        coefficient = -coefficient

    cxp = coefficient * rx * y1p / ry
    cyp = -coefficient * ry * x1p / rx
    cx = cos_phi * cxp - sin_phi * cyp + (p0[0] + p1[0]) / 2.0
    cy = sin_phi * cxp + cos_phi * cyp + (p0[1] + p1[1]) / 2.0

    def _angle(ux: float, uy: float, vx: float, vy: float) -> float:
        dot = ux * vx + uy * vy
        norm = math.hypot(ux, uy) * math.hypot(vx, vy)
        value = math.acos(max(-1.0, min(1.0, dot / norm))) if norm > 0 else 0.0
        if ux * vy - uy * vx < 0:
            value = -value
        return value

    theta1 = _angle(1.0, 0.0, (x1p - cxp) / rx, (y1p - cyp) / ry)
    delta = _angle(
        (x1p - cxp) / rx, (y1p - cyp) / ry, (-x1p - cxp) / rx, (-y1p - cyp) / ry
    )
    if sweep == 0 and delta > 0:
        delta -= 2 * math.pi
    elif sweep != 0 and delta < 0:
        delta += 2 * math.pi

    def _ellipse_point(theta: float) -> Point:
        return (
            cos_phi * rx * math.cos(theta) - sin_phi * ry * math.sin(theta) + cx,
            sin_phi * rx * math.cos(theta) + cos_phi * ry * math.sin(theta) + cy,
        )

    def _ellipse_derivative(theta: float) -> Point:
        return (
            -cos_phi * rx * math.sin(theta) - sin_phi * ry * math.cos(theta),
            -sin_phi * rx * math.sin(theta) + cos_phi * ry * math.cos(theta),
        )

    steps = max(1, int(math.ceil(abs(delta) / (math.pi / 2))))
    step = delta / steps
    tangent = 4.0 / 3.0 * math.tan(step / 4.0)

    segments: List[Tuple] = []
    theta = theta1
    for _ in range(steps):
        theta_next = theta + step
        start = _ellipse_point(theta)
        end = _ellipse_point(theta_next)
        d1 = _ellipse_derivative(theta)
        d2 = _ellipse_derivative(theta_next)
        c1 = (start[0] + tangent * d1[0], start[1] + tangent * d1[1])
        c2 = (end[0] - tangent * d2[0], end[1] - tangent * d2[1])
        segments.append(("C", c1, c2, end))
        theta = theta_next
    return segments


def _parse_path_data(d: str) -> List[_SubPath]:
    """Parse SVG path data into subpaths of straight and cubic segments."""
    stream = _TokenStream(_tokenize_path_data(d))
    subpaths: List[_SubPath] = []
    current: Optional[_SubPath] = None
    command: Optional[str] = None
    point: Point = (0.0, 0.0)
    subpath_start: Point = (0.0, 0.0)
    last_cubic_control: Optional[Point] = None
    last_quad_control: Optional[Point] = None

    while True:
        token = stream.peek()
        if token is None:
            break

        if len(token) == 1 and token.isalpha():
            command = stream.take()
            upper = command.upper()
            if upper not in _COMMAND_ARG_COUNT:
                raise ValueError(f"unsupported path command {command!r} in {d!r}")
            if upper == "Z":
                if current is not None:
                    current.closed = True
                point = subpath_start
                current = None
                last_cubic_control = None
                last_quad_control = None
                command = None
                continue
        else:
            if command is None:
                raise ValueError(f"path data must start with a command: {d!r}")
            upper = command.upper()

        relative = command.islower()

        if upper == "A":
            rx = stream.number()
            ry = stream.number()
            rotation = stream.number()
            large_arc = stream.flag()
            sweep = stream.flag()
            x = stream.number()
            y = stream.number()
            target = (point[0] + x, point[1] + y) if relative else (x, y)
            if current is None:
                current = _SubPath(point)
                subpaths.append(current)
            for segment in _arc_to_cubics(point, target, rx, ry, rotation, large_arc, sweep):
                current.segments.append(segment)
            point = target
            last_cubic_control = None
            last_quad_control = None
            continue

        args = [stream.number() for _ in range(_COMMAND_ARG_COUNT[upper])]

        if upper == "M":
            target = (point[0] + args[0], point[1] + args[1]) if relative else (args[0], args[1])
            current = _SubPath(target)
            subpaths.append(current)
            subpath_start = target
            point = target
            last_cubic_control = None
            last_quad_control = None
            command = "l" if relative else "L"
        elif upper == "L":
            target = (point[0] + args[0], point[1] + args[1]) if relative else (args[0], args[1])
            if current is None:
                current = _SubPath(point)
                subpaths.append(current)
            current.segments.append(("L", target))
            point = target
            last_cubic_control = None
            last_quad_control = None
        elif upper == "H":
            x = point[0] + args[0] if relative else args[0]
            target = (x, point[1])
            if current is None:
                current = _SubPath(point)
                subpaths.append(current)
            current.segments.append(("L", target))
            point = target
            last_cubic_control = None
            last_quad_control = None
        elif upper == "V":
            y = point[1] + args[0] if relative else args[0]
            target = (point[0], y)
            if current is None:
                current = _SubPath(point)
                subpaths.append(current)
            current.segments.append(("L", target))
            point = target
            last_cubic_control = None
            last_quad_control = None
        elif upper == "C":
            if relative:
                c1 = (point[0] + args[0], point[1] + args[1])
                c2 = (point[0] + args[2], point[1] + args[3])
                target = (point[0] + args[4], point[1] + args[5])
            else:
                c1 = (args[0], args[1])
                c2 = (args[2], args[3])
                target = (args[4], args[5])
            if current is None:
                current = _SubPath(point)
                subpaths.append(current)
            current.segments.append(("C", c1, c2, target))
            point = target
            last_cubic_control = c2
            last_quad_control = None
        elif upper == "S":
            if relative:
                c2 = (point[0] + args[0], point[1] + args[1])
                target = (point[0] + args[2], point[1] + args[3])
            else:
                c2 = (args[0], args[1])
                target = (args[2], args[3])
            if last_cubic_control is None:
                c1 = point
            else:
                c1 = (
                    2 * point[0] - last_cubic_control[0],
                    2 * point[1] - last_cubic_control[1],
                )
            if current is None:
                current = _SubPath(point)
                subpaths.append(current)
            current.segments.append(("C", c1, c2, target))
            point = target
            last_cubic_control = c2
            last_quad_control = None
        elif upper == "Q":
            if relative:
                control = (point[0] + args[0], point[1] + args[1])
                target = (point[0] + args[2], point[1] + args[3])
            else:
                control = (args[0], args[1])
                target = (args[2], args[3])
            c1, c2 = _quadratic_to_cubic(point, control, target)
            if current is None:
                current = _SubPath(point)
                subpaths.append(current)
            current.segments.append(("C", c1, c2, target))
            point = target
            last_quad_control = control
            last_cubic_control = None
        elif upper == "T":
            if relative:
                target = (point[0] + args[0], point[1] + args[1])
            else:
                target = (args[0], args[1])
            if last_quad_control is None:
                control = point
            else:
                control = (
                    2 * point[0] - last_quad_control[0],
                    2 * point[1] - last_quad_control[1],
                )
            c1, c2 = _quadratic_to_cubic(point, control, target)
            if current is None:
                current = _SubPath(point)
                subpaths.append(current)
            current.segments.append(("C", c1, c2, target))
            point = target
            last_quad_control = control
            last_cubic_control = None

    return subpaths


# --------------------------------------------------------------------------- #
# Flattening and dashing
# --------------------------------------------------------------------------- #

def _distance(a: Point, b: Point) -> float:
    return math.hypot(b[0] - a[0], b[1] - a[1])


def _point_line_distance(point: Point, a: Point, b: Point) -> float:
    dx = b[0] - a[0]
    dy = b[1] - a[1]
    if dx == 0.0 and dy == 0.0:
        return _distance(point, a)
    t = ((point[0] - a[0]) * dx + (point[1] - a[1]) * dy) / (dx * dx + dy * dy)
    t = max(0.0, min(1.0, t))
    return math.hypot(point[0] - (a[0] + t * dx), point[1] - (a[1] + t * dy))


def _cubic_flatness(p0: Point, c1: Point, c2: Point, p1: Point) -> float:
    return max(
        _point_line_distance(c1, p0, p1),
        _point_line_distance(c2, p0, p1),
    )


def _split_cubic(p0: Point, c1: Point, c2: Point, p1: Point, t: float):
    q0 = _lerp(p0, c1, t)
    q1 = _lerp(c1, c2, t)
    q2 = _lerp(c2, p1, t)
    r0 = _lerp(q0, q1, t)
    r1 = _lerp(q1, q2, t)
    s = _lerp(r0, r1, t)
    return (p0, q0, r0, s), (s, r1, q2, p1)


def _flatten_cubic(
    p0: Point, c1: Point, c2: Point, p1: Point, depth: int, out: List[Point]
) -> None:
    flatness = _cubic_flatness(p0, c1, c2, p1)
    if flatness <= 1e-12:
        # Exactly straight: a single chord is exact, so do not subdivide.
        out.append(p1)
        return
    if flatness <= FLATNESS_TOLERANCE and _distance(p0, p1) <= MAX_SEGMENT_LENGTH:
        out.append(p1)
        return
    if depth >= MAX_FLATTEN_DEPTH:
        out.append(p1)
        return
    left, right = _split_cubic(p0, c1, c2, p1, 0.5)
    _flatten_cubic(left[0], left[1], left[2], left[3], depth + 1, out)
    _flatten_cubic(right[0], right[1], right[2], right[3], depth + 1, out)


def _flatten_subpath(subpath: _SubPath) -> List[Point]:
    points: List[Point] = [subpath.start]
    for segment in subpath.segments:
        if segment[0] == "L":
            points.append(segment[1])
        else:
            _flatten_cubic(points[-1], segment[1], segment[2], segment[3], 0, points)
    return points


def _point_at(polyline: List[Point], cumulative: List[float], distance: float) -> Point:
    if distance <= cumulative[0]:
        return polyline[0]
    if distance >= cumulative[-1]:
        return polyline[-1]
    low, high = 0, len(cumulative) - 1
    while low + 1 < high:
        middle = (low + high) // 2
        if cumulative[middle] <= distance:
            low = middle
        else:
            high = middle
    span = cumulative[low + 1] - cumulative[low]
    t = 0.0 if span <= 0.0 else (distance - cumulative[low]) / span
    return _lerp(polyline[low], polyline[low + 1], t)


def _points_between(
    polyline: List[Point], cumulative: List[float], start: float, end: float
) -> List[Point]:
    result = [_point_at(polyline, cumulative, start)]
    for index in range(1, len(polyline) - 1):
        if cumulative[index] > start + EPSILON and cumulative[index] < end - EPSILON:
            result.append(polyline[index])
    result.append(_point_at(polyline, cumulative, end))
    return result


def _dash_subpath(points: List[Point], closed: bool, on: float, off: float) -> List[List[Point]]:
    """Split one flattened subpath into the "on" runs of the dash pattern."""
    polyline = list(points)
    if closed and len(polyline) > 1 and polyline[0] != polyline[-1]:
        polyline.append(polyline[0])

    cumulative = [0.0]
    for index in range(1, len(polyline)):
        cumulative.append(cumulative[-1] + _distance(polyline[index - 1], polyline[index]))

    total = cumulative[-1]
    if total <= 0.0:
        return []

    period = on + off
    runs: List[List[Point]] = []
    distance = 0.0
    while distance < total - EPSILON:
        end = min(distance + on, total)
        if end - distance > EPSILON:
            run = _points_between(polyline, cumulative, distance, end)
            if len(run) >= 2:
                runs.append(run)
        distance += period
    return runs


def _format_number(value: float) -> str:
    text = f"{value:.{COORD_DECIMALS}f}".rstrip("0").rstrip(".")
    if text in ("-0", ""):
        text = "0"
    return text


def _format_polyline(points: List[Point]) -> str:
    parts = ["M", _format_number(points[0][0]), _format_number(points[0][1])]
    for point in points[1:]:
        parts.extend(["L", _format_number(point[0]), _format_number(point[1])])
    return " ".join(parts)


# --------------------------------------------------------------------------- #
# Glyph model
# --------------------------------------------------------------------------- #

class _Glyph:
    __slots__ = (
        "name",
        "spoken_name",
        "object_paths",
        "operation_paths",
        "verbatim_paths",
        "dash_counts",
    )

    def __init__(self, name: str) -> None:
        self.name = name
        self.spoken_name = _spoken_name(name)
        self.object_paths: List[str] = []
        self.operation_paths: List[str] = []
        # Source "d" strings that must survive byte-for-byte (non-dashed paths).
        self.verbatim_paths: List[str] = []
        # Number of dash sub-paths emitted per source path, per layer.
        self.dash_counts: Dict[str, List[int]] = {"object": [], "operation": []}


def _spoken_name(name: str) -> str:
    if name in SPOKEN_NAME_OVERRIDES:
        return SPOKEN_NAME_OVERRIDES[name]
    words = name.replace("-", " ").split()
    if not words:
        return name
    first = words[0]
    return first[:1].upper() + first[1:] + (" " + " ".join(words[1:]) if len(words) > 1 else "")


def _load_glyphs(icon_dir: Path) -> List[_Glyph]:
    glyphs: List[_Glyph] = []
    for svg_path in sorted(icon_dir.glob("*.svg")):
        name = svg_path.stem
        text = svg_path.read_text(encoding="utf-8")
        _validate_structure(svg_path, text)

        glyph = _Glyph(name)
        for match in _TAG_RE.finditer(text):
            attributes = _attributes_of(match.group(1))
            d = attributes.get("d")
            if not d:
                raise SystemExit(f"{svg_path.name}: <path> without a d attribute")
            stroke = attributes.get("stroke")
            if stroke == INK_STROKE:
                layer = "object"
            elif stroke == ACCENT_STROKE:
                layer = "operation"
            else:
                raise SystemExit(f"{svg_path.name}: unsupported stroke colour {stroke!r}")

            dasharray = attributes.get("stroke-dasharray")
            target = glyph.object_paths if layer == "object" else glyph.operation_paths

            if dasharray is None:
                glyph.verbatim_paths.append(d)
                target.append(d)
                glyph.dash_counts[layer].append(0)
                continue

            on, off = _parse_dasharray(dasharray)
            runs: List[str] = []
            for subpath in _parse_path_data(d):
                for run in _dash_subpath(_flatten_subpath(subpath), subpath.closed, on, off):
                    runs.append(_format_polyline(run))
            if len(runs) < 2:
                raise SystemExit(
                    f"{svg_path.name}: dashed path produced {len(runs)} dash run(s), expected at least 2"
                )
            target.extend(runs)
            glyph.dash_counts[layer].append(len(runs))
        glyphs.append(glyph)
    return glyphs


# --------------------------------------------------------------------------- #
# Kotlin rendering
# --------------------------------------------------------------------------- #

def _kotlin_escape(value: str) -> str:
    return (
        value.replace("\\", "\\\\")
        .replace('"', '\\"')
        .replace("$", "\\$")
        .replace("\n", "\\n")
        .replace("\r", "\\r")
        .replace("\t", "\\t")
    )


def _render_kotlin(glyphs: List[_Glyph]) -> str:
    lines: List[str] = []
    lines.append("// Generated by tools/design-system/generate_icons.py from docs/super-story/system/icons.")
    lines.append("// DO NOT EDIT BY HAND - re-run python3 tools/design-system/generate_icons.py to regenerate.")
    lines.append("")
    lines.append("package com.clipstudio.core.designsystem.icons")
    lines.append("")
    lines.append("import androidx.compose.runtime.Immutable")
    lines.append("")
    lines.append("/**")
    lines.append(" * One editor glyph, split into the ink (object) layer and the accent (operation) layer.")
    lines.append(" *")
    lines.append(' * @param name name of the source glyph, e.g. "add-footage".')
    lines.append(' * @param spokenName short action name for accessibility, e.g. "Add footage".')
    lines.append(" * @param objectPathData path data drawn in the ink colour.")
    lines.append(" * @param operationPathData path data drawn in the accent colour.")
    lines.append(" */")
    lines.append("@Immutable")
    lines.append("data class StudioGlyph(")
    lines.append("  val name: String,")
    lines.append("  val spokenName: String,")
    lines.append("  val objectPathData: List<String>,")
    lines.append("  val operationPathData: List<String>,")
    lines.append(")")
    lines.append("")
    lines.append("/**")
    lines.append(" * Every editor glyph of the design system, sorted by name.")
    lines.append(" */")
    lines.append("object StudioGlyphs {")
    lines.append("  val all: List<StudioGlyph> = listOf(")
    for glyph in glyphs:
        lines.append("    StudioGlyph(")
        lines.append(f'      name = "{_kotlin_escape(glyph.name)}",')
        lines.append(f'      spokenName = "{_kotlin_escape(glyph.spoken_name)}",')
        lines.append("      objectPathData = listOf(")
        for path in glyph.object_paths:
            lines.append(f'        "{_kotlin_escape(path)}",')
        lines.append("      ),")
        lines.append("      operationPathData = listOf(")
        for path in glyph.operation_paths:
            lines.append(f'        "{_kotlin_escape(path)}",')
        lines.append("      ),")
        lines.append("    ),")
    lines.append("  )")
    lines.append("")
    lines.append("  val byName: Map<String, StudioGlyph> = all.associateBy { it.name }")
    lines.append("")
    lines.append("  operator fun get(name: String): StudioGlyph? = byName[name]")
    lines.append("}")
    lines.append("")
    return "\n".join(lines)


# --------------------------------------------------------------------------- #
# Checks
# --------------------------------------------------------------------------- #

def _kotlin_is_balanced(text: str) -> List[str]:
    """Check bracket balance and string termination, ignoring string contents."""
    problems: List[str] = []
    stack: List[str] = []
    pairs = {")": "(", "]": "[", "}": "{"}
    index = 0
    line = 1
    in_string = False
    in_line_comment = False
    while index < len(text):
        char = text[index]
        if char == "\n":
            line += 1
            in_line_comment = False
            index += 1
            continue
        if in_line_comment:
            index += 1
            continue
        if in_string:
            if char == "\\":
                index += 2
                continue
            if char == '"':
                in_string = False
            index += 1
            continue
        if char == "/" and index + 1 < len(text) and text[index + 1] == "/":
            in_line_comment = True
            index += 2
            continue
        if char == '"':
            in_string = True
            index += 1
            continue
        if char in "([{":
            stack.append(f"{char} at line {line}")
        elif char in ")]}":
            if not stack or stack[-1][0] != pairs[char]:
                problems.append(f"unbalanced '{char}' at line {line}")
            else:
                stack.pop()
        index += 1
    if in_string:
        problems.append("unterminated string literal")
    if stack:
        problems.append(f"unclosed {stack[-1]}")
    return problems


def _check(glyphs: List[_Glyph], rendered: str) -> List[str]:
    problems: List[str] = []

    if len(glyphs) != EXPECTED_GLYPH_COUNT:
        problems.append(f"expected {EXPECTED_GLYPH_COUNT} glyphs, found {len(glyphs)}")

    names = [glyph.name for glyph in glyphs]
    if len(set(names)) != len(names):
        problems.append("duplicate glyph names")
    if names != sorted(names):
        problems.append("glyphs are not sorted by name")

    svg_names = sorted(path.stem for path in ICON_DIR.glob("*.svg"))
    if names != svg_names:
        problems.append("glyph names do not match the SVG file names")

    if not OUTPUT_FILE.exists():
        problems.append(f"{OUTPUT_FILE} does not exist")
        return problems

    actual = OUTPUT_FILE.read_text(encoding="utf-8")
    if actual != rendered:
        problems.append(
            "StudioGlyphs.kt is not byte-identical to a fresh render (re-run the generator)"
        )

    for glyph in glyphs:
        for d in glyph.verbatim_paths:
            if f'"{d}"' not in actual:
                problems.append(f"{glyph.name}: source path {d!r} is not present verbatim")
        for layer, counts in glyph.dash_counts.items():
            for index, count in enumerate(counts):
                if count == 0:
                    continue
                if count < 2:
                    problems.append(f"{glyph.name}: dashed {layer} path {index} has {count} dash run(s)")

    problems.extend(_kotlin_is_balanced(actual))
    return problems


# --------------------------------------------------------------------------- #
# Entry point
# --------------------------------------------------------------------------- #

def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Generate StudioGlyphs.kt from the editor SVG glyphs.")
    parser.add_argument(
        "--check",
        action="store_true",
        help="verify that StudioGlyphs.kt matches the sources instead of writing it",
    )
    args = parser.parse_args(argv)

    if not ICON_DIR.is_dir():
        raise SystemExit(f"icon directory not found: {ICON_DIR}")

    glyphs = _load_glyphs(ICON_DIR)
    rendered = _render_kotlin(glyphs)

    if args.check:
        problems = _check(glyphs, rendered)
        if problems:
            for problem in problems:
                print(f"FAIL: {problem}", file=sys.stderr)
            return 1
        dashed_paths = 0
        dash_runs = 0
        for glyph in glyphs:
            for counts in glyph.dash_counts.values():
                for count in counts:
                    if count > 0:
                        dashed_paths += 1
                        dash_runs += count
        print(
            f"OK: {len(glyphs)} glyphs, {dashed_paths} dashed source path(s) "
            f"expanded into {dash_runs} dash run(s)"
        )
        return 0

    OUTPUT_FILE.parent.mkdir(parents=True, exist_ok=True)
    OUTPUT_FILE.write_text(rendered, encoding="utf-8")
    print(f"Wrote {len(glyphs)} glyphs to {OUTPUT_FILE.relative_to(REPO_ROOT)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
