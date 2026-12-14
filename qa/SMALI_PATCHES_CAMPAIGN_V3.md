# Grabatron: REBORN v3 — Exact Verified Smali Patch Spec (`Campaign / Economy / HUD`)

**Author:** `campaign-engine-dev`  
**Target Integrator:** `@reborn-integrator` (`scratch\tools\apply_reborn_hooks.py`)  
**Base Directory Verified Against:** `scratch\apktool_out_backup_pre_dlc\smali\com\fgol\game\`  
**Conflict Audit:** **ZERO overlap** with `SMALI_PATCHES_GFX.md`, `SMALI_PATCHES_GFX_V4.md`, `SMALI_PATCHES_SLOTS_V4.md`, or `SMALI_PATCHES_SHIPS_V3.md` (all `GameScreen` & `FrontEnd` patches touch distinct methods/anchors; `GameOverScreen`, `MissionManager`, `ObjCrystal`, `MapScreen` are strictly Campaign-owned). **SUPERSEDES** Phase 4B `SMALI_PATCHES_PLATFORM.md` Patch 7A (`OptionsScreen.smali` `controlExecuted` tail) — apply Patch 6A/6B/6C below to pristine `OptionsScreen.smali` instead of Phase 4B Patch 7A!

All 16 anchors below (10 Phase 5B + 3 Phase 5C `OptionsScreen.smali` + 3 v4 `FrontEnd.smali` 3-Slot Main Menu patches) are verified `matches == 1` against pristine `apktool_out_backup_pre_dlc\` and require **ZERO `.locals` changes**.

---

## Patch 1A — `GameOverScreen.smali`: Linear Alien Rescue Bonus (`#136`)

**File:** `smali/com/fgol/game/GameOverScreen.smali`  
**Method:** `open()V` (pristine lines `1592–1677`)  
**Purpose:** Replaces quadratic `N * (N * 10)` alien crystal exploit with `CampaignBridge.computeLinearAlienBonus(N)` (`min(800, N * 40)`) and displays `N X 40` / `N X 40 (CAP)`.

### Exact Pristine Anchor (`matches == 1`)
```smali
    :cond_3
    sget-object v2, Lcom/fgol/game/GameScreen;->game:Lcom/fgol/game/GameLogic;

    iget v2, v2, Lcom/fgol/game/GameLogic;->numRescuedAliens:I

    mul-int/lit8 v0, v2, 0xa

    .line 227
    .local v0, "alien_mult":I
    iget-object v2, p0, Lcom/fgol/game/GameOverScreen;->textAliens:Lcom/fgol/lib/gui/image/TextImage;

    new-instance v3, Ljava/lang/StringBuilder;

    invoke-direct {v3}, Ljava/lang/StringBuilder;-><init>()V

    const-string v4, ""

    invoke-virtual {v3, v4}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;

    move-result-object v3

    sget-object v4, Lcom/fgol/game/GameScreen;->game:Lcom/fgol/game/GameLogic;

    iget v4, v4, Lcom/fgol/game/GameLogic;->numRescuedAliens:I

    invoke-virtual {v3, v4}, Ljava/lang/StringBuilder;->append(I)Ljava/lang/StringBuilder;

    move-result-object v3

    const-string v4, " X "

    invoke-virtual {v3, v4}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;

    move-result-object v3

    invoke-virtual {v3, v0}, Ljava/lang/StringBuilder;->append(I)Ljava/lang/StringBuilder;

    move-result-object v3

    invoke-virtual {v3}, Ljava/lang/StringBuilder;->toString()Ljava/lang/String;

    move-result-object v3

    invoke-virtual {v2, v3}, Lcom/fgol/lib/gui/image/TextImage;->setText(Ljava/lang/String;)V

    .line 228
    iget-object v2, p0, Lcom/fgol/game/GameOverScreen;->textAliensTotal:Lcom/fgol/lib/gui/image/TextImage;

    new-instance v3, Ljava/lang/StringBuilder;

    invoke-direct {v3}, Ljava/lang/StringBuilder;-><init>()V

    const-string v4, ""

    invoke-virtual {v3, v4}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;

    move-result-object v3

    sget-object v4, Lcom/fgol/game/GameScreen;->game:Lcom/fgol/game/GameLogic;

    iget v4, v4, Lcom/fgol/game/GameLogic;->numRescuedAliens:I

    mul-int/2addr v4, v0

    invoke-virtual {v3, v4}, Ljava/lang/StringBuilder;->append(I)Ljava/lang/StringBuilder;

    move-result-object v3

    invoke-virtual {v3}, Ljava/lang/StringBuilder;->toString()Ljava/lang/String;

    move-result-object v3

    invoke-virtual {v2, v3}, Lcom/fgol/lib/gui/image/TextImage;->setText(Ljava/lang/String;)V

    .line 229
    iget v2, p0, Lcom/fgol/game/GameOverScreen;->bonusTotal:I

    sget-object v3, Lcom/fgol/game/GameScreen;->game:Lcom/fgol/game/GameLogic;

    iget v3, v3, Lcom/fgol/game/GameLogic;->numRescuedAliens:I

    mul-int/2addr v3, v0

    add-int/2addr v2, v3

    iput v2, p0, Lcom/fgol/game/GameOverScreen;->bonusTotal:I
```

