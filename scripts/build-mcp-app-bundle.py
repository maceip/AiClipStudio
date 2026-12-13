#!/usr/bin/env python3
"""Builds the single-file self-contained MCP App HTML bundle (`docs/design-review/mcp-app.html`)."""

from __future__ import annotations

import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[1]
REVIEW_DIR = REPO_ROOT / "docs" / "design-review"
VENDOR_DIR = REVIEW_DIR / "vendor"

sys.path.insert(0, str(REPO_ROOT / "tools" / "journey-review"))
from mcp_app_server import build_self_contained_mcp_html  # noqa: E402


def rebuild_inline_vendor_js() -> Path:
    esbuild = shutil.which("esbuild") or "/Users/mac/.nvm/versions/node/v24.15.0/bin/esbuild"
    out_path = VENDOR_DIR / "mcp-inline-bundle.js"
    if not Path(esbuild).is_file() and out_path.is_file():
        return out_path

    entry_code = f"""
import * as ExtApps from "{VENDOR_DIR}/ext-apps.mjs";
import * as SnapDiff from "{VENDOR_DIR}/snapdiff.mjs";
import * as SnapDom from "{VENDOR_DIR}/snapdom.mjs";
import * as LimrunCore from "{VENDOR_DIR}/limrun-core.mjs";

window.__mcpExtApps = ExtApps;
window.__zumerSnapPreloaded = {{ snapdiff: SnapDiff, snapdom: SnapDom }};
window.__limrunCorePreloaded = LimrunCore;
"""
    with tempfile.NamedTemporaryFile("w", suffix=".mjs", dir=str(VENDOR_DIR), delete=False) as tf:
        tf.write(entry_code)
        entry_path = Path(tf.name)
    try:
        subprocess.run(
            [esbuild, str(entry_path), "--bundle", "--format=iife", "--minify", f"--outfile={out_path}"],
            check=True,
        )
    finally:
        entry_path.unlink(missing_ok=True)
    return out_path


def main() -> None:
    inline_js = rebuild_inline_vendor_js()
    html = build_self_contained_mcp_html(REVIEW_DIR)
    out_html = REVIEW_DIR / "mcp-app.html"
    out_html.write_text(html, encoding="utf-8")
    print(f"[mcp-app] Built {inline_js.relative_to(REPO_ROOT)} ({inline_js.stat().st_size:,} bytes)")
    print(f"[mcp-app] Built {out_html.relative_to(REPO_ROOT)} ({out_html.stat().st_size:,} bytes)")


if __name__ == "__main__":
    main()
