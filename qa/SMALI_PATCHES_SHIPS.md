# Phase 4B Red-Team Hardening — Ship Mechanics Smali Delta Spec

> **Owner:** `@ship-mechanics-dev`  
> **Target Consumer:** `@reborn-integrator` (applied on top of Phase 2 `scratch\reborn\src\ships\HOOKS.md` against pristine `scratch\apktool_out_backup_pre_dlc\smali\com\fgol\game\*.smali`)  
> **Updated Java Sources (`classes2.dex`):**
> - `scratch\reborn\src\ships\com\fgol\game\ShipBridge.java`
> - `scratch\reborn\src\ships\com\fgol\reborn\RebornShipSystems.java`
>
> **Verification:** Every file path, line number, label, and register below is verified directly against pristine `scratch\apktool_out_backup_pre_dlc\smali\com\fgol\game\*.smali`. Zero `.locals` changes, zero register clobbering, 100% ART Android 16 legal.

---

## Summary of Delta Smali Changes (v1 -> v2)

| # | Target `.smali` | Method | Fixes | Change Type |
|---|---|---|---|---|
| 1a | `ScreenUpgrades.smali` | `close()V` | `P0-02` | New 1-line hook (`syncScreenAmmoToActiveShip`) |
| 1b | `ScreenUpgrades.smali` | `controlExecuted(...)` (unlocked tab click) | `P2-04`, `P0-02` | New 3-line hook (update `last_ship` + `syncScreenAmmoToActiveShip`) |
| 1c | `ScreenUpgrades.smali` | `controlExecuted(...)` (ship buy) | `P2-04`, `P0-02` | New 2-line hook (update `last_ship` + `syncScreenAmmoToActiveShip`) |
| 2a | `ObjHelicopter.smali` | `startDying()V` | `P1-05` | New 1-line hook (`onHelicopterStartDying`) |
| 2b | `ObjHelicopter.smali` | `explode()V` | `P1-05` | Upgrade v1 3-arg `onEnemyDestroyed([III)V` -> 4-arg `onEnemyDestroyed([IIII)V` with `uid` |
| 3 | `ObjInteractive.smali` | `onDamageStateChanged(Z)V` | `P1-05` | Upgrade v1 3-arg `onEnemyDestroyed([III)V` -> 4-arg `onEnemyDestroyed([IIII)V` with `uid` |
| 4 | `ObjObstacle.smali` | `onDamageStateChanged(Z)V` | `P1-05` | Upgrade v1 3-arg `onEnemyDestroyed([III)V` -> 4-arg `onEnemyDestroyed([IIII)V` with `uid` |
| 5a | `ObjHuman.smali` | `inflictCollDamage(I)V` | `P1-05` | New 1-line hook (`onHumanKilled`) |
| 5b | `ObjHuman.smali` | `inflictPointDamage(IZZZ[I)V` | `P1-05` | New 1-line hook (`onHumanKilled`) |
| 5c | `ObjHuman.smali` | `processCollDamage()V` | `P1-05` | New 1-line hook (`onHumanKilled`) |

> **Note on `GameLogic.loadState()` (Coordination with `@campaign-engine-dev`):**
> `GameLogic.loadState()` already calls `RebornShipSystems.resetAll()` before `@campaign-engine-dev`'s `CampaignBridge.onLoadRunState()` restores persisted runstate via `RebornShipSystems.loadRunState(DataInputStream)` (or falls back to `RebornShipSystems.applyContinueAntiExploitFloor()` when `reborn_runstate.bin` is missing/corrupt). No new `GameLogic.smali` edits are required from `@ship-mechanics-dev` beyond keeping `HOOKS.md` Section 7b intact.

---

## 1. `ScreenUpgrades.smali` (`P0-02` Per-Ship Ammo Sync + `P2-04` `last_ship` Persistence)

### 1a. `close()V` (pristine lines 4862–4884, `.locals 2`)
Insert right after `:cond_0` (line 4877), BEFORE `sget-object v0, Lcom/fgol/game/ScreenUpgrades;->effects:Lcom/fgol/game/Effects;` (line 4878):

**Pristine anchor (`matches == 1`):**
```smali
    .line 681
    sget v0, Lcom/fgol/game/ScreenUpgrades;->last_ship:I

    sput v0, Lcom/fgol/game/ScreenUpgrades;->ship:I

    .line 683
    :cond_0
    sget-object v0, Lcom/fgol/game/ScreenUpgrades;->effects:Lcom/fgol/game/Effects;
```

