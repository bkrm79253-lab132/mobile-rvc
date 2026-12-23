#!/usr/bin/env bash
# Builds the base model pack bundled into the APK:
#   build/apk_assets/rvc/{hubert,fcpe,rmvpe,synth,weights.json}   (rmvpe: graph template only;
#   the app downloads RVC's rmvpe.pt and writes the weights itself. weights.json: how the lite
#   APKs, which leave out contentvec.bin and fcpe.bin, rebuild them from public checkpoints)
# Usage: tools/build_assets.sh [out_dir]      (PYTHON=... to pick an interpreter)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="${1:-$ROOT/build/apk_assets/rvc}"
PY="${PYTHON:-python3}"
HUBERT="${HUBERT_DIR:-$ROOT/build/hubert_base}"
HF="https://huggingface.co/lj1995/VoiceConversionWebUI/resolve/main/hubert_base"

# Hugging Face cancels long HTTP/2 streams partway through a large file (curl error 92), and a
# cancelled stream used to fail the whole build. Download over HTTP/1.1, resume instead of
# restarting, and keep trying before giving up.
fetch() {  # url out label
  local url="$1" out="$2" label="$3" try=0 code=0
  while [ "$try" -lt 12 ]; do
    try=$((try + 1))
    if curl -fL --http1.1 -C - --connect-timeout 30 --max-time 1200 -o "$out" "$url"; then
      return 0
    fi
    code=$?
    if [ "$code" = 33 ]; then rm -f "$out"; fi   # no range support: start over
    echo "[assets] $label: attempt $try failed (curl $code), resuming"
    sleep 5
  done
  return 1
}

if [ ! -f "$HUBERT/pytorch_model.bin" ]; then
  echo "[assets] downloading RVC hubert_base (Transformers format, ~190 MB)"
  mkdir -p "$HUBERT"
  for f in config.json preprocessor_config.json pytorch_model.bin; do
    if ! fetch "$HF/$f" "$HUBERT/$f" "$f"; then
      echo "[assets] $f from the mirror"
      fetch "https://hf-mirror.com/lj1995/VoiceConversionWebUI/resolve/main/hubert_base/$f" "$HUBERT/$f" "$f (mirror)" || true
    fi
    [ -s "$HUBERT/$f" ] || { echo "[assets] could not download $f"; exit 1; }
  done
  size=$(wc -c < "$HUBERT/pytorch_model.bin")
  echo "[assets] hubert weights: $size bytes"
  [ "$size" -gt 150000000 ] || { echo "[assets] hubert weights look truncated ($size bytes)"; exit 1; }
fi

TMP="$OUT.tmp"
rm -rf "$TMP" && mkdir -p "$TMP"
cd "$ROOT/tools"
"$PY" -W ignore -m rvc_mobile.export_hubert --hubert "$HUBERT" --out "$TMP"
"$PY" -W ignore -m rvc_mobile.export_fcpe --out "$TMP"
"$PY" -W ignore -m rvc_mobile.export_rmvpe --out "$TMP"
# how the lite APKs rebuild contentvec.bin / fcpe.bin from public checkpoints
"$PY" -W ignore -m rvc_mobile.weight_sources --assets "$TMP" --hubert "$HUBERT"
"$PY" -W ignore -m rvc_mobile.export_synth --out "$TMP"
rm -rf "$OUT" && mv "$TMP" "$OUT"
echo "[assets] done: $OUT ($(du -sh "$OUT" | cut -f1))"
# Optional base pack for APKs built without assets
if [ "${MAKE_ZIP:-0}" = "1" ]; then
  (cd "$OUT/.." && rm -f rvc_base_pack.zip && zip -qr -0 rvc_base_pack.zip "$(basename "$OUT")")
  echo "[assets] base pack: $(dirname "$OUT")/rvc_base_pack.zip"
fi
