#!/usr/bin/env python3
"""Generate the Compose design-system tokens from docs/super-story/system/tokens.json.

Usage (from the repository root):

    python3 tools/design-system/generate_tokens.py

The script is deterministic: running it twice produces a byte-identical file.
It writes core/designsystem/src/main/kotlin/com/clipstudio/core/designsystem/theme/StudioTokens.kt
and nothing else. The generated file must not be edited by hand; StudioTokensParityTest fails
when the generated values drift from tokens.json.

tokens.json carries a single palette, which is the dark scheme of the style guide
("Accent on dark, onAccent on chartreuse"). The light scheme is derived here by the rule
documented in LIGHT_RULE below; it is not specified by the style guide.
"""

from __future__ import annotations

import colorsys
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "docs/super-story/system/tokens.json"
TARGET = (
    ROOT
    / "core/designsystem/src/main/kotlin/com/clipstudio/core/designsystem/theme/StudioTokens.kt"
)

LIGHT_RULE = """The style guide and tokens.json define one palette only (the dark scheme). The light scheme is
derived mechanically so that every semantic role keeps its meaning and every WCAG threshold the
style guide states still holds:

* Neutral roles are mirrored. canvas becomes the light base, surface and raised become lighter
  steps above it, ink becomes the dark canvas value, and muted/divider are re-derived.
* outline keeps the token value (it is an interactive edge and already clears 3:1 on both).
* accent, success, warning and error keep their hue and are darkened in HSL lightness steps of
  1% until they reach the contrast the style guide requires against the light canvas
  (3:1 for accent, which is a control; 4.5:1 for the three feedback roles, which carry text).
* onAccent is chosen for the highest contrast against the derived accent.
* scrim is unchanged; a blocked screen stays dark on both schemes.
"""


def parse_hex(value: str) -> tuple[int, int, int, float]:
    raw = value.lstrip("#")
    if len(raw) == 8:
        return int(raw[0:2], 16), int(raw[2:4], 16), int(raw[4:6], 16), int(raw[6:8], 16) / 255.0
    if len(raw) == 6:
        return int(raw[0:2], 16), int(raw[2:4], 16), int(raw[4:6], 16), 1.0
    raise ValueError(f"unsupported colour {value!r}")


def to_hex(rgb: tuple[int, int, int], alpha: float) -> str:
    r, g, b = rgb
    if alpha >= 1.0:
        return f"#{r:02X}{g:02X}{b:02X}"
    return f"#{r:02X}{g:02X}{b:02X}{round(alpha * 255):02X}"


def relative_luminance(rgb: tuple[int, int, int]) -> float:
    def channel(c: int) -> float:
        v = c / 255.0
        return v / 12.92 if v <= 0.04045 else ((v + 0.055) / 1.055) ** 2.4

    r, g, b = rgb
    return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)


def contrast(a: tuple[int, int, int], b: tuple[int, int, int]) -> float:
    la, lb = relative_luminance(a), relative_luminance(b)
    hi, lo = max(la, lb), min(la, lb)
    return (hi + 0.05) / (lo + 0.05)


def darken_until(
    rgb: tuple[int, int, int], background: tuple[int, int, int], target: float
) -> tuple[int, int, int]:
    """Lower HSL lightness in 1% steps until the contrast target is met."""
    h, l, s = colorsys.rgb_to_hls(*(c / 255.0 for c in rgb))
    for step in range(0, 100):
        candidate_l = max(0.0, l - step / 100.0)
        candidate = tuple(
            round(c * 255) for c in colorsys.hls_to_rgb(h, candidate_l, s)
        )
        if contrast(candidate, background) >= target:
            return candidate  # type: ignore[return-value]
    return (0, 0, 0)


def lighten_until(
    rgb: tuple[int, int, int], background: tuple[int, int, int], max_contrast: float
) -> tuple[int, int, int]:
    """Raise HSL lightness in 1% steps until the contrast falls to the ceiling."""
    h, l, s = colorsys.rgb_to_hls(*(c / 255.0 for c in rgb))
    for step in range(0, 100):
        candidate_l = min(1.0, l + step / 100.0)
        candidate = tuple(round(c * 255) for c in colorsys.hls_to_rgb(h, candidate_l, s))
        if contrast(candidate, background) <= max_contrast:
            return candidate  # type: ignore[return-value]
    return (255, 255, 255)


