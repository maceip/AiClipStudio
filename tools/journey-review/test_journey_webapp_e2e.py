"""End-to-end Playwright UI & backend verification for HUMAN REVIEW PANEL (Any Android App + Liquid Glass Tabs + DRAW + Cognizance)."""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import time
import urllib.request
from pathlib import Path

from playwright.sync_api import sync_playwright

REPO_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO_ROOT / "tools" / "journey-review"))
import server as review_server  # noqa: E402

STATE_FILE = REPO_ROOT / "tools" / "journey-review" / "state" / "review_state.json"
TEST_PORT = int(os.environ.get("TEST_JOURNEY_PORT", "8791"))
BASE_URL = f"http://127.0.0.1:{TEST_PORT}"


def wait_for_server(url: str, timeout_s: float = 15.0) -> None:
    deadline = time.time() + timeout_s
    while time.time() < deadline:
        try:
            with urllib.request.urlopen(f"{url}/api/journey", timeout=2) as resp:
                if resp.status == 200:
                    return
        except Exception:
            time.sleep(0.3)
    raise RuntimeError(f"Server at {url} did not start within {timeout_s}s")


def test_universal_android_preview_discovery_works_for_any_android_app() -> None:
    """Proves server.discover_android_project_steps discovers & pairs @Preview composables in arbitrary Android repos."""
    with tempfile.TemporaryDirectory() as tmp:
        proj = Path(tmp) / "SampleNotesApp"
        (proj / "settings.gradle.kts").parent.mkdir(parents=True, exist_ok=True)
        (proj / "settings.gradle.kts").write_text('rootProject.name = "SampleNotesApp"\ninclude(":app")\n', encoding="utf-8")
        kt_dir = proj / "app" / "src" / "main" / "java" / "com" / "example" / "notes"
        kt_dir.mkdir(parents=True, exist_ok=True)
        (kt_dir / "NotePreviews.kt").write_text(
            """package com.example.notes
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview

@Preview(showBackground = true)
@Composable
fun NoteListCurrentPreview() {}

@Preview(showBackground = true)
@Composable
fun NoteListProposedPreview() {}

@Preview
@Composable
fun SettingsStandalonePreview() {}
""",
            encoding="utf-8",
        )
        steps = review_server.discover_android_project_steps(proj)
        assert len(steps) == 2
        assert steps[0]["currentFqn"] == "com.example.notes.NotePreviewsKt.NoteListCurrentPreview"
        assert steps[0]["proposedFqn"] == "com.example.notes.NotePreviewsKt.NoteListProposedPreview"
        assert steps[1]["currentFqn"] == "com.example.notes.NotePreviewsKt.SettingsStandalonePreview"
        assert steps[1]["proposedFqn"] is None


