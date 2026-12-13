"""Universal MCP Apps Server (`SEP-1865`) for Human Review Panel.

Exposes:
- `ui://human-review-panel/app.html` (`text/html;profile=mcp-app`) single-file self-contained UI bundle
- Model-visible tools (`open_human_review_panel`, `get_review_feedback`, `rerender_compose_previews`)
- App-only tools (`visibility: ["app"]`) backing the sandboxed iframe over JSON-RPC `tools/call`
  across Claude Desktop (`stdio` / `.mcpb`), ChatGPT (`Streamable HTTP /mcp`), and Antigravity (`mcp_config.json`).
"""

from __future__ import annotations

import asyncio
import base64
import json
import re
import shutil
import subprocess
import time
import uuid
from collections.abc import Awaitable, Callable
from pathlib import Path
from typing import Any

import mcp.types as mtypes
from mcp.server.mcpserver import MCPServer
from mcp.server.transport_security import TransportSecuritySettings

APP_RESOURCE_URI = "ui://human-review-panel/app.html"

APP_RESOURCE_META: dict[str, Any] = {
    "ui": {
        "prefersBorder": False,
        "csp": {
            "resourceDomains": [
                "https://fonts.googleapis.com",
                "https://fonts.gstatic.com",
            ],
            "connectDomains": [
                "http://127.0.0.1:*",
                "ws://127.0.0.1:*",
                "https://*.lim.run",
                "wss://*.lim.run",
            ],
        },
    }
}

OPEN_PANEL_TOOL_META: dict[str, Any] = {
    "ui": {
        "resourceUri": APP_RESOURCE_URI,
        "visibility": ["model", "app"],
    },
    "openai/outputTemplate": APP_RESOURCE_URI,
    "com.google.antigravity/ui": {
        "entrypoints": [
            {
                "type": "aux_pane",
                "title": "Human Review Panel",
                "hideFloatingComposer": True,
            },
            {
                "type": "global",
                "title": "Human Review Panel",
            },
        ]
    },
}

APP_ONLY_META: dict[str, Any] = {
    "ui": {
        "visibility": ["app"],
    }
}

_HTML_CACHE: dict[str, Any] = {"key": None, "html": ""}


def build_self_contained_mcp_html(review_dir: Path) -> str:
    """Builds a single-file self-contained HTML document (<10 MiB) for `ui://human-review-panel/app.html`."""
    index_path = review_dir / "index.html"
    bundle_path = review_dir / "vendor" / "mcp-inline-bundle.js"
    idx_mtime = index_path.stat().st_mtime_ns if index_path.is_file() else 0
    bnd_mtime = bundle_path.stat().st_mtime_ns if bundle_path.is_file() else 0
    cache_key = (idx_mtime, bnd_mtime)
    if _HTML_CACHE["key"] == cache_key and _HTML_CACHE["html"]:
        return _HTML_CACHE["html"]

    raw_html = index_path.read_text(encoding="utf-8")
    # Remove sidecar-only relative preload script so opaque MCP App iframes make zero dead relative script requests
    cleaned_html = raw_html.replace('<script src="preload.js"></script>', "<!-- mcp-app self-contained bundle -->")

    inline_js = bundle_path.read_text(encoding="utf-8") if bundle_path.is_file() else ""
    # Escape closing script tags inside string literals so HTML parser never terminates <script> early
    safe_inline_js = re.sub(r"</(script)", r"<\/\1", inline_js, flags=re.IGNORECASE)
    injected_block = (
        "<script>\n"
        "window.__IS_MCP_APP_RESOURCE__ = true;\n"
        f"{safe_inline_js}\n"
        "</script>\n</head>"
    )
    if "</head>" in cleaned_html:
        final_html = cleaned_html.replace("</head>", injected_block, 1)
    else:
        final_html = f"<script>window.__IS_MCP_APP_RESOURCE__ = true;\n{safe_inline_js}</script>\n" + cleaned_html

    _HTML_CACHE["key"] = cache_key
    _HTML_CACHE["html"] = final_html
    return final_html


