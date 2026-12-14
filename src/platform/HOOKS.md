# Grabatron: REBORN — Platform Foundation, Fullscreen, Audio, Gamepad & Atomic Saves (`HOOKS.md`)

**Owner:** `@input-physics-dev`
**Java Sources (`scratch\reborn\src\platform\` -> compile into `smali_classes2` alongside all `com.fgol.reborn.*` / `com.fgol.game.*Bridge` classes):**
- `com\fgol\reborn\RebornDisplayAudio.java` — Pixel 10 Pro / Android 16 edge-to-edge fullscreen, cutout & rounded-corner safe insets, synchronized `MediaPlayer` + `SoundPool` background silence.
- `com\fgol\reborn\RebornGamepad.java` — Native Bluetooth gamepad driver (Ritmix GP-030BT auto/manual `L3`/`R3`/`SELECT` calibration with seamless migration from `dlc_gamepad_cal`, L1/L2 anti-mouse/anti-crash hardening, **Inertia Whip-Throw Right-Stick claw physics** with 60ms ring-buffer kinematics, virtual menu cursor).
- `com\fgol\game\PlatformBridge.java` — Safe-area layout fixes (GameScreen, FrontEnd, 6-ship ScreenUpgrades Row 1, GameOverScreen lit-band cover crop, MapScreen, TipScreen), gamepad tilt/claw/swipe/pause/back/scroll bridge, bulletproof atomic `options.bin` + `.bak` persistence.

All smali line numbers and register assignments below are **verified directly against pristine `scratch\apktool_out_backup_pre_dlc\`** (0 legacy `com.fgol.dlc` references).

---

## Patch 1 — `apktool.yml`
Update `sdkInfo.targetSdkVersion` from `26` to `34` (eliminates Android 15/16 legacy compat letterboxing):
```yaml
sdkInfo:
  minSdkVersion: 24
  targetSdkVersion: 34
```

## Patch 2 — `AndroidManifest.xml`
1. Line 4 (`<supports-screens>`): add `android:xlargeScreens="true"`:
```xml
    <supports-screens android:anyDensity="true" android:largeScreens="true" android:normalScreens="true" android:smallScreens="true" android:xlargeScreens="true"/>
```
2. Line 5 (`<application>`): add `android:resizeableActivity="true"`, and insert `<meta-data android:name="android.max_aspect" android:value="3.0"/>` inside `<application>`.
3. Line 7 (`Grabatron` `<activity>`): update `android:configChanges` to include `uiMode`, set `android:screenOrientation="sensorLandscape"`, and add `android:resizeableActivity="true" android:maxAspectRatio="3.0"`:
```xml
        <activity android:configChanges="keyboardHidden|orientation|screenLayout|screenSize|smallestScreenSize|uiMode" android:exported="true" android:maxAspectRatio="3.0" android:name="com.fgol.grabatron1.Grabatron" android:resizeableActivity="true" android:screenOrientation="sensorLandscape" android:theme="@style/Theme.Logo">
```

## Patch 3 — Styles & Layouts (`res\`)
*(Same proven Android 16 edge-to-edge resources already scaffolded in `apply_reborn_hooks.py`:)*
- `res\values\styles.xml`: `Theme.Logo` & `Theme.None` inheriting `@android:style/Theme.NoTitleBar.Fullscreen` with `windowNoTitle=true`, `windowFullscreen=true`, `windowContentOverlay=@null`.
- `res\values-v28\styles.xml`: `Theme.Logo` with `android:windowLayoutInDisplayCutoutMode=shortEdges`.
- `res\values-v30\styles.xml`: `Theme.Logo` with `android:windowLayoutInDisplayCutoutMode=always`.
- `res\layout\game_layout.xml` & `res\layout\query_layout.xml`: root `FrameLayout` with `android:fitsSystemWindows="false"`.

---

## Patch 4 — Platform & Display/Audio Smali Hooks (`smali\com\fgol\`)

### 4.1 `platform\system\Host.smali`

#### a) `finishedLoading()V` (pristine line 2053)
Immediately AFTER `invoke-virtual {p0, v1}, Lcom/fgol/platform/system/Host;->setContentView(I)V`, insert:
```smali
    invoke-static {p0}, Lcom/fgol/reborn/RebornDisplayAudio;->onHostContentSet(Landroid/app/Activity;)V
```

#### b) `onCreate(Landroid/os/Bundle;)V` (pristine line 2348)
Replace:
```smali
    invoke-static {p0}, Lcom/fgol/platform/display/CompatGL;->applyImmersive(Landroid/app/Activity;)V
```
with:
```smali
    invoke-static {p0}, Lcom/fgol/reborn/RebornDisplayAudio;->onHostCreate(Landroid/app/Activity;)V
```

#### c) `onDestroy()V` (pristine line 2450)
Immediately BEFORE `invoke-super {p0}, Landroid/app/Activity;->onDestroy()V`, insert:
```smali
    invoke-static {}, Lcom/fgol/reborn/RebornDisplayAudio;->onHostDestroy()V
```

#### d) `onPause()V` (pristine lines 2671–2756)
Replace entire method with race-free audio/GL suspend sequence:
```smali
.method protected onPause()V
    .locals 2

    .prologue
    invoke-super {p0}, Landroid/app/Activity;->onPause()V

    invoke-static {p0}, Lcom/fgol/reborn/RebornDisplayAudio;->onHostPauseBegin(Landroid/app/Activity;)V

    const-string v1, "sensor"

    invoke-virtual {p0, v1}, Lcom/fgol/platform/system/Host;->getSystemService(Ljava/lang/String;)Ljava/lang/Object;

    move-result-object v0

    check-cast v0, Landroid/hardware/SensorManager;

    iget-object v1, p0, Lcom/fgol/platform/system/Host;->sensorListener:Landroid/hardware/SensorEventListener;

    invoke-virtual {v0, v1}, Landroid/hardware/SensorManager;->unregisterListener(Landroid/hardware/SensorEventListener;)V

    iget-object v1, p0, Lcom/fgol/platform/system/Host;->mWakeLock:Landroid/os/PowerManager$WakeLock;

    if-eqz v1, :cond_1

    iget-object v1, p0, Lcom/fgol/platform/system/Host;->mWakeLock:Landroid/os/PowerManager$WakeLock;

    invoke-virtual {v1}, Landroid/os/PowerManager$WakeLock;->isHeld()Z

    move-result v1

    if-eqz v1, :cond_0

    iget-object v1, p0, Lcom/fgol/platform/system/Host;->mWakeLock:Landroid/os/PowerManager$WakeLock;

    invoke-virtual {v1}, Landroid/os/PowerManager$WakeLock;->release()V

    :cond_0
    const/4 v1, 0x0

    iput-object v1, p0, Lcom/fgol/platform/system/Host;->mWakeLock:Landroid/os/PowerManager$WakeLock;

    :cond_1
    iget-object v1, p0, Lcom/fgol/platform/system/Host;->view:Lcom/fgol/platform/display/GLGameView;

    if-eqz v1, :cond_2

    iget-object v1, p0, Lcom/fgol/platform/system/Host;->view:Lcom/fgol/platform/display/GLGameView;

    invoke-virtual {v1}, Lcom/fgol/platform/display/GLGameView;->onPause()V

    :cond_2
    iget-object v1, p0, Lcom/fgol/platform/system/Host;->qview:Lcom/fgol/platform/display/GLQueryView;

    if-eqz v1, :cond_3

    iget-object v1, p0, Lcom/fgol/platform/system/Host;->qview:Lcom/fgol/platform/display/GLQueryView;

    invoke-virtual {v1}, Lcom/fgol/platform/display/GLQueryView;->onPause()V

    :cond_3
    invoke-virtual {p0}, Lcom/fgol/platform/system/Host;->pause()V

    const/4 v1, 0x1

    sput-boolean v1, Lcom/fgol/platform/system/Host;->applicationPaused:Z

    const/4 v1, 0x0

    sput-boolean v1, Lcom/fgol/platform/system/Host;->hasFocus:Z

    invoke-static {}, Lcom/fgol/reborn/RebornDisplayAudio;->onHostPauseEnd()V

    return-void
.end method
```

#### e) `onResume()V` (pristine lines 2848–2854, right after `Host;->gc()V`)
Replace:
```smali
    const/4 v2, 0x0

    sput-boolean v2, Lcom/fgol/platform/system/Host;->applicationPaused:Z

    .line 665
    sput-boolean v4, Lcom/fgol/platform/system/Host;->hasFocus:Z
```
with:
```smali
    invoke-static {p0}, Lcom/fgol/reborn/RebornDisplayAudio;->onHostResumeEnd(Landroid/app/Activity;)V
```

#### f) `onStart()V` (pristine line 2881)
Immediately AFTER `invoke-virtual {p0, v1}, Lcom/fgol/platform/system/Host;->setContentView(I)V`, insert:
```smali
    invoke-static {p0}, Lcom/fgol/reborn/RebornDisplayAudio;->onHostContentSet(Landroid/app/Activity;)V
```

#### g) `onStop()V` (pristine lines 2933–2941)
Replace entire method with:
```smali
.method protected onStop()V
    .locals 0

    .prologue
    invoke-super {p0}, Landroid/app/Activity;->onStop()V

    invoke-static {}, Lcom/fgol/reborn/RebornDisplayAudio;->onHostStop()V

    return-void
.end method
```

#### h) `onWindowFocusChanged(Z)V` (pristine lines 2943–2960)
Replace entire method with:
```smali
.method public onWindowFocusChanged(Z)V
    .locals 0
    .param p1, "hasFocus"    # Z

    .prologue
    invoke-static {p0, p1}, Lcom/fgol/reborn/RebornDisplayAudio;->onHostWindowFocusChanged(Landroid/app/Activity;Z)V

    invoke-super {p0, p1}, Landroid/app/Activity;->onWindowFocusChanged(Z)V

    return-void
.end method
```

#### i) Append 2 Activity-level gamepad dispatch overrides before EOF:
```smali
.method public dispatchGenericMotionEvent(Landroid/view/MotionEvent;)Z
    .locals 1
    .param p1, "ev"    # Landroid/view/MotionEvent;

    .prologue
    invoke-static {p1}, Lcom/fgol/reborn/RebornGamepad;->onGenericMotionEvent(Landroid/view/MotionEvent;)Z

    move-result v0

    if-eqz v0, :cond_super_gme

    const/4 v0, 0x1

    return v0

    :cond_super_gme
    invoke-super {p0, p1}, Landroid/app/Activity;->dispatchGenericMotionEvent(Landroid/view/MotionEvent;)Z

    move-result v0

    return v0
.end method

.method public dispatchKeyEvent(Landroid/view/KeyEvent;)Z
    .locals 1
    .param p1, "ev"    # Landroid/view/KeyEvent;

    .prologue
    invoke-static {p1}, Lcom/fgol/reborn/RebornGamepad;->onKeyEvent(Landroid/view/KeyEvent;)Z

    move-result v0

    if-eqz v0, :cond_super_ke

    const/4 v0, 0x1

    return v0

    :cond_super_ke
    invoke-super {p0, p1}, Landroid/app/Activity;->dispatchKeyEvent(Landroid/view/KeyEvent;)Z

    move-result v0

    return v0
.end method
```

---

### 4.2 `platform\display\SimpleGLRenderer.smali`
Replace `onSurfaceChanged(Ljavax/microedition/khronos/opengles/GL10;II)V` (pristine line 4101) with:
```smali
.method public onSurfaceChanged(Ljavax/microedition/khronos/opengles/GL10;II)V
    .locals 4
    .param p1, "gl"    # Ljavax/microedition/khronos/opengles/GL10;
    .param p2, "width"    # I
    .param p3, "height"    # I

    .prologue
    invoke-static {p2, p3}, Lcom/fgol/reborn/RebornDisplayAudio;->computeViewWidth(II)I

    move-result v0

    if-gtz v0, :cond_valid

    return-void

    :cond_valid
    const/4 v1, 0x0

    invoke-interface {p1, v1, v1, p2, p3}, Ljavax/microedition/khronos/opengles/GL10;->glViewport(IIII)V

    iput v0, p0, Lcom/fgol/platform/display/SimpleGLRenderer;->viewWidth:I

    const/16 v1, 0x140

    iput v1, p0, Lcom/fgol/platform/display/SimpleGLRenderer;->viewHeight:I

    int-to-float v2, p2

    int-to-float v3, v0

    div-float/2addr v2, v3

    sput v2, Lcom/fgol/platform/display/SimpleGLRenderer;->scaleX:F

    int-to-float v2, p3

    int-to-float v3, v1

    div-float/2addr v2, v3

    sput v2, Lcom/fgol/platform/display/SimpleGLRenderer;->scaleY:F

    invoke-static {p2, p3, v0, v1}, Lcom/fgol/reborn/RebornDisplayAudio;->onSurfaceChanged(IIII)V

    sget-object v2, Lcom/fgol/platform/graphics/fgolCanvas;->instance:Lcom/fgol/platform/graphics/fgolCanvas;

    if-eqz v2, :cond_nocanvas

    invoke-virtual {v2, v0, v1}, Lcom/fgol/platform/graphics/fgolCanvas;->sizeChanged(II)V

    :cond_nocanvas
    invoke-virtual {p0, p1}, Lcom/fgol/platform/display/SimpleGLRenderer;->initGLState(Ljavax/microedition/khronos/opengles/GL10;)V

    return-void
.end method
```

---

### 4.3 `platform\display\GLQueryRenderer.smali`
In `onSurfaceChanged(...)` immediately AFTER pristine line 630 (`invoke-interface/range {v0 .. v6}, Ljavax/microedition/khronos/opengles/GL10;->glOrthof(FFFFFF)V`), insert:
```smali
    const/16 v0, 0x1700

    invoke-interface {p1, v0}, Ljavax/microedition/khronos/opengles/GL10;->glMatrixMode(I)V

    invoke-interface {p1}, Ljavax/microedition/khronos/opengles/GL10;->glLoadIdentity()V
```

---

### 4.4 `platform\display\GLGameView.smali`
1. In `onTouchEvent(Landroid/view/MotionEvent;)Z` (pristine line 106, right after `.prologue`), insert:
```smali
    invoke-static {p1}, Lcom/fgol/reborn/RebornGamepad;->onTouchEvent(Landroid/view/MotionEvent;)V
```
2. Append `onGenericMotionEvent(Landroid/view/MotionEvent;)Z` before EOF:
```smali
.method public onGenericMotionEvent(Landroid/view/MotionEvent;)Z
    .locals 1
    .param p1, "ev"    # Landroid/view/MotionEvent;

    .prologue
    invoke-static {p1}, Lcom/fgol/reborn/RebornGamepad;->onGenericMotionEvent(Landroid/view/MotionEvent;)Z

    move-result v0

    if-eqz v0, :cond_super_view_gme

    const/4 v0, 0x1

    return v0

    :cond_super_view_gme
    invoke-super {p0, p1}, Landroid/opengl/GLSurfaceView;->onGenericMotionEvent(Landroid/view/MotionEvent;)Z

    move-result v0

    return v0
.end method
```

---

### 4.5 `platform\system\SoundBank.smali`
1. `musicGetCurrent()I` (pristine line 149): replace body to call `RebornDisplayAudio;->musicGetCurrent()I`.
2. `musicGetVolume()I` (pristine line 159): replace body to call `RebornDisplayAudio;->musicGetVolume()I`.
3. `musicLoad(I)Z` (pristine line 169): replace body to call `RebornDisplayAudio;->musicLoad(I)Z`.
4. `musicPlay(IZI)V` (pristine line 244): replace body to call `RebornDisplayAudio;->musicPlay(IZI)V`.
5. `musicSetFiles([I)V` (pristine line 381, before `return-void`): insert `invoke-static {p0}, Lcom/fgol/reborn/RebornDisplayAudio;->musicSetFiles([I)V`.
6. `musicSetVolume(I)V` (pristine line 384): replace body to call `RebornDisplayAudio;->musicSetVolume(I)V`.
7. `musicStop()V` (pristine line 427): replace body to call `RebornDisplayAudio;->musicStop()V`.
8. `sfxPlay(IZII)V` (pristine line 1265, right after `.prologue`): insert lifecycle gate (`v0` free):
```smali
    invoke-static {}, Lcom/fgol/reborn/RebornDisplayAudio;->isAudioAllowed()Z

    move-result v0

    if-nez v0, :cond_sfx_ok

    return-void

    :cond_sfx_ok
```
9. `sfxPlayStereo(IZIII)V` (pristine line 1290, right after `.prologue`): insert lifecycle gate (`v6` free):
```smali
    invoke-static {}, Lcom/fgol/reborn/RebornDisplayAudio;->isAudioAllowed()Z

    move-result v6

    if-nez v6, :cond_sfx_stereo_ok

    return-void

    :cond_sfx_stereo_ok
```
10. `sfxSetFiles([I)V` (pristine line 1682, immediately AFTER `sput-object v1, Lcom/fgol/platform/system/SoundBank;->sfxPlaying:[Z`): insert:
```smali
    sget-object v0, Lcom/fgol/platform/system/SoundBank;->sfxPool:Landroid/media/SoundPool;

    sget-object v2, Lcom/fgol/platform/system/SoundBank;->sfxStreamID:[I

    invoke-static {v0, v2, v1}, Lcom/fgol/reborn/RebornDisplayAudio;->registerSoundPool(Landroid/media/SoundPool;[I[Z)V
```
11. `sfxStop(II)V` (pristine lines 2006–2021): replace `setLoop` + `setVolume` block with:
```smali
    sget-object v0, Lcom/fgol/platform/system/SoundBank;->sfxPool:Landroid/media/SoundPool;

    sget-object v1, Lcom/fgol/platform/system/SoundBank;->sfxStreamID:[I

    aget v1, v1, p0

    invoke-static {v0, v1}, Lcom/fgol/reborn/RebornDisplayAudio;->stopSfxStream(Landroid/media/SoundPool;I)V
```
12. `sfxStopAll()V` (pristine line 2036): replace entire method to call `RebornDisplayAudio;->stopAllSfx()V`.
13. `shutdown()V` (pristine line 2115, right after `.prologue`): insert `invoke-static {}, Lcom/fgol/reborn/RebornDisplayAudio;->shutdownAudio()V`.

---

## Patch 5 — Safe-Area HUD, Gamepad Gameplay & Atomic Save Smali Hooks

### 5.1 `lib\gfx\BaseScreen.smali`
- `sizeChanged(II)V` (pristine line 615, before `return-void`):
```smali
    invoke-static {}, Lcom/fgol/game/PlatformBridge;->onDisplaySizeChanged()V
```

### 5.2 `game\FrontEnd.smali`
- `loadOptions(Ljava/io/DataInputStream;)V` (pristine line 4139): replace entire method to delegate to `PlatformBridge;->loadOptionsFromStream(Lcom/fgol/game/FrontEnd;Ljava/io/DataInputStream;)V`.
- `onScreenOpen(Lcom/fgol/lib/gui/layout/ScreenLayout;)V` (pristine line 4712, at `:goto_2` before `return-void`):
```smali
    sget-object v0, Lcom/fgol/game/FrontEnd;->mainLayout:Lcom/fgol/lib/gui/layout/CellLayout;

    invoke-static {v0, p1}, Lcom/fgol/game/PlatformBridge;->afterFrontEndScreenOpen(Lcom/fgol/lib/gui/layout/CellLayout;Lcom/fgol/lib/gui/layout/ScreenLayout;)V
```
- `paintScreen(Lcom/fgol/platform/graphics/fgolGraphics;)V` (pristine line 5722, immediately AFTER `drawForeground(p1)` and BEFORE `return-void`):
```smali
    invoke-static {p1}, Lcom/fgol/game/PlatformBridge;->paintGamepadOverlay(Lcom/fgol/platform/graphics/fgolGraphics;)V
```
- `process()V` (pristine line 5903, right after `.prologue`):
```smali
    invoke-static {}, Lcom/fgol/game/PlatformBridge;->syncSafeLayoutIfNeeded()V
```
- `saveOptions(Ljava/io/DataOutputStream;)V` (pristine line 6233): replace entire method to delegate to `PlatformBridge;->saveOptionsToStream(Lcom/fgol/game/FrontEnd;Ljava/io/DataOutputStream;)V`.

### 5.3 `game\GameApp.smali`
- `loadOptions()V` (pristine line 406): replace entire method to call `PlatformBridge;->loadOptionsSafe()V`.
- `saveOptions()V` (pristine line 653): replace entire method to call `PlatformBridge;->saveOptionsAtomic()V`.

### 5.4 `game\GameLogic.smali`
- `refreshControlTouch()V` (pristine lines 1730–1732, at `:cond_0` / `:goto_0` immediately BEFORE `return-void`):
```smali
    invoke-static {p0}, Lcom/fgol/game/PlatformBridge;->afterRefreshControlTouch(Lcom/fgol/game/GameLogic;)V
```
- `refreshControlTilt()V` (pristine line 4902, at `:goto_4` immediately BEFORE `return-void`):
```smali
    invoke-static {p0}, Lcom/fgol/game/PlatformBridge;->afterRefreshControlTilt(Lcom/fgol/game/GameLogic;)V
```

### 5.5 `game\ObjPlayer.smali`
- `updateClawControl()V` (pristine line 2928, immediately AFTER `:goto_3` and BEFORE `sget-boolean v1, Lcom/fgol/game/ObjPlayer;->firstRelease:Z`; registers `v0/v1/v2` free, `v13=held`, `v16=released`):
```smali
    move-object/from16 v0, p0

    move v1, v13

    move/from16 v2, v16

    invoke-static {v0, v1, v2}, Lcom/fgol/game/PlatformBridge;->applyGamepadClaw(Lcom/fgol/game/ObjPlayer;ZZ)I

    move-result v1

    and-int/lit8 v13, v1, 0x1

    ushr-int/lit8 v1, v1, 0x1

    move/from16 v16, v1
```
- `isTouchPosUsable()Z` (pristine line 7252, right after `.prologue`):
```smali
    invoke-static {}, Lcom/fgol/reborn/RebornGamepad;->isClawHeld()Z

    move-result v0

    if-eqz v0, :cond_gp_claw_not_held

    const/4 v0, 0x1

    return v0

    :cond_gp_claw_not_held
```

### 5.6 `game\GameScreen.smali`
- `isControlBeingTouched(Lcom/fgol/lib/gui/control/GuiControl;)Z` (pristine line 2478): replace entire method to call `PlatformBridge;->isControlBeingTouched(Lcom/fgol/lib/gui/control/GuiControl;)Z`.
- `layout()V`:
  1. Immediately BEFORE pristine line 5061 (`invoke-super {p0}, Lcom/fgol/lib/gui/layout/CellLayout;->layout()V`):
     ```smali
         invoke-static {p0}, Lcom/fgol/game/PlatformBridge;->beforeGameScreenLayout(Lcom/fgol/game/GameScreen;)V
     ```
  2. Immediately BEFORE pristine line 5238 (`return-void`):
     ```smali
         invoke-static {p0}, Lcom/fgol/game/PlatformBridge;->afterGameScreenLayout(Lcom/fgol/game/GameScreen;)V
     ```

### 5.7 `game\ScreenUpgrades.smali`
- `controlExecuted(...)` (immediate atomic crystal persistence on all 3 vanilla purchase paths):
  1. Ship purchase (pristine line 5270, right AFTER `invoke-direct {p0}, Lcom/fgol/game/ScreenUpgrades;->onShipUnlockJazzStart()V`): `invoke-static {}, Lcom/fgol/game/GameApp;->saveOptions()V`
  2. Upgrade purchase (pristine line 5473, right AFTER `invoke-static {v1}, Lcom/fgol/game/ScreenUpgrades;->incUpgrade(I)V`): `invoke-static {}, Lcom/fgol/game/GameApp;->saveOptions()V`
  3. Powerup purchase (pristine line 5574, right AFTER `invoke-static {v1}, Lcom/fgol/game/ScreenUpgrades;->incPowerup(I)V`): `invoke-static {}, Lcom/fgol/game/GameApp;->saveOptions()V`
- `layout()V` (pristine line 7361, before `return-void`):
  ```smali
      invoke-static {p0}, Lcom/fgol/game/PlatformBridge;->afterScreenUpgradesLayout(Lcom/fgol/game/ScreenUpgrades;)V
  ```
- `open()V` (pristine line 7484, before `return-void`):
  ```smali
      invoke-static {p0}, Lcom/fgol/game/PlatformBridge;->afterScreenUpgradesOpen(Lcom/fgol/game/ScreenUpgrades;)V
  ```
- `paint(Lcom/fgol/platform/graphics/fgolGraphics;)V` (pristine line 7573, immediately AFTER `fillRect(IIII)V` and BEFORE `const/4 v1, 0x0`):
  ```smali
      invoke-static {p1, p0}, Lcom/fgol/game/PlatformBridge;->paintScreenUpgradesRow1Margins(Lcom/fgol/platform/graphics/fgolGraphics;Lcom/fgol/game/ScreenUpgrades;)V
  ```

### 5.8 `game\GameOverScreen.smali`
- `drawBackground(Lcom/fgol/platform/graphics/fgolGraphics;)V` (pristine line 706): replace entire method to call `PlatformBridge;->drawGameOverBackground(Lcom/fgol/platform/graphics/fgolGraphics;)V`.
- `layout()V` (pristine line 1228): replace entire method to call `PlatformBridge;->beforeGameOverLayout(Lcom/fgol/game/GameOverScreen;)V` then `invoke-super {p0}, Lcom/fgol/lib/gui/layout/CellLayout;->layout()V`.
- `open()V` (pristine line 1771, at `:cond_4` before `invoke-virtual {p0}, Lcom/fgol/game/GameOverScreen;->layout()V`): insert `invoke-static {}, Lcom/fgol/game/GameApp;->saveOptions()V`.

### 5.9 `game\MapScreen.smali`
- `controlExecuted(...)` (pristine line 918, immediately AFTER `aput-boolean v9, v3, v4` and BEFORE `layout()`): insert `invoke-static {}, Lcom/fgol/game/GameApp;->saveOptions()V`.
- `layout()V` (pristine line 1250, before `return-void`): insert `invoke-static {p0}, Lcom/fgol/game/PlatformBridge;->afterMapScreenLayout(Lcom/fgol/game/MapScreen;)V`.
- `paint(Lcom/fgol/platform/graphics/fgolGraphics;)V` (pristine lines 1559–1578): replace `v3`/`v4` reticule screen coord calculation with `PlatformBridge;->mapPointToScreenX(I)I` and `PlatformBridge;->mapPointToScreenY(I)I`.

### 5.10 `game\TipScreen.smali`
- `open()V` (pristine line 436, before `return-void`): insert `invoke-static {p0}, Lcom/fgol/game/PlatformBridge;->afterTipScreenOpen(Lcom/fgol/game/TipScreen;)V`.

### 5.11 `game\ExtraLifeScreen.smali`
- `controlExecuted(...)` (pristine line 321, immediately AFTER `sput v2, Lcom/fgol/game/FrontEnd;->totalCrystals:I`): insert `invoke-static {}, Lcom/fgol/game/GameApp;->saveOptions()V`.
- `open()V` (pristine line 646, immediately AFTER `sput v2, Lcom/fgol/game/FrontEnd;->totalCrystals:I`): insert `invoke-static {}, Lcom/fgol/game/GameApp;->saveOptions()V`.

---

## Exposed Public API for Other REBORN Modules
- `com.fgol.reborn.RebornDisplayAudio`:
  - `getSafeLeft()`, `getSafeRight()`, `getSafeTop()`, `getSafeBottom()`, `getSafeWidth()`, `getSafeHeight()`
- `com.fgol.game.PlatformBridge`:
  - `isInActiveFlight()`
- `com.fgol.reborn.RebornGamepad`:
  - Calls `RebornShipSystems.tryFireModuleFromGamepad()` (`X`/`R1`) and `RebornShipSystems.tryTriggerTacticalBoostFromGamepad(int idx)` (`Y`=0, `B`=1, `L1`/`L2`=2).
