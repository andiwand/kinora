#!/usr/bin/env bash
# Checks the watch face with Google's validator, as Google Play does: it rejects a face that fails.
# Android's lint and the build don't notice such mistakes, and a watch may show the face anyway.
#
# Usage: scripts/check-watchface.sh [watchface.xml]
# Needs java and curl. VALIDATOR=path/to/wff-validator.jar uses that file instead of a download.
set -euo pipefail

cd "$(dirname "$0")/.."
face="${1:-android/watchface/src/main/res/raw/watchface.xml}"
manifest=android/watchface/src/main/AndroidManifest.xml

url=https://github.com/google/watchface/releases/download/release/wff-validator.jar
# Google replaces the file under the same address. Then look at the new one and change the sum.
sum=d1c3dfc422bfb031d3a8be107e3f5c8c49584ec3317c596f4bb23c73c469cf6e

version="$(grep -A1 'com.google.wear.watchface.format.version' "${manifest}" | sed -n 's/.*android:value="\([0-9]*\)".*/\1/p')"
if [ -z "${version}" ]; then
  echo "error: no format version in ${manifest}" >&2
  exit 1
fi

folder="$(mktemp -d)"
trap 'rm -rf "${folder}"' EXIT
jar="${VALIDATOR:-}"
if [ -z "${jar}" ]; then
  jar="${folder}/wff-validator.jar"
  curl -fsSL --retry 3 -o "${jar}" "${url}"
fi
if ! echo "${sum}  ${jar}" | shasum -a 256 -c - > /dev/null 2>&1; then
  echo "error: the validator is not the one we know. Has Google released a new one? See ${0}" >&2
  exit 1
fi

# It ends with 0 even when the face is wrong, so only its words count.
output="$(java -jar "${jar}" "${version}" "${face}" 2>&1)" || { echo "${output}"; exit 1; }
echo "${output}"
if grep -Eq 'SEVERE|FAILED' <<< "${output}" || ! grep -q 'PASSED' <<< "${output}"; then
  echo "error: ${face} is not valid; Google Play would reject it" >&2
  exit 1
fi