### Exact Replacement
```smali
    :cond_3
    sget-object v2, Lcom/fgol/game/GameScreen;->game:Lcom/fgol/game/GameLogic;

    iget v2, v2, Lcom/fgol/game/GameLogic;->numRescuedAliens:I

    invoke-static {v2}, Lcom/fgol/game/CampaignBridge;->computeLinearAlienBonus(I)I

    move-result v0

    .line 227
    .local v0, "alien_bonus":I
    iget-object v3, p0, Lcom/fgol/game/GameOverScreen;->textAliens:Lcom/fgol/lib/gui/image/TextImage;

    invoke-static {v2}, Lcom/fgol/game/CampaignBridge;->getLinearAlienBonusLabel(I)Ljava/lang/String;

    move-result-object v4

    invoke-virtual {v3, v4}, Lcom/fgol/lib/gui/image/TextImage;->setText(Ljava/lang/String;)V

    .line 228
    iget-object v2, p0, Lcom/fgol/game/GameOverScreen;->textAliensTotal:Lcom/fgol/lib/gui/image/TextImage;

    invoke-static {v0}, Ljava/lang/Integer;->toString(I)Ljava/lang/String;

    move-result-object v3

    invoke-virtual {v2, v3}, Lcom/fgol/lib/gui/image/TextImage;->setText(Ljava/lang/String;)V

    .line 229
    iget v2, p0, Lcom/fgol/game/GameOverScreen;->bonusTotal:I

    add-int/2addr v2, v0

    iput v2, p0, Lcom/fgol/game/GameOverScreen;->bonusTotal:I
```

---

## Patch 1B — `GameOverScreen.smali`: Post-Run Campaign & PWR Progress Cards (`#133` + `#136`)

**File:** `smali/com/fgol/game/GameOverScreen.smali`  
**Method:** `paint(Lcom/fgol/platform/graphics/fgolGraphics;)V` (pristine lines `1832–1837`)

### Exact Pristine Anchor (`matches == 1`)
```smali
    .line 292
    invoke-super {p0, p1}, Lcom/fgol/lib/gui/layout/CellLayout;->paint(Lcom/fgol/platform/graphics/fgolGraphics;)V

    .line 293
    return-void
.end method
```

### Exact Replacement
```smali
    .line 292
    invoke-super {p0, p1}, Lcom/fgol/lib/gui/layout/CellLayout;->paint(Lcom/fgol/platform/graphics/fgolGraphics;)V

    invoke-static {p0, p1}, Lcom/fgol/game/CampaignBridge;->paintGameOverProgressCard(Lcom/fgol/game/GameOverScreen;Lcom/fgol/platform/graphics/fgolGraphics;)V

    .line 293
    return-void
.end method
```

---

## Patch 2A — `MissionManager.smali`: Drop-Zone Sequence-Break Guard (`#136`)

**File:** `smali/com/fgol/game/MissionManager.smali`  
**Method:** `setStartPoint(I)V` (pristine lines `7367–7403`)  
**Purpose:** Prevents `setStartPoint(2/3/4)` from auto-completing Mission 13 (Power Plant) or Mission 29 (Eastern Radar) unless Ch.1 / Ch.3 were already legally cleared.

