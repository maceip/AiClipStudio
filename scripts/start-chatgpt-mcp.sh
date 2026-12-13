#!/usr/bin/env bash
# Starts the Human Review Panel Streamable HTTP MCP App server (/mcp) and exposes it
# to ChatGPT (Desktop & Web Developer Mode / Connectors) by auto-detecting the first
# available HTTPS tunnel in priority order:
#   1. OpenAI Secure MCP Tunnel (`tunnel-client`)
#   2. Cloudflare Tunnel (`cloudflared`)
#   3. Tailscale Funnel (`tailscale`)
#   4. ngrok (`ngrok`)

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PYTHON_BIN="${REPO_ROOT}/.venv-review/bin/python"
if [[ ! -x "${PYTHON_BIN}" ]]; then
  PYTHON_BIN="python3"
fi

PORT="${PORT:-8787}"
PROJECT_DIR="${ANDROID_PROJECT_DIR:-${REPO_ROOT}}"
TUNNEL_CHOICE="${TUNNEL_PROVIDER:-auto}"

cleanup() {
  if [[ -n "${SERVER_PID:-}" ]] && kill -0 "${SERVER_PID}" 2>/dev/null; then
    kill "${SERVER_PID}" 2>/dev/null || true
  fi
}
trap cleanup EXIT INT TERM

if ! curl -sf "http://127.0.0.1:${PORT}/api/status" >/dev/null 2>&1; then
  echo "[chatgpt-mcp] Starting Human Review Panel MCP App server on http://127.0.0.1:${PORT}/mcp ..."
  REVIEW_AGENT_BACKEND="${REVIEW_AGENT_BACKEND:-auto}" \
    "${PYTHON_BIN}" "${REPO_ROOT}/tools/journey-review/server.py" \
    --host 127.0.0.1 \
    --port "${PORT}" \
    --project-dir "${PROJECT_DIR}" >/tmp/human-review-chatgpt-mcp.log 2>&1 &
  SERVER_PID=$!
  for _ in {1..30}; do
    if curl -sf "http://127.0.0.1:${PORT}/api/status" >/dev/null 2>&1; then
      break
    fi
    sleep 0.3
  done
else
  echo "[chatgpt-mcp] Reusing running Human Review Panel server on http://127.0.0.1:${PORT}/mcp"
fi

pick_tunnel() {
  if [[ "${TUNNEL_CHOICE}" != "auto" ]]; then
    echo "${TUNNEL_CHOICE}"
    return
  fi
  if command -v tunnel-client >/dev/null 2>&1 && [[ -n "${OPENAI_TUNNEL_ID:-}" ]]; then
    echo "tunnel-client"
  elif command -v cloudflared >/dev/null 2>&1; then
    echo "cloudflared"
  elif command -v tailscale >/dev/null 2>&1 && tailscale status >/dev/null 2>&1; then
    echo "tailscale"
  elif command -v ngrok >/dev/null 2>&1; then
    echo "ngrok"
  else
    echo "none"
  fi
}

SELECTED_TUNNEL="$(pick_tunnel)"
echo "[chatgpt-mcp] Selected HTTPS tunnel provider: ${SELECTED_TUNNEL}"
echo "[chatgpt-mcp] Paste the resulting https://<tunnel-host>/mcp URL into ChatGPT -> Settings -> Connectors (Developer Mode)."

case "${SELECTED_TUNNEL}" in
  tunnel-client)
    exec tunnel-client --tunnel-id "${OPENAI_TUNNEL_ID}" --target "http://127.0.0.1:${PORT}/mcp"
    ;;
  cloudflared)
    exec cloudflared tunnel --url "http://127.0.0.1:${PORT}"
    ;;
  tailscale)
    exec tailscale funnel "${PORT}"
    ;;
  ngrok)
    exec ngrok http "${PORT}"
    ;;
  *)
    echo "[chatgpt-mcp] ERROR: No supported HTTPS tunnel binary found (install cloudflared, tailscale, ngrok, or OpenAI tunnel-client)." >&2
    exit 1
    ;;
esac
