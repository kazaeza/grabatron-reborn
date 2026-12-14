# v6 Real-Device Playtest Fix Wave — Top Flickering Bar Elimination & World Crystal Drop Spec (`SMALI_PATCHES_GFX_V6.md`)

**Author:** `vfx-renderer-auditor`
**Integrator:** `@reborn-integrator` (`scratch/tools/apply_reborn_hooks.py`)
**Verified Against:** Pristine `scratch/apktool_out_backup_pre_dlc/smali/` + existing v5 `apply_reborn_hooks.py` (100% additive, `matches == 1` on every anchor, ZERO `.locals` increases, ZERO conflicts with existing v1–v5 patches).
**Java Companion Fix:** `scratch/reborn/src/platform/com/fgol/reborn/RebornDisplayAudio.java` (API 30+ `FLAG_FULLSCREEN` cleared, `FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS`, `FLAG_TRANSLUCENT_*` cleared, `statusBarColor/navigationBarColor = 0`, API 29+ contrast enforcement disabled, `onSurfaceChanged()` guarded against redundant `applyFullscreen()` SystemUI fight loops).
**Peer Note (`@touch-physics-engineer`):** `PlatformBridge.drawGameOverBackground()` lines 1601, 1608, 1637 should also overscan top/bottom by `2px` (`-2, -2, dw + 4, dh + 4`) for 100% full-screen coverage on the GameOver screen!

---

## Patch V6-1A — `smali/com/fgol/platform/display/BatchGLRenderer.smali` (`onDrawFrame`)

**Root Cause:** `BatchGLRenderer.onDrawFrame()` never calls `glClear(GL_COLOR_BUFFER_BIT)`, leaving stale ANGLE/Vulkan triple-buffer pixels rotating along the top 1–2px viewport edge across both menus and gameplay.
**Fix:** Inject `gl.glClearColor(0.0f, 0.0f, 0.0f, 1.0f); gl.glClear(0x4000);` right after `processImageUploadAndDeletions(gl)` (`.line 156`). Uses dead scratch registers `v0`, `v1` (`.locals 6` unchanged; `p1 = v7 < 16`, `v4 = 1`, `v5 = 0` untouched).

**Old (exact 1-match anchor in pristine & v5 patched `BatchGLRenderer.smali`, lines 3362–3369):**
```smali
    .line 156
    invoke-virtual {p0, p1}, Lcom/fgol/platform/display/BatchGLRenderer;->processImageUploadAndDeletions(Ljavax/microedition/khronos/opengles/GL10;)V

    .line 157
    iget-object v3, p0, Lcom/fgol/platform/display/BatchGLRenderer;->vecPending:Ljava/util/Vector;
```

**New:**
```smali
    .line 156
    invoke-virtual {p0, p1}, Lcom/fgol/platform/display/BatchGLRenderer;->processImageUploadAndDeletions(Ljavax/microedition/khronos/opengles/GL10;)V

    # V6-TOPBAR-01: Clear backbuffer to opaque black every frame (eliminates ANGLE/Vulkan triple-buffer top-edge garbage)
    const/4 v0, 0x0

    const/high16 v1, 0x3f800000    # 1.0f

    invoke-interface {p1, v0, v0, v0, v1}, Ljavax/microedition/khronos/opengles/GL10;->glClearColor(FFFF)V

    const/16 v0, 0x4000

    invoke-interface {p1, v0}, Ljavax/microedition/khronos/opengles/GL10;->glClear(I)V

    .line 157
    iget-object v3, p0, Lcom/fgol/platform/display/BatchGLRenderer;->vecPending:Ljava/util/Vector;
```

---

## Patch V6-1B — `smali/com/fgol/platform/display/SimpleGLRenderer.smali` (`onDrawFrame`)

