# Phase 4B Hardening — Platform, Audio, HUD & Safety Smali Patch Spec (`SMALI_PATCHES_PLATFORM.md`)

**Author:** `input-physics-dev`
**Integrator:** `@reborn-integrator` (`scratch/tools/apply_reborn_hooks.py`)
**Verified Against:** Pristine `scratch/apktool_out_backup_pre_dlc/smali/` (16/16 anchors verified `count == 1`) and existing v1 `apply_reborn_hooks.py`.

All register numbers, `.locals` counts, and line anchors below are verified directly against pristine smali. Zero `com.fgol.dlc` references.

---

## Patch 1 (`P1-AUD-01` + `P1-AUD-03`) — `smali/com/fgol/platform/system/SoundBank.smali`

**Root Cause:**
1. (`P1-AUD-01`): On SFX re-trigger, `sfxPlayStereo()` called `sfxPool.setVolume(prevStreamId, 0, 0)` instead of `stop(prevStreamId)` before overwriting `sfxStreamID[idx]`, leaking muted zombie streams that exhaust Android's 8-stream `SoundPool` budget.
2. (`P1-AUD-03` TOCTOU): `sfxPlayStereo()` checked `RebornDisplayAudio.isAudioAllowed()` at method top without holding `RebornDisplayAudio.AUDIO_LOCK`, allowing the UI thread's `suspendAudio()` (`autoPause()`) to race between the check and `sfxPool.play(...)`.

**Fix:** Keep the fast-path `isAudioAllowed()` gate from v1 (`apply_reborn_hooks.py:1432`), remove the broken `setLoop`/`setVolume` block, and route `sfxPool.play(...)` through `RebornDisplayAudio.playSfxSynchronized(SoundPool, int soundId, float volL, float volR, int priority, int loopCount, int prevStreamId)` which holds `AUDIO_LOCK` across lifecycle check, `stopSfxStream(pool, prevStreamId)`, and `pool.play(...)`.

### 1A. Remove old `setLoop`/`setVolume` block in `sfxPlayStereo(IZIII)V` (pristine lines 1345–1376)

**Old (exact match in pristine & v1 patched smali):**
```smali
    .line 284
    sget-object v0, Lcom/fgol/platform/system/SoundBank;->sfxLooping:[Z

    aget-boolean v0, v0, p0

    if-eqz v0, :cond_4

    sget-object v0, Lcom/fgol/platform/system/SoundBank;->sfxStreamID:[I

    aget v0, v0, p0

    if-eqz v0, :cond_4

    .line 285
    sget-object v0, Lcom/fgol/platform/system/SoundBank;->sfxPool:Landroid/media/SoundPool;

    sget-object v6, Lcom/fgol/platform/system/SoundBank;->sfxStreamID:[I

    aget v6, v6, p0

    invoke-virtual {v0, v6, v7}, Landroid/media/SoundPool;->setLoop(II)V

    .line 286
    :cond_4
    sget-object v0, Lcom/fgol/platform/system/SoundBank;->sfxPool:Landroid/media/SoundPool;

    sget-object v6, Lcom/fgol/platform/system/SoundBank;->sfxStreamID:[I

    aget v6, v6, p0

    invoke-virtual {v0, v6, v9, v9}, Landroid/media/SoundPool;->setVolume(IFF)V
```

**New:**
```smali
    # Previous stream teardown handled atomically inside RebornDisplayAudio.playSfxSynchronized
```

*(Verified: `:cond_4` is not referenced anywhere outside this removed block.)*

### 1B. Replace `sfxPool.play(...)` with `RebornDisplayAudio.playSfxSynchronized(...)` (pristine lines 1439–1453)

