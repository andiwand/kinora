#!/usr/bin/env python3
"""Draws the pictures of the watch face, and the outlines the apps draw the lake from.

Writes the sky, the moon, each place and what moves there (m_*.svg) beside this file, and Land.kt. render.sh runs it and
makes PNG files of the pictures. Everything is 450 wide, and the water starts at 265.
Shore.kt draws the same with the same colours: change both together.
"""

import math
import random
from pathlib import Path

HERE = Path(__file__).resolve().parent
# The many pictures of what flows or turns. Only the PNG files of them are in the repository.
MOVING = HERE / "frames"
LAND = HERE / "../../android/shared/src/main/kotlin/at/stefl/kinora/shared/Land.kt"
WATER = 265
MOONS = 30
MOON_RADIUS = 17
# So many pictures of the jet, of the wheel and of the camp fire, twelve a second. Same in watchface.xml.
FRAMES = 24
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
        mist=("3E7680", 0.3), ripples=("A9C9D2", 0.22), window=1.0,
    ),
    DAY: dict(
        water=[(0, "4C9AA0"), (0.13, "387E86"), (0.4, "1A535D"), (1, "08222A")],
        peaks=("7FB6BD", "A2CFCB"), far=("5F9FA8", "86BDBE"), mid=("2F7681", "3F8890"),
        shore="14474F", lit=("D8EEEA", 0.3), snow=("F6FCFB", 0.72), cloud=("F2FAF8", 0.4),
        mist=("BFE0DA", 0.45), ripples=("D8EEEA", 0.28), window=0.0,
    ),
    WARM: dict(
        water=[(0, "B07E60"), (0.13, "4B5F63"), (0.4, "153B43"), (1, "071C21")],
        peaks=("8E7678", "D49A78"), far=("6F6670", "C08A6C"), mid=("3D4F58", "6B625F"),
        shore="152F36", lit=("FFD0A0", 0.42), snow=("FFE4C8", 0.6), cloud=("FFBE92", 0.42),
        mist=("FFC48A", 0.5), ripples=("FFD9AE", 0.4), window=0.9,
    ),
}
SKIES = {
    "night": [(0, "03080A"), (0.45, "091A20"), (0.77, "112F38"), (1, "17424D")],
    "day": [(0, "0E3F4B"), (0.45, "1C616D"), (0.77, "428E9C"), (1, "A9D8D0")],
    "dawn": [(0, "10283A"), (0.45, "35566A"), (0.77, "A27F80"), (1, "FFC58C")],
    "dusk": [(0, "0D1E2C"), (0.45, "2B4354"), (0.77, "8A6060"), (1, "F79A58")],
}


# What snow makes of the colours, and the snow on the ground, the trees and the roof.
SNOWY = {
    NIGHT: dict(peaks=("35565F", "47717C"), far=("406670", "5A8490"), mid=("31535D", "4B737E"),
                ground=("5F8995", "426872"), cap="8FB4BF", snow=("BBD6DE", 0.45)),
    DAY: dict(peaks=("B4D6DB", "DCEEEE"), far=("A3CAD1", "E0F1F0"), mid=("8DBAC3", "D2E8E9"),
              ground=("F4FAFA", "BFDCDF"), cap="F6FCFB", snow=("FFFFFF", 0.9)),
    WARM: dict(peaks=("A98F90", "E3B596"), far=("93868F", "DDB095"), mid=("7C8088", "BFA193"),
               ground=("F0D0B8", "9C8F93"), cap="FFE4C8", snow=("FFE9D2", 0.8)),
}
ICE = {NIGHT: "6E98A4", DAY: "E4F3F4", WARM: "EBCDB9"}
CRACKS = (
    "M18,279L64,275L92,281L141,274M64,275L71,287M188,270L226,276L283,271M226,276L219,286M312,283"
    "L350,276L396,280L438,272M350,276L342,268"
)

# The coast: a headland and an island far away, the rock with the lighthouse, and a ship.
HEADLAND = "M0,265V251C18,246 38,248 56,253C80,258 104,261 132,265Z"
ISLAND = "M206,265C220,260.5 238,258 256,259.5C270,260.8 280,263 292,265Z"
ROCK = (
    "M314,265L322,261L333,259.5L342,253.5L354,251L364,245L379,241.5L398,240.5L415,241L429,244L440,2"
    "42.5L450,240V265Z"
)
FACES = "M342,253.5L354,251L350,265H338ZM364,245L379,241.5L374,254L380,265H366ZM415,241L429,244L424,256L428,265H412Z"
STONES = "M296,266L300,262.6L306,262L310,266ZM281,266.4L284,264.2L288,264.4L290,266.4Z"
TOWER = "M387.8,241.5L390.6,203.5H401.4L404.2,241.5Z"
BANDS = "M388.4,233.5L389.2,223H402.8L403.6,233.5ZM389.9,213.2L390.5,204.8H401.5L402.1,213.2Z"
SHADED = "M387.8,241.5L390.6,203.5H394.4L393.4,241.5Z"
GALLERY = "M388,200.6H404V203.6H388ZM391.4,192.6H392.6V200.6H391.4ZM399.4,192.6H400.6V200.6H399.4ZM389.8,192.8L396,186.4L402.2,192.8Z"
LAMP = "M392.6,193H399.4V200.6H392.6Z"
COTTAGE = "M416,243V234.4H414.6L423,228L432.6,234.4H431V244.5Z"
PANE = "M421.4,236H425.6V240H421.4Z"
HULL = "M84,256.4L90,258H124L131,255.4L125,265.4H91Z"
MASTS = "M98,258V229M114,258V232M131,255.4L142,250"
SAILS = (
    "M99,230.5C107,236 109,243 107.4,249H99ZM97,232C91,237 88,243 87.6,249.5H97ZM115,233.5C122,238 1"
    "24,244 123,250H115ZM132,252.6L116.4,234L125,251.6Z"
)
COAST = {
    NIGHT: dict(water=[(0, "1D4A59"), (0.13, "153C4A"), (0.4, "0B2630"), (1, "040F14")], rock=("0C2229", "152F38"),
                tower="8BA3AB", band="6A3D3F", sail="7F9AA3", hull="0A1D24", foam=("A9C9D2", 0.3), lamp=True),
    DAY: dict(water=[(0, "5BA8B8"), (0.13, "35809A"), (0.4, "184D66"), (1, "07202D")], rock=("24515A", "4E8088"),
              tower="F6F3EC", band="C9553F", sail="FAF7F0", hull="173F49", foam=("F2FAF8", 0.5), lamp=False),
    WARM: dict(water=[(0, "BC8767"), (0.13, "55626B"), (0.4, "173946"), (1, "061A22")], rock=("1B333B", "5B5559"),
               tower="FBE0CB", band="A84A3B", sail="FFE3C9", hull="152B33", foam=("FFD9AE", 0.45), lamp=True),
}
# Clouds that bring rain, over the coast.
HEAVY = [
    (70, 40, 190, 60, 0.9), (230, 24, 200, 56, 0.9), (380, 50, 190, 62, 0.9), (150, 100, 200, 46, 0.7),
    (330, 116, 210, 46, 0.7), (60, 196, 170, 26, 0.95), (200, 208, 170, 22, 0.9), (330, 198, 180, 26, 0.95),
    (430, 190, 130, 26, 0.9), (230, 230, 200, 13, 0.8),
]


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


def caps(part=0.42):
    """Snow on the tip of every tree."""
    out = ""
    for tree in TREES.strip("MZ").split("ZM"):
        left, top, right = (tuple(map(float, p.split(","))) for p in tree.split("L"))
        a, b = (tuple(t + (o - t) * part for t, o in zip(top, other)) for other in (left, right))
        out += f"M{a[0]:.1f},{a[1]:.1f}L{top[0]:g},{top[1]:g}L{b[0]:.1f},{b[1]:.1f}Z"
    return out


