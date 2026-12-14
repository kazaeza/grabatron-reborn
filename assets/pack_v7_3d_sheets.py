#!/usr/bin/env python3
"""
Grabatron: REBORN v7 — Nano Banana Pre-Rendered 3D CGI Sprite-Sheet Packer
Processes all 11 raw Nano Banana 3D sprite sheets into razor-clean, zero-halo,
strictly POT RGBA WebP sprite sheets + F0/single fallbacks in `scratch\\reborn\\assets\\packed\\`:
  1.  boss_valkyrie_sheet.webp       (1024x1024, 2x4, slot 331; flips F6 RIGHT; -> boss_valkyrie, boss_valkyrie_bay_open)
  2.  boss_icarus_sheet.webp         (1024x1024, 2x4, slot 332; -> boss_icarus, boss_icarus_pulse)
  3.  boss_nightshade_sheet.webp     (1024x1024, 2x4, slot 333; flips F1 RIGHT, feathers F4 left plume; -> boss_nightshade, boss_nightshade_burn)
  4.  boss_archon_sheet.webp         (1024x1024, 2x4, slot 334; -> boss_archon)
  5.  ship6_solaris_sheet.webp       (1024x1024, 2x4, slot 335; -> ship6_hull, F7 -> ship6_hangar_icon 512x512)
  6.  boss_drone_valkyrie_sheet.webp (512x512,   2x2, slot 336; -> boss_drone_valkyrie)
  7.  boss_relay_pod_sheet.webp      (512x512,   2x2, slot 337; -> boss_relay_pod)
  8.  boss_archon_shard_sheet.webp   (512x512,   2x2, slot 338; -> boss_archon_shard)
  9.  npc_dale_sheet.webp            (1024x512,  4x2, slot 339; outer-BFS + goggles 100% intact + feet locked y=242; -> npc_dale_walk1/walk2/flail 256x256)
  10. bldg_radio_shack.webp + bldg_radio_shack_ruin.webp (512x256 each, slots 325..326, identical width + base locked y=248)
  11. bldg_radio_dish_sheet.webp     (512x512,   2x2, slot 340; tripod feet locked y=240; -> bldg_radio_dish 256x256)

Pure Python 3.12 + Pillow (no numpy required).
"""

from __future__ import annotations

import io
import json
import math
import struct
import sys
import time
import zipfile
from collections import deque
from dataclasses import dataclass
from pathlib import Path
from typing import Dict, List, Optional, Sequence, Tuple

from PIL import Image, ImageDraw

SCRIPT_DIR = Path(__file__).resolve().parent
PACKED_DIR = SCRIPT_DIR / "packed"
DESIGN_DIR = SCRIPT_DIR.parent / "design"
SCRATCH_ROOT = SCRIPT_DIR.parent.parent
RAW_ROOT = Path(os.environ.get("GRABATRON_RAW_ROOT", str(SCRATCH_ROOT)))

BOARD_V7_ASSETS_PATH = SCRIPT_DIR / "BOARD_REBORN_V7_3D_SHEETS.png"
BOARD_V7_DESIGN_PATH = DESIGN_DIR / "BOARD_REBORN_V7_3D_SHEETS.png"
BOARD_V8_SHIP6_ASSETS_PATH = SCRIPT_DIR / "BOARD_REBORN_V8_SHIP6.png"
BOARD_V8_SHIP6_DESIGN_PATH = DESIGN_DIR / "BOARD_REBORN_V8_SHIP6.png"
HITBOX_JSON_PATH = PACKED_DIR / "hitbox_bounds.json"

WEBP_QUALITY_V7 = 86
WEBP_METHOD = 6
MAX_TOTAL_BUDGET_KB = 2252.8  # 2.2 MB across all 41 packed WebPs (APK stays < 42 MB << 50 MB)

DAY_SKY_RGB = (111, 174, 224)
NIGHT_SKY_RGB = (23, 34, 53)


def clamp_byte(v: float) -> int:
    if v <= 0.0:
        return 0
    if v >= 255.0:
        return 255
    return int(v + 0.5)


