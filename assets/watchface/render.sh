#!/bin/sh
# Renders the pictures of the watch face, because the Watch Face Format draws no vector drawables
# and no light weight of a variable font. Needs rsvg-convert (librsvg) and Chrome.
set -eu
cd "$(dirname "$0")"
out=../../android/watchface/src/main/res/drawable-nodpi
chrome="${CHROME:-/Applications/Google Chrome.app/Contents/MacOS/Google Chrome}"
mkdir -p "$out"
for svg in *.svg; do
    rsvg-convert "$svg" -o "$out/${svg%.svg}.png"
done
# Digit, name, width. The width is the one of the font, 6 pixels tighter. Same in watchface.xml.
while read -r digit name width; do
    "$chrome" --headless --disable-gpu --hide-scrollbars --allow-file-access-from-files \
        --default-background-color=00000000 --virtual-time-budget=2000 \
        --window-size="$width,126" --screenshot="$PWD/$out/time_$name.png" \
        "file://$PWD/digit.html?$digit,$width" 2>/dev/null
done <<EOF
0 0 59
1 1 59
2 2 59
3 3 59
4 4 59
5 5 59
6 6 59
7 7 59
8 8 59
9 9 59
: colon 22
EOF
