#!/usr/bin/env bash
set -euo pipefail

output_dir="$1"
tag="data-latest"
kept_packages=2

if ! gh release view "$tag" >/dev/null 2>&1; then
  gh release create "$tag" \
    --title "Timetable data (rolling)" \
    --notes "Daily offline timetable package. Read manifest.json for the current file. Data: ZTM (CC BY 4.0)." \
    --latest=false
fi

package_file="$(jq -r .package.file "$output_dir/manifest.json")"
gh release upload "$tag" "$output_dir/$package_file" --clobber
gh release upload "$tag" "$output_dir/manifest.json" --clobber

gh release view "$tag" --json assets \
  --jq '.assets | map(select(.name | startswith("busowi-data-"))) | sort_by(.createdAt) | reverse | .['"$kept_packages"':] | .[].name' |
  while read -r stale_asset; do
    gh release delete-asset "$tag" "$stale_asset" --yes
  done
