#!/usr/bin/env python3
"""Draws the lake: the pictures of the watch face, and the outlines the apps draw it from.

Writes sky_*.svg, land_*.svg and moon_*.svg beside this file, and Land.kt. render.sh runs it and
makes PNG files of the pictures. Everything is 450 wide, and the water starts at 265.
Shore.kt draws the same with the same colours: change both together.
"""

import math
import random
from pathlib import Path

HERE = Path(__file__).resolve().parent
LAND = HERE / "../../android/shared/src/main/kotlin/at/stefl/kinora/shared/Land.kt"
WATER = 265
MOONS = 30
MOON_RADIUS = 17
# How much of the light each layer of the shadow takes, and how much the earth lights the dark part.
SHADE = 0.36
EARTHSHINE = 0.16

FAR = (
    "M0,265L0,235L9.3,231.5L18.7,225L28,222L36,225L44,227.4L52,233L60.5,230.7L69,225.6L77.5,2"
    "23.6L86,218.5L94,224.2L102,228.8L110,231L118,236.8L129,233L140,231.8L148,235.5L156,239.3"
    "L164,242.3L172,245.7L180.3,243.6L188.5,241.2L196.8,239.3L205,238.3L213.3,241.3L221.5,244"
    ".1L229.8,245.9L238,250L246,248.2L254,245.6L262,244.6L270,241L280,241.5L290,242.6L300,245"
    "L310,239.5L320,234L330,227L341,229L352,234L360,229.5L368,222.6L376,216.9L384,211L393.3,2"
    "18.3L402.7,224.2L412,229L422,225.6L432,223L441,226.6L450,232L450,265Z"
)
LIT = (
    "M86,218.5L118,236.8L104,241.8L97,226.8ZM28,222L52,233L42,238L35,226ZM384,211L412,229L402"
    ",235L395,219ZM330,227L352,234L344,240L337,229.5ZM140,231.8L172,245.7L158,251.6L151,238.4"
    "Z"
)
MIDDLE = (
    "M0,265L0,245.0C22.5,245.0 22.5,238.0 45,238.0C70,238.0 70,248.0 95,248.0C122.5,248.0 122"
    ".5,241.0 150,241.0C177.5,241.0 177.5,254.0 205,254.0C230,254.0 230,251.0 255,251.0C282.5"
    ",251.0 282.5,257.0 310,257.0C332.5,257.0 332.5,245.0 355,245.0C380,245.0 380,237.0 405,2"
    "37.0C427.5,237.0 427.5,246.0 450,246L450,265Z"
)
SHORE = (
    "M0,265L0,252.0C20,252.0 20,256.0 40,256.0C62.5,256.0 62.5,261.0 85,261.0C107.5,261.0 107"
    ".5,263.5 130,263.5C160,263.5 160,264.5 190,264.5C225,264.5 225,264.5 260,264.5C290,264.5"
    " 290,263.0 320,263.0C345,263.0 345,258.0 370,258.0C392.5,258.0 392.5,253.0 415,253.0C432"
    ".5,253.0 432.5,250.0 450,250L450,265Z"
)
TREES = (
    "M1.1,253.1L3,245.6L4.9,253.1ZM5.8,253.4L8.2,244.5L10.6,253.4ZM10.5,254.1L14,241.5L17.5,2"
    "54.1ZM17,254.9L19.2,246.5L21.4,254.9ZM20.6,255.6L24,243.3L27.3,255.6ZM28.8,256.6L32.2,24"
    "4.3L35.6,256.6ZM37.5,257L39.5,249.2L41.5,257.0ZM41.5,257.1L43.9,248L46.3,257.1ZM49.4,257"
    ".9L51.9,248.5L54.4,257.9ZM56.6,258.9L58.9,250.2L61.2,258.9ZM61.6,259.7L63.6,252.1L65.6,2"
    "59.7ZM68.8,260.8L70.8,253L72.9,260.8ZM72.8,261.4L75,253.1L77.2,261.4ZM81,262L83.4,252.9L"
    "85.9,262.0ZM89.3,262.1L91.5,253.7L93.7,262.1ZM97.4,262.6L99.5,254.7L101.6,262.6ZM101,262"
    ".9L103.8,252.8L106.5,262.9ZM106.2,263.4L108.9,253.4L111.5,263.4ZM127.2,264.5L128.7,258.4"
    "L130.2,264.5ZM319.8,264L322.2,255.1L324.5,264.0ZM328.9,263.4L330.9,255.7L332.8,263.4ZM33"
    "7.7,262.3L339.8,254.3L341.9,262.3ZM354.4,259.8L357.3,249.1L360.2,259.8ZM372.1,258.9L374."
    "7,249.4L377.2,258.9ZM379.9,258.2L381.5,251.8L383.1,258.2ZM383.7,257.5L386.3,247.8L388.9,"
    "257.5ZM389.3,256.6L391.7,247.4L394.2,256.6ZM398.2,255.2L400.3,247L402.5,255.2ZM403.2,254"
    ".6L405.3,246.7L407.4,254.6ZM411,254L413.3,245.6L415.5,254.0ZM416.1,253.9L419.2,242.5L422"
    ".4,253.9ZM424.5,253.2L426.5,245.6L428.6,253.2ZM429.8,252.6L432,244.4L434.1,252.6ZM435.4,"
    "251.8L438.1,241.8L440.8,251.8ZM441,251.2L444.7,237.8L448.5,251.2Z"
)
RIPPLES = "M34,273H92M150,270H214M292,274H340M372,281H420M62,287H104M236,284H262"

