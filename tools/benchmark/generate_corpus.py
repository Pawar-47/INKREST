#!/usr/bin/env python3
"""Generate a deterministic INKREST benchmark corpus and reference transcripts.

Requires: pillow, numpy (see requirements.txt).
The generated files are intentionally synthetic and only provide a reproducible
regression corpus. They are not claimed to replace human-reviewed real documents.
"""
from __future__ import annotations

import json
import math
import random
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parent
OUT = ROOT / "corpus"
OUT.mkdir(exist_ok=True)
RNG = random.Random(4701)

LETTER = [
    "Dear Sir,",
    "I hope this letter finds you well. Please",
    "let me know if you can meet me tomorrow.",
    "The meeting is scheduled for next Monday",
    "at 10 AM. Best regards,",
    "John Smith",
]
NOTES = [
    "Lecture Notes - Week 4",
    "The project plan will be reviewed today.",
    "Please bring your questions regarding",
    "the schedule and budget to the meeting.",
    "Study chapter three before next class.",
]
PRINTED = [
    "PROJECT PLAN - SUMMARY",
    "The team will deliver the report on Friday.",
    "All questions regarding the schedule should",
    "be sent to the project office before noon.",
]


def load_font(size: int, italic: bool = False) -> ImageFont.FreeTypeFont | ImageFont.ImageFont:
    candidates = [
        "/usr/share/fonts/truetype/dejavu/DejaVuSans-Oblique.ttf" if italic else
        "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
        "/usr/share/fonts/truetype/liberation/LiberationSans-Italic.ttf" if italic else
        "/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf",
    ]
    for candidate in candidates:
        if Path(candidate).exists():
            return ImageFont.truetype(candidate, size)
    return ImageFont.load_default()


def base_page(width: int = 1240, height: int = 1754, paper=(244, 240, 228)) -> Image.Image:
    noise = np.random.default_rng(4701).normal(0, 2.2, (height, width, 1))
    arr = np.clip(np.array(paper, dtype=np.float32)[None, None, :] + noise, 0, 255).astype(np.uint8)
    return Image.fromarray(arr, "RGB")


def draw_text_page(lines: list[str], ink=(38, 48, 72), alpha=255, size=48, spacing=86, italic=True, start=(130, 180)) -> Image.Image:
    page = base_page()
    layer = Image.new("RGBA", page.size, (0, 0, 0, 0))
    draw = ImageDraw.Draw(layer)
    font = load_font(size, italic=italic)
    x, y = start
    for line in lines:
        draw.text((x, y), line, font=font, fill=(*ink, alpha))
        y += spacing
    out = Image.alpha_composite(page.convert("RGBA"), layer)
    return out.convert("RGB")


def add_shadow(image: Image.Image, strength: float) -> Image.Image:
    arr = np.asarray(image).astype(np.float32)
    h, w, _ = arr.shape
    yy, xx = np.mgrid[0:h, 0:w]
    field = 1.0 - strength * np.clip((xx / w) * 0.8 + (yy / h) * 0.35 - 0.25, 0, 0.8)
    arr *= field[..., None]
    return Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8), "RGB")


def add_uneven_light(image: Image.Image) -> Image.Image:
    arr = np.asarray(image).astype(np.float32)
    h, w, _ = arr.shape
    yy, xx = np.mgrid[0:h, 0:w]
    field = 0.72 + 0.28 * np.sin(math.pi * xx / w) * np.cos(math.pi * yy / (2.2 * h))
    arr *= field[..., None]
    return Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8), "RGB")


def add_bleed_through(image: Image.Image) -> Image.Image:
    back = draw_text_page(list(reversed(PRINTED)), ink=(130, 130, 150), alpha=70, size=40, italic=False)
    merged = Image.blend(image, back.transpose(Image.Transpose.FLIP_LEFT_RIGHT), 0.16)
    return merged


def draw_ruled_notebook_page(
    lines: list[str],
    ink=(58, 92, 162),
    alpha=128,
    size=44,
    spacing=82,
    start=(140, 170),
) -> Image.Image:
    """Synthetic ruled notebook proxy with faint writing, ruling lines, shadow and grain."""
    page = base_page(paper=(238, 238, 232))
    draw = ImageDraw.Draw(page)
    width, height = page.size
    for y in range(start[1] + spacing - 18, height - 70, spacing):
        draw.line([(64, y), (width - 64, y)], fill=(148, 164, 198), width=2)
    draw.line([(96, 96), (96, height - 70)], fill=(186, 124, 136), width=2)
    layer = Image.new("RGBA", page.size, (0, 0, 0, 0))
    text_draw = ImageDraw.Draw(layer)
    font = load_font(size, italic=True)
    x, y = start
    for line in lines:
        text_draw.text((x, y), line, font=font, fill=(*ink, alpha))
        y += spacing
    out = Image.alpha_composite(page.convert("RGBA"), layer).convert("RGB")
    out = add_shadow(add_uneven_light(out), 0.36)
    return out


def save(image: Image.Image, name: str) -> None:
    image.save(OUT / name, "PNG", optimize=False)


