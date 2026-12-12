"""Lay the pop-up pictures of popups.sh out for looking at: one folder alone, or two side by side (before / after).

    python tests/device/popups_sheet.py before                 one page of every picture in shots/popups/before
    python tests/device/popups_sheet.py before after           each sample's two pictures side by side
    python tests/device/popups_sheet.py before after --grid    also grid-N.jpg sheets (4 samples each), quick to flip through

Writes shots/popups/<a>[-vs-<b>].html, one file with the pictures inside it (half size), by family, each with the
sample's name from Popups.java and its key (the word popups.sh and the start hook take). Needs Pillow.
"""
import base64, html, io, os, re, sys
from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
SHOTS = os.path.join(os.environ.get("SHOT_DIR", os.path.join(HERE, "shots")), "popups")
JAVA = os.path.join(HERE, "..", "..", "app", "java", "com", "yosemite", "arcade", "Popups.java")


def samples():
    src = open(JAVA, encoding="utf-8").read()
    groups = dict(re.findall(r'(\w+) = "([^"]+)"', re.search(r"static final String ([^;]+);", src).group(1)))
    return [(k, groups.get(g, g), label) for k, g, label in re.findall(r'new Sample\("([^"]+)", (\w+), "([^"]+)"', src)]


def jpeg(path, w=960):
    im = Image.open(path).convert("RGB")
    im = im.resize((w, round(im.height * w / im.width)), Image.LANCZOS)
    b = io.BytesIO()
    im.save(b, "JPEG", quality=82)
    return im, "data:image/jpeg;base64," + base64.b64encode(b.getvalue()).decode()


def main():
    names = [a for a in sys.argv[1:] if not a.startswith("--")]
    if not names:
        print(__doc__)
        return
    grid = "--grid" in sys.argv
    out = os.path.join(SHOTS, "-vs-".join(names) + ".html")
    parts, group, sheet, sheets = [], None, [], 0
    for key, g, label in samples():
        pics = [os.path.join(SHOTS, n, key + ".png") for n in names]
        if not any(os.path.exists(p) for p in pics): continue
        if g != group:
            group = g
            parts.append(f"<h2>{html.escape(g)}</h2>")
        cells = []
        for n, p in zip(names, pics):
            if os.path.exists(p):
                im, uri = jpeg(p)
                cells.append(f'<figure><img src="{uri}" alt="{html.escape(label)}, {n}"><figcaption>{html.escape(n)}</figcaption></figure>')
                if grid: sheet.append((f"{key} / {n}", im))
            else:
                cells.append(f"<figure class=none><figcaption>{html.escape(n)}: no picture</figcaption></figure>")
        parts.append(f'<section><h3>{html.escape(label)} <code>{key}</code></h3><div class="pair n{len(names)}">{"".join(cells)}</div></section>')
        if grid and len(sheet) >= 4 * len(names):
            sheets += 1
            save_grid(sheet, len(names), os.path.join(SHOTS, f"grid-{sheets}.jpg"))
            sheet = []
    if grid and sheet:
        sheets += 1
        save_grid(sheet, len(names), os.path.join(SHOTS, f"grid-{sheets}.jpg"))
    page = f"""<!doctype html><meta charset="utf-8"><title>Pop-ups: {' / '.join(names)}</title>
<style>body{{background:#0c0a10;color:#f5f3f8;font:16px system-ui,sans-serif;margin:32px}}h2{{margin-top:48px;color:#c9a8ff}}
h3{{font-weight:600;margin:28px 0 8px}}code{{color:#ada5bb;font-size:13px;margin-left:8px}}.pair{{display:grid;gap:12px}}
.n2{{grid-template-columns:1fr 1fr}}figure{{margin:0}}img{{width:100%;border-radius:10px;display:block}}
figcaption{{color:#ada5bb;font-size:13px;margin-top:4px;text-transform:uppercase;letter-spacing:.08em}}</style>
<h1>Pop-ups: {' / '.join(html.escape(n) for n in names)}</h1>{''.join(parts)}"""
    open(out, "w", encoding="utf-8").write(page)
    print("->", out, f"({sheets} grid sheets)" if grid else "")


def save_grid(items, cols, path):
    w, h = 960, 540
    rows = (len(items) + cols - 1) // cols
    sheet = Image.new("RGB", (cols * w, rows * (h + 28)), (12, 10, 16))
    d = ImageDraw.Draw(sheet)
    for i, (label, im) in enumerate(items):
        x, y = (i % cols) * w, (i // cols) * (h + 28)
        sheet.paste(im.resize((w, h)), (x, y + 28))
        d.text((x + 8, y + 8), label, fill=(245, 243, 248))
    sheet.save(path, quality=80)


if __name__ == "__main__":
    main()