**Old (exact match in pristine & v1 patched smali):**
```smali
    .line 301
    .local v4, "priority":I
    :goto_4
    sget-object v9, Lcom/fgol/platform/system/SoundBank;->sfxStreamID:[I

    sget-object v0, Lcom/fgol/platform/system/SoundBank;->sfxPool:Landroid/media/SoundPool;

    const/high16 v6, 0x3f800000    # 1.0f

    invoke-virtual/range {v0 .. v6}, Landroid/media/SoundPool;->play(IFFIIF)I

    move-result v0

    aput v0, v9, p0
```

**New:**
```smali
    .line 301
    .local v4, "priority":I
    :goto_4
    sget-object v9, Lcom/fgol/platform/system/SoundBank;->sfxStreamID:[I

    sget-object v0, Lcom/fgol/platform/system/SoundBank;->sfxPool:Landroid/media/SoundPool;

    aget v6, v9, p0

    invoke-static/range {v0 .. v6}, Lcom/fgol/reborn/RebornDisplayAudio;->playSfxSynchronized(Landroid/media/SoundPool;IFFIII)I

    move-result v0

    aput v0, v9, p0

    if-eqz v0, :goto_0
```

**Register & Verification Notes:**
- `{v0 .. v6}` = `{SoundPool, int soundId, float fVolLeft, float fVolRight, int priority, int loopCount, int prevStreamId}` — exact contiguous 7-register match, zero `.locals` change.
- When `playSfxSynchronized` returns `0` (blocked by suspended/paused lifecycle or SoundPool failure), `if-eqz v0, :goto_0` returns cleanly without falsely setting `sfxPlaying[p0] = true` or `sfxLooping[p0] = true`.

---

## Patch 2 (`P1-AUD-03`) — `smali/com/fgol/game/GameSoundManager.smali`

**Root Cause:** When `RebornDisplayAudio` destructively stops all SoundPool streams on `onPause`/`onStop`/`stopAllSfx`/`shutdownAudio`, `GameSoundManager.sfxLooping[]` and `objectTrackers[]` stayed stale, causing looping world SFX (rotors, tanks, fire, alarms) to remain permanently silent on resume.

**Fix:** Append `public static onExternalSfxStopped()V` before EOF (called via cached Method lookup from `RebornDisplayAudio.stopAllSfxLocked()`).

### 2A. Append method before EOF of `GameSoundManager.smali`

```smali
.method public static onExternalSfxStopped()V
    .locals 5

    .prologue
    sget-object v0, Lcom/fgol/game/GameSoundManager;->sfxLooping:[Z

    sget-object v1, Lcom/fgol/game/GameSoundManager;->objectTrackers:[Lcom/fgol/game/GameObj;

    sget-object v2, Lcom/fgol/game/GameSoundManager;->sfxJustTriggered:[Z

    if-eqz v0, :cond_chk_trk

    const/4 v3, 0x0

    :goto_loop
    array-length v4, v0

    if-ge v3, v4, :cond_chk_trk

    const/4 v4, 0x0

    aput-boolean v4, v0, v3

    add-int/lit8 v3, v3, 0x1

    goto :goto_loop

    :cond_chk_trk
    if-eqz v1, :cond_chk_trig

    const/4 v3, 0x0

    :goto_trk
    array-length v4, v1

    if-ge v3, v4, :cond_chk_trig

    const/4 v4, 0x0

    aput-object v4, v1, v3

    add-int/lit8 v3, v3, 0x1

    goto :goto_trk

    :cond_chk_trig
    if-eqz v2, :cond_done

    const/4 v3, 0x0

    :goto_trig
    array-length v4, v2

    if-ge v3, v4, :cond_done

    const/4 v4, 0x0

    aput-boolean v4, v2, v3

    add-int/lit8 v3, v3, 0x1

    goto :goto_trig

    :cond_done
    return-void
.end method
```

---

## Patch 3 (`P2-AUD-01` + `P1-HUD-05`) — `smali/com/fgol/game/GameScreen.smali`

### 3A. (`P2-AUD-01`) Pause menu audio pause/resume -> `RebornDisplayAudio.onPauseMenuChanged(Z)V`

