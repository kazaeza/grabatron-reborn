package com.fgol.reborn;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.os.Build;
import android.util.Log;
import com.fgol.game.GfxBridge;
import com.fgol.platform.display.SimpleGLRenderer;
import com.fgol.platform.graphics.fgolGraphics;
import com.fgol.platform.graphics.fgolImage;
import com.fgol.platform.system.Host;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Grabatron: REBORN v5 — Leak-Free, Context-Loss-Safe HD Custom Asset Loader & Safe Renderer.
 *
 * Loads straight-alpha RGBA .webp (with .png fallback) assets from APK assets/reborn/<key>.webp
 * into fgolImage instances backed by dedicated SimpleGLRenderer.textureCache slots [300..500]
 * (completely disjoint from vanilla R.raw [0..236] and dynamic fgolImage [511]).
 *
 * Android 16 / PowerVR / Adreno / Mali / ANGLE Bulletproof Upload Pipeline (Phase 5C / LIVE-BUG-3 fix):
 * - Reads asset bytes into RAM (byte[]) and decodes via BitmapFactory.decodeByteArray (bypassing
 *   AssetInputStream / nativeDecodeAsset quirks), with multi-stage fallback:
 *     1) BitmapFactory (inPremultiplied=false, ARGB_8888)
 *     2) BitmapFactory (inPremultiplied=true, ARGB_8888) + exact integer un-premultiply
 *     3) API 28+ ImageDecoder (ALLOCATOR_SOFTWARE, unpremultiplied -> premultiplied fallback)
 * - Packs pixels into a bottom-up, square Power-Of-Two (POT), straight-alpha RGBA8888 direct
 *   ByteBuffer with a 1px right/bottom clamp gutter (matching all 76 vanilla square-POT textures;
 *   non-square 512x256 assets such as bosses, Solaris-0, and Paranoia Radio Shack auto-pad cleanly
 *   into 512x512 square-POT surfaces with exact contentWidth/contentHeight sub-rect UV mapping)
 *   and recycles the temporary Bitmap immediately.
 * - Uploads via SimpleGLRenderer.loadTexureFromImage's native glTexImage2D(GL_TEXTURE_2D, 0,
 *   GL_RGBA, texSize, texSize, 0, GL_RGBA, GL_UNSIGNED_BYTE, compressedTexture) path
 *   (compressedFormat = 0x8058, pixelFormat = 0x1401, alpha = true, bitmap = null), completely
 *   bypassing GLUtils.texImage2D and aligning 100% with CompatGL.drawSpriteQuad,
 *   SimpleGLRenderer.drawSpriteEx, and BatchGLRenderer.drawSpriteExs (all apply v = 1.0f - v).
 * - Never permanently negative-caches transient (non-FileNotFoundException) decode failures.
 *
 * Canonical v7 41-asset manifest deterministically occupies slots 300..340 (indices 0..40),
 * preserving the legacy "ship6_claw" -> "ship6_claw_open" alias and graceful fallbacks.
 */
public final class RebornGfx {

    public static final int BLEND_NORMAL = 0;
    public static final int BLEND_ADDITIVE = 1;

    // Canonical v7 integer asset IDs [0..40] -> deterministic textureCache slots [300..340]
    public static final int ASSET_ID_SHIP6_HULL = 0;
    public static final int ASSET_ID_SHIP6_HANGAR = 1;
    public static final int ASSET_ID_SHIP6_CLAW_OPEN = 2;
    public static final int ASSET_ID_SHIP6_CLAW_CLOSED = 3;
    public static final int ASSET_ID_SHIP6_CLAW = ASSET_ID_SHIP6_CLAW_OPEN; // Legacy alias
    public static final int ASSET_ID_BOSS_VALKYRIE = 4;
    public static final int ASSET_ID_BOSS_DRONE_VALKYRIE = 5;
    public static final int ASSET_ID_BOSS_ICARUS = 6;
    public static final int ASSET_ID_BOSS_RELAY_POD = 7;
    public static final int ASSET_ID_BOSS_NIGHTSHADE = 8;
    public static final int ASSET_ID_BOSS_ARCHON = 9;
    public static final int ASSET_ID_BOSS_ARCHON_SHARD = 10;
    public static final int ASSET_ID_PORTRAIT_VEX = 11;
    public static final int ASSET_ID_PORTRAIT_KANE = 12;
    public static final int ASSET_ID_PORTRAIT_VANCE = 13;
    public static final int ASSET_ID_PORTRAIT_HALE = 14;
    public static final int ASSET_ID_PORTRAIT_ARCHON = 15;
    public static final int ASSET_ID_SHIP6_HALO_RING = 16;
    public static final int ASSET_ID_SHIP6_THRUSTER_FLARE = 17;
    public static final int ASSET_ID_BOSS_VALKYRIE_BAY_OPEN = 18;
    public static final int ASSET_ID_BOSS_ICARUS_PULSE = 19;
    public static final int ASSET_ID_BOSS_NIGHTSHADE_BURN = 20;
    public static final int ASSET_ID_BOSS_ARCHON_RING = 21;
    public static final int ASSET_ID_NPC_DALE_WALK1 = 22;
    public static final int ASSET_ID_NPC_DALE_WALK2 = 23;
    public static final int ASSET_ID_NPC_DALE_FLAIL = 24;
    public static final int ASSET_ID_BLDG_RADIO_SHACK = 25;
    public static final int ASSET_ID_BLDG_RADIO_SHACK_RUIN = 26;
    public static final int ASSET_ID_BLDG_RADIO_DISH = 27;
    public static final int ASSET_ID_PORTRAIT_DALE = 28;
    public static final int ASSET_ID_BOSS_VALKYRIE_NACELLE = 29;
    public static final int ASSET_ID_BOSS_VALKYRIE_TURRET = 30;
    // Canonical v7 Nano Banana pre-rendered 3D multi-frame sprite sheets [31..40] -> slots [331..340]
    public static final int ASSET_ID_BOSS_VALKYRIE_SHEET = 31;
    public static final int ASSET_ID_BOSS_ICARUS_SHEET = 32;
    public static final int ASSET_ID_BOSS_NIGHTSHADE_SHEET = 33;
    public static final int ASSET_ID_BOSS_ARCHON_SHEET = 34;
    public static final int ASSET_ID_SHIP6_SOLARIS_SHEET = 35;
    public static final int ASSET_ID_BOSS_DRONE_VALKYRIE_SHEET = 36;
    public static final int ASSET_ID_BOSS_RELAY_POD_SHEET = 37;
    public static final int ASSET_ID_BOSS_ARCHON_SHARD_SHEET = 38;
    public static final int ASSET_ID_NPC_DALE_SHEET = 39;
    public static final int ASSET_ID_BLDG_RADIO_DISH_SHEET = 40;
    public static final int CANONICAL_ASSET_COUNT = 41;