def land(name, snowy=False):
    """The lake. Its boat and its birds move, so they are pictures of their own."""
    c = LIGHT[name] | (SNOWY[name] if snowy else {})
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
    behind = (
        fill(PEAKS, "url(#peaks)")
        + fill(SNOW_PEAKS, "#" + c["snow"][0], round(c["snow"][1] * 0.8, 2))
        + ellipses(CLOUDS, "url(#cloud)")
    )
    ground = fill(SHORE, dark) + fill(TREES, dark) + fill(HUT, dark)
    if snowy:
        defs += gradient("ground", list(zip((0, 1), c["ground"])), 248, WATER)
        cap = "#" + c["cap"]
        ground = fill(SHORE, "url(#ground)") + fill(TREES, dark) + fill(caps(), cap) + fill(HUT, dark)
        ground += (
            f'<path fill="none" stroke="{cap}" stroke-width="2" stroke-linecap="round" '
            'stroke-linejoin="round" d="M288.4,255L297,248L305.6,255"/>'
        )
    body = (
        behind
        + fill(FAR, "url(#far)")
        + fill(LIT, "#" + c["lit"][0], c["lit"][1])
        + fill(SNOW_FAR, "#" + c["snow"][0], c["snow"][1])
        + fill(f"M0,238H450V{WATER}H0Z", "url(#mist)")
        + fill(MIDDLE, "url(#mid)")
        + ground
        + fill(f"M0,{WATER}H450V450H0Z", "url(#water)")
        + f'<g mask="url(#m)"><g transform="translate(0 {WATER}) scale(1 -0.75) translate(0 -{WATER})">'
        + fill(FAR, "#" + c["far"][0]) + fill(MIDDLE, "#" + c["mid"][0])
        + fill(SHORE, dark) + fill(TREES, dark) + fill(HUT, dark) + "</g></g>"
        + f'<path fill="none" stroke="#{c["ripples"][0]}" stroke-width="1.3" stroke-linecap="round" '
        f'stroke-opacity="{c["ripples"][1]}" d="{RIPPLES}"/>'
    )
    body += f'<path fill="none" stroke="{dark}" stroke-width="1.2" d="{JETTY}"/>'
    if c["window"]:
        defs += soft("lamp", "FFC46B", round(0.5 * c["window"], 2))
        body += ellipses([(297, 259.2, 15, 11, 1)], "url(#lamp)") + fill(WINDOW, "#FFD38A", c["window"])
        for i, half in enumerate((3.2, 2.6, 3.4, 1.8)):
            body += (
                f'<path fill="none" stroke="#FFC46B" stroke-width="1.3" stroke-linecap="round" '
                f'stroke-opacity="{round((0.6 - 0.13 * i) * c["window"], 2)}" '
                f'd="M{297 - half},{269.5 + 4 * i}H{297 + half}"/>'
            )
    return svg(450, defs, body)


def ice(name):
    """Over the water of the lake. It fades, because the numbers below must stay readable."""
    c = ICE[name]
    return svg(
        450,
        gradient("ice", [(0, c), (0.07, c), (0.15, c), (0.4, c), (1, c)], WATER, 450, (0.8, 0.5, 0.16, 0.04, 0)),
        f'<path fill="url(#ice)" d="M0,{WATER}H450V450H0Z"/>'
        + ellipses([(96, 269, 74, 2.6, 0.5), (252, 268, 60, 2, 0.45), (384, 270, 58, 2.6, 0.5)], "#" + c)
        + f'<path fill="none" stroke="#{SNOWY[name]["cap"]}" stroke-width="0.9" stroke-opacity="0.5" '
        f'stroke-linejoin="round" d="{CRACKS}"/>',
    )


def boat():
    """Once more over the ice, which would hide it."""
    dark = "#14343B"
    return svg(
        450, "",
        f'<path fill="none" stroke="{dark}" stroke-width="1.2" d="{JETTY}"/><path fill="{dark}" d="{BOAT}"/>',
    )


def waves(rows, seed):
    """Crests in rows: y, how many, how wide, how high, how strong. Further below they are longer."""
    pick = random.Random(seed)
    out = []
    for y, count, wide, high, strength in rows:
        d = ""
        for i in range(count):
            x = (i + pick.uniform(0.1, 0.9)) * 450 / count
            w = wide * pick.uniform(0.7, 1.3)
            up = y + pick.uniform(-2, 2)
            d += f"M{x - w:.1f},{up:.1f}q{w / 2:.1f},{high} {w:.1f},0q{w / 2:.1f},{high} {w:.1f},0"
        out.append((d, strength))
    return out


def crests(rows, seed, colour, strength, width):
    return "".join(
        f'<path fill="none" stroke="#{colour}" stroke-width="{width}" stroke-linecap="round" '
        f'stroke-opacity="{round(strength * s, 3)}" d="{d}"/>'
        for d, s in waves(rows, seed)
    )


def coast(name, snowy=False):
    c = LIGHT[name] | (SNOWY[name] if snowy else {}) | COAST[name]
    cap = "#" + SNOWY[name]["cap"]
    defs = (
        gradient("water", c["water"], WATER, 450)
        + gradient("far", list(zip((0, 1), c["far"])), 246, WATER)
        + gradient("rock", [(0, c["rock"][1]), (1, c["rock"][0])], 240, WATER)
        + gradient("mist", [(0, c["mist"][0]), (1, c["mist"][0])], 238, WATER, (0, c["mist"][1]))
        + soft("cloud", *c["cloud"])
    )

    def fill(d, colour, alpha=1.0):
        return f'<path fill="{colour}" fill-opacity="{alpha}" d="{d}"/>'

    dark, foam = "#" + c["rock"][0], c["foam"]
    body = (
        ellipses(CLOUDS, "url(#cloud)")
        + fill(ISLAND, "url(#far)", 0.7) + fill(HEADLAND, "url(#far)")
        + fill(f"M0,238H450V{WATER}H0Z", "url(#mist)")
    )
    body += (
        fill(ROCK, "url(#rock)") + fill(FACES, dark, 0.45)
        + fill(COTTAGE, dark) + fill(TOWER, "#" + c["tower"]) + fill(BANDS, "#" + c["band"])
        + fill(SHADED, "#071C21", 0.16) + fill(GALLERY, dark)
        + fill(LAMP, "#FFD38A" if c["lamp"] else "#D8EEEA", 1 if c["lamp"] else 0.7)
    )
    if snowy:
        body += (
            f'<path fill="none" stroke="{cap}" stroke-width="3" stroke-linecap="round" stroke-linejoin="round" '
            'd="M322,261.6L333,260.4L342,254.6L354,252.2L364,246.2L379,242.8L387,242.2M405,242L415,242.4L429,245.4L440,244L450,241.6"/>'
            f'<path fill="none" stroke="{cap}" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" '
            'd="M415,234L423,228L432,234M390.4,192.4L396,186.6L401.6,192.4M388.6,200.4H391M401,200.4H403.4"/>'
        )
    body += fill(f"M0,{WATER}H450V450H0Z", "url(#water)")
    # The tower and the rock in the water, broken by the waves.
    for i, (y, half) in enumerate(((268, 7), (272, 5), (276.5, 6.4), (281.5, 4), (287, 5))):
        colour = "FFC46B" if c["lamp"] else c["tower"]
        body += (
            f'<path fill="none" stroke="#{colour}" stroke-width="1.5" stroke-linecap="round" '
            f'stroke-opacity="{round(0.6 - 0.1 * i, 2)}" d="M{396 - half},{y}H{396 + half}"/>'
        )
    body += (
        crests(((271, 9, 11, 1.6, 0.8), (278, 7, 14, 2, 0.6), (287, 6, 18, 2.4, 0.4), (412, 4, 26, 3, 0.18)), 3, foam[0], foam[1], 1.2)
        + fill(STONES, dark)
        + f'<path fill="none" stroke="#{foam[0]}" stroke-width="1.5" stroke-linecap="round" '
        f'stroke-opacity="{min(1, foam[1] + 0.2)}" d="M294,266.4H312M320,266H338M346,266.2H372M384,266H404M414,266.2H440"/>'
    )
    if c["lamp"]:
        body += (fill(LAMP, "#FFF1CF") + fill(PANE, "#FFD38A"))
    return svg(450, defs, body)


def beam():
    """
    The light of the tower, from dusk to dawn. A picture of its own, because in the sky the night would
    show through the day. Wide and pale, so that the time in front of it stays readable.
    """
    return svg(
        450,
        '<linearGradient id="left" gradientUnits="userSpaceOnUse" x1="396" x2="215" y1="0" y2="0">'
        '<stop offset="0" stop-color="#FFE3A8" stop-opacity="0.34"/>'
        '<stop offset="1" stop-color="#FFE3A8" stop-opacity="0"/></linearGradient>'
        + soft("lamp", "FFD38A", 0.75),
        '<path fill="url(#left)" d="M396,195.4L215,172V212L396,198.4Z"/>'
        '<path fill="#FFE3A8" fill-opacity="0.2" d="M396,195.4L450,189V204L396,198.4Z"/>'
        + ellipses([(396, 197, 17, 15, 1), (423.5, 238, 9, 7, 0.7), (128, 254, 5, 4, 0.7)], "url(#lamp)"),
    )


