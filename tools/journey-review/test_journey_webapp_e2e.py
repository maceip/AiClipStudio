"""End-to-end Playwright UI & backend verification for the 2-Up Compose Preview Journey & Antigravity Web App."""

from __future__ import annotations

import json
import os
import subprocess
import sys
import time
import urllib.request
from pathlib import Path

from playwright.sync_api import sync_playwright

REPO_ROOT = Path(__file__).resolve().parents[2]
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


def test_full_journey_2up_annotations_live_sse_and_antigravity_sdk() -> None:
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

        with sync_playwright() as p:
            browser = p.chromium.launch(headless=True)
            context = browser.new_context(viewport={"width": 1440, "height": 1020})
            page = context.new_page()

            page.goto(BASE_URL, wait_until="networkidle")

            # 1. Verify live server & Antigravity SDK connection status banner
            status_text = page.locator("#liveStatusText")
            status_text.wait_for(state="visible")
            assert "Antigravity SDK:" in status_text.inner_text()

            # 2. Default view is clean focused 2-up side-by-side (Current vs Proposed) for Step 1
            step_tabs = page.locator("#stepJumpTabs button")
            assert step_tabs.count() == 12
            assert page.locator("section.step-section").count() == 1
            assert page.locator("section.step-section img.preview-img").count() == 2

            # Exercise next button (->) and verify Step 2 loads
            page.locator("#nextStepBtn").click()
            assert page.locator("section#step_02_four_beats").count() == 1

            # 3. Expand "Show All 12" and verify all 24 real Jetpack Compose @Preview PNGs load cleanly
            page.locator("#toggleAllStepsBtn").click()
            assert page.locator("section.step-section").count() == 12
            page.wait_for_function(
                """() => {
                    const imgs = Array.from(document.querySelectorAll('section.step-section img.preview-img'));
                    return imgs.length === 24 && imgs.every(i => i.complete && i.naturalWidth > 200);
                }""",
                timeout=15_000,
            )
            loaded_counts = page.evaluate(
                """() => {
                    const imgs = Array.from(document.querySelectorAll('section.step-section img.preview-img'));
                    return {
                      total: imgs.length,
                      loaded: imgs.filter(i => i.complete && i.naturalWidth > 200).length
                    };
                }"""
            )
            assert loaded_counts["total"] == 24, f"Expected 24 preview images (12 Current + 12 Proposed), got {loaded_counts}"
            assert loaded_counts["loaded"] == 24, f"All 24 Compose Previews must load cleanly: {loaded_counts}"

            # 4. Jump to Step 6 (Talking Avatar) focused 2-up view & verify audited swarm gap notes render cleanly
            page.locator('#stepJumpTabs button[data-step-tab="06_talking_avatar"]').click()
            assert page.locator("section.step-section").count() == 1
            prop_fqn = page.locator('section#step_06_talking_avatar .stage-wrap[data-side="proposed"] img.preview-img').get_attribute("data-fqn")
            assert "Proposed06AvatarBeatTabsEditorCtaPreview" in (prop_fqn or "")
            fix_box_text = page.locator("section#step_06_talking_avatar .fix-box").inner_text()
            assert "Unfinished Swarm & Runtime Gaps in HEAD" in fix_box_text
            assert "FP-28" in fix_box_text
            assert "Verified in HEAD:" in fix_box_text

            # Verify Proposed Fix card has ZERO vertical chartreuse left highlight and uses a full-width blurred bottom band taller than the CTA button
            band_metrics = page.evaluate(
                """() => {
                    const box = document.querySelector('section#step_06_talking_avatar .fix-box');
                    const band = box.querySelector('.fix-box-bottom-band');
                    const btn = band.querySelector('button[data-apply-fix]');
                    const boxCs = getComputedStyle(box);
                    const bandCs = getComputedStyle(band);
                    const boxRect = box.getBoundingClientRect();
                    const bandRect = band.getBoundingClientRect();
                    const btnRect = btn.getBoundingClientRect();
                    return {
                      borderLeftWidth: boxCs.borderLeftWidth,
                      borderLeftColor: boxCs.borderLeftColor,
                      borderTopColor: boxCs.borderTopColor,
                      backdropFilter: bandCs.backdropFilter || bandCs.webkitBackdropFilter || "",
                      boxWidth: boxRect.width,
                      bandWidth: bandRect.width,
                      bandHeight: bandRect.height,
                      btnHeight: btnRect.height,
                    };
                }"""
            )
            assert band_metrics["borderLeftWidth"] == "1px", f"Banned vertical left bar still present: {band_metrics}"
            assert band_metrics["borderLeftColor"] == band_metrics["borderTopColor"], f"Left border must match neutral hairline: {band_metrics}"
            assert "blur" in band_metrics["backdropFilter"], f"Bottom band must use Gaussian backdrop blur: {band_metrics}"
            assert abs(band_metrics["bandWidth"] - (band_metrics["boxWidth"] - 2)) <= 2.5, f"Bottom band must span full width: {band_metrics}"
            assert band_metrics["bandHeight"] > band_metrics["btnHeight"] + 12, f"Bottom band must be taller than button: {band_metrics}"

            # 5. Draw a vector arrow on Step 6 Current Compose view & assert backend persistence
            stage06 = page.locator('section#step_06_talking_avatar .stage-wrap[data-side="current"]')
            stage06.scroll_into_view_if_needed()
            box = stage06.bounding_box()
            assert box is not None

            page.mouse.move(box["x"] + box["width"] * 0.20, box["y"] + box["height"] * 0.65)
            page.mouse.down()
            page.mouse.move(box["x"] + box["width"] * 0.45, box["y"] + box["height"] * 0.72, steps=6)
            page.mouse.up()

            page.wait_for_timeout(400)
            arrows_svg = stage06.locator("svg.anno-svg g[data-anno-id]")
            assert arrows_svg.count() >= 1

            persisted = json.loads(STATE_FILE.read_text(encoding="utf-8"))
            anns_06 = persisted.get("annotations", {}).get("06_talking_avatar:current", [])
            assert len(anns_06) >= 1 and anns_06[-1]["kind"] == "arrow"

            # 6. Switch to Coral color + Text tool and place text overlay directly on rendered Compose view
            page.locator('#colorPalette .color-dot[data-color="#FF5E5B"]').click()
            page.locator('#annoToolTabs button[data-tool="text"]').click()
            page.once("dialog", lambda dialog: dialog.accept("Remove per-clip Take Selfie"))
            page.mouse.click(box["x"] + box["width"] * 0.30, box["y"] + box["height"] * 0.68)
            page.wait_for_timeout(400)

            persisted = json.loads(STATE_FILE.read_text(encoding="utf-8"))
            anns_06 = persisted.get("annotations", {}).get("06_talking_avatar:current", [])
            assert any(a["kind"] == "text" and "Remove per-clip Take Selfie" in a["text"] for a in anns_06)

            page.locator('#annoToolTabs button[data-tool="arrow"]').click()

            # 7. Exercise REAL Google Antigravity SDK comment turn & live SSE streaming response in web UI
            comment_box = page.locator('section#step_06_talking_avatar textarea[name="comment"]')
            comment_box.fill(
                "Do NOT edit any files right now — simply inspect the arrow & text annotation on this Avatar Preview screen and reply in 1 short sentence confirming what button our annotation points at."
            )
            page.locator('section#step_06_talking_avatar button[type="submit"]').click()

            thread_card = page.locator('section#step_06_talking_avatar .thread-card').first
            thread_card.wait_for(state="visible", timeout=10_000)

            deadline = time.time() + 75.0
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

            assert "finished" in finished_status.lower(), f"Expected Antigravity turn to finish, got status={finished_status}"
            assert len(reply_text) > 10, f"Expected real Antigravity SDK response text, got {reply_text!r}"

            # 8. Verify LIVE Compose Preview hot-reload without page refresh when underlying preview PNG updates
            page.locator('#stepJumpTabs button[data-step-tab="01_first_load"]').click()
            page.evaluate("window.__noReloadSentinel = 'alive_without_refresh';")
            img_locator = page.locator('section#step_01_first_load .stage-wrap[data-side="current"] img.preview-img')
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

            assert new_src != old_src, f"Expected live SSE hot-swap of preview img src without page refresh ({old_src} -> {new_src})"
            assert page.evaluate("window.__noReloadSentinel") == "alive_without_refresh"

            # Clean up test state via API so review workspace starts clean
            urllib.request.urlopen(urllib.request.Request(f"{BASE_URL}/api/annotations", method="DELETE"), timeout=5).read()
            browser.close()
    finally:
        proc.terminate()
        try:
            proc.wait(timeout=5)
        except subprocess.TimeoutExpired:
            proc.kill()
