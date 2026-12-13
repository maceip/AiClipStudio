"""Pluggable Multi-Vendor Agent SDK Router for the Universal Human Review Panel.

Supports four real execution backends for responding to annotated UI screens & applying Kotlin fixes:
1. `antigravity` — Google Antigravity SDK (`google.antigravity.Agent`)
2. `claude`      — Anthropic Claude Agent SDK (`claude_agent_sdk.ClaudeSDKClient` / Claude Code harness)
3. `openai`      — OpenAI Agents SDK (`agents.Agent` + `Runner.run_streamed`, with `codex exec --json` CLI fallback)
4. `host_chat`   — MCP App Host Conversation Passthrough (`ui/update-model-context` + `ui/message` / `window.openai.sendFollowUpMessage`)
"""

from __future__ import annotations

import asyncio
import base64
import contextlib
import json
import logging
import os
import re
import shutil
import subprocess
import uuid
from collections.abc import AsyncIterator, Awaitable, Callable
from pathlib import Path
from typing import Any

from google.antigravity import Agent as AgyAgent
from google.antigravity import Image as AgyImage
from google.antigravity import LiteRTAgentConfig, LocalAgentConfig
from google.antigravity import types as agy_types
from google.antigravity.hooks import policy as agy_policy

logger = logging.getLogger("journey_review.agent_backends")

VALID_BACKENDS = ("auto", "antigravity", "claude", "openai", "host_chat")


def _load_env_key(var_name: str, repo_root: Path) -> str:
    val = os.environ.get(var_name, "").strip()
    if val:
        return val
    for candidate in (Path(os.path.expanduser("~/trap/.env")), repo_root / ".env"):
        if not candidate.is_file():
            continue
        with contextlib.suppress(OSError):
            for raw in candidate.read_text(encoding="utf-8").splitlines():
                line = raw.strip()
                if not line or line.startswith("#") or "=" not in line:
                    continue
                k, v = line.split("=", 1)
                if k.strip() == var_name:
                    cleaned = v.strip().strip('"').strip("'")
                    if cleaned:
                        return cleaned
    return ""


def _summarize_tool_args(args: Any) -> str:
    if isinstance(args, str):
        return args[:160]
    if not isinstance(args, dict) or not args:
        return ""
    for key in ("Path", "path", "relative_path", "file_path", "TargetFile", "CommandLine", "command", "Query", "pattern", "reason"):
        if key in args and args[key]:
            return f"{key}={str(args[key])[:120]}"
    raw = json.dumps(args, ensure_ascii=False)
    return raw[:140] + ("…" if len(raw) > 140 else "")


def _summarize_tool_result(res: Any) -> str:
    if res is None:
        return "ok"
    if isinstance(res, list):
        parts = []
        for item in res:
            if isinstance(item, dict) and item.get("text"):
                parts.append(str(item["text"]))
            else:
                parts.append(str(item))
        s = " ".join(parts).strip().replace("\n", " ")
    else:
        s = str(res).strip().replace("\n", " ")
    return s[:180] + ("…" if len(s) > 180 else "")


def _safe_resolve_in_workspace(workspace_dir: Path, relative_or_abs: str) -> Path:
    ws_resolved = workspace_dir.resolve()
    cand = Path(relative_or_abs)
    target = (cand if cand.is_absolute() else (ws_resolved / cand)).resolve()
    if target != ws_resolved and ws_resolved not in target.parents:
        raise ValueError(f"Path '{relative_or_abs}' is outside active workspace '{ws_resolved}'")
    return target