# What turns: the light goes round once in twelve seconds. watchface.xml makes the beam narrow, and mirrors it to the right.

def turning_beam():
    """The beam to the left, 184 x 48, with the lamp in the middle of its right edge."""
    return picture(
        184, 48, shape("M396,195.4L215,176V218L396,198.4Z", "url(#left)"),
        '<linearGradient id="left" gradientUnits="userSpaceOnUse" x1="396" x2="215" y1="0" y2="0">'
        '<stop offset="0" stop-color="#FFE3A8" stop-opacity="0.42"/>'
        '<stop offset="1" stop-color="#FFE3A8" stop-opacity="0"/></linearGradient>',
        left=212, top=173,
    )


def coast_lamps():
    """The lights of the coast that stay: the lamp of the tower and the window of the cottage."""
    return picture(72, 60, ellipses([(396, 197, 17, 15, 1), (423.5, 238, 9, 7, 0.7)], "url(#lamp)"), soft("lamp", "FFD38A", 0.75), left=372, top=180)


def flash():
    """The lamp while its beam points at us."""
    return picture(96, 96, ellipses([(48, 48, 46, 46, 0.75), (48, 48, 15, 15, 1)], "url(#lamp)"), soft("lamp", "FFF1CF", 0.8))


def ship_light():
    """The lantern of the two-master, which sails with it."""
    return picture(72, 46, ellipses([(128, 254, 5, 4, 0.7)], "url(#lamp)"), soft("lamp", "FFD38A", 0.75), left=74, top=225)


def heavy_clouds():
    return svg(450, soft("heavy", "3A5964", 1), ellipses(HEAVY, "url(#heavy)"))


def rough_sea():
    """High waves with white tops, over the calm ones."""
    rows = (
        (266, 9, 14, 6, 0.95), (273, 8, 18, 8, 0.85), (283, 7, 23, 10, 0.55), (412, 5, 32, 11, 0.16),
    )
    return svg(450, "", crests(rows, 11, "EAF5F6", 0.75, 1.9))


def rough_beach():
    """The same between the horizon and the sand of the beach."""
    return svg(450, "", crests(((243, 9, 12, 4, 0.8), (251, 8, 17, 6, 0.9), (262, 7, 22, 8, 0.8)), 11, "EAF5F6", 0.75, 1.8))


# ---- What moves. The face shifts these pictures, so the land behind them has none of it. ----

GULL = "M2,9q5.2,-6.4 9.4,0q4.2,-6.4 9.4,0"


def outline(d, colour, width, alpha=1.0):
    return (
        f'<path fill="none" stroke="{colour}" stroke-width="{width}" stroke-opacity="{alpha}" '
        f'stroke-linecap="round" stroke-linejoin="round" d="{d}"/>'
    )


def shape(d, colour, alpha=1.0):
    return f'<path fill="{colour}" fill-opacity="{alpha}" d="{d}"/>'


def picture(width, height, body, defs="", left=0, top=0):
    """A small one. [left] and [top] are where it stands on the face."""
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{height}" '
        f'viewBox="{left} {top} {width} {height}">\n  <defs>{defs}</defs>\n  {body}\n</svg>\n'
    )


def gull():
    return picture(24, 14, outline(GULL, "#123C47", 1.6))


def rowing_boat():
    return picture(20, 10, shape(BOAT, "#0E2D34"), left=247, top=263)


def ship(name):
    """The two-master of the coast."""
    c = COAST[name]
    hull, sail, foam = "#" + c["hull"], "#" + c["sail"], c["foam"]
    return picture(
        72, 46,
        shape(HULL, hull) + outline(MASTS, hull, 1.2) + shape(SAILS, sail, 0.95)
        + outline("M78,266.4H92M100,267.4H132", "#" + foam[0], 1.3, foam[1]),
        left=74, top=225,
    )


def sailing_boat(name):
    """A small one, for the beach."""
    c = COAST[name]
    return picture(
        34, 36,
        shape("M4,29H28L24.5,33.5H8Z", "#" + ("C9553F" if name == DAY else c["band"]))
        + outline("M15,29V3", "#" + c["hull"], 1)
        + shape("M16.2,4C22,11 24.6,19 25,27H16.2Z", "#" + c["sail"])
        + shape("M13.8,7C9.6,14 6.8,20 5.8,27H13.8Z", "#" + c["sail"], 0.8)
        + outline("M2,34.6H12M17,35H31", "#" + c["foam"][0], 1.1, c["foam"][1]),
    )


def steamer(name):
    """The white paddle steamers of Lake Geneva."""
    c = CITY[name]
    white, dark, lit = c["white"], c["dark"], c["glow"]
    windows = "".join(f"M{x},19.4h2.6v2h-2.6Z" for x in range(16, 62, 5))
    return picture(
        84, 34,
        shape("M5,23.5L9,25H66L78,21.5L73,30.5H12Z", white)
        + outline("M9,26.8H74", "#B4473A" if name == DAY else dark, 1.1, 0.9)
        + shape("M13,18H64V24.6H13Z", white) + shape("M18,13H56V17H18Z", white, 0.95)
        + shape("M12,17H66V18.2H12ZM17,12H57V13.1H17Z", dark, 0.75)
        + shape(windows, lit)
        + shape("M33.5,30V24.2A6,6 0 0 1 45.5,24.2V30Z", dark, 0.8)
        + shape("M36.4,3.4H42L41.6,12H36.8Z", "#D9A441" if name == DAY else c["funnel"])
        + shape("M36.2,2H42.2V4.6H36.2Z", dark)
        + outline("M22,13V5M68,22V10", dark, 0.9)
        + shape("M5,23V16.4H10.4V20.2H5.6V23Z", "#C8372D" if name == DAY else c["roof"])
        + outline("M3,31.6H24M30,32.2H60M66,31.4H82", "#" + LIGHT[name]["ripples"][0], 1.2, 0.55),
    )


def river_boat(name):
    """A long, flat one, as on the Danube."""
    c = CITY[name]
    windows = "".join(f"M{x},8.2h4.4v2.6h-4.4Z" for x in range(14, 62, 6))
    return picture(
        84, 22,
        shape("M3,12.6H70L81,10.8L76,18H8Z", c["white"])
        + outline("M7,15.2H76.6", "#2D6C8E" if name == DAY else c["dark"], 1.5, 0.9)
        + shape("M10,6.4H66L69,12.8H10Z", c["white"]) + shape(windows, c["glow"])
        + shape("M48,2.4H57L59,6.4H48Z", c["white"], 0.95) + shape("M9,5.4H67V6.6H9Z", c["dark"], 0.7)
        + outline("M2,19.2H24M30,19.9H58M64,19.2H82", "#" + LIGHT[name]["ripples"][0], 1.2, 0.55),
    )


# The edge of the sea on the beach. It goes further than the face, because the foam runs to and fro.
SURF_LINE = "M-24,269C10,267 44,272 84,279C126,286 160,281 204,285C250,289.4 292,283.6 336,279C384,274 424,266 474,269"


def surf(name):
    """The last wave on the sand, and a fainter one that comes behind it."""
    foam = COAST[name]["foam"]
    strong = min(1, foam[1] + 0.35)
    return picture(
        490, 44,
        f'<g transform="translate(0 -9)">{outline(SURF_LINE, "#" + foam[0], 1.3, round(strong * 0.45, 2))}</g>'
        + outline(SURF_LINE, "#" + foam[0], 6, round(foam[1] * 0.45, 2)) + outline(SURF_LINE, "#" + foam[0], 2.4, strong),
        left=-20, top=250,
    )


def palm_crown(name):
    """The leaves around 60, 60: the face lets them sway around that place."""
    c = BEACH[name]
    out = ""
    for i, (angle, length) in enumerate(
        ((-172, 34), (-146, 33), (-118, 27), (-84, 24), (-52, 28), (-24, 33), (4, 32), (158, 27), (24, 24))
    ):
        turn = math.radians(angle)
        tip = (60 + length * math.cos(turn), 60 + length * math.sin(turn) + 9 + 5 * abs(math.cos(turn)))
        bow = (60 + length * 0.55 * math.cos(turn), 60 + length * 0.62 * math.sin(turn) - 9)
        out += shape(
            f"M60,60Q{bow[0]:.1f},{bow[1]:.1f} {tip[0]:.1f},{tip[1]:.1f}"
            f"Q{bow[0]:.1f},{bow[1] + 8.5:.1f} 60,61.8Z",
            c["leaf"][i % 2],
        )
    out += "".join(f'<circle cx="{x}" cy="{y}" r="2.1" fill="{c["trunk"]}"/>' for x, y in ((57.6, 62.4), (62, 63), (60, 65)))
    return picture(120, 120, out)


