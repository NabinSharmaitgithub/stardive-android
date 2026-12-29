#!/usr/bin/env python3
"""Visual proof for v1.3.7: animated rainbow screen-edge border +
subtitle bubble above the character. Faithful mockup (same colours,
~3.5dp core stroke + soft glow, white bubble/dark text), not a
device screenshot. Colours match RainbowBorderLogic.COLORS."""
import math
from PIL import Image, ImageDraw, ImageFilter, ImageFont

COLORS = [  # RainbowBorderLogic.COLORS, sweep order from east, clockwise
    (0x00, 0xE5, 0xFF), (0x29, 0x79, 0xFF), (0x7C, 0x4D, 0xFF),
    (0xD5, 0x00, 0xF9), (0xFF, 0x2E, 0x88), (0xFF, 0x8A, 0x3D),
    (0xFF, 0xD6, 0x00), (0x00, 0xE6, 0x76), (0x00, 0xE5, 0xFF),
]
ROTATION_DEG = 40  # one frozen frame of the rotating gradient

W, H = 920, 1780
PHONE = (100, 70, 820, 1650)  # 720x1580 screen, ~2px per dp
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
    # straight edges + corner arcs, clockwise from top-left corner end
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
# phone body / bezel
d.rounded_rectangle((PHONE[0] - 14, PHONE[1] - 14, PHONE[2] + 14, PHONE[3] + 14),
                    RADIUS + 14, fill=(8, 8, 10), outline=(70, 70, 80), width=2)

# --- fake app behind the overlay (dark music app) ---
screen = Image.new("RGB", (W, H), (18, 18, 20))
sd = ImageDraw.Draw(screen)
sd.rectangle((PHONE[0], PHONE[1], PHONE[2], PHONE[1] + 380), fill=(24, 60, 44))
sd.text((PHONE[0] + 44, PHONE[1] + 252), "Shaadi Celebration", font=font(46, True), fill=(255, 255, 255))
sd.text((PHONE[0] + 44, PHONE[1] + 315), "Hits  •  11 songs", font=font(34), fill=(190, 220, 200))
songs = ["Balam Pichkari", "Navrai Maajhi", "London Thumakda",
         "Gallan Goodiyaan", "Bole Chudiyan", "Madhaniyan", "Tainu Leke"]
for i, song in enumerate(songs):
    y = PHONE[1] + 430 + i * 112
    sd.rounded_rectangle((PHONE[0] + 44, y, PHONE[0] + 124, y + 80), 12,
                         fill=(40 + i * 22, 90, 130 - i * 8))
    sd.text((PHONE[0] + 152, y + 6), song, font=font(36), fill=(240, 240, 240))
    sd.text((PHONE[0] + 152, y + 48), "Wedding hits", font=font(28), fill=(150, 150, 150))
mask = Image.new("L", (W, H), 0)
ImageDraw.Draw(mask).rounded_rectangle(PHONE, RADIUS, fill=255)
img.paste(screen, (0, 0), mask)
d = ImageDraw.Draw(img, "RGBA")
# status bar + punch-hole camera
d.text((PHONE[0] + 44, PHONE[1] + 30), "7:00", font=font(30, True), fill=(255, 255, 255))
cx = (PHONE[0] + PHONE[2]) // 2
d.ellipse((cx - 13, PHONE[1] + 26, cx + 13, PHONE[1] + 52), fill=(0, 0, 0))

# --- rainbow border: glow layer (blurred) + thin bright core ---
inset = 6  # ~2.75dp at 2px/dp
box = (PHONE[0] + inset, PHONE[1] + inset, PHONE[2] - inset, PHONE[3] - inset)
pts = perimeter_points(box, RADIUS - inset)
center = ((PHONE[0] + PHONE[2]) / 2, (PHONE[1] + PHONE[3]) / 2)
def color_at(p):
    ang = math.degrees(math.atan2(p[1] - center[1], p[0] - center[0]))
    return sweep_color((ang - ROTATION_DEG) / 360.0)

glow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
gd = ImageDraw.Draw(glow)
for i in range(len(pts)):
    a, b = pts[i], pts[(i + 1) % len(pts)]
    gd.line([a, b], fill=color_at(a) + (150,), width=34)  # ~18dp glow stroke
