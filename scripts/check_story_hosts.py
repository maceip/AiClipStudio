#!/usr/bin/env python3
"""Find new public Compose entry functions with no direct production caller.

This checks direct references only. It cannot prove that a button is visible,
a callback is ever fired, or a chain of callers is reachable from launch.
Use alongside NavigationReachabilityTest and device testing.
"""
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[1]
# Existing gaps in docs/super-story/Xiaomi-review.md. Remove as each is connected.
DISCONNECTED = {
    "ClipEditorHost", "FirstRenderHost", "SpeechEditingHost", "SecondRenderHost",
}
NON_PRODUCTION = {"DetourDemoHost", "SettingsScreenContent"}


def main():
    declared, referenced = set(), set()
    for root in [ROOT / "app/src/main", *(ROOT / "feature").glob("*/src/main")]:
        for path in root.rglob("*.kt"):
            if "previews" in path.parts or path.stem.endswith("Previews"):
                continue
            code = re.sub(r'/\*.*?\*/|//[^\n]*', '', path.read_text(), flags=re.S)
            declared.update(re.findall(r'^fun (\w+(?:ScreenContent|Host|Screen))\(', code, re.M))
            referenced.update(re.findall(r'(?<!fun )\b(\w+)\s*\(', code))
            referenced.update(re.findall(r'::(\w+)', code))
    if not {"EditorScreen", "WorkRenderQueueScreen"} <= declared:
        sys.exit("Could not identify active editor and queue. Check source roots.")
    missing = declared - referenced - NON_PRODUCTION
    for name in sorted(missing):
        print("Known gap" if name in DISCONNECTED else "New gap", name)
    if missing - DISCONNECTED:
        sys.exit("Uncalled Story surfaces found. Check wiring before merging.")
    for name in sorted(DISCONNECTED - missing):
        print("Recheck baseline and remove if resolved", name)


if __name__ == "__main__":
    main()
