#!/usr/bin/env python3
"""Derive Downwind's launcher and in-app logo resources from the untouched originals.

Run from the repository root with the pinned branding environment (see README.md):

    .native-work\\branding-venv\\Scripts\\python.exe -I tools\\branding\\prepare_branding.py

Inputs:   branding/source/Downwind.png  (2048 x 2048 RGBA, transparent background; never modified)
Outputs:  app/src/main/res/mipmap-*dpi/ic_launcher_foreground.webp  (adaptive icon foreground, 5 densities)
          app/src/main/res/mipmap-*dpi/ic_launcher_monochrome.webp  (themed icon layer, same placement)
          app/src/release/res/drawable-nodpi/brand_logo.webp        (Extras panel logo, original colours)
          tools/branding/outputs.sha256                             (digests of source and outputs)

The logo is placed so that its smallest enclosing circle fits the adaptive icon safe zone (a circle of
66 dp on the 108 dp canvas, with a 2 % margin), so every launcher mask shows all of it. The artwork is
never redrawn, recoloured or re-rendered: it is only scaled with Lanczos resampling on premultiplied alpha.
All WebP files are lossless: lossy encoding visibly shifts the soft edges on light backgrounds.
"""
import hashlib
import io
import math
import sys
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "branding" / "source" / "Downwind.png"
MAIN_RES = ROOT / "app" / "src" / "main" / "res"
UI_RES = ROOT / "app" / "src" / "release" / "res"
MANIFEST = ROOT / "tools" / "branding" / "outputs.sha256"

DENSITIES = {"mdpi": 160, "hdpi": 240, "xhdpi": 320, "xxhdpi": 480, "xxxhdpi": 640}
CANVAS_DP = 108
SAFE_DIAMETER_DP = 66
SAFE_MARGIN = 0.98
VISIBLE_ALPHA = 16           # alpha above this counts as artwork when measuring
BRAND_LOGO_PX = 288          # long side; 72 dp at xxxhdpi
BRAND_LOGO_PAD = 24          # source pixels kept around the artwork

WEBP = dict(lossless=True, quality=100, method=6)


def load_source() -> Image.Image:
    image = Image.open(SOURCE)
    if image.size != (2048, 2048) or image.mode != "RGBA":
        sys.exit(f"Unexpected source: {image.size} {image.mode}; expected 2048x2048 RGBA")
    return image


def enclosing_circle(alpha: Image.Image):
    """Smallest enclosing circle of the artwork (Badoiu-Clarkson iteration) and its bounding box."""
    px = alpha.load()
    width, height = alpha.size
    points = [(x, y) for y in range(0, height, 8) for x in range(0, width, 8) if px[x, y] > VISIBLE_ALPHA]
    box = alpha.point(lambda v: 255 if v > VISIBLE_ALPHA else 0).getbbox()
    cx, cy = (box[0] + box[2]) / 2, (box[1] + box[3]) / 2
    for i in range(1, 4001):
        fx, fy = max(points, key=lambda p: (p[0] - cx) ** 2 + (p[1] - cy) ** 2)
        cx += (fx - cx) / (i + 1)
        cy += (fy - cy) / (i + 1)
    radius = max(math.hypot(x - cx, y - cy) for x, y in points)
    return cx, cy, radius, box


def place(image: Image.Image, cx: float, cy: float, scale: float, canvas: int) -> Image.Image:
    side = round(image.width * scale)
    scaled = image.resize((side, side), Image.LANCZOS)
    layer = Image.new("RGBA", (canvas, canvas), (0, 0, 0, 0))
    layer.alpha_composite(scaled, (round(canvas / 2 - cx * scale), round(canvas / 2 - cy * scale)))
    return layer


def silhouette(layer: Image.Image) -> Image.Image:
    """Single-colour copy for the themed icon: the launcher only reads the alpha channel."""
    white = Image.new("RGBA", layer.size, (255, 255, 255, 0))
    white.putalpha(layer.getchannel("A"))
    return white


def write(path: Path, image: Image.Image, written: list) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    buffer = io.BytesIO()
    image.save(buffer, "WEBP", **WEBP)
    path.write_bytes(buffer.getvalue())
    written.append(path)


def digest(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def main() -> None:
    source = load_source()
    cx, cy, radius, box = enclosing_circle(source.getchannel("A"))
    print(f"source bbox {box}, enclosing circle centre ({cx:.0f}, {cy:.0f}) radius {radius:.0f}")
    written: list[Path] = []
    for name, dpi in DENSITIES.items():
        canvas = round(CANVAS_DP * dpi / 160)
        scale = SAFE_DIAMETER_DP / CANVAS_DP * canvas * SAFE_MARGIN / (2 * radius)
        layer = place(source, cx, cy, scale, canvas)
        write(MAIN_RES / f"mipmap-{name}" / "ic_launcher_foreground.webp", layer, written)
        write(MAIN_RES / f"mipmap-{name}" / "ic_launcher_monochrome.webp", silhouette(layer), written)
        print(f"{name}: canvas {canvas} px, logo diameter {2 * radius * scale / canvas:.1%} of canvas")

    crop = source.crop((box[0] - BRAND_LOGO_PAD, box[1] - BRAND_LOGO_PAD,
                        box[2] + BRAND_LOGO_PAD, box[3] + BRAND_LOGO_PAD))
    ratio = BRAND_LOGO_PX / max(crop.size)
    logo = crop.resize((round(crop.width * ratio), round(crop.height * ratio)), Image.LANCZOS)
    write(UI_RES / "drawable-nodpi" / "brand_logo.webp", logo, written)
    print(f"brand_logo: {logo.size}")

    lines = [f"{digest(SOURCE)}  branding/source/Downwind.png (source, untouched)"]
    for path in sorted(written):
        lines.append(f"{digest(path)}  {path.relative_to(ROOT).as_posix()} ({path.stat().st_size} bytes)")
    MANIFEST.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
    total = sum(p.stat().st_size for p in written)
    print(f"{len(written)} files, {total} bytes. Digests in {MANIFEST.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
