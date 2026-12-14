# Phase 4B Hardening — Renderer & Font Smali Patch Spec (`SMALI_PATCHES_GFX.md`)

**Author:** `vfx-renderer-auditor`
**Integrator:** `@reborn-integrator` (`scratch/tools/apply_reborn_hooks.py` -> `patch_renderer_hooks()`)
**Verified Against:** Pristine `scratch/apktool_out_backup_pre_dlc/smali/` and existing v1 `apply_reborn_hooks.py` (additive, zero conflict with v1 renderer patches).

All register numbers, `.locals` counts, and line anchors below are verified directly against pristine smali.

---

## Patch A (`P1-GL-01`) — `smali/com/fgol/platform/display/SimpleGLRenderer.smali`

**Root Cause:** `loadTexureFromImage()` calls `gl.glBindTexture(GL_TEXTURE_2D, textureName)` at `.line 705` *before* checking timeout (`cMaxTextureLoadTime = 1000ms`), reload failure, or upload error. On failure it calls `gl.glDeleteTextures(...)`, which per OpenGL ES 1.1 §3.8.12 resets `GL_TEXTURE_BINDING_2D` to `0`, while `SimpleGLRenderer.last_texture` still holds the previously bound texture `T`. The next sprite using `T` skips `glBindTexture` (`last_texture == T`) and renders a solid white/tinted `texId == 0` square. Similarly, `deleteTexureFromCache()` deletes textures without invalidating `last_texture`.

### A1. `loadTexureFromImage(Context, GL10, fgolImage)` (pristine lines 3520–3526)
Reset `SimpleGLRenderer.last_texture = -1` unconditionally immediately after `glBindTexture` (`.line 705`). Register `v1` is dead immediately after `invoke-interface` (overwritten at `.line 706`), so zero `.locals` change is required.

**Old (exact match in pristine & v1 patched smali):**
```smali
    .line 705
    const/16 v1, 0xde1

    move-object/from16 v0, p2

    invoke-interface {v0, v1, v15}, Ljavax/microedition/khronos/opengles/GL10;->glBindTexture(II)V

    .line 706
```

**New:**
```smali
    .line 705
    const/16 v1, 0xde1

    move-object/from16 v0, p2

    invoke-interface {v0, v1, v15}, Ljavax/microedition/khronos/opengles/GL10;->glBindTexture(II)V

    const/4 v1, -0x1

    sput v1, Lcom/fgol/platform/display/SimpleGLRenderer;->last_texture:I

    .line 706
```

### A2. `deleteTexureFromCache(GL10, int)` (pristine lines 1606–1613)
Invalidate `last_texture = -1` whenever a cached texture is deleted (`v3` is already `-1` from line 1580).

**Old (exact match in pristine & v1 patched smali):**
```smali
    .line 658
    invoke-interface {p1, v5, v1, v4}, Ljavax/microedition/khronos/opengles/GL10;->glDeleteTextures(I[II)V

    .line 659
    sget-object v2, Lcom/fgol/platform/display/SimpleGLRenderer;->textureCache:[I
```

**New:**
```smali
    .line 658
    invoke-interface {p1, v5, v1, v4}, Ljavax/microedition/khronos/opengles/GL10;->glDeleteTextures(I[II)V

    sput v3, Lcom/fgol/platform/display/SimpleGLRenderer;->last_texture:I

    .line 659
    sget-object v2, Lcom/fgol/platform/display/SimpleGLRenderer;->textureCache:[I
```

---

## Patch B (`P1-HUD-06`) — `smali/com/fgol/lib/gui/BitmapFont.smali`

**Root Cause:** When `this.fpScale != 65536` (100% of Reborn HUD/comms/hangar scaled text), `BitmapFont.drawText()` delegates to `ImageSequence.drawImageScaledClipped(...)`, which clips strictly against `BaseScreen.visibleRect` and ignores `BitmapFont`'s `cliprect` parameter.

**Fix:** In `BitmapFont.drawTextWithScale(...)`, whenever `scale != 65536` (`0x10000`), intersect `BaseScreen.visibleRect` in-place with `cliprect` (`p5`) via `GfxBridge.pushFontClipRect(p5)` (dedicated 8-deep backup stack — never risks overflowing `BaseScreen.rectStack[5]`) and always restore both `BaseScreen.visibleRect` and `this.fpScale` in a `try/finally` (`:catchall_0`).

### B1. Replace Method `drawTextWithScale` (pristine lines 1181–1206)
Use `replace_method(bf, ".method public drawTextWithScale(Lcom/fgol/platform/graphics/fgolGraphics;Ljava/lang/String;IILcom/fgol/lib/gfx/ClipRect;I)V", ...)`:

