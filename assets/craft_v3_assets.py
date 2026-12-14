#!/usr/bin/env python3
"""
Grabatron: REBORN v3 — Hybrid 16-Asset Lineless 2.5D Painterly Art Producer
===========================================================================
Generates ALL 16 lineless 2.5D painterly v3 source PNGs in:
    scratch/reborn/assets/generated/
ready for `pack_assets.py` v3 -> `scratch/reborn/assets/packed/*.webp`.

Two-prong studio art pipeline (zero external API dependency, 100% deterministic):
  1. Digital Ink-Stripper + Surgical Restyle from `generated_v2_backup/`:
       - ship6_hull.png         (ink-stripped + warm satin ivory/obsidian ceramic polish)
       - ship6_claw_open.png    (ink-stripped open pose, +7 deg spread)
       - ship6_claw_closed.png  (articulated left/right jaws clamped inward, 100% pixel-identical ring & palm!)
       - boss_icarus.png        (ink-stripped + 3 Skia-rendered #38E8FF recessed perimeter tether ports)
       - boss_archon.png        (ink-stripped + static top/bottom pancake rings surgically removed + pearl-ivory harmony)
       - portrait_vex.png       (AI bust + Skia seamless alien Harvester obsidian/cyan visor-helm overpaint, lum >= 84)
       - portrait_kane.png / portrait_hale.png / portrait_vance.png (AI busts copied cleanly for v3 cast grading)
  2. 4x-Supersampled Volumetric 2.5D Painterly Chromium Skia SVG Renders (msedge.exe --default-background-color=00000000):
       - ship6_hangar_icon.png  (1:1 matched horizontal-crescent SOLARIS-0 in 3/4 front-right Hangar view)
       - boss_valkyrie.png      (HIVE-CARRIER VALKYRIE — brutalist military drone-carrier barge, strict 90 deg RIGHT)
       - boss_drone_valkyrie.png(Meridian Wasp-Drone — front-symmetric olive/ochre orb + grab rails)
       - boss_relay_pod.png     (Meridian Aegis Relay Pod — brushed titanium octagon + #38E8FF plasma coil)
       - boss_nightshade.png    (NIGHTSHADE-9 — pure 90 deg orthographic side-profile RIGHT, bright silver-lavender dorsal rim)
       - boss_archon_shard.png  (Precursor Solar-Monolith Orbital Shard pointing straight UP)
       - portrait_archon.png    (Volumetric sculpted obsidian/ivory monolith mask + brushed gold astrolabe rings + cyan prism)

Usage:
    python craft_v3_assets.py              # Produce all 16 v3 assets into generated/
    python craft_v3_assets.py --only boss_valkyrie ship6_hangar_icon
"""

from __future__ import annotations

import argparse
import base64
import collections
import io
import math
import shutil
import subprocess
import sys
import tempfile
import time
from pathlib import Path
from typing import Dict, List, Optional, Tuple

from PIL import Image, ImageEnhance, ImageFilter

SCRIPT_DIR = Path(__file__).resolve().parent
sys.path.insert(0, str(SCRIPT_DIR))
import pack_assets as pa  # noqa: E402

BACKUP_DIR = SCRIPT_DIR / "generated_v2_backup"
OUT_DIR = SCRIPT_DIR / "generated"

EDGE_CANDIDATES = [
    Path(r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"),
    Path(r"C:\Program Files\Microsoft\Edge\Application\msedge.exe"),
]


def find_msedge() -> Path:
    for p in EDGE_CANDIDATES:
        if p.exists():
            return p
    raise FileNotFoundError("msedge.exe not found in standard Program Files paths")


def render_svg_via_edge(
    svg_markup: str,
    width: int,
    height: int,
    transparent: bool = True,
    bg_hex: str = "00000000",
) -> Image.Image:
    """Render an SVG document at exact WxH via Chromium Skia headless Edge with true 32-bit RGBA."""
    edge = find_msedge()
    with tempfile.TemporaryDirectory(prefix="reborn_skia_") as td:
        tdir = Path(td)
        html_path = tdir / "art.html"
        png_path = tdir / "art.png"
        prof_dir = tdir / "profile"
        bg_css = "transparent" if transparent else f"#{bg_hex[:6]}"
        html = (
            "<!doctype html><html><head><meta charset='utf-8'>"
            "<style>*{margin:0;padding:0;box-sizing:border-box;}"
            f"html,body{{width:{width}px;height:{height}px;background:{bg_css};overflow:hidden;}}"
            "svg{display:block;}</style></head><body>"
            f"{svg_markup}</body></html>"
        )
        html_path.write_text(html, encoding="utf-8")
        cmd = [
            str(edge),
            "--headless",
            "--disable-gpu",
            "--no-sandbox",
            "--hide-scrollbars",
            "--force-device-scale-factor=1",
            f"--default-background-color={bg_hex if transparent else (bg_hex + 'ff')[:8]}",
            f"--window-size={width},{height}",
            f"--user-data-dir={prof_dir}",
            f"--screenshot={png_path}",
            html_path.as_uri(),
        ]
        res = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=30)
        if res.returncode != 0 or not png_path.exists():
            raise RuntimeError(
                f"Edge Skia render failed (rc={res.returncode}): {res.stderr.decode('utf-8', 'ignore')[:300]}"
            )
        im = Image.open(png_path).convert("RGBA")
        if im.size != (width, height):
            im = im.crop((0, 0, min(width, im.size[0]), min(height, im.size[1])))
        return im.copy()


def image_to_data_uri(im: Image.Image) -> str:
    buf = io.BytesIO()
    im.save(buf, format="PNG")
    b64 = base64.b64encode(buf.getvalue()).decode("ascii")
    return f"data:image/png;base64,{b64}"


