"""Builds the Play listing graphics in store/ from the launcher icon and the screenshots that
StoreShotsTest saves in app/build/store-shots. Run from the repository root: python3 store/tools/make_assets.py"""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parents[2]
SHOTS = ROOT / "app/build/store-shots"
OUT = ROOT / "store"
FG = ROOT / "app/src/main/res/mipmap-xxxhdpi/ic_launcher_foreground.png"
TOP, BOTTOM = (0x33, 0x37, 0x41), (0x15, 0x18, 0x22)  # the icon's tile gradient
ORANGE = (0xF7, 0x8F, 0x1E)
BOLD = "/usr/share/fonts/opentype/inter/InterDisplay-Bold.otf"
MEDIUM = "/usr/share/fonts/opentype/inter/InterDisplay-Medium.otf"

CAPTIONS = [
    ("01-schedule", "Plan your day", "Time blocks for weekdays and weekends"),
    ("02-plans", "Break big aims into plans", "Plans under plans, with their tasks"),
    ("03-tasks", "Tasks that keep up with you", "Due dates, repeats, checklists, reminders"),
    ("04-habits", "Build habits that stick", "Streaks, a week at a glance, reminders"),
    ("05-ideas", "Think things through", "Visions, beliefs, principles and questions"),
    ("07-map", "See how it all connects", "Maps of your ideas, in six layouts"),
    ("06-revise", "Revise what matters", "Spaced repetition for your ideas and notes"),
    ("09-review", "Recall, then check", "Rate each one and it comes back when due"),
]


def gradient(w, h, top=TOP, bottom=BOTTOM):
    img = Image.new("RGB", (w, h))
    d = ImageDraw.Draw(img)
    for y in range(h):
        t = y / max(1, h - 1)
        d.line([(0, y), (w, y)], fill=tuple(round(a + (b - a) * t) for a, b in zip(top, bottom)))
    return img


def logo(size, crop=368):
    """The icon's artwork on its own gradient, the middle [crop] px of the 432 px canvas."""
    fg = Image.open(FG).convert("RGBA")
    m = (fg.width - crop) // 2
    tile = gradient(fg.width, fg.height).convert("RGBA")
    tile.alpha_composite(fg)
    return tile.crop((m, m, m + crop, m + crop)).resize((size, size), Image.LANCZOS)


def rounded(img, radius):
    mask = Image.new("L", img.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, img.width - 1, img.height - 1], radius, fill=255)
    out = img.convert("RGBA")
    out.putalpha(mask)
    return out


def phone(shot, width, radius):
    """[shot] scaled to [width] in a dark bezel with a soft shadow; returns (image, padding)."""
    s = shot.resize((width, round(shot.height * width / shot.width)), Image.LANCZOS)
    bez = round(width * 0.025)
    body = Image.new("RGBA", (s.width + 2 * bez, s.height + 2 * bez), (0, 0, 0, 0))
    ImageDraw.Draw(body).rounded_rectangle([0, 0, body.width - 1, body.height - 1], radius + bez, fill=(10, 11, 14, 255))
    body.alpha_composite(rounded(s, radius), (bez, bez))
    pad = round(width * 0.06)
    canvas = Image.new("RGBA", (body.width + 2 * pad, body.height + 2 * pad), (0, 0, 0, 0))
    shadow = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle([pad, pad + pad // 3, pad + body.width, pad + body.height + pad // 3], radius + bez, fill=(0, 0, 0, 150))
    canvas.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(pad / 2.5)))
    canvas.alpha_composite(body, (pad, pad))
    return canvas, pad


def centred(d, y, text, font, fill, w):
    tw = d.textlength(text, font=font)
    d.text(((w - tw) / 2, y), text, font=font, fill=fill)


def icon():
    logo(512).convert("RGB").save(OUT / "icon-512.png")


def screenshots():
    W, H = 1080, 1920
    (OUT / "screenshots").mkdir(exist_ok=True)
    title, sub = ImageFont.truetype(BOLD, 76), ImageFont.truetype(MEDIUM, 40)
    for n, (name, head, line) in enumerate(CAPTIONS, 1):
        img = gradient(W, H).convert("RGBA")
        d = ImageDraw.Draw(img)
        centred(d, 110, head, title, (255, 255, 255), W)
        centred(d, 210, line, sub, ORANGE, W)
        frame, pad = phone(Image.open(SHOTS / f"{name}.png").convert("RGB"), 820, 44)
        img.alpha_composite(frame, ((W - frame.width) // 2, 310 - pad))  # runs off the bottom
        img.convert("RGB").save(OUT / "screenshots" / f"{n:02d}-{name[3:]}.png")


def feature():
    W, H = 1024, 500
    img = Image.new("RGB", (W, H))
    d = ImageDraw.Draw(img)
    for x in range(W):  # left to right, like the tile turned on its side
        t = x / (W - 1)
        d.line([(x, 0), (x, H)], fill=tuple(round(a + (b - a) * t) for a, b in zip(TOP, BOTTOM)))
    img = img.convert("RGBA")
    mark = logo(190, crop=330)
    mark = rounded(mark, 40)
    img.alpha_composite(mark, (60, 70))
    d = ImageDraw.Draw(img)
    d.text((60, 290), "Manage Everything", font=ImageFont.truetype(BOLD, 52), fill=(255, 255, 255))
    d.text((62, 360), "Plan your days. Think your ideas through.", font=ImageFont.truetype(MEDIUM, 25), fill=ORANGE)
    d.text((62, 400), "All on your phone, no account needed.", font=ImageFont.truetype(MEDIUM, 22), fill=(190, 194, 204))
    for i, (name, x, y) in enumerate([("05-ideas", 600, 60), ("07-map", 790, 110)]):
        frame, pad = phone(Image.open(SHOTS / f"{name}.png").convert("RGB"), 190, 14)
        img.alpha_composite(frame, (x - pad, y - pad))
    img.convert("RGB").save(OUT / "feature-graphic-1024x500.png")


if __name__ == "__main__":
    icon()
    screenshots()
    feature()