def best_on(rgb: tuple[int, int, int], dark: tuple[int, int, int], light: tuple[int, int, int]):
    return dark if contrast(dark, rgb) >= contrast(light, rgb) else light


def derive_light(dark: dict[str, str]) -> dict[str, str]:
    d = {k: parse_hex(v) for k, v in dark.items()}
    canvas_rgb = tuple(round(c * 0.96) for c in d["ink"][:3])
    surface_rgb = d["ink"][:3]
    raised_rgb = (255, 255, 255)
    # Text roles must clear 4.5:1 on the darker of the two light backgrounds, so derive against canvas.
    muted_rgb = darken_until(d["muted"][:3], canvas_rgb, 4.5)
    divider_rgb = lighten_until(d["divider"][:3], surface_rgb, 1.5)
    accent_rgb = darken_until(d["accent"][:3], canvas_rgb, 3.0)
    pressed_rgb = darken_until(accent_rgb, canvas_rgb, 3.6)
    on_accent_rgb = best_on(accent_rgb, d["canvas"][:3], raised_rgb)
    return {
        "canvas": to_hex(canvas_rgb, 1.0),
        "surface": to_hex(surface_rgb, 1.0),
        "raised": to_hex(raised_rgb, 1.0),
        "ink": to_hex(d["canvas"][:3], 1.0),
        "muted": to_hex(muted_rgb, 1.0),
        "divider": to_hex(divider_rgb, 1.0),
        "outline": dark["outline"],
        "accent": to_hex(accent_rgb, 1.0),
        "pressed": to_hex(pressed_rgb, 1.0),
        "onAccent": to_hex(on_accent_rgb, 1.0),
        "success": to_hex(darken_until(d["success"][:3], canvas_rgb, 4.5), 1.0),
        "warning": to_hex(darken_until(d["warning"][:3], canvas_rgb, 4.5), 1.0),
        "error": to_hex(darken_until(d["error"][:3], canvas_rgb, 4.5), 1.0),
        "scrim": dark["scrim"],
    }


def kotlin_color(value: str) -> str:
    """tokens.json writes #RRGGBB or #RRGGBBAA; Compose wants 0xAARRGGBB."""
    raw = value.lstrip("#").upper()
    if len(raw) == 6:
        return f"Color(0xFF{raw})"
    if len(raw) == 8:
        return f"Color(0x{raw[6:8]}{raw[0:6]})"
    raise ValueError(f"unsupported colour {value!r}")


def camel(name: str) -> str:
    return name[0].lower() + name[1:]


def pascal(name: str) -> str:
    return name[0].upper() + name[1:]


TYPE_ORDER = [
    "question",
    "transcript",
    "title",
    "script",
    "body",
    "action",
    "helper",
    "time",
]


