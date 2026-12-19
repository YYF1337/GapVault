#!/usr/bin/env bash
# Stage both ARM artifacts together. A partial download must never reach Gradle.
set -euo pipefail
stage=$(mktemp -d "$RUNNER_TEMP/monero.XXXXXXXX")
trap 'rm -rf "$stage"' EXIT

unavailable() {
  if [[ "$PUBLISH" == true ]]; then
    echo "::error::$1. Run monero-native on main before publishing."
    exit 1
  fi
  echo "::warning::$1. These APKs exclude Monero wallet2."
  echo "Monero wallet2 **not included**. $1." >> "$GITHUB_STEP_SUMMARY"
  exit 0
}

# A workflow with no run history may not resolve through the workflow-name API.
# Use the path and the repository that actually produced the successful run.
runs=$(gh api --method GET "repos/$GITHUB_REPOSITORY/actions/runs" \
  -f branch=main -f status=success -F per_page=100) ||
  unavailable "Cannot read main workflow runs"
run=$(jq -r --arg repo "$GITHUB_REPOSITORY" '
  first(.workflow_runs[] | select(
    .path == ".github/workflows/monero-native.yml" and
    .head_repository.full_name == $repo and .head_branch == "main" and
    .conclusion == "success" and (.event == "push" or .event == "workflow_dispatch")
  )) | [.id, .head_sha] | @tsv
' <<< "$runs")
read -r id sha <<< "$run"
[[ "$id" =~ ^[0-9]+$ && "$sha" =~ ^[0-9a-f]{40}$ ]] ||
  unavailable "No successful main native build in the latest 100 successful runs"
git diff --quiet "$sha" HEAD -- native/monero .github/workflows/monero-native.yml ||
  unavailable "Native inputs differ from run $id or its commit is unavailable"

for abi in arm64-v8a armeabi-v7a; do
  dir="$stage/$abi"
  gh run download "$id" --repo "$GITHUB_REPOSITORY" --name "monero-native-$abi" --dir "$dir" ||
    unavailable "Cannot download $abi from run $id"
  [[ -s "$dir/libgapvault_monero.so" && -s "$dir/libc++_shared.so" ]] ||
    unavailable "Incomplete $abi libraries in run $id"
done
mv -T "$stage" native/monero/out
echo "Monero wallet2 included for both ARM ABIs from main run $id at \`$sha\`." >> "$GITHUB_STEP_SUMMARY"
