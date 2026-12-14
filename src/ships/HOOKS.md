# Ship Archetypes, Modules & Hangar — Smali Integration Hooks (Grabatron: REBORN)

> **Owner:** `@ship-mechanics-dev`  
> **Java Sources (compile into `classes2.dex` / `smali_classes2`):**
> - `scratch\reborn\src\ships\com\fgol\game\ShipBridge.java`
> - `scratch\reborn\src\ships\com\fgol\reborn\RebornShipSystems.java`
>
> **Verification Status:** Cross-compiled cleanly with ALL 13 REBORN Java files (`gfx`, `platform`, `ships`, `bosses`, `campaign`) via `javac --release 8 -Xlint:all,-options` (**0 errors, 0 warnings in `ships/`**) and `d8 --min-api 24` (**0 errors**). Every line number, label, and register below is verified directly against pristine `scratch\apktool_out_backup_pre_dlc\smali\com\fgol\game\*.smali`.
>
> **Ownership Lock (`#85`):** `ShipBridge` owns **100% of `ShipStats.smali` and `ScreenUpgrades.smali`** (zero overlap with `@campaign-engine-dev`). All `static final` 6-ship arrays are rebuilt strictly inside `<clinit>` (100% ART Android 16 legal), and all per-ship physics modifiers apply at usage sites without mutating `static final` constants.

---

## Summary of Target `.smali` Files