#### i) `controlExecuted(...)` — Pause Open (pristine lines 3836–3846; `v2 = 1` already)
**Old:**
```smali
    .line 602
    sget-object v0, Lcom/fgol/game/GameScreen;->menuPause:Lcom/fgol/lib/gui/layout/MenuLayout;

    invoke-virtual {p0, v0, v2}, Lcom/fgol/game/GameScreen;->pushScreen(Lcom/fgol/lib/gui/layout/ScreenLayout;Z)V

    .line 603
    iput v3, p0, Lcom/fgol/game/GameScreen;->fp_pausefade:I

    .line 604
    iput-boolean v2, p0, Lcom/fgol/game/GameScreen;->pauseFadeIn:Z
```
**New:**
```smali
    .line 602
    sget-object v0, Lcom/fgol/game/GameScreen;->menuPause:Lcom/fgol/lib/gui/layout/MenuLayout;

    invoke-virtual {p0, v0, v2}, Lcom/fgol/game/GameScreen;->pushScreen(Lcom/fgol/lib/gui/layout/ScreenLayout;Z)V

    .line 603
    iput v3, p0, Lcom/fgol/game/GameScreen;->fp_pausefade:I

    .line 604
    iput-boolean v2, p0, Lcom/fgol/game/GameScreen;->pauseFadeIn:Z

    invoke-static {v2}, Lcom/fgol/reborn/RebornDisplayAudio;->onPauseMenuChanged(Z)V
```

#### ii) `open()` — Continue-Game Pause Open (pristine lines 5504–5514; `v3 = 1` already)
**Old:**
```smali
    .line 471
    sget-object v1, Lcom/fgol/game/GameScreen;->menuPause:Lcom/fgol/lib/gui/layout/MenuLayout;

    invoke-virtual {p0, v1, v3}, Lcom/fgol/game/GameScreen;->pushScreen(Lcom/fgol/lib/gui/layout/ScreenLayout;Z)V

    .line 472
    iput v2, p0, Lcom/fgol/game/GameScreen;->fp_pausefade:I

    .line 473
    iput-boolean v3, p0, Lcom/fgol/game/GameScreen;->pauseFadeIn:Z
```
**New:**
```smali
    .line 471
    sget-object v1, Lcom/fgol/game/GameScreen;->menuPause:Lcom/fgol/lib/gui/layout/MenuLayout;

    invoke-virtual {p0, v1, v3}, Lcom/fgol/game/GameScreen;->pushScreen(Lcom/fgol/lib/gui/layout/ScreenLayout;Z)V

    .line 472
    iput v2, p0, Lcom/fgol/game/GameScreen;->fp_pausefade:I

    .line 473
    iput-boolean v3, p0, Lcom/fgol/game/GameScreen;->pauseFadeIn:Z

    invoke-static {v3}, Lcom/fgol/reborn/RebornDisplayAudio;->onPauseMenuChanged(Z)V
```

#### iii) `drawDialog(fgolGraphics)` — Pause Close / Resume (pristine lines 4321–4328; `v2 = 0` already)
**Old:**
```smali
    .line 976
    const/4 v4, 0x0

    sput-object v4, Lcom/fgol/game/GameScreen;->currentDialog:Lcom/fgol/lib/gui/layout/ScreenLayout;

    .line 977
    iput-boolean v2, p0, Lcom/fgol/game/GameScreen;->pauseFadeOut:Z
```
**New:**
```smali
    .line 976
    const/4 v4, 0x0

    sput-object v4, Lcom/fgol/game/GameScreen;->currentDialog:Lcom/fgol/lib/gui/layout/ScreenLayout;

    .line 977
    iput-boolean v2, p0, Lcom/fgol/game/GameScreen;->pauseFadeOut:Z

    invoke-static {v2}, Lcom/fgol/reborn/RebornDisplayAudio;->onPauseMenuChanged(Z)V
```

