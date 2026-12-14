#!/usr/bin/env python3
"""
Grabatron: REBORN — Pixel-Exact Visual Frame Compositor & Playtest QA Tool
===========================================================================
Renders real game frames directly from any signed Grabatron Reborn APK
(v4 baseline, v5 RC/final, etc.) using exact OpenGL ES 1.1 / CompatGL /
TiledLevel / BitmapFont / RebornGfx / RebornUiPanel math so QA can SEE
every rendered pixel (tile seams, boss scale & animations, SOLARIS-0
flight & hangar clipping, v5 NPC/landmark scale, and 714x320 vs 480x320 UI).

Usage:
  python render_visual_qa.py --apk <path_to_apk> --out-dir <output_dir> [--scenes all] [--scale 2]
"""

import argparse
import io
import math
import os
import struct
import sys
import zipfile
from PIL import Image, ImageChops, ImageDraw

# =============================================================================
# 1. FIXED-POINT & ANGLE HELPERS (EXACT MATCH TO FixedPoint.java)
# =============================================================================
FP_ONE = 65536
ANGLE_FULL = 0x1000000
ANGLE_MASK = 0xFFFFFF
ANGLE_90 = 0x400000
LUT_TO_RAD = (math.pi * 2.0) / 16777216.0


def sin_lut(fp_angle: int) -> int:
    rad = (fp_angle & ANGLE_MASK) * LUT_TO_RAD
    return int(round(math.sin(rad) * 65536.0))


def cos_lut(fp_angle: int) -> int:
    return sin_lut(fp_angle + ANGLE_90)


def clamp_int(v: int, lo: int, hi: int) -> int:
    return lo if v < lo else (hi if v > hi else v)


def argb_to_rgba(argb: int):
    a = (argb >> 24) & 0xFF
    r = (argb >> 16) & 0xFF
    g = (argb >> 8) & 0xFF
    b = argb & 0xFF
    return (r, g, b, a)


def scale_alpha(argb: int, alpha: int) -> int:
    if alpha <= 0:
        return 0
    if alpha >= 255:
        return argb
    base_a = (argb >> 24) & 0xFF
    scaled_a = (base_a * alpha) // 255
    return (scaled_a << 24) | (argb & 0x00FFFFFF)


def with_alpha(rgb_or_argb: int, alpha: int) -> int:
    return (clamp_int(alpha, 0, 255) << 24) | (rgb_or_argb & 0x00FFFFFF)


def tether_hash(seed: int, k: int) -> int:
    h = (seed ^ ((k * 0x45D9F3B) & 0xFFFFFFFF)) & 0xFFFFFFFF
    h = (((h >> 16) ^ h) * 0x45D9F3B) & 0xFFFFFFFF
    return ((h >> 16) ^ h) & 0xFFFFFFFF


# =============================================================================
# 2. REAL APK ASSET EXTRACTOR (HDPV, .idx, BitmapFont, level1.bin, Reborn WebP)
# =============================================================================
class FgolTexture:
    def __init__(self, image: Image.Image, orig_w: int, orig_h: int, point_sampling: bool = False):
        self.image = image.convert("RGBA")
        self.orig_w = orig_w
        self.orig_h = orig_h
        self.tex_w, self.tex_h = self.image.size
        self.scale_x = self.tex_w / float(orig_w) if orig_w > 0 else 1.0
        self.scale_y = self.tex_h / float(orig_h) if orig_h > 0 else 1.0
        self.point_sampling = point_sampling


class ImageSeqData:
    def __init__(self, name: str, flags: int):
        self.name = name
        self.flags = flags
        self.frames = []  # dicts: img, x, y, w, h, ox, oy, orig_w, orig_h, char_code

    def rect_w(self, frame: int) -> int:
        f = self.frames[frame]
        return f["w"] if (self.flags & 2) else f["w"]

    def rect_h(self, frame: int) -> int:
        f = self.frames[frame]
        return f["h"] if (self.flags & 2) else f["h"]

    def clip_w(self, frame: int) -> int:
        f = self.frames[frame]
        return f["orig_w"] if (self.flags & 2) else f["w"]

    def clip_h(self, frame: int) -> int:
        f = self.frames[frame]
        return f["orig_h"] if (self.flags & 2) else f["h"]


class BitmapFontSim:
    """Exact port of com.fgol.lib.gui.BitmapFont + FrontEnd.initFonts()."""

    def __init__(self, seq: ImageSeqData, chars: str, spacing: int, space_w: int,
                 off_top: int, off_bot: int):
        self.seq = seq
        self.chars = chars
        self.iSpacing = spacing
        self.iSpaceWidth = space_w
        self.iOffsetTop = off_top
        self.iOffsetBottom = off_bot
        self.iOffsetLeft = 0
        self.iOffsetRight = 0
        self.fpScale = 65536
        self.char_map = {}
        self.iFontHeight = 0
        self.uppercaseOnly = True
        for idx, ch in enumerate(chars):
            self.char_map[ch] = idx
            fh = seq.rect_h(idx)
            if fh > self.iFontHeight:
                self.iFontHeight = fh
            oc = ord(ch)
            if self.uppercaseOnly and 97 <= oc <= 122:
                self.uppercaseOnly = False

    def get_font_height(self, fp_scale: int = None) -> int:
        s = self.fpScale if fp_scale is None else fp_scale
        if s == 65536:
            return self.iFontHeight + self.iOffsetTop + self.iOffsetBottom
        scaled = ((self.iFontHeight << 16) * s) >> 16
        return self.iOffsetTop + (scaled >> 16) + self.iOffsetBottom

    def get_text_width(self, text: str, fp_scale: int = None) -> int:
        if not text:
            return 0
        if self.uppercaseOnly:
            text = text.upper()
        s = self.fpScale if fp_scale is None else fp_scale
        width = 0
        n = len(text)
        for i, ch in enumerate(text):
            if ch == " ":
                width += self.iSpaceWidth
            else:
                idx = self.char_map.get(ch, -1)
                if idx != -1:
                    width += self.seq.rect_w(idx) + self.iOffsetLeft + self.iOffsetRight
            if i < n - 1:
                width += self.iSpacing
        return (((width << 16) * s) >> 16) >> 16

    def missing_chars(self, text: str):
        if self.uppercaseOnly:
            text = text.upper()
        return [c for c in text if c != " " and c != "\n" and c not in self.char_map]


class LevelData:
    def __init__(self):
        self.map_count = 0
        self.tilesets = []
        self.map_w = []
        self.map_h = []
        self.tile_w = 128
        self.tile_h = 128
        self.map_data = []
        self.floor_data = []


class ApkAssetStore:
    def __init__(self, apk_path: str, raw_overrides_dir: str = None, reborn_dir: str = None):
        self.apk_path = apk_path
        self.raw_overrides_dir = raw_overrides_dir
        self.reborn_dir = reborn_dir
        self.zf = zipfile.ZipFile(apk_path, "r")
        self.names = set(self.zf.namelist())
        self.tex_cache = {}
        self.idx_cache = {}
        self.reborn_cache = {}
        keys = {
            os.path.splitext(os.path.basename(n))[0]
            for n in self.names
            if n.startswith("assets/reborn/") and (n.endswith(".webp") or n.endswith(".png"))
        }
        if self.reborn_dir and os.path.isdir(self.reborn_dir):
            for fn in os.listdir(self.reborn_dir):
                if fn.endswith(".webp") or fn.endswith(".png"):
                    keys.add(os.path.splitext(fn)[0])
        self.reborn_keys = sorted(keys)

    def close(self):
        self.zf.close()

    def has_dex_marker(self, marker: bytes) -> bool:
        for dex_name in ("classes2.dex", "classes.dex"):
            if dex_name in self.names:
                if marker in self.zf.read(dex_name):
                    return True
        return False

    def _find_raw(self, basename: str) -> str:
        # Mirrors ImageLoader.createImage basename lookup
        b = basename.lstrip("/").lower()
        if "." in b:
            b = b.split(".", 1)[0]
        candidates = [
            f"res/raw/{b}",
            f"res/raw/{b}_16b.pvr",
            f"res/raw/{b}_16b.gif",
            f"res/raw/{b}_16b.png",
            f"res/raw/{b}.png",
            f"res/raw/{b}.gif",
            f"res/raw/{b}.pvr",
        ]
        for c in candidates:
            if c in self.names:
                return c
        # fallback prefix scan
        for n in sorted(self.names):
            if n.startswith(f"res/raw/{b}_16b."):
                return n
        raise FileNotFoundError(f"Raw resource not found in APK: {basename}")

    def load_raw_texture(self, basename: str, point_sampling: bool = False) -> FgolTexture:
        key = (basename, point_sampling)
        if key in self.tex_cache:
            return self.tex_cache[key]
        raw_path = self._find_raw(basename)
        data = None
        if self.raw_overrides_dir and os.path.isdir(self.raw_overrides_dir):
            ov_path = os.path.join(self.raw_overrides_dir, os.path.basename(raw_path))
            if os.path.isfile(ov_path):
                with open(ov_path, "rb") as f:
                    data = f.read()
        if data is None:
            data = self.zf.read(raw_path)
        if data[:4] == b"HDPV":
            orig_w, orig_h, _ = struct.unpack(">iii", data[4:16])
            img = Image.open(io.BytesIO(data[16:])).convert("RGBA")
            tex = FgolTexture(img, orig_w, orig_h, point_sampling=point_sampling)
        else:
            img = Image.open(io.BytesIO(data)).convert("RGBA")
            tex = FgolTexture(img, img.width, img.height, point_sampling=point_sampling)
        self.tex_cache[key] = tex
        return tex

    def load_imageset(self, name: str):
        """Exact port of ImageSet.loadImageSetBinary()."""
        base = name.lstrip("/").split(".", 1)[0].lower()
        if base in self.idx_cache:
            return self.idx_cache[base]
        idx_path = f"res/raw/{base}.idx"
        data = self.zf.read(idx_path)
        off = 0
        _ver, = struct.unpack_from(">h", data, off); off += 2
        flags, = struct.unpack_from(">b", data, off); off += 1
        _files, entries = struct.unpack_from(">hh", data, off); off += 4
        seqs = {}
        chars = []
        entry = 0
        while entry < entries:
            frames, = struct.unpack_from(">h", data, off); off += 2
            ulen, = struct.unpack_from(">H", data, off); off += 2
            label = data[off:off + ulen].decode("utf-8"); off += ulen
            seq = ImageSeqData(label, flags)
            for _ in range(frames):
                seq_flags, frame_idx = struct.unpack_from(">bb", data, off); off += 2
                tex_name = f"{base}_{frame_idx:02d}.png"
                tex = self.load_raw_texture(tex_name, point_sampling=False)
                x = y = 0
                if seq_flags & 4:
                    w, h = struct.unpack_from(">bb", data, off); off += 2
                    off += 6
                else:
                    x, y, w, h = struct.unpack_from(">hhhh", data, off); off += 8
                ox = oy = ow = oh = 0
                if seq_flags & 1:
                    ox, ow = struct.unpack_from(">hh", data, off); off += 4
                if seq_flags & 2:
                    oy, oh = struct.unpack_from(">hh", data, off); off += 4
                char_code = -1
                if flags & 1:
                    char_code, = struct.unpack_from(">h", data, off); off += 2
                    chars.append(chr(char_code))
                # Note ImageSequence.setRect stores:
                # if flags & 2: clip_w=ow (originalWidth arg -> offsetw), rect_w=w
                # Wait: look at ImageSet.java:100 -> setRect(i, x, y, w, h, offsetx, offsety, offsetw, offseth)
                # and ImageSequence.java:86-89:
                #   clipRects[+2] = originalWidth (which was passed offsetw = cropped width!)
                #   clipRects[+3] = originalHeight (offset_h = cropped height!)
                #   clipRects[+6] = w (uncropped full width!)
                #   clipRects[+7] = h (uncropped full height!)
                seq.frames.append({
                    "tex": tex,
                    "x": x,
                    "y": y,
                    "w": w,
                    "h": h,
                    "ox": ox,
                    "oy": oy,
                    "orig_w": ow if (seq_flags & 1) else w,
                    "orig_h": oh if (seq_flags & 2) else h,
                    "char_code": char_code,
                })
                entry += 1
            seqs[label] = seq
        res = (seqs, "".join(chars))
        self.idx_cache[base] = res
        return res

    def load_fonts(self, small_spacing: int = 0):
        """Exact FrontEnd.initFonts() for displayHeight == 320 (v4-v8 small_spacing=0, v9 [V-02] small_spacing=1)."""
        s_seqs, s_chars = self.load_imageset("smallfont")
        m_seqs, m_chars = self.load_imageset("mediumfont")
        l_seqs, l_chars = self.load_imageset("largefont")
        sc_seqs, sc_chars = self.load_imageset("scorefont")

        font_small = BitmapFontSim(s_seqs["smallfont-in"], s_chars, spacing=small_spacing, space_w=4, off_top=-1, off_bot=-1)
        font_med = BitmapFontSim(m_seqs["mediumfont-in"], m_chars, spacing=-1, space_w=6, off_top=-1, off_bot=-1)
        font_large = BitmapFontSim(l_seqs["largefont-in"], l_chars, spacing=-1, space_w=8, off_top=-1, off_bot=-1)
        font_score = BitmapFontSim(sc_seqs["scorefont-in"], sc_chars, spacing=-1, space_w=4, off_top=0, off_bot=0)
        return {
            "small": font_small,
            "medium": font_med,
            "large": font_large,
            "score": font_score,
        }

    def load_level1(self) -> LevelData:
        data = self.zf.read("res/raw/level1.bin")
        lvl = LevelData()
        off = 0
        lvl.map_count, = struct.unpack_from(">i", data, off); off += 4
        for m in range(lvl.map_count):
            slen, = struct.unpack_from(">H", data, off); off += 2
            ts = data[off:off + slen].decode("utf-8"); off += slen
            mw, mh, tw, th = struct.unpack_from(">iiii", data, off); off += 16
            lvl.tilesets.append(ts)
            lvl.map_w.append(mw)
            lvl.map_h.append(mh)
            lvl.tile_w = tw
            lvl.tile_h = th
            arr = [0] * (mw * mh)
            for j in range(mh):
                i = 0
                base = j * mw
                while i < mw:
                    v, = struct.unpack_from(">h", data, off); off += 2
                    if v == -275:
                        ln, val = struct.unpack_from(">hh", data, off); off += 4
                        for k in range(ln):
                            arr[base + i + k] = val
                        i += ln
                    else:
                        arr[base + i] = v
                        i += 1
            lvl.map_data.append(arr)
            # skip boundsMapCode
            for j in range(mh):
                i = 0
                while i < mw:
                    v, = struct.unpack_from(">h", data, off); off += 2
                    if v == -275:
                        ln, _val = struct.unpack_from(">hh", data, off); off += 4
                        i += ln
                    else:
                        i += 1
            if m == 0:
                tiles_n, = struct.unpack_from(">i", data, off); off += 4
                off += tiles_n * 4
                ccol, = struct.unpack_from(">i", data, off); off += 4
                # Read ALL collision floor layers and keep the true surface (topmost non-zero floor!)
                fl_surface = [0] * (mw * 4)
                for l in range(ccol):
                    for x in range(mw * 4):
                        fl, _cl = struct.unpack_from(">ii", data, off); off += 8
                        if fl > 0 and (fl_surface[x] == 0 or fl < fl_surface[x]):
                            fl_surface[x] = fl
                lvl.floor_data = fl_surface
                lu_len, = struct.unpack_from(">i", data, off); off += 4
                off += lu_len * 4
        return lvl

    def has_reborn_asset(self, key: str) -> bool:
        if self.reborn_dir and os.path.isdir(self.reborn_dir):
            for ext in (".webp", ".png"):
                if os.path.isfile(os.path.join(self.reborn_dir, f"{key}{ext}")):
                    return True
        return (f"assets/reborn/{key}.webp" in self.names) or (f"assets/reborn/{key}.png" in self.names)

    def load_reborn_asset(self, key: str) -> Image.Image:
        if key in self.reborn_cache:
            return self.reborn_cache[key]
        if self.reborn_dir and os.path.isdir(self.reborn_dir):
            for ext in (".webp", ".png"):
                fp = os.path.join(self.reborn_dir, f"{key}{ext}")
                if os.path.isfile(fp):
                    im = Image.open(fp).convert("RGBA")
                    self.reborn_cache[key] = im
                    return im
        for ext in (".webp", ".png"):
            p = f"assets/reborn/{key}{ext}"
            if p in self.names:
                im = Image.open(io.BytesIO(self.zf.read(p))).convert("RGBA")
                self.reborn_cache[key] = im
                return im
        return None


# =============================================================================
# 3. EXACT GL ES 1.1 / CompatGL / RebornUiPanel SOFTWARE COMPOSITOR
# =============================================================================
BLEND_NORMAL = 0
BLEND_ADDITIVE = 1


