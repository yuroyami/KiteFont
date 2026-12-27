#!/usr/bin/env bash
# Packs each module as a signed Kotlin Archive (KAR) publication and merges the zips into one.
# Uploaded as one deployment, the merged zip makes Maven Central publish all modules or none.
#
# Usage: .github/scripts/kar-zip.sh <output zip> <module>...
# Signing reads KOTLIN_TOOLCHAIN_SIGNING_KEY and KOTLIN_TOOLCHAIN_SIGNING_KEY_PASSPHRASE.
set -euo pipefail

if [ $# -lt 2 ]; then
  echo "usage: $0 <output zip> <module>..." >&2
  exit 2
fi
out=$1
shift
case $out in
  /*) ;;
  *) out=$PWD/$out ;;
esac
cd "$(dirname "$0")/../.."

args=()
for module in "$@"; do args+=(-m "$module"); done
rm -rf build/tasks/*packKarForMavenCentral*
./kotlin "do" packKarForMavenCentral "${args[@]}"

zips=()
while IFS= read -r zip; do zips+=("$zip"); done < <(find build/tasks -path '*packKarForMavenCentral*/central-bundle.zip')
if [ ${#zips[@]} -ne $# ]; then
  echo "error: expected $# zips from packKarForMavenCentral, found ${#zips[@]}" >&2
  exit 1
fi

# Each artifact has its own folder, so two zips never hold the same file. Stop if they do.
dupes=$(for zip in "${zips[@]}"; do zipinfo -1 "$zip"; done | sed '/\/$/d' | sort | uniq -d)
if [ -n "$dupes" ]; then
  echo "error: these files are in more than one zip:" >&2
  echo "$dupes" >&2
  exit 1
fi

stage=$(mktemp -d)
trap 'rm -rf "$stage"' EXIT
for zip in "${zips[@]}"; do unzip -q -n "$zip" -d "$stage"; done
mkdir -p "$(dirname "$out")"
rm -f "$out"
(cd "$stage" && zip -q -r -X -D "$out" .)
echo "$out: $(zipinfo -1 "$out" | wc -l | tr -d ' ') files, $(du -h "$out" | cut -f1 | tr -d ' ')"
