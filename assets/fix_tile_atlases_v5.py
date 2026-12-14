#!/usr/bin/env python3
"""
Grabatron: REBORN v5 — Clean Tile-by-Tile HD Atlas Re-Upscaler (`V4-VIS-01` Fix)
================================================================================
Eliminates Real-ESRGAN cross-tile receptive-field darkening, white-alpha halos,
and 1D edge-clamp crease speckles on `environmenttile1_16b.gif` and
`level1parallax_16b.gif`:
  1. Decodes pristine 1024x1024 PVR sheets from `scratch/orig_raw/` (never mutating
     `orig_raw/` or `apktool_out_backup_pre_dlc/`).
  2. Isolates each of the 64 128x128 tiles independently.
  3. Bleeds nearest opaque RGB into adjacent `a == 0` pixels (including `(255,255,255,0)`
     white-transparent pixels present in vanilla OGL5551 PVRs!) strictly inside each tile.
  4. Pads each 128x128 tile by 16px on all 4 sides (-> 160x160) using:
     - Toroidal wrap padding for fully-opaque seamless solid terrain tiles (`min_a == 255`
       and opposite-edge luminance MAD < 10.0) so Real-ESRGAN synthesizes mathematically
       continuous 2D grain across adjacent tile boundaries.
     - Mirror-reflect padding for all remaining silhouette / alpha-edge tiles so solid
       rock/grass keeps natural 2D grain (zero 1D barcode streaking) while transparent
       sky edges stay 100% transparent (`a == 0`).
  5. Runs `realesrgan-ncnn-vulkan.exe` (`realesrgan-x4plus-anime`, `-s 4`), downsamples
     `640x640 -> 320x320` via LANCZOS WITH the full 32px cushion intact, crops the exact
     inner `256x256` tile, reassembles the `2048x2048` RGBA atlas, and encodes lossless
     `HDPV` WebP files into `scratch/reborn/assets/raw_overrides/`.
"""

import io
import os
import shutil
import struct
import subprocess
from PIL import Image

SCRATCH = os.environ.get(
    "GRABATRON_SCRATCH_DIR",
    os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..")),
)
ORIG_DIR = os.path.join(SCRATCH, "orig_raw")
OUT_DIR = os.path.join(SCRATCH, "reborn", "assets", "raw_overrides")
REALESRGAN_EXE = os.path.join(SCRATCH, "tools", "realesrgan", "realesrgan-ncnn-vulkan.exe")

TILE_ATLASES = (
    # (filename, tile_size, pad_px, lossless_webp)
    ("environmenttile1_16b.gif", 128, 16, True),
    ("level1parallax_16b.gif", 128, 16, True),
)


def decode_pvr_upright(path: str):
    data = open(path, "rb").read()
    hdr_sz, h, w, mip, flags = struct.unpack("<IIIII", data[:20])
    fmt = flags & 0xFF
    pix = data[52:]
    if fmt == 0x10:  # OGL4444
        img = Image.new("RGBA", (w, h))
        px = img.load()
        idx = 0
        for y in range(h):
            for x in range(w):
                v = pix[idx] | (pix[idx + 1] << 8)
                idx += 2
                px[x, y] = (
                    ((v >> 12) & 0xF) * 17,
                    ((v >> 8) & 0xF) * 17,
                    ((v >> 4) & 0xF) * 17,
                    (v & 0xF) * 17,
                )
        has_alpha = True
    elif fmt == 0x11:  # OGL5551
        img = Image.new("RGBA", (w, h))
        px = img.load()
        idx = 0
        for y in range(h):
            for x in range(w):
                v = pix[idx] | (pix[idx + 1] << 8)
                idx += 2
                px[x, y] = (
                    ((v >> 11) & 0x1F) * 255 // 31,
                    ((v >> 6) & 0x1F) * 255 // 31,
                    ((v >> 1) & 0x1F) * 255 // 31,
                    255 if (v & 1) else 0,
                )
        has_alpha = True
    elif fmt == 0x12:  # OGL8888
        img = Image.frombytes("RGBA", (w, h), pix[: w * h * 4])
        has_alpha = True
    elif fmt == 0x13:  # OGL565
        img = Image.new("RGBA", (w, h))
        px = img.load()
        idx = 0
        for y in range(h):
            for x in range(w):
                v = pix[idx] | (pix[idx + 1] << 8)
                idx += 2
                px[x, y] = (
                    ((v >> 11) & 0x1F) * 255 // 31,
                    ((v >> 5) & 0x3F) * 255 // 63,
                    (v & 0x1F) * 255 // 31,
                    255,
                )
        has_alpha = False
    else:
        raise ValueError(f"Unknown PVR fmt {hex(fmt)} in {path}")
    return img.transpose(Image.FLIP_TOP_BOTTOM), w, h, has_alpha