**Patched:**
```smali
    .line 681
    sget v0, Lcom/fgol/game/ScreenUpgrades;->last_ship:I

    sput v0, Lcom/fgol/game/ScreenUpgrades;->ship:I

    .line 683
    :cond_0
    invoke-static {}, Lcom/fgol/game/ShipBridge;->syncScreenAmmoToActiveShip()V

    sget-object v0, Lcom/fgol/game/ScreenUpgrades;->effects:Lcom/fgol/game/Effects;
```
*(When exiting Hangar after previewing a locked ship, vanilla reverts `ship = last_ship`; this immediately restores `ScreenUpgrades.shipAmmo` to `shipAmmoByShip[last_ship]`.)*

### 1b. `controlExecuted(...)` — Unlocked Ship Tab Selected (pristine lines 5070–5078, `.locals 11`)
Insert right after `invoke-direct {p0}, Lcom/fgol/game/ScreenUpgrades;->setShipActive()V` (line 5075), BEFORE `goto :goto_2` (line 5077):

**Pristine anchor (`matches == 1`):**
```smali
    const-string v6, "Unlocked"

    invoke-static {v4, v5, v6}, Lcom/fgol/platform/system/Host;->flurryLog(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V

    .line 855
    invoke-direct {p0}, Lcom/fgol/game/ScreenUpgrades;->setShipActive()V

    goto :goto_2
```

**Patched:**
```smali
    const-string v6, "Unlocked"

    invoke-static {v4, v5, v6}, Lcom/fgol/platform/system/Host;->flurryLog(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V

    .line 855
    invoke-direct {p0}, Lcom/fgol/game/ScreenUpgrades;->setShipActive()V

    sget v4, Lcom/fgol/game/ScreenUpgrades;->ship:I

    sput v4, Lcom/fgol/game/ScreenUpgrades;->last_ship:I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->syncScreenAmmoToActiveShip()V

    goto :goto_2
```
*(Register safety: `v4` is dead after line 5072, `.locals 11`. Updates `last_ship` immediately so later previewing a locked tab reverts to the newly chosen ship instead of the old one.)*

### 1c. `controlExecuted(...)` — New Ship Purchased (pristine lines 5250–5260, `.locals 11`)
Insert right after `aput-boolean v9, v4, v5` (line 5254), BEFORE `.line 890` (line 5256):

**Pristine anchor (`matches == 1`):**
```smali
    .line 889
    sget-object v4, Lcom/fgol/game/ScreenUpgrades;->shipUnlocked:[Z

    sget v5, Lcom/fgol/game/ScreenUpgrades;->ship:I

    aput-boolean v9, v4, v5

    .line 890
    sget v4, Lcom/fgol/game/FrontEnd;->totalCrystals:I
```

**Patched:**
```smali
    .line 889
    sget-object v4, Lcom/fgol/game/ScreenUpgrades;->shipUnlocked:[Z

    sget v5, Lcom/fgol/game/ScreenUpgrades;->ship:I

    aput-boolean v9, v4, v5

    sput v5, Lcom/fgol/game/ScreenUpgrades;->last_ship:I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->syncScreenAmmoToActiveShip()V

    .line 890
    sget v4, Lcom/fgol/game/FrontEnd;->totalCrystals:I
```
*(Register safety: `v5` already holds `ScreenUpgrades.ship`; zero registers clobbered. Fixes `P2-04`: buying a ship and then tapping a locked tab before pressing Back keeps the newly purchased ship selected.)*

---

## 2. `ObjHelicopter.smali` (`P1-05` Delayed Crash Claw-Kill Attribution)

### 2a. `startDying()V` (pristine lines 2942–2957, `.locals 1`)
Insert right after `invoke-virtual {p0, v0}, Lcom/fgol/game/ObjHelicopter;->setAIState(I)V` (line 2954), BEFORE `return-void` (line 2957):

**Pristine anchor (`matches == 1`):**
```smali
.method protected startDying()V
    .locals 1

    .prologue
    .line 598
    const/4 v0, 0x1

    iput-boolean v0, p0, Lcom/fgol/game/ObjHelicopter;->dying:Z

    .line 599
    const/4 v0, 0x6

    invoke-virtual {p0, v0}, Lcom/fgol/game/ObjHelicopter;->setAIState(I)V

    .line 600
    return-void
.end method
```

