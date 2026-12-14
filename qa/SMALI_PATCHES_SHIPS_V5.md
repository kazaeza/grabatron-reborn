# Phase 6B (`Grabatron: REBORN v5`) — Ship Mechanics & Hangar Smali Delta Spec

> **Owner:** `@ship-mechanics-dev`  
> **Target Consumer:** `@reborn-integrator` (applied on top of Phase 2 `scratch\reborn\src\ships\HOOKS.md` + Phase 4B `scratch\reborn\qa\SMALI_PATCHES_SHIPS.md` + Phase 5B `scratch\reborn\qa\SMALI_PATCHES_SHIPS_V3.md` against pristine `scratch\apktool_out_backup_pre_dlc\smali\com\fgol\game\ScreenUpgrades.smali`)  
> **Updated Java Sources (`classes2.dex`):**
> - `scratch\reborn\src\ships\com\fgol\game\ShipBridge.java`
> - `scratch\reborn\src\ships\com\fgol\reborn\RebornShipSystems.java`
>
> **Verification:** Exact `matches == 1` against pristine `scratch\apktool_out_backup_pre_dlc\smali\com\fgol\game\ScreenUpgrades.smali`. Zero `.locals` changes, zero register clobbering, 100% ART Android 16 legal (writes to `static final` arrays strictly inside `<clinit>`).

---

## Summary of Delta Smali Changes (`v4` -> `v5`)

| # | Target `.smali` | Method | Feature | Change Type |
|---|---|---|---|---|
| 1 | `ScreenUpgrades.smali` | `<clinit>()V` | Global `REACTOR CORE` Powerup (`eSectionPowerups j=2`, max 4) | Append 4 `ShipBridge.build*` calls (`cMaxPowerups`, `strItemIcons`, `strPowerupNames`, `strItemDescs`) inside `<clinit>` before `return-void` |

> **Zero-Extra-Smali v5 Features (100% inside existing `ShipBridge` / `RebornShipSystems` hooks!):**
> - **NO edits to `ShipStats.smali`, `ChainLink.smali`, `ObjPlayer.smali`, `GameLogic.smali`, `GameScreen.smali`, or `GameOverScreen.smali`!**
> - **Pillar 1 (Kill `"REINFORCED!"` Spam):** 64-slot `(GameObj, idHash, uid)` ring buffer + `ObjInteractive.cSpawnData` durability anti-stack cap + `<= 1` `"REINFORCED!"` toast/run persisted in `reborn_runstate.bin` `RUNSTATE_VERSION = 3` (backwards-compatible with `ver == 1 || ver == 2`).
> - **Pillar 2 (Affordable Badass Ultimates):** v5 costs (`450..13,500`), `+4/+5` multi-round packs (`350..950 CR`), `1` free run-start Capacitor charge, 3-hit / max-3 Capacitor, Reactor Core `-12%/pip` Ult CD (`3.8s` floor) & `+15%/pip` Boost Duration, and all 6 buffed ground/air/boss Ultimates (`MODULE_BOSS_CAPS = {56, 68, 84, 112, 144, 184}`).
> - **Pillar 3 (High-Impact Upgrades & Milestones):** `+22 HP/Shield pip` (`getMaxPossibleShipHealth() = 458 << 16`), Speed Lv.3+ `SONIC SLIPSTREAM` + Mach ribbons, Shield Lv.2+ `HULL AUTO-REGEN` (`+4 HP/s` after `5s`) & Lv.4+ `REACTIVE AEGIS` (`12m` shockwave on `>= 18 HP` hit, `12s` CD), Magnet Lv.2+ Lift Tier `+1` & Lv.3+ `HEAVY CRATER SLAM` / Talonator `TITAN CRATER OVERDRIVE`.
> - **Pillar 4 (Fleet Mastery & Trade-In Discount):** `BASE_SHIP_COSTS = {0, 4600, 15500, 35000, 72000, 190000}`, live `applyLiveShipCosts()` in `onUpgradesOpen`/`onUpgradesLayoutStart`/`styleShip6HangarLayout`, `-15%`/`-28%` nearest-50 Trade-In, and `+2%/pip` (cap `+80%`) Fleet Mastery CR/Claw + `+3 PWR/pip`.
> - **Why `REACTOR CORE` (`j = 2`) Needs ZERO Other `ScreenUpgrades.smali` Edits:** Vanilla `ScreenUpgrades` ALREADY allocates `shipPowerups = new int[3]` (serializes all 3 ints in `saveData()`/`loadDataSafe()`), dynamically sizes `cellItems` from `strItemIcons.length` and `strItemIcons[i].length`, renders `j = 2` cleanly as `"X / 4"` + `strItemDescs[3][2]`, keeps `isTitleRow` (`0, 3, 5, 9`) intact (appending row 12 after row 9), and reuses verified vanilla icon `"symbol-energy"` from `/upgrades.is`!

---

## 1. `ScreenUpgrades.smali` — Global `REACTOR CORE` `<clinit>` Builders

### `static constructor <clinit>()V` (pristine lines 850–855)
**Order with existing `HOOKS.md` §2a:** Apply immediately AFTER the existing 16 `ShipBridge.build*` calls (ending with `sput-object v0, Lcom/fgol/game/ScreenUpgrades;->strTitles:[Ljava/lang/String;`) and immediately BEFORE `return-void`!

**Pristine anchor (`matches == 1`):**
```smali
    .line 644
    const/4 v0, -0x1

    sput v0, Lcom/fgol/game/ScreenUpgrades;->last_ship:I

    return-void
```

**Append right after existing `HOOKS.md` §2a `strTitles` block, BEFORE `return-void`:**
```smali
    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildSectionTitles()[Ljava/lang/String;

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->strTitles:[Ljava/lang/String;

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildMaxPowerups()[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->cMaxPowerups:[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildItemIcons()[[Ljava/lang/String;

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->strItemIcons:[[Ljava/lang/String;

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildPowerupNames()[Ljava/lang/String;

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->strPowerupNames:[Ljava/lang/String;

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildItemDescs()[[Ljava/lang/String;

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->strItemDescs:[[Ljava/lang/String;

    return-void
```

**Register & ART Safety:**
- Reuses `v0` (already in `.locals` of `<clinit>`). Zero `.locals` increase.
- All 4 target fields (`cMaxPowerups:[I`, `strItemIcons:[[Ljava/lang/String;`, `strPowerupNames:[Ljava/lang/String;`, `strItemDescs:[[Ljava/lang/String;`) are `public static final` in `ScreenUpgrades`, so assigning them strictly inside `ScreenUpgrades.<clinit>()` is 100% Android 16 ART legal.
- `cPowerupCosts` is already populated via `ShipBridge.buildPowerupCosts()` in `HOOKS.md` §2a and refreshed in `ShipBridge.onUpgradesOpen()`, now returning a 3-element array (`{MoreCrystals[8], Lives[2], ReactorCore[4]}`).