# How many rounds of the pictures a drop of the jet falls: more is slower.
FALL = 3


def jet(name, frame=0):
    """The Jet d'Eau, 145 high. The water shoots up in its column, and falls to the right as drops and mist.

    After [FRAMES] pictures it begins again. A drop falls for [FALL] rounds, so there are as many of each, evenly apart."""
    colour = {NIGHT: "CFE6F2", DAY: "FFFFFF", WARM: "FFEBD6"}[name]
    now = frame / FRAMES
    wave = 2 * math.pi * now
    defs = (
        gradient("up", [(0, colour), (1, colour)], 4, 146, (0.3, 0.85))
        + gradient("fall", [(0, colour), (0.55, colour), (1, colour)], 6, 140, (0.42, 0.2, 0.04))
        + soft("spray", colour, 0.5)
        + '<clipPath id="column"><path d="M22.6,146L20.2,44C19.8,26 19.6,12 21.6,4C24.6,8 26,24 26,44L25.4,146Z"/></clipPath>'
    )
    # Thicker water in the column, six times as it goes up.
    surges = "".join(
        f'<ellipse cx="23" cy="{146 - 24 * (i + now):.1f}" rx="3.4" ry="7" fill="url(#spray)"/>' for i in range(-1, 7)
    )
    pick = random.Random(5)
    drops, mist = "", ""
    for i in range(30):
        start, aside, size, late = pick.random(), pick.uniform(-1, 1), pick.uniform(0.5, 1.25), pick.uniform(-4, 4)
        for part in range(FALL):
            t = (start + (part + now) / FALL) % 1
            x = 23 + (6 + 17 * t) * t ** 0.5 + aside * (2 + 8 * t)
            y = 7 + 134 * t ** 1.6 + late * t
            fade = min(1, t * 8) * min(1, (1 - t) * 6)
            drops += f'<circle cx="{x:.1f}" cy="{y:.1f}" r="{size:.2f}" fill="#{colour}" fill-opacity="{(0.85 - 0.45 * t) * fade:.2f}"/>'
            if i % 6 == 0:
                mist += f'<ellipse cx="{min(x, 49):.1f}" cy="{y:.1f}" rx="{4 + 6 * t:.1f}" ry="{8 + 9 * t:.1f}" fill="url(#spray)" fill-opacity="{0.6 * fade:.2f}"/>'
    crown = [(24, 12 + 1.2 * math.sin(wave), 9 + 0.8 * math.cos(wave), 9, 0.7)]
    foot = [(27, 145, 18 + 1.6 * math.sin(wave), 4.6 + 0.5 * math.cos(wave), 1)]
    return picture(
        60, 150,
        shape("M21,7C31,3 41,18 45,48C48,76 50,108 51,141C42,143 33,143 24,144C24,96 25,46 21,7Z", "url(#fall)") + mist
        + shape("M22.6,146L20.2,44C19.8,26 19.6,12 21.6,4C24.6,8 26,24 26,44L25.4,146Z", "url(#up)")
        + f'<g clip-path="url(#column)">{surges}</g>'
        + drops + ellipses(foot + crown, "url(#spray)"),
        defs,
    )


WHEEL = 32
CABINS = 15


def wheel(name, frame=0):
    """The Riesenrad around 40, 40. Its cabins always hang upright.

    [FRAMES] pictures turn it from one cabin to the next, and then it looks as at the beginning."""
    c = CITY[name]
    out = (
        f'<circle cx="40" cy="40" r="{WHEEL - 1.5}" fill="none" stroke="{c["iron"]}" stroke-width="1.7"/>'
        f'<circle cx="40" cy="40" r="{WHEEL - 5.5}" fill="none" stroke="{c["iron"]}" stroke-width="0.8"/>'
    )
    for i in range(CABINS):
        turn = 2 * math.pi * (i + frame / FRAMES) / CABINS
        x, y = math.cos(turn), math.sin(turn)
        out += outline(f"M40,40L{40 + (WHEEL - 1.5) * x:.2f},{40 + (WHEEL - 1.5) * y:.2f}", c["iron"], 0.55, 0.8)
        out += (
            f'<rect x="{40 + (WHEEL + 1.4) * x - 2.9:.2f}" y="{40 + (WHEEL + 1.4) * y - 2.3:.2f}" width="5.8" height="4.6" rx="1.3" '
            f'fill="{c["cabin"]}"/>'
        )
        if c["lights"]:
            out += f'<circle cx="{40 + (WHEEL - 5.5) * x:.2f}" cy="{40 + (WHEEL - 5.5) * y:.2f}" r="0.9" fill="#FFD38A"/>'
    out += f'<circle cx="40" cy="40" r="3" fill="{c["iron"]}"/>'
    return picture(80, 80, out)


# ---- The beach ----

BEACH = {
    NIGHT: dict(sand=[(0, "5A696B"), (0.12, "435458"), (0.3, "283A40"), (1, "0A161A")], wet="223840", trunk="#14292E", leaf=("#0E2E31", "#153A3B"),
                cloth=("#6E4A4C", "#93A3A7"), wood="#1A3036"),
    DAY: dict(sand=[(0, "F6E3B8"), (0.1, "E2BF88"), (0.2, "A98458"), (0.36, "705138"), (0.65, "473325"), (1, "231A15")], wet="B08A5A", trunk="#7A5A40", leaf=("#1F6B57", "#2F8A6A"),
              cloth=("#E0604A", "#FFF8EC"), wood="#8A6444"),
    WARM: dict(sand=[(0, "EDBB8A"), (0.1, "C08A64"), (0.2, "85604B"), (0.36, "553E36"), (0.65, "35292A"), (1, "181517")], wet="7D5A4A", trunk="#3B3434", leaf=("#20403F", "#2C504A"),
               cloth=("#B94F3E", "#FFE4C8"), wood="#4A3A36"),
}
# On the beach we stand on the sand and look out to sea. The horizon is higher than elsewhere, so there is room for the sea.
HORIZON = 238
FAR_ISLAND = "M250,238C266,233.4 284,231 302,232.4C318,233.8 330,236 342,238Z"
# The palms: the crowns stand at the upper ends.
TRUNKS = "M63,289C64,258 58,222 46.6,204.6L49.6,202.8C62,220 70,256 69.4,289ZM23,287C27,262 25,238 20.6,221.4L23,220C29,236 31.6,262 28.4,287Z"


def beach(name):
    c = LIGHT[name] | COAST[name] | BEACH[name]
    sea = {
        DAY: [(0, "2F8FA3"), (0.45, "3FAEB6"), (1, "8ADAD2")],
        NIGHT: [(0, "163F4D"), (0.5, "1D4A59"), (1, "2A5C68")],
        WARM: [(0, "8F7468"), (0.4, "5F6E74"), (1, "9A8478")],
    }[name]
    defs = (
        gradient("water", sea, HORIZON, 288)
        + gradient("far", list(zip((0, 1), c["far"])), 230, HORIZON)
        # The sand gets dark towards us, because the numbers stand on it.
        + gradient("sand", c["sand"], 266, 450)
        + gradient("mist", [(0, c["mist"][0]), (1, c["mist"][0])], 212, HORIZON, (0, c["mist"][1]))
        + soft("cloud", *c["cloud"])
    )
    red, white = c["cloth"]
    sand = SURF_LINE + "V450H-24Z"
    pick = random.Random(5)
    grains = "".join(
        f'<circle cx="{pick.uniform(4, 446):.1f}" cy="{pick.uniform(294, 440):.1f}" r="{pick.uniform(0.5, 1):.2f}" fill="#{c["sand"][0][1]}" fill-opacity="{pick.uniform(0.12, 0.3):.2f}"/>'
        for _ in range(70)
    )
    ripples = crests(((316, 4, 24, 2, 0.5), (358, 4, 30, 2.4, 0.4), (412, 3, 36, 3, 0.35)), 4, c["sand"][0][1], 0.2, 1.4)
    body = (
        ellipses(CLOUDS, "url(#cloud)")
        + shape(FAR_ISLAND, "url(#far)", 0.8)
        + shape(f"M0,212H450V{HORIZON}H0Z", "url(#mist)")
        + shape(f"M0,{HORIZON}H450V300H0Z", "url(#water)")
        + crests(((243, 8, 8, 1, 0.6), (251, 7, 12, 1.5, 0.7), (261, 6, 16, 2, 0.7)), 8, c["foam"][0], c["foam"][1], 1.1)
        + shape(sand, "url(#sand)")
        # The sand is wet where the waves reach it.
        + outline(SURF_LINE, "#" + c["wet"], 11, 0.5)
        + grains + ripples
        + shape("M8,292C22,286 60,285 84,291C60,295 30,295.6 8,292Z", "#" + c["wet"], 0.5)
        + shape("M362,288.6C376,285.4 402,285.8 414,289C400,291.8 376,291.8 362,288.6Z", "#" + c["wet"], 0.5)
        # A ball.
        + f'<circle cx="292" cy="295" r="3.8" fill="{white}"/>' + shape("M292,291.2A3.8,3.8 0 0 1 295.8,295L292,295ZM292,298.8A3.8,3.8 0 0 1 288.2,295L292,295Z", red)
    )
    return svg(450, defs, body)