### Exact Pristine Anchor (`matches == 1`)
```smali
    const/4 v2, 0x2

    if-lt p1, v2, :cond_0

    .line 1872
    const/16 v2, 0xd

    invoke-virtual {p0, v2}, Lcom/fgol/game/MissionManager;->getMissionByEnum(I)Lcom/fgol/game/Mission;

    move-result-object v0

    .line 1874
    .local v0, "powerplantMission":Lcom/fgol/game/Mission;
    invoke-virtual {v0}, Lcom/fgol/game/Mission;->stopSuccess()V

    .line 1876
    .end local v0    # "powerplantMission":Lcom/fgol/game/Mission;
    :cond_0
    const/4 v2, 0x3

    if-lt p1, v2, :cond_1

    .line 1878
    const/16 v2, 0x1d

    invoke-virtual {p0, v2}, Lcom/fgol/game/MissionManager;->getMissionByEnum(I)Lcom/fgol/game/Mission;

    move-result-object v1

    .line 1880
    .local v1, "radarMission":Lcom/fgol/game/Mission;
    invoke-virtual {v1}, Lcom/fgol/game/Mission;->stopSuccess()V

    .line 1882
    .end local v1    # "radarMission":Lcom/fgol/game/Mission;
    :cond_1
```

### Exact Replacement
```smali
    const/4 v2, 0x2

    if-lt p1, v2, :cond_0

    const/16 v2, 0xd

    invoke-static {v2}, Lcom/fgol/game/CampaignBridge;->allowDropZoneAutoComplete(I)Z

    move-result v2

    if-eqz v2, :cond_0

    .line 1872
    const/16 v2, 0xd

    invoke-virtual {p0, v2}, Lcom/fgol/game/MissionManager;->getMissionByEnum(I)Lcom/fgol/game/Mission;

    move-result-object v0

    .line 1874
    .local v0, "powerplantMission":Lcom/fgol/game/Mission;
    invoke-virtual {v0}, Lcom/fgol/game/Mission;->stopSuccess()V

    .line 1876
    .end local v0    # "powerplantMission":Lcom/fgol/game/Mission;
    :cond_0
    const/4 v2, 0x3

    if-lt p1, v2, :cond_1

    const/16 v2, 0x1d

    invoke-static {v2}, Lcom/fgol/game/CampaignBridge;->allowDropZoneAutoComplete(I)Z

    move-result v2

    if-eqz v2, :cond_1

    .line 1878
    const/16 v2, 0x1d

    invoke-virtual {p0, v2}, Lcom/fgol/game/MissionManager;->getMissionByEnum(I)Lcom/fgol/game/Mission;

    move-result-object v1

    .line 1880
    .local v1, "radarMission":Lcom/fgol/game/Mission;
    invoke-virtual {v1}, Lcom/fgol/game/Mission;->stopSuccess()V

    .line 1882
    .end local v1    # "radarMission":Lcom/fgol/game/Mission;
    :cond_1
```

---

## Patch 2B — `MissionManager.smali`: Repeat Vanilla Mission Payout Cap `250 cr` (`#136`)

**File:** `smali/com/fgol/game/MissionManager.smali`  
**Method:** `spawnSuccessCrystals(Lcom/fgol/game/Mission;)V` (pristine lines `7411–7454`)  
**Purpose:** Delegates to `CampaignBridge.spawnMissionSuccessCrystals(m)` (full vanilla crystals on first-ever clear; capped strictly at `1x Blue = 250 cr` on repeat runs, killing the `5,000 cr/run` Mission 32/33 exploit).

### Exact Pristine Anchor (`matches == 1`)
```smali
.method public spawnSuccessCrystals(Lcom/fgol/game/Mission;)V
    .locals 6
    .param p1, "m"    # Lcom/fgol/game/Mission;

    .prologue
    .line 2114
    iget v0, p1, Lcom/fgol/game/Mission;->mSuccessCrystalType:I

    .line 2115
    .local v0, "crystalType":I
    iget v2, p1, Lcom/fgol/game/Mission;->mSuccessCrystalNum:I

    .line 2116
    .local v2, "num":I
    const/high16 v4, 0x20000

    .line 2117
    .local v4, "randomRadius":I
    sget-object v5, Lcom/fgol/game/GameLogic;->player:Lcom/fgol/game/ObjPlayer;

    iget-object v3, v5, Lcom/fgol/game/ObjPlayer;->fpPos:[I

    .line 2118
    .local v3, "playerPos":[I
    const/4 v1, 0x0

    .local v1, "i":I
    :goto_0
    if-ge v1, v2, :cond_0

    .line 2120
    const/4 v5, 0x1

    invoke-static {v3, v0, v4, v4, v5}, Lcom/fgol/game/ObjCrystal;->spawnAtSafeRandomPos([IIIIZ)Lcom/fgol/game/ObjCrystal;

    .line 2118
    add-int/lit8 v1, v1, 0x1

    goto :goto_0

    .line 2122
    :cond_0
    return-void
.end method
```

