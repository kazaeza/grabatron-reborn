# Renderer & Graphics Smali Patch Specification (`gfx/HOOKS.md`)

**Owner:** `vfx-renderer-auditor`
**Integrator:** `@reborn-integrator` (`scratch/tools/apply_reborn_hooks.py` -> `patch_renderer_hooks()`)
**Verified Against:** Pristine vanilla smali in `scratch/apktool_out_backup_pre_dlc/smali/com/fgol/platform/`

All line numbers and register indices below are verified directly against the pristine backup smali. Every patch is zero-allocation and ART-safe.

---

## Patch 1 — `smali/com/fgol/platform/graphics/glGraphics.smali`

**Fixes:** Root Cause #1 (`cMaxBlendModes=64` black-square overflow + blend-mode dedup), Root Cause #2 (cross-frame `AnimSprite.lastBlendMode` desync), Root Cause #4 (null-image guards), Root Cause #5 (`cMaxTriangles`/`cMaxLines`/`cMaxSprites` pool exhaustion), Root Cause #6 (`drawImage` stale `trans` + cross-frame `blend_color`/`color` leaks).

### 1A. Static Fields (lines 7–20)
Add `lastQueuedBlendMode` and bump pool constants:
```smali
.field private static blend_color:I = 0x0

.field public static final cMaxBlendModes:I = 0x400

.field public static final cMaxLines:I = 0x400

.field public static final cMaxSpriteExs:I = 0x800

.field public static final cMaxSprites:I = 0x800

.field public static final cMaxTriangles:I = 0x400

.field public static final cMaxTrianglesVertexColoured:I = 0x400

.field private static lastQueuedBlendMode:I = 0x0
```

### 1B. `allocateObjectPools()` (lines 147–154)
Change the 4 pool-size constant declarations (keeping `.locals 7` untouched):
```smali
    const/16 v6, 0x400    # lines (was 0x200)

    const/16 v5, 0x400    # blendModes (was 0x40)

    const/16 v4, 0x800    # sprites & spriteExs (was 0x400)

    const/16 v3, 0x400    # triangles & vertex-coloured triangles (was 0x80)
```
Both `poolTriangles` and `poolTrianglesVertexColoured` share `v3 = 0x400` (1024 entries each), requiring zero structural loop changes in `allocateObjectPools()` — just these 4 constant edits!

### 1C. Pool Bounds in Helper & Draw Methods
Update the pool-cap literal in each method:
* `getNextBlendMode()` (line 323): `const/16 v1, 0x40` -> `const/16 v1, 0x400`
* `getNextLine2D()` (line 355): `const/16 v1, 0x200` -> `const/16 v1, 0x400`
* `getNextSprite()` (line 387): `const/16 v1, 0x400` -> `const/16 v1, 0x800`
* `getNextSpriteEx()` (line 419): `const/16 v1, 0x400` -> `const/16 v1, 0x800`
* `getNextTriangle2D()` (line 451): `const/16 v1, 0x80` -> `const/16 v1, 0x400`
* `getNextTriangle2DVertexColoured()` (line 483): `const/16 v1, 0x80` -> `const/16 v1, 0x400`
* `drawImage()` (line 575): `const/16 v2, 0x400` -> `const/16 v2, 0x800`
* `drawLine()` (line 651): `const/16 v2, 0x200` -> `const/16 v2, 0x400`
* `drawRegion()` (line 750): `const/16 v2, 0x400` -> `const/16 v2, 0x800`
* `drawRegionStretched()` (line 827): `const/16 v2, 0x400` -> `const/16 v2, 0x800`
* `drawSpriteRotated()` (line 906): `const/16 v2, 0x400` -> `const/16 v2, 0x800`
* `fillTriangle()` (line 1097): `const/16 v2, 0x80` -> `const/16 v2, 0x400`
* `fillTriangleVertexColoured()` (line 1163): `const/16 v2, 0x80` -> `const/16 v2, 0x400`
* `setBlendMode()` (line 1317): `const/16 v2, 0x40` -> `const/16 v2, 0x400`

### 1D. `setCanvas(Landroid/graphics/Canvas;)V` (lines 542–547)
Insert right before `return-void` (`.locals 3`, `v2` is already `0`):
```smali
    sput v2, Lcom/fgol/platform/graphics/glGraphics;->nextBlendMode:I

    const/4 v0, -0x1

    sput v0, Lcom/fgol/platform/graphics/glGraphics;->blend_color:I

    sput v0, Lcom/fgol/platform/graphics/glGraphics;->color:I

    sput v2, Lcom/fgol/platform/graphics/glGraphics;->lastQueuedBlendMode:I

    invoke-static {}, Lcom/fgol/game/GfxBridge;->onFrameBegin()V

    return-void
```