def create_human_review_mcp_server(ctx: dict[str, Any]) -> tuple[MCPServer, Any]:
    """Creates the `MCPServer` instance and its Streamable HTTP Starlette app bound to live `server.py` state."""
    review_dir: Path = ctx["review_dir"]
    snapshots_dir: Path = ctx["snapshots_dir"]
    review_store: dict[str, Any] = ctx["review_store"]
    save_persisted_state: Callable[[dict[str, Any]], None] = ctx["save_persisted_state"]
    event_bus = ctx["event_bus"]
    review_engine = ctx["review_engine"]
    preview_orchestrator = ctx["preview_orchestrator"]
    cognizance_tracker = ctx["cognizance_tracker"]
    limrun_manager = ctx["limrun_manager"]
    get_active_project_dir: Callable[[], Path] = ctx["get_active_project_dir"]
    get_active_gradle_ref: Callable[[], str] = ctx["get_active_gradle_ref"]
    get_journey_steps: Callable[[], list[dict[str, Any]]] = ctx["get_journey_steps"]
    get_server_port: Callable[[], int] = ctx["get_server_port"]
    configure_active_project: Callable[[Path], dict[str, Any]] = ctx["configure_active_project"]
    collect_preview_versions: Callable[[], dict[str, int]] = ctx["collect_preview_versions"]
    discover_sidecar_url: Callable[[], str | None] = ctx["discover_sidecar_url"]
    resolve_preview_png_path: Callable[[str, str | None], Path | None] = ctx["resolve_preview_png_path"]
    resolve_preview_bounds_path: Callable[[str], Path | None] = ctx["resolve_preview_bounds_path"]
    lookup_composable: Callable[[str, float, float], str | None] = ctx["lookup_composable"]
    list_physical_adb_devices: Callable[[], list[dict[str, Any]]] = ctx["list_physical_adb_devices"]
    read_ide_theme: Callable[[], dict[str, Any]] = ctx["read_ide_theme"]

    mcp = MCPServer(
        "human-review-panel",
        title="Human Review Panel",
        version="1.1.0",
        description=(
            "Interactive Android Compose Preview visual diff (@zumer/snapdiff + @zumer/snapdom), "
            "on-screen arrow/text annotation, freeform DRAW canvas, and physical USB / LimRun remote device streaming."
        ),
    )

    async def _build_state_snapshot(
        *,
        host_client: str = "",
        initial_step: str = "",
        initial_tab: str = "views",
    ) -> dict[str, Any]:
        if host_client:
            review_engine.detected_host_client = host_client.strip().lower()
        sidecar_url, versions = await asyncio.gather(
            asyncio.to_thread(discover_sidecar_url),
            asyncio.to_thread(collect_preview_versions),
        )
        proj_dir = get_active_project_dir()
        steps = get_journey_steps()
        return {
            "liveServer": True,
            "isMcpApp": True,
            "serverPort": get_server_port(),
            "detectedHostHint": host_client or review_engine.detected_host_client or "mcp-app",
            "syncedTheme": read_ide_theme(),
            "projectDir": str(proj_dir),
            "projectName": proj_dir.name,
            "gradleReference": get_active_gradle_ref(),
            "sidecarConnected": bool(sidecar_url),
            "antigravityAuth": review_engine.auth_mode,
            "agentBackends": review_engine.get_backends_catalog(host_client or None),
            "activeStepId": review_engine.active_step_id,
            "isRendering": preview_orchestrator.is_rendering,
            "eventSeq": event_bus.current_seq,
            "initialStep": initial_step,
            "initialTab": initial_tab if initial_tab in ("views", "draw", "remote") else "views",
            "versions": versions,
            "steps": steps,
            "annotations": review_store.get("annotations", {}),
            "comments": review_store.get("comments", {}),
            "appliedFixes": review_store.get("appliedFixes", []),
            "drawCanvas": review_store.get("drawCanvas", []),
            "cognizance": cognizance_tracker.recent_events(limit=18),
        }

    def _json_result(data: dict[str, Any], summary_text: str | None = None) -> mtypes.CallToolResult:
        txt = summary_text if summary_text is not None else json.dumps(data, ensure_ascii=False)
        return mtypes.CallToolResult(
            content=[mtypes.TextContent(type="text", text=txt)],
            structured_content=data,
        )

    # ------------------------------------------------------------------
    # 1. MCP App UI Resource (`ui://human-review-panel/app.html`)
    # ------------------------------------------------------------------

    @mcp.resource(
        APP_RESOURCE_URI,
        name="Human Review Panel",
        title="Human Review Panel",
        description="Interactive Compose Preview visual diff, annotation, DRAW canvas, and live device review UI.",
        mime_type="text/html;profile=mcp-app",
        meta=APP_RESOURCE_META,
    )
    def serve_mcp_app_html() -> str:
        return build_self_contained_mcp_html(review_dir)

    # ------------------------------------------------------------------
    # 2. Model-Visible MCP Tools (Claude Desktop, ChatGPT, Antigravity)
    # ------------------------------------------------------------------

    @mcp.tool(
        name="open_human_review_panel",
        title="Human Review Panel",
        description=(
            "Opens the interactive Human Review Panel UI for reviewing Android Jetpack Compose @Preview screens "
            "with pixel visual diffs (@zumer/snapdiff), drawing arrows & inline text labels, sketching on the DRAW "
            "canvas, and streaming physical USB or LimRun Cloud Android phones."
        ),
        meta=OPEN_PANEL_TOOL_META,
    )
    async def open_human_review_panel(
        project_dir: str = "",
        initial_step: str = "",
        tab: str = "views",
        agent_backend: str = "",
    ) -> mtypes.CallToolResult:
        if project_dir.strip():
            await asyncio.to_thread(configure_active_project, Path(project_dir.strip()).expanduser())
            await review_engine.shutdown()
            review_engine._build_config()
        if agent_backend.strip():
            review_engine.set_selected_backend(agent_backend.strip())

        snap = await _build_state_snapshot(initial_step=initial_step.strip(), initial_tab=tab.strip().lower())
        step_count = len(snap["steps"])
        anno_total = sum(len(v) for v in (snap["annotations"] or {}).values())
        summary = (
            f"Opened Human Review Panel for Android project `{snap['projectName']}` "
            f"({step_count} screens, {anno_total} active on-screen annotations, tab='{snap['initialTab']}', "
            f"active SDK='{snap['agentBackends']['effective']}')."
        )
        return _json_result(snap, summary_text=summary)

    @mcp.tool(
        name="get_review_feedback",
        title="Get Human Review Annotations & Comments",
        description=(
            "Reads the user's arrows, inline text labels (with hit-tested Jetpack Composable Kotlin file & line "
            "locations), comment threads, and freeform DRAW sketches from the Human Review Panel."
        ),
    )
    async def get_review_feedback(step_id: str = "") -> mtypes.CallToolResult:
        steps = get_journey_steps()
        all_annos = review_store.get("annotations", {})
        all_comments = review_store.get("comments", {})
        draw_items = review_store.get("drawCanvas", [])

        filtered_steps = [s for s in steps if not step_id or s["id"] == step_id]
        report_screens: list[dict[str, Any]] = []
        lines: list[str] = [f"Active Project: {get_active_project_dir()}"]

        for s in filtered_steps:
            sid = s["id"]
            cur_annos = all_annos.get(f"{sid}:current") or []
            prop_annos = all_annos.get(f"{sid}:proposed") or []
            s_comments = all_comments.get(sid) or []
            if not cur_annos and not prop_annos and not s_comments and step_id != sid:
                continue

            enriched_annos: list[dict[str, Any]] = []
            for side_name, items in (("current", cur_annos), ("proposed", prop_annos)):
                fqn = s["proposedFqn"] if side_name == "proposed" and s.get("proposedFqn") else s["currentFqn"]
                for it in items:
                    tx = float(it.get("x2", it.get("x", 50)))
                    ty = float(it.get("y2", it.get("y", 50)))
                    hit = lookup_composable(fqn, tx, ty)
                    enriched_annos.append({**it, "side": side_name, "resolvedComposable": hit})

            report_screens.append(
                {
                    "stepId": sid,
                    "step": s["step"],
                    "title": s["title"],
                    "sourceFile": s.get("sourceFile"),
                    "previewFile": s.get("previewFile"),
                    "annotations": enriched_annos,
                    "comments": s_comments,
                }
            )
            lines.append(
                f"- Step {s['step']} ({s['title']} · `{s.get('sourceFile')}`): "
                f"{len(enriched_annos)} annotations, {len(s_comments)} comments"
            )
            for ea in enriched_annos:
                lines.append(f"    • [{ea['side']}] {ea.get('kind')}: {ea.get('text') or '(arrow)'} -> {ea.get('resolvedComposable') or 'stage'}")
            for cm in s_comments[-3:]:
                lines.append(f"    • Comment ({cm.get('agentStatus')}): {cm.get('text')}")

        payload = {
            "projectDir": str(get_active_project_dir()),
            "screens": report_screens,
            "drawCanvasCount": len(draw_items),
            "drawComments": all_comments.get("_draw") or [],
        }
        if len(lines) == 1:
            lines.append("No active annotations or comments recorded yet.")
        return _json_result(payload, summary_text="\n".join(lines))

    @mcp.tool(
        name="rerender_compose_previews",
        title="Re-render Jetpack Compose Previews",
        description=(
            "Re-renders Jetpack Compose @Preview screenshots after Kotlin UI edits and pushes fresh PNGs live to "
            "any open Human Review Panel view."
        ),
    )
    async def rerender_compose_previews_tool(reason: str = "mcp_host_edit") -> mtypes.CallToolResult:
        res = await preview_orchestrator.render_all(reason=reason)
        versions = await asyncio.to_thread(collect_preview_versions)
        out = {**res, "versions": versions, "eventSeq": event_bus.current_seq}
        msg = (
            f"Compose Previews re-rendered cleanly via {res.get('engine')}."
            if res.get("ok")
            else f"Compose Preview render failed: {res.get('error')}"
        )
        return _json_result(out, summary_text=msg)

    # ------------------------------------------------------------------
    # 3. App-Only MCP Tools (`visibility: ["app"]`) for Sandboxed Iframes
    # ------------------------------------------------------------------

    @mcp.tool(name="app_get_state", meta=APP_ONLY_META)
    async def app_get_state(host_client: str = "") -> mtypes.CallToolResult:
        snap = await _build_state_snapshot(host_client=host_client)
        return _json_result(snap, summary_text="ok")

    @mcp.tool(name="app_get_preview_images", meta=APP_ONLY_META)
    async def app_get_preview_images(fqns: list[str]) -> mtypes.CallToolResult:
        steps = get_journey_steps()
        images: dict[str, str] = {}
        bounds: dict[str, Any] = {}
        for fqn in fqns[:8]:
            robo_fb = None
            for s in steps:
                if s["currentFqn"] == fqn:
                    robo_fb = s.get("roborazziCurrent")
                    break
                if s.get("proposedFqn") == fqn:
                    robo_fb = s.get("roborazziProposed")
                    break
            p = await asyncio.to_thread(resolve_preview_png_path, fqn, robo_fb)
            if p and p.is_file():
                b64 = base64.b64encode(p.read_bytes()).decode("ascii")
                images[fqn] = f"data:image/png;base64,{b64}"
            bp = await asyncio.to_thread(resolve_preview_bounds_path, fqn)
            if bp and bp.is_file():
                try:
                    bounds[fqn] = json.loads(bp.read_text(encoding="utf-8"))
                except Exception:
                    bounds[fqn] = {"fqn": fqn, "components": []}
        return _json_result({"images": images, "bounds": bounds}, summary_text=f"loaded {len(images)} images")

    @mcp.tool(name="app_poll_updates", meta=APP_ONLY_META)
    async def app_poll_updates(since_seq: int = 0, host_client: str = "") -> mtypes.CallToolResult:
        latest_seq, events = event_bus.events_since(since_seq)
        versions = await asyncio.to_thread(collect_preview_versions)
        return _json_result(
            {
                "seq": latest_seq,
                "events": events,
                "isRendering": preview_orchestrator.is_rendering,
                "activeStepId": review_engine.active_step_id,
                "antigravityAuth": review_engine.auth_mode,
                "agentBackends": review_engine.get_backends_catalog(host_client or None),
                "versions": versions,
                "cognizance": cognizance_tracker.recent_events(limit=18),
            },
            summary_text="ok",
        )

    @mcp.tool(name="app_save_annotations", meta=APP_ONLY_META)
    async def app_save_annotations(
        step_id: str,
        side: str = "proposed",
        items: list[dict[str, Any]] | None = None,
    ) -> mtypes.CallToolResult:
        clean_items = items or []
        key = f"{step_id}:{side}"
        review_store.setdefault("annotations", {})[key] = clean_items
        save_persisted_state(review_store)
        await event_bus.publish("annotations_updated", {"stepId": step_id, "side": side, "items": clean_items})
        return _json_result({"ok": True, "key": key, "count": len(clean_items)}, summary_text="saved")

    @mcp.tool(name="app_save_draw", meta=APP_ONLY_META)
    async def app_save_draw(items: list[dict[str, Any]] | None = None) -> mtypes.CallToolResult:
        clean_items = items or []
        review_store["drawCanvas"] = clean_items
        save_persisted_state(review_store)
        await event_bus.publish("draw_updated", {"count": len(clean_items)})
        return _json_result({"ok": True, "count": len(clean_items)}, summary_text="saved")

    @mcp.tool(name="app_clear_annotations", meta=APP_ONLY_META)
    async def app_clear_annotations() -> mtypes.CallToolResult:
        review_store["annotations"] = {}
        review_store["comments"] = {}
        save_persisted_state(review_store)
        await event_bus.publish("state_cleared", {})
        return _json_result({"ok": True}, summary_text="cleared")

    @mcp.tool(name="app_set_agent_backend", meta=APP_ONLY_META)
    async def app_set_agent_backend(backend: str, host_client: str = "") -> mtypes.CallToolResult:
        cat = review_engine.set_selected_backend(backend, host_client or None)
        await event_bus.publish("agent_backend_changed", cat)
        return _json_result({"ok": True, "agentBackends": cat, "antigravityAuth": review_engine.auth_mode}, summary_text="updated")

    @mcp.tool(name="app_submit_comment", meta=APP_ONLY_META)
    async def app_submit_comment(
        step_id: str,
        text: str,
        side: str = "proposed",
        annotations: list[dict[str, Any]] | None = None,
        annotated_image_data_url: str = "",
        run_agent: bool = True,
        suggested_fix_id: str = "",
        agent_backend: str = "",
        host_client: str = "",
        host_supports_chat: bool = False,
    ) -> mtypes.CallToolResult:
        proj_dir = get_active_project_dir()
        steps = get_journey_steps()
        if step_id == "_draw":
            step = {
                "id": "_draw",
                "step": 0,
                "shortTitle": "DRAW",
                "title": "Freeform DRAW Canvas Sketch",
                "sourceFile": str(proj_dir),
                "previewFile": str(proj_dir),
                "currentFqn": "",
                "proposedFqn": None,
            }
        else:
            step = next((s for s in steps if s["id"] == step_id), None)
        if step is None:
            return _json_result({"ok": False, "error": f"Unknown step {step_id}"}, summary_text="error")

        clean_text = text.strip()
        if not clean_text:
            return _json_result({"ok": False, "error": "Comment text cannot be empty"}, summary_text="error")

        comment_id = f"c_{uuid.uuid4().hex[:10]}"
        snapshot_path: Path | None = None
        if annotated_image_data_url.startswith("data:image/png;base64,"):
            raw_b64 = annotated_image_data_url.split(",", 1)[1]
            snapshot_path = snapshots_dir / f"{comment_id}.png"
            snapshot_path.write_bytes(base64.b64decode(raw_b64))

        eff_backend, eff_reason = review_engine.resolve_effective_backend(
            requested=agent_backend or None,
            host_client=host_client or None,
            host_supports_chat=host_supports_chat,
        )

        record: dict[str, Any] = {
            "id": comment_id,
            "stepId": step_id,
            "side": side,
            "text": clean_text,
            "annotations": annotations or [],
            "suggestedFixId": suggested_fix_id or None,
            "hasSnapshot": snapshot_path is not None,
            "createdAt": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
            "agentBackend": eff_backend,
            "agentBackendReason": eff_reason,
            "agentStatus": "queued" if run_agent else "note_only",
            "agentThoughts": "",
            "agentTools": [],
            "agentReply": "",
            "agentError": None,
        }
        review_store.setdefault("comments", {}).setdefault(step_id, []).append(record)
        if suggested_fix_id and suggested_fix_id not in review_store.setdefault("appliedFixes", []):
            review_store["appliedFixes"].append(suggested_fix_id)
        save_persisted_state(review_store)

        host_delegate_prompt: str | None = None
        if run_agent and eff_backend == "host_chat":
            snap_note = f"\nAnnotated frame saved at: `{snapshot_path}`" if snapshot_path else ""
            host_delegate_prompt = (
                f"[Human Review Panel Feedback]\n{review_engine.build_turn_prompt(step, record)}{snap_note}\n\n"
                "After making any Kotlin UI changes, call `rerender_compose_previews` so the Human Review Panel refreshes live."
            )

        if run_agent:
            asyncio.create_task(
                review_engine.run_comment_turn(
                    step=step,
                    comment_record=record,
                    snapshot_path=snapshot_path,
                    requested_backend=agent_backend or None,
                    host_client=host_client or None,
                    host_supports_chat=host_supports_chat,
                )
            )

        return _json_result(
            {
                "ok": True,
                "comment": record,
                "effectiveBackend": eff_backend,
                "resolutionReason": eff_reason,
                "hostDelegatePrompt": host_delegate_prompt,
            },
            summary_text="submitted",
        )

    @mcp.tool(name="app_delete_comment", meta=APP_ONLY_META)
    async def app_delete_comment(step_id: str, comment_id: str) -> mtypes.CallToolResult:
        items = review_store.setdefault("comments", {}).get(step_id, [])
        review_store["comments"][step_id] = [c for c in items if c.get("id") != comment_id]
        save_persisted_state(review_store)
        return _json_result({"ok": True}, summary_text="deleted")

    @mcp.tool(name="app_cancel_agent", meta=APP_ONLY_META)
    async def app_cancel_agent() -> mtypes.CallToolResult:
        cancelled = await review_engine.cancel_active_turn()
        return _json_result({"ok": True, "cancelled": cancelled}, summary_text="cancelled")

    @mcp.tool(name="app_switch_project", meta=APP_ONLY_META)
    async def app_switch_project(project_dir: str) -> mtypes.CallToolResult:
        info = await asyncio.to_thread(configure_active_project, Path(project_dir).expanduser())
        await review_engine.shutdown()
        review_engine._build_config()
        steps = get_journey_steps()
        await event_bus.publish("project_changed", {**info, "steps": steps})
        return _json_result({"ok": True, **info, "steps": steps}, summary_text="switched")

    @mcp.tool(name="app_remote_devices", meta=APP_ONLY_META)
    async def app_remote_devices() -> mtypes.CallToolResult:
        usb_devices, lim_instances = await asyncio.gather(
            asyncio.to_thread(list_physical_adb_devices),
            asyncio.to_thread(limrun_manager.list_instances_sync),
        )
        return _json_result(
            {
                "usbDevices": usb_devices,
                "limrunInstances": lim_instances,
                "limrunConfigured": limrun_manager.is_configured(),
            },
            summary_text="ok",
        )

    @mcp.tool(name="app_usb_frame", meta=APP_ONLY_META)
    async def app_usb_frame(serial: str) -> mtypes.CallToolResult:
        if serial.startswith("emulator-") or not re.match(r"^[A-Za-z0-9._:-]+$", serial):
            return _json_result({"ok": False, "error": "Only physical ADB phones permitted (Law 4)"}, summary_text="blocked")
        adb_bin = shutil.which("adb") or "/opt/homebrew/bin/adb"
        png_bytes = await asyncio.to_thread(
            subprocess.check_output,
            [adb_bin, "-s", serial, "exec-out", "screencap", "-p"],
            timeout=6.0,
        )
        b64 = base64.b64encode(png_bytes).decode("ascii")
        return _json_result({"ok": True, "dataUrl": f"data:image/png;base64,{b64}"}, summary_text="frame")

    @mcp.tool(name="app_usb_input", meta=APP_ONLY_META)
    async def app_usb_input(
        serial: str,
        kind: str,
        x1: int = 0,
        y1: int = 0,
        x2: int = 0,
        y2: int = 0,
        duration_ms: int = 180,
        key_code: str = "4",
        text: str = "",
    ) -> mtypes.CallToolResult:
        if serial.startswith("emulator-") or not re.match(r"^[A-Za-z0-9._:-]+$", serial):
            return _json_result({"ok": False, "error": "Only physical ADB phones permitted (Law 4)"}, summary_text="blocked")
        adb_bin = shutil.which("adb") or "/opt/homebrew/bin/adb"
        if kind == "tap":
            cmd = [adb_bin, "-s", serial, "shell", "input", "tap", str(x1), str(y1)]
        elif kind == "swipe":
            cmd = [adb_bin, "-s", serial, "shell", "input", "swipe", str(x1), str(y1), str(x2), str(y2), str(max(40, duration_ms))]
        elif kind == "key":
            cmd = [adb_bin, "-s", serial, "shell", "input", "keyevent", str(key_code)]
        elif kind == "text":
            escaped = text.replace(" ", "%s").replace("'", "")
            cmd = [adb_bin, "-s", serial, "shell", "input", "text", escaped]
        else:
            return _json_result({"ok": False, "error": f"Unsupported input kind {kind}"}, summary_text="error")
        await asyncio.to_thread(subprocess.run, cmd, capture_output=True, timeout=5.0)
        return _json_result({"ok": True}, summary_text="ok")

    @mcp.tool(name="app_limrun_create", meta=APP_ONLY_META)
    async def app_limrun_create(os_version: str = "15", model: str = "phone") -> mtypes.CallToolResult:
        inst = await asyncio.to_thread(limrun_manager.create_instance_sync, os_version, model)
        await event_bus.publish("remote_devices_changed", {"created": inst["id"]})
        return _json_result({"ok": True, "instance": inst}, summary_text="created")

    @mcp.tool(name="app_limrun_delete", meta=APP_ONLY_META)
    async def app_limrun_delete(instance_id: str) -> mtypes.CallToolResult:
        if not re.match(r"^[A-Za-z0-9_-]+$", instance_id):
            return _json_result({"ok": False, "error": "Invalid instance id"}, summary_text="error")
        await asyncio.to_thread(limrun_manager.delete_instance_sync, instance_id)
        await event_bus.publish("remote_devices_changed", {"deleted": instance_id})
        return _json_result({"ok": True, "deleted": instance_id}, summary_text="deleted")

    # Streamable HTTP Starlette app with JSON responses (avoids 1 MiB SSE line limit) & tunnel Host-header support
    mcp_starlette = mcp.streamable_http_app(
        streamable_http_path="/mcp",
        json_response=True,
        transport_security=TransportSecuritySettings(enable_dns_rebinding_protection=False),
    )
    return mcp, mcp_starlette
