#!/usr/bin/env python3
"""Crop 3x3 sticker sheets into transparent cursor pose PNGs.

Personal cursor pack only: output goes to app/src/main/assets/cursors/,
which is gitignored and must not be committed to the public repo.
Usage: make-cursor-assets.py robot=sheet.webp webhero=sheet.webp monarch=sheet.webp
Background removal is a flood fill from the cell edges through near-white
pixels, so white eyes/highlights enclosed by the character are kept.
"""
import os, sys
from collections import deque
from PIL import Image, ImageFilter

ROOT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "cursors")

def is_bg(px):
    r, g, b = px[:3]
    return min(r, g, b) > 242 and max(r, g, b) - min(r, g, b) < 14

def cut(cell):
    w, h = cell.size
    px = cell.load()
    seen = [[False] * w for _ in range(h)]
    q = deque()
    for x in range(w):
        q += [(x, 0), (x, h - 1)]
    for y in range(h):
        q += [(0, y), (w - 1, y)]
    while q:
        x, y = q.popleft()
        if seen[y][x] or not is_bg(px[x, y]):
            continue
        seen[y][x] = True
        for nx, ny in ((x+1,y),(x-1,y),(x,y+1),(x,y-1)):
            if 0 <= nx < w and 0 <= ny < h and not seen[ny][nx]:
                q.append((nx, ny))
    out = cell.convert("RGBA")
    op = out.load()
    for y in range(h):
        for x in range(w):
            if seen[y][x]:
                op[x, y] = (255, 255, 255, 0)
    # Keep only the largest connected component (drops slivers of
    # neighbouring poses bleeding across the grid lines).
    alpha0 = out.split()[3]; ap = alpha0.load()
    comp = [[0]*w for _ in range(h)]; sizes = {}
    label = 0
    for sy in range(h):
        for sx in range(w):
            if ap[sx, sy] > 0 and comp[sy][sx] == 0:
                label += 1; q = deque([(sx, sy)]); comp[sy][sx] = label; n = 0
                while q:
                    x, y = q.popleft(); n += 1
                    for nx, ny in ((x+1,y),(x-1,y),(x,y+1),(x,y-1),(x+1,y+1),(x-1,y-1),(x+1,y-1),(x-1,y+1)):
                        if 0 <= nx < w and 0 <= ny < h and ap[nx, ny] > 0 and comp[ny][nx] == 0:
                            comp[ny][nx] = label; q.append((nx, ny))
                sizes[label] = n
    if sizes:
        keep = max(sizes, key=sizes.get)
        for y in range(h):
            for x in range(w):
                if comp[y][x] != keep:
                    op[x, y] = (255, 255, 255, 0)
    # Soften the cut edge slightly, then trim to content with padding.
    alpha = out.split()[3].filter(ImageFilter.GaussianBlur(0.7))
    out.putalpha(alpha)
    bbox = alpha.getbbox()
    pad = 6
    bbox = (max(0, bbox[0]-pad), max(0, bbox[1]-pad),
            min(w, bbox[2]+pad), min(h, bbox[3]+pad))
    return out.crop(bbox)

for arg in sys.argv[1:]:
    name, path = arg.split("=", 1)
    sheet = Image.open(os.path.expanduser(path)).convert("RGB")
    W, H = sheet.size
    dest = os.path.join(ROOT, name)
    os.makedirs(dest, exist_ok=True)
    for i in range(9):
        col, row = i % 3, i // 3
        cell = sheet.crop((col*W//3, row*H//3, (col+1)*W//3, (row+1)*H//3))
        pose = cut(cell)
        pose.thumbnail((420, 420), Image.LANCZOS)
        pose.save(os.path.join(dest, f"pose{i}.png"), optimize=True)
        print(name, i, pose.size)
