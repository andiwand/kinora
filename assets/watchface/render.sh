#!/bin/sh
# Renders the pictures of the watch face, because the Watch Face Format draws no vector drawables
# and no light weight of a variable font. draw.py draws the lake and the moon. Needs rsvg-convert
# (librsvg), Python 3 and Chrome.
set -eu
cd "$(dirname "$0")"
out=../../android/watchface/src/main/res/drawable-nodpi
chrome="${CHROME:-/Applications/Google Chrome.app/Contents/MacOS/Google Chrome}"
mkdir -p "$out"
python3 draw.py
rm -f "$out"/moon_*.png "$out"/m_jet_*_[0-9]*.png "$out"/m_wheel_*_[0-9]*.png "$out"/m_fire_[0-9]*.png
for svg in *.svg frames/*.svg; do
    name=$(basename "$svg" .svg)
    rsvg-convert "$svg" -o "$out/$name.png"
done
# Digit, name, width. The width is the one of the font, 6 pixels tighter. Same in watchface.xml.
while read -r digit name width; do
    "$chrome" --headless --disable-gpu --hide-scrollbars --allow-file-access-from-files \
        --default-background-color=00000000 --virtual-time-budget=2000 \
        --window-size="$width,141" --screenshot="$PWD/$out/time_$name.png" \
        "file://$PWD/digit.html?$digit,$width" 2>/dev/null
done <<EOF
0 0 66
1 1 66
2 2 66
3 3 66
4 4 66
5 5 66
6 6 66
7 7 66
8 8 66
9 9 66
: colon 25
EOF