def test_embedded_antigravity_browser_vs_external_browser_detection_and_layout() -> None:
    """Verifies automatic detection of Antigravity embedded browser vs external browser and compact narrow-pane layout."""
    port = TEST_PORT + 1
    url = f"http://127.0.0.1:{port}"
    env = os.environ.copy()
    env["PORT"] = str(port)
    proc = subprocess.Popen(
        [sys.executable, str(REPO_ROOT / "tools" / "journey-review" / "server.py")],
        cwd=str(REPO_ROOT),
        env=env,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
    )
    try:
        wait_for_server(url)
        with sync_playwright() as p:
            browser = p.chromium.launch(headless=True)

            # A) User's own external browser (e.g. Safari/Chrome at 1280x960)
            ext_ctx = browser.new_context(
                viewport={"width": 1280, "height": 960},
                user_agent="Mozilla/5.0 (Macintosh; Intel Mac OS X 14_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Safari/605.1.15",
            )
            ext_page = ext_ctx.new_page()
            ext_page.goto(url, wait_until="networkidle")
            ext_metrics = ext_page.evaluate(
                """() => {
                    const root = document.documentElement;
                    const paneInner = document.querySelector('#viewsPane .pane-inner');
                    const belowGrid = document.querySelector('.below-pair-grid');
                    return {
                      host: root.dataset.browserHost,
                      paneMode: root.dataset.paneMode,
                      padLeft: getComputedStyle(paneInner).paddingLeft,
                      belowCols: getComputedStyle(belowGrid).gridTemplateColumns.split(' ').length,
                      overflow: root.scrollWidth - window.innerWidth,
                    };
                }"""
            )
            assert ext_metrics["host"] == "external", f"Expected external browser detection: {ext_metrics}"
            assert ext_metrics["paneMode"] == "diff"
            assert ext_metrics["padLeft"] == "20px"
            assert ext_metrics["belowCols"] == 2
            assert ext_metrics["overflow"] <= 0
            ext_ctx.close()

            # B) Antigravity embedded side-pane browser (narrow 490x860 horizontal space, Electron/Antigravity UA)
            emb_ctx = browser.new_context(
                viewport={"width": 490, "height": 860},
                user_agent="Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Antigravity/2.0.0 Chrome/134.0.6998.89 Electron/35.0.2 Safari/537.36",
            )
            emb_page = emb_ctx.new_page()
            emb_page.goto(url, wait_until="networkidle")
            emb_metrics = emb_page.evaluate(
                """() => {
                    const root = document.documentElement;
                    const h1 = document.getElementById('panelTitle');
                    const paneInner = document.querySelector('#viewsPane .pane-inner');
                    const diffPaneRect = document.querySelector('.render-pane.snapdiff-pane').getBoundingClientRect();
                    const diffStageRect = document.querySelector('.render-pane.snapdiff-pane .snapdiff-stage').getBoundingClientRect();
                    const diffBarRect = document.querySelector('.render-pane.snapdiff-pane .pane-bar').getBoundingClientRect();
                    const curPaneCs = getComputedStyle(document.querySelector('.render-pane.current-pane'));
                    const belowGrid = document.querySelector('.below-pair-grid');
                    return {
                      host: root.dataset.browserHost,
                      paneMode: root.dataset.paneMode,
                      padLeft: getComputedStyle(paneInner).paddingLeft,
                      titleHeight: h1.getBoundingClientRect().height,
                      diffWidth: diffPaneRect.width,
                      stageWidth: diffStageRect.width,
                      barBelowStage: diffBarRect.top >= diffStageRect.bottom - 2,
                      curHiddenInDiffMode: curPaneCs.opacity === '0' && curPaneCs.pointerEvents === 'none',
                      belowCols: getComputedStyle(belowGrid).gridTemplateColumns.split(' ').length,
                      overflow: root.scrollWidth - window.innerWidth,
                    };
                }"""
            )
            assert emb_metrics["host"] == "antigravity", f"Expected antigravity embedded detection: {emb_metrics}"
            assert emb_metrics["paneMode"] == "diff", f"Default mode must be Unified SnapDiff visual diff: {emb_metrics}"
            assert emb_metrics["padLeft"] == "8px", f"Expected reclaimed 8px gutters in embedded mode: {emb_metrics}"
            assert emb_metrics["titleHeight"] < 30, f"Title must remain 1 line in narrow embedded pane: {emb_metrics}"
            assert (
                emb_metrics["diffWidth"] >= 280
                and (emb_metrics["diffWidth"] - emb_metrics["stageWidth"]) <= 18
                and emb_metrics["barBelowStage"]
                and emb_metrics["curHiddenInDiffMode"]
            ), f"Expected condensed unified SnapDiff frame with bottom control bar: {emb_metrics}"
            assert emb_metrics["belowCols"] == 1, f"Below-pair cards must stack 1fr in narrow embedded browser: {emb_metrics}"
            assert emb_metrics["overflow"] <= 0, f"Zero horizontal overflow allowed in embedded browser: {emb_metrics}"

            # Switch unified SnapDiff card modes (Diff -> Wipe -> Proposed -> Current) & toggle optional 2-Up pair
            emb_page.locator('[data-diff-tabs="01_first_load"] button[data-diff-mode="slider"]').click()
            assert emb_page.locator('[data-wipe-wrap="01_first_load"]').is_visible()
            emb_page.locator('[data-diff-tabs="01_first_load"] button[data-diff-mode="current"]').click()
            assert emb_page.locator('[data-solo-img="01_first_load"]').is_visible()
            emb_page.locator('[data-diff-tabs="01_first_load"] button[data-diff-mode="diff"]').click()
            assert emb_page.locator('[data-diff-canvas="01_first_load"]').is_visible()

            emb_page.locator("#paneModeBtn").click()
            assert emb_page.evaluate("document.documentElement.dataset.paneMode") == "pair"
            assert emb_page.locator(".render-pane.current-pane").first.is_visible()
            assert emb_page.locator(".render-pane.proposed-pane").first.is_visible()
            emb_page.locator("#paneModeBtn").click()
            assert emb_page.evaluate("document.documentElement.dataset.paneMode") == "diff"

            # Check DRAW tab in narrow embedded browser has zero horizontal overflow & unclipped upward color pop-up
            emb_page.locator('#bottomGlassDock button[data-main-tab="draw"]').click()
            emb_page.wait_for_timeout(420)
            emb_page.locator("#drawColorTrigger").click()
            draw_overflow = emb_page.evaluate("document.documentElement.scrollWidth - window.innerWidth")
            assert draw_overflow <= 0

            # C) Ultra-narrow embedded split (< 410px, e.g. 375x800) defaults cleanly to Unified SnapDiff without overflow
            micro_page = emb_ctx.new_page()
            micro_page.set_viewport_size({"width": 375, "height": 800})
            micro_page.goto(url, wait_until="networkidle")
            micro_metrics = micro_page.evaluate(
                """() => ({
                    host: document.documentElement.dataset.browserHost,
                    tier: document.documentElement.dataset.paneTier,
                    paneMode: document.documentElement.dataset.paneMode,
                    cogLabelDisplay: getComputedStyle(document.getElementById('cognizanceHeadline')).display,
                    overflow: document.documentElement.scrollWidth - window.innerWidth,
                })"""
            )
            assert micro_metrics == {
                "host": "antigravity",
                "tier": "micro",
                "paneMode": "diff",
                "cogLabelDisplay": "none",
                "overflow": 0,
            }, f"Unexpected micro embedded layout metrics: {micro_metrics}"

            emb_ctx.close()
            browser.close()
    finally:
        proc.terminate()
        try:
            proc.wait(timeout=5)
        except subprocess.TimeoutExpired:
            proc.kill()