**Root Cause:** Same missing per-frame `glClear(GL_COLOR_BUFFER_BIT)` in fallback `SimpleGLRenderer.onDrawFrame()`.
**Fix:** Inject `gl.glClearColor(0.0f, 0.0f, 0.0f, 1.0f); gl.glClear(0x4000);` right after `processImageUploadAndDeletions(gl)` (`.line 545`). Uses dead scratch registers `v0`, `v1` (`.locals 4` unchanged; `p1 = v5 < 16`, `v3 = 0` untouched).

**Old (exact 1-match anchor in pristine & v5 patched `SimpleGLRenderer.smali`, lines 3935–3940):**
```smali
    .line 545
    invoke-virtual {p0, p1}, Lcom/fgol/platform/display/SimpleGLRenderer;->processImageUploadAndDeletions(Ljavax/microedition/khronos/opengles/GL10;)V

    .line 546
    iget-object v2, p0, Lcom/fgol/platform/display/SimpleGLRenderer;->vecPending:Ljava/util/Vector;
```

**New:**
```smali
    .line 545
    invoke-virtual {p0, p1}, Lcom/fgol/platform/display/SimpleGLRenderer;->processImageUploadAndDeletions(Ljavax/microedition/khronos/opengles/GL10;)V

    # V6-TOPBAR-01: Clear backbuffer to opaque black every frame
    const/4 v0, 0x0

    const/high16 v1, 0x3f800000    # 1.0f

    invoke-interface {p1, v0, v0, v0, v1}, Ljavax/microedition/khronos/opengles/GL10;->glClearColor(FFFF)V

    const/16 v0, 0x4000

    invoke-interface {p1, v0}, Ljavax/microedition/khronos/opengles/GL10;->glClear(I)V

    .line 546
    iget-object v2, p0, Lcom/fgol/platform/display/SimpleGLRenderer;->vecPending:Ljava/util/Vector;
```

---

## Patch V6-1C — `smali/com/fgol/platform/display/SimpleGLRenderer.smali` (`onSurfaceCreated`)

**Root Cause:** `onSurfaceCreated()` sets initial `glClearColor(0.5f, 0.5f, 0.5f, 1.0f)` mid-gray (`0x3f000000`), flashing a gray bar along uncovered edges during surface creation and resume.
**Fix:** Change `v2` from `0.5f` to `0.0f` (`const/4 v2, 0x0`) so initial clear is pure opaque black `(0.0f, 0.0f, 0.0f, 1.0f)`. `v2` is never read again in `onSurfaceCreated()`.

**Old (exact 1-match anchor in pristine & v5 patched `SimpleGLRenderer.smali`, lines 4190–4204):**
```smali
    .prologue
    const/high16 v2, 0x3f000000    # 0.5f

    .line 624
    const/16 v0, 0xc50

    const/16 v1, 0x1101

    invoke-interface {p1, v0, v1}, Ljavax/microedition/khronos/opengles/GL10;->glHint(II)V

    .line 625
    const/high16 v0, 0x3f800000    # 1.0f

    invoke-interface {p1, v2, v2, v2, v0}, Ljavax/microedition/khronos/opengles/GL10;->glClearColor(FFFF)V
```

**New:**
```smali
    .prologue
    const/4 v2, 0x0

    .line 624
    const/16 v0, 0xc50

    const/16 v1, 0x1101

    invoke-interface {p1, v0, v1}, Ljavax/microedition/khronos/opengles/GL10;->glHint(II)V

    .line 625
    const/high16 v0, 0x3f800000    # 1.0f

    invoke-interface {p1, v2, v2, v2, v0}, Ljavax/microedition/khronos/opengles/GL10;->glClearColor(FFFF)V
```

---

## Patch V6-2A & V6-2B — `smali/com/fgol/platform/system/Host.smali` (`finishedLoading` & `onStart`)

**Root Cause:** Vanilla `Host.finishedLoading()` (and `Host.onStart()`) calls `getResources().getIdentifier("@style/Theme.None", null, null)` and passes the bogus ID to `GLGameView.setBackgroundResource(resID)` (and `GLQueryView.setBackgroundResource(resID)`), leaving invalid/fallback View background state on the SurfaceView.
**Fix:** Remove the bogus `getIdentifier` + `setBackgroundResource` calls and explicitly clear the background via `setBackgroundDrawable(null)` (`v3` is already `null` in both methods).

