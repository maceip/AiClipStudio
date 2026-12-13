"""End-to-end verification for Human Review Panel as a Universal MCP App across Claude Desktop & ChatGPT,
including stdio + Streamable HTTP (/mcp) transports, opaque sandboxed iframe execution, Host Chat Passthrough,
and live multimodal turns on both Anthropic's Claude Agent SDK and OpenAI's Agents SDK.
"""

from __future__ import annotations

import asyncio
import json
import os
import subprocess
import sys
import time
import urllib.request
import zipfile
from pathlib import Path
from typing import Any

from mcp import ClientSession
from mcp.client.stdio import StdioServerParameters, stdio_client
from mcp.client.streamable_http import streamable_http_client
from playwright.sync_api import sync_playwright

REPO_ROOT = Path(__file__).resolve().parents[2]
PYTHON_BIN = str(REPO_ROOT / ".venv-review" / "bin" / "python")
SERVER_PY = str(REPO_ROOT / "tools" / "journey-review" / "server.py")
MCP_TEST_PORT = int(os.environ.get("TEST_MCP_PORT", "8845"))


def _wait_for_http(base_url: str, timeout_s: float = 15.0) -> None:
    deadline = time.time() + timeout_s
    while time.time() < deadline:
        try:
            with urllib.request.urlopen(f"{base_url}/api/status", timeout=2) as r:
                if r.status == 200:
                    return
        except Exception:
            time.sleep(0.25)
    raise RuntimeError(f"Server at {base_url} did not start within {timeout_s}s")


def test_claude_desktop_stdio_mcp_transport_and_mcpb_bundle() -> None:
    """Verifies `.mcpb` v0.3 package validity, Antigravity `mcp_config.json`, and live `stdio` MCP App protocol."""
    mcpb_file = REPO_ROOT / "docs" / "design-review" / "human-review-panel.mcpb"
    assert mcpb_file.is_file(), f"Expected built Claude Desktop .mcpb bundle at {mcpb_file}"
    with zipfile.ZipFile(mcpb_file, "r") as zf:
        names = set(zf.namelist())
        assert "manifest.json" in names
        assert "server/launch_stdio.py" in names
        assert "docs/design-review/index.html" in names
        assert "docs/design-review/vendor/mcp-inline-bundle.js" in names
        manifest = json.loads(zf.read("manifest.json").decode("utf-8"))
        assert manifest["manifest_version"] == "0.3"
        assert manifest["server"]["type"] == "python"
        assert "mcp_config" in manifest["server"]

    agy_mcp_cfg = Path(os.path.expanduser("~/.gemini/config/plugins/human-review-panel/mcp_config.json"))
    assert agy_mcp_cfg.is_file(), f"Expected Antigravity MCP App config at {agy_mcp_cfg}"

    async def _exercise_stdio() -> None:
        params = StdioServerParameters(
            command=PYTHON_BIN,
            args=[SERVER_PY, "--mcp-stdio", "--project-dir", str(REPO_ROOT)],
            env={**os.environ, "REVIEW_AGENT_BACKEND": "auto"},
        )
        async with stdio_client(params) as (read_stream, write_stream):
            async with ClientSession(read_stream, write_stream) as session:
                init_res = await session.initialize()
                assert init_res.server_info.name == "human-review-panel"

                resources = await session.list_resources()
                uris = {str(r.uri): r for r in resources.resources}
                assert "ui://human-review-panel/app.html" in uris
                ui_res = uris["ui://human-review-panel/app.html"]
                assert ui_res.mime_type == "text/html;profile=mcp-app"

                read_out = await session.read_resource("ui://human-review-panel/app.html")
                html_str = read_out.contents[0].text
                assert len(html_str) > 400_000 and len(html_str) < 10 * 1024 * 1024
                assert "window.__IS_MCP_APP_RESOURCE__ = true;" in html_str
                assert '<script src="preload.js"></script>' not in html_str

                tools = await session.list_tools()
                tool_map = {t.name: t for t in tools.tools}
                assert "open_human_review_panel" in tool_map
                assert "get_review_feedback" in tool_map
                assert "rerender_compose_previews" in tool_map
                open_meta = tool_map["open_human_review_panel"].meta or {}
                assert open_meta.get("ui", {}).get("resourceUri") == "ui://human-review-panel/app.html"
                assert open_meta.get("openai/outputTemplate") == "ui://human-review-panel/app.html"

                panel_res = await session.call_tool("open_human_review_panel", {"tab": "views"})
                assert not panel_res.is_error
                sc = panel_res.structured_content
                assert sc is not None and len(sc["steps"]) == 12

                fqn01 = sc["steps"][0]["currentFqn"]
                imgs_res = await session.call_tool("app_get_preview_images", {"fqns": [fqn01]})
                assert not imgs_res.is_error
                assert imgs_res.structured_content["images"][fqn01].startswith("data:image/png;base64,")

    asyncio.run(_exercise_stdio())