# A higher range far behind, lower in the middle, where the sun stands.
PEAKS = (
    "M0,265L0,212L10,206L17,199L25,207L33,211L41,206L52,217L66,225.2L80,226.1L96,236.4L108,23"
    "2.8L117,227L124,221.9L132,227.8L139,230.7L147,227L156,233.6L168,238.7L181,237.3L194,241."
    "8L210,242.1L226,237.3L243,241L258,236L270,238.9L281,234.9L290,232.1L298,225.8L305,230.6L"
    "313,233.8L321,227.7L332,232.3L346,233.2L358,226L370,229L384,222L398,215L409,207L417,200L"
    "425,208L433,212L441,206L450,211L450,265Z"
)
# Snow lies on the tops, of both ranges.
SNOW_PEAKS = (
    "M17,199L25,207L29,209L24,212L20,208L16,213L12,209L8,211L10,206ZM41,206L48,213L44,214L41,"
    "211L37,214L36,209ZM124,221.9L132,227.8L134,228.9L129,230.7L125,227L120,230.7L117,227ZM14"
    "7,227L153,231.4L148,232.2L145,230L142,231.4L142,229.2ZM298,225.8L305,230.6L301,232.2L298"
    ",229.8L293,233L292,230.6ZM417,200L425,208L428,209.5L423,213L418,208L412,213L409,207ZM441"
    ",206L447,209L444,212L440,210L437,212L436,210Z"
)
SNOW_FAR = (
    "M86,218.5L94,224.2L97,226L92,228.5L87,224.3L82,228.5L77.5,223.6ZM28,222L36,225L33,228L28"
    ",226L22,229L20,224.5ZM384,211L393.3,218.3L388,222L384,217.5L378,222L376,216.9ZM330,227L3"
    "41,229L336,232L330,230.5L325,233L324,231Z"
)
# A hut on the shore, with its door to the lake, a jetty and a boat.
HUT = "M289.5,264.5V255.5H288L297,248.5L306,255.5H304.5V264.5ZM301,252V247.5H303V253.5Z"
WINDOW = "M294.6,257H299.4V261.4H294.6Z"
JETTY = "M283,266.2H268M280,266.2V269.5M271,266.2V269.5"
BOAT = "M250,266.8H263L260.6,270H252.4Z"
BIRDS = "M196,207q2.6,-2.6 4.4,0q1.8,-2.6 4.4,0M210,201q2.2,-2.2 3.7,0q1.5,-2.2 3.7,0M181,213q1.9,-1.9 3.2,0q1.3,-1.9 3.2,0"