def main() -> None:
    pages = {}
    pages["01_faded_blue_letter.png"] = ("faded_blue", add_uneven_light(
        draw_text_page(LETTER, ink=(58, 98, 170), alpha=125, size=50)))
    pages["02_faded_black_ink.png"] = ("faded_black", draw_text_page(
        LETTER, ink=(55, 55, 58), alpha=105, size=48))
    pages["03_light_pencil.png"] = ("light_pencil", draw_text_page(
        NOTES, ink=(116, 116, 120), alpha=120, size=46))
    pages["04_cursive_notes.png"] = ("cursive_notes", draw_text_page(
        NOTES, ink=(48, 62, 92), alpha=170, size=52))
    pages["05_strong_shadow.png"] = ("strong_shadow", add_shadow(
        draw_text_page(LETTER, ink=(45, 70, 130), alpha=150, size=50), 0.55))
    pages["06_shadow_and_noise.png"] = ("shadow_noise", add_shadow(
        add_uneven_light(draw_text_page(NOTES, ink=(60, 60, 66), alpha=130, size=46)), 0.42))
    pages["07_bleed_through.png"] = ("bleed_through", add_bleed_through(
        draw_text_page(LETTER, ink=(52, 70, 120), alpha=145, size=48)))
    pages["08_blurred_lowres.png"] = ("blur_lowres", draw_text_page(
        PRINTED, ink=(70, 70, 78), alpha=150, size=52, italic=False).resize(
        (620, 877), Image.Resampling.BILINEAR).filter(ImageFilter.GaussianBlur(1.6)))
    pages["09_yellowed_printed.png"] = ("yellowed_printed", add_uneven_light(
        draw_text_page(PRINTED, ink=(42, 42, 46), alpha=165, size=50, italic=False)))
    pages["10_perspective_photo.png"] = ("perspective_photo", None)

    # Perspective photo: composite the page onto a desk-like background.
    page = draw_text_page(LETTER, ink=(58, 80, 140), alpha=160, size=48)
    page = add_shadow(page, 0.28)
    desk = Image.new("RGB", (1400, 1900), (110, 102, 92))
    w, h = page.size
    coeffs = []
    src = [(0, 0), (w, 0), (w, h), (0, h)]
    dst = [(310, 150), (1210, 230), (1130, 1700), (170, 1620)]
    for (x, y), (u, v) in zip(dst, src):
        pass
    # PIL PERSPECTIVE maps destination to source; solve with numpy.
    matrix = []
    rhs = []
    for (x, y), (u, v) in zip(dst, src):
        matrix.append([x, y, 1, 0, 0, 0, -u * x, -u * y])
        matrix.append([0, 0, 0, x, y, 1, -v * x, -v * y])
        rhs.extend([u, v])
    coeffs = np.linalg.solve(np.array(matrix, dtype=np.float64), np.array(rhs, dtype=np.float64))
    warped = page.transform((1400, 1900), Image.Transform.PERSPECTIVE, tuple(coeffs), Image.Resampling.BICUBIC)
    mask = Image.new("L", (1400, 1900), 0)
    ImageDraw.Draw(mask).polygon(dst, fill=255)
    desk.paste(warped, (0, 0), mask)
    pages["10_perspective_photo.png"] = ("perspective_photo", desk)
    pages["11_ruled_notebook_shadow.png"] = (
        "ruled_notebook_shadow",
        draw_ruled_notebook_page(NOTES),
    )

    for name, (category, image) in pages.items():
        save(image, name)

    references = {
        "schema": 1,
        "description": "Synthetic deterministic INKREST regression corpus. Verify transcripts manually before treating them as ground truth.",
        "documents": [
            {"file": "01_faded_blue_letter.png", "category": "faded_blue", "transcript": "\n".join(LETTER)},
            {"file": "02_faded_black_ink.png", "category": "faded_black", "transcript": "\n".join(LETTER)},
            {"file": "03_light_pencil.png", "category": "light_pencil", "transcript": "\n".join(NOTES)},
            {"file": "04_cursive_notes.png", "category": "cursive_notes", "transcript": "\n".join(NOTES)},
            {"file": "05_strong_shadow.png", "category": "strong_shadow", "transcript": "\n".join(LETTER)},
            {"file": "06_shadow_and_noise.png", "category": "shadow_noise", "transcript": "\n".join(NOTES)},
            {"file": "07_bleed_through.png", "category": "bleed_through", "transcript": "\n".join(LETTER)},
            {"file": "08_blurred_lowres.png", "category": "blur_lowres", "transcript": "\n".join(PRINTED)},
            {"file": "09_yellowed_printed.png", "category": "yellowed_printed", "transcript": "\n".join(PRINTED)},
            {"file": "10_perspective_photo.png", "category": "perspective_photo", "transcript": "\n".join(LETTER)},
            {"file": "11_ruled_notebook_shadow.png", "category": "ruled_notebook_shadow", "transcript": "\n".join(NOTES)},
        ],
    }
    (ROOT / "reference_transcripts.json").write_text(json.dumps(references, indent=2) + "\n", encoding="utf-8")
    print(f"Generated {len(pages)} pages in {OUT}")


if __name__ == "__main__":
    main()