def test_sandboxed_mcp_app_iframe_for_claude_desktop_and_chatgpt_plus_host_chat_fallback() -> None:
    """Mounts `ui://human-review-panel/app.html` inside an opaque `<iframe sandbox="allow-scripts">`
    and drives it over real `@modelcontextprotocol/ext-apps` JSON-RPC + Streamable HTTP `/mcp`.
    """
    port = MCP_TEST_PORT + 1
    base_url = f"http://127.0.0.1:{port}"
    mcp_url = f"{base_url}/mcp"
    env = {**os.environ, "PORT": str(port)}
    proc = subprocess.Popen(
        [PYTHON_BIN, SERVER_PY, "--port", str(port)],
        cwd=str(REPO_ROOT),
        env=env,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
    )
    try:
        _wait_for_http(base_url)

        async def _fetch_bundle_via_streamable_http() -> tuple[str, dict[str, Any]]:
            async with streamable_http_client(mcp_url) as (rs, ws):
                async with ClientSession(rs, ws) as session:
                    await session.initialize()
                    res = await session.read_resource("ui://human-review-panel/app.html")
                    tool_res = await session.call_tool("open_human_review_panel", {"tab": "views"})
                    return res.contents[0].text, tool_res.structured_content or {}

        mcp_html, initial_structured = asyncio.run(_fetch_bundle_via_streamable_http())
        assert len(mcp_html) > 400_000 and len(initial_structured.get("steps", [])) == 12

        mcp_session_holder: dict[str, str] = {"id": ""}

        def _mcp_http_rpc(method: str, params: dict[str, Any]) -> dict[str, Any]:
            headers = {
                "Content-Type": "application/json",
                "Accept": "application/json, text/event-stream",
            }
            if mcp_session_holder["id"]:
                headers["mcp-session-id"] = mcp_session_holder["id"]
            req = urllib.request.Request(
                mcp_url,
                data=json.dumps({"jsonrpc": "2.0", "id": int(time.time() * 1000) % 1_000_000, "method": method, "params": params}).encode("utf-8"),
                headers=headers,
                method="POST",
            )
            with urllib.request.urlopen(req, timeout=15) as resp:
                sid = resp.headers.get("mcp-session-id")
                if sid:
                    mcp_session_holder["id"] = sid
                raw_body = resp.read().decode("utf-8")
                return json.loads(raw_body)["result"]

        init_out = _mcp_http_rpc(
            "initialize",
            {
                "protocolVersion": "2025-03-26",
                "capabilities": {},
                "clientInfo": {"name": "claude-desktop", "version": "1.2.0"},
            },
        )
        assert init_out["serverInfo"]["name"] == "human-review-panel"

        def _call_mcp_tool_sync(name: str, arguments: dict[str, Any]) -> dict[str, Any]:
            return _mcp_http_rpc("tools/call", {"name": name, "arguments": arguments})

        host_shell_html = """<!doctype html>
<html>
<head><meta charset="utf-8" /></head>
<body style="margin:0;background:#111;">
  <iframe id="mcpSandboxFrame" sandbox="allow-scripts" style="width:430px;height:850px;border:0;"></iframe>
  <script>
    window.__hostEvents = {
      initialized: false,
      displayModeRequests: [],
      modelContexts: [],
      sentMessages: [],
      toolCalls: [],
    };
    const iframe = document.getElementById("mcpSandboxFrame");
    window.addEventListener("message", async (ev) => {
      if (ev.source !== iframe.contentWindow) return;
      const msg = ev.data;
      if (!msg || msg.jsonrpc !== "2.0") return;

      if (msg.method === "ui/initialize") {
        iframe.contentWindow.postMessage({
          jsonrpc: "2.0",
          id: msg.id,
          result: {
            protocolVersion: msg.params?.protocolVersion || "2025-11-25",
            hostInfo: { name: "claude-desktop", version: "1.2.0" },
            hostCapabilities: {
              serverTools: {},
              message: {},
              updateModelContext: {},
              openLinks: {},
            },
            hostContext: {
              theme: "dark",
              displayMode: "inline",
              availableDisplayModes: ["inline", "fullscreen"],
              styles: {
                variables: {
                  "--color-background-primary": "#1f1e1d",
                  "--color-background-secondary": "#2a2927",
                  "--color-text-primary": "#f5f4ef",
                  "--color-border-primary": "rgba(255,255,255,0.14)",
                  "--color-ring-primary": "#d97757",
                }
              }
            }
          }
        }, "*");
        return;
      }

      if (msg.method === "ui/notifications/initialized") {
        window.__hostEvents.initialized = true;
        iframe.contentWindow.postMessage({
          jsonrpc: "2.0",
          method: "ui/notifications/tool-result",
          params: {
            content: [{ type: "text", text: "Opened Human Review Panel" }],
            structuredContent: window.__initialStructuredContent,
          }
        }, "*");
        return;
      }

      if (msg.method === "ui/request-display-mode") {
        const nextMode = msg.params?.mode || "fullscreen";
        window.__hostEvents.displayModeRequests.push(nextMode);
        iframe.contentWindow.postMessage({
          jsonrpc: "2.0",
          id: msg.id,
          result: { mode: nextMode }
        }, "*");
        return;
      }

      if (msg.method === "ui/update-model-context") {
        window.__hostEvents.modelContexts.push(msg.params);
        iframe.contentWindow.postMessage({ jsonrpc: "2.0", id: msg.id, result: {} }, "*");
        return;
      }

      if (msg.method === "ui/message") {
        window.__hostEvents.sentMessages.push(msg.params);
        iframe.contentWindow.postMessage({ jsonrpc: "2.0", id: msg.id, result: {} }, "*");
        return;
      }

      if (msg.method === "tools/call") {
        const tName = msg.params?.name;
        const tArgs = msg.params?.arguments || {};
        window.__hostEvents.toolCalls.push(tName);
        try {
          const res = await window.pyBridgeCallMcpTool(tName, tArgs);
          iframe.contentWindow.postMessage({ jsonrpc: "2.0", id: msg.id, result: res }, "*");
        } catch (err) {
          iframe.contentWindow.postMessage({
            jsonrpc: "2.0",
            id: msg.id,
            error: { code: -32000, message: String(err) }
          }, "*");
        }
        return;
      }

      if (msg.id !== undefined) {
        iframe.contentWindow.postMessage({ jsonrpc: "2.0", id: msg.id, result: {} }, "*");
      }
    });
  </script>
</body>
</html>"""

        with sync_playwright() as p:
            browser = p.chromium.launch(headless=True)
            ctx = browser.new_context(viewport={"width": 500, "height": 900})
            page = ctx.new_page()
            page.expose_function("pyBridgeCallMcpTool", _call_mcp_tool_sync)
            page.set_content(host_shell_html)
            page.evaluate(
                """([htmlStr, initStruct]) => {
                    window.__initialStructuredContent = initStruct;
                    document.getElementById('mcpSandboxFrame').srcdoc = htmlStr;
                }""",
                [mcp_html, initial_structured],
            )

            page.wait_for_function("window.__hostEvents.initialized === true", timeout=10_000)
            frame = page.frame_locator("#mcpSandboxFrame")

            # Wait for all 24 Compose Preview PNGs to hydrate strictly over MCP tools/call inside the opaque sandbox!
            frame.locator('[data-diff-canvas="06_talking_avatar"]').wait_for(state="visible", timeout=15_000)
            sandbox_frame = page.frames[1]
            sandbox_frame.wait_for_function(
                """() => {
                    const imgs = Array.from(document.querySelectorAll('#viewsPane img.preview-img'));
                    const st6 = document.querySelector('[data-diff-stat="06_talking_avatar"]');
                    return imgs.length === 24 &&
                           imgs.every(i => i.src.startsWith('data:image/') && i.complete && i.naturalWidth > 200) &&
                           st6 && st6.textContent.includes('Δ') && st6.textContent.trim() !== '0% Δ';
                }""",
                timeout=20_000,
            )

            # Verify Claude Desktop MCP hostContext theme tokens applied (#1f1e1d bg, #d97757 accent) & fullscreen button
            sandbox_metrics = sandbox_frame.evaluate(
                """() => ({
                    origin: window.origin,
                    bg: getComputedStyle(document.body).backgroundColor,
                    btnBg: getComputedStyle(document.querySelector('button.btn-primary')).backgroundColor,
                    fsVisible: getComputedStyle(document.getElementById('mcpFullscreenBtn')).display !== 'none',
                    hostClient: appState.mcpHostClient,
                })"""
            )
            assert sandbox_metrics["origin"] == "null", f"Expected opaque null origin sandbox: {sandbox_metrics}"
            assert sandbox_metrics["bg"] == "rgb(31, 30, 29)", f"Expected Claude hostContext bg: {sandbox_metrics}"
            assert sandbox_metrics["btnBg"] == "rgb(217, 119, 87)", f"Expected Claude hostContext accent: {sandbox_metrics}"
            assert sandbox_metrics["fsVisible"] is True
            assert sandbox_metrics["hostClient"] == "claude-desktop"

            # Click fullscreen button -> sends ui/request-display-mode to host
            frame.locator("#mcpFullscreenBtn").click()
            page.wait_for_function("window.__hostEvents.displayModeRequests.includes('fullscreen')", timeout=3_000)

            # Open top-right manual Agent SDK switcher -> verify underline tabs & switch to Host Chat Passthrough
            frame.locator("#switchProjectBtn").click()
            sdk_tabs = frame.locator("#sdkBackendTabs button[data-sdk-backend]")
            assert sdk_tabs.count() == 5
            frame.locator('#sdkBackendTabs button[data-sdk-backend="host_chat"]').click()
            sandbox_frame.wait_for_timeout(200)
            assert "Host" in frame.locator("#sdkActiveDetail").inner_text()
            frame.locator("#switchProjectBtn").click()

            # Use inline T (Add text) tool inside opaque sandboxed iframe + submit comment -> verify ui/message passthrough!
            frame.locator('#annoToolTabs button[data-tool="text"]').click()
            st1 = frame.locator("section#step_01_first_load .snapdiff-stage")
            box1 = st1.bounding_box()
            assert box1 is not None
            page.mouse.click(box1["x"] + box1["width"] * 0.35, box1["y"] + box1["height"] * 0.45)
            inline_inp = st1.locator("form.inline-stage-text-editor input")
            inline_inp.wait_for(state="visible", timeout=3_000)
            inline_inp.fill("MCP sandbox label")
            inline_inp.press("Enter")
            sandbox_frame.wait_for_timeout(200)
            assert "MCP sandbox label" in [t.strip() for t in st1.locator("svg.anno-svg text").all_text_contents()]

            frame.locator('section#step_01_first_load textarea[name="comment"]').fill("Inspect this annotated button in Claude.")
            frame.locator('section#step_01_first_load button[type="submit"]').click()

            page.wait_for_function("window.__hostEvents.sentMessages.length >= 1", timeout=10_000)
            host_events = page.evaluate("window.__hostEvents")
            sent_msg_text = host_events["sentMessages"][0]["content"][0]["text"]
            assert "MCP sandbox label" in sent_msg_text
            assert "Inspect this annotated button in Claude." in sent_msg_text
            assert "app_get_preview_images" in host_events["toolCalls"]
            assert "app_submit_comment" in host_events["toolCalls"]

            # Clean test artifacts
            _call_mcp_tool_sync("app_set_agent_backend", {"backend": "auto"})
            _call_mcp_tool_sync("app_clear_annotations", {})
            browser.close()
    finally:
        proc.terminate()
        try:
            proc.wait(timeout=5)
        except subprocess.TimeoutExpired:
            proc.kill()


