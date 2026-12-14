# Grabatron: REBORN - Unified Campaign Engine, Portrait Comms UI & Clean HUD (`HOOKS.md`)

**Owner:** `@campaign-engine-dev`
**Java Sources (`scratch\reborn\src\campaign\` -> compile into `smali_classes2` alongside all `com.fgol.reborn.*` / `com.fgol.game.*Bridge` classes):**
- `com\fgol\reborn\CampaignManager.java` - Unified 6-chapter mystery campaign (*Protocol Eclipse*), atomic isolated save (`reborn_campaign.bin` + `.bak`), modest one-time Chapter bounties (`28,000 cr` total), Ship #6 (`SOLARIS-0`) Blueprint gate (Ch.6 clear ONLY - NEVER free!), and clean Sovereign Mastery Rival Rematch endgame.
- `com\fgol\reborn\CommsDialogUI.java` - Paced 2-line ASCII character portrait comms box rendering HD `portrait_*.webp` assets via `RebornGfx.drawPortrait(...)` with safe-area insets and zero allocations in `paint()`.
- `com\fgol\reborn\CampaignHud.java` - Minimalist bottom-center single-goal World Radar Strip + Pause Story Dossier + Map Screen Sector Dossier (zero left-side contract clutter, 100% `RENDER_AUDIT.md` compliant).
- `com\fgol\game\CampaignBridge.java` - Clean package-private bridge for `GameApp`, `GameScreen`, `GameOverScreen`, `MapScreen`, `MissionManager`, and `TipScreen`.

> **Ownership Boundary (Locked `#85`):** `CampaignBridge` makes **ZERO edits** to `ScreenUpgrades.smali` or `ShipStats.smali` (owned 100% by `ShipBridge` / `@ship-mechanics-dev`).

All line numbers and register bounds below are **verified directly against pristine `scratch\apktool_out_backup_pre_dlc\smali\com\fgol\game\`**.

---

## 1. `GameApp.smali`

### 1.1 `autoLoad()V` (`.locals 0`, pristine lines 76-88)
Immediately AFTER line 84 (`invoke-static {}, Lcom/fgol/game/GameApp;->loadMissions()V`) and BEFORE line 87 (`return-void`), insert:
```smali
    invoke-static {}, Lcom/fgol/game/CampaignBridge;->onAutoLoad()V
```
*(Runs right after `loadOptions()` and `loadMissions()` so one-time v5 economy sanitization sees loaded `options.bin` state cleanly.)*

### 1.2 `autoSave()V` (`.locals 0`, pristine lines 90-105)
Immediately AFTER line 101 (`invoke-static {}, Lcom/fgol/game/GameApp;->saveGame()V`) and BEFORE line 104 (`return-void`), insert:
```smali
    invoke-static {}, Lcom/fgol/game/CampaignBridge;->onAutoSave()V
```

---

## 2. `GameScreen.smali`

### 2.1 `newGame()V` (`.locals 4`, pristine lines 5247-5367)
Immediately AFTER line 5363 (`sput-boolean v3, Lcom/fgol/game/GameScreen;->isGameOverSeq:Z`) and BEFORE line 5366 (`return-void`), insert:
```smali
    invoke-static {}, Lcom/fgol/game/CampaignBridge;->onNewGame()V
```
*(ZERO automatic starter-ammo refill - strict `BALANCE_SPEC.md` compliance!)*

### 2.2 `process()V` (`.locals 6`, pristine lines 5843-6050)
Immediately AFTER line 6048 (`invoke-virtual {p0}, Lcom/fgol/game/GameScreen;->updateFlashing()V`) and BEFORE line 6050 (`goto/16 :goto_0`), insert:
```smali
    invoke-static {}, Lcom/fgol/game/CampaignBridge;->onGameProcess()V
```

### 2.3 `paint(Lcom/fgol/platform/graphics/fgolGraphics;)V` (`.locals 4`, `p1 = v5`, pristine lines 5525-5760)
Immediately AFTER line 5736 (`invoke-virtual {p0, p1}, Lcom/fgol/game/GameScreen;->drawWorldText(Lcom/fgol/platform/graphics/fgolGraphics;)V`) and BEFORE line 5739 (`:cond_6`), insert:
```smali
    invoke-static {p1}, Lcom/fgol/game/CampaignBridge;->paintHudAndComms(Lcom/fgol/platform/graphics/fgolGraphics;)V
```

### 2.4 `drawDialog(Lcom/fgol/platform/graphics/fgolGraphics;)V` (`.locals 9`, `p1 = v10`, pristine lines 4164-4313)
Immediately AFTER line 4301 (`invoke-virtual {v2, p1}, Lcom/fgol/lib/gui/layout/ScreenLayout;->paint(Lcom/fgol/platform/graphics/fgolGraphics;)V`) and BEFORE line 4304 (`:cond_5`), insert:
```smali
    invoke-static {p1}, Lcom/fgol/game/CampaignBridge;->paintPauseDossier(Lcom/fgol/platform/graphics/fgolGraphics;)V
```

---

## 3. `GameOverScreen.smali`

### 3.1 `open()V` (pristine lines 1299-1813)
Immediately AFTER line 1772 (`invoke-virtual {p0}, Lcom/fgol/game/GameOverScreen;->layout()V`) and BEFORE line 1775 (`return-void`), insert:
```smali
    invoke-static {}, Lcom/fgol/game/CampaignBridge;->onGameOver()V
```
*(Disjoint from `PlatformBridge`'s `GameApp;->saveOptions()V` before `layout()`; guarantees atomic `reborn_campaign.bin` flush on run end.)*

---

## 4. `MapScreen.smali`

### 4.1 `open()V` (`.locals 6`, pristine lines 1259-1346)
Immediately AFTER `.prologue` (line 1262, BEFORE `super.open()`), insert:
```smali
    invoke-static {}, Lcom/fgol/game/CampaignBridge;->onMapOpen()V
```
*(Applies `BALANCE_SPEC.md` Drop-Zone costs `{0, 1200, 4000, 12000, 26000}` BEFORE `super.open()` runs `layout()` so pin colors match balanced costs immediately.)*

### 4.2 `paint(Lcom/fgol/platform/graphics/fgolGraphics;)V` (`.locals 14`, `p1 = v15`, pristine lines 1348-1626)
Immediately AFTER line 1588 (`invoke-virtual {p1, v0}, Lcom/fgol/platform/graphics/fgolGraphics;->setBlendColor(I)V`) and BEFORE line 1591 (`return-void`), insert:
```smali
    invoke-static {p1}, Lcom/fgol/game/CampaignBridge;->paintMapDossier(Lcom/fgol/platform/graphics/fgolGraphics;)V
```

### 4.3 `controlExecuted(Lcom/fgol/lib/gui/layout/ScreenLayout;Lcom/fgol/lib/gui/control/GuiControl;)V` (`.locals 10`, `p0 = v10`, pristine lines 375-979)
1. **Remove dead 2012 `screenIAP` push on `dialogNotEnoughCrystals.ctrlYes` (pristine lines 631-640):**
   Replace:
   ```smali
       sget-object v3, Lcom/fgol/game/FrontEnd;->instance:Lcom/fgol/game/FrontEnd;

       invoke-virtual {v3}, Lcom/fgol/game/FrontEnd;->popDialog()V

       .line 190
       sget-object v3, Lcom/fgol/game/FrontEnd;->instance:Lcom/fgol/game/FrontEnd;

       sget-object v4, Lcom/fgol/game/FrontEnd;->screenIAP:Lcom/fgol/game/IAPScreen;

       invoke-virtual {v3, v4, v8}, Lcom/fgol/game/FrontEnd;->pushScreen(Lcom/fgol/lib/gui/layout/ScreenLayout;Z)V
   ```
   with:
   ```smali
       invoke-static {}, Lcom/fgol/game/CampaignBridge;->onMapNotEnoughCrystalsConfirm()V
   ```
2. **Replace dead `"Get more crystals?"` prompt at `:cond_5` (pristine lines 651-703):**
   Replace lines 651-703 (the `new-instance v3, Lcom/fgol/game/ConfirmScreen;` ... `invoke-virtual {v3, v4}, Lcom/fgol/game/FrontEnd;->pushDialog(...)` block immediately after `:cond_5` and before `goto :goto_2`) with:
   ```smali
       sget-object v3, Lcom/fgol/game/MapScreen;->cStartPointCost:[I

       sget v4, Lcom/fgol/game/MapScreen;->startPointId:I

       aget v3, v3, v4

       invoke-static {p0, v3}, Lcom/fgol/game/CampaignBridge;->showMapNotEnoughCrystalsDialog(Lcom/fgol/game/MapScreen;I)V
   ```

---

## 5. `MissionManager.smali`

### 5.1 `onMissionSuccess(Lcom/fgol/game/Mission;)V` (`.locals 13`, `p1 = v14`, pristine lines 6088-6122)
Immediately AFTER line 6112 (`invoke-virtual {p0, p1}, Lcom/fgol/game/MissionManager;->spawnSuccessCrystals(Lcom/fgol/game/Mission;)V`, inside the `!isSettingStartPoint` guard), insert:
```smali
    invoke-static {p1}, Lcom/fgol/game/CampaignBridge;->onVanillaMissionSuccess(Lcom/fgol/game/Mission;)V
```

### 5.2 `onAction(ILcom/fgol/game/GameObj;II)V` (`.locals 17`, `p1 = v18`, `p2 = v19`, pristine lines 5487-5520)
Immediately AFTER `:cond_0` (line 5512) and BEFORE `move-object/from16 v0, p0` (line 5513) (`v0` and `v1` are dead/immediately overwritten at lines 5513-5515; `p1`/`p2` require `move*/from16` because `.locals 17`):
```smali
    move/from16 v0, p1

    move-object/from16 v1, p2

    invoke-static {v0, v1}, Lcom/fgol/game/CampaignBridge;->onWorldAction(ILcom/fgol/game/GameObj;)V
```

---

## 6. `TipScreen.smali`

### 6.1 `updateControl()V` (pristine lines 473-507)
Replace entire method with:
```smali
.method public updateControl()V
    .locals 0

    .prologue
    invoke-static {p0}, Lcom/fgol/game/CampaignBridge;->updateTipScreen(Lcom/fgol/game/TipScreen;)V

    return-void
.end method
```

### 6.2 `controlExecuted(Lcom/fgol/lib/gui/layout/ScreenLayout;Lcom/fgol/lib/gui/control/GuiControl;)V` (pristine lines 297-376)
Replace the two vanilla `strTips.length` wrap loops (pristine lines 317-370, between `:cond_0` and `:cond_2`) with:
```smali
    invoke-static {p0}, Lcom/fgol/game/CampaignBridge;->wrapTipIndex(Lcom/fgol/game/TipScreen;)V
```
*(Keeps `:cond_0` jumping cleanly into `wrapTipIndex`, followed by `invoke-virtual {p0}, Lcom/fgol/game/TipScreen;->updateControl()V` and `return-void`.)*

---

## Exposed Cross-Module Public APIs (Verified Against `#77`, `#85`, `#87`)
- **`com.fgol.reborn.CampaignManager`:**
  - `isShip6BlueprintUnlocked()` (`boolean`) - called by `ShipBridge` in `ScreenUpgrades`
  - `resetCampaignData()` (`void`) - called by `ShipBridge` in `ScreenUpgrades.resetData()`
  - `isCampaignComplete()` (`boolean`) - called by `RebornBosses`
  - `onBossSpawned(int bossId, boolean isRematch)` - called by `RebornBosses`
  - `onBossHpThreshold(int bossId, int stage)` (`stage=1` at `<=50%` B0/1/2; `stage=2` `<=65%`, `stage=3` `<=30%` B3) - called by `RebornBosses`
  - `onBossPhaseChanged(int bossId, int phase)` - convenience alias
  - `onBossDefeated(int bossId, boolean isRematch)` / `onBossDefeated(int bossId)` - called by `RebornBosses`
