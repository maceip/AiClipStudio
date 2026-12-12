#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "${ROOT_DIR}"

if [[ -z "${DO_SPACES_ACCESS_KEY:-}" || -z "${DO_SPACES_SECRET_KEY:-}" ]]; then
  for env_candidate in "${HOME}/trap/.env" "${HOME}/.env"; do
    if [[ -f "${env_candidate}" ]]; then
      while IFS='=' read -r k v; do
        k="${k// /}"
        v="${v%\"}" ; v="${v#\"}" ; v="${v%\'}" ; v="${v#\'}"
        if [[ "${k}" == "DO_SPACES_WRITE_KEY_ID" && -z "${DO_SPACES_WRITE_KEY_ID:-}" ]]; then
          export DO_SPACES_WRITE_KEY_ID="${v}"
        elif [[ "${k}" == "DO_SPACES_ACCESS_KEY" && -z "${DO_SPACES_ACCESS_KEY:-}" ]]; then
          export DO_SPACES_ACCESS_KEY="${v}"
        elif [[ "${k}" == "DO_SPACES_SECRET_KEY" && -z "${DO_SPACES_SECRET_KEY:-}" ]]; then
          export DO_SPACES_SECRET_KEY="${v}"
        fi
      done < "${env_candidate}"
    fi
  done
fi

if [[ -n "${DO_SPACES_WRITE_KEY_ID:-}" && -z "${DO_SPACES_SECRET_KEY:-}" && -n "${DO_SPACES_ACCESS_KEY:-}" ]]; then
  export DO_SPACES_SECRET_KEY="${DO_SPACES_ACCESS_KEY}"
  export DO_SPACES_ACCESS_KEY="${DO_SPACES_WRITE_KEY_ID}"
fi

if [[ -z "${DO_SPACES_ACCESS_KEY:-}" || -z "${DO_SPACES_SECRET_KEY:-}" ]]; then
  echo "ERROR: Set DO_SPACES_ACCESS_KEY and DO_SPACES_SECRET_KEY (or DO_SPACES_WRITE_KEY_ID) before running." >&2
  exit 2
fi

MING_DIR="artifacts/models/audio-tts-ming"
FILES=(
  "enc_ref_wfp16.tflite"
  "spk_wav44k_fp32.tflite"
)

for fname in "${FILES[@]}"; do
  local_file="${MING_DIR}/${fname}"
  if [[ ! -f "${local_file}" ]]; then
    echo "ERROR: Missing local Ming voice-cloning file: ${local_file}" >&2
    exit 1
  fi
  key="aiclipstudio/models/audio-tts-ming/${fname}"
  python3 scripts/upload_to_spaces.py \
    --file "${local_file}" \
    --key "${key}" \
    --content-type "application/octet-stream" \
    --acl "public-read"
done

echo ""
echo "=== Verifying public HTTPS access (unauthenticated curl -fsI) ==="
for fname in "${FILES[@]}"; do
  url="https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/audio-tts-ming/${fname}"
  echo "--- ${fname} ---"
  curl -fsI "${url}" | grep -iE "^(http/|content-length:|accept-ranges:)"
done
