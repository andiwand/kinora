#!/usr/bin/env python3
"""Checks the store pictures of a run and puts them where fastlane looks for them.

Usage:
  store.py --phone DIR --watch DIR [--stage]

DIR has a folder en-US with one PNG for each scene: for the phone framed by storeframe, for the
watch raw, because Google Play wants no frame there. --stage copies the checked set into
android/fastlane/metadata/phone. See screenshots/README.md.
"""

import argparse
import json
import shutil
import struct
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DESIGN = ROOT / "screenshots" / "frames" / "kinora.json"
IMAGES = ROOT / "android/fastlane/metadata/phone/en-US/images"
LOCALE = "en-US"

PHONE = tuple(screen["name"] for screen in json.loads(DESIGN.read_text())["screens"])
WATCH = ("01-run", "02-heart", "03-route", "04-day", "05-night")
PHONE_SIZE = (1440, 2560)
# Google Play: square, at least 384 pixels, no frame and no text of our own.
WATCH_LEAST = 384


def png_size(path):
    """The pixel size of a PNG, from its header."""
    with path.open("rb") as file:
        header = file.read(24)
    if header[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError(f"{path} is not a PNG")
    return struct.unpack(">II", header[16:24])


def scenes(folder, wanted, fits):
    """The picture of each scene, and the problems found. storeframe may put a device before a name."""
    found, problems = {}, []
    pictures = sorted((folder / LOCALE).glob("*.png"))
    for scene in wanted:
        those = [path for path in pictures if path.stem.endswith(scene)]
        if len(those) != 1:
            problems.append(f"{folder}: {len(those)} pictures of {scene}")
        elif not fits(png_size(those[0])):
            problems.append(f"{those[0].name}: the size {png_size(those[0])} is wrong")
        else:
            found[scene] = those[0]
    return found, problems


def main():
    parser = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    parser.add_argument("--phone", type=Path, required=True)
    parser.add_argument("--watch", type=Path, required=True)
    parser.add_argument("--stage", action="store_true")
    args = parser.parse_args()

    phone, problems = scenes(args.phone, PHONE, lambda size: size == PHONE_SIZE)
    watch, more = scenes(args.watch, WATCH, lambda size: size[0] == size[1] >= WATCH_LEAST)
    problems += more
    if problems:
        sys.exit("the pictures are not complete:\n  " + "\n  ".join(problems))
    print(f"{len(phone)} pictures of the phone and {len(watch)} of the watch are complete")

    if args.stage:
        for directory, pictures in (("phoneScreenshots", phone), ("wearScreenshots", watch)):
            target = IMAGES / directory
            shutil.rmtree(target, ignore_errors=True)
            target.mkdir(parents=True)
            for scene, path in pictures.items():
                shutil.copyfile(path, target / f"{scene}.png")
        print(f"they are in {IMAGES}")


if __name__ == "__main__":
    main()
