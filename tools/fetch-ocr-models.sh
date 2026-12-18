#!/usr/bin/env bash
# Fetch the official Ocrs models for offline use in the APK. CI runs this before building.
# To use a local copy, run tools/fetch-ocr-models.sh --from DIR.
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
dir="$root/app/src/main/assets/ocr"
pins="$root/tools/ocr-models.sha256"
base="https://ocrs-models.s3-accelerate.amazonaws.com"

if [[ $# -ne 0 && ( $# -ne 2 || $1 != --from ) ]]; then
  echo "Usage: $0 [--from DIR]" >&2
  exit 1
fi
mkdir -p "$dir"
tmp=""
trap '[[ -z "$tmp" ]] || rm -f "$tmp"' EXIT
while read -r want file; do
  [[ -n "$want" && -n "$file" ]] || continue
  if [[ -f "$dir/$file" ]] && echo "$want  $dir/$file" | sha256sum --check --status; then
    continue
  fi
  tmp="$(mktemp "$dir/.model.XXXXXX")"
  if [[ ${1:-} == --from ]]; then
    cp "$2/$file" "$tmp"
  else
    curl --fail --location --retry 3 --connect-timeout 15 --output "$tmp" "$base/$file"
  fi
  echo "$want  $tmp" | sha256sum --check
  mv "$tmp" "$dir/$file"
  tmp=""
done < "$pins"