### Exact Replacement
```smali
.method public spawnSuccessCrystals(Lcom/fgol/game/Mission;)V
    .locals 0
    .param p1, "m"    # Lcom/fgol/game/Mission;

    .prologue
    invoke-static {p1}, Lcom/fgol/game/CampaignBridge;->spawnMissionSuccessCrystals(Lcom/fgol/game/Mission;)V

    return-void
.end method
```

---

## Patch 3A — `ObjCrystal.smali`: One-Time Static Black Relic Filter (`#136`)

**File:** `smali/com/fgol/game/ObjCrystal.smali`  
**Method:** `initNewObj()V` (pristine lines `1900–1909`)  
**Purpose:** Downgrades already-claimed `level1.bin` static Black Relics `(71,6)`, `(546,32)`, `(586,37)`, `(1000,35)` from Black (`3`, `1000 cr`) to Blue (`2`, `250 cr`) BEFORE scale/animation setup so visuals and reward match 1:1.

### Exact Pristine Anchor (`matches == 1`)
```smali
    .line 159
    iput v4, p0, Lcom/fgol/game/ObjCrystal;->animState:I

    .line 160
    sget-object v0, Lcom/fgol/game/ObjCrystal;->cfpSize:[I

    iget v5, p0, Lcom/fgol/game/ObjCrystal;->subType:I
```

### Exact Replacement
```smali
    .line 159
    iput v4, p0, Lcom/fgol/game/ObjCrystal;->animState:I

    invoke-static {p0}, Lcom/fgol/game/CampaignBridge;->filterCrystalSubType(Lcom/fgol/game/ObjCrystal;)I

    move-result v0

    iput v0, p0, Lcom/fgol/game/ObjCrystal;->subType:I

    .line 160
    sget-object v0, Lcom/fgol/game/ObjCrystal;->cfpSize:[I

    iget v5, p0, Lcom/fgol/game/ObjCrystal;->subType:I
```

---

## Patch 3B — `ObjCrystal.smali`: Static Black Relic Claim Tracker (`#136`)

**File:** `smali/com/fgol/game/ObjCrystal.smali`  
**Method:** `awardToPlayer()V` (pristine lines `297–307`)

### Exact Pristine Anchor (`matches == 1`)
```smali
    iget v1, p0, Lcom/fgol/game/ObjCrystal;->subType:I

    aget v2, v0, v1

    add-int/lit8 v2, v2, 0x1

    aput v2, v0, v1

    .line 407
    return-void
.end method
```

### Exact Replacement
```smali
    iget v1, p0, Lcom/fgol/game/ObjCrystal;->subType:I

    aget v2, v0, v1

    add-int/lit8 v2, v2, 0x1

    aput v2, v0, v1

    invoke-static {p0}, Lcom/fgol/game/CampaignBridge;->onCrystalAwarded(Lcom/fgol/game/ObjCrystal;)V

    .line 407
    return-void
.end method
```

---

## Patch 4 — `MapScreen.smali`: Drop-Zone Clearance Lock (`#136`)

**File:** `smali/com/fgol/game/MapScreen.smali`  
**Method:** `controlExecuted(Lcom/fgol/lib/gui/layout/ScreenLayout;Lcom/fgol/lib/gui/control/GuiControl;)V` (pristine lines `505–517`)  
**Purpose:** Checks `CampaignBridge.checkMapDropZoneEngageAllowed(this, MapScreen.startPointId)` before unlocking OR engaging a Drop Zone (pops clean ASCII `"SECTOR LOCKED"` dialog if clearance or active ship tier is below gate; zero sequence break, zero dead IAP).

### Exact Pristine Anchor (`matches == 1`)
```smali
    :cond_2
    sget-object v3, Lcom/fgol/game/MapScreen;->ctrlEngage:Lcom/fgol/lib/gui/control/GuiControl;

    if-ne p2, v3, :cond_3

    .line 169
    sget-object v3, Lcom/fgol/game/MapScreen;->startPointLocked:[Z
```