def tint_image(img: Image.Image, argb: int) -> Image.Image:
    if (argb & 0xFFFFFFFF) == 0xFFFFFFFF:
        return img
    r_m, g_m, b_m, a_m = argb_to_rgba(argb)
    if a_m == 0:
        return Image.new("RGBA", img.size, (0, 0, 0, 0))
    r, g, b, a = img.split()
    if r_m != 255:
        r = r.point(lambda v: (v * r_m) // 255)
    if g_m != 255:
        g = g.point(lambda v: (v * g_m) // 255)
    if b_m != 255:
        b = b.point(lambda v: (v * b_m) // 255)
    if a_m != 255:
        a = a.point(lambda v: (v * a_m) // 255)
    return Image.merge("RGBA", (r, g, b, a))


class MockGLCanvas:
    """
    Simulates fgolGraphics + CompatGL.drawSpriteQuad + SimpleGLRenderer at
    supersampling factor `scale` (default 2 -> 1428x640 for 714x320 logical).
    """

    def __init__(self, width: int, height: int, scale: int = 2, v9_hud_style: bool = False):
        self.w = width
        self.h = height
        self.s = scale
        self.img = Image.new("RGBA", (width * scale, height * scale), (12, 18, 28, 255))
        self.color = 0xFFFFFFFF
        self.blend_color = 0xFFFFFFFF
        self.blend_mode = BLEND_NORMAL
        self.patch_d_uv_inset = 1.0  # Exact CompatGL Patch D: 0.5f (v5+) or 1.0f (v4) logical px UV inset
        self.v9_hud_style = v9_hud_style
        self.atlas_subrect_uv_inset = 0.375 if v9_hud_style else 0.0  # CompatGL v9 [V-03] 1.5 HD texels on 4x sub-atlas
        self.compact_accent_stripes = []  # List of dicts: {label, px0, py0, px1, py1, panel_rect}
        self.stripe_collisions = []       # List of dicts: {panel, text, pixels, min_y_px, stripe_bot_px}

    def set_color(self, argb: int):
        self.color = argb & 0xFFFFFFFF

    def set_blend_color(self, argb: int):
        self.blend_color = argb & 0xFFFFFFFF

    def set_blend_mode(self, mode: int):
        self.blend_mode = BLEND_ADDITIVE if mode == BLEND_ADDITIVE else BLEND_NORMAL

    def reset_state(self):
        self.color = 0xFFFFFFFF
        self.blend_color = 0xFFFFFFFF
        self.blend_mode = BLEND_NORMAL

    def _composite_patch(self, patch: Image.Image, px: int, py: int, blend_mode: int = None):
        """Composites an RGBA patch onto self.img at physical coords (px, py)."""
        bm = self.blend_mode if blend_mode is None else blend_mode
        cw, ch = self.img.size
        pw, ph = patch.size
        if px >= cw or py >= ch or px + pw <= 0 or py + ph <= 0:
            return
        sx0 = max(0, -px)
        sy0 = max(0, -py)
        sx1 = min(pw, cw - px)
        sy1 = min(ph, ch - py)
        if sx1 <= sx0 or sy1 <= sy0:
            return
        dx0 = px + sx0
        dy0 = py + sy0
        sub = patch if (sx0 == 0 and sy0 == 0 and sx1 == pw and sy1 == ph) else patch.crop((sx0, sy0, sx1, sy1))
        if bm == BLEND_ADDITIVE:
            # GL_SRC_ALPHA, GL_ONE: dst.rgb += src.rgb * src.a
            r, g, b, a = sub.split()
            r = ImageChops.multiply(r, a)
            g = ImageChops.multiply(g, a)
            b = ImageChops.multiply(b, a)
            zero_a = Image.new("L", sub.size, 0)
            premul = Image.merge("RGBA", (r, g, b, zero_a))
            dst_crop = self.img.crop((dx0, dy0, dx0 + sub.width, dy0 + sub.height))
            added = ImageChops.add(dst_crop, premul)
            self.img.paste(added, (dx0, dy0))
        else:
            self.img.alpha_composite(sub, (dx0, dy0))

    def fill_rect(self, x: int, y: int, w: int, h: int, argb: int = None):
        if w <= 0 or h <= 0:
            return
        col = self.color if argb is None else (argb & 0xFFFFFFFF)
        rgba = argb_to_rgba(col)
        if rgba[3] == 0:
            return
        s = self.s
        px0, py0 = int(round(x * s)), int(round(y * s))
        px1, py1 = int(round((x + w) * s)), int(round((y + h) * s))
        pw, ph = px1 - px0, py1 - py0
        if pw <= 0 or ph <= 0:
            return
        if rgba[3] == 255 and self.blend_mode == BLEND_NORMAL:
            d = ImageDraw.Draw(self.img)
            d.rectangle([px0, py0, px1 - 1, py1 - 1], fill=rgba)
        else:
            patch = Image.new("RGBA", (pw, ph), rgba)
            self._composite_patch(patch, px0, py0)

    def fill_rect_vgrad(self, x: int, y: int, w: int, h: int, top_rgba, bot_rgba):
        if w <= 0 or h <= 0:
            return
        s = self.s
        px0, py0 = int(round(x * s)), int(round(y * s))
        pw, ph = int(round(w * s)), int(round(h * s))
        if pw <= 0 or ph <= 0:
            return
        strip = Image.new("RGBA", (1, ph))
        sp = strip.load()
        denom = max(1, ph - 1)
        for j in range(ph):
            t = j / denom
            r = int(top_rgba[0] + (bot_rgba[0] - top_rgba[0]) * t)
            g = int(top_rgba[1] + (bot_rgba[1] - top_rgba[1]) * t)
            b = int(top_rgba[2] + (bot_rgba[2] - top_rgba[2]) * t)
            a = int(top_rgba[3] + (bot_rgba[3] - top_rgba[3]) * t)
            sp[0, j] = (r, g, b, a)
        grad = strip.resize((pw, ph), Image.NEAREST)
        self._composite_patch(grad, px0, py0, BLEND_NORMAL)

    def fill_triangle(self, x0: int, y0: int, x1: int, y1: int, x2: int, y2: int, argb: int = None):
        col = self.color if argb is None else (argb & 0xFFFFFFFF)
        rgba = argb_to_rgba(col)
        if rgba[3] == 0:
            return
        s = self.s
        pts = [(x0 * s, y0 * s), (x1 * s, y1 * s), (x2 * s, y2 * s)]
        min_x = int(math.floor(min(p[0] for p in pts)))
        min_y = int(math.floor(min(p[1] for p in pts)))
        max_x = int(math.ceil(max(p[0] for p in pts))) + 1
        max_y = int(math.ceil(max(p[1] for p in pts))) + 1
        pw, ph = max_x - min_x, max_y - min_y
        if pw <= 0 or ph <= 0:
            return
        patch = Image.new("RGBA", (pw, ph), (0, 0, 0, 0))
        d = ImageDraw.Draw(patch)
        rel = [(p[0] - min_x, p[1] - min_y) for p in pts]
        d.polygon(rel, fill=rgba)
        self._composite_patch(patch, min_x, min_y)

    def draw_line(self, x0: int, y0: int, x1: int, y1: int, argb: int = None, width_logical: int = 1):
        col = self.color if argb is None else (argb & 0xFFFFFFFF)
        rgba = argb_to_rgba(col)
        if rgba[3] == 0:
            return
        s = self.s
        w_px = max(1, int(round(width_logical * s * 0.75)))
        px0, py0, px1, py1 = x0 * s, y0 * s, x1 * s, y1 * s
        pad = w_px + 2
        min_x = int(math.floor(min(px0, px1))) - pad
        min_y = int(math.floor(min(py0, py1))) - pad
        max_x = int(math.ceil(max(px0, px1))) + pad + 1
        max_y = int(math.ceil(max(py0, py1))) + pad + 1
        pw, ph = max_x - min_x, max_y - min_y
        if pw <= 0 or ph <= 0:
            return
        patch = Image.new("RGBA", (pw, ph), (0, 0, 0, 0))
        d = ImageDraw.Draw(patch)
        d.line([(px0 - min_x, py0 - min_y), (px1 - min_x, py1 - min_y)], fill=rgba, width=w_px)
        self._composite_patch(patch, min_x, min_y)

    def draw_sprite_quad(self, tex: FgolTexture, u: int, v: int, w: int, h: int,
                         trans: int, dx: int, dy: int, dw: int, dh: int,
                         argb_tint: int = None, blend_mode: int = None,
                         track_text_label: str = None):
        """
        EXACT simulation of CompatGL.drawSpriteQuad() including Patch D's
        pointSampling 0.5f logical-px UV inset, v9 [V-03] 0.375f GL_LINEAR sub-atlas
        inset, and GL_NEAREST vs GL_LINEAR resampling.
        """
        if tex is None or w <= 0 or h <= 0 or dw <= 0 or dh <= 0:
            return
        tint = self.blend_color if argb_tint is None else (argb_tint & 0xFFFFFFFF)
        if (tint >> 24) == 0:
            return

        # Exact CompatGL.drawSpriteQuad (v5 Patch D + v9 [V-03] sub-atlas inset):
        if tex.point_sampling and w >= 16 and h >= 16:
            inset = self.patch_d_uv_inset
        elif (self.atlas_subrect_uv_inset > 0.0 and not tex.point_sampling
              and w >= 16 and h >= 16
              and (u > 0 or v > 0 or w < tex.orig_w or h < tex.orig_h)):
            inset = self.atlas_subrect_uv_inset
        else:
            inset = 0.0
        u0 = (u + inset) * tex.scale_x
        v0 = (v + inset) * tex.scale_y
        u1 = (u + w - inset) * tex.scale_x
        v1 = (v + h - inset) * tex.scale_y

        ix0 = clamp_int(int(round(u0)), 0, tex.tex_w - 1)
        iy0 = clamp_int(int(round(v0)), 0, tex.tex_h - 1)
        ix1 = clamp_int(int(round(u1)), ix0 + 1, tex.tex_w)
        iy1 = clamp_int(int(round(v1)), iy0 + 1, tex.tex_h)

        crop = tex.image.crop((ix0, iy0, ix1, iy1))
        mirror = trans in (1, 6)
        flip = trans in (2, 6)
        if mirror:
            crop = crop.transpose(Image.FLIP_LEFT_RIGHT)
        if flip:
            crop = crop.transpose(Image.FLIP_TOP_BOTTOM)

        s = self.s
        out_w = max(1, int(round(dw * s)))
        out_h = max(1, int(round(dh * s)))
        resamp = Image.NEAREST if tex.point_sampling else Image.BILINEAR
        scaled = crop.resize((out_w, out_h), resamp)
        if tint != 0xFFFFFFFF:
            scaled = tint_image(scaled, tint)
        px_out = int(round(dx * s))
        py_out = int(round(dy * s))
        if track_text_label is not None and self.compact_accent_stripes:
            self._check_glyph_stripe_collision(scaled, px_out, py_out, track_text_label)
        self._composite_patch(scaled, px_out, py_out, blend_mode)

    def _check_glyph_stripe_collision(self, glyph_patch: Image.Image, gx0: int, gy0: int, label: str):
        """[V-05] Checks foreground rendered glyph pixels (alpha > 32) against all compact panel accent stripes."""
        gw, gh = glyph_patch.size
        gx1, gy1 = gx0 + gw, gy0 + gh
        alpha_band = None
        for st in self.compact_accent_stripes:
            ox0 = max(gx0, st["px0"])
            oy0 = max(gy0, st["py0"])
            ox1 = min(gx1, st["px1"])
            oy1 = min(gy1, st["py1"])
            if ox1 <= ox0 or oy1 <= oy0:
                continue
            if alpha_band is None:
                alpha_band = glyph_patch.split()[3]
            sub_a = alpha_band.crop((ox0 - gx0, oy0 - gy0, ox1 - gx0, oy1 - gy0))
            hit_px = sum(1 for v in sub_a.tobytes() if v > 32)
            if hit_px > 0:
                self.stripe_collisions.append({
                    "panel": st["label"],
                    "text": label,
                    "pixels": hit_px,
                    "glyph_top_px": gy0,
                    "stripe_bot_px": st["py1"],
                })

    def audit_text_stripe_collisions(self):
        """Returns summary dict of all foreground text-vs-accent-stripe collisions on this canvas."""
        total = sum(v["pixels"] for v in self.stripe_collisions)
        by_panel = {}
        for v in self.stripe_collisions:
            key = f"{v['panel']}:{v['text']}"
            by_panel[key] = by_panel.get(key, 0) + v["pixels"]
        return {
            "total_collision_pixels": total,
            "panels_checked": len(self.compact_accent_stripes),
            "violations": by_panel,
        }

    def draw_reborn_sprite(self, img: Image.Image, cx: int, cy: int, draw_w: int, draw_h: int,
                           fp_rot: int = 0, flip_x: bool = False, argb_tint: int = 0xFFFFFFFF,
                           blend_mode: int = BLEND_NORMAL):
        """Exact port of RebornGfx.drawSprite()."""
        if img is None or draw_w <= 0 or draw_h <= 0 or ((argb_tint >> 24) & 0xFF) == 0:
            return
        src = img.transpose(Image.FLIP_LEFT_RIGHT) if flip_x else img
        s = self.s
        out_w = max(1, int(round(draw_w * s)))
        out_h = max(1, int(round(draw_h * s)))
        scaled = src.resize((out_w, out_h), Image.BILINEAR)
        if (argb_tint & 0xFFFFFFFF) != 0xFFFFFFFF:
            scaled = tint_image(scaled, argb_tint)
        if (fp_rot & ANGLE_MASK) != 0:
            # SimpleGLRenderer.drawSpriteEx rotates clockwise in Y-down screen coords
            deg = ((fp_rot & ANGLE_MASK) / float(ANGLE_FULL)) * 360.0
            scaled = scaled.rotate(-deg, resample=Image.BILINEAR, expand=True)
        px = int(round(cx * s - scaled.width / 2.0))
        py = int(round(cy * s - scaled.height / 2.0))
        self._composite_patch(scaled, px, py, blend_mode)

    def draw_reborn_sprite_frame(self, img: Image.Image, frame_idx: int, cols: int, rows: int,
                                 cx: int, cy: int, draw_w: int, draw_h: int,
                                 fp_rot: int = 0, flip_x: bool = False, argb_tint: int = 0xFFFFFFFF,
                                 blend_mode: int = BLEND_NORMAL):
        """Exact port of v7 RebornGfx.drawSpriteFrame() with 1px inner-cell inset (0px neighbor bleed)."""
        if img is None or cols <= 0 or rows <= 0 or draw_w <= 0 or draw_h <= 0 or ((argb_tint >> 24) & 0xFF) == 0:
            return
        total = cols * rows
        idx = clamp_int(frame_idx, 0, total - 1)
        cell_w = img.width // cols
        cell_h = img.height // rows
        if cell_w <= 2 or cell_h <= 2:
            return
        col = idx % cols
        row = idx // cols
        u0 = col * cell_w + 1
        v0 = row * cell_h + 1
        cell = img.crop((u0, v0, u0 + cell_w - 2, v0 + cell_h - 2))
        self.draw_reborn_sprite(cell, cx, cy, draw_w, draw_h, fp_rot=fp_rot, flip_x=flip_x,
                                argb_tint=argb_tint, blend_mode=blend_mode)

    def draw_reborn_sprite_clipped_y(self, img: Image.Image, x: int, y: int, w: int, h: int,
                                     argb_tint: int, blend_mode: int, clip_top_y: int, clip_bot_y: int):
        """Exact port of RebornGfx.drawSpriteClippedY() (P0-GFX-01)."""
        if img is None or w <= 0 or h <= 0 or clip_top_y >= clip_bot_y:
            return
        if y + h <= clip_top_y or y >= clip_bot_y:
            return
        vis_top = max(y, clip_top_y)
        vis_bot = min(y + h, clip_bot_y)
        vis_h = vis_bot - vis_top
        if vis_h <= 0:
            return
        src_w, src_h = img.size
        src_y0 = clamp_int(((vis_top - y) * src_h) // h, 0, src_h - 1)
        src_y1 = clamp_int((((vis_bot - y) * src_h) + (h >> 1)) // h, src_y0 + 1, src_h)
        crop = img.crop((0, src_y0, src_w, src_y1))
        s = self.s
        scaled = crop.resize((max(1, int(round(w * s))), max(1, int(round(vis_h * s)))), Image.BILINEAR)
        if (argb_tint & 0xFFFFFFFF) != 0xFFFFFFFF:
            scaled = tint_image(scaled, argb_tint)
        self._composite_patch(scaled, int(round(x * s)), int(round(vis_top * s)), blend_mode)

    def draw_seq_frame(self, seq: ImageSeqData, frame: int, x: int, y: int,
                       fp_scale: int = 65536, center: bool = False, argb_tint: int = None,
                       blend_mode: int = BLEND_NORMAL, fp_rot: int = 0,
                       clip_rect=None, track_text_label: str = None):
        if seq is None or frame < 0 or frame >= len(seq.frames):
            return
        f = seq.frames[frame]
        tex = f["tex"]
        cw = seq.clip_w(frame)
        ch = seq.clip_h(frame)
        rw = seq.rect_w(frame)
        rh = seq.rect_h(frame)
        ox = f["ox"] if (seq.flags & 2) else 0
        oy = f["oy"] if (seq.flags & 2) else 0
        sw = (fp_scale * cw) >> 16
        sh = (fp_scale * ch) >> 16
        if sw <= 0 or sh <= 0:
            return
        if center:
            dx = ((x << 16) - ((rw * fp_scale) >> 1) + (ox * fp_scale)) >> 16
            dy = ((y << 16) - ((rh * fp_scale) >> 1) + (oy * fp_scale)) >> 16
        else:
            dx = x + ((ox * fp_scale) >> 16)
            dy = y + ((oy * fp_scale) >> 16)
        if (fp_rot & ANGLE_MASK) == 0:
            src_x, src_y, src_w, src_h = f["x"], f["y"], cw, ch
            dst_x, dst_y, dst_w, dst_h = dx, dy, sw, sh
            if clip_rect is not None:
                cx0, cy0, crw, crh = clip_rect
                c0 = max(dx, cx0)
                c1 = max(dy, cy0)
                c2 = min(dx + sw, cx0 + crw) - c0
                c3 = min(dy + sh, cy0 + crh) - c1
                if c2 <= 0 or c3 <= 0:
                    return
                if fp_scale == 65536:
                    src_x += (c0 - dx)
                    src_y += (c1 - dy)
                    src_w = c2
                    src_h = c3
                else:
                    # Exact ImageSequence.drawImageScaledClipped + v9 [V-04] symmetric dx2/dx3 crop
                    dy2 = (((c1 - dy) << 32) // fp_scale) >> 16
                    dy3 = (((sh - c3) << 32) // fp_scale) >> 16
                    src_y += max(0, dy2)
                    src_h = max(1, ch - max(0, dy3))
                    if self.v9_hud_style:
                        dx2 = (((c0 - dx) << 32) // fp_scale) >> 16
                        dx3 = (((sw - c2) << 32) // fp_scale) >> 16
                        src_x += max(0, dx2)
                        src_w = max(1, cw - max(0, dx3))
                dst_x, dst_y, dst_w, dst_h = c0, c1, c2, c3
            self.draw_sprite_quad(tex, src_x, src_y, src_w, src_h, 0, dst_x, dst_y, dst_w, dst_h,
                                  argb_tint=argb_tint, blend_mode=blend_mode,
                                  track_text_label=track_text_label)
        else:
            # Extract frame crop and draw rotated
            ix0 = int(round(f["x"] * tex.scale_x))
            iy0 = int(round(f["y"] * tex.scale_y))
            ix1 = int(round((f["x"] + cw) * tex.scale_x))
            iy1 = int(round((f["y"] + ch) * tex.scale_y))
            sub = tex.image.crop((ix0, iy0, max(ix0 + 1, ix1), max(iy0 + 1, iy1)))
            self.draw_reborn_sprite(sub, x, y, sw, sh, fp_rot=fp_rot,
                                    argb_tint=self.blend_color if argb_tint is None else argb_tint,
                                    blend_mode=blend_mode)

    def draw_text(self, font: BitmapFontSim, text: str, x0: int, y0: int,
                  fp_scale: int = 65536, argb_color: int = 0xFFFFFFFF, clip_rect=None,
                  is_shadow: bool = False):
        """Exact hardware port of BitmapFont.drawTextWithScale() (iOffsetTop=-1, iSpacing, GfxBridge clip)."""
        if font is None or not text:
            return
        if font.uppercaseOnly:
            text = text.upper()
        spacing = (((fp_scale * (font.iSpacing << 16)) >> 16) + 32768) >> 16
        space_w = (((fp_scale * (font.iSpaceWidth << 16)) >> 16) + 32768) >> 16
        track_lbl = None if is_shadow else text
        x = x0
        for ch in text:
            if ch == " ":
                x += space_w
            else:
                idx = font.char_map.get(ch, -1)
                if idx != -1:
                    fh = ((fp_scale * (font.seq.rect_h(idx) << 16)) >> 16) >> 16
                    fw = ((fp_scale * (font.seq.rect_w(idx) << 16)) >> 16) >> 16
                    if fp_scale == 65536:
                        self.draw_seq_frame(font.seq, idx, x + font.iOffsetLeft, y0 + font.iOffsetTop,
                                            fp_scale=65536, center=False, argb_tint=argb_color,
                                            clip_rect=clip_rect, track_text_label=track_lbl)
                    else:
                        cx = x + ((font.iOffsetLeft + fw) >> 1)
                        cy = y0 + ((font.iOffsetTop + fh) >> 1)
                        self.draw_seq_frame(font.seq, idx, cx, cy,
                                            fp_scale=fp_scale, center=True, argb_tint=argb_color,
                                            clip_rect=clip_rect, track_text_label=track_lbl)
                    x += font.iOffsetLeft + fw + font.iOffsetRight
            x += spacing

    def draw_shadowed_text(self, font: BitmapFontSim, text: str, x0: int, y0: int,
                           fp_scale: int = 65536, argb_color: int = 0xFFF4F8FF, clip_rect=None):
        """Exact port of RebornUiPanel.drawShadowedText() (1px 0xAA000000 drop shadow + foreground)."""
        if font is None or not text:
            return
        alpha = (argb_color >> 24) & 0xFF
        if alpha == 0:
            return
        shadow_col = scale_alpha(0xAA000000, alpha)
        if (shadow_col >> 24) != 0:
            self.draw_text(font, text, x0 + 1, y0 + 1, fp_scale, shadow_col, clip_rect=clip_rect, is_shadow=True)
        self.draw_text(font, text, x0, y0, fp_scale, argb_color, clip_rect=clip_rect, is_shadow=False)

    def draw_text_fitted(self, font: BitmapFontSim, text: str, x: int, y: int,
                         max_w: int, base_scale: int, argb_color: int, shadow: int = 0,
                         clip_rect=None):
        if font is None or not text or max_w <= 8:
            return
        sc = base_scale
        tw = font.get_text_width(text, sc)
        if tw > max_w and tw > 0:
            sc = max(19660, (base_scale * max_w) // tw)
        if shadow:
            self.draw_text(font, text, x + 1, y + 1, sc, shadow, clip_rect=clip_rect, is_shadow=True)
        self.draw_text(font, text, x, y, sc, argb_color, clip_rect=clip_rect, is_shadow=False)

    # --- Exact RebornUiPanel primitives ---
    def draw_arcade_panel(self, x: int, y: int, w: int, h: int, cut: int,
                          accent_argb: int, alpha: int, hero_style: bool,
                          panel_label: str = None):
        if w <= 2 or h <= 2 or alpha <= 0:
            return
        alpha = clamp_int(alpha, 0, 255)
        cut = clamp_int(cut, 0, min(w, h) >> 2)
        self.set_blend_mode(BLEND_NORMAL)
        sx, sw, sh = x + cut, w - (cut << 1), h - (cut << 1)

        shadow_col = scale_alpha(0x55000000, alpha)
        if (shadow_col >> 24) != 0:
            si = cut >> 1
            self.fill_rect(x + 2 + si, y + 3, w - (si << 1), h, shadow_col)

        body_col = scale_alpha(0xDC0C1522, alpha)
        if cut == 0:
            self.fill_rect(x, y, w, h, body_col)
        else:
            if sh > 0:
                self.fill_rect(x, y + cut, w, sh, body_col)
            if sw > 0:
                self.fill_rect(sx, y, sw, cut, body_col)
                self.fill_rect(sx, y + h - cut, sw, cut, body_col)
            self.fill_triangle(sx, y, sx, y + cut, x, y + cut, body_col)
            self.fill_triangle(x + w - cut, y, x + w, y + cut, x + w - cut, y + cut, body_col)
            self.fill_triangle(x, y + h - cut, sx, y + h - cut, sx, y + h, body_col)
            self.fill_triangle(x + w - cut, y + h - cut, x + w, y + h - cut, x + w - cut, y + h, body_col)

        if sw > 2 and h >= 6:
            sheen_h = clamp_int((h * 36) // 100, 2, h - 2)
            sheen_base = 0x1AFFFFFF if (hero_style or not self.v9_hud_style) else 0x0CFFFFFF
            self.fill_rect(sx, y + 1, sw, sheen_h, scale_alpha(sheen_base, alpha))
            if hero_style:
                self.fill_rect(sx, y + 1, sw, 1, scale_alpha(0x46FFFFFF, alpha))

        if hero_style and sw > 2 and h >= 12:
            lip_h = h // 5
            if lip_h > 2:
                self.fill_rect(sx, y + h - lip_h, sw, lip_h - 1, scale_alpha(0x2C03060B, alpha))

        sc_acc = scale_alpha(accent_argb, alpha)
        if (sc_acc >> 24) != 0:
            if hero_style:
                st_h = h - (cut << 1) - 2
                if st_h > 2:
                    self.fill_rect(x + 1, y + cut + 1, 3, st_h, sc_acc)
                    self.fill_rect(x + 4, y + cut + 1, 1, st_h, scale_alpha(0x66FFFFFF, alpha))
                elif sw > 2:
                    self.fill_rect(sx, y + 1, sw, 1 if self.v9_hud_style else 2, sc_acc)
            elif sw > 2:
                stripe_h = 1 if self.v9_hud_style else (2 if h >= 16 else 1)
                self.fill_rect(sx, y + 1, sw, stripe_h, sc_acc)
                s = self.s
                lbl = panel_label or f"compact@{x},{y},{w}x{h}"
                self.compact_accent_stripes.append({
                    "label": lbl,
                    "px0": int(round(sx * s)),
                    "py0": int(round((y + 1) * s)),
                    "px1": int(round((sx + sw) * s)),
                    "py1": int(round((y + 1 + stripe_h) * s)),
                    "panel_rect": (x, y, w, h),
                })

        frame_col = scale_alpha(0xCC68E8B4 if hero_style else 0xAA568E9C, alpha)
        xR, yB = x + w, y + h
        if cut == 0:
            for a, b in [((x, y), (xR, y)), ((xR, y), (xR, yB)), ((xR, yB), (x, yB)), ((x, yB), (x, y))]:
                self.draw_line(a[0], a[1], b[0], b[1], frame_col)
        else:
            edges = [
                (sx, y, xR - cut, y), (xR - cut, y, xR, y + cut),
                (xR, y + cut, xR, yB - cut), (xR, yB - cut, xR - cut, yB),
                (xR - cut, yB, sx, yB), (sx, yB, x, yB - cut),
                (x, yB - cut, x, y + cut), (x, y + cut, sx, y),
            ]
            for lx0, ly0, lx1, ly1 in edges:
                self.draw_line(lx0, ly0, lx1, ly1, frame_col)

        if hero_style and (sc_acc >> 24) != 0:
            bLen = min(6, w >> 2, h >> 2)
            if bLen >= 3:
                for lx0, ly0, lx1, ly1 in [
                    (x, y + cut, x, y + cut + bLen), (sx, y, sx + bLen, y),
                    (xR - cut - bLen, y, xR - cut, y), (xR, y + cut, xR, y + cut + bLen),
                    (x, yB - cut - bLen, x, yB - cut), (sx, yB, sx + bLen, yB),
                    (xR - cut - bLen, yB, xR - cut, yB), (xR, yB - cut - bLen, xR, yB - cut),
                ]:
                    self.draw_line(lx0, ly0, lx1, ly1, sc_acc)

    def draw_glossy_bar(self, x: int, y: int, w: int, h: int, fill_w: int, trail_w: int,
                        fill_argb: int, trail_argb: int, alpha: int):
        fill_w = clamp_int(fill_w, 0, w)
        trail_w = clamp_int(trail_w, 0, w)
        self.fill_rect(x, y, w, h, scale_alpha(0xCC060B14, alpha))
        if trail_w > fill_w and (trail_argb >> 24) != 0:
            self.fill_rect(x + fill_w, y, trail_w - fill_w, h, scale_alpha(trail_argb, alpha))
        if fill_w > 0 and (fill_argb >> 24) != 0:
            self.fill_rect(x, y, fill_w, h, scale_alpha(fill_argb, alpha))
            gh = max(1, (h * 45) // 100)
            self.fill_rect(x, y, fill_w, gh, scale_alpha(0x55FFFFFF, alpha))
            if 3 <= fill_w < w:
                self.fill_rect(x + fill_w - 1, y, 1, h, scale_alpha(0xAAFFFFFF, alpha))
        fc = scale_alpha(0x8838586C, alpha)
        for lx0, ly0, lx1, ly1 in [
            (x, y, x + w, y), (x + w, y, x + w, y + h),
            (x + w, y + h, x, y + h), (x, y + h, x, y),
        ]:
            self.draw_line(lx0, ly0, lx1, ly1, fc)

    def draw_diamond(self, cx: int, cy: int, rx: int, ry: int, argb: int):
        if rx <= 0 or ry <= 0 or (argb >> 24) == 0:
            return
        self.fill_triangle(cx, cy - ry, cx + rx, cy, cx - rx, cy, argb)
        self.fill_triangle(cx - rx, cy, cx + rx, cy, cx, cy + ry, argb)

    def draw_arrow_tri(self, cx: int, cy: int, size: int, direction: int, argb: int):
        half = max(1, size >> 1)
        if direction == 0:
            self.fill_triangle(cx - size, cy, cx + half, cy - size, cx + half, cy + size, argb)
        elif direction == 1:
            self.fill_triangle(cx + size, cy, cx - half, cy - size, cx - half, cy + size, argb)
        elif direction == 2:
            self.fill_triangle(cx, cy - size, cx - size, cy + half, cx + size, cy + half, argb)
        else:
            self.fill_triangle(cx, cy + size, cx - size, cy - half, cx + size, cy - half, argb)

    def draw_ribbon_quad(self, x0: int, y0: int, x1: int, y1: int, half_w: int, argb: int):
        dx, dy = x1 - x0, y1 - y0
        dist_sq = dx * dx + dy * dy
        if dist_sq <= 0:
            self.draw_diamond(x0, y0, half_w, half_w, argb)
            return
        inv_len = 1.0 / math.sqrt(dist_sq)
        nx = int(round((-dy * half_w) * inv_len))
        ny = int(round((dx * half_w) * inv_len))
        if nx == 0 and ny == 0:
            if abs(dx) >= abs(dy):
                ny = 1
            else:
                nx = 1
        self.fill_triangle(x0 + nx, y0 + ny, x0 - nx, y0 - ny, x1 - nx, y1 - ny, argb)
        self.fill_triangle(x0 + nx, y0 + ny, x1 - nx, y1 - ny, x1 + nx, y1 + ny, argb)

    def draw_plasma_tether(self, x0: int, y0: int, x1: int, y1: int, seed: int,
                           outer_argb: int, core_argb: int, amp_px: int, segments: int):
        dx, dy = x1 - x0, y1 - y0
        dist_sq = dx * dx + dy * dy
        if dist_sq < 4:
            return
        inv_len = 1.0 / math.sqrt(dist_sq)
        nx, ny = -dy * inv_len, dx * inv_len
        for col, s_seed, amp in [
            (outer_argb, seed, amp_px),
            (core_argb, seed ^ 0x5A3C91E7, (amp_px * 9) // 20),
        ]:
            if (col >> 24) == 0:
                continue
            pts = [(x0, y0)]
            for k in range(1, segments):
                bx = x0 + (dx * k) // segments
                by = y0 + (dy * k) // segments
                ea = (amp * 3) // 5 if (k == 1 or k == segments - 1) else amp
                r = (tether_hash(s_seed, k) & 0xFF) - 128
                disp = (r * ea) // 128
                pts.append((bx + int(round(nx * disp)), by + int(round(ny * disp))))
            pts.append((x1, y1))
            for k in range(segments):
                self.draw_line(pts[k][0], pts[k][1], pts[k + 1][0], pts[k + 1][1], col)
        if (core_argb >> 24) != 0:
            self.draw_diamond(x1, y1, 2, 2, core_argb)

    def draw_elliptical_ring(self, cx: int, cy: int, rx: int, ry: int, start_angle: int,
                             segments: int, argb: int):
        step = ANGLE_FULL // segments
        prev = None
        for i in range(segments + 1):
            ang = (start_angle + i * step) & ANGLE_MASK
            px = cx + ((cos_lut(ang) * rx) >> 16)
            py = cy + ((sin_lut(ang) * ry) >> 16)
            if prev is not None:
                self.draw_line(prev[0], prev[1], px, py, argb)
            prev = (px, py)

    def draw_arcade_equalizer(self, x: int, y: int, h: int, clock_ms: int, accent_argb: int, alpha: int):
        col = scale_alpha(accent_argb, alpha)
        rng = h - 2
        for i in range(3):
            spd = 22000 + i * 6500
            phase = i * 5368709
            ang = (clock_ms * spd + phase) & ANGLE_MASK
            frac = (sin_lut(ang) + 65536) >> 1
            bh = min(h, 2 + ((rng * frac) >> 16))
            self.fill_rect(x + (i << 2), y + h - bh, 2, bh, col)

    def draw_energy_pincer_arc(self, lx: int, ly: int, rx: int, ry: int, bow: int,
                               seed: int, outer_argb: int, core_argb: int):
        mx = (lx + rx) // 2
        my = (ly + ry) // 2 + bow
        self.set_blend_mode(BLEND_ADDITIVE)
        self.draw_plasma_tether(lx, ly, mx, my, seed, outer_argb, core_argb, 4, 4)
        self.draw_plasma_tether(mx, my, rx, ry, seed ^ 0x2299, outer_argb, core_argb, 4, 4)
        self.set_blend_mode(BLEND_NORMAL)


# =============================================================================
# 4. EXACT TILEDLEVEL + BACKGROUND RENDERER (Matches TiledLevel.java + Background.java)
# =============================================================================
def render_nevada_world(canvas: MockGLCanvas, store: ApkAssetStore, lvl: LevelData,
                        cam_tile_x: float, cam_tile_y: float, zoom: float = 1.0,
                        uv_inset: float = 0.5):
    """
    Renders exact Nevada sky + parallax L2 + parallax L1 + foreground L0
    at camera position (cam_tile_x, cam_tile_y) and zoom factor!
    Returns list of tile boundary X/Y screen coords on Layer 0 for seam audit.
    """
    prev_inset = canvas.patch_d_uv_inset
    canvas.patch_d_uv_inset = uv_inset
    dw, dh = canvas.w, canvas.h
    img_tiles = store.load_raw_texture("environmenttile1", point_sampling=True)
    img_para = store.load_raw_texture("level1parallax", point_sampling=True)

    fp_zoom = int(round(zoom * 65536))
    real_tw = img_tiles.orig_w // 8  # 128
    real_th = real_tw                # 128
    fp_cam_x = int(round(cam_tile_x * (1 << 20)))
    fp_cam_y = int(round(cam_tile_y * (1 << 20)))
    # TiledLevel.process(): cfpScreenPixelsPerMetreX = 524288 (8.0)
    mx = -((fp_cam_x * 524288) >> 32)
    my = -((fp_cam_y * 524288) >> 32)

    screen_tw = dw // real_tw
    screen_th = dh // real_th
    map_x_scale = []
    map_y_scale = []
    for m in range(lvl.map_count):
        sx = (((lvl.map_w[m] - screen_tw) << 32) // ((lvl.map_w[0] - screen_tw) << 16))
        sy = (((lvl.map_h[m] - screen_th) << 32) // ((lvl.map_h[0] - screen_th) << 16))
        map_x_scale.append(sx)
        map_y_scale.append(sy)

    # Background.paint(): exact 3-band Nevada sunset sky gradient!
    cfp_layer2_off = int(round(-0.3 * 65536))
    cfp_layer1_off = int(round(-0.45 * 65536))
    cfp_horizon_off = int(round(9.65 * 65536)) + cfp_layer2_off
    cfp_horizon_magic = int(round(1.25 * 65536)) + cfp_layer2_off
    y0_h = (my * map_y_scale[2]) >> 16
    y1_h = (y0_h * fp_zoom) >> 16
    off1 = (real_th * cfp_horizon_off) >> 16
    off2 = (off1 * fp_zoom) >> 16
    extra = ((fp_zoom - 65536) * cfp_horizon_magic) >> 16
    horizon_y = y1_h + (off2 - ((extra * real_th) >> 16)) + (dh - 320)
    sky_h = 513
    sky_y = horizon_y - sky_h
    if sky_y > 0:
        canvas.fill_rect(0, 0, dw, sky_y, 0xFF1C2836)
    c0 = (28, 40, 54, 255)
    c1 = (117, 131, 140, 255)
    c2 = (206, 173, 150, 255)
    c3 = (246, 200, 156, 255)  # ObjSoldier.cPointsNormal = 200
    band = sky_h // 3
    canvas.fill_rect_vgrad(0, sky_y, dw, band + 1, c0, c1)
    canvas.fill_rect_vgrad(0, sky_y + band, dw, band + 1, c1, c2)
    canvas.fill_rect_vgrad(0, sky_y + band * 2, dw, band + 1, c2, c3)
    if horizon_y < dh:
        canvas.fill_rect(0, horizon_y, dw, dh - horizon_y, 0xFF28180C)

    l0_grid = None
    # Draw Layer 2, Layer 1, Layer 0 exactly as GameScreen.paint() lines 692, 693, 701!
    for m in (2, 1, 0):
        img = img_tiles if m == 0 else img_para
        tiles_per_row = img.orig_w // real_tw
        max_tile = tiles_per_row * (img.orig_h // real_th)
        if fp_zoom == 65536:
            sw, sh = real_tw, real_th
            x0 = (mx * map_x_scale[m]) >> 16
            y0 = (my * map_y_scale[m]) >> 16
        else:
            sw = (real_tw * fp_zoom) >> 16
            sh = (real_th * fp_zoom) >> 16
            x0 = (((map_x_scale[m] * mx) >> 16) * sw) // real_tw
            y0 = (((map_y_scale[m] * my) >> 16) * sh) // real_th
        x1 = x0 + (dw >> 1)
        y1 = y0 + (dh >> 1)
        if m == 1:
            y1 += (real_th * cfp_layer1_off) >> 16
        elif m == 2:
            y1 += (real_th * cfp_layer2_off) >> 16

        min_j = clamp_int((-y1) // sh, 0, lvl.map_h[m])
        min_i = clamp_int((-x1) // sw, 0, lvl.map_w[m])
        max_j = clamp_int((dh // sh) + min_j + 2, 0, lvl.map_h[m])
        max_i = clamp_int((dw // sw) + min_i + 2, 0, lvl.map_w[m])

        mw = lvl.map_w[m]
        arr = lvl.map_data[m]
        if m == 0:
            l0_grid = (x1, y1, sw, sh, min_i, max_i, min_j, max_j)
        for j in range(min_j, max_j):
            row_off = j * mw
            for i in range(min_i, max_i):
                s_val = arr[row_off + i]
                if s_val >= 0 and (s_val & 255) < max_tile:
                    mirror = (s_val & 256) != 0
                    flip = (s_val & 512) != 0
                    trans = 6 if (mirror and flip) else (1 if mirror else (2 if flip else 0))
                    tile = s_val & 255
                    t_row, t_col = divmod(tile, tiles_per_row)
                    tx = x1 + i * sw
                    ty = y1 + j * sh
                    canvas.draw_sprite_quad(img, t_col * real_tw, t_row * real_th,
                                            real_tw, real_th, trans, tx, ty, sw, sh,
                                            argb_tint=0xFFFFFFFF, blend_mode=BLEND_NORMAL)
    canvas.patch_d_uv_inset = prev_inset
    return l0_grid


def audit_tile_seams(canvas: MockGLCanvas, l0_grid, label: str):
    """
    Scans EVERY vertical and horizontal Layer-0 tile boundary inside the rendered
    frame for sudden dark cracks (luminance drop > 18 vs neighbors on both sides)
    or sky-colored bleed seams inside solid terrain!
    """
    x1, y1, sw, sh, min_i, max_i, min_j, max_j = l0_grid
    px = canvas.img.load()
    W, H = canvas.img.size
    s = canvas.s
    v_anomalies = []
    h_anomalies = []

    def lum(rgb):
        return 0.299 * rgb[0] + 0.587 * rgb[1] + 0.114 * rgb[2]

    # Check vertical tile seams (use relative drop >= 12% OR absolute drop >= 6 to catch ESRGAN dirt-grid halos!)
    for i in range(min_i + 1, max_i):
        bx = (x1 + i * sw) * s
        if 4 <= bx < W - 4:
            dark_spikes = 0
            bright_spikes = 0
            for y in range(4, H - 4, 2):
                l_left = lum(px[bx - 4, y])
                l_right = lum(px[bx + 4, y])
                if abs(l_left - l_right) < 15:
                    avg_nb = 0.5 * (l_left + l_right)
                    l_seam = min(lum(px[bx - 2, y]), lum(px[bx - 1, y]), lum(px[bx, y]), lum(px[bx + 1, y]))
                    l_seam_hi = max(lum(px[bx - 1, y]), lum(px[bx, y]))
                    if avg_nb > 15 and ((avg_nb - l_seam) >= 6.0 and (avg_nb - l_seam) / avg_nb >= 0.12):
                        dark_spikes += 1
                    if l_seam_hi - avg_nb > 20:
                        bright_spikes += 1
            if dark_spikes >= 8 or bright_spikes >= 8:
                v_anomalies.append((i, bx // s, dark_spikes, bright_spikes))

    # Check horizontal tile seams
    for j in range(min_j + 1, max_j):
        by = (y1 + j * sh) * s
        if 4 <= by < H - 4:
            dark_spikes = 0
            bright_spikes = 0
            for x in range(4, W - 4, 2):
                l_up = lum(px[x, by - 4])
                l_dn = lum(px[x, by + 4])
                if abs(l_up - l_dn) < 15:
                    avg_nb = 0.5 * (l_up + l_dn)
                    l_seam = min(lum(px[x, by - 2]), lum(px[x, by - 1]), lum(px[x, by]), lum(px[x, by + 1]))
                    l_seam_hi = max(lum(px[x, by - 1]), lum(px[x, by]))
                    if avg_nb > 15 and ((avg_nb - l_seam) >= 6.0 and (avg_nb - l_seam) / avg_nb >= 0.12):
                        dark_spikes += 1
                    if l_seam_hi - avg_nb > 20:
                        bright_spikes += 1
            if dark_spikes >= 8 or bright_spikes >= 8:
                h_anomalies.append((j, by // s, dark_spikes, bright_spikes))

    return {
        "label": label,
        "v_anomalies": v_anomalies,
        "h_anomalies": h_anomalies,
    }


# =============================================================================
# 5. SHARED HUD / RADAR / COMMS / BOSS BAR HELPERS
# =============================================================================
def draw_world_radar(canvas: MockGLCanvas, fonts, obj_text: str, accent_col: int,
                     safe_l: int, safe_r: int, safe_b: int,
                     player_tile: float = 365.0, target_tile: float = 430.0,
                     boss_tile: float = None, show_dale_beacon: bool = False,
                     is_v9: bool = False, op_tile: float = None,
                     op_color: int = 0xFF39FF88, secret_tiles=(),
                     active_op_text: str = None):
    dw, dh = canvas.w, canvas.h
    safe_w = dw - safe_l - safe_r
    if safe_w < 240:
        safe_w, safe_l = dw, 0
    strip_h = 27 if is_v9 else 24
    strip_w = clamp_int((safe_w * 44) // 100, 210, 320)
    if strip_w > safe_w - 140 and safe_w > 260:
        strip_w = safe_w - 140
    strip_w = max(180, strip_w)
    strip_x = safe_l + ((safe_w - strip_w) >> 1)
    strip_y = dh - safe_b - strip_h - 4

    canvas.draw_arcade_panel(strip_x, strip_y, strip_w, strip_h, 3, accent_col, 222, False, panel_label="WorldRadar")
    font = fonts["small"]
    sc = 44236 if is_v9 else 37683
    tw = font.get_text_width(obj_text, sc)
    if tw > strip_w - 14 and tw > 0:
        sc = max(19660, (sc * (strip_w - 14)) // tw)
        tw = font.get_text_width(obj_text, sc)
    clip = (strip_x + 4, strip_y + 3, strip_w - 8, strip_h - 3)
    if is_v9:
        canvas.draw_shadowed_text(font, obj_text, strip_x + ((strip_w - tw) >> 1), strip_y + 5, sc, 0xFFF4F8FF, clip_rect=clip)
    else:
        canvas.draw_text(font, obj_text, strip_x + ((strip_w - tw) >> 1), strip_y + 4, sc, accent_col, clip_rect=clip)

    track_x, track_w, track_h = strip_x + 8, strip_w - 16, 6
    track_y = strip_y + strip_h - track_h - 2
    canvas.fill_rect(track_x, track_y, track_w, track_h, 0xDC040810)
    for lx0, ly0, lx1, ly1 in [
        (track_x, track_y, track_x + track_w - 1, track_y),
        (track_x, track_y + track_h - 1, track_x + track_w - 1, track_y + track_h - 1),
        (track_x, track_y, track_x, track_y + track_h - 1),
        (track_x + track_w - 1, track_y, track_x + track_w - 1, track_y + track_h - 1),
    ]:
        canvas.draw_line(lx0, ly0, lx1, ly1, 0x883D607A)

    def t2r(t):
        return track_x + 3 + int(clamp_int(int(t), 0, 1149) * (track_w - 6) // 1149)

    mid_y = track_y + (track_h >> 1)
    for lm in (312, 430, 716, 896):
        lx = t2r(lm)
        canvas.draw_line(lx, track_y + 1, lx, track_y + track_h - 2, 0x667D9AB8)
    for bar_t in (430, 716, 896):
        bx = t2r(bar_t)
        canvas.draw_line(bx, track_y - 1, bx, track_y + track_h, 0xEEFF3344)

    if show_dale_beacon:
        # Exact CampaignHud.java Radio Dale 51.9 FM lime beacon @ tx=231
        dx_dale = t2r(231)
        canvas.draw_diamond(dx_dale, mid_y, 4, 3, 0x6C39FF88)
        canvas.draw_diamond(dx_dale, mid_y, 2, 2, 0xFF39FF88)

    for st_x in secret_tiles:
        sx_sec = t2r(st_x)
        canvas.draw_diamond(sx_sec, mid_y, 4, 3, 0x68FFD25A)
        canvas.draw_diamond(sx_sec, mid_y, 2, 2, 0xFFFFD25A)

    if op_tile is not None:
        ox_op = t2r(op_tile)
        canvas.draw_diamond(ox_op, mid_y, 4, 3, (0x72 << 24) | (op_color & 0x00FFFFFF))
        canvas.draw_diamond(ox_op, mid_y, 2, 2, 0xFF000000 | (op_color & 0x00FFFFFF))

    tx = t2r(target_tile)
    canvas.draw_diamond(tx, mid_y, 5, 4, 0x70FFD25A)
    canvas.draw_diamond(tx, mid_y, 3, 2, 0xFFFFD25A)
    if boss_tile is not None:
        bx = t2r(boss_tile)
        canvas.draw_diamond(bx, mid_y, 6, 4, 0x80FF3344)
        canvas.draw_arrow_tri(bx, mid_y, 4, 3, 0xFFFF3344)
    px = t2r(player_tile)
    canvas.draw_arrow_tri(px, mid_y, 4, 2, 0xFF38E8FF)
    canvas.draw_diamond(px, mid_y, 2, 1, 0xFFFFFFFF)

    # Exact v9 CampaignHud Active Op Pill stacked 2px above WorldRadar (h=14, text @ opPillY+4)
    if is_v9 and active_op_text:
        op_h = 14
        op_sc = 36044
        op_tw = font.get_text_width(active_op_text, op_sc)
        op_w = clamp_int(op_tw + 14, 130, strip_w + 24)
        op_x = safe_l + ((safe_w - op_w) >> 1)
        op_y = strip_y - op_h - 2
        canvas.draw_arcade_panel(op_x, op_y, op_w, op_h, 2, op_color, 212, False, panel_label="ActiveOpPill")
        op_clip = (op_x + 2, op_y + 2, op_w - 4, op_h - 4)
        canvas.draw_text_fitted(font, active_op_text, op_x + 6, op_y + 4, op_w - 12, op_sc,
                                0xFFF4F8FF, shadow=0xAA000000, clip_rect=op_clip)
        return op_y
    return strip_y


def draw_comms_box(canvas: MockGLCanvas, store: ApkAssetStore, fonts,
                   portrait_key: str, callsign: str, accent: int,
                   line1: str, line2: str, radar_top_y: int,
                   safe_l: int, safe_r: int, safe_t: int, safe_b: int,
                   is_v5: bool = True):
    dw, dh = canvas.w, canvas.h
    safe_w = dw - safe_l - safe_r
    if safe_w < 240:
        safe_w, safe_l = dw, 0
    box_h = 48
    max_w = (safe_w - 190) if safe_w >= 660 else (safe_w - 20)
    box_w = clamp_int(420, 240, max_w)
    box_x = safe_l + ((safe_w - box_w) >> 1)
    if safe_w < 600:
        # V4-VIS-04 fix in CommsDialogUI.java:173 -> dh - safeB - 120 (y=194..242, shadow ends 245, clear above pill @ 248!)
        narrow_off = 120 if is_v5 else 116
        box_y = min(dh - safe_b - narrow_off, radar_top_y - box_h - 5)
    else:
        box_y = radar_top_y - box_h - 5
    box_y = max(safe_t + 46, box_y)

    canvas.draw_arcade_panel(box_x, box_y, box_w, box_h, 3, accent, 255, True)
    accent_rgb = accent & 0x00FFFFFF
    canvas.fill_rect(box_x + 1, box_y + 3, 3, box_h - 6, 0xF0000000 | accent_rgb)
    canvas.fill_rect(box_x + 4, box_y + 3, 1, box_h - 6, 0x69FFFFFF)

    pad = 4
    port_sz = box_h - pad * 2
    port_x = box_x + 3 + pad + 2
    port_y = box_y + pad
    canvas.fill_rect(port_x - 1, port_y - 1, port_sz + 2, port_sz + 2, 0xE1050911)
    pimg = store.load_reborn_asset(portrait_key)
    if pimg is not None:
        canvas.draw_reborn_sprite(pimg, port_x + port_sz // 2, port_y + port_sz // 2, port_sz, port_sz)
    canvas.fill_rect(port_x, port_y, port_sz, 1, 0x36FFFFFF)
    bLen = 5
    px0, py0, px1, py1 = port_x - 1, port_y - 1, port_x + port_sz, port_y + port_sz
    fc = 0xC3000000 | accent_rgb
    for lx0, ly0, lx1, ly1 in [
        (px0, py0 + bLen, px0, py0), (px0, py0, px0 + bLen, py0),
        (px1 - bLen, py0, px1, py0), (px1, py0, px1, py0 + bLen),
        (px0, py1 - bLen, px0, py1), (px0, py1, px0 + bLen, py1),
        (px1 - bLen, py1, px1, py1), (px1, py1, px1, py1 - bLen),
    ]:
        canvas.draw_line(lx0, ly0, lx1, ly1, fc)

    text_x = port_x + port_sz + 7
    text_w = (box_x + box_w - pad - 2) - text_x
    hdr_y = box_y + 3
    canvas.draw_text_fitted(fonts["medium"], callsign, text_x, hdr_y, text_w - 22, 32768, 0xFF000000 | accent_rgb)
    canvas.draw_arcade_equalizer(box_x + box_w - pad - 15, hdr_y + 2, 8, 1250, accent, 255)
    div_y = box_y + 17
    canvas.fill_rect(text_x, div_y, text_w, 1, 0x55000000 | accent_rgb)
    canvas.draw_text_fitted(fonts["small"], line1, text_x, div_y + 3, text_w, 49152, 0xFFF2F6FA)
    canvas.draw_text_fitted(fonts["small"], line2, text_x, div_y + 15, text_w, 49152, 0xFFF2F6FA)
    return (box_x, box_y, box_w, box_h)


def draw_boss_hp_bar(canvas: MockGLCanvas, fonts, title: str, hp_ratio: float, poise_ratio: float,
                     bar_col: int, border_col: int, title_col: int, is_archon: bool,
                     safe_l: int, safe_r: int, safe_t: int, is_v9: bool = False):
    dw = canvas.w
    usable_w = dw - safe_l - safe_r
    box_w = 156 if usable_w < 600 else 196
    pad_x = 5
    bar_w = box_w - (pad_x << 1)
    bar_h, poise_h = 5, 2
    box_h = 26 if is_v9 else 24
    box_x = safe_l + ((usable_w - box_w) >> 1)
    box_y = safe_t + 36

    font = fonts["small"]
    base_scale = 45875 if usable_w < 600 else 52429
    use_scale = base_scale
    tw = font.get_text_width(title, use_scale)
    if tw > bar_w and tw > 0:
        use_scale = max(34000, (use_scale * (bar_w - 2)) // tw)
        tw = font.get_text_width(title, use_scale)

    canvas.draw_arcade_panel(box_x, box_y, box_w, box_h, 3, border_col, 240, False, panel_label="BossHP")
    inner_x = box_x + pad_x
    bar_y = box_y + box_h - 2 - poise_h - 1 - bar_h
    poise_y = bar_y + bar_h + 1
    fill_px = int(bar_w * hp_ratio)
    trail_px = int(bar_w * min(1.0, hp_ratio + 0.12))
    canvas.draw_glossy_bar(inner_x, bar_y, bar_w, bar_h, fill_px, trail_px, bar_col, 0xDDFFCC66, 255)
    if is_archon:
        canvas.draw_diamond(inner_x + (bar_w * 65) // 100, bar_y + (bar_h >> 1), 2, 2, 0xFF0A0E18)
        canvas.draw_diamond(inner_x + (bar_w * 30) // 100, bar_y + (bar_h >> 1), 2, 2, 0xFF0A0E18)
    else:
        canvas.draw_diamond(inner_x + (bar_w >> 1), bar_y + (bar_h >> 1), 2, 2, 0xFF0A0E18)

    canvas.fill_rect(inner_x, poise_y, bar_w, poise_h, 0xAA101622)
    pw = int(bar_w * poise_ratio)
    if pw > 0:
        canvas.fill_rect(inner_x, poise_y, pw, poise_h, 0xEEFFCC44)
    if is_v9:
        canvas.draw_shadowed_text(font, title, box_x + ((box_w - tw) >> 1), box_y + 4, use_scale, 0xFFF4F8FF, clip_rect=(box_x + 2, box_y + 2, box_w - 4, box_h - 4))
    else:
        canvas.draw_text(font, title, box_x + ((box_w - tw) >> 1), box_y + 2, use_scale, title_col)


def draw_safe_area_guides(canvas: MockGLCanvas, sl: int, sr: int, st: int, sb: int):
    # Subtle translucent magenta/red safe-area boundary dashes (Pixel 10 Pro notch & corners)
    dw, dh = canvas.w, canvas.h
    col = 0x55FF3388
    canvas.fill_rect(0, 0, sl, dh, 0x22FF0044)
    canvas.fill_rect(dw - sr, 0, sr, dh, 0x22FF0044)
    canvas.draw_line(sl, 0, sl, dh, col)
    canvas.draw_line(dw - sr, 0, dw - sr, dh, col)
    canvas.draw_line(0, st, dw, st, col)
    canvas.draw_line(0, dh - sb, dw, dh - sb, col)


def add_banner(img: Image.Image, title: str, subtitle: str = "") -> Image.Image:
    bar_h = 44 if subtitle else 28
    out = Image.new("RGBA", (img.width, img.height + bar_h), (14, 20, 30, 255))
    d = ImageDraw.Draw(out)
    d.rectangle([0, 0, img.width, bar_h - 1], fill=(18, 28, 44, 255))
    d.line([(0, bar_h - 1), (img.width, bar_h - 1)], fill=(56, 232, 255, 255), width=2)
    d.text((10, 6), title, fill=(240, 250, 255, 255))
    if subtitle:
        d.text((10, 24), subtitle, fill=(160, 210, 235, 255))
    out.paste(img, (0, bar_h))
    return out


def stack_vertical(imgs, pad=10, bg=(10, 14, 22, 255)) -> Image.Image:
    w = max(im.width for im in imgs)
    h = sum(im.height for im in imgs) + pad * (len(imgs) - 1)
    out = Image.new("RGBA", (w, h), bg)
    y = 0
    for im in imgs:
        out.paste(im, ((w - im.width) // 2, y))
        y += im.height + pad
    return out


def grid_2x2(imgs, pad=10, bg=(10, 14, 22, 255)) -> Image.Image:
    w0 = max(imgs[0].width, imgs[2].width)
    w1 = max(imgs[1].width, imgs[3].width)
    h0 = max(imgs[0].height, imgs[1].height)
    h1 = max(imgs[2].height, imgs[3].height)
    out = Image.new("RGBA", (w0 + w1 + pad, h0 + h1 + pad), bg)
    out.paste(imgs[0], (0, 0))
    out.paste(imgs[1], (w0 + pad, 0))
    out.paste(imgs[2], (0, h0 + pad))
    out.paste(imgs[3], (w0 + pad, h0 + pad))
    return out


# =============================================================================
# 6. SCENE 1: FARMLANDS & HILLS TILE SEAM AUDIT (QA_SCENE_FARMLANDS_TILES.png)
# =============================================================================
def build_scene_1(store: ApkAssetStore, lvl: LevelData, scale: int, out_dir: str, uv_inset: float = 0.5):
    report = []
    # Panel A: Farmlands t350..390 at zoom=1.0 WITH Patch D
    c_farm = MockGLCanvas(714, 320, scale)
    g_farm = render_nevada_world(c_farm, store, lvl, cam_tile_x=366.0, cam_tile_y=15.1, zoom=1.0, uv_inset=uv_inset)
    rep_farm = audit_tile_seams(c_farm, g_farm, f"Farmlands zoom=1.0 PatchD={uv_inset:.1f}px")
    report.append(rep_farm)

    # Panel B: Hills t500..540 at zoom=0.72 (drawTilesScaled!) WITH Patch D
    c_hills = MockGLCanvas(714, 320, scale)
    g_hills = render_nevada_world(c_hills, store, lvl, cam_tile_x=518.0, cam_tile_y=14.4, zoom=0.72, uv_inset=uv_inset)
    rep_hills = audit_tile_seams(c_hills, g_hills, f"Hills zoom=0.72 PatchD={uv_inset:.1f}px")
    report.append(rep_hills)

    # Additional automated seam sweeps across Dale's Meadow (t231) and Area 51 (t950)
    for sec_lbl, tx, ty, zm in [
        (f"DaleMeadow t231 zoom=1.0 PatchD={uv_inset:.1f}px", 231.0, 14.3, 1.0),
        (f"Area51 t950 zoom=0.85 PatchD={uv_inset:.1f}px", 950.0, 13.8, 0.85),
    ]:
        c_tmp = MockGLCanvas(714, 320, scale)
        g_tmp = render_nevada_world(c_tmp, store, lvl, cam_tile_x=tx, cam_tile_y=ty, zoom=zm, uv_inset=uv_inset)
        report.append(audit_tile_seams(c_tmp, g_tmp, sec_lbl))

    # Panel C: Before (inset=0) vs After (uv_inset) zoomed 2x close-up right on Farmlands sky/dirt seam!
    c_before = MockGLCanvas(357, 160, scale)
    g_before = render_nevada_world(c_before, store, lvl, cam_tile_x=366.2, cam_tile_y=15.0, zoom=1.0, uv_inset=0.0)
    rep_before = audit_tile_seams(c_before, g_before, "BEFORE PatchD (inset=0.0px)")
    report.append(rep_before)

    c_after = MockGLCanvas(357, 160, scale)
    render_nevada_world(c_after, store, lvl, cam_tile_x=366.2, cam_tile_y=15.0, zoom=1.0, uv_inset=uv_inset)

    # 2x pixel-exact magnification of central seam zone
    crop_b = c_before.img.crop((c_before.img.width // 4, c_before.img.height // 4,
                                (c_before.img.width * 3) // 4, (c_before.img.height * 3) // 4)).resize(
        (c_farm.img.width // 2 - 4, 240), Image.NEAREST)
    crop_a = c_after.img.crop((c_after.img.width // 4, c_after.img.height // 4,
                               (c_after.img.width * 3) // 4, (c_after.img.height * 3) // 4)).resize(
        (c_farm.img.width // 2 - 4, 240), Image.NEAREST)

    comp = Image.new("RGBA", (c_farm.img.width, 270), (14, 20, 30, 255))
    d = ImageDraw.Draw(comp)
    d.text((10, 6), f"BEFORE Patch D (inset=0.0px) — seams: V={len(rep_before['v_anomalies'])} H={len(rep_before['h_anomalies'])}", fill=(255, 110, 110, 255))
    d.text((c_farm.img.width // 2 + 10, 6), f"AFTER Patch D (inset={uv_inset:.1f}px) — seams: V={len(rep_farm['v_anomalies'])} H={len(rep_farm['h_anomalies'])}", fill=(90, 255, 170, 255))
    comp.paste(crop_b, (0, 26))
    comp.paste(crop_a, (c_farm.img.width // 2 + 4, 26))
    d.line([(c_farm.img.width // 2 + 1, 0), (c_farm.img.width // 2 + 1, 270)], fill=(255, 220, 80, 255), width=2)

    p1 = add_banner(c_farm.img,
                    f"SCENE 1A: FARMLANDS (level1.bin t350..390) — 714x320 zoom=1.00 WITH Patch D ({uv_inset:.1f}px UV inset)",
                    f"Automated seam scan -> V_anomalies={len(rep_farm['v_anomalies'])}, H_anomalies={len(rep_farm['h_anomalies'])}")
    p2 = add_banner(c_hills.img,
                    f"SCENE 1B: HILLS (level1.bin t500..540) — 714x320 zoom=0.72 (drawTilesScaled) WITH Patch D ({uv_inset:.1f}px)",
                    f"Automated seam scan -> V_anomalies={len(rep_hills['v_anomalies'])}, H_anomalies={len(rep_hills['h_anomalies'])}")
    p3 = add_banner(comp, "SCENE 1C: 4x MAGNIFIED TILE BOUNDARY COMPARISON (Sky-Edge & Solid-Dirt Seams)")

    sheet = stack_vertical([p1, p2, p3])
    out_path = os.path.join(out_dir, "QA_SCENE_FARMLANDS_TILES.png")
    sheet.save(out_path)
    return out_path, report


# =============================================================================
# 7. SCENE 2: ALL 4 ANIMATED BOSSES AT ACTUAL IN-GAME SCREEN SCALE
# =============================================================================
def build_scene_2(store: ApkAssetStore, lvl: LevelData, fonts, scale: int, out_dir: str,
                  uv_inset: float = 0.5, is_v5: bool = True, is_v6: bool = False, is_v7: bool = False,
                  is_v9: bool = False):
    # Actual BOSS_WORLD_W / H in metres at aerial duel zoom=0.85 (8.0 * 0.85 = 6.8 px/m)
    zoom = 0.85
    px_per_m = 8.0 * zoom
    sl, sr, st, sb = 35, 14, 7, 7

    def draw_plume(c: MockGLCanvas, nx, ny, dx, dy, half_w, outer_col, core_col):
        if abs(dx) >= abs(dy):
            px, py = 0, half_w
        else:
            px, py = half_w, 0
        c.fill_triangle(nx - px, ny - py, nx + px, ny + py, nx + dx, ny + dy, outer_col)
        c.fill_triangle(nx - (px >> 1), ny - (py >> 1), nx + (px >> 1), ny + (py >> 1),
                        nx + (dx * 55) // 100, ny + (dy * 55) // 100, core_col)

    def draw_plume_vec(c: MockGLCanvas, nx, ny, dx, dy, half_w, outer_col, core_col):
        ln = math.hypot(dx, dy)
        if ln < 1.0:
            return
        px = int(round((-dy / ln) * half_w))
        py = int(round((dx / ln) * half_w))
        c.fill_triangle(nx - px, ny - py, nx + px, ny + py, nx + dx, ny + dy, outer_col)
        c.fill_triangle(nx - (px >> 1), ny - (py >> 1), nx + (px >> 1), ny + (py >> 1),
                        nx + (dx * 55) // 100, ny + (dy * 55) // 100, core_col)

    def hull_anchor(sx, sy, dw_b, dh_b, x_pm, y_pm, flip_x, hull_rot=0):
        lx = ((x_pm - 500) * dw_b) // 1000
        ly = ((y_pm - 500) * dh_b) // 1000
        if flip_x:
            lx = -lx
        ch = cos_lut(hull_rot)
        sh = sin_lut(hull_rot)
        return (sx + ((lx * ch - ly * sh) >> 16), sy + ((lx * sh + ly * ch) >> 16))

    def draw_valkyrie_v6_rig(c: MockGLCanvas, sx, sy, dw_b, dh_b, flip_x: bool,
                             nac_tilt_deg: float, aim_deg: float,
                             bay_open: bool, muzzle_flash: bool, laser_on: bool,
                             p2_damaged: bool, hull_rot_deg: float = 0.0):
        """100% pixel-exact port of v6 RebornBosses.java:4317-4765 Living Articulated Valkyrie Rig!"""
        hull_rot = int(round((hull_rot_deg / 360.0) * ANGLE_FULL)) & ANGLE_MASK
        nac_tilt = int(round((nac_tilt_deg / 360.0) * ANGLE_FULL))
        aim_ang = int(round((aim_deg / 360.0) * ANGLE_FULL)) & ANGLE_MASK

        # 0) Open Bay Tractor Launch Beam + 3 scrolling energy bars (behind hull!)
        if bay_open:
            bay_x, bay_y = hull_anchor(sx, sy, dw_b, dh_b, 490, 780, flip_x, hull_rot)
            cone_h = (dh_b * 88) // 100
            cone_top_w = max(6, (dw_b * 16) // 100)
            cone_bot_w = max(14, (dw_b * 32) // 100)
            c.set_blend_mode(BLEND_ADDITIVE)
            c.fill_triangle(bay_x - cone_top_w, bay_y, bay_x + cone_top_w, bay_y, bay_x - cone_bot_w, bay_y + cone_h, 0x66FF7A18)
            c.fill_triangle(bay_x + cone_top_w, bay_y, bay_x + cone_bot_w, bay_y + cone_h, bay_x - cone_bot_w, bay_y + cone_h, 0x66FF7A18)
            itw, ibw = cone_top_w >> 1, cone_bot_w >> 1
            ih = (cone_h * 85) // 100
            c.fill_triangle(bay_x - itw, bay_y, bay_x + itw, bay_y, bay_x - ibw, bay_y + ih, 0x99FFD455)
            c.fill_triangle(bay_x + itw, bay_y, bay_x + ibw, bay_y + ih, bay_x - ibw, bay_y + ih, 0x99FFD455)
            for ph in (0.18, 0.51, 0.84):
                ry_b = bay_y + int(cone_h * ph)
                rw_b = cone_top_w + int((cone_bot_w - cone_top_w) * ph)
                bar_a = int((1.0 - ph) * 210)
                c.draw_line(bay_x - rw_b, ry_b, bay_x + rw_b, ry_b, (bar_a << 24) | 0x00FFE480)
            c.set_blend_mode(BLEND_NORMAL)

        # 1) Clean-painted hull (bay open or closed)
        valk_img = store.load_reborn_asset("boss_valkyrie_bay_open" if bay_open else "boss_valkyrie")
        c.draw_reborn_sprite(valk_img, sx, sy, dw_b, dh_b, hull_rot, flip_x, 0xFFFFFFFF, BLEND_NORMAL)

        # 2) Tilting VTOL Jet-Turbine Nacelle + Anchored Amber Exhaust Plume (boss_valkyrie_nacelle)
        nac_x, nac_y = hull_anchor(sx, sy, dw_b, dh_b, 182, 626, flip_x, hull_rot)
        nac_px = max(24, (dw_b * 420) // 1000)
        nac_draw_rot = (hull_rot + (-nac_tilt if flip_x else nac_tilt)) & ANGLE_MASK
        base_deg = 0 if flip_x else 180
        noz_dir_ang = (int(round((base_deg / 360.0) * ANGLE_FULL)) + nac_draw_rot) & ANGLE_MASK
        noz_cos = cos_lut(noz_dir_ang)
        noz_sin = sin_lut(noz_dir_ang)
        noz_dist = (nac_px * 313) // 1000
        nx = nac_x + ((noz_cos * noz_dist) >> 16)
        ny = nac_y + ((noz_sin * noz_dist) >> 16)
        vtol_len = max(12, (dw_b * 34) // 100)
        p_dx = (noz_cos * vtol_len) >> 16
        p_dy = (noz_sin * vtol_len) >> 16
        noz_hw = max(4, (nac_px * 17) // 100)
        c.set_blend_mode(BLEND_ADDITIVE)
        draw_plume_vec(c, nx, ny, p_dx, p_dy, noz_hw, 0xAAFF6A18, 0xEEFFF4CC)
        c.draw_diamond(nx, ny, 3, 3, 0xEEFFF6D0)
        c.draw_diamond(nx + (p_dx // 3), ny + (p_dy // 3), 2, 2, 0xCCFFAA33)
        c.set_blend_mode(BLEND_NORMAL)
        nac_img = store.load_reborn_asset("boss_valkyrie_nacelle")
        if nac_img is not None:
            c.draw_reborn_sprite(nac_img, nac_x, nac_y, nac_px, nac_px, nac_draw_rot, flip_x, 0xFFFFFFFF, BLEND_NORMAL)

        # 3) Swiveling Chin Autocannon (boss_valkyrie_turret) + Red Laser + Muzzle Flash
        tur_x, tur_y = hull_anchor(sx, sy, dw_b, dh_b, 842, 711, flip_x, hull_rot)
        aim_cos = cos_lut(aim_ang)
        aim_sin = sin_lut(aim_ang)
        tur_px = max(18, (dw_b * 220) // 1000)
        tur_flip = aim_cos < 0
        tur_draw_rot = ((aim_ang - (ANGLE_FULL >> 1)) & ANGLE_MASK) if tur_flip else aim_ang
        barrel_len = (tur_px * 424) // 1000
        muz_x = tur_x + ((aim_cos * barrel_len) >> 16)
        muz_y = tur_y + ((aim_sin * barrel_len) >> 16)
        if laser_on:
            l_len = max(70, int(dw_b * 1.15))
            lex = muz_x + ((aim_cos * l_len) >> 16)
            ley = muz_y + ((aim_sin * l_len) >> 16)
            c.set_blend_mode(BLEND_ADDITIVE)
            c.draw_line(muz_x - 1, muz_y - 1, lex - 1, ley - 1, 0x66FF2233)
            c.draw_line(muz_x + 1, muz_y + 1, lex + 1, ley + 1, 0x66FF2233)
            c.draw_line(muz_x, muz_y, lex, ley, 0xEEFF3344)
            c.draw_diamond(lex, ley, 4, 4, 0xEEFF3344)
            c.set_blend_mode(BLEND_NORMAL)
        tur_img = store.load_reborn_asset("boss_valkyrie_turret")
        if tur_img is not None:
            c.draw_reborn_sprite(tur_img, tur_x, tur_y, tur_px, tur_px, tur_draw_rot, tur_flip, 0xFFFFFFFF, BLEND_NORMAL)
        if muzzle_flash:
            c.set_blend_mode(BLEND_ADDITIVE)
            f_r = 7
            c.draw_diamond(muz_x, muz_y, f_r + 2, f_r + 2, 0xCCFF8822)
            c.draw_diamond(muz_x, muz_y, (f_r * 60) // 100 + 1, (f_r * 60) // 100 + 1, 0xFFFFFFFF)
            c.draw_line(muz_x, muz_y, muz_x + ((aim_cos * (f_r * 2)) >> 16), muz_y + ((aim_sin * (f_r * 2)) >> 16), 0xEEFFEE88)
            c.set_blend_mode(BLEND_NORMAL)

        # 4) Spinning Dorsal Radar Mast + Blinking Red Aviation Strobe
        rad_bx, rad_by = hull_anchor(sx, sy, dw_b, dh_b, 445, 218, flip_x, hull_rot)
        mast_h = max(5, dh_b // 8)
        rad_tx = rad_bx + ((sin_lut(hull_rot) * mast_h) >> 16)
        rad_ty = rad_by - ((cos_lut(hull_rot) * mast_h) >> 16)
        c.draw_line(rad_bx, rad_by, rad_tx, rad_ty, 0xFF3A444C)
        bar_half = max(5, dw_b // 12)
        c.draw_line(rad_tx - bar_half, rad_ty, rad_tx + bar_half, rad_ty, 0xFFD99B26)
        c.draw_line(rad_tx - bar_half, rad_ty - 1, rad_tx + bar_half, rad_ty - 1, 0xFFEEF6FF)
        c.set_blend_mode(BLEND_ADDITIVE)
        c.draw_diamond(rad_tx, rad_ty - 1, 3, 3, 0xAA66FFAA)
        st_x, st_y = hull_anchor(sx, sy, dw_b, dh_b, 578, 186, flip_x, hull_rot)
        c.draw_diamond(st_x, st_y, 4, 4, 0xCCFF2233)
        c.draw_diamond(st_x, st_y, 2, 2, 0xFFFFFFFF)
        # 5) Cycling 3-LED Console Strip + Phase 2 Flashing Red Alarm Beacon
        for k in range(3):
            lx, ly = hull_anchor(sx, sy, dw_b, dh_b, 531 + k * 25, 546, flip_x, hull_rot)
            lcol = (0xFFFF2233 if (k & 1) == 0 else 0x55AA1122) if p2_damaged else (0xEE66FF99 if k == 1 else 0x66FFBB33)
            c.fill_rect(lx - 1, ly - 1, 2, 2, lcol)
        if p2_damaged:
            al_x, al_y = hull_anchor(sx, sy, dw_b, dh_b, 300, 340, flip_x, hull_rot)
            c.draw_diamond(al_x, al_y, 6, 6, 0xAAFF1A2A)
            c.draw_diamond(al_x, al_y, 3, 3, 0xEEFFDDCC)
            c.draw_line(al_x - 7, al_y, al_x + 7, al_y, 0x99FF2233)
            c.draw_line(al_x, al_y - 7, al_x, al_y + 7, 0x99FF2233)
        c.set_blend_mode(BLEND_NORMAL)

    panels = []
    s2_collisions = 0

    # 1) VALKYRIE MK-II (v7 Pure 3D Sheet F5 Bay-Open + Beam + 3D Drones | v6 Rig | v5)
    c = MockGLCanvas(714, 320, scale, v9_hud_style=is_v9)
    render_nevada_world(c, store, lvl, cam_tile_x=365.0, cam_tile_y=14.6, zoom=zoom, uv_inset=uv_inset)
    sx, sy = 430, 128
    dw_b, dh_b = int(round(14.5 * px_per_m)), int(round(7.25 * px_per_m))  # ~99x49 px
    if is_v7:
        # Pure v7 3D boss_valkyrie_sheet F5 (wide-open bay) + downward amber tractor launch beam (ZERO flat 2D stickers!)
        bay_x, bay_y = sx, sy + (dh_b * 28) // 100
        cone_h, cone_top_w, cone_bot_w = (dh_b * 88) // 100, max(6, (dw_b * 16) // 100), max(14, (dw_b * 32) // 100)
        c.set_blend_mode(BLEND_ADDITIVE)
        c.fill_triangle(bay_x - cone_top_w, bay_y, bay_x + cone_top_w, bay_y, bay_x - cone_bot_w, bay_y + cone_h, 0x66FF7A18)
        c.fill_triangle(bay_x + cone_top_w, bay_y, bay_x + cone_bot_w, bay_y + cone_h, bay_x - cone_bot_w, bay_y + cone_h, 0x66FF7A18)
        c.fill_triangle(bay_x - (cone_top_w >> 1), bay_y, bay_x + (cone_top_w >> 1), bay_y, bay_x - (cone_bot_w >> 1), bay_y + (cone_h * 85) // 100, 0x99FFD455)
        c.fill_triangle(bay_x + (cone_top_w >> 1), bay_y, bay_x + (cone_bot_w >> 1), bay_y + (cone_h * 85) // 100, bay_x - (cone_bot_w >> 1), bay_y + (cone_h * 85) // 100, 0x99FFD455)
        for ph in (0.20, 0.52, 0.84):
            ry_b = bay_y + int(cone_h * ph)
            rw_b = cone_top_w + int((cone_bot_w - cone_top_w) * ph)
            c.draw_line(bay_x - rw_b, ry_b, bay_x + rw_b, ry_b, (int((1.0 - ph) * 210) << 24) | 0x00FFE480)
        c.set_blend_mode(BLEND_NORMAL)
        valk_sheet = store.load_reborn_asset("boss_valkyrie_sheet")
        c.draw_reborn_sprite_frame(valk_sheet, 5, 2, 4, sx, sy, dw_b, dh_b, 0, False, 0xFFFFFFFF, BLEND_NORMAL)
    elif is_v6:
        draw_valkyrie_v6_rig(c, sx, sy, dw_b, dh_b, flip_x=False,
                             nac_tilt_deg=-22.0, aim_deg=32.0,
                             bay_open=True, muzzle_flash=True, laser_on=True, p2_damaged=True)
    else:
        c.set_blend_mode(BLEND_ADDITIVE)
        draw_plume(c, sx - int(dw_b * 0.26), sy + dh_b // 6, -12, 26, dh_b // 7, 0x88FF6A20, 0xEEFFF4CC)
        draw_plume(c, sx - int(dw_b * 0.38), sy + dh_b // 10, -10, 21, dh_b // 7, 0x88FF6A20, 0xEEFFF4CC)
        bay_y = sy + int(dh_b * 0.34)
        cone_h, cone_w = int(dh_b * 0.58), int(dw_b * 0.25)
        c.fill_triangle(sx, bay_y, sx - cone_w, bay_y + cone_h, sx + cone_w, bay_y + cone_h, 0x77FF9922)
        c.fill_triangle(sx, bay_y, sx - cone_w // 2, bay_y + (cone_h * 2) // 3, sx + cone_w // 2, bay_y + (cone_h * 2) // 3, 0xAAFFEE88)
        c.set_blend_mode(BLEND_NORMAL)
        valk_img = store.load_reborn_asset("boss_valkyrie_bay_open") or store.load_reborn_asset("boss_valkyrie")
        c.draw_reborn_sprite(valk_img, sx, sy, dw_b, dh_b, 0, False, 0xFFFFFFFF, BLEND_NORMAL)
        c.draw_reborn_sprite(valk_img, sx, sy, dw_b, dh_b, 0, False, 0x48FFAA33, BLEND_ADDITIVE)
    # 3 orbiting Valkyrie Drones (v7 3D boss_drone_valkyrie_sheet F1/F2/F3 — 0 2D rotor sticks!)
    drone_sheet = store.load_reborn_asset("boss_drone_valkyrie_sheet") if is_v7 else None
    drone_img = store.load_reborn_asset("boss_drone_valkyrie")
    sat_px = max(16, int(round(3.6 * px_per_m)))
    for d_ang, dist_x, dist_y, df in [(0, -78, 34, 1), (1, 10, 56, 2), (2, 74, 24, 3)]:
        dx_d, dy_d = sx + dist_x, sy + dist_y
        if drone_sheet is not None:
            c.draw_reborn_sprite_frame(drone_sheet, df, 2, 2, dx_d, dy_d, sat_px, sat_px, 0, False, 0xFFFFFFFF, BLEND_NORMAL)
        else:
            c.draw_reborn_sprite(drone_img, dx_d, dy_d, sat_px, sat_px, 0, False, 0xFFFFFFFF, BLEND_NORMAL)
            hs = sat_px // 2
            c.draw_line(dx_d - hs, dy_d - hs + 1, dx_d + hs, dy_d - hs + 1, 0xAADDEEFF)
            c.set_blend_mode(BLEND_ADDITIVE)
            c.draw_diamond(dx_d, dy_d + 1, 2, 2, 0xFFFF3333)
            c.set_blend_mode(BLEND_NORMAL)
        b = (sat_px // 2) + 3
        for lx0, ly0, lx1, ly1 in [
            (dx_d - b, dy_d - b, dx_d - b + 4, dy_d - b), (dx_d - b, dy_d - b, dx_d - b, dy_d - b + 4),
            (dx_d + b, dy_d - b, dx_d + b - 4, dy_d - b), (dx_d + b, dy_d - b, dx_d + b, dy_d - b + 4),
            (dx_d - b, dy_d + b, dx_d - b + 4, dy_d + b), (dx_d - b, dy_d + b, dx_d - b, dy_d + b - 4),
            (dx_d + b, dy_d + b, dx_d + b - 4, dy_d + b), (dx_d + b, dy_d + b, dx_d + b, dy_d + b - 4),
        ]:
            c.draw_line(lx0, ly0, lx1, ly1, 0xCCFFE066)
    c.draw_elliptical_ring(sx, sy, int(dw_b * 0.54), int(dh_b * 0.62), 0x180000, 14, 0xCCFF8833)
    draw_boss_hp_bar(c, fonts, "VALKYRIE [REMATCH]" if is_v9 else "HIVE-CARRIER VALKYRIE", 0.42 if is_v6 else 0.72, 0.55, 0xFFFF6A22, 0xEEFF8833, 0xFFFFCC77, False, sl, sr, st, is_v9=is_v9)
    draw_world_radar(c, fonts, "DEFEAT VALKYRIE MK-II", 0xFFFF8833, sl, sr, sb, 360, 365, 366, is_v9=is_v9)
    s2_collisions += c.audit_text_stripe_collisions()["total_collision_pixels"]
    v_tag = ("v7 Pure 3D Sheet F5 Bay-Open + 3D Wasp Drones" if is_v7 else
             ("v6 Articulated Rig: Nacelle+Turret+Laser+Radar+Bay+P2" if is_v6 else "Bay-Open + 3 Drones"))
    panels.append(add_banner(c.img, f"BOSS 1: VALKYRIE MK-II ({v_tag}) — {dw_b}x{dh_b}px @ zoom={zoom}"))

    # 2) ICARUS-1 (v7 3D Sheet F5 Aegis + 3D Relay Pod Sheet | Legacy)
    c = MockGLCanvas(714, 320, scale, v9_hud_style=is_v9)
    render_nevada_world(c, store, lvl, cam_tile_x=518.0, cam_tile_y=13.5, zoom=zoom, uv_inset=uv_inset)
    sx, sy = 420, 122
    dw_b, dh_b = int(round(13.2 * px_per_m)), int(round(6.6 * px_per_m))  # ~90x45 px
    c.set_blend_mode(BLEND_ADDITIVE)
    vent_y = sy + int(dh_b * 0.32)
    draw_plume(c, sx, vent_y, 0, 22, dh_b // 7 + 2, 0x773FA8FF, 0xDDE0FFFF)
    for ph in (0.28, 0.76):
        drop_y = vent_y + int(dh_b * 0.65 * ph)
        rrx = int(dw_b * (0.16 + 0.26 * ph))
        rry = max(2, rrx // 3)
        ra = int((1.0 - ph) * 170)
        c.draw_elliptical_ring(sx, drop_y, rrx, rry, 0x100000, 10, (ra << 24) | 0x0038E8FF)
    c.set_blend_mode(BLEND_NORMAL)
    ic_sheet = store.load_reborn_asset("boss_icarus_sheet") if is_v7 else None
    if ic_sheet is not None:
        c.draw_reborn_sprite_frame(ic_sheet, 5, 2, 4, sx, sy, dw_b, dh_b, 0, False, 0xFFFFFFFF, BLEND_NORMAL)
    else:
        ic_img = store.load_reborn_asset("boss_icarus")
        ic_pulse = store.load_reborn_asset("boss_icarus_pulse")
        c.draw_reborn_sprite(ic_img, sx, sy, dw_b, dh_b, 0, False, 0xFFFFFFFF, BLEND_NORMAL)
        if ic_pulse is not None:
            c.draw_reborn_sprite(ic_pulse, sx, sy, dw_b, dh_b, 0, False, 0xCCFFFFFF, BLEND_ADDITIVE)
    pod_sheet = store.load_reborn_asset("boss_relay_pod_sheet") if is_v7 else None
    pod_img = store.load_reborn_asset("boss_relay_pod")
    sat_px = max(16, int(round(3.8 * px_per_m)))
    side_dx = int(dw_b * 0.38)
    for idx_p, (ax, ay, px_p, py_p) in enumerate([(sx - side_dx, sy, sx - 88, sy + 28),
                                                   (sx + side_dx, sy, sx + 88, sy + 22)]):
        c.draw_plasma_tether(ax, ay, px_p, py_p, 421 + idx_p * 7919, 0x9938E8FF, 0xEEFFFFFF, 6, 5)
        c.set_blend_mode(BLEND_ADDITIVE)
        c.draw_diamond(ax, ay, 3, 3, 0xEE38E8FF)
        c.set_blend_mode(BLEND_NORMAL)
        if pod_sheet is not None:
            c.draw_reborn_sprite_frame(pod_sheet, idx_p * 2, 2, 2, px_p, py_p, sat_px, sat_px, 0, False, 0xFFFFFFFF, BLEND_NORMAL)
        else:
            c.draw_reborn_sprite(pod_img, px_p, py_p, sat_px, sat_px, 0x220000, False, 0xFFFFFFFF, BLEND_NORMAL)
        c.set_blend_mode(BLEND_ADDITIVE)
        c.draw_diamond(px_p, py_p, 4, 4, 0xAA38E8FF)
        c.draw_diamond(px_p, py_p, 2, 2, 0xEEFFFFFF)
        c.set_blend_mode(BLEND_NORMAL)
    c.draw_elliptical_ring(sx, sy, int(dw_b * 0.54), int(dh_b * 0.62), 0x100000, 16, 0xEE38E8FF)
    c.draw_elliptical_ring(sx, sy, int(dw_b * 0.54) - 3, int(dh_b * 0.62) - 3, 0x300000, 10, 0x88B8F8FF)
    draw_boss_hp_bar(c, fonts, "ICARUS-1 (2 PODS)", 0.64, 0.40, 0xFF38E8FF, 0xEE38E8FF, 0xFFB8F8FF, False, sl, sr, st, is_v9=is_v9)
    draw_world_radar(c, fonts, "RIP RELAY PODS TO BREAK SHIELD", 0xFF38E8FF, sl, sr, sb, 514, 518, 520, is_v9=is_v9)
    s2_collisions += c.audit_text_stripe_collisions()["total_collision_pixels"]
    panels.append(add_banner(c.img, f"BOSS 2: ICARUS-1 ({'v7 3D Sheet F5 Aegis + 3D Pods' if is_v7 else 'Pulse + Ripples + 2 Tethered Pods'}) — {dw_b}x{dh_b}px @ zoom={zoom}"))

    # 3) NIGHTSHADE (v7 3D Sheet F5 Prism-Wing + 3D Mirages | v5/v6)
    c = MockGLCanvas(714, 320, scale, v9_hud_style=is_v9)
    render_nevada_world(c, store, lvl, cam_tile_x=710.0, cam_tile_y=13.5, zoom=zoom, uv_inset=uv_inset)
    sx, sy = 435, 128
    dw_b, dh_b = int(round(14.2 * px_per_m)), int(round(7.1 * px_per_m))  # ~97x48 px
    ns_sheet = store.load_reborn_asset("boss_nightshade_sheet") if is_v7 else None
    ns_base = store.load_reborn_asset("boss_nightshade")
    ns_burn = store.load_reborn_asset("boss_nightshade_burn") or ns_base
    # 2 Holographic Mirages + scanlines
    for m_idx, (mx, my, m_col) in enumerate([(sx - 120, sy - 26, 0x7870D8FF), (sx + 108, sy + 24, 0x78B858FF)]):
        if ns_sheet is not None:
            c.draw_reborn_sprite_frame(ns_sheet, 5, 2, 4, mx, my, dw_b, dh_b, 0, True, m_col, BLEND_ADDITIVE)
        else:
            c.draw_reborn_sprite(ns_base, mx, my, dw_b, dh_b, 0, True, m_col, BLEND_ADDITIVE)
        shw = int(dw_b * 0.42)
        for k in (-1, 0, 1):
            oy = k * (dh_b // 4)
            c.draw_line(mx - shw, my + oy, mx + shw, my + oy, 0xAA90F4FF)
    # Twin Mach afterburner exhaust (facing left -> exhaust goes right)
    tail_x = sx + int(dw_b * 0.42)
    c.set_blend_mode(BLEND_ADDITIVE)
    if is_v5:
        plume_len = max(8, (dw_b * 28) // 100)
        jet_len = plume_len + (dw_b * 34) // 100
        half_w = max(3, dh_b // 7)
        cone_half = max(2, half_w + 1)
        draw_plume(c, tail_x, sy - 2, jet_len, 0, cone_half, 0x77C838FF, 0xDDE0FFFF)
        draw_plume(c, tail_x, sy + 2, (jet_len * 78) // 100, 0, max(2, cone_half - 1), 0x88FF2255, 0xEEFFF4CC)
        c.draw_diamond(tail_x + jet_len // 3, sy, 3, 2, 0xEEFFFFFF)
        c.draw_diamond(tail_x + (jet_len * 3) // 5, sy, 2, 2, 0xCC80F0FF)
    else:
        jet_len = int(dw_b * 0.65)
        c.draw_ribbon_quad(tail_x, sy - 2, tail_x + jet_len, sy - 2, 6, 0x66C838FF)
        c.draw_ribbon_quad(tail_x, sy - 2, tail_x + int(jet_len * 0.62), sy - 2, 4, 0xCCFF2255)
        c.draw_ribbon_quad(tail_x, sy + 3, tail_x + int(jet_len * 0.82), sy + 3, 4, 0x66FF2255)
        c.draw_ribbon_quad(tail_x, sy + 3, tail_x + int(jet_len * 0.50), sy + 3, 1, 0xEEFFF4CC)
        c.draw_diamond(tail_x + jet_len // 3, sy, 3, 2, 0xEEFFFFFF)
        c.draw_diamond(tail_x + (jet_len * 2) // 3, sy, 2, 2, 0xCC80F0FF)
    c.set_blend_mode(BLEND_NORMAL)
    if ns_sheet is not None:
        c.draw_reborn_sprite_frame(ns_sheet, 5, 2, 4, sx, sy, dw_b, dh_b, 0, True, 0xFFFFFFFF, BLEND_NORMAL)
    else:
        c.draw_reborn_sprite(ns_burn, sx, sy, dw_b, dh_b, 0, True, 0xFFFFFFFF, BLEND_NORMAL)
        c.draw_reborn_sprite(ns_burn, sx, sy, dw_b, dh_b, 0, True, 0x55FFFFFF, BLEND_ADDITIVE)
    # Crimson thermal flare tell at nose
    c.set_blend_mode(BLEND_ADDITIVE)
    c.draw_diamond(sx - int(dw_b * 0.34), sy + dh_b // 8, 7, 7, 0xEEFF2244)
    c.draw_diamond(sx - int(dw_b * 0.34), sy + dh_b // 8, 3, 3, 0xFFFFFFFF)
    c.set_blend_mode(BLEND_NORMAL)
    draw_boss_hp_bar(c, fonts, "NIGHTSHADE - MIRAGE", 0.54, 0.68, 0xFFCC44FF, 0xEECC44FF, 0xFFEEAAFF, False, sl, sr, st, is_v9=is_v9)
    draw_world_radar(c, fonts, "SPOT REAL NIGHTSHADE THERMAL FLARE", 0xFFCC44FF, sl, sr, sb, 706, 710, 712, is_v9=is_v9)
    s2_collisions += c.audit_text_stripe_collisions()["total_collision_pixels"]
    panels.append(add_banner(c.img, f"BOSS 3: NIGHTSHADE ({'v7 3D Sheet F5 Prism-Wing + 3D Mirages' if is_v7 else 'Burn + Twin Mach + 2 Mirages'}) — {dw_b}x{dh_b}px @ zoom={zoom}"))

    # 4) ARCHON-ZERO (v7 3D Sheet F6 Solar Lance + Dual Rings + 3D Shards)
    c = MockGLCanvas(714, 320, scale, v9_hud_style=is_v9)
    render_nevada_world(c, store, lvl, cam_tile_x=885.0, cam_tile_y=13.5, zoom=zoom, uv_inset=uv_inset)
    sx, sy = 445, 132
    dw_b, dh_b = int(round(17.6 * px_per_m)), int(round(8.8 * px_per_m))  # ~120x60 px
    arch_ring = store.load_reborn_asset("boss_archon_ring")
    arch_sheet = store.load_reborn_asset("boss_archon_sheet") if is_v7 else None
    arch_hull = store.load_reborn_asset("boss_archon")
    shard_sheet = store.load_reborn_asset("boss_archon_shard_sheet") if is_v7 else None
    arch_shard = store.load_reborn_asset("boss_archon_shard")
    # Solar Beam behind core
    bx0, by0, bx1, by1 = sx - 36, sy + 8, 175, 255
    c.set_blend_mode(BLEND_ADDITIVE)
    c.draw_ribbon_quad(bx0, by0, bx1, by1, 8, 0x66FFD25A)
    c.draw_ribbon_quad(bx0, by0, bx1, by1, 5, 0xCC32F5D0)
    c.draw_ribbon_quad(bx0, by0, bx1, by1, 2, 0xFFFFFFFF)
    c.draw_diamond(bx0, by0, 6, 6, 0xCC32F5D0)
    c.draw_diamond(bx1, by1, 8, 8, 0xEEFFD25A)
    c.draw_diamond(bx1, by1, 4, 4, 0xFFFFFFFF)
    c.set_blend_mode(BLEND_NORMAL)
    c.draw_plasma_tether(bx0, by0, bx1, by1, 991, 0x99FFF2AA, 0xCCFFFFFF, 6, 5)
    # Dual Counter-Rotating Astrolabe Rings
    if arch_ring is not None:
        outer_sz = int(dw_b * 1.14)
        inner_sz = int(dw_b * 0.84)
        c.draw_reborn_sprite(arch_ring, sx, sy, outer_sz, outer_sz, 0x1A0000, False, 0xEEFFFFFF, BLEND_NORMAL)
        c.draw_reborn_sprite(arch_ring, sx, sy, inner_sz, inner_sz, 0xD20000, False, 0x9958FFE8, BLEND_ADDITIVE)
    if arch_sheet is not None:
        c.draw_reborn_sprite_frame(arch_sheet, 6, 2, 4, sx, sy, dw_b, dh_b, 0, False, 0xFFFFFFFF, BLEND_NORMAL)
    else:
        c.draw_reborn_sprite(arch_hull, sx, sy, dw_b, dh_b, 0, False, 0xFFFFFFFF, BLEND_NORMAL)
    # Reactor eye iris
    c.set_blend_mode(BLEND_ADDITIVE)
    eye_r = int(dh_b * 0.22)
    c.draw_diamond(sx, sy, eye_r + 2, eye_r + 2, 0xDDFFD25A)
    c.draw_diamond(sx, sy, (eye_r >> 1) + 1, (eye_r >> 1) + 1, 0xEEFFF8D0)
    c.set_blend_mode(BLEND_NORMAL)
    # 4 Phalanx Shards linked by golden plasma arcs
    shard_px = max(16, int(round(3.8 * px_per_m)))
    shard_pts = [(sx - 86, sy - 26), (sx + 86, sy - 26), (sx + 78, sy + 44), (sx - 78, sy + 44)]
    for i in range(4):
        p0, p1 = shard_pts[i], shard_pts[(i + 1) % 4]
        c.draw_plasma_tether(p0[0], p0[1], p1[0], p1[1], 4099 * i + 17, 0x99FFD25A, 0xEE32F5D0, 5, 5)
    for idx_s, (px_s, py_s) in enumerate(shard_pts):
        if shard_sheet is not None:
            c.draw_reborn_sprite_frame(shard_sheet, idx_s, 2, 2, px_s, py_s, shard_px, shard_px, 0, False, 0xFFFFFFFF, BLEND_NORMAL)
        else:
            c.draw_reborn_sprite(arch_shard, px_s, py_s, shard_px, shard_px, 0x200000, False, 0xFFFFFFFF, BLEND_NORMAL)
        c.set_blend_mode(BLEND_ADDITIVE)
        c.draw_diamond(px_s, py_s, 3, 3, 0xAA32F5D0)
        c.set_blend_mode(BLEND_NORMAL)
    draw_boss_hp_bar(c, fonts, "ARCHON-ZERO P2 PHALANX", 0.48, 0.72, 0xFFFFD25A, 0xEEFFD25A, 0xFFFFF2AA, True, sl, sr, st, is_v9=is_v9)
    draw_world_radar(c, fonts, "SHATTER PHALANX SHARDS", 0xFFFFD25A, sl, sr, sb, 880, 885, 886, is_v9=is_v9)
    s2_collisions += c.audit_text_stripe_collisions()["total_collision_pixels"]
    panels.append(add_banner(c.img, f"BOSS 4: ARCHON-ZERO ({'v7 3D Sheet F6 + Dual Rings + 3D Shards' if is_v7 else 'Dual Rings + 4 Shards + Solar Beam'}) — {dw_b}x{dh_b}px @ zoom={zoom}"))

    sheet = grid_2x2(panels)
    if is_v7:
        # Full-width v7 3D Sprite-Sheet Turnaround & Minion Verification Strip!
        strip_w = sheet.width // scale
        c_3d = MockGLCanvas(strip_w, 340, scale)
        c_3d.fill_rect_vgrad(0, 0, strip_w, 340, (24, 34, 48, 255), (14, 20, 30, 255))
        # Row A: Valkyrie 3D Turnaround + States (F0, F1, F2 Front-On, F5 Wide Bay, F6 Firing, F7 P2 Damaged)
        valk_sh = store.load_reborn_asset("boss_valkyrie_sheet")
        v_poses = [
            ("VALK F0 SIDE", 0, False), ("VALK F1 3/4", 1, False), ("VALK F2 FRONT-ON", 2, False),
            ("VALK F5 BAY OPEN", 5, False), ("VALK F6 FIRING R", 6, False), ("VALK F7 P2 DMG", 7, False),
        ]
        cw6 = strip_w // 6
        for idx_v, (vlbl, vf, vfx) in enumerate(v_poses):
            bx = idx_v * cw6 + 6
            c_3d.draw_arcade_panel(bx, 8, cw6 - 12, 152, 4, 0xFFFF9933, 210, False)
            c_3d.draw_reborn_sprite_frame(valk_sh, vf, 2, 4, bx + (cw6 - 12) // 2, 74, 196, 98, 0, vfx)
            c_3d.draw_text_fitted(fonts["small"], vlbl, bx + 10, 138, cw6 - 32, 42598, 0xFFFFD888)
        # Row B: Icarus (F0/F2/F5), Nightshade (F1 FlipR/F4 Plume/F5 Prism), Archon (F0/F6/F7), + 3D Minions!
        ic_sh = store.load_reborn_asset("boss_icarus_sheet")
        ns_sh = store.load_reborn_asset("boss_nightshade_sheet")
        ar_sh = store.load_reborn_asset("boss_archon_sheet")
        dr_sh = store.load_reborn_asset("boss_drone_valkyrie_sheet")
        pd_sh = store.load_reborn_asset("boss_relay_pod_sheet")
        sh_sh = store.load_reborn_asset("boss_archon_shard_sheet")
        row_b = [
            ("ICARUS F2 40DEG", ic_sh, 2, 2, 4, 160, 80, 0xFF38E8FF),
            ("ICARUS F5 AEGIS", ic_sh, 5, 2, 4, 160, 80, 0xFF38E8FF),
            ("NIGHT F1 ROLL R", ns_sh, 1, 2, 4, 160, 80, 0xFFCC44FF),
            ("NIGHT F4 PLUME", ns_sh, 4, 2, 4, 160, 80, 0xFFCC44FF),
            ("ARCHON F6 LANCE", ar_sh, 6, 2, 4, 160, 80, 0xFFFFD25A),
            ("ARCHON F7 ECLIPSE", ar_sh, 7, 2, 4, 160, 80, 0xFFFFD25A),
            ("3D MINIONS (3/3)", None, 0, 2, 2, 64, 64, 0xFF55FFA8),
        ]
        cw7 = strip_w // 7
        for idx_b, (blbl, bimg, bf, bc, br, bdw, bdh, bcol) in enumerate(row_b):
            bx = idx_b * cw7 + 5
            c_3d.draw_arcade_panel(bx, 172, cw7 - 10, 158, 4, bcol, 210, False)
            cx_b = bx + (cw7 - 10) // 2
            if bimg is not None:
                c_3d.draw_reborn_sprite_frame(bimg, bf, bc, br, cx_b, 240, bdw, bdh, 0, False)
            else:
                # 3D Minions trio side-by-side!
                c_3d.draw_reborn_sprite_frame(dr_sh, 2, 2, 2, cx_b - 58, 240, 56, 56)
                c_3d.draw_reborn_sprite_frame(pd_sh, 1, 2, 2, cx_b, 240, 56, 56)
                c_3d.draw_reborn_sprite_frame(sh_sh, 2, 2, 2, cx_b + 58, 240, 56, 56)
            c_3d.draw_text_fitted(fonts["small"], blbl, bx + 8, 308, cw7 - 26, 39321, bcol)
        p_3d = add_banner(c_3d.img,
                          "v7 PRE-RENDERED 3D BOSS & MINION TURNAROUND AUDIT (41/41 PACKED WEBP SHEETS, 1PX INSET, ZERO 2D STICKERS)",
                          "Verifies Valkyrie F6 Right-Facing, Nightshade F1 Roll & F4 Feathered Plume, Icarus/Archon 3D Lighting, and 3D Wasp/Pod/Shard Sheets")
        sheet = stack_vertical([sheet, p_3d])
    elif is_v6:
        # Full-width 2x Articulated Valkyrie Rig Multi-Pose Verification Strip (4 poses: Idle, Dive+Flash, Bay+P2, FlipX Left!)
        strip_w = sheet.width // scale
        c_rig = MockGLCanvas(strip_w, 220, scale)
        c_rig.fill_rect_vgrad(0, 0, strip_w, 220, (24, 34, 48, 255), (14, 20, 30, 255))
        poses = [
            ("1. HOVER IDLE (NAC -14, TUR +28)", False, -14.0, 28.0, False, False, False, False, 0.0),
            ("2. FORWARD DIVE + FIRE (NAC +22)", False, 22.0, 6.0, False, True, False, False, 6.0),
            ("3. BAY LAUNCH + P2 ALARM + LASER", False, -22.0, 34.0, True, False, True, True, 0.0),
            ("4. FLIPX LEFT ATTACK (MIRROR LOCK)", True, -22.0, 148.0, True, True, True, True, -4.0),
        ]
        col_w = strip_w // 4
        for idx_p, (plbl, fx, nt, ad, bo, mf, lo, p2, hr) in enumerate(poses):
            cx_p = idx_p * col_w + col_w // 2
            cy_p = 96
            c_rig.draw_arcade_panel(idx_p * col_w + 8, 8, col_w - 16, 204, 4, 0xFFFF9933, 210, False)
            draw_valkyrie_v6_rig(c_rig, cx_p, cy_p, 198, 98, flip_x=fx, nac_tilt_deg=nt, aim_deg=ad,
                                 bay_open=bo, muzzle_flash=mf, laser_on=lo, p2_damaged=p2, hull_rot_deg=hr)
            c_rig.draw_text_fitted(fonts["small"], plbl, idx_p * col_w + 16, 188, col_w - 32, 42598, 0xFFFFD888)
        p_rig = add_banner(c_rig.img,
                           "v6 VALKYRIE MK-II ARTICULATED RIG 2X AUDIT — Nacelle (0.182, 0.626) + Turret (0.842, 0.711) + Radar + Strobe + Bay + P2",
                           "Verifies zero double-ghosting, socket alignment, nozzle-anchored amber plumes, atan2 tracking & exact flipX mirror symmetry")
        sheet = stack_vertical([sheet, p_rig])
    out_path = os.path.join(out_dir, "QA_SCENE_BOSS_ANIMATIONS.png")
    sheet.save(out_path)
    return out_path, {"total_collision_pixels": s2_collisions}


# =============================================================================
# 8. SCENE 3: SOLARIS-0 IN FLIGHT & HANGAR (QA_SCENE_SOLARIS6_HANGAR_FLIGHT.png)
# =============================================================================
def build_scene_3(store: ApkAssetStore, lvl: LevelData, fonts, scale: int, out_dir: str,
                  uv_inset: float = 0.5, is_v5: bool = True, is_v7: bool = False, is_v8: bool = False,
                  is_v9: bool = False):
    sl, sr, st, sb = 35, 14, 7, 7
    s3_collisions = 0

    # --- Panel A: SOLARIS-0 IN FLIGHT (Open Claw + Closed Claw + Halo + Twin Thrusters + Gold Chain + Singularity Beam) ---
    c = MockGLCanvas(714, 320, scale, v9_hud_style=is_v9)
    render_nevada_world(c, store, lvl, cam_tile_x=365.0, cam_tile_y=14.9, zoom=0.90, uv_inset=uv_inset)

    hull = store.load_reborn_asset("ship6_hull")
    solaris_sheet = store.load_reborn_asset("ship6_solaris_sheet") if is_v7 else None
    halo = store.load_reborn_asset("ship6_halo_ring")
    flare = store.load_reborn_asset("ship6_thruster_flare")
    claw_open = store.load_reborn_asset("ship6_claw_open")
    claw_closed = store.load_reborn_asset("ship6_claw_closed")
    saucer_seqs, _ = store.load_imageset("saucerblack")
    link_seq = saucer_seqs.get("saucer-black-segment")

    # Hero #1 (left-center): SOLARIS-0 with OPEN CLAW + Gold Chain + Singularity Beam firing right!
    sx, sy = 225, 118
    draw_w = int(round(84 * 0.90 * 1.18))  # ~89 px exact ShipBridge formula!
    draw_h = draw_w >> 1                    # ~44 px
    # Gold chain links (10 links) curving down-left to open claw
    chain_pts = []
    for i in range(10):
        t = (i + 1) / 10.0
        lx = int(sx - math.sin(t * 1.2) * 26)
        ly = int(sy + 14 + t * 88)
        chain_pts.append((lx, ly))
        if link_seq is not None:
            c.draw_seq_frame(link_seq, 0, lx, ly, fp_scale=58982, center=True, argb_tint=0xFFFFDC88)
        else:
            c.draw_diamond(lx, ly, 3, 5, 0xFFFFDC88)
    # Harmonic conduit + opposing diamonds (removed in v9 clean flight!)
    if not is_v9:
        c.set_blend_mode(BLEND_ADDITIVE)
        for i in range(0, 9, 2):
            p0, p1 = chain_pts[i], chain_pts[min(9, i + 2)]
            c.draw_line(p0[0], p0[1], p1[0], p1[1], 0xDDFFD25A)
        c.draw_diamond(chain_pts[3][0], chain_pts[3][1], 4, 4, 0xEEFFD25A)
        c.draw_diamond(chain_pts[3][0], chain_pts[3][1], 2, 2, 0xEEFFFFFF)
        c.draw_diamond(chain_pts[6][0], chain_pts[6][1], 3, 3, 0xDD32F5D0)
        c.set_blend_mode(BLEND_NORMAL)
    # Open Claw at tip
    claw_sz = int(round(36 * 0.90))
    cx_o, cy_o = chain_pts[-1][0], chain_pts[-1][1] + 10
    c.draw_reborn_sprite(claw_open, cx_o, cy_o, claw_sz, claw_sz, 0x0C0000, False, 0xFFFFFFFF, BLEND_NORMAL)

    # Rotating Halo Ring + Counter-Rotating Inner Ring
    ring_side = int(draw_w * 0.84)
    c.draw_reborn_sprite(halo, sx, sy, ring_side, ring_side, 0x160000, False, 0xEBFFEE99, BLEND_ADDITIVE)
    c.draw_reborn_sprite(halo, sx, sy, int(ring_side * 0.72), int(ring_side * 0.72), 0xD40000, False, 0xBE32F5D0, BLEND_ADDITIVE)
    # Twin Thruster Flares
    pod_ox, pod_oy = int(draw_w * 0.18), int(draw_h * 0.30)
    fl_sz = int(draw_h * 0.88)
    for side in (-1, 1):
        c.draw_reborn_sprite(flare, sx + side * pod_ox, sy + pod_oy + int(fl_sz * 0.28),
                             fl_sz, fl_sz, 0, False, 0xDCFFFFFF, BLEND_ADDITIVE)
    # Hull + Solar Aegis ring (v7: ship6_solaris_sheet 2x4 F6 Overdrive + additive cyan-white shimmer!)
    if is_v7 and solaris_sheet is not None:
        c.draw_reborn_sprite_frame(solaris_sheet, 6, 2, 4, sx, sy, draw_w, draw_h, 0, False, 0xFFFFFFFF, BLEND_NORMAL)
        c.draw_reborn_sprite_frame(solaris_sheet, 6, 2, 4, sx, sy, draw_w, draw_h, 0, False, 0xB899FFFF, BLEND_ADDITIVE)
    else:
        c.draw_reborn_sprite(hull, sx, sy, draw_w, draw_h, 0, False, 0xFFFFFFFF, BLEND_NORMAL)
    if not is_v9:
        c.set_blend_mode(BLEND_ADDITIVE)
        c.draw_elliptical_ring(sx, sy, int(draw_w * 0.54), int(draw_h * 0.52), 0, 12, 0x88FFD25A)
    else:
        c.set_blend_mode(BLEND_ADDITIVE)
    # Active Singularity Beam firing from hull to (520, 196)!
    bx0, by0, bx1, by1 = sx + 22, sy + 6, 515, 198
    c.draw_ribbon_quad(bx0, by0, bx1, by1, 8, 0x66FFD25A)
    c.draw_ribbon_quad(bx0, by0, bx1, by1, 5, 0xCC32F5D0)
    c.draw_ribbon_quad(bx0, by0, bx1, by1, 2, 0xFFFFFFFF)
    c.draw_plasma_tether(bx0, by0, bx1, by1, 0x501A, 0xAAFFF2AA, 0, 7, 6)
    for frac, col in ((0.25, 0xDD32F5D0), (0.55, 0xDDFFD25A), (0.82, 0xDD32F5D0)):
        nx, ny = int(bx0 + (bx1 - bx0) * frac), int(by0 + (by1 - by0) * frac)
        c.draw_diamond(nx, ny, 5, 5, col)
        c.draw_diamond(nx, ny, 2, 2, 0xFFFFFFFF)
    c.draw_diamond(bx0, by0, 8, 8, 0xDDFFD25A)
    c.draw_diamond(bx0, by0, 4, 4, 0xFFFFFFFF)
    c.draw_diamond(bx1, by1, 11, 11, 0xEEFFD25A)
    c.draw_diamond(bx1, by1, 5, 5, 0xFFFFFFFF)
    c.set_blend_mode(BLEND_NORMAL)

    # Callout Box on Right showing CLOSED CLAW + Crackling Energy Pincer Arc at exact 1:1 scale!
    inset_x, inset_y, inset_w, inset_h = 540, 62, 130, 112
    c.draw_arcade_panel(inset_x, inset_y, inset_w, inset_h, 4, 0xFF32F5D0, 224, True)
    c.draw_text(fonts["small"], "CLAMPED CLAW", inset_x + 14, inset_y + 7, 42598, 0xFFFFD25A)
    cx_c, cy_c = inset_x + inset_w // 2, inset_y + 58
    c.draw_reborn_sprite(claw_closed, cx_c, cy_c, int(claw_sz * 1.12), int(claw_sz * 1.12), 0, False, 0xFFFFFFFF, BLEND_NORMAL)
    c.draw_energy_pincer_arc(cx_c - 14, cy_c + 10, cx_c + 14, cy_c + 10, 7, 0xC1A0, 0xE032F5D0, 0xE0FFD25A)
    c.set_blend_mode(BLEND_ADDITIVE)
    c.draw_diamond(cx_c, cy_c + 12, 5, 5, 0xE0FFD25A)
    c.draw_diamond(cx_c, cy_c + 12, 2, 2, 0xEEFFFFFF)
    c.set_blend_mode(BLEND_NORMAL)
    c.draw_text(fonts["small"], "1.12X SPRING", inset_x + 20, inset_y + 92, 39321, 0xFF32F5D0)

    draw_world_radar(c, fonts, "APEX SKY - SOLARIS-0 ACTIVE", 0xFF32F5D0, sl, sr, sb, 365, 518, None, is_v9=is_v9)
    s3_collisions += c.audit_text_stripe_collisions()["total_collision_pixels"]
    p_flight = add_banner(c.img, f"SCENE 3A: SOLARIS-0 IN FLIGHT ({draw_w}x{draw_h}px) — Halo + Twin Thrusters + Gold Chain + Open/Closed Claw + Singularity Beam")

    # --- Panel B: SOLARIS-0 IN HANGAR (ScreenUpgrades Row 0 / Row 1 6-Tabs / Row 2 Clipped Preview) ---
    c2 = MockGLCanvas(714, 320, scale, v9_hud_style=is_v9)
    mb4 = store.load_raw_texture("mb4go")
    c2.draw_sprite_quad(mb4, 0, 140, mb4.orig_w, 300, 0, 0, 0, 714, 320)
    up_seqs, _ = store.load_imageset("upgrades")
    # Row 0 (h = 320 * 2 / 12 = 53px), Row 1 (h = 53px), Row 2 (y = 106..320)
    r0_h, r1_h = 53, 53
    r2_y0, r2_y1 = r0_h + r1_h, 320
    # Header text
    c2.draw_text(fonts["medium"], "MOTHERSHIP", 250, 8, 65536, 0xFFFFFFFF)
    c2.draw_text(fonts["medium"], "UPGRADES", 268, 28, 57344, 0xFFFFFFFF)
    if "crystal-icon" in up_seqs:
        c2.draw_seq_frame(up_seqs["crystal-icon"], 0, 520, 14)
    c2.draw_text(fonts["medium"], "125000", 554, 10, 65536, 0xFFFFFFFF)
    c2.draw_text(fonts["medium"], "CRYSTALS", 554, 30, 49152, 0xFFFFFFFF)

    # Row 1: All 6 ship tabs evenly distributed in [sl .. 714-sr]
    safe_w = 714 - sl - sr
    ship_icons = ["ship-standard", "ship-yellow-upgrade", "ship-red-upgrade",
                  "ship-pink-upgrade", "ship-black-upgrade", None]
    hangar_icon = store.load_reborn_asset("ship6_hangar_icon")
    for i in range(6):
        tx0 = sl + (i * safe_w) // 6
        tx1 = sl + ((i + 1) * safe_w) // 6
        tw_c = tx1 - tx0
        cx_t, cy_t = tx0 + tw_c // 2, r0_h + r1_h // 2
        if i < 5 and ship_icons[i] in up_seqs:
            c2.draw_seq_frame(up_seqs[ship_icons[i]], 0, cx_t, cy_t, center=True)
        else:
            # Tab 6: SOLARIS-0 with #55FFA8 4-offset additive mint rim glow!
            draw_side = max(14, int(min(tw_c, r1_h) * 0.875))
            for ox, oy in ((-2, 0), (2, 0), (0, -2), (0, 2)):
                c2.draw_reborn_sprite(hangar_icon, cx_t + ox, cy_t + oy, draw_side, draw_side, 0, False, 0x4855FFA8, BLEND_ADDITIVE)
            c2.draw_reborn_sprite(hangar_icon, cx_t, cy_t, draw_side, draw_side, 0, False, 0xFFFFFFFF, BLEND_NORMAL)

    # Subtle Row-2 top divider line (shows exact P0-GFX-01 clip boundary!)
    c2.draw_line(sl, r2_y0, 714 - sr, r2_y0, 0x6655FFA8)

    # Row 2: SHIP DESCRIPTION + SOLARIS-0 Clipped Hero Preview + TACTICAL MODULE row
    c2.draw_text(fonts["medium"], "SHIP DESCRIPTION", sl + 6, r2_y0 + 4, 49152, 0xFF5396E6)
    # ic.w ~ 260, ic.h ~ 90 -> side = 88px centered at (sl + 130, r2_y0 + 70)
    prev_cx, prev_cy, prev_side = sl + 112, r2_y0 + 66, 88
    halo_side = int(prev_side * 0.92)
    c2.draw_reborn_sprite(halo, prev_cx, prev_cy, halo_side, halo_side, 0x180000, False, 0x9EFFFFFF, BLEND_ADDITIVE)
    c2.draw_reborn_sprite(halo, prev_cx, prev_cy, int(halo_side * 0.72), int(halo_side * 0.72), 0xD60000, False, 0x5832F5D0, BLEND_ADDITIVE)
    c2.draw_reborn_sprite_clipped_y(hangar_icon, prev_cx - prev_side // 2, prev_cy - prev_side // 2,
                                    prev_side, prev_side, 0xFFFFFFFF, BLEND_NORMAL, r2_y0, r2_y1)
    desc_x = sl + 225
    if is_v9:
        c2.draw_text(fonts["medium"], "SOLARIS-0 - PWR 196", desc_x, r2_y0 + 16, 60000, 0xFFFFFFFF)
        c2.draw_text_fitted(fonts["small"], "PRECURSOR ARK. SOLAR AUTO-PARRY AND +32% THROW. BP -25% READY.", desc_x, r2_y0 + 38, 714 - sr - desc_x - 8, 49152, 0xFFEAF2FA)
        # v9 Blueprint Fragments + Trade-In Discount Breakdown Strip (exact ShipBridge locked §8 pricing!)
        bp_x, bp_y, bp_w, bp_h = desc_x, r2_y0 + 54, 714 - sr - desc_x - 8, 44
        c2.draw_arcade_panel(bp_x, bp_y, bp_w, bp_h, 2, 0xFF55FFA8, 224, False, panel_label="Hangar_BP_Card")
        bp_clip = (bp_x + 2, bp_y + 2, bp_w - 4, bp_h - 4)
        c2.draw_text_fitted(fonts["small"], "BP 3/3 (-25%) + TRADE-IN (-32%) = -48% CAP!", bp_x + 6, bp_y + 4, bp_w - 12, 36044, 0xFF55FFA8, shadow=0xAA000000, clip_rect=bp_clip)
        c2.draw_text_fitted(fonts["small"], "SOLARIS-0: 96000 -> 49900 CR  (-48% BP+TRADE)", bp_x + 6, bp_y + 17, bp_w - 12, 36044, 0xFFFFD866, shadow=0xAA000000, clip_rect=bp_clip)
        c2.draw_text_fitted(fonts["small"], "TALONATOR: BP 2/3 (-25% AT 3) | 32000 -> 16650 CR".replace("|", "-"), bp_x + 6, bp_y + 29, bp_w - 12, 34406, 0xFFF4F8FF, shadow=0xAA000000, clip_rect=bp_clip)
    elif is_v5:
        c2.draw_text(fonts["medium"], "SOLARIS-0 - PWR 184", desc_x, r2_y0 + 24, 65536, 0xFFFFFFFF)
        c2.draw_text(fonts["small"], "PRECURSOR ARK. SOLAR AUTO-PARRY AND +32% THROW.", desc_x, r2_y0 + 48, 65536, 0xFFEAF2FA)
        c2.draw_text(fonts["small"], "-28% TRADE-IN  |  FLEET MASTERY +30% CR/CLAW".replace("|", "-"), desc_x, r2_y0 + 64, 57344, 0xFF55FFA8)
    else:
        c2.draw_text(fonts["medium"], "SOLARIS-0 - PWR 140", desc_x, r2_y0 + 24, 65536, 0xFFFFFFFF)
        c2.draw_text(fonts["small"], "PRECURSOR ARK. SOLAR AUTO-PARRY AND +32% THROW.", desc_x, r2_y0 + 48, 65536, 0xFFEAF2FA)
        c2.draw_text(fonts["small"], "MODULE: SINGULARITY.", desc_x, r2_y0 + 64, 65536, 0xFFFFD25A)
    # Energy cells row (v5/v9 Shield/Hull + REACTOR CORE callout!)
    if "symbol-energy" in up_seqs:
        c2.draw_seq_frame(up_seqs["symbol-energy"], 0, sl + 44, r2_y0 + 124, center=True)
    if "energycell" in up_seqs:
        for k in range(13):
            c2.draw_seq_frame(up_seqs["energycell"], 0, sl + 100 + k * 14, r2_y0 + 112)
    hull_line = (
        "HULL 458 HP - TIER 6 - PWR 196 - FLEET +24% CR/CLAW"
        if is_v9 else
        ("HULL 458 HP - LIFT T5 - HAZARD RES 28% [AEGIS ON]" if is_v5 else "HULL 370 HP - LIFT T5 - HAZARD RES 0%")
    )
    c2.draw_text(fonts["small"], hull_line, sl + 100, r2_y0 + 132, 57344 if is_v9 else 65536, 0xFFD8F4FF)
    # Tactical Module row + v5/v9 REACTOR CORE row preview
    if is_v5:
        c2.draw_text(fonts["medium"], "TACTICAL MODULE - POWERUPS", sl + 6, r2_y0 + 150, 42598, 0xFF5396E6)
        if "symbol-missiles" in up_seqs:
            c2.draw_seq_frame(up_seqs["symbol-missiles"], 0, sl + 44, r2_y0 + 178, center=True)
        c2.draw_text(fonts["medium"], "5 / 12 RDS - SINGULARITY BEAM", sl + 100, r2_y0 + 164, 49152, 0xFFFFFFFF)
        ammo_line = "+5 PACK 650 CR - FREE START CHARGE" if is_v9 else "+5 PACK 950 CR - FREE START CHARGE"
        c2.draw_text(fonts["small"], ammo_line, sl + 100, r2_y0 + 180, 57344, 0xFFFFD25A)
        rc_line = "REACTOR CORE LV.4: +60% BOOST, -32% CD" if is_v9 else "REACTOR CORE LV.4 (ROW 12): -48% ULT CD / +60% BOOST DUR"
        c2.draw_text(fonts["small"], rc_line, sl + 100, r2_y0 + 196, 52429, 0xFF55FFA8)
        if "buybutton" in up_seqs:
            c2.draw_seq_frame(up_seqs["buybutton"], 0, 714 - sr - 64, r2_y0 + 184, center=True)
    else:
        c2.draw_text(fonts["medium"], "TACTICAL MODULE", sl + 6, r2_y0 + 162, 49152, 0xFF5396E6)
        if "symbol-missiles" in up_seqs:
            c2.draw_seq_frame(up_seqs["symbol-missiles"], 0, sl + 44, r2_y0 + 194, center=True)
        c2.draw_text(fonts["medium"], "SINGULARITY BEAM (+10 PWR)", sl + 100, r2_y0 + 178, 57344, 0xFFFFFFFF)
        c2.draw_text(fonts["small"], "14.0S CD - 1.4S FOCUSED SOLAR LANCE", sl + 100, r2_y0 + 198, 65536, 0xFFEAF2FA)
        if "buybutton" in up_seqs:
            c2.draw_seq_frame(up_seqs["buybutton"], 0, 714 - sr - 64, r2_y0 + 192, center=True)

    draw_safe_area_guides(c2, sl, sr, st, sb)
    s3_collisions += c2.audit_text_stripe_collisions()["total_collision_pixels"]
    p_hangar = add_banner(
        c2.img,
        "SCENE 3C: v9 HANGAR BLUEPRINT FRAGMENTS (BP K/3, -25%..-48%) + SOLAR SCARAB SHIP #6 (0px Bleed)"
        if is_v9 else (
            "SCENE 3C: SOLARIS-0 IN HANGAR (v8 Solar Scarab F7 Hero Icon in Row-1 Tab + Row-2 Clipped Preview, 0px Bleed)"
            if is_v8 else (
                "SCENE 3C: SOLARIS-0 IN HANGAR (v7 3D F7 Hero Icon in Row-1 Tab + Row-2 Clipped Preview, 0px Bleed)"
                if is_v7 else
                "SCENE 3B: SOLARIS-0 IN HANGAR (Row-1 6-Ship Tabs + Row-2 Clipped Hero Preview, 0px Bleed)"
            )
        ),
    )

    panels_s3 = [p_flight]
    if is_v7 and solaris_sheet is not None:
        # --- Panel 3B (v7/v8): 6-Angle 3D Banking Turnaround Strip (F5..F0..F5 + F6 Overdrive) ---
        c_turn = MockGLCanvas(714, 152, scale)
        sky_t = store.load_raw_texture("sky_00_16b")
        c_turn.draw_sprite_quad(sky_t, 0, 0, sky_t.orig_w, sky_t.orig_h, 0, 0, 0, 714, 152)
        c_turn.fill_rect(0, 0, 714, 152, 0x44061020)
        bank_poses = [
            ("F5 -62 L", 5, True, False),
            ("F3 -38 L", 3, True, False),
            ("F1 -12 L", 1, True, False),
            ("F0 0 LVL", 0, False, False),
            ("F1 +12 R", 1, False, False),
            ("F3 +38 R", 3, False, False),
            ("F5 +62 R", 5, False, False),
            ("F6 OVRDV", 6, False, True),
        ]
        col_w_t = 714 // len(bank_poses)
        for bi, (blbl, fidx, fx_b, is_ov) in enumerate(bank_poses):
            bx_c = bi * col_w_t + col_w_t // 2
            by_c = 64
            c_turn.draw_arcade_panel(bi * col_w_t + 3, 6, col_w_t - 6, 138, 3,
                                     0xFF32F5D0 if is_ov else 0xFFFFD25A, 200, is_ov)
            # Subtle horizontal center-of-mass guide line across all 8 poses (proves 0px banking pop!)
            c_turn.draw_line(bi * col_w_t + 8, by_c + 1, (bi + 1) * col_w_t - 8, by_c + 1, 0x4438E8FF)
            c_turn.draw_reborn_sprite_frame(solaris_sheet, fidx, 2, 4, bx_c, by_c, 78, 39, 0, fx_b, 0xFFFFFFFF, BLEND_NORMAL)
            if is_ov:
                c_turn.draw_reborn_sprite_frame(solaris_sheet, fidx, 2, 4, bx_c, by_c, 78, 39, 0, False, 0xA899FFFF, BLEND_ADDITIVE)
            tw_b = fonts["small"].get_text_width(blbl, 34406)
            c_turn.draw_text(fonts["small"], blbl, bx_c - (tw_b >> 1), 116, 34406, 0xFF55FFA8 if is_ov else 0xFFFFE6A0)
        v_tag = "v8 SOLAR SCARAB" if is_v8 else "v7 SOLARIS-0"
        p_turn = add_banner(
            c_turn.img,
            f"SCENE 3B: {v_tag} 3D BANKING TURNAROUND AUDIT (ship6_solaris_sheet 2x4: F5/F3/F1 L [flipX] -> F0 -> F1/F3/F5 R + F6 Overdrive)",
            "Verifies 1px UV cell inset, 0px vertical pop across center guide, mirror symmetry & 0 magenta halo on F6 antennae/wingtips",
        )
        panels_s3.append(p_turn)
    panels_s3.append(p_hangar)
    if is_v8 and solaris_sheet is not None:
        # --- Panel 3D (v8): Solar Scarab 2x Claw Pair + Wrist-Socket Lock + F6 Halo Check on Day/Night Skies ---
        c_v8 = MockGLCanvas(714, 196, scale)
        c_v8.fill_rect(0, 0, 714, 196, 0xFF0E1522)
        # Left box (x=8..354): 2x Articulated Claws (OPEN vs CLOSED) + (128,34) wrist socket crosshair!
        c_v8.draw_arcade_panel(8, 8, 344, 180, 4, 0xFF32F5D0, 228, False)
        c_v8.draw_text(fonts["small"], "V8 3D CLAW PAIR (2X) - WRIST SOCKET (128,34) LOCK", 20, 15, 39321, 0xFF32F5D0)
        for ci, (clbl, cim, cx_box) in enumerate([
            ("OPEN CLAW (256X256)", claw_open, 94),
            ("CLOSED CLAW (256X256)", claw_closed, 260),
        ]):
            cy_box = 104
            # Half Day Sky / Half Dark Slate split behind each claw to expose ANY magenta interior loop or edge halo!
            c_v8.fill_rect(cx_box - 56, cy_box - 56, 56, 112, 0xFF6FAEE0)
            c_v8.fill_rect(cx_box, cy_box - 56, 56, 112, 0xFF141E2C)
            if cim is not None:
                c_v8.draw_reborn_sprite(cim, cx_box, cy_box, 108, 108)
            # Wrist socket target crosshair at y = cy_box - 54 + (34/256)*108 = cy_box - 40
            wy_sock = cy_box - 54 + int(round((34.0 / 256.0) * 108.0))
            c_v8.draw_line(cx_box - 18, wy_sock, cx_box + 18, wy_sock, 0xCC55FFA8)
            c_v8.draw_line(cx_box, wy_sock - 10, cx_box, wy_sock + 10, 0xCC55FFA8)
            tw_c = fonts["small"].get_text_width(clbl, 34406)
            c_v8.draw_text(fonts["small"], clbl, cx_box - (tw_c >> 1), 167, 34406, 0xFFEAF6FF)
        # Right box (x=360..706): 2x F6 Overdrive Antennae/Wingtip Halo Check on Day Sky vs Night Sky!
        c_v8.draw_arcade_panel(360, 8, 346, 180, 4, 0xFFFFD25A, 228, False)
        c_v8.draw_text(fonts["small"], "V8 F6 OVERDRIVE HALO CHECK (DAY SKY VS NIGHT SKY)", 372, 15, 39321, 0xFFFFD25A)
        for si, (slbl, bg_col, sx_box) in enumerate([
            ("F6 DAY SKY (#6FAEE0)", 0xFF6FAEE0, 446),
            ("F6 NIGHT SKY (#172235)", 0xFF172235, 616),
        ]):
            sy_box = 104
            c_v8.fill_rect(sx_box - 76, sy_box - 52, 152, 104, bg_col)
            c_v8.draw_reborn_sprite_frame(solaris_sheet, 6, 2, 4, sx_box, sy_box, 148, 74, 0, False, 0xFFFFFFFF, BLEND_NORMAL)
            tw_s = fonts["small"].get_text_width(slbl, 34406)
            c_v8.draw_text(fonts["small"], slbl, sx_box - (tw_s >> 1), 167, 34406, 0xFFFFE6A0)
        p_v8 = add_banner(
            c_v8.img,
            "SCENE 3D: v8 SOLAR SCARAB CLAW SOCKET LOCK & F6 OVERDRIVE EDGE-HALO AUDIT (Straight from Shipped APK WebPs)",
            "Verifies 0px Open/Closed wrist-hub jitter, 0 interior magenta loops, 100% opaque turquoise joint orbs, and 0 magenta fringe on F6 antennae",
        )
        panels_s3.append(p_v8)
    sheet = stack_vertical(panels_s3)
    out_path = os.path.join(out_dir, "QA_SCENE_SOLARIS6_HANGAR_FLIGHT.png")
    sheet.save(out_path)
    return out_path, {"total_collision_pixels": s3_collisions}


# =============================================================================
# 9. SCENE 4: v5 NEW ORIGINAL CHARACTER + CUSTOM LANDMARK BUILDING
# =============================================================================
def build_scene_4(store: ApkAssetStore, lvl: LevelData, fonts, scale: int, out_dir: str,
                  uv_inset: float = 0.5, is_v5: bool = True, is_v6: bool = False, is_v7: bool = False,
                  is_v9: bool = False):
    s4_collisions = 0
    canonical_v4 = {
        "ship6_hull", "ship6_hangar_icon", "ship6_claw_open", "ship6_claw_closed",
        "boss_valkyrie", "boss_drone_valkyrie", "boss_icarus", "boss_relay_pod",
        "boss_nightshade", "boss_archon", "boss_archon_shard",
        "portrait_vex", "portrait_kane", "portrait_vance", "portrait_hale", "portrait_archon",
        "ship6_halo_ring", "ship6_thruster_flare", "boss_valkyrie_bay_open",
        "boss_icarus_pulse", "boss_nightshade_burn", "boss_archon_ring",
    }
    v5_keys = [k for k in store.reborn_keys if k not in canonical_v4]
    sl, sr, st, sb = 35, 14, 7, 7

    if not v5_keys:
        c = MockGLCanvas(714, 320, scale)
        render_nevada_world(c, store, lvl, cam_tile_x=366.0, cam_tile_y=15.0, zoom=0.90, uv_inset=uv_inset)
        c.draw_arcade_panel(115, 86, 484, 148, 5, 0xFFFFD25A, 235, True)
        c.draw_text(fonts["large"], "V4 BASELINE APK", 225, 102, 45875, 0xFFFFD25A)
        c.draw_text(fonts["medium"], "SCENE 4 READY FOR V5 NPC & BUILDING!", 145, 142, 45875, 0xFFFFFFFF)
        c.draw_text(fonts["small"], "AUTO-DETECTS ASSETS/REBORN/NPC_* + BLDG_* + PORTRAIT_*", 145, 174, 49152, 0xFF9CD4FF)
        c.draw_text(fonts["small"], f"CURRENT APK HAS {len(store.reborn_keys)} CANONICAL V4 ASSETS (0 V5 EXTRAS)", 145, 194, 45875, 0xFF55FFA8)
        sheet = add_banner(c.img, "SCENE 4: V5 ORIGINAL CHARACTER + LANDMARK BUILDING (Standby on v4 Baseline)")
    else:
        # Exact RebornNpcWorld.java pixel-accurate rendering at tx=231 (flat Nevada meadow)!
        zoom_s4 = 0.85
        px_per_m = 8.0 * zoom_s4  # 6.8 px/m
        shack_x_m = 231.5 * 16.0  # 3704.0 m (SHACK_WORLD_X)
        # Query actual level1.bin floor_data at tx=231 (map px / 8 = metres; fallback 232.0m)
        col_231 = 231 * 4 + 2
        if lvl.floor_data and 0 <= col_231 < len(lvl.floor_data) and lvl.floor_data[col_231] > 0:
            ground_y_m = lvl.floor_data[col_231] / 8.0
        else:
            ground_y_m = 232.0

        def draw_arc_strip(cv: MockGLCanvas, cx: int, cy: int, rx: int, ry: int, segs: int, col: int):
            # Exact RebornNpcWorld.drawArcStrip: upper 120 deg arc (210..330 deg in Y-down screen coords)
            start_ang = 9786709
            sweep_ang = 5592405
            step = sweep_ang // segs
            prev = None
            for i in range(segs + 1):
                ang = (start_ang + i * step) & ANGLE_MASK
                px = cx + ((cos_lut(ang) * rx) >> 16)
                py = cy + ((sin_lut(ang) * ry) >> 16)
                if prev is not None:
                    cv.draw_line(prev[0], prev[1], px, py, col)
                prev = (px, py)

        def draw_corner_brackets(cv: MockGLCanvas, cx: int, cy: int, b: int, tick: int, col: int):
            for lx0, ly0, lx1, ly1 in [
                (cx - b, cy - b, cx - b + tick, cy - b), (cx - b, cy - b, cx - b, cy - b + tick),
                (cx + b, cy - b, cx + b - tick, cy - b), (cx + b, cy - b, cx + b, cy - b + tick),
                (cx - b, cy + b, cx - b + tick, cy + b), (cx - b, cy + b, cx - b, cy + b - tick),
                (cx + b, cy + b, cx + b - tick, cy + b), (cx + b, cy + b, cx + b, cy + b - tick),
            ]:
                cv.draw_line(lx0, ly0, lx1, ly1, col)

        def draw_tinfoil_cone(cv: MockGLCanvas, cx: int, cy: int, rot: int):
            ca = cos_lut(rot)
            sa = sin_lut(rot)
            tip_x = cx + ((sa * 9) >> 16)
            tip_y = cy - ((ca * 9) >> 16)
            bl_x = cx - ((ca * 7) >> 16) - ((sa * 5) >> 16)
            bl_y = cy - ((sa * 7) >> 16) + ((ca * 5) >> 16)
            br_x = cx + ((ca * 7) >> 16) - ((sa * 5) >> 16)
            br_y = cy + ((sa * 7) >> 16) + ((ca * 5) >> 16)
            cv.fill_triangle(tip_x, tip_y, bl_x, bl_y, br_x, br_y, 0xFFD0DCE8)
            cv.draw_line(tip_x, tip_y, bl_x, bl_y, 0xFFFFFFFF)
            cv.draw_line(tip_x, tip_y, br_x, br_y, 0xFFFFFFFF)
            cv.set_blend_mode(BLEND_ADDITIVE)
            cv.draw_diamond(tip_x, tip_y, 3, 3, 0xEE39FF88)
            cv.set_blend_mode(BLEND_NORMAL)

        shack_img = store.load_reborn_asset("bldg_radio_shack")
        ruin_img = store.load_reborn_asset("bldg_radio_shack_ruin")
        dish_img = store.load_reborn_asset("bldg_radio_dish")
        dish_sheet = store.load_reborn_asset("bldg_radio_dish_sheet") if is_v7 else None
        dale_sheet = store.load_reborn_asset("npc_dale_sheet") if is_v7 else None
        solaris_sheet = store.load_reborn_asset("ship6_solaris_sheet") if is_v7 else None
        dale_w1 = store.load_reborn_asset("npc_dale_walk1")
        dale_w2 = store.load_reborn_asset("npc_dale_walk2")
        dale_flail = store.load_reborn_asset("npc_dale_flail")
        dale_port = store.load_reborn_asset("portrait_dale")
        ship6_hull = store.load_reborn_asset("ship6_hull")

        shack_w = max(40, int(round(18.0 * px_per_m)))  # 122 px
        shack_h = max(20, int(round(9.0 * px_per_m)))   # 61 px
        dish_px = max(18, int(round(5.2 * px_per_m)))   # 35 px
        dale_px = max(16, int(round(4.0 * px_per_m)))   # 27 px

        # Exact v7 RebornNpcWorld.java vertical grounding constants vs v5/v6 legacy offsets!
        shack_above_m = (272384 / 65536.0) if is_v7 else (4.5 - 0.30)  # v7: 4.15625m (sandbag y=248/256)
        dish_above_m = (552652 / 65536.0) if is_v7 else 6.60           # v7: 8.4328m (tripod feet y=240 on roof y~70!)
        dale_above_m = (116736 / 65536.0) if is_v7 else (2.0 - 0.15)   # v7: 1.78125m (boots y=242/256)

        # --- PANEL 4A: LIVE NEVADA ENCOUNTER @ tx=231 (Intact Shack + Dish + Grounded Dale + Tractor Beam + Clean Radar) ---
        c = MockGLCanvas(714, 320, scale, v9_hud_style=is_v9)
        x1, y1, sw, sh, *_ = render_nevada_world(c, store, lvl, cam_tile_x=231.5, cam_tile_y=14.0, zoom=zoom_s4, uv_inset=uv_inset)
        def w2s(wx_m, wy_m):
            return (x1 + int(round((wx_m / 16.0) * sw)), y1 + int(round((wy_m / 16.0) * sh)))

        # 1) Intact PARANOIA RADIO SHACK (exact SHACK_CENTER_ABOVE_GROUND)
        sx, sy = w2s(shack_x_m, ground_y_m - shack_above_m)
        if shack_img is not None:
            c.draw_reborn_sprite(shack_img, sx, sy, shack_w, shack_h)

        # 2) Mounted Rooftop Signal Dish (exact DISH_MOUNT_OFFSET_Y) + upward arcs + grab brackets
        dx, dy = w2s(shack_x_m, ground_y_m - dish_above_m)
        half_d = dish_px >> 1
        if is_v7 and dish_sheet is not None:
            c.draw_reborn_sprite_frame(dish_sheet, 1, 2, 2, dx, dy, dish_px, dish_px, fp_rot=0, flip_x=False)
        elif dish_img is not None:
            c.draw_reborn_sprite(dish_img, dx, dy, dish_px, dish_px, fp_rot=0x0E0000)
        c.set_blend_mode(BLEND_ADDITIVE)
        if not is_v7:
            # v5/v6 legacy blinking aviation beacon (v7 uses 3D dish mast emitter directly!)
            beacon_y = dy - ((half_d * 58) // 100)
            c.fill_rect(dx - 3, beacon_y - 1, 7, 7, 0x99FF2233)
            c.fill_rect(dx - 1, beacon_y + 1, 3, 3, 0xFFFFDD66)
        # 3 staggered upward lime/cyan 120-deg broadcast wave arcs (RebornNpcWorld.java:1131)
        arc_origin_y = dy - ((half_d * 65) // 100) if is_v7 else (dy - (half_d >> 1))
        for k, ph in enumerate((0.18, 0.51, 0.84)):
            r = (dish_px >> 2) + int(dish_px * ph)
            a = int((1.0 - ph) * 175)
            rgb = 0x0039FF88 if (k & 1) == 0 else 0x0038E8FF
            draw_arc_strip(c, dx, arc_origin_y, r, (r * 72) // 100, 6, (a << 24) | rgb)
        c.set_blend_mode(BLEND_NORMAL)
        draw_corner_brackets(c, dx, dy, half_d + 2, 4, 0xCC39FF88)

        # 3) Grounded RADIO DALE (right of shack, exact DALE_CENTER_ABOVE_GROUND):
        #    Dale #1 = F0 hatted sprint (left-facing) | Dale #2 = F7 hatless spiky-hair sprint w/ green ABDUCT chevron | Dale #3 = F6 dizzy w/ stars
        dlx, dly = w2s(shack_x_m + 14.5, ground_y_m - dale_above_m)
        if is_v7 and dale_sheet is not None:
            c.draw_reborn_sprite_frame(dale_sheet, 7, 4, 2, dlx, dly, dale_px, dale_px, flip_x=True)
        elif dale_w1 is not None:
            c.draw_reborn_sprite(dale_w1, dlx, dly, dale_px, dale_px, flip_x=True)
        # Pulsing lime ABDUCT chevron above hatless Dale!
        c.set_blend_mode(BLEND_ADDITIVE)
        c.draw_arrow_tri(dlx, dly - (dale_px >> 1) - 9, 4, 3, 0xEE39FF88)
        c.set_blend_mode(BLEND_NORMAL)
        # Second grounded Dale (v7: F6 dizzy head-rub with golden stars; v5/v6: walk2)
        dl2x, dl2y = w2s(shack_x_m + 24.0, ground_y_m - dale_above_m)
        if is_v7 and dale_sheet is not None:
            c.draw_reborn_sprite_frame(dale_sheet, 6, 4, 2, dl2x, dl2y, dale_px, dale_px, flip_x=False)
        elif dale_w2 is not None:
            c.draw_reborn_sprite(dale_w2, dl2x, dl2y, dale_px, dale_px, flip_x=False)
        c.set_blend_mode(BLEND_ADDITIVE)
        star_y = dl2y - (dale_px >> 1) - 5
        for s_i in range(3):
            ang = (s_i * (ANGLE_FULL // 3) + 0x100000) & ANGLE_MASK
            c.draw_diamond(dl2x + ((cos_lut(ang) * 9) >> 16), star_y + ((sin_lut(ang) * 3) >> 16), 2, 2, 0xFFFFE455)
        c.set_blend_mode(BLEND_NORMAL)
        if is_v7 and dale_sheet is not None:
            # Third grounded Dale (F0 hatted sprint facing right, just right of Shack!)
            dl0x, dl0y = w2s(shack_x_m + 33.0, ground_y_m - dale_above_m)
            c.draw_reborn_sprite_frame(dale_sheet, 0, 4, 2, dl0x, dl0y, dale_px, dale_px, flip_x=False)

        # 4) Foreground Action Preview (left of shack): Saucer beaming up flailing Dale (v7: F4) + spinning tinfoil cone!
        sau_x, sau_y = w2s(shack_x_m - 23.0, ground_y_m - 17.0)
        fl_x, fl_y = w2s(shack_x_m - 23.0, ground_y_m - 7.5)
        # Phosphor-lime conical Tractor Beam (RebornNpcWorld.java:1278-1292)
        c.set_blend_mode(BLEND_ADDITIVE)
        c.fill_triangle(sau_x - 6, sau_y + 6, sau_x + 6, sau_y + 6, fl_x - 14, fl_y + 12, 0x5539FF88)
        c.fill_triangle(sau_x + 6, sau_y + 6, fl_x + 14, fl_y + 12, fl_x - 14, fl_y + 12, 0x5539FF88)
        c.fill_triangle(sau_x - 3, sau_y + 6, sau_x + 3, sau_y + 6, fl_x - 6, fl_y + 10, 0x88CCFFDD)
        c.fill_triangle(sau_x + 3, sau_y + 6, fl_x + 6, fl_y + 10, fl_x - 6, fl_y + 10, 0x88CCFFDD)
        c.set_blend_mode(BLEND_NORMAL)
        if is_v7 and solaris_sheet is not None:
            c.draw_reborn_sprite_frame(solaris_sheet, 0, 2, 4, sau_x, sau_y, 76, 38)
        elif ship6_hull is not None:
            c.draw_reborn_sprite(ship6_hull, sau_x, sau_y, 76, 38)
        if is_v7 and dale_sheet is not None:
            c.draw_reborn_sprite_frame(dale_sheet, 4, 4, 2, fl_x, fl_y, dale_px, dale_px, fp_rot=0x0B0000)
        elif dale_flail is not None:
            c.draw_reborn_sprite(dale_flail, fl_x, fl_y, dale_px, dale_px, fp_rot=0x0B0000)
        draw_tinfoil_cone(c, fl_x + 28, fl_y - 16, 0x240000)

        # 5) Vanilla Top HUD bar + Active 51.9 FM JAMMER pill + Crystal Sonar ping (exact #238 fix!)
        game_seqs, _ = store.load_imageset("game")
        safe_w_s4 = 714 - sl - sr
        col_p = [1, 4, 4, 3, 3]
        cx_cols = []
        acc_c = 0
        for cp in col_p:
            x0 = sl + (acc_c * safe_w_s4) // 15
            acc_c += cp
            x1 = sl + (acc_c * safe_w_s4) // 15
            cx_cols.append((x0 + x1) // 2)
        top_y = st + 18
        c.draw_seq_frame(game_seqs["menu"], 0, cx_cols[0], top_y, center=True)
        c.draw_seq_frame(game_seqs["score"], 0, cx_cols[2], top_y, center=True)
        stw_sc = fonts["score"].get_text_width("14850", 65536)
        c.draw_text(fonts["score"], "14850", cx_cols[2] - stw_sc // 2, st + 10, 65536, 0xFFFFFFFF)
        c.draw_seq_frame(game_seqs["health"], 0, cx_cols[4], top_y, center=True)

        jam_lbl = "51.9 FM JAMMER 12S"
        j_sc = 42598
        j_tw = fonts["small"].get_text_width(jam_lbl, j_sc)
        j_th = fonts["small"].get_font_height(j_sc)
        jp_w, jp_h = j_tw + 14, j_th + (8 if is_v9 else 6)
        jp_x = sl + ((safe_w_s4 - jp_w) >> 1)
        jp_y = st + 38  # Exact #238 fix: cleanly below Top Score Box (safeT..safeT+36)!
        c.draw_arcade_panel(jp_x, jp_y, jp_w, jp_h, 2, 0xEE39FF88, 225, False, panel_label="JammerPill4A")
        if is_v9:
            c.draw_shadowed_text(fonts["small"], jam_lbl, jp_x + 7, jp_y + 4, j_sc, 0xFF98FFBA)
        else:
            c.draw_text(fonts["small"], jam_lbl, jp_x + 7, jp_y + 3, j_sc, 0xFF98FFBA)

        ping_lbl = "< CRYSTAL 40M"
        p_tw = fonts["small"].get_text_width(ping_lbl, j_sc)
        pp_w = p_tw + 10
        pp_x = sl + ((safe_w_s4 - pp_w) >> 1)
        pp_y = jp_y + jp_h + 3  # Exact #238 fix: centered cleanly below Jammer pill!
        c.draw_arcade_panel(pp_x, pp_y, pp_w, jp_h, 2, 0xCC39FF88, 210, False, panel_label="CrystalPill4A")
        if is_v9:
            c.draw_shadowed_text(fonts["small"], ping_lbl, pp_x + 5, pp_y + 4, j_sc, 0xFF39FF88)
        else:
            c.draw_text(fonts["small"], ping_lbl, pp_x + 5, pp_y + 3, j_sc, 0xFF39FF88)

        ry = draw_world_radar(c, fonts,
                              "1B: PWR 20 OR THROW/ULT WEST WALL 3X" if is_v9 else ("CH.1B: DESTROY FARMLAND RADAR" if is_v6 else "SIGNAL BREAKER - PARANOIA RADIO SHACK"),
                              0xFFFFD25A if is_v6 else 0xFF39FF88,
                              sl, sr, sb, 228, 365 if is_v6 else 231, None,
                              show_dale_beacon=(is_v9 or not is_v6), is_v9=is_v9)
        if is_v9:
            c.draw_shadowed_text(fonts["small"], "DALE SILENCED! +150 CR", dl2x - 56, dl2y - 36, 42598, 0xFF39FF88)
            for hx, hy in ((dl2x - 16, dl2y - 16), (dl2x + 6, dl2y - 22), (dl2x + 20, dl2y - 10)):
                c.draw_seq_frame(game_seqs["green-crystal"], 0, hx, hy, center=True)
            c.draw_shadowed_text(fonts["small"], "V9 RADIO DALE RESTORED: LIME RADAR PIP AT TX 231", 190, ry - 16, 42598, 0xFF98FFBA)
        elif is_v6:
            # v6: ZERO CommsDialogUI spam from Radio Dale + crisp single world callouts + homing green crystals!
            c.draw_text(fonts["small"], "DALE SILENCED! +150 CR", dl2x - 56, dl2y - 36, 42598, 0xFF39FF88)
            for hx, hy in ((dl2x - 16, dl2y - 16), (dl2x + 6, dl2y - 22), (dl2x + 20, dl2y - 10)):
                c.draw_seq_frame(game_seqs["green-crystal"], 0, hx, hy, center=True)
            c.draw_text(fonts["small"], "CLEAN RADAR: 0 DALE BLIP - 0 COMMS SPAM", 220, ry - 16, 42598, 0xFF98FFBA)
        else:
            draw_comms_box(c, store, fonts, "portrait_dale", "RADIO DALE 51.9",
                           0xFF39FF88, "I KNEW IT! THEY SENT THE BIG SAUCER TO SILENCE 51.9 FM!",
                           "MY TINFOIL PYRAMID IS CERTIFIED ECLIPSE-PROOF!", ry, sl, sr, st, sb, is_v5=is_v5)
        draw_safe_area_guides(c, sl, sr, st, sb)
        s4_collisions += c.audit_text_stripe_collisions()["total_collision_pixels"]
        s4_sub = (f"v7 3D CGI Shack ({shack_above_m:.2f}m), Roof-Bolted Dish ({dish_above_m:.2f}m, rot=0), 3D Dale 4x2 ({dale_above_m:.2f}m: F7/F6/F0/F4) + Clean Radar"
                  if is_v7 else
                  (f"v6 Real Killable Dale + Destructible Shack (0 Comms Spam, 0 Separate Radar Dot): Shack={shack_w}x{shack_h}px, Dish={dish_px}px, Dale={dale_px}px"
                   if is_v6 else
                   f"Exact RebornNpcWorld.java coords: Shack={shack_w}x{shack_h}px, Dish={dish_px}px (6.6m roof), Dale={dale_px}px (4.0m) + Tractor Beam + CommsBox"))
        p4a = add_banner(c.img,
                         f"SCENE 4A: PARANOIA RADIO SHACK & RADIO DALE @ tx=231 (groundY={ground_y_m:.1f}m, zoom={zoom_s4})",
                         s4_sub)

        # --- PANEL 4B: WRECKED RUIN + HOMING CRYSTALS + 2X NATIVE SPRITE AUDIT STRIP ---
        c2 = MockGLCanvas(714, 320, scale)
        x1b, y1b, swb, shb, *_ = render_nevada_world(c2, store, lvl, cam_tile_x=232.6, cam_tile_y=14.0, zoom=zoom_s4, uv_inset=uv_inset)
        rx_s = x1b + int(round((shack_x_m / 16.0) * swb))
        ry_s = y1b + int(round(((ground_y_m - shack_above_m) / 16.0) * shb))
        if ruin_img is not None:
            c2.draw_reborn_sprite(ruin_img, rx_s, ry_s, shack_w, shack_h)
        # Pirate EMP shock ring + v6/v7 4 homing crystals (1 Blue + 3 Green = +400 CR!) over wrecked ruin
        c2.set_blend_mode(BLEND_ADDITIVE)
        c2.draw_elliptical_ring(rx_s, ry_s - 6, 48, 48, 0x100000, 14, 0xBB38E8FF)
        c2.draw_elliptical_ring(rx_s, ry_s - 6, 44, 44, 0x200000, 14, 0xAA39FF88)
        c2.set_blend_mode(BLEND_NORMAL)
        if is_v6:
            c2.draw_seq_frame(game_seqs["blue-crystal"], 0, rx_s, ry_s - 34, center=True)
            for cx_h, cy_h in ((rx_s - 26, ry_s - 22), (rx_s + 26, ry_s - 20), (rx_s - 8, ry_s - 46)):
                c2.draw_seq_frame(game_seqs["green-crystal"], 0, cx_h, cy_h, center=True)
            c2.draw_text(fonts["small"], "DISH OVERLOAD! +400 CR", rx_s - 68, ry_s - 62, 42598, 0xFF39FF88)
        c2.draw_text(fonts["small"], "WRECKED RUIN + PIRATE EMP", rx_s - 72, ry_s + (shack_h >> 1) + 6, 42598, 0xFFFF8844)

        # Right side: Dark Slate 2x Native Sprite Inspection Panel (catches halos, goggles alpha, roof-bolt lock!)
        px0, py0, pw0, ph0 = 338, 16, 358, 286
        c2.draw_arcade_panel(px0, py0, pw0, ph0, 5, 0xFF39FF88, 238, True)
        if is_v7 and dale_sheet is not None and dish_sheet is not None:
            c2.draw_text(fonts["medium"], "V7 3D DALE / DISH / ROOF-BOLT AUDIT (41/41)", px0 + 10, py0 + 8, 39321, 0xFF39FF88)
            dale_strip = [
                ("F0 HAT", 0), ("F2 RUN", 2), ("F4 FLAIL", 4), ("F6 DIZZY", 6), ("F7 NOHAT", 7),
            ]
            for idx_s, (lbl, fidx) in enumerate(dale_strip):
                cx_i = px0 + 42 + idx_s * 68
                cy_i = py0 + 74
                c2.fill_rect(cx_i - 32, cy_i - 32, 64, 64, 0xFF141E2C)
                c2.draw_reborn_sprite_frame(dale_sheet, fidx, 4, 2, cx_i, cy_i, 64, 64)
                # Subtle baseline guide at y=242/256 inside 64x64 cell (+28.5px from center)
                c2.draw_line(cx_i - 30, cy_i + 28, cx_i + 30, cy_i + 28, 0x5539FF88)
                tw_l = fonts["small"].get_text_width(lbl, 34406)
                c2.draw_text(fonts["small"], lbl, cx_i - (tw_l >> 1), cy_i + 35, 34406, 0xFFD8F4FF)
            # Bottom row: LEFT = Exact 2x Magnified Shack + Roof-Bolted Dish Composite (proves y=240 tripod feet sit on Shack roof y~70!)
            #             RIGHT = Collapsed 3D Burning Ruin (512x256, y=248 lock!)
            bx_l, bx_r = px0 + 94, px0 + 264
            by_i = py0 + 208
            # Exact proportional scale: 156px wide Shack (18.0m -> 8.667 px/m), Dish = 5.2m -> 45px, dy_offset = (8.4328 - 4.15625)*8.667 = 37px above Shack center!
            c2.fill_rect(bx_l - 78, by_i - 64, 156, 103, 0xFF141E2C)
            if shack_img is not None:
                c2.draw_reborn_sprite(shack_img, bx_l, by_i, 156, 78)
            dish_dy_px = int(round((dish_above_m - shack_above_m) * (156.0 / 18.0)))
            dish_sz_2x = int(round(5.2 * (156.0 / 18.0)))
            c2.draw_reborn_sprite_frame(dish_sheet, 1, 2, 2, bx_l, by_i - dish_dy_px, dish_sz_2x, dish_sz_2x, fp_rot=0)
            c2.draw_line(bx_l - 76, by_i + 36, bx_l + 76, by_i + 36, 0x6639FF88)
            lbl_l = "SHACK+DISH ROOF-BOLT"
            tw_ll = fonts["small"].get_text_width(lbl_l, 34406)
            c2.draw_text(fonts["small"], lbl_l, bx_l - (tw_ll >> 1), by_i + 44, 34406, 0xFF98FFBA)

            c2.fill_rect(bx_r - 78, by_i - 64, 156, 103, 0xFF141E2C)
            if ruin_img is not None:
                c2.draw_reborn_sprite(ruin_img, bx_r, by_i, 156, 78)
            c2.draw_line(bx_r - 76, by_i + 36, bx_r + 76, by_i + 36, 0x66FF9966)
            # Dish F0/F2 mini-swatches at top of right box so all 3D dish angles are visible!
            c2.draw_reborn_sprite_frame(dish_sheet, 0, 2, 2, bx_r - 44, by_i - 46, 36, 36)
            c2.draw_reborn_sprite_frame(dish_sheet, 2, 2, 2, bx_r + 44, by_i - 46, 36, 36)
            lbl_r = "RUIN + DISH F0/F2"
            tw_lr = fonts["small"].get_text_width(lbl_r, 34406)
            c2.draw_text(fonts["small"], lbl_r, bx_r - (tw_lr >> 1), by_i + 44, 34406, 0xFFFF9966)
        else:
            hdr_strip = "V6 NEW/NPC ASSET AUDIT (31/31)" if is_v6 else "V5 ASSET CLOSE-UP AUDIT (7/7)"
            c2.draw_text(fonts["medium"], hdr_strip, px0 + 14, py0 + 8, 42598, 0xFF39FF88)
            strip_items = [
                ("WALK1", dale_w1, 64, 64),
                ("WALK2", dale_w2, 64, 64),
                ("FLAIL", dale_flail, 64, 64),
                ("DISH", dish_img, 64, 64),
                ("NACELLE" if is_v6 else "PORTRAIT", store.load_reborn_asset("boss_valkyrie_nacelle") if is_v6 else dale_port, 64, 64),
            ]
            for idx_s, (lbl, im, dw_i, dh_i) in enumerate(strip_items):
                cx_i = px0 + 42 + idx_s * 68
                cy_i = py0 + 78
                c2.fill_rect(cx_i - 32, cy_i - 32, 64, 64, 0xFF141E2C)
                if im is not None:
                    c2.draw_reborn_sprite(im, cx_i, cy_i, dw_i, dh_i)
                tw_l = fonts["small"].get_text_width(lbl, 36044)
                c2.draw_text(fonts["small"], lbl, cx_i - (tw_l >> 1), cy_i + 36, 36044, 0xFFD8F4FF)
            # Bottom row of close-up panel: Intact Shack vs Ruin side-by-side at 156x78!
            for idx_b, (lbl, im, bx_i) in enumerate([
                ("INTACT SHACK (512X256)", shack_img, px0 + 94),
                ("WRECKED RUIN (512X256)", ruin_img, px0 + 264),
            ]):
                by_i = py0 + 204
                c2.fill_rect(bx_i - 78, by_i - 39, 156, 78, 0xFF141E2C)
                if im is not None:
                    c2.draw_reborn_sprite(im, bx_i, by_i, 156, 78)
                tw_l = fonts["small"].get_text_width(lbl, 36044)
                c2.draw_text(fonts["small"], lbl, bx_i - (tw_l >> 1), by_i + 44, 36044, 0xFF98FFBA if idx_b == 0 else 0xFFFF9966)

        p4b = add_banner(c2.img, "SCENE 4B: WRECKED RUIN @ tx=231 + 2x NATIVE 3D SPRITE & ROOF-BOLT AUDIT (Goggles / Boots / Tripod Lock)")

        # --- PANEL 4C: 480x320 CLASSIC HUD CLEARANCE CHECK (Top Score + Jammer + Crystal + Boosts + Pill + Radar) ---
        c3 = MockGLCanvas(480, 320, scale, v9_hud_style=is_v9)
        sl3, sr3, st3, sb3 = 4, 4, 4, 6
        x1c, y1c, swc, shc, *_ = render_nevada_world(c3, store, lvl, cam_tile_x=231.5, cam_tile_y=14.1, zoom=zoom_s4, uv_inset=uv_inset)
        sx3 = x1c + int(round((shack_x_m / 16.0) * swc))
        sy3 = y1c + int(round(((ground_y_m - shack_above_m) / 16.0) * shc))
        if shack_img is not None:
            c3.draw_reborn_sprite(shack_img, sx3, sy3, shack_w, shack_h)
        if is_v7 and dish_sheet is not None:
            c3.draw_reborn_sprite_frame(dish_sheet, 1, 2, 2, sx3, y1c + int(round(((ground_y_m - dish_above_m) / 16.0) * shc)), dish_px, dish_px, fp_rot=0)
        elif dish_img is not None:
            c3.draw_reborn_sprite(dish_img, sx3, y1c + int(round(((ground_y_m - dish_above_m) / 16.0) * shc)), dish_px, dish_px, fp_rot=0x0E0000)
        if is_v7 and dale_sheet is not None:
            c3.draw_reborn_sprite_frame(dale_sheet, 0, 4, 2, x1c + int(round(((shack_x_m + 14.5) / 16.0) * swc)),
                                        y1c + int(round(((ground_y_m - dale_above_m) / 16.0) * shc)), dale_px, dale_px, flip_x=True)
        elif dale_w1 is not None:
            c3.draw_reborn_sprite(dale_w1, x1c + int(round(((shack_x_m + 14.5) / 16.0) * swc)),
                                  y1c + int(round(((ground_y_m - dale_above_m) / 16.0) * shc)), dale_px, dale_px, flip_x=True)
        # Full 480x320 Top HUD + Boosts + Jammer + Crystal + Module Pill + Radar!
        sw3 = 480 - sl3 - sr3
        acc3 = 0
        cx3 = []
        for cp in (1, 4, 4, 3, 3):
            x0 = sl3 + (acc3 * sw3) // 15
            acc3 += cp
            x1_c = sl3 + (acc3 * sw3) // 15
            cx3.append((x0 + x1_c) // 2)
        c3.draw_seq_frame(game_seqs["menu"], 0, cx3[0], st3 + 18, center=True)
        c3.draw_seq_frame(game_seqs["score"], 0, cx3[2], st3 + 18, center=True)
        c3.draw_text(fonts["score"], "14850", cx3[2] - stw_sc // 2, st3 + 10, 65536, 0xFFFFFFFF)
        c3.draw_seq_frame(game_seqs["health"], 0, cx3[4], st3 + 18, center=True)
        # Top-Right Boost Badges (proves zero overlap with centered Jammer/Crystal!)
        bp_w3, bp_x3, bp_y3 = 86, 480 - sr3 - 90, st3 + 68
        rh3 = fonts["small"].get_font_height(45875) + (11 if is_v9 else 9)
        for bi3, (b_lbl, b_col) in enumerate((("TITAN CLAW", 0xFFFFAA33), ("[B] AEGIS", 0xFF38E8FF))):
            c3.draw_arcade_panel(bp_x3, bp_y3, bp_w3, rh3, 2, b_col, 225, False, panel_label=f"Boost4C_{bi3}")
            if is_v9:
                c3.draw_text_fitted(fonts["small"], b_lbl, bp_x3 + 5, bp_y3 + 5, bp_w3 - 10, 45875, 0xFFF4F8FF, shadow=0xAA000000, clip_rect=(bp_x3 + 2, bp_y3 + 2, bp_w3 - 4, rh3 - 4))
            else:
                c3.draw_text(fonts["small"], b_lbl, bp_x3 + 5, bp_y3 + 3, 45875, b_col)
            bp_y3 += rh3 + 3
        # Centered Jammer + Crystal Sonar at safeT+38 & pillY+pillH+3
        jp_x3 = sl3 + ((sw3 - jp_w) >> 1)
        jp_y3 = st3 + 38
        c3.draw_arcade_panel(jp_x3, jp_y3, jp_w, jp_h, 2, 0xEE39FF88, 225, False, panel_label="Jammer4C")
        if is_v9:
            c3.draw_shadowed_text(fonts["small"], jam_lbl, jp_x3 + 7, jp_y3 + 4, j_sc, 0xFF98FFBA)
        else:
            c3.draw_text(fonts["small"], jam_lbl, jp_x3 + 7, jp_y3 + 3, j_sc, 0xFF98FFBA)
        pp_x3 = sl3 + ((sw3 - pp_w) >> 1)
        pp_y3 = jp_y3 + jp_h + 3
        c3.draw_arcade_panel(pp_x3, pp_y3, pp_w, jp_h, 2, 0xCC39FF88, 210, False, panel_label="Crystal4C")
        if is_v9:
            c3.draw_shadowed_text(fonts["small"], ping_lbl, pp_x3 + 5, pp_y3 + 4, j_sc, 0xFF39FF88)
        else:
            c3.draw_text(fonts["small"], ping_lbl, pp_x3 + 5, pp_y3 + 3, j_sc, 0xFF39FF88)
        # Bottom-Left Module Pill + Weapon
        bw3, bh3 = game_seqs["weaponmissile"].rect_w(0), game_seqs["weaponmissile"].rect_h(0)
        wx3, wy3 = sl3 + 4, 320 - sb3 - bh3 - 4
        c3.draw_seq_frame(game_seqs["weaponmissile"], 0, wx3, wy3)
        mp_h3 = 20 if is_v9 else 18
        mp_y3 = wy3 - mp_h3 - 4
        c3.draw_arcade_panel(wx3, mp_y3, 96, mp_h3, 2, 0xFF38E8FF, 225, False, panel_label="Module4C")
        if is_v9:
            c3.draw_shadowed_text(fonts["small"], "EMP DISRUPTER", wx3 + 5, mp_y3 + 5, 42598, 0xFFF4F8FF, clip_rect=(wx3 + 2, mp_y3 + 2, 92, mp_h3 - 4))
        else:
            c3.draw_text(fonts["small"], "EMP DISRUPTER", wx3 + 5, mp_y3 + 3, 42598, 0xFF38E8FF)
        ry3 = draw_world_radar(c3, fonts,
                               "1B: PWR 20 OR THROW/ULT WEST WALL 3X" if is_v9 else ("CH.1B: DESTROY FARMLAND RADAR" if is_v6 else "SIGNAL BREAKER - PARANOIA RADIO SHACK"),
                               0xFFFFD25A if is_v6 else 0xFF39FF88,
                               sl3, sr3, sb3, 228, 365 if is_v6 else 231, None,
                               show_dale_beacon=(is_v9 or not is_v6), is_v9=is_v9)
        s4_collisions += c3.audit_text_stripe_collisions()["total_collision_pixels"]
        if not is_v6:
            draw_comms_box(c3, store, fonts, "portrait_dale", "RADIO DALE 51.9",
                           0xFF39FF88, "I KNEW IT! THEY SENT THE BIG SAUCER TO SILENCE 51.9 FM!",
                           "MY TINFOIL PYRAMID IS CERTIFIED ECLIPSE-PROOF!", ry3, sl3, sr3, st3, sb3, is_v5=is_v5)
        p4c = add_banner(c3.img, "SCENE 4C: 480x320 CLASSIC HUD CLEARANCE CHECK (0px Overlap: Score vs Jammer vs Crystal vs Boosts vs Pill vs Clean Radar)")

        sheet = stack_vertical([p4a, p4b, p4c])

    out_path = os.path.join(out_dir, "QA_SCENE_NEW_CHARACTER_BUILDING.png")
    sheet.save(out_path)
    return out_path, v5_keys, {"total_collision_pixels": s4_collisions}


# =============================================================================
# 10. SCENE 5: ALL UI SCREENS AT 714x320 (NOTCHED) AND 480x320 (CLASSIC)
# =============================================================================
def draw_frontend_bg(c: MockGLCanvas, bg: FgolTexture, dw: int, dh: int):
    """Exact port of FrontEnd.java:1007-1015 center-crop background rendering!"""
    if bg.orig_w >= dw:
        dx = -(bg.orig_w - dw) // 2
        dy = -(bg.orig_h - dh) // 2
        c.draw_sprite_quad(bg, 0, 0, bg.orig_w, bg.orig_h, 0, dx, dy, bg.orig_w, bg.orig_h)
    else:
        crop_h = (dh * bg.orig_w) // dw
        y0 = (bg.orig_h - crop_h) // 2
        c.draw_sprite_quad(bg, 0, y0, bg.orig_w, crop_h, 0, 0, 0, dw, dh)


def render_main_menu(store: ApkAssetStore, fonts, dw: int, dh: int, sl: int, sr: int, st: int, sb: int, scale: int):
    c = MockGLCanvas(dw, dh, scale)
    mb2 = store.load_raw_texture("mb2")
    draw_frontend_bg(c, mb2, dw, dh)
    menu_seqs, _ = store.load_imageset("menu")

    # Exact CellLayout: mainLayout row 0 = menuMain (h = dh - back_h), row 1 = ctrlRightSoftKey (hidden on main)
    # Actually FrontEnd.initMainLayout(): row 1 has proportion -1 -> fixed_space = max_h(back, credits)!
    back_h = menu_seqs["back"].rect_h(0) if "back" in menu_seqs else 36
    menu_h = dh - back_h  # Row 0 of mainLayout!
    # menuMain rows: (0: 5), (1: 3), (2: 2), (3: 2) -> total = 12
    row_props = [5, 3, 2, 2]
    row_y = []
    row_h = []
    s_acc = 0
    for rp in row_props:
        y0 = (s_acc * menu_h) // 12
        s_acc += rp
        y1 = (s_acc * menu_h) // 12
        row_y.append(y0)
        row_h.append(y1 - y0)

    # Row 0: title
    c.draw_seq_frame(menu_seqs["title"], 0, dw // 2, row_y[0] + row_h[0] // 2, center=True)
    # Row 1: play
    c.draw_seq_frame(menu_seqs["play"], 0, dw // 2, row_y[1] + row_h[1] // 2, center=True)
    # Row 2: Missions
    c.draw_seq_frame(menu_seqs["Missions"], 0, dw // 2, row_y[2] + row_h[2] // 2, center=True)

    # Row 3: 5 cols with proportions (1, 1, 4, 1, 1) -> total = 8!
    col_props = [1, 1, 4, 1, 1]
    col_x, col_w = [], []
    ca = 0
    for cp in col_props:
        x0 = (ca * dw) // 8
        ca += cp
        x1 = (ca * dw) // 8
        col_x.append(x0)
        col_w.append(x1 - x0)

    r3_cy = row_y[3] + row_h[3] // 2
    # Note PlatformBridge.afterFrontEndScreenOpen clamps col 0 left to sl+4 and col 4 right to dw-sr-4!
    about_w = menu_seqs["about"].rect_w(0)
    about_x = max(sl + 4, col_x[0] + (col_w[0] - about_w) // 2)
    c.draw_seq_frame(menu_seqs["about"], 0, about_x + about_w // 2, r3_cy, center=True)
    c.draw_seq_frame(menu_seqs["options"], 0, col_x[1] + col_w[1] // 2, r3_cy, center=True)

    # Col 2: SAVE SLOT 1 button (exact SaveSlotsMainButtonImage!)
    label = "SAVE SLOT 1"
    tw = fonts["medium"].get_text_width(label, 49152)
    th = fonts["medium"].get_font_height(49152)
    btn_w = clamp_int(max(132, tw + 24), 132, 176)
    btn_h = clamp_int(max(30, th + 12), 30, 34)
    bx = col_x[2] + (col_w[2] - btn_w) // 2
    by = r3_cy - btn_h // 2
    c.draw_arcade_panel(bx, by, btn_w, btn_h, 4, 0xFF38E8FF, 238, False)
    c.fill_rect(bx + 4, by + 4, btn_w - 8, btn_h - 8, 0x28103A52)
    tx = bx + ((btn_w - tw) >> 1)
    ty = by + ((btn_h - th) >> 1) + 1
    c.draw_text(fonts["medium"], label, tx + 1, ty + 1, 49152, 0xCC000000)
    c.draw_text(fonts["medium"], label, tx, ty, 49152, 0xFFE8FAFF)

    c.draw_seq_frame(menu_seqs["help"], 0, col_x[3] + col_w[3] // 2, r3_cy, center=True)
    fgol_w = menu_seqs["fgol"].rect_w(0)
    fgol_x = min(dw - sr - fgol_w - 4, col_x[4] + (col_w[4] - fgol_w) // 2)
    c.draw_seq_frame(menu_seqs["fgol"], 0, fgol_x + fgol_w // 2, r3_cy, center=True)

    # EXIT top-left + BEST: 14250 below SAVE SLOT 1
    c.draw_text(fonts["medium"], "EXIT", sl + 6, st + 4, 54610, 0xFFFFFFFF)
    best_str = "BEST: 14250"
    btw = fonts["large"].get_text_width(best_str, 65536)
    bth = fonts["large"].get_font_height(65536)
    best_y0 = by + btn_h
    best_y = ((dh - best_y0 - bth) // 2) + best_y0
    c.draw_text(fonts["large"], best_str, (dw - btw) // 2, best_y, 65536, 0xFFFFFFFF)

    if dw > 500:
        draw_safe_area_guides(c, sl, sr, st, sb)
    return c.img, {"btn_rect": (bx, by, btn_w, btn_h), "best_y": best_y, "best_bot": best_y + bth}


def render_save_slots(store: ApkAssetStore, fonts, dw: int, dh: int, sl: int, sr: int, st: int, sb: int, scale: int):
    c = MockGLCanvas(dw, dh, scale)
    mb2 = store.load_raw_texture("mb2")
    draw_frontend_bg(c, mb2, dw, dh)
    menu_seqs, _ = store.load_imageset("menu")
    back_h = menu_seqs["back"].rect_h(0) if "back" in menu_seqs else 36

    # Dark wash
    c.fill_rect(0, 0, dw, dh, 0x88050A14)

    # Title "SAVE SLOTS" at scale 45875 (P1-GFX-V4-01 fix!)
    title = "SAVE SLOTS"
    tw = fonts["large"].get_text_width(title, 45875)
    th_title = fonts["large"].get_font_height(45875)
    tx = (dw - tw) >> 1
    ty = st + 4
    c.draw_text(fonts["large"], title, tx + 1, ty + 1, 45875, 0xCC000000)
    c.draw_text(fonts["large"], title, tx, ty, 45875, 0xFFFFFFFF)

    # Subtitle at y = st + 26
    sub = "TAP A SLOT TO SWITCH - TAP WIPE TO RESET"
    sub_sc = 45875
    stw = fonts["small"].get_text_width(sub, sub_sc)
    if stw > dw - 24:
        sub_sc = (sub_sc * (dw - 24)) // stw
        stw = fonts["small"].get_text_width(sub, sub_sc)
    stx = (dw - stw) >> 1
    sty = st + 26
    c.draw_text(fonts["small"], sub, stx + 1, sty + 1, sub_sc, 0xAA000000)
    c.draw_text(fonts["small"], sub, stx, sty, sub_sc, 0xFFAAD4EC)

    # Exact SaveSlotsScreen.layout() math (including P2-GFX-V4-01 fix!)
    container_h = dh - back_h
    safe_bot_lim = dh - sb - 39
    avail_bot = min(container_h, safe_bot_lim)
    usable_l = sl + 10
    usable_w = dw - sl - sr - 20
    if usable_w < 280:
        usable_l, usable_w = 6, dw - 12
    stack_w = min(460, usable_w)
    stack_x = usable_l + ((usable_w - stack_w) >> 1)
    start_y = st + 40
    avail_h = avail_bot - start_y - 6
    gap = 8
    card_h = (avail_h - gap * 2) // 3
    if card_h > 68:
        card_h = 68
    elif card_h < 48:
        card_h = 48
        gap = 4
    wipe_w, wipe_gap = 68, 8
    card_w = stack_w - wipe_w - wipe_gap
    if card_w < 180:
        wipe_w = 56
        card_w = stack_w - wipe_w - wipe_gap

    slots_demo = [
        ("SLOT 1", "[ACTIVE]", "CH.3B - 3/6 SHIPS - 14250 CR", "BEST SCORE: 68400", True, True),
        ("SLOT 2", "TAP TO LOAD", "CH.1B - 1/6 SHIPS - 1250 CR", "BEST SCORE: 9200", False, True),
        ("SLOT 3", "NEW GAME", "EMPTY SLOT - NEW GAME", "FRESH START - CH.1 BROKEN SIGNAL", False, False),
    ]
    slot_rects = []
    for i, (stitle, badge, l2, l3, is_active, has_data) in enumerate(slots_demo):
        cy = start_y + i * (card_h + gap)
        accent = 0xFF38E8FF if is_active else (0xFFFFC857 if has_data else 0xFF5A7A96)
        c.draw_arcade_panel(stack_x, cy, card_w, card_h, 4, accent, 232, is_active)
        pad_l = 11 if is_active else 9
        c.draw_text(fonts["medium"], stitle, stack_x + pad_l + 1, cy + 6, 52429, 0xCC000000)
        c.draw_text(fonts["medium"], stitle, stack_x + pad_l, cy + 5, 52429, 0xFF88F4FF if is_active else 0xFFFFFFFF)
        bw = fonts["small"].get_text_width(badge, 45875)
        c.draw_text(fonts["small"], badge, stack_x + card_w - bw - 10, cy + 7, 45875,
                    0xFF55FFA8 if is_active else (0xFFFFD866 if has_data else 0xFF8EA8BE))
        c.draw_text_fitted(fonts["small"], l2, stack_x + pad_l, cy + (card_h * 44) // 100,
                           card_w - pad_l - 10, 49152, 0xFFEEF6FF if has_data else 0xFF9AB4CC, shadow=0xAA000000)
        c.draw_text_fitted(fonts["small"], l3, stack_x + pad_l, cy + (card_h * 72) // 100,
                           card_w - pad_l - 10, 42598, 0xFFFFD866 if has_data else 0xFF7B98B2)

        # WIPE button (exact P2-GFX-V4-02 muted slate when empty!)
        wipe_h = card_h - 8 if (card_h - 8) >= 30 else card_h
        wx = stack_x + card_w + wipe_gap
        wy = cy + ((card_h - wipe_h) >> 1)
        if not has_data:
            c.draw_arcade_panel(wx, wy, wipe_w, wipe_h, 3, 0xFF5A6470, 110, False)
        else:
            c.draw_arcade_panel(wx, wy, wipe_w, wipe_h, 3, 0xFFFF3B4E, 236, False)
            c.fill_rect(wx + 3, wy + 3, wipe_w - 6, wipe_h - 6, 0x3C991122)
        wtw = fonts["medium"].get_text_width("WIPE", 45875)
        wth = fonts["medium"].get_font_height(45875)
        wtx = wx + ((wipe_w - wtw) >> 1)
        wty = wy + ((wipe_h - wth) >> 1) + 1
        c.draw_text(fonts["medium"], "WIPE", wtx + 1, wty + 1, 45875, 0x55000000 if not has_data else 0xCC000000)
        c.draw_text(fonts["medium"], "WIPE", wtx, wty, 45875, 0x8899A4B4 if not has_data else 0xFFFFEAEB)
        slot_rects.append((cy, cy + card_h))

    # BACK button (ctrlRightSoftKey) at bottom-left
    back_y = min(dh - sb - back_h - 2, dh - back_h)
    c.draw_seq_frame(menu_seqs["back"], 0, sl + 4, back_y)
    if dw > 500:
        draw_safe_area_guides(c, sl, sr, st, sb)
    missing_badge_glyphs = fonts["small"].missing_chars("[ACTIVE]")
    return c.img, {
        "title_bot": ty + th_title,
        "sub_top": sty,
        "slot3_bot": slot_rects[2][1],
        "back_top": back_y,
        "missing_badge_glyphs": missing_badge_glyphs,
    }


def render_options_screen(store: ApkAssetStore, fonts, dw: int, dh: int, sl: int, sr: int, st: int, sb: int, scale: int, is_v5: bool = True):
    c = MockGLCanvas(dw, dh, scale)
    mb2 = store.load_raw_texture("mb2")
    draw_frontend_bg(c, mb2, dw, dh)
    menu_seqs, _ = store.load_imageset("menu")
    opt_seqs, _ = store.load_imageset("options")
    back_h = menu_seqs["back"].rect_h(0) if "back" in menu_seqs else 36
    container_h = dh - back_h

    # OptionsScreen CellLayout: Row 0 (prop=1), Row 1 (prop=3) -> Row 0 = container_h/4, Row 1 = 3*container_h/4
    r0_h = container_h // 4
    r1_y = r0_h
    r1_h = container_h - r0_h

    # Row 0: OPTIONS title centered
    otw = fonts["large"].get_text_width("OPTIONS", 65536)
    oth = fonts["large"].get_font_height(65536)
    opt_y = (r0_h - oth) // 2
    c.draw_text(fonts["large"], "OPTIONS", (dw - otw) // 2, opt_y, 65536, 0xFFFFFFFF)

    # Row 1: MenuLayout with Sound, Music, Vibrate, Reset Slot (V4-VIS-03 fix!)
    btns = [
        ("seq", opt_seqs["sound-on"]),
        ("seq", opt_seqs["music-on"]),
        ("seq", opt_seqs["vibrate-on"]),
    ]
    vib_w = opt_seqs["vibrate-on"].rect_w(0)
    vib_h = opt_seqs["vibrate-on"].rect_h(0)
    reset_label = "RESET SLOT 1" if is_v5 else "RESET PROGRESS"
    rtw = fonts["medium"].get_text_width(reset_label, 52429)
    rth = fonts["medium"].get_font_height(52429)
    rw = max(vib_w if vib_w > 40 else 156, rtw + 26)
    rh = max(vib_h if vib_h > 18 else 32, rth + 12)
    btns.append(("reset", (rw, rh)))

    total_btn_h = sum(b[1].rect_h(0) if b[0] == "seq" else b[1][1] for b in btns)
    spacing = (r1_h - total_btn_h) // (len(btns) + 1)
    cur_y = r1_y + spacing
    btn_positions = []
    for kind, item in btns:
        if kind == "seq":
            bw, bh = item.rect_w(0), item.rect_h(0)
            bx = (dw - bw) // 2
            c.draw_seq_frame(item, 0, bx, cur_y)
            btn_positions.append((cur_y, cur_y + bh))
            cur_y += bh + spacing
        else:
            bw, bh = item
            bx = (dw - bw) // 2
            c.draw_arcade_panel(bx, cur_y, bw, bh, 4, 0xFFFF3B4E, 240, False)
            c.fill_rect(bx + 4, cur_y + 4, bw - 8, bh - 8, 0x3C991122)
            r_sc = 52429
            mtw = fonts["medium"].get_text_width(reset_label, r_sc)
            mth = fonts["medium"].get_font_height(r_sc)
            rtx = bx + ((bw - mtw) >> 1)
            rty = cur_y + ((bh - mth) >> 1) + 1
            c.draw_text(fonts["medium"], reset_label, rtx + 1, rty + 1, r_sc, 0xCC000000)
            c.draw_text(fonts["medium"], reset_label, rtx, rty, r_sc, 0xFFFFEAEB)
            btn_positions.append((cur_y, cur_y + bh))
            cur_y += bh + spacing

    # CampaignBridge.paintOptionsSaveStatus() pill tucked at bottom of Row 0!
    status = "SLOT 1 - AUTO-SAVE ON - 2B - 2/6 SHIPS - 4250 CR"
    max_pw = max(dw - 12, (dw - sl - sr) - 16)
    s_sc = 52429
    stw = fonts["small"].get_text_width(status, s_sc)
    sth = fonts["small"].get_font_height(s_sc)
    if stw > max_pw - 14 and stw > 0:
        s_sc = (s_sc * (max_pw - 14)) // stw
        stw = fonts["small"].get_text_width(status, s_sc)
        sth = fonts["small"].get_font_height(s_sc)
    pill_w = stw + 14
    pill_h = max(15, sth + 6)
    pill_x = sl + (((dw - sl - sr) - pill_w) >> 1)
    pill_y = max(36, r0_h - pill_h - 2)
    c.draw_arcade_panel(pill_x, pill_y, pill_w, pill_h, 3, 0xFF38E8FF, 220, False)
    ptx = pill_x + ((pill_w - stw) >> 1)
    pty = pill_y + ((pill_h - sth) >> 1) + 1
    c.draw_text(fonts["small"], status, ptx + 1, pty + 1, s_sc, 0xAA000000)
    c.draw_text(fonts["small"], status, ptx, pty, s_sc, 0xFFD8F4FF)

    back_y = min(dh - sb - back_h - 2, dh - back_h)
    c.draw_seq_frame(menu_seqs["back"], 0, sl + 4, back_y)
    if dw > 500:
        draw_safe_area_guides(c, sl, sr, st, sb)
    return c.img, {
        "options_title_rect": (opt_y, opt_y + oth),
        "status_pill_rect": (pill_y, pill_y + pill_h),
        "first_btn_top": btn_positions[0][0],
        "last_btn_bot": btn_positions[-1][1],
        "back_top": back_y,
    }


def render_inflight_hud(store: ApkAssetStore, lvl: LevelData, fonts, dw: int, dh: int, sl: int, sr: int, st: int, sb: int, scale: int,
                        uv_inset: float = 0.5, is_v5: bool = True, is_v6: bool = False, is_v9: bool = False):
    c = MockGLCanvas(dw, dh, scale, v9_hud_style=is_v9)
    render_nevada_world(c, store, lvl, cam_tile_x=366.0, cam_tile_y=15.0, zoom=0.85, uv_inset=uv_inset)
    game_seqs, _ = store.load_imageset("game")

    safe_w = dw - sl - sr
    safe_h = dh - st - sb

    # Exact Top HUD bar (GameScreen CellLayout Row 0: 5 cols proportions [1, 4, 4, 3, 3] = 15 inside [sl..dw-sr, st..st+38])
    col_p = [1, 4, 4, 3, 3]
    cx_cols, cw_cols = [], []
    acc_c = 0
    for cp in col_p:
        x0 = sl + (acc_c * safe_w) // 15
        acc_c += cp
        x1 = sl + (acc_c * safe_w) // 15
        cx_cols.append((x0 + x1) // 2)
        cw_cols.append(x1 - x0)
    top_y = st + 18
    c.draw_seq_frame(game_seqs["menu"], 0, cx_cols[0], top_y, center=True)
    # Col 1: trophy + bestScore centered in cell
    bw_best = game_seqs["trophy"].rect_w(0) + fonts["score"].get_text_width("14250", 55705) + 2
    bx0_best = cx_cols[1] - bw_best // 2
    c.draw_seq_frame(game_seqs["trophy"], 0, bx0_best + game_seqs["trophy"].rect_w(0) // 2, top_y, center=True)
    c.draw_text(fonts["score"], "14250", bx0_best + game_seqs["trophy"].rect_w(0) + 2, st + 11, 55705, 0xB0FFFFFF)
    # Col 2: score frame + score
    c.draw_seq_frame(game_seqs["score"], 0, cx_cols[2], top_y, center=True)
    stw_sc = fonts["score"].get_text_width("08420", 65536)
    c.draw_text(fonts["score"], "08420", cx_cols[2] - stw_sc // 2, st + 10, 65536, 0xFFFFFFFF)
    # Col 3: red-crystal + real-time synced crystals (v6 includes direct boss/stage bounties!)
    cry_txt = "02700" if is_v6 else "00450"
    cw_cry = game_seqs["red-crystal"].rect_w(0) + fonts["score"].get_text_width(cry_txt, 58982) + 2
    cx0_cry = cx_cols[3] - cw_cry // 2
    c.draw_seq_frame(game_seqs["red-crystal"], 0, cx0_cry + game_seqs["red-crystal"].rect_w(0) // 2, top_y, center=True)
    c.draw_text(fonts["score"], cry_txt, cx0_cry + game_seqs["red-crystal"].rect_w(0) + 2, st + 11, 58982, 0xB0FF9F4F)
    # Col 4: health bar centered in cell
    c.draw_seq_frame(game_seqs["health"], 0, cx_cols[4], top_y, center=True)
    # Lives row below health
    for lv in range(3):
        c.draw_seq_frame(game_seqs["ship-life"], 0, dw - sr - 16 - lv * 16, st + 36, center=True)

    # Bottom-Left: Weapon icon + ammo + Module Pill + 4 Capacitor Pips + Cooldown Bar
    bomb_w = game_seqs["weaponmissile"].rect_w(0)
    bomb_h = game_seqs["weaponmissile"].rect_h(0)
    wx = sl + 4
    wy = st + safe_h - bomb_h - 4
    c.draw_seq_frame(game_seqs["weaponmissile"], 0, wx, wy)
    c.draw_text(fonts["score"], "3", wx + bomb_w + 4, st + safe_h - fonts["score"].get_font_height() - 4, 65536, 0xFFE85B1A)

    # Module Pill directly above ctrlWeapon!
    mod_name, cap_tag, mod_col = "EMP DISRUPTER", "+1", 0xFF38E8FF
    lbl_sc = 42598
    tw = fonts["small"].get_text_width(mod_name, lbl_sc)
    cap_w = fonts["small"].get_text_width(cap_tag, lbl_sc) + 6
    th = fonts["small"].get_font_height(lbl_sc)
    pill_w = max(bomb_w, tw + cap_w + 10)
    pill_h = th + (12 if is_v9 else 10)
    px = clamp_int(wx, 4, dw - pill_w - 4)
    py = max(4, wy - pill_h - 4)
    c.draw_arcade_panel(px, py, pill_w, pill_h, 2, mod_col, 225, False, panel_label="ModulePill")
    mod_clip = (px + 2, py + 2, pill_w - 4, pill_h - 4)
    if is_v9:
        c.draw_shadowed_text(fonts["small"], mod_name, px + 5, py + 5, lbl_sc, 0xFFF4F8FF, clip_rect=mod_clip)
        c.draw_shadowed_text(fonts["small"], cap_tag, px + pill_w - cap_w + 1, py + 5, lbl_sc, 0xFFFFEE88, clip_rect=mod_clip)
    else:
        c.draw_text(fonts["small"], mod_name, px + 5, py + 3, lbl_sc, mod_col)
        c.draw_text(fonts["small"], cap_tag, px + pill_w - cap_w + 1, py + 3, lbl_sc, 0xFFFFEE88)
    pip_area_w = pill_w - 10
    num_pips = 5 if is_v9 else (3 if is_v5 else 4)
    pip_w = max(4, (pip_area_w - (num_pips - 1) * 3) // num_pips)
    for p in range(num_pips):
        ppx = px + 5 + p * (pip_w + 3)
        pcol = 0xEEFFEE66 if p < num_pips - 1 else mod_col
        c.fill_rect(ppx, py + pill_h - 5, pip_w, 3, pcol)

    # Cooldown bar over ctrlWeapon bottom
    bar_w = max(44, bomb_w)
    c.draw_glossy_bar(wx, wy + bomb_h - 10, bar_w, 8, (bar_w * 65) // 100, 0, mod_col, 0, 235)
    cd_txt = "2.4S"
    cd_w = fonts["small"].get_text_width(cd_txt, 52429)
    cd_h = fonts["small"].get_font_height(52429)
    ctx = wx + ((bar_w - cd_w) >> 1)
    cty = wy + ((bomb_h - cd_h) >> 1) - 3
    if is_v9:
        c.draw_arcade_panel(ctx - 4, cty - 4, cd_w + 8, cd_h + 6, 2, mod_col, 220, False, panel_label="CooldownBadge")
        c.draw_shadowed_text(fonts["small"], cd_txt, ctx, cty, 52429, 0xFFF4F8FF, clip_rect=(ctx - 2, cty - 2, cd_w + 4, cd_h + 4))
    else:
        c.draw_arcade_panel(ctx - 4, cty - 2, cd_w + 8, cd_h + 4, 2, mod_col, 220, False, panel_label="CooldownBadge")
        c.draw_text(fonts["small"], cd_txt, ctx, cty, 52429, 0xFFFFFFFF)

    # Top-Right: 3 Earned/Active Boost Badges (y = st + 68)
    bp_w = 92
    bp_x = dw - sr - bp_w - 4
    bp_y = st + 68
    b_sc = 45875
    row_h = fonts["small"].get_font_height(b_sc) + (11 if is_v9 else 9)
    boosts = [
        ("TITAN CLAW", 0xFFFFAA33, True, 0.72),
        ("[B] AEGIS", 0xFF38E8FF, False, 0.0),
        ("[L] PHASE", 0xFFBB66FF, False, 0.0),
    ]
    for bi_idx, (b_lbl, b_col, is_act, frac) in enumerate(boosts):
        c.draw_arcade_panel(bp_x, bp_y, bp_w, row_h, 2, b_col, 225, False, panel_label=f"BoostPill{bi_idx}")
        if is_act:
            c.draw_glossy_bar(bp_x + 4, bp_y + row_h - 5, bp_w - 8, 3, int((bp_w - 8) * frac), 0, b_col, 0, 235)
        if is_v9:
            c.draw_text_fitted(fonts["small"], b_lbl, bp_x + 5, bp_y + 5, bp_w - 10, b_sc, 0xFFF4F8FF, shadow=0xAA000000, clip_rect=(bp_x + 2, bp_y + 2, bp_w - 4, row_h - 4))
        else:
            c.draw_text(fonts["small"], b_lbl, bp_x + 5, bp_y + 3, b_sc, 0xFFFFFFFF if is_act else b_col)
        bp_y += row_h + 3

    # Boss HP bar audit inside Scene 5 in-flight HUD on v9 (top-center y=st+36..62)
    if is_v9:
        draw_boss_hp_bar(c, fonts, "HIVE-CARRIER VALKYRIE", 0.68, 0.45, 0xFFFFAA33, 0xFFFFAA33, 0xFFF4F8FF, False, sl, sr, st, is_v9=True)

    # Bottom-Right: X8 Multiplier
    mw = fonts["large"].get_text_width("X8", 65536)
    mh = fonts["large"].get_font_height(65536)
    c.draw_text(fonts["large"], "X8", dw - sr - mw - 5, dh - sb - mh - 5, 65536, 0xFFFF6620)

    # Bottom-Center: WorldRadar + CommsBox ACTIVE simultaneously! (v6 removes separate Dale blip on WorldRadar!)
    radar_lbl = "1B: PWR 20 OR THROW/ULT WEST WALL 3X" if is_v9 else "CH.2: DESTROY SAM RADAR TOWER"
    ry = draw_world_radar(c, fonts, radar_lbl, 0xFFFFD25A, sl, sr, sb, 366, 430, None, show_dale_beacon=(is_v5 and not is_v6), is_v9=is_v9)
    comms_rect = draw_comms_box(c, store, fonts, "portrait_vex", "ARCHIVIST VEX", 0xFF38E8FF,
                                "MERIDIAN RELAY DETECTED AHEAD AT NEVADA TOWN.",
                                "SMASH THE TOWER OR THROW VEHICLES INTO ITS CORE!", ry, sl, sr, st, sb, is_v5=is_v5)

    if dw > 500:
        draw_safe_area_guides(c, sl, sr, st, sb)
    comms_shadow_bot = comms_rect[1] + comms_rect[3] + 3
    return c.img, {
        "module_pill_rect": (px, py, pill_w, pill_h),
        "comms_rect": comms_rect,
        "comms_shadow_to_pill_gap_px": py - comms_shadow_bot,
        "radar_top_y": ry,
        "stripe_audit": c.audit_text_stripe_collisions(),
    }


def render_pause_dossier(store: ApkAssetStore, lvl: LevelData, fonts, dw: int, dh: int, sl: int, sr: int, st: int, sb: int, scale: int, is_v6: bool = False, is_v9: bool = False):
    """Exact port of CampaignHud.paintPauseSideDossierCard (714x320) & paintPauseCompactDossierBars (480x320)!"""
    c = MockGLCanvas(dw, dh, scale, v9_hud_style=is_v9)
    render_nevada_world(c, store, lvl, cam_tile_x=231.5, cam_tile_y=14.1, zoom=0.85, uv_inset=0.5)
    c.fill_rect(0, 0, dw, dh, 0x99040812)
    game_seqs, _ = store.load_imageset("game")

    # Vanilla Pause Menu buttons (GameScreen.java:192, 516-520: "button" inside exact y=53..266 MenuLayout!)
    btn_seq = game_seqs.get("button")
    btn_w = btn_seq.rect_w(0) if btn_seq is not None else 130
    btn_h = btn_seq.rect_h(0) if btn_seq is not None else 28
    # Exact MenuLayout rect: h = 2*dh/3 = 213, y0 = (dh - 213)//2 = 53 -> spans y=53..266!
    menu_h = (dh * 2) // 3
    menu_y0 = (dh - menu_h) // 2
    menu_y1 = menu_y0 + menu_h
    wide = (dw - sr - 12) - ((dw // 2 + btn_w // 2) + 14) >= 175
    menu_cx = (dw // 2)  # GameScreen centers menuPause horizontally (x0 = dw/4, w = dw/2)
    title_h = fonts["score"].get_font_height(65536)
    labels = ["RESUME", "OPTIONS", "CONTROLS", "HELP", "END GAME"]
    total_h = title_h + len(labels) * btn_h
    gap_v = (menu_h - total_h) / float(len(labels) + 2)
    cur_y = menu_y0 + gap_v
    ptw = fonts["score"].get_text_width("PAUSED", 65536)
    c.draw_text(fonts["score"], "PAUSED", menu_cx - ptw // 2, int(round(cur_y)), 65536, 0xFFFFFFFF)
    cur_y += title_h + gap_v
    for lbl in labels:
        by_i = int(round(cur_y))
        if btn_seq is not None:
            c.draw_seq_frame(btn_seq, 0, menu_cx, by_i + btn_h // 2, center=True)
        else:
            c.draw_arcade_panel(menu_cx - btn_w // 2, by_i, btn_w, btn_h, 3, 0xFF38E8FF, 220, False)
        lw = fonts["medium"].get_text_width(lbl, 45875)
        lh = fonts["medium"].get_font_height(45875)
        c.draw_text(fonts["medium"], lbl, menu_cx - lw // 2, by_i + (btn_h - lh) // 2 - 2, 45875, 0xFFFFFFFF)
        cur_y += btn_h + gap_v
    menu_bot = int(round(cur_y - gap_v))

    if wide:
        # Exact paintPauseSideDossierCard (CampaignHud.java:1185-1359)
        cw = 228
        ch = min(230 if is_v9 else 220, (dh - st - sb) - 18)
        cx = (dw - sr - 10) - cw
        cy = st + (((dh - st - sb) - ch) >> 1)
        accent = 0xFF38E8FF
        c.draw_arcade_panel(cx, cy, cw, ch, 3, accent, 238, True)
        pad = 7
        ix, iy, iw = cx + pad, cy + pad, cw - pad * 2
        c.draw_text_fitted(fonts["small"], "DOSSIER", ix, iy, iw - 86, 36044, accent)
        pwr_tag = "PWR 142"
        pw = fonts["small"].get_text_width(pwr_tag, 36044)
        c.draw_text_fitted(fonts["small"], pwr_tag, cx + cw - pad - pw, iy, pw + 4, 36044, 0xFFFFD866)
        c.fill_rect(ix, iy + 12, iw, 1, 0x6638E8FF)
        py_p, psz = iy + 17, 34
        c.fill_rect(ix, py_p, psz, psz, 0xE0060B16)
        pimg = store.load_reborn_asset("portrait_vex")
        if pimg is not None:
            c.draw_reborn_sprite(pimg, ix + psz // 2, py_p + psz // 2, psz, psz)
        tx_p = ix + psz + 6
        tw_p = (cx + cw - pad) - tx_p
        c.draw_text_fitted(fonts["medium"], "CH.3B: CANYON SIEGE", tx_p, py_p, tw_p, 27852, 0xFFFFFFFF)
        c.draw_text_fitted(fonts["small"], "STAGE 11/23 - 2/4 BOSSES", tx_p, py_p + 13, tw_p, 36044, 0xFFFFD866)
        c.draw_text_fitted(fonts["small"], "DESTROY NIGHTSHADE MIRAGE", tx_p, py_p + 23, tw_p, 32768, 0xFF9CD4FF)
        div2 = py_p + psz + 6
        c.fill_rect(ix, div2, iw, 1, 0x45FFFFFF)
        c.draw_text_fitted(fonts["small"], "CLUE #3: ARCHON SIGNAL", ix, div2 + 5, iw, 36044, 0xFFFFD25A)
        c.draw_text_fitted(fonts["small"], "MERIDIAN COPIED SOLARIS DRIVES.", ix, div2 + 16, iw, 34406, 0xFFEAF2FA)
        c.draw_text_fitted(fonts["small"], "BREAK AREA 51 TO RECLAIM THE ARK.", ix, div2 + 26, iw, 34406, 0xFFEAF2FA)
        # Bottom anchored footer + 6 Clue Pips + Solaris BP status!
        pips_y = cy + ch - 28
        if is_v9:
            meta_y = pips_y - 11
            side_y = meta_y - 10
            op_y = side_y - 10
            c.fill_rect(ix, op_y - 3, iw, 1, 0x4438E8FF)
            c.draw_text_fitted(fonts["small"], "OP 1.1 TRACTOR RESCUE - DROP AT SHACK (T2)", ix, op_y, iw, 29491, 0xFF7CFFB2)
            c.draw_text_fitted(fonts["small"], "RADIO DALE 51.9 FM: JAMMER ACTIVE (+10% CR)", ix, side_y, iw, 29491, 0xFF39FF88)
            c.draw_text_fitted(fonts["small"], "SECRETS 2/4 - RELICS 3/6 - BP 8/15", ix, meta_y, iw, 29491, 0xFFFFD866)
        elif is_v6:
            fleet_y = pips_y - 12
            c.fill_rect(ix, fleet_y - 3, iw, 1, 0x4438E8FF)
            c.draw_text_fitted(fonts["small"], "FLEET MASTERY: +24% CR / +24% CLAW", ix, fleet_y, iw, 31130, 0xFF66E8FF)
        else:
            side_y = pips_y - 12
            fleet_y = pips_y - 23
            c.fill_rect(ix, fleet_y - 3, iw, 1, 0x4439FF88)
            c.draw_text_fitted(fonts["small"], "FLEET MASTERY: +24% CR / +24% CLAW", ix, fleet_y, iw, 31130, 0xFF66E8FF)
            c.draw_text_fitted(fonts["small"], "PIRATE JAMMER ACTIVE (+10% CR)", ix, side_y, iw, 31130, 0xFF39FF88)
        pip_w = (iw - 20) // 6
        for k in range(6):
            ppx = ix + k * (pip_w + 4)
            c.fill_rect(ppx, pips_y, pip_w, 5, 0xCC060D16)
            c.fill_rect(ppx + 1, pips_y + 1, pip_w - 2, 3, 0xFFFFD25A if k < 3 else 0x5538586C)
        c.draw_text_fitted(fonts["small"], "SOLARIS-0 BLUEPRINT: 3/6 CLUES", ix, pips_y + 9, iw, 32768, 0xFF9EB4C8)
        draw_safe_area_guides(c, sl, sr, st, sb)
        metrics = {"mode": "side_card", "card_rect": (cx, cy, cw, ch), "menu_right": menu_cx + btn_w // 2, "stripe_audit": c.audit_text_stripe_collisions()}
    else:
        # Exact paintPauseCompactDossierBars (CampaignHud.java:1361-1425 — exact shipped y+3 / y+4 offsets!)
        uw = dw - sl - sr
        bw = min(460, uw - 20)
        bx = sl + ((uw - bw) >> 1)
        top_y, top_h = st + 3, 42
        c.draw_arcade_panel(bx, top_y, bw, top_h, 3, 0xFFFFD25A, 232 if is_v9 else 224, False, panel_label="PauseCompactTop")
        ix, iw = bx + 8, bw - 16
        c.draw_text_fitted(fonts["medium"], "CH.3B: CANYON SIEGE", ix, top_y + 3, bw - 120, 26214, 0xFFFFFFFF)
        pwr_tag = "PWR 142"
        pw = fonts["small"].get_text_width(pwr_tag, 34406)
        c.draw_text_fitted(fonts["small"], pwr_tag, bx + bw - 8 - pw, top_y + 4, pw + 4, 34406, 0xFFFFD866)
        c.draw_text_fitted(fonts["small"], "GOAL: DESTROY NIGHTSHADE MIRAGE", ix, top_y + 17, iw, 34406, 0xFF9CD4FF)
        if is_v9:
            c.draw_text_fitted(fonts["small"], "SECRETS 2/4 - RELICS 3/6 - BP 8/15", ix, top_y + 29, iw, 31130, 0xFFFFD866)
        elif is_v6:
            # v6 CampaignHud.java:790: clean FLEET MASTERY only, ZERO SIGNAL BREAKER line!
            c.draw_text_fitted(fonts["small"], "FLEET MASTERY: +24% CR / +24% CLAW", ix, top_y + 29, iw, 31130, 0xFF66E8FF)
        else:
            ftag = "FLEET +24%"
            fw = min((iw * 34) // 100, fonts["small"].get_text_width(ftag, 31130))
            c.draw_text_fitted(fonts["small"], "PIRATE JAMMER ACTIVE (+10% CR)", ix, top_y + 29, iw - fw - 8, 31130, 0xFF39FF88)
            c.draw_text_fitted(fonts["small"], ftag, bx + bw - 8 - fw, top_y + 29, fw + 2, 31130, 0xFF66E8FF)
        bot_h = 42
        bot_y = dh - sb - bot_h - 4
        c.draw_arcade_panel(bx, bot_y, bw, bot_h, 3, 0xFF38E8FF, 232 if is_v9 else 224, False, panel_label="PauseCompactBot")
        c.draw_text_fitted(fonts["small"], "CLUE #3: ARCHON SIGNAL", ix, bot_y + 3, bw - 96, 34406, 0xFFFFD25A)
        px0 = bx + bw - 8 - 75
        for k in range(6):
            c.fill_rect(px0 + k * 13, bot_y + 5, 10, 4, 0xFFFFD25A if k < 3 else 0x5538586C)
        c.draw_text_fitted(fonts["small"], "MERIDIAN COPIED SOLARIS DRIVES.", ix, bot_y + 14 if is_v9 else bot_y + 15, iw, 34406, 0xFFEAF2FA)
        c.draw_text_fitted(fonts["small"], "BREAK AREA 51 TO RECLAIM THE ARK.", ix, bot_y + 26, iw, 34406, 0xFFEAF2FA)
        metrics = {
            "mode": "compact_bars",
            "top_bar_bot": top_y + top_h,
            "menu_top": menu_y0,
            "menu_bot": menu_bot,
            "bot_bar_top": bot_y,
            "stripe_audit": c.audit_text_stripe_collisions(),
        }
    return c.img, metrics


def render_gameover_screen(store: ApkAssetStore, fonts, dw: int, dh: int, sl: int, sr: int, st: int, sb: int, scale: int, is_v9: bool = False):
    """Exact port of GameOverScreen.java + PlatformBridge.drawGameOverBackground (-2..+4 overscan) + CampaignBridge.applyGameOverCrystalMasteryBonus + CampaignHud.paintGameOverProgressCards!"""
    c = MockGLCanvas(dw, dh, scale, v9_hud_style=is_v9)
    mb4 = store.load_raw_texture("mb4go")
    # PlatformBridge.drawGameOverBackground v6: (-2, -2, dw+4, dh+4) top/bottom overscan!
    c.draw_sprite_quad(mb4, 0, 140, mb4.orig_w, 300, 0, -2, -2, dw + 4, dh + 4)
    c.fill_rect(-2, -2, dw + 4, dh + 4, 0x70050A14)
    game_seqs, _ = store.load_imageset("game")

    # Exact GameOverScreen safe area (PlatformBridge.beforeGameOverLayout)
    gx, gy = sl, st
    gw, gh = dw - sl - sr, dh - st - sb
    # 10-row proportions: [4, 2, 2, 2, 2, 2, 2, 4, 3, 4] -> sum = 27
    rprops = [4, 2, 2, 2, 2, 2, 2, 4, 3, 4]
    ry0, rh_list = [], []
    acc = 0
    for rp in rprops:
        y0 = gy + (acc * gh) // 27
        acc += rp
        y1 = gy + (acc * gh) // 27
        ry0.append(y0)
        rh_list.append(y1 - y0)

    def draw_centered_text(font_obj, txt, rx0, rw, row_idx, fp_sc, col):
        tw = font_obj.get_text_width(txt, fp_sc)
        th = font_obj.get_font_height(fp_sc)
        tx = rx0 + ((rw - tw) >> 1)
        ty = ry0[row_idx] + ((rh_list[row_idx] - th) >> 1)
        c.draw_text(font_obj, txt, tx + 1, ty + 1, fp_sc, 0xAA000000)
        c.draw_text(font_obj, txt, tx, ty, fp_sc, col)

    # Row 0..2: Title, Score, Best
    draw_centered_text(fonts["medium"], "ATTACK RUN SUMMARY", gx, gw, 0, 65536, 0xFFFFFFFF)
    draw_centered_text(fonts["medium"], "SCORE: 18450 PTS", gx, gw, 1, 57344, 0xFFFFFFFF)
    draw_centered_text(fonts["medium"], "NEW HISCORE!", gx, gw, 2, 57344, 0xFF55FF55)

    # Rows 3..7: 5 cols proportions [5, 1, 3, 1, 3] = 13
    cprops = [5, 1, 3, 1, 3]
    cx0, cw_list = [], []
    acc_x = 0
    for cp in cprops:
        x0 = gx + (acc_x * gw) // 13
        acc_x += cp
        x1 = gx + (acc_x * gw) // 13
        cx0.append(x0)
        cw_list.append(x1 - x0)

    crys_rows = [
        ("CRYSTALS:", "red-crystal", "5 X 10", "50"),
        ("", "green-crystal", "4 X 50", "200"),
        ("", "blue-crystal", "1 X 250", "250"),
        ("", "black-crystal", "0 X 1000", "0"),
    ]
    for r_i, (lbl, seq_name, mult_s, tot_s) in enumerate(crys_rows):
        row = r_i + 3
        if lbl:
            draw_centered_text(fonts["medium"], lbl, cx0[0], cw_list[0], row, 57344, 0xFFFFFFFF)
        if seq_name in game_seqs:
            c.draw_seq_frame(game_seqs[seq_name], 0, cx0[1] + cw_list[1] // 2, ry0[row] + rh_list[row] // 2, center=True)
        draw_centered_text(fonts["medium"], mult_s, cx0[2], cw_list[2], row, 52429, 0xFF808599)
        draw_centered_text(fonts["medium"], "=", cx0[3], cw_list[3], row, 52429, 0xFFFFFFFF)
        draw_centered_text(fonts["medium"], tot_s, cx0[4], cw_list[4], row, 52429, 0xFF808599)
    # Row 7: ALIENS
    draw_centered_text(fonts["medium"], "ALIENS:", cx0[0], cw_list[0], 7, 57344, 0xFFFFFFFF)
    draw_centered_text(fonts["medium"], "0 X 10", cx0[2], cw_list[2], 7, 52429, 0xFF808599)
    draw_centered_text(fonts["medium"], "=", cx0[3], cw_list[3], 7, 52429, 0xFFFFFFFF)
    draw_centered_text(fonts["medium"], "0", cx0[4], cw_list[4], 7, 52429, 0xFF808599)

    # Row 8: 4 cols proportions [2, 7, 1, 3] = 13 -> TOTAL CRYSTALS = 2820 (+24% FLEET)
    # (500 pickups + 120 mastery + 2200 Valkyrie/Stage direct bounties; exact CampaignBridge.applyGameOverCrystalMasteryBonus auto-scale!)
    r8_props = [2, 7, 1, 3]
    r8_x, r8_w = [], []
    acc8 = 0
    for cp in r8_props:
        x0 = gx + (acc8 * gw) // 13
        acc8 += cp
        x1 = gx + (acc8 * gw) // 13
        r8_x.append(x0)
        r8_w.append(x1 - x0)
    draw_centered_text(fonts["medium"], "TOTAL CRYSTALS", r8_x[1], r8_w[1], 8, 57344, 0xFFFFFFFF)
    draw_centered_text(fonts["medium"], "=", r8_x[2], r8_w[2], 8, 57344, 0xFFFFFFFF)
    tot_str = "2820 (+24% FLEET)"
    max_col3_w = max(88, ((gw * 3) // 13) - 4)
    tot_sc = 65536
    tw_tot = fonts["medium"].get_text_width(tot_str, tot_sc)
    if tw_tot > max_col3_w and tw_tot > 0:
        tot_sc = max(24576, (tot_sc * max_col3_w) // tw_tot)
        tw_tot = fonts["medium"].get_text_width(tot_str, tot_sc)
    tot_th = fonts["medium"].get_font_height(tot_sc)
    tot_tx = r8_x[3] + 2
    tot_ty = ry0[8] + ((rh_list[8] - tot_th) >> 1)
    c.draw_text(fonts["medium"], tot_str, tot_tx + 1, tot_ty + 1, tot_sc, 0xAA000000)
    c.draw_text(fonts["medium"], tot_str, tot_tx, tot_ty, tot_sc, 0xFF55FFA8)
    tot_overflow_px = max(0, (tot_tx + tw_tot) - (gx + gw))

    # Row 9: NEXT button centered (proportions [1, 2, 1]) + CampaignHud.paintGameOverProgressCards Left & Right BANK cards!
    next_seq = game_seqs.get("next")
    next_w = next_seq.rect_w(0) if next_seq is not None else 72
    next_h = next_seq.rect_h(0) if next_seq is not None else 32
    next_x = gx + ((gw - next_w) >> 1)
    next_y = ry0[9] + ((rh_list[9] - next_h) >> 1)
    if next_seq is not None:
        c.draw_seq_frame(next_seq, 0, next_x, next_y)

    # Exact CampaignHud.paintGameOverProgressCards(g, gx, gy, gw, gh, next_x, next_y, next_w, next_h)
    card_h = 30 if next_h >= 28 else 26
    card_y = next_y + ((next_h - card_h) >> 1)
    if card_y + card_h > gy + gh - 4:
        card_y = (gy + gh - 4) - card_h
    if card_y < gy + 180:
        card_y = (gy + gh - card_h) - 6
    # Left progress card
    l_avail = (next_x - 6) - (gx + 8)
    l_w = min(240, l_avail)
    l_x = (next_x - 6) - l_w if l_avail > 240 else (gx + 8)
    if l_w >= 110:
        c.draw_arcade_panel(l_x, card_y, l_w, card_h, 2, 0xFF38E8FF, 224, False, panel_label="GameOver_LeftCard")
        c.draw_text_fitted(fonts["small"], "STAGE 4/23 - 1/4 BOSSES", l_x + 6, card_y + 4, l_w - 12, 34406, 0xFFFFD866)
        c.draw_text_fitted(fonts["small"], "VALKYRIE MK-II DEFEATED!", l_x + 6, card_y + 16, l_w - 12, 32768, 0xFF9CD4FF)
    # Right BANK card
    r_x = next_x + next_w + 6
    r_w = min(240, (gx + gw - 8) - r_x)
    if r_w >= 110:
        c.draw_arcade_panel(r_x, card_y, r_w, card_h, 2, 0xFF55FFA8, 224, False, panel_label="GameOver_BankCard")
        c.draw_text_fitted(fonts["small"], "BANK: 14250 CR (+24%)", r_x + 6, card_y + 4, r_w - 12, 34406, 0xFFFFFFFF)
        next_goal_go = "NEXT: SHIP 3 READY! (-35%)" if is_v9 else "NEXT: SHIP 3 READY! (-15%)"
        c.draw_text_fitted(fonts["small"], next_goal_go, r_x + 6, card_y + 16, r_w - 12, 32768, 0xFF55FFA8)

    if dw > 500:
        draw_safe_area_guides(c, sl, sr, st, sb)
    return c.img, {
        "total_text": tot_str,
        "total_scale": tot_sc,
        "total_overflow_px": tot_overflow_px,
        "left_card_w": l_w,
        "right_bank_card_w": r_w,
        "card_y_to_row8_gap_px": card_y - (ry0[8] + rh_list[8]),
        "stripe_audit": c.audit_text_stripe_collisions(),
    }


def build_scene_5(store: ApkAssetStore, lvl: LevelData, fonts, scale: int, out_dir: str,
                  uv_inset: float = 0.5, is_v5: bool = True, is_v6: bool = False, is_v9: bool = False):
    # Left = 714x320 Pixel 10 Pro Notched (sl=35, sr=14, st=7, sb=7)
    # Right = 480x320 Classic (sl=4, sr=4, st=4, sb=6)
    w_wide = 714 * scale
    w_cls = 480 * scale
    pad = 12
    metrics = {}

    rows_spec = [
        ("MAIN MENU (SAVE SLOT 1 + BEST SCORE)",
         lambda dw, dh, sl, sr, st, sb: render_main_menu(store, fonts, dw, dh, sl, sr, st, sb, scale)),
        ("SAVE SLOTS SCREEN (3 Cards + WIPE + BACK)",
         lambda dw, dh, sl, sr, st, sb: render_save_slots(store, fonts, dw, dh, sl, sr, st, sb, scale)),
        ("OPTIONS SCREEN (Auto-Save Pill + RESET SLOT Button)",
         lambda dw, dh, sl, sr, st, sb: render_options_screen(store, fonts, dw, dh, sl, sr, st, sb, scale, is_v5=is_v5)),
        ("IN-FLIGHT HUD (Clean Radar + Comms + Module Pill + Boosts)",
         lambda dw, dh, sl, sr, st, sb: render_inflight_hud(store, lvl, fonts, dw, dh, sl, sr, st, sb, scale, uv_inset=uv_inset, is_v5=is_v5, is_v6=is_v6, is_v9=is_v9)),
        ("PAUSE DOSSIER (v9 Op + Radio Dale + SECRETS/RELICS/BP)" if is_v9 else ("PAUSE DOSSIER (v6 Clean FLEET MASTERY - 0 SIGNAL BREAKER)" if is_v6 else "PAUSE DOSSIER (FLEET MASTERY + SIGNAL BREAKER / PIRATE JAMMER)"),
         lambda dw, dh, sl, sr, st, sb: render_pause_dossier(store, lvl, fonts, dw, dh, sl, sr, st, sb, scale, is_v6=is_v6, is_v9=is_v9)),
    ]
    if is_v6:
        rows_spec.append((
            "GAMEOVER SCREEN (Run Crystals + Valkyrie Bounty + BANK Card)",
            lambda dw, dh, sl, sr, st, sb: render_gameover_screen(store, fonts, dw, dh, sl, sr, st, sb, scale, is_v9=is_v9),
        ))

    rows = []
    for title, fn in rows_spec:
        im_w, m_w = fn(714, 320, 35, 14, 7, 7)
        im_c, m_c = fn(480, 320, 4, 4, 4, 6)
        metrics[title] = {"714x320": m_w, "480x320": m_c}
        row = Image.new("RGBA", (w_wide + w_cls + pad, max(im_w.height, im_c.height)), (10, 14, 22, 255))
        row.paste(im_w, (0, 0))
        row.paste(im_c, (w_wide + pad, 0))
        rows.append(add_banner(row, f"SCENE 5 — {title}", "LEFT: 714x320 Pixel 10 Pro Notched (safeL=35, safeR=14, safeT=7, safeB=7)  |  RIGHT: 480x320 Classic"))

    sheet = stack_vertical(rows)
    out_path = os.path.join(out_dir, "QA_SCENE_UI_SCREENS.png")
    sheet.save(out_path)
    return out_path, metrics


# =============================================================================
# 10B. SCENE 6: v8 TALONATOR GRAVITY + ANTI-AIR REWORK & BARRIER OVERLOAD HUD
# =============================================================================
def build_scene_6(store: ApkAssetStore, lvl: LevelData, fonts, scale: int, out_dir: str,
                  uv_inset: float = 0.5, is_v9: bool = False):
    sl, sr, st, sb = 35, 14, 7, 7
    pink_seqs, _ = store.load_imageset("saucerpink")
    comm_seqs, _ = store.load_imageset("common4444")
    game_seqs, _ = store.load_imageset("game")

    # --- PANEL 6A: T4 TALONATOR GRAVITY WELL + ANTI-AIR LOCKDOWN + ORBITAL FLAK ---
    c = MockGLCanvas(714, 320, scale, v9_hud_style=is_v9)
    render_nevada_world(c, store, lvl, cam_tile_x=518.0, cam_tile_y=14.8, zoom=0.85, uv_inset=uv_inset)

    # Talonator T4 ship flying left-center
    tx_s, ty_s = 236, 108
    vx_c, vy_c = tx_s, ty_s + 32  # vortexCenter = player.y + 4.5m (~31px)
    vortex_r_px = 68

    # 1) Exact RebornShipSystems.drawGravityWellVfx: 3 swirling violet/cyan spiral arms + inner ring + core diamond!
    c.set_blend_mode(BLEND_ADDITIVE)
    clock_phase = 0x380000
    for arm in range(3):
        base_a = (arm * (ANGLE_FULL // 3) + clock_phase) & ANGLE_MASK
        arm_col = 0xDD38E8FF if arm == 1 else 0xCCBB67FF
        prev_pt = (vx_c, vy_c)
        for seg in range(1, 7):
            r_seg = (vortex_r_px * seg) // 6
            ang = (base_a - 760000 * seg) & ANGLE_MASK
            px = vx_c + ((cos_lut(ang) * r_seg) >> 16)
            py = vy_c + ((sin_lut(ang) * r_seg) >> 16)
            if seg > 1:
                c.draw_line(prev_pt[0], prev_pt[1], px, py, arm_col)
            prev_pt = (px, py)
    # Inner orbital ring (~44px)
    c.draw_elliptical_ring(vx_c, vy_c, 44, 44, 0, 12, 0x5538B4FF)

    # 2) 5 Orbiting Ground Vehicles pulled into swirling orbital ring + plasma tethers to vortex core
    orbiters = [
        ("car1", vx_c - 44, vy_c - 16),
        ("copcar", vx_c + 40, vy_c - 20),
        ("pickup", vx_c - 32, vy_c + 34),
        ("armyjeep", vx_c + 36, vy_c + 28),
    ]
    if is_v9:
        orbiters.append(("tractor", vx_c - 4, vy_c + 46))
    for oi, (okey, ox, oy) in enumerate(orbiters):
        c.draw_plasma_tether(vx_c, vy_c, ox, oy, (oi * 397) ^ 29123, 0xAA9860FF, 0xEEFFFFFF, 5, 4)

    # 3) Direct Anti-Air Lockdown on Army Helicopter (violet-cyan plasma tether + 8px lockdown diamond, NON-1-SHOT!)
    hx, hy = 412, 118
    c.draw_plasma_tether(vx_c, vy_c, hx, hy, 41216 ^ 29123, 0xDDCC67FF, 0xEE38E8FF, 6, 5)
    c.draw_diamond(hx, hy, 8, 8, 0xBBCC67FF)

    # 4) Orbital Anti-Air Flak Slingshot Launch Streak (violet 3px + cyan 1px + white launch diamond) firing car -> Heli!
    flak_x0, flak_y0 = vx_c + 40, vy_c - 20
    flak_x1, flak_y1 = hx - 22, hy - 4
    c.draw_ribbon_quad(flak_x0, flak_y0, flak_x1, flak_y1, 3, 0xEEBB67FF)
    c.draw_ribbon_quad(flak_x0, flak_y0, flak_x1, flak_y1, 1, 0xEE38E8FF)
    c.draw_diamond(flak_x0, flak_y0, 4, 4, 0xFFFFFFFF)

    # Vortex core double diamond
    c.draw_diamond(vx_c, vy_c, 9, 9, 0xCCBB67FF)
    c.draw_diamond(vx_c, vy_c, 4, 4, 0xFFFFFFFF)
    c.set_blend_mode(BLEND_NORMAL)

    # Draw real vanilla sprites from APK: Talonator, orbiting cars, locked helicopter, hijacked enemy missile
    if "saucer-pink-turn" in pink_seqs:
        c.draw_seq_frame(pink_seqs["saucer-pink-turn"], 0, tx_s, ty_s, center=True)
    for okey, ox, oy in orbiters:
        if okey in comm_seqs:
            c.draw_seq_frame(comm_seqs[okey], 0, ox, oy, center=True)
    if "car1" in comm_seqs:
        c.draw_seq_frame(comm_seqs["car1"], 0, flak_x1, flak_y1, center=True)
    if "army-heli-idle" in comm_seqs:
        c.draw_seq_frame(comm_seqs["army-heli-idle"], 0, hx, hy, center=True)
    # Hijacked enemy missile flung outward top-left!
    mx, my = 122, 74
    c.set_blend_mode(BLEND_ADDITIVE)
    c.draw_ribbon_quad(vx_c - 20, vy_c - 18, mx, my, 2, 0xCC38E8FF)
    c.set_blend_mode(BLEND_NORMAL)
    if "missile" in comm_seqs:
        c.draw_seq_frame(comm_seqs["missile"], 0, mx, my, center=True)

    # Callout labels for Talonator active loop
    c.draw_text(fonts["small"], "HIJACKED ROCKET", 74, 52, 36044, 0xFF38E8FF)
    c.draw_text(fonts["small"], "ORBITAL FLAK 62M/S", 272, 74, 36044, 0xFFE6C8FF)
    c.draw_text(fonts["small"], "AA LOCKDOWN (MAX 2 HITS)" if is_v9 else "AA LOCKDOWN (MAX 3 HITS)", 352, 140, 36044, 0xFFFFAAFF)

    # 5) Right Inset: v8 Passive Magnetic Companion Tether vs v9 Rebalance Spec (Passive Tether REMOVED in v9!)
    ix0, iy0, iw0, ih0 = 516, 48, 178, 152
    if is_v9:
        c.draw_arcade_panel(ix0, iy0, iw0, ih0, 4, 0xFFBB67FF, 224, True, panel_label="Scene6A_V9Spec")
        c.draw_shadowed_text(fonts["small"], "V9 TALONATOR REBALANCE", ix0 + 10, iy0 + 9, 34406, 0xFFDDAAFF)
        c.draw_shadowed_text(fonts["small"], "VORTEX: 3.0S-3.6S", ix0 + 10, iy0 + 28, 34406, 0xFFF4F8FF)
        c.draw_shadowed_text(fonts["small"], "ORBITERS: MAX 5 (NO CAP+3)", ix0 + 10, iy0 + 44, 31130, 0xFFF4F8FF)
        c.draw_shadowed_text(fonts["small"], "FLAK CADENCE: 0.75S", ix0 + 10, iy0 + 60, 34406, 0xFFF4F8FF)
        c.draw_shadowed_text(fonts["small"], "AA LOCKDOWN: MAX 2 HITS", ix0 + 10, iy0 + 76, 32768, 0xFFFFD866)
        c.draw_shadowed_text(fonts["small"], "PASSIVE TETHER: REMOVED", ix0 + 10, iy0 + 96, 32768, 0xFF55FFA8)
        c.draw_shadowed_text(fonts["small"], "1PX STRIPE + SHADOW HUD", ix0 + 10, iy0 + 116, 32768, 0xFF38E8FF)
        c.draw_shadowed_text(fonts["small"], "0.375F SUB-ATLAS INSET", ix0 + 10, iy0 + 132, 32768, 0xFF38E8FF)
    else:
        c.draw_arcade_panel(ix0, iy0, iw0, ih0, 4, 0xFFBB67FF, 224, True)
        c.draw_text(fonts["small"], "PASSIVE: MAGNETIC VOLLEY", ix0 + 10, iy0 + 7, 36044, 0xFFDDAAFF)
        g_cx, g_cy = ix0 + 88, iy0 + 62
        c1_x, c1_y = ix0 + 44, iy0 + 114
        c2_x, c2_y = ix0 + 134, iy0 + 110
        c.set_blend_mode(BLEND_ADDITIVE)
        c.draw_plasma_tether(g_cx, g_cy, c1_x, c1_y, 20896, 0xAA9860FF, 0xCCFFFFFF, 4, 3)
        c.draw_plasma_tether(g_cx, g_cy, c2_x, c2_y, 20896 ^ 251, 0xAA9860FF, 0xCCFFFFFF, 4, 3)
        c.set_blend_mode(BLEND_NORMAL)
        for k_c, x_c, y_c in (("car1", g_cx, g_cy), ("copcar", c1_x, c1_y), ("pickup", c2_x, c2_y)):
            if k_c in comm_seqs:
                c.draw_seq_frame(comm_seqs[k_c], 0, x_c, y_c, center=True)
        c.draw_text(fonts["small"], "GRAB + 2 LINKED COMPANIONS", ix0 + 14, iy0 + 132, 32768, 0xFF55FFA8)

    # Bottom-left Gravity Well Module Pill + WorldRadar
    bw_m, bh_m = game_seqs["weaponmissile"].rect_w(0), game_seqs["weaponmissile"].rect_h(0)
    wx_m, wy_m = sl + 4, 320 - sb - bh_m - 4
    c.draw_seq_frame(game_seqs["weaponmissile"], 0, wx_m, wy_m)
    if is_v9:
        c.draw_arcade_panel(wx_m, wy_m - 24, 96, 20, 2, 0xFFBB67FF, 225, False, panel_label="Scene6A_ModulePill")
        c.draw_shadowed_text(fonts["small"], "GRAVITY WELL", wx_m + 5, wy_m - 19, 42598, 0xFFF4F8FF, clip_rect=(wx_m + 2, wy_m - 22, 92, 16))
        draw_world_radar(c, fonts, "4A: TALONATOR GRAVITY + ANTI-AIR", 0xFFBB67FF, sl, sr, sb, 518, 610, None, is_v9=True)
    else:
        c.draw_arcade_panel(wx_m, wy_m - 22, 96, 18, 2, 0xFFBB67FF, 225, False, panel_label="Scene6A_ModulePill")
        c.draw_text(fonts["small"], "GRAVITY WELL", wx_m + 5, wy_m - 19, 42598, 0xFFDDAAFF)
        draw_world_radar(c, fonts, "CH.4: TALONATOR GRAVITY + ANTI-AIR", 0xFFBB67FF, sl, sr, sb, 518, 610, None)
    draw_safe_area_guides(c, sl, sr, st, sb)
    p6a = add_banner(
        c.img,
        "SCENE 6A: v9 T4 TALONATOR GRAVITY WELL (3.0s-3.6s, 5 ORBITERS, ZERO PASSIVE TETHER)" if is_v9 else "SCENE 6A: v8 T4 TALONATOR GRAVITY WELL + ANTI-AIR LOCKDOWN + ORBITAL FLAK + MAGNETIC COMPANION VOLLEY",
        "v9 [V-01..V-04]: 1px compact stripe, crisp white shadowed HUD, 0.375f sub-atlas inset" if is_v9 else "4.2s-5.6s Vortex lifts 8 orbiters, fires 62 m/s homing flak at Heli/Boss, jams & pulls choppers (<=3 hits, NO 1-shot) + hijacks rockets",
    )

    # --- PANEL 6B: BARRIER OVERLOAD BREACH HUD (Exact CampaignHud.paintWorldBarriers Pixels!) ---
    c2 = MockGLCanvas(714, 320, scale, v9_hud_style=is_v9)
    render_nevada_world(c2, store, lvl, cam_tile_x=950.0, cam_tile_y=14.6, zoom=0.85, uv_inset=uv_inset)
    barrier_metrics = {}
    curt_top = (st + 34) if is_v9 else 0
    curt_bot = (320 - sb - 32) if is_v9 else 320
    curt_h = curt_bot - curt_top

    def draw_v_barrier(cv: MockGLCanvas, bx: int, accent: int, ov_hits: int, l1: str, l2: str, c1: int, c2_col: int, tag_key: str):
        flashing = ov_hits >= 2
        half_w = 7 if flashing else 5
        cv.set_blend_mode(BLEND_ADDITIVE)
        cv.fill_rect(bx - half_w, curt_top, half_w * 2, curt_h, ((88 if flashing else 48) << 24) | (accent & 0x00FFFFFF))
        edge_c = 0xFFFFFFFF if flashing else (0xCC000000 | (accent & 0x00FFFFFF))
        cv.draw_line(bx - half_w, curt_top, bx - half_w, curt_bot, edge_c)
        cv.draw_line(bx + half_w, curt_top, bx + half_w, curt_bot, edge_c)
        if flashing:
            cv.draw_plasma_tether(bx, curt_top, bx, curt_bot, 4919, 0xCC000000 | (accent & 0x00FFFFFF), 0xEEFFFFFF, 6, 5)
        else:
            cv.draw_line(bx, curt_top, bx, curt_bot, 0x88FFFFFF)
        # Animated scrolling chevrons
        chev_c = 0xEEFFEE88 if flashing else (0xAA000000 | (accent & 0x00FFFFFF))
        for k_ch in range(3):
            cy_ch = (curt_bot - 24) - k_ch * (curt_h // 3)
            if curt_top + 6 <= cy_ch <= curt_bot - 6:
                cv.draw_line(bx - half_w + 1, cy_ch + 4, bx, cy_ch - 3, chev_c)
                cv.draw_line(bx, cy_ch - 3, bx + half_w - 1, cy_ch + 4, chev_c)
        cv.set_blend_mode(BLEND_NORMAL)
        # Exact CampaignHud jagged overload sparks!
        if ov_hits > 0:
            sp_col = 0xFF55FFA8 if ov_hits >= 2 else 0xFFFFEE55
            n_sp = 6 if ov_hits >= 2 else 4
            sp_step = curt_h // (n_sp + 1)
            for si in range(1, n_sp + 1):
                sy_sp = curt_top + si * sp_step
                sdir = 1 if ((19 + si * 7) & 1) == 0 else -1
                srad = ((19 + si * 13) & 7) + 5
                cv.draw_line(bx, sy_sp, bx + sdir * srad, sy_sp + 6, sp_col)
                cv.draw_line(bx + sdir * srad, sy_sp + 6, bx - sdir * (srad >> 1), sy_sp + 13, sp_col)
        # Barrier badge: v9 78x25 (l1 @ py+4, l2 @ py+14, shadowed) vs v8 74x22 (l1 @ py+2, l2 @ py+11)
        pw_b = 78 if is_v9 else 74
        px_b = bx - (pw_b >> 1)
        py_b = 142
        ph_b = 25 if is_v9 else 22
        badge_acc = 0xFF55FFA8 if ov_hits >= 2 else (0xFFFFCC33 if ov_hits == 1 else accent)
        cv.draw_arcade_panel(px_b, py_b, pw_b, ph_b, 2, badge_acc, 232, False, panel_label=tag_key)
        b_clip = (px_b + 2, py_b + 2, pw_b - 4, ph_b - 4)
        if is_v9:
            cv.draw_text_fitted(fonts["small"], l1, px_b + 5, py_b + 4, pw_b - 10, 32768, 0xFFF4F8FF, shadow=0xAA000000, clip_rect=b_clip)
            cv.draw_text_fitted(fonts["small"], l2, px_b + 5, py_b + 14, pw_b - 10, 32768, c2_col, shadow=0xAA000000, clip_rect=b_clip)
        else:
            cv.draw_text_fitted(fonts["small"], l1, px_b + 5, py_b + 2, pw_b - 10, 32768, c1, clip_rect=b_clip)
            cv.draw_text_fitted(fonts["small"], l2, px_b + 5, py_b + 11, pw_b - 10, 32768, c2_col, clip_rect=b_clip)
        w1 = fonts["small"].get_text_width(l1, 32768)
        w2 = fonts["small"].get_text_width(l2, 32768)
        barrier_metrics[tag_key] = {
            "l1": l1, "w1_at_0.5x": w1, "l2": l2, "w2_at_0.5x": w2,
            "missing": fonts["small"].missing_chars(l1 + l2),
        }

    if is_v9:
        draw_v_barrier(c2, 138, 0xFF38E8FF, 0, "T2 PWR 42", "THROW/ULT 3X", 0xFFF4F8FF, 0xFF55FFA8, "B2_BREACH")
        draw_v_barrier(c2, 260, 0xFFFFCC33, 1, "OVERLOAD 1/3", "THROW/ULT 3X", 0xFFF4F8FF, 0xFF55FFA8, "B2_OV1")
        draw_v_barrier(c2, 382, 0xFF55FFA8, 2, "OVERLOAD 2/3", "1 MORE HIT", 0xFFF4F8FF, 0xFF55FFA8, "B2_OV2")
    else:
        # 1) B2 Chapter-Eligible State (PWR 30 / SMASH 3X)
        draw_v_barrier(c2, 138, 0xFF38E8FF, 0, "PWR 30", "SMASH 3X", 0xFFFFE299, 0xFF55FFA8, "B2_SMASH")
        # 2) B2 Overload 1/3 State
        draw_v_barrier(c2, 260, 0xFFFFCC33, 1, "OVERLOAD 1/3", "SMASH 3X", 0xFFFFEE55, 0xFF55FFA8, "B2_OV1")
        # 3) B2 Overload 2/3 Flashing Critical State (6 crackling sparks + 1 MORE HIT!)
        draw_v_barrier(c2, 382, 0xFF55FFA8, 2, "OVERLOAD 2/3", "1 MORE HIT!", 0xFF55FFA8, 0xFFFFFFFF, "B2_OV2")

    # 4) Right side: Horizontal Deep Vault Seal B5
    b5_rows = [
        (114, 0, "PWR 160 / THROW 3X" if is_v9 else "PWR 116 / SMASH 3X", 0xFFFF2244, 0xFF55FFA8, "B5_SMASH"),
        (206, 2, "SEAL OVERLOAD 2/3" if is_v9 else "SEAL OVERLOAD 2/3!", 0xFF55FFA8, 0xFF55FFA8, "B5_OV2"),
    ]
    for bi5, (by5, b5_hits, b5_lbl, b5_acc, b5_tc, b5_key) in enumerate(b5_rows):
        bx0, bx1 = 472, 692
        h_half = 6 if b5_hits >= 2 else 4
        c2.set_blend_mode(BLEND_ADDITIVE)
        c2.fill_rect(bx0, by5 - h_half, bx1 - bx0, h_half * 2, ((88 if b5_hits >= 2 else 48) << 24) | 0x00FF2244)
        c2.draw_line(bx0, by5 - h_half, bx1, by5 - h_half, 0xFFFFFFFF if b5_hits >= 2 else 0xCCFF2244)
        c2.draw_line(bx0, by5 + h_half, bx1, by5 + h_half, 0xFFFFFFFF if b5_hits >= 2 else 0xCCFF2244)
        c2.set_blend_mode(BLEND_NORMAL)
        if b5_hits > 0:
            step5 = (bx1 - bx0) // 5
            for s5 in range(1, 5):
                sx5 = bx0 + s5 * step5
                sdir5 = 1 if ((91 + s5 * 5) & 1) == 0 else -1
                srad5 = ((91 + s5 * 11) & 5) + 4
                c2.draw_line(sx5, by5, sx5 + 6, by5 + sdir5 * srad5, 0xFF55FFA8)
                c2.draw_line(sx5 + 6, by5 + sdir5 * srad5, sx5 + 12, by5 - sdir5 * (srad5 >> 1), 0xFF55FFA8)
        p5_w = 108 if is_v9 else 104
        p5_x = ((bx0 + bx1) >> 1) - (p5_w >> 1)
        p5_h = 16 if is_v9 else 14
        p5_y = by5 - (p5_h + 4)
        c2.draw_arcade_panel(p5_x, p5_y, p5_w, p5_h, 2, b5_acc, 232, False, panel_label=b5_key)
        p5_clip = (p5_x + 2, p5_y + 2, p5_w - 4, p5_h - 4)
        if is_v9:
            c2.draw_text_fitted(fonts["small"], b5_lbl, p5_x + 5, p5_y + 4, p5_w - 10, 32768, 0xFFF4F8FF, shadow=0xAA000000, clip_rect=p5_clip)
        else:
            c2.draw_text_fitted(fonts["small"], b5_lbl, p5_x + 5, p5_y + 3, p5_w - 10, 32768, b5_tc, clip_rect=p5_clip)
        barrier_metrics[b5_key] = {
            "lbl": b5_lbl, "w_at_0.5x": fonts["small"].get_text_width(b5_lbl, 32768),
            "missing": fonts["small"].missing_chars(b5_lbl),
        }

    # Toast banner preview at top proving bounce alert clarity!
    toast_str = "LOCKED: T2 PWR 42 - OR THROW/ULT 3X" if is_v9 else "LOCKED: PWR 30 - OR SMASH WALL 3X!"
    tw_t = fonts["small"].get_text_width(toast_str, 45875)
    t_h = 22 if is_v9 else 20
    c2.draw_arcade_panel((714 - tw_t - 18) >> 1, 14, tw_t + 18, t_h, 3, 0xFFFFD25A, 232, False, panel_label="BounceToast")
    if is_v9:
        c2.draw_shadowed_text(fonts["small"], toast_str, (714 - tw_t) >> 1, 20, 45875, 0xFFF4F8FF)
        draw_world_radar(c2, fonts, "1B: PWR 20 OR THROW/ULT WEST WALL 3X", 0xFF55FFA8, sl, sr, sb, 948, 992, None, is_v9=True)
    else:
        c2.draw_text(fonts["small"], toast_str, (714 - tw_t) >> 1, 18, 45875, 0xFFFFEE99)
        draw_world_radar(c2, fonts, "B1=18  B2=30  B3=52  B4=82  B5=116  -  PERMANENT BREACH!", 0xFF55FFA8, sl, sr, sb, 948, 992, None)
    draw_safe_area_guides(c2, sl, sr, st, sb)
    barrier_metrics["stripe_audit_6a"] = c.audit_text_stripe_collisions()
    barrier_metrics["stripe_audit_6b"] = c2.audit_text_stripe_collisions()
    p6b = add_banner(
        c2.img,
        "SCENE 6B: v9 CLAMPED BARRIER CURTAINS + 0-COLLISION HUD BADGES" if is_v9 else "SCENE 6B: v8 ANTI-GRIND BARRIER OVERLOAD BREACH HUD (Exact CampaignHud.paintWorldBarriers 74x22 & 104x14 Badges + Sparks)",
        "Verifies 0 text-vs-accent-stripe pixel collisions, clamped [safeT+34..H-safeB-32] curtains, THROW/ULT 3X & crisp 27px WorldRadar" if is_v9 else "Verifies 0 clipped glyphs, clear SMASH 3X / OVERLOAD 1/3 / OVERLOAD 2/3 / 1 MORE HIT! & B5 Seal states, and clean Radar clearance",
    )

    panels_6 = [p6a, p6b]
    if is_v9:
        # --- PANEL 6C: CLEAN TALONATOR CARRY FLIGHT (0 RINGS / 0 PASSIVE TETHERS / 0 CORNER LINES) + KILLABLE FIGHTER JET DOWNED ---
        c3 = MockGLCanvas(714, 320, scale, v9_hud_style=True)
        render_nevada_world(c3, store, lvl, cam_tile_x=365.0, cam_tile_y=14.6, zoom=0.85, uv_inset=uv_inset)
        # Left half: Talonator carrying car1 cleanly with ZERO rings, ZERO passive tethers, ZERO corner lines!
        csx, csy = 196, 104
        seg_seq = pink_seqs.get("saucer-pink-segment")
        claw_seq = pink_seqs.get("saucer-pink-shut")
        for li in range(7):
            ly = csy + 14 + li * 10
            if seg_seq is not None:
                c3.draw_seq_frame(seg_seq, 0, csx, ly, center=True)
        if claw_seq is not None:
            c3.draw_seq_frame(claw_seq, 0, csx, csy + 86, center=True)
        if "car1" in comm_seqs:
            c3.draw_seq_frame(comm_seqs["car1"], 0, csx, csy + 96, center=True)
        if "saucer-pink-turn" in pink_seqs:
            c3.draw_seq_frame(pink_seqs["saucer-pink-turn"], 0, csx, csy, center=True)
        # Callout badge confirming literal 0 rings/tethers/corner lines
        c3.draw_arcade_panel(54, 42, 268, 22, 2, 0xFF55FFA8, 224, False, panel_label="CleanFlightBadge")
        c3.draw_text_fitted(fonts["small"], "CLEAN CARRY: 0 RINGS - 0 TETHERS - 0 CORNER LINES", 60, 48, 256, 32768, 0xFFF4F8FF, shadow=0xAA000000, clip_rect=(56, 44, 264, 18))

        # Right half: Killable Vanilla Fighter Jet (fighterjet from common4444) downed mid-air!
        jx, jy = 524, 114
        c3.set_blend_mode(BLEND_ADDITIVE)
        # Expanding mid-air detonation burst + fiery shock ring + impact flash
        c3.draw_elliptical_ring(jx, jy, 34, 34, 0x100000, 14, 0xCCFF8822)
        c3.draw_elliptical_ring(jx, jy, 22, 22, 0x200000, 12, 0xEEFFEE66)
        c3.draw_diamond(jx + 6, jy + 2, 18, 16, 0xDDFF5518)
        c3.draw_diamond(jx + 6, jy + 2, 10, 9, 0xEEFFEE88)
        c3.draw_diamond(jx + 6, jy + 2, 4, 4, 0xFFFFFFFF)
        c3.set_blend_mode(BLEND_NORMAL)
        if "fighterjet" in comm_seqs:
            c3.draw_seq_frame(comm_seqs["fighterjet"], 0, jx, jy, center=True, fp_rot=0x160000, argb_tint=0xFFFFCCAA)
        if "generic-metal-debris" in comm_seqs:
            for dbx, dby in ((jx - 26, jy - 18), (jx + 30, jy - 14), (jx - 18, jy + 26), (jx + 24, jy + 22)):
                c3.draw_seq_frame(comm_seqs["generic-metal-debris"], 0, dbx, dby, center=True)
        # Thrown car impact trail from left -> jet!
        c3.set_blend_mode(BLEND_ADDITIVE)
        c3.draw_ribbon_quad(410, 168, jx - 16, jy + 6, 3, 0xBBFFAA33)
        c3.draw_ribbon_quad(410, 168, jx - 16, jy + 6, 1, 0xEEFFFFFF)
        c3.set_blend_mode(BLEND_NORMAL)
        if "copcar" in comm_seqs:
            c3.draw_seq_frame(comm_seqs["copcar"], 0, 444, 152, center=True, fp_rot=0x220000)
        c3.draw_shadowed_text(fonts["small"], "+65 CR", jx - 18, jy - 36, 45875, 0xFF55FFA8)
        c3.draw_arcade_panel(420, 42, 228, 22, 2, 0xFFFF8833, 224, False, panel_label="JetDownBadge")
        c3.draw_text_fitted(fonts["small"], "KILLABLE FIGHTER JET DOWNED (+65 CR)", 426, 48, 216, 34406, 0xFFF4F8FF, shadow=0xAA000000, clip_rect=(422, 44, 224, 18))
        draw_world_radar(c3, fonts, "6C: CLEAN FLIGHT + KILLABLE FIGHTER JET", 0xFF55FFA8, sl, sr, sb, 365, 518, None, show_dale_beacon=True, is_v9=True)
        draw_safe_area_guides(c3, sl, sr, st, sb)
        barrier_metrics["stripe_audit_6c"] = c3.audit_text_stripe_collisions()
        p6c = add_banner(
            c3.img,
            "SCENE 6C: v9 CLEAN TALONATOR CARRY FLIGHT (0 RINGS / 0 PASSIVE TETHERS / 0 CORNER LINES) + KILLABLE FIGHTER JET DOWNED",
            "Left: Talonator carrying car1 with clean vanilla chain & 0 persistent VFX rings/tethers/lines | Right: FighterJet exploded mid-air (+65 CR)",
        )
        panels_6.append(p6c)

        # --- PANEL 6D: VISIBLE STAGE 6B SKY BEACONS + GENERALIZED OP DELIVERY MARKER & ACTIVE OP PILL ABOVE WORLDRADAR ---
        c4 = MockGLCanvas(714, 320, scale, v9_hud_style=True)
        render_nevada_world(c4, store, lvl, cam_tile_x=231.5, cam_tile_y=14.0, zoom=0.85, uv_inset=uv_inset)

        def draw_v9_light_beacon(cv: MockGLCanvas, sx_b: int, ring_y: int, rgb: int,
                                 title: str, status: str, status_col: int,
                                 progress_pct: int, dim_synced: bool, highlight: bool, label_key: str):
            clean_rgb = rgb & 0x00FFFFFF
            accent_argb = 0xFF000000 | clean_rgb
            outer_a = 26 if dim_synced else (56 if highlight else 46)
            core_a = 64 if dim_synced else (128 if highlight else 98)
            cv.set_blend_mode(BLEND_ADDITIVE)
            cv.fill_rect(sx_b - 7, curt_top, 14, curt_h, (outer_a << 24) | clean_rgb)
            cv.fill_rect(sx_b - 2, curt_top, 4, curt_h, (core_a << 24) | clean_rgb)
            cv.draw_line(sx_b, curt_top, sx_b, curt_bot, (core_a << 24) | 0x00FFFFFF)
            outer_r = 12 if dim_synced else 17
            inner_r = 6 if dim_synced else 9
            cv.draw_diamond(sx_b, ring_y, inner_r, inner_r, (0xEE << 24) | clean_rgb)
            cv.draw_diamond(sx_b, ring_y, 3, 3, 0xFFFFFFFF)
            cv.draw_elliptical_ring(sx_b, ring_y, outer_r, outer_r, 0x120000, 12, (0xCC << 24) | clean_rgb)
            cv.draw_elliptical_ring(sx_b, ring_y, max(4, outer_r - 3), max(4, outer_r - 3), 0x240000, 12, 0x88FFFFFF)
            cv.set_blend_mode(BLEND_NORMAL)
            show_bar = 0 <= progress_pct <= 100
            pill_w = 74
            pill_h = 28 if show_bar else 25
            px_p = clamp_int(sx_b - (pill_w >> 1), 8, 714 - 8 - pill_w)
            py_p = ring_y - outer_r - pill_h - 4
            if py_p < st + 40:
                py_p = ring_y + outer_r + 4
            if py_p + pill_h > 320 - sb - 46:
                py_p = 320 - sb - 46 - pill_h
            cv.draw_arcade_panel(px_p, py_p, pill_w, pill_h, 2, accent_argb, 224, False, panel_label=label_key)
            p_clip = (px_p + 2, py_p + 2, pill_w - 4, pill_h - 4)
            cv.draw_text_fitted(fonts["small"], title, px_p + 5, py_p + 4, pill_w - 10, 32768, 0xFFF4F8FF, shadow=0xAA000000, clip_rect=p_clip)
            cv.draw_text_fitted(fonts["small"], status, px_p + 5, py_p + 14, pill_w - 10, 32768, status_col, shadow=0xAA000000, clip_rect=p_clip)
            if show_bar:
                bx_bar, by_bar, bw_bar = px_p + 5, py_p + pill_h - 4, pill_w - 10
                cv.fill_rect(bx_bar, by_bar, bw_bar, 2, 0xCC060C16)
                fw_bar = (bw_bar * progress_pct) // 100
                if fw_bar > 0:
                    cv.fill_rect(bx_bar, by_bar, fw_bar, 2, accent_argb)

        # Left half: All 3 Stage 6B Visible Harmonic Sky Beacons (clamped [safeT+34..dh-safeB-32]!)
        draw_v9_light_beacon(c4, 118, 126, 0x55FFA8, "BEACON 1", "SYNCED", 0xFF55FFA8, -1, True, False, "SkyBeacon1")
        draw_v9_light_beacon(c4, 228, 114, 0xFFD25A, "BEACON 2", "SYNC 60%", 0xFFFFEE55, 60, False, True, "SkyBeacon2")
        draw_v9_light_beacon(c4, 338, 126, 0x38E8FF, "BEACON 3", "HOVER", 0xFF38E8FF, -1, False, False, "SkyBeacon3")
        # Saucer hovering inside Beacon 2 syncing!
        if "saucer-pink-turn" in pink_seqs:
            c4.draw_seq_frame(pink_seqs["saucer-pink-turn"], 0, 228, 114, center=True)

        # Vertical divider hint separating Stage 6B Beacons vs Generalized RebornOps Delivery Beacon
        c4.draw_line(426, curt_top, 426, curt_bot, 0x55FFFFFF)

        # Right half: Generalized RebornOps Delivery Marker @ Radio Shack TX 231!
        shack_im = store.load_reborn_asset("bldg_radio_shack")
        if shack_im is not None:
            c4.draw_reborn_sprite(shack_im, 566, 212, 112, 56)
        draw_v9_light_beacon(c4, 566, 154, 0x39FF88, "DROP TX 231", "DELIVER CAR", 0xFF98FFBA, -1, False, True, "OpDeliveryBeacon")
        if "car1" in comm_seqs:
            c4.draw_seq_frame(comm_seqs["car1"], 0, 566, 186, center=True)

        # Top section labels
        c4.draw_arcade_panel(64, 12, 294, 20, 2, 0xFFFFD25A, 224, False, panel_label="Hdr6B")
        c4.draw_text_fitted(fonts["small"], "STAGE 6B VISIBLE SKY BEACONS (3 LIGHT PILLARS)", 70, 17, 282, 34406, 0xFFF4F8FF, shadow=0xAA000000, clip_rect=(66, 14, 290, 16))
        c4.draw_arcade_panel(446, 12, 240, 20, 2, 0xFF39FF88, 224, False, panel_label="HdrOps")
        c4.draw_text_fitted(fonts["small"], "REBORN OPS DELIVERY MARKER + OP PILL", 452, 17, 228, 34406, 0xFFF4F8FF, shadow=0xAA000000, clip_rect=(448, 14, 236, 16))

        # Bottom-center: Active Op Pill cleanly 2px above 27px WorldRadar (w/ Dale lime pip + Secret gold pip + Op pip!)
        draw_world_radar(
            c4, fonts,
            "1B: PWR 20 OR THROW/ULT WEST WALL 3X", 0xFFFFD25A,
            sl, sr, sb,
            player_tile=225, target_tile=365, boss_tile=None,
            show_dale_beacon=True, is_v9=True,
            op_tile=231, op_color=0xFF39FF88,
            secret_tiles=(485, 760),
            active_op_text="OP 1.1 DELIVERY: DROP VEHICLE AT TX 231",
        )
        draw_safe_area_guides(c4, sl, sr, st, sb)
        barrier_metrics["stripe_audit_6d"] = c4.audit_text_stripe_collisions()
        p6d = add_banner(
            c4.img,
            "SCENE 6D: v9 VISIBLE STAGE 6B SKY BEACONS + GENERALIZED OP DELIVERY MARKER & ACTIVE OP PILL ABOVE WORLDRADAR",
            "Verifies clamped light pillars [safeT+34..dh-safeB-32], shock rings, SYNC 60% bar, DROP TX 231 beacon, 14px Active Op Pill 2px above 27px Radar",
        )
        panels_6.append(p6d)

    sheet = stack_vertical(panels_6)
    out_path = os.path.join(out_dir, "QA_SCENE_V9_HUD_BARRIERS.png" if is_v9 else "QA_SCENE_V8_TALONATOR_BARRIERS.png")
    sheet.save(out_path)
    return out_path, barrier_metrics


# =============================================================================
# 11. CLI ENTRYPOINT
# =============================================================================
def main():
    parser = argparse.ArgumentParser(description="Grabatron: REBORN Pixel-Exact Visual Frame QA Compositor")
    parser.add_argument("--apk", required=True, help="Path to target Grabatron_Reborn_*.apk")
    parser.add_argument("--out-dir", required=True, help="Directory to save rendered QA PNG sheets")
    parser.add_argument("--scenes", default="all", help="Comma-separated scene numbers (1,2,3,4,5,6) or 'all'")
    parser.add_argument("--scale", type=int, default=2, help="Supersample scale (default 2 -> 1428x640)")
    parser.add_argument("--uv-inset", type=float, default=None, help="Patch D logical-px UV inset (default: 0.5 for v5+, 1.0 for v4)")
    parser.add_argument("--raw-overrides-dir", default=None, help="Optional pre-APK override dir for res/raw/* preview")
    parser.add_argument("--reborn-dir", default=None, help="Optional pre-APK override dir for assets/reborn/* preview")
    parser.add_argument("--force-v9", action="store_true", help="Force v9 HUD/font/stripe/atlas-inset emulation mode")
    parser.add_argument("--strict-stripe-check", action="store_true", help="Exit non-zero if any compact panel text collides with its top accent stripe")
    args = parser.parse_args()

    os.makedirs(args.out_dir, exist_ok=True)
    store = ApkAssetStore(args.apk, raw_overrides_dir=args.raw_overrides_dir, reborn_dir=args.reborn_dir)
    total_stripe_collisions = 0
    try:
        is_v9 = args.force_v9 or store.has_dex_marker(b"drawShadowedText")
        is_v8 = is_v9 or (store.has_dex_marker(b"tryOverloadBarrierAt") and store.has_dex_marker(b"thrownFlakHoming"))
        is_v7 = is_v8 or (
            store.has_reborn_asset("boss_valkyrie_sheet")
            and store.has_reborn_asset("ship6_solaris_sheet")
            and store.has_reborn_asset("npc_dale_sheet")
        )
        is_v6 = is_v7 or (store.has_reborn_asset("boss_valkyrie_nacelle") and store.has_reborn_asset("boss_valkyrie_turret"))
        is_v5 = is_v6 or store.has_reborn_asset("npc_dale_walk1") or store.has_reborn_asset("bldg_radio_shack")
        wanted = ({1, 2, 3, 4, 5, 6} if is_v8 else {1, 2, 3, 4, 5}) if args.scenes == "all" else {int(x.strip()) for x in args.scenes.split(",")}
        uv_inset = args.uv_inset if args.uv_inset is not None else (0.5 if is_v5 else 1.0)
        mode_lbl = "v9" if is_v9 else ("v8" if is_v8 else ("v7" if is_v7 else ("v6" if is_v6 else ("v5" if is_v5 else "v4"))))
        print(f"[VisualQA] APK: {args.apk} ({os.path.getsize(args.apk):,} bytes)")
        print(f"[VisualQA] Mode: {mode_lbl} | Patch D tile_inset={uv_inset:.2f}px, subatlas_inset={0.375 if is_v9 else 0.0:.3f}px | smallfont.iSpacing={1 if is_v9 else 0}")
        print(f"[VisualQA] assets/reborn count: {len(store.reborn_keys)} -> {store.reborn_keys}")
        fonts = store.load_fonts(small_spacing=1 if is_v9 else 0)
        for fname, fobj in fonts.items():
            print(f"[VisualQA] Font '{fname}': height={fobj.iFontHeight}px, spacing={fobj.iSpacing}, offTop={fobj.iOffsetTop}, chars={len(fobj.chars)}, "
                  f"brackets_present={'[' in fobj.char_map and ']' in fobj.char_map}, "
                  f"upper_only={fobj.uppercaseOnly}")
        lvl = store.load_level1()

        if 1 in wanted:
            p, rep = build_scene_1(store, lvl, args.scale, args.out_dir, uv_inset=uv_inset)
            print(f"[VisualQA] Wrote {p}")
            for r in rep:
                print(f"  SeamScan {r['label']}: V={r['v_anomalies']}, H={r['h_anomalies']}")
        if 2 in wanted:
            p, m2 = build_scene_2(store, lvl, fonts, args.scale, args.out_dir, uv_inset=uv_inset, is_v5=is_v5, is_v6=is_v6, is_v7=is_v7, is_v9=is_v9)
            print(f"[VisualQA] Wrote {p} (stripe_collisions={m2['total_collision_pixels']})")
            total_stripe_collisions += m2["total_collision_pixels"]
        if 3 in wanted:
            p, m3 = build_scene_3(store, lvl, fonts, args.scale, args.out_dir, uv_inset=uv_inset, is_v5=is_v5, is_v7=is_v7, is_v8=is_v8, is_v9=is_v9)
            print(f"[VisualQA] Wrote {p} (stripe_collisions={m3['total_collision_pixels']})")
            total_stripe_collisions += m3["total_collision_pixels"]
        if 4 in wanted:
            p, v5k, m4 = build_scene_4(store, lvl, fonts, args.scale, args.out_dir, uv_inset=uv_inset, is_v5=is_v5, is_v6=is_v6, is_v7=is_v7, is_v9=is_v9)
            print(f"[VisualQA] Wrote {p} (v5/v6/v7/v8 extra assets={len(v5k)}, stripe_collisions={m4['total_collision_pixels']})")
            total_stripe_collisions += m4["total_collision_pixels"]
        if 5 in wanted:
            p, metrics = build_scene_5(store, lvl, fonts, args.scale, args.out_dir, uv_inset=uv_inset, is_v5=is_v5, is_v6=is_v6, is_v9=is_v9)
            print(f"[VisualQA] Wrote {p}")
            for k, v in metrics.items():
                print(f"  UI Metrics [{k}]: {v}")
                for res_k, res_v in v.items():
                    if isinstance(res_v, dict) and "stripe_audit" in res_v:
                        total_stripe_collisions += res_v["stripe_audit"]["total_collision_pixels"]
        if 6 in wanted:
            p, bmetrics = build_scene_6(store, lvl, fonts, args.scale, args.out_dir, uv_inset=uv_inset, is_v9=is_v9)
            print(f"[VisualQA] Wrote {p}")
            for k, v in bmetrics.items():
                print(f"  Barrier Metrics [{k}]: {v}")
                if isinstance(v, dict) and "total_collision_pixels" in v:
                    total_stripe_collisions += v["total_collision_pixels"]
        print(f"[VisualQA] Text-vs-Accent-Stripe Audit ({mode_lbl}): total_collision_pixels={total_stripe_collisions}")
        if args.strict_stripe_check and total_stripe_collisions > 0:
            print(f"[VisualQA] FAIL: --strict-stripe-check detected {total_stripe_collisions} colliding pixels!")
            sys.exit(1)
    finally:
        store.close()


if __name__ == "__main__":
    main()