| File | Hooks | Notes |
|---|---|---|
| `ShipStats.smali` | `<clinit>`, `getMaxPossibleShipHealth` | Ship-owned |
| `MissileWeapon.smali` | `<clinit>` (`cNumMissiles` 5 -> 6) | Ship-owned (prevents AIOOBE on Ship #6) |
| `ScreenUpgrades.smali` | `<clinit>`, `<init>`, `open`, `layout`, `setShipActive`, `paint`, `controlExecuted`, `loadData`, `loadWeaponData`, `resetData` | Ship-owned (`#85`, zero overlap with Campaign) |
| `ObjPlayer.smali` | `initNewObj`, `paint`, `updateMovementControl`, `checkClawGrab`, `releaseGrabbedObj`, `abductPauseStart`, `abductPauseFinish`, `inflictCollDamage`, `inflictPointDamage` | Shared with `@input-physics-dev`, `@boss-ai-dev` |
| `ChainLink.smali` | `init`, `updateMovementFirstPass` | Ship-only |
| `ObjPowerUp.smali` | `initNewObj`, `paint`, `aiUpdateStateIdle` | Ship-only |
| `World.smali` | `updateObjectMovementAndCollision` | Shared with `@boss-ai-dev` |
| `GameLogic.smali` | `newGame`, `loadState`, `process`, `updateGameObjects`, `updateKillChain` | Shared with `@boss-ai-dev`, `@campaign-engine-dev` |
| `GameScreen.smali` | `process`, `paint` (world overlay + HUD overlay) | Shared with `@boss-ai-dev`, `@campaign-engine-dev`, `@input-physics-dev` |
| `ObjInteractive.smali` | `onDamageStateChanged` | Shared with `@boss-ai-dev` |
| `ObjObstacle.smali` | `onDamageStateChanged` | Shared with `@boss-ai-dev` |
| `ObjHelicopter.smali` | `explode` | Shared with `@boss-ai-dev` |

---

## 1. `ShipStats.smali` (6 Ships + Level 9 Tables + 340 HP Max)

### 1a. `static constructor <clinit>()V` (lines 199–201)
Insert right after line 199 (`sput-object v0, Lcom/fgol/game/ShipStats;->cMagnetLevels:[I`), BEFORE `return-void` (line 201):
```smali
    sput-object v0, Lcom/fgol/game/ShipStats;->cMagnetLevels:[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildShipData()[[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ShipStats;->cShipData:[[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildShipAnimSetData()[[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ShipStats;->cShipAnimSetData:[[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildSpeedLevels()[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ShipStats;->cSpeedLevels:[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildShieldLevels()[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ShipStats;->cShieldLevels:[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildMagnetLevels()[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ShipStats;->cMagnetLevels:[I

    return-void
```

### 1b. `getMaxPossibleShipHealth()I` (lines 365–385)
Replace entire method body with:
```smali
.method public static getMaxPossibleShipHealth()I
    .locals 1

    .prologue
    invoke-static {}, Lcom/fgol/game/ShipBridge;->getMaxPossibleShipHealth()I

    move-result v0

    return v0
.end method
```

---

## 1c. `MissileWeapon.smali` (6-Ship `cNumMissiles` Array — Prevents AIOOBE on `SOLARIS-0`)

### `static constructor <clinit>()V` (lines 68–70)
Insert right after line 68 (`sput-object v0, Lcom/fgol/game/MissileWeapon;->cNumMissiles:[I`), BEFORE `return-void` (line 70).
*(100% ART Android 16 legal — writes to `static final` strictly inside `<clinit>`, zero `.locals` change!)*
```smali
    sput-object v0, Lcom/fgol/game/MissileWeapon;->cNumMissiles:[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildNumMissiles()[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/MissileWeapon;->cNumMissiles:[I

    return-void
```

---

## 2. `ScreenUpgrades.smali` (6 Ships, Reborn Economy Lock, Ship #6 HD Art & Blueprint Gate)

### 2a. `static constructor <clinit>()V` (lines 853–855)
Insert right after line 853 (`sput v0, Lcom/fgol/game/ScreenUpgrades;->last_ship:I`), BEFORE `return-void` (line 855):
```smali
    sput v0, Lcom/fgol/game/ScreenUpgrades;->last_ship:I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildShipUnlocked()[Z

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->shipUnlocked:[Z

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildWeaponUnlocked()[Z

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->weaponUnlocked:[Z

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildShipUpgrades()[[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->shipUpgrades:[[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildMaxShipAmmo()[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->cMaxShipAmmo:[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildMaxEnergy()[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->cMaxEnergy:[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildMinUpgrades()[[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->cMinUpgrades:[[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildMaxUpgrades()[[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->cMaxUpgrades:[[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildShipCosts()[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->cShipCosts:[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildWeaponCosts()[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->cWeaponCosts:[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildPowerupCosts()[[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->cPowerupCosts:[[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildUpgradeCosts()[[[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->cUpgradeCosts:[[[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildShipIcons()[Ljava/lang/String;

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->strShipIcons:[Ljava/lang/String;

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildWeaponNames()[Ljava/lang/String;

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->strWeaponNames:[Ljava/lang/String;

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildShipNames()[Ljava/lang/String;

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->strShipNames:[Ljava/lang/String;

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildShipDescriptions()[Ljava/lang/String;

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->strShipDescritions:[Ljava/lang/String;

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildSectionTitles()[Ljava/lang/String;

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->strTitles:[Ljava/lang/String;

    return-void
```

### 2b. `constructor <init>()V` (6-Ship Tabs + Custom `Ship6TabImage` + Hide Dead IAP)
- Line 1216: `const/4 v0, 0x5` -> `const/4 v0, 0x6` (`ctrlShips = new GuiControl[6]`)
- Line 1223: `const/4 v0, 0x5` -> `const/4 v0, 0x6` (`ctrlShipsImg = new MenuImage[6]`)
- Line 1308: `const/4 v1, 0x5` -> `const/4 v1, 0x6` (`setRow(1, 6, 2)`)
- Right after line 3388 (`invoke-virtual {v0}, Lcom/fgol/lib/gui/layout/CellLayout;->layout()V`), before `return-void` (line 3391):
```smali
    invoke-static {p0}, Lcom/fgol/game/ShipBridge;->afterUpgradesInit(Lcom/fgol/game/ScreenUpgrades;)V
```

### 2c. `open()V` (line 7461) — Enforce Reborn Costs & Kill Weekend 50% Discount Bypass
Insert right after `:goto_1` (line 7461), before line 7462 (`sget v0, ScreenUpgrades->ship`):
```smali
    :goto_1
    invoke-static {p0}, Lcom/fgol/game/ShipBridge;->onUpgradesOpen(Lcom/fgol/game/ScreenUpgrades;)V
```

### 2d. `layout()V` (3 hooks: start, weapon row, end)
1. At entry right after `.prologue` (line 5862), before line 5864:
```smali
    .prologue
    invoke-static {p0}, Lcom/fgol/game/ShipBridge;->onUpgradesLayoutStart(Lcom/fgol/game/ScreenUpgrades;)V
```
2. Replace vanilla `eSectionWeapons` branch body (lines 6610–6740, inside `if-ne v4, v6, :cond_19`) with:
```smali
    sget v6, Lcom/fgol/game/ScreenUpgrades;->eSectionWeapons:I

    if-ne v4, v6, :cond_19

    invoke-static {p0, v4, v5}, Lcom/fgol/game/ShipBridge;->layoutWeaponRow(Lcom/fgol/game/ScreenUpgrades;II)V

    goto :goto_12
```
*(Removes `$0.99 Purchase` cleanly and renders real crystal Tactical Module unlock / tiered `+1 CHARGE` ammo row!)*
3. Right before `return-void` (line 7361, alongside `@input-physics-dev`'s `PlatformBridge.afterScreenUpgradesLayout(p0)`):
```smali
    invoke-static {p0}, Lcom/fgol/game/ShipBridge;->styleShip6HangarLayout(Lcom/fgol/game/ScreenUpgrades;)V
```

### 2e. `setShipActive()V` (line 4664)
Insert right before `return-void` (line 4664):
```smali
    invoke-static {p0}, Lcom/fgol/game/ShipBridge;->styleShip6HangarLayout(Lcom/fgol/game/ScreenUpgrades;)V
```

### 2f. `paint(Lcom/fgol/platform/graphics/fgolGraphics;)V` (3 edits)
1. Line 7580: `const/4 v4, 0x5` -> `const/4 v4, 0x6` (selection highlight across all 6 ship tabs).
2. Right after line 7819 (`invoke-virtual {v4, p1}, Lcom/fgol/lib/gui/layout/CellLayout;->paint(Lcom/fgol/platform/graphics/fgolGraphics;)V`, BEFORE untranslate at line 7822):
```smali
    invoke-static {p0, p1}, Lcom/fgol/game/ShipBridge;->paintShip6HangarPreview(Lcom/fgol/game/ScreenUpgrades;Lcom/fgol/platform/graphics/fgolGraphics;)V
```
3. Right after line 7985 (`invoke-super {p0, p1}, Lcom/fgol/lib/gui/layout/CellLayout;->paint(Lcom/fgol/platform/graphics/fgolGraphics;)V`, before `return-void` at line 7988):
```smali
    invoke-static {p0, p1}, Lcom/fgol/game/ShipBridge;->paintShip6HangarTab(Lcom/fgol/game/ScreenUpgrades;Lcom/fgol/platform/graphics/fgolGraphics;)V
```

### 2g. `controlExecuted(Lcom/fgol/lib/gui/layout/ScreenLayout;Lcom/fgol/lib/gui/control/GuiControl;)V` (3 edits)
1. Line 4892: `const/4 v10, 0x4` -> `const/4 v10, 0x5` (`ship < 5` maxed-out dialog check across 6 ships).
2. Right after line 4906 (`invoke-static {v8, v8, v4, v8}, SoundBank->sfxPlay(IZII)V`), before line 4909:
```smali
    invoke-static {p0, p2}, Lcom/fgol/game/ShipBridge;->interceptUpgradesControl(Lcom/fgol/game/ScreenUpgrades;Lcom/fgol/lib/gui/control/GuiControl;)Z

    move-result v4

    if-eqz v4, :cond_reborn_ctrl_continue

    return-void

    :cond_reborn_ctrl_continue
```
*(Handles Blueprint Locked dialog dismiss, blocks dead `ctrlBuy` & `screenIAP` push, and enforces `CampaignManager.isShip6BlueprintUnlocked()` before allowing Ship #6 purchase!)*
3. Replace vanilla `eSectionWeapons` click handler (lines 5631–5749, right after `if-ne v0, v4, :cond_10` at line 5628) with:
```smali
    sget v4, Lcom/fgol/game/ScreenUpgrades;->eSectionWeapons:I

    if-ne v0, v4, :cond_10

    invoke-static {p0}, Lcom/fgol/game/ShipBridge;->handleWeaponOrAmmoPurchase(Lcom/fgol/game/ScreenUpgrades;)V

    goto/16 :goto_7
```

### 2h. `loadData(Ljava/io/DataInputStream;)V` (lines 3648–3821)
Replace entire method body with:
```smali
.method public static loadData(Ljava/io/DataInputStream;)V
    .locals 2
    .param p0, "inputStream"    # Ljava/io/DataInputStream;
    .annotation system Ldalvik/annotation/Throws;
        value = {
            Ljava/io/IOException;
        }
    .end annotation

    .prologue
    sget-object v0, Lcom/fgol/game/ScreenUpgrades;->shipUpgrades:[[I

    sget-object v1, Lcom/fgol/game/ScreenUpgrades;->shipPowerups:[I

    invoke-static {p0, v0, v1}, Lcom/fgol/game/ShipBridge;->loadDataSafe(Ljava/io/DataInputStream;[[I[I)V

    return-void
.end method
```

### 2i. `loadWeaponData(Ljava/io/DataInputStream;)V` (lines 3823–3870)
Replace entire method body with:
```smali
.method public static loadWeaponData(Ljava/io/DataInputStream;)V
    .locals 1
    .param p0, "inputStream"    # Ljava/io/DataInputStream;
    .annotation system Ldalvik/annotation/Throws;
        value = {
            Ljava/io/IOException;
        }
    .end annotation

    .prologue
    invoke-static {p0}, Lcom/fgol/game/ShipBridge;->loadWeaponDataSafe(Ljava/io/DataInputStream;)I

    move-result v0

    sput v0, Lcom/fgol/game/ScreenUpgrades;->shipAmmo:I

    return-void
.end method
```

### 2j. `resetData()V` (line 4368–4371)
Insert right after `sput v4, Lcom/fgol/game/ScreenUpgrades;->shipAmmo:I` (line 4368), before `return-void` (line 4371):
```smali
    invoke-static {}, Lcom/fgol/game/ShipBridge;->onResetData()V
```

---

## 3. `ObjPlayer.smali` (Archetype Physics, Passives & Ship #6 Custom HD Flight Art)

### 3a. `initNewObj()V` (lines 7208–7247) — Attach `RebornShipSystems` & Per-Ship Claw-Out Speed
Replace lines 7208–7246 (`sget v0, ScreenUpgrades->ship` through `.end packed-switch`) with:
```smali
    .line 386
    invoke-static {p0}, Lcom/fgol/reborn/RebornShipSystems;->attachToPlayer(Lcom/fgol/game/ObjPlayer;)V

    .line 402
    return-void
.end method
```

### 3b. `paint(Lcom/fgol/platform/graphics/fgolGraphics;)V` (lines 8458 & 8552) — Custom HD `SOLARIS-0` Claw & Hull (Hiding Vanilla Ship 5!)
1. Wrap vanilla `animSpriteClaw.paint` (lines 8458–8478) by inserting right BEFORE line 8458 (`move-object/from16 v0, p0`):
```smali
    invoke-static/range {p0 .. p1}, Lcom/fgol/game/ShipBridge;->paintCustomShipClaw(Lcom/fgol/game/ObjPlayer;Lcom/fgol/platform/graphics/fgolGraphics;)Z

    move-result v14

    if-nez v14, :cond_reborn_skip_claw
```
and place `:cond_reborn_skip_claw` right AFTER line 8478 (`invoke-virtual {v14, v0, v15, v1}, AnimSprite->paint`), before `.line 460` (line 8480).
2. Insert right BEFORE line 8552 (`move-object/from16 v0, p0` before `animSprite.paint`, AFTER lines 8481–8549 have populated `animSprite.flipped/fpRot/fpScale` for `:cond_e` `sprDeathSpark`):
```smali
    invoke-static/range {p0 .. p1}, Lcom/fgol/game/ShipBridge;->paintCustomShipHull(Lcom/fgol/game/ObjPlayer;Lcom/fgol/platform/graphics/fgolGraphics;)Z

    move-result v14

    if-eqz v14, :cond_reborn_vanilla_hull

    goto :cond_e

    :cond_reborn_vanilla_hull
```
*(Verified: `.locals 19`, `p0=v19`, `p1=v20`, `v14 < 16`, `:cond_e` at line 8982 — zero `.locals` change, zero register clobbering, 100% hides vanilla Ship 5 saucer + glow when flying `SOLARIS-0`!)*

### 3c. `updateMovementControl()V` (line 12221) — Per-Ship Handling / Heavy-Carry Inertia
Insert right after `:cond_0` (line 12221), before line 12222 (`const/high16 v21, 0x10000`):
```smali
    :cond_0
    move-object/from16 v0, p0

    iget-object v0, v0, Lcom/fgol/game/ObjPlayer;->grabbedObj:Lcom/fgol/game/GameObj;

    if-eqz v0, :cond_reborn_not_carrying

    const/4 v0, 0x1

    goto :goto_reborn_inertia

    :cond_reborn_not_carrying
    const/4 v0, 0x0

    :goto_reborn_inertia
    invoke-static {v10, v0}, Lcom/fgol/reborn/RebornShipSystems;->getInertiaBlend(IZ)I

    move-result v10
```

### 3d. `checkClawGrab()V` (lines 1029 & 1152) — Per-Ship Grab Radius & Mustax `+2` Vehicle Durability
1. Insert right after line 1029 (`shr-int/lit8 v7, v7, 0x1`), before line 1031 (`const/4 v8, -0x1`):
```smali
    invoke-static {v7}, Lcom/fgol/reborn/RebornShipSystems;->getClawGrabRadius(I)I

    move-result v7
```
2. Insert right after line 1152 (`iput-object v3, p0, Lcom/fgol/game/ObjPlayer;->grabbedObj:Lcom/fgol/game/GameObj;`):
```smali
    invoke-static {v3}, Lcom/fgol/reborn/RebornShipSystems;->onClawGrab(Lcom/fgol/game/GameObj;)V
```

### 3e. `releaseGrabbedObj()V` (line 2388) — Per-Ship Throw Velocity + Talonator Crater / Claw Tracking
Insert right after line 2388 (`iput-object v0, p0, Lcom/fgol/game/ObjPlayer;->grabbedObj:Lcom/fgol/game/GameObj;`), before `:cond_0` (line 2391):
```smali
    iget-object v0, p0, Lcom/fgol/game/ObjPlayer;->lastGrabbedObj:Lcom/fgol/game/GameObj;

    invoke-static {v0}, Lcom/fgol/reborn/RebornShipSystems;->onClawRelease(Lcom/fgol/game/GameObj;)V
```

### 3f. `abductPauseStart()V` (line 953) & `abductPauseFinish()V` (line 903) — Xenoclaw 2x Abduct & `+8 HP` Leech
1. In `abductPauseStart()` replace line 953 (`const/high16 v0, 0x10000`) with:
```smali
    invoke-static {}, Lcom/fgol/reborn/RebornShipSystems;->getAbductPauseTime()I

    move-result v0
```
2. In `abductPauseFinish()`, right after line 903 (`invoke-virtual {v0}, Lcom/fgol/game/GameObj;->notifyAbductKill()V`):
```smali
    invoke-static {p0}, Lcom/fgol/reborn/RebornShipSystems;->onAbductionComplete(Lcom/fgol/game/ObjPlayer;)V
```

### 3g. `inflictCollDamage(I)V` (line 6563) & `inflictPointDamage(IZZZ[I)V` (line 6702) — Mustax `-25%` & Hornet `-30%`
1. In `inflictCollDamage(I)V`, right BEFORE line 6563 (`invoke-virtual {p0, p1}, ObjPlayer->inflictDamage(I)V`):
```smali
    invoke-static {p1}, Lcom/fgol/reborn/RebornShipSystems;->scalePlayerCollisionDamage(I)I

    move-result p1
```
2. In `inflictPointDamage(IZZZ[I)V`, right BEFORE line 6702 (`invoke-virtual {p0, p1}, ObjPlayer->inflictDamage(I)V`):
```smali
    invoke-static {p0, p1, p2, p4}, Lcom/fgol/reborn/RebornShipSystems;->scalePlayerPointDamage(Lcom/fgol/game/ObjPlayer;IZZ)I

    move-result p1
```

---

## 4. `ChainLink.smali` (Per-Ship Chain Reach & Snap Speed)

### 4a. `init(Lcom/fgol/game/ChainLink;Lcom/fgol/game/ChainLink;I)V` (line 439)
Insert right after line 439 (`sget v0, Lcom/fgol/game/ObjPlayer;->cfpLinkLength:I`), before line 441 (`iput v0, p0, ChainLink->fpFullLinkLen`):
```smali
    invoke-static {v0}, Lcom/fgol/reborn/RebornShipSystems;->getChainLinkLength(I)I

    move-result v0
```

### 4b. `updateMovementFirstPass()V` (lines 1076 & 1227)
1. Replace line 1076 (`const-wide/32 v9, 0x400000`) with:
```smali
    const/high16 v9, 0x400000

    invoke-static {v9}, Lcom/fgol/reborn/RebornShipSystems;->getChainSnapRate(I)I

    move-result v9

    int-to-long v9, v9
```
2. Insert right after `:goto_6` (line 1227), before line 1230 (`int-to-long v9, v2`):
```smali
    invoke-static {v2}, Lcom/fgol/reborn/RebornShipSystems;->getChainSnapRate(I)I

    move-result v2
```

---

## 5. `ObjPowerUp.smali` (Earned Boost Field Orbs `subType` 10 / 11 / 12)

### 5a. `initNewObj()V` (line 938)
Right after `:goto_0` (line 938), before `return-void` (line 939):
```smali
    invoke-static {p0}, Lcom/fgol/reborn/RebornShipSystems;->onPowerUpInit(Lcom/fgol/game/ObjPowerUp;)V
```

### 5b. `paint(Lcom/fgol/platform/graphics/fgolGraphics;)V` (line 1221)
Right after `.prologue` (line 1221):
```smali
    invoke-static {p0, p1}, Lcom/fgol/reborn/RebornShipSystems;->onPowerUpPaint(Lcom/fgol/game/ObjPowerUp;Lcom/fgol/platform/graphics/fgolGraphics;)Z

    move-result v0

    if-eqz v0, :cond_reborn_powerup_vanilla

    return-void

    :cond_reborn_powerup_vanilla
```

### 5c. `aiUpdateStateIdle()V` (line 642)
Right after `iput-boolean v0, p0, Lcom/fgol/game/ObjPowerUp;->collected:Z` (line 642):
```smali
    invoke-static {p0}, Lcom/fgol/reborn/RebornShipSystems;->onPowerUpCollected(Lcom/fgol/game/ObjPowerUp;)Z

    move-result v0

    if-eqz v0, :cond_reborn_collect_vanilla

    goto :goto_3

    :cond_reborn_collect_vanilla
```

---

## 6. `World.smali` (Phase Focus Time-Slow Per-Object dt Split)

### 6a. `updateObjectMovementAndCollision()V` (line 11046)
Wrap `invoke-virtual {v5}, Lcom/fgol/game/GameObj;->updateMovement()V`:
```smali
    invoke-static {v5}, Lcom/fgol/reborn/RebornShipSystems;->beginObjDt(Lcom/fgol/game/GameObj;)V

    invoke-virtual {v5}, Lcom/fgol/game/GameObj;->updateMovement()V

    invoke-static {}, Lcom/fgol/reborn/RebornShipSystems;->endObjDt()V
```

---

## 7. `GameLogic.smali` (Run Reset, Frame Tick, Time-Slow dt Split, X8 Killstreak)

### 7a. `newGame()V` (line 4542, before `return-void`)
```smali
    invoke-static {}, Lcom/fgol/reborn/RebornShipSystems;->resetAll()V

    invoke-static {}, Lcom/fgol/reborn/RebornShipSystems;->ensurePlayerWeapon()V
```

### 7b. `loadState(Ljava/io/DataInputStream;)V` (line 4196, right after `:goto_3`)
```smali
    invoke-static {}, Lcom/fgol/reborn/RebornShipSystems;->resetAll()V

    invoke-static {}, Lcom/fgol/reborn/RebornShipSystems;->ensurePlayerWeapon()V
```

### 7c. `process()V` (lines 4696 & 4726)
1. Right after line 4696 (`sput v0, Lcom/fgol/game/GameLogic;->fpInvDeltaTime:I`):
```smali
    invoke-static {p0}, Lcom/fgol/reborn/RebornShipSystems;->process(Lcom/fgol/game/GameLogic;)V
```
2. Right before line 4726 (`sget v0, Lcom/fgol/game/GameApp;->fp_deltatime:I`):
```smali
    invoke-static {}, Lcom/fgol/reborn/RebornShipSystems;->ensureDtRestored()V
```

### 7d. `updateGameObjects()V` (line 3319)
Wrap `invoke-virtual {v2}, Lcom/fgol/game/GameObj;->process()V`:
```smali
    invoke-static {v2}, Lcom/fgol/reborn/RebornShipSystems;->beginObjDt(Lcom/fgol/game/GameObj;)V

    invoke-virtual {v2}, Lcom/fgol/game/GameObj;->process()V

    invoke-static {}, Lcom/fgol/reborn/RebornShipSystems;->endObjDt()V
```

### 7e. `updateKillChain()V` (line 6483)
Right after `addWorldTextMessageFixed(...)`, before `:cond_2`:
```smali
    iget v5, p0, Lcom/fgol/game/GameLogic;->scoreMultiplier:I

    invoke-static {v5}, Lcom/fgol/reborn/RebornShipSystems;->onKillStreak(I)V
```

---

## 8. `GameScreen.smali` (HUD Sync, World Overlay, Cooldown & Boost HUD)

### 8a. `process()V` (line 5938)
Right before line 5939 (`sget-boolean v1, Lcom/fgol/game/FrontEnd;->dpad_enabled:Z`):
```smali
    invoke-static {}, Lcom/fgol/reborn/RebornShipSystems;->syncHud()V
```

### 8b. `paint(Lcom/fgol/platform/graphics/fgolGraphics;)V` — World Overlays (line 5693)
Right after `AnimSprite.resetTintColor(p1)` (after `RebornBosses.paintWorld(p1)`, before `drawGameFade`):
```smali
    invoke-static {p1}, Lcom/fgol/reborn/RebornShipSystems;->drawWorldOverlay(Lcom/fgol/platform/graphics/fgolGraphics;)V
```

### 8c. `paint(Lcom/fgol/platform/graphics/fgolGraphics;)V` — HUD Overlays (line 5736)
Right after `drawWorldText(p1)`:
```smali
    invoke-static {p1}, Lcom/fgol/reborn/RebornShipSystems;->drawHud(Lcom/fgol/platform/graphics/fgolGraphics;)V
```

---

## 9. Claw-Kill Attribution Hooks (Xenoclaw Siphon & Elite Field Drops)

### 9a. `ObjInteractive.smali` — `onDamageStateChanged(Z)V` (line 4931)
Right after `:cond_5`, before `requestDelete()`:
```smali
    iget-object v0, p0, Lcom/fgol/game/ObjInteractive;->fpPos:[I

    iget v1, p0, Lcom/fgol/game/ObjInteractive;->objClass:I

    iget v2, p0, Lcom/fgol/game/ObjInteractive;->subType:I

    invoke-static {v0, v1, v2}, Lcom/fgol/reborn/RebornShipSystems;->onEnemyDestroyed([III)V
```

### 9b. `ObjObstacle.smali` — `onDamageStateChanged(Z)V` (line 3191)
Right after `:cond_2`, before `requestDelete()`:
```smali
    iget-object v0, p0, Lcom/fgol/game/ObjObstacle;->fpPos:[I

    iget v1, p0, Lcom/fgol/game/ObjObstacle;->objClass:I

    iget v2, p0, Lcom/fgol/game/ObjObstacle;->subType:I

    invoke-static {v0, v1, v2}, Lcom/fgol/reborn/RebornShipSystems;->onEnemyDestroyed([III)V
```

### 9c. `ObjHelicopter.smali` — `explode()V` (line 1776)
Right after `:cond_0`, before `requestDelete()`:
```smali
    iget-object v1, p0, Lcom/fgol/game/ObjHelicopter;->fpPos:[I

    iget v2, p0, Lcom/fgol/game/ObjHelicopter;->objClass:I

    iget v5, p0, Lcom/fgol/game/ObjHelicopter;->subType:I

    invoke-static {v1, v2, v5}, Lcom/fgol/reborn/RebornShipSystems;->onEnemyDestroyed([III)V
```