# x, y, half the width, half the height, strength.
CLOUDS = [
    (62, 190, 74, 6, 0.8), (104, 185, 46, 5, 0.7), (30, 196, 50, 4, 0.6),
    (352, 197, 84, 6, 0.8), (396, 191, 52, 5, 0.8), (310, 202, 44, 3.5, 0.6),
    (214, 216, 66, 3.5, 0.55), (250, 212, 36, 3, 0.5),
]
# The Milky Way, over the right half, where no words stand on the phone.
MILKY_WAY = [
    (292, 14, 78, 46, 0.6), (330, 52, 66, 38, 0.8), (362, 104, 72, 44, 0.8), (404, 150, 64, 36, 0.6),
    (318, 40, 30, 14, 0.9), (356, 78, 26, 17, 0.9), (374, 122, 34, 13, 1.0), (346, 98, 18, 9, 0.8),
    (408, 160, 26, 12, 0.7),
]
MILKY_TURN = 50

# The seas of the moon, as the north sees them: x, y, width, height, strength; the radius is 1.
SEAS = [
    (-0.27, -0.42, 0.46, 0.4, 0.8), (0.2, -0.4, 0.32, 0.29, 0.9), (0.37, -0.1, 0.38, 0.32, 0.95),
    (0.68, -0.31, 0.17, 0.2, 0.9), (0.6, 0.13, 0.22, 0.32, 0.75), (0.42, 0.3, 0.2, 0.18, 0.7),
    (-0.6, -0.04, 0.42, 0.62, 0.7), (-0.26, 0.02, 0.38, 0.27, 0.6), (-0.52, 0.42, 0.22, 0.2, 0.8),
    (-0.19, 0.38, 0.38, 0.27, 0.7), (-0.02, -0.79, 0.55, 0.1, 0.5),
]
TYCHO = (-0.12, 0.72, 0.16, 0.14, 1.0)

NIGHT, DAY, WARM = "night", "day", "warm"
LIGHT = {
    NIGHT: dict(
        water=[(0, "1C4C56"), (0.13, "17424B"), (0.4, "0D2D34"), (1, "051519")],
        peaks=("1A3B45", "1F4751"), far=("1D4049", "234E57"), mid=("143239", "193D45"),
        shore="0A2127", lit=("A9C9D2", 0.14), snow=("BBD6DE", 0.2), cloud=("7FA6B2", 0.13),
        mist=("3E7680", 0.3), ripples=("A9C9D2", 0.22), window=1.0, birds=0.0,
    ),
    DAY: dict(
        water=[(0, "4C9AA0"), (0.13, "387E86"), (0.4, "1A535D"), (1, "08222A")],
        peaks=("7FB6BD", "A2CFCB"), far=("5F9FA8", "86BDBE"), mid=("2F7681", "3F8890"),
        shore="14474F", lit=("D8EEEA", 0.3), snow=("F6FCFB", 0.72), cloud=("F2FAF8", 0.4),
        mist=("BFE0DA", 0.45), ripples=("D8EEEA", 0.28), window=0.0, birds=0.55,
    ),
    WARM: dict(
        water=[(0, "B07E60"), (0.13, "4B5F63"), (0.4, "153B43"), (1, "071C21")],
        peaks=("8E7678", "D49A78"), far=("6F6670", "C08A6C"), mid=("3D4F58", "6B625F"),
        shore="152F36", lit=("FFD0A0", 0.42), snow=("FFE4C8", 0.6), cloud=("FFBE92", 0.42),
        mist=("FFC48A", 0.5), ripples=("FFD9AE", 0.4), window=0.9, birds=0.0,
    ),
}
SKIES = {
    "night": [(0, "03080A"), (0.45, "091A20"), (0.77, "112F38"), (1, "17424D")],
    "day": [(0, "0E3F4B"), (0.45, "1C616D"), (0.77, "428E9C"), (1, "A9D8D0")],
    "dawn": [(0, "10283A"), (0.45, "35566A"), (0.77, "A27F80"), (1, "FFC58C")],
    "dusk": [(0, "0D1E2C"), (0.45, "2B4354"), (0.77, "8A6060"), (1, "F79A58")],
}


