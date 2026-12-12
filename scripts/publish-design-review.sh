#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "${ROOT_DIR}"

for env_candidate in "${ROOT_DIR}/.env" "${HOME}/trap/.env" "${HOME}/.env"; do
  if [[ -f "${env_candidate}" ]]; then
    while IFS='=' read -r k v; do
      k="${k// /}"
      [[ -z "${k}" || "${k}" == \#* ]] && continue
      v="${v%\"}" ; v="${v#\"}" ; v="${v%\'}" ; v="${v#\'}"
      case "${k}" in
        DO_ACCESS_KEY_ID) [[ -z "${DO_ACCESS_KEY_ID:-}" ]] && export DO_ACCESS_KEY_ID="${v}" ;;
        DO_ACCESS_KEY) [[ -z "${DO_ACCESS_KEY:-}" ]] && export DO_ACCESS_KEY="${v}" ;;
        DO_SPACES_ACCESS_KEY) [[ -z "${DO_SPACES_ACCESS_KEY:-}" ]] && export DO_SPACES_ACCESS_KEY="${v}" ;;
        DO_SPACES_SECRET_KEY) [[ -z "${DO_SPACES_SECRET_KEY:-}" ]] && export DO_SPACES_SECRET_KEY="${v}" ;;
      esac
    done < "${env_candidate}"
  fi
done

if [[ -n "${DO_ACCESS_KEY_ID:-}" && -n "${DO_ACCESS_KEY:-}" ]]; then
  export DO_SPACES_ACCESS_KEY="${DO_ACCESS_KEY_ID}"
  export DO_SPACES_SECRET_KEY="${DO_ACCESS_KEY}"
fi

python3 scripts/upload_to_spaces.py \
  --file "docs/design-review/index.html" \
  --key "aiclipstudio/review/index.html" \
  --content-type "text/html; charset=utf-8" \
  --cache-control "no-cache" \
  --acl "public-read"

for png in docs/design-review/screens/*.png; do
  fname="$(basename "${png}")"
  python3 scripts/upload_to_spaces.py \
    --file "${png}" \
    --key "aiclipstudio/review/screens/${fname}" \
    --content-type "image/png" \
    --cache-control "public, max-age=3600" \
    --acl "public-read"
done

echo "Review App: https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/review/index.html"
curl -fsI "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/review/index.html" | grep -iE "^(http/|content-type:)"