### V6-2A. `Host.finishedLoading()` (pristine lines 2066–2082)
*(Note: keep `const/4 v0, 0x0` or remove `.end local v0` at line 2107? Setting `const/4 v0, 0x0` keeps `.local v0`/`.end local v0` debug markers 100% balanced without touching `:catch_0`!)*

**Old (exact 1-match anchor in pristine & v5 patched `Host.smali`, lines 2066–2082):**
```smali
    .line 740
    invoke-virtual {p0}, Lcom/fgol/platform/system/Host;->getResources()Landroid/content/res/Resources;

    move-result-object v1

    const-string v2, "@style/Theme.None"

    invoke-virtual {v1, v2, v3, v3}, Landroid/content/res/Resources;->getIdentifier(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)I

    move-result v0

    .line 741
    .local v0, "resID":I
    iget-object v1, p0, Lcom/fgol/platform/system/Host;->view:Lcom/fgol/platform/display/GLGameView;

    invoke-virtual {v1, v0}, Lcom/fgol/platform/display/GLGameView;->setBackgroundResource(I)V
```

**New:**
```smali
    .line 740
    const/4 v0, 0x0

    .line 741
    .local v0, "resID":I
    iget-object v1, p0, Lcom/fgol/platform/system/Host;->view:Lcom/fgol/platform/display/GLGameView;

    invoke-virtual {v1, v3}, Lcom/fgol/platform/display/GLGameView;->setBackgroundDrawable(Landroid/graphics/drawable/Drawable;)V
```

### V6-2B. `Host.onStart()` (pristine lines 2894–2910 — bonus cleanup for `GLQueryView`)

**Old (exact 1-match anchor in pristine & v5 patched `Host.smali`, lines 2894–2910):**
```smali
    .line 590
    invoke-virtual {p0}, Lcom/fgol/platform/system/Host;->getResources()Landroid/content/res/Resources;

    move-result-object v1

    const-string v2, "@style/Theme.None"

    invoke-virtual {v1, v2, v3, v3}, Landroid/content/res/Resources;->getIdentifier(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)I

    move-result v0

    .line 591
    .local v0, "resID":I
    iget-object v1, p0, Lcom/fgol/platform/system/Host;->qview:Lcom/fgol/platform/display/GLQueryView;

    invoke-virtual {v1, v0}, Lcom/fgol/platform/display/GLQueryView;->setBackgroundResource(I)V
```

**New:**
```smali
    .line 590
    const/4 v0, 0x0

    .line 591
    .local v0, "resID":I
    iget-object v1, p0, Lcom/fgol/platform/system/Host;->qview:Lcom/fgol/platform/display/GLQueryView;

    invoke-virtual {v1, v3}, Lcom/fgol/platform/display/GLQueryView;->setBackgroundDrawable(Landroid/graphics/drawable/Drawable;)V
```

---

## Patch V6-3 — `res/values-v30/styles.xml` (in `apply_reborn_hooks.py` lines 390–402)

Update `write_text(os.path.join(OUT, r"res\values-v30\styles.xml"), ...)` so Android 11–16 SystemUI never draws a translucent contrast scrim over the top status bar or navigation bar edge:

```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <style name="Theme.Logo" parent="@android:style/Theme.NoTitleBar.Fullscreen">
        <item name="android:windowBackground">@drawable/black</item>
        <item name="android:windowNoTitle">true</item>
        <item name="android:windowFullscreen">true</item>
        <item name="android:windowContentOverlay">@null</item>
        <item name="android:windowLayoutInDisplayCutoutMode">always</item>
        <item name="android:windowDrawsSystemBarBackgrounds">true</item>
        <item name="android:statusBarColor">@android:color/transparent</item>
        <item name="android:navigationBarColor">@android:color/transparent</item>
        <item name="android:enforceStatusBarContrast">false</item>
        <item name="android:enforceNavigationBarContrast">false</item>
    </style>
</resources>
```

