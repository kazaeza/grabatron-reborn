# Phase 5B (`Grabatron: REBORN v3`) — Ship Mechanics Smali Delta Spec

> **Owner:** `@ship-mechanics-dev`  
> **Target Consumer:** `@reborn-integrator` (applied on top of Phase 2 `scratch\reborn\src\ships\HOOKS.md` + Phase 4B `scratch\reborn\qa\SMALI_PATCHES_SHIPS.md` against pristine `scratch\apktool_out_backup_pre_dlc\smali\com\fgol\game\*.smali`)  
> **Updated Java Sources (`classes2.dex`):**
> - `scratch\reborn\src\ships\com\fgol\game\ShipBridge.java`
> - `scratch\reborn\src\ships\com\fgol\reborn\RebornShipSystems.java`
>
> **Verification:** Every file path, line number, label, and register below is verified directly against pristine `scratch\apktool_out_backup_pre_dlc\smali\com\fgol\game\*.smali` with exact `matches == 1`. Zero `.locals` changes, zero register clobbering, zero overlap with v1/v2 hooks, 100% ART Android 16 legal.

---

## Summary of Delta Smali Changes (`v2` -> `v3`)

| # | Target `.smali` | Method | Feature / Fix | Change Type |
|---|---|---|---|---|
| 1 | `ShipStats.smali` | `updateStats()V` | Shield (Hull Plating) `+12 Max HP / pip` (`125..418 HP`) | Add `ShipBridge.getBonusMaxHpForShip(shipLevel)` before `shl-int/lit8 v2, v2, 0x10` |
| 2 | `ObjPlayer.smali` | `checkClawGrab()V` | Progressive Claw Lift Tiers (`T1..T6`, boss proxies always allowed) | Gate candidate grab via `ShipBridge.canClawLiftObj(obj)` after `canBeGrabbed()` |
| 3 | `ObjPlayer.smali` | `paint(fgolGraphics)V` | `SOLARIS-0` burnished-gold chain-link tint (`0xFFFFDC88`, 0 extra textures) | Replace `const/4 v14, -0x1` with `ShipBridge.getChainLinkTint()` |

> **Notes on Zero-Extra-Smali v3 Features:**
> - **Hangar v3 Costs, Live `PWR`, Hull HP Energy Cells, and Enhancement Labels:** Automatically refreshed inside existing `ShipBridge.afterUpgradesInit`, `onUpgradesOpen`, `onUpgradesLayoutStart`, `layoutWeaponRow`, and `styleShip6HangarLayout` hooks — ZERO new `ScreenUpgrades.smali` edits needed!
> - **Claw-Charged Tactical Capacitor, Mustax/Talonator Zero-Self-Damage Throwables, Scout `2.40s` Whip Deflect + Heavy Warhead Tier 2 Gate, Reachable Killstreak Boosts (`X4` / `14-chain`), 6-Ship Flight Signatures, and Glossy `RebornUiPanel` HUD:** 100% handled inside existing `GameLogic`, `GameScreen`, `ObjPlayer`, `ObjHuman`, `ObjInteractive`, `ObjObstacle`, and `ObjHelicopter` hooks!
> - **Touch-Clickable Boost Badges (`RebornShipSystems.handleBoostBadgeTouch(int, int)`):** Wired by `@input-physics-dev` inside `PlatformBridge`.

---

## 1. `ShipStats.smali` — Shield (Hull Plating) `+12 Max HP / pip`

### `updateStats()V` (pristine lines 477–483, `.locals 7`)
Adds `ShipBridge.getBonusMaxHpForShip(this.shipLevel)` to `v2` (base ship max HP from `cShipData[shipLevel][2]`) right before shifting left by `16` into `fpMaxHealth`.

**Pristine anchor (`matches == 1`):**
```smali
    .line 155
    aget v2, v1, v6

    shl-int/lit8 v2, v2, 0x10

    iput v2, p0, Lcom/fgol/game/ShipStats;->fpMaxHealth:I

    .line 156
    sget-object v2, Lcom/fgol/game/ShipStats;->cSpeedLevels:[I
```

**Patched:**
```smali
    .line 155
    aget v2, v1, v6

    invoke-static {v3}, Lcom/fgol/game/ShipBridge;->getBonusMaxHpForShip(I)I

    move-result v3

    add-int/2addr v2, v3

    shl-int/lit8 v2, v2, 0x10

    iput v2, p0, Lcom/fgol/game/ShipStats;->fpMaxHealth:I

    .line 156
    sget-object v2, Lcom/fgol/game/ShipStats;->cSpeedLevels:[I
```
*(Register safety: `.locals 7`, `v3` already holds `this.shipLevel` from line 463 and is immediately reloaded with `this.speedLevel` on line 487. Zero register clobbering!)*

