#!/bin/sh
# Draws the pictures of the store listings that don't come from a run of the apps: the feature
# graphics and the icons. Needs Google Chrome and rsvg-convert (brew install librsvg).
set -e
cd "$(dirname "$0")"
chrome="${CHROME:-/Applications/Google Chrome.app/Contents/MacOS/Google Chrome}"
images=../../android/fastlane/metadata
profile="$(mktemp -d)"
trap 'rm -rf "${profile}"' EXIT

draw() {
  "${chrome}" --headless=new --disable-gpu --hide-scrollbars --force-device-scale-factor=1 \
    --allow-file-access-from-files --user-data-dir="${profile}" --window-size="$2" \
    --screenshot="$3" "file://${PWD}/$1" 2>/dev/null
}

draw phone.html 1024,500 "${PWD}/${images}/phone/en-US/images/featureGraphic.png"
draw watchface.html 1024,500 "${PWD}/${images}/watchface/en-US/images/featureGraphic.png"
draw watchface-icon.html 512,512 "${PWD}/${images}/watchface/en-US/images/icon.png"
# Google Play rounds the corners itself.
sed 's/ clip-path="url(#r)"//' ../../website/icon.svg |
  rsvg-convert -w 512 -h 512 -o "${images}/phone/en-US/images/icon.png"