**Patched:**
```smali
.method protected startDying()V
    .locals 1

    .prologue
    .line 598
    const/4 v0, 0x1

    iput-boolean v0, p0, Lcom/fgol/game/ObjHelicopter;->dying:Z

    .line 599
    const/4 v0, 0x6

    invoke-virtual {p0, v0}, Lcom/fgol/game/ObjHelicopter;->setAIState(I)V

    invoke-static {p0}, Lcom/fgol/reborn/RebornShipSystems;->onHelicopterStartDying(Lcom/fgol/game/GameObj;)V

    .line 600
    return-void
.end method
```
*(Register safety: `p0 = v1 < 16`, zero registers modified. Locks claw-kill attribution at fatal impact before the 3.0-second spiral crash!)*

### 2b. `explode()V` (pristine lines 1775–1781, `.locals 12`)
Replaces v1 `HOOKS.md` Section 9c 3-arg call with 4-arg UID-aware call right after `:cond_0` (line 1776), BEFORE `requestDelete()` (line 1777):

**Pristine anchor (`matches == 1`):**
```smali
    .line 627
    :cond_0
    invoke-virtual {p0}, Lcom/fgol/game/ObjHelicopter;->requestDelete()V

    .line 628
    return-void
.end method
```

**Patched:**
```smali
    .line 627
    :cond_0
    iget-object v1, p0, Lcom/fgol/game/ObjHelicopter;->fpPos:[I

    iget v2, p0, Lcom/fgol/game/ObjHelicopter;->objClass:I

    iget v5, p0, Lcom/fgol/game/ObjHelicopter;->subType:I

    iget v6, p0, Lcom/fgol/game/ObjHelicopter;->uid:I

    invoke-static {v1, v2, v5, v6}, Lcom/fgol/reborn/RebornShipSystems;->onEnemyDestroyed([IIII)V

    invoke-virtual {p0}, Lcom/fgol/game/ObjHelicopter;->requestDelete()V

    .line 628
    return-void
.end method
```
*(Register safety: `.locals 12`, `v1, v2, v5, v6` are all dead immediately before `requestDelete(); return-void;`.)*

---

## 3. `ObjInteractive.smali` (`P1-05` Burning Tank / Vehicle UID Attribution)

### `onDamageStateChanged(Z)V` (pristine lines 4930–4939, `.locals 10`)
Replaces v1 `HOOKS.md` Section 9a 3-arg call with 4-arg UID-aware call right after `:cond_5` (line 4931), BEFORE `requestDelete()` (line 4932):

**Pristine anchor (`matches == 1`):**
```smali
    .line 1046
    :cond_5
    invoke-virtual {p0}, Lcom/fgol/game/ObjInteractive;->requestDelete()V

    .line 1053
    .end local v1    # "points":I
    .end local v2    # "energy":I
    .end local v8    # "table":[I
    :goto_0
    return-void
```

**Patched:**
```smali
    .line 1046
    :cond_5
    iget-object v0, p0, Lcom/fgol/game/ObjInteractive;->fpPos:[I

    iget v1, p0, Lcom/fgol/game/ObjInteractive;->objClass:I

    iget v2, p0, Lcom/fgol/game/ObjInteractive;->subType:I

    iget v3, p0, Lcom/fgol/game/ObjInteractive;->uid:I

    invoke-static {v0, v1, v2, v3}, Lcom/fgol/reborn/RebornShipSystems;->onEnemyDestroyed([IIII)V

    invoke-virtual {p0}, Lcom/fgol/game/ObjInteractive;->requestDelete()V

    .line 1053
    .end local v1    # "points":I
    .end local v2    # "energy":I
    .end local v8    # "table":[I
    :goto_0
    return-void
```
*(Register safety: `.locals 10`, `v0..v3` all dead right before `requestDelete(); return-void;`.)*

---

## 4. `ObjObstacle.smali` (`P1-05` SAM Launcher / Obstacle UID Attribution)

### `onDamageStateChanged(Z)V` (pristine lines 3190–3198, `.locals 14`)
Replaces v1 `HOOKS.md` Section 9b 3-arg call with 4-arg UID-aware call right after `:cond_2` (line 3191), BEFORE `requestDelete()` (line 3192):

**Pristine anchor (`matches == 1`):**
```smali
    .line 736
    .end local v13    # "w":I
    :cond_2
    invoke-virtual {p0}, Lcom/fgol/game/ObjObstacle;->requestDelete()V

    .line 743
    .end local v10    # "rubbleType":I
    .end local v11    # "table":[I
    :goto_2
    return-void
```

