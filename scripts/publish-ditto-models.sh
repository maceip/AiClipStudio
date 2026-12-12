#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "${ROOT_DIR}"

if [[ -z "${DO_SPACES_ACCESS_KEY:-}" || -z "${DO_SPACES_SECRET_KEY:-}" ]]; then
  echo "ERROR: Set DO_SPACES_ACCESS_KEY and DO_SPACES_SECRET_KEY before running." >&2
  exit 2
fi

DITTO_DIR="artifacts/models/ditto-talkinghead-litert"
FILES=(
  "appearance_extractor.tflite"
  "motion_extractor.tflite"
  "hubert_streaming.tflite"
  "lmdm_step.tflite"
  "warp_network_2d_sliced.tflite"
  "decoder_stitch.tflite"
)

for fname in "${FILES[@]}"; do
  local_file="${DITTO_DIR}/${fname}"
  if [[ ! -f "${local_file}" ]]; then
    echo "ERROR: Missing local Ditto file: ${local_file}" >&2
    exit 1
  fi
  key="aiclipstudio/models/ditto-talkinghead-litert/${fname}"
  python3 scripts/upload_to_spaces.py \
    --file "${local_file}" \
    --key "${key}" \
    --content-type "application/octet-stream" \
    --acl "public-read"
done

echo ""
echo "=== Verifying public HTTPS access (unauthenticated curl -fsI) ==="
for fname in "${FILES[@]}"; do
  url="https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/models/ditto-talkinghead-litert/${fname}"
  echo "--- ${fname} ---"
  curl -fsI "${url}" | grep -iE "^(http/|content-length:|accept-ranges:)"
done
