#!/usr/bin/env bash
set -euo pipefail

bbox="$1"
maxzoom="$2"
output_dir="$3"
pmtiles_bin="${PMTILES_BIN:-./pmtiles}"

build_key="$(curl -sSLf https://build-metadata.protomaps.dev/builds.json | jq -r '.[-1].key')"
build_date="${build_key%.pmtiles}"
map_file="silesia-${build_date}.pmtiles"

mkdir -p "$output_dir"
"$pmtiles_bin" extract "https://build.protomaps.com/${build_key}" "$output_dir/$map_file" \
  --bbox="$bbox" --maxzoom="$maxzoom"

jq -n \
  --arg file "$map_file" \
  --arg source "https://build.protomaps.com/${build_key}" \
  --arg bbox "$bbox" \
  --argjson maxzoom "$maxzoom" \
  --argjson bytes "$(stat -c %s "$output_dir/$map_file")" \
  --arg sha256 "$(sha256sum "$output_dir/$map_file" | cut -d' ' -f1)" \
  '{file: $file, source: $source, bbox: $bbox, maxzoom: $maxzoom, bytes: $bytes, sha256: $sha256,
    attribution: "© OpenStreetMap contributors, Protomaps"}' > "$output_dir/map-manifest.json"