def stars():
    """x, y, size and strength: some bright ones, and many faint ones, more in the Milky Way."""
    bright = [
        (70, 92, 1.3, 0.5), (118, 40, 1.1, 0.4), (160, 22, 1.5, 0.6), (238, 30, 1, 0.45),
        (302, 18, 1.3, 0.5), (352, 52, 1.6, 0.6), (392, 104, 1.2, 0.5), (36, 152, 1.4, 0.5),
        (58, 206, 1, 0.35), (412, 160, 1, 0.4), (398, 206, 1.4, 0.45), (428, 212, 1, 0.35),
        (24, 216, 1.1, 0.35),
    ]
    pick = random.Random(7)
    faint = [
        (pick.uniform(4, 446), pick.uniform(6, 205), pick.uniform(0.45, 0.8), pick.uniform(0.2, 0.42))
        for _ in range(46)
    ]
    for _ in range(40):
        x, y, wide, high, _ = pick.choice(MILKY_WAY[:4])
        along, across = pick.gauss(0, wide / 2), pick.gauss(0, high / 2.6)
        turn = math.radians(MILKY_TURN)
        at = x + along * math.cos(turn) - across * math.sin(turn)
        up = y + along * math.sin(turn) + across * math.cos(turn)
        if 4 < at < 446 and 4 < up < 210:
            faint.append((at, up, pick.uniform(0.4, 0.75), pick.uniform(0.2, 0.45)))
    return bright + [tuple(round(v, 2) for v in star) for star in faint]


def gradient(name, colours, top, bottom, alpha=(1, 1)):
    stops = "".join(
        f'<stop offset="{at}" stop-color="#{colour}" stop-opacity="{a}"/>'
        for (at, colour), a in zip(colours, alpha if len(alpha) == len(colours) else [1] * len(colours))
    )
    return (
        f'<linearGradient id="{name}" gradientUnits="userSpaceOnUse" x1="0" x2="0" '
        f'y1="{top}" y2="{bottom}">{stops}</linearGradient>'
    )


def soft(name, colour, strength):
    """Strongest in the middle, nothing at the edge."""
    return (
        f'<radialGradient id="{name}"><stop offset="0" stop-color="#{colour}" stop-opacity="{strength}"/>'
        f'<stop offset="0.5" stop-color="#{colour}" stop-opacity="{round(strength * 0.55, 3)}"/>'
        f'<stop offset="1" stop-color="#{colour}" stop-opacity="0"/></radialGradient>'
    )


def ellipses(shapes, fill):
    return "".join(
        f'<ellipse cx="{x}" cy="{y}" rx="{w}" ry="{h}" fill="{fill}" fill-opacity="{a}"/>'
        for x, y, w, h, a in shapes
    )


def svg(size, defs, body):
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" width="{size}" height="{size}" '
        f'viewBox="0 0 {size} {size}">\n  <defs>{defs}</defs>\n  {body}\n</svg>\n'
    )


def sky(name):
    body = f'<path fill="url(#sky)" d="M0,0H450V{WATER}H0Z"/>'
    defs = gradient("sky", SKIES[name], 0, WATER)
    if name == "night":
        defs += soft("milk", "BFD9E2", 0.07)
        for x, y, w, h, a in MILKY_WAY:
            body += (
                f'<g transform="rotate({MILKY_TURN} {x} {y})">{ellipses([(x, y, w, h, a)], "url(#milk)")}</g>'
            )
        for x, y, r, a in stars():
            body += f'<circle cx="{x}" cy="{y}" r="{r}" fill="#E9EFF2" fill-opacity="{a}"/>'
    return svg(450, defs, body)