---

## 2. `ObjPlayer.smali` — Progressive Claw Lift Tiers (`canClawLiftObj`)

### `checkClawGrab()V` (pristine lines 1052–1070, `.locals 12`)
Inserts `ShipBridge.canClawLiftObj(v3)` immediately after `:cond_3` (after `v3.canBeGrabbed()` returned `true`). If the candidate's armor tier exceeds `ShipBridge.getEffectiveClawLiftTier()`, jumps cleanly to `:cond_2` (skipping the object and triggering rate-limited metallic clang + sparks + haptic + `"ARMOR TOO HEAVY - UPGRADE CLAW"`). Boss satellite proxies (`BossBridge.isBossProxyObj(obj)`) ALWAYS return `true`.

**Pristine anchor (`matches == 1`):**
```smali
    .local v3, "obj":Lcom/fgol/game/GameObj;
    invoke-virtual {v3}, Lcom/fgol/game/GameObj;->canBeGrabbed()Z

    move-result v4

    if-nez v4, :cond_3

    .line 1389
    :cond_2
    :goto_2
    add-int/lit8 v1, v1, 0x1

    goto :goto_1

    .line 1396
    :cond_3
    if-eqz v0, :cond_4

    .line 1398
    iget v4, v3, Lcom/fgol/game/GameObj;->grabPriority:I
```

**Patched:**
```smali
    .local v3, "obj":Lcom/fgol/game/GameObj;
    invoke-virtual {v3}, Lcom/fgol/game/GameObj;->canBeGrabbed()Z

    move-result v4

    if-nez v4, :cond_3

    .line 1389
    :cond_2
    :goto_2
    add-int/lit8 v1, v1, 0x1

    goto :goto_1

    .line 1396
    :cond_3
    invoke-static {v3}, Lcom/fgol/game/ShipBridge;->canClawLiftObj(Lcom/fgol/game/GameObj;)Z

    move-result v4

    if-eqz v4, :cond_2

    if-eqz v0, :cond_4

    .line 1398
    iget v4, v3, Lcom/fgol/game/GameObj;->grabPriority:I
```
*(Register safety: `v3` is `GameObj obj` (`< 16`); `v4` is dead at `:cond_3` and immediately overwritten on line 1070. Zero overlap with v1 `HOOKS.md` `checkClawGrab` grab-radius or `onClawGrab` hooks!)*

---

## 3. `ObjPlayer.smali` — `SOLARIS-0` Burnished-Gold Chain Link Tint (`0xFFFFDC88`)

### `paint(Lcom/fgol/platform/graphics/fgolGraphics;)V` (pristine lines 8307–8318, `.locals 18`)
Harmonizes `SOLARIS-0`'s chain links 1:1 with its satin ivory/gold hull and 2-state articulated claw (`V3_VFX_AND_SPRITE_POLISH.md` §4.3A) with ZERO extra textures by replacing neutral `-1` (`0xFFFFFFFF`) with `ShipBridge.getChainLinkTint()` (`0xFFFFDC88` for `SOLARIS-0`, `-1` for ships `0..4`).

**Pristine anchor (`matches == 1`):**
```smali
    .line 439
    iput v2, v12, Lcom/fgol/game/AnimSprite;->fpScale:I

    .line 440
    const/4 v14, -0x1

    iput v14, v12, Lcom/fgol/game/AnimSprite;->tintColor:I

    .line 441
    const/4 v14, 0x0

    iput v14, v12, Lcom/fgol/game/AnimSprite;->blendMode:I
```

**Patched:**
```smali
    .line 439
    iput v2, v12, Lcom/fgol/game/AnimSprite;->fpScale:I

    .line 440
    invoke-static {}, Lcom/fgol/game/ShipBridge;->getChainLinkTint()I

    move-result v14

    iput v14, v12, Lcom/fgol/game/AnimSprite;->tintColor:I

    .line 441
    const/4 v14, 0x0

    iput v14, v12, Lcom/fgol/game/AnimSprite;->blendMode:I
```
*(Register safety: `v14 < 16` is overwritten immediately on line 8316 with `const/4 v14, 0x0`. Zero overlap with v1 `HOOKS.md` `paintCustomShipClaw` / `paintCustomShipHull` hooks!)*
