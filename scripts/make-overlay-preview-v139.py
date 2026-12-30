#!/usr/bin/env python3
"""Visual proof for v1.3.9: pill + rainbow border + subtitle +
sticker cursor over a fake YouTube search screen. Labelled MOCKUP —
not a device screenshot. Shows the fixed state: the border centre
is transparent (YouTube visible through it), nothing renders black.
Border colours match RainbowBorderLogic.COLORS; cursor uses the
exact sticker asset shipped in the APK (assets/cursors/robot)."""
import math
from PIL import Image, ImageDraw, ImageFilter, ImageFont

COLORS = [
    (0x00, 0xE5, 0xFF), (0x29, 0x79, 0xFF), (0x7C, 0x4D, 0xFF),
    (0xD5, 0x00, 0xF9), (0xFF, 0x2E, 0x88), (0xFF, 0x8A, 0x3D),
    (0xFF, 0xD6, 0x00), (0x00, 0xE6, 0x76), (0x00, 0xE5, 0xFF),
]
W, H = 920, 1780
PHONE = (100, 70, 820, 1650)
RADIUS = 92


def font(size, bold=False):
    name = "DejaVuSans-Bold.ttf" if bold else "DejaVuSans.ttf"
    return ImageFont.truetype(f"/usr/share/fonts/truetype/dejavu/{name}", size)


def sweep_color(frac):
    pos = (frac % 1.0) * (len(COLORS) - 1)
    i = int(pos)
    t = pos - i
    a, b = COLORS[i], COLORS[min(i + 1, len(COLORS) - 1)]
    return tuple(round(a[c] + (b[c] - a[c]) * t) for c in range(3))


def perimeter_points(box, radius, step=3):
    x0, y0, x1, y1 = box
    pts = []

    def line(ax, ay, bx, by):
        n = max(2, int(math.hypot(bx - ax, by - ay) / step))
        for i in range(n):
            pts.append((ax + (bx - ax) * i / n, ay + (by - ay) * i / n))

    def arc(cx, cy, start_deg, end_deg):
        n = max(4, int(abs(end_deg - start_deg) / 3))
        for i in range(n):
            a = math.radians(start_deg + (end_deg - start_deg) * i / n)
            pts.append((cx + radius * math.cos(a), cy + radius * math.sin(a)))

    line(x0 + radius, y0, x1 - radius, y0)
    arc(x1 - radius, y0 + radius, -90, 0)
    line(x1, y0 + radius, x1, y1 - radius)
    arc(x1 - radius, y1 - radius, 0, 90)
    line(x1 - radius, y1, x0 + radius, y1)
    arc(x0 + radius, y1 - radius, 90, 180)
    line(x0, y1 - radius, x0, y0 + radius)
    arc(x0 + radius, y0 + radius, 180, 270)
    return pts


img = Image.new("RGB", (W, H), (24, 24, 30))
d = ImageDraw.Draw(img)
d.rounded_rectangle((PHONE[0] - 14, PHONE[1] - 14, PHONE[2] + 14, PHONE[3] + 14),
                    RADIUS + 14, fill=(8, 8, 10), outline=(70, 70, 80), width=2)

# --- fake YouTube search-results screen behind the overlay ---
screen = Image.new("RGB", (W, H), (15, 15, 15))
sd = ImageDraw.Draw(screen)
x0, y0, x1, y1 = PHONE
sd.text((x0 + 44, y0 + 34), "9:41", font=font(30, True), fill=(255, 255, 255))
# YouTube header: red play badge + wordmark + search bar with query
sd.rounded_rectangle((x0 + 44, y0 + 104, x0 + 118, y0 + 158), 14,
                     fill=(255, 0, 51))
sd.polygon([(x0 + 72, y0 + 118), (x0 + 72, y0 + 144), (x0 + 96, y0 + 131)],
           fill=(255, 255, 255))
sd.text((x0 + 132, y0 + 108), "YouTube", font=font(40, True),
        fill=(255, 255, 255))
sd.rounded_rectangle((x0 + 44, y0 + 188, x1 - 44, y0 + 262), 37,
                     fill=(39, 39, 39))
sd.text((x0 + 76, y0 + 206), "free fire", font=font(34),
        fill=(255, 255, 255))