def premultiply_resize(im: Image.Image, new_w: int, new_h: int) -> Image.Image:
    """Premultiplied-alpha LANCZOS resize -> un-premultiply (zero dark fringes)."""
    if im.size == (new_w, new_h):
        return im.copy()
    w, h = im.size
    raw = im.tobytes()
    pm = bytearray(len(raw))
    for i in range(0, len(raw), 4):
        a = raw[i + 3]
        if a == 0:
            continue
        if a == 255:
            pm[i] = raw[i]
            pm[i + 1] = raw[i + 1]
            pm[i + 2] = raw[i + 2]
            pm[i + 3] = 255
        else:
            pm[i] = (raw[i] * a + 127) // 255
            pm[i + 1] = (raw[i + 1] * a + 127) // 255
            pm[i + 2] = (raw[i + 2] * a + 127) // 255
            pm[i + 3] = a
    resized = Image.frombytes("RGBA", (w, h), bytes(pm)).resize((new_w, new_h), Image.Resampling.LANCZOS)
    rraw = resized.tobytes()
    out = bytearray(len(rraw))
    for i in range(0, len(rraw), 4):
        a = rraw[i + 3]
        if a < 20:
            continue
        if a == 255:
            out[i] = rraw[i]
            out[i + 1] = rraw[i + 1]
            out[i + 2] = rraw[i + 2]
            out[i + 3] = 255
        else:
            out[i] = min(255, (rraw[i] * 255 + a // 2) // a)
            out[i + 1] = min(255, (rraw[i + 1] * 255 + a // 2) // a)
            out[i + 2] = min(255, (rraw[i + 2] * 255 + a // 2) // a)
            out[i + 3] = a
    return Image.frombytes("RGBA", (new_w, new_h), bytes(out))


def alpha_edge_bleed(im: Image.Image, passes: int = 6) -> Image.Image:
    """6-pass RGB dilation from foreground into A==0 pixels so GL_LINEAR never bleeds dark borders."""
    w, h = im.size
    buf = bytearray(im.tobytes())
    n = w * h
    valid = bytearray(n)
    for i in range(n):
        if buf[i * 4 + 3] >= 8:
            valid[i] = 1

    for _ in range(passes):
        updates: List[Tuple[int, int, int, int]] = []
        for y in range(h):
            row = y * w
            y0 = 0 if y == 0 else y - 1
            y1 = h - 1 if y + 1 >= h else y + 1
            for x in range(w):
                idx = row + x
                if valid[idx]:
                    continue
                x0 = 0 if x == 0 else x - 1
                x1 = w - 1 if x + 1 >= w else x + 1
                sr = sg = sb = cnt = 0
                for ny in range(y0, y1 + 1):
                    nrow = ny * w
                    for nx in range(x0, x1 + 1):
                        nidx = nrow + nx
                        if valid[nidx]:
                            o = nidx * 4
                            sr += buf[o]
                            sg += buf[o + 1]
                            sb += buf[o + 2]
                            cnt += 1
                if cnt > 0:
                    updates.append((idx, sr // cnt, sg // cnt, sb // cnt))
        if not updates:
            break
        for idx, r, g, b in updates:
            o = idx * 4
            buf[o] = r
            buf[o + 1] = g
            buf[o + 2] = b
            valid[idx] = 1
    return Image.frombytes("RGBA", (w, h), bytes(buf))


def matte_cell_rgba(
    cell_rgb: Image.Image,
    chroma_key: str,
    interior_hole_thresh: int = 120,
    min_island_px: int = 16,
    per_frame_min_island: Optional[Dict[int, int]] = None,
    outer_despill_radius: int = 4,
    despill_all_pixels: bool = False,
) -> Image.Image:
    """
    Studio-grade chroma-key matte + hue-preserving glow unmixing + outer-edge despill:
      1. Outer-border BFS flood-fill removes all connected pure BG pixels.
      2. Interior pure-BG holes (above `interior_hole_thresh`) are removed cleanly:
         - For magenta (#FF00FF): thresh=120 clears golden rings, grab handles, tripod struts
           without chewing red/cyan glows.
         - For Radio Dale green (#00FF00): thresh=175 clears F6's pure #12F601 elbow hole (ex=228)
           while preserving 100.0% of Dale's interior glowing emerald goggles (ex<=120)!
      3. Multi-ring soft-edge chroma unmixing converts blended glow/AA edges into clean
         straight-alpha RGB with ZERO pink or lime fringe!
      4. Hue-preserving orthogonal despill strictly on outer edge band guarantees 0 spill
         while NEVER mutating interior colors (such as Dale's emerald goggles).
    """
    rgb = cell_rgb.convert("RGB")
    w, h = rgb.size
    raw = rgb.tobytes()
    n = w * h
    is_green = chroma_key == "green"

    # Sample actual background RGB from inset corners using median (immune to 1px JPEG edge artifacts)
    corners = [
        (4, 4), (w - 5, 4), (4, h - 5), (w - 5, h - 5),
        (10, 10), (w - 11, 10), (10, h - 11), (w - 11, h - 11),
    ]
    rs, gs, bs = [], [], []
    for cx, cy in corners:
        cx_c = max(0, min(w - 1, cx))
        cy_c = max(0, min(h - 1, cy))
        o = (cy_c * w + cx_c) * 3
        rs.append(raw[o])
        gs.append(raw[o + 1])
        bs.append(raw[o + 2])
    rs.sort(); gs.sort(); bs.sort()
    mid = len(rs) // 2
    bg_r = 0.5 * (rs[mid - 1] + rs[mid])
    bg_g = 0.5 * (gs[mid - 1] + gs[mid])
    bg_b = 0.5 * (bs[mid - 1] + bs[mid])

    # Precompute chroma excess array (signed int stored via list for speed)
    ex_arr = [0] * n
    for idx in range(n):
        o = idx * 3
        r, g, b = raw[o], raw[o + 1], raw[o + 2]
        if is_green:
            m = r if r > b else b
            ex_arr[idx] = g - m
        else:
            m = r if r < b else b
            ex_arr[idx] = m - g

    # Pass 1: Outer-border BFS flood-fill over definite chroma background (ex >= 60)
    BG_FLOOD_THRESH = 60
    is_bg = bytearray(n)
    q: deque[int] = deque()

    def seed_if_bg(idx: int) -> None:
        if not is_bg[idx] and ex_arr[idx] >= BG_FLOOD_THRESH:
            is_bg[idx] = 1
            q.append(idx)

    for x in range(w):
        seed_if_bg(x)
        seed_if_bg((h - 1) * w + x)
    for y in range(h):
        seed_if_bg(y * w)
        seed_if_bg(y * w + (w - 1))

    while q:
        idx = q.popleft()
        x = idx % w
        y = idx // w
        if x > 0:
            ni = idx - 1
            if not is_bg[ni] and ex_arr[ni] >= BG_FLOOD_THRESH:
                is_bg[ni] = 1
                q.append(ni)
        if x + 1 < w:
            ni = idx + 1
            if not is_bg[ni] and ex_arr[ni] >= BG_FLOOD_THRESH:
                is_bg[ni] = 1
                q.append(ni)
        if y > 0:
            ni = idx - w
            if not is_bg[ni] and ex_arr[ni] >= BG_FLOOD_THRESH:
                is_bg[ni] = 1
                q.append(ni)
        if y + 1 < h:
            ni = idx + w
            if not is_bg[ni] and ex_arr[ni] >= BG_FLOOD_THRESH:
                is_bg[ni] = 1
                q.append(ni)

    # Pass 2: Enclosed interior pure-BG holes (only regions seeded by >= interior_hole_thresh!)
    if interior_hole_thresh < 256:
        for idx in range(n):
            if not is_bg[idx] and ex_arr[idx] >= interior_hole_thresh:
                is_bg[idx] = 1
                q.append(idx)
        while q:
            idx = q.popleft()
            x = idx % w
            y = idx // w
            if x > 0:
                ni = idx - 1
                if not is_bg[ni] and ex_arr[ni] >= BG_FLOOD_THRESH:
                    is_bg[ni] = 1
                    q.append(ni)
            if x + 1 < w:
                ni = idx + 1
                if not is_bg[ni] and ex_arr[ni] >= BG_FLOOD_THRESH:
                    is_bg[ni] = 1
                    q.append(ni)
            if y > 0:
                ni = idx - w
                if not is_bg[ni] and ex_arr[ni] >= BG_FLOOD_THRESH:
                    is_bg[ni] = 1
                    q.append(ni)
            if y + 1 < h:
                ni = idx + w
                if not is_bg[ni] and ex_arr[ni] >= BG_FLOOD_THRESH:
                    is_bg[ni] = 1
                    q.append(ni)

    # Pass 3: Compute distance (0..5 px) from definite BG for soft-edge & luminous glow unmixing
    MAX_RING = 5
    dist = bytearray([255] * n)
    dq: deque[int] = deque()
    for idx in range(n):
        if is_bg[idx]:
            dist[idx] = 0
            dq.append(idx)
    while dq:
        idx = dq.popleft()
        d = dist[idx]
        if d >= MAX_RING:
            continue
        nd = d + 1
        x = idx % w
        y = idx // w
        if x > 0 and dist[idx - 1] > nd:
            dist[idx - 1] = nd
            dq.append(idx - 1)
        if x + 1 < w and dist[idx + 1] > nd:
            dist[idx + 1] = nd
            dq.append(idx + 1)
        if y > 0 and dist[idx - w] > nd:
            dist[idx - w] = nd
            dq.append(idx - w)
        if y + 1 < h and dist[idx + w] > nd:
            dist[idx + w] = nd
            dq.append(idx + w)

    # Pass 4: Build straight RGBA with exact chroma unmixing + hue-preserving edge despill
    # For magenta sheets (0 purple in art), hue-preserving despill everywhere guarantees 0 YUV420 pink edge artifacts!
    despill_everywhere = despill_all_pixels or (not is_green)
    out = bytearray(n * 4)
    for idx in range(n):
        if is_bg[idx]:
            continue
        o3 = idx * 3
        o4 = idx * 4
        r, g, b = raw[o3], raw[o3 + 1], raw[o3 + 2]
        ex = ex_arr[idx]
        d = dist[idx]

        a = 255
        if d == 1:
            # Immediate 1px transition ring next to transparent BG
            if ex >= 54:
                a = 0
            elif ex > 8:
                a = clamp_byte(255.0 * (54.0 - ex) / 46.0)
            else:
                # Subtle 1px AA softening for JPEG crisp edges
                a = 228
        elif d == 2:
            if ex >= 58:
                a = 0
            elif ex > 16:
                a = clamp_byte(255.0 * (58.0 - ex) / 42.0)
        elif d <= 5 and ex > 28:
            # Soft outer glow mist (e.g. red beacon / cyan pod / white exhaust over chroma BG)
            a = clamp_byte(255.0 * max(0.0, (62.0 - ex) / 34.0))

        if a < 10:
            continue

        # Exact chroma unmixing for semi-transparent edge/glow pixels
        if a < 245:
            af = a / 255.0
            inv = 1.0 - af
            ur = (r - inv * bg_r) / af
            ug = (g - inv * bg_g) / af
            ub = (b - inv * bg_b) / af
            r = clamp_byte(ur)
            g = clamp_byte(ug)
            b = clamp_byte(ub)

        # Hue-preserving orthogonal despill STRICTLY within outer_despill_radius (or everywhere when craft has 0 key hue!)
        if despill_everywhere or d <= outer_despill_radius or a < 248:
            if is_green:
                m = r if r > b else b
                if g > m:
                    g = m
            else:
                # Hue-preserving magenta despill: keeps RED glows red & CYAN glows cyan with ex <= 0!
                if r >= b:
                    if b > g:
                        b = g
                else:
                    if r > g:
                        r = g

        out[o4] = r
        out[o4 + 1] = g
        out[o4 + 2] = b
        out[o4 + 3] = a

    # Pass 5: Remove tiny stray JPEG noise specks (< min_island_px)
    if min_island_px > 1:
        visited = bytearray(n)
        for idx in range(n):
            if out[idx * 4 + 3] == 0 or visited[idx]:
                continue
            comp: List[int] = [idx]
            visited[idx] = 1
            head = 0
            while head < len(comp):
                cur = comp[head]
                head += 1
                cx = cur % w
                cy = cur // w
                if cx > 0 and not visited[cur - 1] and out[(cur - 1) * 4 + 3] > 0:
                    visited[cur - 1] = 1
                    comp.append(cur - 1)
                if cx + 1 < w and not visited[cur + 1] and out[(cur + 1) * 4 + 3] > 0:
                    visited[cur + 1] = 1
                    comp.append(cur + 1)
                if cy > 0 and not visited[cur - w] and out[(cur - w) * 4 + 3] > 0:
                    visited[cur - w] = 1
                    comp.append(cur - w)
                if cy + 1 < h and not visited[cur + w] and out[(cur + w) * 4 + 3] > 0:
                    visited[cur + w] = 1
                    comp.append(cur + w)
            if len(comp) < min_island_px:
                for p in comp:
                    out[p * 4 + 3] = 0

    # Pass 6: Final 5x5 solid-core color pull on thin semi-transparent edges (kills any dark/pink 1px crust)
    snap = bytes(out)
    for y in range(h):
        row = y * w
        y0 = 0 if y < 2 else y - 2
        y1 = h - 1 if y + 2 >= h else y + 2
        for x in range(w):
            idx = row + x
            o4 = idx * 4
            a = snap[o4 + 3]
            if a == 0 or a >= 240:
                continue
            x0 = 0 if x < 2 else x - 2
            x1 = w - 1 if x + 2 >= w else x + 2
            sr = sg = sb = cnt = 0
            for ny in range(y0, y1 + 1):
                nrow = ny * w
                for nx in range(x0, x1 + 1):
                    no = (nrow + nx) * 4
                    if snap[no + 3] >= 245:
                        sr += snap[no]
                        sg += snap[no + 1]
                        sb += snap[no + 2]
                        cnt += 1
            if cnt > 0:
                r = clamp_byte(0.75 * (sr / cnt) + 0.25 * snap[o4])
                g = clamp_byte(0.75 * (sg / cnt) + 0.25 * snap[o4 + 1])
                b = clamp_byte(0.75 * (sb / cnt) + 0.25 * snap[o4 + 2])
                if is_green:
                    m = r if r > b else b
                    if g > m:
                        g = m
                else:
                    if r >= b:
                        if b > g:
                            b = g
                    else:
                        if r > g:
                            r = g
                out[o4] = r
                out[o4 + 1] = g
                out[o4 + 2] = b

    return Image.frombytes("RGBA", (w, h), bytes(out))


def feather_left_edge(im: Image.Image, feather_px: int = 24) -> Image.Image:
    """Smoothly cosine-feather leftmost `feather_px` of a matted sprite's non-transparent bbox (for Nightshade F4 plume!)."""
    a_band = im.getchannel("A")
    bbox = a_band.point(lambda v: 255 if v > 8 else 0).getbbox()
    if bbox is None:
        return im
    w, h = im.size
    buf = bytearray(im.tobytes())
    x_start = bbox[0]
    for y in range(bbox[1], bbox[3]):
        row = y * w
        for x in range(x_start, min(w, x_start + feather_px)):
            o = (row + x) * 4
            a = buf[o + 3]
            if a == 0:
                continue
            t = (x - x_start) / float(max(1, feather_px))
            # Smooth raised-cosine fade from 0.0 -> 1.0
            gain = 0.5 - 0.5 * math.cos(math.pi * t)
            na = clamp_byte(a * gain)
            buf[o + 3] = 0 if na < 8 else na
    return Image.frombytes("RGBA", (w, h), bytes(buf))


def post_resize_edge_despill(im: Image.Image, chroma_key: str) -> Image.Image:
    """
    Guarantees 0 residual chroma fringe on semi-transparent edges AND the adjacent 2px opaque rim
    after LANCZOS downsampling so alpha_edge_bleed + WebP YUV420 never reconstruct pink/green crust!
    """
    w, h = im.size
    buf = bytearray(im.tobytes())
    n = w * h
    is_green = chroma_key == "green"

    # Mark pixels within 2px of any non-fully-opaque pixel (never touches Dale's deep interior goggles!)
    near_edge = bytearray(n)
    for i in range(n):
        if buf[i * 4 + 3] < 248:
            near_edge[i] = 1
    for _ in range(2):
        nxt = bytearray(near_edge)
        for y in range(h):
            row = y * w
            for x in range(w):
                idx = row + x
                if near_edge[idx]:
                    continue
                if (
                    (x > 0 and near_edge[idx - 1])
                    or (x + 1 < w and near_edge[idx + 1])
                    or (y > 0 and near_edge[idx - w])
                    or (y + 1 < h and near_edge[idx + w])
                ):
                    nxt[idx] = 1
        near_edge = nxt

    for idx in range(n):
        if not near_edge[idx]:
            continue
        o = idx * 4
        if buf[o + 3] == 0:
            continue
        a_cur = buf[o + 3]
        cushion = 4 if a_cur < 180 else 0
        r, g, b = buf[o], buf[o + 1], buf[o + 2]
        if is_green:
            m = r if r > b else b
            lim = max(0, m - cushion)
            if g > lim:
                buf[o + 1] = lim
        else:
            lim = max(0, g - cushion)
            if r >= b:
                if b > lim:
                    buf[o + 2] = lim
            else:
                if r > lim:
                    buf[o] = lim
    return Image.frombytes("RGBA", (w, h), bytes(buf))


def get_solid_bbox(im: Image.Image, alpha_thresh: int = 16) -> Tuple[int, int, int, int]:
    bbox = im.getchannel("A").point(lambda a: 255 if a > alpha_thresh else 0).getbbox()
    if bbox is None:
        raise ValueError("Empty transparent cell after matting!")
    return bbox


def measure_opaque_centroid(im: Image.Image, alpha_thresh: int = 200) -> Tuple[float, float]:
    """Measure opaque hull center-of-mass (cx, cy) in matted image coordinates."""
    w, h = im.size
    a = im.getchannel("A").tobytes()
    sx = sy = cnt = 0
    for y in range(h):
        row = y * w
        for x in range(w):
            if a[row + x] >= alpha_thresh:
                sx += x
                sy += y
                cnt += 1
    if cnt == 0:
        bx0, by0, bx1, by1 = get_solid_bbox(im, alpha_thresh=16)
        return (bx0 + bx1) * 0.5, (by0 + by1) * 0.5
    return sx / float(cnt), sy / float(cnt)


def place_in_cell(
    matted: Image.Image,
    cell_w: int,
    cell_h: int,
    chroma_key: str,
    pad_x: int = 12,
    pad_y: int = 10,
    fixed_scale: Optional[float] = None,
    align_bottom_y: Optional[int] = None,
    center_x_override: Optional[float] = None,
    target_center_x: Optional[float] = None,
    center_y_override: Optional[float] = None,
    target_center_y: Optional[float] = None,
) -> Image.Image:
    """Crop tightly, resize cleanly with premultiply_resize, place with strict gutter & baseline/anchor alignment, despill + bleed."""
    bbox = get_solid_bbox(matted, alpha_thresh=16)
    cropped = matted.crop(bbox)
    cw, ch = cropped.size

    avail_w = cell_w - 2 * pad_x
    if align_bottom_y is not None:
        avail_h = align_bottom_y - pad_y
    else:
        avail_h = cell_h - 2 * pad_y

    fit_scale = min(avail_w / float(cw), avail_h / float(ch))
    scale = min(fixed_scale, fit_scale) if fixed_scale is not None else fit_scale
    fit_w = max(1, int(round(cw * scale)))
    fit_h = max(1, int(round(ch * scale)))

    resized = premultiply_resize(cropped, fit_w, fit_h)
    resized = post_resize_edge_despill(resized, chroma_key)

    if center_x_override is not None:
        tcx = (cell_w * 0.5) if target_center_x is None else target_center_x
        paste_x = int(round(tcx - (center_x_override - bbox[0]) * scale))
        paste_x = max(pad_x, min(cell_w - pad_x - fit_w, paste_x))
    else:
        paste_x = (cell_w - fit_w) // 2

    if align_bottom_y is not None:
        paste_y = align_bottom_y - fit_h
        paste_y = max(pad_y, min(cell_h - 8 - fit_h, paste_y))
    elif center_y_override is not None:
        tcy = (cell_h * 0.5) if target_center_y is None else target_center_y
        paste_y = int(round(tcy - (center_y_override - bbox[1]) * scale))
        paste_y = max(pad_y, min(cell_h - pad_y - fit_h, paste_y))
    else:
        paste_y = (cell_h - fit_h) // 2

    cell = Image.new("RGBA", (cell_w, cell_h), (0, 0, 0, 0))
    cell.paste(resized, (paste_x, paste_y))
    bled = alpha_edge_bleed(cell, passes=6)
    # Despill A==0 bleed pixels & semi-transparent outer edge pixels w/ 6-unit YUV420 safety cushion!
    bbuf = bytearray(bled.tobytes())
    is_g = chroma_key == "green"
    for i in range(0, len(bbuf), 4):
        a = bbuf[i + 3]
        if a < 180:  # includes A==0 bleed zone & semi-transparent outer AA (never touches opaque interior/goggles!)
            r, g, b = bbuf[i], bbuf[i + 1], bbuf[i + 2]
            if is_g:
                m = r if r > b else b
                lim = max(0, m - 6)
                if g > lim:
                    bbuf[i + 1] = lim
            else:
                # Neutralize dark-shadow magenta-unmix blue spikes (e.g. (7,6,93) -> (7,6,7)) so YUV420 2x2 blocks stay neutral!
                if a < 64 and g < 40 and b > max(r, g) + 18:
                    b = max(r, g)
                    bbuf[i + 2] = b
                lim = max(0, g - 6)
                if r >= b:
                    if b > lim:
                        bbuf[i + 2] = lim
                else:
                    if r > lim:
                        bbuf[i] = lim
    return Image.frombytes("RGBA", (cell_w, cell_h), bytes(bbuf))


def measure_lower_centroid_x(im: Image.Image, lower_frac: float = 0.25) -> float:
    """Measure horizontal center of the bottom `lower_frac` (e.g. tripod feet of Radio Dish) in raw cell coords."""
    bbox = get_solid_bbox(im, alpha_thresh=32)
    w, h = im.size
    a = im.getchannel("A").tobytes()
    y_start = int(bbox[3] - max(4, (bbox[3] - bbox[1]) * lower_frac))
    sx = cnt = 0
    for y in range(y_start, bbox[3]):
        row = y * w
        for x in range(bbox[0], bbox[2]):
            if a[row + x] >= 128:
                sx += x
                cnt += 1
    return (sx / cnt) if cnt > 0 else ((bbox[0] + bbox[2]) * 0.5)


def measure_cell_qa(im: Image.Image, chroma_key: str) -> Dict[str, float]:
    """Validate single cell or single asset for zero chroma fringe, >=8px margin, and clean alpha."""
    w, h = im.size
    a_band = im.getchannel("A")
    bbox = a_band.point(lambda v: 255 if v > 8 else 0).getbbox()
    if bbox is None:
        return {"min_margin": 0.0, "max_fringe": 255.0, "trans_pct": 100.0, "bottom_y": 0.0}
    min_mrg = min(bbox[0], bbox[1], w - bbox[2], h - bbox[3])
    raw = im.tobytes()
    is_green = chroma_key == "green"
    max_fr = -255
    trans = 0
    for i in range(0, len(raw), 4):
        a = raw[i + 3]
        if a <= 8:
            trans += 1
            continue
        if a < 245:
            r, g, b = raw[i], raw[i + 1], raw[i + 2]
            ex = (g - max(r, b)) if is_green else (min(r, b) - g)
            if ex > max_fr:
                max_fr = ex
    return {
        "min_margin": float(min_mrg),
        "max_fringe": float(max_fr if max_fr > -255 else 0),
        "trans_pct": 100.0 * trans / (w * h),
        "bottom_y": float(bbox[3]),
        "left_x": float(bbox[0]),
        "right_x": float(bbox[2]),
    }


def save_webp(im: Image.Image, path: Path) -> float:
    path.parent.mkdir(parents=True, exist_ok=True)
    im.save(path, format="WEBP", quality=WEBP_QUALITY_V7, method=WEBP_METHOD, exact=True)
    return path.stat().st_size / 1024.0


def slice_raw_grid(raw_path: Path, cols: int, rows: int) -> List[Image.Image]:
    im = Image.open(raw_path).convert("RGB")
    w, h = im.size
    cw, ch = w // cols, h // rows
    cells: List[Image.Image] = []
    for r in range(rows):
        for c in range(cols):
            cells.append(im.crop((c * cw, r * ch, (c + 1) * cw, (r + 1) * ch)))
    return cells


def assemble_sheet(cells: Sequence[Image.Image], cols: int, rows: int) -> Image.Image:
    cw, ch = cells[0].size
    sheet = Image.new("RGBA", (cw * cols, ch * rows), (0, 0, 0, 0))
    for idx, cell in enumerate(cells):
        c = idx % cols
        r = idx // cols
        sheet.paste(cell, (c * cw, r * ch))
    return sheet


def pack_uniform_grid_sheet(
    sheet_key: str,
    raw_filename: str,
    cols: int,
    rows: int,
    cell_w: int,
    cell_h: int,
    chroma_key: str,
    pad_x: int = 12,
    pad_y: int = 10,
    flip_indices: Sequence[int] = (),
    feather_left_indices: Sequence[int] = (),
    uniform_scale_indices: Optional[Sequence[int]] = None,
    bottom_lock_indices: Sequence[int] = (),
    bottom_lock_y: Optional[int] = None,
    align_lower_centroid: bool = False,
    align_mass_center: Optional[Tuple[int, int]] = None,
    interior_hole_thresh: int = 120,
    min_island_px: int = 16,
    per_frame_min_island: Optional[Dict[int, int]] = None,
    outer_despill_radius: int = 4,
    despill_all_pixels: bool = False,
    exports: Sequence[Tuple[int, str, Optional[Tuple[int, int]]]] = (),
) -> Tuple[Image.Image, List[Image.Image], Dict[str, float]]:
    """
    Pack a full multi-frame Nano Banana 3D sprite sheet + single-frame F0/Hero exports.
    `exports`: list of (frame_idx, out_key, optional_resize_dim_or_None).
    """
    raw_path = RAW_ROOT / raw_filename
    if not raw_path.exists():
        raise FileNotFoundError(f"Missing Nano Banana raw sheet: {raw_path}")

    raw_cells = slice_raw_grid(raw_path, cols, rows)
    matted_cells: List[Image.Image] = []
    for idx, rc in enumerate(raw_cells):
        m = matte_cell_rgba(
            rc,
            chroma_key=chroma_key,
            interior_hole_thresh=interior_hole_thresh,
            min_island_px=(per_frame_min_island.get(idx, min_island_px) if per_frame_min_island else min_island_px),
            outer_despill_radius=outer_despill_radius,
            despill_all_pixels=despill_all_pixels,
        )
        if idx in flip_indices:
            m = m.transpose(Image.Transpose.FLIP_LEFT_RIGHT)
        if idx in feather_left_indices:
            m = feather_left_edge(m, feather_px=26)
        matted_cells.append(m)

    mass_centers: Optional[List[Tuple[float, float]]] = None
    if align_mass_center is not None:
        mass_centers = [measure_opaque_centroid(m, alpha_thresh=200) for m in matted_cells]

    # Compute uniform scale across `uniform_scale_indices` (if provided) so hull/character size never jumps!
    shared_scale: Optional[float] = None
    if uniform_scale_indices:
        scales: List[float] = []
        for idx in uniform_scale_indices:
            bx0, by0, bx1, by1 = get_solid_bbox(matted_cells[idx], alpha_thresh=16)
            cw_s, ch_s = bx1 - bx0, by1 - by0
            aw = cell_w - 2 * pad_x
            ah = (bottom_lock_y - pad_y) if (idx in bottom_lock_indices and bottom_lock_y is not None) else (cell_h - 2 * pad_y)
            sc_i = min(aw / float(cw_s), ah / float(ch_s))
            if align_mass_center is not None and mass_centers is not None:
                tcx, tcy = align_mass_center
                mcx, mcy = mass_centers[idx]
                dl = max(1.0, mcx - bx0)
                dr = max(1.0, bx1 - mcx)
                dt_y = max(1.0, mcy - by0)
                db_y = max(1.0, by1 - mcy)
                sc_i = min(
                    sc_i,
                    (tcx - pad_x) / dl,
                    (cell_w - pad_x - tcx) / dr,
                    (tcy - pad_y) / dt_y,
                    (cell_h - pad_y - tcy) / db_y,
                )
            scales.append(sc_i)
        shared_scale = min(scales)

    packed_cells: List[Image.Image] = []
    worst_mrg = 999.0
    worst_fringe = 0.0
    for idx, m in enumerate(matted_cells):
        sc = shared_scale if (uniform_scale_indices and idx in uniform_scale_indices) else None
        bl_y = bottom_lock_y if (idx in bottom_lock_indices) else None
        cx_ov: Optional[float] = None
        tcx_ov: Optional[float] = None
        cy_ov: Optional[float] = None
        tcy_ov: Optional[float] = None
        if align_lower_centroid:
            cx_ov = measure_lower_centroid_x(m, lower_frac=0.28)
        elif align_mass_center is not None and mass_centers is not None:
            cx_ov, cy_ov = mass_centers[idx]
            tcx_ov, tcy_ov = float(align_mass_center[0]), float(align_mass_center[1])
        pc = place_in_cell(
            m,
            cell_w=cell_w,
            cell_h=cell_h,
            chroma_key=chroma_key,
            pad_x=pad_x,
            pad_y=pad_y,
            fixed_scale=sc,
            align_bottom_y=bl_y,
            center_x_override=cx_ov,
            target_center_x=tcx_ov,
            center_y_override=cy_ov,
            target_center_y=tcy_ov,
        )
        qa = measure_cell_qa(pc, chroma_key)
        worst_mrg = min(worst_mrg, qa["min_margin"])
        worst_fringe = max(worst_fringe, qa["max_fringe"])
        packed_cells.append(pc)

    sheet = assemble_sheet(packed_cells, cols, rows)
    sheet_path = PACKED_DIR / f"{sheet_key}.webp"
    size_kb = save_webp(sheet, sheet_path)

    # Verify post-WebP decode fringe across all cells
    decoded = Image.open(sheet_path).convert("RGBA")
    post_worst_fr = 0.0
    post_worst_mrg = 999.0
    for idx in range(cols * rows):
        c = idx % cols
        r = idx // cols
        sub = decoded.crop((c * cell_w, r * cell_h, (c + 1) * cell_w, (r + 1) * cell_h))
        qa = measure_cell_qa(sub, chroma_key)
        post_worst_fr = max(post_worst_fr, qa["max_fringe"])
        post_worst_mrg = min(post_worst_mrg, qa["min_margin"])

    # Export F0 / single fallback WebPs
    export_sizes: Dict[str, float] = {}
    for f_idx, out_key, target_dim in exports:
        if target_dim is None:
            out_im = packed_cells[f_idx]
        else:
            tw, th = target_dim
            # Re-place cleanly from high-res matted frame into target_dim (e.g. F7 -> 512x512 ship6_hangar_icon!)
            out_im = place_in_cell(
                matted_cells[f_idx],
                cell_w=tw,
                cell_h=th,
                chroma_key=chroma_key,
                pad_x=24 if tw >= 512 else 12,
                pad_y=24 if th >= 512 else 10,
            )
        ekb = save_webp(out_im, PACKED_DIR / f"{out_key}.webp")
        export_sizes[out_key] = ekb

    metrics = {
        "size_kb": size_kb,
        "min_margin": post_worst_mrg,
        "max_fringe": post_worst_fr,
        "w": float(sheet.size[0]),
        "h": float(sheet.size[1]),
        "export_kb_sum": sum(export_sizes.values()),
    }
    return sheet, packed_cells, metrics


def pack_radio_shack_pair() -> Tuple[Image.Image, Image.Image, Dict[str, float]]:
    """
    Pack #10: Paranoia Radio Shack Intact & Ruin (512x256 each) with 100% locked identical
    width and bottom sandbag baseline y=248 (0.00px horizontal or vertical jump on collapse!).
    """
    raw_path = RAW_ROOT / "radio_shack_sprite_sheet_1796728965979.jpg"
    raw_cells = slice_raw_grid(raw_path, cols=1, rows=2)
    m_intact = matte_cell_rgba(raw_cells[0], "magenta", interior_hole_thresh=115, min_island_px=12)
    m_ruin = matte_cell_rgba(raw_cells[1], "magenta", interior_hole_thresh=115, min_island_px=12)

    bi = get_solid_bbox(m_intact, alpha_thresh=16)
    br = get_solid_bbox(m_ruin, alpha_thresh=16)
    wi, hi = bi[2] - bi[0], bi[3] - bi[1]
    wr, hr = br[2] - br[0], br[3] - br[1]

    # Use ONE IDENTICAL scale across Intact & Ruin so sandbag base width matches 1:1 (0px shift!)
    target_w, target_h = 512, 256
    base_y = 248
    pad_x = 12
    pad_top = 10
    avail_w = target_w - 2 * pad_x
    avail_h = base_y - pad_top
    shared_scale = min(avail_w / float(max(wi, wr)), avail_h / float(max(hi, hr)))

    shack_im = place_in_cell(
        m_intact,
        cell_w=target_w,
        cell_h=target_h,
        chroma_key="magenta",
        pad_x=pad_x,
        pad_y=pad_top,
        fixed_scale=shared_scale,
        align_bottom_y=base_y,
    )
    ruin_im = place_in_cell(
        m_ruin,
        cell_w=target_w,
        cell_h=target_h,
        chroma_key="magenta",
        pad_x=pad_x,
        pad_y=pad_top,
        fixed_scale=shared_scale,
        align_bottom_y=base_y,
    )

    kb_intact = save_webp(shack_im, PACKED_DIR / "bldg_radio_shack.webp")
    kb_ruin = save_webp(ruin_im, PACKED_DIR / "bldg_radio_shack_ruin.webp")

    qi = measure_cell_qa(Image.open(PACKED_DIR / "bldg_radio_shack.webp").convert("RGBA"), "magenta")
    qr = measure_cell_qa(Image.open(PACKED_DIR / "bldg_radio_shack_ruin.webp").convert("RGBA"), "magenta")
    metrics = {
        "intact_kb": kb_intact,
        "ruin_kb": kb_ruin,
        "intact_bottom": qi["bottom_y"],
        "ruin_bottom": qr["bottom_y"],
        "intact_lr": (qi["left_x"], qi["right_x"]),
        "ruin_lr": (qr["left_x"], qr["right_x"]),
        "max_fringe": max(qi["max_fringe"], qr["max_fringe"]),
        "min_margin": min(qi["min_margin"], qr["min_margin"]),
    }
    return shack_im, ruin_im, metrics


def measure_claw_wrist_orb(im: Image.Image, y_limit_frac: float = 0.28) -> Tuple[float, float]:
    """Measure exact center (cx, cy) of the top wrist-hub glowing turquoise socket orb."""
    w, h = im.size
    raw = im.tobytes()
    y_max = max(1, int(h * y_limit_frac))
    sx = sy = cnt = 0
    for y in range(y_max):
        row = y * w
        for x in range(w):
            o = (row + x) * 4
            r, g, b, a = raw[o], raw[o + 1], raw[o + 2], raw[o + 3]
            if a >= 220 and g >= 175 and b >= 175 and r < 145:
                sx += x
                sy += y
                cnt += 1
    if cnt == 0:
        bx0, by0, bx1, by1 = get_solid_bbox(im, alpha_thresh=16)
        return (bx0 + bx1) * 0.5, by0 + (by1 - by0) * 0.10
    return sx / float(cnt), sy / float(cnt)


def verify_claw_orbs_intact(im: Image.Image) -> Tuple[int, float]:
    """Programmatic check that all glowing turquoise joint orbs stay ~100% opaque."""
    raw = im.tobytes()
    opaque_cyan = 0
    semi_cyan = 0
    for i in range(0, len(raw), 4):
        r, g, b, a = raw[i], raw[i + 1], raw[i + 2], raw[i + 3]
        if g >= 175 and b >= 175 and r < 145:
            if a >= 245:
                opaque_cyan += 1
            elif a > 8:
                semi_cyan += 1
    pct = 100.0 * opaque_cyan / max(1, opaque_cyan + semi_cyan)
    return opaque_cyan, pct


def pack_ship6_claw_pair() -> Tuple[Image.Image, Image.Image, Dict[str, object]]:
    """
    Pack v8 Ship #6 SOLARIS-0 Matching 3D Articulated Claw Pair (2x1 left=OPEN, right=CLOSED)
    into `ship6_claw_open.webp` & `ship6_claw_closed.webp` (256x256 POT each):
      - Identical uniform scale across OPEN & CLOSED
      - Top wrist-hub turquoise socket orb locked identically at (128, 34) -> 0.0px clamp jitter!
      - All 4 interior magenta loops between golden hydraulic pipes cleanly punched (alpha=0)
      - All 5 glowing turquoise joint orbs preserved 100% opaque
    """
    raw_path = RAW_ROOT / "ship6_claw_v8_pair_1796735191658.jpg"
    if not raw_path.exists():
        raise FileNotFoundError(f"Missing v8 Ship #6 claw pair sheet: {raw_path}")

    raw_cells = slice_raw_grid(raw_path, cols=2, rows=1)
    m_open = matte_cell_rgba(
        raw_cells[0], "magenta", interior_hole_thresh=110, min_island_px=16, despill_all_pixels=True
    )
    m_closed = matte_cell_rgba(
        raw_cells[1], "magenta", interior_hole_thresh=110, min_island_px=16, despill_all_pixels=True
    )

    bo = get_solid_bbox(m_open, alpha_thresh=16)
    bc = get_solid_bbox(m_closed, alpha_thresh=16)
    oo_x, oo_y = measure_claw_wrist_orb(m_open)
    oc_x, oc_y = measure_claw_wrist_orb(m_closed)

    target_w, target_h = 256, 256
    target_orb_x, target_orb_y = 128.0, 34.0
    pad_x, pad_y = 10, 10

    # Shared uniform scale across BOTH OPEN & CLOSED that guarantees >=10px margin on all 4 sides
    # while placing the top wrist-hub socket orb dead-center at (128.0, 34.0)!
    scales = []
    for bb, (ox, oy) in ((bo, (oo_x, oo_y)), (bc, (oc_x, oc_y))):
        scales.append((target_orb_x - pad_x) / max(1.0, ox - bb[0]))
        scales.append((target_w - pad_x - target_orb_x) / max(1.0, bb[2] - ox))
        scales.append((target_orb_y - pad_y) / max(1.0, oy - bb[1]))
        scales.append((target_h - pad_y - target_orb_y) / max(1.0, bb[3] - oy))
    shared_scale = min(scales)

    open_im = place_in_cell(
        m_open,
        cell_w=target_w,
        cell_h=target_h,
        chroma_key="magenta",
        pad_x=pad_x,
        pad_y=pad_y,
        fixed_scale=shared_scale,
        center_x_override=oo_x,
        target_center_x=target_orb_x,
        center_y_override=oo_y,
        target_center_y=target_orb_y,
    )
    closed_im = place_in_cell(
        m_closed,
        cell_w=target_w,
        cell_h=target_h,
        chroma_key="magenta",
        pad_x=pad_x,
        pad_y=pad_y,
        fixed_scale=shared_scale,
        center_x_override=oc_x,
        target_center_x=target_orb_x,
        center_y_override=oc_y,
        target_center_y=target_orb_y,
    )

    kb_open = save_webp(open_im, PACKED_DIR / "ship6_claw_open.webp")
    kb_closed = save_webp(closed_im, PACKED_DIR / "ship6_claw_closed.webp")

    dec_open = Image.open(PACKED_DIR / "ship6_claw_open.webp").convert("RGBA")
    dec_closed = Image.open(PACKED_DIR / "ship6_claw_closed.webp").convert("RGBA")
    qo = measure_cell_qa(dec_open, "magenta")
    qc = measure_cell_qa(dec_closed, "magenta")
    post_oo = measure_claw_wrist_orb(dec_open)
    post_oc = measure_claw_wrist_orb(dec_closed)
    orbs_open = verify_claw_orbs_intact(dec_open)
    orbs_closed = verify_claw_orbs_intact(dec_closed)

    # Verify interior hydraulic pipe loop centers are transparent (alpha == 0)
    # In raw OPEN (688x768), the 4 interior hole centers were ~(186,227), (504,227), (230,388), (462,388)
    # Map them into packed 256x256 coords via exact shared_scale & anchor!
    loop_alphas = []
    for raw_x, raw_y in ((186.0, 227.0), (504.0, 227.0), (230.0, 388.0), (462.0, 388.0)):
        px = int(round(target_orb_x + (raw_x - oo_x) * shared_scale))
        py = int(round(target_orb_y + (raw_y - oo_y) * shared_scale))
        if 0 <= px < target_w and 0 <= py < target_h:
            loop_alphas.append(dec_open.getpixel((px, py))[3])

    metrics: Dict[str, object] = {
        "open_kb": kb_open,
        "closed_kb": kb_closed,
        "min_margin": min(qo["min_margin"], qc["min_margin"]),
        "max_fringe": max(qo["max_fringe"], qc["max_fringe"]),
        "open_socket": (round(post_oo[0], 2), round(post_oo[1], 2)),
        "closed_socket": (round(post_oc[0], 2), round(post_oc[1], 2)),
        "socket_delta_px": round(math.hypot(post_oo[0] - post_oc[0], post_oo[1] - post_oc[1]), 2),
        "orbs_open": orbs_open,
        "orbs_closed": orbs_closed,
        "loop_max_alpha": max(loop_alphas) if loop_alphas else 255,
    }
    return dec_open, dec_closed, metrics


def verify_dale_goggles_intact() -> Tuple[int, float]:
    """Programmatic check that Dale's interior glowing emerald goggles stay 100% opaque across all 8 frames!"""
    im = Image.open(PACKED_DIR / "npc_dale_sheet.webp").convert("RGBA")
    raw = im.tobytes()
    opaque_emerald = 0
    semi_emerald = 0
    for i in range(0, len(raw), 4):
        r, g, b, a = raw[i], raw[i + 1], raw[i + 2], raw[i + 3]
        if (g - max(r, b)) >= 35 and g >= 110:
            if a >= 245:
                opaque_emerald += 1
            elif a > 8:
                semi_emerald += 1
    pct = 100.0 * opaque_emerald / max(1, opaque_emerald + semi_emerald)
    return opaque_emerald, pct


def draw_checkerboard(draw: ImageDraw.ImageDraw, x0: int, y0: int, x1: int, y1: int, sz: int = 16) -> None:
    for cy in range(y0, y1, sz):
        for cx in range(x0, x1, sz):
            even = (((cx - x0) // sz) + ((cy - y0) // sz)) % 2 == 0
            c = (32, 40, 52) if even else (20, 26, 36)
            draw.rectangle([cx, cy, min(x1, cx + sz), min(y1, cy + sz)], fill=c)


def build_v7_qa_board(
    sheet_previews: List[Tuple[str, Path, str]],
    dale_stats: Tuple[int, float],
    shack_metrics: Dict[str, float],
    total_41_kb: float,
) -> None:
    """
    Generate comprehensive `BOARD_REBORN_V7_3D_SHEETS.png` (all 11 packed 3D sheets/assets on
    BOTH Nevada Day Sky & Dark Checkerboard + 2x Zoomed Spot-Checks of Dale Goggles, Nightshade F4 Plume,
    Valkyrie F6 Flip, Shack/Ruin Baseline Lock, Dish Tripod Lock, and SOLARIS-0 Hangar Hero!).
    """
    board_w = 1440
    header_h = 68
    row_h = 264
    sec1_h = row_h * len(sheet_previews)
    sec2_h = 460
    board_h = header_h + sec1_h + sec2_h + 44

    board = Image.new("RGB", (board_w, board_h), (12, 16, 24))
    draw = ImageDraw.Draw(board)
    col_w = (board_w - 60) // 2
    rx0 = 40 + col_w

    # Header
    draw.rectangle([0, 0, board_w, header_h], fill=(16, 24, 36))
    draw.text((20, 14), f"GRABATRON: REBORN v7 - 11 NANO BANANA PRE-RENDERED 3D SPRITE SHEETS QA BOARD (41/41 ASSETS | {total_41_kb:.1f} KB)", fill=(255, 224, 130))
    draw.text((20, 38), "SEC 1: ALL 11 PACKED 3D SHEETS ON DAY SKY (#6FAEE0) vs DARK CHECKERBOARD  |  SEC 2: 2X CRITICAL SPOT-CHECKS (GOGGLES / PLUME / FLIPS / BASELINES)", fill=(165, 225, 245))

    # --- SECTION 1: All 11 Packed Sheets/Assets ---
    y_cur = header_h
    for title, path, meta in sheet_previews:
        draw.rectangle([20, y_cur, 20 + col_w, y_cur + row_h - 4], fill=DAY_SKY_RGB)
        draw_checkerboard(draw, rx0, y_cur, rx0 + col_w, y_cur + row_h - 4, sz=16)
        draw.rectangle([20, y_cur, board_w - 20, y_cur + 22], fill=(10, 16, 26))
        draw.text((28, y_cur + 5), f"{title}   |   {meta}", fill=(230, 244, 255))

        if path.exists():
            im = Image.open(path).convert("RGBA")
            max_w = col_w - 24
            max_h = row_h - 36
            sc = min(max_w / im.size[0], max_h / im.size[1])
            pw, ph = max(1, int(round(im.size[0] * sc))), max(1, int(round(im.size[1] * sc)))
            prev = im.resize((pw, ph), Image.Resampling.LANCZOS)
            py = y_cur + 24 + (max_h - ph) // 2
            board.paste(prev, (20 + (col_w - pw) // 2, py), prev)
            board.paste(prev, (rx0 + (col_w - pw) // 2, py), prev)
        y_cur += row_h

    # --- SECTION 2: 2X Critical Spot-Checks ---
    s2_y0 = y_cur + 12
    draw.rectangle([20, s2_y0, board_w - 20, s2_y0 + sec2_h], fill=NIGHT_SKY_RGB, outline=(57, 255, 136), width=2)
    draw.text((34, s2_y0 + 10), "SECTION 2: CRITICAL DETAIL SPOT-CHECKS (DALE EMERALD GOGGLES + FEET LOCK | NIGHTSHADE F1 FLIP & F4 PLUME | VALKYRIE F6 FLIP | SHACK/DISH BASELINES | SOLARIS F7)", fill=(255, 224, 130))

    # Box 1 (Top-Left): Radio Dale Goggles 2x Zoom + Foot Baseline Line (F0, F1, F2, F3, F7)
    b1x, b1y, b1w, b1h = 34, s2_y0 + 36, 444, 198
    draw_checkerboard(draw, b1x, b1y, b1x + b1w, b1y + b1h, sz=14)
    draw.rectangle([b1x, b1y, b1x + b1w, b1y + 20], fill=(12, 20, 30))
    draw.text((b1x + 8, b1y + 4), f"DALE GOGGLES (opaque={dale_stats[0]}px {dale_stats[1]:.1f}%) + FEET LOCK y=242", fill=(120, 255, 170))
    dale_sh = Image.open(PACKED_DIR / "npc_dale_sheet.webp").convert("RGBA")
    # 2x Zoom on F0 head/goggles
    f0 = dale_sh.crop((0, 0, 256, 256))
    head_zoom = f0.crop((56, 8, 200, 148)).resize((154, 150), Image.Resampling.LANCZOS)
    board.paste(head_zoom, (b1x + 8, b1y + 28), head_zoom)
    # Row of F0, F2, F7 aligned on green ground line
    g_line_y = b1y + 178
    draw.line([(b1x + 170, g_line_y), (b1x + b1w - 8, g_line_y)], fill=(57, 255, 136), width=2)
    for ii, fi in enumerate((0, 2, 7)):
        c, r = fi % 4, fi // 4
        cell = dale_sh.crop((c * 256, r * 256, (c + 1) * 256, (r + 1) * 256)).resize((92, 92), Image.Resampling.LANCZOS)
        # y=242/256 maps to 87px inside 92px
        board.paste(cell, (b1x + 166 + ii * 90, g_line_y - int(round(92 * 242 / 256.0))), cell)

    # Box 2 (Top-Mid): Nightshade F1 Flipped RIGHT + F4 Feathered Plume (on Dark Sky!)
    b2x, b2y, b2w, b2h = 494, s2_y0 + 36, 448, 198
    draw.rectangle([b2x, b2y, b2x + b2w, b2y + b2h], fill=(18, 24, 38), outline=(70, 95, 130))
    draw.rectangle([b2x, b2y, b2x + b2w, b2y + 20], fill=(12, 20, 30))
    draw.text((b2x + 8, b2y + 4), "NIGHTSHADE F1 (FLIPPED RIGHT)  |  F4 (FEATHERED PLUME)", fill=(165, 225, 255))
    ns_sh = Image.open(PACKED_DIR / "boss_nightshade_sheet.webp").convert("RGBA")
    ns_f1 = ns_sh.crop((512, 0, 1024, 256)).resize((210, 105), Image.Resampling.LANCZOS)
    ns_f4 = ns_sh.crop((0, 512, 512, 768)).resize((216, 108), Image.Resampling.LANCZOS)
    board.paste(ns_f1, (b2x + 8, b2y + 52), ns_f1)
    board.paste(ns_f4, (b2x + 224, b2y + 50), ns_f4)
    # Draw faint cyan border box around F4 to prove 0px hard left edge clip!
    draw.rectangle([b2x + 224, b2y + 50, b2x + 440, b2y + 158], outline=(60, 140, 180), width=1)

    # Box 3 (Top-Right): Valkyrie F6 Flipped RIGHT + F5 Wide-Open Bay
    b3x, b3y, b3w, b3h = 958, s2_y0 + 36, 448, 198
    draw.rectangle([b3x, b3y, b3x + b3w, b3y + b3h], fill=DAY_SKY_RGB, outline=(70, 95, 130))
    draw.rectangle([b3x, b3y, b3x + b3w, b3y + 20], fill=(12, 20, 30))
    draw.text((b3x + 8, b3y + 4), "VALKYRIE F6 (FLIPPED RIGHT)  |  F5 (BAY OPEN)", fill=(255, 224, 130))
    vk_sh = Image.open(PACKED_DIR / "boss_valkyrie_sheet.webp").convert("RGBA")
    vk_f6 = vk_sh.crop((0, 768, 512, 1024)).resize((212, 106), Image.Resampling.LANCZOS)
    vk_f5 = vk_sh.crop((512, 512, 1024, 768)).resize((212, 106), Image.Resampling.LANCZOS)
    board.paste(vk_f6, (b3x + 8, b3y + 52), vk_f6)
    board.paste(vk_f5, (b3x + 228, b3y + 52), vk_f5)

    # Box 4 (Bot-Left): Radio Shack Intact vs Ruin Locked y=248 Baseline Proof
    b4x, b4y, b4w, b4h = 34, s2_y0 + 248, 628, 198
    draw.rectangle([b4x, b4y, b4x + b4w, b4y + b4h], fill=DAY_SKY_RGB, outline=(70, 95, 130))
    draw.rectangle([b4x, b4y, b4x + b4w, b4y + 20], fill=(12, 20, 30))
    draw.text((b4x + 8, b4y + 4), f"RADIO SHACK INTACT vs RUIN LOCKED BASE y=248 (intact={shack_metrics['intact_bottom']:.0f}, ruin={shack_metrics['ruin_bottom']:.0f})", fill=(120, 255, 170))
    gy = b4y + 178
    draw.rectangle([b4x + 1, gy, b4x + b4w - 1, b4y + b4h - 1], fill=(96, 128, 66))
    sh_i = Image.open(PACKED_DIR / "bldg_radio_shack.webp").convert("RGBA").resize((296, 148), Image.Resampling.LANCZOS)
    sh_r = Image.open(PACKED_DIR / "bldg_radio_shack_ruin.webp").convert("RGBA").resize((296, 148), Image.Resampling.LANCZOS)
    sh_ty = gy - int(round(148 * 248.0 / 256.0))
    board.paste(sh_i, (b4x + 12, sh_ty), sh_i)
    board.paste(sh_r, (b4x + 320, sh_ty), sh_r)
    draw.line([(b4x + 6, gy), (b4x + b4w - 6, gy)], fill=(255, 255, 120), width=1)

    # Box 5 (Bot-Mid): Radio Dish 4-Frame Tripod Baseline Lock y=240
    b5x, b5y, b5w, b5h = 678, s2_y0 + 248, 434, 198
    draw_checkerboard(draw, b5x, b5y, b5x + b5w, b5y + b5h, sz=14)
    draw.rectangle([b5x, b5y, b5x + b5w, b5y + 20], fill=(12, 20, 30))
    draw.text((b5x + 8, b5y + 4), "RADIO DISH 4-FRAME TRIPOD FOOT LOCK (y=240)", fill=(255, 224, 130))
    d_line_y = b5y + 172
    draw.line([(b5x + 8, d_line_y), (b5x + b5w - 8, d_line_y)], fill=(57, 255, 136), width=2)
    dish_sh = Image.open(PACKED_DIR / "bldg_radio_dish_sheet.webp").convert("RGBA")
    for fi in range(4):
        c, r = fi % 2, fi // 2
        dc = dish_sh.crop((c * 256, r * 256, (c + 1) * 256, (r + 1) * 256)).resize((104, 104), Image.Resampling.LANCZOS)
        board.paste(dc, (b5x + 8 + fi * 105, d_line_y - int(round(104 * 240.0 / 256.0))), dc)

    # Box 6 (Bot-Right): SOLARIS-0 F7 3/4 Hangar Showcase (ship6_hangar_icon.webp)
    b6x, b6y, b6w, b6h = 1128, s2_y0 + 248, 278, 198
    draw_checkerboard(draw, b6x, b6y, b6x + b6w, b6y + b6h, sz=14)
    draw.rectangle([b6x, b6y, b6x + b6w, b6y + 20], fill=(12, 20, 30))
    draw.text((b6x + 8, b6y + 4), "SOLARIS-0 F7 HANGAR (512x512)", fill=(120, 245, 235))
    sol_h = Image.open(PACKED_DIR / "ship6_hangar_icon.webp").convert("RGBA").resize((168, 168), Image.Resampling.LANCZOS)
    board.paste(sol_h, (b6x + (b6w - 168) // 2, b6y + 24), sol_h)

    for bp in (BOARD_V7_ASSETS_PATH, BOARD_V7_DESIGN_PATH):
        bp.parent.mkdir(parents=True, exist_ok=True)
        board.save(bp, format="PNG", optimize=True)


def extract_vanilla_t1_t5_ships() -> List[Tuple[str, Optional[Image.Image]]]:
    """Extract crisp 4x HD front-on T1..T5 vanilla saucers directly from Grabatron APK `.idx` + HDPV textures."""
    apk_candidates = [
        SCRATCH_ROOT / "Grabatron_Reborn_v7.apk",
        SCRATCH_ROOT / "Grabatron_Reborn_v6.apk",
        SCRATCH_ROOT / "Grabatron_Reborn_v5.apk",
    ]
    apk_path = next((p for p in apk_candidates if p.exists()), None)
    specs = [
        ("T1 SCOUT", "saucer", "saucer-turn"),
        ("T2 MUSTAX", "sauceryellow", "saucer-yellow-turn"),
        ("T3 HORNET", "saucerpink", "saucer-pink-turn"),
        ("T4 TALONATOR", "powersaucer", "powersaucer-turn"),
        ("T5 XENOCLAW", "saucerblack", "saucer-black-turn"),
    ]
    if apk_path is None:
        return [(lbl, None) for lbl, _, _ in specs]

    results: List[Tuple[str, Optional[Image.Image]]] = []
    with zipfile.ZipFile(apk_path, "r") as zf:
        def load_tex(base: str, idx: int) -> Tuple[Image.Image, int, int]:
            data = zf.read(f"res/raw/{base}_{idx:02d}_16b.pvr")
            if data[:4] == b"HDPV":
                ow, oh, _ = struct.unpack(">iii", data[4:16])
                im = Image.open(io.BytesIO(data[16:])).convert("RGBA")
                return im, ow, oh
            im = Image.open(io.BytesIO(data)).convert("RGBA")
            return im, im.width, im.height

        for label, base, seq_name in specs:
            try:
                data = zf.read(f"res/raw/{base}.idx")
                off = 0
                _ver, = struct.unpack_from(">h", data, off); off += 2
                flags, = struct.unpack_from(">b", data, off); off += 1
                _files, entries = struct.unpack_from(">hh", data, off); off += 4
                entry = 0
                picked: Optional[Image.Image] = None
                while entry < entries:
                    frames, = struct.unpack_from(">h", data, off); off += 2
                    ulen, = struct.unpack_from(">H", data, off); off += 2
                    seq_lbl = data[off:off + ulen].decode("utf-8"); off += ulen
                    flist = []
                    for fi in range(frames):
                        sf, fidx = struct.unpack_from(">bb", data, off); off += 2
                        if sf & 4:
                            w, h = struct.unpack_from(">bb", data, off); off += 2; off += 6; x = y = 0
                        else:
                            x, y, w, h = struct.unpack_from(">hhhh", data, off); off += 8
                        if sf & 1:
                            off += 4
                        if sf & 2:
                            off += 4
                        if flags & 1:
                            off += 2
                        flist.append((fi, fidx, x, y, w, h))
                        entry += 1
                    if seq_lbl == seq_name:
                        tex_cache: Dict[int, Tuple[Image.Image, int, int]] = {}
                        best_diff = 1e18
                        for _, fidx, x, y, w, h in flist:
                            if fidx not in tex_cache:
                                tex_cache[fidx] = load_tex(base, fidx)
                            im, ow, oh = tex_cache[fidx]
                            sx, sy = im.width / float(ow), im.height / float(oh)
                            sub = im.crop((int(round(x * sx)), int(round(y * sy)), int(round((x + w) * sx)), int(round((y + h) * sy))))
                            bb = sub.getchannel("A").point(lambda v: 255 if v > 20 else 0).getbbox()
                            if not bb:
                                continue
                            cropped = sub.crop(bb)
                            c_small = cropped.resize((64, 36), Image.Resampling.BILINEAR)
                            c_flip = c_small.transpose(Image.Transpose.FLIP_LEFT_RIGHT)
                            b1, b2 = c_small.tobytes(), c_flip.tobytes()
                            diff = sum(abs(b1[k] - b2[k]) for k in range(0, len(b1), 4)) + sum(abs(b1[k + 3] - b2[k + 3]) for k in range(0, len(b1), 4))
                            if diff < best_diff:
                                best_diff = diff
                                picked = cropped
                results.append((label, picked))
            except Exception:
                results.append((label, None))
    return results


def build_v8_ship6_board(
    solaris_metrics: Dict[str, float],
    claw_metrics: Dict[str, object],
    total_41_kb: float,
) -> None:
    """
    Generate `BOARD_REBORN_V8_SHIP6.png` (+ design mirror):
      - Row 1: Vanilla T1..T5 + NEW T6 SOLARIS-0 (Solar Scarab Sovereign) side-by-side lineup
      - Row 2: All 8 packed frames F0..F7 on Day Sky & Night Sky + 2x F6 Overdrive edge-halo check
      - Row 3: Packed Open & Closed 3D Claws (wrist-socket crosshair) + Hull+Chain+Claw combined mockup on Day & Night skies + F7 Hangar
    """
    board_w = 1520
    header_h = 72
    row1_h = 248
    row2_h = 560
    row3_h = 390
    board_h = header_h + row1_h + row2_h + row3_h + 44

    board = Image.new("RGB", (board_w, board_h), (12, 16, 24))
    draw = ImageDraw.Draw(board)

    sol_sheet = Image.open(PACKED_DIR / "ship6_solaris_sheet.webp").convert("RGBA")
    sol_hull = Image.open(PACKED_DIR / "ship6_hull.webp").convert("RGBA")
    sol_hangar = Image.open(PACKED_DIR / "ship6_hangar_icon.webp").convert("RGBA")
    claw_open = Image.open(PACKED_DIR / "ship6_claw_open.webp").convert("RGBA")
    claw_closed = Image.open(PACKED_DIR / "ship6_claw_closed.webp").convert("RGBA")

    # Header
    draw.rectangle([0, 0, board_w, header_h], fill=(16, 24, 36))
    draw.text(
        (22, 14),
        f'GRABATRON: REBORN v8 - SHIP #6 "SOLARIS-0" (SOLAR SCARAB SOVEREIGN) 3D HULL + ARTICULATED CLAW QA BOARD (41/41 ASSETS | {total_41_kb:.1f} KB)',
        fill=(255, 224, 130),
    )
    draw.text(
        (22, 40),
        (
            f"HULL SHEET: 1024x1024 2x4 {solaris_metrics['size_kb']:.1f}KB mrg>={solaris_metrics['min_margin']:.0f}px fr<={solaris_metrics['max_fringe']:.0f}  |  "
            f"CLAW PAIR: 256x256x2 {claw_metrics['open_kb']:.1f}+{claw_metrics['closed_kb']:.1f}KB mrg>={claw_metrics['min_margin']:.0f}px fr<={claw_metrics['max_fringe']:.0f} "
            f"socket={claw_metrics['open_socket']}/{claw_metrics['closed_socket']} (d={claw_metrics['socket_delta_px']}px) loopsA={claw_metrics['loop_max_alpha']}"
        ),
        fill=(150, 240, 235),
    )

    # --- ROW 1: VANILLA T1..T5 + NEW T6 SOLARIS-0 SIDE-BY-SIDE LINEUP ---
    r1y = header_h + 8
    draw.rectangle([20, r1y, board_w - 20, r1y + row1_h - 8], fill=(20, 26, 38), outline=(72, 92, 124), width=2)
    draw.rectangle([20, r1y, board_w - 20, r1y + 24], fill=(12, 18, 28))
    draw.text((30, r1y + 6), "ROW 1: GRABATRON SHIP PROGRESSION LINEUP - VANILLA T1..T5 BEETLE-SAUCERS + NEW v8 T6 SOLARIS-0 (SOLAR SCARAB SOVEREIGN)", fill=(255, 224, 130))

    vanilla_ships = extract_vanilla_t1_t5_ships()
    sol_f0_bb = get_solid_bbox(sol_hull, alpha_thresh=16)
    lineup = vanilla_ships + [("T6 SOLARIS-0 (NEW v8)", sol_hull.crop(sol_f0_bb))]
    slot_w = (board_w - 60) // 6
    baseline_y = r1y + 184
    draw.line([(34, baseline_y), (board_w - 34, baseline_y)], fill=(45, 62, 86), width=1)
    for idx, (lbl, sim) in enumerate(lineup):
        sx0 = 30 + idx * slot_w
        is_t6 = idx == 5
        if is_t6:
            draw.rectangle([sx0 + 4, r1y + 30, sx0 + slot_w - 4, r1y + row1_h - 16], fill=(28, 38, 56), outline=(57, 255, 196), width=2)
        else:
            draw.rectangle([sx0 + 4, r1y + 30, sx0 + slot_w - 4, r1y + row1_h - 16], fill=(24, 30, 44), outline=(44, 56, 78), width=1)
        if sim is not None:
            mw, mh = slot_w - 28, 120
            sc = min(mw / float(sim.width), mh / float(sim.height))
            pw, ph = max(1, int(round(sim.width * sc))), max(1, int(round(sim.height * sc)))
            prev = sim.resize((pw, ph), Image.Resampling.LANCZOS)
            board.paste(prev, (sx0 + (slot_w - pw) // 2, baseline_y - ph - 8), prev)
        draw.text((sx0 + 16, r1y + row1_h - 38), lbl, fill=(90, 255, 215) if is_t6 else (205, 220, 240))
        if idx < 5:
            draw.text((sx0 + slot_w - 4, r1y + 115), ">", fill=(110, 145, 185))

    # --- ROW 2: ALL 8 PACKED FRAMES F0..F7 ON DAY SKY & NIGHT SKY + 2X F6 OVERDRIVE EDGE-HALO CHECK ---
    r2y = r1y + row1_h + 6
    draw.rectangle([20, r2y, board_w - 20, r2y + row2_h - 8], fill=(16, 22, 32), outline=(72, 92, 124), width=2)
    draw.rectangle([20, r2y, board_w - 20, r2y + 24], fill=(12, 18, 28))
    draw.text((30, r2y + 6), "ROW 2: ALL 8 PACKED FRAMES F0..F7 ON DAY SKY (#6FAEE0) & NIGHT SKY (#172235) + HORIZONTAL CHASSIS LOCK (y=136/256) + 2X F6 OVERDRIVE HALO CHECK", fill=(165, 230, 255))

    frame_labels = ["F0: 0 DEG", "F1: 12 DEG", "F2: 25 DEG", "F3: 38 DEG", "F4: 50 DEG", "F5: 62 DEG", "F6: OVERDRIVE", "F7: 3/4 HERO"]
    strip_w = board_w - 60
    cell_box_w = strip_w // 8
    cell_draw_w = cell_box_w - 8
    cell_draw_h = cell_draw_w // 2

    # 2A: Day Sky Strip (all 8 frames with shared chassis center guide line y=136/256)
    day_y0 = r2y + 32
    day_h = cell_draw_h + 36
    draw.rectangle([30, day_y0, board_w - 30, day_y0 + day_h], fill=DAY_SKY_RGB)
    guide_day_y = day_y0 + 24 + int(round(cell_draw_h * 136.0 / 256.0))
    draw.line([(32, guide_day_y), (board_w - 32, guide_day_y)], fill=(255, 245, 120), width=1)
    for fi in range(8):
        c, r = fi % 2, fi // 2
        cell = sol_sheet.crop((c * 512, r * 256, (c + 1) * 512, (r + 1) * 256)).resize((cell_draw_w, cell_draw_h), Image.Resampling.LANCZOS)
        fx = 30 + fi * cell_box_w + 4
        draw.rectangle([fx, day_y0 + 2, fx + cell_draw_w, day_y0 + 20], fill=(16, 26, 40))
        draw.text((fx + 6, day_y0 + 5), f"DAY | {frame_labels[fi]}", fill=(255, 232, 140) if fi == 6 else (225, 242, 255))
        board.paste(cell, (fx, day_y0 + 24), cell)

    # 2B: Night Sky Strip (all 8 frames with shared chassis center guide line y=136/256)
    ngt_y0 = day_y0 + day_h + 10
    ngt_h = cell_draw_h + 36
    draw.rectangle([30, ngt_y0, board_w - 30, ngt_y0 + ngt_h], fill=NIGHT_SKY_RGB)
    guide_ngt_y = ngt_y0 + 24 + int(round(cell_draw_h * 136.0 / 256.0))
    draw.line([(32, guide_ngt_y), (board_w - 32, guide_ngt_y)], fill=(65, 255, 175), width=1)
    for fi in range(8):
        c, r = fi % 2, fi // 2
        cell = sol_sheet.crop((c * 512, r * 256, (c + 1) * 512, (r + 1) * 256)).resize((cell_draw_w, cell_draw_h), Image.Resampling.LANCZOS)
        fx = 30 + fi * cell_box_w + 4
        draw.rectangle([fx, ngt_y0 + 2, fx + cell_draw_w, ngt_y0 + 20], fill=(10, 16, 26))
        draw.text((fx + 6, ngt_y0 + 5), f"NGT | {frame_labels[fi]}", fill=(100, 255, 235) if fi == 6 else (200, 225, 248))
        board.paste(cell, (fx, ngt_y0 + 24), cell)

    # 2C: 2X Edge-Halo Spot-Checks on F6 Overdrive (Day Sky vs Night Sky vs Dark Checkerboard + Antennae/Wingtip Zoom)
    f6_cell = sol_sheet.crop((0, 768, 512, 1024))
    halo_y0 = ngt_y0 + ngt_h + 14
    halo_h = (r2y + row2_h - 18) - halo_y0
    box_w3 = (board_w - 80) // 3

    # Box 2C-1: F6 Full on Day Sky
    bx1 = 30
    draw.rectangle([bx1, halo_y0, bx1 + box_w3, halo_y0 + halo_h], fill=DAY_SKY_RGB, outline=(80, 120, 165))
    draw.rectangle([bx1, halo_y0, bx1 + box_w3, halo_y0 + 20], fill=(12, 20, 30))
    draw.text((bx1 + 8, halo_y0 + 4), "F6 OVERDRIVE ON DAY SKY (0 MAGENTA HALO CHECK)", fill=(255, 224, 130))
    f6_p = f6_cell.resize((420, 210), Image.Resampling.LANCZOS)
    board.paste(f6_p, (bx1 + (box_w3 - 420) // 2, halo_y0 + 24 + (halo_h - 24 - 210) // 2), f6_p)

    # Box 2C-2: F6 Full on Night Sky
    bx2 = bx1 + box_w3 + 10
    draw.rectangle([bx2, halo_y0, bx2 + box_w3, halo_y0 + halo_h], fill=NIGHT_SKY_RGB, outline=(80, 120, 165))
    draw.rectangle([bx2, halo_y0, bx2 + box_w3, halo_y0 + 20], fill=(12, 20, 30))
    draw.text((bx2 + 8, halo_y0 + 4), "F6 OVERDRIVE ON NIGHT SKY (ANTENNAE & WINGTIPS)", fill=(120, 255, 240))
    board.paste(f6_p, (bx2 + (box_w3 - 420) // 2, halo_y0 + 24 + (halo_h - 24 - 210) // 2), f6_p)

    # Box 2C-3: 2.5x Zoom on F6 Energized Antennae (top) & Left Wingtip (bottom) on Dark Checkerboard
    bx3 = bx2 + box_w3 + 10
    draw_checkerboard(draw, bx3, halo_y0, bx3 + box_w3, halo_y0 + halo_h, sz=14)
    draw.rectangle([bx3, halo_y0, bx3 + box_w3, halo_y0 + 20], fill=(12, 20, 30))
    draw.text((bx3 + 8, halo_y0 + 4), "2.5X EDGE ZOOM: F6 ANTENNAE (L) + WINGTIP (R)", fill=(140, 255, 180))
    ant_crop = f6_cell.crop((32, 10, 236, 110)).resize((224, 110), Image.Resampling.NEAREST)
    wt_crop = f6_cell.crop((10, 120, 175, 236)).resize((210, 148), Image.Resampling.NEAREST)
    board.paste(ant_crop, (bx3 + 10, halo_y0 + 58), ant_crop)
    board.paste(wt_crop, (bx3 + box_w3 - 220, halo_y0 + 38), wt_crop)

    # --- ROW 3: PACKED 3D CLAWS + COMBINED HULL+CLAW MOCKUP ON DAY & NIGHT SKIES + HANGAR F7 ---
    r3y = r2y + row2_h + 6
    draw.rectangle([20, r3y, board_w - 20, r3y + row3_h - 8], fill=(16, 22, 32), outline=(57, 255, 196), width=2)
    draw.rectangle([20, r3y, board_w - 20, r3y + 24], fill=(12, 18, 28))
    draw.text((30, r3y + 6), "ROW 3: MATCHING 3D ARTICULATED CLAW PAIR (SOCKET LOCKED @ 128,34) + COMBINED HULL+CHAIN+CLAW IN-FLIGHT MOCKUP (DAY & NIGHT) + F7 HANGAR", fill=(140, 255, 205))

    p3_y0 = r3y + 32
    p3_h = row3_h - 48

    # Panel 3A (Left): Open & Closed Claws at 1:1 (256x256) on Checkerboard with socket crosshairs
    p3a_x, p3a_w = 30, 560
    draw_checkerboard(draw, p3a_x, p3_y0, p3a_x + p3a_w, p3_y0 + p3_h, sz=16)
    draw.rectangle([p3a_x, p3_y0, p3a_x + p3a_w, p3_y0 + 22], fill=(12, 20, 30))
    draw.text(
        (p3a_x + 8, p3_y0 + 5),
        f"OPEN ({claw_metrics['open_kb']:.1f}KB) vs CLOSED ({claw_metrics['closed_kb']:.1f}KB) | SOCKET LOCK (128,34) d={claw_metrics['socket_delta_px']}px",
        fill=(255, 224, 130),
    )
    cy_off = p3_y0 + 44
    cx_o = p3a_x + 18
    cx_c = p3a_x + 286
    # Draw shared horizontal socket lock line (y=34) across BOTH claws!
    draw.line([(p3a_x + 8, cy_off + 34), (p3a_x + p3a_w - 8, cy_off + 34)], fill=(57, 255, 196), width=1)
    board.paste(claw_open, (cx_o, cy_off), claw_open)
    board.paste(claw_closed, (cx_c, cy_off), claw_closed)
    for cx_b, lbl_c in ((cx_o, "OPEN (256x256) - 4 LOOPS CLEAR"), (cx_c, "CLOSED (256x256) - ORBS 100% OPAQUE")):
        draw.line([(cx_b + 128, cy_off + 12), (cx_b + 128, cy_off + 56)], fill=(255, 230, 90), width=1)
        draw.ellipse([cx_b + 123, cy_off + 29, cx_b + 133, cy_off + 39], outline=(255, 230, 90), width=1)
        draw.text((cx_b + 16, p3_y0 + 26), lbl_c, fill=(180, 245, 235))

    # Panel 3B (Mid): Combined Hull + Golden Chain + Open/Closed Claw Mockup on BOTH Day Sky & Night Sky
    p3b_x, p3b_w = p3a_x + p3a_w + 12, 588
    half_b = p3b_w // 2
    draw.rectangle([p3b_x, p3_y0, p3b_x + half_b, p3_y0 + p3_h], fill=DAY_SKY_RGB)
    draw.rectangle([p3b_x + half_b, p3_y0, p3b_x + p3b_w, p3_y0 + p3_h], fill=NIGHT_SKY_RGB)
    draw.rectangle([p3b_x, p3_y0, p3b_x + p3b_w, p3_y0 + 22], fill=(12, 20, 30))
    draw.text((p3b_x + 8, p3_y0 + 5), "COMBINED HULL + CHAIN + CLAW MOCKUP: DAY SKY (OPEN)  |  NIGHT SKY (F6 + CLOSED)", fill=(165, 235, 255))

    hull_m = sol_hull.resize((240, 120), Image.Resampling.LANCZOS)
    f6_m = f6_cell.resize((240, 120), Image.Resampling.LANCZOS)
    claw_o_m = claw_open.resize((96, 96), Image.Resampling.LANCZOS)
    claw_c_m = claw_closed.resize((96, 96), Image.Resampling.LANCZOS)

    for is_night, (hm, cm) in ((False, (hull_m, claw_o_m)), (True, (f6_m, claw_c_m))):
        mid_x = (p3b_x + half_b + half_b // 2) if is_night else (p3b_x + half_b // 2)
        hull_y = p3_y0 + 40
        # Draw segmented golden-cyan chain links connecting hull belly to claw wrist socket!
        chain_top = hull_y + 104
        claw_top = p3_y0 + 218
        socket_y = claw_top + int(round(96 * 34.0 / 256.0))
        for ly in range(chain_top, socket_y, 12):
            draw.rounded_rectangle([mid_x - 5, ly, mid_x + 5, ly + 9], radius=3, fill=(235, 190, 92), outline=(45, 36, 22))
            draw.ellipse([mid_x - 2, ly + 3, mid_x + 2, ly + 6], fill=(90, 245, 240))
        board.paste(hm, (mid_x - 120, hull_y), hm)
        board.paste(cm, (mid_x - 48, claw_top), cm)

    # Panel 3C (Right): Hangar F7 Hero Showcase (ship6_hangar_icon.webp 512x512)
    p3c_x = p3b_x + p3b_w + 12
    p3c_w = (board_w - 30) - p3c_x
    draw_checkerboard(draw, p3c_x, p3_y0, p3c_x + p3c_w, p3_y0 + p3_h, sz=16)
    draw.rectangle([p3c_x, p3_y0, p3c_x + p3c_w, p3_y0 + 22], fill=(12, 20, 30))
    draw.text((p3c_x + 8, p3_y0 + 5), "F7 HANGAR HERO (512x512)", fill=(120, 250, 235))
    h_prev = sol_hangar.resize((276, 276), Image.Resampling.LANCZOS)
    board.paste(h_prev, (p3c_x + (p3c_w - 276) // 2, p3_y0 + 28 + (p3_h - 28 - 276) // 2), h_prev)

    for bp in (BOARD_V8_SHIP6_ASSETS_PATH, BOARD_V8_SHIP6_DESIGN_PATH):
        bp.parent.mkdir(parents=True, exist_ok=True)
        board.save(bp, format="PNG", optimize=True)


def update_hitbox_bounds_json(claw_metrics: Optional[Dict[str, object]] = None) -> None:
    """Update hitbox_bounds.json for v8 (41 assets) preserving existing entries & refreshing updated 3D single/claw bounds."""
    prev = {}
    if HITBOX_JSON_PATH.exists():
        try:
            prev = json.loads(HITBOX_JSON_PATH.read_text(encoding="utf-8"))
        except Exception:
            prev = {}
    assets_map: Dict[str, Dict[str, object]] = dict(prev.get("assets", {}))

    # Measure all 10 new sheets + refreshed single assets
    new_keys = [
        ("boss_valkyrie_sheet", "boss_sheet", 2, 4),
        ("boss_icarus_sheet", "boss_sheet", 2, 4),
        ("boss_nightshade_sheet", "boss_sheet", 2, 4),
        ("boss_archon_sheet", "boss_sheet", 2, 4),
        ("ship6_solaris_sheet", "ship_sheet", 2, 4),
        ("boss_drone_valkyrie_sheet", "sat_sheet", 2, 2),
        ("boss_relay_pod_sheet", "sat_sheet", 2, 2),
        ("boss_archon_shard_sheet", "sat_sheet", 2, 2),
        ("npc_dale_sheet", "npc_sheet", 4, 2),
        ("bldg_radio_dish_sheet", "prop_sheet", 2, 2),
    ]
    for key, cat, cols, rows in new_keys:
        p = PACKED_DIR / f"{key}.webp"
        im = Image.open(p).convert("RGBA")
        w, h = im.size
        assets_map[key] = {
            "key": key,
            "category": cat,
            "tex_w": w,
            "tex_h": h,
            "cols": cols,
            "rows": rows,
            "cell_w": w // cols,
            "cell_h": h // rows,
            "size_kb": round(p.stat().st_size / 1024.0, 2),
        }

    # Refresh alpha128_bbox on updated single sprites (keeping world_w_fp/world_h_fp/articulated_pivots intact)
    refreshed_singles = [
        "ship6_hull", "ship6_hangar_icon",
        "ship6_claw_open", "ship6_claw_closed",
        "boss_valkyrie", "boss_valkyrie_bay_open",
        "boss_icarus", "boss_icarus_pulse",
        "boss_nightshade", "boss_nightshade_burn",
        "boss_archon", "boss_drone_valkyrie", "boss_relay_pod", "boss_archon_shard",
        "npc_dale_walk1", "npc_dale_walk2", "npc_dale_flail",
        "bldg_radio_shack", "bldg_radio_shack_ruin", "bldg_radio_dish",
    ]
    for key in refreshed_singles:
        p = PACKED_DIR / f"{key}.webp"
        if not p.exists():
            continue
        im = Image.open(p).convert("RGBA")
        w, h = im.size
        a_band = im.getchannel("A")
        bbox_any = a_band.point(lambda v: 255 if v > 0 else 0).getbbox() or (0, 0, w, h)
        bbox_128 = a_band.point(lambda v: 255 if v >= 128 else 0).getbbox() or bbox_any
        entry = dict(assets_map.get(key, {"key": key}))
        entry["tex_w"] = w
        entry["tex_h"] = h
        entry["transparent_margins_ltrb"] = [bbox_any[0], bbox_any[1], w - bbox_any[2], h - bbox_any[3]]
        entry["alpha128_bbox"] = [bbox_128[0], bbox_128[1], bbox_128[2] - 1, bbox_128[3] - 1]
        entry["w_frac"] = round((bbox_128[2] - bbox_128[0]) / float(w), 4)
        entry["h_frac"] = round((bbox_128[3] - bbox_128[1]) / float(h), 4)
        if claw_metrics is not None:
            if key == "ship6_claw_open":
                entry["claw_socket_px"] = list(claw_metrics["open_socket"])
            elif key == "ship6_claw_closed":
                entry["claw_socket_px"] = list(claw_metrics["closed_socket"])
        assets_map[key] = entry

    payload = {
        "version": "reborn_v8_ship6_3d",
        "asset_count": 41,
        "claw_socket_target_px": [128, 34],
        "assets": assets_map,
    }
    HITBOX_JSON_PATH.write_text(json.dumps(payload, indent=2), encoding="utf-8")


def main() -> int:
    t0 = time.perf_counter()
    PACKED_DIR.mkdir(parents=True, exist_ok=True)
    print("Packing all 11 Grabatron: REBORN v7 Nano Banana Pre-Rendered 3D Sprite Sheets...")
    print("=" * 106)

    previews: List[Tuple[str, Path, str]] = []
    failures = 0

    def check_sheet(name: str, m: Dict[str, float], path: Path, extra: str = "") -> None:
        nonlocal failures
        ok = (m["min_margin"] >= 8.0) and (m["max_fringe"] <= 24.0)
        if not ok:
            failures += 1
        st = "PASS" if ok else "FAIL"
        meta = f"{int(m['w'])}x{int(m['h'])} | {m['size_kb']:.1f}KB | mrg>={m['min_margin']:.0f}px | fr<={m['max_fringe']:.0f} {extra}"
        print(f"  [{st}] {name:28s} {meta}")
        previews.append((name, path, meta))

    # 1. Valkyrie MK-II (2x4 -> 1024x1024, flip F6 RIGHT, -> boss_valkyrie + boss_valkyrie_bay_open)
    _, _, m = pack_uniform_grid_sheet(
        sheet_key="boss_valkyrie_sheet",
        raw_filename="valkyrie_mk2_spritesheet_final_1796728789476.jpg",
        cols=2, rows=4, cell_w=512, cell_h=256, chroma_key="magenta",
        pad_x=14, pad_y=12,
        flip_indices=(6,),
        uniform_scale_indices=(0, 4, 5, 6, 7),
        min_island_px=24,          # purge stray 2px detached antenna/barrel dots on F0..F6!
        per_frame_min_island={7: 4},  # preserve crisp F7 battle sparks!
        exports=[(0, "boss_valkyrie", None), (5, "boss_valkyrie_bay_open", None)],
    )
    check_sheet("boss_valkyrie_sheet", m, PACKED_DIR / "boss_valkyrie_sheet.webp", "(F6 flipped RIGHT)")

    # 2. Icarus-1 (2x4 -> 1024x1024, -> boss_icarus + boss_icarus_pulse)
    _, _, m = pack_uniform_grid_sheet(
        sheet_key="boss_icarus_sheet",
        raw_filename="icarus_1_boss_spritesheet_pbr3d_1796728764376.jpg",
        cols=2, rows=4, cell_w=512, cell_h=256, chroma_key="magenta",
        pad_x=14, pad_y=10,
        uniform_scale_indices=(0, 4, 5, 6, 7),
        exports=[(0, "boss_icarus", None), (5, "boss_icarus_pulse", None)],
    )
    check_sheet("boss_icarus_sheet", m, PACKED_DIR / "boss_icarus_sheet.webp")

    # 3. Nightshade-9 (2x4 -> 1024x1024, #00FF00 green, flip F1 RIGHT, feather F4 left plume)
    _, _, m = pack_uniform_grid_sheet(
        sheet_key="boss_nightshade_sheet",
        raw_filename="nightshade9_spritesheet_v3_1796728900248.jpg",
        cols=2, rows=4, cell_w=512, cell_h=256, chroma_key="green",
        pad_x=14, pad_y=12,
        flip_indices=(1,),
        feather_left_indices=(4,),
        uniform_scale_indices=(0, 4, 6, 7),
        interior_hole_thresh=75,   # clears tiny enclosed green triangle between F4 twin exhaust nozzles!
        min_island_px=4,           # preserve F7 ember sparks!
        outer_despill_radius=5,
        despill_all_pixels=True,   # Nightshade has 0 green in its palette (obsidian/red/cyan/white) -> 0 green spill!
        exports=[(0, "boss_nightshade", None), (5, "boss_nightshade_burn", None)],
    )
    check_sheet("boss_nightshade_sheet", m, PACKED_DIR / "boss_nightshade_sheet.webp", "(F1 flipped, F4 feathered)")

    # 4. Archon-Zero (2x4 -> 1024x1024, -> boss_archon)
    _, _, m = pack_uniform_grid_sheet(
        sheet_key="boss_archon_sheet",
        raw_filename="archon_zero_spritesheet_v2_1796728888953.jpg",
        cols=2, rows=4, cell_w=512, cell_h=256, chroma_key="magenta",
        pad_x=14, pad_y=10,
        uniform_scale_indices=(0, 4, 5, 6, 7),
        exports=[(0, "boss_archon", None)],
    )
    check_sheet("boss_archon_sheet", m, PACKED_DIR / "boss_archon_sheet.webp")

    # 5. SOLARIS-0 v8 "Solar Scarab Sovereign" (2x4 -> 1024x1024, uniform scale & mass center locked (256,136) -> 0px banking jitter!)
    _, _, solaris_m = pack_uniform_grid_sheet(
        sheet_key="ship6_solaris_sheet",
        raw_filename="ship6_solaris_v8_sheet_1796735078961.jpg",
        cols=2, rows=4, cell_w=512, cell_h=256, chroma_key="magenta",
        pad_x=14, pad_y=10,
        uniform_scale_indices=(0, 1, 2, 3, 4, 5, 6, 7),
        align_mass_center=(256, 136),
        interior_hole_thresh=110,  # clears any enclosed gaps cleanly
        despill_all_pixels=True,   # Solaris-0 has 0 purple in palette -> 0 magenta halo on F6 Overdrive antennae/wingtips!
        exports=[(0, "ship6_hull", None), (7, "ship6_hangar_icon", (512, 512))],
    )
    check_sheet("ship6_solaris_sheet", solaris_m, PACKED_DIR / "ship6_solaris_sheet.webp", "(v8 Scarab, mass=(256,136), F7->hangar)")

    # 6. Wasp Drone (2x2 -> 512x512, -> boss_drone_valkyrie)
    _, _, m = pack_uniform_grid_sheet(
        sheet_key="boss_drone_valkyrie_sheet",
        raw_filename="wasp_drone_sprite_sheet_v2_1796728980754.jpg",
        cols=2, rows=2, cell_w=256, cell_h=256, chroma_key="magenta",
        pad_x=14, pad_y=14,
        uniform_scale_indices=(0, 1, 2, 3),
        interior_hole_thresh=110,
        exports=[(0, "boss_drone_valkyrie", None)],
    )
    check_sheet("boss_drone_valkyrie_sheet", m, PACKED_DIR / "boss_drone_valkyrie_sheet.webp")

    # 7. Aegis Relay Pod (2x2 -> 512x512, -> boss_relay_pod)
    _, _, m = pack_uniform_grid_sheet(
        sheet_key="boss_relay_pod_sheet",
        raw_filename="aegis_relay_pod_spritesheet_v2_1796728989387.jpg",
        cols=2, rows=2, cell_w=256, cell_h=256, chroma_key="magenta",
        pad_x=14, pad_y=14,
        uniform_scale_indices=(0, 1, 2, 3),
        interior_hole_thresh=110,
        exports=[(0, "boss_relay_pod", None)],
    )
    check_sheet("boss_relay_pod_sheet", m, PACKED_DIR / "boss_relay_pod_sheet.webp")

    # 8. Archon Solar Monolith Shard (2x2 -> 512x512, -> boss_archon_shard)
    _, _, m = pack_uniform_grid_sheet(
        sheet_key="boss_archon_shard_sheet",
        raw_filename="archon_solar_monolith_shard_sheet_1796729011913.jpg",
        cols=2, rows=2, cell_w=256, cell_h=256, chroma_key="magenta",
        pad_x=14, pad_y=14,
        uniform_scale_indices=(0, 1, 2, 3),
        exports=[(0, "boss_archon_shard", None)],
    )
    check_sheet("boss_archon_shard_sheet", m, PACKED_DIR / "boss_archon_shard_sheet.webp")

    # 9. Radio Dale 51.9 (4x2 -> 1024x512, #00FF00 green, outer-BFS + goggles intact + feet locked y=242!)
    _, _, m = pack_uniform_grid_sheet(
        sheet_key="npc_dale_sheet",
        raw_filename="radio_dale_spritesheet_v3_1796728900555.jpg",
        cols=4, rows=2, cell_w=256, cell_h=256, chroma_key="green",
        pad_x=14, pad_y=12,
        uniform_scale_indices=(0, 1, 2, 3, 4, 5, 6, 7),
        bottom_lock_indices=(0, 1, 2, 3, 6, 7),
        bottom_lock_y=242,
        interior_hole_thresh=160,  # clears ONLY pure #12F601 elbow/handle holes; goggles (ex<=120) 100% opaque!
        outer_despill_radius=4,
        exports=[(0, "npc_dale_walk1", None), (2, "npc_dale_walk2", None), (4, "npc_dale_flail", None)],
    )
    dale_stats = verify_dale_goggles_intact()
    if dale_stats[0] < 100 or dale_stats[1] < 85.0:
        failures += 1
    check_sheet(
        "npc_dale_sheet",
        m,
        PACKED_DIR / "npc_dale_sheet.webp",
        f"(goggles={dale_stats[0]}px {dale_stats[1]:.1f}% opaque, feet y=242)",
    )

    # 10. Paranoia Radio Shack Intact & Ruin (512x256 each, locked width & base y=248!)
    shack_im, ruin_im, sm = pack_radio_shack_pair()
    shack_ok = (
        sm["min_margin"] >= 8.0
        and sm["max_fringe"] <= 24.0
        and abs(sm["intact_bottom"] - sm["ruin_bottom"]) <= 1.0
    )
    if not shack_ok:
        failures += 1
    st = "PASS" if shack_ok else "FAIL"
    smeta = (
        f"512x256x2 | {sm['intact_kb']:.1f}KB+{sm['ruin_kb']:.1f}KB | mrg>={sm['min_margin']:.0f}px | "
        f"fr<={sm['max_fringe']:.0f} | base y={sm['intact_bottom']:.0f}/{sm['ruin_bottom']:.0f}"
    )
    print(f"  [{st}] {'bldg_radio_shack+ruin':28s} {smeta}")
    # Composite side-by-side preview temp PNG for board
    shack_pair = Image.new("RGBA", (1024, 256), (0, 0, 0, 0))
    shack_pair.paste(shack_im, (0, 0))
    shack_pair.paste(ruin_im, (512, 0))
    tmp_shack = SCRIPT_DIR / "_tmp_shack_pair.png"
    shack_pair.save(tmp_shack)
    previews.append(("bldg_radio_shack + ruin", tmp_shack, smeta))

    # 11. Radio Signal Dish (2x2 -> 512x512, tripod feet locked y=240!)
    _, _, m = pack_uniform_grid_sheet(
        sheet_key="bldg_radio_dish_sheet",
        raw_filename="radio_signal_dish_spritesheet_v3_1796728349028.jpg",
        cols=2, rows=2, cell_w=256, cell_h=256, chroma_key="magenta",
        pad_x=14, pad_y=12,
        uniform_scale_indices=(0, 1, 2, 3),
        bottom_lock_indices=(0, 1, 2, 3),
        bottom_lock_y=240,
        align_lower_centroid=True,
        interior_hole_thresh=110,
        exports=[(0, "bldg_radio_dish", None)],
    )
    check_sheet("bldg_radio_dish_sheet", m, PACKED_DIR / "bldg_radio_dish_sheet.webp", "(tripod locked y=240)")

    # 12. Ship #6 SOLARIS-0 v8 Matching 3D Articulated Claw Pair (256x256x2, wrist socket locked @ (128,34)!)
    _, _, cm = pack_ship6_claw_pair()
    claw_ok = (
        float(cm["min_margin"]) >= 8.0
        and float(cm["max_fringe"]) <= 24.0
        and float(cm["socket_delta_px"]) <= 1.0
        and int(cm["loop_max_alpha"]) == 0
        and cm["orbs_open"][0] >= 400 and cm["orbs_open"][1] >= 95.0
        and cm["orbs_closed"][0] >= 400 and cm["orbs_closed"][1] >= 95.0
    )
    if not claw_ok:
        failures += 1
    st_c = "PASS" if claw_ok else "FAIL"
    cmeta = (
        f"256x256x2 | {cm['open_kb']:.1f}KB+{cm['closed_kb']:.1f}KB | mrg>={cm['min_margin']:.0f}px | "
        f"fr<={cm['max_fringe']:.0f} | socket={cm['open_socket']}/{cm['closed_socket']} (d={cm['socket_delta_px']}px) | "
        f"orbs={cm['orbs_open'][0]}({cm['orbs_open'][1]:.1f}%)/{cm['orbs_closed'][0]}({cm['orbs_closed'][1]:.1f}%) | loopsA={cm['loop_max_alpha']}"
    )
    print(f"  [{st_c}] {'ship6_claw_open+closed':28s} {cmeta}")

    # Total 41-WebP size audit
    all_webps = sorted(PACKED_DIR.glob("*.webp"))
    total_kb = sum(p.stat().st_size for p in all_webps) / 1024.0
    budget_ok = (len(all_webps) == 41) and (total_kb <= MAX_TOTAL_BUDGET_KB)
    if not budget_ok:
        failures += 1

    update_hitbox_bounds_json(claw_metrics=cm)
    build_v7_qa_board(previews, dale_stats, sm, total_kb)
    build_v8_ship6_board(solaris_m, cm, total_kb)
    tmp_shack.unlink(missing_ok=True)

    dt = time.perf_counter() - t0
    print("=" * 106)
    print(f"Packed WebPs in {PACKED_DIR}: {len(all_webps)} / 41 | Total size: {total_kb:.1f} KB / {MAX_TOTAL_BUDGET_KB:.0f} KB ({'OK' if budget_ok else 'CHECK!'})")
    print(f"Exported hitbox bounds: {HITBOX_JSON_PATH}")
    print(f"Exported v7 3D Sheets QA boards: {BOARD_V7_ASSETS_PATH} + {BOARD_V7_DESIGN_PATH}")
    print(f"Exported v8 Ship #6 QA boards:   {BOARD_V8_SHIP6_ASSETS_PATH} + {BOARD_V8_SHIP6_DESIGN_PATH}")
    print(f"Elapsed: {dt:.2f}s | Failures: {failures}")
    return 0 if failures == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
