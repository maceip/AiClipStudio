#!/usr/bin/env python3
"""Packages Human Review Panel as a one-click Claude Desktop `.mcpb` bundle (spec v0.3)
and generates / optionally installs the `claude_desktop_config.json` entry.
"""

from __future__ import annotations

import argparse
import json
import os
import zipfile
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[1]
VENV_PYTHON = REPO_ROOT / ".venv-review" / "bin" / "python"
OUT_MCPB = REPO_ROOT / "docs" / "design-review" / "human-review-panel.mcpb"
OUT_CONFIG_SNIPPET = REPO_ROOT / "tools" / "journey-review" / "claude_desktop_config.snippet.json"


def build_manifest() -> dict:
    return {
        "manifest_version": "0.3",
        "name": "human-review-panel",
        "display_name": "Human Review Panel",
        "version": "1.1.0",
        "description": (
            "Interactive Android Jetpack Compose @Preview visual diff (@zumer/snapdiff + @zumer/snapdom), "
            "on-screen arrow/text annotation, DRAW canvas, and USB / LimRun Android device streaming with Claude Agent SDK."
        ),
        "author": {
            "name": "AiClipStudio",
        },
        "server": {
            "type": "python",
            "entry_point": "server/launch_stdio.py",
            "mcp_config": {
                "command": str(VENV_PYTHON) if VENV_PYTHON.is_file() else "python3",
                "args": [
                    "${__dirname}/server/launch_stdio.py",
                    "--project-dir",
                    "${user_config.android_project_dir}",
                ],
                "env": {
                    "REVIEW_AGENT_BACKEND": "auto",
                    "ANTHROPIC_API_KEY": "${user_config.anthropic_api_key}",
                    "LIM_API_KEY": "${user_config.lim_api_key}",
                },
            },
        },
        "user_config": {
            "android_project_dir": {
                "type": "directory",
                "title": "Android Project Root Directory",
                "description": "Local Android repository containing Jetpack Compose @Preview functions.",
                "default": str(REPO_ROOT),
                "required": False,
            },
            "anthropic_api_key": {
                "type": "string",
                "title": "Anthropic API Key (Optional)",
                "description": "Optional key for dedicated in-panel Claude Agent SDK turns; falls back to Claude CLI or Host Chat if empty.",
                "sensitive": True,
                "required": False,
            },
            "lim_api_key": {
                "type": "string",
                "title": "LimRun Cloud Android API Key (Optional)",
                "description": "Optional LIM_API_KEY for streaming cloud Android 15 phones in the REMOTE tab.",
                "sensitive": True,
                "required": False,
            },
        },
    }


LAUNCH_STDIO_PY = """#!/usr/bin/env python3
import os
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
BUNDLE_ROOT = HERE.parent
REPO_FALLBACK = Path(__file__).resolve()

# Prefer live repo when present on the developer's machine so Gradle/Compose Previews stay hot-linked
LIVE_SERVER_DIR = Path("/Users/mac/AiClipStudio/tools/journey-review")
TARGET_DIR = LIVE_SERVER_DIR if (LIVE_SERVER_DIR / "server.py").is_file() else (BUNDLE_ROOT / "tools" / "journey-review")
sys.path.insert(0, str(TARGET_DIR))

argv = [str(TARGET_DIR / "server.py"), "--mcp-stdio"]
for i, arg in enumerate(sys.argv[1:]):
    if arg == "--project-dir" and i + 2 <= len(sys.argv[1:]):
        val = sys.argv[1:][i + 1]
        if not val or val.startswith("${"):
            continue
    if arg.startswith("${"):
        continue
    argv.append(arg)

sys.argv = argv
import runpy
runpy.run_path(str(TARGET_DIR / "server.py"), run_name="__main__")
"""


def build_mcpb_archive() -> Path:
    manifest = build_manifest()
    OUT_MCPB.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(OUT_MCPB, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("manifest.json", json.dumps(manifest, indent=2))
        zf.writestr("server/launch_stdio.py", LAUNCH_STDIO_PY)
        for py_name in ("server.py", "agent_backends.py", "mcp_app_server.py"):
            src = REPO_ROOT / "tools" / "journey-review" / py_name
            zf.write(src, f"tools/journey-review/{py_name}")
        for rel in (
            "docs/design-review/index.html",
            "docs/design-review/vendor/mcp-inline-bundle.js",
            "docs/design-review/vendor/ext-apps.mjs",
            "docs/design-review/vendor/snapdiff.mjs",
            "docs/design-review/vendor/snapdom.mjs",
            "docs/design-review/vendor/limrun-core.mjs",
            "docs/design-review/vendor/limrun-core-chunk.mjs",
        ):
            fp = REPO_ROOT / rel
            if fp.is_file():
                zf.write(fp, rel)
        screens_dir = REPO_ROOT / "docs" / "design-review" / "screens"
        if screens_dir.is_dir():
            for png in sorted(screens_dir.glob("*.png")):
                zf.write(png, f"docs/design-review/screens/{png.name}")
    return OUT_MCPB


def build_claude_config_entry() -> dict:
    return {
        "command": str(VENV_PYTHON if VENV_PYTHON.is_file() else "python3"),
        "args": [
            str(REPO_ROOT / "tools" / "journey-review" / "server.py"),
            "--mcp-stdio",
            "--project-dir",
            str(REPO_ROOT),
        ],
        "env": {
            "REVIEW_AGENT_BACKEND": "auto",
        },
    }


def main() -> None:
    parser = argparse.ArgumentParser(description="Build Claude Desktop .mcpb bundle and config")
    parser.add_argument(
        "--register-local",
        action="store_true",
        help="Also register human-review-panel in ~/Library/Application Support/Claude/claude_desktop_config.json",
    )
    args = parser.parse_args()

    mcpb_path = build_mcpb_archive()
    snippet = {"mcpServers": {"human-review-panel": build_claude_config_entry()}}
    OUT_CONFIG_SNIPPET.write_text(json.dumps(snippet, indent=2) + "\n", encoding="utf-8")

    print(f"[claude-mcpb] Built {mcpb_path} ({mcpb_path.stat().st_size:,} bytes)")
    print(f"[claude-mcpb] Wrote config snippet -> {OUT_CONFIG_SNIPPET}")

    if args.register_local:
        cfg_path = Path(os.path.expanduser("~/Library/Application Support/Claude/claude_desktop_config.json"))
        cfg_path.parent.mkdir(parents=True, exist_ok=True)
        existing: dict = {}
        if cfg_path.is_file():
            try:
                existing = json.loads(cfg_path.read_text(encoding="utf-8"))
            except Exception:
                existing = {}
        existing.setdefault("mcpServers", {})["human-review-panel"] = build_claude_config_entry()
        cfg_path.write_text(json.dumps(existing, indent=2) + "\n", encoding="utf-8")
        print(f"[claude-mcpb] Registered human-review-panel in {cfg_path}")


if __name__ == "__main__":
    main()