def test_sidecar_plugin_launcher_host_theme_sync_and_remote_usb_limrun_tab() -> None:
    """Verifies the installed Antigravity sidecar launcher, live host theme color matching, and REMOTE USB/LimRun tab."""
    port = TEST_PORT + 2
    url = f"http://127.0.0.1:{port}"
    launcher = Path(os.path.expanduser("~/.gemini/config/plugins/human-review-panel/sidecars/panel/launch.mjs"))
    assert launcher.is_file(), f"Expected installed plugin sidecar launcher at {launcher}"

    rt_file = Path(os.path.expanduser("~/.gemini/config/plugins/human-review-panel/runtime.json"))
    saved_rt = rt_file.read_text(encoding="utf-8") if rt_file.is_file() else None
    env = os.environ.copy()
    env["ANTIGRAVITY_SIDECAR_WEB_PORT"] = str(port)
    proc = subprocess.Popen(
        ["node", str(launcher)],
        cwd=str(launcher.parent),
        env=env,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
    )
    try:
        wait_for_server(url)
        preload_js = urllib.request.urlopen(f"{url}/preload.js", timeout=3).read().decode("utf-8")
        assert "window.sidecar" in preload_js or "standalone" in preload_js

        with sync_playwright() as p:
            browser = p.chromium.launch(headless=True)
            ctx = browser.new_context(viewport={"width": 480, "height": 860})
            page = ctx.new_page()
            page.goto(url, wait_until="networkidle")

            # 1. Sidecar mode automatically forces antigravity side-panel layout without browser UA hacks
            assert page.evaluate("document.documentElement.dataset.browserHost") == "antigravity"

            # Wait for bootstrap() to finish hydrating initial state before testing live host theme-change postMessages
            page.wait_for_function("Boolean(document.querySelector('[data-diff-canvas=\"01_first_load\"]'))", timeout=10_000)

            # 1b. Cold load dynamically reads live customThemeSeeds from ~/.gemini/config/config.json (zero hardcoded theme!)
            api_theme = json.loads(urllib.request.urlopen(f"{url}/api/theme", timeout=3).read().decode("utf-8"))
            if api_theme.get("source") == "antigravity_config_json" and api_theme.get("cssVariables", {}).get("--background"):
                expected_hex = api_theme["cssVariables"]["--background"].lstrip("#")
                exp_rgb = f"rgb({int(expected_hex[0:2], 16)}, {int(expected_hex[2:4], 16)}, {int(expected_hex[4:6], 16)})"
                actual_cold_bg = page.evaluate("getComputedStyle(document.body).backgroundColor")
                assert actual_cold_bg == exp_rgb, f"Expected live ~/.gemini/config/config.json theme {exp_rgb}, got {actual_cold_bg}"

            # 2. Live Antigravity host theme-change postMessage updates colors & light/dark polarity immediately
            page.evaluate(
                """() => {
                    window.postMessage({
                      type: 'theme-change',
                      payload: {
                        cssVariables: {
                          '--background': '#f5f7fa',
                          '--foreground': '#1b1f24',
                          '--card': '#ffffff',
                          '--vscode-widget-border': '#d0d7de',
                          '--primary': '#2563eb',
                          '--primary-foreground': '#ffffff',
                        }
                      }
                    }, '*');
                }"""
            )
            page.wait_for_timeout(150)
            light_theme = page.evaluate(
                """() => ({
                    theme: document.documentElement.dataset.theme,
                    bg: getComputedStyle(document.body).backgroundColor,
                    fg: getComputedStyle(document.body).color,
                    btnBg: getComputedStyle(document.querySelector('button.btn-primary')).backgroundColor,
                })"""
            )
            assert light_theme["theme"] == "light", f"Expected light theme polarity: {light_theme}"
            assert light_theme["bg"] == "rgb(245, 247, 250)", f"Expected Antigravity light background: {light_theme}"
            assert light_theme["btnBg"] == "rgb(37, 99, 235)", f"Expected Antigravity primary button accent: {light_theme}"

            # Switch to Everforest Dark WITH Antigravity's exact --muted: rgb(255 255 255 / 0.068) collision token!
            page.evaluate(
                """() => {
                    window.postMessage({
                      type: 'theme-change',
                      payload: {
                        cssVariables: {
                          '--background': '#2d353b',
                          '--foreground': '#d3c6aa',
                          '--card': 'color-mix(in srgb, #ffffff 6.6%, #2d353b)',
                          '--muted': 'rgb(255 255 255 / 0.068)',
                          '--muted-foreground': 'color-mix(in srgb, #d3c6aa 65%, #2d353b)',
                          '--vscode-widget-border': 'rgb(255 255 255 / 0.11)',
                          '--primary': '#a7c080',
                          '--primary-foreground': '#232a2e',
                        }
                      }
                    }, '*');
                }"""
            )
            page.wait_for_timeout(140)
            assert page.evaluate("document.documentElement.dataset.theme") == "dark"

            # Verify --muted surface token never dims icons/text, see-through Liquid Glass transparency, jump dropdown, & sidecar PNGs!
            page.wait_for_function(
                """() => {
                    const imgs = Array.from(document.querySelectorAll('#viewsPane img.preview-img'));
                    return imgs.length === 24 && imgs.every(i => i.complete && i.naturalWidth > 200);
                }""",
                timeout=15_000,
            )
            views_sidecar_check = page.evaluate(
                r"""() => {
                    const parseAlpha = (csStr) => {
                      if (!csStr || csStr === 'transparent') return 0;
                      const slash = /\/\s*([\d.]+)\s*\)/.exec(csStr);
                      if (slash) return Number(slash[1]);
                      const rgba = /rgba\([^,]+,[^,]+,[^,]+,\s*([\d.]+)\)/.exec(csStr);
                      return rgba ? Number(rgba[1]) : 1;
                    };
                    const drawTabColor = getComputedStyle(document.querySelector('#bottomGlassDock button[data-main-tab="draw"]')).color;
                    const jumpTrig = document.getElementById('stepJumpTrigger');
                    const jumpCs = getComputedStyle(jumpTrig);
                    const rail = document.getElementById('viewsFloatingToolRail');
                    const railCs = getComputedStyle(rail);
                    const railRect = rail.getBoundingClientRect();
                    const dock = document.getElementById('bottomGlassDock');
                    const dockCs = getComputedStyle(dock);
                    const h1 = document.getElementById('panelTitle');
                    const imgs = Array.from(document.querySelectorAll('#viewsPane img.preview-img'));
                    return {
                      drawTabColor,
                      hasPrevBtn: Boolean(document.getElementById('prevStepBtn')),
                      hasNextBtn: Boolean(document.getElementById('nextStepBtn')),
                      hasToggleSingleBtn: Boolean(document.getElementById('toggleAllStepsBtn')),
                      hasOldStepTabs: Boolean(document.getElementById('stepJumpTabs')),
                      jumpLabel: document.getElementById('stepJumpCurrentLabel').textContent.trim(),
                      jumpMenuCount: document.querySelectorAll('#stepJumpMenu button[data-step-jump]').length,
                      jumpBlur: jumpCs.backdropFilter || jumpCs.webkitBackdropFilter || '',
                      railPos: railCs.position,
                      railRightGap: window.innerWidth - railRect.right,
                      railBlur: railCs.backdropFilter || railCs.webkitBackdropFilter || '',
                      railBgAlpha: parseAlpha(railCs.backgroundColor),
                      dockBlur: dockCs.backdropFilter || dockCs.webkitBackdropFilter || '',
                      dockBgAlpha: parseAlpha(dockCs.backgroundColor),
                      stopText: document.getElementById('cancelAgentBtn').textContent.trim(),
                      titleClipped: h1.scrollWidth > h1.clientWidth,
                      titleCenterOffsetPx: Math.abs((h1.getBoundingClientRect().left + h1.getBoundingClientRect().width / 2) - (window.innerWidth / 2)),
                      hasStepHeaderRow: Boolean(document.querySelector('#viewsPane .step-header')),
                      snapPaneW: document.querySelector('section#step_01_first_load .render-pane.snapdiff-pane').getBoundingClientRect().width,
                      snapStageW: document.querySelector('section#step_01_first_load .snapdiff-stage').getBoundingClientRect().width,
                      snapStageH: document.querySelector('section#step_01_first_load .snapdiff-stage').getBoundingClientRect().height,
                      snapStageBottom: document.querySelector('section#step_01_first_load .snapdiff-stage').getBoundingClientRect().bottom,
                      snapBarTop: document.querySelector('section#step_01_first_load .render-pane.snapdiff-pane .pane-bar').getBoundingClientRect().top,
                      viewportH: window.innerHeight,
                      headerH: document.querySelector('header.app-header').getBoundingClientRect().height,
                      hasOldViewsToolbar: Boolean(document.querySelector('#viewsPane .anno-toolbar')),
                      allImgsLoaded: imgs.length === 24 && imgs.every(i => i.complete && i.naturalWidth > 200),
                      usesDataUrlInSidecar: imgs.every(i => i.src.startsWith('data:image/')),
                    };
                }"""
            )
            assert "0.068" not in views_sidecar_check["drawTabColor"], f"--muted collision leaked into text color: {views_sidecar_check}"
            assert not views_sidecar_check["hasPrevBtn"] and not views_sidecar_check["hasNextBtn"], "← / → arrows must be removed"
            assert not views_sidecar_check["hasToggleSingleBtn"] and not views_sidecar_check["hasOldStepTabs"], (
                "Old horizontal step tabs and 'Single' toggle must be removed"
            )
            assert views_sidecar_check["jumpLabel"] == "1. First Load" and views_sidecar_check["jumpMenuCount"] == 12
            assert "blur" in views_sidecar_check["jumpBlur"]
            assert views_sidecar_check["railPos"] == "fixed" and views_sidecar_check["railRightGap"] <= 16
            assert "blur" in views_sidecar_check["railBlur"] and views_sidecar_check["railBgAlpha"] <= 0.35, (
                f"Sliding vertical tool rail must be see-through Liquid Glass (alpha <= 0.35): {views_sidecar_check}"
            )
            assert "blur" in views_sidecar_check["dockBlur"] and views_sidecar_check["dockBgAlpha"] <= 0.35, (
                f"Bottom app bar must be see-through Liquid Glass (alpha <= 0.35): {views_sidecar_check}"
            )
            assert views_sidecar_check["stopText"] == "" and not views_sidecar_check["titleClipped"], (
                f"Stop button must be icon-only and HUMAN REVIEW PANEL title must not truncate: {views_sidecar_check}"
            )
            assert views_sidecar_check["titleCenterOffsetPx"] <= 4.0, (
                f"HUMAN REVIEW PANEL must be centered at the top of the side panel title bar: {views_sidecar_check}"
            )
            assert not views_sidecar_check["hasStepHeaderRow"], "Redundant per-screen .step-header title row must be removed"
            assert views_sidecar_check["snapStageH"] <= (views_sidecar_check["viewportH"] - views_sidecar_check["headerH"] - 60), (
                f"Phone stage must fit cleanly inside viewport height without overflowing screen: {views_sidecar_check}"
            )
            assert (views_sidecar_check["snapPaneW"] - views_sidecar_check["snapStageW"]) <= 18, (
                f"Outer view frame must condense snugly around the phone stage without wide empty shoulders: {views_sidecar_check}"
            )
            assert views_sidecar_check["snapBarTop"] >= (views_sidecar_check["snapStageBottom"] - 2), (
                f"View control bar (Diff/Wipe/Proposed/Current % Δ Undo Clear) must sit at the BOTTOM of each frame: {views_sidecar_check}"
            )
            assert not views_sidecar_check["hasOldViewsToolbar"], "Horizontal #viewsPane .anno-toolbar must be removed"
            assert views_sidecar_check["allImgsLoaded"] and views_sidecar_check["usesDataUrlInSidecar"], (
                f"Sidecar preview images must hydrate via window.sidecar.fetch data URLs without breaking: {views_sidecar_check}"
            )

            # 2b. Verify T (Add text) tool places & edits text labels via inline on-stage input WITHOUT blocked Electron window.prompt!
            native_dialogs: list[str] = []
            page.on("dialog", lambda d: (native_dialogs.append(d.type), d.dismiss()))
            page.locator('#annoToolTabs button[data-tool="text"]').click()
            s1_stage = page.locator("section#step_01_first_load .snapdiff-stage")
            s1_box = s1_stage.bounding_box()
            assert s1_box is not None
            page.mouse.click(s1_box["x"] + s1_box["width"] * 0.34, s1_box["y"] + s1_box["height"] * 0.42)
            inline_editor = s1_stage.locator("form.inline-stage-text-editor input")
            inline_editor.wait_for(state="visible", timeout=3_000)
            inline_editor.fill("Tighten top spacing")
            inline_editor.press("Enter")
            page.wait_for_timeout(200)
            assert native_dialogs == [], f"Text tool must never rely on blocked native prompt() dialogs in Electron sidecar: {native_dialogs}"
            placed_svg_texts = [t.strip() for t in s1_stage.locator("svg.anno-svg text").all_text_contents()]
            assert "Tighten top spacing" in placed_svg_texts, f"Expected placed SVG text label on view, got: {placed_svg_texts}"
            page.locator('[data-diff-undo="01_first_load"]').click()
            page.wait_for_timeout(150)
            after_undo_texts = [t.strip() for t in s1_stage.locator("svg.anno-svg text").all_text_contents()]
            assert "Tighten top spacing" not in after_undo_texts
            page.locator('#annoToolTabs button[data-tool="arrow"]').click()

            # 2c. Verify @zumer/snapdiff v0.3.1 + @zumer/snapdom v3.7.1 engine computed live pixel diff canvas & DOM capture!
            page.wait_for_function(
                """() => {
                    const c1 = document.querySelector('[data-diff-canvas="01_first_load"]');
                    const c6 = document.querySelector('[data-diff-canvas="06_talking_avatar"]');
                    const st6 = document.querySelector('[data-diff-stat="06_talking_avatar"]');
                    return window.__zumerSnap && c1 && c1.width > 200 && c6 && c6.width > 200 && st6 && st6.textContent.includes('Δ');
                }""",
                timeout=12_000,
            )
            zumer_metrics = page.evaluate(
                """async () => {
                    const eng = window.__zumerSnap;
                    const diffC = document.querySelector('[data-diff-canvas="06_talking_avatar"]');
                    const stat01 = document.querySelector('[data-diff-stat="01_first_load"]').textContent.trim();
                    const stat06 = document.querySelector('[data-diff-stat="06_talking_avatar"]').textContent.trim();
                    const snapStage = document.querySelector('section#step_06_talking_avatar .snapdiff-stage');
                    const domCapture = await eng.snapdom(snapStage, { dpr: 1, scale: 1, invalidate: true });
                    const domCanvas = await domCapture.toCanvas({ canvas: null });
                    return {
                      versions: eng.versions,
                      hasDiffCanvasFn: typeof eng.diffCanvas === 'function',
                      hasSnapdomFn: typeof eng.snapdom === 'function',
                      hasRunner: Boolean(eng.runner && typeof eng.runner.run === 'function'),
                      diffCanvasW: diffC.width,
                      diffCanvasH: diffC.height,
                      stat01,
                      stat06,
                      domCaptureW: domCanvas.width,
                      domCaptureH: domCanvas.height,
                    };
                }"""
            )
            assert zumer_metrics["versions"] == {"snapdiff": "0.3.1", "snapdom": "3.7.1"}, f"Unexpected @zumer versions: {zumer_metrics}"
            assert zumer_metrics["hasDiffCanvasFn"] and zumer_metrics["hasSnapdomFn"] and zumer_metrics["hasRunner"]
            assert zumer_metrics["diffCanvasW"] > 200 and "Δ" in zumer_metrics["stat01"]
            assert "Δ" in zumer_metrics["stat06"] and zumer_metrics["stat06"] != "0% Δ", (
                f"Expected @zumer/snapdiff to detect real visual delta on Step 6: {zumer_metrics}"
            )
            assert zumer_metrics["domCaptureW"] > 200 and zumer_metrics["domCaptureH"] > 400

            # 3. Verify unified morphing see-through Liquid Glass dock uses 3 icons (zero text labels) & vendored @limrun/ui core
            assert page.locator("#remoteTextForm").count() == 0, "Detached #remoteTextForm must be merged into #bottomGlassDock"
            assert page.locator("#drawCommentForm").count() == 0, "Detached #drawCommentForm must be merged into #bottomGlassDock"
            dock_icons = page.evaluate(
                """() => Array.from(document.querySelectorAll('#bottomGlassDock button[data-main-tab]')).map(b => ({
                    tab: b.dataset.mainTab,
                    text: b.textContent.trim(),
                    svgCount: b.querySelectorAll('svg').length,
                    aria: b.getAttribute('aria-label'),
                }))"""
            )
            assert dock_icons == [
                {"tab": "views", "text": "", "svgCount": 1, "aria": "Views"},
                {"tab": "draw", "text": "", "svgCount": 1, "aria": "Draw"},
                {"tab": "remote", "text": "", "svgCount": 1, "aria": "Remote"},
            ], f"Bottom Liquid Glass dock must use 3 icon-only tabs: {dock_icons}"
            assert page.evaluate("document.getElementById('bottomGlassDock').dataset.composer") == "closed"
            has_limrun_fn = page.evaluate(
                "import('./vendor/limrun-core.mjs').then(m => typeof m.createDeviceStream === 'function')"
            )
            assert has_limrun_fn is True

            # Slide to REMOTE tab & verify expanded zero-pillarbox feed + unified morphing composer enter/exit
            page.locator('#bottomGlassDock button[data-main-tab="remote"]').click()
            page.wait_for_timeout(500)
            assert page.evaluate("document.getElementById('viewportTrack').classList.contains('tab-remote')")

            dev_resp = json.loads(urllib.request.urlopen(f"{url}/api/remote/devices", timeout=6).read().decode("utf-8"))
            for d in dev_resp.get("usbDevices", []):
                assert not str(d.get("serial", "")).startswith("emulator-"), "Law 4: local emulators must never appear!"
            if dev_resp.get("limrunConfigured"):
                assert page.locator("#createLimrunBtn").is_visible()

            if any(d.get("online") for d in dev_resp.get("usbDevices", [])):
                # Wait for real live frame from connected physical USB phone (either WebCodecs canvas or ADB fallback img)
                deadline = time.time() + 12.0
                got_live_frame = False
                while time.time() < deadline:
                    got_live_frame = page.evaluate(
                        """() => {
                            const c = document.getElementById('usbMirrorCanvas');
                            const img = document.getElementById('usbFallbackImg');
                            return (c.classList.contains('visible') && c.width > 0 && c.height > 0) ||
                                   (img.classList.contains('visible') && img.naturalWidth > 0);
                        }"""
                    )
                    if got_live_frame:
                        break
                    page.wait_for_timeout(300)
                assert got_live_frame, "Expected real live frame rendered from connected physical USB Android phone!"

                stage_metrics = page.evaluate(
                    """() => {
                        const st = document.getElementById('remoteStage').getBoundingClientRect();
                        const rail = document.getElementById('remoteToolbar').getBoundingClientRect();
                        const dock = document.getElementById('bottomGlassDock').getBoundingClientRect();
                        const c = document.getElementById('usbMirrorCanvas');
                        const img = document.getElementById('usbFallbackImg');
                        const streamAspect = (c.classList.contains('visible') && c.width > 0)
                          ? (c.width / c.height)
                          : ((img.naturalWidth || 1344) / (img.naturalHeight || 2992));
                        return {
                          stageW: st.width,
                          stageH: st.height,
                          stageAspect: st.width / st.height,
                          streamAspect,
                          railConsumesVerticalBelow: rail.top >= st.bottom - 4,
                          dockRestH: dock.height,
                        };
                    }"""
                )
                if stage_metrics["streamAspect"] <= 1.0:
                    assert stage_metrics["stageH"] >= 660, f"Portrait REMOTE feed must expand vertically (>=660px): {stage_metrics}"
                    assert not stage_metrics["railConsumesVerticalBelow"], (
                        f"Hardware key rail must dock vertically beside/over portrait stage: {stage_metrics}"
                    )
                else:
                    assert stage_metrics["stageW"] >= 455, f"Landscape REMOTE feed must expand horizontally (>=455px): {stage_metrics}"
                assert abs(stage_metrics["stageAspect"] - stage_metrics["streamAspect"]) < 0.025, (
                    f"REMOTE stage must match stream aspect 1:1 with zero black pillarbox bars: {stage_metrics}"
                )
                assert stage_metrics["dockRestH"] <= 38, f"Dock at rest must be a slim pill (<=38px): {stage_metrics}"

            # Test Morphing Pill -> Antigravity-style Composer Card on Enter (click ⌨) and Exit (Esc + Enter)
            toggle_btn = page.locator("#dockComposerToggleBtn")
            assert toggle_btn.is_visible()
            toggle_btn.click()
            page.wait_for_timeout(300)
            open_metrics = page.evaluate(
                """() => {
                    const dock = document.getElementById('bottomGlassDock');
                    const dr = dock.getBoundingClientRect();
                    const sendBtn = document.getElementById('dockComposerSendBtn');
                    const sendCs = getComputedStyle(sendBtn);
                    const sr = sendBtn.getBoundingClientRect();
                    return {
                      state: dock.dataset.composer,
                      width: dr.width,
                      height: dr.height,
                      focusedId: document.activeElement ? document.activeElement.id : '',
                      sendRadius: sendCs.borderRadius,
                      isCircleBtn: Math.abs(sr.width - sr.height) <= 1 && sr.width >= 24,
                    };
                }"""
            )
            assert open_metrics["state"] == "open", f"Expected composer morphed open: {open_metrics}"
            assert open_metrics["width"] >= 400 and open_metrics["height"] >= 68, f"Expected expanded composer card: {open_metrics}"
            assert open_metrics["focusedId"] == "dockComposerInput", f"Expected auto-focused composer input: {open_metrics}"
            assert open_metrics["sendRadius"] == "50%" and open_metrics["isCircleBtn"], f"Expected circular send button: {open_metrics}"

            # Exit via Escape collapses back into slim pill
            page.keyboard.press("Escape")
            page.wait_for_timeout(300)
            assert page.evaluate("document.getElementById('bottomGlassDock').dataset.composer") == "closed"
            assert page.evaluate("document.getElementById('bottomGlassDock').getBoundingClientRect().height") <= 38

            # Enter again & submit empty/Enter collapses back cleanly
            toggle_btn.click()
            page.wait_for_timeout(260)
            assert page.evaluate("document.getElementById('bottomGlassDock').dataset.composer") == "open"
            page.keyboard.press("Enter")
            page.wait_for_timeout(300)
            assert page.evaluate("document.getElementById('bottomGlassDock').dataset.composer") == "closed"

            ctx.close()
            browser.close()
    finally:
        proc.terminate()
        try:
            proc.wait(timeout=5)
        except subprocess.TimeoutExpired:
            proc.kill()
        if saved_rt is not None:
            rt_file.write_text(saved_rt, encoding="utf-8")