#### iv) `controlExecuted(...)` — End Game Clear + `close()` Safety Clear (`v3 = 0` in `controlExecuted`)
**Old (`controlExecuted`, pristine lines 3912–3916):**
```smali
    .line 632
    sget-object v0, Lcom/fgol/game/GameScreen;->game:Lcom/fgol/game/GameLogic;

    invoke-virtual {v0}, Lcom/fgol/game/GameLogic;->notifyEndGame()V
```
**New:**
```smali
    .line 632
    invoke-static {v3}, Lcom/fgol/reborn/RebornDisplayAudio;->onPauseMenuChanged(Z)V

    sget-object v0, Lcom/fgol/game/GameScreen;->game:Lcom/fgol/game/GameLogic;

    invoke-virtual {v0}, Lcom/fgol/game/GameLogic;->notifyEndGame()V
```

**Old (`close()`, pristine lines 3795–3800):**
```smali
    .line 485
    sget-object v1, Lcom/fgol/game/FrontEnd;->instance:Lcom/fgol/game/FrontEnd;

    invoke-virtual {v1}, Lcom/fgol/game/FrontEnd;->reload()V

    .line 486
    return-void
```
**New:**
```smali
    .line 485
    const/4 v1, 0x0

    invoke-static {v1}, Lcom/fgol/reborn/RebornDisplayAudio;->onPauseMenuChanged(Z)V

    sget-object v1, Lcom/fgol/game/FrontEnd;->instance:Lcom/fgol/game/FrontEnd;

    invoke-virtual {v1}, Lcom/fgol/game/FrontEnd;->reload()V

    .line 486
    return-void
```

---

### 3B. (`P1-HUD-05`) Unscaled `cellMissionInfo` width `140` (`showMissionInfo`, pristine lines 2900–2914)

**Root Cause:** `GameScreen.getScaledX(140)` stretches `cellMissionInfo` by `1.4875x` (`208 px` + `14 px` caps = `222 px` -> `x1 = 260`) on `714x320`, overlapping `Boss.HPBar` (`x0 = 240`). Using unscaled `140` keeps `cellMissionInfo` compact (`x1 = 192`), leaving `48 px` clearance before `Boss.HPBar` and `7+ px` before `Gamepad.ToastPill`.

**Old:**
```smali
    .line 327
    sget-object v0, Lcom/fgol/game/GameScreen;->cellMissionInfo:Lcom/fgol/game/CellMissionInfo;

    iget-object v0, v0, Lcom/fgol/game/CellMissionInfo;->clipRect:Lcom/fgol/lib/gfx/ClipRect;

    const/16 v1, 0x8c

    invoke-static {v1}, Lcom/fgol/game/GameScreen;->getScaledX(I)I

    move-result v1

    int-to-short v1, v1

    iput-short v1, v0, Lcom/fgol/lib/gfx/ClipRect;->w:S
```

**New:**
```smali
    .line 327
    sget-object v0, Lcom/fgol/game/GameScreen;->cellMissionInfo:Lcom/fgol/game/CellMissionInfo;

    iget-object v0, v0, Lcom/fgol/game/CellMissionInfo;->clipRect:Lcom/fgol/lib/gfx/ClipRect;

    const/16 v1, 0x8c

    int-to-short v1, v1

    iput-short v1, v0, Lcom/fgol/lib/gfx/ClipRect;->w:S
```

---

### 3C. (`P1-HUD-05`) Shift `addWorldTextMessageFixed` base Y to `safeTop + 104` (pristine lines 3697–3707)

**Root Cause:** Vanilla `displayHeight / 4 = 80` overlaps `Boss.HPBar` (`y = 44..71`) and top-center `Gamepad.ToastPill` (`y = 74..99` when boss active). Shifting base Y to `safeTop + 104` (`0x68`) places Slot 0 at `y = 112` (drawn centered `99..125` on `714x320`, `95..121` on `480x320`), completely clear of `Boss.HPBar`, `Gamepad.ToastPill`, and `CommsBox`.