def render(tokens: dict) -> str:
    dark = tokens["color"]
    light = derive_light(dark)
    lines: list[str] = []
    w = lines.append

    w("// Generated by tools/design-system/generate_tokens.py from docs/super-story/system/tokens.json.")
    w("// Do not edit by hand: re-run the generator. StudioTokensParityTest guards the values.")
    w("//")
    w("// The dark scheme is tokens.json verbatim. The light scheme is derived, not specified:")
    for line in LIGHT_RULE.strip().splitlines():
        w(f"// {line}" if line else "//")
    w("")
    w("package com.clipstudio.core.designsystem.theme")
    w("")
    w("import androidx.compose.runtime.Immutable")
    w("import androidx.compose.ui.graphics.Color")
    w("import androidx.compose.ui.text.TextStyle")
    w("import androidx.compose.ui.text.font.FontFamily")
    w("import androidx.compose.ui.text.font.FontWeight")
    w("import androidx.compose.ui.unit.Dp")
    w("import androidx.compose.ui.unit.dp")
    w("import androidx.compose.ui.unit.sp")
    w("")
    w("/** Semantic colour roles, one instance per scheme. */")
    w("@Immutable")
    w("data class StudioColors(")
    for key in dark:
        w(f"  val {camel(key)}: Color,")
    w(")")
    w("")
    w("/** The palette from tokens.json. This is the dark scheme of the style guide. */")
    w("val StudioDarkColors = StudioColors(")
    for key, value in dark.items():
        w(f"  {camel(key)} = {kotlin_color(value)},")
    w(")")
    w("")
    w("/** Derived light scheme. See the header for the derivation rule. */")
    w("val StudioLightColors = StudioColors(")
    for key, value in light.items():
        w(f"  {camel(key)} = {kotlin_color(value)},")
    w(")")
    w("")
    w("/** Typography scale: size / line height in sp, then weight. System sans only. */")
    w("object StudioType {")
    for name in TYPE_ORDER:
        size, line_height, weight = tokens["typeSp"][name]
        w(f"  val {camel(name)} = TextStyle(")
        w("    fontFamily = FontFamily.Default,")
        w(f"    fontSize = {size}.sp,")
        w(f"    lineHeight = {line_height}.sp,")
        w(f"    fontWeight = FontWeight({weight}),")
        if name == "time":
            # The style guide asks for tabular figures on time read-outs.
            w('    fontFeatureSettings = "tnum",')
        w("  )")
    w("}")
    w("")
    w("/** Spacing scale in dp, in the order given by tokens.json. */")
    w("object StudioSpace {")
    for value in tokens["spaceDp"]:
        w(f"  val s{value}: Dp = {value}.dp")
    w("}")
    w("")
    w("object StudioRadius {")
    for key, value in tokens["radiusDp"].items():
        w(f"  val {camel(key)}: Dp = {value}.dp")
    w("}")
    w("")
    w("object StudioSize {")
    for key, value in tokens["sizeDp"].items():
        w(f"  val {camel(key)}: Dp = {value}.dp")
    w("}")
    w("")
    w("object StudioMotion {")
    for key, value in tokens["motionMs"].items():
        w(f"  const val {camel(key)}Ms: Int = {value}")
    w("}")
    w("")
    w("/** Component recipes, resolved from the token references in tokens.json. */")
    w("@Immutable")
    w("data class StudioComponentTokens(")
    w("  val primaryFill: Color,")
    w("  val primaryText: Color,")
    w("  val primaryType: TextStyle,")
    w("  val primaryHeight: Dp,")
    w("  val primaryRadius: Dp,")
    w("  val saveVoiceFill: Color,")
    w("  val saveVoiceText: Color,")
    w("  val saveVoiceMinHeight: Dp,")
    w("  val fieldText: Color,")
    w("  val fieldUnderline: Color,")
    w("  val fieldFocus: Color,")
    w("  val progressTrack: Color,")
    w("  val progressActive: Color,")
    w("  val progressHeight: Dp,")
    w("  val sheetFill: Color,")
    w("  val sheetTopRadius: Dp,")
    w(")")
    w("")
    w("fun studioComponentTokens(colors: StudioColors): StudioComponentTokens = StudioComponentTokens(")
    w("  primaryFill = colors.accent,")
    w("  primaryText = colors.onAccent,")
    w("  primaryType = StudioType.action,")
    w("  primaryHeight = StudioSize.actionMin,")
    w("  primaryRadius = StudioRadius.action,")
    w("  saveVoiceFill = colors.success,")
    w("  saveVoiceText = colors.onAccent,")
    w("  saveVoiceMinHeight = StudioSize.minTarget,")
    w("  fieldText = colors.ink,")
    w("  fieldUnderline = colors.outline,")
    w("  fieldFocus = colors.accent,")
    w("  progressTrack = colors.divider,")
    w("  progressActive = colors.accent,")
    w("  progressHeight = StudioSize.progress,")
    w("  sheetFill = colors.raised,")
    w("  sheetTopRadius = StudioRadius.sheetTop,")
    w(")")
    w("")
    return "\n".join(lines)


def main() -> None:
    tokens = json.loads(SOURCE.read_text(encoding="utf-8"))
    missing = [name for name in TYPE_ORDER if name not in tokens["typeSp"]]
    if missing:
        raise SystemExit(f"tokens.json is missing type styles: {missing}")
    TARGET.parent.mkdir(parents=True, exist_ok=True)
    TARGET.write_text(render(tokens), encoding="utf-8")
    print(f"wrote {TARGET.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