    // SimpleGLRenderer.loadTexureFromImage direct glTexImage2D constants
    private static final int GL_RGBA8_FMT = 32856;       // 0x8058 -> glTexImage2D(GL_RGBA) + v=1-v
    private static final int GL_UNSIGNED_BYTE_TYPE = 5121; // 0x1401 -> GL_UNSIGNED_BYTE
    private static final int MIN_TEX_DIM = 16;
    private static final int MAX_TEX_DIM = 2048;

    private static final int MAX_TRANSIENT_RETRIES = 4;
    private static final long TRANSIENT_RETRY_COOLDOWN_MS = 500L;
    private static final int ASSET_READ_BUF_SIZE = 8192;

    private static final String LOG_TAG = "RebornGfx";
    private static final String KEY_SHIP6_CLAW_LEGACY = "ship6_claw";
    private static final String KEY_SHIP6_CLAW_OPEN = "ship6_claw_open";
    private static final String KEY_SHIP6_CLAW_CLOSED = "ship6_claw_closed";

    private static final String[] CANONICAL_ASSET_KEYS = {
        "ship6_hull",             // 0  -> slot 300
        "ship6_hangar_icon",      // 1  -> slot 301
        "ship6_claw_open",        // 2  -> slot 302
        "ship6_claw_closed",      // 3  -> slot 303
        "boss_valkyrie",          // 4  -> slot 304
        "boss_drone_valkyrie",    // 5  -> slot 305
        "boss_icarus",            // 6  -> slot 306
        "boss_relay_pod",         // 7  -> slot 307
        "boss_nightshade",        // 8  -> slot 308
        "boss_archon",            // 9  -> slot 309
        "boss_archon_shard",      // 10 -> slot 310
        "portrait_vex",           // 11 -> slot 311
        "portrait_kane",          // 12 -> slot 312
        "portrait_vance",         // 13 -> slot 313
        "portrait_hale",          // 14 -> slot 314
        "portrait_archon",        // 15 -> slot 315
        "ship6_halo_ring",        // 16 -> slot 316
        "ship6_thruster_flare",   // 17 -> slot 317
        "boss_valkyrie_bay_open", // 18 -> slot 318
        "boss_icarus_pulse",      // 19 -> slot 319
        "boss_nightshade_burn",   // 20 -> slot 320
        "boss_archon_ring",       // 21 -> slot 321
        "npc_dale_walk1",         // 22 -> slot 322
        "npc_dale_walk2",         // 23 -> slot 323
        "npc_dale_flail",         // 24 -> slot 324
        "bldg_radio_shack",       // 25 -> slot 325
        "bldg_radio_shack_ruin",  // 26 -> slot 326
        "bldg_radio_dish",        // 27 -> slot 327
        "portrait_dale",          // 28 -> slot 328
        "boss_valkyrie_nacelle",      // 29 -> slot 329
        "boss_valkyrie_turret",       // 30 -> slot 330
        "boss_valkyrie_sheet",        // 31 -> slot 331 (1024x1024, 2x4)
        "boss_icarus_sheet",          // 32 -> slot 332 (1024x1024, 2x4)
        "boss_nightshade_sheet",      // 33 -> slot 333 (1024x1024, 2x4)
        "boss_archon_sheet",          // 34 -> slot 334 (1024x1024, 2x4)
        "ship6_solaris_sheet",        // 35 -> slot 335 (1024x1024, 2x4)
        "boss_drone_valkyrie_sheet",  // 36 -> slot 336 (512x512, 2x2)
        "boss_relay_pod_sheet",       // 37 -> slot 337 (512x512, 2x2)
        "boss_archon_shard_sheet",    // 38 -> slot 338 (512x512, 2x2)
        "npc_dale_sheet",             // 39 -> slot 339 (1024x512, 4x2)
        "bldg_radio_dish_sheet"       // 40 -> slot 340 (512x512, 2x2)
    };

    private static final String ASSET_DIR = "reborn/";
    private static final int FIRST_CACHE_SLOT = 300;
    private static final int MAX_ASSETS = 201; // Slots 300..500 inside SimpleGLRenderer.textureCache[512]
    private static final int RES_ID_PREFIX = 0x7F900000;

    private static final Object LOCK = new Object();
    private static final String[] sKeys = new String[MAX_ASSETS];
    private static final RebornImage[] sImages = new RebornImage[MAX_ASSETS];
    private static final boolean[] sMissing = new boolean[MAX_ASSETS];
    private static final int[] sFailCount = new int[MAX_ASSETS];
    private static final long[] sNextRetryMs = new long[MAX_ASSETS];
    private static volatile int sCount = CANONICAL_ASSET_COUNT;
    private static volatile int sGlGeneration = 0;

    static {
        initCanonicalTable();
    }

    private RebornGfx() {
    }

    private static void initCanonicalTable() {
        for (int i = 0; i < CANONICAL_ASSET_COUNT; i++) {
            sKeys[i] = CANONICAL_ASSET_KEYS[i];
            sImages[i] = null;
            sMissing[i] = false;
            sFailCount[i] = 0;
            sNextRetryMs[i] = 0L;
        }
        sCount = CANONICAL_ASSET_COUNT;
    }

    /**
     * Decoded straight-alpha RGBA8888 square-POT surface ready for direct glTexImage2D upload.
     */
    private static final class DecodedSurface {
        final ByteBuffer rgbaBuffer;
        final int contentW;
        final int contentH;
        final int texSize;

        DecodedSurface(ByteBuffer rgbaBuffer, int contentW, int contentH, int texSize) {
            this.rgbaBuffer = rgbaBuffer;
            this.contentW = contentW;
            this.contentH = contentH;
            this.texSize = texSize;
        }
    }

