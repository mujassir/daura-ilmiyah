"""Cuts the photos of the share cards (docs/share-preview.md): a vertical and a horizontal one of each.

    python3 tools/share_photos.py <folder with sunrise.jpg, sunset.jpg, ...>

The originals are not kept here; Daura/Resources/share-photos/photos.json says where each comes from.
Needs Pillow, and sips of macOS for HEIC. It also writes `focus` to photos.json: how far down each cut its subject is.
"""
import json
import subprocess
import sys
import tempfile
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

OUT = Path(__file__).parent.parent / "Daura/Resources/share-photos"
LONG = 2160
# In the original: how far across and how far down its subject is.
SUBJECT = {
    "sunrise": (0.50, 0.66), "sunset": (0.50, 0.50), "night": (0.53, 0.54), "clouds": (0.42, 0.80), "waterfall": (0.62, 0.50),
    "mountains": (0.50, 0.60), "sea": (0.50, 0.385), "desert": (0.50, 0.52), "forest": (0.45, 0.55),
}
# Specks that could be read as a mark on the Arabic over them: where, and a half of how large, as parts of the original's width and height.
SPECKS = {"clouds": [(0.698, 0.186, 0.022)]}


def clean(image, x, y, half):
    """Lays the even sky from beside a speck over it, with a soft edge."""
    w, h = image.size
    r = round(half * w)
    box = (round(x * w) - r, round(y * h) - r, round(x * w) + r, round(y * h) + r)
    sky = image.crop((box[0] - 3 * r, box[1], box[2] - 3 * r, box[3]))
    mask = Image.new("L", sky.size)
    ImageDraw.Draw(mask).ellipse((r * 0.3, r * 0.3, r * 1.7, r * 1.7), fill=255)
    image.paste(sky, box[:2], mask.filter(ImageFilter.GaussianBlur(r * 0.12)))


def cut(image, ratio, x, y):
    """The largest cut of this ratio with its subject in the middle across and at three quarters of its height, below the text."""
    w, h = image.size
    if ratio < 1:  # without what is under it, where the subject is too high
        full, h = h, min(h, y * h / 0.75)
        y = y * full / h
    cw, ch = (w, w / ratio) if w / h < ratio else (h * ratio, h)
    left = min(max(x * w - cw / 2, 0), w - cw)
    top = min(max(y * h - ch * 0.75, 0), h - ch)
    part = image.crop((round(left), round(top), round(left + cw), round(top + ch)))
    part.thumbnail((LONG, LONG), Image.LANCZOS)
    return part, round((y * h - top) / ch, 3)


record = json.loads((OUT / "photos.json").read_text())
with tempfile.TemporaryDirectory() as scratch:
    for photo in record["photos"]:
        name = photo["id"]
        image = Image.open(Path(sys.argv[1]) / f"{name}.jpg").convert("RGB")
        for speck in SPECKS.get(name, []):
            clean(image, *speck)
        photo["focus"] = {}
        for kind, ratio in (("vertical", 9 / 16), ("horizontal", 16 / 9)):
            part, photo["focus"][kind] = cut(image, ratio, *SUBJECT[name])
            png = Path(scratch) / f"{name}.png"
            part.save(png)  # without the original's EXIF, which may say where it was taken
            heic = OUT / f"{name}-{kind}.heic"
            subprocess.run(["sips", "-s", "format", "heic", "-s", "formatOptions", "65", png, "--out", heic], check=True, capture_output=True)
            print(f"{heic.name}: {part.size[0]} x {part.size[1]}, {heic.stat().st_size // 1000} KB")
(OUT / "photos.json").write_text(json.dumps(record, ensure_ascii=False, indent=1) + "\n")