def land(name):
    c = LIGHT[name]
    defs = (
        gradient("water", c["water"], WATER, 450)
        + gradient("peaks", list(zip((0, 1), c["peaks"])), 199, WATER)
        + gradient("far", list(zip((0, 1), c["far"])), 209, WATER)
        + gradient("mid", list(zip((0, 1), c["mid"])), 237, WATER)
        + gradient("mist", [(0, c["mist"][0]), (1, c["mist"][0])], 238, WATER, (0, c["mist"][1]))
        + soft("cloud", *c["cloud"])
        + gradient("fade", [(0, "fff"), (1, "fff")], WATER, 312, (0.42, 0))
        + f'<mask id="m"><path fill="url(#fade)" d="M0,{WATER}H450V312H0Z"/></mask>'
    )

    def fill(d, colour, alpha=1.0):
        return f'<path fill="{colour}" fill-opacity="{alpha}" d="{d}"/>'

    dark = "#" + c["shore"]
    body = (
        fill(PEAKS, "url(#peaks)")
        + fill(SNOW_PEAKS, "#" + c["snow"][0], round(c["snow"][1] * 0.8, 2))
        + ellipses(CLOUDS, "url(#cloud)")
        + fill(FAR, "url(#far)")
        + fill(LIT, "#" + c["lit"][0], c["lit"][1])
        + fill(SNOW_FAR, "#" + c["snow"][0], c["snow"][1])
        + fill(f"M0,238H450V{WATER}H0Z", "url(#mist)")
        + fill(MIDDLE, "url(#mid)")
        + fill(SHORE, dark) + fill(TREES, dark) + fill(HUT, dark)
        + fill(f"M0,{WATER}H450V450H0Z", "url(#water)")
        + f'<g mask="url(#m)"><g transform="translate(0 {WATER}) scale(1 -0.75) translate(0 -{WATER})">'
        + fill(FAR, "#" + c["far"][0]) + fill(MIDDLE, "#" + c["mid"][0])
        + fill(SHORE, dark) + fill(TREES, dark) + fill(HUT, dark) + "</g></g>"
        + f'<path fill="none" stroke="#{c["ripples"][0]}" stroke-width="1.3" stroke-linecap="round" '
        f'stroke-opacity="{c["ripples"][1]}" d="{RIPPLES}"/>'
        + f'<path fill="none" stroke="{dark}" stroke-width="1.2" d="{JETTY}"/>' + fill(BOAT, dark)
    )
    if c["window"]:
        defs += soft("lamp", "FFC46B", round(0.5 * c["window"], 2))
        body += ellipses([(297, 259.2, 15, 11, 1)], "url(#lamp)") + fill(WINDOW, "#FFD38A", c["window"])
        for i, half in enumerate((3.2, 2.6, 3.4, 1.8)):
            body += (
                f'<path fill="none" stroke="#FFC46B" stroke-width="1.3" stroke-linecap="round" '
                f'stroke-opacity="{round((0.6 - 0.13 * i) * c["window"], 2)}" '
                f'd="M{297 - half},{269.5 + 4 * i}H{297 + half}"/>'
            )
    if c["birds"]:
        body += (
            f'<path fill="none" stroke="#0E3F4B" stroke-width="1" stroke-linecap="round" '
            f'stroke-opacity="{c["birds"]}" d="{BIRDS}"/>'
        )
    return svg(450, defs, body)


def resting():
    ridge = FAR.replace("M0,265L", "M").replace("L450,265Z", "")
    line = 'fill="none" stroke="#63B3B1" stroke-linecap="round" stroke-linejoin="round"'
    return svg(
        450, "",
        f'<path {line} stroke-width="1.6" stroke-opacity="0.75" d="{ridge}"/>'
        f'<path {line} stroke-width="1.3" stroke-opacity="0.35" d="M20,265H430M70,275H380"/>'
        + f'<path fill="#FFC46B" fill-opacity="0.8" d="{WINDOW}"/>',
    )


def shadow(phase, radius):
    """What lies in the dark, in thin layers: the light doesn't end at a line."""
    turn, side = math.cos(2 * math.pi * phase), 1 if phase <= 0.5 else -1
    layers = []
    for i in range(6):
        edge = turn + (i - 2.5) * 0.045 * abs(math.sin(2 * math.pi * phase))
        edge = max(-1.0, min(1.0, edge)) * radius
        if edge <= -radius + 0.01:
            continue
        # Down the dark edge of the moon, and up along the ellipse where the sun rises or sets.
        layers.append(
            f"M0,{-radius}A{radius},{radius} 0 0 {0 if side > 0 else 1} 0,{radius}"
            f"A{abs(edge):.2f},{radius} 0 0 {int((edge > 0) != (side > 0)) } 0,{-radius}Z"
        )
    return layers


