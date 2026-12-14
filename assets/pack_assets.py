#!/usr/bin/env python3
"""
Grabatron: REBORN v3 — HD Asset Packing, Lineless Polish & QA Pipeline
======================================================================
Processes raw AI-generated PNGs from:
    scratch/reborn/assets/generated/
into 16 OpenGL ES 1.1-ready, power-of-two, zero-halo straight-RGBA WebP textures in:
    scratch/reborn/assets/packed/

Also automatically exports:
    scratch/reborn/assets/packed/hitbox_bounds.json  (1:1 visual hitbox calibration + 16.16 FP Java constants)
    scratch/reborn/design/BOARD_REBORN_V3_ASSETS.png (Dual-Sky Day #6FAEE0 / Night #172235 + Portrait Cast QA board)

v3 6-Pass Pure-Pillow Pipeline (Python 3.12 + Pillow — zero numpy/cv2 dependencies):
  Pass 1: Auto-calibrated chroma-key BFS + enclosed interior-hole cutout + pale-mist guard + shared claw-pivot lock
  Pass 2: 1px soft morphological alpha erosion + 5x5 solid-core RGB color-pull + orthogonal despill (zero day/night halos)
  Pass 3: Vanilla HD palette/contrast/luminance harmony + unified #080C14 portrait cast grade (portrait_vex lum >= 82)
  Pass 4: Optional programmatic #55FFA8 vanilla Hangar tab mint-cyan rim glow (--bake-hangar-glow)
  Pass 5: Premultiplied-alpha LANCZOS resize + >=14px safe rotation margin + 6-pass RGB edge-bleed + WebP exact=True
  Pass 6: Hitbox alpha-bounds export + 4 fail-loud QA gates (black-ink <=32%, fringe <=24, dual-sky halo & night contrast, <1.5 MB)

Usage:
    python pack_assets.py                    # Pack all 16 v3 assets + hitbox_bounds.json + BOARD_REBORN_V3_ASSETS.png
    python pack_assets.py --only ship6_hull  # Pack specific asset keys
    python pack_assets.py --bake-hangar-glow # Optional: bake #55FFA8 rim glow directly into ship6_hangar_icon.webp
    python pack_assets.py --selftest         # Run full v3 6-pass synthetic matting/pivot/QA self-test
"""

from __future__ import annotations

import argparse
import collections
import json
import math
import sys
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Dict, List, Optional, Tuple

from PIL import Image, ImageDraw, ImageEnhance, ImageFilter


SCRIPT_DIR = Path(__file__).resolve().parent
GENERATED_DIR = SCRIPT_DIR / "generated"
PACKED_DIR = SCRIPT_DIR / "packed"
DESIGN_DIR = SCRIPT_DIR.parent / "design"
BOARD_OUT_PATH = DESIGN_DIR / "BOARD_REBORN_V3_ASSETS.png"
BOARD_V4_ANIM_PATH = DESIGN_DIR / "BOARD_REBORN_V4_ANIM_ASSETS.png"
BOARD_V5_NEW_CHAR_PATH = SCRIPT_DIR / "BOARD_REBORN_V5_NEW_CHARACTER.png"
BOARD_V5_NPC_DESIGN_PATH = DESIGN_DIR / "BOARD_REBORN_V5_NPC_ASSETS.png"
BOARD_V6_VALK_PATH = SCRIPT_DIR / "BOARD_REBORN_V6_VALKYRIE_RIG.png"
BOARD_V6_VALK_DESIGN_PATH = DESIGN_DIR / "BOARD_REBORN_V6_VALKYRIE_RIG.png"
HITBOX_JSON_PATH = PACKED_DIR / "hitbox_bounds.json"

MAX_TOTAL_BUDGET_KB = 1536.0  # 1.5 MB hard budget across all 16 packed WebPs
WEBP_QUALITY_SPRITE = 92
WEBP_QUALITY_PORTRAIT = 90

# Dual-sky QA reference colors (V3_VFX_AND_SPRITE_POLISH.md §1.2 & §3 Pass 6)
DAY_SKY_RGB = (111, 174, 224)    # #6FAEE0 (Nevada daylight sky, lum ~160)
NIGHT_SKY_RGB = (23, 34, 53)     # #172235 (Area 51 midnight sky, lum ~31)
COMMS_BG_RGB = (8, 12, 20)       # #080C14 (Obsidian glass CommsBox black floor)

# Shared claw mounting socket anchor on 256x256 POT canvas
CLAW_SOCKET_TARGET_X = 128
CLAW_SOCKET_TARGET_Y = 34


@dataclass(frozen=True)
class AssetSpec:
    key: str
    raw_filename: str
    packed_filename: str
    target_w: int
    target_h: int
    chroma_key: str  # "magenta", "green", or "opaque_portrait"
    pad_left: int = 16
    pad_right: int = 16
    pad_top: int = 14
    pad_bottom: int = 14
    align_mode: str = "center"  # "center", "top", "claw_pivot", "centered_canvas"
    category: str = "sprite"    # "ship6", "boss", "satellite", "portrait", "ring_overlay", "fx_overlay", "boss_anim"
    dark_craft: bool = False
    soften_ink: bool = False
    min_portrait_lum: float = 0.0
    world_w_fp: int = 0
    world_h_fp: int = 0
    frame_lock_ref: str = ""    # Lock exact crop/scale/paste transform to reference Frame-1 key (0px jitter!)


# Canonical v3 16-asset manifest — synced 1:1 with V3_VFX_AND_SPRITE_POLISH.md & V3_CONCEPT_OVERHAUL.md
MANIFEST: List[AssetSpec] = [
    # --- Ship #6: SOLARIS-0 (Precursor Apex Saucer + True 2-State Clamping Claw) ---
    AssetSpec(
        key="ship6_hull",
        raw_filename="ship6_hull.png",
        packed_filename="ship6_hull.webp",
        target_w=512,
        target_h=256,
        chroma_key="magenta",
        pad_left=16,
        pad_right=16,
        pad_top=14,
        pad_bottom=14,
        align_mode="center",
        category="ship6",
        world_w_fp=589824,   # 9.0m
        world_h_fp=294912,   # 4.5m
    ),
    AssetSpec(
        key="ship6_hangar_icon",
        raw_filename="ship6_hangar_icon.png",
        packed_filename="ship6_hangar_icon.webp",
        target_w=512,
        target_h=512,
        chroma_key="magenta",
        pad_left=24,
        pad_right=24,
        pad_top=24,
        pad_bottom=24,
        align_mode="center",
        category="ship6",
    ),
    AssetSpec(
        key="ship6_claw_open",
        raw_filename="ship6_claw_open.png",
        packed_filename="ship6_claw_open.webp",
        target_w=256,
        target_h=256,
        chroma_key="magenta",
        pad_left=16,
        pad_right=16,
        pad_top=12,
        pad_bottom=14,
        align_mode="claw_pivot",
        category="ship6",
    ),
    AssetSpec(
        key="ship6_claw_closed",
        raw_filename="ship6_claw_closed.png",
        packed_filename="ship6_claw_closed.webp",
        target_w=256,
        target_h=256,
        chroma_key="magenta",
        pad_left=16,
        pad_right=16,
        pad_top=12,
        pad_bottom=14,
        align_mode="claw_pivot",
        category="ship6",
    ),
    # --- 4 Multi-Part Aerial Rival Bosses + 3 Grabbable Orbital Satellites ---
    AssetSpec(
        key="boss_valkyrie",
        raw_filename="boss_valkyrie.png",
        packed_filename="boss_valkyrie.webp",
        target_w=512,
        target_h=256,
        chroma_key="green",
        pad_left=18,
        pad_right=18,
        pad_top=14,
        pad_bottom=14,
        align_mode="center",
        category="boss",
        world_w_fp=950272,   # 14.5m
        world_h_fp=475136,   # 7.25m
    ),
    AssetSpec(
        key="boss_drone_valkyrie",
        raw_filename="boss_drone_valkyrie.png",
        packed_filename="boss_drone_valkyrie.webp",
        target_w=256,
        target_h=256,
        chroma_key="green",
        pad_left=18,
        pad_right=18,
        pad_top=18,
        pad_bottom=18,
        align_mode="center",
        category="satellite",
        world_w_fp=222822,   # 3.4m
        world_h_fp=222822,   # 3.4m
    ),
    AssetSpec(
        key="boss_icarus",
        raw_filename="boss_icarus.png",
        packed_filename="boss_icarus.webp",
        target_w=512,
        target_h=256,
        chroma_key="green",
        pad_left=18,
        pad_right=18,
        pad_top=14,
        pad_bottom=14,
        align_mode="center",
        category="boss",
        world_w_fp=865075,   # 13.2m
        world_h_fp=432538,   # 6.6m
    ),
    AssetSpec(
        key="boss_relay_pod",
        raw_filename="boss_relay_pod.png",
        packed_filename="boss_relay_pod.webp",
        target_w=256,
        target_h=256,
        chroma_key="green",
        pad_left=18,
        pad_right=18,
        pad_top=18,
        pad_bottom=18,
        align_mode="center",
        category="satellite",
        world_w_fp=209715,   # 3.2m
        world_h_fp=209715,   # 3.2m
    ),
    AssetSpec(
        key="boss_nightshade",
        raw_filename="boss_nightshade.png",
        packed_filename="boss_nightshade.webp",
        target_w=512,
        target_h=256,
        chroma_key="green",
        pad_left=18,
        pad_right=18,
        pad_top=14,
        pad_bottom=14,
        align_mode="center",
        category="boss",
        dark_craft=True,
        world_w_fp=930611,   # 14.2m
        world_h_fp=465306,   # 7.1m
    ),
    AssetSpec(
        key="boss_archon",
        raw_filename="boss_archon.png",
        packed_filename="boss_archon.webp",
        target_w=512,
        target_h=256,
        chroma_key="magenta",
        pad_left=18,
        pad_right=18,
        pad_top=14,
        pad_bottom=14,
        align_mode="center",
        category="boss",
        world_w_fp=1153434,  # 17.6m
        world_h_fp=576717,   # 8.8m
    ),
    AssetSpec(
        key="boss_archon_shard",
        raw_filename="boss_archon_shard.png",
        packed_filename="boss_archon_shard.webp",
        target_w=256,
        target_h=256,
        chroma_key="magenta",
        pad_left=18,
        pad_right=18,
        pad_top=18,
        pad_bottom=18,
        align_mode="center",
        category="satellite",
        world_w_fp=249037,   # 3.8m
        world_h_fp=249037,   # 3.8m
    ),
    # --- 5 Story Character Portraits (Unified Painted Arcade Cast) ---
    AssetSpec(
        key="portrait_vex",
        raw_filename="portrait_vex.png",
        packed_filename="portrait_vex.webp",
        target_w=256,
        target_h=256,
        chroma_key="opaque_portrait",
        category="portrait",
        min_portrait_lum=82.0,
    ),
    AssetSpec(
        key="portrait_kane",
        raw_filename="portrait_kane.png",
        packed_filename="portrait_kane.webp",
        target_w=256,
        target_h=256,
        chroma_key="opaque_portrait",
        category="portrait",
        soften_ink=True,
    ),
    AssetSpec(
        key="portrait_vance",
        raw_filename="portrait_vance.png",
        packed_filename="portrait_vance.webp",
        target_w=256,
        target_h=256,
        chroma_key="opaque_portrait",
        category="portrait",
    ),
    AssetSpec(
        key="portrait_hale",
        raw_filename="portrait_hale.png",
        packed_filename="portrait_hale.webp",
        target_w=256,
        target_h=256,
        chroma_key="opaque_portrait",
        category="portrait",
        soften_ink=True,
    ),
    AssetSpec(
        key="portrait_archon",
        raw_filename="portrait_archon.png",
        packed_filename="portrait_archon.webp",
        target_w=256,
        target_h=256,
        chroma_key="opaque_portrait",
        category="portrait",
    ),
    # --- v4 Articulated Animation Overlay & Frame-2 Sprites (6 NEW -> 22/22 Total!) ---
    AssetSpec(
        key="ship6_halo_ring",
        raw_filename="ship6_halo_ring.png",
        packed_filename="ship6_halo_ring.webp",
        target_w=256,
        target_h=256,
        chroma_key="magenta",
        pad_left=16,
        pad_right=16,
        pad_top=16,
        pad_bottom=16,
        align_mode="centered_canvas",
        category="ring_overlay",
    ),
    AssetSpec(
        key="ship6_thruster_flare",
        raw_filename="ship6_thruster_flare.png",
        packed_filename="ship6_thruster_flare.webp",
        target_w=256,
        target_h=256,
        chroma_key="magenta",
        pad_left=20,
        pad_right=20,
        pad_top=14,
        pad_bottom=14,
        align_mode="top",
        category="fx_overlay",
    ),
    AssetSpec(
        key="boss_valkyrie_bay_open",
        raw_filename="boss_valkyrie_bay_open.png",
        packed_filename="boss_valkyrie_bay_open.webp",
        target_w=512,
        target_h=256,
        chroma_key="green",
        pad_left=18,
        pad_right=18,
        pad_top=14,
        pad_bottom=14,
        align_mode="center",
        category="boss_anim",
        frame_lock_ref="boss_valkyrie",
    ),
    AssetSpec(
        key="boss_icarus_pulse",
        raw_filename="boss_icarus_pulse.png",
        packed_filename="boss_icarus_pulse.webp",
        target_w=512,
        target_h=256,
        chroma_key="green",
        pad_left=18,
        pad_right=18,
        pad_top=14,
        pad_bottom=14,
        align_mode="center",
        category="boss_anim",
        frame_lock_ref="boss_icarus",
    ),
    AssetSpec(
        key="boss_nightshade_burn",
        raw_filename="boss_nightshade_burn.png",
        packed_filename="boss_nightshade_burn.webp",
        target_w=512,
        target_h=256,
        chroma_key="green",
        pad_left=18,
        pad_right=18,
        pad_top=14,
        pad_bottom=14,
        align_mode="center",
        category="boss_anim",
        dark_craft=True,
        frame_lock_ref="boss_nightshade",
    ),
    AssetSpec(
        key="boss_archon_ring",
        raw_filename="boss_archon_ring.png",
        packed_filename="boss_archon_ring.webp",
        target_w=512,
        target_h=512,
        chroma_key="magenta",
        pad_left=22,
        pad_right=22,
        pad_top=22,
        pad_bottom=22,
        align_mode="centered_canvas",
        category="ring_overlay",
    ),
    # --- v5 Original Character RADIO DALE 51.9 & PARANOIA RADIO SHACK (7 NEW -> 29/29 Total!) ---
    AssetSpec(
        key="npc_dale_walk1",
        raw_filename="npc_dale_walk1.png",
        packed_filename="npc_dale_walk1.webp",
        target_w=128,
        target_h=128,
        chroma_key="magenta",
        pad_left=10,
        pad_right=10,
        pad_top=10,
        pad_bottom=10,
        align_mode="centered_canvas",
        category="npc",
        world_w_fp=262144,   # 4.0m
        world_h_fp=262144,   # 4.0m
    ),
    AssetSpec(
        key="npc_dale_walk2",
        raw_filename="npc_dale_walk2.png",
        packed_filename="npc_dale_walk2.webp",
        target_w=128,
        target_h=128,
        chroma_key="magenta",
        pad_left=10,
        pad_right=10,
        pad_top=10,
        pad_bottom=10,
        align_mode="centered_canvas",
        category="npc",
        world_w_fp=262144,
        world_h_fp=262144,
    ),
    AssetSpec(
        key="npc_dale_flail",
        raw_filename="npc_dale_flail.png",
        packed_filename="npc_dale_flail.webp",
        target_w=128,
        target_h=128,
        chroma_key="magenta",
        pad_left=10,
        pad_right=10,
        pad_top=10,
        pad_bottom=10,
        align_mode="centered_canvas",
        category="npc",
        world_w_fp=262144,
        world_h_fp=262144,
    ),
    AssetSpec(
        key="bldg_radio_shack",
        raw_filename="bldg_radio_shack.png",
        packed_filename="bldg_radio_shack.webp",
        target_w=512,
        target_h=256,
        chroma_key="magenta",
        pad_left=14,
        pad_right=14,
        pad_top=14,
        pad_bottom=14,
        align_mode="centered_canvas",
        category="building",
        world_w_fp=1179648,  # 18.0m
        world_h_fp=589824,   # 9.0m
    ),
    AssetSpec(
        key="bldg_radio_shack_ruin",
        raw_filename="bldg_radio_shack_ruin.png",
        packed_filename="bldg_radio_shack_ruin.webp",
        target_w=512,
        target_h=256,
        chroma_key="magenta",
        pad_left=14,
        pad_right=14,
        pad_top=14,
        pad_bottom=14,
        align_mode="centered_canvas",
        category="building",
        world_w_fp=1179648,
        world_h_fp=589824,
    ),
    AssetSpec(
        key="bldg_radio_dish",
        raw_filename="bldg_radio_dish.png",
        packed_filename="bldg_radio_dish.webp",
        target_w=256,
        target_h=256,
        chroma_key="magenta",
        pad_left=22,
        pad_right=22,
        pad_top=22,
        pad_bottom=22,
        align_mode="centered_canvas",
        category="building_prop",
        world_w_fp=340787,   # 5.2m
        world_h_fp=340787,   # 5.2m
    ),
    AssetSpec(
        key="portrait_dale",
        raw_filename="portrait_dale.png",
        packed_filename="portrait_dale.webp",
        target_w=256,
        target_h=256,
        chroma_key="opaque_portrait",
        category="portrait",
        min_portrait_lum=72.0,
    ),
    # --- v6 Articulated Valkyrie Moving Parts (2 NEW -> 31/31 Total, Slots 329..330!) ---
    AssetSpec(
        key="boss_valkyrie_nacelle",
        raw_filename="boss_valkyrie_nacelle.png",
        packed_filename="boss_valkyrie_nacelle.webp",
        target_w=256,
        target_h=256,
        chroma_key="magenta",
        pad_left=24,
        pad_right=24,
        pad_top=24,
        pad_bottom=24,
        align_mode="centered_canvas",
        category="boss_part",
    ),
    AssetSpec(
        key="boss_valkyrie_turret",
        raw_filename="boss_valkyrie_turret.png",
        packed_filename="boss_valkyrie_turret.webp",
        target_w=256,
        target_h=256,
        chroma_key="magenta",
        pad_left=24,
        pad_right=24,
        pad_top=24,
        pad_bottom=24,
        align_mode="centered_canvas",
        category="boss_part",
    ),
]