    /**
     * Outcome of an asset decode attempt distinguishing definite absence (FNFE) from transient errors.
     */
    private static final class DecodeAttempt {
        final DecodedSurface surface;
        final boolean allNotFound;

        DecodeAttempt(DecodedSurface surface, boolean allNotFound) {
            this.surface = surface;
            this.allNotFound = allNotFound;
        }
    }

    /**
     * Isolated API 28+ ImageDecoder fallback so API 24-27 devices never link ImageDecoder classes.
     */
    private static final class Api28Decoder {
        static Bitmap decode(byte[] data, final boolean unpremultiplied) {
            try {
                ImageDecoder.Source src = ImageDecoder.createSource(ByteBuffer.wrap(data));
                return ImageDecoder.decodeBitmap(src, new ImageDecoder.OnHeaderDecodedListener() {
                    @Override
                    public void onHeaderDecoded(
                            ImageDecoder decoder,
                            ImageDecoder.ImageInfo info,
                            ImageDecoder.Source source) {
                        decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                        decoder.setUnpremultipliedRequired(unpremultiplied);
                    }
                });
            } catch (Throwable ignored) {
                return null;
            }
        }
    }

    /**
     * Custom fgolImage subclass backed by a bottom-up square-POT straight-RGBA8888 direct ByteBuffer
     * (compressedFormat = 0x8058, pixelFormat = GL_UNSIGNED_BYTE, alpha = true, bitmap = null).
     * SimpleGLRenderer.loadTexureFromImage uploads this directly via gl.glTexImage2D and immediately
     * clears compressedTexture = null on success; reload() transparently repopulates it after EGL
     * context loss (onSurfaceCreated -> invalidateCachedTextures).
     */
    private static final class RebornImage extends fgolImage {
        final String assetKey;
        int contentWidth;
        int contentHeight;

        RebornImage(String assetKey, DecodedSurface surface, int resourceID) {
            super((Buffer) surface.rgbaBuffer, resourceID);
            this.assetKey = assetKey;
            this.filename = ASSET_DIR + assetKey;
            applySurface(surface);
            this.isDynamic = false;
            this.pointSampling = false;
        }

        private void applySurface(DecodedSurface surface) {
            this.bitmap = null;
            this.compressedTexture = surface.rgbaBuffer;
            this.origWidth = surface.texSize;
            this.origHeight = surface.texSize;
            this.ooWidth = surface.texSize > 0 ? (1.0f / (float) surface.texSize) : 0.0f;
            this.ooHeight = surface.texSize > 0 ? (1.0f / (float) surface.texSize) : 0.0f;
            this.contentWidth = surface.contentW;
            this.contentHeight = surface.contentH;
            this.compressedFormat = GL_RGBA8_FMT;
            this.pixelFormat = GL_UNSIGNED_BYTE_TYPE;
            this.alpha = true;
            this.invalidated = false;
        }

        @Override
        public void reload() {
            // Clear prior buffers first so a failed decode can never leave stale references.
            this.bitmap = null;
            this.compressedTexture = null;
            DecodeAttempt attempt = decodeAssetWithFallback(this.assetKey);
            if (attempt.surface != null) {
                applySurface(attempt.surface);
            } else {
                logWarn("reload failed for assetKey=" + this.assetKey);
            }
        }
    }

    /**
     * Lazy-loads (or returns cached) custom HD asset from assets/reborn/<assetKey>.webp (or .png).
     * Zero heap allocations on cache hit. Handles legacy "ship6_claw" -> "ship6_claw_open" alias
     * transparently on slot 302. Safely returns null if asset is absent or Host is not ready,
     * ensuring callers NEVER bind texId == 0 or emit black squares.
     */
    public static fgolImage getAsset(String assetKey) {
        if (assetKey == null || assetKey.length() == 0) {
            return null;
        }

        String lookupKey = resolveFastAlias(assetKey);

        // Fast lock-free read path (zero allocations for all bare keys and aliases).
        int n = sCount;
        for (int i = 0; i < n; i++) {
            String k = sKeys[i];
            if (k == lookupKey || (k != null && k.equals(lookupKey))) {
                RebornImage img = sImages[i];
                if (img != null) {
                    return img;
                }
                if (sMissing[i]) {
                    return null;
                }
                if (sFailCount[i] >= MAX_TRANSIENT_RETRIES) {
                    return null;
                }
                long retryAt = sNextRetryMs[i];
                if (retryAt != 0L && System.currentTimeMillis() < retryAt) {
                    return null;
                }
                // Canonical slot not yet loaded or retry cooldown elapsed -> synchronized loader.
                break;
            }
        }

        return loadAssetLocked(lookupKey);
    }

    /**
     * Returns true if the given asset key exists and loaded cleanly.
     */
    public static boolean hasAsset(String assetKey) {
        return getAsset(assetKey) != null;
    }

    /**
     * Pre-warms one or more asset keys (recommended during screen open / mission load).
     */
    public static void preload(String... assetKeys) {
        if (assetKeys == null) {
            return;
        }
        for (int i = 0; i < assetKeys.length; i++) {
            getAsset(assetKeys[i]);
        }
    }

    /**
     * Pre-warms all 41 canonical v7 assets.
     */
    public static void preloadAllCanonical() {
        for (int i = 0; i < CANONICAL_ASSET_COUNT; i++) {
            getAsset(CANONICAL_ASSET_KEYS[i]);
        }
    }

    /**
     * Draws a custom HD sprite centered at (screenX, screenY) with size (drawW x drawH),
     * fixed-point rotation fpRot (16.16 LUT angle), ARGB tint (-1 = untinted), and blendMode
     * (0 = BLEND_NORMAL, 1 = BLEND_ADDITIVE).
     *
     * Restores blend color and BLEND_NORMAL cleanly on exit. Zero heap allocations per call.
     */
    public static void drawSprite(
            fgolGraphics g,
            String assetKey,
            int screenX,
            int screenY,
            int drawW,
            int drawH,
            int fpRot,
            int argbTint,
            int blendMode) {
        drawSprite(g, assetKey, screenX, screenY, drawW, drawH, fpRot, false, argbTint, blendMode);
    }