**Old:**
```smali
    .line 1175
    sget-object v0, Lcom/fgol/game/GameScreen;->fontGame:Lcom/fgol/lib/gui/BitmapFont;

    sget v1, Lcom/fgol/game/GameScreen;->displayWidth:I

    div-int/lit8 v3, v1, 0x2

    sget v1, Lcom/fgol/game/GameScreen;->displayHeight:I

    div-int/lit8 v1, v1, 0x4
```

**New:**
```smali
    .line 1175
    sget-object v0, Lcom/fgol/game/GameScreen;->fontGame:Lcom/fgol/lib/gui/BitmapFont;

    sget v1, Lcom/fgol/game/GameScreen;->displayWidth:I

    div-int/lit8 v3, v1, 0x2

    invoke-static {}, Lcom/fgol/reborn/RebornDisplayAudio;->getSafeTop()I

    move-result v1

    add-int/lit8 v1, v1, 0x68
```

---

## Patch 4 (`P2-05`) — `smali/com/fgol/game/GameLogic.smali`

**Root Cause:** Quitting via Pause -> End Game (`GameScreen.controlExecuted` -> `GameLogic.notifyEndGame()`) did not notify `CampaignBridge`, leaving stale comms/campaign run state active on return to FrontEnd.

### 4A. `notifyEndGame()V` (pristine lines 4647–4663)

**Old:**
```smali
.method public notifyEndGame()V
    .locals 1

    .prologue
    .line 338
    const-string v0, "GameDuration"

    invoke-static {v0}, Lcom/fgol/platform/system/Host;->flurryLogEndTimed(Ljava/lang/String;)V

    .line 339
    const/4 v0, 0x0

    iput v0, p0, Lcom/fgol/game/GameLogic;->gameState:I

    .line 340
    return-void
.end method
```

**New:**
```smali
.method public notifyEndGame()V
    .locals 1

    .prologue
    .line 338
    const-string v0, "GameDuration"

    invoke-static {v0}, Lcom/fgol/platform/system/Host;->flurryLogEndTimed(Ljava/lang/String;)V

    .line 339
    const/4 v0, 0x0

    iput v0, p0, Lcom/fgol/game/GameLogic;->gameState:I

    invoke-static {}, Lcom/fgol/game/CampaignBridge;->onEndGame()V

    .line 340
    return-void
.end method
```

---

## Patch 5 (`P0-06`) — `smali/com/fgol/game/ExtraLifeScreen.smali`

**Root Cause:**
1. Tapping `Save Me!` 4 times or double-tapping before pop indexes `saveMeCosts[numSaveMes]` out of bounds (`numSaveMes == 3 >= 3`), throwing `ArrayIndexOutOfBoundsException`, or double-deducts crystals when `gameState == 2` already.
2. Tapping Yes on `dialogNotEnoughCrystals` pushes dead 2012 `FrontEnd.screenIAP` (`P0-06`).

*(Additive with existing v1 `apply_reborn_hooks.py:1750-1762` `GameApp.saveOptions()` hooks — zero anchor overlap.)*

### 5A. `<init>()` — Replace dead IAP prompt string (pristine line 171)

**Old:**
```smali
    const-string v3, "Not enough crystals!\nGet more crystals?"
```
**New:**
```smali
    const-string v3, "NOT ENOUGH CRYSTALS!\nEARN CRYSTALS IN BATTLE."
```

### 5B. `controlExecuted(...)` — Guard `gameState == 2` & `numSaveMes` bounds (pristine lines 297–306)