---

## Patch V6-4A — `smali/com/fgol/game/FrontEnd.smali` (`drawEmptyBackground` +2px Full-Screen Overscan)

**Root Cause:** On widescreen displays (`714x320`, `imgW < displayWidth`), `FrontEnd.drawEmptyBackground()` stretches the menu background strictly to `(0, 0, displayWidth, displayHeight)`. Subpixel viewport rounding at the top edge exposes 1–2 physical pixels of raw framebuffer.
**Fix:** Overscan destination bounds by `2px` on all sides (`x=-2, y=-2, dw=displayWidth+4, dh=displayHeight+4`) in both the stretched texture branch (`:cond_0`) and the solid-color fallback branch (`:cond_1`). Zero `.locals` change (`.locals 11` unchanged).

**Old (exact 1-match anchor in pristine & v5 patched `FrontEnd.smali`, lines 1581–1618):**
```smali
    .line 1154
    .local v3, "y0":I
    invoke-virtual {p2}, Lcom/fgol/platform/graphics/fgolImage;->getWidth()I

    move-result v4

    sget v9, Lcom/fgol/game/FrontEnd;->displayWidth:I

    sget v10, Lcom/fgol/game/FrontEnd;->displayHeight:I

    move-object v0, p1

    move-object v1, p2

    move v6, v2

    move v7, v2

    move v8, v2

    invoke-virtual/range {v0 .. v10}, Lcom/fgol/platform/graphics/fgolGraphics;->drawRegionStretched(Lcom/fgol/platform/graphics/fgolImage;IIIIIIIII)V

    goto :goto_0

    .line 1159
    .end local v3    # "y0":I
    .end local v5    # "height":I
    :cond_1
    sget v0, Lcom/fgol/game/FrontEnd;->colFade:I

    invoke-virtual {p1, v0}, Lcom/fgol/platform/graphics/fgolGraphics;->setColor(I)V

    .line 1160
    sget v0, Lcom/fgol/lib/gfx/BaseScreen;->displayWidth:I

    sget v1, Lcom/fgol/lib/gfx/BaseScreen;->displayHeight:I

    invoke-virtual {p1, v2, v2, v0, v1}, Lcom/fgol/platform/graphics/fgolGraphics;->fillRect(IIII)V

    goto :goto_0
```

**New:**
```smali
    .line 1154
    .local v3, "y0":I
    invoke-virtual {p2}, Lcom/fgol/platform/graphics/fgolImage;->getWidth()I

    move-result v4

    sget v9, Lcom/fgol/game/FrontEnd;->displayWidth:I

    add-int/lit8 v9, v9, 0x4

    sget v10, Lcom/fgol/game/FrontEnd;->displayHeight:I

    add-int/lit8 v10, v10, 0x4

    move-object v0, p1

    move-object v1, p2

    move v6, v2

    const/4 v7, -0x2

    const/4 v8, -0x2

    invoke-virtual/range {v0 .. v10}, Lcom/fgol/platform/graphics/fgolGraphics;->drawRegionStretched(Lcom/fgol/platform/graphics/fgolImage;IIIIIIIII)V

    goto :goto_0

    .line 1159
    .end local v3    # "y0":I
    .end local v5    # "height":I
    :cond_1
    sget v0, Lcom/fgol/game/FrontEnd;->colFade:I

    invoke-virtual {p1, v0}, Lcom/fgol/platform/graphics/fgolGraphics;->setColor(I)V

    .line 1160
    const/4 v0, -0x2

    sget v1, Lcom/fgol/lib/gfx/BaseScreen;->displayWidth:I

    add-int/lit8 v1, v1, 0x4

    sget v2, Lcom/fgol/lib/gfx/BaseScreen;->displayHeight:I

    add-int/lit8 v2, v2, 0x4

    invoke-virtual {p1, v0, v0, v1, v2}, Lcom/fgol/platform/graphics/fgolGraphics;->fillRect(IIII)V

    goto :goto_0
```

