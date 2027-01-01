#!/usr/bin/env python3
"""Draws every Neovio brand asset: launcher icons, TV banners, wordmarks, splash icons and splash animations.

Usage: pip install pillow resvg-py && python3 assets/brand/generate.py

wordmark.json holds "Neovio" as outlines from Red Hat Display ExtraBold (SIL Open Font License 1.1), one entry per letter.
"""
import io
import json
from pathlib import Path

import resvg_py
from PIL import Image

HERE = Path(__file__).resolve().parent
RES = HERE.parents[1] / "app/src/main/res"
LETTERS = json.loads((HERE / "wordmark.json").read_text())
WHITE = "#FFFFFF"

# name: (beam, lens, background)
PALETTES = {
    "": ("#FF6A3D", "#FFF3E4", "#17100E"),
    "arctic_blue": ("#5CC4FF", "#E8F6FF", "#0B1723"),
    "emerald": ("#2FD08A", "#E2FFF2", "#08201A"),
    "jade": ("#3FC7B0", "#E0FFF9", "#07211E"),
    "gold": ("#FFC83D", "#FFF6DC", "#211808"),
    "rose_gold": ("#F0A79B", "#FFEDE8", "#241618"),
    "copper": ("#D9824A", "#FFEBDA", "#21150D"),
    "graphite": ("#9EA5AF", "#F5F6F8", "#17181A"),
}
LAUNCHER = ["", "arctic_blue", "emerald", "rose_gold", "copper", "graphite"]
WORDMARKS = ["", "gold", "jade", "rose_gold", "arctic_blue", "graphite"]

# The mark is a projector: a round lens throwing three bars of light, in a 94 unit square.
MARK = 94
MIDDLE = MARK / 2
LENS_X, LENS_RADIUS = 14.5, 14
BAR_WIDTH = 13
BARS = [(43, 34), (65, 64), (87, 94)]  # centre x, height


def mark_svg(size, x, y, colors):
    beam, lens = colors
    shapes = f'<circle cx="{LENS_X}" cy="{MIDDLE}" r="{LENS_RADIUS}" fill="{lens}"/>'
    for centre, height in BARS:
        shapes += (f'<rect x="{centre - BAR_WIDTH / 2}" y="{MIDDLE - height / 2}" width="{BAR_WIDTH}" '
                   f'height="{height}" rx="{BAR_WIDTH / 2}" fill="{beam}"/>')
    return f'<g transform="translate({x} {y}) scale({size / MARK})">{shapes}</g>'


def points(letters=LETTERS):
    for letter in letters:
        for contour in letter:
            for op in contour:
                yield from zip(op[1::2], op[2::2])


TEXT_LEFT = min(p[0] for p in points())
TEXT_WIDTH = max(p[0] for p in points()) - TEXT_LEFT
CAP_HEIGHT = -min(p[1] for p in points(LETTERS[:1]))


def lockup(width):
    """Mark size, text scale and text offsets for a lockup of this width, mark on the left."""
    mark = width * 0.268
    gap = mark * 0.27
    scale = (width - mark - gap) / TEXT_WIDTH
    return mark, scale, mark + gap - TEXT_LEFT * scale


def lockup_svg(width, x, centre_y, colors):
    mark, scale, text_x = lockup(width)
    d = "".join(op[0] + " ".join(map(str, op[1:])) for letter in LETTERS for c in letter for op in c + [["Z"]])
    baseline = centre_y + CAP_HEIGHT * scale / 2
    return (mark_svg(mark, x, centre_y - mark / 2, colors)
            + f'<path transform="translate({x + text_x} {baseline}) scale({scale})" d="{d}" fill="{WHITE}"/>')


def save(path, width, height, body, background=None, view=None):
    view_w, view_h = view or (width, height)
    backdrop = f'<rect width="{view_w}" height="{view_h}" fill="{background}"/>' if background else ""
    svg = (f'<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{height}" '
           f'viewBox="0 0 {view_w} {view_h}">{backdrop}{body}</svg>')
    image = Image.open(io.BytesIO(bytes(resvg_py.svg_to_bytes(svg_string=svg))))
    path.parent.mkdir(parents=True, exist_ok=True)
    if path.suffix == ".webp":
        image.save(path, lossless=True)
    else:
        (image.convert("RGB") if background else image).save(path, optimize=True)


def rgb(color):
    return [round(int(color[i:i + 2], 16) / 255, 4) for i in (1, 3, 5)] + [1]


def still(value):
    return {"a": 0, "k": value}


def moving(*frames, ease=((0.4, 0), (0.2, 1))):
    """Eased keyframes from (time, value) pairs."""
    (out_x, out_y), (in_x, in_y) = ease
    keys = [{"t": time, "s": value, "i": {"x": [in_x], "y": [in_y]}, "o": {"x": [out_x], "y": [out_y]}}
            for time, value in frames]
    keys[-1] = {"t": keys[-1]["t"], "s": keys[-1]["s"]}
    return {"a": 1, "k": keys}


def layer(index, name, shapes, **transform):
    ks = {"a": still([0, 0, 0]), "o": still(100), "r": still(0), "s": still([100, 100, 100]), "p": still([0, 0, 0])}
    ks.update(transform)
    return {"ty": 4, "ind": index, "nm": name, "ip": 0, "op": FRAMES, "st": 0, "bm": 0, "ks": ks, "shapes": shapes}