def bleed_alpha_isolated(tile: Image.Image, passes: int = 8) -> Image.Image:
    """
    Propagates nearest opaque RGB into ALL adjacent `a == 0` pixels strictly inside one tile.
    Handles vanilla OGL5551 `(255, 255, 255, 0)` white-transparent sky pixels cleanly via an
    explicit `known` mask so zero white or black fringes bleed onto grass/hill edges.
    """
    w, h = tile.size
    px = tile.load()
    known = [[px[x, y][3] > 0 for x in range(w)] for y in range(h)]

    has_opaque = any(any(row) for row in known)
    has_transp = any(not all(row) for row in known)
    if not (has_opaque and has_transp):
        return tile

    for _ in range(passes):
        updates = []
        for y in range(h):
            for x in range(w):
                if not known[y][x]:
                    sr = sg = sb = cnt = 0
                    for dy in (-1, 0, 1):
                        ny = y + dy
                        if 0 <= ny < h:
                            for dx in (-1, 0, 1):
                                nx = x + dx
                                if 0 <= nx < w and known[ny][nx]:
                                    nr, ng, nb, _ = px[nx, ny]
                                    sr += nr
                                    sg += ng
                                    sb += nb
                                    cnt += 1
                    if cnt:
                        updates.append((x, y, (sr // cnt, sg // cnt, sb // cnt, 0)))
        if not updates:
            break
        for x, y, val in updates:
            px[x, y] = val
            known[y][x] = True
    return tile


def is_seamless_solid_tile(tile: Image.Image) -> bool:
    """Returns True if tile is 100% opaque and opposite edges match closely (toroidal fill tile)."""
    a_min, _ = tile.getchannel("A").getextrema()
    if a_min < 255:
        return False
    w, h = tile.size
    px = tile.load()

    def lum(p):
        return 0.299 * p[0] + 0.587 * p[1] + 0.114 * p[2]

    mad_tb = sum(abs(lum(px[x, 0]) - lum(px[x, h - 1])) for x in range(w)) / float(w)
    mad_lr = sum(abs(lum(px[0, y]) - lum(px[w - 1, y])) for y in range(h)) / float(h)
    return mad_tb < 10.0 and mad_lr < 10.0


def pad_tile(tile: Image.Image, pad: int, toroidal: bool) -> Image.Image:
    """
    Pads a tile by `pad` px on all 4 sides without 1D barcode streaking:
    - toroidal=True: periodic wrap `(x - pad) % w, (y - pad) % h`
    - toroidal=False: mirror reflection across each border
    """
    w, h = tile.size
    pw = w + 2 * pad
    ph = h + 2 * pad
    out = Image.new("RGBA", (pw, ph))
    src = tile.load()
    dst = out.load()

    def reflect_idx(i: int, n: int) -> int:
        if i < 0:
            return -i
        if i >= n:
            return (2 * n - 2) - i
        return i

    for y in range(ph):
        iy = y - pad
        sy = (iy % h) if toroidal else reflect_idx(iy, h)
        for x in range(pw):
            ix = x - pad
            sx = (ix % w) if toroidal else reflect_idx(ix, w)
            dst[x, y] = src[sx, sy]
    return out


def main():
    if not os.path.isfile(REALESRGAN_EXE):
        raise FileNotFoundError(f"Missing Real-ESRGAN binary: {REALESRGAN_EXE}")

    os.makedirs(OUT_DIR, exist_ok=True)
    tmp_root = os.path.join(SCRATCH, "_tmp_tile_upscale_v5")
    in_dir = os.path.join(tmp_root, "in")
    out_dir = os.path.join(tmp_root, "out")
    if os.path.isdir(tmp_root):
        shutil.rmtree(tmp_root)
    os.makedirs(in_dir, exist_ok=True)
    os.makedirs(out_dir, exist_ok=True)

    atlas_meta = {}
    tile_jobs = []  # (atlas_idx, tx, ty, tile_name, fully_transparent)
    toroidal_count = 0
    reflect_count = 0

    try:
        for a_idx, (fname, tile_sz, pad_px, lossless) in enumerate(TILE_ATLASES):
            src_path = os.path.join(ORIG_DIR, fname)
            im, orig_w, orig_h, has_alpha = decode_pvr_upright(src_path)
            cols = orig_w // tile_sz
            rows = orig_h // tile_sz
            assert cols * tile_sz == orig_w and rows * tile_sz == orig_h, (
                f"{fname}: {orig_w}x{orig_h} not divisible by {tile_sz}"
            )
            atlas_meta[a_idx] = (fname, orig_w, orig_h, tile_sz, pad_px, lossless, cols, rows)

            for ty in range(rows):
                for tx in range(cols):
                    cell = im.crop((tx * tile_sz, ty * tile_sz, (tx + 1) * tile_sz, (ty + 1) * tile_sz))
                    a_extrema = cell.getchannel("A").getextrema()
                    if a_extrema[1] == 0:
                        tile_jobs.append((a_idx, tx, ty, None, True))
                        continue
                    cell = bleed_alpha_isolated(cell, passes=8)
                    toro = is_seamless_solid_tile(cell)
                    if toro:
                        toroidal_count += 1
                    else:
                        reflect_count += 1
                    padded = pad_tile(cell, pad_px, toroidal=toro)
                    tname = f"a{a_idx}_r{ty:02d}_c{tx:02d}.png"
                    padded.save(os.path.join(in_dir, tname))
                    tile_jobs.append((a_idx, tx, ty, tname, False))

        print(
            f"Prepared {toroidal_count + reflect_count} isolated padded tiles "
            f"(toroidal={toroidal_count}, reflect={reflect_count}). Running Real-ESRGAN (x4plus-anime)..."
        )
        proc = subprocess.run(
            [REALESRGAN_EXE, "-i", in_dir, "-o", out_dir, "-n", "realesrgan-x4plus-anime", "-s", "4", "-f", "png"],
            capture_output=True,
            text=True,
        )
        if proc.returncode != 0:
            print("Real-ESRGAN STDOUT:", proc.stdout)
            print("Real-ESRGAN STDERR:", proc.stderr)
            raise RuntimeError(f"Real-ESRGAN failed with exit code {proc.returncode}")
        print("Real-ESRGAN batch complete (exit=0). Reassembling seamless 2048x2048 HDPV atlases...")

        for a_idx, (fname, orig_w, orig_h, tile_sz, pad_px, lossless, cols, rows) in atlas_meta.items():
            hd_tile = tile_sz * 2
            hd_pad = pad_px * 2
            hd_padded = (tile_sz + 2 * pad_px) * 2
            atlas_hd = Image.new("RGBA", (orig_w * 2, orig_h * 2), (0, 0, 0, 0))

            for ja, tx, ty, tname, empty in tile_jobs:
                if ja != a_idx or empty:
                    continue
                sr_path = os.path.join(out_dir, tname)
                sr_im = Image.open(sr_path).convert("RGBA")
                # Downsample 4x -> 2x WITH full 32px cushion BEFORE cropping so LANCZOS never sees an edge!
                down_im = sr_im.resize((hd_padded, hd_padded), Image.Resampling.LANCZOS)
                crop_im = down_im.crop((hd_pad, hd_pad, hd_pad + hd_tile, hd_pad + hd_tile))
                atlas_hd.paste(crop_im, (tx * hd_tile, ty * hd_tile))

            buf = io.BytesIO()
            if lossless:
                atlas_hd.save(buf, "WEBP", lossless=True, method=4)
            else:
                atlas_hd.save(buf, "WEBP", quality=95, method=5)
            webp_bytes = buf.getvalue()

            dst_path = os.path.join(OUT_DIR, fname)
            with open(dst_path, "wb") as f:
                f.write(b"HDPV")
                f.write(struct.pack(">III", orig_w, orig_h, 0))
                f.write(webp_bytes)

            sz_kb = os.path.getsize(dst_path) / 1024.0
            print(
                f"  Wrote {dst_path}: orig={orig_w}x{orig_h} -> hd={atlas_hd.width}x{atlas_hd.height} "
                f"{'LL' if lossless else 'Q95'} {sz_kb:.1f} KB"
            )
    finally:
        if os.path.isdir(tmp_root):
            shutil.rmtree(tmp_root)
            print(f"Cleaned temporary dir: {tmp_root}")


if __name__ == "__main__":
    main()
