#!/usr/bin/env python3
"""UI proof board for Stardive Android v1.2.

Labeled mockups drawn from the app's actual layout and Glass palette
(app/Theme.kt) — NOT device screenshots. The UI is unchanged from the
original Stardive; v1.2 adds the required Firebase login screens and
Settings Account section in the same style (Soniox + continuous
listening came in v1.1).
"""
from PIL import Image, ImageDraw, ImageFont

W, H = 2500, 1420
BG = (13, 13, 26)
BLUE = (10, 132, 255)
CYAN = (50, 214, 232)
RED = (255, 59, 48)
GREEN = (52, 199, 89)
INDIGO = (88, 86, 214)
ORANGE = (200, 90, 20)

FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
BOLD = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"


def font(size, bold=False):
    return ImageFont.truetype(BOLD if bold else FONT, size)


def gradient(draw, box, top, bottom, radius=36):
    x0, y0, x1, y1 = box
    for y in range(y0, y1):
        t = (y - y0) / max(1, (y1 - y0))
        color = tuple(int(top[i] + (bottom[i] - top[i]) * t) for i in range(3))
        draw.line([(x0, y), (x1, y)], fill=color)
    # mask corners back to board background
    mask = Image.new("L", (x1 - x0, y1 - y0), 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        [0, 0, x1 - x0, y1 - y0], radius=radius, fill=255
    )
    return mask


def phone(img, x, y, w, h, dark):
    draw = ImageDraw.Draw(img)
    top, bottom = ((7, 11, 30), (6, 34, 43)) if dark else ((234, 242, 255), (228, 251, 244))
    mask = gradient(draw, (x, y, x + w, y + h), top, bottom)
    # re-apply gradient through rounded mask
    grad = Image.new("RGB", (w, h))
    gd = ImageDraw.Draw(grad)
    for yy in range(h):
        t = yy / h
        gd.line([(0, yy), (w, yy)],
                fill=tuple(int(top[i] + (bottom[i] - top[i]) * t) for i in range(3)))
    img.paste(grad, (x, y), mask)
    draw = ImageDraw.Draw(img)
    border = (255, 255, 255, 90) if dark else (180, 195, 220)
    draw.rounded_rectangle([x, y, x + w, y + h], radius=36, outline=border[:3], width=2)
    return draw


def text(draw, xy, s, size, color, bold=False, anchor=None):
    draw.text(xy, s, font=font(size, bold), fill=color, anchor=anchor)


def wrap(draw, s, size, max_w):
    words, lines, cur = s.split(), [], ""
    for word in words:
        trial = f"{cur} {word}".strip()
        if draw.textlength(trial, font=font(size)) <= max_w:
            cur = trial
        else:
            lines.append(cur)
            cur = word
    if cur:
        lines.append(cur)
    return lines