### 1E. `drawImage(fgolImage, int, int)` (lines 570–638)
1. Guard `null` `p1` right after `const/4 v4, 0x0` (line 570):
```smali
    if-eqz p1, :cond_0
```
2. Reset stale `spr.trans` right after `iput v1, v0, Lcom/fgol/platform/graphics/primitives/Sprite;->h:I` (line 622):
```smali
    iput v4, v0, Lcom/fgol/platform/graphics/primitives/Sprite;->trans:I
```

### 1F. Null-Image Guards in `drawRegion`, `drawRegionStretched`, `drawSpriteRotated`
Insert immediately after `.prologue` in each of the 3 methods (all already have `:cond_0` -> `return-void`):
* `drawRegion` (after line 746): `if-eqz p1, :cond_0`
* `drawRegionStretched` (after line 823): `if-eqz p1, :cond_0`
* `drawSpriteRotated` (after line 902): `if-eqz p1, :cond_0`

### 1G. Deduplicate `setBlendMode(I)V` (lines 1309–1345)
Replace method body (`.locals 4` unchanged):
```smali
.method public setBlendMode(I)V
    .locals 4
    .param p1, "blend_mode"    # I

    .prologue
    sget v1, Lcom/fgol/platform/graphics/glGraphics;->lastQueuedBlendMode:I

    if-eq p1, v1, :cond_0

    sget v1, Lcom/fgol/platform/graphics/glGraphics;->nextBlendMode:I

    const/16 v2, 0x400

    if-ge v1, v2, :cond_0

    sget-object v1, Lcom/fgol/platform/graphics/glGraphics;->poolBlendModes:[Lcom/fgol/platform/graphics/primitives/BlendMode;

    sget v2, Lcom/fgol/platform/graphics/glGraphics;->nextBlendMode:I

    add-int/lit8 v3, v2, 0x1

    sput v3, Lcom/fgol/platform/graphics/glGraphics;->nextBlendMode:I

    aget-object v0, v1, v2

    .local v0, "mode":Lcom/fgol/platform/graphics/primitives/BlendMode;
    iput p1, v0, Lcom/fgol/platform/graphics/primitives/BlendMode;->blendMode:I

    sget-object v1, Lcom/fgol/platform/graphics/glGraphics;->drawList:Ljava/util/Vector;

    invoke-virtual {v1, v0}, Ljava/util/Vector;->add(Ljava/lang/Object;)Z

    sput p1, Lcom/fgol/platform/graphics/glGraphics;->lastQueuedBlendMode:I

    .end local v0    # "mode":Lcom/fgol/platform/graphics/primitives/BlendMode;
    :cond_0
    return-void
.end method
```

---

## Patch 2 — `smali/com/fgol/platform/display/SimpleGLRenderer.smali`

**Fixes:** Root Cause #3 (`GL_COLOR_ARRAY` leak + `GL_MODULATE` on `case 4`), Root Cause #4 (drain stale `glGetError()`, recycled bitmap guard & null-out, `setGLTexture` null guard, `deleteTexureFromCache` bounds check, `RebornGfx.onGlSurfaceCreated()` hook).

### 2A. `deleteTexureFromCache(GL10, int)` (lines 1583–1590)
Insert bounds check right after `and-int v0, p2, v2` (line 1585):
```smali
    and-int v0, p2, v2

    if-ltz v0, :cond_0

    const/16 v2, 0x200

    if-ge v0, v2, :cond_0
```

### 2B. `initGLState(GL10)` (lines 3473–3479)
Ensure `GL_COLOR_ARRAY` (`0x8076`) is disabled right before `return-void` (line 3477):
```smali
    const v0, 0x8076

    invoke-interface {p1, v0}, Ljavax/microedition/khronos/opengles/GL10;->glDisableClientState(I)V

    return-void
```

### 2C. `loadTexureFromImage(Context, GL10, fgolImage)` (lines 3493–3671)
1. Drain any stale pre-existing GL errors (bounded to 8 iterations) right after `if-eqz p2, :cond_5` (line 3495):
```smali
    if-eqz p2, :cond_5

    const/4 v1, 0x0

    :goto_drain_glerr
    invoke-interface/range {p2 .. p2}, Ljavax/microedition/khronos/opengles/GL10;->glGetError()I

    move-result v2

    if-eqz v2, :cond_drain_done

    add-int/lit8 v1, v1, 0x1

    const/16 v2, 0x8

    if-ge v1, v2, :cond_drain_done

    goto :goto_drain_glerr

    :cond_drain_done
```
2. Guard `!bitmap.isRecycled()` at `:cond_2` (lines 3636–3642):
```smali
    :cond_2
    move-object/from16 v0, p3

    iget-object v1, v0, Lcom/fgol/platform/graphics/fgolImage;->bitmap:Landroid/graphics/Bitmap;

    if-eqz v1, :cond_9

    invoke-virtual {v1}, Landroid/graphics/Bitmap;->isRecycled()Z

    move-result v1

    if-nez v1, :cond_9
```
3. Null out `image.bitmap` right after `bitmap.recycle()` (line 3668):
```smali
    invoke-virtual {v1}, Landroid/graphics/Bitmap;->recycle()V

    const/4 v1, 0x0

    move-object/from16 v0, p3

    iput-object v1, v0, Lcom/fgol/platform/graphics/fgolImage;->bitmap:Landroid/graphics/Bitmap;
```