class MultiSdkReviewEngine:
    """Routes UI review turns across Antigravity SDK, Claude Agent SDK, OpenAI Agents SDK, and Host Chat Passthrough."""

    def __init__(
        self,
        *,
        repo_root: Path,
        state_dir: Path,
        get_active_project_dir: Callable[[], Path],
        detect_gcp_project: Callable[[], str | None],
        universal_instructions: str,
        aiclipstudio_instructions: str,
        rerender_fn: Callable[[str], Awaitable[dict[str, Any]]],
        publish_event: Callable[[str, dict[str, Any]], Awaitable[None]],
        lookup_composable_fn: Callable[[str, float, float], str | None],
        format_cognizance_fn: Callable[[], str],
        latest_kotlin_mtime_fn: Callable[[], int],
        finalize_comment_fn: Callable[..., None],
    ) -> None:
        self._repo_root = repo_root
        self._state_dir = state_dir
        self._get_project_dir = get_active_project_dir
        self._detect_gcp_project = detect_gcp_project
        self._universal_instructions = universal_instructions
        self._aiclipstudio_instructions = aiclipstudio_instructions
        self._rerender_fn = rerender_fn
        self._publish_event = publish_event
        self._lookup_composable = lookup_composable_fn
        self._format_cognizance = format_cognizance_fn
        self._latest_kotlin_mtime = latest_kotlin_mtime_fn
        self._finalize_comment = finalize_comment_fn

        self._turn_lock = asyncio.Lock()
        self._active_task: asyncio.Task[Any] | None = None
        self.active_step_id: str | None = None

        # Selected backend preference ("auto" | "antigravity" | "claude" | "openai" | "host_chat")
        self.selected_backend: str = os.environ.get("REVIEW_AGENT_BACKEND", "auto").strip().lower()
        if self.selected_backend not in VALID_BACKENDS:
            self.selected_backend = "auto"
        self.detected_host_client: str = "antigravity"

        # Google Antigravity SDK state
        self._agy_cm: AgyAgent | None = None
        self._agy_agent: AgyAgent | None = None
        self._agy_active_response: agy_types.ChatResponse | None = None
        self._agy_auth_detail: str = "uninitialized"

        # Claude Agent SDK state
        self._claude_active_client: Any | None = None

        # OpenAI / Codex subprocess state
        self._codex_active_proc: asyncio.subprocess.Process | None = None

    # ------------------------------------------------------------------
    # Readiness & Resolution
    # ------------------------------------------------------------------

    def _antigravity_status(self) -> tuple[bool, str]:
        litert = os.environ.get("AGY_LITERT_MODEL_PATH")
        if litert and Path(os.path.expanduser(litert)).is_file():
            return True, f"LiteRT ({Path(litert).name})"
        if _load_env_key("GEMINI_API_KEY", self._repo_root) or _load_env_key("GOOGLE_API_KEY", self._repo_root):
            return True, "Gemini API Key"
        proj = self._detect_gcp_project()
        if proj:
            loc = os.environ.get("GOOGLE_CLOUD_LOCATION", "global")
            return True, f"Vertex ADC ({proj} · {loc})"
        return False, "Missing GEMINI_API_KEY / Vertex ADC"

    def _claude_status(self) -> tuple[bool, str]:
        if _load_env_key("ANTHROPIC_API_KEY", self._repo_root):
            return True, "Claude Agent SDK (ANTHROPIC_API_KEY)"
        claude_bin = shutil.which("claude") or os.path.expanduser("~/.local/bin/claude")
        claude_home = Path(os.path.expanduser("~/.claude"))
        if Path(claude_bin).is_file() and claude_home.exists():
            return True, "Claude Agent SDK (Claude CLI Session)"
        return False, "Missing ANTHROPIC_API_KEY / Claude CLI login"

    def _openai_status(self) -> tuple[bool, str]:
        if _load_env_key("OPENAI_API_KEY", self._repo_root):
            return True, "OpenAI Agents SDK (OPENAI_API_KEY)"
        codex_bin = shutil.which("codex")
        codex_auth = Path(os.path.expanduser("~/.codex/auth.json"))
        if codex_bin and codex_auth.is_file():
            return True, "OpenAI Codex CLI (ChatGPT Auth)"
        return False, "Missing OPENAI_API_KEY / Codex login"

    def get_backends_catalog(self, host_client: str | None = None) -> dict[str, Any]:
        host = (host_client or self.detected_host_client or "antigravity").lower()
        agy_ok, agy_label = self._antigravity_status()
        cl_ok, cl_label = self._claude_status()
        oa_ok, oa_label = self._openai_status()
        resolved, reason = self.resolve_effective_backend(
            requested=self.selected_backend,
            host_client=host,
            host_supports_chat=host in ("claude", "claude-desktop", "chatgpt", "openai", "mcp-app"),
        )
        return {
            "selected": self.selected_backend,
            "effective": resolved,
            "resolutionReason": reason,
            "detectedHost": host,
            "backends": [
                {"id": "auto", "label": "Auto", "ready": True, "detail": f"Matches host ({resolved})"},
                {"id": "antigravity", "label": "Antigravity", "ready": agy_ok, "detail": agy_label},
                {"id": "claude", "label": "Claude SDK", "ready": cl_ok, "detail": cl_label},
                {"id": "openai", "label": "OpenAI SDK", "ready": oa_ok, "detail": oa_label},
                {"id": "host_chat", "label": "Host Chat", "ready": True, "detail": "MCP ui/message passthrough"},
            ],
        }

    @property
    def auth_mode(self) -> str:
        cat = self.get_backends_catalog()
        eff = cat["effective"]
        for b in cat["backends"]:
            if b["id"] == eff:
                return f"{b['label']} · {b['detail']}"
        return self._agy_auth_detail

    def set_selected_backend(self, backend: str, host_client: str | None = None) -> dict[str, Any]:
        norm = (backend or "auto").strip().lower()
        if norm not in VALID_BACKENDS:
            raise ValueError(f"Unsupported backend '{backend}'. Expected one of {VALID_BACKENDS}")
        self.selected_backend = norm
        if host_client:
            self.detected_host_client = host_client.strip().lower()
        return self.get_backends_catalog()

    def resolve_effective_backend(
        self,
        *,
        requested: str | None = None,
        host_client: str | None = None,
        host_supports_chat: bool = False,
    ) -> tuple[str, str]:
        req = (requested or self.selected_backend or "auto").strip().lower()
        host = (host_client or self.detected_host_client or "antigravity").strip().lower()
        agy_ok, _ = self._antigravity_status()
        cl_ok, _ = self._claude_status()
        oa_ok, _ = self._openai_status()

        if req == "host_chat":
            return "host_chat", "explicit_host_chat"

        if req == "auto":
            if "claude" in host:
                if cl_ok:
                    return "claude", "matched_claude_host"
                if host_supports_chat:
                    return "host_chat", "fallback_host_chat_missing_claude_key"
            elif "chatgpt" in host or "openai" in host:
                if oa_ok:
                    return "openai", "matched_chatgpt_host"
                if host_supports_chat:
                    return "host_chat", "fallback_host_chat_missing_openai_key"
            else:
                if agy_ok:
                    return "antigravity", "matched_antigravity_host"
            # Cross-SDK local availability fallback
            if agy_ok:
                return "antigravity", "fallback_available_antigravity"
            if cl_ok:
                return "claude", "fallback_available_claude"
            if oa_ok:
                return "openai", "fallback_available_openai"
            return "host_chat", "fallback_host_chat"

        # Explicit SDK choice ("antigravity" | "claude" | "openai"):
        # Per approved decision A1, auto-fallback to Host Chat Passthrough if credentials are missing inside an MCP host.
        if req == "claude":
            if cl_ok:
                return "claude", "explicit_claude"
            if host_supports_chat:
                return "host_chat", "fallback_host_chat_missing_claude_key"
            return "claude", "explicit_claude_unauthenticated"
        if req == "openai":
            if oa_ok:
                return "openai", "explicit_openai"
            if host_supports_chat:
                return "host_chat", "fallback_host_chat_missing_openai_key"
            return "openai", "explicit_openai_unauthenticated"
        if req == "antigravity":
            if agy_ok:
                return "antigravity", "explicit_antigravity"
            if host_supports_chat:
                return "host_chat", "fallback_host_chat_missing_antigravity_key"
            return "antigravity", "explicit_antigravity_unauthenticated"
        return "antigravity", "default"

    # ------------------------------------------------------------------
    # Shared System Instructions & Prompt Builder
    # ------------------------------------------------------------------

    def _build_system_instructions(self, backend_label: str) -> str:
        project_dir = self._get_project_dir()
        base = self._universal_instructions.replace(
            "Google Antigravity SDK UI & Runtime Engineer",
            f"{backend_label} UI & Runtime Engineer",
        )
        if project_dir == self._repo_root:
            base += "\n" + self._aiclipstudio_instructions
        else:
            for rule_doc in ("AGENTS.md", "GEMINI.md", "CLAUDE.md"):
                rp = project_dir / rule_doc
                if rp.is_file():
                    with contextlib.suppress(OSError):
                        base += f"\n\nPROJECT RULES ({rp.name}):\n" + rp.read_text(encoding="utf-8")[:4000]
        return base

    def build_turn_prompt(self, step: dict[str, Any], comment_record: dict[str, Any]) -> str:
        project_dir = self._get_project_dir()
        step_id = step["id"]
        prompt_lines = [
            f"Active Android Project: `{project_dir.name}` (`{project_dir}`)",
            f"Screen: Step {step['step']} — {step['title']} (`{step_id}`)",
            f"Target view variant: {comment_record.get('side', 'current')}",
            f"Primary screen Kotlin file: `{step['sourceFile']}`",
            f"Compose @Preview Kotlin file: `{step['previewFile']}` (Current FQN `{step['currentFqn']}`, Proposed FQN `{step.get('proposedFqn')}`)",
        ]
        live_ctx = self._format_cognizance()
        if live_ctx:
            prompt_lines.append(live_ctx)
        if step.get("verifiedInHead"):
            prompt_lines.append(f"Verified already landed in HEAD: {step['verifiedInHead']}")
        if step.get("unfinishedGaps"):
            prompt_lines.append("Audited unfinished swarm/runtime gaps on this screen:")
            for gap in step["unfinishedGaps"]:
                prompt_lines.append(f"  - {gap}")
        annotations = comment_record.get("annotations") or []
        if annotations:
            prompt_lines.append("\nUser on-screen annotations (arrows & text overlays drawn on this rendered Compose view):")
            target_fqn = (
                step["proposedFqn"]
                if comment_record.get("side") == "proposed" and step.get("proposedFqn")
                else step["currentFqn"]
            )
            for idx, ann in enumerate(annotations, start=1):
                if ann.get("kind") == "arrow":
                    hit = self._lookup_composable(target_fqn, float(ann.get("x2", 50)), float(ann.get("y2", 50)))
                    hit_note = f" -> points at `{hit}`" if hit else ""
                    label_note = f' labeled "{ann["text"]}"' if ann.get("text") else ""
                    prompt_lines.append(
                        f"  {idx}. Arrow from ({float(ann.get('x1', 0)):.1f}%, {float(ann.get('y1', 0)):.1f}%) "
                        f"to ({float(ann.get('x2', 0)):.1f}%, {float(ann.get('y2', 0)):.1f}%){label_note}{hit_note}"
                    )
                elif ann.get("kind") == "text":
                    hit = self._lookup_composable(target_fqn, float(ann.get("x", 50)), float(ann.get("y", 50)))
                    hit_note = f" (over `{hit}`)" if hit else ""
                    prompt_lines.append(
                        f'  {idx}. Text overlay at ({float(ann.get("x", 0)):.1f}%, {float(ann.get("y", 0)):.1f}%): "{ann.get("text", "")}"{hit_note}'
                    )
        prompt_lines.append(f"\nUser instruction / comment:\n{comment_record['text']}")
        return "\n".join(prompt_lines)

    # ------------------------------------------------------------------
    # Lifecycle & Cancellation
    # ------------------------------------------------------------------

    def _build_config(self) -> LocalAgentConfig | LiteRTAgentConfig:
        """Backwards-compatible helper rebuilding Google Antigravity SDK config on project switch."""
        project_dir = self._get_project_dir()

        async def rerender_compose_previews(reason: str = "agent_edit") -> str:
            """Re-renders all Jetpack Compose @Preview views and live-pushes updated PNGs to the review panel.

            Args:
                reason: Short description of the UI edit that was just saved.
            """
            res = await self._rerender_fn(reason)
            if res.get("ok"):
                return f"Compose Previews re-rendered cleanly via {res.get('engine')} and pushed live."
            out_lines = "\n".join(res.get("output") or [])
            return f"Compose Preview render FAILED: {res.get('error')}\n{out_lines}"

        app_data = str(self._state_dir / "agy_brain")
        Path(app_data).mkdir(parents=True, exist_ok=True)
        ws_list = [str(project_dir)]
        sys_instructions = self._build_system_instructions("Google Antigravity SDK")

        litert_model = os.environ.get("AGY_LITERT_MODEL_PATH")
        if litert_model and Path(os.path.expanduser(litert_model)).is_file():
            self._agy_auth_detail = f"LiteRT ({Path(litert_model).name})"
            return LiteRTAgentConfig(
                model_path=os.path.expanduser(litert_model),
                system_instructions=sys_instructions,
                workspaces=ws_list,
                tools=[rerender_compose_previews],
                policies=[agy_policy.allow_all()],
                app_data_dir=app_data,
            )

        api_key = _load_env_key("GEMINI_API_KEY", self._repo_root) or _load_env_key("GOOGLE_API_KEY", self._repo_root)
        if api_key:
            self._agy_auth_detail = "Gemini API Key"
            return LocalAgentConfig(
                api_key=api_key,
                system_instructions=sys_instructions,
                capabilities=agy_types.CapabilitiesConfig(),
                workspaces=ws_list,
                tools=[rerender_compose_previews],
                policies=[agy_policy.allow_all()],
                app_data_dir=app_data,
            )

        project = self._detect_gcp_project()
        location = os.environ.get("GOOGLE_CLOUD_LOCATION", "global")
        if project:
            self._agy_auth_detail = f"Vertex ADC ({project} · {location})"
            return LocalAgentConfig(
                vertex=True,
                project=project,
                location=location,
                system_instructions=sys_instructions,
                capabilities=agy_types.CapabilitiesConfig(),
                workspaces=ws_list,
                tools=[rerender_compose_previews],
                policies=[agy_policy.allow_all()],
                app_data_dir=app_data,
            )

        self._agy_auth_detail = "Missing GEMINI_API_KEY / ADC"
        return LocalAgentConfig(
            system_instructions=sys_instructions,
            capabilities=agy_types.CapabilitiesConfig(),
            workspaces=ws_list,
            tools=[rerender_compose_previews],
            policies=[agy_policy.allow_all()],
            app_data_dir=app_data,
        )

    async def _ensure_agy_agent(self) -> AgyAgent:
        if self._agy_agent is not None:
            return self._agy_agent
        cfg = self._build_config()
        cm = AgyAgent(config=cfg)
        self._agy_agent = await cm.__aenter__()
        self._agy_cm = cm
        logger.info("Google Antigravity SDK initialized (%s)", self._agy_auth_detail)
        return self._agy_agent

    async def shutdown(self) -> None:
        if self._agy_cm is not None:
            with contextlib.suppress(Exception):
                await self._agy_cm.__aexit__(None, None, None)
            self._agy_cm = None
            self._agy_agent = None
        if self._claude_active_client is not None:
            with contextlib.suppress(Exception):
                await self._claude_active_client.disconnect()
            self._claude_active_client = None
        if self._codex_active_proc is not None and self._codex_active_proc.returncode is None:
            with contextlib.suppress(Exception):
                self._codex_active_proc.terminate()
            self._codex_active_proc = None

    async def cancel_active_turn(self) -> bool:
        cancelled = False
        if self._agy_active_response is not None:
            with contextlib.suppress(Exception):
                await self._agy_active_response.cancel()
            cancelled = True
        if self._claude_active_client is not None:
            with contextlib.suppress(Exception):
                await self._claude_active_client.interrupt()
            cancelled = True
        if self._codex_active_proc is not None and self._codex_active_proc.returncode is None:
            with contextlib.suppress(Exception):
                self._codex_active_proc.terminate()
            cancelled = True
        task = self._active_task
        if task is not None and not task.done():
            task.cancel()
            cancelled = True
        self._agy_active_response = None
        self.active_step_id = None
        return cancelled

    # ------------------------------------------------------------------
    # Unified Turn Dispatcher
    # ------------------------------------------------------------------

    async def run_comment_turn(
        self,
        *,
        step: dict[str, Any],
        comment_record: dict[str, Any],
        snapshot_path: Path | None,
        requested_backend: str | None = None,
        host_client: str | None = None,
        host_supports_chat: bool = False,
    ) -> None:
        step_id = step["id"]
        comment_id = comment_record["id"]
        if host_client:
            self.detected_host_client = host_client.strip().lower()

        effective_backend, resolution_reason = self.resolve_effective_backend(
            requested=requested_backend or self.selected_backend,
            host_client=host_client or self.detected_host_client,
            host_supports_chat=host_supports_chat,
        )
        comment_record["agentBackend"] = effective_backend
        comment_record["agentBackendReason"] = resolution_reason

        async with self._turn_lock:
            self._active_task = asyncio.current_task()
            self.active_step_id = step_id
            kt_mtime_before = self._latest_kotlin_mtime()
            prompt_text = self.build_turn_prompt(step, comment_record)

            if effective_backend == "host_chat":
                await self._run_host_chat_passthrough(
                    step_id=step_id,
                    comment_id=comment_id,
                    prompt_text=prompt_text,
                    snapshot_path=snapshot_path,
                    resolution_reason=resolution_reason,
                )
                self._active_task = None
                self.active_step_id = None
                return

            await self._publish_event(
                "agent_event",
                {
                    "kind": "turn_start",
                    "stepId": step_id,
                    "commentId": comment_id,
                    "backend": effective_backend,
                    "authMode": self.auth_mode,
                },
            )

            thoughts_buf: list[str] = []
            text_buf: list[str] = []
            tool_events: list[dict[str, Any]] = []
            state_flags = {"rerender_called": False}
            usage_dict: dict[str, Any] | None = None

            try:
                async with asyncio.timeout(150.0):
                    if effective_backend == "antigravity":
                        usage_dict = await self._execute_antigravity_turn(
                            step_id=step_id,
                            comment_id=comment_id,
                            prompt_text=prompt_text,
                            snapshot_path=snapshot_path,
                            thoughts_buf=thoughts_buf,
                            text_buf=text_buf,
                            tool_events=tool_events,
                            state_flags=state_flags,
                        )
                    elif effective_backend == "claude":
                        usage_dict = await self._execute_claude_sdk_turn(
                            step_id=step_id,
                            comment_id=comment_id,
                            prompt_text=prompt_text,
                            snapshot_path=snapshot_path,
                            thoughts_buf=thoughts_buf,
                            text_buf=text_buf,
                            tool_events=tool_events,
                            state_flags=state_flags,
                        )
                    elif effective_backend == "openai":
                        usage_dict = await self._execute_openai_sdk_turn(
                            step_id=step_id,
                            comment_id=comment_id,
                            prompt_text=prompt_text,
                            snapshot_path=snapshot_path,
                            thoughts_buf=thoughts_buf,
                            text_buf=text_buf,
                            tool_events=tool_events,
                            state_flags=state_flags,
                        )
                    else:
                        raise RuntimeError(f"Unknown backend: {effective_backend}")

                kt_mtime_after = self._latest_kotlin_mtime()
                if kt_mtime_after > kt_mtime_before and not state_flags["rerender_called"]:
                    await self._publish_event(
                        "agent_event",
                        {
                            "kind": "tool_call",
                            "stepId": step_id,
                            "commentId": comment_id,
                            "toolId": "auto_rerender",
                            "tool": "rerender_compose_previews",
                            "args": "Kotlin source updated — refreshing live Compose Previews",
                        },
                    )
                    render_res = await self._rerender_fn(f"{effective_backend}_turn:{step_id}")
                    await self._publish_event(
                        "agent_event",
                        {
                            "kind": "tool_result",
                            "stepId": step_id,
                            "commentId": comment_id,
                            "tool": "rerender_compose_previews",
                            "isError": not render_res.get("ok"),
                            "summary": (
                                f"Live Compose Previews refreshed via {render_res.get('engine')}"
                                if render_res.get("ok")
                                else str(render_res.get("error"))
                            ),
                        },
                    )

                reply_text = "".join(text_buf).strip()
                thoughts_text = "".join(thoughts_buf).strip()
                self._finalize_comment(
                    step_id,
                    comment_id,
                    status="completed",
                    thoughts=thoughts_text,
                    tools=tool_events,
                    reply=reply_text,
                    usage=usage_dict,
                    backend=effective_backend,
                )
                await self._publish_event(
                    "agent_event",
                    {
                        "kind": "turn_done",
                        "stepId": step_id,
                        "commentId": comment_id,
                        "backend": effective_backend,
                        "reply": reply_text,
                        "thoughts": thoughts_text,
                        "tools": tool_events,
                        "usage": usage_dict,
                    },
                )
            except asyncio.CancelledError:
                self._finalize_comment(
                    step_id,
                    comment_id,
                    status="cancelled",
                    thoughts="".join(thoughts_buf).strip(),
                    tools=tool_events,
                    reply="".join(text_buf).strip(),
                    error="Cancelled by user",
                    backend=effective_backend,
                )
                await self._publish_event(
                    "agent_event",
                    {
                        "kind": "turn_error",
                        "stepId": step_id,
                        "commentId": comment_id,
                        "backend": effective_backend,
                        "error": "Cancelled by user",
                    },
                )
            except Exception as exc:
                logger.exception("Review agent turn error (%s)", effective_backend)
                if effective_backend == "antigravity":
                    await self.shutdown()
                err_str = f"{type(exc).__name__}: {exc}"
                self._finalize_comment(
                    step_id,
                    comment_id,
                    status="error",
                    thoughts="".join(thoughts_buf).strip(),
                    tools=tool_events,
                    reply="".join(text_buf).strip(),
                    error=err_str,
                    backend=effective_backend,
                )
                await self._publish_event(
                    "agent_event",
                    {
                        "kind": "turn_error",
                        "stepId": step_id,
                        "commentId": comment_id,
                        "backend": effective_backend,
                        "error": err_str,
                    },
                )
            finally:
                self._active_task = None
                self._agy_active_response = None
                self._claude_active_client = None
                self._codex_active_proc = None
                self.active_step_id = None

    # ------------------------------------------------------------------
    # Backend 1: Google Antigravity SDK
    # ------------------------------------------------------------------

    async def _execute_antigravity_turn(
        self,
        *,
        step_id: str,
        comment_id: str,
        prompt_text: str,
        snapshot_path: Path | None,
        thoughts_buf: list[str],
        text_buf: list[str],
        tool_events: list[dict[str, Any]],
        state_flags: dict[str, bool],
    ) -> dict[str, Any] | None:
        agent = await self._ensure_agy_agent()
        prompt_content: Any = (
            [prompt_text, AgyImage.from_file(str(snapshot_path))]
            if snapshot_path and snapshot_path.is_file()
            else prompt_text
        )
        response = await agent.chat(prompt_content)
        self._agy_active_response = response
        async for chunk in response.chunks:
            if isinstance(chunk, agy_types.Thought):
                thoughts_buf.append(chunk.text)
                await self._publish_event(
                    "agent_event",
                    {"kind": "thought", "stepId": step_id, "commentId": comment_id, "delta": chunk.text},
                )
            elif isinstance(chunk, agy_types.ToolCall):
                t_name = str(chunk.name.value if hasattr(chunk.name, "value") else chunk.name)
                if t_name == "rerender_compose_previews":
                    state_flags["rerender_called"] = True
                compact_args = _summarize_tool_args(chunk.args or {})
                ev = {"id": chunk.id or uuid.uuid4().hex[:8], "tool": t_name, "args": compact_args, "status": "running"}
                tool_events.append(ev)
                await self._publish_event(
                    "agent_event",
                    {
                        "kind": "tool_call",
                        "stepId": step_id,
                        "commentId": comment_id,
                        "toolId": ev["id"],
                        "tool": t_name,
                        "args": compact_args,
                    },
                )
            elif isinstance(chunk, agy_types.ToolResult):
                t_name = str(chunk.name.value if hasattr(chunk.name, "value") else chunk.name)
                summary = _summarize_tool_result(chunk.error if chunk.error else chunk.result)
                for ev in reversed(tool_events):
                    if ev["tool"] == t_name and ev["status"] == "running":
                        ev["status"] = "error" if chunk.error else "done"
                        ev["result"] = summary
                        break
                await self._publish_event(
                    "agent_event",
                    {
                        "kind": "tool_result",
                        "stepId": step_id,
                        "commentId": comment_id,
                        "tool": t_name,
                        "isError": bool(chunk.error),
                        "summary": summary,
                    },
                )
            elif isinstance(chunk, agy_types.Text):
                text_buf.append(chunk.text)
                await self._publish_event(
                    "agent_event",
                    {"kind": "text", "stepId": step_id, "commentId": comment_id, "delta": chunk.text},
                )

        if response.usage_metadata is not None:
            u = response.usage_metadata
            return {
                "promptTokens": getattr(u, "prompt_token_count", 0),
                "outputTokens": getattr(u, "candidates_token_count", 0),
                "thoughtTokens": getattr(u, "thoughts_token_count", 0),
                "totalTokens": getattr(u, "total_token_count", 0),
            }
        return None

    # ------------------------------------------------------------------
    # Backend 2: Anthropic Claude Agent SDK (`claude_agent_sdk`)
    # ------------------------------------------------------------------

    async def _execute_claude_sdk_turn(
        self,
        *,
        step_id: str,
        comment_id: str,
        prompt_text: str,
        snapshot_path: Path | None,
        thoughts_buf: list[str],
        text_buf: list[str],
        tool_events: list[dict[str, Any]],
        state_flags: dict[str, bool],
    ) -> dict[str, Any] | None:
        from claude_agent_sdk import (
            AssistantMessage,
            ClaudeAgentOptions,
            ClaudeSDKClient,
            ResultMessage,
            StreamEvent,
            TextBlock,
            ThinkingBlock,
            ToolResultBlock,
            ToolUseBlock,
            UserMessage,
            create_sdk_mcp_server,
            tool as claude_tool,
        )

        project_dir = self._get_project_dir()

        @claude_tool(
            "rerender_compose_previews",
            "Re-renders all Jetpack Compose @Preview views and live-pushes updated PNGs to the review panel.",
            {"reason": str},
        )
        async def claude_rerender(args: dict[str, Any]) -> dict[str, Any]:
            state_flags["rerender_called"] = True
            res = await self._rerender_fn(str(args.get("reason") or "claude_sdk_edit"))
            msg = (
                f"Compose Previews re-rendered cleanly via {res.get('engine')}."
                if res.get("ok")
                else f"Compose Preview render FAILED: {res.get('error')}"
            )
            return {"content": [{"type": "text", "text": msg}], "is_error": not res.get("ok")}

        inproc_mcp = create_sdk_mcp_server(name="review", version="1.0.0", tools=[claude_rerender])
        clean_env = {k: v for k, v in os.environ.items() if k != "CLAUDECODE"}
        api_key = _load_env_key("ANTHROPIC_API_KEY", self._repo_root)
        if api_key:
            clean_env["ANTHROPIC_API_KEY"] = api_key

        cli_path = shutil.which("claude") or os.path.expanduser("~/.local/bin/claude")
        opts_kwargs: dict[str, Any] = {
            "cwd": str(project_dir),
            "system_prompt": self._build_system_instructions("Anthropic Claude Agent SDK"),
            "allowed_tools": [
                "Read",
                "Edit",
                "Write",
                "Bash",
                "Glob",
                "Grep",
                "mcp__review__rerender_compose_previews",
            ],
            "mcp_servers": {"review": inproc_mcp},
            "permission_mode": "acceptEdits",
            "include_partial_messages": True,
            "env": clean_env,
        }
        if Path(cli_path).is_file():
            opts_kwargs["cli_path"] = cli_path
        if os.environ.get("CLAUDE_REVIEW_MODEL"):
            opts_kwargs["model"] = os.environ["CLAUDE_REVIEW_MODEL"]

        options = ClaudeAgentOptions(**opts_kwargs)

        content_blocks: list[dict[str, Any]] = []
        if snapshot_path and snapshot_path.is_file():
            b64_img = base64.b64encode(snapshot_path.read_bytes()).decode("ascii")
            content_blocks.append(
                {
                    "type": "image",
                    "source": {
                        "type": "base64",
                        "media_type": "image/png",
                        "data": b64_img,
                    },
                }
            )
            prompt_text = f"{prompt_text}\n\n(Annotated screenshot also saved on disk at `{snapshot_path}`)"
        content_blocks.append({"type": "text", "text": prompt_text})

        async def _single_user_turn() -> AsyncIterator[dict[str, Any]]:
            yield {
                "type": "user",
                "message": {"role": "user", "content": content_blocks},
                "parent_tool_use_id": None,
                "session_id": "default",
            }

        saw_stream_text = False
        saw_stream_thought = False
        tool_id_map: dict[str, dict[str, Any]] = {}
        usage_out: dict[str, Any] | None = None

        async with ClaudeSDKClient(options=options) as client:
            self._claude_active_client = client
            await client.query(_single_user_turn())
            async for message in client.receive_response():
                if isinstance(message, StreamEvent):
                    ev_obj = message.event or {}
                    if ev_obj.get("type") == "content_block_delta":
                        delta = ev_obj.get("delta") or {}
                        dtype = delta.get("type")
                        if dtype == "text_delta" and delta.get("text"):
                            saw_stream_text = True
                            txt = str(delta["text"])
                            text_buf.append(txt)
                            await self._publish_event(
                                "agent_event",
                                {"kind": "text", "stepId": step_id, "commentId": comment_id, "delta": txt},
                            )
                        elif dtype == "thinking_delta" and delta.get("thinking"):
                            saw_stream_thought = True
                            th = str(delta["thinking"])
                            thoughts_buf.append(th)
                            await self._publish_event(
                                "agent_event",
                                {"kind": "thought", "stepId": step_id, "commentId": comment_id, "delta": th},
                            )
                elif isinstance(message, AssistantMessage):
                    for block in message.content:
                        if isinstance(block, ThinkingBlock) and block.thinking and not saw_stream_thought:
                            thoughts_buf.append(block.thinking)
                            await self._publish_event(
                                "agent_event",
                                {"kind": "thought", "stepId": step_id, "commentId": comment_id, "delta": block.thinking},
                            )
                        elif isinstance(block, TextBlock) and block.text and not saw_stream_text:
                            text_buf.append(block.text)
                            await self._publish_event(
                                "agent_event",
                                {"kind": "text", "stepId": step_id, "commentId": comment_id, "delta": block.text},
                            )
                        elif isinstance(block, ToolUseBlock):
                            t_name = block.name
                            if "rerender_compose_previews" in t_name:
                                state_flags["rerender_called"] = True
                            compact = _summarize_tool_args(block.input or {})
                            ev = {"id": block.id or uuid.uuid4().hex[:8], "tool": t_name, "args": compact, "status": "running"}
                            tool_events.append(ev)
                            tool_id_map[ev["id"]] = ev
                            await self._publish_event(
                                "agent_event",
                                {
                                    "kind": "tool_call",
                                    "stepId": step_id,
                                    "commentId": comment_id,
                                    "toolId": ev["id"],
                                    "tool": t_name,
                                    "args": compact,
                                },
                            )
                elif isinstance(message, UserMessage) and isinstance(message.content, list):
                    for block in message.content:
                        if isinstance(block, ToolResultBlock):
                            ev = tool_id_map.get(block.tool_use_id)
                            t_name = ev["tool"] if ev else "tool"
                            summary = _summarize_tool_result(block.content)
                            is_err = bool(block.is_error)
                            if ev:
                                ev["status"] = "error" if is_err else "done"
                                ev["result"] = summary
                            await self._publish_event(
                                "agent_event",
                                {
                                    "kind": "tool_result",
                                    "stepId": step_id,
                                    "commentId": comment_id,
                                    "tool": t_name,
                                    "isError": is_err,
                                    "summary": summary,
                                },
                            )
                elif isinstance(message, ResultMessage):
                    if getattr(message, "result", None) and not text_buf:
                        res_txt = str(message.result)
                        text_buf.append(res_txt)
                        await self._publish_event(
                            "agent_event",
                            {"kind": "text", "stepId": step_id, "commentId": comment_id, "delta": res_txt},
                        )
                    u = getattr(message, "usage", None)
                    if isinstance(u, dict):
                        in_tok = int(u.get("input_tokens", 0))
                        out_tok = int(u.get("output_tokens", 0))
                        usage_out = {
                            "promptTokens": in_tok,
                            "outputTokens": out_tok,
                            "thoughtTokens": 0,
                            "totalTokens": in_tok + out_tok,
                        }
        return usage_out

    # ------------------------------------------------------------------
    # Backend 3: OpenAI Agents SDK (`openai-agents`) + Codex CLI Fallback
    # ------------------------------------------------------------------

    async def _execute_openai_sdk_turn(
        self,
        *,
        step_id: str,
        comment_id: str,
        prompt_text: str,
        snapshot_path: Path | None,
        thoughts_buf: list[str],
        text_buf: list[str],
        tool_events: list[dict[str, Any]],
        state_flags: dict[str, bool],
    ) -> dict[str, Any] | None:
        api_key = _load_env_key("OPENAI_API_KEY", self._repo_root)
        if not api_key:
            codex_bin = shutil.which("codex")
            if codex_bin and Path(os.path.expanduser("~/.codex/auth.json")).is_file():
                return await self._execute_codex_cli_turn(
                    codex_bin=codex_bin,
                    step_id=step_id,
                    comment_id=comment_id,
                    prompt_text=prompt_text,
                    snapshot_path=snapshot_path,
                    thoughts_buf=thoughts_buf,
                    text_buf=text_buf,
                    tool_events=tool_events,
                )
            raise RuntimeError("Missing OPENAI_API_KEY (and no authenticated `codex` CLI found).")

        os.environ["OPENAI_API_KEY"] = api_key
        from agents import Agent as OpenAIAgent
        from agents import Runner, function_tool, set_default_openai_key, set_tracing_disabled
        from agents.items import ToolCallItem, ToolCallOutputItem
        from agents.stream_events import RawResponsesStreamEvent, RunItemStreamEvent

        set_default_openai_key(api_key)
        set_tracing_disabled(True)
        project_dir = self._get_project_dir()

        @function_tool
        def read_project_file(relative_path: str, start_line: int = 1, end_line: int = 260) -> str:
            """Read lines from a file inside the active Android workspace."""
            target = _safe_resolve_in_workspace(project_dir, relative_path)
            if not target.is_file():
                return f"File not found: {relative_path}"
            lines = target.read_text(encoding="utf-8", errors="replace").splitlines()
            s = max(1, start_line)
            e = min(len(lines), max(s, end_line))
            numbered = [f"{ln}: {lines[ln - 1]}" for ln in range(s, e + 1)]
            return f"Showing lines {s}-{e} of {len(lines)} in {relative_path}:\n" + "\n".join(numbered)

        @function_tool
        def edit_project_file(relative_path: str, target: str, replacement: str) -> str:
            """Replace exact `target` text with `replacement` inside a file in the active Android workspace."""
            fp = _safe_resolve_in_workspace(project_dir, relative_path)
            if not fp.is_file():
                return f"ERROR: File not found: {relative_path}"
            src = fp.read_text(encoding="utf-8")
            if target not in src:
                return f"ERROR: Exact target string not found in {relative_path}"
            updated = src.replace(target, replacement, 1)
            fp.write_text(updated, encoding="utf-8")
            return f"Updated {relative_path} ({len(src)} -> {len(updated)} chars)."

        @function_tool
        def search_project_code(pattern: str, sub_path: str = "") -> str:
            """Search for a regex pattern across Kotlin/XML/Gradle files in the active Android workspace."""
            base = _safe_resolve_in_workspace(project_dir, sub_path) if sub_path else project_dir.resolve()
            rg = shutil.which("rg")
            if rg:
                proc = subprocess.run(
                    [rg, "-n", "--max-count", "40", pattern, str(base)],
                    capture_output=True,
                    text=True,
                    timeout=10,
                )
                return (proc.stdout or "No matches found.")[:4000]
            matches: list[str] = []
            rx = re.compile(pattern)
            for kt in base.rglob("*.kt"):
                with contextlib.suppress(OSError):
                    for idx, ln in enumerate(kt.read_text(encoding="utf-8", errors="ignore").splitlines(), 1):
                        if rx.search(ln):
                            matches.append(f"{kt.relative_to(project_dir)}:{idx}: {ln.strip()}")
                            if len(matches) >= 40:
                                return "\n".join(matches)
            return "\n".join(matches) if matches else "No matches found."

        @function_tool
        async def rerender_compose_previews(reason: str = "openai_sdk_edit") -> str:
            """Re-render all Jetpack Compose @Preview screens and push updated PNGs live to the review panel."""
            state_flags["rerender_called"] = True
            res = await self._rerender_fn(reason)
            if res.get("ok"):
                return f"Compose Previews re-rendered cleanly via {res.get('engine')}."
            return f"Compose Preview render FAILED: {res.get('error')}"

        content_items: list[dict[str, Any]] = [{"type": "input_text", "text": prompt_text}]
        if snapshot_path and snapshot_path.is_file():
            b64_png = base64.b64encode(snapshot_path.read_bytes()).decode("ascii")
            content_items.append(
                {
                    "type": "input_image",
                    "image_url": f"data:image/png;base64,{b64_png}",
                    "detail": "high",
                }
            )
        input_messages: list[dict[str, Any]] = [{"role": "user", "content": content_items}]

        configured_model = os.environ.get("OPENAI_REVIEW_MODEL", "").strip()
        candidate_models = [configured_model] if configured_model else ["gpt-4.1", "gpt-4o"]

        last_err: Exception | None = None
        for model_name in candidate_models:
            try:
                oa_agent = OpenAIAgent(
                    name="HumanReviewPanelEngineer",
                    model=model_name,
                    instructions=self._build_system_instructions("OpenAI Agents SDK"),
                    tools=[read_project_file, edit_project_file, search_project_code, rerender_compose_previews],
                )
                streamed = Runner.run_streamed(oa_agent, input=input_messages, max_turns=16)
                call_map: dict[str, dict[str, Any]] = {}
                async for ev in streamed.stream_events():
                    if isinstance(ev, RawResponsesStreamEvent):
                        ev_type = getattr(ev.data, "type", "")
                        if ev_type == "response.output_text.delta":
                            delta = getattr(ev.data, "delta", "")
                            if delta:
                                text_buf.append(delta)
                                await self._publish_event(
                                    "agent_event",
                                    {"kind": "text", "stepId": step_id, "commentId": comment_id, "delta": delta},
                                )
                        elif ev_type in ("response.reasoning_summary_text.delta", "response.reasoning_text.delta"):
                            delta = getattr(ev.data, "delta", "")
                            if delta:
                                thoughts_buf.append(delta)
                                await self._publish_event(
                                    "agent_event",
                                    {"kind": "thought", "stepId": step_id, "commentId": comment_id, "delta": delta},
                                )
                    elif isinstance(ev, RunItemStreamEvent):
                        if ev.name == "tool_called" and isinstance(ev.item, ToolCallItem):
                            raw = ev.item.raw_item
                            t_name = str(getattr(raw, "name", None) or getattr(ev.item, "title", None) or "tool")
                            call_id = str(getattr(raw, "call_id", None) or getattr(raw, "id", None) or uuid.uuid4().hex[:8])
                            raw_args = getattr(raw, "arguments", "")
                            parsed_args: Any = raw_args
                            if isinstance(raw_args, str):
                                with contextlib.suppress(Exception):
                                    parsed_args = json.loads(raw_args)
                            compact = _summarize_tool_args(parsed_args)
                            rec = {"id": call_id, "tool": t_name, "args": compact, "status": "running"}
                            tool_events.append(rec)
                            call_map[call_id] = rec
                            await self._publish_event(
                                "agent_event",
                                {
                                    "kind": "tool_call",
                                    "stepId": step_id,
                                    "commentId": comment_id,
                                    "toolId": call_id,
                                    "tool": t_name,
                                    "args": compact,
                                },
                            )
                        elif ev.name == "tool_output" and isinstance(ev.item, ToolCallOutputItem):
                            raw = ev.item.raw_item
                            call_id = str(
                                (raw.get("call_id") if isinstance(raw, dict) else getattr(raw, "call_id", "")) or ""
                            )
                            rec = call_map.get(call_id)
                            t_name = rec["tool"] if rec else "tool"
                            summary = _summarize_tool_result(ev.item.output)
                            is_err = summary.startswith("ERROR:")
                            if rec:
                                rec["status"] = "error" if is_err else "done"
                                rec["result"] = summary
                            await self._publish_event(
                                "agent_event",
                                {
                                    "kind": "tool_result",
                                    "stepId": step_id,
                                    "commentId": comment_id,
                                    "tool": t_name,
                                    "isError": is_err,
                                    "summary": summary,
                                },
                            )
                if not text_buf and getattr(streamed, "final_output", None):
                    final_txt = str(streamed.final_output)
                    text_buf.append(final_txt)
                    await self._publish_event(
                        "agent_event",
                        {"kind": "text", "stepId": step_id, "commentId": comment_id, "delta": final_txt},
                    )
                return None
            except Exception as exc:
                last_err = exc
                if "model_not_found" in str(exc).lower() and model_name != candidate_models[-1]:
                    continue
                raise
        if last_err:
            raise last_err
        return None

    async def _execute_codex_cli_turn(
        self,
        *,
        codex_bin: str,
        step_id: str,
        comment_id: str,
        prompt_text: str,
        snapshot_path: Path | None,
        thoughts_buf: list[str],
        text_buf: list[str],
        tool_events: list[dict[str, Any]],
    ) -> dict[str, Any] | None:
        project_dir = self._get_project_dir()
        full_prompt = self._build_system_instructions("OpenAI Codex") + "\n\n" + prompt_text
        cmd = [codex_bin, "exec", "--json", "--full-auto", "-C", str(project_dir)]
        if snapshot_path and snapshot_path.is_file():
            cmd.extend(["-i", str(snapshot_path)])
        cmd.append(full_prompt)

        proc = await asyncio.create_subprocess_exec(
            *cmd,
            stdout=asyncio.subprocess.PIPE,
            stderr=asyncio.subprocess.STDOUT,
        )
        self._codex_active_proc = proc
        assert proc.stdout is not None
        while True:
            raw_line = await proc.stdout.readline()
            if not raw_line:
                break
            line = raw_line.decode("utf-8", errors="replace").strip()
            if not line:
                continue
            try:
                evt = json.loads(line)
            except Exception:
                continue
            item = evt.get("item") or {}
            itype = item.get("type")
            if evt.get("type") == "item.completed":
                if itype == "reasoning" and item.get("text"):
                    thoughts_buf.append(item["text"])
                    await self._publish_event(
                        "agent_event",
                        {"kind": "thought", "stepId": step_id, "commentId": comment_id, "delta": item["text"]},
                    )
                elif itype in ("agent_message", "message") and item.get("text"):
                    text_buf.append(item["text"])
                    await self._publish_event(
                        "agent_event",
                        {"kind": "text", "stepId": step_id, "commentId": comment_id, "delta": item["text"]},
                    )
                elif itype == "command_execution":
                    cmd_str = str(item.get("command") or "")[:140]
                    rec = {"id": item.get("id") or uuid.uuid4().hex[:8], "tool": "bash", "args": cmd_str, "status": "done"}
                    tool_events.append(rec)
                    await self._publish_event(
                        "agent_event",
                        {"kind": "tool_call", "stepId": step_id, "commentId": comment_id, "toolId": rec["id"], "tool": "bash", "args": cmd_str},
                    )
        await proc.wait()
        return None

    # ------------------------------------------------------------------
    # Backend 4: MCP Host Conversation Passthrough (`ui/message`)
    # ------------------------------------------------------------------

    async def _run_host_chat_passthrough(
        self,
        *,
        step_id: str,
        comment_id: str,
        prompt_text: str,
        snapshot_path: Path | None,
        resolution_reason: str,
    ) -> None:
        snap_note = f"\nAnnotated frame saved at: `{snapshot_path}`" if snapshot_path and snapshot_path.is_file() else ""
        host_message = (
            f"[Human Review Panel Feedback]\n{prompt_text}{snap_note}\n\n"
            "After making any Kotlin UI changes, call the `rerender_compose_previews` MCP tool so the open Human Review Panel updates live."
        )
        reply_msg = "Sent annotated feedback & composable hit-test bounds directly to the active host conversation."
        self._finalize_comment(
            step_id,
            comment_id,
            status="completed",
            thoughts=f"Host Chat Passthrough ({resolution_reason})",
            tools=[],
            reply=reply_msg,
            usage=None,
            backend="host_chat",
        )
        await self._publish_event(
            "agent_event",
            {
                "kind": "host_chat_delegate",
                "stepId": step_id,
                "commentId": comment_id,
                "backend": "host_chat",
                "reason": resolution_reason,
                "hostPrompt": host_message,
                "snapshotFile": snapshot_path.name if snapshot_path and snapshot_path.is_file() else None,
                "reply": reply_msg,
            },
        )
