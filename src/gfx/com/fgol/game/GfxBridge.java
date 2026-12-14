package com.fgol.game;

import com.fgol.lib.gfx.BaseScreen;
import com.fgol.lib.gfx.ClipRect;
import com.fgol.platform.graphics.fgolGraphics;

/**
 * Thin package-private bridge in com.fgol.game giving com.fgol.reborn.RebornGfx,
 * glGraphics, and BitmapFont clean access to package-private AnimSprite.lastBlendMode
 * and zero-allocation font clip-rect enforcement.
 */
public final class GfxBridge {

    private static final int CLIP_STACK_MAX = 8;
    private static final short[] sSavedClipX = new short[CLIP_STACK_MAX];
    private static final short[] sSavedClipY = new short[CLIP_STACK_MAX];
    private static final short[] sSavedClipW = new short[CLIP_STACK_MAX];
    private static final short[] sSavedClipH = new short[CLIP_STACK_MAX];
    private static int sClipStackDepth = 0;

    private GfxBridge() {
    }

    /**
     * Hooked from glGraphics.setCanvas(Canvas) at the start of every frame.
     * Keeps AnimSprite.lastBlendMode synchronized with BatchGLRenderer.onDrawFrame(),
     * which resets the OpenGL blend function to BLEND_NORMAL (0) every frame.
     */
    public static void onFrameBegin() {
        AnimSprite.lastBlendMode = 0;
        sClipStackDepth = 0;
    }

    /**
     * Sets blend mode on fgolGraphics and keeps AnimSprite.lastBlendMode in lockstep
     * so subsequent AnimSprite draws never skip a required GL blend transition.
     */
    public static void syncBlendMode(fgolGraphics g, int blendMode) {
        if (g != null) {
            g.setBlendMode(blendMode);
        }
        AnimSprite.lastBlendMode = blendMode;
    }

    /**
     * Returns the current AnimSprite.lastBlendMode value.
     */
    public static int getAnimSpriteLastBlendMode() {
        return AnimSprite.lastBlendMode;
    }

    /**
     * Resets blend color, draw color, GL blend mode, and AnimSprite.lastBlendMode.
     */
    public static void resetAnimSpriteState(fgolGraphics g) {
        if (g != null) {
            g.setBlendColor(-1);
            g.setColor(-1);
            g.setBlendMode(0);
        }
        AnimSprite.lastBlendMode = 0;
    }

    /**
     * Hooked from BitmapFont.drawTextWithScale(...) when fpScale != 65536 (P1-HUD-06).
     * Intersects BaseScreen.visibleRect in-place with callerClip without touching
     * BaseScreen's small 5-slot rectStack (eliminating overflow risk).
     * Returns true when a state entry was pushed; caller MUST invoke popFontClipRect().
     */
    public static boolean pushFontClipRect(ClipRect callerClip) {
        if (callerClip == null || BaseScreen.visibleRect == null || sClipStackDepth >= CLIP_STACK_MAX) {
            return false;
        }
        ClipRect vis = BaseScreen.visibleRect;
        int d = sClipStackDepth++;
        sSavedClipX[d] = vis.x0;
        sSavedClipY[d] = vis.y0;
        sSavedClipW[d] = vis.w;
        sSavedClipH[d] = vis.h;

        int vx0 = vis.x0;
        int vy0 = vis.y0;
        int vx1 = vx0 + vis.w;
        int vy1 = vy0 + vis.h;

        int cx0 = callerClip.x0;
        int cy0 = callerClip.y0;
        int cx1 = cx0 + callerClip.w;
        int cy1 = cy0 + callerClip.h;

        int ix0 = (cx0 > vx0) ? cx0 : vx0;
        int iy0 = (cy0 > vy0) ? cy0 : vy0;
        int ix1 = (cx1 < vx1) ? cx1 : vx1;
        int iy1 = (cy1 < vy1) ? cy1 : vy1;

        int iw = ix1 - ix0;
        int ih = iy1 - iy0;
        if (iw < 0) {
            iw = 0;
        }
        if (ih < 0) {
            ih = 0;
        }

        vis.x0 = (short) ix0;
        vis.y0 = (short) iy0;
        vis.w = (short) iw;
        vis.h = (short) ih;
        return true;
    }

    /**
     * Restores BaseScreen.visibleRect saved by the matching pushFontClipRect() call.
     */
    public static void popFontClipRect() {
        if (sClipStackDepth <= 0 || BaseScreen.visibleRect == null) {
            return;
        }
        int d = --sClipStackDepth;
        ClipRect vis = BaseScreen.visibleRect;
        vis.x0 = sSavedClipX[d];
        vis.y0 = sSavedClipY[d];
        vis.w = sSavedClipW[d];
        vis.h = sSavedClipH[d];
    }
}
