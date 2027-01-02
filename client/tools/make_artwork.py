"""Draw the Bastion icon and splash images: rings that watch over a light.

Original artwork for the computer and for Android. Needs Pillow.
Run from anywhere: python client/tools/make_artwork.py
"""

import math
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "client" / "assets"
ANDROID = ROOT / "android" / "app" / "src" / "main" / "res"

SIZE = 2048  # drawn large and scaled down, for smooth edges
UNIT = SIZE / 100  # positions below are in hundredths of the picture

# radius, start angle, end angle, width, opacity
RINGS = ((38, 150, 390, 6, 1.0), (27, -40, 200, 6, 0.85), (16.5, 110, 340, 5.5, 0.7))
CORE = 7
# Soft lights behind the rings: x, y, radius, colour, opacity
LIGHTS = (
    (20, 26, 24, "#7C3AED", 0.85),
    (84, 74, 27, "#06B6D4", 0.75),
    (82, 16, 13, "#DB2777", 0.65),
    (16, 88, 16, "#2563EB", 0.6),
)
# Android shows the middle of its layers: the art is smaller there.
ADAPTIVE = 0.73


def _rgb(colour):
    return tuple(int(colour[i : i + 2], 16) for i in (1, 3, 5))


def _gradient(first, second, angle):
    ramp = Image.linear_gradient("L").resize((SIZE * 2, SIZE * 2))
    ramp = ramp.rotate(angle, Image.Resampling.BICUBIC)
    ramp = ramp.crop((SIZE // 2, SIZE // 2, SIZE // 2 + SIZE, SIZE // 2 + SIZE))
    low, high = ramp.getextrema()
    ramp = ramp.point(lambda v: int((v - low) * 255 / max(high - low, 1)))
    return Image.composite(
        Image.new("RGBA", (SIZE, SIZE), (*_rgb(second), 255)),
        Image.new("RGBA", (SIZE, SIZE), (*_rgb(first), 255)),
        ramp,
    )


def _mask(draw):
    mask = Image.new("L", (SIZE, SIZE), 0)
    draw(ImageDraw.Draw(mask))
    return mask


def _paint(picture, mask, fill, opacity=1.0):
    """Lay a colour or a gradient over the picture, through the mask."""
    if isinstance(fill, str):
        fill = Image.new("RGBA", (SIZE, SIZE), (*_rgb(fill), 255))
    layer = fill.copy()
    layer.putalpha(mask.point(lambda v: int(v * opacity)))
    picture.alpha_composite(layer)


def _blurred(mask, radius):
    return mask.filter(ImageFilter.GaussianBlur(radius * UNIT))


def _disc(x, y, radius):
    box = [(x - radius) * UNIT, (y - radius) * UNIT, (x + radius) * UNIT, (y + radius) * UNIT]
    return _mask(lambda d: d.ellipse(box, fill=255))


def _ring(radius, start, end, width):
    def draw(d):
        outer = [(50 - radius) * UNIT, (50 - radius) * UNIT,
                 (50 + radius) * UNIT, (50 + radius) * UNIT]
        d.arc(outer, start, end, fill=255, width=int(width * UNIT))
        for angle in (start, end):  # round ends
            middle = radius - width / 2
            x = 50 + middle * math.cos(math.radians(angle))
            y = 50 + middle * math.sin(math.radians(angle))
            half = width / 2
            d.ellipse([(x - half) * UNIT, (y - half) * UNIT,
                       (x + half) * UNIT, (y + half) * UNIT], fill=255)

    return _mask(draw)


def background():
    picture = _gradient("#16133A", "#05060F", 20)
    for x, y, radius, colour, opacity in LIGHTS:
        _paint(picture, _blurred(_disc(x, y, radius), 8), colour, opacity)
    return picture


def rings():
    picture = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    ramp = _gradient("#22D3EE", "#A5B4FC", 45)
    for radius, start, end, width, opacity in RINGS:
        mask = _ring(radius, start, end, width)
        _paint(picture, _blurred(mask, 2.8), "#22D3EE", 0.8 * opacity)
        _paint(picture, mask, ramp, opacity)
    core = _disc(50, 50, CORE)
    _paint(picture, _blurred(core, 4.5), "#F59E0B")
    _paint(picture, core, _gradient("#FEF3C7", "#F59E0B", 45))
    return picture


def _scaled(picture, factor):
    side = round(SIZE * factor)
    small = picture.resize((side, side), Image.Resampling.LANCZOS)
    canvas = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    canvas.paste(small, ((SIZE - side) // 2, (SIZE - side) // 2))
    return canvas


def _save(picture, path, side):
    path.parent.mkdir(parents=True, exist_ok=True)
    picture.resize((side, side), Image.Resampling.LANCZOS).save(path, optimize=True)


def main():
    back, front = background(), rings()
    icon = back.copy()
    icon.alpha_composite(front)
    _save(icon, ASSETS / "icon.png", 1024)
    icon.resize((256, 256), Image.Resampling.LANCZOS).save(
        ASSETS / "bastion.ico", sizes=[(s, s) for s in (16, 24, 32, 48, 64, 128, 256)]
    )
    # The splash screen has no picture behind it, in either theme.
    for name, theme in (("splash.png", "#F8FAFC"), ("splash_dark.png", "#05060F")):
        disc = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
        if theme == "#F8FAFC":  # the light rings need something dark to be seen on
            _paint(disc, _disc(50, 50, 44), "#111333")
        disc.alpha_composite(front)
        _save(disc, ASSETS / name, 1024)
    _save(back, ANDROID / "drawable-nodpi" / "ic_launcher_background.png", 432)
    _save(_scaled(front, ADAPTIVE), ANDROID / "drawable-nodpi" / "ic_launcher_foreground.png", 432)


if __name__ == "__main__":
    main()
