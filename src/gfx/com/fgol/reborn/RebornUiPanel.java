package com.fgol.reborn;

import com.fgol.game.GfxBridge;
import com.fgol.lib.gfx.ClipRect;
import com.fgol.lib.gui.BitmapFont;
import com.fgol.lib.sys.FixedPoint;
import com.fgol.platform.graphics.fgolGraphics;

/**
 * Grabatron: REBORN v9 — Zero-Allocation Glossy Arcade UI & Procedural OpenGL ES 1.1 VFX Helpers.
 *
 * Strictly complies with RENDER_AUDIT.md, V3_VFX_AND_SPRITE_POLISH.md, and REVISION_V9/04_visual_seams_hud.md:
 * - ZERO per-frame heap allocations (static scratch buffers only).
 * - ZERO Triangle2DVertexColoured calls (0xAARRGGBB everywhere).
 * - Same-color Line2D polylines and Triangle2D fills grouped contiguously for BatchGLRenderer batching.
 * - Keeps peak pool utilization strictly under 45% across every glGraphics primitive pool.
 * - Compact panels (heroStyle=false) use a 1px top accent hairline + soft 0x0C glass sheen so
 *   BitmapFont text never collides with its accent stripe; drawShadowedText renders crisp 0xFFF4F8FF
 *   HUD text with a 1px 0xAA000000 drop shadow.
 */
public final class RebornUiPanel {

    public static final int DIR_LEFT = 0;
    public static final int DIR_RIGHT = 1;
    public static final int DIR_UP = 2;
    public static final int DIR_DOWN = 3;

    public static final int HUD_TEXT_WHITE = 0xFFF4F8FF;
    public static final int HUD_TEXT_SHADOW = 0xAA000000;

    private static final int ANGLE_FULL = 0x1000000;
    private static final int ANGLE_MASK = 0xFFFFFF;
    private static final int ANGLE_90 = 0x400000;
    private static final double LUT_TO_RAD = (Math.PI * 2.0) / 16777216.0;

    private static final int MAX_TETHER_SEGS = 12;
    private static final int MAX_RING_SEGS = 20;
    private static final int[] sTetherX = new int[MAX_TETHER_SEGS + 1];
    private static final int[] sTetherY = new int[MAX_TETHER_SEGS + 1];
    private static final int[] sRingX = new int[MAX_RING_SEGS + 1];
    private static final int[] sRingY = new int[MAX_RING_SEGS + 1];

    private RebornUiPanel() {
    }

    private static int safeSinFp(int fpAngle) {
        int masked = fpAngle & ANGLE_MASK;
        if (FixedPoint.sinlut != null) {
            return FixedPoint.sinLut(masked);
        }
        return roundToInt(Math.sin(masked * LUT_TO_RAD) * 65536.0);
    }

    private static int safeCosFp(int fpAngle) {
        return safeSinFp(fpAngle + ANGLE_90);
    }

    private static int clampAlpha(int alpha) {
        if (alpha < 0) {
            return 0;
        }
        if (alpha > 255) {
            return 255;
        }
        return alpha;
    }

    private static int scaleAlpha(int argb, int alpha) {
        if (alpha <= 0) {
            return 0;
        }
        if (alpha >= 255) {
            return argb;
        }
        int baseA = (argb >>> 24) & 0xFF;
        int scaledA = (baseA * alpha) / 255;
        return (scaledA << 24) | (argb & 0x00FFFFFF);
    }

    private static int withAlpha(int rgbOrArgb, int alpha) {
        return (clampAlpha(alpha) << 24) | (rgbOrArgb & 0x00FFFFFF);
    }

    private static int roundToInt(double v) {
        return (v >= 0.0) ? (int) (v + 0.5) : (int) (v - 0.5);
    }

    private static int tetherHash(int seed, int k) {
        int h = seed ^ (k * 0x45D9F3B);
        h = ((h >>> 16) ^ h) * 0x45D9F3B;
        return (h >>> 16) ^ h;
    }

    /**
     * Draws a chamfered smoky obsidian-slate glossy sci-fi arcade panel matching vanilla
     * Grabatron's beveled glossy aesthetic (drop-shadow, chamfered glass body, upper 36% sheen,
     * lower depth lip on heroStyle, glowing faction accent stripe, mint-tinted outer bevel frame,
     * and optional corner tech brackets).
     *
     * Budget: Hero (heroStyle=true) <= 22 Triangle2D + 16 Line2D;
     *         Compact (heroStyle=false) <= 16 Triangle2D + 8 Line2D.
     */
    public static void drawArcadePanel(
            fgolGraphics g,
            int x,
            int y,
            int w,
            int h,
            int cut,
            int accentArgb,
            int alpha,
            boolean heroStyle) {
        if (g == null || w <= 2 || h <= 2 || alpha <= 0) {
            return;
        }
        alpha = clampAlpha(alpha);

        int minDim = (w < h) ? w : h;
        int maxCut = minDim >> 2;
        if (cut < 0) {
            cut = 0;
        } else if (cut > maxCut) {
            cut = maxCut;
        }

        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);

        int sx = x + cut;
        int sw = w - (cut << 1);
        int sh = h - (cut << 1);

        // 1. Soft grounded drop shadow (+2px right, +3px down) -> 2 Tri
        int shadowCol = scaleAlpha(0x55000000, alpha);
        if ((shadowCol >>> 24) != 0) {
            g.setColor(shadowCol);
            int shadowInset = cut >> 1;
            g.fillRect(x + 2 + shadowInset, y + 3, w - (shadowInset << 1), h);
        }