def test_human_review_panel_ui_draw_tab_cognizance_and_antigravity_sdk() -> None:
    env = os.environ.copy()
    env["PORT"] = str(TEST_PORT)
    proc = subprocess.Popen(
        [sys.executable, str(REPO_ROOT / "tools" / "journey-review" / "server.py")],
        cwd=str(REPO_ROOT),
        env=env,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
    )
    try:
        wait_for_server(BASE_URL)
        urllib.request.urlopen(
            urllib.request.Request(
                f"{BASE_URL}/api/draw",
                data=b'{"items":[]}',
                headers={"Content-Type": "application/json"},
                method="PUT",
            ),
            timeout=5,
        ).read()

        with sync_playwright() as p:
            browser = p.chromium.launch(headless=True)
            context = browser.new_context(viewport={"width": 1280, "height": 960})
            page = context.new_page()

            page.goto(BASE_URL, wait_until="networkidle")

            # 1. Verify single-line Goldman title "HUMAN REVIEW PANEL", Inter body font, and removed clutter buttons
            title_info = page.evaluate(
                """() => {
                    const h1 = document.getElementById('panelTitle');
                    const r = h1.getBoundingClientRect();
                    const cs = getComputedStyle(h1);
                    const bodyCs = getComputedStyle(document.body);
                    return {
                      text: h1.textContent.trim(),
                      height: r.height,
                      whiteSpace: cs.whiteSpace,
                      titleFont: cs.fontFamily,
                      bodyFont: bodyCs.fontFamily,
                    };
                }"""
            )
            assert title_info["text"] == "HUMAN REVIEW PANEL"
            assert title_info["whiteSpace"] == "nowrap" and title_info["height"] < 38, f"Title must be 1 line: {title_info}"
            assert "Goldman" in title_info["titleFont"], f"Title must use Goldman font: {title_info}"
            assert "Inter" in title_info["bodyFont"] and "JetBrains" not in title_info["bodyFont"], f"Body must use Inter: {title_info}"

            assert page.locator("#rerenderBtn").count() == 0
            assert page.locator("#copyAllBtn").count() == 0
            assert page.locator("#downloadJsonBtn").count() == 0

            # 2. Verify icon-only annotation tools (arrow, T, position cross) + single-color upward pop-up
            for tool_name in ("arrow", "text", "move"):
                btn = page.locator(f'#annoToolTabs button[data-tool="{tool_name}"]')
                assert btn.inner_text().strip() == "", f"Tool {tool_name} must be icon-only"
                assert btn.locator("svg").count() == 1

            page.locator("#activeColorTrigger").click()
            pop_metrics = page.evaluate(
                """() => {
                    const trig = document.getElementById('activeColorTrigger').getBoundingClientRect();
                    const pop = document.getElementById('colorPalette');
                    const popRect = pop.getBoundingClientRect();
                    return {
                      isOpen: pop.classList.contains('open'),
                      popBottom: popRect.bottom,
                      popTop: popRect.top,
                      trigTop: trig.top,
                    };
                }"""
            )
            assert pop_metrics["isOpen"], "Color palette must open on click"
            assert pop_metrics["popBottom"] <= pop_metrics["trigTop"] + 2, f"Color palette must pop UPWARD: {pop_metrics}"
            assert pop_metrics["popTop"] >= 0, f"Upward color palette must not clip off top of viewport: {pop_metrics}"
            page.locator('#colorPalette .color-dot[data-color="#FF5E5B"]').click()

            # 3. Verify all 24 Compose Previews load cleanly in continuous scroll & jump dropdown scrolls to Step 6
            page.wait_for_function(
                """() => {
                    const imgs = Array.from(document.querySelectorAll('section.step-section img.preview-img'));
                    return imgs.length === 24 && imgs.every(i => i.complete && i.naturalWidth > 200);
                }""",
                timeout=15_000,
            )
            page.locator("#stepJumpTrigger").click()
            page.locator('#stepJumpMenu button[data-step-jump="06_talking_avatar"]').click()
            page.wait_for_timeout(300)
            assert page.locator("#stepJumpCurrentLabel").inner_text().strip().startswith("6.")

            band_metrics = page.evaluate(
                """() => {
                    const box = document.querySelector('section#step_06_talking_avatar .fix-box');
                    const band = box.querySelector('.fix-box-bottom-band');
                    const btn = band.querySelector('button[data-apply-fix]');
                    const boxCs = getComputedStyle(box);
                    const bandCs = getComputedStyle(band);
                    const bandRect = band.getBoundingClientRect();
                    const btnRect = btn.getBoundingClientRect();
                    return {
                      borderLeftWidth: boxCs.borderLeftWidth,
                      borderLeftColor: boxCs.borderLeftColor,
                      borderTopColor: boxCs.borderTopColor,
                      backdropFilter: bandCs.backdropFilter || bandCs.webkitBackdropFilter || "",
                      bandHeight: bandRect.height,
                      btnHeight: btnRect.height,
                    };
                }"""
            )
            assert band_metrics["borderLeftWidth"] == "1px"
            assert band_metrics["borderLeftColor"] == band_metrics["borderTopColor"]
            assert "blur" in band_metrics["backdropFilter"]
            assert band_metrics["bandHeight"] > band_metrics["btnHeight"] + 12

            # 4. Draw arrow overlay on Unified SnapDiff Stage (Current tab) & capture via @zumer/snapdom v3.7.1 for Google Antigravity SDK
            page.locator('[data-diff-tabs="06_talking_avatar"] button[data-diff-mode="current"]').click()
            stage06 = page.locator('section#step_06_talking_avatar .snapdiff-stage')
            stage06.scroll_into_view_if_needed()
            box = stage06.bounding_box()
            assert box is not None

            page.mouse.move(box["x"] + box["width"] * 0.22, box["y"] + box["height"] * 0.65)
            page.mouse.down()
            page.mouse.move(box["x"] + box["width"] * 0.46, box["y"] + box["height"] * 0.72, steps=5)
            page.mouse.up()
            page.wait_for_timeout(300)

            existing_comment_ids = set(
                page.evaluate(
                    """() => Array.from(
                        document.querySelectorAll('section#step_06_talking_avatar .thread-card')
                    ).map(el => el.dataset.commentCard)"""
                )
            )
            comment_box = page.locator('section#step_06_talking_avatar textarea[name="comment"]')
            comment_box.fill(
                "Do NOT edit any files right now and do NOT call any tools — reply directly in 1 short sentence naming the button our coral arrow points at in the attached screenshot."
            )
            page.locator('section#step_06_talking_avatar button[type="submit"]').click()

            new_comment_id = ""
            wait_card_deadline = time.time() + 15.0
            while time.time() < wait_card_deadline:
                current_ids = page.evaluate(
                    """() => Array.from(
                        document.querySelectorAll('section#step_06_talking_avatar .thread-card')
                    ).map(el => el.dataset.commentCard)"""
                )
                created = [cid for cid in current_ids if cid and cid not in existing_comment_ids]
                if created:
                    new_comment_id = created[0]
                    break
                page.wait_for_timeout(150)
            assert new_comment_id, "Expected new comment thread card after submitting feedback"
            thread_card = page.locator(f'section#step_06_talking_avatar .thread-card[data-comment-card="{new_comment_id}"]')
            thread_card.wait_for(state="visible", timeout=5_000)

            deadline = time.time() + 135.0
            finished_status = ""
            reply_text = ""
            while time.time() < deadline:
                finished_status = thread_card.locator("[data-agy-status]").inner_text()
                reply_el = thread_card.locator(".agy-reply")
                reply_text = reply_el.inner_text().strip() if reply_el.is_visible() else ""
                err_el = thread_card.locator(".agy-error")
                err_text = err_el.inner_text().strip() if err_el.is_visible() else ""
                if err_text:
                    raise AssertionError(f"Antigravity SDK turn returned error: {err_text}")
                if "finished" in finished_status.lower() and reply_text:
                    break
                page.wait_for_timeout(500)

            assert "finished" in finished_status.lower() and len(reply_text) > 8

            # 5. Verify Live Cross-Agent & Chat Cognizance is populated & stays visible when sliding to DRAW tab
            cog_text = page.locator("#cognizanceHeadline").inner_text().strip()
            assert cog_text and cog_text != "Listening…", f"Expected live chat/workspace cognizance headline, got {cog_text!r}"

            # 6. Click floating Liquid Glass bottom pill tab bar -> DRAW, verify slide transition & all 7 draw tools
            dock_styles = page.evaluate(
                """() => {
                    const d = document.getElementById('bottomGlassDock');
                    const cs = getComputedStyle(d);
                    return { pos: cs.position, blur: cs.backdropFilter || cs.webkitBackdropFilter || "" };
                }"""
            )
            assert dock_styles["pos"] == "fixed" and "blur" in dock_styles["blur"], f"Expected floating Liquid Glass dock: {dock_styles}"

            page.locator('#bottomGlassDock button[data-main-tab="draw"]').click()
            page.wait_for_timeout(450)
            assert page.evaluate("document.getElementById('viewportTrack').classList.contains('tab-draw')")
            assert page.locator("#cognizanceTrigger").is_visible(), "Cognizance must remain active on DRAW tab too!"

            draw_stage = page.locator("#drawStage")
            dbox = draw_stage.bounding_box()
            assert dbox is not None

            # Pen stroke (item 1)
            page.mouse.move(dbox["x"] + 120, dbox["y"] + 120)
            page.mouse.down()
            page.mouse.move(dbox["x"] + 260, dbox["y"] + 180, steps=6)
            page.mouse.up()

            # Color upward pop -> Cyan + Shape Rectangle (item 2)
            page.locator("#drawColorTrigger").click()
            assert page.evaluate("document.getElementById('drawColorPalette').classList.contains('open')")
            page.locator('#drawColorPalette .color-dot[data-color="#38BDF8"]').click()
            page.locator("#drawShapeBtn").click()
            page.locator('#drawShapePopover button[data-shape-kind="rect"]').click()
            page.mouse.move(dbox["x"] + 180, dbox["y"] + 140)
            page.mouse.down()
            page.mouse.move(dbox["x"] + 360, dbox["y"] + 280, steps=5)
            page.mouse.up()

            # Arrow (item 3)
            page.locator('#drawToolbar button[data-draw-tool="arrow"]').click()
            page.mouse.move(dbox["x"] + 400, dbox["y"] + 200)
            page.mouse.down()
            page.mouse.move(dbox["x"] + 560, dbox["y"] + 260, steps=5)
            page.mouse.up()
            page.wait_for_timeout(250)

            order_before = page.evaluate(
                "Array.from(document.querySelectorAll('#drawSvg [data-draw-id]')).map(e => e.tagName.toLowerCase())"
            )
            assert order_before == ["path", "rect", "line"], f"Expected pen, rect, arrow on DRAW canvas: {order_before}"

            # Layering: send active top arrow backward behind rect
            page.locator("#drawLayerBtn").click()
            page.locator("#drawLayerBackBtn").click()
            order_after_layer = page.evaluate(
                "Array.from(document.querySelectorAll('#drawSvg [data-draw-id]')).map(e => e.tagName.toLowerCase())"
            )
            assert order_after_layer == ["path", "line", "rect"], f"Expected layering reorder: {order_after_layer}"

            # Erase pen stroke + Undo restores it!
            page.locator('#drawToolbar button[data-draw-tool="erase"]').click()
            page.mouse.click(dbox["x"] + 125, dbox["y"] + 125)
            page.wait_for_timeout(200)
            assert page.locator("#drawSvg [data-draw-id]").count() == 2

            page.locator("#drawUndoBtn").click()
            page.wait_for_timeout(200)
            assert page.locator("#drawSvg [data-draw-id]").count() == 3

            # Slide back to VIEWS via Liquid Glass bottom bar & verify live SSE preview hot-swap without page refresh
            page.locator('#bottomGlassDock button[data-main-tab="views"]').click()
            page.wait_for_timeout(420)
            page.locator("#stepJumpTrigger").click()
            page.locator('#stepJumpMenu button[data-step-jump="01_first_load"]').click()
            page.evaluate("window.__noReloadSentinel = 'alive_without_refresh';")
            img_locator = page.locator('section#step_01_first_load .current-pane img.preview-img')
            old_src = img_locator.get_attribute("src") or ""

            fqn_01 = "com.clipstudio.previews.StudioJourneyPreviewsKt.Journey01FirstLoadHomePreview"
            png_01 = next((REPO_ROOT / "docs" / "design-review" / "compose-previews" / fqn_01).glob("*.png"))
            os.utime(png_01, None)

            deadline = time.time() + 10.0
            new_src = old_src
            while time.time() < deadline:
                new_src = img_locator.get_attribute("src") or ""
                if new_src != old_src:
                    break
                page.wait_for_timeout(300)

            assert new_src != old_src
            assert page.evaluate("window.__noReloadSentinel") == "alive_without_refresh"

            # Clean test artifacts so live workspace stays clean
            urllib.request.urlopen(
                urllib.request.Request(
                    f"{BASE_URL}/api/screens/06_talking_avatar/comments/{new_comment_id}",
                    method="DELETE",
                ),
                timeout=5,
            ).read()
            urllib.request.urlopen(urllib.request.Request(f"{BASE_URL}/api/annotations", method="DELETE"), timeout=5).read()
            urllib.request.urlopen(
                urllib.request.Request(
                    f"{BASE_URL}/api/draw",
                    data=b'{"items":[]}',
                    headers={"Content-Type": "application/json"},
                    method="PUT",
                ),
                timeout=5,
            ).read()
            browser.close()
    finally:
        proc.terminate()
        try:
            proc.wait(timeout=5)
        except subprocess.TimeoutExpired:
            proc.kill()
