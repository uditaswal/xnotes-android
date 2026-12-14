#!/usr/bin/env python3
"""Writes the small, license-clean test fixtures used by the on-device UI tests.
Run: python3 tools/make-fixtures.py   (no third-party packages needed)."""
import zipfile, zlib, pathlib, shutil, subprocess, sys
out = pathlib.Path(__file__).resolve().parent.parent / "app/src/androidTest/assets/fixtures"
out.mkdir(parents=True, exist_ok=True)

if sys.argv[1:] == ["--password-fixture"]:
    # Use legacy security here so the phone test also exercises rewriting an older PDF as AES-256.
    subprocess.run([
        "gs", "-q", "-dBATCH", "-dNOPAUSE", "-sDEVICE=pdfwrite",
        "-dEncryptionR=3", "-dKeyLength=128", "-dPermissions=-4",
        "-sUserPassword=1234", "-sOwnerPassword=fixture-owner",
        f"-sOutputFile={out / 'password-1234.pdf'}", str(out / "text3.pdf"),
    ], check=True)
    sys.exit()

def scan_pdf():
    """A one-page 300 ppi grey "scan", Flate-compressed, under an invisible OCR text layer."""
    import math
    w, h = 600, 800
    rows = bytearray()
    for y in range(h):
        for x in range(w):
            n = ((x * 374761393) ^ (y * 668265263)) & 0xffffffff
            n = ((n ^ (n >> 13)) * 1274126177) & 0xffffffff
            v = 150 + 60 * math.sin(x / 23) * math.cos(y / 37) + ((n >> 24) & 3)
            rows.append(max(0, min(255, int(v))))
    img = zlib.compress(bytes(rows), 9)
    content = b"q 144 0 0 192 0 0 cm /Im0 Do Q BT 3 Tr /F1 12 Tf 10 150 Td (Scanned agreement page one) Tj ET"
    objs = [b"<< /Type /Catalog /Pages 2 0 R >>",
            b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 144 192] /Contents 4 0 R /Resources << /XObject << /Im0 5 0 R >> /Font << /F1 6 0 R >> >> >>",
            b"<< /Length %d >>\nstream\n" % len(content) + content + b"\nendstream",
            b"<< /Type /XObject /Subtype /Image /Width %d /Height %d /ColorSpace /DeviceGray /BitsPerComponent 8 /Filter /FlateDecode /Length %d >>\nstream\n" % (w, h, len(img)) + img + b"\nendstream",
            b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>"]
    b = b"%PDF-1.4\n"; offs = []
    for i, body in enumerate(objs):
        offs.append(len(b)); b += b"%d 0 obj\n" % (i + 1) + body + b"\nendobj\n"
    x = len(b); b += b"xref\n0 %d\n0000000000 65535 f \n" % (len(objs) + 1)
    for o in offs: b += b"%010d 00000 n \n" % o
    b += b"trailer\n<< /Size %d /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF\n" % (len(objs) + 1, x)
    return b

if sys.argv[1:] == ["--scan-fixture"]:
    # Only this one, so the zipped fixtures (which carry the time they were written) stay as they are.
    (out / "scan-300.pdf").write_bytes(scan_pdf())
    sys.exit()