    /**
     * Draws a custom HD sprite centered at (screenX, screenY) with optional horizontal mirror flipX
     * (trans = flipX ? 1 : 0), supported for both unrotated and rotated draws.
     */
    public static void drawSprite(
            fgolGraphics g,
            String assetKey,
            int screenX,
            int screenY,
            int drawW,
            int drawH,
            int fpRot,
            boolean flipX,
            int argbTint,
            int blendMode) {
        if (g == null || drawW <= 0 || drawH <= 0) {
            return;
        }
        // Skip completely transparent draws (alpha == 0) to save draw-list slots.
        if ((argbTint >>> 24) == 0) {
            return;
        }

        fgolImage img = getAsset(assetKey);
        if (img == null) {
            return;
        }

        int srcW = getContentWidth(img);
        int srcH = getContentHeight(img);
        if (srcW <= 2 || srcH <= 2) {
            return;
        }

        int trans = flipX ? 1 : 0;
        int safeBlend = (blendMode == BLEND_ADDITIVE) ? BLEND_ADDITIVE : BLEND_NORMAL;
        int prevTint = g.getBlendColor();

        g.setBlendColor(argbTint);
        GfxBridge.syncBlendMode(g, safeBlend);

        if (fpRot == 0) {
            int left = screenX - (drawW >> 1);
            int top = screenY - (drawH >> 1);
            g.drawRegionStretched(img, 0, 0, srcW, srcH, trans, left, top, drawW, drawH);
        } else {
            // glGraphics.drawSpriteRotated insets UV by 1px per edge (w - 2, h - 2) and scales uniformly.
            int fpScaleW = (int) ((((long) drawW) << 16) / (long) (srcW - 2));
            int fpScaleH = (int) ((((long) drawH) << 16) / (long) (srcH - 2));
            int fpScale = (fpScaleW < fpScaleH) ? fpScaleW : fpScaleH;
            if (fpScale > 0) {
                g.drawSpriteRotated(img, 0, 0, srcW, srcH, trans, screenX, screenY, fpRot, fpScale);
            }
        }

        g.setBlendColor(prevTint);
        if (safeBlend != BLEND_NORMAL) {
            GfxBridge.syncBlendMode(g, BLEND_NORMAL);
        }
    }

    /**
     * Draws a single frame cell (frameIdx in [0 .. cols*rows - 1], row-major from top-left)
     * from a multi-frame grid sprite sheet centered at (screenX, screenY) with size (drawW x drawH),
     * fixed-point rotation fpRot (24-bit LUT angle), horizontal mirror flipX, ARGB tint (-1 = untinted),
     * and blendMode (0 = BLEND_NORMAL, 1 = BLEND_ADDITIVE).
     *
     * PowerVR/ANGLE Neighbor-Bleed & Orientation Safety:
     * - For fpRot == 0: insets UV by 1px per cell edge (u0 + 1, v0 + 1, cellW - 2, cellH - 2)
     *   to guarantee 0px GL_LINEAR bleed from adjacent grid cells.
     * - For fpRot != 0: delegates to glGraphics.drawSpriteRotated(u0, v0, cellW, cellH, ...)
     *   which already applies the exact 1px cell-edge inset (u + 1, v + 1, w - 2, h - 2).
     * - Verified with compressedFormat = 0x8058 bottom-up row layout: row 0 is strictly the TOP
     *   row of the WebP image and row (rows - 1) is strictly the BOTTOM row for both fpRot == 0
     *   and fpRot != 0, and both flipX == false and flipX == true.
     *
     * Restores blend color and BLEND_NORMAL cleanly on exit. Zero heap allocations per call.
     */
    public static void drawSpriteFrame(
            fgolGraphics g,
            String assetKey,
            int frameIdx,
            int cols,
            int rows,
            int screenX,
            int screenY,
            int drawW,
            int drawH,
            int fpRot,
            boolean flipX,
            int argbTint,
            int blendMode) {
        if (g == null || cols <= 0 || rows <= 0 || drawW <= 0 || drawH <= 0) {
            return;
        }
        // Skip completely transparent draws (alpha == 0) to save draw-list slots.
        if ((argbTint >>> 24) == 0) {
            return;
        }

        fgolImage img = getAsset(assetKey);
        if (img == null) {
            return;
        }

        int srcW = getContentWidth(img);
        int srcH = getContentHeight(img);
        int cellW = srcW / cols;
        int cellH = srcH / rows;
        if (cellW <= 2 || cellH <= 2) {
            return;
        }

        int totalFrames = cols * rows;
        if (frameIdx < 0) {
            frameIdx = 0;
        } else if (frameIdx >= totalFrames) {
            frameIdx = totalFrames - 1;
        }

        int col = frameIdx % cols;
        int row = frameIdx / cols;
        int u0 = col * cellW;
        int v0 = row * cellH;

        int trans = flipX ? 1 : 0;
        int safeBlend = (blendMode == BLEND_ADDITIVE) ? BLEND_ADDITIVE : BLEND_NORMAL;
        int prevTint = g.getBlendColor();

        g.setBlendColor(argbTint);
        GfxBridge.syncBlendMode(g, safeBlend);

        if (fpRot == 0) {
            int left = screenX - (drawW >> 1);
            int top = screenY - (drawH >> 1);
            g.drawRegionStretched(img, u0 + 1, v0 + 1, cellW - 2, cellH - 2, trans, left, top, drawW, drawH);
        } else {
            // glGraphics.drawSpriteRotated already insets UV by 1px per edge (w - 2, h - 2).
            int fpScaleW = (int) ((((long) drawW) << 16) / (long) (cellW - 2));
            int fpScaleH = (int) ((((long) drawH) << 16) / (long) (cellH - 2));
            int fpScale = (fpScaleW < fpScaleH) ? fpScaleW : fpScaleH;
            if (fpScale > 0) {
                g.drawSpriteRotated(img, u0, v0, cellW, cellH, trans, screenX, screenY, fpRot, fpScale);
            }
        }

        g.setBlendColor(prevTint);
        if (safeBlend != BLEND_NORMAL) {
            GfxBridge.syncBlendMode(g, BLEND_NORMAL);
        }
    }