SPEC_BY_KEY: Dict[str, AssetSpec] = {s.key: s for s in MANIFEST}


def is_power_of_two(n: int) -> bool:
    return n > 0 and (n & (n - 1)) == 0


def clamp_byte(v: float) -> int:
    if v <= 0.0:
        return 0
    if v >= 255.0:
        return 255
    return int(v + 0.5)


def rgb_lum(r: int, g: int, b: int) -> float:
    return 0.299 * r + 0.587 * g + 0.114 * b


def sample_border_bg(
    rgb: bytes, w: int, h: int, chroma_key: str
) -> Tuple[int, int, int, int]:
    """Estimate actual generated background RGB from image corners & border strip."""
    rs: List[int] = []
    gs: List[int] = []
    bs: List[int] = []
    margin = max(4, min(16, w // 32, h // 32))
    step = max(1, min(w, h) // 128)
    is_green = chroma_key == "green"

    def add_px(x: int, y: int) -> None:
        idx = (y * w + x) * 3
        r, g, b = rgb[idx], rgb[idx + 1], rgb[idx + 2]
        ex = (g - (r if r > b else b)) if is_green else ((r if r < b else b) - g)
        if ex >= 35:
            rs.append(r)
            gs.append(g)
            bs.append(b)

    for y in range(0, margin, step):
        for x in range(0, w, step):
            add_px(x, y)
            add_px(x, h - 1 - y)
    for x in range(0, margin, step):
        for y in range(margin, h - margin, step):
            add_px(x, y)
            add_px(w - 1 - x, y)

    if not rs:
        return (0, 255, 0, 0) if is_green else (255, 0, 255, 0)

    rs.sort()
    gs.sort()
    bs.sort()
    mid = len(rs) // 2
    br, bg, bb = rs[mid], gs[mid], bs[mid]
    ex = (bg - max(br, bb)) if is_green else (min(br, bb) - bg)
    return (br, bg, bb, ex)


# ---------------------------------------------------------------------------
# PASS 1 — Auto-Calibrated Chroma Matte + Pale-Mist Guard + Interior Holes
# ---------------------------------------------------------------------------
def chroma_key_matte(im: Image.Image, chroma_key: str) -> Tuple[Image.Image, Dict[str, float]]:
    """
    Remove solid green (#00FF00) or magenta (#FF00FF) chroma background using:
      1. Auto-calibrated border BG detection
      2. Exterior 4-neighbor BFS flood-fill (handles BG vignette & subtle cast shadows)
      3. Interior enclosed chroma-hole extraction (halo gaps & claw mounting ring eyelet)
      4. 3-pixel edge transition with Upgrade-A pale-mist guard + unmixing + despill
      5. Tiny detached-speckle removal (preserves floating crescent wings & ring segments)
    """
    src = im.convert("RGB")
    w, h = src.size
    if max(w, h) > 1280:
        scale = 1280.0 / max(w, h)
        src = src.resize(
            (max(1, int(round(w * scale))), max(1, int(round(h * scale)))),
            Image.Resampling.LANCZOS,
        )
        w, h = src.size

    rgb = src.tobytes()
    n = w * h
    br, bg, bb, bg_ex = sample_border_bg(rgb, w, h, chroma_key)
    is_green = chroma_key == "green"

    excess = [0] * n
    if is_green:
        for i in range(n):
            j = i * 3
            r, g, b = rgb[j], rgb[j + 1], rgb[j + 2]
            excess[i] = g - (r if r > b else b)
    else:
        for i in range(n):
            j = i * 3
            r, g, b = rgb[j], rgb[j + 1], rgb[j + 2]
            excess[i] = (r if r < b else b) - g

    # 1. Exterior BFS flood-fill from image border
    bg_mask = bytearray(n)
    q = collections.deque()

    def is_ext_bg(idx: int) -> bool:
        ex = excess[idx]
        if ex >= 26:
            return True
        if ex >= 14:
            j = idx * 3
            dr = rgb[j] - br
            dg = rgb[j + 1] - bg
            db = rgb[j + 2] - bb
            if dr * dr + dg * dg + db * db <= 4200:
                return True
        return False

    for x in range(w):
        for idx in (x, (h - 1) * w + x):
            if not bg_mask[idx] and is_ext_bg(idx):
                bg_mask[idx] = 1
                q.append(idx)
    for y in range(1, h - 1):
        for idx in (y * w, y * w + (w - 1)):
            if not bg_mask[idx] and is_ext_bg(idx):
                bg_mask[idx] = 1
                q.append(idx)

    while q:
        cur = q.popleft()
        x = cur % w
        y = cur // w
        if x > 0 and not bg_mask[cur - 1] and is_ext_bg(cur - 1):
            bg_mask[cur - 1] = 1
            q.append(cur - 1)
        if x + 1 < w and not bg_mask[cur + 1] and is_ext_bg(cur + 1):
            bg_mask[cur + 1] = 1
            q.append(cur + 1)
        if y > 0 and not bg_mask[cur - w] and is_ext_bg(cur - w):
            bg_mask[cur - w] = 1
            q.append(cur - w)
        if y + 1 < h and not bg_mask[cur + w] and is_ext_bg(cur + w):
            bg_mask[cur + w] = 1
            q.append(cur + w)

    # 2. Interior enclosed chroma-hole extraction (strong pure-chroma seeds only)
    hole_seeds = 0
    for i in range(n):
        if bg_mask[i]:
            continue
        if excess[i] >= 92:
            j = i * 3
            r, g, b = rgb[j], rgb[j + 1], rgb[j + 2]
            if is_green:
                strong = (g >= 130 and r <= 120 and b <= 120)
            else:
                strong = (r >= 130 and b >= 130 and g <= 120)
            if strong:
                bg_mask[i] = 1
                q.append(i)
                hole_seeds += 1

    while q:
        cur = q.popleft()
        x = cur % w
        y = cur // w
        for nb in (
            cur - 1 if x > 0 else -1,
            cur + 1 if x + 1 < w else -1,
            cur - w if y > 0 else -1,
            cur + w if y + 1 < h else -1,
        ):
            if nb >= 0 and not bg_mask[nb] and excess[nb] >= 32:
                bg_mask[nb] = 1
                q.append(nb)

    # 3. Distance-from-BG band (1..4 px inward into foreground)
    dist = bytearray(n)
    ring = collections.deque()
    for i in range(n):
        if bg_mask[i]:
            continue
        x = i % w
        y = i // w
        touches_bg = (
            (x > 0 and bg_mask[i - 1])
            or (x + 1 < w and bg_mask[i + 1])
            or (y > 0 and bg_mask[i - w])
            or (y + 1 < h and bg_mask[i + w])
        )
        if touches_bg:
            dist[i] = 1
            ring.append(i)
        else:
            dist[i] = 5

    while ring:
        cur = ring.popleft()
        d = dist[cur]
        if d >= 4:
            continue
        nd = d + 1
        x = cur % w
        y = cur // w
        if x > 0 and dist[cur - 1] > nd:
            dist[cur - 1] = nd
            ring.append(cur - 1)
        if x + 1 < w and dist[cur + 1] > nd:
            dist[cur + 1] = nd
            ring.append(cur + 1)
        if y > 0 and dist[cur - w] > nd:
            dist[cur - w] = nd
            ring.append(cur - w)
        if y + 1 < h and dist[cur + w] > nd:
            dist[cur + w] = nd
            ring.append(cur + w)

    # 4. Build straight-RGBA buffer with Upgrade-A pale-mist guard + unmixing + despill
    out = bytearray(n * 4)
    for i in range(n):
        o = i * 4
        if bg_mask[i]:
            continue

        j = i * 3
        r, g, b = rgb[j], rgb[j + 1], rgb[j + 2]
        d = dist[i]
        ex = excess[i]

        if d == 1:
            if ex >= 26:
                a = 0
            elif ex <= 3:
                a = 255
            else:
                a = clamp_byte(255.0 * (1.0 - (ex - 3.0) / 23.0))
        elif d == 2:
            if ex >= 42:
                a = 0
            elif ex <= 8:
                a = 255
            else:
                a = clamp_byte(255.0 * (1.0 - (ex - 8.0) / 34.0))
        elif d == 3 and ex >= 22:
            if ex >= 64:
                a = 0
            else:
                a = clamp_byte(255.0 * (1.0 - (ex - 22.0) / 42.0))
        else:
            a = 255

        # Upgrade A: Pale neutral/off-chroma outer mist guard (#FFCCFF / #CCFFCC)
        if a > 0 and d <= 2 and ex >= 12:
            lum = 0.299 * r + 0.587 * g + 0.114 * b
            if lum > 200.0:
                mist_scale = max(0.0, min(1.0, (26.0 - ex) / 14.0))
                a = clamp_byte(a * mist_scale)

        if a == 0:
            continue

        if a < 255:
            af = a / 255.0
            inv = 1.0 - af
            denom = af if af > 0.22 else 0.22
            r = clamp_byte((r - inv * br) / denom)
            g = clamp_byte((g - inv * bg) / denom)
            b = clamp_byte((b - inv * bb) / denom)

        # Hard orthogonal despill on outer rings
        if d <= 4 or ex > 16:
            if is_green:
                m = r if r > b else b
                if g > m:
                    g = m if d <= 2 else (m + (g - m) // 4)
            else:
                m = r if r < b else b
                if m > g:
                    spill = m - g
                    if d <= 2:
                        r = max(0, r - spill)
                        b = max(0, b - spill)
                    else:
                        cut = (spill * 3) // 4
                        r = max(0, r - cut)
                        b = max(0, b - cut)

        out[o] = r
        out[o + 1] = g
        out[o + 2] = b
        out[o + 3] = a

    # 5. Connected-component speckle cleanup (remove tiny dust < 0.12% of main body)
    visited = bytearray(n)
    comps: List[List[int]] = []
    for i in range(n):
        if visited[i] or out[i * 4 + 3] <= 20:
            continue
        comp: List[int] = []
        cq = collections.deque([i])
        visited[i] = 1
        while cq:
            cur = cq.popleft()
            comp.append(cur)
            x = cur % w
            y = cur // w
            if x > 0 and not visited[cur - 1] and out[(cur - 1) * 4 + 3] > 20:
                visited[cur - 1] = 1
                cq.append(cur - 1)
            if x + 1 < w and not visited[cur + 1] and out[(cur + 1) * 4 + 3] > 20:
                visited[cur + 1] = 1
                cq.append(cur + 1)
            if y > 0 and not visited[cur - w] and out[(cur - w) * 4 + 3] > 20:
                visited[cur - w] = 1
                cq.append(cur - w)
            if y + 1 < h and not visited[cur + w] and out[(cur + w) * 4 + 3] > 20:
                visited[cur + w] = 1
                cq.append(cur + w)
        comps.append(comp)

    specks_removed = 0
    if comps:
        max_size = max(len(c) for c in comps)
        min_keep = max(24, int(max_size * 0.0012))
        for comp in comps:
            if len(comp) < min_keep:
                specks_removed += len(comp)
                for idx in comp:
                    o = idx * 4
                    out[o] = out[o + 1] = out[o + 2] = out[o + 3] = 0

    matted = Image.frombytes("RGBA", (w, h), bytes(out))
    info = {
        "bg_r": float(br),
        "bg_g": float(bg),
        "bg_b": float(bb),
        "bg_excess": float(bg_ex),
        "hole_seeds": float(hole_seeds),
        "specks_removed": float(specks_removed),
    }
    return matted, info


# ---------------------------------------------------------------------------
# PASS 2 — 1px Soft Alpha Erosion + 5x5 Solid-Core RGB Color-Pull + Despill
# ---------------------------------------------------------------------------
def erode_and_defringe(im: Image.Image, chroma_key: str) -> Image.Image:
    """
    Eliminates both white/grey halos on night sky (#172235) and dark/colored fringes
    on day sky (#6FAEE0) before downsampling:
      1. Soft 1px morphological alpha erosion on semi-transparent pixels touching A==0
      2. 5x5 solid-core (A>=245) RGB color pull into surviving semi-transparent edges
      3. Orthogonal despill clamp
    """
    w, h = im.size
    raw = im.tobytes()
    buf = bytearray(raw)
    is_green = chroma_key == "green"

    # Step 2a: Soft 1px alpha erosion strictly on boundary pixels touching A==0
    for y in range(h):
        row = y * w
        for x in range(w):
            idx = row + x
            o = idx * 4
            a = raw[o + 3]
            if a == 0 or a == 255:
                continue
            al = raw[(idx - 1) * 4 + 3] if x > 0 else 0
            ar = raw[(idx + 1) * 4 + 3] if x + 1 < w else 0
            au = raw[(idx - w) * 4 + 3] if y > 0 else 0
            ad = raw[(idx + w) * 4 + 3] if y + 1 < h else 0
            if al == 0 or ar == 0 or au == 0 or ad == 0:
                min_nb = min(al, ar, au, ad)
                a_new = int(a * 0.55 + min_nb * 0.45) - 18
                if a_new < 10:
                    buf[o] = buf[o + 1] = buf[o + 2] = buf[o + 3] = 0
                else:
                    buf[o + 3] = a_new

    # Step 2b: 5x5 solid-core (A >= 245) RGB pull into surviving semi-transparent edges
    snap = bytes(buf)
    for y in range(h):
        row = y * w
        for x in range(w):
            idx = row + x
            o = idx * 4
            a = snap[o + 3]
            if a < 10 or a >= 245:
                continue
            sr = sg = sb = cnt = 0
            y0 = 0 if y < 2 else y - 2
            y1 = h - 1 if y + 2 >= h else y + 2
            x0 = 0 if x < 2 else x - 2
            x1 = w - 1 if x + 2 >= w else x + 2
            for ny in range(y0, y1 + 1):
                nrow = ny * w
                for nx in range(x0, x1 + 1):
                    no = (nrow + nx) * 4
                    if snap[no + 3] >= 245:
                        sr += snap[no]
                        sg += snap[no + 1]
                        sb += snap[no + 2]
                        cnt += 1
            r, g, b = snap[o], snap[o + 1], snap[o + 2]
            if cnt > 0:
                r = clamp_byte(0.85 * (sr / cnt) + 0.15 * r)
                g = clamp_byte(0.85 * (sg / cnt) + 0.15 * g)
                b = clamp_byte(0.85 * (sb / cnt) + 0.15 * b)
            # Final orthogonal despill clamp
            if is_green:
                m = r if r > b else b
                if g > m:
                    g = m
            else:
                m = r if r < b else b
                if m > g:
                    spill = m - g
                    r = max(0, r - spill)
                    b = max(0, b - spill)
            buf[o] = r
            buf[o + 1] = g
            buf[o + 2] = b

    return Image.frombytes("RGBA", (w, h), bytes(buf))


# ---------------------------------------------------------------------------
# PASS 3 — Vanilla HD Palette, Contrast & Portrait Cast Harmony Grade
# ---------------------------------------------------------------------------
def measure_fg_stats(im: Image.Image, alpha_thresh: int = 200) -> Tuple[float, float, float]:
    """Return (mean_lum, std_lum, mean_sat) over pixels with alpha >= alpha_thresh."""
    raw = im.tobytes()
    cnt = 0
    sl = sl2 = ss = 0.0
    for i in range(0, len(raw), 4):
        if raw[i + 3] >= alpha_thresh:
            r, g, b = raw[i], raw[i + 1], raw[i + 2]
            lum = 0.299 * r + 0.587 * g + 0.114 * b
            mx = max(r, g, b)
            mn = min(r, g, b)
            sat = ((mx - mn) / mx) if mx > 0 else 0.0
            sl += lum
            sl2 += lum * lum
            ss += sat
            cnt += 1
    if cnt == 0:
        return (0.0, 0.0, 0.0)
    mean_l = sl / cnt
    std_l = math.sqrt(max(0.0, sl2 / cnt - mean_l * mean_l))
    return (mean_l, std_l, ss / cnt)


def grade_craft_to_vanilla_hd(im: Image.Image, spec: AssetSpec) -> Tuple[Image.Image, Dict[str, float]]:
    """Harmonize craft/boss/satellite contrast, luminance, and saturation to Grabatron HD."""
    alpha = im.getchannel("A")
    rgb_im = im.convert("RGB")
    mean_l, std_l, mean_s = measure_fg_stats(im, alpha_thresh=200)

    # 1. Contrast compression guard (prevent harsh comic punch vs vanilla 24..42 std)
    if std_l > 56.0:
        cf = max(0.86, 54.0 / std_l)
        rgb_im = ImageEnhance.Contrast(rgb_im).enhance(cf)

    # 2. Luminance normalization (prevent bleached ivory >106 OR invisible dark craft <54)
    if mean_l > 106.0:
        rgb_im = ImageEnhance.Brightness(rgb_im).enhance(0.93)
        raw = bytearray(rgb_im.tobytes())
        for i in range(0, len(raw), 3):
            raw[i] = min(255, int(raw[i] * 1.01 + 0.5))
            raw[i + 2] = int(raw[i + 2] * 0.97 + 0.5)
        rgb_im = Image.frombytes("RGB", rgb_im.size, bytes(raw))
    elif mean_l < 54.0:
        raw = bytearray(rgb_im.tobytes())
        for i in range(0, len(raw), 3):
            raw[i] = min(255, raw[i] + (14 * (255 - raw[i])) // 255)
            raw[i + 1] = min(255, raw[i + 1] + (14 * (255 - raw[i + 1])) // 255)
            raw[i + 2] = min(255, raw[i + 2] + (16 * (255 - raw[i + 2])) // 255)
        rgb_im = Image.frombytes("RGB", rgb_im.size, bytes(raw))

    # 3. Saturation harmony clamp
    if mean_s > 0.52:
        rgb_im = ImageEnhance.Color(rgb_im).enhance(0.90)

    out = rgb_im.convert("RGBA")
    out.putalpha(alpha)
    post_l, post_std, post_s = measure_fg_stats(out, alpha_thresh=200)
    return out, {
        "pre_lum": mean_l,
        "post_lum": post_l,
        "post_std": post_std,
        "post_sat": post_s,
    }


def grade_portrait_cast(im: Image.Image, spec: AssetSpec) -> Tuple[Image.Image, Dict[str, float]]:
    """
    Harmonize all 5 story portraits into one cohesive CommsBox cast:
      1. Optional 18% SMOOTH ink-soften blend for kept v2 portraits (kane, hale)
      2. Contrast nudge toward target std_lum ~50.0 (clamped 0.90..1.10)
      3. Enforce portrait_vex mean luminance >= 82.0 for mobile 48px readability
      4. Smooth #080C14 obsidian-glass black floor lift + subtle lower shoulder rim lift
      5. Smooth 12% outer corner vignette (0% inside inner 68% radius)
    """
    rgb_im = im.convert("RGB")
    w, h = rgb_im.size

    if spec.soften_ink:
        smooth = rgb_im.filter(ImageFilter.SMOOTH)
        rgb_im = Image.blend(rgb_im, smooth, 0.18)

    # Measure pre-grade stats
    rgba_tmp = rgb_im.convert("RGBA")
    mean_l, std_l, _ = measure_fg_stats(rgba_tmp, alpha_thresh=0)

    if std_l > 5.0:
        cf = max(0.90, min(1.10, 50.0 / std_l))
        rgb_im = ImageEnhance.Contrast(rgb_im).enhance(cf)

    # Unified #080C14 black floor + subtle shoulder lift + 12% corner vignette
    raw = bytearray(rgb_im.tobytes())
    cx = (w - 1) * 0.5
    cy = (h - 1) * 0.5
    max_r = math.hypot(cx, cy)
    fl_r, fl_g, fl_b = COMMS_BG_RGB

    for y in range(h):
        ny_norm = y / max(1, h - 1)
        shoulder_boost = (1.06 if (spec.soften_ink and ny_norm > 0.72) else 1.0)
        row = y * w
        for x in range(w):
            o = (row + x) * 3
            r = raw[o]
            g = raw[o + 1]
            b = raw[o + 2]

            if shoulder_boost > 1.0:
                r = min(255, int(r * shoulder_boost + 0.5))
                g = min(255, int(g * shoulder_boost + 0.5))
                b = min(255, int(b * shoulder_boost + 0.5))

            # Subtle radial vignette (0% inside 68% radius -> 12% at corners)
            rad = math.hypot(x - cx, y - cy) / max_r
            if rad > 0.68:
                t = min(1.0, (rad - 0.68) / 0.32)
                vig = 1.0 - 0.12 * (t * t)
                r = int(r * vig + 0.5)
                g = int(g * vig + 0.5)
                b = int(b * vig + 0.5)

            # Smooth #080C14 black floor blend over deep shadows (lum < 32)
            lum = 0.299 * r + 0.587 * g + 0.114 * b
            if lum < 32.0:
                blend = (32.0 - lum) / 32.0
                r = clamp_byte(max(fl_r, r + (fl_r - r) * blend * 0.65))
                g = clamp_byte(max(fl_g, g + (fl_g - g) * blend * 0.65))
                b = clamp_byte(max(fl_b, b + (fl_b - b) * blend * 0.65))

            raw[o] = r
            raw[o + 1] = g
            raw[o + 2] = b

    out = Image.frombytes("RGB", (w, h), bytes(raw)).convert("RGBA")

    # Enforce portrait_vex visibility floor (>= 82) via highlight-preserving midtone gamma lift
    if spec.min_portrait_lum > 0.0:
        cur_l, _, _ = measure_fg_stats(out, alpha_thresh=0)
        if cur_l < spec.min_portrait_lum + 1.0:
            # Binary search smooth gamma in [0.42..1.0] so highlights never clip while mean_lum hits target
            target_l = spec.min_portrait_lum + 1.5
            lo_g, hi_g = 0.42, 1.0
            rgb_bytes = out.convert("RGB").tobytes()
            for _ in range(10):
                mid_g = 0.5 * (lo_g + hi_g)
                lut = [clamp_byte(255.0 * ((v / 255.0) ** mid_g)) for v in range(256)]
                sl = 0.0
                for i in range(0, len(rgb_bytes), 3):
                    sl += 0.299 * lut[rgb_bytes[i]] + 0.587 * lut[rgb_bytes[i + 1]] + 0.114 * lut[rgb_bytes[i + 2]]
                if (sl / (w * h)) < target_l:
                    hi_g = mid_g
                else:
                    lo_g = mid_g
            final_g = 0.5 * (lo_g + hi_g)
            lut = [clamp_byte(255.0 * ((v / 255.0) ** final_g)) for v in range(256)]
            lifted = bytearray(len(rgb_bytes))
            for i in range(len(rgb_bytes)):
                lifted[i] = lut[rgb_bytes[i]]
            out = Image.frombytes("RGB", (w, h), bytes(lifted)).convert("RGBA")

    post_l, post_std, _ = measure_fg_stats(out, alpha_thresh=0)
    return out, {"pre_lum": mean_l, "post_lum": post_l, "post_std": post_std}


# ---------------------------------------------------------------------------
# PASS 4 — Optional Programmatic Vanilla Hangar Mint-Cyan Rim Glow (#55FFA8)
# ---------------------------------------------------------------------------
def apply_hangar_rim_glow(
    im: Image.Image,
    glow_rgb: Tuple[int, int, int] = (85, 255, 168),
    dilate_size: int = 11,
    blur_radius: float = 5.0,
    strength: float = 1.40,
) -> Image.Image:
    """Replicates upgrades_00/01's exact #55FFA8 mint-cyan Hangar tab rim glow."""
    alpha = im.getchannel("A")
    dilated = alpha.filter(ImageFilter.MaxFilter(size=dilate_size))
    blurred = dilated.filter(ImageFilter.GaussianBlur(radius=blur_radius))
    halo_a = blurred.point(lambda v: min(255, int(v * strength)))
    r_ch = Image.new("L", im.size, glow_rgb[0])
    g_ch = Image.new("L", im.size, glow_rgb[1])
    b_ch = Image.new("L", im.size, glow_rgb[2])
    halo = Image.merge("RGBA", (r_ch, g_ch, b_ch, halo_a))
    return Image.alpha_composite(halo, im)


# ---------------------------------------------------------------------------
# PASS 5 — Premultiplied LANCZOS Downsample + 6-Pass RGB Alpha Edge-Bleed
# ---------------------------------------------------------------------------
def premultiply_resize(im: Image.Image, new_w: int, new_h: int) -> Image.Image:
    """Premultiplied-alpha LANCZOS -> un-premultiply (zero dark resize fringes)."""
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

    pm_img = Image.frombytes("RGBA", (w, h), bytes(pm))
    resized = pm_img.resize((new_w, new_h), Image.Resampling.LANCZOS)
    rraw = resized.tobytes()
    out = bytearray(len(rraw))
    for i in range(0, len(rraw), 4):
        a = rraw[i + 3]
        if a < 8:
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
    """
    6-pass RGB dilation from foreground into A==0 pixels (keeping A==0 untouched).
    Covers GL_LINEAR bilinear sampling even at 0.35x camera zoom-out.
    """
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
            for x in range(w):
                idx = row + x
                if valid[idx]:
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


def detect_claw_socket_center(cropped: Image.Image) -> Tuple[float, float, float]:
    """
    Detect the top circular chain-mounting ring center (cx, cy) and ring diameter
    inside a tightly cropped claw sprite (measured on top 24% band).
    Returns (ring_cx, ring_cy, ring_height).
    """
    w, h = cropped.size
    a_bytes = cropped.getchannel("A").tobytes()

    # Scan row widths from top downward to find the ring bulge -> neck pinch
    row_widths: List[Tuple[int, int, int]] = []  # (y, min_x, max_x)
    top_band = max(12, int(h * 0.28))
    for y in range(top_band):
        row = y * w
        min_x = w
        max_x = -1
        for x in range(w):
            if a_bytes[row + x] >= 128:
                if x < min_x:
                    min_x = x
                if x > max_x:
                    max_x = x
        if max_x >= min_x:
            row_widths.append((y, min_x, max_x))

    if not row_widths:
        return (w * 0.5, h * 0.10, h * 0.18)

    # Locate first local maximum (middle of top ring) before the neck narrows toward palm
    peak_w = 0
    peak_idx = 0
    for idx, (y, lx, rx) in enumerate(row_widths):
        rw = rx - lx + 1
        if rw > peak_w:
            peak_w = rw
            peak_idx = idx
        elif rw < peak_w * 0.78 and idx > 4:
            # Passed below the ring into the neck!
            break

    # Compute weighted center of the ring rows up to ~2x peak_idx
    ring_end = min(len(row_widths) - 1, max(peak_idx * 2, peak_idx + 4))
    y_top = row_widths[0][0]
    y_bot = row_widths[ring_end][0]
    ring_h = max(4.0, float(y_bot - y_top + 1))

    # Check if there is an interior transparent hole inside the ring; if so, use its exact centroid!
    hx_sum = hy_sum = h_cnt = 0
    for y, lx, rx in row_widths[: ring_end + 1]:
        row = y * w
        for x in range(lx + 1, rx):
            if a_bytes[row + x] < 64:
                hx_sum += x
                hy_sum += y
                h_cnt += 1

    if h_cnt >= 9:
        return (hx_sum / h_cnt, hy_sum / h_cnt, ring_h)

    # Fallback: geometric center of the ring peak row
    _, plx, prx = row_widths[peak_idx]
    return ((plx + prx) * 0.5, (y_top + y_bot) * 0.5, ring_h)


def has_native_alpha(im: Image.Image) -> bool:
    """Return True if input PNG already has true transparent RGBA alpha (e.g. Skia/pre-matted)."""
    if im.mode != "RGBA":
        return False
    w, h = im.size
    corners = [
        im.getpixel((0, 0))[3],
        im.getpixel((w - 1, 0))[3],
        im.getpixel((0, h - 1))[3],
        im.getpixel((w - 1, h - 1))[3],
    ]
    return all(c == 0 for c in corners)


def pack_sprite(
    raw_img: Image.Image,
    spec: AssetSpec,
    claw_ref: Optional[Dict[str, float]] = None,
    frame_lock: Optional[Dict[str, object]] = None,
    bake_hangar_glow: bool = False,
) -> Tuple[Image.Image, Dict[str, float]]:
    if has_native_alpha(raw_img):
        # Native 32-bit Skia / pre-matted RGBA: preserve clean alpha directly (skip chroma flood-fill!)
        matted = raw_img.convert("RGBA")
        info: Dict[str, float] = {"bg_excess": 255.0, "native_alpha": 1.0}
    else:
        # Pass 1: Chroma-key matte + pale-mist guard + interior holes
        matted, info = chroma_key_matte(raw_img, spec.chroma_key)
        # Pass 2: 1px soft alpha erosion + 5x5 solid-core RGB pull (high-res before downsample)
        matted = erode_and_defringe(matted, spec.chroma_key)

    # Pass 3: Vanilla HD palette/contrast/luminance harmony (skip on pure luminous plasma fx_overlay)
    if spec.category != "fx_overlay":
        matted, grade_info = grade_craft_to_vanilla_hd(matted, spec)
        info.update(grade_info)

    mw, mh = matted.size
    pad_l = 28 if (bake_hangar_glow and spec.key == "ship6_hangar_icon") else spec.pad_left
    pad_r = 28 if (bake_hangar_glow and spec.key == "ship6_hangar_icon") else spec.pad_right
    pad_t = 28 if (bake_hangar_glow and spec.key == "ship6_hangar_icon") else spec.pad_top
    pad_b = 28 if (bake_hangar_glow and spec.key == "ship6_hangar_icon") else spec.pad_bottom

    avail_w = spec.target_w - pad_l - pad_r
    avail_h = spec.target_h - pad_t - pad_b

    if spec.align_mode == "centered_canvas":
        # Preserve exact rotational center (W/2, H/2) — never shift ring center via asymmetric crop!
        resized = premultiply_resize(matted, spec.target_w, spec.target_h)
        canvas = resized
        cw, ch, fit_w, fit_h = mw, mh, spec.target_w, spec.target_h
        info["src_w"] = float(mw)
        info["src_h"] = float(mh)
    elif frame_lock is not None and (mw, mh) == (int(frame_lock["src_w"]), int(frame_lock["src_h"])):
        # Exact 0.00px Frame-1 <-> Frame-2 pixel-locked transform!
        # Maps every source pixel (sx, sy) via the IDENTICAL (scale, origin) used by Frame 1,
        # allowing open blast doors / exhaust surges to extend smoothly into Frame 1's spare margin!
        ref_bbox = frame_lock["bbox"]  # (bx0, by0, bx1, by1)
        ref_scale = float(frame_lock["scale"])
        ref_px = int(frame_lock["paste_x"])
        ref_py = int(frame_lock["paste_y"])
        # Compute full source resized once at exact ref_scale, then crop/paste aligned to Frame 1 origin
        scaled_full_w = max(1, int(round(mw * ref_scale)))
        scaled_full_h = max(1, int(round(mh * ref_scale)))
        scaled_full = premultiply_resize(matted, scaled_full_w, scaled_full_h)
        ox = int(round(ref_px - ref_bbox[0] * ref_scale))
        oy = int(round(ref_py - ref_bbox[1] * ref_scale))
        canvas = Image.new("RGBA", (spec.target_w, spec.target_h), (0, 0, 0, 0))
        canvas.paste(scaled_full, (ox, oy))
        cw, ch = ref_bbox[2] - ref_bbox[0], ref_bbox[3] - ref_bbox[1]
        fit_w, fit_h = int(round(cw * ref_scale)), int(round(ch * ref_scale))
        info["frame_locked"] = 1.0
    else:
        # Tight crop around alpha > 16
        alpha_band = matted.getchannel("A")
        bbox = alpha_band.point(lambda a: 255 if a > 16 else 0).getbbox()
        if bbox is None:
            raise ValueError(f"{spec.key}: matting produced completely empty transparent image!")

        cropped = matted.crop(bbox)
        cw, ch = cropped.size

        if spec.align_mode == "claw_pivot":
            ring_cx, ring_cy, ring_h = detect_claw_socket_center(cropped)

            max_scale_top = (CLAW_SOCKET_TARGET_Y - pad_t) / max(1.0, ring_cy)
            max_scale_bot = (spec.target_h - pad_b - CLAW_SOCKET_TARGET_Y) / max(1.0, ch - ring_cy)
            max_scale_w = avail_w / max(1.0, float(cw))
            fit_scale = min(max_scale_w, max_scale_top, max_scale_bot)

            if claw_ref is not None and "scale" in claw_ref:
                ref_scale = claw_ref["scale"]
                if claw_ref.get("ring_h_px", 0.0) > 4.0 and ring_h > 4.0:
                    ring_matched = claw_ref["ring_h_px"] / ring_h
                    if abs(ring_matched - ref_scale) / max(1e-5, ref_scale) <= 0.18:
                        target_scale = ring_matched
                    else:
                        target_scale = ref_scale
                else:
                    target_scale = ref_scale
                scale = min(target_scale, fit_scale)
            else:
                scale = fit_scale

            fit_w = max(1, int(round(cw * scale)))
            fit_h = max(1, int(round(ch * scale)))
            resized = premultiply_resize(cropped, fit_w, fit_h)

            paste_x = int(round(CLAW_SOCKET_TARGET_X - ring_cx * scale))
            paste_y = int(round(CLAW_SOCKET_TARGET_Y - ring_cy * scale))
            paste_x = max(10, min(spec.target_w - 10 - fit_w, paste_x))
            paste_y = max(10, min(spec.target_h - 10 - fit_h, paste_y))

            info["claw_scale"] = float(scale)
            info["claw_ring_h_px"] = float(ring_h * scale)
            info["claw_socket_x"] = float(paste_x + ring_cx * scale)
            info["claw_socket_y"] = float(paste_y + ring_cy * scale)
        else:
            scale = min(avail_w / cw, avail_h / ch)
            fit_w = max(1, int(round(cw * scale)))
            fit_h = max(1, int(round(ch * scale)))
            resized = premultiply_resize(cropped, fit_w, fit_h)
            paste_x = pad_l + (avail_w - fit_w) // 2
            paste_y = pad_t if spec.align_mode == "top" else (pad_t + (avail_h - fit_h) // 2)

        # Record exact transform so any Frame-2 animation sibling locks 0.00px!
        info["src_w"] = float(mw)
        info["src_h"] = float(mh)
        info["bbox_x0"] = float(bbox[0])
        info["bbox_y0"] = float(bbox[1])
        info["bbox_x1"] = float(bbox[2])
        info["bbox_y1"] = float(bbox[3])
        info["fit_scale"] = float(scale)
        info["paste_x"] = float(paste_x)
        info["paste_y"] = float(paste_y)

        canvas = Image.new("RGBA", (spec.target_w, spec.target_h), (0, 0, 0, 0))
        canvas.paste(resized, (paste_x, paste_y))

    # Post-resize subtle orthogonal despill on any semi-transparent edge pixels (skip on pure fx_overlay plasma)
    if spec.category != "fx_overlay":
        cbuf = bytearray(canvas.tobytes())
        is_green = spec.chroma_key == "green"
        for i in range(0, len(cbuf), 4):
            a = cbuf[i + 3]
            if 0 < a < 245:
                r, g, b = cbuf[i], cbuf[i + 1], cbuf[i + 2]
                if is_green:
                    m = r if r > b else b
                    if g > m:
                        cbuf[i + 1] = m
                else:
                    m = r if r < b else b
                    if m > g:
                        spill = m - g
                        cbuf[i] = max(0, r - spill)
                        cbuf[i + 2] = max(0, b - spill)
        canvas = Image.frombytes("RGBA", (spec.target_w, spec.target_h), bytes(cbuf))

    # Pass 4: Optional baked #55FFA8 mint-cyan Hangar tab rim glow
    if bake_hangar_glow and spec.key == "ship6_hangar_icon":
        canvas = apply_hangar_rim_glow(canvas)

    # Pass 5: 6-pass RGB alpha edge-bleed for razor-clean GL_LINEAR at 0.35x..2.0x zoom
    final = alpha_edge_bleed(canvas, passes=6)
    info["crop_w"] = float(cw)
    info["crop_h"] = float(ch)
    info["fit_w"] = float(fit_w)
    info["fit_h"] = float(fit_h)
    return final, info


def pack_portrait(raw_img: Image.Image, spec: AssetSpec) -> Tuple[Image.Image, Dict[str, float]]:
    rgb = raw_img.convert("RGB")
    w, h = rgb.size
    side = min(w, h)
    left = (w - side) // 2
    top = int(round((h - side) * 0.35)) if h > w else (h - side) // 2
    cropped = rgb.crop((left, top, left + side, top + side))
    resized = cropped.resize((spec.target_w, spec.target_h), Image.Resampling.LANCZOS)
    graded, grade_info = grade_portrait_cast(resized, spec)
    grade_info["crop_w"] = float(side)
    grade_info["crop_h"] = float(side)
    return graded, grade_info


# ---------------------------------------------------------------------------
# PASS 6 — Automated Hitbox Alpha-Bounds Measurement & 4 Fail-Loud QA Gates
# ---------------------------------------------------------------------------
def measure_hitbox_bounds(im: Image.Image, spec: AssetSpec, pack_info: Dict[str, float]) -> Dict[str, object]:
    """Measure opaque alpha >= 128 bounds and compute 1:1 visual 16.16 FP hitbox half-axes."""
    w, h = im.size
    a_band = im.getchannel("A")
    a_bytes = a_band.tobytes()

    # Exact >0 margins (for GL rotation UV safety check)
    bbox_any = a_band.point(lambda v: 255 if v > 0 else 0).getbbox() or (0, 0, w, h)
    margins = [bbox_any[0], bbox_any[1], w - bbox_any[2], h - bbox_any[3]]

    # Solid alpha >= 128 hitbox bounds + centroid
    x0, y0, x1, y1 = w, h, -1, -1
    sx = sy = cnt = 0
    for y in range(h):
        row = y * w
        for x in range(w):
            if a_bytes[row + x] >= 128:
                if x < x0:
                    x0 = x
                if x > x1:
                    x1 = x
                if y < y0:
                    y0 = y
                if y > y1:
                    y1 = y
                sx += x
                sy += y
                cnt += 1

    if cnt == 0:
        x0, y0, x1, y1 = 0, 0, w - 1, h - 1
        cx, cy = w * 0.5, h * 0.5
    else:
        cx = sx / cnt
        cy = sy / cnt

    w_frac = (x1 - x0 + 1) / float(w)
    h_frac = (y1 - y0 + 1) / float(h)
    dx_norm = (cx - (w * 0.5)) / float(w)
    dy_norm = (cy - (h * 0.5)) / float(h)

    entry: Dict[str, object] = {
        "key": spec.key,
        "category": spec.category,
        "tex_w": w,
        "tex_h": h,
        "transparent_margins_ltrb": margins,
        "alpha128_bbox": [x0, y0, x1, y1],
        "w_frac": round(w_frac, 4),
        "h_frac": round(h_frac, 4),
        "centroid_offset_norm": [round(dx_norm, 4), round(dy_norm, 4)],
    }
    if spec.world_w_fp > 0 and spec.world_h_fp > 0:
        hit_hw = int(round(spec.world_w_fp * w_frac * 0.46))
        hit_hh = int(round(spec.world_h_fp * h_frac * 0.46))
        entry["world_w_fp"] = spec.world_w_fp
        entry["world_h_fp"] = spec.world_h_fp
        entry["hit_half_w_fp"] = hit_hw
        entry["hit_half_h_fp"] = hit_hh
        entry["hit_half_w_m"] = round(hit_hw / 65536.0, 2)
        entry["hit_half_h_m"] = round(hit_hh / 65536.0, 2)
    if "claw_socket_x" in pack_info:
        entry["claw_socket_px"] = [
            round(pack_info["claw_socket_x"], 1),
            round(pack_info["claw_socket_y"], 1),
        ]
    # Export exact programmatic articulated rig pivots for Hive-Carrier Valkyrie (v6)
    if spec.key == "boss_valkyrie" and "fit_scale" in pack_info:
        sc = float(pack_info["fit_scale"])
        bx0 = float(pack_info["bbox_x0"])
        by0 = float(pack_info["bbox_y0"])
        px0 = float(pack_info["paste_x"])
        py0 = float(pack_info["paste_y"])
        # Exact SVG socket centers inside build_boss_valkyrie() (1536x768)
        nac_x = px0 + (308.0 - bx0) * sc
        nac_y = py0 + (412.0 - by0) * sc
        tur_x = px0 + (1268.0 - bx0) * sc
        tur_y = py0 + (474.0 - by0) * sc
        entry["articulated_pivots"] = {
            "nacelle_pivot_px": [round(nac_x, 2), round(nac_y, 2)],
            "nacelle_pivot_pct": [round(nac_x / w, 4), round(nac_y / h, 4)],
            "turret_pivot_px": [round(tur_x, 2), round(tur_y, 2)],
            "turret_pivot_pct": [round(tur_x / w, 4), round(tur_y / h, 4)],
            "nacelle_nozzle_tip_norm": [-0.3125, 0.0],
            "turret_muzzle_tip_norm": [0.424, -0.005],
            "recommended_nacelle_scale_of_hull_w": 0.42,
            "recommended_turret_scale_of_hull_w": 0.22,
        }
    return entry


def validate_packed_webp(
    path: Path, spec: AssetSpec
) -> Tuple[bool, List[str], List[str], Dict[str, float]]:
    """
    Validate packed WebP against all v3 fail-loud QA gates:
      1. Exact POT dimensions & >=2px transparent rotation margin (0 corner leaks)
      2. Zero Black-Ink Gate: outer 2px foreground pitch-black lum<22 <=32% (<=38% dark_craft; WARN >20%)
      3. Tight Chroma-Fringe Gate: semi-transparent excess <=24
      4. Dual-Sky Halo & Contrast Gate: no white/grey halo spike on #172235 AND top-35% hull lum >=58
      5. Portrait Gate: opaque min_alpha >=250, std_dev >=12, portrait_vex mean_lum >=82
    """
    errors: List[str] = []
    warnings: List[str] = []
    metrics: Dict[str, float] = {}

    if not path.exists():
        return False, [f"Missing file: {path}"], warnings, metrics

    size_kb = path.stat().st_size / 1024.0
    metrics["size_kb"] = size_kb

    im = Image.open(path).convert("RGBA")
    w, h = im.size
    if (w, h) != (spec.target_w, spec.target_h):
        errors.append(f"Dimensions {w}x{h} != expected {spec.target_w}x{spec.target_h}")
    if not (is_power_of_two(w) and is_power_of_two(h)):
        errors.append(f"Non-POT dimensions: {w}x{h}")

    raw = im.tobytes()
    n = w * h

    if spec.chroma_key == "opaque_portrait":
        min_a = 255
        mean_l, std_l, _ = measure_fg_stats(im, alpha_thresh=0)
        for i in range(3, len(raw), 4):
            if raw[i] < min_a:
                min_a = raw[i]
        metrics["min_alpha"] = float(min_a)
        metrics["mean_lum"] = mean_l
        metrics["std_dev"] = std_l
        if min_a < 250:
            errors.append(f"Portrait has unexpected transparency (min_alpha={min_a})")
        if std_l < 12.0:
            errors.append(f"Portrait appears flat/degenerate (std_dev={std_l:.1f})")
        if spec.min_portrait_lum > 0.0 and mean_l < (spec.min_portrait_lum - 1.0):
            errors.append(
                f"Portrait luminance too dark ({mean_l:.1f} < {spec.min_portrait_lum:.0f})"
            )
        return (len(errors) == 0), errors, warnings, metrics

    # --- Transparent sprite gates ---
    a_band = im.getchannel("A")
    bbox_any = a_band.point(lambda v: 255 if v > 0 else 0).getbbox()
    if bbox_any is None:
        return False, ["Completely empty transparent sprite!"], warnings, metrics

    min_margin = min(bbox_any[0], bbox_any[1], w - bbox_any[2], h - bbox_any[3])
    metrics["min_margin"] = float(min_margin)
    if min_margin < 2:
        errors.append(f"Transparent rotation safety margin too thin ({min_margin}px < 2px)")

    corners = [
        im.getpixel((0, 0))[3],
        im.getpixel((w - 1, 0))[3],
        im.getpixel((0, h - 1))[3],
        im.getpixel((w - 1, h - 1))[3],
    ]
    if any(c > 0 for c in corners):
        errors.append(f"Solid-square corner leak! Corner alphas={corners}")

    is_green = spec.chroma_key == "green"
    is_fx = spec.category in ("fx_overlay", "ring_overlay")
    trans_cnt = opaque_cnt = visible_cnt = 0
    max_fringe = -255
    opaque_lums: List[float] = []

    # Build quick alpha=0 mask for 2px outer-edge black-ink & dual-sky halo checks
    a_arr = a_band.tobytes()
    near_bg_1 = bytearray(n)
    near_bg_2 = bytearray(n)
    for y in range(h):
        row = y * w
        for x in range(w):
            idx = row + x
            if a_arr[idx] == 0:
                continue
            if (
                (x > 0 and a_arr[idx - 1] == 0)
                or (x + 1 < w and a_arr[idx + 1] == 0)
                or (y > 0 and a_arr[idx - w] == 0)
                or (y + 1 < h and a_arr[idx + w] == 0)
            ):
                near_bg_1[idx] = 1
    for y in range(h):
        row = y * w
        for x in range(w):
            idx = row + x
            if a_arr[idx] == 0 or near_bg_1[idx]:
                continue
            if (
                (x > 0 and near_bg_1[idx - 1])
                or (x + 1 < w and near_bg_1[idx + 1])
                or (y > 0 and near_bg_1[idx - w])
                or (y + 1 < h and near_bg_1[idx + w])
            ):
                near_bg_2[idx] = 1

    edge2_cnt = edge2_black_cnt = 0
    ring_night_lum_sum = ring_night_cnt = 0.0
    int_edge_lum_sum = int_edge_cnt = 0.0
    nr, ng, nb = NIGHT_SKY_RGB

    for idx in range(n):
        o = idx * 4
        r, g, b, a = raw[o], raw[o + 1], raw[o + 2], raw[o + 3]
        if a <= 8:
            trans_cnt += 1
            continue
        lum = 0.299 * r + 0.587 * g + 0.114 * b
        if a >= 32:
            visible_cnt += 1
        if a >= 240:
            opaque_cnt += 1
            opaque_lums.append(lum)
        else:
            if is_fx and a >= 64:
                opaque_lums.append(lum)
            ex = (g - max(r, b)) if is_green else (min(r, b) - g)
            if ex > max_fringe:
                max_fringe = ex

        # Gate 1: Zero Black-Ink Check (outer 2px foreground pixels with a >= 64)
        if a >= 64 and (near_bg_1[idx] or near_bg_2[idx]):
            edge2_cnt += 1
            if lum < 22.0:
                edge2_black_cnt += 1

        # Gate 3a: Dual-Sky white/grey halo spike check on #172235 night sky
        if near_bg_1[idx] and 10 <= a < 220:
            af = a / 255.0
            cr = r * af + nr * (1.0 - af)
            cg = g * af + ng * (1.0 - af)
            cb = b * af + nb * (1.0 - af)
            ring_night_lum_sum += 0.299 * cr + 0.587 * cg + 0.114 * cb
            ring_night_cnt += 1.0
        elif near_bg_2[idx] and a >= 220:
            int_edge_lum_sum += lum
            int_edge_cnt += 1.0

    trans_pct = 100.0 * trans_cnt / n
    opaque_pct = 100.0 * opaque_cnt / n
    black_edge_pct = (100.0 * edge2_black_cnt / edge2_cnt) if edge2_cnt > 0 else 0.0
    max_fringe_val = float(max_fringe if max_fringe > -255 else 0)

    # Gate 3b: Night-Sky Separation (mean luminance of top 35% of opaque hull pixels >= 58)
    top35_lum = 0.0
    if opaque_lums:
        opaque_lums.sort(reverse=True)
        k_top = max(1, int(len(opaque_lums) * 0.35))
        top35_lum = sum(opaque_lums[:k_top]) / k_top

    ring_night_lum = (ring_night_lum_sum / ring_night_cnt) if ring_night_cnt > 0 else 0.0
    int_edge_lum = (int_edge_lum_sum / int_edge_cnt) if int_edge_cnt > 0 else 0.0
    halo_spike = ring_night_lum - int_edge_lum

    metrics["trans_pct"] = trans_pct
    metrics["opaque_pct"] = opaque_pct
    metrics["max_fringe"] = max_fringe_val
    metrics["black_edge_pct"] = black_edge_pct
    metrics["top35_lum"] = top35_lum
    metrics["night_halo_spike"] = halo_spike

    if trans_pct < 15.0:
        errors.append(f"Too little transparency ({trans_pct:.1f}%) — possible unkeyed solid square!")
    if is_fx:
        vis_pct = 100.0 * visible_cnt / n
        if vis_pct < 4.0:
            errors.append(f"FX/Ring overlay nearly empty (visible={vis_pct:.1f}%)!")
    elif trans_pct > 92.0 or opaque_pct < 5.0:
        errors.append(f"Sprite nearly vanished (trans={trans_pct:.1f}%, opaque={opaque_pct:.1f}%)!")

    # Gate 1 threshold
    ink_fail = 38.0 if spec.dark_craft else 32.0
    if black_edge_pct > ink_fail:
        errors.append(
            f"Thick black comic-ink outline detected (pitch_black_edge_pct={black_edge_pct:.1f}% > {ink_fail:.0f}%)"
        )
    elif black_edge_pct > 20.0:
        warnings.append(f"Elevated dark edge pixels (pitch_black_edge_pct={black_edge_pct:.1f}% > 20%)")

    # Gate 2 threshold
    if max_fringe_val > 24.0:
        errors.append(f"Residual chroma fringe on semi-transparent edges (max_excess={max_fringe_val:.0f} > 24)")

    # Gate 3a & 3b thresholds
    if (not is_fx) and ring_night_cnt > 20 and halo_spike > 38.0:
        errors.append(
            f"Bright white/grey halo spike on night sky #172235 (ring={ring_night_lum:.1f} vs interior={int_edge_lum:.1f})"
        )
    if top35_lum < 58.0:
        errors.append(
            f"Night-sky visibility too low (top35_lum={top35_lum:.1f} < 58 vs #172235 lum=31)"
        )

    return (len(errors) == 0), errors, warnings, metrics


# ---------------------------------------------------------------------------
# CONTACT SHEET GENERATOR — BOARD_REBORN_V3_ASSETS.png
# ---------------------------------------------------------------------------
def build_v3_contact_sheet(
    packed_dir: Path,
    board_path: Path,
    metrics_map: Dict[str, Dict[str, float]],
) -> None:
    """
    Build high-clarity visual QA board showing:
      - All 11 transparent v3 sprites composited on Day Sky (#6FAEE0) & Night Sky (#172235)
      - All 5 story character portraits on Comms Obsidian (#080C14)
    """
    sprites = [s for s in MANIFEST if s.chroma_key != "opaque_portrait"]
    portraits = [s for s in MANIFEST if s.chroma_key == "opaque_portrait"]

    col_w = 560
    board_w = col_w * 2 + 60  # 1180 px
    row_h = 152
    header_h = 64
    portrait_section_h = 260
    board_h = header_h + len(sprites) * row_h + portrait_section_h + 24

    board = Image.new("RGB", (board_w, board_h), (12, 16, 24))
    draw = ImageDraw.Draw(board)

    # Header bar
    draw.rectangle([0, 0, board_w, header_h], fill=(14, 20, 32))
    draw.text((20, 14), "GRABATRON: REBORN v3 - 16-ASSET VISUAL QA BOARD (DUAL-SKY + PORTRAIT CAST)", fill=(240, 245, 255))
    draw.text((20, 36), "LEFT: NEVADA DAY SKY (#6FAEE0)   |   RIGHT: AREA 51 NIGHT SKY (#172235)   |   BOTTOM: COMMS CAST (#080C14)", fill=(150, 210, 235))

    # Split Day / Night sky bands for all 11 transparent sprites
    sprites_y0 = header_h
    sprites_y1 = header_h + len(sprites) * row_h
    draw.rectangle([20, sprites_y0, 20 + col_w, sprites_y1], fill=DAY_SKY_RGB)
    draw.rectangle([40 + col_w, sprites_y0, 40 + col_w * 2, sprites_y1], fill=NIGHT_SKY_RGB)

    for idx, spec in enumerate(sprites):
        ry = sprites_y0 + idx * row_h
        # Subtle divider line
        draw.line([(20, ry), (board_w - 20, ry)], fill=(45, 65, 90), width=1)

        wp = packed_dir / spec.packed_filename
        if wp.exists():
            im = Image.open(wp).convert("RGBA")
            # Fit preview inside 240x120 (wide) or 116x116 (square)
            max_pw = 250 if spec.target_w > spec.target_h else 120
            max_ph = 122
            sc = min(max_pw / im.size[0], max_ph / im.size[1])
            pw = max(1, int(round(im.size[0] * sc)))
            ph = max(1, int(round(im.size[1] * sc)))
            prev = im.resize((pw, ph), Image.Resampling.LANCZOS)

            px_day = 20 + (col_w - pw) // 2
            px_night = 40 + col_w + (col_w - pw) // 2
            py = ry + 22 + (row_h - 26 - ph) // 2
            board.paste(prev, (px_day, py), prev)
            board.paste(prev, (px_night, py), prev)

        m = metrics_map.get(spec.key, {})
        label = (
            f"{spec.key} ({spec.target_w}x{spec.target_h}) | {m.get('size_kb', 0):.1f}KB | "
            f"ink={m.get('black_edge_pct', 0):.1f}% | fringe={m.get('max_fringe', 0):.0f} | top35L={m.get('top35_lum', 0):.0f}"
        )
        draw.rectangle([24, ry + 3, 24 + 548, ry + 19], fill=(10, 16, 26))
        draw.text((30, ry + 5), label, fill=(225, 240, 255))

    # Portrait Cast Section on #080C14 Comms Obsidian
    py0 = sprites_y1 + 14
    draw.rectangle([20, py0, board_w - 20, board_h - 14], fill=COMMS_BG_RGB, outline=(60, 140, 175), width=2)
    draw.text((34, py0 + 10), "UNIFIED 5-CHARACTER COMMS PORTRAIT CAST (256x256 OPAQUE ON #080C14 OBSIDIAN)", fill=(235, 220, 160))

    slot_w = (board_w - 80) // max(1, len(portraits))
    for i, spec in enumerate(portraits):
        sx = 40 + i * slot_w
        sy = py0 + 36
        wp = packed_dir / spec.packed_filename
        if wp.exists():
            pim = Image.open(wp).convert("RGB").resize((176, 176), Image.Resampling.LANCZOS)
            px = sx + (slot_w - 176) // 2
            board.paste(pim, (px, sy))
            draw.rectangle([px - 1, sy - 1, px + 176, sy + 176], outline=(85, 255, 168), width=1)
        m = metrics_map.get(spec.key, {})
        cap = f"{spec.key.replace('portrait_', '').upper()} ({m.get('size_kb', 0):.1f}KB)"
        cap2 = f"lum={m.get('mean_lum', 0):.0f} std={m.get('std_dev', 0):.0f}"
        draw.text((sx + 24, sy + 182), cap, fill=(240, 245, 255))
        draw.text((sx + 24, sy + 196), cap2, fill=(145, 195, 220))

    board_path.parent.mkdir(parents=True, exist_ok=True)
    board.save(board_path, format="PNG", optimize=True)


def build_v4_anim_board(
    packed_dir: Path,
    board_path: Path,
    metrics_map: Dict[str, Dict[str, float]],
) -> None:
    """
    Build dedicated v4 Articulated Animation QA Board (`BOARD_REBORN_V4_ANIM_ASSETS.png`):
      Section 1: All 6 brand-new v4 animation assets on split Day Sky (#6FAEE0) & Night Sky (#172235)
      Section 2: Side-by-side Frame-1 vs Frame-2 animation pairs (Valkyrie, Icarus, Nightshade) on Night Sky
      Section 3: Live in-engine composite previews (SOLARIS-0 + Halo + Twin Thrusters; ARCHON-ZERO + Dual Rings)
    """
    anim_keys = [
        "ship6_halo_ring",
        "ship6_thruster_flare",
        "boss_valkyrie_bay_open",
        "boss_icarus_pulse",
        "boss_nightshade_burn",
        "boss_archon_ring",
    ]
    anim_specs = [SPEC_BY_KEY[k] for k in anim_keys]

    col_w = 560
    board_w = col_w * 2 + 60  # 1180
    header_h = 64
    row_h = 152
    sec1_h = len(anim_specs) * row_h
    sec2_h = 3 * 168 + 44
    sec3_h = 350
    board_h = header_h + sec1_h + sec2_h + sec3_h + 36

    board = Image.new("RGB", (board_w, board_h), (12, 16, 24))
    draw = ImageDraw.Draw(board)

    # Header
    draw.rectangle([0, 0, board_w, header_h], fill=(14, 20, 32))
    draw.text((20, 14), "GRABATRON: REBORN v4 - 6 ARTICULATED ANIMATION ASSETS QA BOARD (22/22 TOTAL)", fill=(240, 245, 255))
    draw.text((20, 36), "SEC 1: DAY (#6FAEE0) vs NIGHT (#172235)  |  SEC 2: FRAME 1 vs FRAME 2 LOCK  |  SEC 3: LIVE COMPOSITES", fill=(150, 210, 235))

    # --- SECTION 1: All 6 new v4 sprites on split Day / Night sky ---
    s1_y0 = header_h
    s1_y1 = s1_y0 + sec1_h
    draw.rectangle([20, s1_y0, 20 + col_w, s1_y1], fill=DAY_SKY_RGB)
    draw.rectangle([40 + col_w, s1_y0, 40 + col_w * 2, s1_y1], fill=NIGHT_SKY_RGB)

    for idx, spec in enumerate(anim_specs):
        ry = s1_y0 + idx * row_h
        draw.line([(20, ry), (board_w - 20, ry)], fill=(45, 65, 90), width=1)
        wp = packed_dir / spec.packed_filename
        if wp.exists():
            im = Image.open(wp).convert("RGBA")
            max_pw = 250 if spec.target_w > spec.target_h else 124
            max_ph = 124
            sc = min(max_pw / im.size[0], max_ph / im.size[1])
            pw, ph = max(1, int(round(im.size[0] * sc))), max(1, int(round(im.size[1] * sc)))
            prev = im.resize((pw, ph), Image.Resampling.LANCZOS)
            py = ry + 22 + (row_h - 26 - ph) // 2
            board.paste(prev, (20 + (col_w - pw) // 2, py), prev)
            board.paste(prev, (40 + col_w + (col_w - pw) // 2, py), prev)
        m = metrics_map.get(spec.key, {})
        label = (
            f"{spec.key} ({spec.target_w}x{spec.target_h}) | {m.get('size_kb', 0):.1f}KB | "
            f"ink={m.get('black_edge_pct', 0):.1f}% | fr={m.get('max_fringe', 0):.0f} | topL={m.get('top35_lum', 0):.0f}"
        )
        draw.rectangle([24, ry + 3, 24 + 548, ry + 19], fill=(10, 16, 26))
        draw.text((30, ry + 5), label, fill=(225, 240, 255))

    # --- SECTION 2: Side-by-Side Frame 1 vs Frame 2 (Pixel-Locked Comparison) ---
    s2_y0 = s1_y1 + 14
    draw.rectangle([20, s2_y0, board_w - 20, s2_y0 + sec2_h], fill=NIGHT_SKY_RGB, outline=(65, 130, 175), width=2)
    draw.text((34, s2_y0 + 10), "SECTION 2: PIXEL-LOCKED FRAME 1 (BASE) vs FRAME 2 (ACTIVE ANIMATION) ON NIGHT SKY", fill=(255, 225, 145))

    pairs = [
        ("VALKYRIE HIVE-BAY", "boss_valkyrie.webp", "boss_valkyrie_bay_open.webp"),
        ("ICARUS RIM PULSE", "boss_icarus.webp", "boss_icarus_pulse.webp"),
        ("NIGHTSHADE AFTERBURN", "boss_nightshade.webp", "boss_nightshade_burn.webp"),
    ]
    for p_idx, (title, f1, f2) in enumerate(pairs):
        py = s2_y0 + 36 + p_idx * 168
        draw.line([(30, py), (board_w - 30, py)], fill=(45, 65, 95), width=1)
        draw.text((36, py + 6), f"{title}  [LEFT: FRAME 1 BASE  |  RIGHT: FRAME 2 ANIMATED]", fill=(160, 225, 255))
        for side, fname in [(0, f1), (1, f2)]:
            fp = packed_dir / fname
            if fp.exists():
                im = Image.open(fp).convert("RGBA").resize((290, 145), Image.Resampling.LANCZOS)
                px = 140 if side == 0 else (board_w // 2 + 130)
                board.paste(im, (px, py + 18), im)

    # --- SECTION 3: Live In-Engine Composite Previews (SOLARIS-0 + Halo/Thrusters, ARCHON-ZERO + Dual Rings) ---
    s3_y0 = s2_y0 + sec2_h + 14
    draw.rectangle([20, s3_y0, board_w - 20, s3_y0 + sec3_h], fill=NIGHT_SKY_RGB, outline=(240, 195, 85), width=2)
    draw.text((34, s3_y0 + 10), "SECTION 3: LIVE IN-ENGINE COMPOSITE PREVIEWS (SOLARIS-0 + HALO + THRUSTERS  |  ARCHON-ZERO + DUAL COUNTER-ROTATING RINGS)", fill=(255, 225, 145))

    # Left Composite: SOLARIS-0 + rotating ship6_halo_ring + twin ship6_thruster_flare plumes!
    sol_cx, sol_cy = 310, s3_y0 + 180
    halo_p = packed_dir / "ship6_halo_ring.webp"
    hull_p = packed_dir / "ship6_hull.webp"
    flr_p = packed_dir / "ship6_thruster_flare.webp"
    if halo_p.exists():
        halo = Image.open(halo_p).convert("RGBA").resize((240, 240), Image.Resampling.LANCZOS).rotate(22, resample=Image.Resampling.BICUBIC)
        board.paste(halo, (sol_cx - 120, sol_cy - 120), halo)
    if flr_p.exists():
        flr = Image.open(flr_p).convert("RGBA").resize((84, 130), Image.Resampling.LANCZOS)
        board.paste(flr, (sol_cx - 88, sol_cy + 14), flr)
        board.paste(flr, (sol_cx + 4, sol_cy + 14), flr)
    if hull_p.exists():
        hull = Image.open(hull_p).convert("RGBA").resize((260, 130), Image.Resampling.LANCZOS)
        board.paste(hull, (sol_cx - 130, sol_cy - 65), hull)
    draw.text((156, s3_y0 + 318), "SOLARIS-0 + HALO RING + TWIN THRUSTERS", fill=(120, 245, 230))

    # Right Composite: ARCHON-ZERO + outer CW boss_archon_ring + smaller inner CCW boss_archon_ring!
    arc_cx, arc_cy = 870, s3_y0 + 185
    aring_p = packed_dir / "boss_archon_ring.webp"
    ahull_p = packed_dir / "boss_archon.webp"
    if aring_p.exists():
        r_raw = Image.open(aring_p).convert("RGBA")
        r_outer = r_raw.resize((290, 290), Image.Resampling.LANCZOS).rotate(-18, resample=Image.Resampling.BICUBIC)
        board.paste(r_outer, (arc_cx - 145, arc_cy - 145), r_outer)
        r_inner = r_raw.resize((210, 210), Image.Resampling.LANCZOS).rotate(34, resample=Image.Resampling.BICUBIC)
        # Subtle cyan-gold tint on inner counter-rotating ring
        ib = bytearray(r_inner.tobytes())
        for i in range(0, len(ib), 4):
            ib[i] = min(255, int(ib[i] * 0.72))
            ib[i + 1] = min(255, int(ib[i + 1] * 1.15))
            ib[i + 2] = min(255, int(ib[i + 2] * 1.35 + 32))
            ib[i + 3] = int(ib[i + 3] * 0.78)
        r_inner = Image.frombytes("RGBA", r_inner.size, bytes(ib))
        board.paste(r_inner, (arc_cx - 105, arc_cy - 105), r_inner)
    if ahull_p.exists():
        ahull = Image.open(ahull_p).convert("RGBA").resize((300, 150), Image.Resampling.LANCZOS)
        board.paste(ahull, (arc_cx - 150, arc_cy - 75), ahull)
    draw.text((685, s3_y0 + 318), "ARCHON-ZERO + DUAL COUNTER-ROTATING RINGS", fill=(255, 218, 110))

    board_path.parent.mkdir(parents=True, exist_ok=True)
    board.save(board_path, format="PNG", optimize=True)


def build_v5_npc_board(
    packed_dir: Path,
    board_paths: List[Path],
    metrics_map: Dict[str, Dict[str, float]],
) -> None:
    """
    Generate v5 QA Contact Sheet for RADIO DALE 51.9 & PARANOIA RADIO SHACK (slots 322..328):
      Sec 1: All 6 transparent sprites on Nevada Day Sky/Grass vs Dark Checkerboard
      Sec 2: Live Nevada Composite Diorama (Intact Shack + Mounted Dish at (256,56) + Running Dale
             vs Wrecked Ruin at identical y=242 baseline + Ripped Spinning Dish + Flailing Dale)
      Sec 3: Unified 6-Character Story Portrait Cast (VEX, KANE, VANCE, HALE, ARCHON, RADIO DALE 51.9)
             + 1:1 Mobile Gameplay Scale Readability Box (32px Dale beside 144px Shack!)
    """
    v5_sprite_keys = [
        "npc_dale_walk1",
        "npc_dale_walk2",
        "npc_dale_flail",
        "bldg_radio_shack",
        "bldg_radio_shack_ruin",
        "bldg_radio_dish",
    ]
    v5_specs = [SPEC_BY_KEY[k] for k in v5_sprite_keys if k in SPEC_BY_KEY]
    board_w = 1280
    header_h = 64
    row_h = 152
    sec1_h = row_h * len(v5_specs)
    sec2_h = 370
    sec3_h = 264
    col_w = (board_w - 60) // 2
    board_h = header_h + sec1_h + sec2_h + sec3_h + 52

    board = Image.new("RGB", (board_w, board_h), (12, 16, 24))
    draw = ImageDraw.Draw(board)

    # Header
    draw.rectangle([0, 0, board_w, header_h], fill=(14, 22, 30))
    draw.text((20, 14), "GRABATRON: REBORN v5 - RADIO DALE 51.9 & PARANOIA RADIO SHACK QA BOARD (29/29 TOTAL)", fill=(120, 255, 172))
    draw.text((20, 38), "SEC 1: DAY SKY/TERRAIN vs DARK CHECKERBOARD  |  SEC 2: LIVE SHACK+DISH+DALE DIORAMA  |  SEC 3: 6-PORTRAIT CAST + 1X SCALE", fill=(185, 220, 240))

    # --- SECTION 1: Split Nevada Day/Terrain (Left) vs Dark Checkerboard (Right) ---
    s1_y0 = header_h
    s1_y1 = s1_y0 + sec1_h
    draw.rectangle([20, s1_y0, 20 + col_w, s1_y1], fill=DAY_SKY_RGB)
    # Draw crisp dark checkerboard on right column
    chk = 16
    rx0, rx1 = 40 + col_w, 40 + col_w * 2
    for cy in range(s1_y0, s1_y1, chk):
        for cx in range(rx0, rx1, chk):
            even = (((cx - rx0) // chk) + ((cy - s1_y0) // chk)) % 2 == 0
            c = (28, 36, 48) if even else (18, 24, 34)
            draw.rectangle([cx, cy, min(rx1, cx + chk), min(s1_y1, cy + chk)], fill=c)

    for idx, spec in enumerate(v5_specs):
        ry = s1_y0 + idx * row_h
        # Subtle Nevada pasture grass strip at bottom of left cell
        draw.rectangle([20, ry + row_h - 22, 20 + col_w, ry + row_h], fill=(104, 134, 72))
        draw.line([(20, ry), (board_w - 20, ry)], fill=(52, 72, 96), width=1)
        wp = packed_dir / spec.packed_filename
        if wp.exists():
            im = Image.open(wp).convert("RGBA")
            max_pw = 256 if spec.target_w > spec.target_h else 124
            max_ph = 124
            sc = min(max_pw / im.size[0], max_ph / im.size[1])
            pw, ph = max(1, int(round(im.size[0] * sc))), max(1, int(round(im.size[1] * sc)))
            prev = im.resize((pw, ph), Image.Resampling.LANCZOS)
            py = ry + 22 + (row_h - 26 - ph) // 2
            board.paste(prev, (20 + (col_w - pw) // 2, py), prev)
            board.paste(prev, (rx0 + (col_w - pw) // 2, py), prev)
        m = metrics_map.get(spec.key, {})
        label = (
            f"{spec.key} ({spec.target_w}x{spec.target_h}) | {m.get('size_kb', 0):.1f}KB | "
            f"ink={m.get('black_edge_pct', 0):.1f}% | fr={m.get('max_fringe', 0):.0f} | mrg={m.get('min_margin', 0):.0f}px"
        )
        draw.rectangle([24, ry + 3, 24 + 585, ry + 19], fill=(10, 16, 26))
        draw.text((30, ry + 5), label, fill=(225, 245, 235))

    # --- SECTION 2: Live Nevada Diorama Composite (Intact vs Ruin + Exact Base/Pivot Proof) ---
    s2_y0 = s1_y1 + 14
    draw.rectangle([20, s2_y0, board_w - 20, s2_y0 + sec2_h], fill=DAY_SKY_RGB, outline=(57, 255, 136), width=2)
    # Distant Nevada desert hills + flat pasture turf line
    ground_y = s2_y0 + 306
    draw.rectangle([22, ground_y, board_w - 22, s2_y0 + sec2_h - 2], fill=(96, 128, 66))
    draw.line([(22, ground_y), (board_w - 22, ground_y)], fill=(142, 174, 96), width=3)
    draw.rectangle([22, s2_y0 + 2, board_w - 22, s2_y0 + 28], fill=(12, 20, 30))
    draw.text((34, s2_y0 + 8), "SECTION 2: LIVE IN-GAME COMPOSITE (LEFT: INTACT SHACK + MOUNTED DISH AT (256,56) + DALE WALK1/2  |  RIGHT: COLLAPSED RUIN y=242 + RIPPED DISH + FLAIL)", fill=(255, 232, 148))

    # Scale: 512x256 Shack = 18.0m x 9.0m -> display at 416x208 (23.11 px/m -> Dish 5.2m = 120px, Dale 4.0m = 92px!)
    shack_w, shack_h = 416, 208
    dish_sz = 120
    dale_sz = 92
    # Bottom sandbag y=242/256 sits flush on ground_y!
    shack_top_y = ground_y - int(round(shack_h * (242.0 / 256.0)))
    dale_top_y = ground_y - int(round(dale_sz * (118.0 / 128.0)))

    # Left Diorama: Intact Shack + Mounted Dish at exact (256, 56) + Dale walk1 & walk2 beside it
    shack_lx = 70
    p_shack = packed_dir / "bldg_radio_shack.webp"
    p_dish = packed_dir / "bldg_radio_dish.webp"
    p_w1 = packed_dir / "npc_dale_walk1.webp"
    p_w2 = packed_dir / "npc_dale_walk2.webp"
    p_fl = packed_dir / "npc_dale_flail.webp"
    p_ruin = packed_dir / "bldg_radio_shack_ruin.webp"

    if p_shack.exists():
        sh = Image.open(p_shack).convert("RGBA").resize((shack_w, shack_h), Image.Resampling.LANCZOS)
        board.paste(sh, (shack_lx, shack_top_y), sh)
    if p_dish.exists():
        hub_x = shack_lx + int(round(shack_w * (256.0 / 512.0)))
        hub_y = shack_top_y + int(round(shack_h * (56.0 / 256.0)))
        ds = Image.open(p_dish).convert("RGBA").resize((dish_sz, dish_sz), Image.Resampling.LANCZOS)
        board.paste(ds, (hub_x - dish_sz // 2, hub_y - dish_sz // 2), ds)
    if p_w1.exists():
        d1 = Image.open(p_w1).convert("RGBA").resize((dale_sz, dale_sz), Image.Resampling.LANCZOS)
        board.paste(d1, (shack_lx + shack_w - 20, dale_top_y), d1)
    if p_w2.exists():
        d2 = Image.open(p_w2).convert("RGBA").resize((dale_sz, dale_sz), Image.Resampling.LANCZOS)
        board.paste(d2, (shack_lx + shack_w + 56, dale_top_y), d2)
    draw.text((92, ground_y + 20), "INTACT SHACK + DISH AT (256,56) + WALK1 / WALK2 (FEET y=118)", fill=(240, 255, 225))

    # Divider
    draw.line([(board_w // 2 + 12, s2_y0 + 30), (board_w // 2 + 12, s2_y0 + sec2_h - 4)], fill=(255, 255, 255), width=2)

    # Right Diorama: Collapsed Ruin at IDENTICAL shack_top_y + Airborne Spinning Dish + Flailing Dale!
    shack_rx = board_w // 2 + 48
    if p_ruin.exists():
        rn = Image.open(p_ruin).convert("RGBA").resize((shack_w, shack_h), Image.Resampling.LANCZOS)
        board.paste(rn, (shack_rx, shack_top_y), rn)
    if p_dish.exists():
        ds_rot = Image.open(p_dish).convert("RGBA").resize((dish_sz, dish_sz), Image.Resampling.LANCZOS).rotate(128, resample=Image.Resampling.BICUBIC)
        board.paste(ds_rot, (shack_rx + 185, s2_y0 + 36), ds_rot)
    if p_fl.exists():
        df = Image.open(p_fl).convert("RGBA").resize((dale_sz, dale_sz), Image.Resampling.LANCZOS).rotate(-14, resample=Image.Resampling.BICUBIC)
        board.paste(df, (shack_rx + shack_w + 18, s2_y0 + 98), df)
    draw.text((shack_rx + 12, ground_y + 20), "WRECKED RUIN (EXACT y=242 BASE LOCK) + RIPPED DISH + FLAIL", fill=(255, 232, 180))

    # --- SECTION 3: Unified 6-Character Story Portrait Cast + 1X Mobile Gameplay Scale Inset ---
    s3_y0 = s2_y0 + sec2_h + 14
    draw.rectangle([20, s3_y0, board_w - 20, s3_y0 + sec3_h], fill=COMMS_BG_RGB, outline=(85, 190, 210), width=2)
    draw.text((34, s3_y0 + 10), "SECTION 3: UNIFIED 6-CHARACTER STORY PORTRAIT CAST (OBS #080C14)  +  1X GAMEPLAY SCALE CHECK (32PX DALE / 144PX SHACK)", fill=(255, 228, 150))

    cast = [
        ("VEX", "portrait_vex.webp"),
        ("KANE", "portrait_kane.webp"),
        ("VANCE", "portrait_vance.webp"),
        ("HALE", "portrait_hale.webp"),
        ("ARCHON", "portrait_archon.webp"),
        ("RADIO DALE 51.9", "portrait_dale.webp"),
    ]
    psz = 140
    for i, (cname, fname) in enumerate(cast):
        px = 36 + i * 156
        py = s3_y0 + 42
        fp = packed_dir / fname
        if fp.exists():
            pim = Image.open(fp).convert("RGB").resize((psz, psz), Image.Resampling.LANCZOS)
            board.paste(pim, (px, py))
        border_c = (57, 255, 136) if fname == "portrait_dale.webp" else (70, 96, 128)
        draw.rectangle([px - 2, py - 2, px + psz + 1, py + psz + 1], outline=border_c, width=3 if fname == "portrait_dale.webp" else 1)
        m = metrics_map.get(fname.replace(".webp", ""), {})
        draw.text((px, py + psz + 8), cname, fill=(115, 255, 170) if fname == "portrait_dale.webp" else (215, 230, 245))
        if m:
            draw.text((px, py + psz + 24), f"lum={m.get('mean_lum', 0):.0f} {m.get('size_kb', 0):.0f}KB", fill=(140, 175, 200))

    # 1x Actual Gameplay Pixel Scale Box on far right (144x72 Shack + 42px Dish + 32x32 Dale!)
    bx0, by0, bx1, by1 = 984, s3_y0 + 42, board_w - 36, s3_y0 + 216
    draw.rectangle([bx0, by0, bx1, by1], fill=DAY_SKY_RGB, outline=(255, 210, 100), width=2)
    gy1 = by1 - 24
    draw.rectangle([bx0 + 1, gy1, bx1 - 1, by1 - 1], fill=(96, 128, 66))
    if p_shack.exists():
        s1x = Image.open(p_shack).convert("RGBA").resize((144, 72), Image.Resampling.LANCZOS)
        sy1 = gy1 - int(round(72 * 242.0 / 256.0))
        board.paste(s1x, (bx0 + 16, sy1), s1x)
        if p_dish.exists():
            d1x = Image.open(p_dish).convert("RGBA").resize((42, 42), Image.Resampling.LANCZOS)
            board.paste(d1x, (bx0 + 16 + 72 - 21, sy1 + int(round(72 * 56.0 / 256.0)) - 21), d1x)
    if p_w2.exists():
        w1x = Image.open(p_w2).convert("RGBA").resize((32, 32), Image.Resampling.LANCZOS)
        board.paste(w1x, (bx0 + 174, gy1 - int(round(32 * 118.0 / 128.0))), w1x)
    if p_fl.exists():
        f1x = Image.open(p_fl).convert("RGBA").resize((32, 32), Image.Resampling.LANCZOS)
        board.paste(f1x, (bx0 + 212, by0 + 28), f1x)
    draw.text((bx0 + 6, by0 + 4), "1X GAMEPLAY SCALE (32PX DALE)", fill=(12, 22, 34))
    draw.text((bx0, by1 + 8), "MOBILE SILHOUETTE READABILITY", fill=(255, 222, 130))

    for bp in board_paths:
        bp.parent.mkdir(parents=True, exist_ok=True)
        board.save(bp, format="PNG", optimize=True)


def build_v6_valkyrie_board(
    packed_dir: Path,
    board_paths: List[Path],
    metrics_map: Dict[str, Dict[str, float]],
    hitboxes: Dict[str, Dict[str, object]],
) -> None:
    """
    Generate v6 Articulated Valkyrie Rig QA Board (`BOARD_REBORN_V6_VALKYRIE_RIG.png`):
      Sec 1: All 4 Valkyrie WebPs (clean hull, wide-open bay, nacelle, turret) on Day Sky vs Dark Checkerboard
      Sec 2: 4 Live Articulated Rig Composites using exact programmatic (xPct, yPct) pivot offsets!
    """
    valk_keys = [
        "boss_valkyrie",
        "boss_valkyrie_bay_open",
        "boss_valkyrie_nacelle",
        "boss_valkyrie_turret",
    ]
    specs = [SPEC_BY_KEY[k] for k in valk_keys if k in SPEC_BY_KEY]
    board_w = 1280
    header_h = 64
    row_h = 156
    sec1_h = row_h * len(specs)
    sec2_h = 540
    col_w = (board_w - 60) // 2
    board_h = header_h + sec1_h + sec2_h + 44

    board = Image.new("RGB", (board_w, board_h), (12, 16, 24))
    draw = ImageDraw.Draw(board)

    # Header
    draw.rectangle([0, 0, board_w, header_h], fill=(16, 22, 32))
    draw.text((20, 14), "GRABATRON: REBORN v6 - LIVING MULTI-PART VALKYRIE RIG QA BOARD (31/31 TOTAL)", fill=(255, 224, 130))
    draw.text((20, 38), "SEC 1: CLEAN HULL + WIDE BAY + NACELLE + TURRET (DAY vs CHECKERBOARD)  |  SEC 2: 4 LIVE ARTICULATED RIG POSES", fill=(170, 215, 245))

    # --- SECTION 1: Split Day Sky vs Dark Checkerboard ---
    s1_y0 = header_h
    s1_y1 = s1_y0 + sec1_h
    draw.rectangle([20, s1_y0, 20 + col_w, s1_y1], fill=DAY_SKY_RGB)
    chk = 16
    rx0, rx1 = 40 + col_w, 40 + col_w * 2
    for cy in range(s1_y0, s1_y1, chk):
        for cx in range(rx0, rx1, chk):
            even = (((cx - rx0) // chk) + ((cy - s1_y0) // chk)) % 2 == 0
            c = (28, 36, 48) if even else (18, 24, 34)
            draw.rectangle([cx, cy, min(rx1, cx + chk), min(s1_y1, cy + chk)], fill=c)

    for idx, spec in enumerate(specs):
        ry = s1_y0 + idx * row_h
        draw.line([(20, ry), (board_w - 20, ry)], fill=(52, 72, 96), width=1)
        wp = packed_dir / spec.packed_filename
        if wp.exists():
            im = Image.open(wp).convert("RGBA")
            max_pw = 264 if spec.target_w > spec.target_h else 128
            max_ph = 128
            sc = min(max_pw / im.size[0], max_ph / im.size[1])
            pw, ph = max(1, int(round(im.size[0] * sc))), max(1, int(round(im.size[1] * sc)))
            prev = im.resize((pw, ph), Image.Resampling.LANCZOS)
            py = ry + 22 + (row_h - 26 - ph) // 2
            board.paste(prev, (20 + (col_w - pw) // 2, py), prev)
            board.paste(prev, (rx0 + (col_w - pw) // 2, py), prev)
        m = metrics_map.get(spec.key, {})
        label = (
            f"{spec.key} ({spec.target_w}x{spec.target_h}) | {m.get('size_kb', 0):.1f}KB | "
            f"ink={m.get('black_edge_pct', 0):.1f}% | fr={m.get('max_fringe', 0):.0f} | mrg={m.get('min_margin', 0):.0f}px"
        )
        draw.rectangle([24, ry + 3, 24 + 585, ry + 19], fill=(10, 16, 26))
        draw.text((30, ry + 5), label, fill=(245, 232, 195))

    # --- SECTION 2: 4 Live Articulated Rig Composites at Exact Programmatic Pivots ---
    s2_y0 = s1_y1 + 14
    draw.rectangle([20, s2_y0, board_w - 20, s2_y0 + sec2_h], fill=NIGHT_SKY_RGB, outline=(235, 178, 56), width=2)

    piv = hitboxes.get("boss_valkyrie", {}).get("articulated_pivots", {})
    nac_pct = piv.get("nacelle_pivot_pct", [0.197, 0.59])
    tur_pct = piv.get("turret_pivot_pct", [0.858, 0.675])
    nac_sc = float(piv.get("recommended_nacelle_scale_of_hull_w", 0.42))
    tur_sc = float(piv.get("recommended_turret_scale_of_hull_w", 0.25))

    draw.text(
        (34, s2_y0 + 10),
        f"SECTION 2: LIVE ARTICULATED COMPOSITES | NACELLE PIVOT=({nac_pct[0]:.4f}, {nac_pct[1]:.4f})  TURRET PIVOT=({tur_pct[0]:.4f}, {tur_pct[1]:.4f})",
        fill=(255, 224, 130),
    )

    p_hull = packed_dir / "boss_valkyrie.webp"
    p_open = packed_dir / "boss_valkyrie_bay_open.webp"
    p_nac = packed_dir / "boss_valkyrie_nacelle.webp"
    p_tur = packed_dir / "boss_valkyrie_turret.webp"
    if all(p.exists() for p in (p_hull, p_open, p_nac, p_tur)):
        im_hull = Image.open(p_hull).convert("RGBA")
        im_open = Image.open(p_open).convert("RGBA")
        im_nac = Image.open(p_nac).convert("RGBA")
        im_tur = Image.open(p_tur).convert("RGBA")

        poses = [
            ("1. HOVER IDLE (Nacelle -14 deg, Turret 0 deg)", im_hull, -14.0, 0.0, False, DAY_SKY_RGB),
            ("2. FORWARD DIVE (Nacelle +24 deg, Turret +32 deg Down-Right)", im_hull, 24.0, 32.0, False, NIGHT_SKY_RGB),
            ("3. WIDE BAY LAUNCH (Bay Open, Nacelle -22 deg, Turret -24 deg)", im_open, -22.0, -24.0, False, NIGHT_SKY_RGB),
            ("4. FLIPPED LEFT ATTACK (flipX, Nacelle +18 deg, Turret +26 deg)", im_hull, 18.0, 26.0, True, DAY_SKY_RGB),
        ]
        hw, hh = 420, 210
        nw = int(round(hw * nac_sc))
        tw = int(round(hw * tur_sc))

        for pi, (title, base_im, nac_deg, tur_deg, flip_x, bg_rgb) in enumerate(poses):
            gx = pi % 2
            gy = pi // 2
            cx0 = 36 + gx * 612
            cy0 = s2_y0 + 38 + gy * 246
            draw.rectangle([cx0, cy0, cx0 + 596, cy0 + 234], fill=bg_rgb, outline=(72, 94, 122), width=1)
            draw.rectangle([cx0 + 1, cy0 + 1, cx0 + 595, cy0 + 22], fill=(12, 18, 28))
            draw.text((cx0 + 10, cy0 + 5), title, fill=(230, 240, 255))

            hx = cx0 + (596 - hw) // 2
            hy = cy0 + 24 + (206 - hh) // 2

            h_im = base_im.resize((hw, hh), Image.Resampling.LANCZOS)
            n_im = im_nac.resize((nw, nw), Image.Resampling.LANCZOS)
            t_im = im_tur.resize((tw, tw), Image.Resampling.LANCZOS)

            if flip_x:
                h_im = h_im.transpose(Image.Transpose.FLIP_LEFT_RIGHT)
                n_im = n_im.transpose(Image.Transpose.FLIP_LEFT_RIGHT)
                t_im = t_im.transpose(Image.Transpose.FLIP_LEFT_RIGHT)
                npx = hx + int(round(hw * (1.0 - nac_pct[0])))
                tpx = hx + int(round(hw * (1.0 - tur_pct[0])))
                # PIL rotate is CCW positive; invert sign on flipX mirror!
                n_rot = n_im.rotate(nac_deg, resample=Image.Resampling.BICUBIC)
                t_rot = t_im.rotate(tur_deg, resample=Image.Resampling.BICUBIC)
            else:
                npx = hx + int(round(hw * nac_pct[0]))
                tpx = hx + int(round(hw * tur_pct[0]))
                # Screen Y-down CW positive -> PIL rotate(-deg)
                n_rot = n_im.rotate(-nac_deg, resample=Image.Resampling.BICUBIC)
                t_rot = t_im.rotate(-tur_deg, resample=Image.Resampling.BICUBIC)

            npy = hy + int(round(hh * nac_pct[1]))
            tpy = hy + int(round(hh * tur_pct[1]))

            board.paste(h_im, (hx, hy), h_im)
            board.paste(t_rot, (tpx - tw // 2, tpy - tw // 2), t_rot)
            board.paste(n_rot, (npx - nw // 2, npy - nw // 2), n_rot)

    for bp in board_paths:
        bp.parent.mkdir(parents=True, exist_ok=True)
        board.save(bp, format="PNG", optimize=True)


def find_raw_file(spec: AssetSpec, gen_dir: Path) -> Optional[Path]:
    exact = gen_dir / spec.raw_filename
    if exact.exists():
        return exact
    stem = Path(spec.raw_filename).stem
    for ext in (".png", ".webp", ".jpg", ".jpeg"):
        cand = gen_dir / f"{stem}{ext}"
        if cand.exists():
            return cand
    return None


# ---------------------------------------------------------------------------
# SELF-TEST — Exercises ALL 6 v3 Passes + Shared Claw Pivot + QA Gates
# ---------------------------------------------------------------------------
def run_selftest() -> int:
    print("=== pack_assets.py v3 Self-Test (6-Pass Lineless Pipeline + Claw Pivot + Dual-Sky QA) ===")
    t0 = time.perf_counter()

    # 1. Synthetic lineless Precursor saucer on #FF00FF (with pale pink mist + enclosed halo air gap)
    w, h = 1024, 512
    syn_mag = Image.new("RGB", (w, h), (252, 4, 248))
    px = syn_mag.load()
    cx, cy = w // 2, h // 2
    for y in range(h):
        for x in range(w):
            dx = (x - cx) / 340.0
            dy = (y - cy) / 140.0
            d = math.hypot(dx, dy)
            if d < 0.56:
                if d < 0.16:
                    px[x, y] = (50, 245, 208)   # turquoise core
                elif dy < 0:
                    # Satin pearl-ivory top with warm sunlit shading (NO black outline!)
                    shade = max(0.0, 1.0 - d * 0.45)
                    px[x, y] = (int(224 * shade), int(216 * shade), int(198 * shade))
                else:
                    # Grounded obsidian-slate underside (lum ~44, NOT pitch-black ink <22!)
                    px[x, y] = (44, 50, 62)
            elif d < 0.59:
                # Pale pink mist AA edge
                t = (d - 0.56) / 0.03
                px[x, y] = (int(180 * (1 - t) + 252 * t), int(170 * (1 - t) + 4 * t), int(160 * (1 - t) + 248 * t))
            elif 0.78 < d < 0.90:
                # Floating molten-gold crescent arc (NO black outline!)
                px[x, y] = (232, 178, 56) if dy < 0.2 else (175, 118, 30)
            elif 0.90 <= d < 0.92:
                t = (d - 0.90) / 0.02
                px[x, y] = (int(232 * (1 - t) + 252 * t), int(178 * (1 - t) + 4 * t), int(56 * (1 - t) + 248 * t))

    spec_hull = SPEC_BY_KEY["ship6_hull"]
    packed_hull, info_hull = pack_sprite(syn_mag, spec_hull)
    tmp_hull = SCRIPT_DIR / "_selftest_v3_hull.webp"
    packed_hull.save(tmp_hull, format="WEBP", quality=WEBP_QUALITY_SPRITE, method=6, exact=True)
    ok_h, err_h, warn_h, met_h = validate_packed_webp(tmp_hull, spec_hull)
    gap_a = Image.open(tmp_hull).convert("RGBA").getpixel((256, 128 + 72))[3]
    hb_h = measure_hitbox_bounds(Image.open(tmp_hull).convert("RGBA"), spec_hull, info_hull)
    tmp_hull.unlink(missing_ok=True)
    print(
        f"  [lineless magenta] ok={ok_h} size={met_h['size_kb']:.1f}KB ink={met_h['black_edge_pct']:.1f}% "
        f"fringe={met_h['max_fringe']:.0f} top35L={met_h['top35_lum']:.0f} gapA={gap_a} "
        f"hit=({hb_h['hit_half_w_m']}m,{hb_h['hit_half_h_m']}m) errs={err_h}"
    )

    # 2. Synthetic comic-ink regression test (MUST FAIL black-ink gate!)
    syn_ink = Image.new("RGB", (512, 256), (4, 248, 8))
    ipx = syn_ink.load()
    for y in range(256):
        for x in range(512):
            d = math.hypot((x - 256) / 180.0, (y - 128) / 70.0)
            if d < 0.78:
                ipx[x, y] = (140, 148, 156)
            elif d < 0.88:
                ipx[x, y] = (6, 6, 8)  # Heavy 6px Sharpie black comic ink outline!
    spec_valk = SPEC_BY_KEY["boss_valkyrie"]
    packed_ink, _ = pack_sprite(syn_ink, spec_valk)
    tmp_ink = SCRIPT_DIR / "_selftest_v3_ink.webp"
    packed_ink.save(tmp_ink, format="WEBP", quality=WEBP_QUALITY_SPRITE, method=6, exact=True)
    ok_ink, err_ink, _, met_ink = validate_packed_webp(tmp_ink, spec_valk)
    tmp_ink.unlink(missing_ok=True)
    ink_gate_caught = (not ok_ink) and any("comic-ink" in e for e in err_ink)
    print(
        f"  [black-ink guard ] caught={ink_gate_caught} ink={met_ink['black_edge_pct']:.1f}% errs={err_ink}"
    )

    # 3. Synthetic 2-state claw pivot alignment test (open vs closed MUST lock socket to (128, 34) within <=1px!)
    def make_syn_claw(spread: float) -> Image.Image:
        im = Image.new("RGB", (512, 512), (255, 0, 255))
        p = im.load()
        # Top mounting ring centered at (256, 86), outer r=32, inner hole r=14
        for y in range(40, 470):
            for x in range(60, 452):
                dr = math.hypot(x - 256, y - 86)
                if 14 <= dr <= 32:
                    p[x, y] = (210, 165, 55)
                # Palm hub centered at (256, 178)
                dp = math.hypot((x - 256) / 48.0, (y - 178) / 42.0)
                if dp <= 1.0:
                    p[x, y] = (50, 245, 208) if dp < 0.35 else (218, 212, 196)
                # Two pincer jaws from y=210..420
                if 205 <= y <= 415:
                    t = (y - 205) / 210.0
                    jaw_x = 34 + spread * math.sin(t * math.pi)
                    if abs(abs(x - 256) - jaw_x) <= 18:
                        p[x, y] = (195, 148, 48)
        return im

    spec_co = SPEC_BY_KEY["ship6_claw_open"]
    spec_cc = SPEC_BY_KEY["ship6_claw_closed"]
    p_open, info_co = pack_sprite(make_syn_claw(95.0), spec_co)
    claw_ref = {"scale": info_co["claw_scale"], "ring_h_px": info_co["claw_ring_h_px"]}
    p_closed, info_cc = pack_sprite(make_syn_claw(24.0), spec_cc, claw_ref=claw_ref)
    dx_sock = abs(info_co["claw_socket_x"] - info_cc["claw_socket_x"])
    dy_sock = abs(info_co["claw_socket_y"] - info_cc["claw_socket_y"])
    pivot_ok = (dx_sock <= 1.0) and (dy_sock <= 1.0) and (abs(info_co["claw_socket_y"] - CLAW_SOCKET_TARGET_Y) <= 1.5)
    print(
        f"  [2-state claw    ] pivot_ok={pivot_ok} open_sock=({info_co['claw_socket_x']:.1f},{info_co['claw_socket_y']:.1f}) "
        f"closed_sock=({info_cc['claw_socket_x']:.1f},{info_cc['claw_socket_y']:.1f}) delta=({dx_sock:.2f},{dy_sock:.2f})"
    )

    # 4. Synthetic dark Vex portrait luminance floor check (>= 82)
    syn_vex = Image.new("RGB", (512, 512), (24, 30, 44))
    vpx = syn_vex.load()
    for y in range(512):
        for x in range(512):
            if math.hypot(x - 256, y - 240) < 130:
                vpx[x, y] = (115, 130, 152)
    spec_vex = SPEC_BY_KEY["portrait_vex"]
    p_vex, _ = pack_portrait(syn_vex, spec_vex)
    tmp_vex = SCRIPT_DIR / "_selftest_v3_vex.webp"
    p_vex.save(tmp_vex, format="WEBP", quality=WEBP_QUALITY_PORTRAIT, method=6)
    ok_v, err_v, _, met_v = validate_packed_webp(tmp_vex, spec_vex)
    tmp_vex.unlink(missing_ok=True)
    print(
        f"  [vex lum floor   ] ok={ok_v} mean_lum={met_v['mean_lum']:.1f} (>=82) std={met_v['std_dev']:.1f} errs={err_v}"
    )

    dt = time.perf_counter() - t0
    passed = ok_h and (gap_a == 0) and ink_gate_caught and pivot_ok and ok_v
    print(f"=== v3 Self-Test {'PASS' if passed else 'FAIL'} in {dt:.2f}s ===")
    return 0 if passed else 1


def print_java_hitbox_snippets(hitboxes: Dict[str, Dict[str, object]]) -> None:
    boss_order = ["boss_valkyrie", "boss_icarus", "boss_nightshade", "boss_archon"]
    if all(k in hitboxes for k in boss_order):
        hw = [str(hitboxes[k]["hit_half_w_fp"]) for k in boss_order]
        hh = [str(hitboxes[k]["hit_half_h_fp"]) for k in boss_order]
        hm_w = [f"{hitboxes[k]['hit_half_w_m']}m" for k in boss_order]
        hm_h = [f"{hitboxes[k]['hit_half_h_m']}m" for k in boss_order]
        print("\n--- Copy-Ready 16.16 FP Boss Hitbox Constants (RebornBosses.java) ---")
        print(f"private static final int[] BOSS_HIT_HALF_W = {{{', '.join(hw)}}}; // {', '.join(hm_w)}")
        print(f"private static final int[] BOSS_HIT_HALF_H = {{{', '.join(hh)}}}; // {', '.join(hm_h)}")

    sat_order = ["boss_drone_valkyrie", "boss_relay_pod", "boss_archon_shard"]
    if all(k in hitboxes for k in sat_order):
        shw = [str(hitboxes[k]["hit_half_w_fp"]) for k in sat_order]
        shh = [str(hitboxes[k]["hit_half_h_fp"]) for k in sat_order]
        print(f"private static final int[] SAT_HIT_HALF_W  = {{{', '.join(shw)}}};")
        print(f"private static final int[] SAT_HIT_HALF_H  = {{{', '.join(shh)}}};")

    valk_piv = hitboxes.get("boss_valkyrie", {}).get("articulated_pivots")
    if isinstance(valk_piv, dict):
        np = valk_piv["nacelle_pivot_pct"]
        tp = valk_piv["turret_pivot_pct"]
        print("\n--- Copy-Ready Valkyrie Articulated Pivot Constants (RebornBosses.java v6) ---")
        print(f"// Nacelle pivot (512x256): px={valk_piv['nacelle_pivot_px']} -> normalized ({np[0]:.4f}, {np[1]:.4f}) | drawSize = {valk_piv['recommended_nacelle_scale_of_hull_w']} * bossDrawW")
        print(f"// Turret  pivot (512x256): px={valk_piv['turret_pivot_px']} -> normalized ({tp[0]:.4f}, {tp[1]:.4f}) | drawSize = {valk_piv['recommended_turret_scale_of_hull_w']} * bossDrawW")
        print(f"// Nacelle nozzle tip offset from center: {valk_piv['nacelle_nozzle_tip_norm']} | Turret muzzle tip offset: {valk_piv['turret_muzzle_tip_norm']}")


def main() -> int:
    parser = argparse.ArgumentParser(description="Pack Grabatron: REBORN v3 HD assets (16 POT WebPs)")
    parser.add_argument("--selftest", action="store_true", help="Run v3 6-pass synthetic self-test")
    parser.add_argument("--only", nargs="*", default=None, help="Pack only specific asset keys")
    parser.add_argument("--bake-hangar-glow", action="store_true", help="Bake #55FFA8 mint rim glow into ship6_hangar_icon.webp")
    parser.add_argument("--no-board", action="store_true", help="Skip generating BOARD_REBORN_V3_ASSETS.png")
    parser.add_argument("--generated-dir", type=Path, default=GENERATED_DIR)
    parser.add_argument("--packed-dir", type=Path, default=PACKED_DIR)
    parser.add_argument("--board-out", type=Path, default=BOARD_OUT_PATH)
    args = parser.parse_args()

    if args.selftest:
        return run_selftest()

    args.packed_dir.mkdir(parents=True, exist_ok=True)
    full_run = not args.only
    selected = MANIFEST
    if args.only:
        wanted = set(args.only)
        selected = [s for s in MANIFEST if s.key in wanted]
        missing_keys = wanted - {s.key for s in selected}
        if missing_keys:
            print(f"ERROR: Unknown asset keys: {sorted(missing_keys)}", file=sys.stderr)
            return 2

    # Remove obsolete legacy v2 single-state claw file during full v3 pack
    if full_run:
        legacy_claw = args.packed_dir / "ship6_claw.webp"
        if legacy_claw.exists():
            legacy_claw.unlink()
            print("Removed obsolete v2 single-state ship6_claw.webp (replaced by ship6_claw_open + ship6_claw_closed)")

    t_all = time.perf_counter()
    total_kb = 0.0
    failures = 0
    claw_ref: Optional[Dict[str, float]] = None
    frame_locks: Dict[str, Dict[str, object]] = {}
    hitboxes: Dict[str, Dict[str, object]] = {}
    metrics_map: Dict[str, Dict[str, float]] = {}

    # If packing a frame-locked sprite or closed claw alone via --only, pre-measure its base reference!
    if not full_run:
        if ("ship6_claw_closed" in args.only) and ("ship6_claw_open" not in args.only):
            open_raw = find_raw_file(SPEC_BY_KEY["ship6_claw_open"], args.generated_dir)
            if open_raw is not None:
                _, tmp_info = pack_sprite(Image.open(open_raw), SPEC_BY_KEY["ship6_claw_open"])
                claw_ref = {"scale": tmp_info["claw_scale"], "ring_h_px": tmp_info["claw_ring_h_px"]}
        for spec in selected:
            if spec.frame_lock_ref and spec.frame_lock_ref not in args.only and spec.frame_lock_ref not in frame_locks:
                ref_spec = SPEC_BY_KEY[spec.frame_lock_ref]
                ref_raw = find_raw_file(ref_spec, args.generated_dir)
                if ref_raw is not None:
                    _, rinfo = pack_sprite(Image.open(ref_raw), ref_spec)
                    frame_locks[spec.frame_lock_ref] = {
                        "src_w": int(rinfo["src_w"]),
                        "src_h": int(rinfo["src_h"]),
                        "bbox": (int(rinfo["bbox_x0"]), int(rinfo["bbox_y0"]), int(rinfo["bbox_x1"]), int(rinfo["bbox_y1"])),
                        "scale": float(rinfo["fit_scale"]),
                        "paste_x": int(rinfo["paste_x"]),
                        "paste_y": int(rinfo["paste_y"]),
                    }

    print(f"Packing {len(selected)} Grabatron: REBORN v6 assets (31 POT WebPs — Articulated Valkyrie + Radio Dale):")
    print(f"  Input : {args.generated_dir}")
    print(f"  Output: {args.packed_dir}")
    print("-" * 108)
    print(f"{'KEY':21s} {'DIM':8s} {'MODE':15s} {'SIZE':8s} {'METRICS (ALPHA / INK / FRINGE / NIGHT-LUM)':46s} {'STATUS'}")
    print("-" * 108)

    for spec in selected:
        raw_path = find_raw_file(spec, args.generated_dir)
        if raw_path is None:
            print(f"{spec.key:21s} {spec.target_w}x{spec.target_h:<3d} {spec.chroma_key:15s} {'---':8s} {'MISSING RAW PNG':46s} FAIL")
            failures += 1
            continue

        raw_img = Image.open(raw_path)
        out_path = args.packed_dir / spec.packed_filename

        try:
            if spec.chroma_key == "opaque_portrait":
                packed_img, info = pack_portrait(raw_img, spec)
                packed_img.save(out_path, format="WEBP", quality=WEBP_QUALITY_PORTRAIT, method=6)
            else:
                fl = frame_locks.get(spec.frame_lock_ref) if spec.frame_lock_ref else None
                packed_img, info = pack_sprite(
                    raw_img,
                    spec,
                    claw_ref=claw_ref if spec.key == "ship6_claw_closed" else None,
                    frame_lock=fl,
                    bake_hangar_glow=args.bake_hangar_glow,
                )
                if spec.key == "ship6_claw_open":
                    claw_ref = {"scale": info["claw_scale"], "ring_h_px": info["claw_ring_h_px"]}
                if "fit_scale" in info:
                    frame_locks[spec.key] = {
                        "src_w": int(info["src_w"]),
                        "src_h": int(info["src_h"]),
                        "bbox": (int(info["bbox_x0"]), int(info["bbox_y0"]), int(info["bbox_x1"]), int(info["bbox_y1"])),
                        "scale": float(info["fit_scale"]),
                        "paste_x": int(info["paste_x"]),
                        "paste_y": int(info["paste_y"]),
                    }
                packed_img.save(out_path, format="WEBP", quality=WEBP_QUALITY_SPRITE, method=6, exact=True)

            ok, errs, warns, metrics = validate_packed_webp(out_path, spec)
            metrics_map[spec.key] = metrics
            size_kb = metrics.get("size_kb", 0.0)
            total_kb += size_kb

            if spec.chroma_key != "opaque_portrait":
                hitboxes[spec.key] = measure_hitbox_bounds(
                    Image.open(out_path).convert("RGBA"), spec, info
                )
                summary = (
                    f"tr={metrics['trans_pct']:2.0f}% ink={metrics['black_edge_pct']:4.1f}% "
                    f"fr={metrics['max_fringe']:2.0f} topL={metrics['top35_lum']:3.0f} "
                    f"mrg={metrics['min_margin']:2.0f}px"
                )
            else:
                summary = (
                    f"opaque minA={metrics['min_alpha']:.0f} lum={metrics['mean_lum']:.1f} "
                    f"std={metrics['std_dev']:.1f}"
                )

            status = "PASS" if ok else "FAIL"
            if not ok:
                failures += 1
            print(
                f"{spec.key:21s} {spec.target_w}x{spec.target_h:<3d} {spec.chroma_key:15s} "
                f"{size_kb:6.1f}KB {summary:46s} {status}"
            )
            for wmsg in warns:
                print(f"    -> WARN : {wmsg}")
            for emsg in errs:
                print(f"    -> ERROR: {emsg}")
            if spec.chroma_key != "opaque_portrait" and info.get("bg_excess", 255) < 60:
                print(
                    f"    -> WARN : low border chroma excess ({info['bg_excess']:.0f}); "
                    f"sampled BG=({info['bg_r']:.0f},{info['bg_g']:.0f},{info['bg_b']:.0f})"
                )
        except Exception as exc:
            failures += 1
            print(f"{spec.key:21s} {spec.target_w}x{spec.target_h:<3d} {spec.chroma_key:15s} {'---':8s} {str(exc)[:46]:46s} FAIL")

    print("-" * 108)
    budget_ok = total_kb <= MAX_TOTAL_BUDGET_KB
    if not budget_ok:
        failures += 1

    # Export hitbox_bounds.json (merge existing entries on partial --only run)
    hitbox_path = args.packed_dir / "hitbox_bounds.json"
    if not full_run and hitbox_path.exists():
        try:
            prev_data = json.loads(hitbox_path.read_text(encoding="utf-8"))
            if isinstance(prev_data, dict) and isinstance(prev_data.get("assets"), dict):
                merged = dict(prev_data["assets"])
                merged.update(hitboxes)
                hitboxes = merged
        except Exception:
            pass
    if hitboxes:
        payload = {
            "version": "reborn_v6",
            "asset_count": len(MANIFEST),
            "claw_socket_target_px": [CLAW_SOCKET_TARGET_X, CLAW_SOCKET_TARGET_Y],
            "assets": hitboxes,
        }
        hitbox_path.write_text(json.dumps(payload, indent=2), encoding="utf-8")
        print(f"Exported hitbox bounds: {hitbox_path}")
        print_java_hitbox_snippets(hitboxes)

    # Generate dual-sky + portrait contact sheets (v3, v4 anim, v5 Radio Dale, v6 Articulated Valkyrie Rig)
    if not args.no_board:
        build_v3_contact_sheet(args.packed_dir, args.board_out, metrics_map)
        print(f"Exported QA contact sheet: {args.board_out}")
        build_v4_anim_board(args.packed_dir, BOARD_V4_ANIM_PATH, metrics_map)
        print(f"Exported v4 Anim QA board: {BOARD_V4_ANIM_PATH}")
        build_v5_npc_board(args.packed_dir, [BOARD_V5_NEW_CHAR_PATH, BOARD_V5_NPC_DESIGN_PATH], metrics_map)
        print(f"Exported v5 Radio Dale QA boards: {BOARD_V5_NEW_CHAR_PATH} + {BOARD_V5_NPC_DESIGN_PATH}")
        build_v6_valkyrie_board(args.packed_dir, [BOARD_V6_VALK_PATH, BOARD_V6_VALK_DESIGN_PATH], metrics_map, hitboxes)
        print(f"Exported v6 Articulated Valkyrie Rig QA boards: {BOARD_V6_VALK_PATH} + {BOARD_V6_VALK_DESIGN_PATH}")

    dt = time.perf_counter() - t_all
    print(
        f"\nTotal packed size: {total_kb:.1f} KB / {MAX_TOTAL_BUDGET_KB:.0f} KB budget "
        f"({'OK' if budget_ok else 'OVER BUDGET!'}) | Elapsed: {dt:.2f}s | Failures: {failures}"
    )
    return 0 if failures == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
