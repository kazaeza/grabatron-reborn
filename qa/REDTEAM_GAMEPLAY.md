# Grabatron: REBORN v1 — Red-Team Gameplay, Physics, Campaign & Economy Audit

**Auditor:** `breaker-gameplay` (Adversarial Red-Team QA)  
**Target Build:** `Grabatron: REBORN v1` (clean-room `scratch\reborn\src\{ships,bosses,campaign,platform}\` cross-verified against actual decompiled APK `scratch\verify_reborn_v1_jadx\sources\com\fgol\`, `scratch\apktool_out\res\raw\{level1.bin,*.idx}`, and packed `scratch\reborn\assets\packed\*.webp`)  
**Verdict:** **NOT SHIP-READY (NO-GO)** — **`6` P0-CRITICAL**, **`10` P1-HIGH**, **`7` P2-POLISH** findings proven by exact code traces, binary map parsing, and PIL sprite-pixel measurements.

---

## Executive Severity Summary

| Severity | Count | Headline Blockers / Findings |
|---|---:|---|
| **`P0-CRITICAL`** | **6** | **P0-01** `SOLARIS-0` Singularity Beam cannot aim up at hovering bosses; **P0-02** Shared `shipAmmo` 55% discount arbitrage + paid-ammo deletion; **P0-03** Continue Game (`savegame.bin`) infinite Rematch bounty/ammo dupe + full CD/boss reset; **P0-04** Boss kill & Chapter clear permanently lost if player dies during `1.1s` `bossDying` crash; **P0-05** Scout `EMP DISRUPTER` stun fails to stop firing on Tanks, Choppers, Soldiers, Cops, Commandos; **P0-06** `ExtraLifeScreen` double-tap `ArrayIndexOutOfBoundsException` crash + dead `$0.99` IAP leak |
| **`P1-HIGH`** | **10** | **P1-01** Boss circular `HIT_RADIUS` vs 2:1 sprites (`2.4m` dead overhang / `2.3m` phantom sky); **P1-02** Directional boss muzzle-vs-telegraph desync (`~5m` Nightshade laser parallax); **P1-03** Archon beam `7.6m` hitbox vs `5px` (`0.6m`) laser; **P1-04** Boss i-frames (`0` dmg) still wipe X8 killstreak & abort abductions; **P1-05** Hard Chopper / Burning Tank claw drops & Xenoclaw leech broken (+ Hornet self-sabotage); **P1-06** Boost orb counter permanent leak on offscreen cull; **P1-07** Ch.5 surface-alien skip, non-respawning President desync, Gravity Well friendly-fire on abductees; **P1-08** Late-run boss bolts scale to `144–168 m/s`; **P1-09** Talonator crater double-fires on heavy boss throw; **P1-10** Helicopter 3-hit override breaks Lance/Swarm TTK + Icarus shield pierce spark-spam |
| **`P2-POLISH`** | **7** | **P2-01** `SOLARIS-0` hull/claw sprite-vs-socket overlap & static open claw; **P2-02** `PHASE FOCUS` doesn't slow boss AI/beam; **P2-03** Mustax `+2` durability hits non-vehicle props & re-boostable after 16 grabs; **P2-04** Hangar `last_ship` reverts newly bought ship on locked-tab preview; **P2-05** Pause -> End Game skips Reborn static resets; **P2-06** Archon barrier freeze mid-stagger & Ch.1 Mission 13 re-entry quirk; **P2-07** Dead unreferenced APIs & legacy v5 `savegame.bin` compatibility leak |

---

## Part 1: `P0-CRITICAL` Findings (Must Fix Before Release)

### `[P0-01]` `SOLARIS-0` `SINGULARITY BEAM` (`129,000+ cr` Endgame Module) Cannot Aim Upward at Aerial Bosses
- **Files & Lines:**
  - `scratch\reborn\src\ships\com\fgol\reborn\RebornShipSystems.java:2104-2159`
  - `scratch\reborn\src\bosses\com\fgol\reborn\RebornBosses.java:1047-1059` (`SKY_MIN_Y = 163840` = `2.5m`)
  - `scratch\verify_reborn_v1_jadx\sources\com\fgol\game\ObjPlayer.java:295,1651-1683` (`fpTurnAroundTriggerPointMinY = 1310720` = `20.0m`)
- **Proof & Math Trace:**
  1. In Grabatron world coordinates, **`Y` increases downward** (`0` = sky top). Every aerial boss dynamically hovers **above** the player (`RebornBosses.java:1047-1048`):
     - `VALKYRIE-07` / `ICARUS`: `player.y - 4.0m` (`262144`)
     - `NIGHTSHADE-9`: `player.y - 5.0m` (`327680`)
     - `ARCHON-ZERO`: `player.y - 6.0m` (`393216`)
  2. `ObjPlayer.checkWorldLimits()` (`ObjPlayer.java:1654`) triggers forced downward turn-around whenever `player.fpPos[1] < 20.0m` (`1310720`), while bosses can ascend all the way to `SKY_MIN_Y = 2.5m`. Therefore, even if the player flies straight into the sky ceiling (`player.y = 20.0m`), `ARCHON-ZERO` sits at `boss.y = 14.0m` (**`6.0m` ABOVE the player**).
  3. Now trace `RebornShipSystems.updateSingularityBeam()`:
     - `L2107`: `beamStart[1] = player.fpPos[1] + 131072;` (`+2.0m` **below** player center -> `22.0m`).
     - `L2115`: `if (bp != null && bp[1] >= beamStart[1] - 131072)` -> requires `boss.y >= player.y`. Because bosses hover `4m–6m` **above** `player.y`, **`aim` is REJECTED (`aim = null`)**!
     - `L2137-2143`: Even if targeted, `delta` is hard-clamped to `[-BEAM_CONE_HALF, +BEAM_CONE_HALF]` (`±55°`) around `ANGLE_QUARTER` (`+90°` straight down) -> final angle is locked to **`35°..145°` strictly downward** (`dirY >= sin(35°) = +0.5736`).
- **Impact:** Players pay `105,000 cr` for `SOLARIS-0` + `24,000 cr` for `SINGULARITY BEAM` + `1,000 cr/shot`, whose spec (`BALANCE_SPEC.md:147,197`) promises **"shatters boss shield on tick 3, 22 HP cap"** — yet the beam literally **fires into the dirt beneath the player and cannot aim up at hovering bosses**.
- **Fix:** Allow `updateSingularityBeam()` to track `RebornBosses.getActiveBossPos()` across the full `360°` arc (removing both `bp[1] >= beamStart[1] - 131072` and the `±55°` downward clamp whenever a boss is locked, and anchoring `beamStart` at `player.fpPos` when aiming upward).

---

### `[P0-02]` Shared `shipAmmo` Pool Across Tiered Ship Prices = 55% Ammo Arbitrage Exploit & Paid-Charge Deletion
- **Files & Lines:**
  - `scratch\verify_reborn_v1_jadx\sources\com\fgol\game\ScreenUpgrades.java:102,216-234`
  - `scratch\reborn\src\ships\com\fgol\game\ShipBridge.java:50-51,421,497-505,795-805,1016-1026`
  - `scratch\reborn\src\ships\com\fgol\reborn\RebornShipSystems.java:501`
- **Root Cause:** `ScreenUpgrades.shipAmmo` is a **single global static `int` shared by all 6 ships**, while `ShipBridge.AMMO_COSTS` is tiered `{450, 550, 650, 750, 850, 1000}` and `MAX_SHIP_AMMO` is `{3, 4, 5, 6, 7, 8}`.
- **Exploit Trace (Up to 55% Off Endgame Ammo):**
  1. Player owns `SOLARIS-0` (`1,000 cr/charge`, `max 8`) and has `0` ammo (with Scout–Xenoclaw modules unlocked).
  2. Switch to Scout tab (`450 cr`), buy 3 charges (`1,350 cr`) -> Mustax (`+1` @ `550 cr`) -> Hornet (`+1` @ `650 cr`) -> Talonator (`+1` @ `750 cr`) -> Xenoclaw (`+1` @ `850 cr`) -> Solaris (`+1` @ `1,000 cr`).
  3. Total cost for **8 Singularity Beam charges**: **`5,150 cr` instead of `8,000 cr`** (`35.6%` off full stack; first 3 charges after every run are always **`450 cr` instead of `1,000 cr` — 55% off**!).
- **Inverse Paid-Charge Destruction Bug:**
  1. Player buys 8 charges on `SOLARIS-0` (`8,000 cr`).
  2. Player switches to Scout (`max 3`) and starts a run (or reopens Hangar): `ShipBridge.onUpgradesOpen()` (`L421`) and `RebornShipSystems.resetAll()` (`L501`) call `ShipBridge.clampAmmoToShipMax()`, which runs `while (shipAmmo > 3) useAmmo()`.
  3. **5 paid charges (`5,000 cr`) are permanently deleted with zero refund!**
- **Fix:** Store per-ship ammo counts `int[6] shipAmmoPerShip` (persisted in `reborn_campaign.bin` or extended options section, keeping `ScreenUpgrades.shipAmmo` synced to `shipAmmoPerShip[ship]`) so each ship's ammo economy is strictly isolated.

---

### `[P0-03]` Continue Game (`GameLogic.loadState` / `savegame.bin`) = Infinite Sovereign Mastery Rematch Bounty/Ammo Dupe + Instant Cooldown & Boss Reset
- **Files & Lines:**
  - `scratch\verify_reborn_v1_jadx\sources\com\fgol\game\GameLogic.java:1099-1148`
  - `scratch\verify_reborn_v1_jadx\sources\com\fgol\game\GameScreen.java:438-450,611`
  - `scratch\verify_reborn_v1_jadx\sources\com\fgol\game\GameApp.java:148-153,175-196`
  - `scratch\reborn\src\campaign\com\fgol\reborn\CampaignManager.java:402-425,584-592,1240-1252,1444-1454`
- **Root Cause:**
  1. `GameLogic.loadState()` (`L1145-1147`) calls `RebornShipSystems.resetAll()` and `RebornBosses.reset()`, wiping all active module/boost/Aegis cooldowns (`14s -> 0s`, `18s -> 0s`, `12s -> 0s`), wiping `fieldAmmoDropsThisRun`, and deleting any active boss.
  2. `CampaignManager.onNewGame()` is ONLY called in `GameScreen.newGame()` (`L611`), never on `GameScreen.open()`'s Continue branch (`L438-450`). More critically, **`runRematchBountyClaimedMask`, `rematchCooldownMs[]`, and `globalRematchCooldownMs` are transient static fields never serialized to `savegame.bin` or `reborn_campaign.bin`**, while **`CampaignManager.grantCrystals()` (`L1453`) immediately commits crystals (and boss ammo drops) to `options.bin` via `GameApp.saveOptions()`!**
- **Repro Trace (Infinite `+1,800 cr` + `+1` Ammo Loop in Same Run):**
  1. Post-Ch.6 (`chapter == 7`), fly to Area 51 sky (`tileX >= 1035, tileY <= 10`).
  2. Press Android Home -> `GameApp.pause()` -> `autoSave()` -> `saveGame()` writes `savegame.bin` (at full HP/lives in Area 51 sky).
  3. Resume app -> wait 3s -> `ARCHON-ZERO` spawns -> defeat it -> `CampaignManager.onBossDefeated(3, true)` adds **`+1,800 cr`** + **`+1` ammo charge (`1,000 cr` value)** and immediately persists both to `options.bin` via `GameApp.saveOptions()`.
  4. Force-close / swipe away app and relaunch -> tap **Continue Game** -> cold process start resets `runRematchBountyClaimedMask = 0` and `rematchCooldownMs[3] = 0` while `options.bin` keeps the `+1,800 cr` & ammo!
  5. Stay in place 3 seconds -> `ARCHON-ZERO` immediately respawns in the same run -> repeat indefinitely (**violates `BALANCE_SPEC.md` `max 1x per boss per run`**).
  6. **Side-effects on cold Continue:** `CommsDialogUI.preloadPortraits()` is skipped (was only in `onNewGame()`), and `introBeatPlayed == false` replays the chapter opening dialogue 1.2s after resuming mid-run.
- **Fix:**
  - Persist a companion `reborn_runstate.bin` alongside `savegame.bin` (saving `runRematchBountyClaimedMask`, `rematchCooldownMs`, `fpModuleCooldown`, `fpGlobalBoostCd`, `fpSolarAegisCd`, `fieldAmmoDropsThisRun`, `activeBossId`, `bossHp`, `bossPos`, `introBeatPlayed`), delete it on `newGame()`/`GameOver`, and load it in `GameLogic.loadState()` (plus call `CommsDialogUI.preloadPortraits()`).

---

### `[P0-04]` Boss Defeat & Chapter Completion Permanently Lost if Player Dies During the `1.1s` `bossDying` Crash Animation (Including Mutual Death-Blast Kills)
- **Files & Lines:**
  - `scratch\reborn\src\bosses\com\fgol\reborn\RebornBosses.java:685-698,768-770,2017-2029,2115-2185`
  - `scratch\verify_reborn_v1_jadx\sources\com\fgol\game\ObjPlayer.java:1444-1445`
- **Execution Trace:**
  1. Boss HP drops to `0` at `RebornBosses.java:2017-2029`: sets `bossHp = 0; bossDying = true; fpDyingTimer = 0;`. **`CampaignManager.onBossDefeated()` is NOT called yet** — it is deferred to `finishBossDefeat()` (`L2183`) after `fpDyingTimer >= 72090` (`1.10s`).
  2. Within that `1.10s` crash tumble, a boss missile/bolt already in midair kills the player on their last life -> `game.nextGameState(3)`.
     - **Alternative trigger:** Player dies near a boss with `<= 18 HP` left -> `ObjPlayer.updateCrashing()` (`L1445`) spawns `ObjBlastRadius(eTypePlayerDeathFinal)` during `gameState == 3` -> `RebornBosses.onBlastRadius()` (`L685-696`) deals `18 HP`, setting `bossDying = true` while ALREADY in `gameState == 3`!
  3. On every subsequent frame, `RebornBosses.process()` executes `L768`:
     ```java
     if (game.gameState != 2) {
         return;
     }
     ```
  4. `processBossDying()` **freezes mid-air**, `GameOverScreen` appears, and **`finishBossDefeat()` NEVER RUNS**!
- **Impact:** Player visually kills `VALKYRIE-07` / `ICARUS` / `NIGHTSHADE-9` / `ARCHON-ZERO` (watching it tumble and explode), then dies 0.3s later -> **Chapter does NOT advance, bounty is NOT paid, and `SOLARIS-0` Blueprint is NOT unlocked.**
- **Fix:** Inside `RebornBosses.process()`, run `processBossDying(dt)` **before** the `if (game.gameState != 2) return;` early exit (or immediately commit `CampaignManager.onBossDefeated()` / `finishBossDefeat()` on lethal hit / inside `onPlayerDeath()` when `bossDying == true`).

---

### `[P0-05]` Scout's `EMP DISRUPTER` ("3.0s Stun") Fails to Stop Firing on 5 of 6 Enemy Classes
- **Files & Lines:**
  - `scratch\reborn\src\ships\com\fgol\reborn\RebornShipSystems.java:1638-1641,1701-1720`
  - `scratch\verify_reborn_v1_jadx\sources\com\fgol\game\ObjTank.java:220-235,607-634`
  - `scratch\verify_reborn_v1_jadx\sources\com\fgol\game\ObjArmyHelicopter.java:126-143`
  - `scratch\verify_reborn_v1_jadx\sources\com\fgol\game\ObjSoldier.java:88-129`
  - `scratch\verify_reborn_v1_jadx\sources\com\fgol\game\ObjCop.java:123-162`
  - `scratch\verify_reborn_v1_jadx\sources\com\fgol\game\ObjKempyCommando.java:29-39`
  - `scratch\verify_reborn_v1_jadx\sources\com\fgol\game\ObjMissileLauncher.java:183`
- **Proof:**
  - `RebornShipSystems.updateStunnedEnemies()` (`L1713-1718`) ONLY does:
    ```java
    obj.fpAIStateTime = 0;
    if (obj.objType == 8) {
        obj.fpVel[0] = (obj.fpVel[0] * 7) >> 3;
        obj.fpVel[1] = (obj.fpVel[1] * 7) >> 3;
    }
    ```
  - Checking EVERY enemy class's actual firing gate in `verify_reborn_v1_jadx`:
    | Enemy Class | Actual Firing Timer Checked | Reads `fpAIStateTime`? | Actually Stunned by EMP? |
    |---|---|---|---|
    | `ObjMissileLauncher` (SAM) | `fpAIStateTime >= 32768` (`L183`) | **YES** | **YES** |
    | `ObjTank` | `fpShotTimer == 0` (`L608`) | **NO** | **NO — keeps driving & firing shells!** |
    | `ObjArmyHelicopter` | `fpAttackBurstTimer`, `fpFrontGunShotTimer`, `fpMissileShotTimer` (`L126-143`) | **NO** | **NO — slows drift, keeps firing guns & missiles!** |
    | `ObjSoldier` | `fpShotTimer <= 0` (`L110`) | **NO** | **NO — keeps firing RPGs!** |
    | `ObjCop` | `fpShotTimer <= 0` (`L148`) | **NO** | **NO — keeps firing bursts!** |
    | `ObjKempyCommando` | inherits `ObjSoldier.fpShotTimer` | **NO** | **NO — keeps firing machine guns!** |
- **Impact:** Scout's `EMP DISRUPTER` (`900 cr` unlock, `450 cr/shot`) advertises *"stuns tanks/turrets/choppers for 3.0s"* (`BALANCE_SPEC.md:142`), yet **Tanks, Army Choppers, and Infantry shoot straight through the entire 3.0s EMP stun**.
- **Fix:** In `updateStunnedEnemies()` (via a package-private helper in `ShipBridge`), clamp each enemy class's real weapon timer (`ObjTank.fpShotTimer = max(fpShotTimer, 32768)` + `stopped = true`, `ObjArmyHelicopter.fpAttackBurstTimer`/`fpMissileShotTimer`/`fpFrontGunShotTimer`, `ObjSoldier.fpShotTimer`, `ObjCop.fpShotTimer`), or skip `obj.process()` inside `GameLogic.updateGameObjects()` while `RebornShipSystems.isStunned(obj)`.

---

### `[P0-06]` `ExtraLifeScreen` Double-Tap `ArrayIndexOutOfBoundsException` Crash + Dead `$0.99` IAP Leak
- **Files & Lines:**
  - `scratch\verify_reborn_v1_jadx\sources\com\fgol\game\ExtraLifeScreen.java:35,54,69,106-124,130-154`
  - `scratch\verify_reborn_v1_jadx\sources\com\fgol\game\GameScreen.java:496-498`
- **Proof:**
  1. **Crash (`AIOOBE`) & Double-Charge:** `saveMeCosts = {3000, 6000, 9000}` (indices `0..2`). When the player taps `SAVE ME!`, `ExtraLifeScreen.controlExecuted()` calls `GameScreen.popExtraLifeDialog()` (`L134`) — which starts a **500ms slide-off animation** (`doTransition(..., 0, 500)`) while `cellExtraLife` remains active in `GameScreen.controlList` — and increments `this.numSaveMes++` (`L142`). Because `ExtraLifeScreen.process()` (`L107-123`) directly polls `BaseScreen.keysReleased(256)` against `clipRect` with no `alreadyRevived` latch:
     - Double-tapping within `500ms` on the **3rd Save Me** (`numSaveMes == 2 -> 3`) executes `saveMeCosts[3]` at `L132` -> **fatal `ArrayIndexOutOfBoundsException` crash!**
     - Double-tapping on the **1st or 2nd Save Me** deducts `3,000 + 6,000 = 9,000 cr` while setting `numLives = 1` twice (zero extra life granted for the second payment!).
  2. **Dead 2012 `$0.99` IAP Screen Leak:** If player taps `SAVE ME!` with `< 3,000 cr` and taps `Yes` on `"Not enough crystals! Get more crystals?"`, `ExtraLifeScreen.java:151` executes `FrontEnd.instance.pushScreen(FrontEnd.screenIAP, true)`. Dead IAP was purged from Hangar (`ShipBridge`) and MapScreen (`CampaignBridge`), but missed here.
- **Fix:** Add an `isDismissing` guard in `ExtraLifeScreen` (set on `SAVE ME!` tap, cleared in `open()`), bounds-guard `numSaveMes < saveMeCosts.length`, and replace `L151` with `popDialog(); GameScreen.popExtraLifeDialog();` (no `screenIAP` push).

---

## Part 2: `P1-HIGH` Findings (Noticeable Hitbox/Physics Defects, Broken Passives & Progression Bugs)

### `[P1-01]` Boss Circular `HIT_RADIUS` vs. `2:1` Sprites: Up to `2.44m` Unhittable Overhangs & `2.35m` Phantom Sky Hitboxes
- **Files & Lines:** `RebornBosses.java:155-158,1771-1918,2200-2204`; PIL pixel measurement on `scratch\reborn\assets\packed\boss_*.webp` (`512x256`, solid threshold `alpha > 20`).
- **Measured Geometry Table (World Metres at 1x Zoom):**

| Boss Sprite (`512x256`) | Drawn Box (`W x H`) | Solid Alpha Bounds (`px`) | Visible Hull (`W x H`) | `HIT_RADIUS` Circle (`±R`) | Horizontal Unhittable Overhang (per side) | Vertical Phantom Sky Hitbox (above & below) |
|---|---:|---|---:|---:|---:|---:|
| **`boss_valkyrie`** | `14.50m × 7.25m` | `(18,58)–(493,197)` | **`13.48m × 3.96m`** (`±6.74m × ±1.98m`) | **`±4.30m`** | **`2.44m` L / `2.41m` R** | **`+2.32m` Top / `+2.35m` Bot** |
| **`boss_nightshade`** | `14.20m × 7.10m` | `(18,40)–(493,215)` | **`13.20m × 4.88m`** (`±6.60m × ±2.44m`) | **`±4.30m`** | **`2.30m` L / `2.27m` R** | **`+1.86m` Top / `+1.89m` Bot** |
| **`boss_icarus`** | `13.20m × 6.60m` | `(18,15)–(493,240)` | **`12.27m × 5.83m`** (`±6.14m × ±2.91m`) | **`±4.50m`** | **`1.64m` L / `1.61m` R** | **`+1.59m` Top / `+1.61m` Bot** |
| **`boss_archon`** | `17.60m × 8.80m` | `(57,14)–(454,241)` | **`13.68m × 7.84m`** (`±6.84m × ±3.92m`) | **`±5.20m`** | **`1.64m` L / `1.61m` R** | **`+1.28m` Top / `+1.32m` Bot** |

- **Impact:** On `VALKYRIE-07` and `NIGHTSHADE-9`, **36% of the visible fuselage length** (`~4.8m` combined nose + tail) lies completely outside `BOSS_HIT_RADIUS` — fast thrown cars, claws, and reflected rockets visibly pass clean through the nose/tail! Conversely, empty sky `2.35m` above/below `VALKYRIE-07` registers as solid hull collisions (causing unfair player bump damage in `L1806`).
- **Fix:** Replace single circular `BOSS_HIT_RADIUS` checks with a tight ellipse / AABB (`BOSS_HIT_HALF_W = {6.2m, 5.8m, 6.1m, 6.4m}`, `BOSS_HIT_HALF_H = {2.1m, 2.9m, 2.5m, 3.8m}`) matching the measured solid sprite bounds.

---

### `[P1-02]` Directional Boss Muzzle-vs-Telegraph Desync (`VALKYRIE-07` & `NIGHTSHADE-9`) + `~5m` Laser Parallax
- **Files & Lines:** `RebornBosses.java:1397-1425` (`updateBossAttacks` / `executeBossAttack`) vs `RebornBosses.java:2284-2300` (`paintTelegraphVisuals`).
- **Proof:**
  1. Visual telegraph flare (`L2287-2291`) properly flips with `bossFacingRight` and anchors at the nose: `fx = sx ± 0.34 * drawW` (`±4.93m` Valkyrie / `±4.83m` Nightshade), `fy = sy + 0.125 * drawH` (`+0.91m` / `+0.89m`).
  2. **Actual projectile spawn (`L1416-1418`) IGNORES `bossFacingRight` and nose geometry completely:**
     ```java
     int muzzleOffset = BOSS_IS_DIRECTIONAL[activeBossId] ? 196608 : 144179; // 3.0m
     tempPos[0] = bossPos[0] + (int) (((long) tempDir[0] * (long) muzzleOffset) >> 16);
     tempPos[1] = bossPos[1] + (int) (((long) tempDir[1] * (long) muzzleOffset) >> 16);
     ```
     Projectiles spawn `3.0m` along the vector toward the player — firing out of the gunship's belly, top rotor, or rear fuselage whenever the player is below or within the `3.0m` facing hysteresis deadband.
  3. **Nightshade Aim Laser Parallax (`L1397-1403` vs `L2296-2299`):** `telegraphAimEnd` is raycasted from `bossPos`, but `paintTelegraphVisuals` draws the purple warning laser from `(fx, fy)` (`±4.83m, +0.89m`) to `telegraphAimEnd` — creating a **`~5m` angular mismatch** between the drawn sightline and actual dart volley origin!
- **Fix:** Compute a shared `getBossMuzzleWorldPos(out)` using `bossFacingRight` (`±0.34 * BOSS_WORLD_W`, `+0.125 * BOSS_WORLD_H`) and use it for BOTH `telegraphAimEnd` raycasting AND `executeBossAttack()` projectile spawning.

---

### `[P1-03]` `ARCHON-ZERO` Sweeping Orbital Beam Hitbox (`7.6m` Swath) Is `6×–12×` Wider Than Drawn `5px` Laser
- **Files & Lines:** `RebornBosses.java:1613` (`updateArchonSolarBeam`) vs `RebornBosses.java:2331-2357` (`paintArchonBeam`).
- **Proof:**
  - `paintArchonBeam()` draws 5 single-pixel lines offset by `0, ±1, ±2 px` (`5 px` total width = **`0.625m`** at `1x` `8 px/m`, or **`~0.31m`** at `2x` HD).
  - Collision check at `L1613` passes `fpRadius = 249037` = **`3.80m`** from the beam centerline (**`7.60m` total kill zone**)!
  - Even accounting for `ObjPlayer.collBody` (`CollData[150]`: half-height `2.00m–2.38m`, half-width `5.0m`), a player flying vertically above/below the sweeping beam gets hit **`1.4m–1.8m` outside their saucer's solid edge** while the visible `5px` laser is clearly far away.
- **Fix:** Scale visual beam width in world-metres (`TiledLevel.worldToScreenScale`) to match the real hazard width (~`1.6m` core + outer glow) and tighten `fpRadius` to `~2.4m` (`157286`) so beam contact aligns with the saucer body.

---

### `[P1-04]` Boss Multi-Hit I-Frames Return `0` Damage But STILL Wipe X8 Killstreak, Abort Abductions & Trigger Full Recoil
- **Files & Lines:**
  - `RebornBosses.java:713-717,733-737`
  - `ObjBullet.java:92-93`, `ObjBlastRadius.java:111,118`
  - `ObjPlayer.java:1412-1422,1555-1573`
- **Proof:**
  - When `fpPlayerBossHitIFrames > 0`, `adjustPlayerBulletDamage()` and `adjustPlayerBlastDamage()` return `0`, yet `ObjBullet:93` and `ObjBlastRadius:118` unconditionally call `player.inflictPointDamage(0, ...)`.
  - `ObjPlayer.inflictPointDamage()` (`L1560-1572`) calls `inflictDamage(0)` + `triggerHitReact(explosionHit, true)` + metallic hit sparks/SFX.
  - `ObjPlayer.inflictDamage(int fpHealthDec)` (`L1412-1422`) has **NO `if (fpHealthDec <= 0) return;` check** — it unconditionally executes:
    - `abductAbort()` (`L1417`)
    - `game.resetKillChain()` (`L1419`) — **destroying X8 killstreaks (which earn Tactical Boosts!) during invulnerability frames!**
- **Fix:** Guard `if (fpHealthDec <= 0) return;` at the top of `ObjPlayer.inflictDamage()` and skip `triggerHitReact`/sparks in `ObjPlayer.inflictPointDamage()` when scaled damage is `<= 0`.

---

### `[P1-05]` Hard Army Chopper & Burning-Tank Claw Kills Fail Attribution for Elite Drops & Xenoclaw Bio-Siphon (+ Hornet Self-Sabotage)
- **Files & Lines:**
  - `RebornShipSystems.java:875-961,1299-1305,1319-1336`
  - `ObjHelicopter.java:465-493`, `ObjInteractive.java:353-359,809`, `ObjHuman.java:738-814`
- **Four Compounding Attribution Failures:**
  1. **Hard Army Chopper (`objClass 27, subType 2`) Crash-Dive Delay:** Throwing a car at a Hard Chopper triggers `ObjHelicopter.startDying()` (`L465`), sending it into a `1.5s–2.5s` spiral dive `15m–30m` to the ground before `explode()` (`L491`) calls `RebornShipSystems.onEnemyDestroyed(this.fpPos, ...)`. By the time it hits the ground, `this.fpPos` is nowhere near `player.fpPosClaw` (`8m`) or the thrown car (`9m`), so `isClawAttributedAt()` returns **`false`** -> **no `+1` ammo drop, no Boost Orb, no Xenoclaw `+4 HP` heal**.
  2. **Hornet Anti-Air Self-Sabotage (`RebornShipSystems.java:1330-1333`):** When Hornet's thrown-object snap-hit kills a chopper, `L1332` immediately executes **`thrownTtl[i] = 0;`**, guaranteeing `isClawAttributedAt()` ALWAYS returns `false` when the chopper explodes!
  3. **Exploding Thrown Car + Burning Tank (`fpOnFireTimer = 2–3s`):** When a thrown car explodes against an Elite Tank (`objClass 14, subType 33`), `obj.deleted` becomes `true`, so `updateThrownTracker()` (`L1303`) sets `thrownObjs[i] = null` on the very next frame — 2–3 seconds BEFORE the burning Elite Tank finishes `fpOnFireTimer` (`ObjInteractive.java:358`) and calls `onEnemyDestroyed()`! (Conversely, an Elite Tank set on fire by a **Tactical Module** explodes 2–3s later after `isModuleDamaging` is `false`; if the player's claw is within 8m, it falsely passes `isClawAttributedAt()`!)
  4. **Missing `ObjHuman` Hook:** `onEnemyDestroyed()` is only hooked in `ObjHelicopter`, `ObjInteractive`, and `ObjObstacle` — **never in `ObjHuman`**, so Xenoclaw's `+4 HP` Bio-Siphon never triggers on thrown/crushed Soldiers, Cops, or Commandos.
- **Fix:** Track a small `clawTaggedEnemyUids[16]` ring buffer (tagged on direct claw/thrown-object collision and on `ObjHelicopter.startDying()`, cleared on module damage) and check `wasClawTagged(uid)` inside `onEnemyDestroyed()`; hook `ObjHuman` deaths too.

---

### `[P1-06]` Boost Orb Counter Permanently Leaks on Offscreen Cull (`activeBoostOrbsInWorld` Stuck at `1`)
- **Files & Lines:** `RebornShipSystems.java:915,926,1018-1020`, `ObjPowerUp.java:296-301`
- **Proof:**
  - When an Elite kill spawns a Boost Orb (`subType 10/11/12`), `RebornShipSystems.java:926` increments `activeBoostOrbsInWorld++` (gated by `activeBoostOrbsInWorld < 1` at `L915`).
  - `activeBoostOrbsInWorld--` is ONLY called in `onPowerUpCollected()` (`L1019`).
  - If the player flies away without grabbing the orb, `GameObj.updateCulling()` calls `ObjPowerUp.requestDelete()` (`ObjPowerUp.java:296-301`), which ONLY handles `this.subType == 4` (`numHealthActive--`) and **never notifies `RebornShipSystems`**.
- **Impact:** Missing a single field Boost Orb **permanently disables all field Boost Orb drops for the remainder of the run**.
- **Fix:** Hook `RebornShipSystems.onPowerUpDeleted(this)` inside `ObjPowerUp.requestDelete()` (or count live `subType 10..12` objects directly in `world.vecObjectList` before spawning).

---

### `[P1-07]` Chapter 5 (`THE DEEP VAULT`) Surface-Alien Skip, Non-Respawning President Run-Softlock & Gravity Well Friendly-Fire on Abductees
- **Files & Lines:**
  - `CampaignManager.java:854-880,971-1006,1028-1047`, `CampaignBridge.java:136-145`
  - `apktool_out\res\raw\level1.bin` (`code 223` = 6 Bunker hostages, `code 235` = 167 surface/world RandomAlienHostages, `code 229` = 1 President at `(1045,33)`)
  - `RebornShipSystems.java:1901-1925` (`updateGravityWell`)
- **Three Verified Defects:**
  1. **Skipping Bunker Kin Rescue on the Surface:** `level1.bin` contains **167 `RandomAlienHostage` spawners (`code 235`, 33% active = ~55 aliens/run)** across `tileX = 4..1143, tileY = 1..39`. Because `getCh5RescuedKinCount()` reads global `GameScreen.game.numRescuedAliens` (`CampaignManager.java:994`), rescuing 5 surface aliens during Ch.1–Ch.4 of the same run (or before entering the Bunker in Ch.5) **instantly clears "FREE 5 CAGED KIN IN BUNKER" on Frame 1 of Ch.5 in open sky**, playing Hale's *"ALL FIVE COMRADES ARE FREE!"* dialogue before the player ever descends into the Vault!
  2. **Early/Continue President Desync & Non-Respawn:** `ObjPresident` (`code 229`, `respawnType = 0`) spawns **once per run** at `(1045, 33)`. If the player abducted Hale earlier in the same run (during Ch.1–Ch.4) OR resumed a `savegame.bin` where `Mission 40` is already complete (`status == 0`), `onPresidentAbducted()` was ignored (`chapter != 5`), and **`processChapter5()` never checks `CampaignBridge.isVanillaMissionComplete(40)`** — making Ch.5 uncompletable for the rest of that run!
  3. **Gravity Well Friendly-Fire Kills Abductees (`RebornShipSystems.java:1903`):** While every module's damage loop guards `if (obj.isAbductionTarget) continue;`, `updateGravityWell()`'s **pull phase (`L1901-1924`) omits `obj.isAbductionTarget`!** It yanks `ObjPresident` and `ObjAlienHostage` at `22 m/s` straight into pulled tanks/vehicles, instantly squashing/killing them (`ObjHuman.notifyCollision -> collCrush`) and permanently deleting President Hale for that run!
- **Fix:** (1) Increment a dedicated Ch.5 Bunker kin counter only when rescued inside Bunker bounds (`tileX >= 990 && tileY >= 16`) or via `Mission 27`; (2) check `CampaignBridge.isVanillaMissionComplete(40)` inside `processChapter5()` (and track a per-run `presidentExtractedThisRun` flag); (3) add `|| obj.isAbductionTarget` to `RebornShipSystems.java:1903`.

---

### `[P1-08]` Late-Run Boss Bolts Scale to `144–168 m/s` (`>2.5×` Screen Width/sec) Due to Vanilla `fpDifficulty` Velocity Scaling
- **Files & Lines:** `ObjBullet.java:25,38-47`, `RebornBosses.java:1545-1551`
- **Proof:**
  - `ObjBullet.initNewObj()` spawns `eTypeHeli` (`id 2`) with base speed `120 m/s` multiplied by `fpDifficultyScale = linearInterpolate(game.fpDifficulty, 1.0, 2.0)` (`ObjBullet.java:40-45`). Once `game.progress >= 500` (`fpDifficulty = 1.0`, standard late-run / Ch.4–Ch.6), every `ObjBullet.spawn(eTypeHeli, ...)` starts at **`240 m/s`**!
  - `RebornBosses.fireBossBoltVolley()` (`L1550-1551`) only scales `b.fpVel` by `speedPerc` (`60% / 64% / 70% / 66%`), yielding **`144 m/s` (Valkyrie), `153.6 m/s` (Icarus), `168 m/s` (Nightshade), and `158.4 m/s` (Archon)** — **double the intended `72–84 m/s`** and crossing a `60m` screen in `0.35s`!
- **Fix:** Override `b.fpVel` directly from normalized `tempRotDir * BOSS_BOLT_SPEED_FP[activeBossId]` (e.g. `72–84 m/s` constant regardless of `game.fpDifficulty`), and explicitly set `b.fpLifeTime = 163840` (`2.5s`) instead of inheriting vanilla's `120s` lifetime bug (`ObjBullet.java:47`).

---

### `[P1-09]` Talonator Kinetic Impact Crater Double-Fires on Heavy Boss Throws (+ Fires on Held Slams)
- **Files & Lines:** `RebornShipSystems.java:731-736,1299-1316`, `RebornBosses.java:1788,1909-1915`
- **Execution Trace:**
  1. Frame `N`: Talonator throws a Tank/Boulder (`mass >= 3.0`, `thrownCraterArmed[i] == true`) at a boss.
  2. `RebornBosses.checkBossCollisions()` (`L1909`) calls `RebornShipSystems.onBossClawHit(obj.fpPos, applied, true)` -> immediately triggers **`triggerTalonatorCrater(hitPos)` (Crater #1)** — without clearing `thrownCraterArmed[i]`.
  3. `RebornBosses.java:1913-1915` halves/reverses `obj.fpVel` and deals `16777216` damage, destroying the thrown object (`obj.deleted = true`).
  4. Frame `N+1`: `RebornShipSystems.updateThrownTracker()` (`L1299-1301`) sees `obj.deleted && thrownCraterArmed[i]` -> **fires `triggerTalonatorCrater(obj.fpPos)` a SECOND time (Crater #2, 6 total AoE hits + double SFX/VFX)**! (Even if `obj` survives, speed drops below `45%`, also firing Crater #2 at `L1313-1315`!)
  5. Additionally, `RebornBosses.java:1788` passes `isHeavy` from **held-object Claw Whip-Slams**, triggering craters every `0.65s` without ever throwing the object (contradicting `BALANCE_SPEC.md:173`: *"throwing any object mass >= 2.0"*).
- **Fix:** Disarm `thrownCraterArmed[slot] = false` inside `onBossClawHit()` (passing `obj` or matching position), and pass `isHeavyThrow = false` on non-thrown slams at `RebornBosses.java:1788`.

---

### `[P1-10]` Helicopter 3-Hit Override Breaks `Precision Lance` / `Micro-Swarm` Spec Balance + Shielded `ICARUS` Multi-Frame Piercing
- **Files & Lines:** `RebornShipSystems.java:1818-1836,2053-2075,2233-2244`, `RebornBosses.java:1962-1970`, `ObjHelicopter.java:85`
- **Proof:**
  1. **Helicopter Instant-Kill Override (`RebornShipSystems.java:2233-2244`):** Vanilla `ObjHelicopter` has `numHitsToDestroy = 10` (`ObjHelicopter.java:85`). `applyHitsToEnemy()` overrides `objType == 8` to explode at **`>= 3` hits**:
     - `Precision Lance` passes `hits = 3` (`L1834`) -> **1 single bolt 1-shots a Hard Army Chopper** (up to 4 Hard Choppers killed per 1 cast!).
     - `Micro-Swarm` passes `hits = 2` (`L2070`) -> **2 seekers (`4 >= 3`) kill a Hard Chopper** instead of `BALANCE_SPEC.md:146`'s specified 3 seekers.
  2. **Shielded `ICARUS` Bolt/Seeker Piercing (`RebornBosses.java:1962-1970`):** When `ICARUS` has its Energy Shield active, `applyBossDamageInternal()` returns `0` -> `applyModuleHitToBoss()` returns **`false`**. Because `Precision Lance` (`L1825`) and `Micro-Swarm` (`L2060`) only deactivate their projectile when `hitBoss == true`, **all bolts and seekers fly straight through Icarus's shield, spawning shield-deflect spark bursts and metallic clang SFX on EVERY SINGLE FRAME across its 9m hitbox**!
- **Fix:** Scale `applyHitsToEnemy` on `objType == 8` cleanly to `ObjHelicopter.numHitsToDestroy` (`10`), and have `applyModuleHitToBoss()` return `true` (consuming the bolt/seeker cleanly with 1 deflect spark) when blocked by `ICARUS`'s shield.

---

## Part 3: `P2-POLISH` Findings

### `[P2-01]` `SOLARIS-0` `ship6_hull` & `ship6_claw` Visual-to-Socket Geometry Mismatches
- **Files & Lines:** `ShipBridge.java:1036-1164`, `ObjPlayer.java:26-27,133,138`, `CollData.java` (`animSet 150, 155`), `saucerblack.idx` (`90x52`, `50x52`), `assets/packed/ship6_{hull,claw}.webp`.
- **Measurements (`1x` = `8 px/m`):**
  - **Hull:** `CollData[150]` bounds are `x ∈ [-4.88m, +5.13m]` (`10.0m`), `y ∈ [-2.38m, +2.00m]` (`4.38m`). `ship6_hull` draws at `13.28m × 6.64m` (solid `12.21m × 5.91m`, `±6.11m × ±2.96m`) — outer `~1.0m` golden wings overhang horizontally and belly extends `0.96m` past `collBody` / `cfpChainAttachOffsetDown (+2.00m)` (visually acceptable halo, minor clip).
  - **Claw:** `CollData[155]` circle is `r = 2.44m` centered at `(+0.06m, +0.75m)`, with chain socket at `cfpClawAttachOffset = -2.25m` and grab point at `cfpClawGrabOffsetY = +1.20m`. `ship6_claw` (`256x256`, solid `y=10..241`) draws at `7.15m` open (`1.10x`), putting its top socket pixel at **`-3.30m` — `1.05m` ABOVE `cfpClawAttachOffset` (`-2.25m`)**, overlapping chain link 9. Furthermore, `ship6_claw` is a single static open-prong texture (`paintCustomShipClaw` only scales `1.10x -> 0.95x` when closed; prongs never visually close on held targets).

### `[P2-02]` `PHASE FOCUS` (`0.55×` Time Slow) Does Not Slow Boss Movement, Attack Timers, or Archon Beam Sweep
- **Files & Lines:** `GameLogic.java:307-316,437-439`, `World.java:603-605`, `RebornBosses.java:740-750`
- **Detail:** `RebornShipSystems.beginObjDt/endObjDt` slows `GameObj`s (`ObjBullet`, `ObjRocket`, tanks, choppers), so boss projectiles slow to `0.55x`, but `RebornBosses.process()` runs after `endObjDt()` at raw `GameApp.fp_deltatime` (`1.0x`), so the boss itself moves, telegraphs, and sweeps Archon's beam at full speed during Phase Focus.

### `[P2-03]` Mustax `+2` Durability Boosts Non-Vehicle Props & Re-Boosts Same Vehicle After 16 Grabs
- **Files & Lines:** `RebornShipSystems.java:618-636`
- **Detail:** `onClawGrab()` checks `obj.objType == 4 && obj.numHitsToDestroy > 0`, which matches ALL `ObjInteractive` props (crates, boulders, hay bales, oil drums, detached signs) rather than vehicles only; and `mustaxBoostedUids` is a 16-entry circular buffer, so grabbing 16 other objects evicts a vehicle's `uid` and allows re-stacking `+2` durability indefinitely.

### `[P2-04]` Hangar `last_ship` Reverts Newly Purchased Ship When Previewing a Locked Tab
- **Files & Lines:** `ScreenUpgrades.java:566,577-579,734-747,774`
- **Detail:** `last_ship` is set only in `open()`, never updated when buying a ship (`L774`) or switching to another unlocked ship (`L743`). Buying Ship 1 (`MUSTAX`), clicking locked Tab 5 (`SOLARIS-0`) to inspect it, then tapping `Next` runs `close() -> ship = last_ship` -> silently reverts active ship back to Ship 0 (`SCOUT`).

### `[P2-05]` `Pause -> End Game` Skips `RebornBosses.reset()`, `RebornShipSystems.resetAll()` & `CampaignBridge.onGameOver()`
- **Files & Lines:** `GameScreen.java:571-579`, `GameLogic.java:277-280`
- **Detail:** `notifyEndGame()` only sets `gameState = 0` without resetting Reborn singletons or saving campaign state. Safe on next `newGame()`, but leaves stale boss/module static state while on Main Menu and drops any un-flushed campaign state.

### `[P2-06]` Archon Barrier Frozen Mid-Stagger & Ch.1 `Mission 13` Failure-Inside-Zone Quirk
- **Files & Lines:** `RebornBosses.java:1098-1120,2083-2101`; `Mission.java:318-324`, `MissionManager.java:709`
- **Detail:**
  - If Archon crosses `65%`/`30%` HP while staggered (`fpStaggerTimer > 0`), `defenseActive = true` activates immediately while `updateBossDefenseState()` is skipped during stagger — extending barrier duration by the remaining stagger time.
  - In Ch.1, if `Mission 13`'s 112.5s timer expires while the player remains inside `tileX <= 50` and the 6th Power Plant building finishes burning down right after timeout (`minGoalObjsStillInLevel == 0`), `Mission 13` resets to `status = 2` and won't auto-complete until the player flies east past `tileX = 50` and back west (`onPlaceChange()` triggers `mDetectTypes & 4` auto-start -> `0 >= 0` -> success).

### `[P2-07]` Dead Unreferenced Public APIs & Legacy v5 `savegame.bin` Resume Leak
- **Files & Lines:** `GameApp.java:63-65,202`, `ObjRocket.java:257-261`; unreferenced methods in `RebornBosses` (`damageBossFromReflect`, `onModuleTacticalEffect`, `cancelPendingBoss`) and `RebornShipSystems` (`onBossDefeated`, `tryActivateModuleFromGamepad`).
- **Detail:** A player upgrading directly from Overdrive v5 has `options.bin` version `6` (`upgradingFromPreviousVersion == false`) and a `savegame.bin` version `4` — so `continueGameAvailable` stays `true` on first REBORN boot, allowing them to resume a pre-migration v5 run (carrying over v5 `ObjPlayer` HP/stats and world entities, including vanilla `ObjRocket.java:261`'s unguarded `this.targetObj.numMissilesFiredAtMe` NPE if a subtype-7 missile has `targetObj == null`). Clearing `savegame.bin` inside `sanitizeV5EconomyOnFirstMigration()` eliminates this vector cleanly.

---

## Part 4: Full Verification Matrix (What Passed vs. Failed)

### A. Six Ship Passives & Physics Hooks (Traced End-to-End in `verify_reborn_v1_jadx`)

| Ship | Mechanic | APK Hook Site | Status | Notes |
|---|---|---|---|---|
| **0 `SCOUT`** | `1.30×` chain snap speed | `ChainLink.java:142,151` -> `getChainSnapRate` | **PASS** | Active on expand & collapse |
| **0 `SCOUT`** | `9 HP` empty claw lash (`>20 m/s`) | `RebornBosses.java:1827` -> `getEmptyClawLashBossDamage` | **PASS** | Correctly deals 9 HP (vs 7) |
| **0 `SCOUT`** | Empty claw rocket swat (`2.6m`, `0.8s` CD) | `RebornShipSystems.java:1165-1175` | **PASS** | Sets `ignoreObjID = player.uid`, detected by `RebornBosses:1853` (`26 HP` + shatter + `1.8s` stagger) |
| **1 `MUSTAX`** | `-25%` collision impact damage | `ObjPlayer.java:1550` -> `scalePlayerCollisionDamage` | **PASS** | `(damage * 3) >> 2` applied cleanly |
| **1 `MUSTAX`** | `+2` held-vehicle durability | `ObjPlayer.java:1167` -> `onClawGrab` | **PARTIAL (`P2-03`)** | Works on vehicles, also hits all `ObjInteractive` props & 16-slot ring buffer re-boostable |
| **1 `MUSTAX`** | `1.28×` throw vel & `+20%` boss slam/throw | `ObjPlayer.java:1198`, `RebornBosses.java:1772` | **PASS** | Verified in `onClawRelease` & `getBossClawDamageMultiplierFP` |
| **2 `HORNET`** | `>=85%` top speed `-30%` bullet/blast dmg | `ObjPlayer.java:1560` -> `scalePlayerPointDamage` | **PASS** | `(damage * 7) / 10` on `bulletHit \|\| explosionHit` |
| **2 `HORNET`** | `1.24×` chain reach & `1.38×` inertia | `ChainLink.java:94`, `ObjPlayer.java:819` | **PASS** | Active at usage sites (ART `static final` safe) |
| **2 `HORNET`** | Anti-air snap-hit (`±4m` chopper throw) | `RebornShipSystems.java:1319-1336` | **FAIL (`P1-05`)** | Kills chopper, but zeros `thrownTtl[i] = 0`, breaking Elite Drop attribution |
| **3 `TALONATOR`** | `1.35×` grab radius & `0.96` zero heavy drag | `ObjPlayer.java:1154,298,819` | **PASS** | `attachToPlayer` sets `fpMovementSpeedSlow` + `HEAVY_INERTIA_MULT_FP = 1.25x` |
| **3 `TALONATOR`** | `7.5m` Kinetic Crater (`mass >= 2.0`) | `RebornShipSystems.java:733,1301,1315` | **FAIL (`P1-09`)** | Double-fires on heavy boss throws; also fires on non-thrown heavy slams |
| **3 `TALONATOR`** | `+25%` boss stagger duration | `RebornBosses.java` -> `getBossStaggerMultiplierFP` | **PASS** | Applied in `applyStagger()` |
| **4 `XENOCLAW`** | `0.50s` rapid abduction (`2×`) | `ObjPlayer.java:1114` -> `getAbductPauseTime` | **PASS** | `32768` FP (`0.50s` vs vanilla `1.00s`) |
| **4 `XENOCLAW`** | Bio-Siphon (`+8` abduct / `+7` boss / `+4` throw, `2s` ICD) | `ObjPlayer.java:1134`, `RebornBosses.java:1788,1909`, `Obj*.onEnemyDestroyed` | **PARTIAL (`P1-05`)** | Abduct & boss heals work; `+4` throw heal misses ALL `ObjHuman` kills and most Chopper/Burning-Tank kills |
| **5 `SOLARIS-0`** | `12.0s` Solar Aegis Auto-Parry (`4.5m`) | `RebornShipSystems.java:1187-1197` | **PASS** | Cleanly reflects incoming enemy/boss missile (`26 HP` + shatter) |

### B. Campaign Progression, Save/Continue & Exploits Audit

| Scenario | Verdict | Exact Outcome / Guard Status |
|---|---|---|
| Legacy v1–v5 `missions.bin` on New Game | **PASS** | `GameLogic.newGame()` calls `MissionManager.reset()`, wiping all 41 mission statuses to `2` (`eMissionNotStarted`) — no softlock |
| Legacy v5 `options.bin` first-boot migration | **PASS** | `sanitizeV5EconomyOnFirstMigration()` revokes Ship 5 & Weapon 5, clamps ammo, normalizes `>15,000 cr -> 5,000 cr` once; leaves ships `0..4` intact |
| Early `SOLARIS-0` buy/equip before Ch.6 | **PASS** | `ShipBridge.interceptUpgradesControl` blocks `ctrlUpgrade[0][1]`; `ScreenUpgrades.close()` & `saveData()` revert locked `ship` to `last_ship`; `CampaignManager.tryLoadFromFile` enforces `bp6 => ch == 7` |
| Chapter Bounty double-claim (`Ch.1..Ch.6`) | **PASS** | `bountyClaimedMask` persisted atomically in `reborn_campaign.bin`; `completeChapter*()` checks `chapter == CH_*` |
| Simultaneous Touch + Gamepad module fire | **PASS** | `RebornGamepad.processFrame()` sets `fpModuleCooldown > 0` before `GameScreen.process() -> weapon.update()`; `tryActivateCurrentModule()` checks cooldown & decrements ammo synchronously |
| Pause/Resume or Extra Life revive cooldown bypass | **PASS** | Neither resets `fpModuleCooldown` or `fpGlobalBoostCd` |
| Continue Game (`savegame.bin`) cooldown/bounty/boss | **FAIL (`P0-03`)** | Resets ALL cooldowns, wipes active boss, resets `runRematchBountyClaimedMask` -> **infinite Rematch crystal/ammo dupe** |
| Dying mid-boss / during `1.1s` `bossDying` crash | **FAIL (`P0-04`)** | Mid-boss death cleanly cancels boss; dying during `1.1s` `bossDying` freezes `processBossDying()` -> **lost boss victory & Chapter clear** |
| Ch.1 -> Ch.2 -> Ch.3 -> Ch.4 -> Ch.5 -> Ch.6 -> Blueprint | **PARTIAL (`P1-07`)** | Ch.1/Ch.2/Ch.3/Ch.4/Ch.6 triggers & MapScreen drop fallbacks work; Ch.5 allows surface-alien skip & non-respawning President run-softlock |
| Bounds Sweep (`ship=0..5`, `boss=0..3`, `chapter=0..7`, `upgradeLevel=0..9`, `ammo=0..999`) | **FAIL (`P0-06`)** | All Reborn arrays & variable divisions (`RebornShipSystems`, `ShipBridge`, `RebornBosses`, `CampaignManager`, `CampaignHud`, `CommsDialogUI`) verified safe; **1 crash found in `ExtraLifeScreen.java:132` (`saveMeCosts[3]` AIOOBE)** |


---

# Phase 4D — `Grabatron_Reborn_v2.apk` Adversarial Re-Verification Addendum

**Auditor:** `breaker-gameplay` (Adversarial Red-Team QA)  
**Target Build:** `scratch\Grabatron_Reborn_v2.apk` (`39,591,676 B`, decompiled in `scratch\verify_reborn_v2_jadx\sources\com\fgol\`)  
**Verdict:** **NO-GO (1 REMAINING `P0-CRITICAL` EXPLOIT IN `v2`!)** — **`22 / 23` Phase 4A defects VERIFIED FIXED** (`5/6 P0`, `10/10 P1`, `7/7 P2`), **`1` remaining `P0-CRITICAL` (`P0-V2-01`, residual `P0-03` serialization-order bug + stale runstate file)**, **`0` remaining `P1-HIGH`**, **`0` remaining `P2-POLISH`**.

---

## Remaining `P0-CRITICAL` Blocker in `v2`

### `[P0-V2-01]` `CampaignManager.saveRunState()` Writes Rematch Mask & Cooldowns **BEFORE** `RebornBosses.saveRunState()` Calls `finishBossDefeat()` (+ Unconsumed `reborn_runstate.bin`) = Infinite `+1,800 cr` & `+1` Ammo Dupe
- **Files & Lines (`verify_reborn_v2_jadx`):**
  - `com\fgol\reborn\CampaignManager.java:493-523` (`saveRunState`), `525-624` (`loadRunState`), `1175-1209` (`onBossDefeated`)
  - `com\fgol\reborn\RebornBosses.java:361-368` (`saveRunState`), `2204-2249` (`finishBossDefeat`)
  - `com\fgol\game\GameApp.java:175-217` (`saveGame`, `loadGame`)
- **Exact Bytecode Trace (Vector 1 — 100% Deterministic via Normal Home/Lock Button):**
  1. In Sovereign Mastery (`chapter == 6`), player kills `ARCHON-ZERO` Rematch (`bossDying = true`, `fpDyingTimer = 0..1.1s`, `defeatCommitted = false`, `runRematchBountyClaimedMask = 0`, `rematchCooldownMs[3] = 0`, `globalRematchCooldownMs = 0`).
  2. During the `1.1s` `bossDying` crash animation, player presses **Home** or locks screen -> `GameApp.pause() -> autoSave() -> saveGame() -> GameLogic.saveState() -> CampaignBridge.onSaveRunState() -> CampaignManager.saveRunState()`.
  3. **`CampaignManager.java:504-508`** serializes `runRematchBountyClaimedMask = 0`, `rematchCooldownMs[0..3] = 0`, and `globalRematchCooldownMs = 0` into `byteArrayOutputStream` **FIRST**.
  4. **`CampaignManager.java:516`** serializes `RebornShipSystems.saveRunState(dos)` **BEFORE** any boss ammo drop.
  5. **`CampaignManager.java:517`** calls `RebornBosses.saveRunState(dos)`. Inside `RebornBosses.java:365-366`:
     ```java
     if (activeBossId != -1 && bossDying && !defeatCommitted) {
         finishBossDefeat();
     }
     ```
     `finishBossDefeat()` executes:
     - `RebornShipSystems.onBossDefeatedDropAmmo()` (`L2229`) -> `+1` SOLARIS ammo (`1,000 cr` value) **immediately persisted to `reborn_campaign.bin`**!
     - `CampaignManager.onBossDefeated(3, true)` (`L2247`) -> `grantCrystals(1800, ...)` -> **`GameApp.saveOptions()` immediately commits `+1,800 cr` to `options.bin` on disk**, and sets `runRematchBountyClaimedMask = 8`, `rematchCooldownMs[3] = 90000`, `globalRematchCooldownMs = 35000` in RAM **AFTER lines `504-508` already wrote `0, 0, 0` into the buffer!**
     - Bonus side effects mid-`saveGame()`: `L2222` fires explosion SFX `ID 1` while pausing, and `L2224` spawns 2 Blue Crystals into `GameLogic.world.vecObjectList` AFTER `world.saveState()` already finished (losing the 2 Blue Crystals on Continue).
  6. **`CampaignManager.java:519`** atomically writes `reborn_runstate.bin` containing **`runRematchBountyClaimedMask = 0`, `rematchCooldownMs[3] = 0`, `globalRematchCooldownMs = 0`, `activeBossId = -1`**.
  7. Player swipes app out of Recents, relaunches, taps **`CONTINUE GAME`** -> `CampaignManager.loadRunState()` restores `mask = 0` and `CD = 0` -> wait `3.0s` in open sky -> `ARCHON-ZERO` Rematch immediately respawns and pays another **`+1,800 cr` + `+1` ammo** in the same run (**repeatable infinitely**).
- **Exact Bytecode Trace (Vector 2 — Stale `reborn_runstate.bin` After Load / Boss Payout):**
  - Neither `GameApp.loadGame(false)` (`L198-217`) nor `CampaignManager.loadRunState()` (`L525-624`) consumes/deletes `reborn_runstate.bin` on load, and `CampaignManager.onBossDefeated()` (`L1175-1209`) never updates or deletes `reborn_runstate.bin` after committing crystals to `options.bin`. If a player minimizes with `ARCHON-ZERO` at `10 HP`, resumes, kills it (`+1,800 cr` saved to `options.bin`), and force-stops/crashes before the next `onPause`, relaunching reloads the stale `bossHp = 10, mask = 0` runstate.
- **Surgical 2-File Fix (ZERO smali changes needed!):**
  1. **`RebornBosses.java`:** Add `public static void flushDyingBossBeforeSave()` (committing `finishBossDefeat()` cleanly when `activeBossId != -1 && bossDying && !defeatCommitted`, ideally passing a `boolean silentPauseCommit` so it skips spawning unserialized crystals / explosion SFX while app is pausing).
  2. **`CampaignManager.java`:**
     - Call `RebornBosses.flushDyingBossBeforeSave()` at the **very start** of `saveRunState()` **BEFORE** writing `runRematchBountyClaimedMask`, `rematchCooldownMs[]`, `globalRematchCooldownMs`, and `RebornShipSystems.saveRunState()`!
     - In `loadRunState()`, call `deleteRunStateFiles()` immediately after reading `reborn_runstate.bin` (consume-once semantics), AND in `onBossDefeated()` call `deleteRunStateFiles()` right after `save()` so no stale pre-kill `reborn_runstate.bin` ever survives a force-stop/crash after payout (any reload of a stale `savegame.bin` then hits the strict `runRematchBountyClaimedMask = 0x0F` + `45s` CD anti-exploit floor!).

---

## Phase 4D Full Verification Matrix (All 23 Phase 4A Findings in `verify_reborn_v2_jadx`)

| ID | Phase 4A Severity | v2 Status | Exact `verify_reborn_v2_jadx` Proof |
|---|---|---|---|
| `P0-01` | `P0-CRITICAL` | **FIXED** | `RebornShipSystems.java:1429-1443,1949-1990,2058-2075`: full 360° boss lock (no `bp[1]>=beamStart[1]` reject, no `±55°` clamp), emits from `player.fpPos[1]` when boss is above, `270°/s` tracking + 8-point dense beam sampling; `RebornBosses.java:62` `SKY_MIN_Y = 20.0m`. `FixedPoint.asinLut:68` clamps `>=12582912` safely. |
| `P0-02` | `P0-CRITICAL` | **FIXED** | `ShipBridge.java:43,598-658,1094-1131`, `CampaignManager.java:47,382-430,474-485`, `ScreenUpgrades.java:580,746,781`: isolated `shipAmmoByShip[6]` persisted in `reborn_campaign.bin` v2; arbitrage & paid-charge deletion both dead. |
| `P0-03` | `P0-CRITICAL` | **FAIL (`P0-V2-01`)** | `GameLogic.java:1098,1147-1150` hooks + `reborn_runstate.bin` + anti-exploit floor work for normal pause/continue, **BUT** `CampaignManager.saveRunState:504-517` serializes rematch mask/CDs BEFORE `RebornBosses.saveRunState:366` calls `finishBossDefeat()`, re-opening infinite `+1,800 cr` + `+1` ammo dupe! |
| `P0-04` | `P0-CRITICAL` | **FIXED** | `RebornBosses.java:646-655,757-767,2199,2206-2209`: `bossDying` ticks during `gameState == 3`, commits immediately on `losingLastLife` / exit from states `2/3`, guarded by idempotent `defeatCommitted`. |
| `P0-05` | `P0-CRITICAL` | **FIXED** | `ShipBridge.java:1133-1207` + `RebornShipSystems.java:1497-1501,1571-1572`: verified all 8 vanilla shooter classes (`ObjTank`, `ObjArmyHelicopter`, `ObjMissileLauncher`, `ObjSoldier`, `ObjKempyCommando`, `ObjCop`, `ObjFarmer`, `ObjRedneck`) use countdown timers (`-= dt`) and matching `objClass`/`objType`; weapon fire & bursts frozen cleanly for 3.0s. |
| `P0-06` | `P0-CRITICAL` | **FIXED** | `ExtraLifeScreen.java:52,71,99,138,143,165-173`: `gameState == 2` double-tap guard, `0 <= numSaveMes < length` bounds guard, `0` `FrontEnd.screenIAP` refs. |
| `P1-01` | `P1-HIGH` | **FIXED** | `RebornBosses.java:98-99,2759-2792`: elliptical `BOSS_HIT_HALF_W/H` measured against packed WebP opaque bounds (`<= 0.54m W`, `<= 0.12m H` delta across all 4 bosses). |
| `P1-02` | `P1-HIGH` | **FIXED** | `RebornBosses.java:2740-2757`: unified `getBossMuzzleWorldPos()` (`±34% W, +12.5% H` honoring `bossFacingRight`) shared across all 7 telegraph/attack/render call sites. |
| `P1-03` | `P1-HIGH` | **FIXED** | `RebornBosses.java:86,88,1575,2381-2435`: collision radius tightened `3.80m -> 2.20m` matching `1.60m` zoom-scaled 9-line perpendicular visual beam. |
| `P1-04` | `P1-HIGH` | **FIXED** | `ObjPlayer.java:1413,1560-1563`: `<= 0` guard in both `inflictPointDamage` (post-`scalePlayerPointDamage`) and `inflictDamage`. |
| `P1-05` | `P1-HIGH` | **FIXED** | `RebornShipSystems.java:176,747-794,812-871,1061-1074,1210-1215`, `ObjHelicopter.java:468,492`, `ObjHuman.java:741,783,806`, `ObjInteractive.java:809`, `ObjObstacle.java:523`: 24-slot `clawTaggedUids` (`GameObj.nextUID >= 1000`, never `0`), Hornet preserves `thrownTtl`, module hits untag UIDs. |
| `P1-06` | `P1-HIGH` | **FIXED** | `RebornShipSystems.java:796-810,860`: replaced leaky static counter with live `countActiveBoostOrbsInWorld()`. |
| `P1-07` | `P1-HIGH` | **FIXED** | `CampaignManager.java:896,1013-1064`, `CampaignBridge.java:124-146`, `RebornShipSystems.java:1747`: `-275` RLE parse of `level1.bin` confirms all 6 Bunker AlienHostages at `(1009..1142, 23..36)` (`>= 990, >= 16`) & 143 surface aliens rejected; `presidentExtractedThisRun` + Mission 40 checked; Gravity Well checks `!isAbductionTarget`. |
| `P1-08` | `P1-HIGH` | **FIXED** | `RebornBosses.java:101,1515-1526`: fixed `BOSS_BOLT_SPEED_FP = {72, 76, 84, 80} m/s` and `fpLifeTime = 2.5s`, immune to `fpDifficulty` scaling. |
| `P1-09` | `P1-HIGH` | **FIXED** | `RebornBosses.java:1750` (`isHeavyThrow=false` on held whip-slam) + `RebornShipSystems.java:591-608` (disarms `thrownCraterArmed` within 16m before `triggerTalonatorCrater`). |
| `P1-10` | `P1-HIGH` | **FIXED** | `RebornShipSystems.java:1890,2091-2099` (`GameObj.inflictPointDamage:1653-1655` confirms `i<<22 == i` hits vs `ObjHelicopter.numHitsToDestroy == 10`: 4 Lance bolts / 3 Swarm seekers); `RebornBosses.java:584,2008-2020` (`DMG_RESULT_SHIELD_BLOCKED` consumes projectiles + 150ms clang throttle). |
| `P2-01` | `P2-POLISH` | **FIXED** | `ShipBridge.java:934-971,1006`: removed `bankLean` desync, synced `fpFadeAlpha`, `0.90x/1.00x` claw scale + turquoise-gold closed plasma clamp arc. |
| `P2-02` | `P2-POLISH` | **FIXED** | `RebornBosses.java:785-793`: scales boss `dt` by `0.55x` during `RebornShipSystems.isPhaseFocusActive()`. |
| `P2-03` | `P2-POLISH` | **FIXED** | `ShipBridge.java:1209-1219` (`isVehicleForMustax`) + `RebornShipSystems.java:174,487` (`64`-slot UID ring). |
| `P2-04` | `P2-POLISH` | **FIXED** | `ScreenUpgrades.java:745,780`: updates `last_ship` on unlocked tab select and ship purchase. |
| `P2-05` | `P2-POLISH` | **FIXED** | `GameLogic.java:277-281` -> `CampaignBridge.onEndGame()` -> resets Campaign/Bosses/ShipSystems + deletes runstate. |
| `P2-06` | `P2-POLISH` | **FIXED** | `RebornBosses.java:1115-1121,2142-2164` (`pendingArchonBarrier`) + `CampaignManager.java:828-840` + `CampaignBridge.java:217-263` (`Mission.stopSuccess` fallback). |
| `P2-07` | `P2-POLISH` | **FIXED** | `ShipBridge.java:878-882` deletes legacy `savegame.bin`/`reborn_runstate.bin` during first-boot `autoLoad()` BEFORE `GameApp.java:64` checks `loadGame(true)`. |


---

# Phase 4F — Final `Grabatron_Reborn_v2.apk` Closure Verification

- **Target Build:** `scratch\Grabatron_Reborn_v2.apk` (`39,591,676 B`, `classes2.dex` `208,376 B`, decompiled in `scratch\verify_reborn_v2_jadx\`)
- **`P0-V2-01` Status:** **VERIFIED FIXED (CLOSED)**
  - `CampaignManager.java:493-527`: calls `RebornBosses.flushDyingBossBeforeSave()` **before** `SAVE_LOCK` and before serializing `runRematchBountyClaimedMask`, `rematchCooldownMs[]`, `globalRematchCooldownMs`, `RebornShipSystems.saveRunState()`, and `RebornBosses.saveRunState()`.
  - `RebornBosses.java:361-371,2212-2259`: `flushDyingBossBeforeSave()` executes silent `finishBossDefeat(true)` (strictly idempotent via `defeatCommitted`; skips pause-time SFX/VFX/post-`world.saveState()` crystal spawns; preserves score/ammo/campaign commit; normal gameplay `finishBossDefeat(false)` untouched).
  - `CampaignManager.java:626,1189,1195,1199,1204,1218`: `deleteRunStateFiles()` consumes `reborn_runstate.bin` on every `loadRunState()` and purges stale runstate files on every boss defeat (all 4 story bosses + Sovereign Mastery rematches).
- **Final Score:** **`23 / 23` Phase 4A/4D findings CLOSED** (`0` P0-CRITICAL, `0` P1-HIGH, `0` P2-POLISH).
- **FINAL VERDICT:** **GO (SHIP READY)**


---

## Phase 5E — Final Red-Team Gameplay, Boss, Ship, Campaign & Economy Audit of Shipped `Grabatron_Reborn_v3.apk`

- **Audit Target:** Actual decompiled shipped APK bytecode (`scratch\verify_reborn_v3_jadx\sources\com\fgol\`), cross-checked against `apktool_out\smali_classes2\`, `apktool_out\res\raw\level1.bin` (`-275` RLE binary parse), and packed v3 WebPs (`scratch\reborn\assets\packed\*.webp`).
- **Date:** 2026-12-07
- **Summary Counts:** **`0 P0-CRITICAL` | `3 P1-HIGH` | `2 P2-POLISH`**
- **VERDICT:** **`NO-GO`** — 3 real, proven **`P1-HIGH`** gameplay/economy/save bugs found inside shipped v3 bytecode. **All 3 fixes live purely in Bridge Java helpers (`BossBridge.java`, `ShipBridge.java`, `CampaignBridge.java`) with ZERO vanilla smali changes.**

---

### 1. Confirmed v3 Defects (`P1-HIGH` — Release Blockers)

#### `P1-V3-01` (`P1-HIGH`) — Boss Satellite Shadow Proxy Orphaned in `savegame.bin` on Mid-Grab / Mid-Throw Pause -> Continue
- **Files & Execution Trace (`verify_reborn_v3_jadx`):**
  - `BossBridge.java:207-247` (`spawnSatelliteProxy`): allocates a real `ObjInteractive` (`objClass=3`, `subType=36`, `hidden=true`, `numHitsToDestroy=99`, `numHitsToChangeState=99`) in `GameLogic.world`, tracks it in `BossBridge.activeProxies[slot]`, and `attachSatelliteToPlayerClaw()` (`L249-285`) binds `objPlayer.grabbedObj = gameObj; objPlayer.grabbedObjLocked = true;`.
  - `GameLogic.java:1094-1098` (`saveState`): calls `world.saveState(outputStream)` at **`L1094`** **BEFORE** `CampaignBridge.onSaveRunState()` at **`L1098`** calls `RebornBosses.flushDyingBossBeforeSave()` (`RebornBosses.java:706-715`) -> `BossBridge.clearAllSatelliteProxies()`.
  - `GameObj.java:1807, 1837, 1858-1859` + `ObjPlayer.java:1734, 1737` serialize the invisible 99-HP `ObjInteractive` (`hidden=true`, `grabbed=true`, `numHitsToDestroy=99`) AND `player.grabbedObj` index directly into `savegame.bin`.
  - On **Continue Game** (`GameLogic.java:1141-1150`): `world.loadState()` deserializes that invisible 99-HP `ObjInteractive` back into `World.vecObjectList` and re-attaches it to `GameLogic.player.grabbedObj` (`ObjPlayer.java:1805`). Subsequent `RebornBosses.reset()` (`L1149`) and `RebornBosses.loadRunState()` (`L1150`) call `BossBridge.clearAllSatelliteProxies()`, which only iterates `activeProxies[0..3]` — all `null` on cold boot!
- **Player Impact:** Resuming a paused boss fight after grabbing or throwing a Valkyrie Drone / Icarus Relay Pod / Archon Shard leaves an **invisible (`hidden=true`), indestructible (`99 HP`) ghost `ObjInteractive` clamped in the player's claw**. Because `BossBridge.isBossProxyObj(obj)` returns `false` (untracked in `activeProxies[]`), flinging it leaves a permanent invisible 99-HP physical crate in the world that `RebornBosses.checkBossCollisions()` treats as an indestructible weaponized vehicle.
- **Surgical 0-Smali Fix (`BossBridge.java`):** In `BossBridge.clearAllSatelliteProxies()`, after clearing `activeProxies[0..3]`, scan `GameLogic.world.vecObjectList` for any `!obj.deleted && obj.objClass == 3 && obj.subType == 36 && obj.hidden && obj.numHitsToDestroy >= 50`: if `GameLogic.player != null && GameLogic.player.grabbedObj == obj`, call `GameLogic.player.notifyGrabbedObjDeleted()`, then call `obj.requestDelete()`.

#### `P1-V3-02` (`P1-HIGH`) — `ShipBridge.canClawLiftObj()` Checks Static `numHitsToDestroy > 2` Instead of Remaining Hits (`numHitsToDestroy - numDamageHits > 2`), Making "Cracked Canyon Tank" Lift Reduction Unreachable Dead Code
- **Files & Execution Trace (`verify_reborn_v3_jadx`):**
  - `ObjInteractive.java:103, 163-164`: normal `ObjTank` (`objClass=14`, `subType=8`) initializes `numHitsToChangeState=3`, `numHitsToDestroy=4`, `numDamageHits=0`.
  - `GameObj.java:1625-1668` (`inflictCollDamage` / `inflictPointDamage`): taking hits **increments `this.numDamageHits`** (`0 -> 1 -> 2 -> 3 -> 4`) and tests `this.numDamageHits >= this.numHitsToDestroy`. **`this.numHitsToDestroy` NEVER decrements** (stays `4` until death).
  - `ShipBridge.java:1549-1556` (`canClawLiftObj`):
    ```java
    } else if (gameObj.objClass == 14) {
        if (gameObj.subType == 33 || (gameObj.fpPos != null && gameObj.fpPos[0] >= 939524096)) {
            i = 4;
        } else if (gameObj.numHitsToDestroy > 2) {
            i = 3;
        } else {
            i = 1;
        }
    }
    ```
- **Player Impact:** Because `numHitsToDestroy` is always `4 > 2`, the `i = 1` branch is **100% unreachable dead code**. Even after a Tier 1/2 player (Scout or Mustax `<3` claw pips) cracks a Canyon tank's turret (`topDestroyed == true`, `numDamageHits == 3`, 1 hit from destruction), `canClawLiftObj()` still rejects the grab with `"ARMOR TOO HEAVY - UPGRADE CLAW"`, breaking the intended "crack armored Canyon tanks first, then lift & throw" tactical loop.
- **Surgical 0-Smali Fix (`ShipBridge.java`):** Change `else if (obj.numHitsToDestroy > 2)` to `else if ((obj.numHitsToDestroy - obj.numDamageHits) > 2)`.

#### `P1-V3-03` (`P1-HIGH`) — Infinite `1,000 CR` Static Black Relic Fly-By Farming Exploit via `ObjCrystal.fpPos` Magnet/Wibble Drift
- **Files & Execution Trace (`verify_reborn_v3_jadx` + `level1.bin`):**
  - Binary parse of `apktool_out\res\raw\level1.bin` (`boundsMapCode[0]`, code `233`) confirms all 4 static Black Crystal spawners sit at exact tiles **`(71,6)`, `(546,32)`, `(586,37)`, `(1000,35)`**, matching `CampaignManager.STATIC_BLACK_RELIC_TILES` (`CampaignManager.java:97`).
  - `ObjCrystal.java:214-238, 270-326, 352-358`: when the player enters `shipStats.fpMagnetRange` (up to `40m = 2.5 tiles`), `autoCollecting = true` lerps `this.fpPos` to `GameLogic.player.fpPos` over `0.5s` (`L222-236`); on contact (`L335-338`), `collected = true`, then `fpCollectWibble` runs for another **`0.67s`** (`cfpCollectWibbleSpeed = 1.5/s`, `L319-323`) BEFORE calling `awardToPlayer()` — while `updateMovement()` (`L224-230`) **continuously copies `GameLogic.player.fpPos` into `this.fpPos`**.
  - `CampaignBridge.onCrystalAwarded(ObjCrystal)` (`CampaignBridge.java:311-316`) passes **`objCrystal.fpPos`** (now the player's position `~1.17s` later!) to `CampaignManager.onStaticBlackRelicCollected(tileX, tileY)`, which only matches within **`<= 6 tiles`** (`CampaignManager.java:559`).
- **Player Impact:** Flying straight past any Black Relic on Hornet (`65 m/s`), Xenoclaw (`70 m/s`), SOLARIS-0 (`76 m/s`), or upgraded-Speed Scout/Mustax carries `objCrystal.fpPos` **`7.3–8.1 tiles`** away before `awardToPlayer()` fires! `matchStaticRelicSlot()` returns `-1`, **`staticRelicClaimedMask` NEVER sets the bit**, the player still banks **`+1,000 CR`**, and the Black Relic respawns at full `1,000 CR` value on every subsequent run — bypassing the v3 1x Static Black Relic cap.
- **Surgical 0-Smali Fix (`CampaignBridge.java`):** In `onCrystalAwarded(ObjCrystal)` (and `filterCrystalSubType`), read the immutable **`objCrystal.spawner.fpPos`** (falling back to `objCrystal.fpPos` only if `objCrystal.spawner.fpPos == null`).

---

### 2. Minor Observations (`P2-POLISH`, Non-Blocking)

- **`P2-V3-01` (`CampaignManager.java:154, 710, 1673-1723`):** `stage6BBeaconMask` is per-run transient while `stageProgress` persists in `reborn_campaign.bin` (`save()` at `L1715`). Syncing Beacon #0 (`1/3`), ending run, and re-entering resets `stage6BBeaconMask = 0`, allowing Beacon #0 to be synced 3 times to clear Stage 6B. Non-softlocking.
- **`P2-V3-02` (`RebornBosses.java:600, 1228-1232`):** `scaleGameDtForHitStop()` has no external caller; hit-stop uses its built-in boss-only fallback (`dt >> 3`) inside `RebornBosses.process()`. Safe, no freeze/div-by-zero risk.

---

### 3. Verified PASS Systems in Shipped `Grabatron_Reborn_v3.apk`

| Subsystem | Verification Evidence (`verify_reborn_v3_jadx` / Binary) | Result |
| :--- | :--- | :---: |
| **`LIVE-BUG-4` (`RESET PROGRESS` + `End Game` Banking + Zero Zombie `savegame.bin`)** | `OptionsScreen.java:35,64,95` + `CampaignBridge.java:62-105, 490-822` + `GameOverScreen.java:216-254, 291-292` + `GameLogic.java:1170-1175`: crimson button + `ConfirmScreen` Yes/No + full mid-run/front-end wipe preserving audio/dpad/fb + `End Game` crystal/alien banking with `isGameOverSeq` & `scoringLocked` zero-double-bank + `canSave()` returns `false` when `gameState==0`. | **PASS** |
| **Boss Visual vs. Elliptical Hitbox Calibration** | Measured packed v3 WebPs (`boss_valkyrie/icarus/nightshade/archon` `512x256`, `centerOff <= 0.5px`): `BOSS_HIT_HALF_W/H` (`RebornBosses.java:338-339`) calibrated to exact **`90.6%–92.0%`** of opaque pixel bounds across all 4 bosses. | **PASS** |
| **Boss Smali Parity (`damageBossFromReflect`, Nightshade Mirages, Mid-Boss Powerup Cap)** | Confirmed clean bytecode in `RebornBosses.smali:6080-6165` (`if-lez p0`) and clean-room `hitMirageReal`; `BossBridge.enforceMidBossPowerupCap` (`L325-345`) only caps vanilla `subType 2/4`, preserving Reborn Boost Orbs (`subType 10..12`). | **PASS** |
| **5 Meridian World Barriers + Drop-Zone Clearance Locks** | `CampaignManager.java:311-359, 482-492, 1342-1471`, `MapScreen.java:149`, `MissionManager.java:505-512` + `level1.bin` StartArea parse (`255/252/249/250/251`): all 5 barriers match drop-zone gates; vanilla-unlocked `PowerPlant` blocked until Stage 1B + PWR 20; `allowDropZoneAutoComplete` prevents premature M13/M29 skips. | **PASS** |
| **22 Stages (`1A..6C`) & Spawner Density + v2->v3 Save Migration** | `level1.bin` parse confirms `106–1,078` spawner tiles in every stage box, `6` underground bunker `AlienHostage(223)` (`x>=1009, y>=23`) for 5-kin goal, `President(229)` at `(1045,33)`, `2` surface `RandAlienHostage(224)` (`y<=15`) safely excluded; `CampaignManager.tryLoadFromFile` (`L809-943`) cleanly migrates v1/v2 saves to v3; `P0-V2-01` Continue seal intact (`GameLogic.java:1147-1150`). | **PASS** |
| **Unified `PWR`, `+12 Max HP/pip`, `SOLARIS-0` Gold Chain, Claw Capacitor, Zero-Self-Damage, Reachable Boosts, Touch Badges** | `ShipStats.java:41-42, 82, 87` (`max = 418 << 16`, matches `ShipBridge.getMaxPossibleShipHealth()`); `ObjPlayer.java:318` gold chain tint (`-9080` / `-1` reset); `RebornShipSystems.java:330-435, 466-527, 790-887, 1528, 1895, 2055, 2100`; `PlatformBridge.java:101-127, 225, 332` (`boostTouchSuppressPointerMask` prevents claw drop on badge tap). | **PASS** |
| **Economy Caps (Linear Alien Rescue + Repeat Vanilla Mission Cap)** | `CampaignBridge.computeLinearAlienBonus` (`min(800, N*40)`) wired in `GameOverScreen.java:234-237, 253`; `claimVanillaMissionFirstClear` (`firstClearMissionMask` 64-bit persisted in `reborn_campaign.bin` v3) caps repeat vanilla mission spawns to 1x Blue (`250 CR`). | **PASS** |
| **Zero Div-by-Zero / OOB / NPE Static Audit** | Automated scan of all variable `/` and `%` across all 9 v3 Reborn/Bridge classes confirmed 100% guarded divisors (`bossMaxHp > 0`, `desiredSatCount > 0`, `textWidth > 0`, etc.). | **PASS** |

- **FINAL PHASE 5E VERDICT:** **`NO-GO`** until **`P1-V3-01`**, **`P1-V3-02`**, and **`P1-V3-03`** are patched (all 3 are clean, zero-smali Bridge Java fixes).


---

## Phase 5E Final Re-Verification Addendum — Shipped `Grabatron_Reborn_v3.apk` (Rebuilt `18:25:04`)

Re-audited the refreshed decompilation (`scratch\verify_reborn_v3_jadx\sources\com\fgol\game\`, timestamp `18:25:30`) of the final rebuilt `Grabatron_Reborn_v3.apk` (`39,673,928 B`):

| ID | Severity | Status | Verified Proof in Shipped `verify_reborn_v3_jadx` |
| :--- | :--- | :---: | :--- |
| **`P1-V3-01`** | `P1-HIGH` | **FIXED** | `BossBridge.java:304-328` (`clearAllSatelliteProxies`): scans `GameLogic.world.vecObjectList` for orphaned saved proxies (`objClass == 3 && subType == 36 && hidden && numHitsToDestroy >= 50`), detaches `grabbedObj` (`notifyGrabbedObjDeleted()`), clears `lastGrabbedObj`, and calls `requestDelete()`. |
| **`P1-V3-02`** | `P1-HIGH` | **FIXED** | `ShipBridge.java:1549-1560` (`canClawLiftObj`): computes clamped remaining HP `i2 = Math.max(0, numHitsToDestroy - numDamageHits)`; cracked `1–2 HP` Canyon tanks now drop to Lift Tier `1`, fresh tanks stay Tier `3`, Elite/A51 tanks stay Tier `4`. |
| **`P1-V3-03`** | `P1-HIGH` | **FIXED** | `CampaignBridge.java:300-323` (`filterCrystalSubType` & `onCrystalAwarded`): reads immutable `objCrystal.spawner.fpPos` (with safe fallback), sealing the high-speed magnet/wibble Static Black Relic farming exploit across all 4 `level1.bin` relics `(71,6), (546,32), (586,37), (1000,35)`. |

- **FINAL V3 COUNTS:** **`0 P0-CRITICAL` | `0 P1-HIGH` | `2 P2-POLISH`** (non-blocking)
- **FINAL VERDICT:** **GO (APPROVED FOR RELEASE TO TELEGRAM)**


---

## Phase 6 — Final Red-Team Gameplay, 3-Slot Saves, Barrier-Guard & Animation Audit of Shipped `Grabatron_Reborn_v4.apk`

- **Audit Target:** Actual decompiled shipped APK bytecode (`scratch\verify_reborn_v4_jadx\sources\com\fgol\`), cross-checked against `scratch\reborn\src\bosses\com\fgol\reborn\RebornBosses.java` (for JADX-skipped `paintWorld()`).
- **Date:** 2026-12-07
- **Summary Counts:** **`0 P0-CRITICAL` | `2 P1-HIGH` | `0 P2-POLISH`**
- **VERDICT:** **`NO-GO`** — Jumping barrier overflow guards, v4 Boss/`SOLARIS-0` animations, Singularity Beam recoil, v3 regression checks (`P1-V3-01/02/03`), and cross-slot crystal/ship/ammo/mission isolation are **100% PASS**, **BUT** two real, reproducible **`P1-HIGH`** 3-slot save lifecycle bugs were proved in shipped `verify_reborn_v4_jadx` bytecode. **Both fixes are 100% zero-smali pure Java edits (`CampaignBridge.java`, `CampaignManager.java`, `PlatformBridge.java`).**

---

### 1. Confirmed v4 Defects (`P1-HIGH` — Release Blockers)

#### `P1-V4-01` (`P1-HIGH`) — Switching Into a Save Slot With an Unfinished Mid-Run Save (`continueGameAvailable == true`) Never Prompts `Continue Saved Game?`, Silently Hijacks `MapScreen`/Hangar Launches, Causes `ShipStats` Desync, and Pops Wrong `ScreenStack` Entry
- **Files & Execution Trace (`verify_reborn_v4_jadx`):**
  1. `CampaignBridge.switchActiveSaveSlot(int)` (`CampaignBridge.java:1605`) sets `GameApp.continueGameAvailable = GameApp.loadGame(true);` while on `SaveSlotsScreen` (returns `true` if target slot has a paused/minimized mid-run `slotN_savegame.bin` with `continueGame == 1`).
  2. `FrontEnd.screenConfirmContinue` (`FrontEnd.java:524-525`) is **only** pushed inside `FrontEnd.open()` on cold boot (`currentContainer == null`). Returning from `SaveSlotsScreen` to `menuMain` never prompts `Continue saved game? YES / NO`.
  3. Player taps `PLAY -> MapScreen -> picks ANY Drop Zone -> ENGAGE` (`FrontEnd.java:644`, `MapScreen.java:161`), OR taps `UPGRADE -> buys/equips a NEW ship -> REPLAY -> MapScreen -> ENGAGE` (`ScreenUpgrades.java:725-728`).
  4. `GameScreen.open()` (`GameScreen.java:427, 434-452`) executes:
     - `GameApp.gameScreen.setShipStats()` (`L427`) — loads the **newly equipped ship's** stats & `isAnims[shipImageSet]`!
     - `newGame()` (`L436`) — initializes the newly selected Drop Zone.
     - `if (GameApp.continueGameAvailable)` (`L439-452`) — **silently overrides the fresh launch!** Calls `FrontEnd.instance.popPreviousScreen()` (`L440`, designed for `screenConfirmContinue`, so it instead pops `cellChooseControls` or even `menuMain` if `choosenControls == true && dpad_enabled == true`), calls `GameApp.loadGame(false)` (`L442` -> `GameLogic.loadState()`), restoring the old `slotN_savegame.bin` run paused on `menuPause` — ignoring the player's `MapScreen` Drop Zone AND mixing the newly equipped ship's `GameApp.shipStats` into the resumed `ObjPlayer`!
- **Player Impact:** After switching to a slot with a saved run, the player has **zero UI way to decline Continue (`NO`)**; selecting any Drop Zone on `MapScreen` silently drops them into the old paused run, and buying/equipping a different ship in Hangar before pressing Play produces a mismatched `ShipStats`/resumed-player hybrid state.
- **Surgical 0-Smali Fix (`CampaignBridge.java` only):**
  1. In `SaveSlotsScreen.controlExecuted()` right after `CampaignBridge.switchActiveSaveSlot(i2)` (`CampaignBridge.java:1357`), if `GameApp.continueGameAvailable` is `true`, push a native `ConfirmScreen("CONTINUE RUN", "RESUME SAVED RUN IN SLOT " + (i2 + 1) + "?", FrontEnd.gfxMenuYes, FrontEnd.gfxMenuNo)` (`dialogContinueSlot`):
     - `ctrlYes` -> `FrontEnd.instance.popDialog(); FrontEnd.choosenControls = false; FrontEnd.instance.doLoadingScreen();` (`[menuMain, saveSlotsScreen]` -> `replaceScreen(textGameLoading)` -> `cellChooseControls` -> `gameScreen`, so `popPreviousScreen()` cleanly pops `cellChooseControls` leaving `[menuMain, gameScreen]`).
     - `ctrlNo` -> `GameApp.continueGameAvailable = false; FrontEnd.instance.popDialog();` (user stays cleanly in front-end ready to start a fresh run).
  2. Belt-and-suspenders guard in `CampaignBridge.onMapOpen()` (`CampaignBridge.java:252`, already invoked by `MapScreen.open()` at `MapScreen.java:56`): set `GameApp.continueGameAvailable = false;` so navigating to `MapScreen` can **never** be hijacked (even if `dialogContinueSlot` was dismissed via hardware Back / Gamepad `B`).

#### `P1-V4-02` (`P1-HIGH`) — Empty / Just-Wiped Save Slots Get Silently Dirtied On Disk (`EMPTY SLOT - NEW GAME` Permanently Turns Into Occupied `1A - 1/6 SHIPS - 0 CR`) Across 3 Paths
- **Files & Execution Traces (`verify_reborn_v4_jadx`):**
  - **Path A (2-Tap Repro Right Inside `SaveSlotsScreen` — Slot 1 Wipe + Click):**
    1. Player wipes Slot 1 via `SaveSlotsScreen -> WIPE -> YES` (`CampaignBridge.wipeSaveSlotConfirmed(0)`, `L1688-1689`) — Slot 1 cleanly shows `EMPTY SLOT - NEW GAME`.
    2. Player taps `SLOT 2`, then taps `SLOT 1` (or while on Slot 2, wipes inactive Slot 1 and taps Slot 1).
    3. `switchActiveSaveSlot(0) -> CampaignManager.reloadForActiveSlot() -> load()` (`CampaignManager.java:683-690`) hits `if (!migrationApplied && activeSlotSafe == 0)` and **unconditionally executes `saveLocked(host)` (`L690`)**, even when Slot 1 has NO `options.bin` and NO `reborn_campaign.bin` on disk!
    4. `SaveSlotsScreen.refreshSlotSummaries()` (`CampaignBridge.java:1358`) immediately reads the freshly written `reborn_campaign.bin` and **flips Slot 1 on-screen from `EMPTY SLOT - NEW GAME` back to occupied `1A - 1/6 SHIPS - 0 CR` + re-enables `WIPE`!**
  - **Path B (App Minimize / Background / Screen-Off on Main Menu While Active Slot Is Empty/Wiped):**
    - Switching to empty Slot 2 sets `PlatformBridge.optionsLoadedOnce = true` (`PlatformBridge.java:605`) and `CampaignManager.loadedOnce = true` (`CampaignManager.java:682`).
    - Pressing Home / switching apps / screen off triggers `GameApp.pause()` (`GameApp.java:81-89`) -> `GameApp.autoSave()` (`GameApp.java:148-153`), which unconditionally calls `saveMissions()`, `saveOptions()` (`PlatformBridge.saveOptionsForSlot()` -> writes `slot2_options.bin`), `saveGame()`, and `CampaignBridge.onAutoSave()` (`CampaignManager.save()` -> writes `slot2_reborn_campaign.bin`). On return, empty Slot 2 is permanently marked occupied (`1A - 1/6 SHIPS - 0 CR`).
  - **Path C (`Options` Audio/Vibration Toggle on Empty Slot OR `Options -> RESET SLOT N`):**
    - Toggling Sound/Music/Vibration in `Options` (`CampaignBridge.handleOptionsControl()`, `CampaignBridge.java:709-715`) calls `PlatformBridge.saveOptionsAtomic()` on an empty slot -> writes `slotN_options.bin` -> marks empty slot occupied.
    - Confirming `Options -> RESET SLOT N` (`CampaignBridge.performConfirmedResetAll()`, `CampaignBridge.java:821-822`) calls `saveOptionsAndMissionsQuietly(); CampaignManager.save();` immediately after wiping, writing fresh `slotN_options.bin` + `slotN_reborn_campaign.bin` so the slot remains shown as occupied (`1A - 1/6 SHIPS - 0 CR`) in `SaveSlotsScreen` instead of `EMPTY SLOT - NEW GAME` (inconsistent with `SaveSlotsScreen -> WIPE`).
- **Surgical 0-Smali Fix (`CampaignManager.java`, `CampaignBridge.java`, `PlatformBridge.java`):**
  1. In `CampaignManager.load()` (`L683-694`): only invoke `sanitizeV5EconomyOnFirstMigration()` + `saveLocked(host)` on Slot 1 when Slot 1 actually has a pre-existing `options.bin` / `options.bin.bak` on disk (`PlatformBridge.peekSlotOptionsSummary(0, tmp)` returns `true`). If Slot 1 is empty/wiped, simply set `migrationApplied = true;` without calling `saveLocked(host)`.
  2. In `CampaignBridge.performConfirmedResetAll()` (`L812-822`): align with `wipeSaveSlotConfirmed()`: call `CampaignManager.resetCampaignDataToEmpty(); PlatformBridge.deleteSlotFiles(getActiveSlotSafe());` instead of re-writing empty `options.bin` + `reborn_campaign.bin`.
  3. In `CampaignBridge.onAutoSave()` (`L60-62`) and `PlatformBridge.saveOptionsForSlot()` (`L610-624`): skip writing brand-new `reborn_campaign.bin` / `options.bin` for a clean empty slot when no save files exist on disk yet AND in-memory state has zero gameplay progress (`totalCrystals == 0 && bestScore == 0 && ownedShips <= 1 && stageIndex == 0 && stageProgress == 0 && cluesMask == 0 && default upgrades/weapons/map && !(GameScreen.game != null && GameScreen.game.canSave())`).

---

### 2. Verified PASS Systems in Shipped `Grabatron_Reborn_v4.apk`

| Subsystem | Verification Evidence (`verify_reborn_v4_jadx` / Source) | Result |
| :--- | :--- | :---: |
| **3-Slot File Routing, Backwards-Compat & Cross-Slot Isolation (Crystals, Ships, Ammo, Upgrades, Map, Missions, Campaign)** | All 4 `GameApp.java` hooks (`L123, 134, 181, 200`), `PlatformBridge.java` (`L39, 563-671`, 14 `SLOT_WIPE_BASE_FILES`), `CampaignBridge.java` (`L897-912, 1564-1715`), `ShipBridge.java` (`L678-691, 969-971`), and `CampaignManager.java` (`L650-726, 856-861`) strictly route via `getActiveSlotFileName()` / `getSlotFileName()`. Slot 1 uses unprefixed filenames; Slots 2–3 use `slot2_*` / `slot3_*`. Switching slots resets `FrontEnd.defaultOptions() -> ScreenUpgrades.resetData() -> ShipBridge.onResetData()` (clearing `shipAmmoByShip[0..5]`, `shipUpgradesMirror`, `MapScreen.startPointLocked/Id`), `GameApp.loadMissions()` falls back cleanly to `MissionManager.initAchState()` (resetting all 41 missions to `status=2`), and `CampaignManager.reloadForActiveSlot()` clears all campaign state + `CommsDialogUI`. `Options -> RESET SLOT N` and `SaveSlotsScreen -> WIPE` (active & inactive) never touch other slots' files; `sanitizeV5EconomyOnFirstMigration()` is strictly gated to `activeSlotSafe == 0`. **Zero cross-slot crystal/ship/ammo/mission leaks or dupes.** | **PASS** |
| **Jumping Red Barrier & 32-Bit `TiledLevel.worldToScreenPos` Overflow Guards** | Verified `TiledLevel.worldToScreenPos()` (`TiledLevel.java:2119-2126`) 32-bit overflow threshold (`>= ~109–327 tiles`). `CampaignHud.paintWorldBarriers()` (`CampaignHud.java:140-148, 195-211`) strictly guards B1..B4 (`|BARRIER_TILE_X[i] - playerTileX| <= 24`) and B5 (`playerTileX in [968..1172]`, `|16 - playerTileY| <= 24`, endpoints clamped to `[max(px-24, 992), min(px+24, 1148)]`), matching `CampaignManager.processWorldBarriers()` (`L1539-1601`). All 15 `RebornBosses` projections route through `safeWorldToScreenPos()` (`|dx| <= 24 && |dy| <= 24` tiles vs `fpGameCameraX/Y`, `RebornBosses.java:5399-5420`). All transient world VFX in `RebornShipSystems` route through `isNearCameraSafe()` (`|dx| <= 24 tiles`, `RebornShipSystems.java:2595-2604`). `CampaignHud.paintWorldRadarStrip()` (`L308-387, 449-467`) uses overflow-safe 64-bit `long` math. | **PASS** |
| **v4 Boss & `SOLARIS-0` Animations + Singularity Beam Recoil** | `RebornBosses` (`boss_valkyrie_bay_open`, `boss_icarus_pulse`, `boss_nightshade_burn`, `boss_archon_ring` dual CW/CCW + supernova death core, 8-slot debris pool `L5280-5397`) and `ShipBridge` (`ship6_halo_ring`, `ship6_thruster_flare`, 2-state claw spring-overshoot `fpClawSpringTimer`, energy pincer arc, hit-ripple sparks `ShipBridge.java:1011-1381`) are strictly visual-only with zero hitbox drift, zero blend leaks, and guarded divisors. `RebornShipSystems.updateSingularityBeam()` (`L2371-2389`) recoil impulse (`-7.0 m/s`, velocity clamped `±70 m/s`) flows cleanly through swept terrain collision & `processWorldBarriers()` (`2.0m` buffer) with zero terrain/barrier clipping. | **PASS** |
| **v3 Regression Verification (`P1-V3-01 / 02 / 03`) & Static Div-by-Zero Scan** | All 3 v3 fixes verified 100% intact in v4 bytecode: `P1-V3-01` (`BossBridge.java:304-328` orphaned proxy sweep), `P1-V3-02` (`ShipBridge.java:1782-1792` `numHitsToDestroy - numDamageHits`), `P1-V3-03` (`CampaignBridge.java:315-338` `objCrystal.spawner.fpPos`). Automated scan of every variable `/` and `%` across all 9 v4 Reborn/Bridge classes confirmed **0 unguarded divisors**. | **PASS** |

- **FINAL PHASE 6 (`v4`) VERDICT:** **`NO-GO`** until **`P1-V4-01`** and **`P1-V4-02`** are patched (both are clean, zero-smali Java-only fixes in `CampaignBridge.java`, `CampaignManager.java`, and `PlatformBridge.java`).


---

## Phase 6 Final Re-Verification Addendum — Shipped `Grabatron_Reborn_v4.apk` (Rebuilt `39,871,036 B`)

Re-audited the refreshed decompilation (`scratch\verify_reborn_v4_jadx\sources\com\fgol\`) of the final rebuilt `Grabatron_Reborn_v4.apk`:

| ID | Severity | Status | Verified Proof in Shipped `verify_reborn_v4_jadx` |
| :--- | :--- | :---: | :--- |
| **`P1-V4-01`** | `P1-HIGH` | **FIXED** | `CampaignBridge.java:1422-1430` pushes native `ConfirmScreen("CONTINUE RUN", ...)` immediately after `switchActiveSaveSlot(i2)` when `GameApp.continueGameAvailable == true`; `ctrlYes` (`L1357-1368`) pops dialog, forces `FrontEnd.choosenControls = false`, and invokes `doLoadingScreen()` (keeping `ScreenStack` clean); `ctrlNo` (`L1343-1355`) clears `continueGameAvailable = false` + calls `clearSavedMidRunFiles()`; `SaveSlotsScreen.process()` (`L1124-1127`) clears `continueGameAvailable` on Gamepad `B` / Back dismissal; `CampaignBridge.onMapOpen()` (`L254-257`) unconditionally sets `GameApp.continueGameAvailable = false` preventing any `MapScreen` hijack. |
| **`P1-V4-02`** | `P1-HIGH` | **FIXED** | **Path A:** `CampaignManager.java:689-703` gates Slot-1 v5 migration + `saveLocked(host)` behind `PlatformBridge.peekSlotOptionsSummary(0, new int[4])` so wiped/empty Slot 1 stays `EMPTY SLOT - NEW GAME` across slot switches. **Path B:** `CampaignBridge.onAutoSave()` (`L60-64`) gates on `shouldSaveActiveSlot()` (`L1747-1765`), `CampaignManager.onEndGame()` (`L1455-1461`) gates on `hasLiveCampaignProgress() || hasCampaignFileOnDisk()`, and `PlatformBridge.saveOptionsForSlot()` (`L840-859`) skips writing brand-new `slotN_options.bin` when `!exists && !hasLiveSlotProgress()` (`L667-778`, 17-point check + `CampaignManager.hasLiveCampaignProgress()` at `L205-207`) while persisting global audio/control prefs atomically in backwards-compatible 12-byte `reborn_active_slot.dat` (`L511-665`). **Path C:** `CampaignBridge.performConfirmedResetAll()` (`L815-822`) calls `CampaignManager.resetCampaignDataToEmpty(); PlatformBridge.deleteSlotFiles(activeSlotSafe);`, aligning `Options -> RESET SLOT N` with `SaveSlotsScreen -> WIPE`. |

- **FINAL V4 COUNTS:** **`0 P0-CRITICAL` | `0 P1-HIGH` | `0 P2-POLISH`**
- **FINAL VERDICT:** **GO (APPROVED FOR RELEASE TO TELEGRAM)**

---

## Phase 7 Red-Team Gameplay, Economy & NPC Audit — Shipped `Grabatron_Reborn_v5.apk` (`41,194,606 B`, SHA-256 `865d7876...2024cd4`)

Audited directly against the decompiled DEX bytecode of shipped signed **`scratch\Grabatron_Reborn_v5.apk`** (`scratch\verify_reborn_v5_jadx\sources\com\fgol\`), cross-checked against raw `smali_classes2` (`apktool_out\smali_classes2\`) and clean-room Java sources (`scratch\reborn\src\`).

### 1. Summary Counts & Gate Verdict

- **`P0-CRITICAL`:** **`0`**
- **`P1-HIGH`:** **`1`** (`P1-V5-01`)
- **`P2-POLISH`:** **`2`** (`P2-V5-01`, `P2-V5-02`)
- **PHASE 6D (`v5`) RELEASE VERDICT (`breaker-gameplay`):** **`NO-GO`** (blocked solely by **`P1-V5-01`** — a 1-line, 0-smali Java fix in `RebornNpcWorld.java:348`).

---

### 2. Confirmed Findings in Shipped `Grabatron_Reborn_v5.apk`

#### `P1-V5-01` (`P1-HIGH`) — Pausing / App-Backgrounding -> `Continue Game` During Radio Dale's `0.65s` Tractor Beam (`daleState == 4`) Silently Swallows Radio Dale + `+650 CR` / `+350 CR` Bounty + `PIRATE JAMMER` Unlock + `15s OVERDRIVE`
- **Bytecode Proof (`verify_reborn_v5_jadx` + `apktool_out\smali_classes2`):**
  1. `RebornNpcWorld.beginDaleAbduction(ObjPlayer)` (`RebornNpcWorld.java:911-923`): releases `daleProxy`, sets `daleState = 4` (`DALE_ABDUCTING`) and `fpDaleStateTimer = 0`, plays tractor-beam SFX `126`, and **awards nothing yet**.
  2. `RebornNpcWorld.updateRadioDale()` -> `completeDaleAbduction(ObjPlayer)` (`RebornNpcWorld.java:833-843, 925-945`): ONLY fires once `fpDaleStateTimer >= 42598` (`0.65s`). This is the sole site that calls `CampaignManager.onRadioDaleAbducted()`, grants `+650 CR` (first clear) or `+350 CR` (repeat), unlocks permanent **`PIRATE JAMMER`**, activates `15s` **`51.9 FM OVERDRIVE`**, heals `+25%` HP, and awards `5,000` pts.
  3. `RebornNpcWorld.saveRunState(DataOutputStream)` (`RebornNpcWorld.java:327-349`, confirmed verbatim in `RebornNpcWorld.smali:5589-5618`):
     ```java
     int i2 = 5;
     if (daleState != 5 && daleState != 4) {
         i2 = 0;
     }
     dataOutputStream.writeInt(i2); // writes 5 (DALE_ABDUCTED) while daleState == 4!
     ```
     Unlike `RebornBosses.flushDyingBossBeforeSave()` (which closed `P0-V2-01`), `saveRunState()` explicitly coerces `daleState == 4` (`DALE_ABDUCTING`) into `5` (`DALE_ABDUCTED`) on disk **without** committing `completeDaleAbduction()`.
  4. On **Continue Game** (`RebornNpcWorld.loadRunState()`, `RebornNpcWorld.java:381-394`): restores `daleState = 5` (`DALE_ABDUCTED`) and `fpOverdriveTimer = 0`.
- **Player Impact:** If the player pauses & quits or Android backgrounds the app (`Host.onPause -> GameApp.saveGame`) during Dale's `0.65s` tractor beam and later taps **Continue Game**, Radio Dale is **permanently vanished for the rest of the run** (`isDaleAvailableThisRun() == false`), **0 CR** is granted, **5,000 pts / +25% heal / 15s OVERDRIVE** are lost, and **`CampaignManager.onRadioDaleAbducted()` never runs** (leaving permanent **`PIRATE JAMMER`** locked even if the Shack was already wrecked).
- **1-Line 0-Smali Fix (`RebornNpcWorld.java`):**
  - In `saveRunState()` (`L348` in clean-room source), change `(daleState == DALE_ABDUCTED || daleState == DALE_ABDUCTING) ? DALE_ABDUCTED : DALE_GROUND` to **`(daleState == DALE_ABDUCTED) ? DALE_ABDUCTED : DALE_GROUND`** (since `hatOn` is already `false`, restoring `DALE_GROUND` on Continue places unhatted Dale safely below the saucer ready to re-grab for the full reward with zero side effects — or flush `completeDaleAbduction()` before saving).

#### `P2-V5-01` (`P2-POLISH`) — Abduct-First / Wreck-Shack-Second Comms Copy Mismatch
- **Proof (`RebornNpcWorld.java:672-676, 937-944`):** Abducting Dale *before* wrecking the Shack hits the `else` branch of `completeDaleAbduction()` (playing `COMMS_REPEAT_1/2` `"51.9 FM BACK ON AIR!"` on his first abduction), and later wrecking the Shack hits `if (zOnRadioShackWrecked)` in `damageShack()` (playing `COMMS_ABDUCT_FIRST_1` `"BROADCASTING LIVE FROM INSIDE AN ALIEN SAUCER!"` even when Dale is not in the tractor beam). Crystal economy is **100% accurate and dupe-free** in either order (`350 + 300 = 650 CR` total).

#### `P2-V5-02` (`P2-POLISH`) — `CampaignBridge.hasLiveNonDefaultProgression()` Omits `ScreenUpgrades.getPowerupCount(2)` (`REACTOR CORE`)
- **Proof (`CampaignBridge.java:1825`):** Checks `getPowerupCount(0) <= 0 && getPowerupCount(1) <= 0`, omitting index `2` (`POWERUP_REACTOR_CORE`). Benign in live play because `PlatformBridge.hasAnyPowerupOrRawUpgradeProgress()` (`PlatformBridge.java:690-696`) iterates all 3 entries of `shipPowerups[]`, and affording Reactor Core (`1,500 CR`) already sets `bestScore > 0` and writes `options.bin` (`tmpOptSummary[0] != 0`), so `shouldSaveActiveSlot()` still returns `true`.

---

### 3. Verified PASS Subsystems in Shipped `Grabatron_Reborn_v5.apk`

| Subsystem | Verification Evidence (`verify_reborn_v5_jadx` + `smali_classes2`) | Result |
| :--- | :--- | :---: |
| **Pillar 1 (`REINFORCED!` Anti-Spam & Durability Anti-Stack)** | `RebornShipSystems.onClawGrab()` enforces `mustaxReinforcedToastShownThisRun` (`<= 1` toast/run, persisted in `RUNSTATE_VERSION = 3` w/ full `v1/v2` backwards-compat; forced `true` on `applyContinueAntiExploitFloor()`), 64-slot identity+UID ring buffer, and `ShipBridge.getMustaxMaxAllowedHits()` (`ShipBridge.java:1552-1560`, bounds-checked `ObjInteractive.cSpawnData[subType][7] + 2`) preventing durability stacking across Continue. | **PASS** |
| **Pillar 2 (Ultimates, Free Start Charge, Capacitor, Boss Caps, `REACTOR CORE`)** | `ShipBridge` `-50%` weapon unlock costs (`450..13,500 CR`), tiered multi-round packs (`4..5` rds, `350..950 CR`, `MAX_SHIP_AMMO = {8,8,10,10,12,12}`), `resetAll()` grants `1` free start charge (zeroed on `applyContinueAntiExploitFloor()` preventing Continue refill exploit), `3`-action Capacitor (`max 3`), `RebornBosses.applyHitToBossInternal()` (`L1007-1142`) enforces `SHIP_MODULE_BOSS_CAPS = {56,68,84,112,144,184}` clamped `<= 22%` `bossMaxHp`, Poise `{45..95}` applied once/cast (`lastModuleCastPoiseApplied`), telegraph `DISRUPTED!`, and `RebornNpcWorld.onModuleExplosion()` forwarding (`L996-998`). `REACTOR CORE` (`cMaxPowerups[2]=4`, all 4 `ScreenUpgrades.<clinit>` builders `L159-162`, CD `-12%/pip` floor `3.8s`, Boost `+15%/pip`) and `options.bin` length-prefixed `shipPowerups[]` (`ScreenUpgrades.java:947`, `PlatformBridge.java:995-1001`) are 100% backwards-compatible with `v1..v4` saves. | **PASS** |
| **Pillars 3 & 4 (High-Impact Milestones, Fleet Mastery, Trade-In, PWR Barriers)** | `SONIC SLIPSTREAM` (`Spd Lv.3+ >=55%`), `HULL AUTO-REGEN` (`Shd Lv.2+` ignores passive drain), `REACTIVE AEGIS` (`Shd Lv.4+ >=18 HP`, non-looping `SFX 179`), `HEAVY CRATER SLAM` / `TITAN CRATER` (`Mag Lv.3+`), `458 HP` cap (`ShipStats.getMaxPossibleShipHealth()` -> `ShipBridge.getMaxPossibleShipHealth()`, `370 + 4*22 = 458`), permanent `FLEET MASTERY` verified **0 double-bank** (`GameOverScreen` adds only extra `%` delta; `CampaignBridge.onEndGame` guards `!isGameOverSeq && !scoringLocked`), `-15% / -28%` `TRADE-IN DISCOUNT` synced via `applyLiveShipCosts()`, `SOLARIS-0` blueprint lock unbypassable, and all v5 `BARRIER_REQ_PWR` (`24/35/75/125/200`) & `MAP_DROP_ZONE_REQ_PWR` (`0/24/60/155/225`) mathematically reachable with zero progression softlock. | **PASS** |
| **Radio Dale 51.9 & Paranoia Radio Shack (Non-Save Mechanics, Proxies, Slots)** | Dual 0-softlock Tin-Foil Shield pop (`>=12 m/s` throw OR `>=4.5m` drop OR Shack collapse), Shack destructible via Dish / thrown vehicles / blasts / modules (dish loss on Continue is NOT a softlock), stock Tier 1 SCOUT can grab both Dish & Dale via `NpcBridge.attachProxyToPlayerClaw()`, `BossBridge.clearAllSatelliteProxies()` (`L304-329`) sweeps BOTH Boss & NPC deserialized proxies (`objClass==3 && subType==36 && hidden && numHitsToDestroy>=50`, both fields persisted in `GameObj.saveState` `L1807/1859`), `SAVE_VERSION = 4` + `tryPeekCampaignFile()` support `v1..v4`, and `CampaignManager.hasLiveCampaignProgress()` (`(sideQuestMask & 7) == 0 && daleAbductionCount <= 0`) keeps discovery-only empty slots clean (`P1-V4-02`). *(Mid-abduction `daleState == 4` save/Continue fails -> `P1-V5-01` above.)* | **FAIL (`P1-V5-01`)** |
| **Static Safety Scan, Smali Disproof & v3/v4 Regression Suite** | Automated scan of all 16 Reborn/Bridge classes confirmed **0 unguarded `/` or `%` divisors**, `<= 24`-tile `worldToScreenPos` guards intact across `CampaignHud`/`RebornBosses`/`RebornNpcWorld`, suspicious JADX CFG inversions in `RebornShipSystems.reflectProjectilesNear` (`smali:13342-13409`) & `RebornBosses.damageBossFromReflect` (`smali:6761-6835`) disproven via raw smali (100% clean DEX), and all prior fixes **`P1-V3-01/02/03`** & **`P1-V4-01/02`** verified 100% intact. | **PASS** |

---

## Phase 7 Final Re-Verification Addendum — Shipped `Grabatron_Reborn_v5.apk` (Rebuilt `41,194,606 B`, SHA-256 `17f39b9b...bea573c88`)

Independently re-verified all 3 closures directly against rebuilt signed **`scratch\Grabatron_Reborn_v5.apk`** (`41,194,606 B`, SHA-256 `17f39b9b9716b9fcbbcaf0ca2d20eea0f575a8f2941886c5b46a7d2bea573c88`), refreshed **`verify_reborn_v5_jadx\sources\com\fgol\`**, and raw **`apktool_out\smali_classes2\`**:

| ID | Severity | Status | Verified Proof in Shipped `Grabatron_Reborn_v5.apk` (`17f39b9b...`) |
| :--- | :--- | :---: | :--- |
| **`P1-V5-01`** | `P1-HIGH` | **FIXED** | `RebornNpcWorld.java:339` (`int i2 = daleState != 5 ? 0 : 5;`) & `RebornNpcWorld.smali:5620-5637` (`if-ne v0, v2, :cond_3 -> const/4 v2, 0x0`). Pausing / minimizing during Dale's `0.65s` tractor beam (`daleState == 4`) writes `0` (`DALE_GROUND`) with `hatOn == false`, restoring unhatted Dale safely below the saucer on Continue with zero lost `+650/+350 CR`, `PIRATE JAMMER`, or `15s OVERDRIVE`. |
| **`P2-V5-01`** | `P2-POLISH` | **FIXED** | `RebornNpcWorld.java:935-946` snapshots `CampaignManager.getDaleAbductionCount() == 0` before `onRadioDaleAbducted()`, queuing `COMMS_ABDUCT_FIRST_1` + `COMMS_ABDUCT_NEED_SHACK_2` (`"WRECK MY SHACK AT PASTURES TO UNLOCK PIRATE JAMMER!"`) on abduct-first, and `damageShack()` (`L670-674`) queues `COMMS_SHACK_1` + `COMMS_ABDUCT_FIRST_2` + Kane's beat when the Shack falls afterward (`350 + 300 = 650 CR` dupe-free either order). |
| **`P2-V5-02`** | `P2-POLISH` | **FIXED** | `CampaignBridge.java:1825` checks `ScreenUpgrades.getPowerupCount(0) <= 0 && ScreenUpgrades.getPowerupCount(1) <= 0 && ShipBridge.getReactorCoreLevel() <= 0`, achieving 100% parity with `PlatformBridge.hasAnyPowerupOrRawUpgradeProgress()`. |

- **FINAL V5 COUNTS:** **`0 P0-CRITICAL` | `0 P1-HIGH` | `0 P2-POLISH`**
- **FINAL VERDICT (`breaker-gameplay`):** **`GO` (APPROVED FOR TELEGRAM RELEASE)**

---

## Phase 8 Red-Team Gameplay, Crystal Economy & NPC Audit — Shipped `Grabatron_Reborn_v6.apk` (`41,211,161 B`, SHA-256 `5b5968e8...2fab0c4`)

Independently audited directly against shipped signed **`scratch\Grabatron_Reborn_v6.apk`** (`41,211,161 B` / `39.30 MiB`, SHA-256 `5b5968e80488d9422f4bdb1942f24f54fa5ea0655f3b0c3b54a17c79e2fab0c4`), refreshed **`scratch\verify_reborn_v6_jadx\sources\com\fgol\`**, and raw **`apktool_out\smali_classes2\`**.

### 1. Summary Counts & Gate Verdict

- **`P0-CRITICAL`:** **`0`**
- **`P1-HIGH`:** **`0`**
- **`P2-POLISH`:** **`0`**
- **FINAL V6 VERDICT (`breaker-gameplay`):** **`GO` (APPROVED FOR PIXEL 10 PRO / TELEGRAM RELEASE)**

---

### 2. Verified PASS Systems in Shipped `Grabatron_Reborn_v6.apk`

| Subsystem | Bytecode Proof (`verify_reborn_v6_jadx` + `smali_classes2`) | Result |
| :--- | :--- | :---: |
| **End-to-End Crystals, Real-Time HUD Sync & Zero Double-Credit (`GameOver` / `EndGame` / `Continue`)** | `CampaignManager.grantCrystals()` (`L2961-2982`) & `grantSideQuestCrystals()` (`L291-312`) credit `FrontEnd.totalCrystals += i` + `runDirectBountyCrystals += i`, play SFX `41`, guard world text, and flush via `PlatformBridge.saveOptionsAtomic()`. `CampaignBridge.onGameProcess()` (`L168-178`, invoked immediately after `GameScreen.setCrystalsText(game.playerCrystals)` at `GameScreen.java:651-654`) syncs `playerCrystals + runDirectBountyCrystals` live to the top-right HUD. `CampaignBridge.applyGameOverCrystalMasteryBonus()` (`L221-297`) applies Fleet Mastery (`+pct%`) **strictly** to `gos.bonusTotal`, never double-adds `runDirectBountyCrystals` to `FrontEnd.totalCrystals`, handles `bonusTotal == 0 && runDirectBountyCrystals > 0` without early return, and auto-scales `textTotalCrystals` for cell `(8,3)`. `onEndGame()` (`L80-131`) skips re-banking when `GameScreen.isGameOverSeq || scoringLocked` (`GameOverScreen.java:292-296`), and `RUNSTATE_VERSION = 2` (`CampaignManager.java:1420-1510`) persists `runDirectBountyCrystals` across Pause/Continue with full `v1` backwards-compat; `resetPerRunTransient()` (`L1060`) clears it to `0` on `onNewGame()`. | **PASS** |
| **Never-`0-CR` Boss Bounties, Mid-Explosion Flush & Auto-Homing Crystal Showers** | `CampaignManager.onBossDefeated()` (`L2706-2769`): `completeChapter2/3/4/6()` (`L2829-2932`) return `awardStageBountyOnce(...)`; if already claimed, falls through immediately into `payGuaranteedBossRematchBounty()` (`L2771-2794`: `REMATCH_BOUNTIES = {900, 1200, 1500, 2400}` + Apex scaling; same-run repeats pay `max(50%, 450 CR)` — **never `0 CR`**). `CampaignBridge.onEndGame()` (`L83`) & `onGameOver()` (`L209`) + `CampaignManager.saveRunState()` (`L1408`) invoke idempotent `RebornBosses.flushDyingBossBeforeSave()` (`L821-836`, guarded by `defeatCommitted`), guaranteeing zero lost boss kills/bounties during the `1.1s` death explosion. `BossBridge.spawnHomingCrystal()` (`L405-441`) & `CampaignBridge.makeCrystalAutoHoming()` (`L436-447`) set `fpCollectLockTime = 9830`, `autoCollecting = true`, `fpAutoCollectPos = fpPos`, `fpAutoCollectLerp = 0` — verified against `ObjCrystal.updateMovement()` (`L214-239`) & `aiUpdateStateIdle()` (`L335-358`) to home straight into the saucer and credit `awardToPlayer()` without `filterCrystalSubType()` downgrade (`CampaignBridge.java:449-461` only filters `subType == 3` with `spawner != null`). Boss showers verified `{4, 5, 6, 8}` homing Blue crystals (`RebornBosses.java:390, 4283-4301`); `ShipStats.cCrystalLevels` verified bumped to `{65, 70, 75, 80, 85, 90, 94, 97, 100}` (`ShipStats.java:5`). | **PASS** |
| **Radio Dale (`DALE_DEAD`, Carry Anywhere, Smooth `0.45s` Abduction) & 100% Destructible Radio Shack** | `RebornNpcWorld.java`: `DALE_DEAD = 6` triggered by `>= 10 m/s` throw / `>= 4.0m` drop / wall slam (`L889-894`), Shack slam (`L821-824`, also deals `45 HP` to Shack), thrown/swung vehicles/props/blasts (`NpcBridge.scanLethalImpactOnDale()`, `L283-319`, ambient slow-road traffic cleanly excluded via verified `NpcBridge.smali:1614-1656`), or Ship Ultimates (`L403-416`) -> `+1500 pts`, `3` homing Green crystals (`+150 CR`), persisted in `saveRunState()` (`L317`: `(daleState == 5 || daleState == 6) ? daleState : 0`, zero Continue dupe AND `P1-V5-01` `daleState == 4 -> 0` preserved!). Patrol teleport clamp removed (`clampDaleWorldX` `L848-860` clamps only to world bounds, `TiledLevel.getFloorLayer()` `L547-566` bounds-clamped, `updateRadioDale()` `L671-734` uses `|playerX - daleX|`, `paintWorldBehindPlayer()` `L1042` checks `SHACK_WORLD_X || daleX`). Carrying hatted Dale to hull sparks `0.45s` (`fpDaleRetractHold >= 29491`, `L762-777`), auto-pops hat & beams cleanly into saucer (`5` homing Green `+250 CR` + `+250 CR` direct + `+5000 pts` + `+25%` heal + `15s` Overdrive; zero endless bounce). Shack (`shackHp = 80`) takes damage from saucer stomp (`40 HP`, `0.55s` cd -> 2 stomps, `NpcBridge.java:185-207`), held-object swing (`45 HP`, `L251-259`), `>= 5 m/s` thrown object (`50 HP`, `L260-272`, ambient slow-road traffic cleanly excluded via `NpcBridge.smali:2329-2374`), thrown Dale (`45 HP`), ripped Dish (`80 HP` 1-shot), blast (`55 HP`), and Ultimates (`50-80 HP`), collapsing to ruin + `+2500 pts` + `4` homing crystals (`1 Blue + 3 Green = +400 CR`). Zero side-quest/comms bloat (`0` `CommsDialogUI` refs in `RebornNpcWorld.java`; `0` `SIGNAL BREAKER` lines or Dale radar blips in `CampaignHud.java`). | **PASS** |
| **Living Valkyrie Articulated Rig Safety, Static Scan & Prior Regression Suite** | Verified `RebornBosses` v6 `updateValkyrieArticulation` / `paintValkyrieArticulatedParts` / `drawPlumeConeVec` (`iSqrt >= 2` guard at `L4665`) + `31`-slot asset preloads (`boss_valkyrie_nacelle`, `boss_valkyrie_turret`). Automated scan across all modified v6 Reborn/Bridge classes confirmed **0 unguarded `/` or `%` divisors**, `<= 24`-tile `worldToScreenPos` guards intact (`1` guarded site each in `RebornBosses` & `RebornNpcWorld`), and **11 / 11 prior regression & v6 hook checks PASS** (`P1-V3-01..03`, `P1-V4-01..02`, `P1-V5-01`, `P2-V5-02`, `V6-5`). | **PASS** |

---

## Phase 9 Red-Team Gameplay, Talonator Physics & Anti-Grind Audit — Shipped `Grabatron_Reborn_v8.apk` (`42,371,175 B`, SHA-256 `57c6064a...961c6520`)

Independently audited directly against shipped signed **`scratch\Grabatron_Reborn_v8.apk`** (`42,371,175 B` / `40.41 MiB`, SHA-256 `57c6064a19037013a32cac5b48c7c467c2a900e419c1b61dcf7a1cdf961c6520`), refreshed **`scratch\verify_reborn_v8_jadx\sources\com\fgol\`**, and raw **`apktool_out\smali_classes2\`**.

### 1. Summary Counts & Gate Verdict

- **`P0-CRITICAL`:** **`0`**
- **`P1-HIGH`:** **`0`**
- **`P2-POLISH`:** **`0`**
- **FINAL V8 VERDICT (`breaker-gameplay`):** **`GO` (APPROVED FOR PIXEL 10 PRO / TELEGRAM RELEASE)**

---

### 2. Verified PASS Systems in Shipped `Grabatron_Reborn_v8.apk`

| Subsystem | Bytecode Proof (`verify_reborn_v8_jadx` + `smali_classes2`) | Result |
| :--- | :--- | :---: |
| **Talonator (`SHIP_TALONATOR = 3`) Gravity Well + Anti-Air Rework & Passives** | `RebornShipSystems.java` + `ShipBridge.java`: `VORTEX_PULL_DURATION_FP = 275251` (`4.20s` base -> `5.60s` w/ Reactor Core Lv.4 via `getEffectiveVortexDurationFP()` `L712-714`); Orbital Anti-Air Flak Slingshot lifts `<= 8` loose `objType==4/2` objects (explicitly skipping `grabbedObj`, `isAbductionTarget`, and `ShipBridge.isBossProxySafe()` covering Boss + Dale/Dish proxies, `L3141-3156`), launching every `0.45s` at `62 m/s` with `0.65s` homing + `applyHitsToEnemy(4)` proximity assist (`L2250-2269`, non-1-shot vs 10 HP choppers). Direct AA Lockdown (`28m`, `ShipBridge.applyGravityLockdownToHelicopter` `L1720-1740` respecting `fpMaxYPosToAvoidGround`, `applyGravityDragToPlane` `L1742-1762`) caps structural crunch to `<= 3` hits/cast (`L3125-3139`) and final implosion (`L3305`) explicitly excludes `objType == 8/9` (**0 unfair 1-shots**). Enemy Rocket Hijack (`24m`, `L3101-3110, 3332-3378`) skips player missiles (`subType == 7`) & already-hijacked rockets, sets `ignoreObjID = playerUid` (honored by `ObjRocket.java:184, 238`) & `collideTypeFlags = -1`, retargeting threats at `>= 60 m/s`. Magnetic Companion Tether (`<= 2` loose `objType==4`, skips abduction targets & proxies, `L2359-2406`) launches cleanly in `onClawRelease` (`L1057-1110`). `resetAll()` (`L479-560`) nulls/zeroes every new v8 array/timer; JADX loop-duplication glitch at `L3320-3328` disproven clean in `RebornShipSystems.smali:23400-23454` (`add-int/lit8` present in both loops). | **PASS** |
| **Active Barrier Overload Breach, Permanent Breach Unlock & Sequence Safety** | `CampaignManager.isBarrierLockedForCurrentShip()` (`L689-699`) checks `(breachedBarrierMask & (1 << i)) != 0` FIRST — breached walls never re-lock when swapping ships, persisted across reloads & cleared on slot wipe. `canOverloadBarrier()` (`L712-720`) strictly gates on `chapter >= BARRIER_REQ_CHAPTER[i]` (plus `stageIndex >= 16` for B5) — **0 chapter sequence-breaks possible**. `applyBarrierOverloadHit()` (`L754-797`) enforces `450ms` per-barrier ICD (`barrierOverloadCdMs` ticked down in `processFrame` `L1848-1859`, preventing multi-hit module 1-shots), breaches permanently on hit 3 via `onBarrierLegallyBreached()` (`L2031-2068`), advances Stages 2A/3A/4A cleanly, and unlocks matching `MapScreen` Drop Zones (`isDropZoneAllowed` `L491-536`). Early B0 breach during Stage 1A/1B cannot softlock Ch.1 (`onVanillaMissionSuccess(13)` accepts `stageIndex <= 2` at `L2718` + `isPowerPlantClearedInWorld()` fallback at `L2162`). Wired across all 6 Tactical Modules + fast claw throws (`15` `notifyBarrierOverloadSafe` sites in `RebornShipSystems`) plus `CampaignBridge.scanFastObjectsAgainstBarriers()` (`L508-573`, `>= 18 m/s`). `CampaignHud.paintWorldBarriers()` (`L255-420`) renders sparks + `SMASH 3X` / `OVERLOAD 1/3` / `2/3` cleanly inside `<= 24`-tile guards. | **PASS** |
| **Anti-Grind Economy Recalibration & Military Combat Crystal Bonuses** | Verified verbatim in DEX: `BARRIER_REQ_PWR = {18, 30, 52, 82, 116}`, `MAP_DROP_ZONE_COSTS = {0, 800, 2800, 8000, 16000}`, `MAP_DROP_ZONE_REQ_PWR = {0, 18, 44, 78, 112}`, `BASE_SHIP_COSTS = {0, 3200, 9500, 20000, 38000, 88000}`, `BASE_WEAPON_COSTS = {400, 900, 1600, 2800, 4800, 9500}`, `REMATCH_BOUNTIES = {1500, 2200, 3200, 4800}`, `buildUpgradeCosts()` exact `9/10/11/11/12/12` pip lengths, Trade-In Discount (`-15%/-28%`, Solaris-0 `88,000 -> 74,800 -> 63,350`), and unbypassable Ch.6 `SOLARIS-0` blueprint lock intact. `CampaignManager.onMilitaryThreatDestroyed()` (`L2673-2714`, hooked via `CampaignBridge.onWorldAction(3, obj)` `L495`) awards `+45 CR` Heli (`objType==8||objClass==27`), `+55 CR` Tank (`objClass==14`), `+65 CR` Jet (`objClass==31`; ignores Crop Sprayer `30` & civilian cars), deduplicated via 16-slot UID ring buffer, tracked in `runDirectBountyCrystals` (0 GameOver/EndGame double-credit), with `1.5s` throttled save + guaranteed flush on `onGameOver`/`onEndGame`/`onAutoSave`. | **PASS** |
| **Static Safety Scan (`worldToScreenPos`, Divisions) & Full Prior Regression Suite (`v3..v7`)** | Automated scan across all modified v8 classes (`RebornShipSystems`, `ShipBridge`, `CampaignManager`, `CampaignBridge`, `CampaignHud`) confirmed **0 unguarded `/` or `%` divisors** (`ShipBridge.selectSolarisTurnaroundFrame` `L690`, `RebornShipSystems.launchOrbitalFlakProjectile` `L3461`, `CampaignHud` `L296`), `100%` `isNearCameraSafe` / `<= 24`-tile guards on all new Talonator orbital/tether/flak-streak `worldToScreen` calls (`L4439, 4745, 4765, 4792`), and **12 / 12 prior regressions PASS** (`P1-V3-01..03`, `P1-V4-01..02`, `P1-V5-01`, `P2-V5-02`, `V6-5`, v6 crystals/GameOver/Dale/Shack/Valkyrie). | **PASS** |


---

## Phase 10 Red-Team Gameplay, Side Ops, Secrets, Hazards & v8->v9 Migration Audit — Shipped `Grabatron_Reborn_v9.apk` (`42,403,943 B`, SHA-256 `fe682184...5b7b29c12`)

Independently audited directly against shipped signed **`scratch\Grabatron_Reborn_v9.apk`** (`42,403,943 B` / `40.44 MiB`, SHA-256 `fe6821843142cf282a6fced314d04398bd681a09d263e93b6b7358c5b7b29c12`), decompiled **`scratch\verify_reborn_v9_jadx\sources\com\fgol\`**, raw **`apktool_out\smali_classes2\`**, and parsed **`apktool_out\res\raw\level1.bin`** (`1149x42`).

### 1. Summary Counts & Gate Verdict

- **`P0-CRITICAL`:** **`0`**
- **`P1-HIGH`:** **`3`** (`V9-GP-01`, `V9-GP-02`, `V9-GP-03`)
- **`P2-POLISH`:** **`5`** (`V9-GP-P2-01`..`V9-GP-P2-05`)
- **FINAL V9 GATE VERDICT (`breaker-gameplay`):** **`NO-GO` — BLOCKED ON 3 CONFIRMED `P1-HIGH` GAMEPLAY BUGS (ALL TRIVIAL <25-LINE FIXES TOTAL)**

---

### 2. Confirmed `P1-HIGH` Blockers (Exact Bytecode & `level1.bin` Proofs + Concrete Fixes)

#### `V9-GP-01` [`P1-HIGH`] — Pause -> Continue Exponentially Multiplies Active Named HVT HP (`RED-1` `30 -> 90 -> 270`, `IRON-0` `10 -> 25 -> 62` -> Unkillable Sponge)
- **Owner:** `@ops-engineer` (`RebornOps.java`)
- **Exact Bytecode Proof (`verify_reborn_v9_jadx`):**
  - `RebornOps.saveRunState()` (`RebornOps.java:451-482`) and `loadRunState()` (`L485-558`) serialize VIP / Blitz / Zone Hold / Twist / Clean-bonus state, but do **NOT** persist `hvtUid`, `hvtOpId`, `hvtMaxHits`, or `lastEscapedHvtUid`. `resetRunTransientInMemory()` (`L819-820`) wipes them on every Continue load.
  - Meanwhile, vanilla `GameObj.saveState()` / `loadState()` (`ObjHelicopter.java:530-561`, `ObjInteractive.java`) **DOES** persist `numHitsToDestroy` & `numHitsToChangeState` inside `savegame.bin`.
  - On frame 1 after Pause -> Continue while `OP_2_2 RED-1` (`ObjHelicopter`, vanilla `numHitsToDestroy = 10` per `ObjHelicopter.java:85`) or `OP_4_1 IRON-0` (`ObjTank`, vanilla `numHitsToDestroy = 4` per `ObjInteractive.java:103`) is alive:
    - `RebornOps.tryPromoteWorldHvt(3)` (`L1899-1901`): `int i4 = (gameObj.numHitsToDestroy > 0 ? gameObj.numHitsToDestroy : 10) * 3; gameObj.numHitsToDestroy = i4; gameObj.numHitsToChangeState = i4;` -> **`10 -> 30 -> 90 -> 270 -> 810` hits**!
    - `RebornOps.tryPromoteWorldHvt(6)` (`L1914-1921`): `i6 = max((i5 * 5) / 2, i5 + 4)` -> **`4 -> 10 -> 25 -> 62 -> 155` hits**!
  - Wiping `lastEscapedHvtUid` on Continue also allows previously escaped HVTs to be re-promoted & multiplied again.
- **Concrete Fix (`RebornOps.java`):**
  - In `tryPromoteWorldHvt(int opId)`: clamp promoted HP idempotently against the fixed target (`OP_2_2 RED-1`: `int target = 30; if (gameObj.numHitsToDestroy < target) { gameObj.numHitsToDestroy = target; gameObj.numHitsToChangeState = target; } hvtMaxHits = gameObj.numHitsToDestroy;`; `OP_4_1 IRON-0`: `int target = 15; if (gameObj.numHitsToDestroy < target) { gameObj.numHitsToDestroy = target; gameObj.numHitsToChangeState = target; } hvtMaxHits = gameObj.numHitsToDestroy;`).
  - Optionally persist `hvtUid`, `hvtOpId`, `lastEscapedHvtUid` in `reborn_ops_runstate.bin` (with `ver == 1` backwards compat) so Continue re-attaches silently without re-toasting `"HVT SPOTTED"`.

---

#### `V9-GP-02` [`P1-HIGH`] — Indestructible `ObjWall.eTypeBlocker` Walls Trap `STAGE 5B/5C/5D` Vault Entry at `tx=1000` AND Seal `SEC_3` Power Plant Shaft on DZ0/DZ1 + Non-Collidable `SEC_3` Control Panels
- **Owner:** `@campaign-engine-dev` (`CampaignBridge.java`, `CampaignManager.java`) + `@ops-engineer` (`RebornOps.java`)
- **Exact Binary Map & Bytecode Proof (`level1.bin` + `verify_reborn_v9_jadx`):**
  - **Part A (`STAGE 5B/5C/5D` Deep Vault entry trap):**
    - `level1.bin` places an **indestructible solid wall** `eSpawnObjBlocker` (`code=224`, `ObjWall.eTypeBlocker`, `collideType=2`, `ObjWall.inflictPointDamage()` `L72-81` does 0 damage) across the **West Vault Shaft at `(tx=1000, ty=15)`**.
    - Its removal trigger `eSpawnObjTriggerA51Blocker` (`code=225`) sits at **`(tx=1000, ty=19)` — 4 tiles BELOW the solid wall**. In vanilla Grabatron, `tx=1000` is a **one-way exit shaft**; only the East Shaft `(tx=1135, ty=12)` is open from the surface!
    - Yet `CampaignManager.refreshHudCache()` (`L4195-4212, L4436-4450` in clean-room; `stageIndex == 16/17/18`) computes `int nearestShaftX = (playerTileX >= 1068) ? 1135 : 1000;` and `CampaignManager.java:2962` tells the player `"DROP DOWN THE WEST OR EAST SHAFT INTO KANE'S DEEP VAULT."` Because Area 51 begins at `tx=896` and 7 of 9 DZ3 spawn points are `< 1068`, nearly every player on `STAGE 5B/5C/5D` is guided by the radar arrow & `"5B: DIVE SHAFT INTO DEEP VAULT"` directly into the **impassable solid wall at `(1000, 15)`**!
  - **Part B (`SEC_3` Power Plant Basement shaft sealed on DZ0/DZ1 + non-collidable `A51ControlPanel1/2/3`):**
    - `level1.bin` seals the ONLY entrance to the Power Plant basement (`tx=3..31, ty=20..24`) with `spawnerPowerStationBlocker` (`code=224`, `ObjWall.eTypeBlocker`) at **`(tx=17, ty=13)`**, and there is **ZERO** `eSpawnObjTriggerPowerStationBlocker` (`code=226`) anywhere in `level1.bin`.
    - `MissionManager.setStartPoint(startArea)` (`L503-514`) only calls `powerplantMission.stopSuccess()` -> `ObjSpecialTrigger.forceTrigger(1)` when `startArea >= 2`. Thus a Ch.3+ player (Hornet T3, Lift Tier 3) who drops at **DZ1 (Power Plant)** or **DZ0 (Farm)** to claim `SEC_3` (`RELIC_2: CAPACITOR CELL`) hits a **sealed brick wall at `(17, 13)`** despite already having beaten Ch.1!
    - Furthermore, inside the basement (`tx=3..31, ty=20..24`), `A51ControlPanel1/2/3` (`ObjObstacle` `subType 35/36/37`) have **`flags = 10` (`eFlagDrawBackground | eFlagNoCollision`)** (`ObjObstacle.java:97, 148-150`) — they are **never inserted into `collWorld`**! Consequently `RebornOps.onWorldAction()` `L1029-1033` (destroying `A51ControlPanel1/2/3`) can **never trigger** via collisions or `ObjBlastRadius` (`L70` queries `collWorld`), AND `level1.bin` contains **0** `objClass == 3` (`ObjInteractive`) objects inside the basement! A Hornet T3 player who hasn't bought Precision Lance (`1,800 CR`) cannot clear `SEC_3` unless they haul an Oil Drum down the narrow 1-tile shaft from the surface!
- **Concrete Fix (~12 lines total):**
  1. In **`CampaignBridge.onNewGame()`** (right after `MissionManager.get().setStartPoint(...)`, or inside `CampaignBridge.sanitizeDropZoneSpawns()`):
     - If `CampaignManager.getChapter() >= 1` and `ObjSpecialTrigger.spawnerPowerStationBlocker != null`: call `ObjSpecialTrigger.forceTrigger(1);` so the Power Plant basement shaft `(17, 13)` is ALWAYS open on Ch.2+ runs regardless of Drop Zone!
     - If `CampaignManager.getStageIndex() >= 16` (`STAGE 5B+`) and `ObjSpecialTrigger.spawnerA51Blocker != null`: call `ObjSpecialTrigger.forceTrigger(0);` (and ALSO trigger it immediately inside `CampaignManager.advanceStage(15, ...)` / `onBarrierLegallyBreached(4)` via `CampaignBridge.unlockVaultWestShaft()`) so BOTH the West (`tx=1000`) and East (`tx=1135`) shafts are truly diveable from the surface as promised by Comms & Radar!
  2. In **`RebornOps.java`** (`SEC_3` completion): since `A51ControlPanel1/2/3` are non-collidable background props (`eFlagNoCollision`), add a reliable Tier 3+ completion trigger when the player is in the control room (`tx in [12..20], ty >= 21, safeGetEffectiveClawLiftTier() >= 3`) — e.g. either destroying/abducting any enemy in the basement (`tx in [0..35], ty >= 20`, where `6` Cops + `1` Kempy Commando + `3` Scientists exist in `level1.bin`) OR holding in the Control Panel bay (`abs(tx - 16) <= 4 && ty >= 21`) for `1.2s` to hack/override Substation Zero (keeping existing module-impact & fast-throw triggers as instant shortcuts!).

---

#### `V9-GP-03` [`P1-HIGH`] — Deep Vault Jammer (`-4 HP/s`) Melts Stock Xenoclaw T5 (`58,000 CR`, Shield LV.4) & Solaris-0 (`96,000 CR`, Shield LV.5) While Screaming `"VAULT JAMMER - UPGRADE SHIELD LV.3!"` (+ `RELIC_3` Double-Counted)
- **Owner:** `@campaign-engine-dev` (`CampaignManager.java`) + `@ship-mechanics-dev` (`ShipBridge.java` helper if needed)
- **Exact Bytecode Proof (`verify_reborn_v9_jadx`):**
  - `CampaignManager.processSectorHazards()` (`L2329-2344`) deals `2 HP` every `500ms` (`-4 HP/s`) in Deep Vault (`tx >= 992 && ty >= 16`) whenever `safeGetHazardResistancePerc(shipIdx) < 18`, displaying `"VAULT JAMMER - UPGRADE SHIELD LV.3!"`.
  - `ShipBridge.getHazardResistancePerc(int i)` (`L2307-2316`) computes `(getStatPipsBought(i, 1) * 7) + getRelicHazardResistancePctSafe()` — counting **bought pips ONLY**, ignoring every ship's base Shield Level (`MIN_UPGRADES_MIRROR`: Scout `1`, Mustax `2`, Hornet `2`, Talonator `3`, **Xenoclaw `4`**, **Solaris-0 `5`**).
  - Additionally, `CampaignManager.safeGetHazardResistancePerc(int i)` (`L4571-4592`) **double-counts `RELIC_3`**: it calls `ShipBridge.getHazardResistancePerc(i)` (which ALREADY adds `+5%`) and then adds `RebornOps.getRelicHazardResistancePct()` (`+5%` AGAIN -> `+10%`)!
  - Impact on players:
    - **Stock Xenoclaw T5** (Hangar displays **Shield LV.4**): `0` bought pips -> `0%` (or `10%` with double-counted `RELIC_3`) `< 18%` -> melts in Vault Jammer! Even buying `+1` Shield pip (**Shield LV.5**, `+2,700 CR`) gives `7%` (or `17%` w/ `RELIC_3`) -> **STILL `< 18%`**, forcing `+2` pips (`6,750 CR`, LV.6) w/ `RELIC_3` or `+3` pips (`12,350 CR`, LV.7) w/o `RELIC_3` while HUD falsely yells `"UPGRADE SHIELD LV.3!"`.
    - **Stock Solaris-0** (`96,000 CR` endgame reward, Hangar displays **Shield LV.5**): `0` pips (`0%`/`10%`) and `+1` pip (`7%`/`17%`, LV.6, `+5,500 CR`) **BOTH** melt in Vault Jammer while HUD yells `"UPGRADE SHIELD LV.3!"`!
    - Even **Scout at Shield LV.3** (`2` bought pips -> `14% < 18%`) fails the `"SHIELD LV.3!"` check without `RELIC_3`!
- **Concrete Fix (4 lines total):**
  1. In `CampaignManager.safeGetHazardResistancePerc(int i)` (`L4571-4592`): remove the duplicate `+ RebornOps.getRelicHazardResistancePct()` addition (just clamp `ShipBridge.getHazardResistancePerc(i)` directly to `[0, 35]`).
  2. In `CampaignManager.processSectorHazards()` (`L2329`): gate Vault Jammer on actual Shield Level instead of `< 18%` bought-pip DR — e.g. expose `ShipBridge.getStatLevel(shipIdx, 1)` (returning `ScreenUpgrades.shipUpgrades[shipIdx][1]`) and check `shieldLv < 5 && iSafeGetHazardResistancePerc < 18` with honest toast `"VAULT JAMMER - UPGRADE SHIELD LV.5!"` (so Xenoclaw T5 [base LV.4] needs just 1 Shield upgrade to LV.5, and Solaris-0 [base LV.5] is immune out of the box!), OR if the design intent is `Shield LV.3` strictly, check `shieldLv < 3` so T4/T5/T6 ships with Shield LV.3/4/5 are immune out of the box!

---

### 3. `P2-POLISH` Findings (Non-Blocking)

| ID | Location (`verify_reborn_v9_jadx`) | Issue & Suggested Polish |
| :--- | :--- | :--- |
| **`V9-GP-P2-01`** | `CampaignManager.java:2410, 2561` | `processChapter2` (`STAGE 2D`) and `processChapter6` (`STAGE 6C`) do not check `!safeIsTwistActive()` before spawning Valkyrie / Archon-Zero, so `TWIST_CH2` (30s) and `TWIST_CH6` (25s, `"ARCHON RISING"`) overlap the live boss duel (`ch6AscentOpenSkyMs >= 1800` spawns Archon 1.8s after `TWIST_CH6` starts). Add `&& !safeIsTwistActive()` to both boss summons. |
| **`V9-GP-P2-02`** | `CampaignManager.java:1037-1052` | `getNextUnlockGoalLine()` computes the exact crystal delta using `safeGetEffectiveShipCost(i)` (which includes Blueprint `-25%` + Trade-In up to `-48%`), but formats the `(-XX%)` badge from `safeGetTradeInDiscountPct(i)` instead of `ShipBridge.getCombinedShipDiscountPct(i)`. |
| **`V9-GP-P2-03`** | `RebornShipSystems.java:985-989` | On explosion hits (`z2 == true`), `RELIC_3` contributes `+5%` at `L985` plus `+2%` via `getHazardResistancePerc() >> 1` at `L989` (`+7%` vs `+5%`, still bounded by the `55%` total DR cap at `L991`). |
| **`V9-GP-P2-04`** | `RebornNpcWorld.java` (`killRadioDale`) | Shack repeat (`+50 CR`) and Dale abduction repeat (`+50 CR`) are cleanly capped, while repeated `killRadioDale()` still drops `3` Green crystals (`+150 CR`, once per run). |
| **`V9-GP-P2-05`** | `RebornOps.java:985, 2012` | `OP_5_1` VIP Exfil requires ascending to surface `tx=1000` (`ty <= 11`); works cleanly via West shaft upward (hits `TriggerA51Blocker` at `ty=19` first) or East shaft `tx=1135`, and becomes symmetric once `V9-GP-02` opens `tx=1000` for Stage 5B+. |

---

### 4. Verified PASS Systems in Shipped `Grabatron_Reborn_v9.apk` (`verify_reborn_v9_jadx` + `level1.bin`)

| Subsystem | Verification Proof | Result |
| :--- | :--- | :---: |
| **v8 -> v9 Save Migration & 3 Save Slots** | `options.bin` ver `6` (`PlatformBridge.java:1076, 1097`) preserves all 6 ships (`shipUnlocked[0..5]`), upgrades, powerups, weapons, Drop Zones, and crystals verbatim at new v9 ship prices (zero revocations); `reborn_campaign.bin` ver `4` (`101 B`) preserves `stageIndex`, `stageProgress`, `breachedBarrierMask`, `persistedCh5Kin`, `stage6BBeaconMask`; missing `reborn_ops.bin` loads cleanly with zero disk dirtying on empty slots; `CampaignBridge.isLegacyPreV6OptionsFile(0)` (`L926-944`) blocks `sanitizeV5EconomyOnFirstMigration()` from ever touching v6/v7/v8/v9 saves; `PlatformBridge.SLOT_WIPE_BASE_FILES` (`L48`) wipes all 6 `reborn_ops*.bin*` files on slot reset. | **PASS** |
| **All Prior v8 P0/P1 Fixes Confirmed in Compiled DEX** | v8 `P0-01` (`canOverloadBarrier` enforces `tier >= BARRIER_REQ_TIER[i]`, `CampaignManager.java:856`), v8 `P0-02` (`sanitizeDropZoneSpawns()` wired at `GameLogic.java:245` + `CampaignBridge.onNewGame():216`, `MAP_DROP_ZONE_REQ_PWR = {0,20,42,115,160}`, `DZ2 = 0 CR` free on Ch.1 clear), v8 `P0-03` (`stage6BBeaconMask` persisted as `0x10 | mask`), v8 `P1-05` (`isPowerPlantClearedInWorld()` `L860-896` `numTimesAttempted <= 0` gate removed), v8 `P1-06` (`creditSkippedStagesBefore()` + `forceCompleteRadarMission()`), terrain-relative High-Alt Flak suspended during bosses (`CampaignManager.java:957-960, 2297`), `V9-C5` `SpawnerManager.<clinit>:373 -> patchCrystalSpawnTable()`, `MoreCrystals` `+3%/lv` (`L1061`). | **PASS** |
| **All 12 Ops (`OP_1_1..6_2`), `SEC_1/2/4`, 15 BP Frags, 6 Relics, 3 Intra-Rematches & Economy Integrity** | Verified every required entity in `level1.bin` (`OP_1_2` FuelTrucks/OilDrums, `OP_2_2` 3x PoliceChoppers, `OP_3_1` Boom Town Civilians/Cops, `OP_4_1` 12x Tanks + 3x TankElites, `OP_4_2` ArmyOilTruck/CanvasTruck/OilDrum, `OP_5_1` 4x Politician + 7x Scientist, `OP_5_2` 7x `A51ReactorVessel` `cls 3 subType 35` + 45x Kempy, `OP_6_2` helicopter fallback when Radar auto-completed on DZ3/DZ4; `SEC_1` Kempy `(222,26)`, `SEC_2` SuperBoulder `(301,22)`, `SEC_4` MegaChasm `tx 545..590`). Verified `0` crystal dupes, `0` double-pays (`opsCompletedMask` 12-bit, `secretClearedMask` 4-bit, `bpFragMask` 15-bit, `relicMask` 6-bit, `twistClearedMask` 5-bit, `intraRematchFragMask` + `runRematchClaimedMask` 3-bit), `0` Solaris-0 pre-Ch.6 buy exploits (`ShipBridge.interceptUpgradesControl:596-616`), `RebornShipSystems` `-36%` CD cap (`L725`), `-55%` DR cap (`L991`), and single-application `RELIC_5` speed bonus (`L710-719`). | **PASS** |


---

### 5. Iteration 1 Re-Verification — Rebuilt Signed `Grabatron_Reborn_v9.apk` (`42,408,039 B`, SHA-256 `a2060a2a...5839bd17`)

Re-audited directly against rebuilt signed **`scratch\Grabatron_Reborn_v9.apk`** (`42,408,039 B` / `40.44 MiB`, SHA-256 `a2060a2ab7faa44c6c89b29a8bf991cfcf8c2c7755e481b1ee641b045839bd17`) and refreshed **`scratch\verify_reborn_v9_jadx\sources\com\fgol\`**:

- **`P0-CRITICAL`:** **`0`**
- **`P1-HIGH`:** **`0`** (all 3 blockers `V9-GP-01`, `V9-GP-02A/B`, `V9-GP-03` **VERIFIED CLOSED IN COMPILED DEX**)
- **`P2-POLISH`:** **`1`** (3 of 4 actionable P2s fixed; only benign `+2%` `RELIC_3` explosion overlap bounded by `55%` DR cap remains)
- **FINAL V9 GATE VERDICT (`breaker-gameplay`):** **`GO` (`0 P0 | 0 P1 | 1 P2`) — APPROVED FOR RELEASE**

| Ticket | Rebuilt DEX Proof (`verify_reborn_v9_jadx`) | Status |
| :--- | :--- | :---: |
| **`V9-GP-01` (`P1`)** | `RebornOps.java:474, 490-492, 519, 535-560, 1926-2016`: `OPS_RUNSTATE_VERSION = 2` (backward-compat `ver == 1 || 2`) persists `hvtUid`, `hvtOpId`, `lastEscapedHvtUid` AND unconditionally reads `op32HoldMs`/`op52HoldMs` before clamping (closing stream-alignment edge case). `tryPromoteWorldHvt()` prioritizes exact `pendingResumeHvtUid` match (no duplicate `"HVT SPOTTED"` toast), excludes `lastEscapedHvtUid`, and clamps HP idempotently (`RED-1` `< 30 -> 30`; `IRON-0` `< 15 -> 15`) — zero HP multiplication across Pause -> Continue. | **CLOSED** |
| **`V9-GP-02A` (`P1`)** | `CampaignBridge.java:130, 238, 245-260` + `CampaignManager.java:3417-3419, 3443`: null-safe, idempotent `syncWorldBlockerSpawners()` calls `ObjSpecialTrigger.forceTrigger(1)` when `chapter >= 1` (`spawnerPowerStationBlocker`) and `forceTrigger(0)` when `stageIndex >= 16` (`spawnerA51Blocker`), invoked on `onNewGame()`, `onLoadRunState()`, `completeChapter1()`, and `advanceStage()`. Confirmed `Spawner.killSpawnerAndObject()` (`Spawner.java:215-221`) safely null-checks `lastSpawnedObj`. Both Power Plant basement `(17,13)` from DZ0/DZ1 and Vault West Shaft `(1000,15)` from the surface on `5B..5D` are cleanly open! | **CLOSED** |
| **`V9-GP-02B` (`P1`)** | `RebornOps.java:851-853, 1044-1072, 2250-2266`: strictly enforces `safeGetEffectiveClawLiftTier() >= 3` on every `SEC_3` clear path (below Tier 3 never clears & fires teaser; passive Tier 3+ hover never clears while `sec3Engaged == false`). Adds reliable Tier 3+ completion via clearing 2 basement guards/scientists (`cls 12/13/22/23`, `tx 0..35, ty >= 20` — 10 real entities in `level1.bin`) OR engaging 1 guard then holding in Control Panel bay (`abs(tx-16) <= 4 && ty >= 21`) for `1.2s`, alongside module-impact & fast-throw shortcuts. | **CLOSED** |
| **`V9-GP-03` (`P1`)** | `CampaignManager.java:224, 2331-2349, 4235-4265`: removed duplicate `+RebornOps.getRelicHazardResistancePct()` from `safeGetHazardResistancePerc()` (now returns `ShipBridge.getHazardResistancePerc(i)` clamped `0..33%`, counting `RELIC_3` `+5%` once). Added `safeGetTotalShieldLevel(i)` (`SHIP_BASE_SHIELD_LEVELS = {1,2,2,3,4,5}` matching `ShipBridge.MIN_UPGRADES_MIRROR` + bought Shield pips) and gated Deep Vault Jammer on `shieldLv < 5 && res < 18` with honest alert `"VAULT JAMMER - UPGRADE SHIELD LV.5!"` (Xenoclaw LV.4 needs +1 pip -> LV.5; Solaris-0 LV.5 is immune stock). | **CLOSED** |
| **`V9-GP-P2-01/02/04`** | `CampaignManager.java:2413, 2435, 2450, 2564` add `&& !safeIsTwistActive()` to all 4 chapter boss auto-summons (all 5 twists verified strictly finite/non-blocking); `getNextUnlockGoalLine()` (`L1038, 1051, 4388-4398`) displays `ShipBridge.getCombinedShipDiscountPct()`; `RebornNpcWorld.java:951` caps repeat `killRadioDale()` drop to `1` Green crystal (`+50 CR`). | **CLOSED** |
