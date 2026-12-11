#!/usr/bin/env bash
set -euo pipefail

title="$1"
body_file="$2"
label="data-alert"

gh label create "$label" --color d93f0b --description "Daily data pipeline needs attention" --force >/dev/null

open_issue="$(gh issue list --label "$label" --state open --limit 1 --json number --jq '.[0].number // empty')"
if [ -n "$open_issue" ]; then
  gh issue comment "$open_issue" --body-file "$body_file"
else
  gh issue create --title "$title" --label "$label" --body-file "$body_file"
fi