sd.text((x1 - 120, y0 + 206), "Q", font=font(34, True), fill=(200, 200, 200))
# result rows: thumbnail + title/channel/views
results = [
    ("FREE FIRE LIVE — Grandmaster Push", "ProGamer Live • 128K watching",
     (180, 40, 30)),
    ("Free Fire MAX — New Update Gameplay", "FF Official • 2.1M views",
     (30, 90, 160)),
    ("Booyah! Best Headshot Moments", "Headshot King • 856K views",
     (40, 140, 80)),
    ("Free Fire Tips for Beginners 2026", "Game School • 412K views",
     (140, 90, 20)),
]
for i, (title, meta, colour) in enumerate(results):
    y = y0 + 310 + i * 250
    sd.rounded_rectangle((x0 + 44, y, x1 - 44, y + 150), 18, fill=colour)
    sd.polygon([(x0 + 330, y + 52), (x0 + 330, y + 98), (x0 + 372, y + 75)],
               fill=(255, 255, 255))
    sd.rounded_rectangle((x1 - 150, y + 108, x1 - 64, y + 138), 8,
                         fill=(0, 0, 0))
    sd.text((x1 - 138, y + 112), "12:47", font=font(24), fill=(255, 255, 255))
    sd.text((x0 + 44, y + 166), title, font=font(31, True),
            fill=(241, 241, 241))
    sd.text((x0 + 44, y + 208), meta, font=font(27), fill=(170, 170, 170))
mask = Image.new("L", (W, H), 0)
ImageDraw.Draw(mask).rounded_rectangle(PHONE, RADIUS, fill=255)
img.paste(screen, (0, 0), mask)
d = ImageDraw.Draw(img, "RGBA")
cx = (x0 + x1) // 2
d.ellipse((cx - 13, y0 + 26, cx + 13, y0 + 52), fill=(0, 0, 0))

# --- rainbow border: glow layers + bright core, transparent centre ---
pts = perimeter_points((x0 + 6, y0 + 6, x1 - 6, y1 - 6), RADIUS - 6)
for width, alpha in [(36, 26), (24, 44), (14, 72), (7, 255)]:
    layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    ld = ImageDraw.Draw(layer)
    for i, (px, py) in enumerate(pts):
        angle = math.atan2(py - (y0 + y1) / 2, px - cx)
        frac = (angle / (2 * math.pi) + 0.11) % 1.0
        r, g, b = sweep_color(frac)
        ld.ellipse((px - width / 2, py - width / 2,
                    px + width / 2, py + width / 2), fill=(r, g, b, alpha))
    if width > 7:
        layer = layer.filter(ImageFilter.GaussianBlur(6))
    img.paste(Image.alpha_composite(img.convert("RGBA"), layer).convert("RGB"),
              (0, 0))
d = ImageDraw.Draw(img, "RGBA")

# --- floating pill (near-black capsule, state + command + Stop) ---
pill = (x0 + 30, y0 + 300, x1 - 30, y0 + 408)
d.rounded_rectangle(pill, 54, fill=(23, 23, 28, 242),
                    outline=(255, 255, 255, 70), width=2)
d.text((pill[0] + 36, pill[1] + 18), "● Working", font=font(32, True),
       fill=(255, 255, 255))
d.text((pill[0] + 36, pill[1] + 60),
       "“open YouTube and search for free fire”",
       font=font(27), fill=(230, 230, 230))
d.rounded_rectangle((pill[2] - 96, pill[1] + 26, pill[2] - 28, pill[3] - 26),
                    28, fill=(44, 44, 52, 255))
d.rectangle((pill[2] - 74, pill[1] + 48, pill[2] - 50, pill[3] - 48),
            fill=(255, 255, 255))

# --- subtitle bubble above the character ---
bubble = (cx - 310, y0 + 880, cx + 310, y0 + 992)
d.rounded_rectangle(bubble, 36, fill=(255, 255, 255, 248))
d.polygon([(cx + 120, bubble[3] - 2), (cx + 156, bubble[3] - 2),
           (cx + 138, bubble[3] + 22)], fill=(255, 255, 255, 248))
d.text((cx, bubble[1] + 26), "Searched YouTube for “free fire”",
       font=font(32), fill=(17, 24, 39), anchor="ma")

# --- cursor: exact sticker asset from the APK ---
sticker = Image.open(
    "app/src/main/assets/cursors/robot/pose0.png").convert("RGBA")
target_h = 150
target_w = round(target_h * sticker.width / sticker.height)
sticker = sticker.resize((target_w, target_h), Image.LANCZOS)
sx, sy = cx + 60, y0 + 1030
img.paste(sticker, (sx, sy), sticker)
d = ImageDraw.Draw(img, "RGBA")
# click ripple at the fingertip anchor
fx, fy = sx + round(0.16 * target_w), sy + round(0.40 * target_h)
d.ellipse((fx - 30, fy - 30, fx + 30, fy + 30), outline=(242, 101, 52, 255),
          width=6)
d.ellipse((fx - 46, fy - 46, fx + 46, fy + 46), outline=(242, 101, 52, 110),
          width=5)

# --- caption ---
d.text((W // 2, PHONE[3] + 52),
       "MOCKUP — v1.3.9 overlay over YouTube search",
       font=font(30, True), fill=(255, 255, 255), anchor="ma")
d.text((W // 2, PHONE[3] + 100),
       "border centre transparent · no FLAG_SECURE",
       font=font(26), fill=(180, 180, 190), anchor="ma")

img.save("overlay-preview-v1.3.9.png")
print("wrote overlay-preview-v1.3.9.png", img.size)