    /**
     * Vertically-clipped upright multi-frame sprite-sheet draw using top-left coordinates (x, y)
     * and unclipped size (w, h), strictly cropped against [clipTopY .. clipBotY] with 1px inner
     * cell UV inset to prevent GL_LINEAR neighbor-cell bleed in scrolled Hangar hero previews.
     *
     * Restores blend color and BLEND_NORMAL cleanly on exit. Zero heap allocations per call.
     */
    public static void drawSpriteFrameClippedY(
            fgolGraphics g,
            String assetKey,
            int frameIdx,
            int cols,
            int rows,
            int x,
            int y,
            int w,
            int h,
            boolean flipX,
            int tintARGB,
            int blendMode,
            int clipTopY,
            int clipBotY) {
        if (g == null || cols <= 0 || rows <= 0 || w <= 0 || h <= 0 || clipTopY >= clipBotY) {
            return;
        }
        if (y + h <= clipTopY || y >= clipBotY) {
            return;
        }
        if ((tintARGB >>> 24) == 0) {
            return;
        }

        fgolImage img = getAsset(assetKey);
        if (img == null) {
            return;
        }

        int srcW = getContentWidth(img);
        int srcH = getContentHeight(img);
        int cellW = srcW / cols;
        int cellH = srcH / rows;
        if (cellW <= 2 || cellH <= 2) {
            return;
        }

        int totalFrames = cols * rows;
        if (frameIdx < 0) {
            frameIdx = 0;
        } else if (frameIdx >= totalFrames) {
            frameIdx = totalFrames - 1;
        }

        int col = frameIdx % cols;
        int row = frameIdx / cols;
        int innerU = (col * cellW) + 1;
        int innerV = (row * cellH) + 1;
        int innerW = cellW - 2;
        int innerH = cellH - 2;

        int visTop = (y > clipTopY) ? y : clipTopY;
        int visBot = (y + h < clipBotY) ? (y + h) : clipBotY;
        int visH = visBot - visTop;
        if (visH <= 0) {
            return;
        }

        int relY0 = (int) ((((long) (visTop - y)) * (long) innerH) / (long) h);
        int relY1 = (int) (((((long) (visBot - y)) * (long) innerH) + (long) (h >> 1)) / (long) h);
        if (relY0 < 0) {
            relY0 = 0;
        }
        if (relY0 >= innerH) {
            return;
        }
        if (relY1 > innerH) {
            relY1 = innerH;
        }
        if (relY1 <= relY0) {
            relY1 = relY0 + 1;
            if (relY1 > innerH) {
                return;
            }
        }
        int cropH = relY1 - relY0;

        int trans = flipX ? 1 : 0;
        int safeBlend = (blendMode == BLEND_ADDITIVE) ? BLEND_ADDITIVE : BLEND_NORMAL;
        int prevTint = g.getBlendColor();

        g.setBlendColor(tintARGB);
        GfxBridge.syncBlendMode(g, safeBlend);
        g.drawRegionStretched(img, innerU, innerV + relY0, innerW, cropH, trans, x, visTop, w, visH);
        g.setBlendColor(prevTint);
        if (safeBlend != BLEND_NORMAL) {
            GfxBridge.syncBlendMode(g, BLEND_NORMAL);
        }
    }

    /**
     * Vertically-clipped upright sprite draw (P0-GFX-01) using top-left coordinates (x, y)
     * and unclipped size (w, h), strictly cropped against [clipTopY .. clipBotY].
     *
     * Proportionally crops source pixel rows [srcY0 .. srcY1] inside [0 .. contentHeight]
     * using bottom-up compressedFormat=0x8058 UVs (verified in CompatGL.drawSpriteQuad) so scrolled
     * Hangar previews never bleed above Row-1 ship tabs or below the viewport.
     */
    public static void drawSpriteClippedY(
            fgolGraphics g,
            String assetKey,
            int x,
            int y,
            int w,
            int h,
            int tintARGB,
            int blendMode,
            int clipTopY,
            int clipBotY) {
        if (g == null || w <= 0 || h <= 0 || clipTopY >= clipBotY) {
            return;
        }
        if (y + h <= clipTopY || y >= clipBotY) {
            return;
        }
        if ((tintARGB >>> 24) == 0) {
            return;
        }

        fgolImage img = getAsset(assetKey);
        if (img == null) {
            return;
        }

        int srcW = getContentWidth(img);
        int srcH = getContentHeight(img);
        if (srcW <= 0 || srcH <= 0) {
            return;
        }

        int visTop = (y > clipTopY) ? y : clipTopY;
        int visBot = (y + h < clipBotY) ? (y + h) : clipBotY;
        int visH = visBot - visTop;
        if (visH <= 0) {
            return;
        }

        int srcY0 = (int) ((((long) (visTop - y)) * (long) srcH) / (long) h);
        int srcY1 = (int) (((((long) (visBot - y)) * (long) srcH) + (long) (h >> 1)) / (long) h);
        if (srcY0 < 0) {
            srcY0 = 0;
        }
        if (srcY0 >= srcH) {
            return;
        }
        if (srcY1 > srcH) {
            srcY1 = srcH;
        }
        if (srcY1 <= srcY0) {
            srcY1 = srcY0 + 1;
            if (srcY1 > srcH) {
                return;
            }
        }
        int cropH = srcY1 - srcY0;

        int safeBlend = (blendMode == BLEND_ADDITIVE) ? BLEND_ADDITIVE : BLEND_NORMAL;
        int prevTint = g.getBlendColor();

        g.setBlendColor(tintARGB);
        GfxBridge.syncBlendMode(g, safeBlend);
        g.drawRegionStretched(img, 0, srcY0, srcW, cropH, 0, x, visTop, w, visH);
        g.setBlendColor(prevTint);
        if (safeBlend != BLEND_NORMAL) {
            GfxBridge.syncBlendMode(g, BLEND_NORMAL);
        }
    }

    /**
     * Integer assetId overload of drawSpriteClippedY (locked signature).
     * Resolves canonical ASSET_ID_* [0..40] or RebornImage resourceID slots cleanly.
     */
    public static void drawSpriteClippedY(
            fgolGraphics g,
            int assetId,
            int x,
            int y,
            int w,
            int h,
            int tintARGB,
            int blendMode,
            int clipTopY,
            int clipBotY) {
        String key = resolveAssetKeyById(assetId);
        if (key != null) {
            drawSpriteClippedY(g, key, x, y, w, h, tintARGB, blendMode, clipTopY, clipBotY);
        }
    }