```smali
.method public drawTextWithScale(Lcom/fgol/platform/graphics/fgolGraphics;Ljava/lang/String;IILcom/fgol/lib/gfx/ClipRect;I)V
    .locals 2
    .param p1, "g"    # Lcom/fgol/platform/graphics/fgolGraphics;
    .param p2, "text"    # Ljava/lang/String;
    .param p3, "x0"    # I
    .param p4, "y0"    # I
    .param p5, "cliprect"    # Lcom/fgol/lib/gfx/ClipRect;
    .param p6, "scale"    # I

    .prologue
    .line 242
    iget v0, p0, Lcom/fgol/lib/gui/BitmapFont;->fpScale:I

    .line 243
    .local v0, "saveScale":I
    iput p6, p0, Lcom/fgol/lib/gui/BitmapFont;->fpScale:I

    const/high16 v1, 0x10000

    if-eq p6, v1, :cond_no_push

    invoke-static {p5}, Lcom/fgol/game/GfxBridge;->pushFontClipRect(Lcom/fgol/lib/gfx/ClipRect;)Z

    move-result v1

    goto :goto_draw

    :cond_no_push
    const/4 v1, 0x0

    :goto_draw
    :try_start_0
    .line 244
    invoke-virtual/range {p0 .. p5}, Lcom/fgol/lib/gui/BitmapFont;->drawText(Lcom/fgol/platform/graphics/fgolGraphics;Ljava/lang/String;IILcom/fgol/lib/gfx/ClipRect;)V
    :try_end_0
    .catchall {:try_start_0 .. :try_end_0} :catchall_0

    if-eqz v1, :cond_done

    invoke-static {}, Lcom/fgol/game/GfxBridge;->popFontClipRect()V

    :cond_done
    .line 245
    iput v0, p0, Lcom/fgol/lib/gui/BitmapFont;->fpScale:I

    .line 246
    return-void

    :catchall_0
    move-exception p1

    if-eqz v1, :cond_rethrow

    invoke-static {}, Lcom/fgol/game/GfxBridge;->popFontClipRect()V

    :cond_rethrow
    iput v0, p0, Lcom/fgol/lib/gui/BitmapFont;->fpScale:I

    throw p1
.end method
```

**Register & Verification Notes:**
- `.locals 2` (`v0 = saveScale`, `v1 = pushedClip` boolean); parameters `p0..p6` are `v2..v8` -> `invoke-virtual/range {p0 .. p5}` remains valid (`v2..v7`), and `move-exception p1` safely reuses dead param register in `:catchall_0`.
- Zero heap allocations; `GfxBridge.onFrameBegin()` also resets `sClipStackDepth = 0` each frame.

---

## Patch C (`P2-GL-01`) — `smali/com/fgol/platform/display/BatchGLRenderer.smali`

**Root Cause:** `SimpleGLRenderer.line_pts` has length `cMaxPolygonsPerDraw * 6 = 1536` floats (`512` vertices = `511` connected line segments), but `BatchGLRenderer.drawLines2D` clamps `batch_length + 1` against `cMaxPolygonsPerDraw * 3 = 768` (`2304` floats -> `ArrayIndexOutOfBoundsException` if >511 connected same-color lines are batched).

### C1. `drawLines2D(GL10, int, int)` (pristine lines 55–72)
Change both `mul-int/lit8 ..., 0x3` to `mul-int/lit8 ..., 0x2` (capping at `511` segments / `512` vertices / `1536` floats).

**Old (exact match in pristine & v1 patched smali):**
```smali
    .line 342
    add-int/lit8 v5, p3, 0x1

    sget v6, Lcom/fgol/platform/display/BatchGLRenderer;->cMaxPolygonsPerDraw:I

    mul-int/lit8 v6, v6, 0x3

    if-le v5, v6, :cond_1

    .line 343
    sget v5, Lcom/fgol/platform/display/BatchGLRenderer;->cMaxPolygonsPerDraw:I

    mul-int/lit8 v5, v5, 0x3

    add-int/lit8 p3, v5, -0x1

    .line 345
    :cond_1
```

**New:**
```smali
    .line 342
    add-int/lit8 v5, p3, 0x1

    sget v6, Lcom/fgol/platform/display/BatchGLRenderer;->cMaxPolygonsPerDraw:I

    mul-int/lit8 v6, v6, 0x2

    if-le v5, v6, :cond_1

    .line 343
    sget v5, Lcom/fgol/platform/display/BatchGLRenderer;->cMaxPolygonsPerDraw:I

    mul-int/lit8 v5, v5, 0x2

    add-int/lit8 p3, v5, -0x1

    .line 345
    :cond_1
```
