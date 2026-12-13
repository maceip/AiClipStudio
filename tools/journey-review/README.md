# Human Review Panel

**Universal Android UI Review, Visual Diff, Annotation & Live Device Streaming — for Google Antigravity, Anthropic Claude Desktop, and OpenAI ChatGPT.**

Human Review Panel renders every Jetpack Compose `@Preview` screen of any Android repository into an interactive user-journey workbench with pixel-accurate visual diffs, on-screen vector arrow & inline text annotations mapped to exact Kotlin source lines, a freeform `DRAW` canvas, live 60 FPS physical USB & LimRun Cloud Android streaming, and pluggable in-panel execution across **Google Antigravity SDK**, **Anthropic Claude Agent SDK**, **OpenAI Agents SDK**, and **MCP Host Chat Passthrough**.

---

## Highlights

- **Universal Android Project Discovery**: Point at any Android repository and automatically pair `@Preview` functions (`Current` vs `Proposed` or standalone screens) with live `--component-tree` Composable bounds hit-testing (`File.kt:line`) and hot-reload on Kotlin edits without refreshing the page.
- **Unified Visual Diff (`@zumer/snapdiff` v0.3.1 + `@zumer/snapdom` v3.7.1)**: Condensed viewport-fitted phone frames with one-tap bottom switching between **Diff** (dark-mode-preserving perceptual pixel delta mask + `% Δ` readout), **Wipe** (interactive curtain slider), **Proposed**, and **Current**, plus optional 2-up side-by-side comparison.
- **Inline On-Stage Annotations (`↗ · T · ✥`)**: Drag vector arrows or tap anywhere with the `T` tool to type undistorted inline labels directly on the screen (zero native `window.prompt()` dialogs, works inside sandboxed Electron & MCP iframes). When submitted, `@zumer/snapdom` captures the live annotated DOM stage and resolves each arrow/label to the underlying Jetpack Composable and Kotlin file/line.
- **Freeform `DRAW` Canvas**: Slide to the second tab on the optical-refraction Liquid Glass dock to sketch wireframes with Pen, Color popover, Shapes (Rectangle / Circle), Arrow, Layering (Bring Forward / Send Backward), Erase, and Undo.
- **Live `REMOTE` Android Streaming (Zero Local Emulators)**:
  - **Physical USB / Wi-Fi ADB Phones**: 60 FPS hardware-decoded H.264/AVC WebCodecs mirroring (`android-cli` Device Hub) with interactive touch, swipe, hardware Back/Home/Recents/Power keys, and morphing text-entry dock — plus automatic base64 frame-RPC fallback inside restricted remote MCP iframes.
  - **LimRun Cloud Android 15**: One-click `+ Cloud` provisioning and low-latency WebRTC video/audio/touch streaming (`@limrun/ui` core).
- **Write Once, Run Across All 3 Major AI Hosts**:
  - **Google Antigravity IDE**: Native `aux_pane` UI sidecar (`sidecar://human-review-panel/panel/`) + MCP App (`mcp_config.json`) with live host theme sync (`theme-change`) and cross-agent chat/file cognizance.
  - **Anthropic Claude Desktop**: One-click `.mcpb` Desktop Extension bundle (`human-review-panel.mcpb`) or `stdio` MCP server serving self-contained `ui://human-review-panel/app.html` (`text/html;profile=mcp-app`).
  - **OpenAI ChatGPT (Desktop & Web)**: Streamable HTTP `/mcp` server + `@modelcontextprotocol/ext-apps` & `window.openai` widget-state bridge with automatic HTTPS tunnel launcher.
- **Pluggable Multi-Vendor Agent SDK Router**: Auto-matches the host client or switches on demand (`Auto · Antigravity · Claude · OpenAI · Host`) from the top-right header popover:
  1. **Google Antigravity SDK** (`google-antigravity`)
  2. **Anthropic Claude Agent SDK** (`claude-agent-sdk` / persistent `ClaudeSDKClient`)
  3. **OpenAI Agents SDK** (`openai-agents` `Runner.run_streamed` + `codex exec` CLI fallback)
  4. **Host Chat Passthrough** (`ui/update-model-context` + `ui/message` / `window.openai.sendFollowUpMessage` — zero extra API keys required)

---

## Architecture

