#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "${ROOT_DIR}"

VENV_DIR="${ROOT_DIR}/.venv-review"
if [[ ! -x "${VENV_DIR}/bin/python" ]]; then
  uv venv --python 3.12 "${VENV_DIR}"
  uv pip install --python "${VENV_DIR}/bin/python" google-antigravity fastapi uvicorn sse-starlette
fi

export PORT="${PORT:-8787}"
if [[ $# -ge 1 ]]; then
  export ANDROID_PROJECT_DIR="$1"
  shift
fi
exec "${VENV_DIR}/bin/python" "${ROOT_DIR}/tools/journey-review/server.py" --project-dir "${ANDROID_PROJECT_DIR:-${ROOT_DIR}}" "$@"