glow = glow.filter(ImageFilter.GaussianBlur(14))
img.paste(Image.alpha_composite(img.convert("RGBA"), glow).convert("RGB"), (0, 0))
d = ImageDraw.Draw(img, "RGBA")
for i in range(len(pts)):
    a, b = pts[i], pts[(i + 1) % len(pts)]
    d.line([a, b], fill=color_at(a) + (255,), width=7)  # 3.5dp core

# --- floating pill (plain, unchanged) ---
pill = (PHONE[0] + 36, PHONE[1] + 92, PHONE[2] - 36, PHONE[1] + 222)
d.rounded_rectangle(pill, 56, fill=(23, 23, 28, 242), outline=(255, 255, 255, 70), width=2)
d.text((pill[0] + 36, pill[1] + 20), "● Working", font=font(34, True), fill=(255, 255, 255))
d.text((pill[0] + 36, pill[1] + 72), "Opening Spotify and creating…", font=font(29), fill=(220, 220, 220))
d.rounded_rectangle((pill[2] - 104, pill[1] + 32, pill[2] - 28, pill[1] + 98), 33, fill=(44, 44, 52, 255))
d.text((pill[2] - 82, pill[1] + 46), "■", font=font(34), fill=(255, 255, 255))

# --- character (simplified robot companion) + subtitle bubble above ---
char_x, char_y = PHONE[2] - 170, PHONE[1] + 1120
# subtitle bubble
bubble_w = 560
bubble = (char_x - bubble_w + 90, char_y - 330, char_x + 90, char_y - 120)
shadow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
ImageDraw.Draw(shadow).rounded_rectangle(
    (bubble[0], bubble[1] + 8, bubble[2], bubble[3] + 8), 36, fill=(0, 0, 0, 110))
img.paste(Image.alpha_composite(img.convert("RGBA"),
          shadow.filter(ImageFilter.GaussianBlur(10))).convert("RGB"), (0, 0))
d = ImageDraw.Draw(img, "RGBA")
d.rounded_rectangle(bubble, 36, fill=(255, 255, 255, 248))
d.polygon([(char_x - 18, bubble[3] - 2), (char_x, bubble[3] + 22),
           (char_x + 18, bubble[3] - 2)], fill=(255, 255, 255, 248))
lines = ["Opening Spotify and", "creating your playlist"]
for i, line in enumerate(lines):
    tw = d.textlength(line, font=font(37))
    d.text(((bubble[0] + bubble[2] - tw) / 2, bubble[1] + 42 + i * 52),
           line, font=font(37), fill=(17, 24, 39))
# robot: red helmet, gold face, glowing eyes (palette of the real cursor)
d.ellipse((char_x - 62, char_y - 78, char_x + 62, char_y + 46), fill=(215, 38, 61),
          outline=(255, 255, 255), width=6)
d.ellipse((char_x - 40, char_y - 52, char_x + 40, char_y + 34), fill=(242, 179, 61))
for s in (-1, 1):
    d.polygon([(char_x + s * 30, char_y - 18), (char_x + s * 8, char_y - 10),
               (char_x + s * 10, char_y + 2), (char_x + s * 28, char_y - 4)],
              fill=(224, 242, 254))
d.rounded_rectangle((char_x - 44, char_y + 52, char_x + 44, char_y + 128), 26,
                    fill=(215, 38, 61), outline=(255, 255, 255), width=6)
d.ellipse((char_x - 15, char_y + 72, char_x + 15, char_y + 102), fill=(186, 240, 253))
d.line([(char_x + 40, char_y + 70), (char_x + 92, char_y + 30)],
       fill=(215, 38, 61), width=22)
d.ellipse((char_x + 78, char_y + 14, char_x + 108, char_y + 44), fill=(242, 179, 61),
          outline=(255, 255, 255), width=5)

d.text((W // 2, H - 62),
       "v1.3.7 preview — mockup, not a screenshot",
       font=font(28), fill=(170, 170, 180), anchor="mm")
img.save("border-preview-v1.3.7.png")
print("saved border-preview-v1.3.7.png", img.size)