def beach_front(name):
    """What stands on the beach. A picture of its own, because the foam runs behind it."""
    c = BEACH[name]
    red, white = c["cloth"]
    wood = c["wood"]
    return svg(
        450, "",
        shape(TRUNKS, c["trunk"])
        # A parasol and a deck chair.
        + '<g transform="translate(10 24)">'
        + outline("M371,263L365.4,228", wood, 1.8)
        + shape("M341.4,238.6C343,226 354,218.8 364.6,218.6C376,218.6 387.4,224.4 390.6,231Z", white)
        + shape("M341.4,238.6C343,226 354,218.8 364.6,218.6C358,223 353,230 352.2,236.9ZM363.2,235.2C361.8,228 362.4,222 364.6,218.6C369.6,221.8 373.4,227.4 374.6,233.4ZM383,232.2C379.6,225 372,220 364.6,218.6C376,218.6 387.4,224.4 390.6,231Z", red)
        + outline("M364.6,218.6L364.2,216", wood, 1.4)
        + outline("M383,262.4L394.6,255.6M386.6,266L401,257.4M398,252L404.4,266M394.6,255.6L402,247.6", wood, 1.6)
        + outline("M385,261.6L395,255.4L402.4,247", white, 2.6)
        + "</g>",
    )


def lights(places, colour="FFC46B", strength=0.55, body=""):
    """What shines from dusk to dawn. A picture of its own: in the sky the night shows through the day."""
    return svg(450, soft("lamp", colour, strength), ellipses(places, "url(#lamp)") + body)


def fire(frame):
    """The camp fire while it burns. Every movement in it fits a whole number of times into the [FRAMES] pictures."""
    def sway(times, start=0.0):
        return math.sin(2 * math.pi * times * frame / FRAMES + start)

    tall = 11.8 + 1.5 * sway(3) + 1.1 * sway(5, 1.3)
    lean = 1.3 * sway(2, 0.6) + 0.8 * sway(5, 2.1)
    fork = 7.4 + 1.2 * sway(4, 0.9)
    heart = 5.8 + 0.9 * sway(4, 2.4)
    top = 263.4 - tall
    glow = 0.58 + 0.05 * sway(3) + 0.04 * sway(5, 1.3)
    body = ellipses([(128, 259, round(31 + sway(3), 2), 16, 1)], "url(#lamp)")
    body += outline("M122.6,265.4L133.4,262.6M122.8,262.6L133.2,265.4", "#241E1E", 1.8)
    body += shape(
        f"M{128 + lean:.2f},{top:.2f}C{131.6 + lean / 2:.2f},{top + tall * 0.4:.2f} 133,261.4 128,263.4"
        f"C123,261.6 123.4,258 {125.8 + lean / 3:.2f},{263.4 - fork:.2f}"
        f"C126.4,{264.6 - fork:.2f} {127.6 + lean / 2:.2f},{top + tall * 0.42:.2f} {128 + lean:.2f},{top:.2f}Z", "#FFB65A",
    )
    body += shape(f"M{128.2 + lean / 3:.2f},{262.8 - heart:.2f}C130.4,259.2 130.2,262 128,262.8C125.8,262 126,260 {128.2 + lean / 3:.2f},{262.8 - heart:.2f}Z", "#FFF0C4")
    # Sparks: each rises once in a round, and is gone at the top.
    for start, aside in ((0.1, 3.2), (0.45, -2.6), (0.75, 1.0)):
        way = (frame / FRAMES + start) % 1
        x = 128 + aside * way + 0.9 * math.sin(7 * way + start)
        body += f'<circle cx="{x:.2f}" cy="{255 - 17 * way:.2f}" r="0.75" fill="#FFC46B" fill-opacity="{math.sin(math.pi * way) * 0.9:.2f}"/>'
    return picture(72, 44, body, soft("lamp", "FF9E4A", round(glow, 3)), left=92, top=233)


def camp_fire():
    """The fire that stands still, on the whole face."""
    return svg(450, soft("lamp", "FF9E4A", 0.58), '<g transform="translate(36 36)">' + ellipses([(128, 259, 32, 16, 1)], "url(#lamp)")
        + outline("M122.6,265.4L133.4,262.6M122.8,262.6L133.2,265.4", "#241E1E", 1.8)
        + shape("M128,251.6C132.6,256 133,261.4 128,263.4C123,261.6 123.6,257.4 126,255.6C126.4,257 127.8,256 128,251.6Z", "#FFB65A")
        + shape("M128.2,257C130.4,259.2 130.2,262 128,262.8C125.8,262 126,260 128.2,257Z", "#FFF0C4") + "</g>")


def resting_beach():
    line = "#63B3B1"
    leaves = "M48,203Q30,192 16,208M48,203Q36,186 24,192M48,203Q52,184 66,190M48,203Q66,193 80,209M48,203Q58,200 64,216"
    return svg(
        450, "",
        outline(SURF_LINE, line, 1.6, 0.75)
        + outline("M66,276C66,250 59,218 48,203" + leaves, line, 1.4, 0.75)
        + f'<g transform="translate(10 24)">{outline("M371,263L365.4,228M341.4,238.6C343,226 354,218.8 364.6,218.6C376,218.6 387.4,224.4 390.6,231Z", line, 1.4, 0.75)}</g>'
        + outline(f"M84,{HORIZON}H440", line, 1.3, 0.35),
    )


# ---- Geneva and Vienna ----

CITY = {
    NIGHT: dict(white="#93A9B2", dark="#0B2028", glow="#FFD38A", funnel="#6B5A38", iron="#6F8E99", cabin="#8A4A48", lights=True,
                wall=("#1B3A44", "#234650", "#17333C"), roof="#102A32", stone="#3D5B65", shade="#2C4952", copper="#3A6A68", tile=("#5A6A4A", "#38505A"), windows=0.75),
    DAY: dict(white="#FBFAF5", dark="#23454E", glow="#47808C", funnel="#D9A441", iron="#4B6670", cabin="#C2433A", lights=False,
              wall=("#E9DFCB", "#F3ECDD", "#D8CDBA"), roof="#B0705A", stone="#D9CFBD", shade="#A79E90", copper="#6FB0A0", tile=("#E0B84C", "#4F7F74"), windows=0.0),
    WARM: dict(white="#FFEBD8", dark="#2B3840", glow="#FFD38A", funnel="#B8823A", iron="#5B5257", cabin="#A8443A", lights=True,
               wall=("#C99C80", "#D9AC8C", "#B08871"), roof="#7A5149", stone="#C39C84", shade="#8C7068", copper="#6E8A80", tile=("#D9A24E", "#6F6A5C"), windows=0.7),
}