    private static String resolveAssetKeyById(int assetId) {
        if (assetId >= 0 && assetId < CANONICAL_ASSET_COUNT) {
            return CANONICAL_ASSET_KEYS[assetId];
        }
        int slot = assetId & 0xFFFF;
        if (slot >= FIRST_CACHE_SLOT && slot < FIRST_CACHE_SLOT + MAX_ASSETS) {
            int idx = slot - FIRST_CACHE_SLOT;
            if (idx >= 0 && idx < sCount) {
                return sKeys[idx];
            }
        }
        return null;
    }

    /**
     * Draws a character portrait at top-left (x, y) sized (w x h) with opacity alpha [0..255]
     * in BLEND_NORMAL. Safely no-ops if portrait asset is missing or alpha <= 0.
     */
    public static void drawPortrait(
            fgolGraphics g,
            String portraitKey,
            int x,
            int y,
            int w,
            int h,
            int alpha) {
        if (g == null || w <= 0 || h <= 0 || alpha <= 0) {
            return;
        }
        if (alpha > 255) {
            alpha = 255;
        }

        fgolImage img = getAsset(portraitKey);
        if (img == null) {
            return;
        }

        int srcW = getContentWidth(img);
        int srcH = getContentHeight(img);
        if (srcW <= 0 || srcH <= 0) {
            return;
        }

        int prevTint = g.getBlendColor();
        GfxBridge.syncBlendMode(g, BLEND_NORMAL);
        g.setBlendColor((alpha << 24) | 0x00FFFFFF);
        g.drawRegionStretched(img, 0, 0, srcW, srcH, 0, x, y, w, h);
        g.setBlendColor(prevTint);
    }

    /**
     * Restores fgolGraphics and AnimSprite to a guaranteed clean baseline:
     * blendColor = 0xFFFFFFFF (-1), color = 0xFFFFFFFF (-1), blendMode = BLEND_NORMAL (0).
     */
    public static void resetGraphicsState(fgolGraphics g) {
        GfxBridge.resetAnimSpriteState(g);
    }

    /**
     * Hooked from SimpleGLRenderer.onSurfaceCreated() immediately after invalidateCachedTextures().
     * Clears negative-cache and transient-retry flags in-place (keeping canonical slots 300..340
     * and extra slots stable) and leaves cached RebornImage objects ready for automatic
     * RebornImage.reload() on next draw.
     */
    public static void onGlSurfaceCreated() {
        sGlGeneration++;
        synchronized (LOCK) {
            int n = sCount;
            for (int i = 0; i < n; i++) {
                sMissing[i] = false;
                sFailCount[i] = 0;
                sNextRetryMs[i] = 0L;
                RebornImage img = sImages[i];
                if (img != null) {
                    // SimpleGLRenderer.invalidateCachedTextures() already reset textureCache[slot] = -1,
                    // so keep invalidated=false to avoid redundant glDeleteTextures.
                    img.invalidated = false;
                }
            }
        }
    }

    /**
     * Returns how many GL surface creations have occurred (diagnostic helper).
     */
    public static int getGlGeneration() {
        return sGlGeneration;
    }

    /**
     * Releases all cached GPU textures and clears any unuploaded CPU buffers.
     */
    public static void unloadAll() {
        synchronized (LOCK) {
            int n = sCount;
            for (int i = 0; i < n; i++) {
                RebornImage img = sImages[i];
                if (img != null) {
                    img.deleteFromGraphicsMemory();
                    img.compressedTexture = null;
                    Bitmap bmp = img.bitmap;
                    img.bitmap = null;
                    if (bmp != null && !bmp.isRecycled()) {
                        bmp.recycle();
                    }
                }
                sKeys[i] = null;
                sImages[i] = null;
                sMissing[i] = false;
                sFailCount[i] = 0;
                sNextRetryMs[i] = 0L;
            }
            initCanonicalTable();
        }
    }

    private static int getContentWidth(fgolImage img) {
        if (img instanceof RebornImage) {
            return ((RebornImage) img).contentWidth;
        }
        return img.origWidth;
    }

    private static int getContentHeight(fgolImage img) {
        if (img instanceof RebornImage) {
            return ((RebornImage) img).contentHeight;
        }
        return img.origHeight;
    }

    private static String resolveFastAlias(String key) {
        if (KEY_SHIP6_CLAW_LEGACY == key || KEY_SHIP6_CLAW_LEGACY.equals(key)) {
            return KEY_SHIP6_CLAW_OPEN;
        }
        return key;
    }

    private static fgolImage loadAssetLocked(String assetKey) {
        synchronized (LOCK) {
            String normalizedKey = normalizeKey(assetKey);
            if (normalizedKey == null || normalizedKey.length() == 0) {
                return null;
            }

            int slotIdx = -1;
            int n = sCount;
            for (int i = 0; i < n; i++) {
                String k = sKeys[i];
                if (k != null && (k == normalizedKey || k.equals(normalizedKey))) {
                    if (sImages[i] != null) {
                        return sImages[i];
                    }
                    if (sMissing[i] || sFailCount[i] >= MAX_TRANSIENT_RETRIES) {
                        return null;
                    }
                    long retryAt = sNextRetryMs[i];
                    if (retryAt != 0L && System.currentTimeMillis() < retryAt) {
                        return null;
                    }
                    slotIdx = i;
                    break;
                }
            }

            // Do not negative-cache if Host Activity / AssetManager is not ready yet.
            if (Host.instance == null) {
                return null;
            }
            if (slotIdx < 0) {
                if (n >= MAX_ASSETS) {
                    return null;
                }
                slotIdx = n;
                sKeys[slotIdx] = normalizedKey;
                sCount = n + 1;
            }

            DecodeAttempt attempt = decodeAssetWithFallback(normalizedKey);
            DecodedSurface surface = attempt.surface;
            if (surface == null || surface.rgbaBuffer == null || surface.texSize <= 0) {
                sImages[slotIdx] = null;
                if (attempt.allNotFound) {
                    sMissing[slotIdx] = true;
                    sFailCount[slotIdx] = 0;
                    sNextRetryMs[slotIdx] = 0L;
                    logWarn("asset not found in APK: " + ASSET_DIR + normalizedKey);
                } else {
                    sMissing[slotIdx] = false;
                    sFailCount[slotIdx]++;
                    sNextRetryMs[slotIdx] = System.currentTimeMillis() + TRANSIENT_RETRY_COOLDOWN_MS;
                    logWarn("transient decode failure (" + sFailCount[slotIdx] + "/"
                            + MAX_TRANSIENT_RETRIES + ") for asset: " + normalizedKey);
                }
                return null;
            }

            int resId = RES_ID_PREFIX | (FIRST_CACHE_SLOT + slotIdx);
            RebornImage img = new RebornImage(normalizedKey, surface, resId);
            sImages[slotIdx] = img;
            sMissing[slotIdx] = false;
            sFailCount[slotIdx] = 0;
            sNextRetryMs[slotIdx] = 0L;

            SimpleGLRenderer.markImageForUpload(img);
            return img;
        }
    }

