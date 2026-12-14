#!/usr/bin/env bash
# Puts the two ocrs text models (about 12 MB) into the app's assets, once, so the APK carries them
# and OCR needs no network on the device. Run it on a machine that can reach a model host.
#
#   tools/fetch-ocr-models.sh              try each source below in turn
#   tools/fetch-ocr-models.sh --from DIR   copy the two files from DIR (downloaded by hand)
#
# Each file is checked against tools/ocr-models.sha256 (lines of "<sha256>  <name>"). While that
# file is absent the hashes are only printed: pin them there after checking the files by eye.
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
dir="$root/app/src/main/assets/ocr"
pins="$root/tools/ocr-models.sha256"
files=(text-detection.rten text-recognition.rten)
sources=(
  "https://ocrs-models.s3-accelerate.amazonaws.com"
  "https://ocrs-models.s3.amazonaws.com"
  "https://huggingface.co/robertknight/ocrs/resolve/main"
)
mkdir -p "$dir"

if [ "${1:-}" = "--from" ]; then
  for f in "${files[@]}"; do cp "${2:?usage: --from DIR}/$f" "$dir/$f"; done
else
  for f in "${files[@]}"; do
    [ -s "$dir/$f" ] && continue
    ok=0
    for base in "${sources[@]}"; do
      if curl -fL --retry 2 --connect-timeout 15 -o "$dir/$f.part" "$base/$f"; then
        mv "$dir/$f.part" "$dir/$f"; ok=1; break
      fi
      rm -f "$dir/$f.part"
    done
    [ "$ok" = 1 ] || { echo "Could not fetch $f from any source. Download it on a laptop and run: $0 --from DIR" >&2; exit 1; }
  done
fi

for f in "${files[@]}"; do
  sum="$(sha256sum "$dir/$f" | cut -d' ' -f1)"
  if [ -f "$pins" ]; then
    want="$(awk -v n="$f" '$2 == n { print $1 }' "$pins")"
    [ "$sum" = "$want" ] || { echo "Checksum mismatch for $f: got $sum, pinned $want" >&2; rm -f "$dir/$f"; exit 1; }
  else
    echo "$sum  $f   (not pinned: add this line to tools/ocr-models.sha256)"
  fi
done
ls -l "$dir"