# The view of Mont Blanc from Geneva, drawn after photos. The needles are on the left. Then the massif rises in three steps to
# the summit on the right, and the long Salève cuts in front of its foot.
ALPS = (
    "M17.5,240.1L25.1,236.4L30.4,237.7L35.5,233.5L41.2,236.6L49.8,237.7L57.4,234.7L63.1,237.3L72.6,236.1L80.2,235.4"
    "L84.9,233.1L88.7,235.4L92,238.3L95,235.4L98.8,227.8L102.6,224.2L105.8,226.9L108.7,226.4L114,231.2L116.7,228.3"
    "L125.8,227.8L130,228.5L137.2,227.4L143.8,229.2L148.6,230.1L155.2,230.6L160,228.2L165.3,225.4L171.4,227.8L175.2,230.1"
    "L183.7,231.2L192.3,231.2L195.5,228.8L200.3,222.1L205.6,219.3L211.7,217.4L216,219.8L220.8,221.1L228.4,221.1L233.1,217.4"
    "L235,215.5L238.8,215.5L242.6,212.6L247.4,214.9L255.9,215.9L262.2,216L263.7,213L267.3,212.1L271.1,212.1L275.9,208.8"
    "L281.6,206L285,205L289.2,207.3L294.9,210.2L301.5,212.2L307.2,214.5L311.6,219.8L315.8,220.2L323.2,217.1L327.2,219.5"
    "L331.9,224L342.4,265H8Z"
)
# The sides away from the light.
ALPS_SHADE = (
    "M102.6,224.2L105.8,226.9L108.7,226.4L114,231.2L112.5,236.4L109.1,232.5L107.9,238.3L104.9,231.6L103.4,235.4L101.8,228.8"
    "ZM84.9,233.1L88.7,235.4L92,238.3L89.7,240.1L86.6,237.7ZM116.7,228.3L119.3,228.2L120.8,233.5L124.3,236.4L120.1,235.4"
    "L117.8,238.3L115.5,232.5ZM137.2,227.4L143.8,229.2L145.7,234.5L141.4,232.5L139.5,236.4L137.2,231.6ZM165.3,225.4"
    "L171.4,227.8L175.2,230.1L177.5,234.7L172.9,232.3L170.6,236.4L166.8,231.2L163.8,234.7L164.2,229ZM211.7,217.4L216,219.8"
    "L220.8,221.1L222.3,227.8L220.4,233.5L217.4,228.8L215.5,233.9L213.2,227.8L214.3,223ZM200.3,222.1L203.7,220.6"
    "L201.8,225.9L203.3,231.2L199.1,228.8L196.5,231.6L197.2,226.9ZM242.6,212.6L247.4,214.9L248.1,218.3L245.1,219.8L247,224"
    "L243.2,222.1L240.9,227.8L237.9,223L240.9,218.7ZM235,215.5L238.8,215.5L237.1,219.8L238.3,224L234.5,222.1L232.2,218.7Z"
    "M285,205L289.2,207.3L294.9,210.2L301.5,212.2L307.2,214.5L311.6,219.8L306.3,218.7L302.9,220.6L298.7,216.4L295.3,218.7"
    "L291.5,213.3L288.4,213L286.9,209.2ZM263.7,213L267.3,212.1L269,214.9L266.4,217.1L263,216.4ZM323.2,217.1L327.2,219.5"
    "L331.9,224L327.2,224.4L324.5,220.9Z"
)
# The bare bands of rock below the snow, and the woods at the foot.
ALPS_ROCK = (
    "M149.5,248.3L160,244.9L171.4,241.5L183.7,238.5L194.2,237.7L203.7,235L213.2,233.1L219.8,233.9L225.5,237.7L232.2,239.6"
    "L239.8,234.7L247.4,229L256.9,226.6L268.3,224.4L280.6,222.8L285.4,224L275.9,227.1L266.4,230.1L257.8,234.7L251.2,239.6"
    "L247.4,247.2L243.6,254.4L213.2,265.8L137.2,265.8Z"
)
FOOTHILLS = (
    "M144.8,251.5L160,247.2L175.2,246.4L186.6,249.1L196.1,247.2L205.6,249.9L217,247.2L226.5,249.9L236,243L243.6,239.6"
    "L251.2,238L258.8,239.2L270.2,244.9L270.2,265.8L137.2,265.8Z"
)
VOIRONS = "M0,265V237C14,231.6 32,231 48,235.4C66,241 84,249.4 104,255C116,258.4 126,261 136,265Z"
PETIT_SALEVE = "M62,265C84,256 100,249 114,243C122,239.6 132,237.4 141,240C154,244 168,254 190,265Z"
SALEVE = "M196,265C212,259 226,252 242,245C262,236 282,229.4 304,224.8C324,221 344,220.4 362,219.6L392,217.6L420,218.4L450,217V265Z"
STRATA = "M232,253C254,243 280,235.4 306,231.6L330,229M244,255.6C266,247.4 290,241.4 318,238M362,227L392,225L420,226.2L450,225M366,234.6L396,232.4L424,234L450,232.8M108,250L130,246.4L150,248"

VIENNA_WOODS = "M0,265V240C22,233 48,231 72,236C96,241 112,238 134,232C158,226 180,229 202,236C228,244 252,240 276,235C304,229 332,234 356,240C386,247 420,241 450,236V265Z"
NEARER_WOODS = "M0,265V250C30,245 62,247 96,250C140,254 176,247 214,248C260,249 300,254 340,250C380,246 420,248 450,250V265Z"


