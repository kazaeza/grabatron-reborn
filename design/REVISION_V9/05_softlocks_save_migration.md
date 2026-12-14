# Grabatron: REBORN v9 Fresh-Eyes Revision — Lens 5: Softlocks, Sequence Breaks & Live Save Migration Audit

**Auditor:** `breaker-gameplay` (Red-Team QA Breaker)  
**Target:** `Grabatron_Reborn_v8.apk` (`verify_reborn_v8_jadx/` + `scratch/reborn/src/` + `apktool_out/res/raw/level1.bin`)  
**Scope:** All 22 campaign stages (`1A..6C`) + `APEX`, `SMASH 3X` vs Lift Tiers / Sector Hazards, Map Drop Zones, Boss Summons, Radio Dale / Shack, and live `v1..v7 -> v8` user save rescue (`~1,900–1,930 CR` behind laser barriers).  
**Severity Tally:** **3 `P0`**, **7 `P1`**, **3 `P2`** (**13 ranked findings**).

---

## 1. Live User Save Rescue Trace (`v7 -> v8` & Pre-v5 `v1..v6 -> v8`)

### 1.1 Exact State Observed in User Screenshots
- `media_1796674049505_531ffd7b.jpg` & `media_1796674050738_ef925fe3.jpg`: Player flying Starter **Scout (T1)**, `1,920–1,930 CR`, `53,925 pts`, radar showing `[ 1B: UPGRADE SCOUT TO PWR 20 ]` (a pre-v8 build where B1 required `PWR 20` and lacked the `MAX_SAFE_SCREEN_TILE_DIST = 24` wrap guard, causing B4 `tx=896`'s `LOCKED / T4 TALONATOR` wall to wrap visually onto screen near `tx ~ 425` next to B2 `tx=430`).

### 1.2 Step-by-Step Cold-Boot Load & Migration Trace in v8
1. **`GameApp.onCreate / autoLoad` (`GameApp.java:46, 143-145`)**:
   - `PlatformBridge.loadOptionsSafe()` (`PlatformBridge.java:924-968`) resolves active slot (`reborn_active_slot.dat`, defaulting to Slot 1 = `0`, `L667-713`), calls `fe.defaultOptions()` -> `ScreenUpgrades.resetData()` (`ScreenUpgrades.java:966-992`), then loads `options.bin` (with `.bak` fallback, `L952-965`).
   - `PlatformBridge.loadOptionsFromStreamStrict()` (`L1302-1400`) supports `options.bin` versions `1, 2, 3, 5, 6` cleanly. Both **v7** and **v8** use `version == 6` (`L1283, 1304`) with identical field layout (`sound..facebookLoginDone`, `ScreenUpgrades.loadData` -> `ShipBridge.loadDataSafe`, `ScreenUpgrades.loadWeaponData` -> `ShipBridge.loadWeaponDataSafe`).
   - **Data Integrity Check (`v7 -> v8`):** `FrontEnd.totalCrystals`, `bestScore`, `ScreenUpgrades.ship`, `shipUnlocked[0..5]`, `shipUpgrades[0..5][0..2]`, `shipPowerups[0..2]` (including Reactor Core `index 2`), `weaponUnlocked[0..5]`, `MapScreen.startPointLocked[0..4]`, and `MapScreen.startPointId` **ALL survive 100% intact** (`ShipBridge.java:1185-1331`).
2. **`CampaignBridge.onAutoLoad()` -> `CampaignManager.load()` (`CampaignManager.java:1381-1434`)**:
   - Reads `reborn_campaign.bin` (fallback `.bak`), `SAVE_MAGIC = 0x52424350`, `SAVE_VERSION = 4` (`L391-392`), backwards-compatible with `v1 / v2 / v3 / v4` (`L1729-1886`).
   - **v7 -> v8 (`SAVE_VERSION = 4`, `migrationApplied == true`):** `chapter`, `stageIndex`, `stageProgress`, `stageBountyClaimedMask`, `breachedBarrierMask`, `staticRelicClaimedMask`, `firstClearMissionMask`, `apexRank`, `apexTrialBossMask`, `sideQuestMask`, `daleAbductionCount`, and per-ship `shipAmmo[0..5]` load **losslessly**. `sanitizeV5EconomyOnFirstMigration()` is **SKIPPED** (`migrationApplied == true`, `L1407`).
   - **Continue Game (`reborn_runstate.bin`):** `RUNSTATE_VERSION = 2` (`L398`) reads `v1` and `v2` (`L2016, 2049`), restores `RebornShipSystems`, `RebornBosses` (`v1/v2/v3`), and `RebornNpcWorld` (`v1`), then consumes-once (`L2082`).
   - **Pre-v5 / Vanilla `options.bin` (no `reborn_campaign.bin` on Slot 1):** `loadedFromDisk == false` -> `resetStateInMemory()` -> `migrationApplied == false` -> **`ShipBridge.sanitizeV5EconomyOnFirstMigration()` FIRES** (`CampaignManager.java:1407-1424`, `ShipBridge.java:1342-1427`) — see **P1-08** below (caps `totalCrystals > 15,000 -> 5,000` and revokes `SOLARIS-0` without refund; safe for `1,930 CR` Scout saves, destructive for wealthy/corrupt saves).

### 1.3 Rescue Verdict: Is the User With `~1,930 CR` Immediately Unstuck in v8?
| User Save State on Upgrade to v8 (`~1,930 CR`) | Immediately Unstuck? | Exact v8 Code Path & Hidden Blocker Check |
| :--- | :--- | :--- |
| **Stuck at B1 (`tx=112`, Stage `1B`, Scout T1)** *(exact screenshot state)* | **YES — IMMEDIATELY** | `BARRIER_REQ_PWR[0]` dropped to **`18`** (`CampaignManager.java:86`). Buying **1 Scout stat pip (`250 CR`, `ShipBridge.java:321`)** gives `10 + 5 + 3 = 18 PWR` -> B1 opens cleanly; OR **`SMASH 3X`** (`canOverloadBarrier(0) == true`) shatters B1 at `0 CR`. 32-bit B4 visual wrap is fixed (`MAX_SAFE_SCREEN_TILE_DIST = 24`). |
| **Stuck at B2 (`tx=430`, Stage `2A`, Scout T1)** | **YES via `SMASH 3X` only** | Mustax costs `3,200 CR` (`2,700 CR` at `-15%` Trade-In) > `1,930 CR`, so Tier lock (`tier 1 < 2`) still blocks flying through B2 (`L1048`). `canOverloadBarrier(1)` (`L1096`: `tier >= 1`) returns **`true`**, so **SMASH 3X** opens B2 permanently at `0 CR`. |
| **Stuck at B3 (`tx=716`, Stage `3A`, Mustax T2)** | **YES via `SMASH 3X` only** | Hornet costs `9,500 CR` >> `1,930 CR` (Tier lock `2 < 3`). `canOverloadBarrier(2)` (`tier >= 2`) returns **`true`** -> **SMASH 3X** opens B3. *(Trap: if player skipped Mustax on Scout T1 with `PWR < 24`, `canOverloadBarrier(2)` is `false` while HUD falsely prints `OR SMASH BOOM WALL 3X` — see **P1-07**.)* |
| **Stuck at B4 (`tx=896`, Stage `4A`, Hornet T3)** | **PARTIAL — TRAP INSIDE** | Talonator costs `20,000 CR` >> `1,930 CR`. `canOverloadBarrier(3)` (`tier >= 3`) opens B4 via **SMASH 3X**, **BUT** inside Area 51 every tank (`tx >= 896`) requires **Lift Tier 4** (`ShipBridge.java:2602-2604`), locking out Hornet T3 unless `>= 2` Magnet pips (`2,400 CR`) are bought (**P1-07**). |
| **Stuck at B5 (`tx>=992, ty=16`, Stage `5B`, Talonator T4)** | **NO — HARD SOFTLOCK ON `5C`** | Xenoclaw costs `38,000 CR` >> `1,930 CR`. `SMASH 3X` breaches B5 (`tier >= 4`), **BUT** inside the Deep Vault: (1) **Vault Jammer** drains `-4 HP/s` unless `+3` Shield pips are bought (**P1-04**), AND (2) **`canClawLiftObj()`** blocks lifting ALL 6 Caged Kin (`reqTier = 5`) unless Talonator buys `>= 2` Magnet pips (`3,850 CR`) — **hard-softlocking `STAGE 5C`!** (**P0-01**). |
| **Stuck at a Future Wall (`chapter < BARRIER_REQ_CHAPTER[i]`)** | **INTENDED LOCK (OK)** | `canOverloadBarrier(i)` returns `false` (`L1088`), bounce toast prints `BARRIER_CHAPTER_LOCK_ALERTS[i]` (`L2439-2441`). |

---

## 2. Ranked Findings (`P0` / `P1` / `P2`)

### `[P0-01]` `SMASH 3X` Breach Into Deep Vault (B5) on Talonator T4 (`< 2` Magnet Pips) Hard-Softlocks `STAGE 5C: VANGUARD RESCUE`
- **Evidence:**
  - `CampaignManager.canOverloadBarrier(4)` (`reborn/src/campaign/com/fgol/reborn/CampaignManager.java:1081-1097`) permits **Talonator T4** (`tier = 4 == BARRIER_REQ_TIER[4] - 1`) to permanently breach B5 (`ty = 16, tx >= 992`) with **0 Magnet pips** and **0 CR**, and HUD actively advertises `[ 5B: PWR 116 OR SMASH VAULT SEAL 3X ]` (`L3933`).
  - Inside the Deep Vault, `level1.bin` places all **6** guaranteed `eSpawnObjAlienHostage` (`id 223`) at `(1062,23), (1077,24), (1142,25), (1021,34), (1023,34), (1009,36)` and all **19** `eSpawnObjRandomAlienHostage` (`id 235`) at `tx >= 1000, ty >= 22`.
  - `ObjPlayer.checkClawGrab()` (`verify_reborn_v8_jadx/sources/com/fgol/game/ObjPlayer.java:1157`) gates every grab on `ShipBridge.canClawLiftObj(obj)` (`reborn/src/ships/com/fgol/game/ShipBridge.java:2590-2594`): any `eObjAlienHostage` (`objClass == 33`) at `tx >= 992 && ty >= 16` requires **`reqTier = 5`**.
  - `ShipBridge.getEffectiveClawLiftTier()` (`ShipBridge.java:2507-2515`) returns **`4`** for Talonator T4 with `0` or `1` Magnet pip (only reaching `5` at `>= 2` Magnet pips = `1,500 + 2,350 = 3,850 CR`, `L338`).
- **Impact:** Any player who takes v8's advertised `SMASH 3X` route into the Deep Vault on Talonator T4 (`< 2` Magnet pips) completes `5B` (8 kills), enters `STAGE 5C`, and **cannot grab a single Caged Kin** — getting spammed with `"ARMOR TOO HEAVY - UPGRADE CLAW"` with no indication whether they need Xenoclaw (`38,000 CR`) or `2` Magnet pips.
- **Proposed Fix:**
  1. In `ShipBridge.canClawLiftObj()` (`L2590-2594`), drop Deep Vault `eObjAlienHostage` lift requirement to `reqTier = 4` once `(CampaignManager.getBreachedBarrierMask() & 16) != 0` (or unconditionally `reqTier = 4`, keeping `reqTier = 5` strictly for optional `eTypeA51ReactorVessel`), OR
  2. Require `ShipBridge.getEffectiveClawLiftTier() >= 5` inside `CampaignManager.canOverloadBarrier(BARRIER_B5_DEEP_VAULT)` and show `"NEED XENOCLAW OR TALONATOR MAGNET LV.5!"` when blocked.

### `[P0-02]` Paid Map Drop Zones 3 (`Area 51`, `8,000 CR`) & 4 (`Deep Vault`, `16,000 CR`) Trigger Frame-1 Teleport Lockout (`MAP_DROP_ZONE_REQ_PWR < BARRIER_REQ_PWR`) + Flak Spawn Bug
- **Evidence:**
  - `CampaignManager.java:86` vs `160-162`:
    - `BARRIER_REQ_PWR = { 18, 30, 52, 82, 116 }`
    - `MAP_DROP_ZONE_REQ_PWR = { 0, 18, 44, 78, 112 }`
  - `isDropZoneAllowed(3)` (`CampaignManager.java:847-849`) permits deploying to **Zone 3 (Area 51)** on `STAGE 4A` whenever `tier >= 4 && pwr >= 78` — even when `pwr` is **`78..81`** (`< 82`) and `(breachedBarrierMask & 8) == 0`!
  - `level1.bin` Zone 3 (`code 250`) places **10 of 13** spawn points inside Area 51 at `tx = 911..1116` (`(911,8), (927,14), (939,9), (961,9), (980,7), (984,10), (1000,10), (1033,7), (1066,6), (1116,8)`).
  - On **frame 1**, `processWorldBarriers()` (`CampaignManager.java:2380-2387`) sees `isBarrierLockedForCurrentShip(3) == true` (`pwr < 82`) and `px > (896<<20) - 2m && tx >= 860`, **violently teleporting the player up to 220 tiles (`3.5 km`) west to `tx = 895.8`**, slamming velocity to `-32 m/s`, and dealing `28 HP` shock!
  - Same inversion on **Zone 4 (Deep Vault, `112 < 116`)**: `level1.bin` (`code 251`) spawns at `(1110, 32)` & `(1119, 34)` (`ty > 16`) -> `processWorldBarriers()` (`L2395-2399`) teleports player upward to `ty = 15.8` (inside solid ceiling rock!) if B5 is unbreached. Worse, Zone 4's 1st spawn point `(1132, 2)` drops the player at **`ty = 2`** (surface **High-Alt Flak zone** `tileX >= 435 && tileY < 4`, `L2500`!), NOT inside the Bunker!
- **Impact:** A player who legally buys Area 51 Drop Zone (`8,000 CR`) at `PWR 78–81` is immediately ejected across the map and zapped on frame 1 of every deployment; Zone 4 players randomly spawn in surface AA Flak at `(1132, 2)`.
- **Proposed Fix:**
  1. Align `MAP_DROP_ZONE_REQ_PWR` strictly `>= BARRIER_REQ_PWR` (`{0, 18, 30, 82, 116}`), AND on legal Drop Zone deploy inside `onNewGame()` (or `MapScreen`), auto-set the corresponding `breachedBarrierMask` bit when `isDropZoneAllowed(startArea)` is true.
  2. Filter out `(1132, 2)` when choosing Zone 4 spawn points (require `ty >= 18` for `startArea == 4`), and clamp `processWorldBarriers()` repulsion to a tight `±6`-tile gate around each wall (`px` within `[bx - 6m, bx + 6m]`).

### `[P0-03]` `STAGE 6B: SKY BEACONS` Persists `stageProgress` Without Persisting `stage6BBeaconMask` — Enables Single-Beacon Bypass & HUD Desync
- **Evidence:**
  - `CampaignManager.java:448, 1653`: `stage6BBeaconMask` is transient and reset to `0` in `resetPerRunTransient()`. It is **NOT written** in `serializePayload()` (`L1909-1952`) OR `saveRunState()` (`L1958-1995`).
  - `processChapter6()` (`CampaignManager.java:2808-2823`) sets `stage6BBeaconMask |= (1 << hitBeacon)`, increments `stageProgress++`, and calls `save()` (`L2821`), persisting `stageProgress = 1` or `2` to `reborn_campaign.bin`!
  - After dying, restarting, or Pause -> Continue, `stageProgress` reloads as `1` (or `2`) while `stage6BBeaconMask` is `0`. `refreshHudCache()` (`L3777-3784`) picks the first `0`-bit (`STAGE_6B_BEACON_TILES[0] = 940`) and routes the player back to Beacon 0!
- **Impact:** Hovering over the **same Beacon 0 (`tx = 940`)** across restarts/Continues increments `stageProgress` `1 -> 2 -> 3` and clears `STAGE 6B` (`+6,500 CR`) without ever visiting Beacons 1 (`1020`) or 2 (`1085`), while legitimate players who die after Beacon 0 are misled back to an already-synced beacon.
- **Proposed Fix:**
  1. For `stageIndex == STAGE_6B`, store `stage6BBeaconMask` (3 bits `0..7`) directly inside `stageProgress` (or persist `stage6BBeaconMask` in `reborn_campaign.bin` v5), and compute `int syncedCount = Integer.bitCount(stage6BBeaconMask & 7)` for HUD (`prog/3`) and completion (`syncedCount >= 3`).

---

### `[P1-04]` Vault Jammer (`-4 HP/s`) Melts Fresh Xenoclaw T5 (`38,000 CR`) & Solaris-0 (`88,000 CR`) While HUD Lies `"UPGRADE SHIELD LV.3!"`
- **Evidence:**
  - `CampaignManager.processSectorHazards()` (`CampaignManager.java:2525-2539`) drains `4 HP/s` inside `tx >= 992 && ty >= 16` whenever `ShipBridge.getHazardResistancePerc(activeShip) < 18`, flashing `"VAULT JAMMER - UPGRADE SHIELD LV.3!"` (`L2530`).
  - `ShipBridge.getHazardResistancePerc(shipIdx)` (`ShipBridge.java:2528-2534`) returns `getStatPipsBought(shipIdx, 1) * 7` (counting ONLY pips bought *above* `MIN_UPGRADES_MIRROR[s][1]`, `L78-85`).
  - `MIN_UPGRADES_MIRROR[4][1] = 4` (Xenoclaw starts at **Shield Lv.4**), `MIN_UPGRADES_MIRROR[5][1] = 5` (Solaris-0 starts at **Shield Lv.5**). Both yield **`0` bought pips = `0%` resistance**!
- **Impact:** Players who grind `38,000 CR` for Xenoclaw T5 (or `88,000 CR` for Solaris-0) enter the Deep Vault and take continuous `-4 HP/s` Jammer drain while HUD shouts `"UPGRADE SHIELD LV.3!"` — even though their Hangar shows Shield Lv.4 / Lv.5! Actually disabling the Jammer requires **+3 Shield pips** (`Shield Lv.7 = 12,350 CR` on Xenoclaw; `Shield Lv.8 = 25,200 CR` on Solaris-0; `Shield Lv.6 = 7,450 CR` on Talonator).
- **Proposed Fix:**
  1. Compute `getHazardResistancePerc(shipIdx)` from **total Shield level** (or `baseTierRes + boughtPips * 7`, e.g. `(shipUpgradesMirror[s][1] - 1) * 6`, giving Xenoclaw Lv.4 `18%` native immunity and Talonator Lv.3 `12%` -> `+1` Shield pip = `18%`), and align the warning copy to `"VAULT JAMMER - NEED SHIELD LV.4+"`.

### `[P1-05]` `STAGE 1C` In-Run Softlock When Power Plant Buildings Are Wrecked Before `Mission 13` Starts (`numTimesAttempted == 0`)
- **Evidence:**
  - `level1.bin` places 6 Power Plant structures (`id 80..83`: 3 Cooling Towers at `(22,12),(25,12),(28,12)`, Large Hall `(13,12)`, Relay `(20,12)`, Small Hall `(32,12)`).
  - `CampaignManager.processChapter1()` (`CampaignManager.java:2642-2650`) has a P2-06 anti-softlock fallback calling `CampaignBridge.isPowerPlantClearedInWorld()` (`CampaignBridge.java:858-894`).
  - **The Bug (`CampaignBridge.java:871`):** `if (m.numTimesAttempted <= 0 || m.spawnersOfInterest == null || m.spawnersOfInterest.size() == 0) return false;`
  - If the player wrecks the Power Plant buildings while another mission is active (e.g. `Mission 11` Army Outpost right next door at `tx = 87..110`, or a Pasture mission carried west) — OR destroys them during `STAGE 1B` before `Mission 13` activates — `Mission 13` stays `numTimesAttempted == 0`. `isPowerPlantClearedInWorld()` returns `false` even when **0 of 6 structures remain alive**, stalling `STAGE 1C` until structures slowly respawn (`respawnType 18`) or the player dies/restarts!
- **Impact:** Players who rush west after breaching B1 and level the Power Plant cleanly can sit at `tx = 25` over smoking rubble with `STAGE 1C` refusing to complete.
- **Proposed Fix:**
  1. Remove the `m.numTimesAttempted <= 0` gate in `CampaignBridge.isPowerPlantClearedInWorld()` (`L871`); instead verify `m.spawnersOfInterest.size() > 0` AND at least one spawner has `s.numSpawned > 0` (proving the Power Plant actually streamed in) with total `remaining <= 0`.

### `[P1-06]` Early `SMASH 3X` Breach of B1 (`STAGE 1A`) & Early Radar Clear (`STAGE 3A/3B`) Permanently Forfeit `1,250–3,800 CR` in Stage Bounties
- **Evidence:**
  - `CampaignManager.canOverloadBarrier(0)` (`CampaignManager.java:1081-1097`) checks only `chapter >= 0` (NOT `stageIndex >= STAGE_1B`). A brand-new player on `STAGE 1A` (`0/8` Pasture targets) can fly straight west, `SMASH 3X` B1, and wreck the Power Plant (`Mission 13`).
  - `onVanillaMissionSuccess(13)` (`L3071-3075`) accepts `stageIndex <= STAGE_1C` and calls `completeChapter1()` (`L3483-3512`), paying ONLY `STAGE_BOUNTIES[2]` (`1,600 CR`) and jumping `stageIndex` straight to `STAGE_2A` (`3`) — permanently forfeiting `STAGE_1A` (`450 CR`) and `STAGE_1B` (`800 CR`) = **`1,250 CR` lost forever**!
  - Identically, in Ch.3, `onVanillaMissionSuccess(29)` (`L3077-3080`) -> `onCh3RadarCleared()` (`L3097-3110`) jumps `stageIndex` from `STAGE_3A` or `STAGE_3B` straight to `STAGE_3D`, forfeiting `STAGE_3A` (`1,600 CR`) and/or `STAGE_3B` (`2,200 CR`) = up to **`3,800 CR` lost forever** (if player flew straight to Radar `tx=835` after breaching B3 without clearing 12 Boom Town targets).
- **Impact:** Players who naturally push straight to iconic vanilla landmarks (Power Plant / Radar Dish) are silently penalized `1,250–3,800 CR` in unclaimable stage bounties and skipped tutorial beats.
- **Proposed Fix:**
  1. In `completeChapter1()` (`L3488`) and `onCh3RadarCleared()` (`L3104`), loop `for (int s = stageIndex; s <= targetStage; s++) awardStageBountyOnce(s, ...)` so skipped prerequisite stages still pay their one-time bounties (or gate `canOverloadBarrier(0)` on `stageIndex >= STAGE_1B`).

### `[P1-07]` `SMASH 3X` Hidden Friction Traps: Unliftable Area 51 Tanks on Hornet T3, Underground B5 Throw Geometry, & Lying HUD `"OR SMASH 3X"` Prompt
- **Evidence:**
  - **Hornet T3 in Area 51 (`STAGE 4B: ARMOR SMASH`):** `canOverloadBarrier(3)` lets Hornet T3 (`tier = 3`) smash B4 (`tx = 896`), but `ShipBridge.canClawLiftObj()` (`ShipBridge.java:2595-2607`) requires **`reqTier = 4`** for every Area 51 Tank (`tx >= 896` or `eTypeTankElite`), locking out Hornet T3 unless `>= 2` Magnet pips (`2,400 CR`) are bought.
  - **B5 Underground Throw Geometry (`level1.bin`):** Ground at `tx = 992..1085` is `ty = 14.5` (`1856 px`). B5 sits underground at `ty = 16` inside the narrow 2-tile vertical shaft (`tx = 999..1001`, directly beneath vanilla `eSpawnObjBlocker` `id 224` at `(1000, 15)`). Throwing surface cars down a 2-tile vertical shaft at `>= 18 m/s` past `id 224` into `ty = 16` is deeply awkward unless the player owns Talonator's Gravity Well (`2,800 CR`).
  - **Lying HUD Prompt (`CampaignManager.java:3889-3937`):** `refreshHudCache()` checks ONLY `isBarrierLockedForCurrentShip(i)` — NEVER `canOverloadBarrier(i)`! If a player skipped 2 ship tiers with low PWR (e.g., `0`-upgrade Scout `PWR 10` on `STAGE 3A`), `canOverloadBarrier(2)` returns **`false`**, yet the radar STILL screams `[ 3A: HORNET T3 OR SMASH BOOM WALL 3X ]` while throws do nothing!
- **Impact:** Players obey the HUD's `SMASH 3X` callout and either hit an immune barrier with zero feedback or breach into a sector whose signature targets cannot be lifted.
- **Proposed Fix:**
  1. In `refreshHudCache()` (`L3889-3937`), append `OR SMASH ... 3X` **only** when `canOverloadBarrier(barrierIdx)` is `true`; otherwise display the exact ship/PWR requirement.
  2. Drop Area 51 non-elite Tank lift requirement to `reqTier = 3` once cracked (`remainingHits <= 2`, matching Canyon tanks at `ShipBridge.java:2605`) and allow B5 overload impacts anywhere inside the shaft opening `tx 995..1006, ty 13..17`.

### `[P1-08]` Legacy / Corrupt `reborn_campaign.bin` Fallback Silently Slashes Crystals (`>15,000 -> 5,000 CR`) & Strips `SOLARIS-0` Without Refund
- **Evidence:**
  - `CampaignManager.load()` (`CampaignManager.java:1407-1426`): whenever `reborn_campaign.bin` and `.bak` are missing/unreadable on Slot 1 (e.g. partial crash, pre-v5 upgrade, or cloud/ADB restore of `options.bin` alone), `loadedFromDisk` is `false` -> `migrationApplied` stays `false` -> `peekSlotOptionsSummary(0)` sees `options.bin` -> calls `ShipBridge.sanitizeV5EconomyOnFirstMigration()` (`ShipBridge.java:1342-1427`).
  - `sanitizeV5EconomyOnFirstMigration()` **unconditionally**:
    - Caps `FrontEnd.totalCrystals > 15,000` down to **`5,000 CR`** (`L1402-1406`) — destroying up to 80,000+ legally farmed crystals!
    - Sets `shipUnlocked[5] = false` & `weaponUnlocked[5] = false` (`L1346-1357`) with **`0 CR` refund**!
    - Resets campaign to `STAGE 1A` (`L1401`) and deletes `savegame.bin` (`L1411`).
- **Impact:** Any pre-v5 player upgrading with `> 15,000 CR`, or any v5–v8 player whose `reborn_campaign.bin`+`.bak` is lost while `options.bin` survives, suffers silent irreversible loss of crystals and an `88,000 CR` Solaris-0 unlock.
- **Proposed Fix:**
  1. Never revoke `SOLARIS-0` or slash `totalCrystals` without checking `options.bin` version (`version < 6` only) — and if revoking a pre-REBORN free Ship #6 on legacy saves, refund or cap only when `bestScore == 0` / legacy pre-v5 signature is confirmed, never on `v6` saves with owned T4/T5 ships.

### `[P1-09]` Complete Ship-Tier Sequence Break: `SMASH 3X` Permanently Unlocks All 5 Barriers & All 5 Map Drop Zones Without Buying T2–T5 Ships
- **Evidence:**
  - `CampaignManager.canOverloadBarrier(i)` (`CampaignManager.java:1096`): `return tier >= (BARRIER_REQ_TIER[i] - 1) || pwr >= (BARRIER_REQ_PWR[i] - 28);`
  - Because `Fleet Mastery` (`ShipBridge.java:2487-2490`: `+8 PWR` per local pip = `5 + 3`) pushes a single upgraded **Scout T1** to `PWR 92` (`10 + 9*8 + 10`) and **Mustax T2** to `PWR 122`, `pwr >= reqPwr - 28` (`{-, 2, 24, 54, 88}`) is satisfied **without ever buying Mustax, Hornet, Talonator, or Xenoclaw**!
  - Once smashed 3x, `onBarrierLegallyBreached(i)` (`L2460`) sets `breachedBarrierMask |= (1 << i)` **permanently**, and `isDropZoneAllowed(idx)` (`L842-852`) trusts `breachedBarrierMask` with **zero ship-tier check** — permanently bypassing chassis progression for both world barriers and MapScreen Drop Zones!
- **Impact:** v8's `SMASH 3X` safety valve unintentionally turns the entire 5-ship Metroidvania ladder into an optional side-activity (a player can smash B1–B5 on one or two ships and clear Ch.1–Ch.6 without buying T2/T3/T5 — except hitting the accidental P0-01 Kin cage lock at `5C`).
- **Proposed Fix:**
  1. If `SMASH 3X` is intended as a **skill-based shortcut only 1 tier early**, tighten `canOverloadBarrier(i)` to `tier >= BARRIER_REQ_TIER[i] - 1` (removing the `|| pwr >= reqPwr - 28` bypass) AND optionally make early-tier overloads **per-run** until `tier >= BARRIER_REQ_TIER[i]` (or keep permanent breach while keeping `STAGE 5C` liftable per P0-01).

### `[P1-10]` Zone 2 (`Iron Canyon`) Drop-Zone PWR Gate (`44`) Contradicts B2 SAM Wall PWR Gate (`30`)
- **Evidence:**
  - `CampaignManager.BARRIER_REQ_PWR[1] = 30` (`CampaignManager.java:86`) vs `MAP_DROP_ZONE_REQ_PWR[2] = 44` (`L161`, enforced at `L846`, error text at `L875`: `"EQUIP MUSTAX T2 (PWR 44) OR BREACH CANYON!"`).
- **Impact:** A player in Ch.2 who buys **Mustax T2** (`BASE_PWR = 22`) + 1 upgrade (`PWR = 30`) can legally fly through B2 in-world, yet `MapScreen` rejects unlocking/deploying to Zone 2 Canyon until they fly across B2 once (`breachedBarrierMask & 2`) or buy 2 extra upgrades (`PWR 46`).
- **Proposed Fix:**
  1. Set `MAP_DROP_ZONE_REQ_PWR[2] = 30` (matching `BARRIER_REQ_PWR[1]`) and update `getDropZoneLockReason(2)` (`L875`) to `"EQUIP MUSTAX T2 (PWR 30) OR BREACH CANYON!"`.

---

### `[P2-11]` Radio Dale + Shack Infinite `25s` Farm Loop (`900–1,485 CR/run`) & Single-Spawn Non-Respawning `ObjPresident` / Partial Kin Reset
- **Evidence:**
  - `RebornNpcWorld.onNewRun()` (`RebornNpcWorld.java:290-292`) resets Shack (`+400 CR` homing, `L698`) and Radio Dale (`+250 CR` homing + `+250 CR` direct, `L1029-1030`) at `tx = 231` (~6s east of Zone 0 spawn) **every run** even after `SIDE_BIT_QUEST_COMPLETE` is set! Pause -> End Game -> Replay yields `900 CR` (`1,485 CR` with Fleet Mastery + Pirate Jammer) every ~25s from `STAGE 1A` (note: Radio Dale / Shack do NOT corrupt `STAGE 1A` counts because they use `NpcBridge` shadow proxies rather than `MissionManager.onAction`).
  - In `STAGE 5C/5D`: `ch5BunkerKinRescued` resets to `0` on death (`CampaignManager.java:1655`, `MissionManager.reset()` resets `Mission 27.goalNumberCounter = 0`), requiring all 5 Kin in one run; and `level1.bin` contains **exact count = 1** `eSpawnObjPresident` (`id 229`) at `(1045, 33)` with `respawnType = 0` (if killed by stray debris/explosion via `ObjHuman.inflictCollDamage/inflictPointDamage`, Hale will not respawn until the next run).
- **Impact:** Early-game economy is trivially broken by farming Dale/Shack at `tx=231`; late-game players who die at `4/5` Kin or accidentally crush Hale with a reactor blast must re-run the Deep Vault from scratch.
- **Proposed Fix:**
  1. Cap repeat post-quest Dale/Shack crystal payouts to `1x` Green (`+50 CR`) each once `(sideQuestMask & SIDE_BIT_QUEST_COMPLETE) != 0` (keep the fun 15s Overdrive buff!).
  2. Persist `ch5BunkerKinRescued` in `stageProgress` across runs during `STAGE 5C` (or allow cumulative rescues) and make `ObjPresident` immune to non-abduction fatal crush (`ObjPresident` override of `inflictCollDamage`/`inflictPointDamage`).

### `[P2-12]` `MapScreen.startPointLocked` Static Initializer Drift & Overly Wide Barrier Repulsion Bands (`33–145` Tiles)
- **Evidence:**
  - `MapScreen.java:28` initializes `startPointLocked = {false, false, true, true, true}` (Zone 1 unlocked), while `ScreenUpgrades.resetData()` (`ScreenUpgrades.java:982-984`) sets `startPointLocked[1] = true` (`800 CR`).
  - `CampaignManager.processWorldBarriers()` (`L2347, 2359, 2371, 2383`) triggers barrier repulsion across huge open-ended regions (`B1: tx <= 145`, `B2: tx >= 395`, `B3: tx >= 680`, `B4: tx >= 860`) rather than a narrow band near the wall (`|tx - barrierTx| <= 4`).
- **Impact:** Any legacy save, headless test, or Drop Zone edge case that spawns beyond a locked barrier suffers a jarring map-wide teleport + shock instead of cleanly interacting only with the wall plane.
- **Proposed Fix:**
  1. Initialize `MapScreen.startPointLocked = {false, true, true, true, true}` to match `resetData()`.
  2. Restrict `processWorldBarriers()` repulsion checks to `|tx - BARRIER_TILE_X[i]| <= 4` (and `ty` within `[15, 18]` for B5), and never teleport across solid rock.

### `[P2-13]` `STAGE 6C` Global Summon vs Radar Target `tx = 960` & Undirected `APEX` Rematch Hunting (Power Plant Archon Overlap)
- **Evidence:**
  - `CampaignManager.processChapter6()` (`L2831-2847`): `STAGE 6C` summons Archon after `1.8s` in **ANY** open sky (`isPlayerInOpenSky()`, no `tileX` check — prevents dead-zone softlocks!), while `STAGE_TARGET_TILE_X[21] = 960` (`L209`) routes players back to Area 51 even if they already spawned in Pastures (where Archon descends 1.8s later anyway).
  - `processPostCampaignMastery()` (`L2862-2871`): `APEX` rematches trigger only in specific dwell bands (`490..705` Valkyrie, `780..885` Icarus, `910..1030` Nightshade, `(tx >= 1035 || tx <= 80) && ty <= 10` Archon), yet `refreshHudCache()` (`L3860-3878`) sets `targetTile = -1` and never tells the player which sector holds their remaining unbeaten `apexTrialBossMask` rivals!
  - *(Verified SAFE)*: Boss 12s underground despawn (`RebornBosses.java:1950-1964`) cleanly re-queues `pendingBossId` (no softlock); simultaneous death (`L1266-1270`) and Pause/Save mid-death (`L820-833`) commit boss victory cleanly with zero double-pay or softlock.
- **Impact:** Post-campaign players hunting `APEX-I..V` (`apexTrialBossMask`) have no radar pointer to remaining unbeaten rivals and can accidentally trigger Archon over the Power Plant (`tx <= 80`).
- **Proposed Fix:**
  1. In `refreshHudCache()` (`L3860-3878`), set `targetTile` to the sector tile of the first unbeaten bit in `apexTrialBossMask` (`560 / 835 / 960 / 1060`) and display its zone name on the Pause goal line.

---

## 3. Complete 22-Stage (`1A..6C` + `APEX`) Progression Audit Matrix

| Stage | Goal & Exact Code Trigger | Gate / Hazard Interaction | Softlock / Sequence-Break Verdict |
| :---: | :--- | :--- | :--- |
| **1A** | `8` targets `tx 112..430` (`L2918`) | B1 (`tx=112`) overloadable during `1A` (`L1088`) | **P1-06:** Early `SMASH 3X` + M13 skips `1A+1B` (`-1,250 CR`). |
| **1B** | `4` targets `tx < 112` (`L2923`) | B1 `PWR 18` or `SMASH 3X` (`L86, 1081`) | **PASS** (1 Scout pip `250 CR` or `SMASH 3X`; watch P1-06 if M13 clears before 4/4). |
| **1C** | Power Plant `M13` or dwell `tx<=65` (`L2631, 3071`) | `isPowerPlantClearedInWorld()` requires `numTimesAttempted > 0` (`CampaignBridge.java:871`) | **P1-05:** In-run softlock if 6 buildings wrecked before M13 activates. |
| **2A** | Breach B2 (`tx=430`) (`L2485`) | B2 `T2 PWR 30` or `SMASH 3X` (`L86`); Drop Zone 2 needs `PWR 44` (`L161`) | **P1-10 / P1-09:** Canyon Drop Zone `44 != 30` mismatch; Scout T1 can bypass T2 via `SMASH 3X`. |
| **2B** | `10` targets `tx 430..716` (`L2928`) | High-Alt Flak `tx>=435, ty<4` (`L2500`); uncracked Canyon tanks `Lift T3` (cracked `T1`, safe) | **PASS** |
| **2C** | `6` targets `tx 430..716` (`L2933`) | Same Canyon sector (`430..716`) | **PASS** |
| **2D** | Defeat **Valkyrie** (`tx 490..710` open sky, `L2668`) | `pendingBossId` retries; 12s underground re-queues (`RebornBosses.java:1950`); proxies always grabbable (`ShipBridge.java:2582`) | **PASS** |
| **3A** | Breach B3 (`tx=716`) (`L2487`) | B3 `T3 PWR 52` or `SMASH 3X` (`L86, 1081`) | **P1-07 / P1-09:** HUD shows `SMASH 3X` even if `canOverloadBarrier(2)==false`; skips T3. |
| **3B** | `12` targets `tx 716..840` (`L2938`) | Casino signs `Lift T3` (`ShipBridge.java:2612`), plenty of cars/buildings (`T1`) | **P1-06:** Clearing Radar `M29` early jumps to `3D` forfeiting `3B` (`-2,200 CR`). |
| **3C** | Radar `M29` OR `6` destructions `tx 800..895` (`L2692, 2943`) | Dual trigger (`M29` + 6-destroy fallback) eliminates M29 softlock! | **PASS** |
| **3D** | Defeat **Icarus** (`tx 760..895` open sky, `L2696`) | Relay Pods always grabbable (`ShipBridge.java:2582`); `pendingBossId` safe | **PASS** |
| **4A** | Breach B4 (`tx=896`) (`L2489`) | B4 `T4 PWR 82` vs Drop Zone 3 **`PWR 78`** (`L86, 161`) | **P0-02:** Paid Area 51 Drop Zone (`8,000 CR`) at `PWR 78..81` teleports player out on frame 1! |
| **4B** | `10` targets `tx>=896, ty<16` (`L2954`) | Area 51 Tanks require `Lift T4` (`ShipBridge.java:2602`) | **P1-07:** Hornet T3 (`SMASH 3X`, `<2` Mag) cannot lift any A51 Tank (can still kill soldiers/buildings). |
| **4C** | `8` targets `tx>=960, ty<16` (`L2959`) | Same Area 51 surface core | **PASS** |
| **4D** | Defeat **Nightshade-9** (`tx>=920, ty<16` open sky, `L2709`) | Open-sky spawn verified; `pendingBossId` & Continue safe | **PASS** |
| **5A** | `10` targets `tx>=920, ty<16` (`L2964`) | B5 stays locked (`stageIndex < STAGE_5B`, `L1057`) until `5A` clears | **PASS** |
| **5B** | `8` targets `tx>=990, ty>=16` (`L2969`) | B5 (`ty=16`) `T5 PWR 116` or `SMASH 3X`; **Vault Jammer** `-4 HP/s` (`res < 18`, `L2526`) | **P1-04 / P1-07:** Fresh Xenoclaw T5 melts to Vault Jammer (`0%` res); narrow shaft `tx=999..1001` below Blocker `id 224` hampers throws. |
| **5C** | Rescue `5` Caged Kin in Deep Vault (`L2750, 3125`) | **`canClawLiftObj(eObjAlienHostage)` requires `Lift Tier 5`** (`ShipBridge.java:2590`); partial count resets on death (`L1655`) | **P0-01:** Hard softlock for Talonator T4 (`SMASH 3X`, `<2` Mag); **P0-02:** Zone 4 spawn `(1132,2)` drops into surface Flak! |
| **5D** | Abduct President Hale `M40` (`(1045,33)`, `L2778, 3161`) | `ch5HaleExtracted` persists if abducted early during `5B/5C` (`L2745`); only **1** Hale spawn (`respawnType=0`) | **P2-11:** Safe if abducted early; if accidentally killed by blast/boulder, requires run restart. |
| **6A** | `6` surface targets `tx>=896, ty<=14` (`L2974`) | Surface blockade after bunker ascent | **PASS** |
| **6B** | Sync `3` Sky Beacons (`tx 940, 1020, 1085`, `ty<=11`, `1.6s`, `L2787`) | Terrain `ty = 14.5..16.2` (clear air `ty 4..11`); **`stage6BBeaconMask` NOT saved while `stageProgress` IS saved** (`L1653, 2809, 2821`) | **P0-03:** Unsaved mask / saved counter desync lets Beacon 0 (`940`) clear all 3/3 across deaths/Continues. |
| **6C** | Defeat **Archon-Zero** (`1.8s` ANY open sky, `L2831`) | No `tileX` lock (zero dead zone); unlocks `ship6BlueprintUnlocked = true` (`L3636`) | **P2-13:** Safe from softlocks; minor radar mismatch (`tx=960`) if spawned elsewhere. |
| **APEX** | Clear all 4 Rivals per Rank I..V (`L2850, 3410`) | Dwell bands `490..705 / 780..885 / 910..1030 / (1035+ or <=80, ty<=10)`; `targetTile = -1` | **P2-13:** No radar guidance to unbeaten rivals; Power Plant (`tx<=80`) overlaps Archon trigger. |
