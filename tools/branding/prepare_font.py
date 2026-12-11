"""Subsets the Manrope variable font to the Latin characters the app shows.

Input: the upstream Manrope[wght].ttf, whose SHA-256 is verified first (see README). Output:
app/src/main/res/font/manrope.ttf, plus the licence text under app/src/main/assets/licenses/. The weight axis is kept. Manrope's licence
(SIL OFL 1.1) declares no Reserved Font Name, so the subset keeps its name; the copyright and licence name records are
preserved in the font's name table.

Usage: python -I tools/branding/prepare_font.py <path to Manrope[wght].ttf> <path to OFL.txt>
"""
import hashlib
import shutil
import sys
from pathlib import Path

from fontTools import subset
from fontTools.ttLib import TTFont

ROOT = Path(__file__).resolve().parents[2]
SOURCE_SHA256 = "3ae11c49db0455a3cc33e37d380f20fdb8c7f8b41dc07625c177e3d87a9d6ae6"
LICENSE_SHA256 = "58172e0c0fac2cda8a37b348164bb55e44b0e69051e557e92b1d3f6910141f7b"
OUT_FONT = ROOT / "app/src/main/res/font/manrope.ttf"
OUT_LICENSE = ROOT / "app/src/main/assets/licenses/Manrope-OFL.txt"

# Basic Latin, Latin-1 Supplement, and the punctuation and symbols the interface uses.
UNICODES = list(range(0x20, 0x7F)) + list(range(0xA0, 0x100)) + [
    0x2013, 0x2014, 0x2018, 0x2019, 0x201C, 0x201D, 0x2022, 0x2026, 0x20AC, 0x2212, 0x00D7,
]


def sha256(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def main(font: Path, licence: Path) -> None:
    if sha256(font) != SOURCE_SHA256:
        sys.exit("The font is not the pinned upstream file.")
    if sha256(licence) != LICENSE_SHA256:
        sys.exit("The licence is not the pinned upstream file.")
    options = subset.Options()
    options.layout_features = ["kern", "liga", "calt", "ccmp", "locl", "mark", "mkmk", "tnum", "case"]
    options.name_IDs = ["*"]
    options.notdef_outline = True
    options.glyph_names = False
    options.hinting = False
    subsetter = subset.Subsetter(options)
    ttfont = TTFont(str(font), recalcTimestamp=False)
    subsetter.populate(unicodes=UNICODES)
    subsetter.subset(ttfont)
    OUT_FONT.parent.mkdir(parents=True, exist_ok=True)
    ttfont.save(str(OUT_FONT))
    OUT_LICENSE.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(licence, OUT_LICENSE)
    print(f"{OUT_FONT.relative_to(ROOT)} {OUT_FONT.stat().st_size} bytes sha256 {sha256(OUT_FONT)}")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(Path(sys.argv[1]), Path(sys.argv[2]))