def group(items, **transform):
    tr = {"ty": "tr", "p": still([0, 0]), "a": still([0, 0]), "s": still([100, 100]), "r": still(0), "o": still(100)}
    tr.update(transform)
    return {"ty": "gr", "it": items + [tr]}


def fill(color):
    return {"ty": "fl", "c": still(rgb(color)), "o": still(100), "r": 1}


def letter_shapes(letter, scale):
    shapes = []
    for contour in letter:
        v, i, o = [], [], []
        for op in contour:
            p = [op[-2] * scale, op[-1] * scale]
            if op[0] == "C":
                o[-1] = [op[1] * scale - v[-1][0], op[2] * scale - v[-1][1]]
                i.append([op[3] * scale - p[0], op[4] * scale - p[1]])
            else:
                i.append([0, 0])
            v.append(p)
            o.append([0, 0])
        rounded = [[[round(n, 2) for n in p] for p in points_] for points_ in (v, i, o)]
        shapes.append({"ty": "sh", "ks": still({"c": True, "v": rounded[0], "i": rounded[1], "o": rounded[2]})})
    return [group(shapes + [fill(WHITE)])]


FRAMES = 72
CANVAS = 1536
# LaunchAnimation.kt shows the still icon at 288 dp, then this animation starting at 220 dp. Both must match in size.
SPLASH_ICON = 770
SPLASH_MARK = 390
OPENING_MARK = SPLASH_MARK / SPLASH_ICON * 288 / 220 * CANVAS


def splash(colors):
    """The light is drawn back into the lens, fires out again bar by bar, and the name lights up behind it."""
    beam, lens = colors
    width = 1300
    left = (CANVAS - width) / 2
    mark, scale, text_x = lockup(width)
    centre = CANVAS / 2
    lens_x = LENS_X - MARK / 2

    shapes = [group([{"ty": "el", "p": still([0, 0]), "s": still([LENS_RADIUS * 2] * 2)}, fill(lens)],
                    p=still([lens_x, 0]),
                    s=moving((0, [100, 100]), (10, [122, 122]), (16, [88, 88]), (26, [100, 100])))]
    for n, (bar_x, height) in enumerate(BARS):
        bar_x -= MARK / 2
        fire = 13 + n * 4
        dot, full = [BAR_WIDTH, BAR_WIDTH], [BAR_WIDTH, height]
        size = moving((0, full), (7, dot), (fire + 5, dot), (fire + 13, [BAR_WIDTH, height * 1.14]), (fire + 20, full))
        shapes.append(group([{"ty": "rc", "p": still([0, 0]), "s": size, "r": still(BAR_WIDTH / 2)}, fill(beam)],
                            p=moving((0, [bar_x, 0]), (10, [lens_x, 0]), (fire, [lens_x, 0]), (fire + 9, [bar_x, 0]))))

    start, end = OPENING_MARK / MARK * 100, mark / MARK * 100
    layers = [layer(1, "Mark", shapes,
                    s=moving((0, [start, start, 100]), (18, [start, start, 100]), (42, [end, end, 100])),
                    p=moving((0, [centre, centre, 0]), (18, [centre, centre, 0]), (42, [left + mark / 2, centre, 0])))]
    baseline = centre + CAP_HEIGHT * scale / 2
    x = left + text_x
    for n, letter in enumerate(LETTERS):
        begin = 34 + n * 3
        layers.append(layer(n + 2, f"Letter {n + 1}", letter_shapes(letter, scale),
                            o=moving((begin, [0]), (begin + 12, [100])),
                            p=moving((begin, [x - 36, baseline, 0]), (begin + 20, [x, baseline, 0]))))
    return {"v": "5.12.2", "fr": 60, "ip": 0, "op": FRAMES, "w": CANVAS, "h": CANVAS, "nm": "Splash", "ddd": 0,
            "assets": [], "layers": layers}


def main():
    suffix = lambda name: f"_{name}" if name else ""
    for name in LAUNCHER:
        beam, lens, background = PALETTES[name]
        for density, size in (("m", 48), ("h", 72), ("xh", 96), ("xxh", 144), ("xxxh", 192)):
            save(RES / f"mipmap-{density}dpi/ic_launcher{suffix(name)}.png", size, size,
                 mark_svg(52, 24, 24, (beam, lens)), background, (100, 100))
        save(RES / f"mipmap-xhdpi/banner{suffix(name)}.png", 320, 180,
             lockup_svg(216, 52, 90, (beam, lens)), background)
        offset = (SPLASH_ICON - SPLASH_MARK) / 2
        save(RES / f"drawable-nodpi/ic_splash_logo{suffix(name)}.webp", SPLASH_ICON, SPLASH_ICON,
             mark_svg(SPLASH_MARK, offset, offset, (beam, lens)))
        (RES / f"raw/splash{suffix(name)}.json").write_text(
            json.dumps(splash((beam, lens)), separators=(",", ":")) + "\n")
    for name in WORDMARKS:
        save(RES / f"drawable-nodpi/app_logo_wordmark{suffix(name)}.png", 1085, 344,
             lockup_svg(1085, 0, 172, PALETTES[name][:2]))
    save(HERE / "app_logo_wordmark.png", 1085, 344, lockup_svg(1085, 0, 172, PALETTES[""][:2]),
         None)
    save(HERE / "app_logo_mark.png", 1080, 1080, mark_svg(52, 24, 24, PALETTES[""][:2]), PALETTES[""][2], (100, 100))


if __name__ == "__main__":
    main()