        // 2. Chamfered obsidian-slate glass body -> 10 Tri (2 Tri if cut==0), 1 GPU batch
        g.setColor(scaleAlpha(0xDC0C1522, alpha));
        if (cut == 0) {
            g.fillRect(x, y, w, h);
        } else {
            if (sh > 0) {
                g.fillRect(x, y + cut, w, sh);
            }
            if (sw > 0) {
                g.fillRect(sx, y, sw, cut);
                g.fillRect(sx, y + h - cut, sw, cut);
            }
            // 4 corner 45-degree bevel triangles
            g.fillTriangle(sx, y, sx, y + cut, x, y + cut);
            g.fillTriangle(x + w - cut, y, x + w, y + cut, x + w - cut, y + cut);
            g.fillTriangle(x, y + h - cut, sx, y + h - cut, sx, y + h);
            g.fillTriangle(x + w - cut, y + h - cut, x + w, y + h - cut, x + w - cut, y + h);
        }

        // 3. Upper 36% glossy arcade glass sheen + 1px inner specular highlight -> 2..4 Tri
        // v9 [V-01]: Soften compact-panel sheen (0x1A -> 0x0C) so top-row BitmapFont text keeps crisp contrast.
        if (sw > 2 && h >= 6) {
            int sheenH = (h * 36) / 100;
            if (sheenH < 2) {
                sheenH = 2;
            }
            if (sheenH > h - 2) {
                sheenH = h - 2;
            }
            g.setColor(scaleAlpha(heroStyle ? 0x1AFFFFFF : 0x0CFFFFFF, alpha));
            g.fillRect(sx, y + 1, sw, sheenH);

            if (heroStyle) {
                g.setColor(scaleAlpha(0x46FFFFFF, alpha));
                g.fillRect(sx, y + 1, sw, 1);
            }
        }

        // 4. Lower recessed depth shade (heroStyle only, bottom 20%) -> 2 Tri
        if (heroStyle && sw > 2 && h >= 12) {
            int lipH = h / 5;
            if (lipH > 2) {
                g.setColor(scaleAlpha(0x2C03060B, alpha));
                g.fillRect(sx, y + h - lipH, sw, lipH - 1);
            }
        }

        // 5. Glowing faction accent stripe + white inner core -> 2..4 Tri
        // v9 [V-01]: Compact panels (heroStyle=false) strictly use a 1px top accent hairline at y+1
        // so shifted BitmapFont glyphs (iOffsetTop=-1) NEVER collide with the accent stripe.
        int scaledAccent = scaleAlpha(accentArgb, alpha);
        if ((scaledAccent >>> 24) != 0) {
            if (heroStyle) {
                int stripeH = h - (cut << 1) - 2;
                if (stripeH > 2) {
                    g.setColor(scaledAccent);
                    g.fillRect(x + 1, y + cut + 1, 3, stripeH);
                    g.setColor(scaleAlpha(0x66FFFFFF, alpha));
                    g.fillRect(x + 4, y + cut + 1, 1, stripeH);
                } else if (sw > 2) {
                    g.setColor(scaledAccent);
                    g.fillRect(sx, y + 1, sw, 1);
                }
            } else if (sw > 2) {
                g.setColor(scaledAccent);
                g.fillRect(sx, y + 1, sw, 1);
            }
        }

        // 6. Chamfered outer bevel frame (connected polyline -> 1 GL_LINE_STRIP batch) -> 4..8 Line2D
        int frameCol = scaleAlpha(heroStyle ? 0xCC68E8B4 : 0xAA568E9C, alpha);
        g.setColor(frameCol);
        if (cut == 0) {
            g.drawLine(x, y, x + w, y);
            g.drawLine(x + w, y, x + w, y + h);
            g.drawLine(x + w, y + h, x, y + h);
            g.drawLine(x, y + h, x, y);
        } else {
            int xR = x + w;
            int yB = y + h;
            g.drawLine(sx, y, xR - cut, y);
            g.drawLine(xR - cut, y, xR, y + cut);
            g.drawLine(xR, y + cut, xR, yB - cut);
            g.drawLine(xR, yB - cut, xR - cut, yB);
            g.drawLine(xR - cut, yB, sx, yB);
            g.drawLine(sx, yB, x, yB - cut);
            g.drawLine(x, yB - cut, x, y + cut);
            g.drawLine(x, y + cut, sx, y);
        }

