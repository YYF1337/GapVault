#!/usr/bin/env bash
# Check the final Android package, including native libraries added by dependencies.
set -euo pipefail
export LC_ALL=C

app=$1
apk=$2
tools="$ANDROID_HOME/build-tools/35.0.0"
[[ "$app" == cold || "$app" == view ]]
permissions=$("$tools/aapt2" dump permissions "$apk")
grep -Fxq "package: org.gapvault.$app" <<< "$permissions"
if [[ "$app" == cold ]] && grep -Eq 'android[.]permission[.](INTERNET|ACCESS_NETWORK_STATE)' <<< "$permissions"; then
  echo "Cold APK requests network access" >&2
  exit 1
fi

"$tools/zipalign" -c -P 16 4 "$apk"
lib=$(mktemp)
trap 'rm -f "$lib"' EXIT
files=$(unzip -Z1 "$apk" | grep -E '^lib/(arm64-v8a|x86_64)/[^/]+[.]so$')
while IFS= read -r entry; do
  unzip -p "$apk" "$entry" > "$lib"
  segments=$(readelf -lW "$lib" | awk '$1 == "LOAD" {print $NF}')
  [[ -n "$segments" ]] || { echo "No loadable segments in $entry" >&2; exit 1; }
  for align in $segments; do
    if (( align < 16384 )); then
      echo "$entry has segment alignment $align, expected at least 16 KB" >&2
      exit 1
    fi
  done
done <<< "$files"