def houses(places, seed, c, snowy):
    """Rows of them: from, to, the lowest and the highest roof. Some lights are on at night."""
    pick = random.Random(seed)
    out = ""
    for left, right, low, high in places:
        x = left
        while x < right - 5:
            wide = min(pick.uniform(9, 17), right - x)
            top = pick.uniform(high, low)
            roof = top - pick.uniform(2.6, 4.6)
            wall = pick.choice(c["wall"])
            out += shape(f"M{x:.1f},266V{top:.1f}H{x + wide:.1f}V266Z", wall)
            out += shape(
                f"M{x - 0.5:.1f},{top + 0.3:.1f}L{x + 2:.1f},{roof:.1f}H{x + wide - 2:.1f}L{x + wide + 0.5:.1f},{top + 0.3:.1f}Z",
                c["cap"] if snowy else c["roof"],
            )
            for row in range(int((264 - top) // 4.4)):
                for column in range(int((wide - 2) // 3.4)):
                    if not c["windows"]:
                        light, strength = c["dark"], 0.32
                    elif pick.random() < 0.55:
                        light, strength = "#FFD38A", c["windows"]
                    else:
                        continue
                    out += shape(f"M{x + 2 + 3.4 * column:.1f},{top + 1.8 + 4.4 * row:.1f}h1.5v2.1h-1.5Z", light, strength)
            x += wide
    return out


def trees(places, seed, colour, cap=None):
    pick = random.Random(seed)
    out = ""
    for left, right, size in places:
        x = left
        while x < right:
            r = size * pick.uniform(0.75, 1.2)
            out += f'<ellipse cx="{x:.1f}" cy="{264.6 - r * 0.9:.1f}" rx="{r:.1f}" ry="{r * 1.05:.1f}" fill="{colour}"/>'
            if cap:
                out += f'<ellipse cx="{x:.1f}" cy="{264.2 - r * 1.5:.1f}" rx="{r * 0.72:.1f}" ry="{r * 0.42:.1f}" fill="{cap}"/>'
            x += r * 1.35
    return out


def city_on_water(name, c, defs, behind, front, night_glow=(), near=""):
    """The city, once more upside down in the water, and what lights there are on it."""
    defs += (
        gradient("water", c["water"], WATER, 450)
        + gradient("mist", [(0, c["mist"][0]), (1, c["mist"][0])], 238, WATER, (0, round(c["mist"][1] * 0.8, 2)))
        + soft("cloud", *c["cloud"])
        + gradient("fade", [(0, "fff"), (1, "fff")], WATER, 306, (0.42, 0))
        + f'<mask id="m"><path fill="url(#fade)" d="M0,{WATER}H450V306H0Z"/></mask>'
    )
    body = (
        ellipses(CLOUDS, "url(#cloud)") + behind + shape(f"M0,238H450V{WATER}H0Z", "url(#mist)") + front
        + shape(f"M0,{WATER}H450V450H0Z", "url(#water)")
        + f'<g mask="url(#m)"><g transform="translate(0 {WATER}) scale(1 -0.75) translate(0 -{WATER})">{front}</g></g>'
        + outline(RIPPLES, "#" + c["ripples"][0], 1.3, c["ripples"][1])
    )
    for x in night_glow:
        for i, half in enumerate((3, 2.2, 3, 1.6)):
            body += outline(f"M{x - half},{269 + 4 * i}H{x + half}", "#FFC46B", 1.2, round(0.5 - 0.11 * i, 2))
    return svg(450, defs, body + near)


def geneva(name, snowy=False):
    c = LIGHT[name] | (SNOWY[name] if snowy else {}) | CITY[name]
    c["cap"] = "#" + SNOWY[name]["cap"]
    snow = {NIGHT: ("8FB0BC", "5F8491"), DAY: ("FFFFFF", "D6EAEC"), WARM: ("FFE9D2", "E8B494")}[name]
    shade = {NIGHT: "#3C5E6A", DAY: "#8DB9C4", WARM: "#A98482"}[name]
    defs = (
        gradient("alps", [(0, snow[0]), (0.5, snow[1]), (1, c["far"][0])], 197, 264)
        + gradient("far", list(zip((0, 1), c["far"])), 222, WATER)
        + gradient("mid", list(zip((0, 1), c["mid"])), 225, WATER)
    )
    behind = (
        shape(ALPS, "url(#alps)") + shape(ALPS_ROCK, shade, 0.45) + shape(ALPS_SHADE, shade, 0.62)
        + shape(FOOTHILLS, "url(#far)", 0.8)
        + shape(VOIRONS, "url(#mid)", 0.85) + shape(PETIT_SALEVE, "url(#mid)", 0.95) + shape(SALEVE, "url(#mid)")
        + outline(STRATA, "#" + c["lit"][0], 1.1, c["lit"][1])
    )
    if snowy:
        behind += shape("M114,243C122,239.6 132,237.4 141,240L152,244.6L143,244L136,246.6L128,244L120,246L108,246Z", c["cap"], 0.9)
    green = "#" + {NIGHT: "0F2C32", DAY: "3C7F6C", WARM: "33504C"}[name]
    stone, dark, copper = c["stone"], c["shade"], c["copper"]
    cap = c["cap"] if snowy else copper
    front = (
        trees(((104, 446, 5.2),), 4, green, c["cap"] if snowy else None)
        # The old town on its hill, with the cathedral of Saint Peter: two square towers and a green spire.
        + shape("M292,266C304,257 322,250.6 344,250C366,250 380,257 392,266Z", green)
        + houses(((306, 334, 256, 250), (358, 380, 256, 251)), 12, c, snowy)
        + shape("M330,252V241H364V252Z", stone) + shape("M329,241.4L333,236H361L365,241.4Z", c["cap"] if snowy else c["roof"])
        + shape("M331,250V229.6H338.6V250ZM355,250V229.6H362.6V250Z", stone)
        + shape("M336.6,250V229.6H338.6V250ZM360.6,250V229.6H362.6V250Z", dark)
        + shape("M330.4,230L331.6,228H338L339.2,230ZM354.4,230L355.6,228H362L363.2,230Z", cap)
        + shape("M344.4,236L347.2,214L350,236Z", cap)
        + houses(((112, 292, 257, 249), (392, 450, 257, 250)), 21, c, snowy)
        # The jetty of the jet, and the white lighthouse of the Pâquis.
        + shape("M18,266V263.4H94V266Z", dark)
        + shape("M406.4,264L407.8,244H413.2L414.6,264Z", c["white"]) + shape("M406,244H415V245.6H406ZM408.4,239.4H412.6V244H408.4Z", dark)
        + shape("M407.4,239.6L410.5,235.6L413.6,239.6Z", copper) + shape("M396,266V263H428V266Z", dark)
    )
    if c["lights"]:
        front += shape("M408.9,240H412.1V243.6H408.9Z", "#FFF1CF")
    return city_on_water(name, c, defs, behind, front, (410, 150, 214, 262, 322) if c["lights"] else ())


STEFFL = "M66,150L67.4,170L69.8,172L70.4,190L72.8,193L73.4,214L75.6,217V265H56.4V217L58.6,214L59.2,193L61.6,190L62.2,172L64.6,170Z"
STEFFL_LINES = "M60.6,265V196M66,265V176M71.4,265V196M58.6,214H73.4M59.2,193H72.8M56.4,236H75.6"


# The numbers stand on the park, so it is never brighter than the water of the other places.
PARK = {
    NIGHT: dict(lawn=("12353A", "0D272D", "07171C"), white=("2F525D", "17363F", "07171C"), tree="#0A2329", trunk="#081A1F", path=0.05),
    DAY: dict(lawn=("3A8168", "1F5B52", "0A262B"), white=("6E9CA6", "2B5C66", "0A262B"), tree="#285F50", trunk="#4A4A40", path=0.1),
    WARM: dict(lawn=("4C6553", "28443F", "0B1F24"), white=("A48A80", "4A5355", "0B1F24"), tree="#2A433E", trunk="#2B302E", path=0.08),
}
LAMPS = (60, 165, 285, 390)


def park(name, c, snowy):
    """The near bank of the Danube Canal: a quay, lamps, a lawn with a path, and old trees at both sides."""
    p = PARK[name]
    lawn = p["white"] if snowy else p["lawn"]
    out = shape("M0,283.4C130,281.4 320,281.4 450,283.4V291H0Z", c["shade"]) + outline("M0,283.4C130,281.4 320,281.4 450,283.4", c["cap"] if snowy else c["stone"], 1.8)
    out += shape("M0,288C130,286 320,286 450,288V450H0Z", "url(#lawn)")
    out += shape("M232,286.6H246C250,300 226,318 214,342C200,372 214,410 236,450H150C140,410 152,366 182,336C206,312 236,302 232,286.6Z", "#FFFFFF", p["path"])
    for x in LAMPS:
        out += outline(f"M{x},306V287M{x - 2.4},306H{x + 2.4}", c["iron"], 1.2)
        out += shape(f"M{x - 1.9},287.4L{x - 2.6},282.4H{x + 2.6}L{x + 1.9},287.4Z", c["glow"] if c["lights"] else c["white"]) + shape(f"M{x - 3.1},282.4L{x},279.8L{x + 3.1},282.4Z", c["iron"])
    for x, y, r in ((7, 280, 15), (27, 289, 9.5), (443, 280, 15), (422, 289, 9.5)):
        out += shape(f"M{x - r * 0.1:.1f},{y}H{x + r * 0.1:.1f}V{y + r * 1.5:.1f}H{x - r * 0.1:.1f}Z", p["trunk"])
        for dx, dy, part in ((-0.55, 0.25, 0.62), (0.55, 0.25, 0.62), (0, -0.3, 0.78), (0, 0.35, 0.7)):
            out += f'<circle cx="{x + dx * r:.1f}" cy="{y + dy * r:.1f}" r="{part * r:.1f}" fill="{p["tree"]}"/>'
        if snowy:
            out += f'<ellipse cx="{x}" cy="{y - r * 0.72:.1f}" rx="{r * 0.62:.1f}" ry="{r * 0.3:.1f}" fill="{c["cap"]}"/>'
    return out


def vienna(name, snowy=False):
    c = LIGHT[name] | (SNOWY[name] if snowy else {}) | CITY[name]
    c["cap"] = "#" + SNOWY[name]["cap"]
    defs = (
        gradient("far", list(zip((0, 1), c["far"])), 226, WATER)
        + gradient("mid", list(zip((0, 1), c["mid"])), 244, WATER)
        + gradient("lawn", list(zip((0, 0.3, 1), PARK[name]["white" if snowy else "lawn"])), 286, 450)
    )
    stone, dark, copper, iron = c["stone"], c["shade"], c["copper"], c["iron"]
    cap = c["cap"] if snowy else copper
    green = "#" + {NIGHT: "0F2C32", DAY: "3C7F6C", WARM: "33504C"}[name]
    behind = (
        shape(VIENNA_WOODS, "url(#far)") + shape(NEARER_WOODS, "url(#mid)")
        # The Danube Tower, far away.
        + shape("M309.4,262L310.4,214H312.6L313.6,262Z", stone, 0.9) + outline("M311.5,214V199", stone, 0.9, 0.9)
        + shape("M306,214.6H317L315.4,218.4H307.6ZM307.6,210.8H315.4L316.4,213.4H306.6Z", dark, 0.95)
    )
    # The roof of the cathedral with its zigzag of coloured tiles.
    zigzag = "".join(outline(f"M{80 - 0.6 * i},{229.6 + 5 * i}" + "".join(f"l3.6,{3.4 if k % 2 == 0 else -3.4}" for k in range(12)), c["tile"][i % 2], 1.5) for i in range(4))
    front = (
        houses(((0, 54, 257, 248), (128, 192, 257, 249)), 31, c, snowy)
        + shape("M76,265V246H126V265Z", stone) + shape("M75,247.4L80,226H120.6L127,247.4Z", c["cap"] if snowy else dark)
        + ("" if snowy else zigzag)
        + "".join(shape(f"M{x},262V252.6L{x + 2},249.6L{x + 4},252.6V262Z", c["glow"] if c["lights"] else c["dark"], 0.8 if c["lights"] else 0.5) for x in range(80, 122, 8))
        # The north tower was never finished, and has a small dome.
        + shape("M112,265V222H122V265Z", stone) + shape("M119.4,265V222H122V265Z", dark)
        + shape("M112.4,222C112.4,217 115,215.6 117,212C119,215.6 121.6,217 121.6,222Z", cap)
        + shape(STEFFL, stone) + shape("M66,150L67.4,170L69.8,172L70.4,190L72.8,193L73.4,214L75.6,217V265H70L68,190Z", dark, 0.65)
        + outline(STEFFL_LINES, c["dark"], 0.7, 0.4)
        # The dome of the Karlskirche between its two columns.
        + shape("M196,265V250H246V265Z", stone) + shape("M208,250V240H234V250Z", stone)
        + shape("M206.6,240.6C207,229 213,223.4 221,222.4C229,223.4 235,229 235.4,240.6Z", cap)
        + outline("M213,240C213.6,232 216,226 221,223M229,240C228.4,232 226,226 221,223M221,240V223", c["dark"], 0.7, 0.35)
        + shape("M218.6,223V217.4H223.4V223ZM218.2,217.6L221,213L223.8,217.6Z", cap)
        + shape("M199,265V234.6H204V265ZM238,265V234.6H243V265Z", c["white"]) + shape("M198.4,234.8L201.5,229.6L204.6,234.8ZM237.4,234.8L240.5,229.6L243.6,234.8Z", copper)
        + outline("M199,260L204,257M199,254L204,251M199,248L204,245M199,242L204,239M238,260L243,257M238,254L243,251M238,248L243,245M238,242L243,239", dark, 0.8, 0.8)
        + shape("M214,250L221,245.6L228,250Z", dark) + "".join(shape(f"M{x},265V251H{x + 2}V265Z", c["white"]) for x in (212, 217, 223, 228))
        + houses(((248, 346, 258, 250), (424, 450, 258, 251)), 44, c, snowy)
        # The feet of the wheel stand among the trees of the Prater.
        + outline("M384,222L369,265M384,222L399,265M376.4,244H391.6", iron, 2.2)
        + trees(((342, 432, 5.6), (4, 50, 3.6), (130, 194, 3.4)), 9, green, c["cap"] if snowy else None)
        + shape("M0,266V262.8H450V266Z", c["cap"] if snowy else dark)
    )
    return city_on_water(name, c, defs, behind, front, (66, 150, 221, 290, 384) if c["lights"] else (), park(name, c, snowy))


def resting_geneva():
    line = "#63B3B1"
    ridge = ALPS[:ALPS.index("L342.4,265")]
    return svg(
        450, "",
        outline(ridge, line, 1.6, 0.75) + outline("M20,265H430M70,275H380", line, 1.3, 0.35)
        + outline("M210,259C226,252 242,245 262,236.6C282,229.4 304,224.8 329,221.6M366,219.4L392,217.6L420,218.4L444,217.4", line, 1.3, 0.45)
        + outline("M52,264V122C60,120 72,140 77,172C80,200 81,230 82,258", "#CFE6F2", 1.5, 0.75)
        + outline("M331,265V229.6H338.6V265M355,265V229.6H362.6V265M344.4,240L347.2,214L350,240M338.6,240H355", line, 1.3, 0.75),
    )


def resting_vienna():
    line = "#63B3B1"
    return svg(
        450, "",
        outline(STEFFL + "M80,226H112M75.6,247H112M112,265V222H122V265", line, 1.4, 0.75)
        + outline("M206.6,250V240.6C207,229 213,223.4 221,222.4C229,223.4 235,229 235.4,240.6V250M196,265V250H246V265M221,222V213", line, 1.4, 0.75)
        + f'<circle cx="384" cy="222" r="{WHEEL}" fill="none" stroke="{line}" stroke-width="1.6" stroke-opacity="0.75"/>'
        + outline("M384,222L369,265M384,222L399,265", line, 1.4, 0.75)
        + outline("M20,265H430M70,275H380", line, 1.3, 0.35),
    )



def resting_coast():
    line = 'fill="none" stroke="#63B3B1" stroke-linecap="round" stroke-linejoin="round"'
    rock = ROCK.replace("M314,265L", "M").replace("V265Z", "")
    return svg(
        450, "",
        f'<path {line} stroke-width="1.6" stroke-opacity="0.75" d="{rock}"/>'
        f'<path {line} stroke-width="1.4" stroke-opacity="0.75" d="{TOWER}M388,203.5H404M389.8,192.8L396,186.4L402.2,192.8"/>'
        f'<path {line} stroke-width="1.2" stroke-opacity="0.5" d="{HULL}{MASTS}"/>'
        f'<path {line} stroke-width="1.3" stroke-opacity="0.35" d="M20,265H80M136,265H430M70,275H380"/>'
        f'<path fill="#FFC46B" fill-opacity="0.9" d="{LAMP}"/>',
    )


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
    MOVING.mkdir(exist_ok=True)
    for old in MOVING.glob("*.svg"):
        old.unlink()
    for name in SKIES:
        (HERE / f"sky_{name}.svg").write_text(sky(name))
    for name in LIGHT:
        (HERE / f"land_{name}.svg").write_text(land(name))
        (HERE / f"land_{name}_snow.svg").write_text(land(name, snowy=True))
        (HERE / f"coast_{name}.svg").write_text(coast(name))
        (HERE / f"coast_{name}_snow.svg").write_text(coast(name, snowy=True))
        (HERE / f"ice_{name}.svg").write_text(ice(name))
    for name in LIGHT:
        (HERE / f"beach_{name}.svg").write_text(beach(name))
        (HERE / f"beach_front_{name}.svg").write_text(beach_front(name))
        for place, draw in (("geneva", geneva), ("vienna", vienna)):
            (HERE / f"{place}_{name}.svg").write_text(draw(name))
            (HERE / f"{place}_{name}_snow.svg").write_text(draw(name, snowy=True))
        moving = dict(ship=ship, sail=sailing_boat, steamer=steamer, barge=river_boat, surf=surf, palm=palm_crown, jet=jet, wheel=wheel)
        for thing, draw in moving.items():
            (HERE / f"m_{thing}_{name}.svg").write_text(draw(name))
        # The first one is the picture above, which also stands for it when nothing moves.
        for i in range(1, FRAMES):
            for thing, draw in (("jet", jet), ("wheel", wheel)):
                (MOVING / f"m_{thing}_{name}_{i:02}.svg").write_text(draw(name, i))
    (HERE / "beach_lights.svg").write_text(camp_fire())
    (HERE / "m_fire.svg").write_text(fire(0))
    for i in range(1, FRAMES):
        (MOVING / f"m_fire_{i:02}.svg").write_text(fire(i))
    (HERE / "m_beam.svg").write_text(turning_beam())
    (HERE / "m_lamps.svg").write_text(coast_lamps())
    (HERE / "m_flash.svg").write_text(flash())
    (HERE / "m_ship_light.svg").write_text(ship_light())
    (HERE / "geneva_lights.svg").write_text(lights([(410.5, 241.8, 14, 11, 1), (347, 240, 30, 16, 0.6), (52, 262, 26, 8, 0.8)]))
    (HERE / "vienna_lights.svg").write_text(lights([(66, 226, 22, 46, 0.6), (221, 244, 34, 22, 0.8), (384, 256, 34, 14, 0.8)] + [(x, 285, 11, 10, 0.9) for x in LAMPS]))
    (HERE / "m_gull.svg").write_text(gull())
    (HERE / "m_boat.svg").write_text(rowing_boat())
    (HERE / "boat.svg").write_text(boat())
    (HERE / "coast_beam.svg").write_text(beam())
    (HERE / "coast_clouds.svg").write_text(heavy_clouds())
    (HERE / "coast_rough.svg").write_text(rough_sea())
    (HERE / "beach_rough.svg").write_text(rough_beach())
    (HERE / "land_rest.svg").write_text(resting())
    (HERE / "beach_rest.svg").write_text(resting_beach())
    (HERE / "geneva_rest.svg").write_text(resting_geneva())
    (HERE / "vienna_rest.svg").write_text(resting_vienna())
    (HERE / "coast_rest.svg").write_text(resting_coast())
    for old in HERE.glob("moon_*.svg"):
        old.unlink()
    for i in range(MOONS):
        (HERE / f"moon_{i:02}.svg").write_text(moon(i / MOONS))
    LAND.write_text(kotlin())


if __name__ == "__main__":
    main()