    private static String normalizeKey(String key) {
        String s = key;
        if (s.startsWith("/")) {
            s = s.substring(1);
        }
        if (s.startsWith(ASSET_DIR)) {
            s = s.substring(ASSET_DIR.length());
        }
        if (s.endsWith(".webp")) {
            s = s.substring(0, s.length() - 5);
        } else if (s.endsWith(".png")) {
            s = s.substring(0, s.length() - 4);
        }
        if (KEY_SHIP6_CLAW_LEGACY.equals(s)) {
            return KEY_SHIP6_CLAW_OPEN;
        }
        return s;
    }

    private static DecodeAttempt decodeAssetWithFallback(String normalizedKey) {
        DecodeAttempt primary = decodeAssetSurface(normalizedKey);
        if (primary.surface != null) {
            return primary;
        }
        boolean allNotFound = primary.allNotFound;

        // Graceful fallbacks if closed or split claw assets are absent during partial builds.
        if (KEY_SHIP6_CLAW_CLOSED.equals(normalizedKey)) {
            DecodeAttempt openAttempt = decodeAssetSurface(KEY_SHIP6_CLAW_OPEN);
            if (openAttempt.surface != null) {
                return openAttempt;
            }
            allNotFound = allNotFound && openAttempt.allNotFound;

            DecodeAttempt legacyAttempt = decodeAssetSurface(KEY_SHIP6_CLAW_LEGACY);
            if (legacyAttempt.surface != null) {
                return legacyAttempt;
            }
            return new DecodeAttempt(null, allNotFound && legacyAttempt.allNotFound);
        }
        if (KEY_SHIP6_CLAW_OPEN.equals(normalizedKey)) {
            DecodeAttempt legacyAttempt = decodeAssetSurface(KEY_SHIP6_CLAW_LEGACY);
            if (legacyAttempt.surface != null) {
                return legacyAttempt;
            }
            return new DecodeAttempt(null, allNotFound && legacyAttempt.allNotFound);
        }
        return new DecodeAttempt(null, allNotFound);
    }

    private static DecodeAttempt decodeAssetSurface(String normalizedKey) {
        Host host = Host.instance;
        if (host == null || normalizedKey == null || normalizedKey.length() == 0) {
            return new DecodeAttempt(null, false);
        }
        AssetManager assets;
        try {
            assets = host.getAssets();
        } catch (Throwable t) {
            logWarn("getAssets failed for " + normalizedKey + ": " + t);
            return new DecodeAttempt(null, false);
        }
        if (assets == null) {
            return new DecodeAttempt(null, false);
        }

        DecodeAttempt webp = decodeSinglePath(assets, ASSET_DIR + normalizedKey + ".webp");
        if (webp.surface != null) {
            return webp;
        }
        DecodeAttempt png = decodeSinglePath(assets, ASSET_DIR + normalizedKey + ".png");
        if (png.surface != null) {
            return png;
        }
        return new DecodeAttempt(null, webp.allNotFound && png.allNotFound);
    }

    private static DecodeAttempt decodeSinglePath(AssetManager assets, String path) {
        byte[] data;
        try {
            data = readAssetBytes(assets, path);
        } catch (FileNotFoundException fnfe) {
            return new DecodeAttempt(null, true);
        } catch (Throwable t) {
            logWarn("readAssetBytes failed for " + path + ": " + t);
            return new DecodeAttempt(null, false);
        }
        if (data == null || data.length == 0) {
            return new DecodeAttempt(null, false);
        }

        Bitmap bmp = decodeBytesToBitmap(data);
        if (bmp == null) {
            logWarn("bitmap decode returned null for " + path + " (" + data.length + " B)");
            return new DecodeAttempt(null, false);
        }

        DecodedSurface surface = packBitmapToSquarePotRgba(bmp);
        if (surface == null) {
            logWarn("RGBA8888 square-POT pack failed for " + path);
            return new DecodeAttempt(null, false);
        }
        return new DecodeAttempt(surface, false);
    }