```mermaid
flowchart TB
  subgraph Hosts["AI Host Clients"]
    AGY["Google Antigravity (Sidecar + MCP aux_pane)"]
    CLAUDE["Anthropic Claude Desktop (.mcpb / stdio)"]
    CHATGPT["OpenAI ChatGPT (Streamable HTTP /mcp)"]
  end

  subgraph UI["Self-Contained UI (ui://human-review-panel/app.html)"]
    DOCK["Optical Liquid Glass 3-Tab Dock: Views · Draw · Remote"]
    SNAP["@zumer/snapdiff v0.3.1 + @zumer/snapdom v3.7.1"]
    BRIDGE["@modelcontextprotocol/ext-apps + window.openai + window.sidecar"]
    DOCK --> SNAP --> BRIDGE
  end

  subgraph Backend["Unified Python Server (tools/journey-review/)"]
    MCP["mcp_app_server.py (MCPServer 2.x stdio + /mcp)"]
    HTTP["server.py (FastAPI + SSE + 60 FPS USB WebSocket)"]
    ROUTER["agent_backends.py (MultiSdkReviewEngine)"]
  end

  subgraph SDKs["Pluggable Agent Backends"]
    S1["google-antigravity"]
    S2["claude-agent-sdk"]
    S3["openai-agents / codex"]
    S4["Host Chat Passthrough (ui/message)"]
  end

  AGY & CLAUDE & CHATGPT --> UI
  BRIDGE --> MCP & HTTP
  MCP & HTTP --> ROUTER
  ROUTER --> S1 & S2 & S3 & S4
```

---

## Quick Start

### 1. Install Runtime Dependencies

```bash
uv venv .venv-review --python 3.12
uv pip install --python .venv-review/bin/python \
  fastapi "uvicorn[standard]" websockets playwright pytest \
  "mcp>=2.0.0" google-antigravity claude-agent-sdk openai-agents

# Build the self-contained single-file MCP App HTML bundle (~1.2 MB)
.venv-review/bin/python scripts/build-mcp-app-bundle.py
```

---

### 2. Run in Google Antigravity IDE

The plugin lives at `~/.gemini/config/plugins/human-review-panel/` with both a native `aux_pane` sidecar and an MCP App config (`mcp_config.json`):

- Click **Human Review Panel** in the Antigravity side-pane `+` menu (or open `sidecar://human-review-panel/panel/`), **or**
- Ask the agent: *"Open the Human Review Panel for this Android project."*

---

### 3. Run in Anthropic Claude Desktop

Build the one-click `.mcpb` extension bundle (and optionally register directly in `~/Library/Application Support/Claude/claude_desktop_config.json`):

```bash
.venv-review/bin/python scripts/build-claude-desktop-mcpb.py --register-local
```

- **Option A (One-Click Bundle)**: Drag `docs/design-review/human-review-panel.mcpb` into **Claude Desktop → Settings → Extensions**.
- **Option B (`claude_desktop_config.json`)**: Automatically registered by `--register-local` (snippet also written to `tools/journey-review/claude_desktop_config.snippet.json`):

```json
{
  "mcpServers": {
    "human-review-panel": {
      "command": "/path/to/repo/.venv-review/bin/python",
      "args": [
        "/path/to/repo/tools/journey-review/server.py",
        "--mcp-stdio",
        "--project-dir",
        "/path/to/your/android-app"
      ],
      "env": {
        "REVIEW_AGENT_BACKEND": "auto"
      }
    }
  }
}
```

Restart Claude Desktop and prompt: *"Open the Human Review Panel."*

---

### 4. Run in OpenAI ChatGPT (Desktop & Web)

Because ChatGPT invokes MCP servers from OpenAI's cloud backend over HTTPS **Streamable HTTP (`/mcp`)**, use the included tunnel launcher (which auto-detects `tunnel-client` → `cloudflared` → `tailscale funnel` → `ngrok`):

```bash
./scripts/start-chatgpt-mcp.sh
```

1. Copy the printed `https://<your-tunnel-host>/mcp` URL.
2. In ChatGPT (**Settings → Connectors / Developer Mode → Add Custom MCP Server**), paste the `/mcp` URL.
3. Optional security token: export `MCP_AUTH_TOKEN="<secret>"` before running `./scripts/start-chatgpt-mcp.sh` to enforce `Authorization: Bearer <secret>` on `/mcp`.

---

## MCP Surface Reference