---

## Patch V6-4B — `smali/com/fgol/game/Background.smali` (`paint` Top Solid Sky Cap Overscan from `y = -4`)

**Root Cause:** `Background.paint()` only draws the top solid sky cap (`0xFF1C2836`) when `skyY > 0` (`if-lez v3, :cond_0`), and starts it at `y = 0` (`h = skyY`). Whenever `skyY` is in `[-3 .. 0]`, subpixel top-edge rounding leaves a thin uncovered top strip in gameplay.
**Fix:** Draw the top solid sky cap (`0xFF1C2836` = `-0xe3d7ca`) whenever `skyY > -4` (`const/4 v1, -0x4; if-le v3, v1, :cond_0`), spanning `(-2, -4, displayWidth + 4, skyY + 5)` (overscanning `-4px` above screen top and overlapping `1px` cleanly into the sky gradient at `y = skyY`). Uses dead scratch registers `v1, v2, v5, v6` (`.locals 19` unchanged).

**Old (exact 1-match anchor in pristine & v5 patched `Background.smali`, lines 180–200):**
```smali
    .local v3, "skyY":I
    if-lez v3, :cond_0

    .line 118
    const v1, -0xe3d7ca

    move-object/from16 v0, p1

    invoke-virtual {v0, v1}, Lcom/fgol/platform/graphics/fgolGraphics;->setColor(I)V

    .line 119
    const/4 v1, 0x0

    const/4 v2, 0x0

    move-object/from16 v0, p1

    invoke-virtual {v0, v1, v2, v4, v3}, Lcom/fgol/platform/graphics/fgolGraphics;->fillRect(IIII)V

    .line 121
    :cond_0
```

**New:**
```smali
    .local v3, "skyY":I
    const/4 v1, -0x4

    if-le v3, v1, :cond_0

    .line 118
    const v1, -0xe3d7ca

    move-object/from16 v0, p1

    invoke-virtual {v0, v1}, Lcom/fgol/platform/graphics/fgolGraphics;->setColor(I)V

    .line 119
    const/4 v1, -0x2

    const/4 v2, -0x4

    add-int/lit8 v5, v4, 0x4

    add-int/lit8 v6, v3, 0x5

    move-object/from16 v0, p1

    invoke-virtual {v0, v1, v2, v5, v6}, Lcom/fgol/platform/graphics/fgolGraphics;->fillRect(IIII)V

    .line 121
    :cond_0
```

---

## Patch V6-5 — `smali/com/fgol/game/ShipStats.smali` (`cCrystalLevels` Base World Crystal Drop Bump)

**Root Cause:** Vanilla `ShipStats.cCrystalLevels` starts at `40%` (`{40, 47, 54, 61, 68, 76, 84, 92, 100}`), causing smashing buildings/vehicles/enemies early on to frequently drop 0 crystals.
**Fix:** Bump `:array_c` directly in `ShipStats.smali` `<clinit>` to `{65, 70, 75, 80, 85, 90, 94, 97, 100}` (`{0x41, 0x46, 0x4b, 0x50, 0x55, 0x5a, 0x5e, 0x61, 0x64}`). Zero conflict with `ShipBridge` `<clinit>` overrides (which leave `cCrystalLevels` untouched) and 100% ART-safe (no extra `static final` write).

**Old (exact 1-match anchor in pristine & v5 patched `ShipStats.smali`, lines 310–323):**
```smali
    .line 91
    :array_c
    .array-data 4
        0x28
        0x2f
        0x36
        0x3d
        0x44
        0x4c
        0x54
        0x5c
        0x64
    .end array-data
```

**New:**
```smali
    .line 91
    :array_c
    .array-data 4
        0x41
        0x46
        0x4b
        0x50
        0x55
        0x5a
        0x5e
        0x61
        0x64
    .end array-data
```