        // 7. Hero corner tech brackets (heroStyle only) -> 8 Line2D
        if (heroStyle && (scaledAccent >>> 24) != 0) {
            int bLen = 6;
            if (bLen > (w >> 2)) {
                bLen = w >> 2;
            }
            if (bLen > (h >> 2)) {
                bLen = h >> 2;
            }
            if (bLen >= 3) {
                int xR = x + w;
                int yB = y + h;
                g.setColor(scaledAccent);
                // Top-left bracket
                g.drawLine(x, y + cut, x, y + cut + bLen);
                g.drawLine(sx, y, sx + bLen, y);
                // Top-right bracket
                g.drawLine(xR - cut - bLen, y, xR - cut, y);
                g.drawLine(xR, y + cut, xR, y + cut + bLen);
                // Bottom-left bracket
                g.drawLine(x, yB - cut - bLen, x, yB - cut);
                g.drawLine(sx, yB, sx + bLen, yB);
                // Bottom-right bracket
                g.drawLine(xR - cut - bLen, yB, xR - cut, yB);
                g.drawLine(xR, yB - cut - bLen, xR, yB - cut);
            }
        }
    }

    /**
     * Draws crisp HUD text with a 1px grounded drop shadow (0xAA000000, alpha-scaled with argbColor)
     * and restores blendColor = -1 cleanly on exit. Zero heap allocations.
     */
    public static void drawShadowedText(
            fgolGraphics g,
            BitmapFont font,
            String text,
            int x,
            int y,
            ClipRect clip,
            int scale,
            int argbColor) {
        if (g == null || font == null || text == null || text.length() == 0) {
            return;
        }
        int alpha = (argbColor >>> 24) & 0xFF;
        if (alpha == 0) {
            return;
        }
        int shadowCol = scaleAlpha(HUD_TEXT_SHADOW, alpha);
        if ((shadowCol >>> 24) != 0) {
            g.setBlendColor(shadowCol);
            font.drawTextWithScale(g, text, x + 1, y + 1, clip, scale);
        }
        g.setBlendColor(argbColor);
        font.drawTextWithScale(g, text, x, y, clip, scale);
        g.setBlendColor(-1);
    }

    /**
     * Fits text inside maxW (floor 19660 = 0.30x) and renders it via drawShadowedText.
     * Zero heap allocations.
     */
    public static void drawShadowedFittedText(
            fgolGraphics g,
            BitmapFont font,
            String text,
            int x,
            int y,
            int maxW,
            int baseScale,
            int argbColor,
            ClipRect clip) {
        if (g == null || font == null || text == null || text.length() == 0 || maxW <= 8) {
            return;
        }
        int scale = baseScale;
        int saved = font.fpScale;
        font.fpScale = baseScale;
        int w = font.getTextWidth(text);
        font.fpScale = saved;
        if (w > maxW && w > 0) {
            scale = (int) ((((long) baseScale) * ((long) maxW)) / (long) w);
            if (scale < 19660) {
                scale = 19660;
            }
        }
        drawShadowedText(g, font, text, x, y, clip, scale, argbColor);
    }

    /**
     * Draws a glossy 2-tone enamel progress / HP / cooldown bar with recessed dark track,
     * optional trailing damage bar, live fill, upper 45% specular glass gloss strip, and frame.
     *
     * Budget: 6..10 Triangle2D + 4 Line2D.
     */
    public static void drawGlossyBar(
            fgolGraphics g,
            int x,
            int y,
            int w,
            int h,
            int fillW,
            int trailW,
            int fillArgb,
            int trailArgb,
            int alpha) {
        if (g == null || w <= 2 || h <= 1 || alpha <= 0) {
            return;
        }
        alpha = clampAlpha(alpha);
        if (fillW < 0) {
            fillW = 0;
        } else if (fillW > w) {
            fillW = w;
        }
        if (trailW < 0) {
            trailW = 0;
        } else if (trailW > w) {
            trailW = w;
        }

        // Dark recessed track
        g.setColor(scaleAlpha(0xCC060B14, alpha));
        g.fillRect(x, y, w, h);

        // Trailing damage / ghost bar
        if (trailW > fillW && (trailArgb >>> 24) != 0) {
            g.setColor(scaleAlpha(trailArgb, alpha));
            g.fillRect(x + fillW, y, trailW - fillW, h);
        }

        // Live enamel fill + upper 45% gloss strip + crisp hot tip
        if (fillW > 0 && (fillArgb >>> 24) != 0) {
            g.setColor(scaleAlpha(fillArgb, alpha));
            g.fillRect(x, y, fillW, h);

            int glossH = (h * 45) / 100;
            if (glossH < 1) {
                glossH = 1;
            }
            g.setColor(scaleAlpha(0x55FFFFFF, alpha));
            g.fillRect(x, y, fillW, glossH);

            if (fillW >= 3 && fillW < w) {
                g.setColor(scaleAlpha(0xAAFFFFFF, alpha));
                g.fillRect(x + fillW - 1, y, 1, h);
            }
        }

        // Connected 4-edge inner frame (1 GL_LINE_STRIP batch)
        g.setColor(scaleAlpha(0x8838586C, alpha));
        g.drawLine(x, y, x + w, y);
        g.drawLine(x + w, y, x + w, y + h);
        g.drawLine(x + w, y + h, x, y + h);
        g.drawLine(x, y + h, x, y);
    }

    /**
     * Draws a solid filled rotated diamond centered at (cx, cy) with radii (rx, ry).
     * Replaces raw pixel squares for radar blips, star-flares, siphon crystals, and beam impacts.
     * Respects caller's current blend mode.
     *
     * Budget: 2 Triangle2D (1 GPU batch).
     */
    public static void drawDiamond(fgolGraphics g, int cx, int cy, int rx, int ry, int argb) {
        if (g == null || rx <= 0 || ry <= 0 || (argb >>> 24) == 0) {
            return;
        }
        g.setColor(argb);
        g.fillTriangle(cx, cy - ry, cx + rx, cy, cx - rx, cy);
        g.fillTriangle(cx - rx, cy, cx + rx, cy, cx, cy + ry);
    }

    /**
     * Draws a crisp directional pointer triangle centered at (cx, cy).
     * dir: 0 = LEFT, 1 = RIGHT, 2 = UP, 3 = DOWN.
     * Respects caller's current blend mode.
     *
     * Budget: 1 Triangle2D.
     */
    public static void drawArrowTri(fgolGraphics g, int cx, int cy, int size, int dir, int argb) {
        if (g == null || size <= 0 || (argb >>> 24) == 0) {
            return;
        }
        int half = size >> 1;
        if (half < 1) {
            half = 1;
        }
        g.setColor(argb);
        switch (dir) {
            case DIR_LEFT:
                g.fillTriangle(cx - size, cy, cx + half, cy - size, cx + half, cy + size);
                break;
            case DIR_RIGHT:
                g.fillTriangle(cx + size, cy, cx - half, cy - size, cx - half, cy + size);
                break;
            case DIR_UP:
                g.fillTriangle(cx, cy - size, cx - size, cy + half, cx + size, cy + half);
                break;
            case DIR_DOWN:
            default:
                g.fillTriangle(cx, cy + size, cx - size, cy - half, cx + size, cy - half);
                break;
        }
    }

    /**
     * Draws a gap-free true-normal solid filled rotated ribbon quad from (x0, y0) to (x1, y1)
     * with perpendicular half-width halfW. Eliminates axis-broken y+-1 / railroad-track gaps.
     * Respects caller's current blend mode.
     *
     * Budget: 2 Triangle2D (1 GPU batch).
     */
    public static void drawRibbonQuad(fgolGraphics g, int x0, int y0, int x1, int y1, int halfW, int argb) {
        if (g == null || halfW <= 0 || (argb >>> 24) == 0) {
            return;
        }
        int dx = x1 - x0;
        int dy = y1 - y0;
        long distSq = ((long) dx * (long) dx) + ((long) dy * (long) dy);
        if (distSq <= 0L) {
            drawDiamond(g, x0, y0, halfW, halfW, argb);
            return;
        }

        double invLen = 1.0 / Math.sqrt((double) distSq);
        int nx = roundToInt((-dy * (double) halfW) * invLen);
        int ny = roundToInt((dx * (double) halfW) * invLen);
        if (nx == 0 && ny == 0) {
            int adx = (dx < 0) ? -dx : dx;
            int ady = (dy < 0) ? -dy : dy;
            if (adx >= ady) {
                ny = 1;
            } else {
                nx = 1;
            }
        }

        int ax = x0 + nx;
        int ay = y0 + ny;
        int bx = x0 - nx;
        int by = y0 - ny;
        int cx = x1 - nx;
        int cy = y1 - ny;
        int dxp = x1 + nx;
        int dyp = y1 + ny;

        g.setColor(argb);
        g.fillTriangle(ax, ay, bx, by, cx, cy);
        g.fillTriangle(ax, ay, cx, cy, dxp, dyp);
    }

    /**
     * Draws a crackling dual-layer plasma tether lightning bolt from (x0, y0) to (x1, y1)
     * using zero-allocation static scratch buffers and connected GL_LINE_STRIP batches.
     * Respects caller's current blend mode (intended for BLEND_ADDITIVE passes).
     *
     * Budget (default segments=5): 10 Line2D + 2 Triangle2D.
     */
    public static void drawPlasmaTether(
            fgolGraphics g,
            int x0,
            int y0,
            int x1,
            int y1,
            int seed,
            int outerArgb,
            int coreArgb,
            int ampPx,
            int segments) {
        if (g == null) {
            return;
        }
        if (segments < 2) {
            segments = 2;
        } else if (segments > MAX_TETHER_SEGS) {
            segments = MAX_TETHER_SEGS;
        }
        if (ampPx < 0) {
            ampPx = 0;
        } else if (ampPx > 24) {
            ampPx = 24;
        }

        int dx = x1 - x0;
        int dy = y1 - y0;
        long distSq = ((long) dx * (long) dx) + ((long) dy * (long) dy);
        if (distSq < 4L) {
            if ((coreArgb >>> 24) != 0) {
                drawDiamond(g, x0, y0, 2, 2, coreArgb);
            }
            return;
        }

        double invLen = 1.0 / Math.sqrt((double) distSq);
        double nx = -dy * invLen;
        double ny = dx * invLen;

        // Pass 1: Outer plasma sheath (connected polyline -> 1 GL_LINE_STRIP batch)
        if ((outerArgb >>> 24) != 0) {
            sTetherX[0] = x0;
            sTetherY[0] = y0;
            sTetherX[segments] = x1;
            sTetherY[segments] = y1;
            for (int k = 1; k < segments; k++) {
                int bx = x0 + (dx * k) / segments;
                int by = y0 + (dy * k) / segments;
                int effAmp = (k == 1 || k == segments - 1) ? ((ampPx * 3) / 5) : ampPx;
                int r = (tetherHash(seed, k) & 0xFF) - 128;
                int disp = (r * effAmp) / 128;
                sTetherX[k] = bx + roundToInt(nx * disp);
                sTetherY[k] = by + roundToInt(ny * disp);
            }
            g.setColor(outerArgb);
            for (int k = 0; k < segments; k++) {
                g.drawLine(sTetherX[k], sTetherY[k], sTetherX[k + 1], sTetherY[k + 1]);
            }
        }

        // Pass 2: Hot inner filament (independent hash, 0.45x amplitude -> 1 GL_LINE_STRIP batch)
        if ((coreArgb >>> 24) != 0) {
            int coreSeed = seed ^ 0x5A3C91E7;
            int coreAmp = (ampPx * 9) / 20;
            sTetherX[0] = x0;
            sTetherY[0] = y0;
            sTetherX[segments] = x1;
            sTetherY[segments] = y1;
            for (int k = 1; k < segments; k++) {
                int bx = x0 + (dx * k) / segments;
                int by = y0 + (dy * k) / segments;
                int effAmp = (k == 1 || k == segments - 1) ? ((coreAmp * 3) / 5) : coreAmp;
                int r = (tetherHash(coreSeed, k) & 0xFF) - 128;
                int disp = (r * effAmp) / 128;
                sTetherX[k] = bx + roundToInt(nx * disp);
                sTetherY[k] = by + roundToInt(ny * disp);
            }
            g.setColor(coreArgb);
            for (int k = 0; k < segments; k++) {
                g.drawLine(sTetherX[k], sTetherY[k], sTetherX[k + 1], sTetherY[k + 1]);
            }
            // Anchor socket diamond glint at endpoint
            drawDiamond(g, x1, y1, 2, 2, coreArgb);
        }
    }

    /**
     * Draws an animated 3-bar sinusoidal arcade voice equalizer (replaces 1-bit blinking squares
     * in CommsDialogUI). Width is 10px (3 x 2px bars with 2px gaps), bottom-aligned at y + h.
     *
     * Budget: 6 Triangle2D (1 GPU batch).
     */
    public static void drawArcadeEqualizer(
            fgolGraphics g,
            int x,
            int y,
            int h,
            int clockMs,
            int accentArgb,
            int alpha) {
        if (g == null || h <= 2 || alpha <= 0) {
            return;
        }
        int barCol = scaleAlpha(accentArgb, clampAlpha(alpha));
        if ((barCol >>> 24) == 0) {
            return;
        }
        g.setColor(barCol);
        int range = h - 2;
        for (int i = 0; i < 3; i++) {
            long speed = 22000L + ((long) i * 6500L);
            long phase = (long) i * 5368709L; // ~115 deg staggered phases in 0..0xFFFFFF LUT space
            int lutAngle = (int) ((((long) clockMs * speed) + phase) & 0xFFFFFFL);
            int s = (FixedPoint.sinlut != null) ? FixedPoint.sinLut(lutAngle) : 0; // [-65536 .. +65536]
            int frac = (s + 65536) >> 1;         // [0 .. 65536]
            int bh = 2 + ((range * frac) >> 16);
            if (bh > h) {
                bh = h;
            }
            g.fillRect(x + (i << 2), y + h - bh, 2, bh);
        }
    }

    /**
     * Draws a vertical Meridian Containment Energy Barrier curtain spanning [topY .. botY]
     * at screenX (for Barriers B1..B4). Switches cleanly into BLEND_ADDITIVE and restores BLEND_NORMAL.
     *
     * Budget: 2..4 Triangle2D + 9..18 Line2D.
     */
    public static void drawSectorBarrierCurtain(
            fgolGraphics g,
            int screenX,
            int topY,
            int botY,
            int clockMs,
            boolean isRepulsing,
            int accentArgb) {
        if (g == null || botY <= topY) {
            return;
        }
        int h = botY - topY;
        int halfW = isRepulsing ? 7 : 5;
        int fieldAlpha = isRepulsing ? 0x58 : 0x30;
        int railCol = isRepulsing ? 0xFFFFFFFF : withAlpha(accentArgb, 0xDD);
        int chevCol = isRepulsing ? 0xEEFFEE88 : withAlpha(accentArgb, 0xBB);

        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);

        // Translucent energy curtain field -> 2 Tri
        g.setColor(withAlpha(accentArgb, fieldAlpha));
        g.fillRect(screenX - halfW, topY, halfW << 1, h);

        // Crisp outer containment rails -> 2 Line2D
        g.setColor(railCol);
        g.drawLine(screenX - halfW, topY, screenX - halfW, botY);
        g.drawLine(screenX + halfW, topY, screenX + halfW, botY);

        // 3 upward-scrolling warning chevron bands -> 6 Line2D
        int step = h / 3;
        if (step < 16) {
            step = 16;
        }
        int scroll = (int) ((((long) clockMs * 36L) / 1000L) % (long) step);
        if (scroll < 0) {
            scroll += step;
        }
        g.setColor(chevCol);
        int leftEdge = screenX - halfW + 1;
        int rightEdge = screenX + halfW - 1;
        for (int k = 0; k < 3; k++) {
            int cy = botY - scroll - (k * step);
            if (cy >= topY + 6 && cy <= botY - 6) {
                g.drawLine(leftEdge, cy + 4, screenX, cy - 3);
                g.drawLine(screenX, cy - 3, rightEdge, cy + 4);
            }
        }

        // Center filament: crackling plasma tether on repulsion, clean hairline otherwise
        if (isRepulsing) {
            drawPlasmaTether(g, screenX, topY, screenX, botY,
                (clockMs / 40) ^ 0x1337, withAlpha(accentArgb, 0xCC), 0xEEFFFFFF, 6, 5);
        } else {
            g.setColor(0x88FFFFFF);
            g.drawLine(screenX, topY, screenX, botY);
        }

        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
    }

    /**
     * Draws a horizontal Meridian Vault Blast-Seal Barrier curtain spanning [leftX .. rightX]
     * at screenY (for Barrier B5 Deep Vault shaft seal). Restores BLEND_NORMAL cleanly.
     *
     * Budget: 2..4 Triangle2D + 9..18 Line2D.
     */
    public static void drawHorizontalBarrierCurtain(
            fgolGraphics g,
            int leftX,
            int rightX,
            int screenY,
            int clockMs,
            boolean isRepulsing,
            int accentArgb) {
        if (g == null || rightX <= leftX) {
            return;
        }
        int w = rightX - leftX;
        int halfH = isRepulsing ? 6 : 4;
        int fieldAlpha = isRepulsing ? 0x58 : 0x30;
        int railCol = isRepulsing ? 0xFFFFFFFF : withAlpha(accentArgb, 0xDD);
        int chevCol = isRepulsing ? 0xEEFFEE88 : withAlpha(accentArgb, 0xBB);

        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);

        // Translucent laser seal field -> 2 Tri
        g.setColor(withAlpha(accentArgb, fieldAlpha));
        g.fillRect(leftX, screenY - halfH, w, halfH << 1);

        // Framing laser rails -> 2 Line2D
        g.setColor(railCol);
        g.drawLine(leftX, screenY - halfH, rightX, screenY - halfH);
        g.drawLine(leftX, screenY + halfH, rightX, screenY + halfH);

        // 3 rightward-scrolling hazard chevrons -> 6 Line2D
        int step = w / 3;
        if (step < 20) {
            step = 20;
        }
        int scroll = (int) ((((long) clockMs * 40L) / 1000L) % (long) step);
        if (scroll < 0) {
            scroll += step;
        }
        g.setColor(chevCol);
        int topEdge = screenY - halfH + 1;
        int botEdge = screenY + halfH - 1;
        for (int k = 0; k < 3; k++) {
            int cx = leftX + scroll + (k * step);
            if (cx >= leftX + 6 && cx <= rightX - 6) {
                g.drawLine(cx - 4, topEdge, cx + 3, screenY);
                g.drawLine(cx + 3, screenY, cx - 4, botEdge);
            }
        }

        // Center filament: crackling plasma arc on repulsion, clean hairline otherwise
        if (isRepulsing) {
            drawPlasmaTether(g, leftX, screenY, rightX, screenY,
                (clockMs / 40) ^ 0x5B5B, withAlpha(accentArgb, 0xCC), 0xEEFFFFFF, 5, 5);
        } else {
            g.setColor(0x88FFFFFF);
            g.drawLine(leftX, screenY, rightX, screenY);
        }

        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
    }

    /**
     * Draws an animated dual-layer thruster / plasma exhaust jet cone anchored at nozzle (x, y)
     * pointing along fpDirAngle (24-bit FixedPoint.sinLut angle: 0=+X right, 0x400000=+Y down,
     * 0x800000=-X left, 0xC00000=-Y up). Uses fpFlickerPhase (24-bit LUT phase) for lively
     * dual-harmonic flame length & width flicker. Switches cleanly into BLEND_ADDITIVE and
     * restores BLEND_NORMAL on exit.
     *
     * Budget: 1..2 Triangle2D + 0 Line2D. Zero heap allocations.
     */
    public static void drawAnimatedJetCone(
            fgolGraphics g,
            int x,
            int y,
            int fpDirAngle,
            int length,
            int halfWidth,
            int outerArgb,
            int coreArgb,
            int fpFlickerPhase) {
        if (g == null || length <= 1 || halfWidth <= 0) {
            return;
        }
        boolean drawOuter = (outerArgb >>> 24) != 0;
        boolean drawCore = (coreArgb >>> 24) != 0;
        if (!drawOuter && !drawCore) {
            return;
        }

        int sinA = safeSinFp(fpDirAngle);
        int cosA = safeCosFp(fpDirAngle);

        // Dual-harmonic flicker: length modulates ~82%..118%, width modulates ~88%..112%
        int flk1 = safeSinFp(fpFlickerPhase);
        int flk2 = safeSinFp((fpFlickerPhase * 3) + 0x2AAAAA);
        int lenScale = 65536 + ((flk1 * 8192 + flk2 * 3600) >> 16);
        int widScale = 65536 + ((flk2 * 7864) >> 16);

        int effLen = (int) (((long) length * (long) lenScale) >> 16);
        int effHalfW = (int) (((long) halfWidth * (long) widScale) >> 16);
        if (effLen < 2) {
            effLen = 2;
        }
        if (effHalfW < 1) {
            effHalfW = 1;
        }

        // Perpendicular vector (-sinA, cosA)
        int perpX = (int) (((long) (-sinA) * (long) effHalfW) >> 16);
        int perpY = (int) (((long) cosA * (long) effHalfW) >> 16);
        int tipX = x + (int) (((long) cosA * (long) effLen) >> 16);
        int tipY = y + (int) (((long) sinA * (long) effLen) >> 16);

        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);

        if (drawOuter) {
            g.setColor(outerArgb);
            g.fillTriangle(x + perpX, y + perpY, x - perpX, y - perpY, tipX, tipY);
        }

        if (drawCore) {
            int coreLen = (effLen * 62) / 100;
            if (coreLen < 2) {
                coreLen = 2;
            }
            int coreHalfW = (effHalfW * 52) / 100;
            if (coreHalfW < 1) {
                coreHalfW = 1;
            }
            int cPerpX = (int) (((long) (-sinA) * (long) coreHalfW) >> 16);
            int cPerpY = (int) (((long) cosA * (long) coreHalfW) >> 16);
            int cTipX = x + (int) (((long) cosA * (long) coreLen) >> 16);
            int cTipY = y + (int) (((long) sinA * (long) coreLen) >> 16);
            g.setColor(coreArgb);
            g.fillTriangle(x + cPerpX, y + cPerpY, x - cPerpX, y - cPerpY, cTipX, cTipY);
        }

        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
    }

    /**
     * Draws an expanding/rotating dual-ring shockwave, EMP wave, or shield halo centered at
     * (cx, cy) with radii (rx, ry), 24-bit LUT rotation fpRot, and segment count clamped to
     * [6..20]. Emits contiguous same-color GL_LINE_STRIP batches via static scratch buffers.
     * Restores BLEND_NORMAL cleanly if additive == true.
     *
     * Budget: 0 Triangle2D + 6..40 Line2D (typical segments=12 -> 24 Line2D). Zero heap allocations.
     */
    public static void drawExpandingShockRing(
            fgolGraphics g,
            int cx,
            int cy,
            int rx,
            int ry,
            int fpRot,
            int segments,
            int outerArgb,
            int coreArgb,
            boolean additive) {
        if (g == null || rx <= 0 || ry <= 0) {
            return;
        }
        boolean drawOuter = (outerArgb >>> 24) != 0;
        boolean drawCore = (coreArgb >>> 24) != 0;
        if (!drawOuter && !drawCore) {
            return;
        }
        if (segments < 6) {
            segments = 6;
        } else if (segments > MAX_RING_SEGS) {
            segments = MAX_RING_SEGS;
        }

        int sinR = safeSinFp(fpRot);
        int cosR = safeCosFp(fpRot);
        int step = ANGLE_FULL / segments;

        if (additive) {
            GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);
        }

        // Outer shock ring (contiguous closed polyline -> 1 GL_LINE_STRIP batch)
        if (drawOuter) {
            for (int i = 0; i < segments; i++) {
                int a = (i * step) & ANGLE_MASK;
                int lx = (int) (((long) safeCosFp(a) * (long) rx) >> 16);
                int ly = (int) (((long) safeSinFp(a) * (long) ry) >> 16);
                sRingX[i] = cx + (int) ((((long) lx * (long) cosR) - ((long) ly * (long) sinR)) >> 16);
                sRingY[i] = cy + (int) ((((long) lx * (long) sinR) + ((long) ly * (long) cosR)) >> 16);
            }
            sRingX[segments] = sRingX[0];
            sRingY[segments] = sRingY[0];
            g.setColor(outerArgb);
            for (int i = 0; i < segments; i++) {
                g.drawLine(sRingX[i], sRingY[i], sRingX[i + 1], sRingY[i + 1]);
            }
        }

        // Inner high-energy core ring (82% radius, half-step phase twist -> 1 GL_LINE_STRIP batch)
        if (drawCore) {
            int irx = (rx * 82) / 100;
            int iry = (ry * 82) / 100;
            if (irx >= 1 && iry >= 1) {
                int halfStep = step >> 1;
                for (int i = 0; i < segments; i++) {
                    int a = ((i * step) + halfStep) & ANGLE_MASK;
                    int lx = (int) (((long) safeCosFp(a) * (long) irx) >> 16);
                    int ly = (int) (((long) safeSinFp(a) * (long) iry) >> 16);
                    sRingX[i] = cx + (int) ((((long) lx * (long) cosR) - ((long) ly * (long) sinR)) >> 16);
                    sRingY[i] = cy + (int) ((((long) lx * (long) sinR) + ((long) ly * (long) cosR)) >> 16);
                }
                sRingX[segments] = sRingX[0];
                sRingY[segments] = sRingY[0];
                g.setColor(coreArgb);
                for (int i = 0; i < segments; i++) {
                    g.drawLine(sRingX[i], sRingY[i], sRingX[i + 1], sRingY[i + 1]);
                }
            }
        }

        if (additive) {
            GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
        }
    }

    /**
     * Draws a curved crackling plasma / magnetic pincer arc between anchor tips (x0, y0) and
     * (x1, y1) with perpendicular parabolic bow arcHeight and animated hash jitterSeed.
     * Switches cleanly into BLEND_ADDITIVE and restores BLEND_NORMAL on exit.
     *
     * Budget: 4 Triangle2D (endpoint anchor glints) + 8 Line2D. Zero heap allocations.
     */
    public static void drawEnergyPincerArc(
            fgolGraphics g,
            int x0,
            int y0,
            int x1,
            int y1,
            int arcHeight,
            int jitterSeed,
            int outerArgb,
            int coreArgb) {
        if (g == null) {
            return;
        }
        boolean drawOuter = (outerArgb >>> 24) != 0;
        boolean drawCore = (coreArgb >>> 24) != 0;
        if (!drawOuter && !drawCore) {
            return;
        }

        if (arcHeight < -48) {
            arcHeight = -48;
        } else if (arcHeight > 48) {
            arcHeight = 48;
        }

        int dx = x1 - x0;
        int dy = y1 - y0;
        long distSq = ((long) dx * (long) dx) + ((long) dy * (long) dy);
        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);

        if (distSq < 4L) {
            if (drawCore) {
                drawDiamond(g, x0, y0, 2, 2, coreArgb);
            } else {
                drawDiamond(g, x0, y0, 2, 2, outerArgb);
            }
            GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
            return;
        }

        double invLen = 1.0 / Math.sqrt((double) distSq);
        double nx = -dy * invLen;
        double ny = dx * invLen;
        int jitterAmp = (arcHeight < 0) ? (-arcHeight >> 2) : (arcHeight >> 2);
        if (jitterAmp < 2) {
            jitterAmp = 2;
        } else if (jitterAmp > 8) {
            jitterAmp = 8;
        }

        // 4-segment parabolic arch weights: k=1 -> 3/4, k=2 -> 4/4, k=3 -> 3/4
        if (drawOuter) {
            sTetherX[0] = x0;
            sTetherY[0] = y0;
            sTetherX[4] = x1;
            sTetherY[4] = y1;
            for (int k = 1; k < 4; k++) {
                int bx = x0 + ((dx * k) >> 2);
                int by = y0 + ((dy * k) >> 2);
                int arch = (k == 2) ? arcHeight : ((arcHeight * 3) >> 2);
                int j = (((tetherHash(jitterSeed, k) & 0xFF) - 128) * jitterAmp) >> 7;
                int disp = arch + j;
                sTetherX[k] = bx + roundToInt(nx * disp);
                sTetherY[k] = by + roundToInt(ny * disp);
            }
            g.setColor(outerArgb);
            for (int k = 0; k < 4; k++) {
                g.drawLine(sTetherX[k], sTetherY[k], sTetherX[k + 1], sTetherY[k + 1]);
            }
        }

        if (drawCore) {
            int coreSeed = jitterSeed ^ 0x2F6E2B1;
            int coreArchH = (arcHeight * 88) / 100;
            int coreJit = (jitterAmp + 1) >> 1;
            sTetherX[0] = x0;
            sTetherY[0] = y0;
            sTetherX[4] = x1;
            sTetherY[4] = y1;
            for (int k = 1; k < 4; k++) {
                int bx = x0 + ((dx * k) >> 2);
                int by = y0 + ((dy * k) >> 2);
                int arch = (k == 2) ? coreArchH : ((coreArchH * 3) >> 2);
                int j = (((tetherHash(coreSeed, k) & 0xFF) - 128) * coreJit) >> 7;
                int disp = arch + j;
                sTetherX[k] = bx + roundToInt(nx * disp);
                sTetherY[k] = by + roundToInt(ny * disp);
            }
            g.setColor(coreArgb);
            for (int k = 0; k < 4; k++) {
                g.drawLine(sTetherX[k], sTetherY[k], sTetherX[k + 1], sTetherY[k + 1]);
            }
            // Endpoint spark glints (4 Tri total in 1 contiguous color batch)
            drawDiamond(g, x0, y0, 2, 2, coreArgb);
            drawDiamond(g, x1, y1, 2, 2, coreArgb);
        }

        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
    }

    /**
     * Draws an animated pulsing tractor / solar-lance / scan beam from (x0, y0) to (x1, y1)
     * with breathing dual-layer true-normal ribbon quads and 3 traveling energy pulse nodes
     * driven by fpPulsePhase (24-bit LUT phase). Switches cleanly into BLEND_ADDITIVE and
     * restores BLEND_NORMAL on exit.
     *
     * Budget: max 10 Triangle2D + 0 Line2D. Zero heap allocations.
     */
    public static void drawPulsingScanBeam(
            fgolGraphics g,
            int x0,
            int y0,
            int x1,
            int y1,
            int halfWidth,
            int outerArgb,
            int coreArgb,
            int fpPulsePhase) {
        if (g == null || halfWidth <= 0) {
            return;
        }
        boolean drawOuter = (outerArgb >>> 24) != 0;
        boolean drawCore = (coreArgb >>> 24) != 0;
        if (!drawOuter && !drawCore) {
            return;
        }

        int pulseSin = safeSinFp(fpPulsePhase); // [-65536 .. +65536]
        int outerW = (int) (((long) halfWidth * (long) (65536 + (pulseSin >> 3))) >> 16);
        if (outerW < 1) {
            outerW = 1;
        }
        int coreW = (int) (((long) halfWidth * (long) (31000 - (pulseSin >> 3))) >> 16);
        if (coreW < 1) {
            coreW = 1;
        }

        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);

        // 1. Breathing outer energy sheath (2 Tri)
        if (drawOuter) {
            drawRibbonQuad(g, x0, y0, x1, y1, outerW, outerArgb);
        }

        // 2. Counter-pulsing hot core + 3 traveling energy nodes (2 + 6 = 8 Tri, same color batch)
        if (drawCore) {
            drawRibbonQuad(g, x0, y0, x1, y1, coreW, coreArgb);

            int dx = x1 - x0;
            int dy = y1 - y0;
            long distSq = ((long) dx * (long) dx) + ((long) dy * (long) dy);
            if (distSq >= 36L) {
                int baseFrac = (fpPulsePhase & ANGLE_MASK) >>> 8; // [0 .. 65535]
                int nodeR = coreW + 1;
                if (nodeR < 2) {
                    nodeR = 2;
                } else if (nodeR > 8) {
                    nodeR = 8;
                }
                for (int k = 0; k < 3; k++) {
                    int t = (baseFrac + (k * 21845)) & 0xFFFF;
                    int nx = x0 + (int) (((long) dx * (long) t) >> 16);
                    int ny = y0 + (int) (((long) dy * (long) t) >> 16);
                    drawDiamond(g, nx, ny, nodeR, nodeR, coreArgb);
                }
            }
        }

        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
    }
}
