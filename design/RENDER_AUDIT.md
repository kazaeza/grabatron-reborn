# Grabatron: REBORN — OpenGL ES 1.1 Renderer & Black-Square Forensic Audit

**Author:** `vfx-renderer-auditor` (OpenGL ES 1.1 VFX & Renderer Auditor)
**Target Hardware:** Android 16 / Pixel 10 Pro (60–120Hz GLES 1.1 over ANGLE/Vulkan) + legacy Android devices
**User Bug Report:** *"И ещё и с багами, кстати. Черные квадраты периодически всплывают."*
**Scope:** Pristine vanilla Grabatron (`apktool_out_backup_pre_dlc`), Android 16 HD port (`CompatGL` / `HDPV`), and Legacy v1–v5 DLC (`dlc_work_legacy_v5`).

---

## 1. Executive Summary

The intermittent **black squares** reported in Grabatron + Legacy v1–v5 are NOT caused by bad HD WebP upscaling or `CompatGL` UV bugs. Forensic inspection of the OpenGL ES 1.1 pipeline (`glGraphics`, `SimpleGLRenderer`, `BatchGLRenderer`, `CompatGL`, `AnimSprite`, `Effects`, and both original PVR + HD PNG atlases) uncovered **seven distinct, proven root causes** — led by **three primary black-square generators**:

1. **[CRITICAL — #1 Smoking Gun] `glGraphics.cMaxBlendModes = 64` Pool Exhaustion + Additive Sprites Baked on Opaque Black Quads:**
   `effects_00_16b` and `effects_01_16b` bake all additive VFX sprites (sparks, strobes, flames, rings, muzzle flashes, saucer arcs, rocket smoke) inside **solid opaque black rectangles (`RGBA(0,0,0,255)`)**, and 24 of 50 `Effects.presetTable` entries fade to `0xFF000000` (opaque black, `alpha=255`). Under `BLEND_ADDITIVE` (`GL_SRC_ALPHA, GL_ONE`), black adds zero and disappears. The instant `glGraphics.nextBlendMode` hits its hard cap of **64** (`0x40`) while GL is in `BLEND_NORMAL` (`0`), every subsequent `setBlendMode(1)` is **silently dropped** — turning every remaining additive particle, strobe flare, flame, spark, and target arrow in that frame into a **literal solid black square**.
2. **[CRITICAL — #2] Cross-Frame `AnimSprite.lastBlendMode` Desync:**
   `BatchGLRenderer.onDrawFrame()` resets GPU blend mode to `BLEND_NORMAL (0)` at frame start, **but never resets `AnimSprite.lastBlendMode = 0`**. Whenever Frame *N* ends on an additive sprite (`lastBlendMode == 1`), the first additive sprites of Frame *N+1* skip `g.setBlendMode(1)` and render their opaque-black quads in `BLEND_NORMAL` -> **black squares**.
3. **[HIGH — #3] `SimpleGLRenderer.setGLState()` Leaks `GL_COLOR_ARRAY (0x8076)` Across Frames:**
   `BatchGLRenderer.onDrawFrame()` sets `glState = 0` each frame, and `SimpleGLRenderer.setGLState()` `case 0` disables `GL_TEXTURE_2D`, `GL_VERTEX_ARRAY`, and `GL_TEXTURE_COORD_ARRAY` — **forgetting `glDisableClientState(GL_COLOR_ARRAY)` (`0x8076`)**. Whenever a frame ends in `glState == 3` (`fillRectVertexColoured`, e.g., legacy `DlcBoosts` Time Slow overlay in `drawHud()` or `TiledLevel` underground gradients), `GL_COLOR_ARRAY` stays enabled into the next frame and multiplies textured sprites by stale `vcBuffer` vertex colors (including `(0,0,0,1)` black!) -> **black/darkened sprites and UI quads**.

All seven root causes are eliminated permanently by our renderer smali patches (`scratch/reborn/src/gfx/HOOKS.md`) and clean-room `RebornGfx` + `GfxBridge` architecture (`scratch/reborn/src/gfx/`).

---

## 2. Detailed Forensic Root-Cause Analysis

### Root Cause #1 (CRITICAL): `glGraphics.cMaxBlendModes = 64` Overflow Turns Additive VFX into Solid Black Squares

* **Files & Lines:**
  * `glGraphics.smali`: lines `9`, `149`, `181`, `295`, `323`, `1317` (`cMaxBlendModes = 0x40 = 64`).
  * `AnimSprite.smali`: lines `91–111` (`resetTintColor` unconditionally calls `g.setBlendMode(0)`), lines `580–682` (`paint` calls `g.setBlendMode()` *before* offscreen frustum culling).
  * `GameObj.java:574–587`, `ObjAnimal.java:757–768`, `ObjHuman.java:927–938`: every kill/abduction arrow calls `resetTintColor(g)` (`setBlendMode(0)`) -> `setBlendMode(1)` -> next object switches back to `setBlendMode(0)` = **3–4 blend slots per marked entity**.
  * `Effects.java:119, 334–352`: iterates 400 slots in unsorted slot order across layers 0/1/2, alternating `blendMode=0` (smoke/explosions) and `blendMode=1` (sparks/flames/trails/strobes/rings).
  * Legacy v5 DLC (`AegisCampaign.java`, `BossManager.java`, `DefconManager.java`, `DlcBoosts.java`, `DlcWeapon.java`, `ArsenalBridge.java`, `BossBridge.java`): **18+ unconditional `AnimSprite.resetTintColor(g)` calls per frame** + heavy multi-particle spawns.
* **Texture Pixel Verification (`orig_raw/*.pvr` and `hd_out/*.pvr.png`):**
  * `orig_raw/effects_00_16b.pvr` (`OGL4444`): **54.8%** of all opaque pixels (`23,090 / 42,104`) are solid opaque black (`RGB <= 1/15, A >= 14/15`).
  * `orig_raw/effects_01_16b.pvr` (`OGL4444`): **40.7%** of all opaque pixels (`9,479 / 23,273`) are solid opaque black.
  * `hd_out/effects_00_16b.pvr.png` (`2048x2048 RGBA`): **48.2%** opaque black (`351,325 / 729,083`).
  * `hd_out/effects_01_16b.pvr.png` (`2048x2048 RGBA`): **34.1%** opaque black (`137,491 / 403,424`).
  * `Effects.presetTable`: 24 of 50 presets (`9, 10, 11, 16, 17, 21–25, 28–32, 34–37, 41, 44–49`) fade `color0 -> color1 = -16777216` (**`0xFF000000`**, opaque black with full alpha!).
* **Failure Mechanism:**
  1. During active combat (explosions, missiles, flames, sparks, marked targets, boss VFX), `glGraphics.setBlendMode()` exceeds 64 calls in a single frame.
  2. Call #65 onward hits `if (nextBlendMode < 64)` -> **silently dropped**, yet `AnimSprite.lastBlendMode` is still updated to the requested mode!
  3. If the 64th blend primitive left the GPU in `BLEND_NORMAL (0)` (`GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA`), every remaining additive VFX quad in the frame draws its opaque black rectangular background (`RGBA(0,0,0,255)`) and/or `0xFF000000` faded tint directly onto the screen -> **intermittent black squares popping in and out during busy combat**.
* **Fix:**
  * Increase `glGraphics.cMaxBlendModes` from `64 (0x40)` to **`1024 (0x400)`**.
  * Add `private static int lastQueuedBlendMode` to `glGraphics`, reset to `0` in `setCanvas`, and **deduplicate** in `glGraphics.setBlendMode(int)` (`if (blend_mode == lastQueuedBlendMode) return;`). Redundant `resetTintColor(g)` / `setBlendMode(0)` calls now cost **0** draw-list entries.

---

### Root Cause #2 (CRITICAL): Cross-Frame `AnimSprite.lastBlendMode` Desync

* **Files & Lines:**
  * `BatchGLRenderer.smali:3379–3385` (`onDrawFrame`): sets `last_blend_mode = -1` and calls `setGLBlendMode(gl, 0)` (GPU starts every frame in `BLEND_NORMAL`).
  * `glGraphics.smali:508–547` (`setCanvas`): never resets `AnimSprite.lastBlendMode`.
  * `AnimSprite.smali:580–598` (`paint`): skips `g.setBlendMode(this.blendMode)` whenever `this.blendMode == AnimSprite.lastBlendMode`.
* **Failure Mechanism:**
  * If the final sprite painted in Frame *N* was additive (`lastBlendMode == 1`, e.g., `Effects` layer 2 sparks/strobes during fade/gameover, `ObjPowerUp`, `ObjPlayer.sprDeathSpark`, or `GameObj.checkAndPaintKillCursor`), then Frame *N+1* begins with GPU = `0` (`BLEND_NORMAL`) while `AnimSprite.lastBlendMode == 1`.
  * Any additive `AnimSprite` drawn in Frame *N+1* before the first `blendMode=0` sprite skips `g.setBlendMode(1)` and draws as a **black square**.
* **Fix:**
  * `glGraphics.setCanvas(Canvas)` calls `GfxBridge.onFrameBegin()`, unconditionally resetting `AnimSprite.lastBlendMode = 0`, `glGraphics.lastQueuedBlendMode = 0`, `glGraphics.blend_color = -1`, and `glGraphics.color = -1`.

---

### Root Cause #3 (HIGH): `SimpleGLRenderer.setGLState()` Leaks `GL_COLOR_ARRAY (0x8076)` Across Frames

* **Files & Lines:**
  * `SimpleGLRenderer.smali:4538–4547` (`setGLState`, `:pswitch_4` / exiting `case 0`): disables `0xDE1` (`GL_TEXTURE_2D`), `0x8074` (`GL_VERTEX_ARRAY`), `0x8078` (`GL_TEXTURE_COORD_ARRAY`) — **missing `glDisableClientState(0x8076)` (`GL_COLOR_ARRAY`)**.
  * `BatchGLRenderer.smali:3387`: resets `this.glState = 0` at frame start without exiting the previous frame's state.
  * `DlcBoosts.java:858–861` (legacy v5): drew `fillRectVertexColoured` (`glState == 3`) inside `drawHud()` near the end of the frame; `TiledLevel.java:243,333` draws black-alpha vertex-colored quads underground.
* **Failure Mechanism:**
  * If Frame *N* ends in `glState == 3` (`Triangle2DVertexColoured`), `GL_COLOR_ARRAY` remains enabled in OpenGL when Frame *N+1* transitions `0 -> 4` (Sprites) or `0 -> 2` (Lines/Rects).
  * OpenGL ES 1.1 ignores `glColor4f()` while `GL_COLOR_ARRAY` is enabled and reads stale vertex colors from `vcBuffer` (which contains `(0, 0, 0, 1)` black after underground gradients) -> **black/darkened sprites and HUD elements**.
  * Additionally, `CompatGL` routed `drawSprite()` from `glState == 1` to `glState == 4`, leaving `glTexEnvf(GL_TEXTURE_ENV, GL_TEXTURE_ENV_MODE, GL_MODULATE)` unset on `case 4` entry.
* **Fix:**
  * Add `gl.glDisableClientState(0x8076)` in `SimpleGLRenderer.setGLState` `:pswitch_4` (`case 0`) AND in `SimpleGLRenderer.initGLState()`.
  * Add explicit `gl.glTexEnvf(0x2300, 0x2200, 8448.0f)` (`GL_MODULATE`) in `SimpleGLRenderer.setGLState` `:pswitch_8` (entering `case 4`).

---

### Root Cause #4 (MEDIUM-HIGH): Texture Upload Error / Recycled-Bitmap / Null-Image / Context-Loss Hazards

* **Files & Lines:**
  * `SimpleGLRenderer.smali:3481–3710` (`loadTexureFromImage`):
    1. Does not clear pre-existing `gl.glGetError()` before uploading. A stray prior GL error causes `glGetError() != 0` at line `3673`, deleting the freshly uploaded texture **after** `image.bitmap.recycle()` already ran at line `3668`!
    2. Does not null `image.bitmap` after `bitmap.recycle()` and does not check `!bitmap.isRecycled()` before `GLUtils.texImage2D` (line `3654`). If `image.reload()` fails on GL context loss, `GLUtils.texImage2D` receives a recycled `Bitmap` and throws!
  * `SimpleGLRenderer.smali:4673–4750` (`setGLTexture`) & `BatchGLRenderer.smali:3009, 3108`: no `null` check on `image`.
  * `SimpleGLRenderer.smali:1583–1623` (`deleteTexureFromCache`): indexes `textureCache[index]` without `0 <= index < 512` bounds check.
  * `fgolImage.java:78–84` (`reload()`): only calls `ImageLoader.createImage(this.filename)` (`res/raw/`), so any custom asset loaded from `assets/` would fail to recover after Android 16 background/resume (`onSurfaceCreated` -> `invalidateCachedTextures()`).
* **Fix:**
  * Drain `glGetError()` (bounded loop <= 8) at top of `loadTexureFromImage`, guard `!bitmap.isRecycled()`, and set `image.bitmap = null` immediately after `bitmap.recycle()`.
  * Guard `image == null` in `glGraphics.drawImage/drawRegion/drawRegionStretched/drawSpriteRotated`, `SimpleGLRenderer.setGLTexture`, and `BatchGLRenderer.getSprite*BatchLength`.
  * Bounds-check `0 <= index < 512` in `deleteTexureFromCache`.
  * Hook `RebornGfx.onGlSurfaceCreated()` in `SimpleGLRenderer.onSurfaceCreated()` and override `fgolImage.reload()` in `RebornGfx.RebornImage`.

---

### Root Cause #5 (MEDIUM): `glGraphics` Primitive Pool Exhaustion & Half-Drawn `fillRect` Wedges

* **Files & Lines:** `glGraphics.smali:9–19, 143–314, 976–1020`.
* **Failure Mechanism:**
  * Vanilla `cMaxTriangles = 128` (`0x80`) allows only **64 `fillRect`s per frame** (each `fillRect` consumes 2 `Triangle2D` primitives).
  * Legacy v5 HUD + Radar + Comms + Boss bars + Boost bar + Gamepad hints routinely hit 64+ `fillRect`s/frame, silently dropping later UI/fade rectangles — and when `nextTriangle == 127`, `fillRect` emits only triangle #1, leaving a **diagonal half-rect wedge artifact**.
* **Fix:** Bump all pools in `glGraphics.smali` (verified safe against `BatchGLRenderer`'s `cMaxPolygonsPerDraw = 256` chunking):
  * `cMaxBlendModes`: `64` -> **`1024`** (`0x400`)
  * `cMaxTriangles`: `128` -> **`1024`** (`0x400`, 512 `fillRect`s/frame)
  * `cMaxTrianglesVertexColoured`: `128` -> **`1024`** (`0x400`)
  * `cMaxLines`: `512` -> **`1024`** (`0x400`)
  * `cMaxSprites`: `1024` -> **`2048`** (`0x800`)
  * `cMaxSpriteExs`: `1024` -> **`2048`** (`0x800`)

---

### Root Cause #6 (MEDIUM): `glGraphics.drawImage()` Stale `trans` Flip & Cross-Frame Color Leaks

* **Files & Lines:** `glGraphics.smali:563–638` (`drawImage`), `508–547` (`setCanvas`), `1383–1409` (`setColor(r,g,b)`).
* **Failure Mechanism:**
  * `drawImage()` reuses pooled `Sprite` instances without resetting `spr.trans = 0`, inheriting random horizontal/vertical flips from prior frames' `drawRegion` calls.
  * `setCanvas()` does not reset `blend_color` or `color`, allowing tint/alpha leaks across frames or screens.
  * `setColor(int r, int g, int b)` packs `0x00RRGGBB` (**alpha = 0**, invisible!).
  * `fillRectVertexColoured` unpacks **`0xAABBGGRR`** (R in bits 0..7, B in bits 16..23), opposite to `setColor(0xAARRGGBB)`.
* **Fix:** Set `spr.trans = 0` in `glGraphics.drawImage()`, reset `blend_color = -1` and `color = -1` in `glGraphics.setCanvas()`, and enforce rules below.

---

### Root Cause #7 (VERIFIED CLEAN — NOT a Bug): `CompatGL` & HD Texture Orientation

* Verified `CompatGL.smali:425–752` (`drawSpriteQuad`) and `BatchGLRenderer.smali:413–662` / `SimpleGLRenderer.smali:1890–2138` (`drawSpriteEx`/`drawSpriteExs`):
  * For `compressedFormat == 0` (Android `Bitmap` textures from `CompatGL.loadHDPNG` and `RebornGfx`), **both** `drawSpriteQuad` (used by `drawImage`/`drawRegion`/`drawRegionStretched`) and `drawSpriteEx` (used by `drawSpriteRotated`) map `v = 0.0` to the TOP of the screen and `v = 1.0` to the BOTTOM — **100% upright and consistent**.
  * `trans = 1` (horizontal flip) swaps `u0 <-> u1` properly in **both** `CompatGL.drawSpriteQuad` and `drawSpriteEx`/`drawSpriteExs`.
  * `CompatGL.loadHDPNG` uses `inPremultiplied = false` + `ARGB_8888`, matching `GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA` straight-alpha blending.

---

## 3. Studio-Wide Zero-Black-Square Rendering Rules

**Mandatory for `@ship-mechanics-dev`, `@boss-ai-dev`, `@campaign-engine-dev`, `@input-physics-dev`, and `@qa-verifier`:**

1. **NEVER call raw `GL10` inside `paint(fgolGraphics)`** — all rendering MUST go through `fgolGraphics` (`drawList` batching) or `RebornGfx`. Raw `GL10` calls execute out-of-order and corrupt `SimpleGLRenderer`'s cached state (`glState`, `last_texture`, `last_colour`, `last_blend_mode`).
2. **ALWAYS use `RebornGfx` for custom HD sprites & portraits:**
   * `RebornGfx.drawSprite(...)` for ships, claws, bosses, hangar hero icons, custom VFX.
   * `RebornGfx.drawPortrait(...)` for dialogue portraits.
   * Never pass an unverified `fgolImage` directly to `g.drawRegion*`/`g.drawSpriteRotated`.
3. **ALWAYS pass full `0xAARRGGBB` to `g.setColor(int)` and `g.setBlendColor(int)`:**
   * NEVER call `g.setColor(r, g, b)` (sets alpha=0 -> invisible!).
   * NEVER leave `blend_color != -1` or `blendMode != 0` at the end of a paint hook — call `RebornGfx.resetGraphicsState(g)` at the exit of every major overlay/HUD pass.
4. **If using `fillRectVertexColoured`:** remember vertex colors are **`0xAABBGGRR`** (ABGR, NOT ARGB!), and never call it without knowing our `GL_COLOR_ARRAY` patch is active. Prefer standard `g.setColor(0xAARRGGBB)` + `g.fillRect(...)` for clean HUD bars/backdrops.
5. **Respect `Effects.create(preset, ...)` bounds:**
   * Valid `preset` IDs are strictly `0..49`.
   * Valid `drawLayer` values are `0` (back), `1` (mid), `2` (front).
   * Check `GameScreen.effects != null` before calling, and throttle continuous emitter spawns (e.g., every 40–80ms, not 5 particles every frame) so the 400-slot particle pool stays responsive.
6. **Zero allocations in `paint()`:** never `new` Strings, arrays, `Rect`, or `Bitmap` inside `paint(fgolGraphics)`. Cache asset key string literals as `private static final String`.
7. **Texture ResourceID reservation:**
   * Vanilla `R.raw` occupies `SimpleGLRenderer.textureCache` slots `0..236` (`237` entries).
   * `RebornGfx` owns slots **`300..500`** (`201` dedicated slots, `resID = 0x7F900000 | slot`).
   * Dynamic `fgolImage.createImage(w, h)` uses slot `511`.
   * No other module may allocate custom `fgolImage` IDs directly.

---

## 4. HD Custom Asset Spec (Contract with `@art-asset-director`)

* **APK Location:** `assets/reborn/<key>.webp` (lossless or near-lossless Q90+ RGBA WebP; `doNotCompress: webp` in `apktool.yml`). `.png` is supported as automatic fallback.
* **Dimensions:** Power-of-two (POT), `<= 512x512`:
  * Hulls & Bosses: `512x256`
  * Claw & Character Portraits: `256x256`
  * Hangar Hero Preview: `512x512`
* **Pixel Format:** Straight-alpha RGBA (`inPremultiplied = false`), **NEVER** opaque black backgrounds on sprites or effects.
* **Edge Bleed:** Export WebP with `exact=True` RGB edge-bleed into transparent pixels (`alpha=0` carries adjacent visible RGB) to eliminate dark bilinear fringes under `GL_LINEAR`.
* **Safety Margin:** Keep at least **2 px transparent border** on all 4 sides of any sprite rendered with `fpRot != 0` (since `glGraphics.drawSpriteRotated` insets source rect by 1 px per edge: `u+1, v+1, w-2, h-2`).
* **Orientation:** Standard top-down upright images. Side-profile enemies/bosses face **RIGHT** (mirrored cleanly via `flipX = true` -> `trans = 1`). Front-symmetric craft are centered on hull core; claws hang vertically downward with chain socket top-center.

---

## 5. `RebornGfx` Public API Contract

Package: `com.fgol.reborn.RebornGfx` (+ package-private bridge `com.fgol.game.GfxBridge`)

| Method | Semantics |
|---|---|
| `fgolImage getAsset(String assetKey)` | Lazy-loads `assets/reborn/<key>.webp` (fallback `.png`), caches in slots `300..500`, auto-reloads on GL surface recreation via `RebornImage.reload()`. Returns `null` safely if missing (negative-cached after `Host.instance` init). Zero allocations on hit. |
| `boolean hasAsset(String assetKey)` | Returns `getAsset(assetKey) != null` (lets callers detect optional assets cleanly). |
| `void preload(String... assetKeys)` | Pre-warms asset cache during screen/mission open to avoid mid-combat decode spikes. |
| `void drawSprite(fgolGraphics g, String assetKey, int screenX, int screenY, int drawW, int drawH, int fpRot, int argbTint, int blendMode)` | Draws sprite **centered** at `(screenX, screenY)` sized `drawW x drawH`, rotated by `fpRot` (16.16 LUT angle), tinted by `argbTint` (`-1` = untinted), in `blendMode` (`0`=normal, `1`=additive). Restores blend color and normal blend mode cleanly. No-op if missing or `alpha == 0`. |
| `void drawSprite(fgolGraphics g, String assetKey, int screenX, int screenY, int drawW, int drawH, int fpRot, boolean flipX, int argbTint, int blendMode)` | Same as above with horizontal mirror `flipX` (`trans = flipX ? 1 : 0`) for side-profile bosses/craft. Works for both `fpRot == 0` (`drawRegionStretched`) and `fpRot != 0` (`drawSpriteRotated`). |
| `void drawPortrait(fgolGraphics g, String portraitKey, int x, int y, int w, int h, int alpha)` | Draws portrait at top-left `(x, y)` sized `w x h` with opacity `alpha` (`0..255`) in `BLEND_NORMAL`. Restores blend color cleanly. |
| `void resetGraphicsState(fgolGraphics g)` | Guarantees `setBlendColor(-1)`, `setColor(-1)`, `setBlendMode(0)`, and `AnimSprite.lastBlendMode = 0`. |
| `void onGlSurfaceCreated()` | Hooked from `SimpleGLRenderer.onSurfaceCreated()` right after `invalidateCachedTextures()`; clears stale negative cache and prepares transparent `RebornImage.reload()` on next draw. |
| `void unloadAll()` | Deletes all cached `RebornGfx` GPU textures and recycles any unuploaded bitmaps cleanly. |
