"""Builds the launcher icon files the icon patch adds, from the wbydc brand's tgpatches mark.
Run from the repository root with Pillow, numpy and Inkscape installed:
    python3 -I scripts/gen-launcher-icon.py
assets/brand/ holds pinned copies of the brand repo's dist/logo/tgpatches-favicon.svg (the mark
with its sticker rim) and tgpatches-mark-light.svg (without it). For each screen density this
writes the rimmed mark on a round ground for launchers older than Android 8, the same mark as an
adaptive icon's foreground layer, and a one-color cut of the mark for themed icons on Android 13
and up, under patches/src/main/resources/hushtelegram/icon/. The patch copies them into the app
as mipmaps. The background layer is a color in the patch's adaptive icon XML (BACKGROUND below),
so there's no file for it.
"""
import subprocess
import tempfile
from pathlib import Path

import numpy
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
BRAND = ROOT / "assets" / "brand"
OUTPUT = ROOT / "patches" / "src" / "main" / "resources" / "hushtelegram" / "icon"
# The brand's dark ground; the rim keeps the hood's dark plum readable on it.
BACKGROUND = "#FF0E0912"
DENSITIES = {"mdpi": 1.0, "hdpi": 1.5, "xhdpi": 2.0, "xxhdpi": 3.0, "xxxhdpi": 4.0}
# A legacy icon is 48dp, and a round one is 44dp of that. An adaptive layer is 108dp, of which a
# launcher shows the middle 72dp and a circle mask keeps the middle 66dp; the mark's ears, tail and
# plaster reach its corners, so it stays small enough for them to clear that circle.
LEGACY_DP, LEGACY_GROUND_DP, LEGACY_MARK_DP = 48, 44, 36
LAYER_DP, MARK_DP, GLYPH_DP = 108, 58, 50
# Rendered this many times larger than xxxhdpi, then scaled down, so edges stay smooth.
OVERSAMPLE = 4
# The art's outline is pure black; the hood's darkest fill is #29152e, so a channel ceiling
# between the two picks out just the lines.
INK_CEILING = 20
# The send plane is the art's hair purple, #7d4287; the themed icon cuts it out like a line.
PLANE, PLANE_REACH = (0x7D, 0x42, 0x87), 48


def render(svg: Path, size: int) -> Image.Image:
    with tempfile.TemporaryDirectory() as folder:
        png = Path(folder) / "out.png"
        subprocess.run(["inkscape", str(svg), "-w", str(size), "-h", str(size), "-o", str(png)],
                       check=True, capture_output=True)
        return Image.open(png).convert("RGBA").copy()


def glyph(mark: Image.Image) -> Image.Image:
    """The mark as one white shape: everything it covers, with its black outlines and the plane cut out as gaps."""
    pixels = numpy.asarray(mark, dtype=numpy.int32)
    rgb, covered = pixels[..., :3], pixels[..., 3] >= 128
    lines = (rgb <= INK_CEILING).all(axis=-1)
    plane = ((rgb - PLANE) ** 2).sum(axis=-1) <= PLANE_REACH ** 2
    shape = numpy.where(covered & ~lines & ~plane, 255, 0).astype(numpy.uint8)
    white = Image.new("RGBA", mark.size, (255, 255, 255, 0))
    white.putalpha(Image.fromarray(shape, "L"))

    return white


def placed(picture: Image.Image, canvas: int, size: int) -> Image.Image:
    """The picture scaled to `size` pixels square and centered on a square canvas."""
    scaled = picture.resize((size, size), Image.LANCZOS)
    out = Image.new("RGBA", (canvas, canvas), (0, 0, 0, 0))
    out.alpha_composite(scaled, ((canvas - size) // 2, (canvas - size) // 2))
    return out


def round_ground(canvas: int, size: int) -> Image.Image:
    """A BACKGROUND circle `size` pixels wide on a clear square canvas, drawn large and scaled down."""
    big = Image.new("RGBA", (canvas * OVERSAMPLE, canvas * OVERSAMPLE), (0, 0, 0, 0))
    inset = (canvas - size) * OVERSAMPLE // 2
    color = "#" + BACKGROUND[3:]
    ImageDraw.Draw(big).ellipse((inset, inset, big.width - inset - 1, big.height - inset - 1), fill=color)
    return big.resize((canvas, canvas), Image.LANCZOS)


def main() -> None:
    full = round(LAYER_DP * DENSITIES["xxxhdpi"]) * OVERSAMPLE
    rimmed = render(BRAND / "tgpatches-favicon.svg", full)
    shape = glyph(render(BRAND / "tgpatches-mark-light.svg", full))
    for density, factor in DENSITIES.items():
        folder = OUTPUT / f"mipmap-{density}"
        folder.mkdir(parents=True, exist_ok=True)
        legacy = round_ground(round(LEGACY_DP * factor), round(LEGACY_GROUND_DP * factor))
        legacy.alpha_composite(placed(rimmed, legacy.width, round(LEGACY_MARK_DP * factor)))
        foreground = placed(rimmed, round(LAYER_DP * factor), round(MARK_DP * factor))
        monochrome = placed(shape, round(LAYER_DP * factor), round(GLYPH_DP * factor))
        legacy.save(folder / "hush_launcher.png", optimize=True)
        foreground.save(folder / "hush_launcher_foreground.png", optimize=True)
        monochrome.save(folder / "hush_launcher_monochrome.png", optimize=True)
    print(f"wrote {len(DENSITIES) * 3} files under {OUTPUT.relative_to(ROOT)}; background {BACKGROUND}")


if __name__ == "__main__":
    main()
