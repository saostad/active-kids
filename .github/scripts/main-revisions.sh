#!/usr/bin/env bash
# Print the new main commits, including any pushes for which GitHub never started Android.
set -euo pipefail

base=${BEFORE:-$(git rev-parse HEAD)}
floor=$(git rev-parse 'refs/tags/v0.1.192^{commit}')
git merge-base --is-ancestor "$floor" "$base" || {
  echo "::error::The previous main revision is outside the automatic release history." >&2
  exit 1
}

# A tagged revision or a previous Android run owns the history up to that point.
# Failed builds are retried from their own run, never rebuilt every hour.
while [[ "$base" != "$floor" ]]; do
  tags=$(git tag --points-at "$base" --list 'v*')
  if [[ -n "$tags" ]]; then break; fi
  runs=$(gh api "repos/$GITHUB_REPOSITORY/actions/workflows/android.yml/runs?branch=main&head_sha=$base")
  handled=$(jq -r --arg id "$GITHUB_RUN_ID" '
    any(.workflow_runs[]; (.id | tostring) != $id and (.event == "push" or .event == "schedule"))
  ' <<< "$runs")
  if [[ "$handled" == true ]]; then break; fi
  base=$(git rev-parse "$base^1")
done

# A merge contributes the merge itself, not each intermediate commit from the side branch.
git rev-list --reverse --first-parent "$base..HEAD"