# ===========================================================================
# DIGITAL INK-STRIPPER (Morphological Black-Border Removal + Rim Bevel)
# ===========================================================================
def strip_comic_ink(
    im: Image.Image,
    trim_outer_px: int = 2,
    ink_band_px: int = 9,
    ink_lum_thresh: float = 46.0,
    internal_floor_lum: float = 28.0,
) -> Image.Image:
    """
    Strip heavy Sharpie comic-ink outlines from AI sprites so they match vanilla Grabatron's
    lineless 2.5D painterly aesthetic (`pitch_black_edge_pct` drops from 78-94% -> < 12%):
      1. Compute exact foreground distance-from-transparency `d` (1..ink_band_px+2)
      2. Trim outermost `trim_outer_px` dark-ink pixels cleanly to alpha=0
      3. Diffuse interior non-ink material RGB outward over remaining dark-ink perimeter pixels
      4. Apply subtle directional volumetric bevel (top-facing edges get warm sunlit lift;
         bottom-facing edges keep grounded deep slate/bronze shadow lum >= 32, never pitch black < 22)
      5. Softly lift crushed internal pitch-black panel strokes toward deep painterly shadow
    """
    rgba = im.convert("RGBA")
    w, h = rgba.size
    buf = bytearray(rgba.tobytes())
    n = w * h

    # Step 1: BFS distance inward from transparent background (a < 96)
    dist = bytearray(n)
    q = collections.deque()
    for i in range(n):
        if buf[i * 4 + 3] < 96:
            dist[i] = 0
            q.append(i)
        else:
            dist[i] = 255

    max_d = ink_band_px + 3
    while q:
        cur = q.popleft()
        d = dist[cur]
        if d >= max_d:
            continue
        nd = d + 1
        x = cur % w
        y = cur // w
        if x > 0 and dist[cur - 1] > nd:
            dist[cur - 1] = nd
            q.append(cur - 1)
        if x + 1 < w and dist[cur + 1] > nd:
            dist[cur + 1] = nd
            q.append(cur + 1)
        if y > 0 and dist[cur - w] > nd:
            dist[cur - w] = nd
            q.append(cur - w)
        if y + 1 < h and dist[cur + w] > nd:
            dist[cur + w] = nd
            q.append(cur + w)

    # Step 2: Shave outermost `trim_outer_px` dark-ink pixels (and soften next pixel)
    ink_mask = bytearray(n)
    for i in range(n):
        o = i * 4
        a = buf[o + 3]
        if a == 0:
            continue
        d = dist[i]
        r, g, b = buf[o], buf[o + 1], buf[o + 2]
        lum = 0.299 * r + 0.587 * g + 0.114 * b
        sat = max(r, g, b) - min(r, g, b)
        is_ink = (lum < ink_lum_thresh and sat < 48) or (lum < 26.0)
        if d <= trim_outer_px and is_ink:
            buf[o] = buf[o + 1] = buf[o + 2] = buf[o + 3] = 0
            dist[i] = 0
        elif d <= ink_band_px and is_ink:
            ink_mask[i] = 1

    # Step 3: Multi-pass inward-to-outward RGB diffusion from clean non-ink material into ink_mask
    valid = bytearray(n)
    for i in range(n):
        if buf[i * 4 + 3] >= 96 and not ink_mask[i]:
            valid[i] = 1

    for _ in range(ink_band_px + 3):
        updates: List[Tuple[int, int, int, int]] = []
        for y in range(h):
            row = y * w
            for x in range(w):
                idx = row + x
                if not ink_mask[idx] or valid[idx]:
                    continue
                sr = sg = sb = cnt = 0
                y0 = 0 if y == 0 else y - 1
                y1 = h - 1 if y + 1 >= h else y + 1
                x0 = 0 if x == 0 else x - 1
                x1 = w - 1 if x + 1 >= w else x + 1
                for ny in range(y0, y1 + 1):
                    nrow = ny * w
                    for nx in range(x0, x1 + 1):
                        nidx = nrow + nx
                        if valid[nidx]:
                            no = nidx * 4
                            sr += buf[no]
                            sg += buf[no + 1]
                            sb += buf[no + 2]
                            cnt += 1
                if cnt > 0:
                    updates.append((idx, sr // cnt, sg // cnt, sb // cnt))
        if not updates:
            break
        for idx, nr, ng, nb in updates:
            o = idx * 4
            # Slight directional rim shading so replaced contour keeps crisp volumetric 3D edge!
            d = dist[idx]
            x = idx % w
            y = idx // w
            # Estimate local surface normal from alpha gradient (up-facing -> warm rim, down-facing -> grounded shadow)
            a_up = buf[(idx - w) * 4 + 3] if y > 0 else 0
            a_dn = buf[(idx + w) * 4 + 3] if y + 1 < h else 0
            if a_up < a_dn and d <= trim_outer_px + 3:
                # Top sunlit catchlight bevel
                nr = min(255, int(nr * 1.12 + 12))
                ng = min(255, int(ng * 1.10 + 10))
                nb = min(255, int(nb * 1.06 + 8))
            else:
                # Grounded deep material edge (never pitch-black ink!)
                nr = max(30, int(nr * 0.84 + 6))
                ng = max(32, int(ng * 0.84 + 7))
                nb = max(38, int(nb * 0.86 + 9))
            buf[o] = nr
            buf[o + 1] = ng
            buf[o + 2] = nb
            valid[idx] = 1

    # Step 4: Soft anti-alias re-feather on newly exposed outer 1px edge + lift crushed internal ink
    out = bytearray(buf)
    for y in range(1, h - 1):
        row = y * w
        for x in range(1, w - 1):
            idx = row + x
            o = idx * 4
            a = buf[o + 3]
            if a == 0:
                continue
            # Check if adjacent to transparent pixel
            trans_nbs = (
                (1 if buf[(idx - 1) * 4 + 3] == 0 else 0)
                + (1 if buf[(idx + 1) * 4 + 3] == 0 else 0)
                + (1 if buf[(idx - w) * 4 + 3] == 0 else 0)
                + (1 if buf[(idx + w) * 4 + 3] == 0 else 0)
            )
            r, g, b = out[o], out[o + 1], out[o + 2]
            lum = 0.299 * r + 0.587 * g + 0.114 * b
            if trans_nbs > 0:
                # Ensure outer edge never drops below grounded painterly dark-slate floor (lum >= 30)
                if lum < 30.0:
                    lift = 32.0 - lum
                    out[o] = min(255, int(r + lift * 0.92))
                    out[o + 1] = min(255, int(g + lift * 0.96))
                    out[o + 2] = min(255, int(b + lift * 1.12))
                if trans_nbs >= 2 and a > 200:
                    out[o + 3] = 205  # Soft optical AA corner rounding
            elif lum < internal_floor_lum:
                # Softly lift harsh pitch-black interior comic lines into deep slate/obsidian crevices
                blend = (internal_floor_lum - lum) / internal_floor_lum
                out[o] = min(255, int(r + 18 * blend))
                out[o + 1] = min(255, int(g + 20 * blend))
                out[o + 2] = min(255, int(b + 26 * blend))

    return Image.frombytes("RGBA", (w, h), bytes(out))


# ===========================================================================
# PART 1 — SURGICAL RESTYLES FROM generated_v2_backup/
# ===========================================================================
def build_ship6_hull() -> Image.Image:
    """Ink-strip v2 ship6_hull -> lush lineless satin pearl-ivory & molten-gold SOLARIS-0."""
    raw = Image.open(BACKUP_DIR / "ship6_hull.png")
    matted, _ = pa.chroma_key_matte(raw, "magenta")
    matted = pa.erode_and_defringe(matted, "magenta")
    stripped = strip_comic_ink(matted, trim_outer_px=2, ink_band_px=10, ink_lum_thresh=48.0)

    # Warm satin ceramic tone polish (keep mean_lum right in vanilla 82..96 sweet spot!)
    a = stripped.getchannel("A")
    rgb = stripped.convert("RGB")
    rgb = ImageEnhance.Contrast(rgb).enhance(0.94)
    rgb = ImageEnhance.Brightness(rgb).enhance(0.95)
    out = rgb.convert("RGBA")
    out.putalpha(a)
    return out


def build_ship6_claws() -> Tuple[Image.Image, Image.Image]:
    """
    Build pixel-aligned 2-state Precursor claws from ink-stripped v2 ship6_claw:
      - ship6_claw_open:   wide ~115 deg open pincers (jaws rotated +8 deg outward)
      - ship6_claw_closed: tight ~28 deg clamped vise (jaws rotated -17 deg inward around exact hinge pivots)
      - Top circular mounting ring + ivory/obsidian palm + turquoise hex gem are 100% PIXEL-IDENTICAL!
    """
    raw = Image.open(BACKUP_DIR / "ship6_claw.png")
    matted, _ = pa.chroma_key_matte(raw, "magenta")
    matted = pa.erode_and_defringe(matted, "magenta")
    base = strip_comic_ink(matted, trim_outer_px=2, ink_band_px=9, ink_lum_thresh=46.0)
    w, h = base.size  # 1024 x 1024

    # Segment into exact layers using calibrated normalized coords from _coord_grid.png:
    # - Palm & top ring core: y <= 0.28*h (ring) OR smooth palm hexagon (x in [0.34..0.66], y in [0.25..0.545])
    # - Left jaw: x < 0.50*w and NOT in palm_core
    # - Right jaw: x >= 0.50*w and NOT in palm_core
    raw_b = base.tobytes()
    palm_buf = bytearray(len(raw_b))
    ljaw_buf = bytearray(len(raw_b))
    rjaw_buf = bytearray(len(raw_b))

    cx = w * 0.5
    for y in range(h):
        ny = y / float(h)
        row = y * w
        for x in range(w):
            nx = x / float(w)
            o = (row + x) * 4
            if raw_b[o + 3] == 0:
                continue
            # Smooth boundary separating the sculpted ivory/obsidian palm hub from the two hinged jaws
            in_ring = ny <= 0.275
            # Palm contour tapers inward below y=0.41 down to chin at (0.50, 0.545)
            dx = abs(nx - 0.5)
            if 0.25 <= ny <= 0.41:
                palm_half_w = 0.162
            elif 0.41 < ny <= 0.55:
                t = (ny - 0.41) / 0.14
                palm_half_w = 0.162 * (1.0 - t) + 0.058 * t
            else:
                palm_half_w = -1.0
            in_palm = in_ring or (dx <= palm_half_w)

            # Slight overlap zone (22px under palm edge) so rotated jaws stay seamlessly anchored under palm!
            jaw_overlap = (0.42 <= ny <= 0.56 and dx >= palm_half_w - 0.045)

            if in_palm:
                palm_buf[o : o + 4] = raw_b[o : o + 4]
            if (not in_palm) or jaw_overlap:
                if x < cx:
                    ljaw_buf[o : o + 4] = raw_b[o : o + 4]
                else:
                    rjaw_buf[o : o + 4] = raw_b[o : o + 4]

    palm_im = Image.frombytes("RGBA", (w, h), bytes(palm_buf))
    ljaw_im = Image.frombytes("RGBA", (w, h), bytes(ljaw_buf))
    rjaw_im = Image.frombytes("RGBA", (w, h), bytes(rjaw_buf))

    # Exact mechanical hinge pivots under left/right sides of palm
    lpiv = (int(w * 0.415), int(h * 0.485))
    rpiv = (int(w * 0.585), int(h * 0.485))

    def compose_pose(left_deg: float, right_deg: float, bright_inner: bool = False) -> Image.Image:
        # PIL rotate is counter-clockwise for positive angles
        lj = ljaw_im.rotate(left_deg, resample=Image.Resampling.BICUBIC, center=lpiv)
        rj = rjaw_im.rotate(right_deg, resample=Image.Resampling.BICUBIC, center=rpiv)
        canvas = Image.new("RGBA", (w, h), (0, 0, 0, 0))
        canvas = Image.alpha_composite(canvas, lj)
        canvas = Image.alpha_composite(canvas, rj)
        if bright_inner:
            # Subtle turquoise energy flare along clenched jaws when clamped shut!
            cb = bytearray(canvas.tobytes())
            for i in range(0, len(cb), 4):
                if cb[i + 3] > 100 and cb[i + 1] > 150 and cb[i + 2] > 150 and cb[i] < 130:
                    cb[i] = min(255, cb[i] + 30)
                    cb[i + 1] = min(255, cb[i + 1] + 25)
                    cb[i + 2] = min(255, cb[i + 2] + 25)
            canvas = Image.frombytes("RGBA", (w, h), bytes(cb))
        # Composite identical ring + palm hub cleanly ON TOP so hinge seam is 100% hidden
        canvas = Image.alpha_composite(canvas, palm_im)
        # Clean sub-pixel magenta overshoot + remove any tiny detached dust specks (< 80px)
        cb2 = bytearray(canvas.tobytes())
        for i in range(0, len(cb2), 4):
            a = cb2[i + 3]
            if a == 0:
                continue
            if a < 22:
                cb2[i] = cb2[i + 1] = cb2[i + 2] = cb2[i + 3] = 0
                continue
            r, g, b = cb2[i], cb2[i + 1], cb2[i + 2]
            m = r if r < b else b
            if m > g + 4:
                spill = m - g
                cb2[i] = max(0, r - spill)
                cb2[i + 2] = max(0, b - spill)
        # Connected-component speck purge (eliminates stray 2px dust speck left of shoulder!)
        vis = bytearray(w * h)
        for i in range(w * h):
            if vis[i] or cb2[i * 4 + 3] == 0:
                continue
            comp: List[int] = []
            cq = collections.deque([i])
            vis[i] = 1
            while cq:
                cur = cq.popleft()
                comp.append(cur)
                cx0 = cur % w
                cy0 = cur // w
                if cx0 > 0 and not vis[cur - 1] and cb2[(cur - 1) * 4 + 3] > 0:
                    vis[cur - 1] = 1
                    cq.append(cur - 1)
                if cx0 + 1 < w and not vis[cur + 1] and cb2[(cur + 1) * 4 + 3] > 0:
                    vis[cur + 1] = 1
                    cq.append(cur + 1)
                if cy0 > 0 and not vis[cur - w] and cb2[(cur - w) * 4 + 3] > 0:
                    vis[cur - w] = 1
                    cq.append(cur - w)
                if cy0 + 1 < h and not vis[cur + w] and cb2[(cur + w) * 4 + 3] > 0:
                    vis[cur + w] = 1
                    cq.append(cur + w)
            if len(comp) < 120:
                for idx in comp:
                    o = idx * 4
                    cb2[o] = cb2[o + 1] = cb2[o + 2] = cb2[o + 3] = 0
        return Image.frombytes("RGBA", (w, h), bytes(cb2))

    # Open pose: jaws spread slightly wider (+6 deg each -> bold ~115 deg grab readiness)
    claw_open = compose_pose(left_deg=-6.0, right_deg=+6.0, bright_inner=False)
    # Closed pose: jaws clamped tightly inward (+15.5 deg CCW on left jaw, -15.5 deg CW on right jaw)
    claw_closed = compose_pose(left_deg=+15.5, right_deg=-15.5, bright_inner=True)
    return claw_open, claw_closed


def build_boss_icarus() -> Image.Image:
    """Ink-strip v2 boss_icarus + composite 3 crisp Skia-rendered #38E8FF perimeter tether ports."""
    raw = Image.open(BACKUP_DIR / "boss_icarus.png")
    matted, _ = pa.chroma_key_matte(raw, "green")
    matted = pa.erode_and_defringe(matted, "green")
    stripped = strip_comic_ink(matted, trim_outer_px=2, ink_band_px=9, ink_lum_thresh=46.0)
    w, h = stripped.size  # 1280 x 714

    # Render 3 volumetric recessed cyan energy tether socket ports via Chromium Skia SVG
    # Calibrated from _coord_grid.png: left rim (98, 356), right rim (1182, 356), dorsal crown (640, 166)
    ports_svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}">
      <defs>
        <linearGradient id="steelRing" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#D8E2EC"/>
          <stop offset="45%" stop-color="#7B8998"/>
          <stop offset="100%" stop-color="#2E3844"/>
        </linearGradient>
        <radialGradient id="cyanWell" cx="50%" cy="45%" r="55%">
          <stop offset="0%" stop-color="#F2FFFF"/>
          <stop offset="32%" stop-color="#5CF4FF"/>
          <stop offset="68%" stop-color="#1494CC"/>
          <stop offset="100%" stop-color="#0A2840"/>
        </radialGradient>
        <radialGradient id="cyanBloom" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#5CF4FF" stop-opacity="0.82"/>
          <stop offset="55%" stop-color="#24C8FF" stop-opacity="0.32"/>
          <stop offset="100%" stop-color="#24C8FF" stop-opacity="0"/>
        </radialGradient>
        <linearGradient id="brassClamp" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#F6D072"/>
          <stop offset="55%" stop-color="#C4862C"/>
          <stop offset="100%" stop-color="#6B4212"/>
        </linearGradient>
      </defs>

      <!-- Left Rim Tether Port (angled slightly outward-left) -->
      <g transform="translate(102, 355) rotate(-14)">
        <ellipse cx="0" cy="0" rx="40" ry="34" fill="url(#cyanBloom)"/>
        <ellipse cx="0" cy="0" rx="24" ry="20" fill="url(#steelRing)"/>
        <ellipse cx="0" cy="0" rx="18" ry="15" fill="#18222C"/>
        <ellipse cx="0" cy="0" rx="14" ry="11.5" fill="url(#cyanWell)"/>
        <rect x="-25" y="-5" width="9" height="10" rx="2.5" fill="url(#brassClamp)"/>
        <rect x="16" y="-5" width="9" height="10" rx="2.5" fill="url(#brassClamp)"/>
        <ellipse cx="-3" cy="-3" rx="5" ry="3" fill="#FFFFFF" opacity="0.75"/>
      </g>

      <!-- Right Rim Tether Port (mirror) -->
      <g transform="translate(1178, 355) rotate(14)">
        <ellipse cx="0" cy="0" rx="40" ry="34" fill="url(#cyanBloom)"/>
        <ellipse cx="0" cy="0" rx="24" ry="20" fill="url(#steelRing)"/>
        <ellipse cx="0" cy="0" rx="18" ry="15" fill="#18222C"/>
        <ellipse cx="0" cy="0" rx="14" ry="11.5" fill="url(#cyanWell)"/>
        <rect x="-25" y="-5" width="9" height="10" rx="2.5" fill="url(#brassClamp)"/>
        <rect x="16" y="-5" width="9" height="10" rx="2.5" fill="url(#brassClamp)"/>
        <ellipse cx="3" cy="-3" rx="5" ry="3" fill="#FFFFFF" opacity="0.75"/>
      </g>

      <!-- Dorsal Crown Tether Port (upper center arch) -->
      <g transform="translate(640, 174)">
        <ellipse cx="0" cy="0" rx="46" ry="30" fill="url(#cyanBloom)"/>
        <ellipse cx="0" cy="0" rx="30" ry="17" fill="url(#steelRing)"/>
        <ellipse cx="0" cy="0" rx="22" ry="12" fill="#18222C"/>
        <ellipse cx="0" cy="0" rx="17" ry="9" fill="url(#cyanWell)"/>
        <rect x="-32" y="-4" width="10" height="8" rx="2" fill="url(#brassClamp)"/>
        <rect x="22" y="-4" width="10" height="8" rx="2" fill="url(#brassClamp)"/>
        <ellipse cx="-2" cy="-2" rx="6" ry="2.5" fill="#FFFFFF" opacity="0.80"/>
      </g>
    </svg>
    """
    ports_im = render_svg_via_edge(ports_svg, w, h, transparent=True)
    # Clip subtle cyan bloom strictly inside Icarus's hull silhouette + slight 6px port rim
    hull_mask = stripped.getchannel("A").filter(ImageFilter.MaxFilter(5))
    pb = bytearray(ports_im.tobytes())
    hm = hull_mask.tobytes()
    for i in range(w * h):
        o = i * 4
        pb[o + 3] = (pb[o + 3] * hm[i]) // 255
    ports_clipped = Image.frombytes("RGBA", (w, h), bytes(pb))
    return Image.alpha_composite(stripped, ports_clipped)


def build_boss_archon() -> Image.Image:
    """
    Ink-strip v2 boss_archon + surgically remove static baked top & bottom flat pancake rings
    so the 4 live orbiting `boss_archon_shard`s own the orbital silhouette cleanly!
    """
    raw = Image.open(BACKUP_DIR / "boss_archon.png")
    matted, _ = pa.chroma_key_matte(raw, "magenta")
    matted = pa.erode_and_defringe(matted, "magenta")
    w, h = matted.size  # 1280 x 714

    # Surgically clear ONLY the top & bottom floating pancake ring regions (calibrated on _coord_grid.png):
    # - Central crown top edge sits at y ~ 17.5% (125) within x in [43.5%..56.5%]
    # - Central keel bottom edge sits at y ~ 77.6% (554) within x in [44.0%..56.0%]
    # - Left/right crescent wing pylons live at x < 21.5% and x > 78.5% (100% untouched!)
    buf = bytearray(matted.tobytes())
    for y in range(h):
        ny = y / float(h)
        row = y * w
        for x in range(w):
            nx = x / float(w)
            in_ring_x = (0.22 <= nx <= 0.78)
            if not in_ring_x:
                continue
            # Top flat rings
            in_top_ring = (ny < 0.166) or (ny < 0.258 and (nx < 0.428 or nx > 0.572))
            # Bottom flat rings
            in_bot_ring = (ny > 0.785) or (ny > 0.708 and (nx < 0.432 or nx > 0.568))
            if in_top_ring or in_bot_ring:
                o = (row + x) * 4
                buf[o] = buf[o + 1] = buf[o + 2] = buf[o + 3] = 0

    ringless = Image.frombytes("RGBA", (w, h), bytes(buf))

    # Remove any small orphaned ring stub pixels via connected-component keep-largest
    a_bytes = ringless.getchannel("A").tobytes()
    visited = bytearray(w * h)
    comps: List[List[int]] = []
    for i in range(w * h):
        if visited[i] or a_bytes[i] <= 20:
            continue
        comp: List[int] = []
        cq = collections.deque([i])
        visited[i] = 1
        while cq:
            cur = cq.popleft()
            comp.append(cur)
            cx = cur % w
            cy = cur // w
            if cx > 0 and not visited[cur - 1] and a_bytes[cur - 1] > 20:
                visited[cur - 1] = 1
                cq.append(cur - 1)
            if cx + 1 < w and not visited[cur + 1] and a_bytes[cur + 1] > 20:
                visited[cur + 1] = 1
                cq.append(cur + 1)
            if cy > 0 and not visited[cur - w] and a_bytes[cur - w] > 20:
                visited[cur - w] = 1
                cq.append(cur - w)
            if cy + 1 < h and not visited[cur + w] and a_bytes[cur + w] > 20:
                visited[cur + w] = 1
                cq.append(cur + w)
        comps.append(comp)
    if comps:
        biggest = max(len(c) for c in comps)
        rbuf = bytearray(ringless.tobytes())
        for c in comps:
            if len(c) < biggest * 0.2:
                for idx in c:
                    o = idx * 4
                    rbuf[o] = rbuf[o + 1] = rbuf[o + 2] = rbuf[o + 3] = 0
        ringless = Image.frombytes("RGBA", (w, h), bytes(rbuf))

    stripped = strip_comic_ink(ringless, trim_outer_px=2, ink_band_px=10, ink_lum_thresh=48.0)

    # Warm pearl-ivory & molten-gold harmonization to unite 1:1 with SOLARIS-0
    a = stripped.getchannel("A")
    rgb = stripped.convert("RGB")
    rgb = ImageEnhance.Brightness(rgb).enhance(1.06)
    rgb = ImageEnhance.Contrast(rgb).enhance(0.95)
    out = rgb.convert("RGBA")
    out.putalpha(a)
    return out


def build_portrait_vex() -> Image.Image:
    """
    Surgically replace Vex's human nose + Oakley sunglasses with a true seamless alien
    Harvester lacquered-obsidian cranial visor-helm + twin glowing #38E8FF cyan slit optics
    + cranial sensor ridges + strong bright cyan rim lighting (mean_lum >= 84).
    """
    base = Image.open(BACKUP_DIR / "portrait_vex.png").convert("RGBA")
    w, h = base.size  # 1024 x 1024
    # Gently soften v2 comic linework on collar/background and boost cool cyan atmosphere
    base_rgb = Image.blend(base.convert("RGB"), base.convert("RGB").filter(ImageFilter.SMOOTH), 0.22)
    base_rgb = ImageEnhance.Brightness(base_rgb).enhance(1.22)
    uri = image_to_data_uri(base_rgb)

    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 1024 1024">
      <defs>
        <filter id="softGlow" x="-40%" y="-40%" width="180%" height="180%">
          <feGaussianBlur stdDeviation="10" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <filter id="bigGlow" x="-60%" y="-60%" width="220%" height="220%">
          <feGaussianBlur stdDeviation="24"/>
        </filter>
        <filter id="chitinGrain">
          <feTurbulence type="fractalNoise" baseFrequency="0.035" numOctaves="3" seed="7" result="n"/>
          <feColorMatrix type="matrix" values="0 0 0 0 0.7  0 0 0 0 0.85  0 0 0 0 1  0 0 0 0.08 0"/>
        </filter>
        <!-- Alien pale silver-chitin brow fade (100% seamless blend into AI cranium!) -->
        <linearGradient id="chitinFace" x1="0.2" y1="0" x2="0.4" y2="1">
          <stop offset="0%" stop-color="#C8DCF4" stop-opacity="0"/>
          <stop offset="32%" stop-color="#B8CCE6" stop-opacity="0.72"/>
          <stop offset="70%" stop-color="#7686A4" stop-opacity="0.96"/>
          <stop offset="100%" stop-color="#3C4660" stop-opacity="1"/>
        </linearGradient>
        <!-- Lacquered obsidian alien visor-helm faceplate (ZERO Oakley shades, ZERO human nose!) -->
        <linearGradient id="visorShell" x1="0.05" y1="0.15" x2="0.95" y2="0.85">
          <stop offset="0%" stop-color="#5CE8FF"/>
          <stop offset="10%" stop-color="#263B54"/>
          <stop offset="38%" stop-color="#141C2B"/>
          <stop offset="72%" stop-color="#222A40"/>
          <stop offset="92%" stop-color="#455678"/>
          <stop offset="100%" stop-color="#1B2233"/>
        </linearGradient>
        <!-- Lower seamless sculpted alien respirator carapace replacing human nose & mouth -->
        <linearGradient id="lowerMask" x1="0.12" y1="0.1" x2="0.88" y2="0.9">
          <stop offset="0%" stop-color="#A6E6FF"/>
          <stop offset="16%" stop-color="#6B7E9E"/>
          <stop offset="48%" stop-color="#38445E"/>
          <stop offset="82%" stop-color="#23293E"/>
          <stop offset="100%" stop-color="#181D2E"/>
        </linearGradient>
        <linearGradient id="cyanSlit" x1="0" y1="0" x2="1" y2="0">
          <stop offset="0%" stop-color="#78FFFF"/>
          <stop offset="50%" stop-color="#FFFFFF"/>
          <stop offset="100%" stop-color="#2CE8FF"/>
        </linearGradient>
        <radialGradient id="rimWash" cx="25%" cy="38%" r="55%">
          <stop offset="0%" stop-color="#4EF4FF" stop-opacity="0.28"/>
          <stop offset="60%" stop-color="#28C8FF" stop-opacity="0.08"/>
          <stop offset="100%" stop-color="#28C8FF" stop-opacity="0"/>
        </radialGradient>
      </defs>

      <!-- Underlying AI mothership bridge + Vex cranium & ceremonial collar -->
      <image href="{uri}" x="0" y="0" width="1024" height="1024"/>
      <rect x="0" y="0" width="1024" height="1024" fill="url(#rimWash)"/>

      <!-- Seamless sculpted alien upper brow integration (feathered top fade, zero seam!) -->
      <path d="M 314,224 C 365,172 486,168 574,214 C 606,238 620,274 606,312 L 560,336 L 304,315 C 298,282 302,248 314,224 Z"
            fill="url(#chitinFace)"/>
      <!-- Cranial sensor ridge arcs -->
      <path d="M 358,214 C 410,192 496,198 552,235" fill="none" stroke="#98ECFF" stroke-width="4" opacity="0.65" stroke-linecap="round"/>
      <path d="M 342,244 C 398,224 486,232 544,264" fill="none" stroke="#364666" stroke-width="5" opacity="0.7" stroke-linecap="round"/>

      <!-- Seamless Alien Lower Respirator Carapace (completely covers human nose, lips, and cheek hollow!) -->
      <path d="M 294,358
               C 296,422 316,512 356,574
               C 380,608 424,614 468,588
               C 526,554 576,496 594,418
               L 606,348 L 460,340 Z"
            fill="url(#lowerMask)"/>
      <!-- Sculpted biomechanical jaw plates & bright left cyan rim highlight -->
      <path d="M 304,370 C 310,444 334,522 368,574 C 386,596 410,598 426,584 C 384,524 366,456 364,376 Z"
            fill="url(#chitinFace)" opacity="0.72"/>
      <!-- Crisp cyan rim edge carving left alien jaw profile -->
      <path d="M 299,366 C 304,442 325,522 362,576 C 378,598 402,602 422,594"
            fill="none" stroke="#6CF6FF" stroke-width="6" opacity="0.78" stroke-linecap="round"/>
      <!-- Recessed sleek alien gill/respirator chevrons (replaces mouth cleanly!) -->
      <path d="M 346,470 L 388,488 L 444,474" fill="none" stroke="#182030" stroke-width="7" stroke-linecap="round"/>
      <path d="M 352,472 L 388,487 L 438,476" fill="none" stroke="#42E8FF" stroke-width="2.5" opacity="0.75" stroke-linecap="round"/>
      <path d="M 354,504 L 392,520 L 440,506" fill="none" stroke="#182030" stroke-width="6" stroke-linecap="round"/>
      <path d="M 359,505 L 392,519 L 434,508" fill="none" stroke="#36D8FF" stroke-width="2" opacity="0.6" stroke-linecap="round"/>
      <path d="M 366,538 L 396,550 L 432,538" fill="none" stroke="#182030" stroke-width="5" stroke-linecap="round"/>
      <!-- Central alien keel crease (smooth sculptural plane break, zero nose!) -->
      <path d="M 374,394 C 374,458 386,526 398,582" fill="none" stroke="#B6ECFF" stroke-width="3" opacity="0.55" stroke-linecap="round"/>

      <!-- Full Seamless Lacquered-Obsidian Harvester Visor-Helm (wraps brow to temporal neural ear-pods!) -->
      <path d="M 294,284
               C 340,256 462,254 548,284
               C 594,298 634,312 652,326
               L 642,374
               C 594,378 552,396 502,418
               C 448,440 380,444 334,424
               C 302,410 282,380 282,340
               C 282,312 284,294 294,284 Z"
            fill="url(#visorShell)"/>
      <!-- Glossy curved specular dome reflection across visor-helm -->
      <path d="M 308,292 C 362,268 468,268 540,296 C 510,318 398,322 302,314 Z"
            fill="#A8ECFF" opacity="0.22"/>
      <!-- Metallic upper brow rim bevel -->
      <path d="M 294,284 C 344,256 466,256 552,286 C 588,298 622,310 646,322"
            fill="none" stroke="#90F0FF" stroke-width="5" opacity="0.82" stroke-linecap="round"/>
      <!-- Lower visor-plate seam catchlight -->
      <path d="M 294,388 C 334,422 408,434 494,412 C 542,396 588,376 636,370"
            fill="none" stroke="#52D8FF" stroke-width="3.5" opacity="0.65" stroke-linecap="round"/>

      <!-- Deep Recessed Piercing Electric-Cyan Alien Slit Optics (Asymmetric 3/4 perspective!) -->
      <!-- Ambient cyan glow cast by visor slits -->
      <ellipse cx="322" cy="348" rx="46" ry="26" fill="#2CE8FF" opacity="0.42" filter="url(#bigGlow)"/>
      <ellipse cx="446" cy="350" rx="68" ry="28" fill="#2CE8FF" opacity="0.52" filter="url(#bigGlow)"/>

      <!-- Left far optic slit -->
      <path d="M 294,340 L 348,346 L 342,360 L 298,354 Z" fill="#0B1826"/>
      <path d="M 297,344 L 344,349 L 339,357 L 300,352 Z" fill="url(#cyanSlit)" filter="url(#softGlow)"/>
      <!-- Right near optic slit (sleek sharp alien taper) -->
      <path d="M 384,348 L 504,332 L 494,358 L 392,364 Z" fill="#0B1826"/>
      <path d="M 390,351 L 496,338 L 486,354 L 396,360 Z" fill="url(#cyanSlit)" filter="url(#softGlow)"/>
      <!-- Subtle central telemetry micro-dot between optics -->
      <polygon points="366,342 374,352 366,362 358,352" fill="#78FFFF" opacity="0.85" filter="url(#softGlow)"/>

      <!-- High-contrast cyan rim catchlight on ceremonial collar left shoulder -->
      <path d="M 186,770 C 244,740 310,722 362,704" fill="none" stroke="#6CF6FF" stroke-width="6" opacity="0.65" stroke-linecap="round"/>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=False, bg_hex="080C14")


# ===========================================================================
# PART 3 — v4 ARTICULATED ANIMATION SPRITES (6 NEW -> 22/22 TOTAL!)
# ===========================================================================
def build_ship6_halo_ring() -> Image.Image:
    """
    SOLARIS-0 ROTATING SOLAR ASTROLABE HALO RING (1024x1024 -> 256x256 POT, centered on (128,128))
    Ornate translucent brushed-gold, sculpted ivory/obsidian, and glowing electric-turquoise (#32F5D0)
    segmented Precursor solar ring designed for silky 360-deg rotation behind SOLARIS-0!
    """
    w, h = 1024, 1024
    # Generate 4 cardinal diamond rune nodes + 4 ordinal brushed-gold segmented arcs
    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 1024 1024">
      <defs>
        <filter id="ringMetal">
          <feTurbulence type="fractalNoise" baseFrequency="0.045" numOctaves="3" seed="61"/>
          <feColorMatrix type="matrix" values="0 0 0 0 0.96  0 0 0 0 0.84  0 0 0 0 0.48  0 0 0 0.11 0"/>
        </filter>
        <filter id="glowCyanR" x="-40%" y="-40%" width="180%" height="180%">
          <feGaussianBlur stdDeviation="12" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <linearGradient id="goldArcA" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#FFF7C8"/>
          <stop offset="28%" stop-color="#F2BD40"/>
          <stop offset="65%" stop-color="#BA7818"/>
          <stop offset="100%" stop-color="#76480E"/>
        </linearGradient>
        <linearGradient id="goldArcB" x1="1" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#FCE48A"/>
          <stop offset="45%" stop-color="#D29224"/>
          <stop offset="100%" stop-color="#6A3E0C"/>
        </linearGradient>
        <radialGradient id="runeGem" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#FFFFFF"/>
          <stop offset="32%" stop-color="#96FFFF"/>
          <stop offset="70%" stop-color="#22E8D4"/>
          <stop offset="100%" stop-color="#0B6270"/>
        </radialGradient>
        <linearGradient id="cyanTrack" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#8CFFFF" stop-opacity="0.88"/>
          <stop offset="50%" stop-color="#22E8D4" stop-opacity="0.62"/>
          <stop offset="100%" stop-color="#FFE488" stop-opacity="0.82"/>
        </linearGradient>
      </defs>

      <!-- Subtle luminous inner cyan-gold energy orbital filament (bridges segments seamlessly!) -->
      <circle cx="512" cy="512" r="362" fill="none" stroke="url(#cyanTrack)" stroke-width="10" opacity="0.72" filter="url(#glowCyanR)"/>
      <circle cx="512" cy="512" r="312" fill="none" stroke="#F4C44E" stroke-width="6" stroke-dasharray="58 24" opacity="0.68"/>
      <circle cx="512" cy="512" r="416" fill="none" stroke="#FFE69A" stroke-width="5" stroke-dasharray="110 54" opacity="0.58"/>

      <!-- 4 Sweeping Beveled Molten-Gold Segmented Astrolabe Arcs (90-deg symmetric!) -->
      <g transform="translate(512, 512)">
        <!-- Quadrant Arc Template repeated at 0, 90, 180, 270 deg -->
        <g id="solArcQuad">
          <!-- Outer tapered brushed molten-gold arc spanning 14 deg -> 76 deg -->
          <path d="M 382,95 A 394,394 0 0,1 95,382 L 82,340 A 350,350 0 0,0 340,82 Z" fill="url(#goldArcA)" opacity="0.92"/>
          <!-- Sunlit upper metallic bevel highlight along arc -->
          <path d="M 378,96 A 390,390 0 0,1 96,378 L 91,364 A 374,374 0 0,0 364,91 Z" fill="#FFF8D8" opacity="0.68"/>
          <!-- Recessed obsidian & pearl-ivory micro-segment inlay -->
          <path d="M 326,174 A 370,370 0 0,1 174,326 L 164,306 A 348,348 0 0,0 306,164 Z" fill="#2A3242" opacity="0.86"/>
          <path d="M 314,186 A 365,365 0 0,1 186,314" fill="none" stroke="#46FFE8" stroke-width="9" stroke-linecap="round" filter="url(#glowCyanR)"/>
          <!-- Subtle inner golden telemetry chevron tick at 45 deg -->
          <polygon points="222,222 254,234 234,254" fill="#FFF2B8" opacity="0.88"/>
        </g>
        <use href="#solArcQuad" transform="rotate(90)"/>
        <use href="#solArcQuad" transform="rotate(180)"/>
        <use href="#solArcQuad" transform="rotate(270)"/>

        <!-- 4 Cardinal Sculpted Gold-Obsidian Diamond Rune Nodes (0, 90, 180, 270 deg!) -->
        <g id="solRuneNode">
          <polygon points="0,-432 36,-376 0,-320 -36,-376" fill="url(#goldArcB)"/>
          <polygon points="0,-418 24,-376 0,-334 -24,-376" fill="#1C2634"/>
          <polygon points="0,-404 17,-376 0,-348 -17,-376" fill="url(#runeGem)" filter="url(#glowCyanR)"/>
          <polygon points="0,-390 8,-376 0,-362 -8,-376" fill="#FFFFFF"/>
        </g>
        <use href="#solRuneNode" transform="rotate(90)"/>
        <use href="#solRuneNode" transform="rotate(180)"/>
        <use href="#solRuneNode" transform="rotate(270)"/>
      </g>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


def build_ship6_thruster_flare() -> Image.Image:
    """
    SOLARIS-0 VOLUMETRIC PLASMA THRUSTER PLUME (1024x1024 -> 256x256 POT, pointing DOWNWARD)
    Smooth painterly cyan-white-to-molten-gold vertical solar jet plume anchored cleanly near
    top-center (y ~ 24 in 256x256) so ShipBridge can stretch & bank twin plumes dynamically!
    """
    w, h = 1024, 1024
    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 1024 1024">
      <defs>
        <filter id="plumeSoft" x="-40%" y="-20%" width="180%" height="140%">
          <feGaussianBlur stdDeviation="26"/>
        </filter>
        <filter id="plumeMed" x="-30%" y="-20%" width="160%" height="140%">
          <feGaussianBlur stdDeviation="12" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <!-- Outer warm solar-gold ionized plasma sheath -->
        <linearGradient id="goldSheath" x1="0.5" y1="0" x2="0.5" y2="1">
          <stop offset="0%" stop-color="#FFE696" stop-opacity="0.88"/>
          <stop offset="28%" stop-color="#F6B838" stop-opacity="0.72"/>
          <stop offset="68%" stop-color="#E67A18" stop-opacity="0.34"/>
          <stop offset="100%" stop-color="#CC520C" stop-opacity="0"/>
        </linearGradient>
        <!-- Mid electric-turquoise plasma column -->
        <linearGradient id="turqColumn" x1="0.5" y1="0" x2="0.5" y2="1">
          <stop offset="0%" stop-color="#E6FFFF" stop-opacity="0.98"/>
          <stop offset="22%" stop-color="#48FFE8" stop-opacity="0.92"/>
          <stop offset="62%" stop-color="#1ACCE0" stop-opacity="0.58"/>
          <stop offset="100%" stop-color="#0E88B8" stop-opacity="0"/>
        </linearGradient>
        <!-- Blazing white-cyan fusion core -->
        <linearGradient id="whiteCore" x1="0.5" y1="0" x2="0.5" y2="1">
          <stop offset="0%" stop-color="#FFFFFF" stop-opacity="1"/>
          <stop offset="40%" stop-color="#D2FFFF" stop-opacity="0.94"/>
          <stop offset="82%" stop-color="#48F4E8" stop-opacity="0.36"/>
          <stop offset="100%" stop-color="#48F4E8" stop-opacity="0"/>
        </linearGradient>
        <radialGradient id="nozzleBulb" cx="50%" cy="40%" r="55%">
          <stop offset="0%" stop-color="#FFFFFF" stop-opacity="1"/>
          <stop offset="45%" stop-color="#8CFFFF" stop-opacity="0.88"/>
          <stop offset="82%" stop-color="#FFD468" stop-opacity="0.35"/>
          <stop offset="100%" stop-color="#FFD468" stop-opacity="0"/>
        </radialGradient>
      </defs>

      <!-- 1. Outer Volumetric Molten-Gold Ionized Plume Sheath (soft painterly taper, stays inside margins!) -->
      <path d="M 512,72
               C 656,78 738,164 714,328
               C 686,522 612,746 512,928
               C 412,746 338,522 310,328
               C 286,164 368,78 512,72 Z"
            fill="url(#goldSheath)" filter="url(#plumeSoft)"/>

      <!-- 2. Mid Sculpted Electric-Turquoise Plasma Column -->
      <path d="M 512,78
               C 618,86 672,162 648,306
               C 622,476 574,690 512,874
               C 450,690 402,476 376,306
               C 352,162 406,86 512,78 Z"
            fill="url(#turqColumn)" filter="url(#plumeMed)"/>

      <!-- 3. Mach-Diamond Shock Rings cascading downward inside plasma jet -->
      <g opacity="0.85" filter="url(#plumeMed)">
        <polygon points="512,188 574,264 512,340 450,264" fill="#E8FFFF" opacity="0.82"/>
        <polygon points="512,356 558,432 512,508 466,432" fill="#FFF2B8" opacity="0.72"/>
        <polygon points="512,524 544,592 512,660 480,592" fill="#9CFFFF" opacity="0.54"/>
      </g>

      <!-- 4. Blazing White-Cyan Top Emitter Bulb & Inner Core Needle -->
      <ellipse cx="512" cy="154" rx="146" ry="74" fill="url(#nozzleBulb)"/>
      <path d="M 512,92
               C 574,98 602,148 584,252
               C 564,376 538,522 512,668
               C 486,522 460,376 440,252
               C 422,148 450,98 512,92 Z"
            fill="url(#whiteCore)"/>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


def build_boss_valkyrie_bay_open() -> Image.Image:
    """
    HIVE-CARRIER VALKYRIE — FRAME 2 ANIMATED (`boss_valkyrie_bay_open.png`, 1536x768 -> 512x256 POT)
    EXACT pixel-locked 2nd animation frame of `boss_valkyrie.png`:
      - Identical hull, olive carapace, dorsal turret & VTOL nacelle (0.00px jitter!)
      - Ventral Hive-Bay blast doors swung WIDE OPEN with visible hydraulic struts!
      - Blazing molten-amber / white-gold active drone-launch floodlights!
      - Overheated white-gold rear VTOL exhaust glow & pulsing red-amber bridge/turret alerts!
    """
    base_path = OUT_DIR / "boss_valkyrie.png"
    base = Image.open(base_path).convert("RGBA") if base_path.exists() else build_boss_valkyrie()
    w, h = base.size  # 1536 x 768
    uri = image_to_data_uri(base)

    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 1536 768">
      <defs>
        <filter id="launchGlow" x="-40%" y="-40%" width="180%" height="180%">
          <feGaussianBlur stdDeviation="14" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <filter id="softGlowV"><feGaussianBlur stdDeviation="10"/></filter>
        <linearGradient id="superBay" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#FFFFFF"/>
          <stop offset="22%" stop-color="#FFF2A8"/>
          <stop offset="56%" stop-color="#FFA024"/>
          <stop offset="100%" stop-color="#E64A12"/>
        </linearGradient>
        <linearGradient id="launchBeam" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#FFFBE0" stop-opacity="0.95"/>
          <stop offset="55%" stop-color="#FFA82C" stop-opacity="0.58"/>
          <stop offset="100%" stop-color="#FF6618" stop-opacity="0"/>
        </linearGradient>
        <linearGradient id="doorSteel" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#96A4B4"/>
          <stop offset="48%" stop-color="#4A5664"/>
          <stop offset="100%" stop-color="#262D36"/>
        </linearGradient>
        <linearGradient id="doorOchre" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#FFE07D"/>
          <stop offset="100%" stop-color="#C4801E"/>
        </linearGradient>
        <radialGradient id="overheatVtol" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#FFFFFF"/>
          <stop offset="38%" stop-color="#FFF0A8"/>
          <stop offset="72%" stop-color="#FF881C"/>
          <stop offset="100%" stop-color="#D83A0E" stop-opacity="0"/>
        </radialGradient>
        <clipPath id="bayMouthClip">
          <path d="M 480,414 L 1056,414 L 1084,524 L 1044,544 L 446,544 L 434,494 Z"/>
        </clipPath>
      </defs>

      <!-- 1. Exact Pixel-Locked Frame-1 Base Hull -->
      <image href="{uri}" x="0" y="0" width="1536" height="768"/>

      <!-- 2. Supercharged Active Launch Ventral Hive-Bay Interior (WIDE OPEN w/ Blazing Amber Launch Rails!) -->
      <g clip-path="url(#bayMouthClip)">
        <rect x="434" y="414" width="654" height="132" fill="url(#superBay)"/>
        <!-- Blazing vertical active launch floodlight sheets in each bay stall -->
        <polygon points="552,414 644,414 656,544 540,544" fill="url(#launchBeam)"/>
        <polygon points="676,414 768,414 780,544 664,544" fill="url(#launchBeam)"/>
        <polygon points="800,414 892,414 904,544 788,544" fill="url(#launchBeam)"/>
        <polygon points="924,414 1016,414 1028,544 912,544" fill="url(#launchBeam)"/>
        <!-- Stall dividers strongly backlit by hot orange launch flash -->
        <rect x="526" y="414" width="20" height="130" fill="#2A1C16"/>
        <rect x="650" y="414" width="20" height="130" fill="#2A1C16"/>
        <rect x="774" y="414" width="20" height="130" fill="#2A1C16"/>
        <rect x="898" y="414" width="20" height="130" fill="#2A1C16"/>
        <!-- Overhead white-hot launch strip lights + twin glowing amber-white drone catapult rails per stall -->
        <rect x="554" y="420" width="88" height="18" rx="4" fill="#FFFFFF" filter="url(#launchGlow)"/>
        <rect x="678" y="420" width="88" height="18" rx="4" fill="#FFFFFF" filter="url(#launchGlow)"/>
        <rect x="802" y="420" width="88" height="18" rx="4" fill="#FFFFFF" filter="url(#launchGlow)"/>
        <rect x="926" y="420" width="88" height="18" rx="4" fill="#FFFFFF" filter="url(#launchGlow)"/>
        <!-- Bold downward glowing launch guide rails + active amber drop chevrons -->
        <g fill="#FFFBE4" filter="url(#launchGlow)">
          <rect x="576" y="438" width="10" height="104"/><rect x="610" y="438" width="10" height="104"/>
          <rect x="700" y="438" width="10" height="104"/><rect x="734" y="438" width="10" height="104"/>
          <rect x="824" y="438" width="10" height="104"/><rect x="858" y="438" width="10" height="104"/>
          <rect x="948" y="438" width="10" height="104"/><rect x="982" y="438" width="10" height="104"/>
        </g>
        <g fill="#FFFFFF" opacity="0.92">
          <polygon points="582,478 614,478 598,498"/><polygon points="582,508 614,508 598,528"/>
          <polygon points="706,478 738,478 722,498"/><polygon points="706,508 738,508 722,528"/>
          <polygon points="830,478 862,478 846,498"/><polygon points="830,508 862,508 846,528"/>
          <polygon points="954,478 986,478 970,498"/><polygon points="954,508 986,508 970,528"/>
        </g>
      </g>

      <!-- 3. WIDE-OPEN Heavy Armored Ventral Blast Doors + Gleaming Hydraulic Struts (dramatically readable!) -->
      <!-- Bright downward active hangar floodlight apron spilling out of open bay mouth -->
      <polygon points="468,534 1022,534 1068,618 422,618" fill="url(#launchBeam)" opacity="0.88"/>
      <!-- Left wide-open blast door (~46 deg) + double chrome hydraulic actuator struts -->
      <line x1="498" y1="534" x2="444" y2="616" stroke="#DCE6F0" stroke-width="12" stroke-linecap="round"/>
      <line x1="536" y1="536" x2="494" y2="594" stroke="#8FA0B2" stroke-width="9" stroke-linecap="round"/>
      <polygon points="462,532 612,550 572,608 408,634 382,608" fill="url(#doorSteel)"/>
      <polygon points="406,602 558,572 544,592 396,620" fill="url(#doorOchre)"/>
      <polygon points="466,538 600,554 590,566 458,552" fill="#FFF2B8" opacity="0.72"/>
      <!-- Right wide-open blast door (~46 deg) + double chrome hydraulic actuator struts -->
      <line x1="992" y1="534" x2="1046" y2="616" stroke="#DCE6F0" stroke-width="12" stroke-linecap="round"/>
      <line x1="954" y1="536" x2="996" y2="594" stroke="#8FA0B2" stroke-width="9" stroke-linecap="round"/>
      <polygon points="1028,532 878,550 918,608 1082,634 1108,608" fill="url(#doorSteel)"/>
      <polygon points="1084,602 932,572 946,592 1094,620" fill="url(#doorOchre)"/>
      <polygon points="1024,538 890,554 900,566 1032,552" fill="#FFF2B8" opacity="0.72"/>

      <!-- 4. Active Launch Alert Lights on Dorsal Turret, Side Fuselage, Gimbal Collar & Forward Bridge Visor -->
      <circle cx="308" cy="412" r="10" fill="#FFF0A8" filter="url(#launchGlow)"/>
      <rect x="646" y="132" width="44" height="12" rx="3" fill="#FFF2B8" filter="url(#launchGlow)"/>
      <rect x="706" y="132" width="44" height="12" rx="3" fill="#FFF2B8" filter="url(#launchGlow)"/>
      <circle cx="886" cy="96" r="10" fill="#FFE69A" filter="url(#launchGlow)"/>
      <circle cx="816" cy="355" r="11" fill="#FFF0A8" filter="url(#launchGlow)"/>
      <circle cx="852" cy="355" r="11" fill="#FF5522" filter="url(#launchGlow)"/>
      <circle cx="888" cy="355" r="11" fill="#9CFFFF" filter="url(#launchGlow)"/>
      <!-- Supercharged forward prow visor flare -->
      <polygon points="1192,306 1320,342 1330,356 1200,346" fill="#FFE488" opacity="0.65" filter="url(#softGlowV)"/>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


def build_boss_icarus_pulse() -> Image.Image:
    """
    PROJECT ICARUS — FRAME 2 ANIMATED (`boss_icarus_pulse.png`, 1280x714 -> 512x256 POT)
    EXACT pixel-locked 2nd animation frame of `boss_icarus.png`:
      - Identical riveted brushed-titanium hull (0.00px jitter!)
      - Shifted rotating electric-cyan navigational rim strobes across saucer equator!
      - Supercharged 3 perimeter tether ports with concentric white-cyan plasma rings!
      - Blazing ventral anti-grav propulsion core & glowing hot side intake cowlings!
    """
    base_path = OUT_DIR / "boss_icarus.png"
    base = Image.open(base_path).convert("RGBA") if base_path.exists() else build_boss_icarus()
    w, h = base.size  # 1280 x 714
    uri = image_to_data_uri(base)

    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}">
      <defs>
        <filter id="icGlow" x="-50%" y="-50%" width="200%" height="200%">
          <feGaussianBlur stdDeviation="12" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <filter id="icSoft"><feGaussianBlur stdDeviation="16"/></filter>
        <radialGradient id="superCyanPort" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#FFFFFF"/>
          <stop offset="30%" stop-color="#A8FFFF"/>
          <stop offset="65%" stop-color="#22DCFF"/>
          <stop offset="100%" stop-color="#1488CC" stop-opacity="0"/>
        </radialGradient>
        <radialGradient id="antiGravSurge" cx="50%" cy="48%" r="52%">
          <stop offset="0%" stop-color="#FFFFFF"/>
          <stop offset="28%" stop-color="#B8FFFF"/>
          <stop offset="56%" stop-color="#38B8FF"/>
          <stop offset="82%" stop-color="#FFA82C" stop-opacity="0.72"/>
          <stop offset="100%" stop-color="#FF6618" stop-opacity="0"/>
        </radialGradient>
        <radialGradient id="intakeHeat" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#FFF4C2"/>
          <stop offset="38%" stop-color="#FF6E24"/>
          <stop offset="76%" stop-color="#CC1A28" stop-opacity="0.78"/>
          <stop offset="100%" stop-color="#880C18" stop-opacity="0"/>
        </radialGradient>
      </defs>

      <!-- 1. Exact Pixel-Locked Frame-1 Base Hull -->
      <image href="{uri}" x="0" y="0" width="{w}" height="{h}"/>

      <!-- 2. Supercharged 3 Perimeter Tether Ports (Left Rim, Right Rim, Dorsal Crown!) -->
      <g transform="translate(102, 355) rotate(-14)">
        <ellipse cx="0" cy="0" rx="48" ry="40" fill="url(#superCyanPort)" filter="url(#icGlow)"/>
        <ellipse cx="0" cy="0" rx="22" ry="18" fill="none" stroke="#E4FFFF" stroke-width="4"/>
        <ellipse cx="0" cy="0" rx="12" ry="10" fill="#FFFFFF"/>
      </g>
      <g transform="translate(1178, 355) rotate(14)">
        <ellipse cx="0" cy="0" rx="48" ry="40" fill="url(#superCyanPort)" filter="url(#icGlow)"/>
        <ellipse cx="0" cy="0" rx="22" ry="18" fill="none" stroke="#E4FFFF" stroke-width="4"/>
        <ellipse cx="0" cy="0" rx="12" ry="10" fill="#FFFFFF"/>
      </g>
      <g transform="translate(640, 174)">
        <ellipse cx="0" cy="0" rx="56" ry="34" fill="url(#superCyanPort)" filter="url(#icGlow)"/>
        <ellipse cx="0" cy="0" rx="28" ry="15" fill="none" stroke="#E4FFFF" stroke-width="4"/>
        <ellipse cx="0" cy="0" rx="14" ry="8" fill="#FFFFFF"/>
      </g>

      <!-- 3. Shifted Rotating Electric-Cyan Rim Strobe Lights across Saucer Equator -->
      <g filter="url(#icGlow)">
        <!-- Left-mid, inner-left, center-left, center-right, inner-right, right-mid staggered phase -->
        <ellipse cx="308" cy="408" rx="30" ry="11" transform="rotate(6 308 408)" fill="url(#superCyanPort)"/>
        <ellipse cx="308" cy="408" rx="16" ry="5" transform="rotate(6 308 408)" fill="#FFFFFF"/>

        <ellipse cx="458" cy="428" rx="34" ry="11" transform="rotate(3 458 428)" fill="url(#superCyanPort)"/>
        <ellipse cx="458" cy="428" rx="18" ry="5" transform="rotate(3 458 428)" fill="#FFFFFF"/>

        <ellipse cx="640" cy="436" rx="42" ry="12" fill="url(#superCyanPort)"/>
        <ellipse cx="640" cy="436" rx="24" ry="5.5" fill="#FFFFFF"/>

        <ellipse cx="822" cy="428" rx="34" ry="11" transform="rotate(-3 822 428)" fill="url(#superCyanPort)"/>
        <ellipse cx="822" cy="428" rx="18" ry="5" transform="rotate(-3 822 428)" fill="#FFFFFF"/>

        <ellipse cx="972" cy="408" rx="30" ry="11" transform="rotate(-6 972 408)" fill="url(#superCyanPort)"/>
        <ellipse cx="972" cy="408" rx="16" ry="5" transform="rotate(-6 972 408)" fill="#FFFFFF"/>
      </g>

      <!-- 4. Incandescent Twin Left & Right Crimson-Gold Side Intake Cowlings -->
      <ellipse cx="196" cy="414" rx="46" ry="54" transform="rotate(-14 196 414)" fill="url(#intakeHeat)" filter="url(#icGlow)"/>
      <ellipse cx="1084" cy="414" rx="46" ry="54" transform="rotate(14 1084 414)" fill="url(#intakeHeat)" filter="url(#icGlow)"/>

      <!-- 5. Blazing Ventral Anti-Grav Propulsion Core Surge + Pulsing Dorsal Antenna Tips -->
      <ellipse cx="640" cy="566" rx="116" ry="54" fill="url(#antiGravSurge)" filter="url(#icGlow)"/>
      <ellipse cx="640" cy="568" rx="68" ry="26" fill="#FFFFFF" opacity="0.86"/>
      <ellipse cx="640" cy="588" rx="88" ry="16" fill="none" stroke="#9CFFFF" stroke-width="5" opacity="0.82"/>
      <!-- Antenna telemetry strobe tips -->
      <circle cx="539" cy="68" r="14" fill="url(#superCyanPort)" filter="url(#icGlow)"/>
      <circle cx="741" cy="68" r="14" fill="url(#superCyanPort)" filter="url(#icGlow)"/>
      <!-- Subtle cockpit HUD glint inside armored visor -->
      <ellipse cx="640" cy="284" rx="92" ry="14" fill="#46F2FF" opacity="0.34" filter="url(#icSoft)"/>
    </svg>
    """
    rendered = render_svg_via_edge(svg, w, h, transparent=True)
    # Clip glow overlays cleanly to Icarus's dilated hull alpha (+8px tight rim) so zero haze drifts into sky!
    hull_mask = base.getchannel("A").filter(ImageFilter.MaxFilter(7))
    rb = bytearray(rendered.tobytes())
    hm = hull_mask.tobytes()
    for i in range(w * h):
        o = i * 4
        rb[o + 3] = (rb[o + 3] * hm[i]) // 255
    return Image.frombytes("RGBA", (w, h), bytes(rb))


def build_boss_nightshade_burn() -> Image.Image:
    """
    NIGHTSHADE-9 — FRAME 2 ANIMATED (`boss_nightshade_burn.png`, 1536x768 -> 512x256 POT)
    EXACT pixel-locked 2nd animation frame of `boss_nightshade.png`:
      - Identical sculpted chitin hull (0.00px jitter!)
      - Supercharged glowing twin cyan-violet prism wing veins racing along armor crevices!
      - Overdriven white-hot scarlet-crimson beak optic, plasma wing blade & ventral intake gills!
      - Flared magenta-cyan Mach afterburner cores tucked cleanly inside rear shrouded nozzles!
    """
    base_path = OUT_DIR / "boss_nightshade.png"
    base = Image.open(base_path).convert("RGBA") if base_path.exists() else build_boss_nightshade()
    w, h = base.size  # 1536 x 768
    uri = image_to_data_uri(base)

    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 1536 768">
      <defs>
        <filter id="burnGlow" x="-40%" y="-40%" width="180%" height="180%">
          <feGaussianBlur stdDeviation="11" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <filter id="burnSoft"><feGaussianBlur stdDeviation="8"/></filter>
        <linearGradient id="prismVein" x1="0" y1="0" x2="1" y2="0">
          <stop offset="0%" stop-color="#A858FF"/>
          <stop offset="45%" stop-color="#4CF4FF"/>
          <stop offset="100%" stop-color="#FFFFFF"/>
        </linearGradient>
        <linearGradient id="afterburnJet" x1="1" y1="0.5" x2="0" y2="0.5">
          <stop offset="0%" stop-color="#FFFFFF"/>
          <stop offset="28%" stop-color="#88FFFF"/>
          <stop offset="62%" stop-color="#FF32B8"/>
          <stop offset="100%" stop-color="#9A20FF" stop-opacity="0"/>
        </linearGradient>
        <linearGradient id="hotCrimson" x1="0" y1="0" x2="1" y2="0">
          <stop offset="0%" stop-color="#FF4678"/>
          <stop offset="50%" stop-color="#FFF2F6"/>
          <stop offset="100%" stop-color="#FF2850"/>
        </linearGradient>
        <clipPath id="nsHullClip">
          <path d="M 196,356 C 272,304 420,256 568,236 C 680,218 820,218 994,248 C 1152,276 1316,332 1456,396 C 1384,424 1266,438 1148,442 C 1020,478 860,516 686,522 C 538,510 388,476 196,422 Z"/>
        </clipPath>
      </defs>

      <!-- 1. Flared Magenta-Cyan Mach Afterburner Cones (strictly inside x>=96 so 0px left expansion!) -->
      <g>
        <polygon points="232,314 102,338 232,362" fill="url(#afterburnJet)" filter="url(#burnGlow)"/>
        <polygon points="222,326 126,338 222,350" fill="#FFFFFF" opacity="0.95"/>
        <polygon points="232,396 96,422 232,448" fill="url(#afterburnJet)" filter="url(#burnGlow)"/>
        <polygon points="222,410 120,422 222,434" fill="#FFFFFF" opacity="0.95"/>
      </g>

      <!-- 2. Exact Pixel-Locked Frame-1 Base Hull -->
      <image href="{uri}" x="0" y="0" width="1536" height="768"/>

      <!-- 3. Supercharged Rear Nozzle Glow Cores -->
      <polygon points="158,322 232,318 232,358 158,354" fill="url(#afterburnJet)" opacity="0.92"/>
      <polygon points="150,402 232,400 232,444 150,438" fill="url(#afterburnJet)" opacity="0.92"/>

      <!-- 4. Supercharged Twin Cyan-Violet Prism Wing Veins & Overdriven Energy Conduits (clipped inside hull!) -->
      <g clip-path="url(#nsHullClip)">
        <!-- Crackling electric-cyan/violet veins branching from dorsal & ventral prism crystals along chitin seams -->
        <path d="M 358,288 C 460,260 562,254 662,276 C 728,292 742,336 604,366"
              fill="none" stroke="url(#prismVein)" stroke-width="9" stroke-linecap="round" filter="url(#burnGlow)"/>
        <path d="M 662,276 C 786,254 912,262 1004,296 C 1022,324 988,352 912,364"
              fill="none" stroke="url(#prismVein)" stroke-width="7" stroke-linecap="round" filter="url(#burnGlow)"/>
        <path d="M 378,438 C 474,458 552,462 614,456 C 696,448 764,432 880,418"
              fill="none" stroke="url(#prismVein)" stroke-width="8" stroke-linecap="round" filter="url(#burnGlow)"/>

        <!-- Blazing supercharged dorsal & ventral holographic prism cores -->
        <ellipse cx="662" cy="276" rx="92" ry="38" fill="#52F4FF" opacity="0.48" filter="url(#burnGlow)"/>
        <path d="M 608,274 C 642,258 692,256 718,272 C 692,288 642,290 608,274 Z" fill="#FFFFFF"/>
        <ellipse cx="614" cy="456" rx="88" ry="34" fill="#52F4FF" opacity="0.46" filter="url(#burnGlow)"/>
        <path d="M 562,456 C 596,442 644,442 668,456 C 644,470 596,470 562,456 Z" fill="#FFFFFF"/>

        <!-- Overdriven white-hot scarlet-crimson side plasma blade & beak optic -->
        <path d="M 304,402 C 562,370 946,368 1338,394 C 1072,396 648,398 304,414 Z"
              fill="url(#hotCrimson)" filter="url(#burnGlow)"/>
        <path d="M 1112,336 C 1182,342 1254,354 1308,370 C 1258,380 1186,374 1122,358 Z"
              fill="#FFFFFF" opacity="0.92" filter="url(#burnGlow)"/>
        <!-- Overheated ventral intake gill vents -->
        <path d="M 750,472 L 790,466 L 780,482 L 742,484 Z M 798,466 L 840,460 L 830,476 L 790,480 Z M 846,458 L 888,452 L 878,470 L 838,474 Z"
              fill="#FFF2D6" filter="url(#burnGlow)"/>
        <!-- Canopy cyan-violet HUD shimmer -->
        <path d="M 786,268 C 864,268 952,276 1012,292 C 946,304 858,302 778,288 Z"
              fill="#84F6FF" opacity="0.52" filter="url(#burnSoft)"/>
      </g>

      <!-- Supercharged dorsal & ventral tail fin crimson plasma highlights -->
      <polygon points="198,248 394,288 378,300 226,264" fill="#FFE6EE" opacity="0.72" filter="url(#burnSoft)"/>
      <polygon points="156,596 530,480 502,468 192,566" fill="#FFE6EE" opacity="0.65" filter="url(#burnSoft)"/>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


def build_boss_archon_ring() -> Image.Image:
    """
    ARCHON-ZERO SACRED PRECURSOR ASTROLABE RING (1024x1024 -> 512x512 POT, centered on (256,256))
    Sculpted weathered burnished-gold & carved dark-obsidian ancient orbital astrolabe ring with
    8 glowing electric-turquoise (#32F5D0) rune nodes around a wide empty transparent center —
    designed for true dual CW/CCW counter-rotating orbital animation behind `boss_archon.webp`!
    """
    w, h = 1024, 1024
    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 1024 1024">
      <defs>
        <filter id="archGoldTex">
          <feTurbulence type="fractalNoise" baseFrequency="0.042" numOctaves="4" seed="83"/>
          <feColorMatrix type="matrix" values="0 0 0 0 0.94  0 0 0 0 0.80  0 0 0 0 0.44  0 0 0 0.14 0"/>
        </filter>
        <filter id="glowArchRune" x="-45%" y="-45%" width="190%" height="190%">
          <feGaussianBlur stdDeviation="11" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <linearGradient id="archGoldMain" x1="0.1" y1="0.05" x2="0.9" y2="0.95">
          <stop offset="0%" stop-color="#FFF6C4"/>
          <stop offset="24%" stop-color="#EEB83C"/>
          <stop offset="56%" stop-color="#B07016"/>
          <stop offset="84%" stop-color="#E4AC34"/>
          <stop offset="100%" stop-color="#643A0C"/>
        </linearGradient>
        <linearGradient id="archObsid" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#4A5466"/>
          <stop offset="48%" stop-color="#262E3C"/>
          <stop offset="100%" stop-color="#1A202B"/>
        </linearGradient>
        <linearGradient id="archIvory" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#F6F0DC"/>
          <stop offset="55%" stop-color="#C8BEA4"/>
          <stop offset="100%" stop-color="#766C5A"/>
        </linearGradient>
        <radialGradient id="archRuneGem" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#FFFFFF"/>
          <stop offset="30%" stop-color="#96FFFF"/>
          <stop offset="68%" stop-color="#22E8D4"/>
          <stop offset="100%" stop-color="#0A5C68"/>
        </radialGradient>
        <!-- Annular clip strictly covering opaque ring body (r=360..422, strictly inside r=358..425 solid tracks) -->
        <clipPath id="ringBandClip">
          <path fill-rule="evenodd" d="M 512,90 A 422,422 0 1,0 512,934 A 422,422 0 1,0 512,90 Z M 512,152 A 360,360 0 1,1 512,872 A 360,360 0 1,1 512,152 Z"/>
        </clipPath>
      </defs>

      <!-- 1. Main Layered Sculpted Obsidian & Molten-Gold Astrolabe Wheel (wide empty center r>=270!) -->
      <!-- Outer carved obsidian structural backing ring -->
      <circle cx="512" cy="512" r="392" fill="none" stroke="url(#archObsid)" stroke-width="58"/>
      <!-- Stepped brushed molten-gold outer & inner bevel tracks -->
      <circle cx="512" cy="512" r="416" fill="none" stroke="url(#archGoldMain)" stroke-width="18"/>
      <circle cx="512" cy="512" r="366" fill="none" stroke="url(#archGoldMain)" stroke-width="16"/>
      <circle cx="512" cy="512" r="423" fill="none" stroke="#FFF8D8" stroke-width="4" opacity="0.68"/>
      <!-- Delicate inner sacred-geometry orbit track + cyan harmonic thread -->
      <circle cx="512" cy="512" r="326" fill="none" stroke="#EAB63C" stroke-width="8" stroke-dasharray="72 32" opacity="0.82"/>
      <circle cx="512" cy="512" r="392" fill="none" stroke="#32F5D0" stroke-width="6" stroke-dasharray="46 38" opacity="0.72" filter="url(#glowArchRune)"/>

      <!-- Weathered brushed ancient-gold surface texture strictly clipped to ring band -->
      <rect x="64" y="64" width="896" height="896" filter="url(#archGoldTex)" clip-path="url(#ringBandClip)"/>

      <!-- 2. 4 Heavy Cardinal Monolith Keystone Anchors (0, 90, 180, 270 deg) + 4 Ordinal Ivory Nodes (45..315 deg) -->
      <g transform="translate(512, 512)">
        <g id="cardinalKeystone">
          <!-- Stepped molten-gold & obsidian monolith keystone protruding cleanly on outer rim -->
          <polygon points="-44,-444 44,-444 64,-394 42,-336 -42,-336 -64,-394" fill="url(#archGoldMain)"/>
          <polygon points="-32,-432 32,-432 48,-394 30,-348 -30,-348 -48,-394" fill="url(#archObsid)"/>
          <!-- Ivory ceramic corner inlays -->
          <polygon points="-28,-424 -12,-424 -18,-394 -36,-394" fill="url(#archIvory)"/>
          <polygon points="28,-424 12,-424 18,-394 36,-394" fill="url(#archIvory)"/>
          <!-- Glowing electric-turquoise sacred diamond rune core -->
          <polygon points="0,-422 22,-394 0,-366 -22,-394" fill="url(#archRuneGem)" filter="url(#glowArchRune)"/>
          <polygon points="0,-408 10,-394 0,-380 -10,-394" fill="#FFFFFF"/>
          <!-- Inner pointing golden pointer spur toward center eye -->
          <polygon points="-14,-336 14,-336 0,-294" fill="url(#archGoldMain)"/>
        </g>
        <use href="#cardinalKeystone" transform="rotate(90)"/>
        <use href="#cardinalKeystone" transform="rotate(180)"/>
        <use href="#cardinalKeystone" transform="rotate(270)"/>

        <g id="ordinalNode" transform="rotate(45)">
          <polygon points="-28,-428 28,-428 38,-392 24,-354 -24,-354 -38,-392" fill="url(#archGoldMain)"/>
          <polygon points="-18,-416 18,-416 24,-392 14,-366 -14,-366 -24,-392" fill="url(#archIvory)"/>
          <circle cx="0" cy="-392" r="15" fill="#182230"/>
          <circle cx="0" cy="-392" r="11" fill="url(#archRuneGem)" filter="url(#glowArchRune)"/>
          <circle cx="0" cy="-392" r="5" fill="#FFFFFF"/>
        </g>
        <use href="#ordinalNode" transform="rotate(90)"/>
        <use href="#ordinalNode" transform="rotate(180)"/>
        <use href="#ordinalNode" transform="rotate(270)"/>

        <!-- 8 Fine Sculpted Golden Gear Notches midway between nodes (22.5, 67.5, ... deg) -->
        <g id="gearTick" transform="rotate(22.5)">
          <polygon points="-10,-430 10,-430 14,-408 -14,-408" fill="url(#archGoldMain)"/>
          <rect x="-12" y="-364" width="24" height="14" rx="3" fill="url(#archIvory)" opacity="0.88"/>
        </g>
        <use href="#gearTick" transform="rotate(45)"/>
        <use href="#gearTick" transform="rotate(90)"/>
        <use href="#gearTick" transform="rotate(135)"/>
        <use href="#gearTick" transform="rotate(180)"/>
        <use href="#gearTick" transform="rotate(225)"/>
        <use href="#gearTick" transform="rotate(270)"/>
        <use href="#gearTick" transform="rotate(315)"/>
      </g>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


# ===========================================================================
# PART 2 — 4x-SUPERSAMPLED VOLUMETRIC 2.5D PAINTERLY SKIA RENDERS
# ===========================================================================
def build_boss_valkyrie() -> Image.Image:
    """
    HIVE-CARRIER VALKYRIE (Aerial Drone Mothership Barge — Tough Gritty Military Edition)
    Strict 90 deg orthographic 2D side-profile facing RIGHT (ZERO helicopter rotors!).
    Stepped angular military olive-drab armor carapace (NOT a rounded bus roof!),
    armored dorsal command turret + sensor spine, weathered gunmetal & riveted hull wear,
    soot-streaked rear-left VTOL lift turbines, and deeply recessed shadowed ventral DRONE HIVE-BAY!
    """
    w, h = 1536, 768
    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 1536 768">
      <defs>
        <filter id="metalGrain">
          <feTurbulence type="fractalNoise" baseFrequency="0.055" numOctaves="4" seed="11" result="t"/>
          <feColorMatrix type="matrix" values="0 0 0 0 0.85  0 0 0 0 0.84  0 0 0 0 0.76  0 0 0 0.14 0"/>
        </filter>
        <filter id="darkWear">
          <feTurbulence type="fractalNoise" baseFrequency="0.025" numOctaves="3" seed="5" result="t"/>
          <feColorMatrix type="matrix" values="0 0 0 0 0.08  0 0 0 0 0.09  0 0 0 0 0.06  0 0 0 0.22 0"/>
        </filter>
        <filter id="softBlur"><feGaussianBlur stdDeviation="10"/></filter>
        <filter id="bayShadowBlur"><feGaussianBlur stdDeviation="14"/></filter>
        <filter id="glowAmber" x="-30%" y="-30%" width="160%" height="160%">
          <feGaussianBlur stdDeviation="9" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>

        <!-- Stepped weathered military olive-drab armor carapace -->
        <linearGradient id="oliveCarapace" x1="0.15" y1="0" x2="0.4" y2="1">
          <stop offset="0%" stop-color="#B6BA82"/>
          <stop offset="16%" stop-color="#7A8150"/>
          <stop offset="52%" stop-color="#4B5232"/>
          <stop offset="86%" stop-color="#333822"/>
          <stop offset="100%" stop-color="#262A1B"/>
        </linearGradient>
        <linearGradient id="olivePlateDark" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#6A7144"/>
          <stop offset="60%" stop-color="#3E4429"/>
          <stop offset="100%" stop-color="#282C1C"/>
        </linearGradient>
        <!-- Weathered gunmetal-slate lower chassis & armored side bulkhead -->
        <linearGradient id="gunmetalHull" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#8A98A8"/>
          <stop offset="22%" stop-color="#556270"/>
          <stop offset="66%" stop-color="#353E49"/>
          <stop offset="100%" stop-color="#242A32"/>
        </linearGradient>
        <linearGradient id="vtolPod" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#A4B2C0"/>
          <stop offset="24%" stop-color="#5E6A78"/>
          <stop offset="72%" stop-color="#343D48"/>
          <stop offset="100%" stop-color="#242A32"/>
        </linearGradient>
        <!-- Deep Cavernous Ventral Hive-Bay Interior Gradient -->
        <linearGradient id="hiveBayGlow" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#1E100A"/>
          <stop offset="18%" stop-color="#762A0E"/>
          <stop offset="48%" stop-color="#E66418"/>
          <stop offset="84%" stop-color="#FFA82C"/>
          <stop offset="100%" stop-color="#FFF0B0"/>
        </linearGradient>
        <radialGradient id="bayLamp" cx="50%" cy="20%" r="75%">
          <stop offset="0%" stop-color="#FFF4C2" stop-opacity="0.92"/>
          <stop offset="45%" stop-color="#FF9624" stop-opacity="0.45"/>
          <stop offset="100%" stop-color="#FF7214" stop-opacity="0"/>
        </radialGradient>
        <radialGradient id="turbineFurnace" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#FFF6CE"/>
          <stop offset="42%" stop-color="#FF9826"/>
          <stop offset="82%" stop-color="#B8340E"/>
          <stop offset="100%" stop-color="#36100A"/>
        </radialGradient>
        <linearGradient id="ochreStripe" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#F6CE64"/>
          <stop offset="58%" stop-color="#C88B28"/>
          <stop offset="100%" stop-color="#7E4E14"/>
        </linearGradient>
        <linearGradient id="prowVisor" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#FFEAA4"/>
          <stop offset="35%" stop-color="#FF7620"/>
          <stop offset="85%" stop-color="#A21A10"/>
          <stop offset="100%" stop-color="#440C08"/>
        </linearGradient>
        <linearGradient id="sootStreak" x1="1" y1="0.5" x2="0" y2="0.5">
          <stop offset="0%" stop-color="#16181A" stop-opacity="0.65"/>
          <stop offset="65%" stop-color="#1A1C1E" stop-opacity="0.24"/>
          <stop offset="100%" stop-color="#1A1C1E" stop-opacity="0"/>
        </linearGradient>

        <clipPath id="hullClip">
          <path d="M 102,312 L 222,226 L 368,202 L 464,158 L 882,158 L 998,196 L 1164,218 L 1384,312 L 1438,386 L 1388,458 L 1228,518 L 1060,544 L 418,544 L 222,478 L 102,412 Z"/>
        </clipPath>
        <clipPath id="bayInnerClip">
          <path d="M 484,418 L 1052,418 L 1078,516 L 1040,536 L 452,536 L 440,492 Z"/>
        </clipPath>
      </defs>

      <!-- Far-side armored rear stabilizer fin -->
      <polygon points="150,248 288,210 318,284 176,308" fill="#2A323C"/>

      <!-- Main Angular Brutalist Gunmetal Carrier Chassis -->
      <path d="M 102,312 L 222,226 L 368,202 L 464,158 L 882,158 L 998,196 L 1164,218 L 1384,312 L 1438,386 L 1388,458 L 1228,518 L 1060,544 L 418,544 L 222,478 L 102,412 Z"
            fill="url(#gunmetalHull)"/>

      <!-- Gritty weathered steel + olive paint wear strictly clipped inside hull -->
      <rect x="90" y="140" width="1360" height="420" filter="url(#metalGrain)" clip-path="url(#hullClip)"/>
      <rect x="90" y="140" width="1360" height="420" filter="url(#darkWear)" clip-path="url(#hullClip)"/>

      <!-- TOUGH ANGULAR STEPPED MILITARY OLIVE-DRAB BLAST CARAPACE (ZERO rounded bus roof!) -->
      <!-- Rear stepped dorsal bulkhead -->
      <polygon points="218,258 368,202 478,202 478,308 238,318" fill="url(#olivePlateDark)"/>
      <!-- Heavy raised central armored blast slab (beveled bunker roof!) -->
      <polygon points="444,162 886,162 988,214 964,306 436,306" fill="url(#oliveCarapace)"/>
      <!-- Forward sloped assault armor glacis -->
      <polygon points="964,202 1172,222 1258,280 1206,316 950,304" fill="url(#olivePlateDark)"/>

      <!-- Armored Dorsal Command Turret & Radar Spine (breaks silhouette dramatically!) -->
      <polygon points="564,162 608,116 784,116 822,162" fill="url(#vtolPod)"/>
      <polygon points="614,122 778,122 802,144 590,144" fill="#A6B4C2" opacity="0.48"/>
      <rect x="646" y="132" width="44" height="12" rx="3" fill="#FF9A28"/>
      <rect x="706" y="132" width="44" height="12" rx="3" fill="#FF9A28"/>
      <!-- Forward-tilted military radar dish mast & twin comms antennas -->
      <polygon points="818,158 844,96 862,96 844,158" fill="#8C9AA8"/>
      <polygon points="846,98 890,82 884,114 846,112" fill="url(#vtolPod)"/>
      <circle cx="886" cy="96" r="7" fill="#FF5522"/>
      <polygon points="484,162 496,120 508,120 502,162" fill="#7D8C9A"/>

      <!-- Stepped Armor Plate Seams + Sunlit Metallic Edge Catchlights -->
      <polygon points="602,166 616,166 624,304 610,304" fill="#222618" opacity="0.72"/>
      <polygon points="616,166 624,166 632,304 624,304" fill="#CED4A0" opacity="0.44"/>
      <polygon points="784,166 798,166 802,304 788,304" fill="#222618" opacity="0.72"/>
      <polygon points="798,166 806,166 810,304 802,304" fill="#CED4A0" opacity="0.44"/>
      <!-- Crisp sunlit top armor bevels -->
      <path d="M 224,254 L 368,204 L 464,162 L 884,162 L 992,208 L 1168,224"
            fill="none" stroke="#F4EECA" stroke-width="8" stroke-linecap="round" opacity="0.88"/>
      <!-- Heavy armored horizontal chine belt separating carapace from side hull -->
      <polygon points="240,298 1196,298 1184,316 248,316" fill="#222830" opacity="0.78"/>
      <polygon points="248,316 1184,316 1178,324 252,324" fill="#A6B4C2" opacity="0.45"/>

      <!-- Desert-Ochre Diagonal Hazard Stripes -->
      <g clip-path="url(#hullClip)">
        <polygon points="992,216 1048,216 1106,338 1050,338" fill="url(#ochreStripe)" opacity="0.94"/>
        <polygon points="1070,216 1108,216 1166,338 1128,338" fill="url(#ochreStripe)" opacity="0.94"/>
        <polygon points="268,248 308,248 352,334 312,334" fill="url(#ochreStripe)" opacity="0.88"/>
      </g>

      <!-- Rugged Multi-Faceted Forward-Right Armored Assault Prow (strictly RIGHT!) -->
      <path d="M 1114,238 L 1384,314 L 1446,386 L 1396,450 L 1160,460 L 1102,362 Z" fill="url(#gunmetalHull)"/>
      <polygon points="1120,244 1378,316 1438,384 1376,394 1112,276" fill="#B2C0CE" opacity="0.46"/>
      <polygon points="1126,374 1436,388 1392,448 1162,456" fill="#242B34" opacity="0.65"/>
      <!-- Recessed Glowing Amber-Red Armored Bridge Visor -->
      <polygon points="1174,290 1336,336 1354,368 1188,354" fill="#181E26"/>
      <polygon points="1186,300 1326,340 1338,360 1196,348" fill="url(#prowVisor)" filter="url(#glowAmber)"/>
      <polygon points="1246,312 1260,316 1264,356 1250,354" fill="#323B46"/>
      <polygon points="1292,326 1304,330 1308,360 1296,358" fill="#323B46"/>
      <!-- Clean Angled Prow Underside & Armored Chin Turret Swivel Socket (exact pivot SVG (1268, 474) — ZERO static barrel ghosting!) -->
      <polygon points="1162,454 1378,446 1344,484 1188,494" fill="#2A323C"/>
      <polygon points="1186,464 1348,458 1330,482 1200,488" fill="#1A2028"/>
      <!-- Sculpted armored chin swivel bearing collar centered at exact (1268, 474) -->
      <circle cx="1268" cy="474" r="24" fill="url(#vtolPod)"/>
      <circle cx="1268" cy="474" r="15" fill="#1C222A"/>
      <circle cx="1268" cy="474" r="7" fill="#D99B26"/>
      <circle cx="1256" cy="464" r="3" fill="#B2C0CE"/>
      <circle cx="1280" cy="464" r="3" fill="#B2C0CE"/>
      <circle cx="1256" cy="484" r="3" fill="#B2C0CE"/>
      <circle cx="1280" cy="484" r="3" fill="#B2C0CE"/>

      <!-- === CENTERPIECE: DEEPLY RECESSED SHADOWED VENTRAL DRONE HIVE-BAY === -->
      <!-- Thick armored bay bulkhead collar -->
      <path d="M 464,398 L 1072,398 L 1112,526 L 1058,554 L 430,554 L 410,492 Z" fill="#28303A"/>
      <path d="M 474,408 L 1062,408 L 1096,520 L 1050,544 L 442,544 L 426,492 Z" fill="#161B22"/>

      <!-- Deep Hangar Bay Interior (clipped strictly inside bay mouth!) -->
      <g clip-path="url(#bayInnerClip)">
        <rect x="436" y="416" width="650" height="126" fill="url(#hiveBayGlow)"/>
        <!-- Glowing overhead bay floodlight cones -->
        <ellipse cx="598" cy="434" rx="56" ry="74" fill="url(#bayLamp)"/>
        <ellipse cx="722" cy="434" rx="56" ry="74" fill="url(#bayLamp)"/>
        <ellipse cx="846" cy="434" rx="56" ry="74" fill="url(#bayLamp)"/>
        <ellipse cx="970" cy="434" rx="56" ry="74" fill="url(#bayLamp)"/>
        <!-- Deeply recessed silhouetted docked Wasp-Drones hanging from ceiling clamps! -->
        <g opacity="0.88">
          <rect x="586" y="418" width="24" height="36" fill="#201916"/>
          <ellipse cx="598" cy="472" rx="32" ry="26" fill="#221E1A"/>
          <ellipse cx="564" cy="472" rx="10" ry="18" fill="#322E28"/>
          <ellipse cx="632" cy="472" rx="10" ry="18" fill="#322E28"/>
          <circle cx="598" cy="474" r="9" fill="#FF3A22"/>

          <rect x="710" y="418" width="24" height="36" fill="#201916"/>
          <ellipse cx="722" cy="472" rx="32" ry="26" fill="#221E1A"/>
          <ellipse cx="688" cy="472" rx="10" ry="18" fill="#322E28"/>
          <ellipse cx="756" cy="472" rx="10" ry="18" fill="#322E28"/>
          <circle cx="722" cy="474" r="9" fill="#FF3A22"/>

          <rect x="834" y="418" width="24" height="36" fill="#201916"/>
          <ellipse cx="846" cy="472" rx="32" ry="26" fill="#221E1A"/>
          <ellipse cx="812" cy="472" rx="10" ry="18" fill="#322E28"/>
          <ellipse cx="880" cy="472" rx="10" ry="18" fill="#322E28"/>
          <circle cx="846" cy="474" r="9" fill="#FF3A22"/>

          <rect x="958" y="418" width="24" height="36" fill="#201916"/>
          <ellipse cx="970" cy="472" rx="32" ry="26" fill="#221E1A"/>
          <ellipse cx="936" cy="472" rx="10" ry="18" fill="#322E28"/>
          <ellipse cx="1004" cy="472" rx="10" ry="18" fill="#322E28"/>
          <circle cx="970" cy="474" r="9" fill="#FF3A22"/>
        </g>
        <!-- Heavy dark steel bay stall dividers with subtle warm bounce edge -->
        <rect x="526" y="418" width="22" height="122" fill="#1E1A18"/>
        <rect x="546" y="418" width="4" height="122" fill="#FF9838" opacity="0.42"/>
        <rect x="650" y="418" width="22" height="122" fill="#1E1A18"/>
        <rect x="670" y="418" width="4" height="122" fill="#FF9838" opacity="0.42"/>
        <rect x="774" y="418" width="22" height="122" fill="#1E1A18"/>
        <rect x="794" y="418" width="4" height="122" fill="#FF9838" opacity="0.42"/>
        <rect x="898" y="418" width="22" height="122" fill="#1E1A18"/>
        <rect x="918" y="418" width="4" height="122" fill="#FF9838" opacity="0.42"/>
        <!-- Deep overhead bay-ceiling cast shadow for real 3D hangar cavity depth! -->
        <rect x="436" y="408" width="650" height="36" fill="#0E0A08" opacity="0.72" filter="url(#bayShadowBlur)"/>
        <!-- Glowing launch-rail deck bars along lower floor -->
        <rect x="556" y="518" width="84" height="10" rx="3" fill="#FFF8D8" filter="url(#glowAmber)"/>
        <rect x="680" y="518" width="84" height="10" rx="3" fill="#FFF8D8" filter="url(#glowAmber)"/>
        <rect x="804" y="518" width="84" height="10" rx="3" fill="#FFF8D8" filter="url(#glowAmber)"/>
        <rect x="928" y="518" width="84" height="10" rx="3" fill="#FFF8D8" filter="url(#glowAmber)"/>
      </g>

      <!-- Armored lower bay-door lip & hazard cheek fairings -->
      <polygon points="442,534 1048,534 1022,556 468,556" fill="url(#vtolPod)"/>
      <rect x="506" y="540" width="468" height="7" rx="3" fill="#FFA834" opacity="0.85"/>
      <polygon points="422,420 468,420 444,518 400,518" fill="url(#ochreStripe)"/>
      <polygon points="1070,420 1116,420 1140,518 1094,518" fill="url(#ochreStripe)"/>

      <!-- Clean Rear Flank Armor Plating, Exhaust Louvers & VTOL Gimbal Axle Socket (exact pivot SVG (308, 412) — ZERO static nacelle ghosting!) -->
      <rect x="110" y="346" width="320" height="130" fill="url(#sootStreak)" clip-path="url(#hullClip)" opacity="0.55"/>
      <!-- Armored rear side plating + olive engine-bay service panel behind live tilting nacelle -->
      <polygon points="154,328 424,328 408,472 224,458 154,418" fill="#2E3640" clip-path="url(#hullClip)"/>
      <polygon points="172,338 404,338 394,358 172,358" fill="#5D6B78" opacity="0.42"/>
      <rect x="174" y="366" width="88" height="36" rx="5" fill="#1E252D"/>
      <rect x="184" y="374" width="68" height="6" rx="2" fill="#748392"/>
      <rect x="184" y="388" width="68" height="6" rx="2" fill="#748392"/>
      <!-- Sculpted heavy armored VTOL gimbal bearing ring centered at exact (308, 412) -->
      <circle cx="308" cy="412" r="54" fill="#1D242C"/>
      <circle cx="308" cy="412" r="46" fill="url(#vtolPod)"/>
      <circle cx="308" cy="412" r="34" fill="#232B34"/>
      <circle cx="308" cy="412" r="24" fill="url(#olivePlateDark)"/>
      <circle cx="308" cy="412" r="14" fill="#D99B26"/>
      <circle cx="308" cy="412" r="6" fill="#20262E"/>
      <!-- Heavy socket mounting bolts around gimbal collar -->
      <circle cx="308" cy="372" r="4.5" fill="#9AA8B6"/>
      <circle cx="308" cy="452" r="4.5" fill="#9AA8B6"/>
      <circle cx="268" cy="412" r="4.5" fill="#9AA8B6"/>
      <circle cx="348" cy="412" r="4.5" fill="#9AA8B6"/>

      <!-- Riveted steel side bulkhead & recessed louver grilles -->
      <rect x="518" y="334" width="224" height="44" rx="6" fill="#252D36"/>
      <rect x="530" y="343" width="200" height="6" rx="2" fill="#7D8C9C"/>
      <rect x="530" y="357" width="200" height="6" rx="2" fill="#7D8C9C"/>
      <rect x="786" y="336" width="160" height="38" rx="6" fill="url(#olivePlateDark)"/>
      <circle cx="816" cy="355" r="8" fill="#FF9A28"/>
      <circle cx="852" cy="355" r="8" fill="#FF9A28"/>
      <circle cx="888" cy="355" r="8" fill="#68E8FF"/>
      <!-- Crisp metallic rivets along hull panel seams -->
      <g>
        <circle cx="510" cy="326" r="5" fill="#20262E"/><circle cx="509" cy="325" r="2.2" fill="#9AA8B6"/>
        <circle cx="610" cy="326" r="5" fill="#20262E"/><circle cx="609" cy="325" r="2.2" fill="#9AA8B6"/>
        <circle cx="710" cy="326" r="5" fill="#20262E"/><circle cx="709" cy="325" r="2.2" fill="#9AA8B6"/>
        <circle cx="810" cy="326" r="5" fill="#20262E"/><circle cx="809" cy="325" r="2.2" fill="#9AA8B6"/>
        <circle cx="910" cy="326" r="5" fill="#20262E"/><circle cx="909" cy="325" r="2.2" fill="#9AA8B6"/>
        <circle cx="1010" cy="326" r="5" fill="#20262E"/><circle cx="1009" cy="325" r="2.2" fill="#9AA8B6"/>
        <circle cx="510" cy="388" r="5" fill="#20262E"/><circle cx="509" cy="387" r="2.2" fill="#9AA8B6"/>
        <circle cx="610" cy="388" r="5" fill="#20262E"/><circle cx="609" cy="387" r="2.2" fill="#9AA8B6"/>
        <circle cx="710" cy="388" r="5" fill="#20262E"/><circle cx="709" cy="387" r="2.2" fill="#9AA8B6"/>
        <circle cx="810" cy="388" r="5" fill="#20262E"/><circle cx="809" cy="387" r="2.2" fill="#9AA8B6"/>
        <circle cx="910" cy="388" r="5" fill="#20262E"/><circle cx="909" cy="387" r="2.2" fill="#9AA8B6"/>
        <circle cx="1010" cy="388" r="5" fill="#20262E"/><circle cx="1009" cy="387" r="2.2" fill="#9AA8B6"/>
      </g>

      <!-- Upper-Rear Armored Tail Stabilizer Winglet -->
      <polygon points="94,320 220,250 288,268 196,352" fill="url(#vtolPod)"/>
      <polygon points="108,318 220,256 266,268 152,322" fill="#BCCAD8" opacity="0.58"/>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


def build_boss_drone_valkyrie() -> Image.Image:
    """
    MERIDIAN WASP-DRONE (Grabbable Orbital Escort for Hive-Carrier Valkyrie)
    Chunky front-symmetric 1:1 olive/gunmetal hexagonal core + twin ochre-chevron
    hover-thruster rings + warm amber-gold armored grab rails + crimson-amber optic eye!
    """
    w, h = 1024, 1024
    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 1024 1024">
      <defs>
        <filter id="glowRed" x="-40%" y="-40%" width="180%" height="180%">
          <feGaussianBlur stdDeviation="14" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <linearGradient id="droneOlive" x1="0.2" y1="0" x2="0.8" y2="1">
          <stop offset="0%" stop-color="#B0B680"/>
          <stop offset="22%" stop-color="#767D4E"/>
          <stop offset="68%" stop-color="#484E30"/>
          <stop offset="100%" stop-color="#2D3220"/>
        </linearGradient>
        <linearGradient id="droneSteel" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#A6B4C2"/>
          <stop offset="28%" stop-color="#616E7C"/>
          <stop offset="76%" stop-color="#36404A"/>
          <stop offset="100%" stop-color="#252C34"/>
        </linearGradient>
        <linearGradient id="grabRail" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#FFF0A8"/>
          <stop offset="32%" stop-color="#F2B83B"/>
          <stop offset="76%" stop-color="#B8721A"/>
          <stop offset="100%" stop-color="#6B3D0C"/>
        </linearGradient>
        <radialGradient id="crimsonEye" cx="46%" cy="44%" r="54%">
          <stop offset="0%" stop-color="#FFF6D8"/>
          <stop offset="25%" stop-color="#FF9A28"/>
          <stop offset="58%" stop-color="#EE2620"/>
          <stop offset="92%" stop-color="#7A0C12"/>
          <stop offset="100%" stop-color="#32080A"/>
        </radialGradient>
        <radialGradient id="ringInside" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#FFE69A"/>
          <stop offset="50%" stop-color="#FF8820"/>
          <stop offset="100%" stop-color="#42180C"/>
        </radialGradient>
      </defs>

      <!-- Upper Armored Amber-Gold Grab Rails (instant claw-grab visual affordance!) -->
      <path d="M 278,342 C 294,200 398,142 512,142 C 626,142 730,200 746,342"
            fill="none" stroke="url(#grabRail)" stroke-width="46" stroke-linecap="round"/>
      <path d="M 294,320 C 314,208 408,158 512,158 C 616,158 710,208 730,320"
            fill="none" stroke="#FFF6CC" stroke-width="10" opacity="0.65" stroke-linecap="round"/>
      <!-- Rail mounting clamps -->
      <rect x="248" y="308" width="76" height="58" rx="14" fill="url(#droneSteel)"/>
      <rect x="700" y="308" width="76" height="58" rx="14" fill="url(#droneSteel)"/>

      <!-- Left Ducted Vertical Hover-Thruster Ring -->
      <g transform="translate(186, 512)">
        <ellipse cx="0" cy="0" rx="108" ry="206" fill="url(#droneSteel)"/>
        <ellipse cx="-14" cy="-24" rx="84" ry="164" fill="#9AA8B6" opacity="0.35"/>
        <ellipse cx="0" cy="0" rx="68" ry="148" fill="#1F262E"/>
        <ellipse cx="0" cy="0" rx="50" ry="118" fill="url(#ringInside)"/>
        <!-- Ochre chevron stripes -->
        <polygon points="-86,-72 -26,-92 -26,-52 -86,-32" fill="url(#grabRail)"/>
        <polygon points="-86,32 -26,52 -26,92 -86,72" fill="url(#grabRail)"/>
      </g>

      <!-- Right Ducted Vertical Hover-Thruster Ring (exact mirror) -->
      <g transform="translate(838, 512)">
        <ellipse cx="0" cy="0" rx="108" ry="206" fill="url(#droneSteel)"/>
        <ellipse cx="14" cy="-24" rx="84" ry="164" fill="#9AA8B6" opacity="0.35"/>
        <ellipse cx="0" cy="0" rx="68" ry="148" fill="#1F262E"/>
        <ellipse cx="0" cy="0" rx="50" ry="118" fill="url(#ringInside)"/>
        <polygon points="86,-72 26,-92 26,-52 86,-32" fill="url(#grabRail)"/>
        <polygon points="86,32 26,52 26,92 86,72" fill="url(#grabRail)"/>
      </g>

      <!-- Struts joining thruster rings to core -->
      <rect x="258" y="454" width="120" height="116" rx="18" fill="url(#droneSteel)"/>
      <rect x="646" y="454" width="120" height="116" rx="18" fill="url(#droneSteel)"/>

      <!-- Underslung Compact Micro-Dart Weapon Barrel -->
      <rect x="444" y="742" width="136" height="92" rx="22" fill="url(#droneSteel)"/>
      <rect x="478" y="818" width="68" height="62" rx="14" fill="#495562"/>
      <ellipse cx="512" cy="872" rx="24" ry="14" fill="#FF6622"/>

      <!-- Main Faceted Military Olive-Drab & Gunmetal Hexagonal Core Chassis -->
      <polygon points="512,232 728,332 764,532 692,728 512,790 332,728 260,532 296,332" fill="url(#droneOlive)"/>
      <!-- Sunlit upper armor facet -->
      <polygon points="512,244 708,336 664,424 360,424 316,336" fill="#C4CA94" opacity="0.38"/>
      <!-- Lower armored chin bevel -->
      <polygon points="348,684 676,684 654,724 512,774 370,724" fill="#2A3022" opacity="0.72"/>
      <!-- Gunmetal central optic bezel housing -->
      <circle cx="512" cy="512" r="168" fill="url(#droneSteel)"/>
      <circle cx="512" cy="512" r="138" fill="#1F252D"/>

      <!-- Vivid Glowing Crimson-Amber Central Targeting Optic Eye -->
      <circle cx="512" cy="512" r="118" fill="url(#crimsonEye)" filter="url(#glowRed)"/>
      <!-- Inner metallic iris segments -->
      <circle cx="512" cy="512" r="78" fill="none" stroke="#FFE4A8" stroke-width="7" stroke-dasharray="36 16" opacity="0.72"/>
      <circle cx="512" cy="512" r="42" fill="#FFF8DC"/>
      <!-- Specular glass glint -->
      <ellipse cx="472" cy="462" rx="34" ry="18" transform="rotate(-28 472 462)" fill="#FFFFFF" opacity="0.72"/>

      <!-- Warm golden top rim specular on helmet brow -->
      <path d="M 340,322 L 512,246 L 684,322" fill="none" stroke="#F4F0CE" stroke-width="10" opacity="0.75" stroke-linecap="round"/>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


def build_boss_relay_pod() -> Image.Image:
    """
    AEGIS RELAY POD (Orbiting Shield Buoy for Project Icarus)
    Front-symmetric octagonal brushed-titanium capacitor casing + chunky amber-orange
    industrial bumper clamps + muted crimson test trim + blazing #38E8FF circular plasma coil!
    """
    w, h = 1024, 1024
    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 1024 1024">
      <defs>
        <filter id="glowCyan" x="-40%" y="-40%" width="180%" height="180%">
          <feGaussianBlur stdDeviation="16" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <linearGradient id="tiBody" x1="0.1" y1="0.05" x2="0.9" y2="0.95">
          <stop offset="0%" stop-color="#E2EAF2"/>
          <stop offset="25%" stop-color="#A6B4C2"/>
          <stop offset="62%" stop-color="#5D6B7A"/>
          <stop offset="100%" stop-color="#2D3642"/>
        </linearGradient>
        <linearGradient id="amberClamp" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#FFE69A"/>
          <stop offset="28%" stop-color="#F2A42C"/>
          <stop offset="76%" stop-color="#B86214"/>
          <stop offset="100%" stop-color="#6A340C"/>
        </linearGradient>
        <linearGradient id="crimsonTrim" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#E64A4A"/>
          <stop offset="65%" stop-color="#9E2226"/>
          <stop offset="100%" stop-color="#581216"/>
        </linearGradient>
        <radialGradient id="plasmaCore" cx="50%" cy="48%" r="52%">
          <stop offset="0%" stop-color="#FFFFFF"/>
          <stop offset="28%" stop-color="#92FFFF"/>
          <stop offset="60%" stop-color="#22C8FF"/>
          <stop offset="90%" stop-color="#0E6498"/>
          <stop offset="100%" stop-color="#082438"/>
        </radialGradient>
      </defs>

      <!-- Top & Bottom Chunky Burnished Amber-Orange Industrial Bumper Clamps (grab rails!) -->
      <path d="M 322,226 C 350,126 426,96 512,96 C 598,96 674,126 702,226 L 638,248 C 618,184 574,162 512,162 C 450,162 406,184 386,248 Z"
            fill="url(#amberClamp)"/>
      <path d="M 358,188 C 392,134 446,114 512,114 C 578,114 632,134 666,188"
            fill="none" stroke="#FFF6D2" stroke-width="10" opacity="0.72" stroke-linecap="round"/>

      <path d="M 322,798 C 350,898 426,928 512,928 C 598,928 674,898 702,798 L 638,776 C 618,840 574,862 512,862 C 450,862 406,840 386,776 Z"
            fill="url(#amberClamp)"/>

      <!-- Left & Right Compact Plasma Tether Emitter Fins -->
      <polygon points="104,452 240,396 240,628 104,572" fill="url(#tiBody)"/>
      <rect x="116" y="476" width="54" height="72" rx="12" fill="#38E8FF"/>
      <polygon points="920,452 784,396 784,628 920,572" fill="url(#tiBody)"/>
      <rect x="854" y="476" width="54" height="72" rx="12" fill="#38E8FF"/>

      <!-- Main Octagonal Brushed-Titanium Armored Capacitor Body -->
      <polygon points="368,204 656,204 820,368 820,656 656,820 368,820 204,656 204,368" fill="url(#tiBody)"/>
      <!-- Upper sunlit titanium bevel plane -->
      <polygon points="376,220 648,220 792,364 688,412 336,412 232,364" fill="#F2F8FF" opacity="0.34"/>
      <!-- Muted crimson test-hardware corner plates -->
      <polygon points="222,380 318,284 364,330 268,426" fill="url(#crimsonTrim)"/>
      <polygon points="802,380 706,284 660,330 756,426" fill="url(#crimsonTrim)"/>
      <polygon points="222,644 318,740 364,694 268,598" fill="url(#crimsonTrim)"/>
      <polygon points="802,644 706,740 660,694 756,598" fill="url(#crimsonTrim)"/>

      <!-- Recessed Armored Reactor Ring Well -->
      <circle cx="512" cy="512" r="218" fill="#2A3440"/>
      <circle cx="512" cy="512" r="196" fill="#131C26"/>

      <!-- Blazing Electric-Cyan (#38E8FF) Circular Plasma Coil Reactor Ring & Emitter Core -->
      <circle cx="512" cy="512" r="172" fill="url(#plasmaCore)" filter="url(#glowCyan)"/>
      <!-- Metallic coil containment spokes -->
      <g fill="url(#tiBody)">
        <rect x="496" y="316" width="32" height="76" rx="8"/>
        <rect x="496" y="632" width="32" height="76" rx="8"/>
        <rect x="316" y="496" width="76" height="32" rx="8"/>
        <rect x="632" y="496" width="76" height="32" rx="8"/>
      </g>
      <!-- Inner bright core ring -->
      <circle cx="512" cy="512" r="118" fill="none" stroke="#E4FFFF" stroke-width="14" opacity="0.88"/>
      <circle cx="512" cy="512" r="68" fill="#FFFFFF" opacity="0.92"/>
      <!-- 8 Symmetrical Highlighted Steel Rivet Bolts around titanium perimeter -->
      <g>
        <circle cx="424" cy="242" r="11" fill="#26303C"/><circle cx="421" cy="239" r="5" fill="#DCE6F0"/>
        <circle cx="600" cy="242" r="11" fill="#26303C"/><circle cx="597" cy="239" r="5" fill="#DCE6F0"/>
        <circle cx="424" cy="782" r="11" fill="#26303C"/><circle cx="421" cy="779" r="5" fill="#DCE6F0"/>
        <circle cx="600" cy="782" r="11" fill="#26303C"/><circle cx="597" cy="779" r="5" fill="#DCE6F0"/>
        <circle cx="242" cy="444" r="11" fill="#26303C"/><circle cx="239" cy="441" r="5" fill="#DCE6F0"/>
        <circle cx="242" cy="580" r="11" fill="#26303C"/><circle cx="239" cy="577" r="5" fill="#DCE6F0"/>
        <circle cx="782" cy="444" r="11" fill="#26303C"/><circle cx="779" cy="441" r="5" fill="#DCE6F0"/>
        <circle cx="782" cy="580" r="11" fill="#26303C"/><circle cx="779" cy="577" r="5" fill="#DCE6F0"/>
      </g>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


def build_boss_nightshade() -> Image.Image:
    """
    NIGHTSHADE-9: PHANTOM PRISM-WING (Painted 2.5D Alien Chitin Stealth Predator)
    STRICT 90 deg FLAT ORTHOGRAPHIC 2D SIDE-PROFILE FACING RIGHT (ZERO 3/4 tilt!).
    Sculpted overlapping glossy obsidian-violet alien carapace plates with soft ambient occlusion
    crevices, bright cool silver-lavender dorsal rim speculars, organically recessed glowing
    prism apertures (ZERO dark outlined boxes!), and sharply shrouded twin crimson thrusters!
    """
    w, h = 1536, 768
    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 1536 768">
      <defs>
        <filter id="nsGrain">
          <feTurbulence type="fractalNoise" baseFrequency="0.042" numOctaves="4" seed="17"/>
          <feColorMatrix type="matrix" values="0 0 0 0 0.72  0 0 0 0 0.76  0 0 0 0 0.98  0 0 0 0.11 0"/>
        </filter>
        <filter id="aoSoft"><feGaussianBlur stdDeviation="11"/></filter>
        <filter id="glowCrim" x="-35%" y="-35%" width="170%" height="170%">
          <feGaussianBlur stdDeviation="9" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <filter id="glowPrism" x="-45%" y="-45%" width="190%" height="190%">
          <feGaussianBlur stdDeviation="12" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <linearGradient id="nightUpper" x1="0.08" y1="0" x2="0.82" y2="1">
          <stop offset="0%" stop-color="#DCE8FF"/>
          <stop offset="13%" stop-color="#98A8D8"/>
          <stop offset="36%" stop-color="#533D84"/>
          <stop offset="70%" stop-color="#2E204E"/>
          <stop offset="100%" stop-color="#1E1534"/>
        </linearGradient>
        <linearGradient id="chitinPlate" x1="0.1" y1="0" x2="0.8" y2="1">
          <stop offset="0%" stop-color="#A6B6E4"/>
          <stop offset="22%" stop-color="#624998"/>
          <stop offset="68%" stop-color="#35245B"/>
          <stop offset="100%" stop-color="#20163A"/>
        </linearGradient>
        <linearGradient id="nightLower" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#483372"/>
          <stop offset="52%" stop-color="#281C44"/>
          <stop offset="100%" stop-color="#1D1530"/>
        </linearGradient>
        <linearGradient id="silverBevel" x1="0" y1="0" x2="1" y2="0">
          <stop offset="0%" stop-color="#98AADA"/>
          <stop offset="44%" stop-color="#F0F5FF"/>
          <stop offset="100%" stop-color="#9EACE0"/>
        </linearGradient>
        <linearGradient id="crimsonPlasma" x1="0" y1="0" x2="1" y2="0">
          <stop offset="0%" stop-color="#FF3A64"/>
          <stop offset="50%" stop-color="#FF1E3E"/>
          <stop offset="100%" stop-color="#FFC2CA"/>
        </linearGradient>
        <radialGradient id="prismAura" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#9CFFFF" stop-opacity="0.95"/>
          <stop offset="45%" stop-color="#4AE4FF" stop-opacity="0.52"/>
          <stop offset="82%" stop-color="#9E48FF" stop-opacity="0.18"/>
          <stop offset="100%" stop-color="#9E48FF" stop-opacity="0"/>
        </radialGradient>
        <linearGradient id="canopyGlass" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#C8D6FF" stop-opacity="0.72"/>
          <stop offset="35%" stop-color="#4B5A8C" stop-opacity="0.62"/>
          <stop offset="100%" stop-color="#1B1630" stop-opacity="0.92"/>
        </linearGradient>
        <linearGradient id="rearVent" x1="0" y1="0" x2="1" y2="0">
          <stop offset="0%" stop-color="#FFD8E6"/>
          <stop offset="48%" stop-color="#FF2454"/>
          <stop offset="100%" stop-color="#541646"/>
        </linearGradient>
        <clipPath id="nsClip">
          <path d="M 196,356 C 272,304 420,256 568,236 C 680,218 820,218 994,248 C 1152,276 1316,332 1456,396 C 1384,424 1266,438 1148,442 C 1020,478 860,516 686,522 C 538,510 388,476 196,422 Z"/>
        </clipPath>
      </defs>

      <!-- Twin Rear Shrouded Exhaust Nozzles -->
      <g>
        <polygon points="154,316 280,296 280,372 154,364" fill="url(#nightLower)"/>
        <polygon points="164,324 232,318 232,358 164,354" fill="url(#rearVent)"/>
        <polygon points="168,332 206,330 206,348 168,346" fill="#FFF2F8"/>
        <polygon points="144,396 280,390 280,466 144,448" fill="url(#nightLower)"/>
        <polygon points="154,404 232,400 232,444 154,438" fill="url(#rearVent)"/>
        <polygon points="158,414 204,412 204,432 158,428" fill="#FFF2F8"/>
      </g>

      <!-- Swept Organic-Stealth Serrated Dorsal & Ventral Tail Fins -->
      <path d="M 88,154 C 216,184 352,226 462,258 L 360,328 L 236,274 L 266,246 L 182,228 L 214,200 Z" fill="url(#chitinPlate)"/>
      <path d="M 102,160 C 220,188 346,226 444,256 L 420,268 C 322,236 212,202 150,188 Z" fill="url(#silverBevel)" opacity="0.88"/>
      <polygon points="198,248 394,288 378,300 226,264" fill="url(#crimsonPlasma)"/>

      <path d="M 136,604 C 276,562 420,514 550,478 L 444,424 L 264,486 L 292,514 L 214,536 Z" fill="url(#nightLower)"/>
      <polygon points="156,596 530,480 502,468 192,566" fill="url(#crimsonPlasma)"/>

      <!-- Main Sculpted Alien Chitin Predator Fuselage (strict horizontal 90-deg profile RIGHT!) -->
      <path d="M 196,356 C 272,304 420,256 568,236 C 680,218 820,218 994,248 C 1152,276 1316,332 1456,396 C 1384,424 1266,438 1148,442 C 1020,478 860,516 686,522 C 538,510 388,476 196,422 Z"
            fill="url(#nightUpper)"/>

      <!-- Overlapping Sculpted Chitin Carapace Shells + Soft AO Shadow Crevices (clipped inside!) -->
      <g clip-path="url(#nsClip)">
        <rect x="190" y="210" width="1280" height="330" filter="url(#nsGrain)"/>

        <!-- Overlapping curved armor carapace plates (2.5D alien beetle-stealth shading!) -->
        <path d="M 320,278 C 430,248 524,234 624,232 C 656,286 640,342 588,376 L 348,374 Z" fill="url(#chitinPlate)" opacity="0.88"/>
        <path d="M 610,230 C 742,218 874,232 1014,254 C 1044,306 1018,348 946,368 L 620,362 Z" fill="url(#chitinPlate)" opacity="0.82"/>
        <!-- Soft AO shadow tucked beneath overlapping dorsal armor seams -->
        <path d="M 608,234 C 638,284 626,338 576,374" fill="none" stroke="#140D26" stroke-width="14" opacity="0.65" filter="url(#aoSoft)"/>
        <path d="M 992,254 C 1016,302 996,344 934,366" fill="none" stroke="#140D26" stroke-width="14" opacity="0.62" filter="url(#aoSoft)"/>

        <!-- Sculpted Lower Belly Armor Keel -->
        <path d="M 210,414 C 460,394 840,384 1396,418 L 1148,442 C 1020,478 860,516 686,522 C 538,510 388,476 210,414 Z"
              fill="url(#nightLower)"/>

        <!-- Smooth Recessed Glowing Holographic Prism Apertures (ZERO dark rectangular box outlines!) -->
        <ellipse cx="662" cy="276" rx="72" ry="30" fill="url(#prismAura)" filter="url(#glowPrism)"/>
        <path d="M 618,274 C 646,262 686,260 708,272 C 688,284 648,286 618,274 Z" fill="#ECFFFF"/>
        <ellipse cx="614" cy="456" rx="68" ry="26" fill="url(#prismAura)" filter="url(#glowPrism)"/>
        <path d="M 572,456 C 600,446 638,446 658,456 C 638,466 600,466 572,456 Z" fill="#ECFFFF"/>

        <!-- Organic Recessed Glowing Crimson Ventral Intake Gill Slits (no box border!) -->
        <path d="M 744,468 C 796,460 854,452 904,446 L 882,474 C 836,482 782,486 732,486 Z" fill="#2A1026"/>
        <path d="M 754,472 L 786,468 L 776,480 L 746,482 Z M 802,466 L 836,462 L 826,474 L 794,478 Z M 850,460 L 884,454 L 874,468 L 842,472 Z"
              fill="url(#crimsonPlasma)" filter="url(#glowCrim)"/>

        <!-- Flush Glossy Sculpted Stealth Canopy Glass (NO dark rectangular box outline!) -->
        <path d="M 762,256 C 858,256 966,268 1044,292 C 974,314 862,318 746,304 C 742,286 748,270 762,256 Z"
              fill="url(#canopyGlass)"/>
        <path d="M 780,264 C 864,264 958,274 1020,292 C 948,298 860,294 776,282 Z" fill="#E8F0FF" opacity="0.45"/>

        <!-- Swept Mid-Fuselage Armored Stealth Wing Chine + Soft Underside AO Shadow -->
        <path d="M 270,404 C 540,356 940,352 1364,404 L 1066,432 L 598,440 Z" fill="#160E2A" opacity="0.58" filter="url(#aoSoft)"/>
        <path d="M 268,392 C 538,338 938,336 1364,394 L 1054,412 L 606,424 L 268,408 Z" fill="url(#chitinPlate)"/>
        <path d="M 294,390 C 544,344 934,342 1326,390 L 1048,374 L 636,370 Z" fill="#BAC8EE" opacity="0.56"/>

        <!-- Razor-Sharp Glowing Scarlet-Crimson Plasma Conduit Embedded in Wing Groove -->
        <path d="M 304,402 C 562,370 946,368 1330,394 C 1072,394 648,396 304,414 Z"
              fill="url(#crimsonPlasma)" filter="url(#glowCrim)"/>

        <!-- BRIGHT Cool Silver-Lavender Sunlit Dorsal Spine Speculars (Night-Sky Pop!) -->
        <path d="M 358,276 C 482,244 630,224 756,222 C 920,226 1152,272 1446,392 C 1348,372 1144,306 968,266 C 786,238 624,244 420,282 Z"
              fill="url(#silverBevel)" opacity="0.88"/>
        <path d="M 340,282 C 480,242 636,222 764,222 C 930,226 1164,274 1450,394"
              fill="none" stroke="#F4F8FF" stroke-width="7" stroke-linecap="round"/>

        <!-- Menacing Swept Predator Beak Crimson Optic Slit (smoothly recessed, ZERO box stroke!) -->
        <path d="M 1094,328 C 1174,334 1262,350 1326,370 C 1272,388 1184,380 1106,362 Z" fill="#200E24"/>
        <path d="M 1112,336 C 1182,342 1254,354 1304,370 C 1258,380 1186,374 1122,358 Z" fill="url(#crimsonPlasma)" filter="url(#glowCrim)"/>
        <path d="M 1144,344 C 1192,348 1236,356 1268,366 C 1234,372 1190,366 1148,356 Z" fill="#FFF4F8"/>
      </g>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


def build_boss_archon_shard() -> Image.Image:
    """
    SOLAR-MONOLITH ORBITAL SHARD (4 Live Orbiting Shards for Archon-Zero)
    Symmetrical vertical Precursor blade-pillar pointing straight UP, matching
    ARCHON-ZERO & SOLARIS-0 materials 1:1 (ivory ceramic, glossy obsidian, molten gold, #32F5D0 core).
    """
    w, h = 1024, 1024
    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 1024 1024">
      <defs>
        <filter id="glowTurq" x="-50%" y="-50%" width="200%" height="200%">
          <feGaussianBlur stdDeviation="14" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <linearGradient id="goldRib" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#FFF2B4"/>
          <stop offset="28%" stop-color="#E8B238"/>
          <stop offset="68%" stop-color="#B0721A"/>
          <stop offset="100%" stop-color="#6B4210"/>
        </linearGradient>
        <linearGradient id="ivoryPlate" x1="0.1" y1="0" x2="0.9" y2="1">
          <stop offset="0%" stop-color="#F6F0DF"/>
          <stop offset="38%" stop-color="#DCD3BE"/>
          <stop offset="82%" stop-color="#9E947E"/>
          <stop offset="100%" stop-color="#6C6456"/>
        </linearGradient>
        <linearGradient id="obsidianCore" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#4A5468"/>
          <stop offset="45%" stop-color="#28303E"/>
          <stop offset="100%" stop-color="#1C222E"/>
        </linearGradient>
        <linearGradient id="turqChannel" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#E6FFFF"/>
          <stop offset="30%" stop-color="#42FFE0"/>
          <stop offset="70%" stop-color="#18D8C2"/>
          <stop offset="100%" stop-color="#A6FFFF"/>
        </linearGradient>
      </defs>

      <!-- Outer Beveled Burnished Molten-Gold Winged Blade Ribs -->
      <polygon points="512,72 694,370 670,718 512,952 354,718 330,370" fill="url(#goldRib)"/>
      <!-- Left sunlit gold bevel -->
      <polygon points="512,72 330,370 354,718 512,952 440,680 426,386" fill="#FFF4C2" opacity="0.34"/>

      <!-- Carved Glossy Obsidian Stepped Inner Monolith Body -->
      <polygon points="512,138 648,382 628,694 512,884 396,694 376,382" fill="url(#obsidianCore)"/>

      <!-- Sculpted Satin Pearl-Ivory Ceramic Armor Plates (Left & Right halves) -->
      <polygon points="484,196 404,386 422,672 484,812 484,650 456,512 484,366" fill="url(#ivoryPlate)"/>
      <polygon points="540,196 620,386 602,672 540,812 540,650 568,512 540,366" fill="url(#ivoryPlate)"/>
      <!-- Crisp top-left specular highlight on ceramic plates -->
      <polygon points="484,196 404,386 436,396 484,264" fill="#FFFFFF" opacity="0.52"/>

      <!-- Golden geometric cross-clamps locking ceramic plates -->
      <polygon points="348,488 456,472 456,552 348,536" fill="url(#goldRib)"/>
      <polygon points="676,488 568,472 568,552 676,536" fill="url(#goldRib)"/>

      <!-- Recessed Radiant Electric-Turquoise (#32F5D0) Vertical Resonance Channel -->
      <polygon points="512,184 542,374 556,512 542,650 512,836 482,650 468,512 482,374" fill="#122830"/>
      <polygon points="512,216 532,380 544,512 532,644 512,804 492,644 480,512 492,380"
               fill="url(#turqChannel)" filter="url(#glowTurq)"/>
      <!-- Hot diamond resonance core at center -->
      <polygon points="512,438 548,512 512,586 476,512" fill="#FFFFFF" opacity="0.92"/>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


def build_ship6_hangar_icon() -> Image.Image:
    """
    SOLARIS-0 HANGAR HERO SHOWCASE (512x512 POT, Bold upgrades_00 3/4 Pitch ~24 deg down-right!)
    100% 1:1 IDENTICAL SHIP MODEL to `ship6_hull` — fills ~68% of the 512x512 frame boldly for
    Row-1 Hangar tabs & Row-2 Preview! Rich curved glossy obsidian canopy reflection (ZERO flat gray oval),
    soft AO shadows under ivory ceramic plates, warm golden specular glints, crisp glowing cyan inner vents!
    """
    w, h = 1024, 1024
    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 1024 1024">
      <defs>
        <filter id="ceramicTex">
          <feTurbulence type="fractalNoise" baseFrequency="0.04" numOctaves="4" seed="42"/>
          <feColorMatrix type="matrix" values="0 0 0 0 0.88  0 0 0 0 0.82  0 0 0 0 0.70  0 0 0 0.09 0"/>
        </filter>
        <filter id="aoHull"><feGaussianBlur stdDeviation="12"/></filter>
        <filter id="glowTurqTight" x="-25%" y="-25%" width="150%" height="150%">
          <feGaussianBlur stdDeviation="6" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <linearGradient id="solIvory" x1="0.10" y1="0.02" x2="0.88" y2="0.96">
          <stop offset="0%" stop-color="#FFF9E6"/>
          <stop offset="26%" stop-color="#E2D8BE"/>
          <stop offset="66%" stop-color="#A69A7E"/>
          <stop offset="100%" stop-color="#5E5648"/>
        </linearGradient>
        <linearGradient id="solIvoryShade" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#C8BCA0"/>
          <stop offset="52%" stop-color="#887E66"/>
          <stop offset="100%" stop-color="#484236"/>
        </linearGradient>
        <!-- Deep multi-stop obsidian glass dome canopy (ZERO flat oval blob!) -->
        <radialGradient id="solCanopy" cx="36%" cy="28%" r="68%">
          <stop offset="0%" stop-color="#5A6678"/>
          <stop offset="28%" stop-color="#2D3442"/>
          <stop offset="68%" stop-color="#191E28"/>
          <stop offset="100%" stop-color="#141822"/>
        </radialGradient>
        <linearGradient id="canopySheen" x1="0.15" y1="0" x2="0.7" y2="1">
          <stop offset="0%" stop-color="#FFF5DC" stop-opacity="0.72"/>
          <stop offset="45%" stop-color="#C4D4E6" stop-opacity="0.28"/>
          <stop offset="100%" stop-color="#425068" stop-opacity="0"/>
        </linearGradient>
        <linearGradient id="solUnder" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#424A5C"/>
          <stop offset="52%" stop-color="#252B38"/>
          <stop offset="100%" stop-color="#181D26"/>
        </linearGradient>
        <linearGradient id="solGold" x1="0.06" y1="0.04" x2="0.94" y2="0.96">
          <stop offset="0%" stop-color="#FFF8C8"/>
          <stop offset="22%" stop-color="#F6C244"/>
          <stop offset="54%" stop-color="#C47E1A"/>
          <stop offset="82%" stop-color="#F2BC3C"/>
          <stop offset="100%" stop-color="#6A3E0C"/>
        </linearGradient>
        <linearGradient id="solGoldBack" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#FAD468"/>
          <stop offset="45%" stop-color="#B8761A"/>
          <stop offset="80%" stop-color="#E4A830"/>
          <stop offset="100%" stop-color="#5E360A"/>
        </linearGradient>
        <linearGradient id="solTurq" x1="0" y1="0" x2="1" y2="0">
          <stop offset="0%" stop-color="#12D4C6"/>
          <stop offset="50%" stop-color="#C6FFFF"/>
          <stop offset="100%" stop-color="#20F0DA"/>
        </linearGradient>
        <radialGradient id="dockGlow" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#E8FFFF"/>
          <stop offset="50%" stop-color="#24F0DC"/>
          <stop offset="100%" stop-color="#0E4A52"/>
        </radialGradient>
        <clipPath id="bridgeClip">
          <path d="M -144,-154 C -64,-210 74,-208 158,-146 C 212,-102 232,-24 206,52 C 162,110 92,140 16,138 C -70,136 -148,96 -176,30 C -198,-44 -184,-118 -144,-154 Z"/>
        </clipPath>
      </defs>

      <!-- Dramatic upgrades_00 3/4 front-right pitch (~24 deg down-right, fills ~68% height boldly!) -->
      <g transform="translate(506, 514) rotate(24) scale(1.06, 1.14)">

        <!-- 1. TAPERED FLOATING HORIZONTAL MOLTEN-GOLD CRESCENT ARCS (exact ship6_hull blade tips!) -->
        <path d="M -26,-230 C -228,-234 -452,-134 -458,-4 C -464,122 -296,216 -92,240 C -246,188 -374,104 -374,-2 C -374,-108 -216,-188 -22,-206 Z"
              fill="url(#solGold)"/>
        <path d="M -26,-224 C -220,-226 -440,-130 -444,-6 C -448,88 -334,172 -170,214 C -306,158 -406,82 -404,-6 C -402,-112 -226,-198 -24,-214 Z"
              fill="#FFF9DA" opacity="0.76"/>
        <path d="M -384,-4 C -382,-98 -254,-170 -118,-192 C -234,-156 -354,-90 -356,-2 C -358,76 -272,144 -156,190 C -288,140 -386,74 -384,-4 Z"
              fill="url(#solTurq)"/>

        <path d="M 30,-230 C 236,-230 460,-128 464,4 C 468,132 302,220 100,242 C 254,190 382,106 380,2 C 378,-106 224,-186 26,-206 Z"
              fill="url(#solGoldBack)"/>
        <path d="M 30,-222 C 226,-220 444,-124 448,2 C 450,98 336,178 176,216 C 314,162 412,86 410,0 C 408,-104 234,-194 28,-212 Z"
              fill="url(#solGold)" opacity="0.92"/>
        <path d="M 390,0 C 388,-96 262,-168 126,-190 C 244,-154 360,-88 362,2 C 364,80 280,146 162,192 C 294,142 392,76 390,0 Z"
              fill="url(#solTurq)"/>

        <!-- 2. LOWER OBSIDIAN KEEL + AO SHADOW + COMPACT CLAW DOCK RING -->
        <path d="M -238,38 C -188,162 -44,212 34,214 C 152,214 262,158 298,50 L 136,10 L -142,8 Z"
              fill="url(#solUnder)"/>
        <g transform="translate(26, 202) rotate(-8)">
          <ellipse cx="0" cy="0" rx="66" ry="52" fill="#2A3240"/>
          <ellipse cx="0" cy="4" rx="54" ry="40" fill="#161D28"/>
          <ellipse cx="0" cy="4" rx="40" ry="30" fill="url(#dockGlow)" filter="url(#glowTurqTight)"/>
          <ellipse cx="0" cy="4" rx="20" ry="15" fill="#12242C"/>
        </g>

        <!-- 3. HOOKED SCULPTED PEARL-IVORY CRESCENT WING-ARMS -->
        <path d="M -118,-150 C -258,-150 -338,-56 -330,38 C -322,110 -250,168 -150,196 C -218,136 -240,80 -230,24 C -218,-44 -148,-76 -84,-66 Z"
              fill="url(#solIvory)"/>
        <path d="M -128,-138 C -248,-136 -322,-54 -316,32 C -312,72 -286,106 -250,136 C -278,86 -282,26 -262,-28 C -238,-88 -180,-120 -118,-126 Z"
              fill="#FFFFFF" opacity="0.58"/>

        <path d="M 126,-148 C 268,-146 348,-48 338,46 C 328,118 256,174 158,200 C 226,140 248,84 238,26 C 226,-44 156,-74 92,-64 Z"
              fill="url(#solIvory)"/>
        <path d="M 136,-136 C 258,-132 332,-48 324,38 C 318,78 292,112 256,142 C 284,92 290,32 268,-24 C 244,-84 186,-116 126,-124 Z"
              fill="url(#solIvoryShade)" opacity="0.45"/>

        <!-- Deep Obsidian Vent Wells + Blazing Cyan Inner Channels -->
        <path d="M -228,28 C -218,-36 -158,-70 -86,-64 L -56,-6 C -116,-8 -168,30 -190,84 C -218,68 -230,50 -228,28 Z" fill="#16202A"/>
        <path d="M -208,26 C -196,-24 -146,-50 -90,-46 C -134,-20 -170,16 -186,58 Z" fill="url(#solTurq)" filter="url(#glowTurqTight)"/>

        <path d="M 240,34 C 232,-32 170,-68 96,-62 L 66,-4 C 128,-4 180,36 200,92 C 228,74 242,56 240,34 Z" fill="#16202A"/>
        <path d="M 220,32 C 208,-20 156,-48 100,-44 C 144,-16 180,22 196,64 Z" fill="url(#solTurq)" filter="url(#glowTurqTight)"/>

        <!-- 4. CENTRAL SCULPTED PEARL-IVORY CRADLE + SOFT AO SHADOWS + CERAMIC GRAIN -->
        <path d="M -144,-154 C -64,-210 74,-208 158,-146 C 212,-102 232,-24 206,52 C 162,110 92,140 16,138 C -70,136 -148,96 -176,30 C -198,-44 -184,-118 -144,-154 Z"
              fill="url(#solIvory)"/>
        <g clip-path="url(#bridgeClip)">
          <rect x="-210" y="-215" width="440" height="360" filter="url(#ceramicTex)"/>
          <!-- Deep cast AO shadow around recessed canopy well & lower chin bevel -->
          <ellipse cx="14" cy="-54" rx="142" ry="118" fill="#181C24" opacity="0.45" filter="url(#aoHull)"/>
          <path d="M -166,38 C -122,104 -46,132 26,132 C 100,132 162,100 202,48 C 148,90 80,106 12,106 C -64,106 -128,80 -166,38 Z"
                fill="#524A3C" opacity="0.72"/>
          <!-- Sculpted ceramic bevel seams -->
          <path d="M -150,-38 L -90,32 L -34,98" fill="none" stroke="#5A5244" stroke-width="5" opacity="0.62"/>
          <path d="M 168,-30 L 108,40 L 54,100" fill="none" stroke="#5A5244" stroke-width="5" opacity="0.62"/>
          <path d="M -146,-36 L -86,34" fill="none" stroke="#FFF8E2" stroke-width="3" opacity="0.65"/>
        </g>

        <!-- 5. LUSH CURVED GLOSSY OBSIDIAN CANOPY DOME (rich glass reflection, ZERO flat gray oval!) -->
        <path d="M -104,-132 C -50,-218 74,-216 132,-126 C 160,-78 150,-8 102,34 C 54,72 -34,72 -86,32 C -130,-8 -136,-80 -104,-132 Z"
              fill="url(#solCanopy)"/>
        <!-- Curved warm-sky glass dome crescent highlight -->
        <path d="M -88,-118 C -46,-190 54,-192 104,-128 C 66,-142 -26,-132 -76,-78 C -98,-54 -102,-92 -88,-118 Z"
              fill="url(#canopySheen)"/>
        <!-- Subtle secondary cyan bounce rim along lower glossy canopy curve -->
        <path d="M -86,-22 C -58,34 32,56 98,22" fill="none" stroke="#58D8E6" stroke-width="6" opacity="0.46" stroke-linecap="round"/>

        <!-- Twin Swept Recessed Luminous Turquoise Forward Visor Slits -->
        <path d="M -136,28 C -112,0 -66,-6 -34,18 C -60,44 -102,50 -136,28 Z" fill="#16202A"/>
        <path d="M -122,26 C -102,6 -68,4 -46,20 C -68,36 -98,38 -122,26 Z" fill="url(#solTurq)" filter="url(#glowTurqTight)"/>
        <path d="M 52,32 C 88,6 142,10 170,42 C 142,68 88,66 52,32 Z" fill="#16202A"/>
        <path d="M 66,32 C 94,14 134,18 156,42 C 132,56 92,54 66,32 Z" fill="url(#solTurq)" filter="url(#glowTurqTight)"/>
      </g>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


def build_portrait_archon() -> Image.Image:
    """
    ARCHON-ZERO VOLUMETRIC PAINTED MONOLITH PORTRAIT (1024x1024 -> 256x256)
    Hybrid AI-painted cosmic backdrop + sculpted 3D volumetric porcelain/obsidian monolith bust:
    preserves the rich AI cosmic starfield, golden sacred-geometry halo rings, and glowing atmospheric
    depth from `generated_v2_backup/portrait_archon.png` while replacing the flat vector face with
    deeply textured weathered stone/porcelain bevel plates, AO shadows, golden relief filigree,
    and a blazing multi-faceted crystalline cyan diamond prism casting volumetric cyan bounce light!
    """
    base = Image.open(BACKUP_DIR / "portrait_archon.png").convert("RGB")
    # Soften v2 harsh black outlines slightly & boost atmospheric golden starfield depth
    base_soft = Image.blend(base, base.filter(ImageFilter.SMOOTH_MORE), 0.30)
    base_soft = ImageEnhance.Brightness(base_soft).enhance(1.06)
    uri = image_to_data_uri(base_soft)

    w, h = 1024, 1024
    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 1024 1024">
      <defs>
        <filter id="porcelainTex">
          <feTurbulence type="fractalNoise" baseFrequency="0.045" numOctaves="4" seed="29"/>
          <feColorMatrix type="matrix" values="0 0 0 0 0.92  0 0 0 0 0.86  0 0 0 0 0.72  0 0 0 0.16 0"/>
        </filter>
        <filter id="stonePits">
          <feTurbulence type="fractalNoise" baseFrequency="0.022" numOctaves="3" seed="77"/>
          <feColorMatrix type="matrix" values="0 0 0 0 0.16  0 0 0 0 0.14  0 0 0 0 0.12  0 0 0 0.24 0"/>
        </filter>
        <filter id="softGlowA" x="-50%" y="-50%" width="200%" height="200%">
          <feGaussianBlur stdDeviation="18" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <filter id="aoMask"><feGaussianBlur stdDeviation="16"/></filter>
        <filter id="medBlur"><feGaussianBlur stdDeviation="10"/></filter>

        <linearGradient id="ivoryLeft" x1="0" y1="0.05" x2="1" y2="0.95">
          <stop offset="0%" stop-color="#FFF4D0"/>
          <stop offset="26%" stop-color="#E4D7B8"/>
          <stop offset="68%" stop-color="#9A8E74"/>
          <stop offset="100%" stop-color="#4A443A"/>
        </linearGradient>
        <linearGradient id="ivoryRight" x1="1" y1="0.05" x2="0" y2="0.95">
          <stop offset="0%" stop-color="#CCF8FF"/>
          <stop offset="24%" stop-color="#C8C4B4"/>
          <stop offset="68%" stop-color="#847E6E"/>
          <stop offset="100%" stop-color="#3E3E3A"/>
        </linearGradient>
        <linearGradient id="goldRingA" x1="0.1" y1="0" x2="0.9" y2="1">
          <stop offset="0%" stop-color="#FFF8C8"/>
          <stop offset="24%" stop-color="#F2BD42"/>
          <stop offset="56%" stop-color="#9E5E12"/>
          <stop offset="84%" stop-color="#F6CE62"/>
          <stop offset="100%" stop-color="#60360A"/>
        </linearGradient>
        <radialGradient id="prismEye" cx="50%" cy="44%" r="54%">
          <stop offset="0%" stop-color="#FFFFFF"/>
          <stop offset="26%" stop-color="#A6FFFF"/>
          <stop offset="58%" stop-color="#22E8D8"/>
          <stop offset="90%" stop-color="#0C7880"/>
          <stop offset="100%" stop-color="#062832"/>
        </radialGradient>
        <radialGradient id="cyanBounce" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#4CFFF0" stop-opacity="0.78"/>
          <stop offset="46%" stop-color="#24D8D0" stop-opacity="0.34"/>
          <stop offset="100%" stop-color="#24D8D0" stop-opacity="0"/>
        </radialGradient>
        <radialGradient id="warmRingSpec" cx="30%" cy="22%" r="60%">
          <stop offset="0%" stop-color="#FFE69A" stop-opacity="0.26"/>
          <stop offset="60%" stop-color="#D48824" stop-opacity="0.06"/>
          <stop offset="100%" stop-color="#D48824" stop-opacity="0"/>
        </radialGradient>
        <!-- Mask clip exactly covering Archon's sculpted ivory face plates -->
        <clipPath id="archonMaskClip">
          <path d="M 326,392 C 322,318 372,248 446,232 L 502,312 L 502,718 C 466,716 418,686 382,630 C 344,568 330,486 326,392 Z M 698,392 C 702,318 652,248 578,232 L 522,312 L 522,718 C 558,716 606,686 642,630 C 680,568 694,486 698,392 Z"/>
        </clipPath>
      </defs>

      <!-- 1. Rich AI-Painted Cosmic Starfield, Golden Astrolabe Rings & Volumetric Obsidian Shoulders -->
      <image href="{uri}" x="0" y="0" width="1024" height="1024"/>
      <rect x="0" y="0" width="1024" height="1024" fill="url(#warmRingSpec)"/>

      <!-- Subtle atmospheric golden light dust & volumetric halo depth behind mask -->
      <g fill="#FFE288" opacity="0.38" filter="url(#medBlur)">
        <circle cx="192" cy="240" r="14"/><circle cx="836" cy="286" r="18"/>
        <circle cx="240" cy="624" r="10"/><circle cx="790" cy="610" r="12"/>
      </g>

      <!-- 2. Deep Sculpted Ambient Occlusion Shadow Beneath Overpainted 3D Porcelain Mask -->
      <path d="M 318,394 C 314,312 370,240 448,224 L 512,302 L 576,224 C 654,240 710,312 706,394 C 702,512 652,664 560,730 L 464,730 C 372,664 322,512 318,394 Z"
            fill="#06080E" opacity="0.72" filter="url(#aoMask)"/>

      <!-- 3. Sculpted 3D Beveled Weathered Porcelain Mask Plates (Replaces flat vector planes!) -->
      <path d="M 326,392 C 322,318 372,248 446,232 L 502,312 L 502,718 C 466,716 418,686 382,630 C 344,568 330,486 326,392 Z"
            fill="url(#ivoryLeft)"/>
      <path d="M 698,392 C 702,318 652,248 578,232 L 522,312 L 522,718 C 558,716 606,686 642,630 C 680,568 694,486 698,392 Z"
            fill="url(#ivoryRight)"/>

      <!-- Clipped Painterly Stone/Ceramic Texture + Sculpted Cheekbone Planes + Golden Relief Filigree -->
      <g clip-path="url(#archonMaskClip)">
        <rect x="310" y="220" width="404" height="520" filter="url(#porcelainTex)"/>
        <rect x="310" y="220" width="404" height="520" filter="url(#stonePits)"/>
        <!-- Sculpted 3D lower cheek & brow bevel shading -->
        <polygon points="326,486 426,456 468,646 376,634" fill="#5A5244" opacity="0.52"/>
        <polygon points="698,486 598,456 556,646 648,634" fill="#3B4250" opacity="0.56"/>
        <polygon points="326,392 446,232 496,314 416,386" fill="#FFFDF2" opacity="0.34"/>
        <!-- Carved Precursor golden relief seams & brow inlays -->
        <path d="M 366,422 L 434,462 L 456,636" fill="none" stroke="url(#goldRingA)" stroke-width="6" opacity="0.82"/>
        <path d="M 658,422 L 590,462 L 568,636" fill="none" stroke="url(#goldRingA)" stroke-width="6" opacity="0.82"/>
        <path d="M 392,334 L 452,300 L 484,344 M 632,334 L 572,300 L 540,344" fill="none" stroke="#6E5A36" stroke-width="5" opacity="0.65"/>
        <!-- Volumetric Cyan Bounce Light spilled from crystal eye onto porcelain bevels! -->
        <ellipse cx="512" cy="476" rx="196" ry="214" fill="url(#cyanBounce)"/>
      </g>

      <!-- Warm Gold Left Rim & Radiant Cyan Right Rim carving 3D mask silhouette -->
      <path d="M 326,392 C 322,318 372,248 446,232" fill="none" stroke="#FFF2C2" stroke-width="7" opacity="0.82" stroke-linecap="round"/>
      <path d="M 328,402 C 334,492 348,572 384,632 C 414,678 452,704 488,714" fill="none" stroke="#F6C85A" stroke-width="5" opacity="0.72" stroke-linecap="round"/>
      <path d="M 698,392 C 702,318 652,248 578,232" fill="none" stroke="#84FAFF" stroke-width="7" opacity="0.78" stroke-linecap="round"/>
      <path d="M 696,402 C 690,492 676,572 640,632 C 610,678 572,704 536,714" fill="none" stroke="#42E8F0" stroke-width="5" opacity="0.68" stroke-linecap="round"/>

      <!-- 4. Deep Carved Socket Well + Multi-Faceted Radiant Turquoise Crystal Diamond Prism -->
      <polygon points="512,336 610,476 512,618 414,476" fill="#08121B"/>
      <polygon points="512,344 600,476 512,608 424,476" fill="none" stroke="url(#goldRingA)" stroke-width="9"/>
      <polygon points="512,366 584,476 512,588 440,476" fill="url(#prismEye)" filter="url(#softGlowA)"/>
      <!-- Crisp faceted crystal refraction planes -->
      <polygon points="512,366 584,476 512,476" fill="#D8FFFF" opacity="0.56"/>
      <polygon points="512,366 440,476 512,476" fill="#FFFFFF" opacity="0.88"/>
      <polygon points="512,588 440,476 512,476" fill="#0E98A4" opacity="0.56"/>
      <polygon points="512,588 584,476 512,476" fill="#086474" opacity="0.74"/>
      <polygon points="512,430 546,476 512,522 478,476" fill="#FFFFFF" opacity="0.98"/>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=False, bg_hex="080C14")


# ===========================================================================
# PART 3 — v4 ARTICULATED ANIMATION SPRITES (6 NEW -> 22/22 TOTAL!)
# ===========================================================================
def build_ship6_halo_ring() -> Image.Image:
    """
    SOLARIS-0 ROTATING SOLAR ASTROLABE HALO RING (1024x1024 -> 256x256 POT, centered on (128,128))
    Ornate translucent brushed-gold, sculpted ivory/obsidian, and glowing electric-turquoise (#32F5D0)
    segmented Precursor solar ring designed for silky 360-deg rotation behind SOLARIS-0!
    """
    w, h = 1024, 1024
    # Generate 4 cardinal diamond rune nodes + 4 ordinal brushed-gold segmented arcs
    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 1024 1024">
      <defs>
        <filter id="ringMetal">
          <feTurbulence type="fractalNoise" baseFrequency="0.045" numOctaves="3" seed="61"/>
          <feColorMatrix type="matrix" values="0 0 0 0 0.96  0 0 0 0 0.84  0 0 0 0 0.48  0 0 0 0.11 0"/>
        </filter>
        <filter id="glowCyanR" x="-40%" y="-40%" width="180%" height="180%">
          <feGaussianBlur stdDeviation="12" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <linearGradient id="goldArcA" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#FFF7C8"/>
          <stop offset="28%" stop-color="#F2BD40"/>
          <stop offset="65%" stop-color="#BA7818"/>
          <stop offset="100%" stop-color="#76480E"/>
        </linearGradient>
        <linearGradient id="goldArcB" x1="1" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#FCE48A"/>
          <stop offset="45%" stop-color="#D29224"/>
          <stop offset="100%" stop-color="#6A3E0C"/>
        </linearGradient>
        <radialGradient id="runeGem" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#FFFFFF"/>
          <stop offset="32%" stop-color="#96FFFF"/>
          <stop offset="70%" stop-color="#22E8D4"/>
          <stop offset="100%" stop-color="#0B6270"/>
        </radialGradient>
        <linearGradient id="cyanTrack" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#8CFFFF" stop-opacity="0.88"/>
          <stop offset="50%" stop-color="#22E8D4" stop-opacity="0.62"/>
          <stop offset="100%" stop-color="#FFE488" stop-opacity="0.82"/>
        </linearGradient>
      </defs>

      <!-- Subtle luminous inner cyan-gold energy orbital filament (bridges segments seamlessly!) -->
      <circle cx="512" cy="512" r="362" fill="none" stroke="url(#cyanTrack)" stroke-width="10" opacity="0.72" filter="url(#glowCyanR)"/>
      <circle cx="512" cy="512" r="312" fill="none" stroke="#F4C44E" stroke-width="6" stroke-dasharray="58 24" opacity="0.68"/>
      <circle cx="512" cy="512" r="416" fill="none" stroke="#FFE69A" stroke-width="5" stroke-dasharray="110 54" opacity="0.58"/>

      <!-- 4 Sweeping Beveled Molten-Gold Segmented Astrolabe Arcs (90-deg symmetric!) -->
      <g transform="translate(512, 512)">
        <!-- Quadrant Arc Template repeated at 0, 90, 180, 270 deg -->
        <g id="solArcQuad">
          <!-- Outer tapered brushed molten-gold arc spanning 14 deg -> 76 deg -->
          <path d="M 382,95 A 394,394 0 0,1 95,382 L 82,340 A 350,350 0 0,0 340,82 Z" fill="url(#goldArcA)" opacity="0.92"/>
          <!-- Sunlit upper metallic bevel highlight along arc -->
          <path d="M 378,96 A 390,390 0 0,1 96,378 L 91,364 A 374,374 0 0,0 364,91 Z" fill="#FFF8D8" opacity="0.68"/>
          <!-- Recessed obsidian & pearl-ivory micro-segment inlay -->
          <path d="M 326,174 A 370,370 0 0,1 174,326 L 164,306 A 348,348 0 0,0 306,164 Z" fill="#2A3242" opacity="0.86"/>
          <path d="M 314,186 A 365,365 0 0,1 186,314" fill="none" stroke="#46FFE8" stroke-width="9" stroke-linecap="round" filter="url(#glowCyanR)"/>
          <!-- Subtle inner golden telemetry chevron tick at 45 deg -->
          <polygon points="222,222 254,234 234,254" fill="#FFF2B8" opacity="0.88"/>
        </g>
        <use href="#solArcQuad" transform="rotate(90)"/>
        <use href="#solArcQuad" transform="rotate(180)"/>
        <use href="#solArcQuad" transform="rotate(270)"/>

        <!-- 4 Cardinal Sculpted Gold-Obsidian Diamond Rune Nodes (0, 90, 180, 270 deg!) -->
        <g id="solRuneNode">
          <polygon points="0,-432 36,-376 0,-320 -36,-376" fill="url(#goldArcB)"/>
          <polygon points="0,-418 24,-376 0,-334 -24,-376" fill="#1C2634"/>
          <polygon points="0,-404 17,-376 0,-348 -17,-376" fill="url(#runeGem)" filter="url(#glowCyanR)"/>
          <polygon points="0,-390 8,-376 0,-362 -8,-376" fill="#FFFFFF"/>
        </g>
        <use href="#solRuneNode" transform="rotate(90)"/>
        <use href="#solRuneNode" transform="rotate(180)"/>
        <use href="#solRuneNode" transform="rotate(270)"/>
      </g>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


def build_ship6_thruster_flare() -> Image.Image:
    """
    SOLARIS-0 VOLUMETRIC PLASMA THRUSTER PLUME (1024x1024 -> 256x256 POT, pointing DOWNWARD)
    Smooth painterly cyan-white-to-molten-gold vertical solar jet plume anchored cleanly near
    top-center (y ~ 24 in 256x256) so ShipBridge can stretch & bank twin plumes dynamically!
    """
    w, h = 1024, 1024
    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 1024 1024">
      <defs>
        <filter id="plumeSoft" x="-40%" y="-20%" width="180%" height="140%">
          <feGaussianBlur stdDeviation="26"/>
        </filter>
        <filter id="plumeMed" x="-30%" y="-20%" width="160%" height="140%">
          <feGaussianBlur stdDeviation="12" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <!-- Outer warm solar-gold ionized plasma sheath -->
        <linearGradient id="goldSheath" x1="0.5" y1="0" x2="0.5" y2="1">
          <stop offset="0%" stop-color="#FFE696" stop-opacity="0.88"/>
          <stop offset="28%" stop-color="#F6B838" stop-opacity="0.72"/>
          <stop offset="68%" stop-color="#E67A18" stop-opacity="0.34"/>
          <stop offset="100%" stop-color="#CC520C" stop-opacity="0"/>
        </linearGradient>
        <!-- Mid electric-turquoise plasma column -->
        <linearGradient id="turqColumn" x1="0.5" y1="0" x2="0.5" y2="1">
          <stop offset="0%" stop-color="#E6FFFF" stop-opacity="0.98"/>
          <stop offset="22%" stop-color="#48FFE8" stop-opacity="0.92"/>
          <stop offset="62%" stop-color="#1ACCE0" stop-opacity="0.58"/>
          <stop offset="100%" stop-color="#0E88B8" stop-opacity="0"/>
        </linearGradient>
        <!-- Blazing white-cyan fusion core -->
        <linearGradient id="whiteCore" x1="0.5" y1="0" x2="0.5" y2="1">
          <stop offset="0%" stop-color="#FFFFFF" stop-opacity="1"/>
          <stop offset="40%" stop-color="#D2FFFF" stop-opacity="0.94"/>
          <stop offset="82%" stop-color="#48F4E8" stop-opacity="0.36"/>
          <stop offset="100%" stop-color="#48F4E8" stop-opacity="0"/>
        </linearGradient>
        <radialGradient id="nozzleBulb" cx="50%" cy="40%" r="55%">
          <stop offset="0%" stop-color="#FFFFFF" stop-opacity="1"/>
          <stop offset="45%" stop-color="#8CFFFF" stop-opacity="0.88"/>
          <stop offset="82%" stop-color="#FFD468" stop-opacity="0.35"/>
          <stop offset="100%" stop-color="#FFD468" stop-opacity="0"/>
        </radialGradient>
      </defs>

      <!-- 1. Outer Volumetric Molten-Gold Ionized Plume Sheath (soft painterly taper, stays inside margins!) -->
      <path d="M 512,72
               C 656,78 738,164 714,328
               C 686,522 612,746 512,928
               C 412,746 338,522 310,328
               C 286,164 368,78 512,72 Z"
            fill="url(#goldSheath)" filter="url(#plumeSoft)"/>

      <!-- 2. Mid Sculpted Electric-Turquoise Plasma Column -->
      <path d="M 512,78
               C 618,86 672,162 648,306
               C 622,476 574,690 512,874
               C 450,690 402,476 376,306
               C 352,162 406,86 512,78 Z"
            fill="url(#turqColumn)" filter="url(#plumeMed)"/>

      <!-- 3. Mach-Diamond Shock Rings cascading downward inside plasma jet -->
      <g opacity="0.85" filter="url(#plumeMed)">
        <polygon points="512,188 574,264 512,340 450,264" fill="#E8FFFF" opacity="0.82"/>
        <polygon points="512,356 558,432 512,508 466,432" fill="#FFF2B8" opacity="0.72"/>
        <polygon points="512,524 544,592 512,660 480,592" fill="#9CFFFF" opacity="0.54"/>
      </g>

      <!-- 4. Blazing White-Cyan Top Emitter Bulb & Inner Core Needle -->
      <ellipse cx="512" cy="154" rx="146" ry="74" fill="url(#nozzleBulb)"/>
      <path d="M 512,92
               C 574,98 602,148 584,252
               C 564,376 538,522 512,668
               C 486,522 460,376 440,252
               C 422,148 450,98 512,92 Z"
            fill="url(#whiteCore)"/>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


def build_boss_valkyrie_bay_open() -> Image.Image:
    """
    HIVE-CARRIER VALKYRIE — FRAME 2 ANIMATED (`boss_valkyrie_bay_open.png`, 1536x768 -> 512x256 POT)
    EXACT pixel-locked 2nd animation frame of `boss_valkyrie.png`:
      - Identical hull, olive carapace, dorsal turret & VTOL nacelle (0.00px jitter!)
      - Ventral Hive-Bay blast doors swung WIDE OPEN with visible hydraulic struts!
      - Blazing molten-amber / white-gold active drone-launch floodlights!
      - Overheated white-gold rear VTOL exhaust glow & pulsing red-amber bridge/turret alerts!
    """
    base_path = OUT_DIR / "boss_valkyrie.png"
    base = Image.open(base_path).convert("RGBA") if base_path.exists() else build_boss_valkyrie()
    w, h = base.size  # 1536 x 768
    uri = image_to_data_uri(base)

    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 1536 768">
      <defs>
        <filter id="launchGlow" x="-40%" y="-40%" width="180%" height="180%">
          <feGaussianBlur stdDeviation="14" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <filter id="softGlowV"><feGaussianBlur stdDeviation="10"/></filter>
        <linearGradient id="superBay" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#FFFFFF"/>
          <stop offset="22%" stop-color="#FFF2A8"/>
          <stop offset="56%" stop-color="#FFA024"/>
          <stop offset="100%" stop-color="#E64A12"/>
        </linearGradient>
        <linearGradient id="launchBeam" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#FFFBE0" stop-opacity="0.95"/>
          <stop offset="55%" stop-color="#FFA82C" stop-opacity="0.58"/>
          <stop offset="100%" stop-color="#FF6618" stop-opacity="0"/>
        </linearGradient>
        <linearGradient id="doorSteel" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#96A4B4"/>
          <stop offset="48%" stop-color="#4A5664"/>
          <stop offset="100%" stop-color="#262D36"/>
        </linearGradient>
        <linearGradient id="doorOchre" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#FFE07D"/>
          <stop offset="100%" stop-color="#C4801E"/>
        </linearGradient>
        <radialGradient id="overheatVtol" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#FFFFFF"/>
          <stop offset="38%" stop-color="#FFF0A8"/>
          <stop offset="72%" stop-color="#FF881C"/>
          <stop offset="100%" stop-color="#D83A0E" stop-opacity="0"/>
        </radialGradient>
        <clipPath id="bayMouthClip">
          <path d="M 480,414 L 1056,414 L 1084,524 L 1044,544 L 446,544 L 434,494 Z"/>
        </clipPath>
      </defs>

      <!-- 1. Exact Pixel-Locked Frame-1 Base Hull -->
      <image href="{uri}" x="0" y="0" width="1536" height="768"/>

      <!-- 2. Supercharged Active Launch Ventral Hive-Bay Interior (WIDE OPEN w/ Blazing Amber Launch Rails!) -->
      <g clip-path="url(#bayMouthClip)">
        <rect x="434" y="414" width="654" height="132" fill="url(#superBay)"/>
        <!-- Blazing vertical active launch floodlight sheets in each bay stall -->
        <polygon points="552,414 644,414 656,544 540,544" fill="url(#launchBeam)"/>
        <polygon points="676,414 768,414 780,544 664,544" fill="url(#launchBeam)"/>
        <polygon points="800,414 892,414 904,544 788,544" fill="url(#launchBeam)"/>
        <polygon points="924,414 1016,414 1028,544 912,544" fill="url(#launchBeam)"/>
        <!-- Stall dividers strongly backlit by hot orange launch flash -->
        <rect x="526" y="414" width="20" height="130" fill="#2A1C16"/>
        <rect x="650" y="414" width="20" height="130" fill="#2A1C16"/>
        <rect x="774" y="414" width="20" height="130" fill="#2A1C16"/>
        <rect x="898" y="414" width="20" height="130" fill="#2A1C16"/>
        <!-- Overhead white-hot launch strip lights + twin glowing amber-white drone catapult rails per stall -->
        <rect x="554" y="420" width="88" height="18" rx="4" fill="#FFFFFF" filter="url(#launchGlow)"/>
        <rect x="678" y="420" width="88" height="18" rx="4" fill="#FFFFFF" filter="url(#launchGlow)"/>
        <rect x="802" y="420" width="88" height="18" rx="4" fill="#FFFFFF" filter="url(#launchGlow)"/>
        <rect x="926" y="420" width="88" height="18" rx="4" fill="#FFFFFF" filter="url(#launchGlow)"/>
        <!-- Bold downward glowing launch guide rails + active amber drop chevrons -->
        <g fill="#FFFBE4" filter="url(#launchGlow)">
          <rect x="576" y="438" width="10" height="104"/><rect x="610" y="438" width="10" height="104"/>
          <rect x="700" y="438" width="10" height="104"/><rect x="734" y="438" width="10" height="104"/>
          <rect x="824" y="438" width="10" height="104"/><rect x="858" y="438" width="10" height="104"/>
          <rect x="948" y="438" width="10" height="104"/><rect x="982" y="438" width="10" height="104"/>
        </g>
        <g fill="#FFFFFF" opacity="0.92">
          <polygon points="582,478 614,478 598,498"/><polygon points="582,508 614,508 598,528"/>
          <polygon points="706,478 738,478 722,498"/><polygon points="706,508 738,508 722,528"/>
          <polygon points="830,478 862,478 846,498"/><polygon points="830,508 862,508 846,528"/>
          <polygon points="954,478 986,478 970,498"/><polygon points="954,508 986,508 970,528"/>
        </g>
      </g>

      <!-- 3. WIDE-OPEN Heavy Armored Ventral Blast Doors + Gleaming Hydraulic Struts (dramatically readable!) -->
      <!-- Bright downward active hangar floodlight apron spilling out of open bay mouth -->
      <polygon points="468,534 1022,534 1068,618 422,618" fill="url(#launchBeam)" opacity="0.88"/>
      <!-- Left wide-open blast door (~46 deg) + double chrome hydraulic actuator struts -->
      <line x1="498" y1="534" x2="444" y2="616" stroke="#DCE6F0" stroke-width="12" stroke-linecap="round"/>
      <line x1="536" y1="536" x2="494" y2="594" stroke="#8FA0B2" stroke-width="9" stroke-linecap="round"/>
      <polygon points="462,532 612,550 572,608 408,634 382,608" fill="url(#doorSteel)"/>
      <polygon points="406,602 558,572 544,592 396,620" fill="url(#doorOchre)"/>
      <polygon points="466,538 600,554 590,566 458,552" fill="#FFF2B8" opacity="0.72"/>
      <!-- Right wide-open blast door (~46 deg) + double chrome hydraulic actuator struts -->
      <line x1="992" y1="534" x2="1046" y2="616" stroke="#DCE6F0" stroke-width="12" stroke-linecap="round"/>
      <line x1="954" y1="536" x2="996" y2="594" stroke="#8FA0B2" stroke-width="9" stroke-linecap="round"/>
      <polygon points="1028,532 878,550 918,608 1082,634 1108,608" fill="url(#doorSteel)"/>
      <polygon points="1084,602 932,572 946,592 1094,620" fill="url(#doorOchre)"/>
      <polygon points="1024,538 890,554 900,566 1032,552" fill="#FFF2B8" opacity="0.72"/>

      <!-- 4. Active Launch Alert Lights on Dorsal Turret, Side Fuselage, Gimbal Collar & Forward Bridge Visor -->
      <circle cx="308" cy="412" r="10" fill="#FFF0A8" filter="url(#launchGlow)"/>
      <rect x="646" y="132" width="44" height="12" rx="3" fill="#FFF2B8" filter="url(#launchGlow)"/>
      <rect x="706" y="132" width="44" height="12" rx="3" fill="#FFF2B8" filter="url(#launchGlow)"/>
      <circle cx="886" cy="96" r="10" fill="#FFE69A" filter="url(#launchGlow)"/>
      <circle cx="816" cy="355" r="11" fill="#FFF0A8" filter="url(#launchGlow)"/>
      <circle cx="852" cy="355" r="11" fill="#FF5522" filter="url(#launchGlow)"/>
      <circle cx="888" cy="355" r="11" fill="#9CFFFF" filter="url(#launchGlow)"/>
      <!-- Supercharged forward prow visor flare -->
      <polygon points="1192,306 1320,342 1330,356 1200,346" fill="#FFE488" opacity="0.65" filter="url(#softGlowV)"/>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


def build_boss_icarus_pulse() -> Image.Image:
    """
    PROJECT ICARUS — FRAME 2 ANIMATED (`boss_icarus_pulse.png`, 1280x714 -> 512x256 POT)
    EXACT pixel-locked 2nd animation frame of `boss_icarus.png`:
      - Identical riveted brushed-titanium hull (0.00px jitter!)
      - Shifted rotating electric-cyan navigational rim strobes across saucer equator!
      - Supercharged 3 perimeter tether ports with concentric white-cyan plasma rings!
      - Blazing ventral anti-grav propulsion core & glowing hot side intake cowlings!
    """
    base_path = OUT_DIR / "boss_icarus.png"
    base = Image.open(base_path).convert("RGBA") if base_path.exists() else build_boss_icarus()
    w, h = base.size  # 1280 x 714
    uri = image_to_data_uri(base)

    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}">
      <defs>
        <filter id="icGlow" x="-50%" y="-50%" width="200%" height="200%">
          <feGaussianBlur stdDeviation="12" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <filter id="icSoft"><feGaussianBlur stdDeviation="16"/></filter>
        <radialGradient id="superCyanPort" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#FFFFFF"/>
          <stop offset="30%" stop-color="#A8FFFF"/>
          <stop offset="65%" stop-color="#22DCFF"/>
          <stop offset="100%" stop-color="#1488CC" stop-opacity="0"/>
        </radialGradient>
        <radialGradient id="antiGravSurge" cx="50%" cy="48%" r="52%">
          <stop offset="0%" stop-color="#FFFFFF"/>
          <stop offset="28%" stop-color="#B8FFFF"/>
          <stop offset="56%" stop-color="#38B8FF"/>
          <stop offset="82%" stop-color="#FFA82C" stop-opacity="0.72"/>
          <stop offset="100%" stop-color="#FF6618" stop-opacity="0"/>
        </radialGradient>
        <radialGradient id="intakeHeat" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#FFF4C2"/>
          <stop offset="38%" stop-color="#FF6E24"/>
          <stop offset="76%" stop-color="#CC1A28" stop-opacity="0.78"/>
          <stop offset="100%" stop-color="#880C18" stop-opacity="0"/>
        </radialGradient>
      </defs>

      <!-- 1. Exact Pixel-Locked Frame-1 Base Hull -->
      <image href="{uri}" x="0" y="0" width="{w}" height="{h}"/>

      <!-- 2. Supercharged 3 Perimeter Tether Ports (Left Rim, Right Rim, Dorsal Crown!) -->
      <g transform="translate(102, 355) rotate(-14)">
        <ellipse cx="0" cy="0" rx="48" ry="40" fill="url(#superCyanPort)" filter="url(#icGlow)"/>
        <ellipse cx="0" cy="0" rx="22" ry="18" fill="none" stroke="#E4FFFF" stroke-width="4"/>
        <ellipse cx="0" cy="0" rx="12" ry="10" fill="#FFFFFF"/>
      </g>
      <g transform="translate(1178, 355) rotate(14)">
        <ellipse cx="0" cy="0" rx="48" ry="40" fill="url(#superCyanPort)" filter="url(#icGlow)"/>
        <ellipse cx="0" cy="0" rx="22" ry="18" fill="none" stroke="#E4FFFF" stroke-width="4"/>
        <ellipse cx="0" cy="0" rx="12" ry="10" fill="#FFFFFF"/>
      </g>
      <g transform="translate(640, 174)">
        <ellipse cx="0" cy="0" rx="56" ry="34" fill="url(#superCyanPort)" filter="url(#icGlow)"/>
        <ellipse cx="0" cy="0" rx="28" ry="15" fill="none" stroke="#E4FFFF" stroke-width="4"/>
        <ellipse cx="0" cy="0" rx="14" ry="8" fill="#FFFFFF"/>
      </g>

      <!-- 3. Shifted Rotating Electric-Cyan Rim Strobe Lights across Saucer Equator -->
      <g filter="url(#icGlow)">
        <!-- Left-mid, inner-left, center-left, center-right, inner-right, right-mid staggered phase -->
        <ellipse cx="308" cy="408" rx="30" ry="11" transform="rotate(6 308 408)" fill="url(#superCyanPort)"/>
        <ellipse cx="308" cy="408" rx="16" ry="5" transform="rotate(6 308 408)" fill="#FFFFFF"/>

        <ellipse cx="458" cy="428" rx="34" ry="11" transform="rotate(3 458 428)" fill="url(#superCyanPort)"/>
        <ellipse cx="458" cy="428" rx="18" ry="5" transform="rotate(3 458 428)" fill="#FFFFFF"/>

        <ellipse cx="640" cy="436" rx="42" ry="12" fill="url(#superCyanPort)"/>
        <ellipse cx="640" cy="436" rx="24" ry="5.5" fill="#FFFFFF"/>

        <ellipse cx="822" cy="428" rx="34" ry="11" transform="rotate(-3 822 428)" fill="url(#superCyanPort)"/>
        <ellipse cx="822" cy="428" rx="18" ry="5" transform="rotate(-3 822 428)" fill="#FFFFFF"/>

        <ellipse cx="972" cy="408" rx="30" ry="11" transform="rotate(-6 972 408)" fill="url(#superCyanPort)"/>
        <ellipse cx="972" cy="408" rx="16" ry="5" transform="rotate(-6 972 408)" fill="#FFFFFF"/>
      </g>

      <!-- 4. Incandescent Twin Left & Right Crimson-Gold Side Intake Cowlings -->
      <ellipse cx="196" cy="414" rx="46" ry="54" transform="rotate(-14 196 414)" fill="url(#intakeHeat)" filter="url(#icGlow)"/>
      <ellipse cx="1084" cy="414" rx="46" ry="54" transform="rotate(14 1084 414)" fill="url(#intakeHeat)" filter="url(#icGlow)"/>

      <!-- 5. Blazing Ventral Anti-Grav Propulsion Core Surge + Pulsing Dorsal Antenna Tips -->
      <ellipse cx="640" cy="566" rx="116" ry="54" fill="url(#antiGravSurge)" filter="url(#icGlow)"/>
      <ellipse cx="640" cy="568" rx="68" ry="26" fill="#FFFFFF" opacity="0.86"/>
      <ellipse cx="640" cy="588" rx="88" ry="16" fill="none" stroke="#9CFFFF" stroke-width="5" opacity="0.82"/>
      <!-- Antenna telemetry strobe tips -->
      <circle cx="539" cy="68" r="14" fill="url(#superCyanPort)" filter="url(#icGlow)"/>
      <circle cx="741" cy="68" r="14" fill="url(#superCyanPort)" filter="url(#icGlow)"/>
      <!-- Subtle cockpit HUD glint inside armored visor -->
      <ellipse cx="640" cy="284" rx="92" ry="14" fill="#46F2FF" opacity="0.34" filter="url(#icSoft)"/>
    </svg>
    """
    rendered = render_svg_via_edge(svg, w, h, transparent=True)
    # Clip glow overlays cleanly to Icarus's dilated hull alpha (+8px tight rim) so zero haze drifts into sky!
    hull_mask = base.getchannel("A").filter(ImageFilter.MaxFilter(7))
    rb = bytearray(rendered.tobytes())
    hm = hull_mask.tobytes()
    for i in range(w * h):
        o = i * 4
        rb[o + 3] = (rb[o + 3] * hm[i]) // 255
    return Image.frombytes("RGBA", (w, h), bytes(rb))


def build_boss_nightshade_burn() -> Image.Image:
    """
    NIGHTSHADE-9 — FRAME 2 ANIMATED (`boss_nightshade_burn.png`, 1536x768 -> 512x256 POT)
    EXACT pixel-locked 2nd animation frame of `boss_nightshade.png`:
      - Identical sculpted chitin hull (0.00px jitter!)
      - Supercharged glowing twin cyan-violet prism wing veins racing along armor crevices!
      - Overdriven white-hot scarlet-crimson beak optic, plasma wing blade & ventral intake gills!
      - Flared magenta-cyan Mach afterburner cores tucked cleanly inside rear shrouded nozzles!
    """
    base_path = OUT_DIR / "boss_nightshade.png"
    base = Image.open(base_path).convert("RGBA") if base_path.exists() else build_boss_nightshade()
    w, h = base.size  # 1536 x 768
    uri = image_to_data_uri(base)

    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 1536 768">
      <defs>
        <filter id="burnGlow" x="-40%" y="-40%" width="180%" height="180%">
          <feGaussianBlur stdDeviation="11" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <filter id="burnSoft"><feGaussianBlur stdDeviation="8"/></filter>
        <linearGradient id="prismVein" x1="0" y1="0" x2="1" y2="0">
          <stop offset="0%" stop-color="#A858FF"/>
          <stop offset="45%" stop-color="#4CF4FF"/>
          <stop offset="100%" stop-color="#FFFFFF"/>
        </linearGradient>
        <linearGradient id="afterburnJet" x1="1" y1="0.5" x2="0" y2="0.5">
          <stop offset="0%" stop-color="#FFFFFF"/>
          <stop offset="28%" stop-color="#88FFFF"/>
          <stop offset="62%" stop-color="#FF32B8"/>
          <stop offset="100%" stop-color="#9A20FF" stop-opacity="0"/>
        </linearGradient>
        <linearGradient id="hotCrimson" x1="0" y1="0" x2="1" y2="0">
          <stop offset="0%" stop-color="#FF4678"/>
          <stop offset="50%" stop-color="#FFF2F6"/>
          <stop offset="100%" stop-color="#FF2850"/>
        </linearGradient>
        <clipPath id="nsHullClip">
          <path d="M 196,356 C 272,304 420,256 568,236 C 680,218 820,218 994,248 C 1152,276 1316,332 1456,396 C 1384,424 1266,438 1148,442 C 1020,478 860,516 686,522 C 538,510 388,476 196,422 Z"/>
        </clipPath>
      </defs>

      <!-- 1. Flared Magenta-Cyan Mach Afterburner Cones (strictly inside x>=96 so 0px left expansion!) -->
      <g>
        <polygon points="232,314 102,338 232,362" fill="url(#afterburnJet)" filter="url(#burnGlow)"/>
        <polygon points="222,326 126,338 222,350" fill="#FFFFFF" opacity="0.95"/>
        <polygon points="232,396 96,422 232,448" fill="url(#afterburnJet)" filter="url(#burnGlow)"/>
        <polygon points="222,410 120,422 222,434" fill="#FFFFFF" opacity="0.95"/>
      </g>

      <!-- 2. Exact Pixel-Locked Frame-1 Base Hull -->
      <image href="{uri}" x="0" y="0" width="1536" height="768"/>

      <!-- 3. Supercharged Rear Nozzle Glow Cores -->
      <polygon points="158,322 232,318 232,358 158,354" fill="url(#afterburnJet)" opacity="0.92"/>
      <polygon points="150,402 232,400 232,444 150,438" fill="url(#afterburnJet)" opacity="0.92"/>

      <!-- 4. Supercharged Twin Cyan-Violet Prism Wing Veins & Overdriven Energy Conduits (clipped inside hull!) -->
      <g clip-path="url(#nsHullClip)">
        <!-- Crackling electric-cyan/violet veins branching from dorsal & ventral prism crystals along chitin seams -->
        <path d="M 358,288 C 460,260 562,254 662,276 C 728,292 742,336 604,366"
              fill="none" stroke="url(#prismVein)" stroke-width="9" stroke-linecap="round" filter="url(#burnGlow)"/>
        <path d="M 662,276 C 786,254 912,262 1004,296 C 1022,324 988,352 912,364"
              fill="none" stroke="url(#prismVein)" stroke-width="7" stroke-linecap="round" filter="url(#burnGlow)"/>
        <path d="M 378,438 C 474,458 552,462 614,456 C 696,448 764,432 880,418"
              fill="none" stroke="url(#prismVein)" stroke-width="8" stroke-linecap="round" filter="url(#burnGlow)"/>

        <!-- Blazing supercharged dorsal & ventral holographic prism cores -->
        <ellipse cx="662" cy="276" rx="92" ry="38" fill="#52F4FF" opacity="0.48" filter="url(#burnGlow)"/>
        <path d="M 608,274 C 642,258 692,256 718,272 C 692,288 642,290 608,274 Z" fill="#FFFFFF"/>
        <ellipse cx="614" cy="456" rx="88" ry="34" fill="#52F4FF" opacity="0.46" filter="url(#burnGlow)"/>
        <path d="M 562,456 C 596,442 644,442 668,456 C 644,470 596,470 562,456 Z" fill="#FFFFFF"/>

        <!-- Overdriven white-hot scarlet-crimson side plasma blade & beak optic -->
        <path d="M 304,402 C 562,370 946,368 1338,394 C 1072,396 648,398 304,414 Z"
              fill="url(#hotCrimson)" filter="url(#burnGlow)"/>
        <path d="M 1112,336 C 1182,342 1254,354 1308,370 C 1258,380 1186,374 1122,358 Z"
              fill="#FFFFFF" opacity="0.92" filter="url(#burnGlow)"/>
        <!-- Overheated ventral intake gill vents -->
        <path d="M 750,472 L 790,466 L 780,482 L 742,484 Z M 798,466 L 840,460 L 830,476 L 790,480 Z M 846,458 L 888,452 L 878,470 L 838,474 Z"
              fill="#FFF2D6" filter="url(#burnGlow)"/>
        <!-- Canopy cyan-violet HUD shimmer -->
        <path d="M 786,268 C 864,268 952,276 1012,292 C 946,304 858,302 778,288 Z"
              fill="#84F6FF" opacity="0.52" filter="url(#burnSoft)"/>
      </g>

      <!-- Supercharged dorsal & ventral tail fin crimson plasma highlights -->
      <polygon points="198,248 394,288 378,300 226,264" fill="#FFE6EE" opacity="0.72" filter="url(#burnSoft)"/>
      <polygon points="156,596 530,480 502,468 192,566" fill="#FFE6EE" opacity="0.65" filter="url(#burnSoft)"/>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


def build_boss_archon_ring() -> Image.Image:
    """
    ARCHON-ZERO SACRED PRECURSOR ASTROLABE RING (1024x1024 -> 512x512 POT, centered on (256,256))
    Sculpted weathered burnished-gold & carved dark-obsidian ancient orbital astrolabe ring with
    8 glowing electric-turquoise (#32F5D0) rune nodes around a wide empty transparent center —
    designed for true dual CW/CCW counter-rotating orbital animation behind `boss_archon.webp`!
    """
    w, h = 1024, 1024
    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 1024 1024">
      <defs>
        <filter id="archGoldTex">
          <feTurbulence type="fractalNoise" baseFrequency="0.042" numOctaves="4" seed="83"/>
          <feColorMatrix type="matrix" values="0 0 0 0 0.94  0 0 0 0 0.80  0 0 0 0 0.44  0 0 0 0.14 0"/>
        </filter>
        <filter id="glowArchRune" x="-45%" y="-45%" width="190%" height="190%">
          <feGaussianBlur stdDeviation="11" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <linearGradient id="archGoldMain" x1="0.1" y1="0.05" x2="0.9" y2="0.95">
          <stop offset="0%" stop-color="#FFF6C4"/>
          <stop offset="24%" stop-color="#EEB83C"/>
          <stop offset="56%" stop-color="#B07016"/>
          <stop offset="84%" stop-color="#E4AC34"/>
          <stop offset="100%" stop-color="#643A0C"/>
        </linearGradient>
        <linearGradient id="archObsid" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#4A5466"/>
          <stop offset="48%" stop-color="#262E3C"/>
          <stop offset="100%" stop-color="#1A202B"/>
        </linearGradient>
        <linearGradient id="archIvory" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#F6F0DC"/>
          <stop offset="55%" stop-color="#C8BEA4"/>
          <stop offset="100%" stop-color="#766C5A"/>
        </linearGradient>
        <radialGradient id="archRuneGem" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#FFFFFF"/>
          <stop offset="30%" stop-color="#96FFFF"/>
          <stop offset="68%" stop-color="#22E8D4"/>
          <stop offset="100%" stop-color="#0A5C68"/>
        </radialGradient>
        <!-- Annular clip strictly covering opaque ring body (r=360..422, strictly inside r=358..425 solid tracks) -->
        <clipPath id="ringBandClip">
          <path fill-rule="evenodd" d="M 512,90 A 422,422 0 1,0 512,934 A 422,422 0 1,0 512,90 Z M 512,152 A 360,360 0 1,1 512,872 A 360,360 0 1,1 512,152 Z"/>
        </clipPath>
      </defs>

      <!-- 1. Main Layered Sculpted Obsidian & Molten-Gold Astrolabe Wheel (wide empty center r>=270!) -->
      <!-- Outer carved obsidian structural backing ring -->
      <circle cx="512" cy="512" r="392" fill="none" stroke="url(#archObsid)" stroke-width="58"/>
      <!-- Stepped brushed molten-gold outer & inner bevel tracks -->
      <circle cx="512" cy="512" r="416" fill="none" stroke="url(#archGoldMain)" stroke-width="18"/>
      <circle cx="512" cy="512" r="366" fill="none" stroke="url(#archGoldMain)" stroke-width="16"/>
      <circle cx="512" cy="512" r="423" fill="none" stroke="#FFF8D8" stroke-width="4" opacity="0.68"/>
      <!-- Delicate inner sacred-geometry orbit track + cyan harmonic thread -->
      <circle cx="512" cy="512" r="326" fill="none" stroke="#EAB63C" stroke-width="8" stroke-dasharray="72 32" opacity="0.82"/>
      <circle cx="512" cy="512" r="392" fill="none" stroke="#32F5D0" stroke-width="6" stroke-dasharray="46 38" opacity="0.72" filter="url(#glowArchRune)"/>

      <!-- Weathered brushed ancient-gold surface texture strictly clipped to ring band -->
      <rect x="64" y="64" width="896" height="896" filter="url(#archGoldTex)" clip-path="url(#ringBandClip)"/>

      <!-- 2. 4 Heavy Cardinal Monolith Keystone Anchors (0, 90, 180, 270 deg) + 4 Ordinal Ivory Nodes (45..315 deg) -->
      <g transform="translate(512, 512)">
        <g id="cardinalKeystone">
          <!-- Stepped molten-gold & obsidian monolith keystone protruding cleanly on outer rim -->
          <polygon points="-44,-444 44,-444 64,-394 42,-336 -42,-336 -64,-394" fill="url(#archGoldMain)"/>
          <polygon points="-32,-432 32,-432 48,-394 30,-348 -30,-348 -48,-394" fill="url(#archObsid)"/>
          <!-- Ivory ceramic corner inlays -->
          <polygon points="-28,-424 -12,-424 -18,-394 -36,-394" fill="url(#archIvory)"/>
          <polygon points="28,-424 12,-424 18,-394 36,-394" fill="url(#archIvory)"/>
          <!-- Glowing electric-turquoise sacred diamond rune core -->
          <polygon points="0,-422 22,-394 0,-366 -22,-394" fill="url(#archRuneGem)" filter="url(#glowArchRune)"/>
          <polygon points="0,-408 10,-394 0,-380 -10,-394" fill="#FFFFFF"/>
          <!-- Inner pointing golden pointer spur toward center eye -->
          <polygon points="-14,-336 14,-336 0,-294" fill="url(#archGoldMain)"/>
        </g>
        <use href="#cardinalKeystone" transform="rotate(90)"/>
        <use href="#cardinalKeystone" transform="rotate(180)"/>
        <use href="#cardinalKeystone" transform="rotate(270)"/>

        <g id="ordinalNode" transform="rotate(45)">
          <polygon points="-28,-428 28,-428 38,-392 24,-354 -24,-354 -38,-392" fill="url(#archGoldMain)"/>
          <polygon points="-18,-416 18,-416 24,-392 14,-366 -14,-366 -24,-392" fill="url(#archIvory)"/>
          <circle cx="0" cy="-392" r="15" fill="#182230"/>
          <circle cx="0" cy="-392" r="11" fill="url(#archRuneGem)" filter="url(#glowArchRune)"/>
          <circle cx="0" cy="-392" r="5" fill="#FFFFFF"/>
        </g>
        <use href="#ordinalNode" transform="rotate(90)"/>
        <use href="#ordinalNode" transform="rotate(180)"/>
        <use href="#ordinalNode" transform="rotate(270)"/>

        <!-- 8 Fine Sculpted Golden Gear Notches midway between nodes (22.5, 67.5, ... deg) -->
        <g id="gearTick" transform="rotate(22.5)">
          <polygon points="-10,-430 10,-430 14,-408 -14,-408" fill="url(#archGoldMain)"/>
          <rect x="-12" y="-364" width="24" height="14" rx="3" fill="url(#archIvory)" opacity="0.88"/>
        </g>
        <use href="#gearTick" transform="rotate(45)"/>
        <use href="#gearTick" transform="rotate(90)"/>
        <use href="#gearTick" transform="rotate(135)"/>
        <use href="#gearTick" transform="rotate(180)"/>
        <use href="#gearTick" transform="rotate(225)"/>
        <use href="#gearTick" transform="rotate(270)"/>
        <use href="#gearTick" transform="rotate(315)"/>
      </g>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


def build_boss_valkyrie_nacelle() -> Image.Image:
    """
    HIVE-CARRIER VALKYRIE — ARTICULATED TILTING VTOL JET-TURBINE NACELLE (v6, Slot 329)
    1024x1024 -> 256x256 square POT RGBA, centered strictly on its gimbal axle (512,512) -> (128,128).
    Neutral 0 deg horizontal orientation: armored air intake on RIGHT (+X), vectored exhaust bell on LEFT (-X),
    matching exact Valkyrie palette (#4E5A32 olive-drab, #2B323A gunmetal, #D99B26 hazard gold, #FF8C1A glow).
    Nozzle tip center sits at SVG (176, 512) -> normalized (-0.328, 0.0) from (0.5, 0.5) for live plume anchoring!
    """
    w, h = 1024, 1024
    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 1024 1024">
      <defs>
        <filter id="nacGlow" x="-40%" y="-40%" width="180%" height="180%">
          <feGaussianBlur stdDeviation="12" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <linearGradient id="nacSteel" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#A6B4C2"/>
          <stop offset="22%" stop-color="#6A7886"/>
          <stop offset="68%" stop-color="#37414C"/>
          <stop offset="100%" stop-color="#222830"/>
        </linearGradient>
        <linearGradient id="nacOlive" x1="0.1" y1="0" x2="0.8" y2="1">
          <stop offset="0%" stop-color="#9CA472"/>
          <stop offset="28%" stop-color="#626C3E"/>
          <stop offset="72%" stop-color="#444C2A"/>
          <stop offset="100%" stop-color="#2B311C"/>
        </linearGradient>
        <linearGradient id="nacGold" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#FFE488"/>
          <stop offset="48%" stop-color="#D99B26"/>
          <stop offset="100%" stop-color="#845212"/>
        </linearGradient>
        <linearGradient id="nacNozzle" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#5E6A78"/>
          <stop offset="45%" stop-color="#2B323A"/>
          <stop offset="100%" stop-color="#191E24"/>
        </linearGradient>
        <radialGradient id="nacFurnace" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#FFFFFF"/>
          <stop offset="32%" stop-color="#FFE692"/>
          <stop offset="68%" stop-color="#FF8C1A"/>
          <stop offset="94%" stop-color="#B82C0C"/>
          <stop offset="100%" stop-color="#481208"/>
        </radialGradient>
        <radialGradient id="nacIntake" cx="55%" cy="50%" r="52%">
          <stop offset="0%" stop-color="#FFE08A"/>
          <stop offset="42%" stop-color="#FF8C1A"/>
          <stop offset="82%" stop-color="#6B200E"/>
          <stop offset="100%" stop-color="#1C222A"/>
        </radialGradient>
      </defs>

      <!-- Centered strictly on gimbal axle (512, 512) — >=43px clean rotation margin on all 4 sides! -->
      <g transform="translate(512, 512)">
        <!-- 1. Rear Thrust-Vectoring Exhaust Bell & Hinged Petals (LEFT -X, tip at x=-336) -->
        <polygon points="-220,-128 -322,-104 -322,104 -220,128" fill="url(#nacNozzle)"/>
        <!-- Upper & lower sunlit vectoring exhaust petals -->
        <polygon points="-224,-124 -318,-100 -318,-62 -224,-78" fill="#7D8C9A" opacity="0.52"/>
        <polygon points="-224,78 -318,62 -318,100 -224,124" fill="#181D24" opacity="0.65"/>
        <!-- Blazing rear molten-amber exhaust furnace mouth (exact nozzle center (-324, 0)) -->
        <ellipse cx="-320" cy="0" rx="34" ry="94" fill="#1A2028"/>
        <ellipse cx="-316" cy="0" rx="26" ry="78" fill="url(#nacFurnace)" filter="url(#nacGlow)"/>
        <ellipse cx="-312" cy="0" rx="13" ry="42" fill="#FFFBE4"/>

        <!-- 2. Main Armored Shrouded Gunmetal Turbine Nacelle Body -->
        <rect x="-248" y="-144" width="536" height="288" rx="58" fill="url(#nacSteel)"/>
        <!-- Crisp top sunlight bevel highlight along cylindrical housing -->
        <rect x="-214" y="-134" width="464" height="36" rx="16" fill="#D4E0EC" opacity="0.54"/>
        <!-- Grounded dark underside bevel -->
        <rect x="-214" y="100" width="464" height="34" rx="14" fill="#1A2028" opacity="0.55"/>

        <!-- 3. Bolted Olive-Drab Armored Central Engine Cowling (#4E5A32) -->
        <rect x="-156" y="-102" width="292" height="204" rx="22" fill="url(#nacOlive)"/>
        <rect x="-134" y="-88" width="248" height="20" rx="8" fill="#D6DCAC" opacity="0.46"/>
        <!-- Recessed horizontal cooling vents on olive cowling -->
        <rect x="-132" y="-54" width="76" height="12" rx="4" fill="#202618"/>
        <rect x="-132" y="-32" width="76" height="12" rx="4" fill="#202618"/>
        <rect x="-132" y="24" width="76" height="12" rx="4" fill="#202618"/>
        <rect x="-132" y="46" width="76" height="12" rx="4" fill="#202618"/>
        <!-- Metallic rivets on cowling corners -->
        <g>
          <circle cx="-136" cy="-78" r="7" fill="#222830"/><circle cx="-137" cy="-79" r="3" fill="#B2C0CE"/>
          <circle cx="116" cy="-78" r="7" fill="#222830"/><circle cx="115" cy="-79" r="3" fill="#B2C0CE"/>
          <circle cx="-136" cy="78" r="7" fill="#222830"/><circle cx="-137" cy="77" r="3" fill="#B2C0CE"/>
          <circle cx="116" cy="78" r="7" fill="#222830"/><circle cx="115" cy="77" r="3" fill="#B2C0CE"/>
        </g>

        <!-- 4. Bold Hazard-Gold Collar Band (#D99B26) & Armored Intake Shroud (RIGHT +X) -->
        <rect x="158" y="-128" width="38" height="256" rx="8" fill="url(#nacGold)"/>
        <rect x="164" y="-120" width="12" height="240" rx="4" fill="#FFF4B8" opacity="0.52"/>
        <!-- Heavy forward beveled intake ring + glowing turbine fan core -->
        <ellipse cx="272" cy="0" rx="54" ry="122" fill="#232A34"/>
        <ellipse cx="278" cy="0" rx="40" ry="98" fill="url(#nacIntake)"/>
        <!-- Subtle radial compressor fan blades inside intake -->
        <g stroke="#241814" stroke-width="6" opacity="0.72">
          <line x1="278" y1="-88" x2="278" y2="88"/>
          <line x1="246" y1="-44" x2="310" y2="44"/>
          <line x1="246" y1="44" x2="310" y2="-44"/>
        </g>
        <ellipse cx="282" cy="0" rx="18" ry="38" fill="#FFF8D8"/>

        <!-- 5. Sculpted Central Hydraulic Gimbal Axle Cap at EXACT (0, 0) = (512, 512)! -->
        <circle cx="0" cy="0" r="56" fill="#20262E"/>
        <circle cx="0" cy="0" r="46" fill="url(#nacSteel)"/>
        <circle cx="0" cy="0" r="32" fill="#262E38"/>
        <circle cx="0" cy="0" r="20" fill="url(#nacGold)"/>
        <circle cx="-4" cy="-4" r="8" fill="#FFF6CC" opacity="0.75"/>
      </g>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


def build_boss_valkyrie_turret() -> Image.Image:
    """
    HIVE-CARRIER VALKYRIE — ARTICULATED TWIN-BARREL TRACKING CHIN AUTOCANNON (v6, Slot 330)
    1024x1024 -> 256x256 square POT RGBA, centered strictly on its swivel pivot (512,512) -> (128,128).
    Points strictly RIGHT (0 deg, +X) so atan2(dy, dx) tracks the player saucer effortlessly!
    Muzzle tip center sits at SVG (874, 508) -> normalized (+0.354, -0.004) from (0.5, 0.5) for flashes & lasers!
    """
    w, h = 1024, 1024
    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 1024 1024">
      <defs>
        <filter id="turGlow" x="-45%" y="-45%" width="190%" height="190%">
          <feGaussianBlur stdDeviation="10" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <linearGradient id="turSteel" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#B0BECB"/>
          <stop offset="28%" stop-color="#647280"/>
          <stop offset="72%" stop-color="#323B46"/>
          <stop offset="100%" stop-color="#1E242C"/>
        </linearGradient>
        <linearGradient id="turOlive" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#A4AC78"/>
          <stop offset="35%" stop-color="#5E683B"/>
          <stop offset="85%" stop-color="#394024"/>
          <stop offset="100%" stop-color="#252A18"/>
        </linearGradient>
        <linearGradient id="turBarrel" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#E2ECF4"/>
          <stop offset="26%" stop-color="#8C9AA8"/>
          <stop offset="68%" stop-color="#444F5C"/>
          <stop offset="100%" stop-color="#232A32"/>
        </linearGradient>
        <linearGradient id="turGold" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#FFE688"/>
          <stop offset="50%" stop-color="#D99B26"/>
          <stop offset="100%" stop-color="#885212"/>
        </linearGradient>
        <linearGradient id="turMuzzle" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#FFC266"/>
          <stop offset="42%" stop-color="#E46C1E"/>
          <stop offset="100%" stop-color="#862E0E"/>
        </linearGradient>
        <radialGradient id="turOptic" cx="42%" cy="38%" r="58%">
          <stop offset="0%" stop-color="#FFF4CC"/>
          <stop offset="30%" stop-color="#FF7824"/>
          <stop offset="68%" stop-color="#E8241A"/>
          <stop offset="100%" stop-color="#5A0A0C"/>
        </radialGradient>
      </defs>

      <!-- Centered strictly on swivel pivot (512, 512), pointing RIGHT (0 deg), 1.20x scale for crisp detail & >=19px margin! -->
      <g transform="translate(512, 512) scale(1.20)">
        <!-- 1. Twin Parallel Heavy Armored Autocannon Barrels (pointing RIGHT +X to x=+362!) -->
        <!-- Upper barrel assembly -->
        <rect x="92" y="-58" width="234" height="38" rx="7" fill="url(#turBarrel)"/>
        <rect x="102" y="-53" width="208" height="10" rx="4" fill="#FFFFFF" opacity="0.52"/>
        <!-- Perforated cooling shroud vents on upper barrel -->
        <rect x="144" y="-44" width="24" height="10" rx="3" fill="#20262E"/>
        <rect x="184" y="-44" width="24" height="10" rx="3" fill="#20262E"/>
        <rect x="224" y="-44" width="24" height="10" rx="3" fill="#20262E"/>
        <!-- Upper muzzle brake collar (bold hazard-orange/amber tip for instant readability!) -->
        <rect x="308" y="-64" width="54" height="50" rx="8" fill="url(#turMuzzle)"/>
        <rect x="316" y="-58" width="14" height="38" rx="3" fill="#FFE69A" opacity="0.52"/>
        <rect x="346" y="-54" width="16" height="30" rx="3" fill="#222830"/>

        <!-- Lower barrel assembly -->
        <rect x="92" y="10" width="222" height="36" rx="7" fill="url(#turBarrel)"/>
        <rect x="102" y="15" width="196" height="9" rx="4" fill="#DCE6F0" opacity="0.45"/>
        <rect x="144" y="24" width="24" height="9" rx="3" fill="#20262E"/>
        <rect x="184" y="24" width="24" height="9" rx="3" fill="#20262E"/>
        <rect x="224" y="24" width="24" height="9" rx="3" fill="#20262E"/>
        <!-- Lower muzzle brake collar -->
        <rect x="298" y="4" width="52" height="48" rx="8" fill="url(#turMuzzle)"/>
        <rect x="306" y="10" width="14" height="36" rx="3" fill="#FFE69A" opacity="0.48"/>
        <rect x="334" y="14" width="16" height="28" rx="3" fill="#222830"/>

        <!-- Heavy twin-barrel stabilizer clamp bracket -->
        <rect x="120" y="-68" width="30" height="126" rx="7" fill="url(#turSteel)"/>
        <rect x="256" y="-64" width="22" height="118" rx="5" fill="#3B4552"/>

        <!-- 2. Armored Angular Hexagonal Breech & Ammo Drum Housing (centered around swivel (0,0)!) -->
        <polygon points="-164,-52 -88,-108 82,-102 138,-56 138,52 76,102 -96,104 -164,54" fill="url(#turSteel)"/>
        <!-- Sunlit top armor facet -->
        <polygon points="-150,-48 -84,-100 78,-94 128,-54 68,-44 -128,-38" fill="#D4E0EC" opacity="0.48"/>
        <!-- Olive-drab side armor cheek plate (#4E5A32) -->
        <polygon points="-132,-42 -68,-74 72,-70 104,-38 104,36 66,72 -76,72 -132,38" fill="url(#turOlive)"/>
        <!-- Bold hazard-gold rear counterweight stripe (#D99B26) -->
        <polygon points="-148,-40 -110,-66 -90,-66 -124,62 -148,46" fill="url(#turGold)"/>
        <!-- Crisp rivets on housing -->
        <circle cx="-62" cy="-54" r="6" fill="#20262E"/><circle cx="60" cy="-54" r="6" fill="#20262E"/>
        <circle cx="-62" cy="54" r="6" fill="#20262E"/><circle cx="60" cy="54" r="6" fill="#20262E"/>

        <!-- 3. Vivid Glowing Red-Amber Laser Target-Lock Optic Sensor on Forward Cheek -->
        <circle cx="72" cy="-2" r="30" fill="#1E242C"/>
        <circle cx="72" cy="-2" r="22" fill="url(#turOptic)" filter="url(#turGlow)"/>
        <circle cx="66" cy="-8" r="7" fill="#FFFFFF" opacity="0.88"/>

        <!-- 4. Sculpted Central Swivel Pivot Hub at EXACT (0, 0) = (512, 512)! -->
        <circle cx="0" cy="0" r="44" fill="#20262E"/>
        <circle cx="0" cy="0" r="34" fill="url(#turSteel)"/>
        <circle cx="0" cy="0" r="18" fill="url(#turGold)"/>
        <circle cx="-4" cy="-4" r="6" fill="#FFF8D4" opacity="0.82"/>
      </g>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


# ===========================================================================
# DISPATCH TABLE & MAIN RUNNER
# ===========================================================================
def copy_backup_portrait(filename: str) -> Image.Image:
    return Image.open(BACKUP_DIR / filename).convert("RGB")


def main() -> int:
    parser = argparse.ArgumentParser(description="Produce all 16 Grabatron: REBORN v3 lineless 2.5D PNGs")
    parser.add_argument("--only", nargs="*", default=None, help="Produce only specific asset keys")
    args = parser.parse_args()

    OUT_DIR.mkdir(parents=True, exist_ok=True)
    wanted = set(args.only) if args.only else None

    def need(key: str) -> bool:
        return (wanted is None) or (key in wanted)

    t0 = time.perf_counter()
    produced: List[str] = []

    # 1. Ship #6 SOLARIS-0 (4 assets)
    if need("ship6_hull"):
        print("  [1/16] Crafting ship6_hull.png (ink-stripped satin ceramic SOLARIS-0)...")
        build_ship6_hull().save(OUT_DIR / "ship6_hull.png")
        produced.append("ship6_hull")

    if need("ship6_hangar_icon"):
        print("  [2/16] Crafting ship6_hangar_icon.png (Skia 3/4 horizontal-crescent SOLARIS-0)...")
        build_ship6_hangar_icon().save(OUT_DIR / "ship6_hangar_icon.png")
        produced.append("ship6_hangar_icon")

    if need("ship6_claw_open") or need("ship6_claw_closed"):
        print("  [3-4/16] Crafting ship6_claw_open.png + ship6_claw_closed.png (2-state pixel-locked claws)...")
        co, cc = build_ship6_claws()
        if need("ship6_claw_open"):
            co.save(OUT_DIR / "ship6_claw_open.png")
            produced.append("ship6_claw_open")
        if need("ship6_claw_closed"):
            cc.save(OUT_DIR / "ship6_claw_closed.png")
            produced.append("ship6_claw_closed")

    # 2. 4 Multi-Part Bosses + 3 Satellites (7 assets)
    if need("boss_valkyrie"):
        print("  [5/16] Crafting boss_valkyrie.png (Skia HIVE-CARRIER VALKYRIE drone mothership)...")
        build_boss_valkyrie().save(OUT_DIR / "boss_valkyrie.png")
        produced.append("boss_valkyrie")

    if need("boss_drone_valkyrie"):
        print("  [6/16] Crafting boss_drone_valkyrie.png (Skia Meridian Wasp-Drone)...")
        build_boss_drone_valkyrie().save(OUT_DIR / "boss_drone_valkyrie.png")
        produced.append("boss_drone_valkyrie")

    if need("boss_icarus"):
        print("  [7/16] Crafting boss_icarus.png (ink-stripped Icarus + 3 #38E8FF tether ports)...")
        build_boss_icarus().save(OUT_DIR / "boss_icarus.png")
        produced.append("boss_icarus")

    if need("boss_relay_pod"):
        print("  [8/16] Crafting boss_relay_pod.png (Skia Aegis Relay Pod)...")
        build_boss_relay_pod().save(OUT_DIR / "boss_relay_pod.png")
        produced.append("boss_relay_pod")

    if need("boss_nightshade"):
        print("  [9/16] Crafting boss_nightshade.png (Skia pure 90-deg side-profile NIGHTSHADE-9)...")
        build_boss_nightshade().save(OUT_DIR / "boss_nightshade.png")
        produced.append("boss_nightshade")

    if need("boss_archon"):
        print("  [10/16] Crafting boss_archon.png (ink-stripped ring-free Archon-Zero core)...")
        build_boss_archon().save(OUT_DIR / "boss_archon.png")
        produced.append("boss_archon")

    if need("boss_archon_shard"):
        print("  [11/16] Crafting boss_archon_shard.png (Skia Precursor Solar-Monolith Shard)...")
        build_boss_archon_shard().save(OUT_DIR / "boss_archon_shard.png")
        produced.append("boss_archon_shard")

    # 3. 5 Unified Story Portraits
    if need("portrait_vex"):
        print("  [12/16] Crafting portrait_vex.png (alien Harvester visor-helm overpaint)...")
        build_portrait_vex().save(OUT_DIR / "portrait_vex.png")
        produced.append("portrait_vex")

    if need("portrait_archon"):
        print("  [13/16] Crafting portrait_archon.png (Skia volumetric sculpted monolith portrait)...")
        build_portrait_archon().save(OUT_DIR / "portrait_archon.png")
        produced.append("portrait_archon")

    for idx, pname in [(14, "portrait_kane"), (15, "portrait_hale"), (16, "portrait_vance")]:
        if need(pname):
            print(f"  [{idx}/22] Staging {pname}.png from v2 AI backup for v3 cast-grading...")
            shutil.copy2(BACKUP_DIR / f"{pname}.png", OUT_DIR / f"{pname}.png")
            produced.append(pname)

    # 4. v4 Articulated Animation Overlay & Frame-2 Sprites (6 NEW -> 22/22 Total!)
    if need("ship6_halo_ring"):
        print("  [17/22] Crafting ship6_halo_ring.png (Skia rotating solar astrolabe ring)...")
        build_ship6_halo_ring().save(OUT_DIR / "ship6_halo_ring.png")
        produced.append("ship6_halo_ring")

    if need("ship6_thruster_flare"):
        print("  [18/22] Crafting ship6_thruster_flare.png (Skia volumetric cyan-gold thruster plume)...")
        build_ship6_thruster_flare().save(OUT_DIR / "ship6_thruster_flare.png")
        produced.append("ship6_thruster_flare")

    if need("boss_valkyrie_bay_open"):
        print("  [19/22] Crafting boss_valkyrie_bay_open.png (pixel-locked Frame 2 bay doors open)...")
        build_boss_valkyrie_bay_open().save(OUT_DIR / "boss_valkyrie_bay_open.png")
        produced.append("boss_valkyrie_bay_open")

    if need("boss_icarus_pulse"):
        print("  [20/22] Crafting boss_icarus_pulse.png (pixel-locked Frame 2 rotating rim strobes)...")
        build_boss_icarus_pulse().save(OUT_DIR / "boss_icarus_pulse.png")
        produced.append("boss_icarus_pulse")

    if need("boss_nightshade_burn"):
        print("  [21/22] Crafting boss_nightshade_burn.png (pixel-locked Frame 2 prism veins & afterburner)...")
        build_boss_nightshade_burn().save(OUT_DIR / "boss_nightshade_burn.png")
        produced.append("boss_nightshade_burn")

    if need("boss_archon_ring"):
        print("  [22/24] Crafting boss_archon_ring.png (Skia sacred Precursor counter-rotating ring)...")
        build_boss_archon_ring().save(OUT_DIR / "boss_archon_ring.png")
        produced.append("boss_archon_ring")

    # 5. v6 Valkyrie Articulated Moving Parts (2 NEW -> 31/31 Total!)
    if need("boss_valkyrie_nacelle"):
        print("  [23/24] Crafting boss_valkyrie_nacelle.png (Skia articulated tilting VTOL turbine nacelle)...")
        build_boss_valkyrie_nacelle().save(OUT_DIR / "boss_valkyrie_nacelle.png")
        produced.append("boss_valkyrie_nacelle")

    if need("boss_valkyrie_turret"):
        print("  [24/24] Crafting boss_valkyrie_turret.png (Skia articulated twin-barrel tracking chin turret)...")
        build_boss_valkyrie_turret().save(OUT_DIR / "boss_valkyrie_turret.png")
        produced.append("boss_valkyrie_turret")

    dt = time.perf_counter() - t0
    print(f"\nProduced {len(produced)} v6 source PNGs in {dt:.2f}s -> {OUT_DIR}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
