"""Makes the first-run Tour's four pictures (WelcomeTour) from the README's pictures in docs/img.

Run it by hand whenever one of those pictures changes, then commit what it writes:
    python tests/device/tourimg.py
It needs Pillow (pip install pillow). It writes app/res/drawable-nodpi/tour_*.webp: lossy WebP at quality 80 with the
transparency kept (Android 7 reads it), about 96 KB for the four, where the PNGs would add about 2.4 MB to the APK.
The build never runs this, so a build needs no Python.
"""
import os
import sys

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SRC = os.path.join(ROOT, "docs", "img")
OUT = os.path.join(ROOT, "app", "res", "drawable-nodpi")

# source picture -> (resource name, width); the height keeps the picture's own shape
PLAN = {
    "party.png": ("tour_party", 960),                        # 960x540
    "tv-game.png": ("tour_tv_game", 960),                    # 960x540
    "phone-controller.png": ("tour_phone_controller", 960),  # 960x489
    "phone-mode.png": ("tour_phone_mode", 540),              # 540x1059
}


def main():
    total = 0
    for name, (res, width) in PLAN.items():
        src = os.path.join(SRC, name)
        if not os.path.exists(src):
            sys.exit("missing " + src)
        im = Image.open(src)
        im = im.convert("RGBA") if im.mode in ("RGBA", "LA", "P") else im.convert("RGB")
        height = round(im.height * width / im.width)
        small = im.resize((width, height), Image.LANCZOS)
        out = os.path.join(OUT, res + ".webp")
        small.save(out, "WEBP", quality=80, method=6, alpha_quality=90)
        size = os.path.getsize(out)
        total += size
        print("%-22s %4dx%-4d %7d bytes" % (res + ".webp", width, height, size))
    print("total %d bytes" % total)


if __name__ == "__main__":
    main()