def moon(phase):
    """The dark part lets the sky through, because the moon is up by day too."""
    r = MOON_RADIUS
    full = (1 - math.cos(2 * math.pi * phase)) / 2
    layers = "".join(f'<path fill="#000" fill-opacity="{SHADE}" d="{d}"/>' for d in shadow(phase, r))
    defs = (
        soft("glow", "DCEBF2", round(0.06 + 0.32 * full, 3))
        + '<radialGradient id="ball"><stop offset="0.55" stop-color="#F4F5EF"/>'
        '<stop offset="1" stop-color="#D3DBDA"/></radialGradient>'
        f'<clipPath id="c"><circle r="{r}"/></clipPath>'
        f'<mask id="lit" maskUnits="userSpaceOnUse" x="-{r}" y="-{r}" width="{2 * r}" height="{2 * r}">'
        f'<circle r="{r}" fill="#fff"/>{layers}</mask>'
        + soft("sea", "8FA3A8", 0.95)
        + soft("ray", "FFFFFF", 0.9)
    )
    seas = [tuple(round(v * r, 2) for v in sea[:4]) + sea[4:] for sea in SEAS]
    tycho = [tuple(round(v * r, 2) for v in TYCHO[:4]) + TYCHO[4:]]
    return svg(
        120, defs,
        f'<circle cx="60" cy="60" r="58" fill="url(#glow)"/><g transform="translate(60 60)">'
        f'<circle r="{r}" fill="#4A6E79" fill-opacity="{EARTHSHINE}"/>'
        f'<g mask="url(#lit)" clip-path="url(#c)"><circle r="{r}" fill="url(#ball)"/>'
        f'{ellipses(seas, "url(#sea)")}{ellipses(tycho, "url(#ray)")}</g></g>',
    )


def kotlin():
    """The outlines for the apps. The formatter breaks the lines its own way afterwards."""

    def text(data):
        parts = [data[i : i + 84] for i in range(0, len(data), 84)]
        return " +\n".join(f'"{part}"' for part in parts)

    def path(name, data, about=None):
        head = f"    /** {about} */\n" if about else ""
        return f"{head}    val {name}: Path by lazy {{ path({text(data)}) }}\n"

    def table(name, rows, about):
        data = "  ".join(" ".join(f"{v:g}" for v in row) for row in rows)
        return f"\n    /** {about} */\n    val {name}: List<FloatArray> by lazy {{ table({len(rows[0])}, {text(data)}) }}\n"

    return (
        "package at.stefl.kinora.shared\n\nimport android.graphics.Path\n"
        "import androidx.core.graphics.PathParser\n\n"
        "/**\n * The land of the watch face: 450 wide, and the water starts at 265. Written by\n"
        " * assets/watchface/draw.py, so change it there.\n */\n"
        "internal object Land {\n    const val WIDTH = 450f\n    const val WATER = 265f\n\n"
        + path("peaks", PEAKS, "The range far behind.")
        + path("far", FAR)
        + path("lit", LIT, "Where the light falls on the mountains.")
        + path("snowPeaks", SNOW_PEAKS)
        + path("snowFar", SNOW_FAR)
        + path("middle", MIDDLE)
        + path("shore", SHORE + TREES + HUT, "With the trees and the hut.")
        + path("window", WINDOW)
        + path("jetty", JETTY)
        + path("boat", BOAT)
        + path("birds", BIRDS.replace(",", " "))
        + path("ripples", RIPPLES)
        + table("stars", stars(), "x, y, size and strength.")
        + table("clouds", CLOUDS, "x, y, half the width, half the height and strength.")
        + table("milkyWay", MILKY_WAY, "The same, turned by [MILKY_TURN].")
        + f"    const val MILKY_TURN = {MILKY_TURN}f\n"
        + table("seas", SEAS + [TYCHO], "The same on a moon of radius 1. The last one is a bright crater.")
        + "\n    private fun path(data: String): Path = PathParser.createPathFromPathData(data)\n\n"
        "    private fun table(columns: Int, data: String): List<FloatArray> =\n"
        "        data.split(Regex(\" +\")).map { it.toFloat() }.chunked(columns) { it.toFloatArray() }\n}\n"
    )


def main():
    for name in SKIES:
        (HERE / f"sky_{name}.svg").write_text(sky(name))
    for name in LIGHT:
        (HERE / f"land_{name}.svg").write_text(land(name))
    (HERE / "land_rest.svg").write_text(resting())
    for old in HERE.glob("moon_*.svg"):
        old.unlink()
    for i in range(MOONS):
        (HERE / f"moon_{i:02}.svg").write_text(moon(i / MOONS))
    LAND.write_text(kotlin())


if __name__ == "__main__":
    main()