def gear(draw, cx, cy, r, color):
    draw.ellipse([cx - r, cy - r, cx + r, cy + r], outline=color, width=3)
    draw.ellipse([cx - r // 3, cy - r // 3, cx + r // 3, cy + r // 3], fill=color)
    for dx, dy in [(1, 0), (-1, 0), (0, 1), (0, -1), (1, 1), (-1, -1), (1, -1), (-1, 1)]:
        draw.line([(cx + dx * r * 0.75, cy + dy * r * 0.75),
                   (cx + dx * r * 1.15, cy + dy * r * 1.15)], fill=color, width=4)


def talk_screen(img, x, y, w, h, dark):
    draw = phone(img, x, y, w, h, dark)
    fg = (255, 255, 255) if dark else (16, 20, 43)
    muted = (170, 180, 205) if dark else (95, 108, 140)
    card = (38, 48, 74) if dark else (255, 255, 255)
    bubble = (34, 44, 66) if dark else (240, 245, 252)
    pad = 26
    text(draw, (x + w // 2, y + 58), "Stardive", 40, fg, bold=True, anchor="mm")
    # glass gear button
    draw.ellipse([x + w - 78, y + 30, x + w - 26, y + 82], fill=card)
    gear(draw, x + w - 52, y + 56, 11, fg)
    text(draw, (x + w // 2, y + 104), "Listening… speak now", 19, muted, anchor="mm")
    # cyan level bar
    bx0, bx1, by = x + 70, x + w - 70, y + 138
    draw.rounded_rectangle([bx0, by, bx1, by + 7], radius=4,
                           fill=(52, 60, 86) if dark else (215, 228, 245))
    draw.rounded_rectangle([bx0, by, bx0 + int((bx1 - bx0) * 0.62), by + 7],
                           radius=4, fill=CYAN)
    # pickers card
    cy = y + 172
    draw.rounded_rectangle([x + pad, cy, x + w - pad, cy + 118], radius=18, fill=card)
    text(draw, (x + pad + 18, cy + 30), "Actions", 20, fg, anchor="lm")
    text(draw, (x + w - pad - 34, cy + 30), "Automatic", 19, BLUE, anchor="rm")
    text(draw, (x + w - pad - 16, cy + 30), "›", 22, muted, anchor="mm")
    draw.line([(x + pad + 18, cy + 59), (x + w - pad - 18, cy + 59)],
              fill=(90, 100, 130) if dark else (220, 228, 240), width=1)
    text(draw, (x + pad + 18, cy + 89), "Voice input", 20, fg, anchor="lm")
    text(draw, (x + w - pad - 34, cy + 89), "Automatic", 19, BLUE, anchor="rm")
    text(draw, (x + w - pad - 16, cy + 89), "⌄", 20, muted, anchor="mm")
    fy = cy + 132
    for line in wrap(draw, "Automatic uses Soniox when a key is available, "
                           "otherwise Android Speech.", 15, w - 2 * pad - 12):
        text(draw, (x + pad + 6, fy), line, 15, muted)
        fy += 21
    # utterance bubbles (accumulate across the continuous session)
    byy = fy + 14
    for utterance in ["Open Calculator and calculate five times five",
                      "Scroll down"]:
        lines = wrap(draw, utterance, 18, w - 2 * pad - 32)
        bh = 24 + 24 * len(lines)
        draw.rounded_rectangle([x + pad, byy, x + w - pad, byy + bh],
                               radius=14, fill=bubble)
        ty = byy + 14
        for line in lines:
            text(draw, (x + pad + 16, ty), line, 18, fg)
            ty += 24
        byy += bh + 12
    # live partial being heard
    text(draw, (x + pad + 16, byy + 6), "open set…", 18, muted)
    # typed fallback
    ty = y + h - 196
    draw.rounded_rectangle([x + pad, ty, x + w - pad - 92, ty + 54], radius=14,
                           outline=(120, 135, 170), width=2)
    text(draw, (x + pad + 16, ty + 27), "Or type a command", 17, muted, anchor="lm")
    draw.rounded_rectangle([x + w - pad - 80, ty, x + w - pad, ty + 54],
                           radius=14, fill=BLUE)
    text(draw, (x + w - pad - 40, ty + 27), "Run", 19, (255, 255, 255),
         bold=True, anchor="mm")
    # Stop button while the session is active
    sy = y + h - 108
    draw.rounded_rectangle([x + pad, sy, x + w - pad, sy + 66], radius=16, fill=RED)
    text(draw, (x + w // 2, sy + 33), "✕  Stop", 23, (255, 255, 255),
         bold=True, anchor="mm")


def settings_screen(img, x, y, w, h):
    draw = phone(img, x, y, w, h, dark=True)
    fg, muted, card = (255, 255, 255), (170, 180, 205), (38, 48, 74)
    pad = 26
    text(draw, (x + pad + 4, y + 52), "‹", 34, fg, anchor="lm")
    text(draw, (x + pad + 36, y + 52), "Settings", 30, fg, bold=True, anchor="lm")
    text(draw, (x + w - pad, y + 52), "✓ Done", 19, BLUE, anchor="rm")

    def section(sy, header):
        text(draw, (x + pad + 6, sy), header, 15, muted, bold=True)
        return sy + 26

    def provider_row(ry, badge, badge_color, name, subtitle):
        draw.rounded_rectangle([x + pad + 16, ry, x + pad + 58, ry + 42],
                               radius=10, fill=badge_color)
        text(draw, (x + pad + 37, ry + 21), badge, 16, (255, 255, 255),
             bold=True, anchor="mm")
        text(draw, (x + pad + 72, ry + 12), name, 20, fg)
        text(draw, (x + pad + 72, ry + 38), subtitle, 14, muted)
        text(draw, (x + w - pad - 40, ry + 21), "✓ Saved", 16, GREEN, anchor="rm")
        text(draw, (x + w - pad - 18, ry + 21), "›", 22, muted, anchor="mm")

    sy = section(y + 96, "ACCOUNT")
    draw.rounded_rectangle([x + pad, sy, x + w - pad, sy + 122], radius=18, fill=card)
    draw.ellipse([x + pad + 16, sy + 14, x + pad + 60, sy + 58], fill=BLUE)
    text(draw, (x + pad + 38, sy + 36), "N", 22, (255, 255, 255), bold=True, anchor="mm")
    text(draw, (x + pad + 74, sy + 18), "Nabin Sharma", 20, fg)
    text(draw, (x + pad + 74, sy + 44), "nabin@example.com", 15, muted)
    text(draw, (x + pad + 74, sy + 66), "Google account", 14, muted)
    text(draw, (x + pad + 18, sy + 92), "Sign Out", 18, RED)
    sy = section(sy + 136, "API KEYS")
    draw.rounded_rectangle([x + pad, sy, x + w - pad, sy + 150], radius=18, fill=card)
    provider_row(sy + 14, "OR", BLUE, "OpenRouter", "Actions and voice input")
    draw.line([(x + pad + 72, sy + 75), (x + w - pad - 16, sy + 75)],
              fill=(90, 100, 130), width=1)
    provider_row(sy + 88, "Sx", INDIGO, "Soniox", "Optional live transcription")
    fy = sy + 162
    for line in wrap(draw, "Keys are stored in this phone's Android Keystore.",
                     15, w - 2 * pad - 12):
        text(draw, (x + pad + 6, fy), line, 15, muted)
        fy += 21

    sy = section(fy + 22, "MODELS")
    draw.rounded_rectangle([x + pad, sy, x + w - pad, sy + 118], radius=18, fill=card)
    text(draw, (x + pad + 18, sy + 30), "Actions", 20, fg, anchor="lm")
    text(draw, (x + w - pad - 34, sy + 30), "Automatic", 19, BLUE, anchor="rm")
    text(draw, (x + w - pad - 16, sy + 30), "›", 22, muted, anchor="mm")
    draw.line([(x + pad + 18, sy + 59), (x + w - pad - 18, sy + 59)],
              fill=(90, 100, 130), width=1)
    text(draw, (x + pad + 18, sy + 89), "Voice input", 20, fg, anchor="lm")
    text(draw, (x + w - pad - 34, sy + 89), "Automatic", 19, BLUE, anchor="rm")
    text(draw, (x + w - pad - 16, sy + 89), "⌄", 20, muted, anchor="mm")
    fy = sy + 132
    for line in wrap(draw, "Automatic uses Soniox when a key is available, "
                           "otherwise Android Speech.", 15, w - 2 * pad - 12):
        text(draw, (x + pad + 6, fy), line, 15, muted)
        fy += 21

    sy = section(fy + 22, "SAFETY")
    draw.rounded_rectangle([x + pad, sy, x + w - pad, sy + 62], radius=18, fill=card)
    text(draw, (x + pad + 18, sy + 31), "Skip action countdowns", 19, fg, anchor="lm")
    # toggle off
    tx = x + w - pad - 74
    draw.rounded_rectangle([tx, sy + 16, tx + 56, sy + 46], radius=15,
                           fill=(70, 80, 110))
    draw.ellipse([tx + 4, sy + 19, tx + 28, sy + 43], fill=(200, 208, 228))
    fy = sy + 74
    for line in wrap(draw, "By default, Stardive gives you three seconds to "
                           "cancel actions it identifies as risky.",
                     15, w - 2 * pad - 12):
        text(draw, (x + pad + 6, fy), line, 15, muted)
        fy += 21

    sy = section(fy + 22, "DIAGNOSTICS")
    draw.rounded_rectangle([x + pad, sy, x + w - pad, sy + 62], radius=18, fill=card)
    text(draw, (x + pad + 18, sy + 31), "Recent taps", 19, fg, anchor="lm")
    text(draw, (x + w - pad - 18, sy + 31), "›", 22, muted, anchor="mm")


def login_screen(img, x, y, w, h, dark=True):
    draw = phone(img, x, y, w, h, dark)
    fg = (255, 255, 255) if dark else (16, 20, 43)
    muted = (170, 180, 205) if dark else (95, 108, 140)
    card = (38, 48, 74) if dark else (255, 255, 255)
    pad = 30
    text(draw, (x + w // 2, y + 110), "Stardive", 42, fg, bold=True, anchor="mm")
    text(draw, (x + w // 2, y + 152), "Sign in to start talking to your phone.",
         18, muted, anchor="mm")
    cy = y + 196
    draw.rounded_rectangle([x + pad, cy, x + w - pad, cy + 430], radius=18, fill=card)
    fy = cy + 26
    for label, value in [("Email", "nabin@example.com"),
                         ("Password", "••••••••••")]:
        draw.rounded_rectangle([x + pad + 18, fy, x + w - pad - 18, fy + 64],
                               radius=14, outline=(120, 135, 170), width=2)
        text(draw, (x + pad + 34, fy + 18), label, 14, muted)
        text(draw, (x + pad + 34, fy + 44), value, 19, fg)
        if label == "Password":
            text(draw, (x + w - pad - 36, fy + 36), "Show", 16, BLUE, anchor="rm")
        fy += 82
    draw.rounded_rectangle([x + pad + 18, fy, x + w - pad - 18, fy + 62],
                           radius=16, fill=BLUE)
    text(draw, (x + w // 2, fy + 31), "Sign In", 21, (255, 255, 255),
         bold=True, anchor="mm")
    fy += 82
    draw.line([(x + pad + 18, fy + 10), (x + w // 2 - 30, fy + 10)],
              fill=(90, 100, 130), width=1)
    text(draw, (x + w // 2, fy + 10), "or", 16, muted, anchor="mm")
    draw.line([(x + w // 2 + 30, fy + 10), (x + w - pad - 18, fy + 10)],
              fill=(90, 100, 130), width=1)
    fy += 30
    draw.rounded_rectangle([x + pad + 18, fy, x + w - pad - 18, fy + 62],
                           radius=16, outline=(120, 135, 170), width=2)
    draw.ellipse([x + w // 2 - 150, fy + 13, x + w // 2 - 114, fy + 49],
                 fill=(255, 255, 255))
    text(draw, (x + w // 2 - 132, fy + 31), "G", 20, (66, 133, 244),
         bold=True, anchor="mm")
    text(draw, (x + w // 2 + 18, fy + 31), "Continue with Google", 19, fg,
         bold=True, anchor="mm")
    ly = cy + 456
    text(draw, (x + w // 2 - 110, ly), "Forgot password?", 17, BLUE, anchor="mm")
    text(draw, (x + w // 2 + 110, ly), "Create account", 17, BLUE, anchor="mm")
    ny = ly + 44
    for line in wrap(draw, "Your account is stored in Firebase Auth. Your API "
                           "keys stay encrypted on this phone.", 15,
                     w - 2 * pad - 24):
        text(draw, (x + w // 2, ny), line, 15, muted, anchor="mm")
        ny += 22


def pill(img, x, y, w, heard, doing, buttons):
    draw = ImageDraw.Draw(img)
    h = 78
    draw.rounded_rectangle([x, y, x + w, y + h], radius=39, fill=(24, 20, 48),
                           outline=(120, 160, 220), width=2)
    text(draw, (x + 26, y + 16), heard, 19, (255, 255, 255), bold=True)
    text(draw, (x + 26, y + 46), doing, 15, (190, 220, 255))
    bx = x + w - 16
    for label, color in reversed(buttons):
        bw = 104 if label == "Cancel" else 88
        bx -= bw
        draw.rounded_rectangle([bx, y + 16, bx + bw, y + h - 16], radius=23, fill=color)
        text(draw, (bx + bw // 2, y + h // 2), label, 17, (255, 255, 255),
             bold=True, anchor="mm")
        bx -= 10


def main():
    img = Image.new("RGB", (W, H), BG)
    draw = ImageDraw.Draw(img)
    text(draw, (W // 2, 44), "Stardive for Android v1.2 — UI proof (mockups, not screenshots)",
         30, (235, 240, 255), bold=True, anchor="mm")
    text(draw, (W // 2, 84),
         "UI exactly like the original; required Firebase login added in the same style",
         19, (160, 172, 200), anchor="mm")

    pw, ph, py = 520, 940, 118
    login_screen(img, 70, py, pw, ph, dark=True)
    talk_screen(img, 660, py, pw, ph, dark=True)
    talk_screen(img, 1250, py, pw, ph, dark=False)
    settings_screen(img, 1840, py, pw, ph)
    draw = ImageDraw.Draw(img)
    for cx, label in [(70 + pw // 2, "Sign in — required login (Dark)"),
                      (660 + pw // 2, "Talk — continuous session (Dark)"),
                      (1250 + pw // 2, "Talk — continuous session (Light)"),
                      (1840 + pw // 2, "Settings — Account + API Keys (Dark)")]:
        text(draw, (cx, py + ph + 30), label, 20, (220, 228, 248),
             bold=True, anchor="mm")

    # Floating pill states
    pill_y = py + ph + 74
    text(draw, (70, pill_y), "Floating pill over other apps:", 19,
         (220, 228, 248), bold=True)
    states = [
        ("Listening…", "Listening… speak now", [("Stop", (190, 40, 60))]),
        ("“open Calculator”", "Thinking…", [("Stop", (190, 40, 60))]),
        ("“calculate five times five”", "Tap “=”", [("Stop", (190, 40, 60))]),
        ("“send message”", "⚠ Tap “Send” in 3s",
         [("Cancel", ORANGE), ("Stop", (190, 40, 60))]),
    ]
    px = 70
    for heard, doing, buttons in states:
        pill(img, px, pill_y + 38, 420, heard, doing, buttons)
        px += 448
    draw = ImageDraw.Draw(img)
    for i, label in enumerate(["Listening", "Heard", "Doing", "Risky countdown"]):
        text(draw, (70 + i * 448 + 210, pill_y + 140), label, 17,
             (160, 172, 200), anchor="mm")

    img.save("ui-mockup-v1.2.png")
    print("wrote ui-mockup-v1.2.png", img.size)


if __name__ == "__main__":
    main()
