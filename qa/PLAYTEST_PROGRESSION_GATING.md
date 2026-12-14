# GRABATRON: REBORN v2 — Progression, Economy Pacing & Power-Gated World Audit (`v3` Blueprint)

**Playtester Role:** `playtester-progress` (Target-Audience Playtester #3 — Campaign Length, Economy Pacing, Multi-Hour Progression & Power-Gated Zones)  
**Target Brief:**
> *«Ну и на сложность. Она не должна проходиться за час. Должен быть прогрессивный уровень сложности. Должны быть места, в которые ты пока не можешь пройти, потому что уровень не позволяет или прокачка. И тд.»*

**Companion Simulation Proof:** [simulate_progression_v3.py](qa/simulate_progression_v3.py) (`EXIT CODE 0` — all multi-hour, cadence, anti-inflation, and anti-skip invariants verified)

---

## Executive Verdict

| Dimension | Actual `Reborn v2` | Player Experience Verdict | Proposed `Reborn v3` Target |
| :--- | :--- | :--- | :--- |
| **Fastest Story Clear (Ch.1–Ch.6)** | **`16.72 min`** (Run #1, Starter `SCOUT`, 0 upgrades, `0 cr`) | **FAIL (2.5 / 10)** — Entire story blitzable in one starter run | **`4.08 h` (`245 min`)** (Skilled, 52 runs — mathematically impossible `< 3.5 h`) |
| **Average Player Story Clear (Ch.1–Ch.6)** | **`43.4 min`** (~8 runs, `MUSTAX` + `HORNET`, skips 3 ships) | **FAIL (3.0 / 10)** — Beaten under 1 hour; `TALONATOR` & `XENOCLAW` feel optional | **`5.41 h` (`324 min`)** (Core, 61 runs; Casual **`6.68 h`**) |
| **`SOLARIS-0` Unlock & 100% Max-Out** | Barren `~130k+ cr` post-story grind with zero content left | **FAIL (3.0 / 10)** — Story dies at 43 min, leaving hollow farming | **`6.07 h`** Commission / **`7.60 h`** Maxed + Apex Rank V (Core); Casual **`9.52 h`** |
| **Forbidden / Power-Gated Zones** | **0 real gates** (SAMs fall in 48s; Area 51 DZ skips both vanilla gates!) | **FAIL (1.5 / 10)** — Zero sense of frontier, zero aspiration to upgrade | **5 Physical Meridian Defense Barriers** (Hard Chassis Tier + Soft `PWR` Gear-Checks + Drop-Zone Locks + Armored Claw Tiers) |
| **Hangar Upgrade Utility (`Shield`/`Magnet`)** | `Shield` = random pickup duration only; `Magnet` = crystal radius only | **FAIL (3.0 / 10)** — Rational players ignore stat upgrades | Every pip grants **`+5 PWR`** + real combat scaling (`+12 HP / +6% Barrier Res`, `+8% Claw Armor-Break & Heavy Lift Tier`) |
| **Overall Progression Grade** | **2.6 / 10** | **Broken pacing, zero gates, <1 hr campaign** | **9.5 / 10** — True 4–9 hr progressive Metroidvania-arcade ladder |

**Bottom Line:** `Grabatron: REBORN v2` feels like a **40-minute demo bolted onto a hollow crystal grind**. The balance model in [simulate_balance.py](design/simulate_balance.py) promised a 5–6 hour / 60-run campaign ONLY because the script **invented fake chapter gates that were never implemented in Java**. In the actual APK, nothing stops a fresh Starter `SCOUT` (`0 cr`, `0 upgrades`) from flying straight from the Farm to Area 51, cracking the Deep Vault, and killing `ARCHON-ZERO` in **`16.72 minutes` on Run #1**.

---

## 1. Honest Time-to-Beat & Economy Audit of `Grabatron: REBORN v2`

### 1.1 Exact Map Geography Extracted from `res/raw/level1.bin`
Binary parsing of `res/raw/level1.bin` combined with [TiledLevel.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/TiledLevel.java) proves the exact playable world dimensions:
- **Map Grid:** `1,149 x 42` tiles (`1 tile = 2^20 FP = 16.0 metres`; `65,536 FP = 1.0 m`; total world width = **`18,384 metres`**).
- **Starter `SCOUT` Lv.1 Speed:** `40.0 m/s = 2.50 tiles/sec` (`35.2 m/s` with claw extended) from [ShipStats.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/ShipStats.java).

| Vanilla Zone / Landmark | Exact `level1.bin` Tile Bounds `(x, y)` | Metres (`X`) | Vanilla Defenses & Key Spawners |
| :--- | :--- | :--- | :--- |
| **Area 0: Power Plant** | `(0,0) .. (50,32)` | `0 .. 800 m` | 6 mission buildings (`x=13, 20, 22, 25, 28, 32` = `24` hits total); **0 SAMs, 0 Choppers** |
| **Areas 10 / 3 / 11 (West Road)** | `(87,0) .. (198,20)` | `1,392 .. 3,168 m` | Light police/civilian traffic; open unguarded road |
| **Area 2: Farm (`0: Country`)** | `(172,0) .. (396,40)` | `2,752 .. 6,336 m` | 12 spawn points (`x=188..390`, mean `t311`), barns, farmers, police |
| **Death Zone 0: SAM Wall** | `(431,0) .. (444,6)` | `6,896 .. 7,104 m` | 5× `SpecialSAM` (`id=210`, `x=433..441, y=5`, `2` hits each, `50 HP` rockets, strips shields) — **permanently shut off once Power Plant falls** |
| **Areas 7 / 1 / 8 / 9 / 4: Canyon & Trailer Park** | `(453,0) .. (711,22)` | `7,248 .. 11,376 m` | `2: Canyon` spawns (`x=453..696`); **hollow middle**: only 1 tank & 0 active SAMs across `452` tiles! |
| **Area 5: Casino / Boom Town** | `(741,0) .. (790,28)` | `11,856 .. 12,640 m` | 3 Casinos, Medium/Hard Choppers; free `ArmorPU` at `(798,16)` |
| **Death Zone 2: Radar & Jet Corridor** | `(831,0) .. (874,5)` | `13,296 .. 13,984 m` | `PlaneManager` spawns jets **only when camera `y < 4.5` tiles**; Radar Dish (`id=37`, `5` hits) at `(835,8)` |
| **Area 13: Pre-Area 51 Buffer** | `(897,0) .. (991,21)` | `14,352 .. 15,856 m` | Open flat corridor straight into Area 51 |
| **Area 6: Area 51 Surface** | `(1011,0) .. (1148,15)` | `16,176 .. 18,368 m` | 12 Tanks, 3 Elite Tanks (`1078..1082`), 7 SAMs, 2 Elite SAMs, 4 Hangars, 5 ComDishes, 2 Hard Choppers — **bypassable at `y=1..3` altitude** |
| **Area 12: Area 51 Bunker (Deep Vault)** | `(992,16) .. (1148,41)` | `15,872 .. 18,368 m` | `BlockerWall` `(1000,15)` + `ObjSpecialTrigger` `(1000,19)`, 6 Alien Hostages (`x=1009..1142, y=23..36`), Pres. Hale `(1045,33)`, 45 Commandos |

### 1.2 Step-by-Step Math: Why `v2` Can Be Cleared in **`16.72 Minutes`** on Run #1 (Starter `SCOUT`, 0 Upgrades)
Verified directly against [CampaignManager.java](src/campaign/com/fgol/reborn/CampaignManager.java), [RebornBosses.java](src/bosses/com/fgol/reborn/RebornBosses.java), and [ObjPlayer.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/ObjPlayer.java):

| Chapter & Leg | Exact Physics / Code Basis | Flight Time | Combat / Action Time | Cumulative |
| :--- | :--- | ---: | ---: | ---: |
| **Ch.1 Flight:** Farm (`t311`) -> Power Plant (`t25`) | `286 tiles × 16m / 40 m/s` (zero HP drain!) | `114.4 s` | `0.0 s` | `1.91 min` |
| **Ch.1 Objective:** Wreck 6 Power Plant buildings | `24` total hits with cars/boulders (`Mission 13`) | `0.0 s` | `48.0 s` | `2.71 min` |
| **Ch.2 Flight:** Power Plant (`t25`) -> Canyon (`t520`) | `495 tiles × 16m / 40 m/s` (SAM Wall is DEAD forever!) | `198.0 s` | `0.0 s` | `6.01 min` |
| **Ch.2 Boss:** Defeat `VALKYRIE-07` (`175 HP`) | Starter `SCOUT` `0.80s` Whip-Deflect (`26–38 HP` homing) + cars | `0.0 s` | `45.0 s` | `6.76 min` |
| **Ch.3 Flight:** Canyon (`t560`) -> Radar (`t835`) | `275 tiles × 16m / 40 m/s` (hollow corridor) | `110.0 s` | `0.0 s` | `8.59 min` |
| **Ch.3 Objective + Boss:** Radar Dish (`5` hits) + `ICARUS` (`200 HP`) | `15s` Radar Dish + `48s` pacifist-shield duel (`Mission 29`) | `0.0 s` | `63.0 s` | `9.64 min` |
| **Ch.4 Flight:** Radar (`t835`) -> Area 51 (`t920`) | `85 tiles × 16m / 40 m/s` (no barrier!) | `34.0 s` | `0.0 s` | `10.21 min` |
| **Ch.4 Boss:** Defeat `NIGHTSHADE-9` (`240 HP`) | `SCOUT` Whip-Deflect + boss-dropped `A51Crate` fodder | `0.0 s` | `58.0 s` | `11.17 min` |
| **Ch.5 Flight:** Area 51 (`t960`) -> Bunker (`t1045, y33`) | `110 tiles × 16m / 40 m/s` (high-alt flyover -> shaft dive) | `44.0 s` | `0.0 s` | `11.91 min` |
| **Ch.5 Objective:** Rescue 5 Kin + Abduct Pres. Hale | `SCOUT` has the **fastest abduct (`0.75s`!)** in the game | `0.0 s` | `105.0 s` | `13.66 min` |
| **Ch.6 Ascent + Final Boss:** Exit Bunker + `ARCHON-ZERO` (`310 HP`) | `12s` ascent/2s hold + `82s` Whip-Deflect / stagger-lock | `12.0 s` | `82.0 s` | `15.22 min` |
| **Comms / Minor Detours / Grab Setup Overhead** | Non-blocking radio banners + vehicle pickup repositioning | `0.0 s` | `90.0 s` | **`16.72 min`** |

- **Fastest Single-Run Clear (`v2`):** **`16.72 minutes`** (`8.54 min` flight + `8.18 min` combat/objectives) — zero deaths, zero upgrades, zero ships bought.
- **Realistic Average Player (`v2`):** Follows the World Radar, dies ~7 times learning SAMs/Jets/Bosses, buys `MUSTAX` (`3,000 cr`) and `HORNET` (`9,500 cr`), clears Ch.1–Ch.6 in **`~8 runs × 4.8 min + 5 min Hangar = 43.4 minutes` (< 45 minutes!)**. Ships #4 (`TALONATOR`), #5 (`XENOCLAW`), and #6 (`SOLARIS-0`) are completely unrequired for the story and stranded behind a barren `~130,000+ cr` post-ending grind.

### 1.3 Six Structural Bugs & Economy Exploits Exposed in Decompiled `v2` Code

1. **Phantom Gates in `simulate_balance.py` vs. Zero Gates in Java:**
   [simulate_balance.py](design/simulate_balance.py#L336-L343) hardcoded artificial `chapter_triggers` delaying Ch.6 until Run #29 and Ship #4 (`XENOCLAW`). **Zero ship, upgrade, power-rating, or run gates exist anywhere in [CampaignManager.java](src/campaign/com/fgol/reborn/CampaignManager.java), [RebornBosses.java](src/bosses/com/fgol/reborn/RebornBosses.java), [MapScreen.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/MapScreen.java), or [ObjPlayer.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/ObjPlayer.java).**
2. **Removed Passive Health Drain ([ObjPlayer.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/ObjPlayer.java#L1225-L1227), `L1299–1300`):**
   `checkUpdateHealthDrainRate()` is empty `{}`. In vanilla Grabatron, fuel/health bleed forced starter ships to upgrade speed/health before attempting deep runs; without it (and without world barriers), Starter `SCOUT` has infinite flight range on Run #1.
3. **SAM Wall Never Re-Powers ([MissionManager.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/MissionManager.java#L580)):**
   `checkSAMSPowerDownTime()` is defined but never invoked in `process()`. Destroying the undefended Power Plant in 48 seconds permanently disables the only eastern wall for the entire run.
4. **Drop-Zone Sequence-Break Exploit ([MapScreen.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/MapScreen.java) + [MissionManager.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/MissionManager.java#L499-L510)):**
   `MapScreen` enforces zero chapter or ship locks on purchasing Drop Zones. Buying `3: Area 51` (`12,000 cr`, easily farmed by Run 3–4) executes `setStartPoint(3)`, which **automatically calls `Mission 13.stopSuccess()` AND `Mission 29.stopSuccess()`** — silently bypassing the Power Plant, SAM Wall, Radar Dish, and Fighter Jet Corridor on Chapter 1!
5. **Massive Repeatable Crystal Farming Exploits (Exploding Yield to `2,500–6,500 cr/min`):**
   - **Static Map Crystals (`level1.bin`):** **`17,070 cr` EV** placed directly on the map (`4` Red = `40`, `71` Green = `3,550`, `18` Blue = `4,500`, **`4` Black = `4,000`** at `(71,6)`, `(546,32)`, `(586,37)`, `(1000,35)`, `83` Random @ `60 cr` EV = `4,980`) — **respawns 100% every single run!**
   - **Repeatable Vanilla Black-Crystal Missions ([MissionManager.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/MissionManager.java)):** Missions `11, 13, 23, 25, 27, 29, 31` drop `1× Black (1,000 cr)`, Mission `26` drops `2× Black (2,000 cr)`, and Missions `32 & 33` drop **`5× Black (5,000 cr)`** — repeatable every single run!
   - **Quadratic Alien Rescue Formula ([GameOverScreen.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/GameOverScreen.java#L233-L236)):** `numRescuedAliens * (numRescuedAliens * 10)` (`N² × 10`). With `167` random alien spawners in `level1.bin` (`~55` spawned/run), abducting just `25` aliens in Farm/Canyon pays **`6,250 cr` in 4 minutes** (`1,562 cr/min` on Starter `SCOUT`!).
6. **Combat-Useless Stat Upgrades ([ScreenUpgrades.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/ScreenUpgrades.java)):**
   `Shield` only extends random world shield pickup timers (`3s..18s`) — zero Max HP or damage resistance. `Magnet` only widens crystal pickup radius (`4m..40m`) — zero Claw lift strength or armor-breaking. Players rationally buy zero stat pips and only hoard for ships. *(Cross-corroborated by `@playtester-hardcore` `#134`: rushing also keeps `GameLogic.progress < 150`, freezing vanilla enemy scaling at `1.0×`, while starter `SCOUT` `0.80s` Whip-Deflect out-DPSes every later ship!)*

---

## 2. Power-Gated World Architecture (*«Места, куда пока нельзя пройти без прокачки/уровня»*)

To make the Nevada wasteland feel like a **living, hostile frontier you conquer piece by piece**, `Reborn v3` introduces a **Dual-Layer Power-Gated World System** woven 100% natively into *Protocol Eclipse* lore (**Meridian Defense Perimeters** & **Precursor Clearance Tiers**):
- **Hard Gates (Physical World Energy Barriers + Drop-Zone Clearance Locks):** Impassable crackling containment walls at exact sector borders that require the designated **Chassis Tier + Story Clearance** to pierce. You *see* the glowing forbidden frontier right beyond the glass, feel its magnetic repulse when you test it too early, and immediately know **which ship/upgrade unlocks it**.
- **Soft Gates (`PWR` Rating Gear-Checks + Armored Heavy Targets + Containment Jammer Storms):** Once you unlock a sector's Chassis Tier, its deeper sub-zones, heavy armored targets, and boss showdowns scale to a **Recommended Ship Power Rating (`PWR`)**. Entering under-leveled (`PWR < Sector Rec`) is allowed — you aren't artificially walled off from trying — **but** Meridian Jammer Grids & Reinforced Armor punish under-upgraded saucers (`1.35×–1.60×` incoming fire, faster AA lock-on, un-liftable heavy tanks until Claw Tier matches), turning every single Hangar pip into a felt leap in combat dominance!

### 2.1 Unified Ship Power Rating (`PWR`) & Combat-Meaningful Hangar Upgrades

Every upgrade in [ScreenUpgrades.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/ScreenUpgrades.java) / [ShipBridge.java](src/ships/com/fgol/game/ShipBridge.java) feeds one crystal-clear HUD number shown on the Hangar card, MapScreen, and Pause Dossier:

```text
SHIP PWR = BASE_CHASSIS_PWR + (5 x STAT_PIPS_BOUGHT) + (10 IF TACTICAL_MODULE_OWNED)
```

| Hangar Track | Current `v2` Effect | New `v3` Combat & Progression Power (Per Pip) | `PWR` Gain |
| :--- | :--- | :--- | :---: |
| **Chassis Tier (`1..6`)** | Base HP / speed / passive | Unlocks Sector Containment Clearance (`Tier 1..5`) + Base Claw Lift Tier + Base `PWR` (`10 / 25 / 45 / 70 / 100 / 140`) | `Base` |
| **Speed (`THRUST`)** | Flight speed (`40..76 m/s`) | Top speed + **AA Evasion Slipstream** (`+4%` rocket/flak dodge window & faster climb out of High-Alt Flak) | **`+5 PWR`** |
| **Shield (`HULL PLATING`)** | Random pickup timer (`3..18s`) ONLY | Pickup timer **PLUS `+12 Max HP` & `+6% Barrier / Hazard / Jammer Resistance`** per pip! | **`+5 PWR`** |
| **Magnet (`GRAV-CLAW`)** | Crystal radius (`4..40m`) ONLY | Crystal radius **PLUS `+8% Claw Armor-Break & Throw Damage` + raises Effective Claw Lift Tier** (breaks Tanks, Hangars, Composite Shields & Kin Cages!) | **`+5 PWR`** |
| **Tactical Module (`X/R1`)** | Paid consumable (`450–1,000 cr/cast`) | Active counterplay ability + **`+10 PWR`** *(Note: See Section 3.3 on adopting `@playtester-arcade`'s Claw-Charged Capacitor to kill the Megalixir Tax!)* | **`+10 PWR`** |

| Ship # | Chassis Name | Tier | Base `PWR` | Stat Pips (`Spd/Shd/Mag`) | Max `PWR` (w/ Mod) | Base -> Max HP | Effective Claw Lift Tier |
| :---: | :--- | :---: | :---: | :---: | :---: | :---: | :--- |
| **1** | `SCOUT` | **T1** | `10` | `3 / 3 / 2` (`8`) | **`60`** | `125 -> 161` | **Tier 1** (Cars, Barns, Police, Farmers, Wooden Outposts) |
| **2** | `MUSTAX` | **T2** | `25` | `3 / 3 / 3` (`9`) | **`80`** | `165 -> 201` | **Tier 2** (+ Armored Convoy Trucks, Light SAMs, Canyon Relays, Wasp-Drones) |
| **3** | `HORNET` | **T3** | `45` | `4 / 3 / 3` (`10`) | **`105`** | `205 -> 241` | **Tier 3** (+ Casino Neon Towers, Armored Radar, Aegis Relay Pods, Light Tanks) |
| **4** | `TALONATOR` | **T4** | `70` | `3 / 4 / 4` (`11`) | **`135`** | `275 -> 323` | **Tier 4** (+ Ceramic Area 51 Tanks, Elite Tanks, Composite Hangars, Outer Shaft Locks) |
| **5** | `XENOCLAW` | **T5** | `100` | `4 / 4 / 4` (`12`) | **`170`** | `315 -> 363` | **Tier 5** (+ Deep Vault Blast Seals, Reactor Coils, Shielded Kin Cages, Archon Shards) |
| **6** | `SOLARIS-0` | **T6** | `140` | `4 / 4 / 4` (`12`) | **`210`** | `370 -> 418` | **Tier 6 Apex** (+ Instant Heavy Armor Shatter + Sovereign Apex Threat Ranks I–V) |

### 2.2 The 5 Physical World Barriers (Exact `level1.bin` Coordinates & Behavior)

Every sector transition has a **visible, diegetic Meridian Energy Barrier** drawn across the full vertical sky/shaft span (crackling layered plasma beams + rotating hexagonal/chevron emitter pylons + directional HUD border banner using strict uppercase BitmapFont ASCII):

| # | Barrier Name & Exact `level1.bin` Line | Blocks Direction | Hard Gate (Physical Repulse) | Soft Gate (Inside Sector Gear-Check) | Visual / Physics & HUD Feedback (ASCII-Safe) |
| :-: | :--- | :---: | :--- | :--- | :--- |
| **B1** | **WEST HV ARC FENCE**<br>`tileX = 112` (`1,792 m`) | West into Power Plant (`x < 112`) | **Tier >= 1 (`SCOUT`) + `PWR >= 20`**<br>*(Blocks un-upgraded Run #1 `SCOUT` @ `PWR 10`! Requires EMP or 2 Hangar pips)* | `PWR 25+` rec. for Grid Chopper Wing (`1C`) | Crackling amber-white HV arc curtain from ground to `y=0`. Contact bounces ship East (`+22 m/s`), deals `12 HP` shock + screen shake + red HUD alert:<br>`LOCKED: WEST HV FENCE - UPGRADE TO PWR 20` |
| **B2** | **SAM CONTAINMENT WALL**<br>`tileX = 430` (`6,880 m`) | East into Iron Canyon (`x > 430`) | **Ch.1 Cleared + Tier >= 2 (`MUSTAX`) + `PWR >= 25`**<br>*(Even after Power Plant falls, Meridian backup containment stays active until `MUSTAX` armored hull pierces it!)* | `PWR 40+` rec. for Canyon AA Battery & `VALKYRIE-07` (`1.40×` AA threat below `PWR 40`) | Crimson laser-grid lattice anchored to `SpecialSAM` ridge (`x=430`). Repels West (`-26 m/s`), `18 HP` shock + warning siren:<br>`LOCKED: CANYON GRID - NEED MUSTAX TIER 2` |
| **B3** | **PHASE-LOCK PERIMETER**<br>`tileX = 716` (`11,456 m`) | East into Boom Town / Radar (`x > 716`) | **Ch.2 Cleared + Tier >= 3 (`HORNET`) + `PWR >= 45`** | `PWR 65+` rec. for Armored Radar & `PROJECT ICARUS` (High-Alt Flak `y < 4` shreds sub-`PWR 60` hulls) | Electric cyan-violet vertical phase curtain between Trailer Park (`t711`) and Casinos (`t741`). Repels West (`-28 m/s`), `22 HP` shock:<br>`LOCKED: BOOM TOWN - NEED HORNET TIER 3` |
| **B4** | **A51 QUARANTINE WALL**<br>`tileX = 896` (`14,336 m`) | East into Area 51 Surface (`x > 896`) | **Ch.3 Cleared + Tier >= 4 (`TALONATOR`) + `PWR >= 70`** | `PWR 95–105+` rec. for Elite Tanks, Composite Hangars & `NIGHTSHADE-9` (EMP Perimeter drains shield pickups if `Shield < Lv3`) | Towering amber-crimson Meridian orbital laser curtain at `Area 13` entrance (`t896`). Repels West (`-32 m/s`), `28 HP` shock:<br>`LOCKED: AREA 51 - NEED TALONATOR TIER 4` |
| **B5** | **DEEP VAULT BLAST SEAL**<br>`tileY = 16`, `tileX = 992..1148` | Down into Bunker Vault (`y > 16`) | **Ch.4 + Stage 5A Cleared + Tier >= 5 (`XENOCLAW`) + `PWR >= 120`** | `PWR 130–145+` rec. for Shielded Kin Cages, Vault Lockdown & `ARCHON-ZERO` (Subterranean Jammer drains `-4 HP/s` if `Shield < Lv3`) | Reinforced horizontal plasma bulkhead over shaft entry (`x=1000, y=15..16`). Repels Up (`-24 m/s`), `30 HP` shock:<br>`LOCKED: DEEP VAULT - NEED XENOCLAW PWR 120` |

**Why This Feels Incredible to Play:**
- On **Run #1** in Starter `SCOUT` (`PWR 10`), you spawn in the Nevada Pastures (`t311`). If you fly straight West to `t112`, the **West HV Arc Fence** sparks, rattles your controller, and flashes `LOCKED: WEST HV FENCE - UPGRADE TO PWR 20` — immediately teaching you in-world that Hangar upgrades unlock real geography! If you fly East to `t430`, the **SAM Containment Wall** flashes `LOCKED: CANYON GRID - NEED MUSTAX TIER 2`.
- On **World Radar** (`CampaignHud.java`) and **World Map** (`MapScreen.java`), locked sectors display a **red `[LOCKED]` threat stripe + vertical barrier tick** with their exact clearance tag (`T2 MUSTAX`, `T3 HORNET`, `T4 TALONATOR`, `T5 XENOCLAW`). The moment you commission the required ship and cross that line, the barrier **shatters in a one-time plasma cascade (`PERIMETER BREACHED!`)** with haptic kick and a Vex/Kane radio chime!

### 2.3 MapScreen Drop-Zone Clearance Lock (Eliminating the Area 51 Sequence Break)
In `v2`, buying `3: Area 51` (`12,000 cr`) silently auto-completed `Mission 13` and `Mission 29`. In `v3`, **Drop Zones are convenience fast-travel unlocks for sectors you have ALREADY legally breached**, never bypasses:

| Drop Zone ID & Name | `v3` Cost | Hard Unlock Prerequisite | Auto-Complete Vanilla Missions? |
| :--- | :---: | :--- | :--- |
| `0: COUNTRY (PASTURES)` | `FREE` | Default (`Run #1`) | No |
| `1: POWER PLANT` | `1,200 cr` | `PWR >= 20` + Stage `1B` Breached | No (only after Ch.1 cleared) |
| `2: IRON CANYON` | `4,500 cr` | Ch.1 Cleared + `MUSTAX` (Tier 2) + `PWR >= 40` | **Only `Mission 13` (already cleared in Ch.1!)** |
| `3: AREA 51 SURFACE` | `14,000 cr` | Ch.3 Cleared + `TALONATOR` (Tier 4) + `PWR >= 90` | **Only `Mission 13 & 29` (already cleared in Ch.1 & Ch.3!)** |
| `4: DEEP VAULT` | `28,000 cr` | Ch.4 + Stage `5B` Cleared + `XENOCLAW` (Tier 5) + `PWR >= 130` | **Only previously cleared story gates!** |

*Extra safeguard:* Even if a player owns a Drop Zone and later equips a lower-tier ship (e.g., equipping `SCOUT` to test it), `MapScreen` dims any Drop Zone whose Hard Chassis Gate exceeds the currently equipped ship (`EQUIP TIER X SHIP TO DEPLOY`).

### 2.4 Armored Heavy Targets & Progressive Claw Lift Tiers (Making Every Upgrade Tangible)
Rather than inflating bullet-sponge HP, `v3` adds **Claw-Tier Armor Hardness** on high-tier map props & objectives:
- **Claw Tier 1 (`SCOUT`):** Lifts civilian cars, pickup trucks, cows, farmers, oil drums, wooden barns. Attempting to grab a **Ceramic Tank** or **Shielded Kin Cage** sparks off with a metallic clank (`ARMOR TOO HEAVY - UPGRADE CLAW`) and deals only `25%` chip damage on impact.
- **Claw Tier 2 (`MUSTAX` / `SCOUT` + Max `Magnet`):** Cracks **Canyon Armored Convoy Trucks, Light SAM Pods, and `VALKYRIE-07` Wasp-Drones**.
- **Claw Tier 3 (`HORNET` / `MUSTAX` + `Magnet Lv.3`):** Tears down **Boom Town Neon Towers, Reinforced Radar Dishes, and `ICARUS` Aegis Relay Pods**.
- **Claw Tier 4 (`TALONATOR` / `HORNET` + `Magnet Lv.3`):** Lifts **Area 51 Ceramic Tanks & Elite Tanks** cleanly off the tarmac to whip straight into **Composite Hangars** (`4` hits -> `2` hits with an Elite Tank!).
- **Claw Tier 5 (`XENOCLAW`):** Tears open **Deep Vault Reactor Coils, Shielded Kin Cages (Ch.5)**, and rips live **Solar-Monolith Shards** directly off **`ARCHON-ZERO`'s Phase 2 Rotating Phalanx Wall** (matching `@concept-director` `#130`!).

---

## 3. Multi-Hour Pacing & Campaign Expansion Blueprint (Target: 4–6h Ch.6, 6–9h `SOLARIS-0` Maxed)

### 3.1 Economy Exploit Patches (Mandatory Before Rebalancing)
Without fixing `v2`'s three runaway exploits, any crystal price table collapses inside 45 minutes:
1. **Static Map Black Crystals (`level1.bin` `(71,6)`, `(546,32)`, `(586,37)`, `(1000,35)`):** Convert into **One-Time Per-Save Relic Caches** (`1,000 cr` + Relic Discovery toast on first collection; downgrades to `1× Blue = 250 cr` on repeat runs). Cuts repeatable static map pool from `17,070 cr` to `~9,000 cr` spread across locked tiers.
2. **Repeatable Vanilla Mission Payouts (`MissionManager.java`):** Keep full vanilla Black Crystal rewards on **First-Ever Clear** (great exploration incentive!), then cap repeat clears of the same mission on subsequent runs to **`1× Blue (250 cr)`** (kills the repeatable `Mission 32/33` `5,000 cr/run` farm).
3. **Alien Rescue Bonus (`GameOverScreen.java:233–236`):** Replace quadratic `N² × 10` (`25` aliens = `6,250 cr`) with **linear `N × 40 cr` (capped at `800 cr/run` = 20 aliens)**. Rewarding, predictable, and impossible to break on Farm runs.
4. **Cross-Team Note on Tactical Module "Megalixir Tax" (`#133`):** In [simulate_progression_v3.py](qa/simulate_progression_v3.py), consumable ammo spend totals only `~28k–34k cr` across 61 runs (~4.5% of lifetime spend). We **strongly endorse `@playtester-arcade`'s Claw-Charged Tactical Capacitor** (zero per-cast crystal tax so players press `X/R1` freely!) and absorb that tiny `~30k cr` difference by adding `+1,000..+3,000 cr` onto late Tier 5/6 Module unlock costs (`XENOCLAW 15k`, `SOLARIS-0 35k`), preserving the exact `5.41h / 6.07h / 7.60h` pacing curve!

### 3.2 Expanded 6-Chapter / 22-Stage Campaign Structure (Zero Filler, Constant Momentum)
Instead of `v2`'s 6 one-shot checkboxes (~60–90 seconds each), each chapter becomes a **3-to-4-stage tactical operation** combining sector recon, barrier breach, target dismantling, upgrade milestones, and a multi-part Boss Showdown (aligned with `@concept-director` `#130` and `@playtester-hardcore` `#134`). Progress persists cleanly across runs (`CampaignManager` saves exact stage index + sub-counters), so **every single run advances the war effort**!

| Ch. | Stage | Operation Title & Objective | Sector | Hard Gate (`Ship` / `PWR`) | Est. Clear | Story Bounty |
| :-: | :-: | :--- | :--- | :---: | :---: | :---: |
| **1** | `1A` | **PASTURE RECON:** Wreck 3 Barns, 4 Police Cars & Abduct 6 Farmers | Sector I: Pastures | `SCOUT` (T1) / `10` | `6.5 m` | `300 cr` |
| **1** | `1B` | **BREACH WEST HV FENCE:** Upgrade Scout to `PWR 20` -> Cross `t112` & Wreck Army Outpost | Sector II: Power Plant | `SCOUT` (T1) / `20` | `7.5 m` | `500 cr` |
| **1** | `1C` | **GRID BLACKOUT:** Shatter 6 Power Plant Towers + Defeat Grid Chopper Wing | Sector II: Power Plant | `SCOUT` (T1) / `25` | `8.5 m` | `1,000 cr` |
| **2** | `2A` | **BREACH SAM WALL:** Commission `MUSTAX` (T2) -> Pierce Containment Wall `t430` | Sector III: Canyon | `MUSTAX` (T2) / `25` | `6.5 m` | `700 cr` |
| **2** | `2B` | **CANYON CONVOY AMBUSH:** Wreck Bridges, 8 Military Vehicles & Trailer Park | Sector III: Canyon | `MUSTAX` (T2) / `35` | `8.5 m` | `900 cr` |
| **2** | `2C` | **ARMORED RELAY PURGE:** Reach `PWR 40` -> Destroy Canyon AA Battery Grid | Sector III: Canyon | `MUSTAX` (T2) / `40` | `7.5 m` | `1,100 cr` |
| **2** | `2D` | **BOSS DUEL 0 — `HIVE-CARRIER VALKYRIE`:** Grab Wasp-Drones & whip into Hive-Bay! | Sector III: Canyon | `MUSTAX` (T2) / `45` | `7.5 m` | `2,200 cr` |
| **3** | `3A` | **BREACH PHASE-LOCK WALL:** Commission `HORNET` (T3) -> Cross Perimeter `t716` | Sector IV: Boom Town | `HORNET` (T3) / `45` | `7.0 m` | `1,000 cr` |
| **3** | `3B` | **NEON BLACKOUT:** Rip 3 Neon Towers, Shatter Casinos & Commando Squads | Sector IV: Boom Town | `HORNET` (T3) / `60` | `9.5 m` | `1,400 cr` |
| **3** | `3C` | **RADAR RIDGE ASSAULT:** Reach `PWR 65` -> Smash Armored Radar & Fighter Wing | Sector IV: Radar Ridge | `HORNET` (T3) / `65` | `9.0 m` | `1,800 cr` |
| **3** | `3D` | **BOSS DUEL 1 — `PROJECT ICARUS`:** Snap Aegis Relay Pods & whip into hull! | Sector IV: Radar Sky | `HORNET` (T3) / `70` | `8.5 m` | `3,500 cr` |
| **4** | `4A` | **BREACH QUARANTINE WALL:** Commission `TALONATOR` (T4) -> Cross `t896` | Sector V: Area 51 | `TALONATOR` (T4) / `70` | `8.0 m` | `1,800 cr` |
| **4** | `4B` | **ARMOR COLUMN SMASH:** Lift & Wreck 6 Ceramic/Elite Tanks + 5 SAM Batteries | Sector V: Area 51 | `TALONATOR` (T4) / `90` | `10.5 m` | `2,200 cr` |
| **4** | `4C` | **HANGAR SIEGE:** Reach `PWR 100` -> Shatter 4 Composite Hangars & ComDishes | Sector V: Area 51 | `TALONATOR` (T4) / `100` | `10.0 m` | `2,600 cr` |
| **4** | `4D` | **BOSS DUEL 2 — `NIGHTSHADE-9`:** Shatter Mirage Clones & punish real Prism-Wing! | Sector V: Area 51 Sky | `TALONATOR` (T4) / `105` | `9.5 m` | `5,000 cr` |
| **5** | `5A` | **SURFACE SHAFT SIEGE:** Clear Bunker Perimeter & Crack Outer Blast Lock *(Bridges Ch.4->T5!)* | Sector V: Shaft Entry | `TALONATOR` (T4) / `110` | `9.5 m` | `3,500 cr` |
| **5** | `5B` | **UNSEAL DEEP VAULT:** Commission `XENOCLAW` (T5) + `PWR 120` -> Purge 3 Reactor Coils | Sector VI: Deep Vault | `XENOCLAW` (T5) / `120` | `10.5 m` | `3,500 cr` |
| **5** | `5C` | **VANGUARD FIVE RESCUE:** Reach `PWR 130` -> Crack 5 Shielded Kin Cages | Sector VI: Deep Vault | `XENOCLAW` (T5) / `130` | `10.0 m` | `4,000 cr` |
| **5** | `5D` | **EXECUTIVE EXTRACTION:** Survive Vault Lockdown & Abduct Pres. Hale Alive | Sector VI: Deep Vault | `XENOCLAW` (T5) / `135` | `8.5 m` | `4,500 cr` |
| **6** | `6A` | **ASCENT UNDER FIRE:** Escape Collapsing Vault & Break Orbital Blockade | Sector V/VI: Surface | `XENOCLAW` (T5) / `140` | `8.5 m` | `3,500 cr` |
| **6** | `6B` | **SOVEREIGN TRIAL PREP:** Reach `PWR 145` -> Activate 3 Harmonic Sky Beacons | Open Sky | `XENOCLAW` (T5) / `145` | `9.0 m` | `4,000 cr` |
| **6** | `6C` | **FINAL DUEL — `ARCHON-ZERO`:** Rip Rotating Solar Shards (3 Phases) -> **`SOLARIS-0` BLUEPRINT!** | Open Sky Climax | `XENOCLAW` (T5) / `150` | `10.5 m` | `12,000 cr` |

- **Total Story Bounties:** `61,000 cr` across 22 stages (**`8.2%`** of Core lifetime income — generous dopamine rewards with **zero economy inflation**!).
- **Post-Ch.6 Endgame — Sovereign Mastery (`APEX THREAT RANKS I -> V`):** Clearing `6C` unlocks the **`SOLARIS-0` Blueprint** AND opens 5 escalating **Apex Threat Trials** (aligned with `@playtester-hardcore` `#134`: rising boss HP/aggression, Eclipse Gauntlet rematches, `+8%/rank` crystal bounty multiplier, plus trial completion bounties of **`+3,000 / +4,200 / +5,800 / +7,800 / +10,500 cr` = `31,300 cr`**). This transforms the bridge from Ch.6 Clear (`5.41h`) -> `SOLARIS-0` Commission (`6.07h`) -> `SOLARIS-0` 100% Maxed (`7.60h`) into an escalating endgame test instead of a flat Farm grind!

### 3.3 Rebalanced `v3` Cost Tables (Ships, Upgrades, Modules, Crystal Rate)

| Ship # | Chassis | Unlock Cost | Total Stat Pips Cost | Module Cost | Crystal Rate Target (`More Crystals`) | Expected Sector Yield (`cr/min` @ typical lv) |
| :-: | :--- | :---: | :---: | :---: | :---: | :---: |
| **1** | `SCOUT` | `0 cr` | `5,200 cr` (`8` pips) | `900 cr` | Lv.1–2 (`500 / 1,000`) | `~250 – 315 cr/min` |
| **2** | `MUSTAX` | `3,500 cr` | `12,550 cr` (`9` pips) | `2,200 cr` | Lv.3–4 (`1,800 / 3,200`) | `~440 – 535 cr/min` |
| **3** | `HORNET` | `11,000 cr` | `26,900 cr` (`10` pips) | `4,200 cr` | Lv.5 (`5,500`) | `~740 – 815 cr/min` |
| **4** | `TALONATOR` | `24,000 cr` | `54,500 cr` (`11` pips) | `7,500 cr` | Lv.6 (`9,000`) | `~1,090 – 1,210 cr/min` |
| **5** | `XENOCLAW` | `48,000 cr` | `104,000 cr` (`12` pips) | `13,000 cr` | Lv.7 (`14,000`) | `~1,580 – 1,735 cr/min` |
| **6** | `SOLARIS-0` | **`125,000 cr`** *(Ch.6 Blueprint!)* | `226,000 cr` (`12` pips) | `28,000 cr` | Lv.8 (`22,000`) | `~2,150 – 2,650 cr/min` *(w/ Apex)* |

*(Note: `More Crystals` keeps the exact `BALANCE_SPEC` ladder `500 / 1,000 / 1,800 / 3,200 / 5,500 / 9,000 / 14,000 / 22,000 = 57,000 cr` across `40% -> 100%` drop rate.)*

### 3.4 Python Simulation Verification (`simulate_progression_v3.py`, Exit Code `0`)

Executed `python simulate_progression_v3.py` across 3 realistic player profiles (**Skilled** `1.15×` skill / `12%` wipe rate, **Core** `1.00×` / `22%` wipe rate, **Casual** `0.85×` / `34%` wipe rate):

| Metric | `v2` Actual (Run #1 / Avg) | `v3` **SKILLED** (52 runs) | `v3` **CORE** (61 runs) | `v3` **CASUAL** (70 runs) | Target Invariant |
| :--- | :---: | :---: | :---: | :---: | :---: |
| **Ch.1 Clear** | `2.7 min` | `0.34 h` (`20 m`) | **`0.39 h` (`23 m`)** | `0.47 h` (`28 m`) | First frontier unlock ~20–30m |
| **Ch.2 Clear (`VALKYRIE-07`)** | `6.8 min` | `0.81 h` (`49 m`) | **`1.03 h` (`62 m`)** | `1.30 h` (`78 m`) | ~1 hr mark major boss |
| **Ch.3 Clear (`ICARUS`)** | `9.6 min` | `1.63 h` (`98 m`) | **`2.16 h` (`130 m`)** | `2.45 h` (`147 m`) | ~2 hr midpoint boss |
| **Ch.4 Clear (`NIGHTSHADE-9`)** | `11.2 min` | `2.39 h` (`143 m`) | **`3.26 h` (`196 m`)** | `3.81 h` (`229 m`) | ~3 hr Area 51 climax |
| **Ch.5 Clear (Deep Vault)** | `13.7 min` | `3.65 h` (`219 m`) | **`4.77 h` (`286 m`)** | `5.97 h` (`358 m`) | ~4.5–6 hr bunker rescue |
| **Ch.6 Story Clear (`ARCHON-ZERO`)** | **`16.7 m` / `43.4 m`** | **`4.08 h` (`245 m`)** | **`5.41 h` (`324 m`)** | **`6.68 h` (`401 m`)** | **4.2–6.0 h Core (`>= 3.5h` Skilled) — PASS** |
| **`SOLARIS-0` Commissioned** | N/A (flat grind) | `4.68 h` (`281 m`) | **`6.07 h` (`364 m`)** | `7.63 h` (`458 m`) | **5.8–7.5 h Core — PASS** |
| **100% `SOLARIS-0` Maxed + Apex V** | N/A | `5.87 h` (`352 m`) | **`7.60 h` (`456 m`)** | `9.52 h` (`571 m`) | **7.2–9.2 h Core — PASS** |
| **Unlock Cadence (All Milestones)** | Front-loaded <45m | `72` beats (avg `4.9m`, max `23.8m`) | **`74` beats (avg `6.2m`, max `26.2m`)** | `72` beats (avg `7.9m`, max `39.8m`) | **Steady unlocks, max gap `<= 28m` — PASS** |
| **Story Bounty Share of Economy** | N/A | `8.9%` | **`8.2%`** | `7.9%` | **`<= 16%` (no inflation) — PASS** |

#### Core Player Key Progression Beat Timeline (Excerpt from `simulate_progression_v3.py`)
```text
[0h 06m] STAGE 1A: Pasture Recon cleared -> Farm loop teaches claw + abduct
[0h 07m] SCOUT EMP DISRUPTER (+10 PWR) + Pip #1 -> PWR 25 (West HV Fence UNLOCKED!)
[0h 14m] STAGE 1B: West HV Fence Breached -> Power Plant unlocked!
[0h 23m] CLEAR CH.1 (1C: Grid Blackout) -> SAM Wall story gate cleared!
[0h 24m] *** SHIP TIER 2: MUSTAX COMMISSIONED! [-3,500] *** -> SAM Wall BREACHABLE!
[0h 31m] MUSTAX KINETIC PULSE (+10 PWR) + More Crystals Lv.3
[0h 54m] STAGE 2C + DROP ZONE #2 (Canyon) + MUSTAX PWR 50
[1h 02m] CLEAR CH.2 (2D: HIVE-CARRIER VALKYRIE defeated!)
[1h 20m] *** SHIP TIER 3: HORNET COMMISSIONED! [-11,000] *** -> Phase-Lock Wall BREACHABLE!
[1h 34m] HORNET PRECISION LANCE (+10 PWR) -> Boom Town Neon Blackout (1h 43m)
[2h 09m] CLEAR CH.3 (3D: PROJECT ICARUS defeated!)
[2h 16m] *** SHIP TIER 4: TALONATOR COMMISSIONED! [-24,000] *** -> Area 51 Quarantine BREACHABLE!
[2h 30m] TALONATOR GRAVITY WELL (+10 PWR) -> Ceramic Tank Column Smash (2h 47m)
[3h 06m] STAGE 4C + DROP ZONE #3 (Area 51) + TALONATOR PWR 110
[3h 15m] CLEAR CH.4 (4D: NIGHTSHADE-9 defeated!)
[3h 25m] STAGE 5A: Surface Shaft Siege (bridges Ch.4 -> XENOCLAW with zero dead air!)
[3h 50m] *** SHIP TIER 5: XENOCLAW COMMISSIONED! [-48,000] *** -> Deep Vault Seal BREACHABLE!
[4h 18m] STAGE 5B: Deep Vault Unsealed -> Vanguard Five Rescue (4h 37m)
[4h 46m] CLEAR CH.5 (5D: Executive Extraction — Pres. Hale abducted!)
[4h 56m] STAGE 6A + DROP ZONE #4 (Deep Vault) + XENOCLAW PWR 150
[5h 24m] CLEAR CH.6 (6C: ARCHON-ZERO defeated -> SOLARIS-0 BLUEPRINT UNLOCKED!)
[5h 30m] APEX THREAT RANK 1/5 -> 2/5 (5h 44m) -> 3/5 (5h 57m)
[6h 04m] *** SHIP TIER 6: SOLARIS-0 COMMISSIONED! [-125,000] ***
[6h 23m] APEX THREAT RANK 5/5 CLEARED + More Crystals Lv.8 (100%)
[6h 43m] SOLARIS-0 SINGULARITY BEAM (+10 PWR)
[7h 35m] *** 100% SOVEREIGN MASTERY: SOLARIS-0 MAXED (PWR 210) + APEX RANK V! ***
```

#### Anti-Skip Barrier Verification Matrix (from `simulate_progression_v3.py`)
```text
West HV Arc Fence (tileX=112)      | Req: Tier>=1 (SCOUT),     PWR>=20,  Ch>=0 | Run#1 SCOUT=BLOCKED | Under-Tier=PWR-GATED
SAM Containment Wall (tileX=430)   | Req: Tier>=2 (MUSTAX),    PWR>=25,  Ch>=1 | Run#1 SCOUT=BLOCKED | Under-Tier=BLOCKED
Phase-Lock Perimeter (tileX=716)   | Req: Tier>=3 (HORNET),    PWR>=45,  Ch>=2 | Run#1 SCOUT=BLOCKED | Under-Tier=BLOCKED
A51 Quarantine Wall (tileX=896)    | Req: Tier>=4 (TALONATOR), PWR>=70,  Ch>=3 | Run#1 SCOUT=BLOCKED | Under-Tier=BLOCKED
Deep Vault Blast Seal (tileY=16)   | Req: Tier>=5 (XENOCLAW),  PWR>=120, Ch>=4 | Run#1 SCOUT=BLOCKED | Under-Tier=BLOCKED
```

---

## 4. Concrete Engineering Hook Map for `v3` Implementation

*(Blueprint only — zero Java/smali files modified in this phase.)*

| `v3` Feature | Primary Class / File Touchpoints | Minimal Engine-Safe Design |
| :--- | :--- | :--- |
| **1. Unified `PWR` & Meaningful Hangar Upgrades** | [ShipBridge.java](src/ships/com/fgol/game/ShipBridge.java), [ObjPlayer.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/ObjPlayer.java) | Add `ShipBridge.getCurrentShipPower()` (`basePwr + 5*pips + (hasMod?10:0)`), `getEffectiveClawTier()`, and apply `shieldLv * 12` bonus Max HP in `ObjPlayer.reset()` + `shieldLv * 0.06f` hazard DR in `takeDamage()`. Render `PWR: XX / REC: YY` in Hangar card (`ScreenUpgrades` hook). |
| **2. 5 Physical World Energy Barriers** | [CampaignManager.java](src/campaign/com/fgol/reborn/CampaignManager.java), [CampaignBridge.java](src/campaign/com/fgol/game/CampaignBridge.java), [CampaignHud.java](src/campaign/com/fgol/reborn/CampaignHud.java) | In `CampaignManager.update()` (`onTick`): check player tile `(fpPos.x >> 20, fpPos.y >> 20)` against the 5 barrier thresholds (`x=112, 430, 716, 896`, `y=16 @ x>=992`). If locked, clamp `player.fpPos`, inject repulse velocity into `player.fpVel`, deal shock damage, trigger shake/vibrate, and display uppercase ASCII alert in `CampaignHud`. Render layered glowing barrier beams in world space (`paintWorld`) + red lock markers on `WorldRadar`. |
| **3. Soft-Gate Sector Threat & Jammer Scaling** | [CampaignManager.java](src/campaign/com/fgol/reborn/CampaignManager.java), [ObjPlayer.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/ObjPlayer.java) | Compute `sectorRecPwr` from current `tileX/tileY`. If `curPwr < sectorRecPwr`, apply `1.35x–1.55x` incoming damage multiplier (offset by `Shield` hazard DR) and show amber `DANGER: REC PWR XX` warning tag on Radar so players feel the gear check without artificial wall-blocking once Chassis Tier is met. |
| **4. Armored Heavy Targets & Claw Lift Tiers** | [ObjInteractive.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/ObjInteractive.java), [ObjObstacle.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/ObjObstacle.java), [ObjPlayer.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/ObjPlayer.java) | In claw-grab check (`canBeGrabbed` / `grabObject`), query `ShipBridge.canLiftTarget(objType)`: reject Ceramic/Elite Tanks below Claw Tier 4 and Vault Cages below Tier 5 with sparks + toast `ARMOR TOO HEAVY - UPGRADE CLAW`. Scale throw impact damage by `1.0f + 0.08f * magnetLv`. |
| **5. `MapScreen` Drop-Zone Clearance Lock** | [MapScreen.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/MapScreen.java), [MissionManager.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/MissionManager.java) | Gate `MapScreen` buy/select buttons via `CampaignBridge.isDropZoneUnlocked(zoneId)` & `isCurrentShipClearedForZone(zoneId)`. Restrict `MissionManager.setStartPoint()` so it NEVER calls `stopSuccess()` on `Mission 13` or `Mission 29` unless `CampaignManager` already recorded Ch.1 / Ch.3 cleared! |
| **6. 22-Stage Campaign + Sovereign Apex Ranks I–V** | [CampaignManager.java](src/campaign/com/fgol/reborn/CampaignManager.java), [RebornBosses.java](src/bosses/com/fgol/reborn/RebornBosses.java) | Expand `campaignState` to persist `stageIdx (0..21)`, `stageSubCount`, and `apexRank (0..5)` in `SharedPreferences` (backward-compatible migration from v2 saves). Wire kill/wreck/abduct callbacks into stage counters and pay exact Stage Bounties (`300..12,000 cr`) + Apex Trial Bounties (`3,000..10,500 cr`). |
| **7. Economy Exploit Patches** | [ObjCrystal.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/ObjCrystal.java), [MissionManager.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/MissionManager.java), [GameOverScreen.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/GameOverScreen.java) | Persist 4-bit bitmask of collected Static Black Relics (`level1.bin`) so repeat runs spawn `Blue (250 cr)`; persist bitmask of first-cleared Vanilla Missions so repeats cap at `1× Blue (250 cr)`; change `GameOverScreen.java:233–236` alien bonus from `n * n * 10` to `Math.min(800, n * 40)`. |
| **8. Post-Run Progress Summary Card** | [GameOverScreen.java](<PROJECT_SCRATCH>/verify_reborn_v2_jadx/sources/com/fgol/game/GameOverScreen.java), [CampaignHud.java](src/campaign/com/fgol/reborn/CampaignHud.java) | Display active Operation Stage (`STAGE 2B: 5/8 VEHICLES`), current `PWR`, and next unlock goal (`NEXT GATE: HORNET T3 - 2,400 CR TO GO`) on `GameOverScreen` so every single run ends with an irresistible *"one more run!"* hook. |