**Old:**
```smali
    .line 153
    invoke-static {}, Lcom/fgol/game/FrontEnd;->clearTasks()V

    .line 154
    sget-object v2, Lcom/fgol/game/ExtraLifeScreen;->saveMeCosts:[I

    iget v3, p0, Lcom/fgol/game/ExtraLifeScreen;->numSaveMes:I

    aget v1, v2, v3
```
**New:**
```smali
    if-eqz v0, :cond_saveme_abort

    iget v2, v0, Lcom/fgol/game/GameLogic;->gameState:I

    const/4 v3, 0x2

    if-ne v2, v3, :cond_saveme_not_live

    return-void

    :cond_saveme_not_live
    sget-object v2, Lcom/fgol/game/ExtraLifeScreen;->saveMeCosts:[I

    iget v3, p0, Lcom/fgol/game/ExtraLifeScreen;->numSaveMes:I

    if-ltz v3, :cond_saveme_abort

    array-length v1, v2

    if-lt v3, v1, :cond_saveme_ok

    :cond_saveme_abort
    invoke-static {}, Lcom/fgol/game/GameScreen;->popExtraLifeDialog()V

    return-void

    :cond_saveme_ok
    .line 153
    invoke-static {}, Lcom/fgol/game/FrontEnd;->clearTasks()V

    .line 154
    aget v1, v2, v3
```

### 5C. `controlExecuted(...)` — Replace dead `FrontEnd.screenIAP` push (pristine lines 381–395)

**Old:**
```smali
    .line 175
    sget-object v2, Lcom/fgol/game/FrontEnd;->instance:Lcom/fgol/game/FrontEnd;

    invoke-virtual {v2}, Lcom/fgol/game/FrontEnd;->popDialog()V

    .line 176
    sget-object v2, Lcom/fgol/game/FrontEnd;->instance:Lcom/fgol/game/FrontEnd;

    sget-object v3, Lcom/fgol/game/FrontEnd;->screenIAP:Lcom/fgol/game/IAPScreen;

    invoke-virtual {v2, v3, v5}, Lcom/fgol/game/FrontEnd;->pushScreen(Lcom/fgol/lib/gui/layout/ScreenLayout;Z)V

    .line 177
    iput-boolean v5, p0, Lcom/fgol/game/ExtraLifeScreen;->autoDetectOnOpen:Z
```
**New:**
```smali
    .line 175
    sget-object v2, Lcom/fgol/game/FrontEnd;->instance:Lcom/fgol/game/FrontEnd;

    invoke-virtual {v2}, Lcom/fgol/game/FrontEnd;->popDialog()V

    invoke-static {}, Lcom/fgol/game/GameScreen;->popExtraLifeDialog()V
```

### 5D. `open()` — Bounds guard on `saveMeCosts[numSaveMes]` (pristine lines 622–631)

**Old:**
```smali
    .line 94
    iput-boolean v4, p0, Lcom/fgol/game/ExtraLifeScreen;->autoDetectOnOpen:Z

    .line 95
    sget-object v2, Lcom/fgol/game/ExtraLifeScreen;->saveMeCosts:[I

    iget v3, p0, Lcom/fgol/game/ExtraLifeScreen;->numSaveMes:I

    aget v1, v2, v3
```
**New:**
```smali
    .line 94
    iput-boolean v4, p0, Lcom/fgol/game/ExtraLifeScreen;->autoDetectOnOpen:Z

    .line 95
    sget-object v2, Lcom/fgol/game/ExtraLifeScreen;->saveMeCosts:[I

    iget v3, p0, Lcom/fgol/game/ExtraLifeScreen;->numSaveMes:I

    if-ltz v3, :cond_open_oob

    array-length v1, v2

    if-lt v3, v1, :cond_open_ok

    :cond_open_oob
    invoke-static {}, Lcom/fgol/game/GameScreen;->popExtraLifeDialog()V

    goto :goto_0

    :cond_open_ok
    aget v1, v2, v3
```

---

## Patch 6 (`P1-04`) — `smali/com/fgol/game/ObjPlayer.smali`

**Root Cause:** When Aegis Reflect or defensive shields reduce incoming damage to `0`, vanilla `inflictDamage(0)` and `inflictPointDamage(0, ...)` still ran `abductAbort()`, `resetKillChain()`, `triggerHitReact()`, sparks, and hurt SFX!