### 2D. `onSurfaceCreated(GL10, EGLConfig)` (lines 4231–4235)
Hook `RebornGfx.onGlSurfaceCreated()` immediately after `invalidateCachedTextures()`:
```smali
    invoke-static {}, Lcom/fgol/platform/display/SimpleGLRenderer;->invalidateCachedTextures()V

    invoke-static {}, Lcom/fgol/reborn/RebornGfx;->onGlSurfaceCreated()V

    return-void
```

### 2E. `setGLState(GL10, int)` (lines 4538–4649)
1. Inside `:pswitch_4` (exiting `case 0`, lines 4538–4547), disable `GL_COLOR_ARRAY` (`0x8076`) before `goto :goto_0`:
```smali
    :pswitch_4
    invoke-interface {p1, v4}, Ljavax/microedition/khronos/opengles/GL10;->glDisable(I)V

    invoke-interface {p1, v2}, Ljavax/microedition/khronos/opengles/GL10;->glDisableClientState(I)V

    invoke-interface {p1, v5}, Ljavax/microedition/khronos/opengles/GL10;->glDisableClientState(I)V

    const v0, 0x8076

    invoke-interface {p1, v0}, Ljavax/microedition/khronos/opengles/GL10;->glDisableClientState(I)V

    goto :goto_0
```
2. Inside `:pswitch_8` (entering `case 4`, lines 4631–4649), explicitly set `GL_MODULATE` right after `glEnableClientState(v5)` (where `v0`, `v1`, `v2` are all dead):
```smali
    invoke-interface {p1, v5}, Ljavax/microedition/khronos/opengles/GL10;->glEnableClientState(I)V

    const/16 v0, 0x2300

    const/16 v1, 0x2200

    const/high16 v2, 0x46040000    # 8448.0f

    invoke-interface {p1, v0, v1, v2}, Ljavax/microedition/khronos/opengles/GL10;->glTexEnvf(IIF)V

    goto :goto_1
```

### 2F. `setGLTexture(GL10, fgolImage)` (lines 4679–4684)
Add `null` guard immediately after `const/4 v3, -0x1` (`v1` is already `0` = `false`):
```smali
    if-nez p2, :cond_img_nonnull

    return v1

    :cond_img_nonnull
```

---

## Patch 3 — `smali/com/fgol/platform/display/BatchGLRenderer.smali`

**Fixes:** Defensive `null` `image` guard in `getSpriteBatchLength` and `getSpriteExBatchLength` (lines 3009–3012, 3051–3054, 3108–3111, 3150–3153).

### 3A. `getSpriteBatchLength(I)I`
* After line 3009 (`iget-object v6, v4, ...->image:Lcom/fgol/platform/graphics/fgolImage;`):
```smali
    if-nez v6, :cond_sbl_head_ok

    const/4 v6, 0x1

    return v6

    :cond_sbl_head_ok
```
* After line 3051 (`iget-object v6, v4, ...->image:Lcom/fgol/platform/graphics/fgolImage;`):
```smali
    if-eqz v6, :cond_0
```

### 3B. `getSpriteExBatchLength(I)I`
* After line 3108 (`iget-object v6, v4, ...->image:Lcom/fgol/platform/graphics/fgolImage;`):
```smali
    if-nez v6, :cond_sebl_head_ok

    const/4 v6, 0x1

    return v6

    :cond_sebl_head_ok
```
* After line 3150 (`iget-object v6, v4, ...->image:Lcom/fgol/platform/graphics/fgolImage;`):
```smali
    if-eqz v6, :cond_0
```

---

## Patch 4 — `CompatGL.smali` (No Patch Required)

Forensic inspection of `CompatGL.smali` (lines 1–839) verified:
* `loadHDPNG` sets `inScaled=false`, `inPremultiplied=false`, `ARGB_8888`, `compressedFormat=0` (clean).
* `drawSpriteQuad` guards `if (image == null) return;` and handles `flipX`/`flipY` upright UVs identically to `drawSpriteEx` (clean).
