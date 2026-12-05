#!/usr/bin/env python3
"""Generate the player transport icons (white on transparent)."""

import os

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "assets")
SIZE = 48


def canvas():
    image = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    return image, ImageDraw.Draw(image)


def save(image, name):
    image.save(os.path.join(OUT, name))
    print(name)


def main():
    os.makedirs(OUT, exist_ok=True)

    image, draw = canvas()
    draw.rounded_rectangle((10, 12, 16, 36), radius=3, fill=(255, 255, 255, 255))
    draw.polygon([(40, 12), (40, 36), (18, 24)], fill=(255, 255, 255, 255))
    save(image, "prev.png")

    image, draw = canvas()
    draw.polygon([(14, 10), (14, 38), (38, 24)], fill=(255, 255, 255, 255))
    save(image, "play.png")

    image, draw = canvas()
    draw.rounded_rectangle((14, 10, 21, 38), radius=3, fill=(255, 255, 255, 255))
    draw.rounded_rectangle((27, 10, 34, 38), radius=3, fill=(255, 255, 255, 255))
    save(image, "pause.png")

    image, draw = canvas()
    draw.polygon([(8, 12), (8, 36), (30, 24)], fill=(255, 255, 255, 255))
    draw.rounded_rectangle((32, 12, 38, 36), radius=3, fill=(255, 255, 255, 255))
    save(image, "next.png")

    image, draw = canvas()
    draw.rounded_rectangle((13, 13, 35, 35), radius=4, fill=(255, 255, 255, 255))
    save(image, "stop.png")

    image, draw = canvas()
    draw.ellipse((8, 8, 30, 30), outline=(255, 255, 255, 255), width=4)
    draw.line((27, 27, 39, 39), fill=(255, 255, 255, 255), width=5)
    save(image, "search.png")


if __name__ == "__main__":
    main()
