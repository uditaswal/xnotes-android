#!/usr/bin/env python3
"""Generate the image-only OCR fixture with Pillow 11.3 and the bundled Lato font.

The PDF has no text layer. The raw grayscale image is also read by the Rust OCR test.
Run with Pillow installed: python3 tools/make-ocr-fixture.py
"""
from pathlib import Path
import zlib

from PIL import Image, ImageDraw, ImageFont

root = Path(__file__).resolve().parent.parent
font_path = root / "app/src/main/assets/fonts/lato/regular.ttf"
width, height = 1020, 1320
image = Image.new("L", (width, height), 255)
draw = ImageDraw.Draw(image)
title = ImageFont.truetype(str(font_path), 52, layout_engine=ImageFont.Layout.BASIC)
body = ImageFont.truetype(str(font_path), 34, layout_engine=ImageFont.Layout.BASIC)
draw.text((90, 100), "Hello world", font=title, fill=0)
for y, line in enumerate((
    "The quick brown fox jumps over the lazy dog.",
    "The meeting starts on Monday morning.",
    "Please review the agreement before signing.",
)):
    draw.text((90, 230 + 60 * y), line, font=body, fill=0)

pixels = image.tobytes()
raw = root / "rust/xnotes-pdfkit/tests/fixtures/ocr-page.gray"
raw.parent.mkdir(parents=True, exist_ok=True)
raw.write_bytes(pixels)

# Place the image on a letter-size page. Recognition must come from the pixels.
compressed = zlib.compress(pixels, 9)
content = b"q 612 0 0 792 0 0 cm /Im0 Do Q"
objects = [
    b"<< /Type /Catalog /Pages 2 0 R >>",
    b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
    b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /XObject << /Im0 5 0 R >> >> /Contents 4 0 R >>",
    b"<< /Length %d >>\nstream\n" % len(content) + content + b"\nendstream",
    (b"<< /Type /XObject /Subtype /Image /Width %d /Height %d /ColorSpace /DeviceGray "
     b"/BitsPerComponent 8 /Filter /FlateDecode /Length %d >>\nstream\n" % (width, height, len(compressed))
     + compressed + b"\nendstream"),
]
pdf = bytearray(b"%PDF-1.4\n")
offsets = []
for index, obj in enumerate(objects, 1):
    offsets.append(len(pdf))
    pdf.extend(b"%d 0 obj\n" % index + obj + b"\nendobj\n")
xref = len(pdf)
pdf.extend(b"xref\n0 %d\n0000000000 65535 f \n" % (len(objects) + 1))
for offset in offsets:
    pdf.extend(b"%010d 00000 n \n" % offset)
pdf.extend(b"trailer\n<< /Size %d /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF\n" % (len(objects) + 1, xref))
(root / "app/src/androidTest/assets/fixtures/scanned.pdf").write_bytes(pdf)
