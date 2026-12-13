#!/usr/bin/env bash
# Downloads the two ocrs text models (about 12 MB) into the app's assets, once, so the APK carries
# them and OCR needs no network on the device. Run it on a machine that can reach the model host.
set -euo pipefail
dir="$(cd "$(dirname "$0")/.." && pwd)/app/src/main/assets/ocr"
mkdir -p "$dir"
base="https://ocrs-models.s3-accelerate.amazonaws.com"
for f in text-detection.rten text-recognition.rten; do
  [ -s "$dir/$f" ] || curl -fL --retry 3 -o "$dir/$f" "$base/$f"
done
ls -l "$dir"