### Exact Replacement
```smali
    :cond_2
    sget-object v3, Lcom/fgol/game/MapScreen;->ctrlEngage:Lcom/fgol/lib/gui/control/GuiControl;

    if-ne p2, v3, :cond_3

    sget v4, Lcom/fgol/game/MapScreen;->startPointId:I

    invoke-static {p0, v4}, Lcom/fgol/game/CampaignBridge;->checkMapDropZoneEngageAllowed(Lcom/fgol/game/MapScreen;I)Z

    move-result v3

    if-eqz v3, :cond_3

    .line 169
    sget-object v3, Lcom/fgol/game/MapScreen;->startPointLocked:[Z
```

---

## Patch 5A — `GameScreen.smali`: Shift `addAbductText` Off `CommsBox` (`#133`)

**File:** `smali/com/fgol/game/GameScreen.smali`  
**Method:** `addAbductText(Ljava/lang/String;)V` (pristine lines `2195–2215`)

### Exact Pristine Anchor (`matches == 1`)
```smali
    sget v1, Lcom/fgol/game/GameScreen;->displayHeight:I

    mul-int/lit8 v1, v1, 0x2

    div-int/lit8 v1, v1, 0x3

    sget v4, Lcom/fgol/game/GameScreen;->numAbductText:I

    rem-int/lit8 v4, v4, 0x3

    const/16 v5, 0x10

    invoke-static {v5}, Lcom/fgol/game/GameScreen;->getScaledY(I)I

    move-result v5

    mul-int/2addr v4, v5

    add-int/2addr v4, v1
```

### Exact Replacement
```smali
    sget v4, Lcom/fgol/game/GameScreen;->numAbductText:I

    invoke-static {v4}, Lcom/fgol/game/CampaignBridge;->getAbductTextY(I)I

    move-result v4
```

---

## Patch 5B — `GameScreen.smali`: Shift `addMissionMessage` Off `CommsBox` & `WorldRadar` (`#133`)

**File:** `smali/com/fgol/game/GameScreen.smali`  
**Method:** `addMissionMessage(Ljava/lang/String;IZ)V` (pristine lines `3269–3289`)

### Exact Pristine Anchor (`matches == 1`)
```smali
    sget v1, Lcom/fgol/game/GameScreen;->displayHeight:I

    mul-int/lit8 v1, v1, 0x7

    div-int/lit8 v1, v1, 0x8

    iget v2, p0, Lcom/fgol/game/GameScreen;->numMissionText:I

    rem-int/lit8 v2, v2, 0x2

    const/16 v4, 0x10

    invoke-static {v4}, Lcom/fgol/game/GameScreen;->getScaledY(I)I

    move-result v4

    mul-int/2addr v2, v4

    add-int v4, v1, v2
```

### Exact Replacement
```smali
    iget v4, p0, Lcom/fgol/game/GameScreen;->numMissionText:I

    invoke-static {v4}, Lcom/fgol/game/CampaignBridge;->getMissionMessageY(I)I

    move-result v4
```

---

## Patch 5C — `GameScreen.smali`: Render World-Space Meridian Containment Barriers (`#135` + `#136`)

**File:** `smali/com/fgol/game/GameScreen.smali`  
**Method:** `paint(Lcom/fgol/platform/graphics/fgolGraphics;)V` (pristine lines `5667–5674`, directly alongside existing `RebornBosses.paintWorld(p1)`)

### Exact Integration Note
Immediately after `invoke-static {p1}, Lcom/fgol/reborn/RebornBosses;->paintWorld(Lcom/fgol/platform/graphics/fgolGraphics;)V` (inserted at pristine line `5671` right after `drawGameObjects(p1, 0x4, 0x9)`):
```smali
    invoke-static {p1}, Lcom/fgol/game/CampaignBridge;->paintWorldBarriers(Lcom/fgol/platform/graphics/fgolGraphics;)V
```
*(Pristine anchor before `RebornBosses.paintWorld` is `const/4 v0, 0x4` / `const/16 v1, 0x9` / `invoke-virtual {p0, p1, v0, v1}, Lcom/fgol/game/GameScreen;->drawGameObjects(Lcom/fgol/platform/graphics/fgolGraphics;II)V` -> `matches == 1`!)*