| Kind | Identifier | Visibility | Purpose |
| :--- | :--- | :--- | :--- |
| **Resource** | `ui://human-review-panel/app.html` | Host UI (`text/html;profile=mcp-app`) | Self-contained single-file HTML bundle with `@modelcontextprotocol/ext-apps`, `@zumer/snapdiff`, `@zumer/snapdom`, and `@limrun/ui` inlined. |
| **Tool** | `open_human_review_panel` | `["model", "app"]` | Renders the interactive Human Review Panel inline, fullscreen, or in `aux_pane`. |
| **Tool** | `get_review_feedback` | `["model", "app"]` | Returns all user arrows, inline text labels, hit-tested Composable `File.kt:line` targets, comments, and `DRAW` items. |
| **Tool** | `rerender_compose_previews` | `["model", "app"]` | Re-renders Jetpack Compose `@Preview` screenshots and live-pushes updated PNGs to open panels. |
| **App RPCs** | `app_get_state`, `app_get_preview_images`, `app_poll_updates`, `app_save_annotations`, `app_save_draw`, `app_submit_comment`, `app_set_agent_backend`, `app_remote_devices`, `app_usb_frame`, `app_usb_input`, `app_limrun_*` | `["app"]` | High-throughput app-only JSON-RPC endpoints powering the sandboxed iframe without requiring direct `localhost` HTTP/SSE access. |

---

## Environment Variables

| Variable | Description |
| :--- | :--- |
| `ANDROID_PROJECT_DIR` | Default Android project root directory to inspect and render `@Preview` screens from. |
| `REVIEW_AGENT_BACKEND` | Default SDK selection: `auto` (matches host app), `antigravity`, `claude`, `openai`, or `host_chat`. |
| `GEMINI_API_KEY` | Optional API key for `google-antigravity` (also supports Vertex AI ADC and `AGY_LITERT_MODEL_PATH`). |
| `ANTHROPIC_API_KEY` | Optional API key for `claude-agent-sdk` (also piggybacks on an authenticated local `claude` CLI session; auto-falls back to `host_chat` if unset). |
| `OPENAI_API_KEY` | Optional API key for `openai-agents` (also supports authenticated `codex` CLI fallback; auto-falls back to `host_chat` if unset). |
| `LIM_API_KEY` | Optional LimRun API key enabling one-click Cloud Android 15 streaming in the `REMOTE` tab. |
| `MCP_AUTH_TOKEN` | Optional Bearer token protecting the `/mcp` Streamable HTTP endpoint when exposed over a public tunnel. |

---

## Repository Layout

- `docs/design-review/index.html` — Single-page Liquid Glass UI (`Views` visual diff & annotations, `Draw` canvas, `Remote` USB/LimRun mirror, universal host bridge).
- `docs/design-review/mcp-app.html` — Generated self-contained single-file MCP App resource (`ui://human-review-panel/app.html`).
- `docs/design-review/human-review-panel.mcpb` — Drag-and-drop Claude Desktop extension bundle (`.mcpb` spec v0.3).
- `tools/journey-review/server.py` — Unified FastAPI + SSE + 60 FPS USB WebCodecs WebSocket + MCP server entrypoint (`--sidecar`, `--mcp-stdio`, and `/mcp`).
- `tools/journey-review/mcp_app_server.py` — `MCPServer` (`SEP-1865`) resource and model/app tool definitions.
- `tools/journey-review/agent_backends.py` — `MultiSdkReviewEngine` adapter for Antigravity SDK, Claude Agent SDK, OpenAI Agents SDK, and Host Chat Passthrough.
- `scripts/build-mcp-app-bundle.py` — Bundles vendored ESM dependencies via `esbuild` into `mcp-app.html`.
- `scripts/build-claude-desktop-mcpb.py` — Builds `human-review-panel.mcpb` and registers `claude_desktop_config.json`.
- `scripts/start-chatgpt-mcp.sh` — Launches `/mcp` Streamable HTTP with auto-detected HTTPS tunneling for ChatGPT.

---

## Testing

Run both end-to-end Playwright + MCP `stdio` / `Streamable HTTP` / sandboxed `<iframe sandbox="allow-scripts">` + live multi-SDK verification suites:

```bash
.venv-review/bin/pytest \
  tools/journey-review/test_journey_webapp_e2e.py \
  tools/journey-review/test_mcp_cross_host_e2e.py -v
```