**Patched:**
```smali
    .line 736
    .end local v13    # "w":I
    :cond_2
    iget-object v0, p0, Lcom/fgol/game/ObjObstacle;->fpPos:[I

    iget v1, p0, Lcom/fgol/game/ObjObstacle;->objClass:I

    iget v2, p0, Lcom/fgol/game/ObjObstacle;->subType:I

    iget v3, p0, Lcom/fgol/game/ObjObstacle;->uid:I

    invoke-static {v0, v1, v2, v3}, Lcom/fgol/reborn/RebornShipSystems;->onEnemyDestroyed([IIII)V

    invoke-virtual {p0}, Lcom/fgol/game/ObjObstacle;->requestDelete()V

    .line 743
    .end local v10    # "rubbleType":I
    .end local v11    # "table":[I
    :goto_2
    return-void
```
*(Register safety: `.locals 14`, `v0..v3` all dead right before `requestDelete(); return-void;`.)*

---

## 5. `ObjHuman.smali` (`P1-05` Xenoclaw `+4 HP` Bio-Siphon on Claw/Thrown Human Kills)

All 3 non-abduction death sites (`inflictCollDamage`, `inflictPointDamage`, `processCollDamage`) have `.locals <= 10` (`p0 <= v10 < 16`). Note that `notifyAbductKill()` (line 4595) is intentionally NOT hooked here because abduction already fires `ObjPlayer.abductPauseFinish()` -> `RebornShipSystems.onAbductionComplete(player)` (`+8 HP`).

### 5a. `inflictCollDamage(I)V` (pristine line 3725, `.locals 7`)
Insert right after `MissionManager->onAction(ILcom/fgol/game/GameObj;II)V` (line 3725), BEFORE `.line 924` (line 3727):

**Pristine anchor (`matches == 1`):**
```smali
    invoke-virtual {v0, v2, p0, v1, v3}, Lcom/fgol/game/MissionManager;->onAction(ILcom/fgol/game/GameObj;II)V

    .line 924
    sget-object v0, Lcom/fgol/game/ObjHuman;->game:Lcom/fgol/game/GameLogic;
```

**Patched:**
```smali
    invoke-virtual {v0, v2, p0, v1, v3}, Lcom/fgol/game/MissionManager;->onAction(ILcom/fgol/game/GameObj;II)V

    invoke-static {p0}, Lcom/fgol/reborn/RebornShipSystems;->onHumanKilled(Lcom/fgol/game/GameObj;)V

    .line 924
    sget-object v0, Lcom/fgol/game/ObjHuman;->game:Lcom/fgol/game/GameLogic;
```

### 5b. `inflictPointDamage(IZZZ[I)V` (pristine line 3836, `.locals 7`)
Insert right after `MissionManager->onAction(ILcom/fgol/game/GameObj;II)V` (line 3836), BEFORE `.line 946` (line 3838):

**Pristine anchor (`matches == 1`):**
```smali
    invoke-virtual {v0, v2, p0, v1, v3}, Lcom/fgol/game/MissionManager;->onAction(ILcom/fgol/game/GameObj;II)V

    .line 946
    sget-object v0, Lcom/fgol/game/ObjHuman;->game:Lcom/fgol/game/GameLogic;
```

**Patched:**
```smali
    invoke-virtual {v0, v2, p0, v1, v3}, Lcom/fgol/game/MissionManager;->onAction(ILcom/fgol/game/GameObj;II)V

    invoke-static {p0}, Lcom/fgol/reborn/RebornShipSystems;->onHumanKilled(Lcom/fgol/game/GameObj;)V

    .line 946
    sget-object v0, Lcom/fgol/game/ObjHuman;->game:Lcom/fgol/game/GameLogic;
```

### 5c. `processCollDamage()V` (pristine line 5499, `.locals 10`)
Insert right after `MissionManager->onAction(ILcom/fgol/game/GameObj;II)V` (line 5499), BEFORE `.line 859` (line 5501):

**Pristine anchor (`matches == 1`):**
```smali
    invoke-virtual {v0, v2, p0, v1, v3}, Lcom/fgol/game/MissionManager;->onAction(ILcom/fgol/game/GameObj;II)V

    .line 859
    sget-object v0, Lcom/fgol/game/ObjHuman;->game:Lcom/fgol/game/GameLogic;
```

**Patched:**
```smali
    invoke-virtual {v0, v2, p0, v1, v3}, Lcom/fgol/game/MissionManager;->onAction(ILcom/fgol/game/GameObj;II)V

    invoke-static {p0}, Lcom/fgol/reborn/RebornShipSystems;->onHumanKilled(Lcom/fgol/game/GameObj;)V

    .line 859
    sget-object v0, Lcom/fgol/game/ObjHuman;->game:Lcom/fgol/game/GameLogic;
```
