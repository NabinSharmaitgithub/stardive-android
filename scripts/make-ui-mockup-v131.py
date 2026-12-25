#!/usr/bin/env python3
"""v1.3.1 companion cursor board — labelled MOCKUP, not screenshots.
Original characters drawn with PIL shapes, mirroring OverlayService
Canvas drawing. No third-party artwork."""
from PIL import Image, ImageDraw, ImageFont
import math

W, H = 2600, 1560
BG = (13, 13, 26)
FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
BOLD = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
def font(s, b=False): return ImageFont.truetype(BOLD if b else FONT, s)

POSES = ["Idle","Listening","Thinking","Working","Scrolling",
         "Typing","Paused","Error","Done","Confirm"]
STYLES = [
    ("Robot", (215,38,61), (143,18,32), (242,179,61), (125,211,252)),
    ("Web Hero", (220,38,38), (153,27,27), (37,99,235), (255,255,255)),
    ("Hooded Monarch", (22,101,52), (20,83,45), (203,213,225), (251,146,60)),
]

def limb(dr, a, b, color, w=17):
    dr.line([a,b], fill=(255,255,255), width=w+8)
    dr.line([a,b], fill=color, width=w)
    for p in (a,b):
        dr.ellipse([p[0]-w//2,p[1]-w//2,p[0]+w//2,p[1]+w//2], fill=color)

def hand(dr, p, r, color):
    dr.ellipse([p[0]-r,p[1]-r,p[0]+r,p[1]+r], fill=color, outline=(255,255,255), width=5)

def character(img, cx, cy, style, pose):
    dr = ImageDraw.Draw(img, "RGBA")
    name, primary, dark, secondary, eye = style
    s = 1.55  # scale
    def X(v): return cx + v*s
    def Y(v): return cy + v*s
    sitting = pose=="Paused" or (name=="Hooded Monarch" and pose=="Thinking")
    # cloak
    if name=="Hooded Monarch":
        dr.polygon([(X(-48),Y(-70)),(X(48),Y(-70)),(X(58),Y(58)),(X(-58),Y(58))],
                   fill=dark, outline=(255,255,255))
    # legs
    hip = 26 if sitting else 22
    lf, rf = ((-46,54),(46,54)) if sitting else ((-30,56),(30,56))
    if pose=="Scrolling": lf, rf = (-40,40),(24,56)
    leg = (30,64,175) if name=="Web Hero" else (55,65,81) if name=="Hooded Monarch" else (180,30,50)
    limb(dr,(X(-16),Y(hip)),(X(lf[0]),Y(lf[1])),leg,19)
    limb(dr,(X(16),Y(hip)),(X(rf[0]),Y(rf[1])),leg,19)
    hand(dr,(X(lf[0]),Y(lf[1])),12,dark); hand(dr,(X(rf[0]),Y(rf[1])),12,dark)
    # torso
    torso = secondary if name=="Web Hero" else primary
    dr.rounded_rectangle([X(-34),Y(-24),X(34),Y(34)], radius=24, fill=torso, outline=(255,255,255), width=6)
    if name=="Robot":
        dr.polygon([(X(-21),Y(-12)),(X(21),Y(-12)),(X(15),Y(20)),(X(-15),Y(20))], fill=secondary, outline=(255,255,255))
        dr.ellipse([X(-10),Y(-4),X(10),Y(16)], fill=(186,240,253), outline=(255,255,255), width=4)
    elif name=="Web Hero":
        dr.polygon([(X(-24),Y(-18)),(X(24),Y(-18)),(X(16),Y(18)),(X(-16),Y(18))], fill=primary, outline=(255,255,255))
        for i in range(-2,3): dr.line([(X(i*10),Y(-16)),(X(i*7),Y(16))], fill=(100,12,12), width=3)
    else:
        dr.rounded_rectangle([X(-27),Y(22),X(27),Y(33)], radius=6, fill=(120,83,45))
        for sx in (-23,23): dr.ellipse([X(sx-7),Y(-20),X(sx+7),Y(-6)], fill=(242,179,61), outline=(255,255,255), width=3)
    # arms
    hands = {
        "Idle":((-54,18),(54,18)), "Listening":((-54,20),(60,-46)),
        "Thinking":((-52,24),(18,-36)), "Working":((-58,10),(86,2)),
        "Scrolling":((-58,6),(80,-18)), "Typing":((-34,38),(34,38)),
        "Paused":((-46,54),(46,54)), "Error":((-58,-42),(58,-42)),
        "Done":((-46,30),(60,-52)),
        "Confirm":((-54,-40),(54,-40)) if name=="Hooded Monarch" else ((-54,20),(70,0)),
    }[pose]
    arm = primary
    limb(dr,(X(-29),Y(-14)),(X(hands[0][0]),Y(hands[0][1])),arm,17)
    limb(dr,(X(29),Y(-14)),(X(hands[1][0]),Y(hands[1][1])),arm,17)
    hc = (156,163,175) if name=="Hooded Monarch" else secondary if name=="Robot" else primary
    hand(dr,(X(hands[0][0]),Y(hands[0][1])),13,hc)
    if pose=="Confirm" and name!="Hooded Monarch":
        hand(dr,(X(hands[1][0]),Y(hands[1][1])),22,hc)
        dr.ellipse([X(hands[1][0]-42),Y(hands[1][1]-42),X(hands[1][0]+42),Y(hands[1][1]+42)], outline=(245,158,11), width=6)
    elif pose=="Done":
        hand(dr,(X(hands[1][0]),Y(hands[1][1])),14,hc)
        limb(dr,(X(hands[1][0]),Y(hands[1][1]-8)),(X(hands[1][0]),Y(hands[1][1]-34)),hc,12)
    else:
        hand(dr,(X(hands[1][0]),Y(hands[1][1])),13,hc)
    # head
    hy = -52 if sitting else -68
    if name=="Hooded Monarch":
        dr.ellipse([X(-54),Y(hy-52),X(54),Y(hy+42)], fill=primary, outline=(255,255,255), width=6)
        dr.ellipse([X(-32),Y(hy-34),X(32),Y(hy+36)], fill=(203,213,225), outline=(255,255,255), width=5)
    elif name=="Robot":
        dr.polygon([(X(-8),Y(hy-50)),(X(14),Y(hy-56)),(X(18),Y(hy-30)),(X(-2),Y(hy-28))], fill=secondary, outline=(255,255,255))
        hand(dr,(X(-46),Y(hy)),12,secondary); hand(dr,(X(46),Y(hy)),12,secondary)
        dr.rounded_rectangle([X(-45),Y(hy-48),X(45),Y(hy+42)], radius=34, fill=primary, outline=(255,255,255), width=6)
        dr.ellipse([X(-30),Y(hy-28),X(30),Y(hy+36)], fill=secondary, outline=(255,255,255), width=4)
    else:
        dr.ellipse([X(-44),Y(hy-50),X(44),Y(hy+42)], fill=primary, outline=(255,255,255), width=6)
        for i in range(-2,3): dr.line([(X(i*17),Y(hy-42)),(X(i*14),Y(hy+34))], fill=(100,12,12), width=3)
        for r in (30,42):
            dr.arc([X(-r),Y(hy-r),X(r),Y(hy+r)], 15, 165, fill=(100,12,12), width=3)
    # eyes
    for side in (-1,1):
        if name=="Web Hero":
            dr.ellipse([X(side*30-13),Y(hy-16),X(side*30+13),Y(hy+12)], fill=(255,255,255), outline=(17,24,39), width=6)
        else:
            dr.polygon([(X(side*23),Y(hy-6)),(X(side*6),Y(hy)),(X(side*7),Y(hy+10)),(X(side*21),Y(hy+6))], fill=(255,237,213) if name=="Hooded Monarch" else (224,242,254))
    if name!="Web Hero":
        for i in (-1,0,1): dr.line([(X(i*8),Y(hy+20)),(X(i*8),Y(hy+27))], fill=(90,70,60), width=4)
    dr.ellipse([X(-34),Y(hy-40),X(-14),Y(hy-20)], fill=(255,255,255,90))
    # extras
    if pose=="Listening":
        for r in (62,80,98):
            dr.ellipse([X(-r),Y(hy-r+18),X(r),Y(hy+r-18)], outline=(242,101,52), width=5)
    if pose=="Typing":
        dr.rounded_rectangle([X(-52),Y(52),X(52),Y(82)], radius=12, fill=(24,20,48), outline=(255,255,255), width=3)
        for row in range(2):
            for col in range(5):
                dr.ellipse([X(-34+col*17)-4,Y(62+row*12)-4,X(-34+col*17)+4,Y(62+row*12)+4], fill=(255,255,255))
    if pose=="Error":
        hand(dr,(X(66),Y(-108)),20,(244,63,94))
        dr.text((X(66),Y(-108)), "!", font=font(30,True), fill=(255,255,255), anchor="mm")
    if pose=="Done":
        hand(dr,(X(-66),Y(-108)),19,(34,197,94))
        dr.text((X(-66),Y(-108)), "✓", font=font(26,True), fill=(255,255,255), anchor="mm")
    if pose in ("Working","Scrolling"):
        # target ripple + trail
        tx, ty = X(hands[1][0]+8), Y(hands[1][1])
        col = (34,197,94) if name=="Hooded Monarch" else (37,99,235) if name=="Web Hero" else (242,101,52)
        for r in (22,36): dr.ellipse([tx-r,ty-r,tx+r,ty+r], outline=col, width=5)
        for i in range(6):
            px, py = X(-90+i*16), Y(70-i*11)
            dr.ellipse([px-5,py-5,px+5,py+5], fill=col)

img = Image.new("RGB",(W,H),BG)
dr = ImageDraw.Draw(img)
dr.text((60,44),"Stardive for Android v1.3.1 — companion cursor styles",font=font(52,True),fill=(255,255,255))
dr.text((60,112),"MOCKUP (drawn, not device screenshots) · original characters · Settings → Voice → Cursor style: Robot / Web Hero / Hooded Monarch / Teardrop / Dot",
        font=font(30),fill=(170,180,210))
col_w = (W-120)//len(POSES)
for j,pose in enumerate(POSES):
    dr.text((60+col_w*j+col_w//2,190),pose,font=font(28,True),fill=(255,255,255),anchor="ma")
for i,style in enumerate(STYLES):
    y0 = 240 + i*430
    dr.rounded_rectangle([40,y0,W-40,y0+400],radius=28,fill=(22,22,38),outline=(70,76,110),width=2)
    dr.text((70,y0+22),style[0],font=font(36,True),fill=(255,255,255))
    for j,pose in enumerate(POSES):
        character(img, 60+col_w*j+col_w//2, y0+245, style, pose)
dr.text((60,H-52),"Poses: idle · listening rings · thinking · pointing working + ripple/trail · scrolling · typing · sitting paused · error shake · thumbs-up done · palm/fists confirm",
        font=font(28),fill=(170,180,210))
img.save("ui-mockup-v1.3.1.png")
print("wrote ui-mockup-v1.3.1.png", img.size)