---

## Patch 6 (`LIVE-BUG-4`) — `OptionsScreen.smali`: Visible `RESET PROGRESS` Button, Native Confirm Dialog & Live Save Status Banner

> **IMPORTANT FOR `@reborn-integrator`:** Patch 6B below **SUPERSEDES** Phase 4B `SMALI_PATCHES_PLATFORM.md` Patch 7A (`OptionsScreen.smali` `controlExecuted` `ctrlResetAll` block). Apply Patches **6A, 6B, and 6C** directly to pristine `smali/com/fgol/game/OptionsScreen.smali` (and skip/remove Phase 4B Patch 7A on `OptionsScreen.smali`). Zero `.locals` changes needed.

### Patch 6A — `OptionsScreen.<init>()V`: Add Visible Crimson `RESET PROGRESS` Button to `menuButtons` (pristine lines `356–366`)

**File:** `smali/com/fgol/game/OptionsScreen.smali`  
**Method:** `<init>()V`  
**Purpose:** Replaces hidden `ctrlResetAll`'s placeholder `gfxMenuVibOn` icon with a crisp glossy crimson `RESET PROGRESS` arcade button (`ResetProgressButtonImage extends IconImage`) and adds it cleanly into `menuButtons` right before `layout()`.

#### Exact Pristine Anchor (`matches == 1`)
```smali
    .line 80
    sget-object v0, Lcom/fgol/game/OptionsScreen;->menuButtons:Lcom/fgol/lib/gui/layout/MenuLayout;

    sget-object v1, Lcom/fgol/game/OptionsScreen;->ctrlVibrate:Lcom/fgol/lib/gui/control/GuiControl;

    invoke-virtual {v0, v1}, Lcom/fgol/lib/gui/layout/MenuLayout;->addControl(Lcom/fgol/lib/gui/control/GuiContainer;)V

    .line 81
    invoke-virtual {p0}, Lcom/fgol/game/OptionsScreen;->layout()V
```

#### Exact Replacement
```smali
    .line 80
    sget-object v0, Lcom/fgol/game/OptionsScreen;->menuButtons:Lcom/fgol/lib/gui/layout/MenuLayout;

    sget-object v1, Lcom/fgol/game/OptionsScreen;->ctrlVibrate:Lcom/fgol/lib/gui/control/GuiControl;

    invoke-virtual {v0, v1}, Lcom/fgol/lib/gui/layout/MenuLayout;->addControl(Lcom/fgol/lib/gui/control/GuiContainer;)V

    invoke-static {p0}, Lcom/fgol/game/CampaignBridge;->initOptionsResetButton(Lcom/fgol/game/OptionsScreen;)V

    .line 81
    invoke-virtual {p0}, Lcom/fgol/game/OptionsScreen;->layout()V
```

---

### Patch 6B — `OptionsScreen.controlExecuted(...)V`: Native Yes/No Reset Confirmation + Instant Audio/Haptic Save (pristine lines `504–516`)

**File:** `smali/com/fgol/game/OptionsScreen.smali`  
**Method:** `controlExecuted(Lcom/fgol/lib/gui/layout/ScreenLayout;Lcom/fgol/lib/gui/control/GuiControl;)V`  
**Purpose:** Replaces the unconfirmed `ctrlResetAll -> defaultOptions()` tail (and supersedes Phase 4B Patch 7A) with `CampaignBridge.handleOptionsControl(this, control)`:
- Persists Sound/Music/Vibrate toggles to `options.bin` immediately on tap.
- Opens native `ConfirmScreen("RESET PROGRESS", "WIPE ALL SHIPS, CRYSTALS\nAND STORY PROGRESS?", ...)` when `ctrlResetAll` is tapped.
- `NO` dismisses cleanly with ZERO data lost; `YES` performs full atomic wipe (ships, crystals, best score, map drop zones, missions, campaign v3 + `.bak`, `savegame.bin`, `reborn_runstate.bin`, `options.bin.bak`) while preserving user audio/control toggles!

#### Exact Pristine Anchor (`matches == 1`)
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
    return-void
```

#### Exact Replacement
```smali
    .line 109
    :cond_2
    invoke-static {p0, p2}, Lcom/fgol/game/CampaignBridge;->handleOptionsControl(Lcom/fgol/game/OptionsScreen;Lcom/fgol/lib/gui/control/GuiControl;)V

    return-void