### 6A. `inflictDamage(I)V` — Early return when `p1 <= 0` (pristine lines 6568–6576)

**Old:**
```smali
.method public inflictDamage(I)V
    .locals 6
    .param p1, "fpHealthDec"    # I

    .prologue
    const/4 v1, 0x0

    .line 1724
```
**New:**
```smali
.method public inflictDamage(I)V
    .locals 6
    .param p1, "fpHealthDec"    # I

    .prologue
    if-gtz p1, :cond_inflict_pos

    return-void

    :cond_inflict_pos
    const/4 v1, 0x0

    .line 1724
```

### 6B. `inflictPointDamage(IZZZ[I)V` — Early return AFTER `scalePlayerPointDamage` returns `<= 0`

**IMPORTANT INTEGRATION NOTE:** Existing v1 `apply_reborn_hooks.py:2351-2356` already replaces `.line 1955 :cond_1 invoke-virtual {p0, p1}, ObjPlayer;->inflictDamage(I)V` to insert `RebornShipSystems;->scalePlayerPointDamage(...)` first. Update that **single** replacement in `apply_reborn_hooks.py:2351-2356` so the `if-gtz p1` guard executes **immediately after** `move-result p1` (catching BOTH raw `p1 <= 0` AND shield-mitigated `0` damage before `inflictDamage`, `triggerHitReact`, sparks, or SFX!):

**Old (pristine lines 6700–6703):**
```smali
    .line 1955
    :cond_1
    invoke-virtual {p0, p1}, Lcom/fgol/game/ObjPlayer;->inflictDamage(I)V
```
**New (replaces `apply_reborn_hooks.py:2354`):**
```smali
    .line 1955
    :cond_1
    invoke-static {p0, p1, p2, p4}, Lcom/fgol/reborn/RebornShipSystems;->scalePlayerPointDamage(Lcom/fgol/game/ObjPlayer;IZZ)I

    move-result p1

    if-gtz p1, :cond_point_dmg_pos

    return-void

    :cond_point_dmg_pos
    invoke-virtual {p0, p1}, Lcom/fgol/game/ObjPlayer;->inflictDamage(I)V
```

---

## Patch 7 (`BUG-01`) — `smali/com/fgol/game/OptionsScreen.smali`

**Root Cause:** Cold-boot `PlatformBridge.loadOptionsSafe()` calls `FrontEnd.defaultOptions()` -> `ScreenUpgrades.resetData()`, which must NEVER wipe `reborn_campaign.bin`. Campaign wipe is now decoupled from `ScreenUpgrades.resetData()` and triggered ONLY on explicit user Reset All in `OptionsScreen`.

### 7A. `controlExecuted(...)` — Call `CampaignBridge.onExplicitUserResetAll()` (pristine lines 503–516)

**Old:**
```smali
    .line 109
    :cond_2
    sget-object v0, Lcom/fgol/game/OptionsScreen;->ctrlResetAll:Lcom/fgol/lib/gui/control/GuiControl;

    if-ne p2, v0, :cond_3

    .line 110
    sget-object v0, Lcom/fgol/game/FrontEnd;->instance:Lcom/fgol/game/FrontEnd;

    invoke-virtual {v0}, Lcom/fgol/game/FrontEnd;->defaultOptions()V

    .line 112
    :cond_3
```

**New:**
```smali
    .line 109
    :cond_2
    sget-object v0, Lcom/fgol/game/OptionsScreen;->ctrlResetAll:Lcom/fgol/lib/gui/control/GuiControl;

    if-ne p2, v0, :cond_3

    .line 110
    sget-object v0, Lcom/fgol/game/FrontEnd;->instance:Lcom/fgol/game/FrontEnd;

    invoke-virtual {v0}, Lcom/fgol/game/FrontEnd;->defaultOptions()V

    invoke-static {}, Lcom/fgol/game/CampaignBridge;->onExplicitUserResetAll()V

    .line 112
    :cond_3
```