def text_pdf(pages):
    objs, kids = [], []
    # 1 catalog, 2 pages, 3 font, then (page, content) pairs
    n = 4
    for i, lines in enumerate(pages):
        body = "BT /F1 14 Tf 72 720 Td 18 TL\n" + "".join(f"({l}) Tj T*\n" for l in lines) + "ET"
        objs.append((n, f"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /Font << /F1 3 0 R >> >> /Contents {n+1} 0 R >>"))
        objs.append((n+1, f"<< /Length {len(body)} >>\nstream\n{body}\nendstream"))
        kids.append(f"{n} 0 R"); n += 2
    allobjs = [(1, "<< /Type /Catalog /Pages 2 0 R >>"),
               (2, f"<< /Type /Pages /Kids [{' '.join(kids)}] /Count {len(kids)} >>"),
               (3, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")] + objs
    b = b"%PDF-1.4\n"; offs = {}
    for num, body in allobjs:
        offs[num] = len(b); b += f"{num} 0 obj\n{body}\nendobj\n".encode()
    x = len(b); b += f"xref\n0 {len(allobjs)+1}\n0000000000 65535 f \n".encode()
    for num, _ in allobjs: b += f"{offs[num]:010d} 00000 n \n".encode()
    b += f"trailer\n<< /Size {len(allobjs)+1} /Root 1 0 R >>\nstartxref\n{x}\n%%EOF\n".encode()
    return b

(out / "text3.pdf").write_bytes(text_pdf([["Hello page one", "The quick brown fox"],
                                          ["Second page text", "Agreement between the parties"],
                                          ["Third page", "Signed and sealed"]]))

def zipw(path, files):
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as z:
        for k, v in files.items(): z.writestr(k, v)

W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
zipw(out / "sample.docx", {
 "[Content_Types].xml": '<?xml version="1.0"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>',
 "_rels/.rels": '<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>',
 "word/document.xml": f'<?xml version="1.0"?><w:document xmlns:w="{W}"><w:body><w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Engagement letter</w:t></w:r></w:p><w:p><w:r><w:rPr><w:b/></w:rPr><w:t>Bold</w:t></w:r><w:r><w:t xml:space="preserve"> and plain text.</w:t></w:r></w:p><w:tbl><w:tr><w:tc><w:p><w:r><w:t>Item</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Fee</w:t></w:r></w:p></w:tc></w:tr><w:tr><w:tc><w:p><w:r><w:t>Filing</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>500</w:t></w:r></w:p></w:tc></w:tr></w:tbl></w:body></w:document>'})

S = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
zipw(out / "sample.xlsx", {
 "[Content_Types].xml": '<?xml version="1.0"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>',
 "_rels/.rels": '<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>',
 "xl/workbook.xml": f'<?xml version="1.0"?><workbook xmlns="{S}" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Fees" sheetId="1" r:id="rId1"/></sheets></workbook>',
 "xl/_rels/workbook.xml.rels": '<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>',
 "xl/worksheets/sheet1.xml": f'<?xml version="1.0"?><worksheet xmlns="{S}"><sheetData><row r="1"><c r="A1"><v>6</v></c><c r="B1"><v>5</v></c><c r="C1"><f>A1*B1+1</f><v>31</v></c></row></sheetData></worksheet>'})

(out / "note.md").write_text("# Test note\n\n- [ ] Review draft 📅 2026-12-20\n\nSee [[Other note]] and #client-a.\n")
(out / "tags-a.md").write_text("# Tags A\n\nCall the witness for #client-a today. See https://example.com/#top and `#not-a-tag`.\n")
(out / "tags-b.md").write_text("---\ntags: [court/high]\n---\n\nFiling notes for #client-a, hearing in #court/low.\n")

# pdfcraft's own MIT-licensed form fixture, if the sample repo is at hand.
form = pathlib.Path.home() / "docker/projects/samples/pdfcraft/crates/ui-egui/tests/data/form.pdf"
if form.exists(): shutil.copy(form, out / "acroform.pdf")
(out / "scan-300.pdf").write_bytes(scan_pdf())
print("fixtures in", out)

# A tiny solid-colour picture, shared into xnotes by the share-in device test.
import struct, zlib
def _png(w, h, rgb):
    raw = b"".join(b"\x00" + bytes(rgb) * w for _ in range(h))
    def chunk(tag, data):
        body = struct.pack(">I", len(data)) + tag + data
        return body + struct.pack(">I", zlib.crc32(tag + data) & 0xffffffff)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))
(out / "shared.png").write_bytes(_png(8, 8, (30, 90, 160)))

# A note with a dated property and a task due on the same day; the calendar device test replaces {{tomorrow}}.
(out / "calendar-dates.md").write_text("---\nhearing: {{tomorrow}} 09:30\n---\n# Calendar fixture\n\n- [ ] File the reply 📅 {{tomorrow}}\n")
# A "photo" of a page for the scan device test: a white sheet with lines of text turned a little on a dark desk.
def _scan_photo(w=640, h=480):
    page = [(110, 60), (520, 90), (560, 400), (80, 420)]
    def inside(x, y):
        sign = 0
        for i in range(4):
            ax, ay = page[i]; bx, by = page[(i + 1) % 4]
            cross = (bx - ax) * (y - ay) - (by - ay) * (x - ax)
            s = 1 if cross > 0 else -1
            if sign == 0: sign = s
            elif s != sign: return False
        return True
    rows = []
    for y in range(h):
        row = bytearray(b"\x00")
        for x in range(w):
            if inside(x + 0.5, y + 0.5):
                ink = (y // 6) % 5 == 2 and (x // 9) % 7 != 0
                v = 70 if ink else 238
            else:
                v = 46
            row += bytes((v, v, v))
        rows.append(bytes(row))
    def chunk(tag, data):
        body = struct.pack(">I", len(data)) + tag + data
        return body + struct.pack(">I", zlib.crc32(tag + data) & 0xffffffff)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(b"".join(rows))) + chunk(b"IEND", b""))
(out / "scan-photo.png").write_bytes(_scan_photo())

# Two notes for the embed device test: B embeds the Plan section of A.
(out / "embed-source.md").write_text("# Source\n\nIntro line.\n\n## Plan\n\nFirst step of the plan.\n\n## Other\n\nNot embedded.\n")
(out / "embed-host.md").write_text("# Host\n\n![[embed-source#Plan]]\n")

# A typed note to read aloud: three plain sentences.
(out / "read-aloud.md").write_text("# Read me\n\nFirst sentence here. Second sentence follows. Third one ends it.\n")
