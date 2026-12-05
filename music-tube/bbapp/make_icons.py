#!/usr/bin/env python3
"""Build BlackBerry launcher icons from a source logo.

Usage:
    python make_icons.py [source.png]

With a source: crops to the non-black glyph bounds, adds 12% padding, and
renders 80x80, 48x48 and 32x32. Without a source: draws the music-note +
waveform mark at 1024 and downsamples it.
"""

import os
import sys

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "assets")
SIZES = (80, 48, 32)


def vector_logo(size=1024):
    image = Image.new("RGB", (size, size), (0, 0, 0))
    draw = ImageDraw.Draw(image)
    white = (255, 255, 255)
    black = (0, 0, 0)

    # Stems and note heads.
    draw.rounded_rectangle((392, 300, 452, 790), radius=26, fill=white)
    draw.rounded_rectangle((792, 250, 852, 790), radius=26, fill=white)
    draw.ellipse((320, 700, 490, 860), fill=white)
    draw.ellipse((720, 700, 890, 860), fill=white)

    # Slanted beam, round caps.
    draw.line([(410, 300), (830, 230)], fill=white, width=168, joint="curve")
    draw.ellipse((326, 216, 494, 384), fill=white)
    draw.ellipse((746, 146, 914, 314), fill=white)

    # Waveform cut-outs through the beam.
    bars = [
        (470, 300, 18), (520, 340, 22), (565, 250, 24), (610, 210, 26),
        (655, 260, 24), (700, 320, 22), (745, 290, 18),
    ]
    for x, height, width in bars:
        top = 330 - height // 2
        draw.rounded_rectangle((x, top, x + width, top + height),
                               radius=width // 2, fill=black)
    return image


def from_source(path):
    image = Image.open(path).convert("RGBA")
    alpha = image.split()[-1]
    bbox = alpha.getbbox()
    if bbox is None:
        raise SystemExit("no visible glyph found")
    glyph = image.crop(bbox)
    side = max(glyph.size)
    pad = int(side * 0.06)
    canvas = Image.new("RGBA", (side + pad * 2, side + pad * 2),
                       (0, 0, 0, 0))
    canvas.paste(glyph, ((canvas.width - glyph.width) // 2,
                         (canvas.height - glyph.height) // 2), glyph)
    return canvas


def main():
    os.makedirs(ASSETS, exist_ok=True)
    if len(sys.argv) > 1:
        source = from_source(sys.argv[1])
    else:
        embedded = os.path.join(ASSETS, "logo-source.png")
        if os.path.exists(embedded):
            source = from_source(embedded)
        else:
            source = vector_logo()
            source.save(embedded)
    for size in SIZES:
        icon = source.resize((size, size), Image.LANCZOS)
        icon.save(os.path.join(ASSETS, "icon-%d.png" % size))
        print("icon-%d.png" % size)


if __name__ == "__main__":
    main()