```
*(Verified: `:cond_3` is only referenced inside this replaced block.)*

---

### Patch 6C — `OptionsScreen.paint(...)V`: Live Auto-Save Status Pill & Reset Confirmation Flash (pristine lines `537–556`)

**File:** `smali/com/fgol/game/OptionsScreen.smali`  
**Method:** Append virtual override `paint(Lcom/fgol/platform/graphics/fgolGraphics;)V` immediately after `open()V`.  
**Purpose:** Renders a crisp zero-alloc `AUTO-SAVE ON - STAGE XX - N/6 SHIPS - XXXX CR` pill (or emerald `ALL PROGRESS WIPED - FRESH SAVE READY!` flash for 3.8s after confirmed reset) tucked cleanly below the `"OPTIONS"` header in Row 0.

#### Exact Pristine Anchor (`matches == 1`)
```smali
.method public open()V
    .locals 1

    .prologue
    .line 85
    const-string v0, "UIFlow-Options"

    invoke-static {v0}, Lcom/fgol/platform/system/Host;->flurryLog(Ljava/lang/String;)V

    .line 86
    invoke-super {p0}, Lcom/fgol/lib/gui/layout/CellLayout;->open()V

    .line 87
    iget-object v0, p0, Lcom/fgol/game/OptionsScreen;->isOptions:Lcom/fgol/lib/gfx/ImageSet;

    invoke-virtual {v0}, Lcom/fgol/lib/gfx/ImageSet;->reloadImages()V

    .line 88
    return-void
.end method
```

#### Exact Replacement
```smali
.method public open()V
    .locals 1

    .prologue
    .line 85
    const-string v0, "UIFlow-Options"

    invoke-static {v0}, Lcom/fgol/platform/system/Host;->flurryLog(Ljava/lang/String;)V

    .line 86
    invoke-super {p0}, Lcom/fgol/lib/gui/layout/CellLayout;->open()V

    .line 87
    iget-object v0, p0, Lcom/fgol/game/OptionsScreen;->isOptions:Lcom/fgol/lib/gfx/ImageSet;

    invoke-virtual {v0}, Lcom/fgol/lib/gfx/ImageSet;->reloadImages()V

    .line 88
    return-void
.end method

.method public paint(Lcom/fgol/platform/graphics/fgolGraphics;)V
    .locals 0
    .param p1, "g"    # Lcom/fgol/platform/graphics/fgolGraphics;

    .prologue
    invoke-super {p0, p1}, Lcom/fgol/lib/gui/layout/CellLayout;->paint(Lcom/fgol/platform/graphics/fgolGraphics;)V

    invoke-static {p0, p1}, Lcom/fgol/game/CampaignBridge;->paintOptionsSaveStatus(Lcom/fgol/game/OptionsScreen;Lcom/fgol/platform/graphics/fgolGraphics;)V

    return-void
.end method
```

---

## Patch 7 (`v4 3 SAVE SLOTS`) — `FrontEnd.smali`: Repurpose Dead 2012 Facebook Button into Live `SAVE SLOT N` Button & Open `SaveSlotsScreen`

> **Conflict Audit:** Zero overlap with existing `FrontEnd.smali` patches in `apply_reborn_hooks.py` (`onScreenOpen` `:cond_1/:goto_2` tail, `paintScreen` `:cond_2` tail, `process` top). All 3 anchors below match strictly once (`matches == 1`) in pristine `smali/com/fgol/game/FrontEnd.smali` with **ZERO `.locals` changes** and **ZERO label removals**.

### Patch 7A — `FrontEnd.setupMenuText()V`: Install Glossy `SAVE SLOT N` Button on `controlHiScores` (pristine lines `7185–7193`)

**File:** `smali/com/fgol/game/FrontEnd.smali`  
**Method:** `setupMenuText()V`  
**Purpose:** Immediately overrides the dead Facebook `mi2`/`dmi2` icon on `FrontEnd.controlHiScores` with `CampaignBridge.installSaveSlotsMainButton(controlHiScores)` (`SaveSlotsMainButtonImage extends IconImage`).

#### Exact Pristine Anchor (`matches == 1`)
```smali
    sget-object v0, Lcom/fgol/game/FrontEnd;->mi2:Lcom/fgol/game/MenuImage;

    :goto_1
    iput-object v0, v1, Lcom/fgol/lib/gui/control/GuiControl;->controlImage:Lcom/fgol/lib/gui/control/GuiContainer;

    .line 359
    sget-object v0, Lcom/fgol/game/FrontEnd;->controlAbout:Lcom/fgol/lib/gui/control/GuiControl;
