#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MODELS_DIR="${ROOT_DIR}/artifacts/models"

PACK_DIRS=(
  "ai_pack_text_qwen3"
  "ai_pack_audio_ming_lm"
  "ai_pack_audio_ming_vocoder"
  "ai_pack_video_ditto"
)

clean_packs() {
  for pack in "${PACK_DIRS[@]}"; do
    local assets_dir="${ROOT_DIR}/${pack}/src/main/assets"
    if [[ -d "${assets_dir}" ]]; then
      find "${assets_dir}" -mindepth 1 ! -name '.gitkeep' -delete
    fi
  done
  echo "Cleaned staged Play AI Pack assets."
}

if [[ "${1:-}" == "--clean" ]]; then
  clean_packs
  exit 0
fi

link_or_copy() {
  local src="$1"
  local dst="$2"
  if [[ ! -f "${src}" ]]; then
    echo "ERROR: Missing model file: ${src}" >&2
    exit 1
  fi
  mkdir -p "$(dirname "${dst}")"
  if ! ln -f "${src}" "${dst}" 2>/dev/null; then
    cp -f "${src}" "${dst}"
  fi
}

clean_packs

# 1. Text Gen: Qwen3-0.6B LiteRT-LM (~613 MB)
link_or_copy "${MODELS_DIR}/text-llm/Qwen3-0.6B.litertlm" \
  "${ROOT_DIR}/ai_pack_text_qwen3/src/main/assets/text-llm/Qwen3-0.6B.litertlm"

# 2. Audio Gen Shard A: Ming-3.0 LM2 + Embeddings + Tokenizer (~1.00 GB)
MING_LM_FILES=(
  "lm2_wfp16.tflite"
  "embed_tokens_f16.bin"
  "tokenizer.json"
  "tokenizer_added.txt"
  "tokenizer_merges.txt"
  "tokenizer_vocab.txt"
  "char_classes.bin"
  "stop_head.bin"
  "contract.json"
  "manifest.json"
)
for f in "${MING_LM_FILES[@]}"; do
  link_or_copy "${MODELS_DIR}/audio-tts-ming/${f}" \
    "${ROOT_DIR}/ai_pack_audio_ming_lm/src/main/assets/audio-tts-ming/${f}"
done

# 3. Audio Gen Shard B: Ming-3.0 Aggregator + Flow + Vocoder (~1.13 GB)
MING_VOC_FILES=(
  "agg_r4b_wfp16.tflite"
  "flow_r4b_s10_wfp16.tflite"
  "dec_c16_wfp16.tflite"
  "temb_epss10.bin"
  "istft_window.bin"
)
for f in "${MING_VOC_FILES[@]}"; do
  link_or_copy "${MODELS_DIR}/audio-tts-ming/${f}" \
    "${ROOT_DIR}/ai_pack_audio_ming_vocoder/src/main/assets/audio-tts-ming/${f}"
done

# 4. Video Gen: Ditto TalkingHead 6-Subgraph LiteRT (WI8 HuBERT + 2D-Sliced Warp, ~1.24 GB)
DITTO_FILES=(
  "appearance_extractor.tflite"
  "motion_extractor.tflite"
  "hubert_streaming.tflite"
  "lmdm_step.tflite"
  "warp_network_2d_sliced.tflite"
  "decoder_stitch.tflite"
)
for f in "${DITTO_FILES[@]}"; do
  link_or_copy "${MODELS_DIR}/ditto-talkinghead-litert/${f}" \
    "${ROOT_DIR}/ai_pack_video_ditto/src/main/assets/ditto-talkinghead-litert/${f}"
done

echo ""
echo "=== Play Fast-Follow AI Pack Staging Summary ==="
total_bytes=0
for pack in "${PACK_DIRS[@]}"; do
  pack_bytes="$(find "${ROOT_DIR}/${pack}/src/main/assets" -type f ! -name '.gitkeep' -printf '%s\n' | awk '{s+=$1} END {print s+0}')"
  total_bytes=$((total_bytes + pack_bytes))
  printf "  %-28s %12d bytes (%.2f MB)\n" "${pack}" "${pack_bytes}" "$(awk "BEGIN {printf \"%.2f\", ${pack_bytes}/1000000}")"
done
printf "  %-28s %12d bytes (%.2f GB)\n" "TOTAL RAW (4 packs)" "${total_bytes}" "$(awk "BEGIN {printf \"%.3f\", ${total_bytes}/1000000000}")"