    private static byte[] readAssetBytes(AssetManager assets, String path) throws Exception {
        InputStream is = null;
        try {
            is = assets.open(path);
            if (is == null) {
                return null;
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream(32768);
            byte[] chunk = new byte[ASSET_READ_BUF_SIZE];
            int n;
            while ((n = is.read(chunk, 0, chunk.length)) > 0) {
                baos.write(chunk, 0, n);
            }
            return baos.toByteArray();
        } finally {
            if (is != null) {
                try {
                    is.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /**
     * Multi-stage bitmap decoder immune to AssetInputStream / Skia inPremultiplied quirks:
     * 1) BitmapFactory.decodeByteArray (inPremultiplied=false, ARGB_8888)
     * 2) BitmapFactory.decodeByteArray (inPremultiplied=true, ARGB_8888)
     * 3) API 28+ ImageDecoder (ALLOCATOR_SOFTWARE, unpremultiplied -> premultiplied)
     */
    private static Bitmap decodeBytesToBitmap(byte[] data) {
        Bitmap bmp = decodeWithBitmapFactory(data, false);
        if (isValidBitmap(bmp)) {
            return bmp;
        }
        recycleQuietly(bmp);

        bmp = decodeWithBitmapFactory(data, true);
        if (isValidBitmap(bmp)) {
            return bmp;
        }
        recycleQuietly(bmp);

        if (Build.VERSION.SDK_INT >= 28) {
            bmp = Api28Decoder.decode(data, true);
            if (isValidBitmap(bmp)) {
                return bmp;
            }
            recycleQuietly(bmp);

            bmp = Api28Decoder.decode(data, false);
            if (isValidBitmap(bmp)) {
                return bmp;
            }
            recycleQuietly(bmp);
        }
        return null;
    }

    private static Bitmap decodeWithBitmapFactory(byte[] data, boolean premultiplied) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inScaled = false;
            opts.inPremultiplied = premultiplied;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeByteArray(data, 0, data.length, opts);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isValidBitmap(Bitmap bmp) {
        return bmp != null && !bmp.isRecycled() && bmp.getWidth() > 0 && bmp.getHeight() > 0;
    }

    private static void recycleQuietly(Bitmap bmp) {
        if (bmp != null) {
            try {
                if (!bmp.isRecycled()) {
                    bmp.recycle();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Converts any decoded Bitmap into a bottom-up, square Power-Of-Two, straight-alpha RGBA8888
     * direct ByteBuffer with 1px right/bottom edge clamp gutters, and recycles the Bitmap.
     *
     * Row mapping (verified against CompatGL.drawSpriteQuad, SimpleGLRenderer.drawSpriteEx,
     * and BatchGLRenderer.drawSpriteExs when compressedFormat == 0x8058):
     * - All 3 render paths flip v = 1.0f - v when compressedFormat == 32856 (0x8058).
     * - Therefore artwork top row (srcY = 0) is placed at glRow = texSize - 1 (t -> 1.0) and
     *   artwork bottom row (srcY = contentH - 1) is placed at glRow = texSize - contentH.
     * - Unused padding rows remain transparent (0,0,0,0), with a 1px edge clamp gutter at
     *   x = contentW (when contentW < texSize) and glRow = texSize - 1 - contentH (when contentH < texSize).
     */
    private static DecodedSurface packBitmapToSquarePotRgba(Bitmap inputBmp) {
        Bitmap bmp = inputBmp;
        try {
            if (!isValidBitmap(bmp)) {
                return null;
            }
            Bitmap.Config cfg = bmp.getConfig();
            if (cfg != null && cfg != Bitmap.Config.ARGB_8888) {
                try {
                    Bitmap swCopy = bmp.copy(Bitmap.Config.ARGB_8888, false);
                    if (isValidBitmap(swCopy)) {
                        if (swCopy != bmp) {
                            recycleQuietly(bmp);
                            bmp = swCopy;
                        }
                    } else {
                        recycleQuietly(swCopy);
                    }
                } catch (Throwable ignored) {
                }
            }

            int contentW = bmp.getWidth();
            int contentH = bmp.getHeight();
            if (contentW <= 0 || contentH <= 0 || contentW > MAX_TEX_DIM || contentH > MAX_TEX_DIM) {
                return null;
            }

            int maxDim = (contentW > contentH) ? contentW : contentH;
            int texSize = nextPow2(maxDim);
            if (texSize < MIN_TEX_DIM || texSize > MAX_TEX_DIM) {
                return null;
            }

            boolean premul = false;
            try {
                premul = bmp.isPremultiplied();
            } catch (Throwable ignored) {
            }

            int[] pixels = new int[contentW * contentH];
            bmp.getPixels(pixels, 0, contentW, 0, 0, contentW, contentH);

            // Recycle native Bitmap immediately before allocating the direct RGBA ByteBuffer.
            recycleQuietly(bmp);
            bmp = null;

            int rowBytes = texSize * 4;
            ByteBuffer rgba = ByteBuffer.allocateDirect(texSize * rowBytes);
            rgba.order(ByteOrder.nativeOrder());
            byte[] rowBuf = new byte[rowBytes];

            for (int srcY = 0; srcY < contentH; srcY++) {
                int rowBase = srcY * contentW;
                int outPos = 0;
                int lastR = 0;
                int lastG = 0;
                int lastB = 0;
                int lastA = 0;

                for (int x = 0; x < contentW; x++) {
                    int argb = pixels[rowBase + x];
                    int a = (argb >>> 24) & 0xFF;
                    int r = (argb >>> 16) & 0xFF;
                    int g = (argb >>> 8) & 0xFF;
                    int b = argb & 0xFF;
                    if (a == 0) {
                        r = 0;
                        g = 0;
                        b = 0;
                    } else if (premul && a < 255) {
                        int halfA = a >> 1;
                        r = (r * 255 + halfA) / a;
                        g = (g * 255 + halfA) / a;
                        b = (b * 255 + halfA) / a;
                        if (r > 255) {
                            r = 255;
                        }
                        if (g > 255) {
                            g = 255;
                        }
                        if (b > 255) {
                            b = 255;
                        }
                    }
                    rowBuf[outPos++] = (byte) r;
                    rowBuf[outPos++] = (byte) g;
                    rowBuf[outPos++] = (byte) b;
                    rowBuf[outPos++] = (byte) a;
                    lastR = r;
                    lastG = g;
                    lastB = b;
                    lastA = a;
                }

                if (contentW < texSize) {
                    // 1px right clamp gutter emulating GL_CLAMP_TO_EDGE on sub-rect width
                    rowBuf[outPos++] = (byte) lastR;
                    rowBuf[outPos++] = (byte) lastG;
                    rowBuf[outPos++] = (byte) lastB;
                    rowBuf[outPos++] = (byte) lastA;
                    while (outPos < rowBytes) {
                        rowBuf[outPos++] = 0;
                    }
                }

                int glRow = (texSize - 1) - srcY;
                rgba.position(glRow * rowBytes);
                rgba.put(rowBuf, 0, rowBytes);
            }

            if (contentH < texSize) {
                // 1px bottom clamp gutter reusing last packed row (srcY = contentH - 1)
                int gutterGlRow = (texSize - 1) - contentH;
                rgba.position(gutterGlRow * rowBytes);
                rgba.put(rowBuf, 0, rowBytes);
            }

            rgba.position(0);
            return new DecodedSurface(rgba, contentW, contentH, texSize);
        } catch (Throwable t) {
            logWarn("packBitmapToSquarePotRgba exception: " + t);
            return null;
        } finally {
            recycleQuietly(bmp);
        }
    }

    private static int nextPow2(int v) {
        int p = MIN_TEX_DIM;
        while (p < v && p < MAX_TEX_DIM) {
            p <<= 1;
        }
        return p;
    }

    private static void logWarn(String msg) {
        try {
            Log.w(LOG_TAG, msg);
        } catch (Throwable ignored) {
        }
    }
}
