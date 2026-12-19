#!/usr/bin/env bash
# Exercise artifact selection without network access or a signing key.
set -euo pipefail
script="$PWD/.github/scripts/fetch-monero.sh"
root=$(mktemp -d)
trap 'rm -rf "$root"' EXIT
export RUNNER_TEMP="$root" GITHUB_STEP_SUMMARY="$root/summary" GITHUB_REPOSITORY=example/wallet
cd "$root"
git init -q
mkdir -p native/monero
echo first >native/monero/input
git add native
git -c user.name=Test -c user.email=test@example.invalid commit -qm first
previous=$(git rev-parse HEAD)
echo second >native/monero/input
git -c user.name=Test -c user.email=test@example.invalid commit -qam second
current=$(git rev-parse HEAD)

# Only an exact path and an allowed event can supply libraries.
gh() {
  if [[ "$1" == api ]]; then
    if [[ "$CASE" == empty ]]; then
      echo '{"workflow_runs":[]}'
    else
      jq -n --arg sha "$SOURCE" '
        def run: {head_repository:{full_name:"example/wallet"}, head_branch:"main",
                  path:".github/workflows/monero-native.yml", event:"push", conclusion:"success", head_sha:$sha};
        {workflow_runs: [run + {id:1,event:"pull_request"}, run + {id:2,path:"other"}, run + {id:3}]}'
    fi
    return
  fi
  [[ "$1 $2 $3" == "run download 3" ]] || return 1
  local dir="${!#}"
  mkdir -p "$dir"
  echo fixture >"$dir/libgapvault_monero.so"
  if [[ "$CASE" != partial || "$dir" != */armeabi-v7a ]]; then
    echo fixture >"$dir/libc++_shared.so"
  fi
}
export -f gh
for scenario in empty outdated partial; do
  export CASE="$scenario" SOURCE="$current"
  if [[ "$scenario" == outdated ]]; then SOURCE="$previous"; fi
  PUBLISH=false bash "$script" >"$root/optional"
  grep -q 'exclude Monero wallet2' "$root/optional"
  if PUBLISH=true bash "$script" >"$root/required"; then exit 1; fi
  grep -q '::error::' "$root/required"
  [[ ! -e native/monero/out ]]
done
CASE=complete SOURCE="$current" PUBLISH=true bash "$script"
for abi in arm64-v8a armeabi-v7a; do
  test -s "native/monero/out/$abi/libgapvault_monero.so"
  test -s "native/monero/out/$abi/libc++_shared.so"
done
