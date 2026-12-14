# Revision v9 — Lens 3: Ship Identity, Tactical Modules & Combat Curve Audit (`Grabatron_Reborn_v8.apk`)

**Authors:** `@ship-mechanics-dev` (6-Ship Archetypes, Passives, Modules, Claw/Ammo Economy, Talonator v8 AA Audit) + `@boss-ai-dev` (Sector Difficulty Curve, `level1.bin` Spawner Density, Ambient Air DPS, 4 Bosses & Apex I–V)
**Scope:** Strictly read-only code & binary audit of `scratch/reborn/src/{ships,bosses,campaign}/`, `scratch/verify_reborn_v8_jadx/`, and `level1.bin` (`mapW=1149, mapH=42`, `1 tile = 16.0m`). Zero device claims; zero edits to game code/assets.

---

## Executive Summary

Live playtesters reported that **air threats are the hardest part of the game** and that **ship/combat progression feels uneven**. Forensic v8 code analysis reveals why — **four compounding systemic bugs** directly sabotage air-combat feel and boss balance:
1. **`ObjFighterJet` (`objType == 9`) is 100% immortal & untargetable across all 6 ships** (`enableCollision = false` + empty `ObjPlane.triggerNextDamageState` + 5/6 modules ignore `objType == 9`), while Talonator's v8 flak mistakenly shoots harmless Farmlands `ObjCropSprayer`s.
2. **`ObjArmyHelicopter` hovers at `40.0m` hang-back (`fpHangBackDistance = 2621440`) at or above player altitude**, outranging 5 of 6 Tactical Modules (`26–38m`) and breaking **Solaris-0's Singularity Beam** (which forbids aiming horizontally/upward at non-boss targets!).
3. **Vanilla `GameLogic.fpDamageMultiplier` still scales ambient air/ground damage up to `3.00x`** (`192 HP` Heli missiles, `171 HP/s` Heli guns, `300 HP/s` unmitigated rotor blades) because `CampaignManager.getSectorDamageScaleForPlayer()` has **zero callers**, while High-Alt AA Flak (`tileY < 4`) & Fighter Jets (`camY < 72m`) fire inside boss duels and right above the Boom Town radar ridge (`Y = 51.9m`, `ty = 3.24`).
4. **Two broken boss damage pipelines silently drop offense to `0 HP`** (100% of Magnet Lv.3+/Talonator Crater boss bonuses rejected by `fpHitIFrames`; 100% of Talonator's homing Companion Volley & v8 Orbital Flak cars never registered in `RebornBosses`), while `GameLogic.process()` frame ordering causes `ObjHelicopter` AI to overwrite Talonator's v8 Gravity Lockdown on the exact same frame.

---

## 1. Six-Ship Archetype & Air-Threat Audit Matrix (Exact v8 Constants)

| Ship (Cost / Base PWR) | HP (`Base→Max`) / Spd (`ClawOut`) / Claw | Core Fantasy & Unique Verb | Air-Threat Answer (Choppers / Jets / Rockets) | Playstyle Shift Verdict | Module CD (Lv.0→RC4) & Economy Verdict |
|---|---|---|---|---|---|
| **T1 SCOUT** (`0 CR` / PWR `10`) | `125→191` / `40→58` (`0.88x`) / `11.9m`, `1.30x` snap, `0.75s` abduct | Nimble harvester-harrier; rocket whip-deflect + EMP stunner | **Weak in live play:** EMP (`30m < 40m` heli range) stuns `4.5s` & deletes rockets (`6/10` hits); Whip-Deflect (`2.0m` radius) too tiny for `50–75 m/s` rockets & missing `collideTypeFlags=-1` | Good agile baseline | `7.5s → 3.90s` (**P1:** `< 4.50s` stun = infinite perma-stun at RC4!) |
| **T2 MUSTAX** (`3,200 CR` / PWR `22`) | `165→253` / `40→58` (`0.82x`) / `12.5m`, `0.85x` inertia | Heavy car-brawler (`+28%` throw, `+2` car armor, `-25%` coll DR) | **Worst in fleet:** `0%` bullet/rocket DR, loses Whip-Deflect, slowest claw-out, `Kinetic Pulse` (`26m < 40m`, `8/10` hits) leaves choppers alive | **Regression vs Ch.2 air** despite fun car slams | `9.0s → 4.68s`; Capacitor (`3` hits) makes `450 CR` ammo packs obsolete |
| **T3 HORNET** (`9,500 CR` / PWR `40`) | `205→293` / `52→76` (`0.90x`) / `15.5m`, `1.38x` inertia | High-speed AA interceptor (`-30%` evade DR `>=85%` spd, `AIR SNIPE!`) | **Strongest jump, undermined by bugs:** `Lance` (`38m < 40m`) misses 40m choppers, locks `3s` dying corpses, 0 lead, tunnels @30fps, ignores Jets; passive `AIR SNIPE!` 1-shots choppers | **Strongest real playstyle shift** in fleet | `8.0s → 4.16s`; Capacitor keeps `Lance` freely available |
| **T4 TALONATOR** (`20,000 CR` / PWR `62`) | `275→363` / `46→64` (`0.96x`, `1.25x` heavy) / `13.1m`, `1.35x` grab | Heavy gravity cruiser (Companion Volley, AA Curve, Titan Crater, Orbital Flak Well) | **Best conceptual AA kit, held back by v8 bugs:** `42m` flak reaches 40m choppers & hijacks rockets (`24m`), **but** AI overwrites lockdown same frame, Jets immortal, `0`-debris sky/boss dry spells, flak deals `0 HP` to bosses | **Distinct & exciting** when cars exist; sluggish empty (`0.78x` inertia) | `11.0s → 5.72s` (**P1:** `< 6.05s` active well = 95% uptime spam at RC4!) |
| **T5 XENOCLAW** (`38,000 CR` / PWR `88`) | `315→403` / `58→83` (`0.88x`) / `14.0m`, `0.50s` (`2x`) abduct | Vampire predator (`+8/+4/+7 HP` siphon, `8x` Micro-Swarm leechers) | **Mixed:** Seekers intercept rockets & deal `8` hits/air, **but** `38m/34m < 40m` range, all 8 pile onto 1 target (incl. dying corpses!), ignore Jets | **Strong sustain identity** for A51/Vault | `11.5s → 5.98s`; shared `2.0s` siphon ICD causes weak kills to eat `+8 HP` abduct heals |
| **T6 SOLARIS-0** (`88,000 CR` / PWR `124`) | `370→458` / `64→90` (`0.94x`) / `15.0m`, `1.32x` throw | Endgame Precursor Ark (Solar Auto-Parry `12s` CD, `34m` Singularity Beam) | **Severe endgame letdown:** Beam (`34m < 40m`) **forbids aiming up/level at non-boss choppers** (`fpPos[1] >= beamStart[1]`), ignores Jets; Solar Parry ghosts through choppers | **Visually apex, mechanically weaker vs air swarms** than Hornet/XenoClaw | `14.0s → 7.28s`; dominant vs Bosses (`184→350 HP` cap), clunky vs ambient air |

---

## 2. Sector Difficulty, Spawner Density & Boss Combat Curve Summary

### 2.1 Sector Gates, Terrain Ceiling & Ambient Threat Density (`level1.bin`)

| Sector | Tile Range (`1t=16m`) | Barrier PWR/Tier | `getSectorRecPwr` | `minDiff` FP | Terrain `minY / medY` | Helis (E/M/H/L) | SAMs | Tanks | Ground Vehs | Heal Orbs |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| **S1 Pastures** | `tx 112..429` | — | `10` | `0.00` | `105.1m / 232.0m` | `4` (0/0/0/4) | `0` | `0` | `32` | `1` |
| **S2 Power Plant** | `tx 0..111` | `18` / T1 | `18` | `0.25` | `71.4m / 216.0m` | `1` (1/0/0/0) | `1` | `2` | `8` | `0` |
| **S3 Iron Canyon** | `tx 430..715` | `30` / T2 | `40` *(+10 gap)* | `0.50` | `103.4m / 212.2m` | `3` (3/0/0/0) | `5` | `0` | `15` | `3` |
| **S4 Boom Town** | `tx 716..895` | `52` / T3 | `66` *(+14 gap)* | `0.75` | **`51.9m` (`ty=3.24`!)** `/ 208.5m` | `3` (0/2/1/0) | `0` | `1` | `14` | `2` |
| **S5 Area 51** | `tx 896..1148, ty<16` | `82` / T4 | `96` *(+14 gap)* | `1.00` | `140.6m / 232.0m` | `2` (0/0/2/0) | **`9`** | **`15`** | `14` | **`0`** |
| **S6 Deep Vault** | `tx 992..1148, ty>=16` | `116` / T5 | `124` *(+8 gap)* | `1.00` | Underground | `0` | `0` | `0` | `0` | `8` |

### 2.2 Boss Duel Speed Ratios, Damage Scaling & TTK Pressure (Exact v8 Constants)

| Boss Encounter (Expected Build) | Player HP / ClawOut Spd | Boss HP / Spd (`Ratio`) | Missiles to Die (`1.0x/1.25x`) | Heavy Throw (Thru DR) | Sat Counter *(Unscaled!)* | Ult Cap | Ambient Overlap in Boss Arena (`level1.bin`) |
|---|---:|---:|---:|---:|---:|---:|---|
| **Ch.2 Valkyrie** (Fresh→Mid Mustax) | `165–209` / `32.8–37.7` | `360` / `44.0` (**`0.75–0.86x`**) | `4.9–6.1 / 3.9–5.0` | `34–41` (`14–16` DR) | `36` | `68` | `3` Army Helis (`tx 529, 565, 624`), `~352m` car spacing |
| **Ch.3 Icarus** (Fresh→Mid Hornet) | `205–249` / `46.8–57.6` | `480` / `54.0` (**`0.87–1.07x`**) | `4.7–5.7 / 3.7–4.5` | `35–47` (`0` Aegis) | `38` | `84` (`42` Aegis) | `HeliMed+HeliHard` (`112m` apart) + **`tx 847..873` ridge Flak!** |
| **Ch.4 Nightshade** (Fresh→Mid Talonator) | `275–319` / `44.2–55.7` | `640` / `64.0` (**`0.69–0.87x`**) | `5.1–5.9 / 4.0–4.7` | **`51→34!`** (Mirage bug) | `34` | `112` | `1 HeliHard + 4 SAMs + 7 Tanks`; `81.9 m/s` dash! |
| **Ch.6 Archon-Zero** (Mid XenoClaw) | `359` / `61.6` | `880` / `68.0` (**`0.91x`**) | `5.4 / 4.4` | `53` (`16` DR) | `40` | `144` | `1 HeliHard + 6 SAMs + 10 Tanks + 0 Surface Heal Orbs` |
| **APEX-V Archon** (Max Solaris-0) | `458` / `84.6` | `1,936` / `93.8` (**`0.90x`**) | **`4.2 / 3.4`** | `80` (`24` DR) | `40` (**`2.0%`**) | **`350` (`18.1%`)** | **`0` Health Orbs allowed**; Ult **`8.75×`** Sat Counter! |

---

## 3. Ranked Findings (`P0` / `P1` / `P2` — Exact v8 `file:line` Evidence & Fixes)

### P0 — Critical Broken Combat, Air-Threat & Boss Mechanics

#### 1. `[P0]` `ObjFighterJet` (`ObjPlane`, `objType == 9`) Is 100% Immortal & Untargetable Across All 6 Ships (While Talonator Shoots Harmless Crop Sprayers)
- **Evidence:**
  - `ObjFighterJet.java:25` calls `initPlaneCommon(..., false)` (`enableCollision = false`, `collideType = 0`, never added to `CollWorld`) -> thrown cars, claw hits, and hijacked `ObjRocket` raycasts pass straight through Fighter Jets.
  - `ObjPlane.java:126-141`: `inflictPointDamage()` only sets `forceExplode = true` if `instantDestructionHit == true`, and `triggerNextDamageState()` is a **literal empty no-op** when `!onlyFX` -> `applyHitsToEnemy()` (`RebornShipSystems.java:4253`) can deal 100+ hits without EVER killing a plane!
  - `RebornShipSystems.java:2986` (EMP), `3111` (Pulse), `4206` (Beam), `4269` (`findNearestThreat` for Lance/Swarm), `4311` (`findEnemyHitByPoint`), and `2476` (Hornet `AIR SNIPE!`) **all check `objType == 8` only and ignore `objType == 9`**.
  - `ShipBridge.java:1991-1996` (`isPlaneAlive`) matches `ObjCropSprayer` (`ObjCropSprayer.java:8`, harmless Farmlands prop plane!), causing Talonator's Gravity Well to waste `0.45s` flak launches on civilian planes while `applyGravityDragToPlane` (`ShipBridge.java:2078-2100`) never jams `ObjFighterJet.fpShotTimer` (`ObjFighterJet.java:13, 30-33`).
- **Impact:** Fighter Jets (`32–96 HP` / Elite `64–192 HP` `75 m/s` warheads) cannot be killed by ANY ship, weapon, or thrown car in v8 — pure un-counterable sky punishment.
- **Proposed Fix:**
  1. Restrict `ShipBridge.isPlaneAlive()` to `obj instanceof ObjFighterJet` (excluding `ObjCropSprayer`), and jam `((ObjFighterJet) p).fpShotTimer = Math.max(fpShotTimer, 65536)` inside `applyGravityDragToPlane` & `applyEmpStunToEnemy`.
  2. In `applyHitsToEnemy()` (or `ObjPlane.triggerNextDamageState` hook), set `((ObjPlane) obj).forceExplode = true` once `obj.numDamageHits + hits >= obj.numHitsToDestroy`, and include `isPlaneAlive(obj)` in EMP, Pulse, Lance, Swarm, Beam, and Hornet `AIR SNIPE!`.

#### 2. `[P0]` 5 of 6 Tactical Modules Are Outranged by `ObjArmyHelicopter`'s `40.0m` Hang-Back AI — and Solaris-0's Singularity Beam Forbids Aiming Up/Horizontally at Choppers
- **Evidence:**
  - `ObjArmyHelicopter.java:104` + `ObjHelicopter.java:253-287`: attacking Army Helicopters maintain `fpHangBackDistance = 2621440` (**`40.0m`**) and hover **level with or ABOVE player Y** (`fpTargetPos[1] - dy`).
  - `RebornShipSystems.java`: Scout EMP `EMP_MAX_RADIUS = 30.0m` (`L188`), Mustax Pulse `26.0m` (`L193`), Hornet Lance `findNearestThreat` = `38.0m` (`L3228`), Talonator AA Lockdown `28.0m` (`L205`), XenoClaw Swarm `38.0m` acquire / `34.0m` reacquire (`L4067`, `L3925`), and Solaris-0 Beam `BEAM_MAX_RANGE = 34.0m` (`L219`).
  - **Solaris-0 Ventral Lockout (`RebornShipSystems.java:4100-4103`):** When no boss is active, `if (foe != null && foe.fpPos[1] >= beamStart[1]) aim = foe.fpPos;` **strictly forbids aiming above or level with the ventral core** (`beamStart[1] = player.fpPos[1] + 2m`), while `findNearestThreat(..., false)` doesn't even prioritize air!
- **Impact:** Pressing Hornet's Lance, XenoClaw's Swarm, or Solaris-0's 88,000 CR Singularity Beam against an attacking Army Helicopter hovering at default 40m hang-back fires straight into empty dirt while the chopper shreds the player horizontally.
- **Proposed Fix:**
  1. Raise anti-air acquisition ranges past 40m hang-back: Lance `48m`, Swarm `46m` (reacquire `42m`), Talonator AA Lockdown `36m`, EMP `34m`, Solaris Beam `44m`.
  2. In `updateSingularityBeam()` (`L4096-4126`), enable full-360° tracking (identical to boss lock) whenever `findNearestThreat(beamStart, BEAM_MAX_RANGE, true)` returns an airborne `ObjHelicopter` or `ObjFighterJet`.

#### 3. `[P0]` `CampaignManager.getSectorDamageScaleForPlayer()` Is 100% Dead Code; Vanilla `GameLogic.fpDamageMultiplier` Scales Non-Boss Damage to `3.00x` & `fpDifficulty` Is One-Way Sticky
- **Evidence:**
  - `CampaignManager.java:748-781` (JADX `L414`) implements under-PWR penalty (`1.35x–1.50x`), Shield `hazardRes`, and Apex `+8%/rank` scaling — **zero callers anywhere in v8**.
  - `ObjPlayer.java:1412-1415` × `GameLogic.java:932-941`: all non-boss damage multiplies by vanilla `game.fpDamageMultiplier` (`1.00x` at `progress <= 250` -> **`3.00x`** at `progress = 1000`, `Spawner.java:254`).
  - `CampaignManager.java:2296-2299`: `getSectorMinDifficultyFP(tx)` (`0.00/0.25/0.50/0.75/1.00`) is one-way sticky (`if (fpDifficulty < minDiff) fpDifficulty = minDiff`) when returning to earlier sectors.
- **Impact:** Fresh-run SMASH breaches into Area 51 take `1.00x` (making the red `DANGER: REC PWR` banner a bluff), while long survival runs — even in Pastures — eat `3.0x` damage: Army Heli missile `64→192 HP`, Heli gun `57→171 HP/s`, Rotor Blade `100→300 HP/s` (`0%` DR because `RebornShipSystems.java:1100-1121` ignores `heliBladeHit`!). Maxed `458 HP` Solaris-0 dies in `<2.5s`.
- **Proposed Fix:**
  1. Wire `CampaignManager.getSectorDamageScaleForPlayer(tx, ty)` into `ObjPlayer.inflictDamage()` (or `scalePlayerPointDamage()`), cap `GameLogic.fpDamageMultiplier` at `1.35x`, and extend DR to `heliBladeHit`.
  2. Recompute `fpDifficulty = max(progressDiff, getSectorMinDifficultyFP(tx))` dynamically per sector so Pastures stays calm after visiting Area 51.

#### 4. `[P0]` High-Alt AA Flak (`tileY < 4`) & Fighter Jets (`camY < 72m`) Blast Players Hugging the Boom Town Radar Ridge (`tx 847..873`) and Third-Party All 4 Boss Duels
- **Evidence:**
  - `level1.bin` floor map (`TiledLevel.java:2237, 2351`): at **`tx 847..873` (`432m` ridge inside Project Icarus's `tx 760..895` arena & sole path east)**, solid ground rises to **`Y = 51.9m` (`tileY = 3.24`)** — strictly inside `CampaignManager.java:2500-2520` (`tileY < 4`, `Y < 64m` High-Alt Flak) AND `PlaneManager.java:50-96` (`camY < 72m`, up to 4 Fighter Jets). Neither checks `!RebornBosses.isBossActive()`!
  - `SpawnerManager.java:440-496` keeps full ambient military active during duels: Valkyrie (`3` Helis), Icarus (`HeliMed tx 811` + `HeliHard tx 818`, `112m` apart), Nightshade (`1 HeliHard + 4 SAMs + 7 Tanks`), Archon (`1 HeliHard + 6 SAMs + 10 Tanks + 0 Surface Heal Orbs`) while `BossBridge.java:403-450` deletes extra heal drops.
- **Impact:** Players flying 1m above Boom Town mountain soil get blasted by `"HIGH-ALT FLAK! DROP ALTITUDE!"` (`12–36 HP/1.15s`) and immortal Fighter Jets, while un-paused Army Helis & SAMs out-DPS the actual boss during story duels.
- **Proposed Fix:**
  1. Compute High-Alt Flak & `PlaneManager` jet ceilings relative to **height above local terrain** (`surfaceY - playerY > 112m`) instead of absolute world Y.
  2. Suspend High-Alt Flak, Fighter Jet spawns, and ambient Heli/SAM fire whenever `RebornBosses.isBossActive()` is true.

#### 5. `[P0]` Two Broken Boss Damage Pipelines Silently Drop Offense to `0 HP` (Magnet Lv.3+/Talonator Crater Bonus + Talonator Companion Volley & v8 Orbital Flak)
- **Evidence:**
  - **Pipeline A (`RebornBosses.java:3557-3564 -> L3768 -> L3716-3721`):** Direct claw throw sets `fpHitIFrames` (`0.18–0.22s`), then on the next line calls `RebornShipSystems.onBossClawHit()` (`L1440-1454`) -> `damageBossInRadius(..., false, -1, bonusDmg)`, which `RebornBosses` **immediately rejects as `0`** because `fpHitIFrames > 0`! 100% of Magnet Lv.3+ `+35%` and Talonator `+12` TITAN CRATER boss bonus is lost.
  - **Pipeline B (`RebornShipSystems.java:1239-1263, 2388-2441, 3439-3456` vs `RebornBosses.java:6052-6077`):** Talonator's 2-car Companion Volley and v8 Gravity Well `60–62 m/s` Orbital Flak explicitly lock & home onto `RebornBosses.getActiveBossPos()`, yet `RebornBosses.updateThrownObjectTracker()` ONLY registers `player.grabbedObj` on release and `RebornShipSystems.updateThrownTracker()` only proximity-hits choppers/planes -> **100% of Talonator's homing companion & flak cars pass through every boss for `0 HP`!**
- **Impact:** Both Magnet Lv.3+ milestone progression and Talonator's signature v8 multi-car/flak boss synergy silently deal zero damage in boss fights.
- **Proposed Fix:**
  1. Exempt `onBossClawHit` crater bonus from `fpHitIFrames` (via dedicated `applyBonusShockwaveDamage` or `isTrueCounter = true`).
  2. Expose `RebornBosses.registerPlayerThrownObj(GameObj obj, boolean fromModule)` and invoke it from `RebornShipSystems.registerThrownObject()` (honoring module caps when `fromModule == true`).

#### 6. `[P0]` `GameLogic.process()` Execution Order Overwrites Talonator v8 Gravity Lockdown Same-Frame — and Dale's `"PIRATE JAMMER (-18% AA)"` Only Lasts `45ms`
- **Evidence:**
  - **Talonator Frame Order:** `GameLogic.java:308` runs `RebornShipSystems.process(this)` **BEFORE** `GameLogic.java:311 -> 852 -> 439` runs `obj.process()`. Immediately afterward in the SAME frame, `ObjHelicopter.aiUpdateStateAttack()` (`ObjHelicopter.java:252-292`) unconditionally overwrites `fpAIDesiredPos`, resets `tryToShoot = true`, fights `fpVel` back in `updateBasicMovement()`, and overwrites `fpRot` before `paint()`! Likewise `ObjPlane.updateBasicMovement()` (`ObjPlane.java:76-79`) damps `fpVel[1]` and `fpRot` right back to `0`.
  - **Dale Pirate Jammer (`NpcBridge.java:509-512` vs `ObjRocket.java:250-251`):** `NpcBridge` scales `fpHeatSeekingRotSpeed` `×0.82` once (`33.55M→27.51M`), but `ObjRocket` decays it at `134.22M/s` to hard floor `8.39M` (`0.1425s` vs `0.1875s` = **`45ms` difference**, then 100% identical turn rate for `>92%` of flight!).
- **Impact:** Talonator's Gravity Lockdown pull/wobble visually fights itself every frame in live play (masked in unit tests that didn't call `heli.process()` after `RebornShipSystems.process()`), and completing Dale's Radio Shack quest gives ~0% real AA relief.
- **Proposed Fix:**
  1. Add a post-`updateGameState()` call (`RebornShipSystems.postWorldProcess(this)`) at `GameLogic.java:312` to apply Gravity Lockdown pull/jam/wobble AFTER vanilla enemy AI runs (and call `h.refreshCollision()` after `fpPos` drift).
  2. Multiply `step` in `ObjRocket.updateHeatSeeking()` (`L284`) by `82 / 100` whenever `CampaignManager.isPirateJammerUnlocked()` is true.

---

### P1 — High-Impact Ship Identity, Module Economy & Boss Curve Defects

#### 7. `[P1]` Reflected Rockets (Scout Whip-Deflect, Solaris-0 Solar Parry & Aegis Reflect) Ghost Through Enemy Helicopters + Scout's `2.0m` Parry Window Is Unusable
- **Evidence:** `ObjRocket.java:109-111` sets `collideTypeFlags &= ObjPlane.cCollideMask` (`-769`, stripping bit 8 Helicopter & bit 9 Plane) on subtypes `2/4/6`. Unlike `hijackEnemyRocket()` (`RebornShipSystems.java:3529`), `reflectProjectilesNear()` (`L2313-2333`) **never restores `r.collideTypeFlags = -1`** and blindly flips `-fpVel` when no boss is active. Scout's `SCOUT_DEFLECT_RADIUS = 2.0m` (`L280`) against `50–75 m/s` rockets (`0.83–2.5m/frame`) while whipping an empty claw `>= 24 m/s` creates a 1–2 frame window.
- **Impact:** Parrying helicopter missiles with Scout, Solaris-0, or Aegis Reflect never damages the helicopter that fired them, and touchscreen Scout players almost never successfully trigger Whip-Deflect.
- **Proposed Fix:** In `reflectProjectilesNear()`, set `r.collideTypeFlags = -1` and aim at `findNearestHijackTarget(r.fpPos, 42m, player)` when no boss is active; widen `SCOUT_DEFLECT_RADIUS` to `3.5m` (`229376`) and lower `SCOUT_WHIP_SPEED_MIN` to `18 m/s` (`1179648`).

#### 8. `[P1]` Reactor Core Lv.4 (`-48%` CD) + 3-Hit Claw Capacitor Re-Creates Perma-Stun / 95%-Uptime Spam & Makes Paid Hangar Ammo Obsolete
- **Evidence:**
  - `RebornShipSystems.java:824-832`: At Reactor Core Lv.4 (`-48%` CD), Scout EMP drops to **`3.90s` CD** (`> 3.80s` floor) vs **`4.50s`** `EMP_STUN_DURATION_FP` (`L189`) -> **100% infinite perma-stun!**
  - Talonator Gravity Well drops to **`5.72s` CD** vs **`5.60s + 0.45s = 6.05s`** active duration (`L843-846`) -> **95% uptime infinite Gravity Well** (0.33s downtime!).
  - `CAP_UNITS_PER_CHARGE = 3` (`L229`) generates 1 free cast every `~4–6s` of normal claw play and is consumed BEFORE Hangar ammo (`L2825-2829`), turning `AMMO_COSTS {350..950 CR}` (`ShipBridge.java:115`) into a dead trap for active players while starving beginners who miss the `24 m/s` throw speed gate.
- **Impact:** Re-introduces the exact late-game module spam the user hated in v1 while making Hangar ammo purchases redundant/confusing.
- **Proposed Fix:**
  1. Start `fpModuleCooldown` when a sustained module ENDS (or enforce `effectiveCd >= activeDuration + 3.5s` and `EMP_STUN <= 3.5s`, capping Reactor Core CD reduction at `-32%` = `-8%/lv`).
  2. Raise `CAP_UNITS_PER_CHARGE` `3 → 5` (lowering fast-throw threshold `24 → 18 m/s` so beginners build it reliably) and convert Hangar ammo packs into higher-impact overcharged reserve charges (e.g., `+20%` AoE/boss poise when fired from paid ammo) or remove paid ammo packs entirely in favor of pure Capacitor + Cooldown.

#### 9. `[P1]` Hornet Precision Lance & XenoClaw Micro-Swarm Lock Onto `3.0s` Dying Chopper Corpses, Lack Lead/Split-Target, Tunnel at 30fps & Spam `AIR SNIPE!`
- **Evidence:**
  - `RebornShipSystems.java:4266` (`findNearestThreat`) never checks `ShipBridge.isHelicopterAlive(obj)` -> both Lance (`6×8 = 48` hits) and Micro-Swarm (`8×8 = 64` hits, all 8 seekers assigned the SAME target at `L4067`) dump entire casts into already-crashing helicopters (`ObjHelicopter.java:21, 315` spiral `3.0s` before `deleted = true`).
  - `spawnLanceBolt()` (`L3234`) fires with `0` lead prediction against `24 m/s` Hard Army Choppers (`8–10m` displacement in `0.4s`) and uses point-only `2.5m` checks (`L3201`) on `96 m/s` bolts (`3.2m/frame` @ 30fps -> tunneling!).
  - Hornet `AIR SNIPE!` (`L2476-2485`) also omits `isHelicopterAlive(foe)`, re-firing `"AIR SNIPE!"` popups + shake every frame on a crashing chopper.
- **Impact:** Hornet and XenoClaw — the two ships players buy specifically to clear skies — frequently waste whole `8–11.5s` cooldowns on dead helicopters or whiff fast-moving choppers.
- **Proposed Fix:** Filter `isHelicopterAlive(obj)` inside `findNearestThreat()`, `findEnemyHitByPoint()`, and Hornet `AIR SNIPE!`; add `<= 0.45s` lead + segment hit test (`isPointNearSegment(boltPrev, boltPos, 2.5m)`) to Precision Lance; round-robin Micro-Swarm seekers across distinct live threats inside 46m.

#### 10. `[P1]` Mustax (First Paid Upgrade, `3,200 CR`) Feels Worse vs Ch.2 Air Threats Than Scout, and Talonator Suffers Zero-Debris Dry Spells
- **Evidence:**
  - **Mustax (`ShipBridge.java:78-80`, `RebornShipSystems.java:59, 77, 1077, 3078-3115`):** Same `40 m/s` base speed as Scout, `26%` lower inertia (`0.85x` vs `1.15x`), slowest claw-out (`0.82x`), loses Whip-Deflect, `-25%` DR applies ONLY to collisions (`inflictCollDamage`, `0%` vs bullets/rockets!), and `Kinetic Pulse` (`26m`, `8/10` hits) leaves choppers alive.
  - **Talonator (`RebornShipSystems.java:3259-3524`, `ShipBridge.java:82`):** In sparse high sky, Deep Vault, or boss arenas with `0` loose `objType == 4` cars, Gravity Well fires `0` flak (only `3/10` crunch hits inside `28m`) and Companion Tether does nothing; base speed drops from Hornet's `52 m/s` (`1.38x`) to `46 m/s` (`0.78x` empty inertia).
- **Impact:** Players buying their very first ship upgrade (`3,200 CR`) entering Iron Canyon's Army Heli + SAM spike feel slower and squishier than in Scout; Talonator feels awesome over roads but toothless in open-sky arenas.
- **Proposed Fix:**
  1. Give Mustax `-18%` flat explosive/missile DR (in addition to `-25%` coll DR), bump base speed `40→44 m/s` (inertia `0.85→0.95x`), and let `Kinetic Pulse` (`32m`) fling enemy rockets back outward + apply a `2.5s` stagger/knockback to choppers (`8` hits + missile slam).
  2. When Talonator's Gravity Well has `vortexPulledCount == 0`, fire synthetic Violet Gravity Shards every `0.90s` (`2` hits each, `<= 6` total so non-1-shot holds, plus boss damage within `112` cap) and raise Talonator empty inertia `0.78→0.92x`.

#### 11. `[P1]` Boss Satellite Counters Don't Scale Past Ch.3, Nightshade Mirage *Nerfs* Heavy Throws (`51–80 → 34 HP`), and Shield-Breaker Ults Break Icarus Aegis + `25ms` Same-Cast Drop
- **Evidence:**
  - `RebornBosses.java:292, 311, 2613`: Flat `BOSS_SAT_COUNTER_DMG {36, 38, 34, 40}` and `REFLECT_TIER_DMG {18..42}` never scale with Claw Mult or Apex Rank (`APEX-V Archon = 1,936 HP`: Shard counter = `40 HP` [`2.0%`] vs Solaris Beam = `350 HP` [`18.1%`, **`8.75×` stronger**] — inverting Claw-First!).
  - `RebornBosses.java:3556-3559`: Hitting real Nightshade during Mirage replaces `finalDmg` (`51–80 HP` heavy throw!) with flat `34 HP` (`-33%..-58%`).
  - `RebornBosses.java:1107-1114`: `ultShatter = canShatterShield` never resets `false` on Icarus -> EMP/GravWell/Beam shatter Icarus Aegis + stagger (`L3735`) while Relay Pods stay alive; during Hyper-Armor `updateBossDefenseState` (`L2956/2987`) re-arms next frame so Solaris ticks `1 & 3` double-proc shatter bonuses!
  - `RebornBosses.java:3716-3720, 3768`: `fpHitIFrames = 150ms` vs `allowSameCastMultiTick <= 125ms` drops converging Micro-Swarm seekers & vertical `96 m/s` Lance bolts inside a `25ms` dead zone.
- **Impact:** Endgame Apex duels punish signature claw counterplay in favor of Ult-battery farming, Nightshade punishes skilled heavy throws, and Icarus's Relay Pod puzzle is accidentally bypassed.
- **Proposed Fix:** Use `Math.max(finalDmg, 34)` on Nightshade Mirage break; scale `BOSS_SAT_COUNTER_DMG` / `REFLECT_TIER_DMG` by `APEX_ULT_SCALE_PERC` + `0.5×` claw mult (`>= 10%` bossMaxHp floor); force `ultShatter = false` on Icarus, cap shatter `1x/castId`, and exempt same-cast multi-ticks from `fpHitIFrames`.

#### 12. `[P1]` Boss Cruise Speeds Outpace Claw-Out Ships (`0.69x–0.90x`) & `LOCKDOWN REGEN` (`60m / 5s`) Punishes Fetching Ground Vehicles
- **Evidence:**
  - `RebornBosses.java:281, 302` (`44/54/64/68 m/s × 1.00..1.38x`) vs `ShipBridge.java:192` × `CLAW_OUT_SPEED_FP`: Fresh Mustax vs Valkyrie = `32.8 vs 44.0` (`0.75x`); Fresh Talonator vs Nightshade = `44.2 vs 64.0` (`0.69x`, `81.9 m/s` dash!); Fresh XenoClaw vs Archon = `51.0 vs 68.0` (`0.75x`); Maxed Solaris-0 vs APEX-V Archon = `84.6 vs 93.8` (`0.90x`).
  - `RebornBosses.java:1930-1950`: `absDx > 60m` triggers `+2.5% HP/s` `LOCKDOWN REGEN` after `5s` (despite `308–352m` car spacing in Valkyrie/Icarus arenas), and `12s` underground hard-resets the boss to `100%` HP.
- **Impact:** Players hauling a car to smash a boss literally cannot catch the boss, and diving down/sideways to grab fresh ordnance triggers boss healing.
- **Proposed Fix:** Cap boss cruise speed `<= 1.05x` active `fpMovementSpeedFast` (Apex V cap `1.22x`), widen `outOfDuel` leash `60m → 120m` (`7864320`), and pause boss HP (never reset to `100%`) when briefly underground.

---

### P2 — Ambient Air Lethality, Stat Clarity & Endgame Compression Polish

#### 13. `[P2]` Vanilla `ObjArmyHelicopter` Out-DPSes Early/Mid Story Bosses (`38–57 HP/s` Gun + `64 HP` Missile + `100 HP/s` Rotor + Respawn Auto-Upgrade)
- **Evidence:** Even at `1.0x` progress, a single Med/Hard `ObjArmyHelicopter` deals `38–57 HP/s` bullets (`ObjArmyHelicopter.java:24-40`, `ObjBullet.java:25`), `44.5–64 HP` homing missiles every `0.67–1.0s` (`ObjBlastRadius.java:32`), and `100 HP/s` unmitigated rotor damage (`ObjHelicopter.java:378, 410`) while taking `10` hits and auto-upgrading Easy→Med→Hard on respawn (`SpawnerManager.java:626-630`) — out-DPSing Ch.2 Valkyrie (`34 HP` / `3.35s`) and Ch.3 Icarus (`44 HP` / `2.90s`).
- **Impact:** Routine sector travel through Canyon/Boom Town feels deadlier and less fair than marquee story boss fights.
- **Proposed Fix:** Tone down Army Heli missile damage (`64→36 HP`, `44.5→26 HP`) and gun cadence (`10→6 shots/s`), apply `scalePlayerPointDamage` DR to `heliBladeHit`, and allow claw-grabbing EMP/stunned choppers.

#### 14. `[P2]` Stat Role Inversion (`Speed` Out-Tanks `Shield` vs Bullets/AA), 1-HP Chip-Hit Kill-Chain Wipe & XenoClaw Shared Siphon ICD
- **Evidence:**
  - `RebornShipSystems.java:1090-1130`: Speed Lv.3+ gives **`-35%..-40%`** bullet+explosion DR (`+5%/pip + 20%` Sonic Slipstream), whereas Shield pips give **`0%`** bullet DR and only **`3.5%..14%`** blast DR (`getHazardResistancePerc >> 1`).
  - `ObjPlayer.java:1419`: ANY 1-HP bullet graze calls `game.resetKillChain()`, wiping the `14`-kill chain needed for Earned Tactical Boosts (`RebornShipSystems.java:2040`).
  - `RebornShipSystems.java:286, 1663`: `XENO_SIPHON_ICD_FP = 2.0s` shares one timer across `+4 HP` claw kills and `+8 HP` abductions, letting a weak kill eat a high-value abduct heal.
- **Impact:** Players upgrading Shield expecting bullet survivability get far less mitigation than Speed buyers; Tactical Boosts are needlessly hard to earn under light chip fire; XenoClaw's vampire loop feels inconsistent.
- **Proposed Fix:** Give Shield `+4%/pip` bullet+blast DR (trimming Speed Sonic Slipstream `20% → 12%`); only reset `playerKillChain` when single-hit damage `>= 10 HP` (or drop chain by half instead of `0`); give XenoClaw abductions a separate ICD or priority top-up (`+4 HP` delta if a `+4` kill just fired).

#### 15. `[P2]` `getSectorRecPwr` vs `BARRIER_REQ_PWR` Mismatch Flashes False Red Danger Banners + Apex IV–V Zero-Heal Compression & Missing Boss DR Telegraph
- **Evidence:**
  - `CampaignManager.java:86, 1197-1214, 3762-3763`: `BARRIER_REQ_PWR {18, 30, 52, 82, 116}` vs `getSectorRecPwr {10, 18, 40, 66, 96, 124}` creates a `10–14 PWR` mismatch on Sectors 3–6 — flashing false red `DANGER: REC PWR X` right after legally clearing a barrier (and would trigger a `1.40x` penalty once `[P0-03]` is wired!).
  - `BossBridge.java:425` + `RebornBosses.java:301`: Apex IV–V deletes ALL health orbs (`0` heals) while APEX-V Archon hits `109–136 HP`/missile (`3.4` hits kills `458 HP` Solaris-0) and `166 HP/s` beam.
  - `RebornBosses.java:3634, 5410-5508`: Archon P2 `"PHALANX BLOCKED!"` gives no counter hint, and boss HP bars don't flag active `0.40x`/`0.30x` DR.
- **Impact:** Confusing red warnings after lawful progression, binary attrition walls on Apex IV–V, and opaque boss armor states.
- **Proposed Fix:** Align `getSectorRecPwr` with `BARRIER_REQ_PWR` (`{10, 18, 30, 52, 82, 116}`); allow `1` capped `25 HP` heal orb per `25s` (or `+20 HP` siphon on Poise Break / Satellite Counter) in Apex IV–V; change toast to `"PHALANX BLOCKED - USE SHARDS!"` and display `[ARMORED]` / `[PHALANX]` on the boss bar when DR is active.