```

#### Exact Replacement
```smali
    sget-object v0, Lcom/fgol/game/FrontEnd;->mi2:Lcom/fgol/game/MenuImage;

    :goto_1
    iput-object v0, v1, Lcom/fgol/lib/gui/control/GuiControl;->controlImage:Lcom/fgol/lib/gui/control/GuiContainer;

    invoke-static {v1}, Lcom/fgol/game/CampaignBridge;->installSaveSlotsMainButton(Lcom/fgol/lib/gui/control/GuiControl;)V

    .line 359
    sget-object v0, Lcom/fgol/game/FrontEnd;->controlAbout:Lcom/fgol/lib/gui/control/GuiControl;
```

---

### Patch 7B — `FrontEnd.onScreenOpen(ScreenLayout)V`: Preserve & Refresh `SAVE SLOT N` Badge on Returning to `menuMain` (pristine lines `4664–4672`)

**File:** `smali/com/fgol/game/FrontEnd.smali`  
**Method:** `onScreenOpen(Lcom/fgol/lib/gui/layout/ScreenLayout;)V`  
**Purpose:** Prevents vanilla `onScreenOpen(menuMain)` from overwriting `controlHiScores.controlImage` back to the dead Facebook icon, and keeps the live `SAVE SLOT 1/2/3` badge refreshed on every return from `SaveSlotsScreen`.

#### Exact Pristine Anchor (`matches == 1`)
```smali
    sget-object v0, Lcom/fgol/game/FrontEnd;->mi2:Lcom/fgol/game/MenuImage;

    :goto_0
    iput-object v0, v2, Lcom/fgol/lib/gui/control/GuiControl;->controlImage:Lcom/fgol/lib/gui/control/GuiContainer;

    .line 605
    sget-object v2, Lcom/fgol/game/FrontEnd;->controlAchievements:Lcom/fgol/lib/gui/control/GuiControl;
```

#### Exact Replacement
```smali
    sget-object v0, Lcom/fgol/game/FrontEnd;->mi2:Lcom/fgol/game/MenuImage;

    :goto_0
    iput-object v0, v2, Lcom/fgol/lib/gui/control/GuiControl;->controlImage:Lcom/fgol/lib/gui/control/GuiContainer;

    invoke-static {v2}, Lcom/fgol/game/CampaignBridge;->installSaveSlotsMainButton(Lcom/fgol/lib/gui/control/GuiControl;)V

    .line 605
    sget-object v2, Lcom/fgol/game/FrontEnd;->controlAchievements:Lcom/fgol/lib/gui/control/GuiControl;
```

---

### Patch 7C — `FrontEnd.controlExecuted(...)V`: Open `SaveSlotsScreen` Instead of Dead Facebook Login (pristine lines `1996–2007`)

**File:** `smali/com/fgol/game/FrontEnd.smali`  
**Method:** `controlExecuted(Lcom/fgol/lib/gui/layout/ScreenLayout;Lcom/fgol/lib/gui/control/GuiControl;)V`  
**Purpose:** Routes Row-3 center button (`controlHiScores`) cleanly to `CampaignBridge.openSaveSlotsScreen()`.

#### Exact Pristine Anchor (`matches == 1`)
```smali
    :cond_5
    sget-object v1, Lcom/fgol/game/FrontEnd;->controlHiScores:Lcom/fgol/lib/gui/control/GuiControl;

    if-ne p2, v1, :cond_6

    .line 719
    sget-object v0, Lcom/fgol/platform/system/Host;->instance:Lcom/fgol/platform/system/Host;

    invoke-virtual {v0}, Lcom/fgol/platform/system/Host;->showFacebookLogin()V

    goto :goto_0
```

#### Exact Replacement
```smali
    :cond_5
    sget-object v1, Lcom/fgol/game/FrontEnd;->controlHiScores:Lcom/fgol/lib/gui/control/GuiControl;

    if-ne p2, v1, :cond_6

    .line 719
    invoke-static {}, Lcom/fgol/game/CampaignBridge;->openSaveSlotsScreen()V

    goto :goto_0
```