def test_live_openai_agents_sdk_and_claude_agent_sdk_multimodal_turns() -> None:
    """Verifies real live multimodal UI review turns on BOTH OpenAI Agents SDK (`openai-agents`)
    and Anthropic Claude Agent SDK (`claude-agent-sdk`) with zero mocks.
    """
    port = MCP_TEST_PORT + 2
    base_url = f"http://127.0.0.1:{port}"
    env = {**os.environ, "PORT": str(port)}
    proc = subprocess.Popen(
        [PYTHON_BIN, SERVER_PY, "--port", str(port)],
        cwd=str(REPO_ROOT),
        env=env,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
    )
    try:
        _wait_for_http(base_url)
        backends_info = json.loads(urllib.request.urlopen(f"{base_url}/api/agent/backends", timeout=5).read().decode("utf-8"))
        ready_map = {b["id"]: b["ready"] for b in backends_info["backends"]}
        assert ready_map.get("openai") is True, f"Expected OpenAI Agents SDK ready on test machine: {backends_info}"
        assert ready_map.get("claude") is True, f"Expected Claude Agent SDK ready on test machine: {backends_info}"

        with sync_playwright() as p:
            browser = p.chromium.launch(headless=True)
            ctx = browser.new_context(viewport={"width": 480, "height": 860})
            page = ctx.new_page()
            page.goto(base_url, wait_until="networkidle")
            page.wait_for_function(
                "() => Array.from(document.querySelectorAll('#viewsPane img.preview-img')).every(i => i.complete && i.naturalWidth > 200)",
                timeout=15_000,
            )

            for backend_id, expected_prefix in (("openai", "OpenAI SDK"), ("claude", "Claude SDK")):
                page.locator("#switchProjectBtn").click()
                page.locator(f'#sdkBackendTabs button[data-sdk-backend="{backend_id}"]').click()
                page.wait_for_timeout(200)
                page.locator("#switchProjectBtn").click()

                existing_ids = set(
                    page.evaluate(
                        "Array.from(document.querySelectorAll('section#step_06_talking_avatar .thread-card')).map(e => e.dataset.commentCard)"
                    )
                )
                page.locator('section#step_06_talking_avatar textarea[name="comment"]').fill(
                    f"[{backend_id}] Do NOT edit any files and do NOT run any tools — reply directly in 1 short sentence naming the primary yellow button in the attached screenshot."
                )
                page.locator('section#step_06_talking_avatar button[type="submit"]').click()

                new_cid = ""
                t0 = time.time()
                while time.time() - t0 < 15.0:
                    cur_ids = page.evaluate(
                        "Array.from(document.querySelectorAll('section#step_06_talking_avatar .thread-card')).map(e => e.dataset.commentCard)"
                    )
                    added = [c for c in cur_ids if c and c not in existing_ids]
                    if added:
                        new_cid = added[0]
                        break
                    page.wait_for_timeout(150)
                assert new_cid, f"Expected new comment card for {backend_id}"

                card = page.locator(f'section#step_06_talking_avatar .thread-card[data-comment-card="{new_cid}"]')
                deadline = time.time() + 120.0
                status_txt = ""
                reply_txt = ""
                while time.time() < deadline:
                    status_txt = card.locator("[data-agy-status]").inner_text().strip()
                    rep_el = card.locator(".agy-reply")
                    reply_txt = rep_el.inner_text().strip() if rep_el.is_visible() else ""
                    err_el = card.locator(".agy-error")
                    err_txt = err_el.inner_text().strip() if err_el.is_visible() else ""
                    if err_txt:
                        raise AssertionError(f"{backend_id} turn returned error: {err_txt}")
                    if "finished" in status_txt.lower() and reply_txt:
                        break
                    page.wait_for_timeout(400)

                assert expected_prefix in status_txt and "finished" in status_txt.lower(), (
                    f"Expected '{expected_prefix} finished', got {status_txt!r}"
                )
                assert len(reply_txt) > 8, f"Expected non-empty reply from {backend_id}, got {reply_txt!r}"

                urllib.request.urlopen(
                    urllib.request.Request(
                        f"{base_url}/api/screens/06_talking_avatar/comments/{new_cid}",
                        method="DELETE",
                    ),
                    timeout=5,
                ).read()

            # Reset backend preference back to auto
            urllib.request.urlopen(
                urllib.request.Request(
                    f"{base_url}/api/agent/backends",
                    data=b'{"backend":"auto"}',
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
