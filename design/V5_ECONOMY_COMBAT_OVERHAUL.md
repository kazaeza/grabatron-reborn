# GRABATRON: REBORN v5 — COMBAT, ULTIMATES & ECONOMY OVERHAUL SPECIFICATION

> **Author:** `economy-combat-designer`
> **Target Build:** Grabatron: REBORN v5 (Clean-room Java + minimal verified Smali hooks)
> **Mathematical Proof:** [`scratch\reborn\qa\simulate_economy_v5.py`](../qa/simulate_economy_v5.py) (**EXIT 0 — ALL INVARIANTS PASSED**)
> **Owners:** `@ship-mechanics-dev` (`ShipBridge`, `RebornShipSystems`, `ScreenUpgrades.<clinit>`), `@boss-ai-dev` (`RebornBosses`), `@campaign-engine-dev` (`CampaignManager`, `CampaignBridge`, `CampaignHud`)

---

## Executive Summary — Solving All 4 User Playtest Pain Points

| # | User Feedback (Verbatim) | Root Cause in v4 | v5 Solution (Verified by Simulation) |
|---|---|---|---|
| **1** | *"После того как клешня стала reinforced, это уведомление reinforced всплывало раз 15, когда я что-то брал в клешню."* | `RebornShipSystems.onClawGrab()` pops `"REINFORCED!"` world text on **every single unique vehicle grabbed** (15–30 cars/run), relies on zero-initialized `int[64]` UIDs (`uid == 0` mocks & `nextUID=1000` reload collisions), and resets on Continue (allowing `+2` durability stacking + toast re-spam). | Track reinforced objects with a zero-alloc 64-slot `(GameObj ref, identityHashCode, uid)` ring buffer + cap durability against vanilla `ObjInteractive.cSpawnData[subType][7] + 2` + persist `boolean mustaxReinforcedToastShownThisRun` in `reborn_runstate.bin` v3. Show `"REINFORCED!"` text **AT MOST ONCE per run**; subsequent grabs silently reinforce + crisp amber clamp ring flash + debounced lock click (`SFX 60/62`) + `12ms` haptic. |
| **2** | *"Ульта корабля очень слабая и дорогая."* | v3 more than doubled Boss HP (`360/480/640/880`), while `MODULE_BOSS_CAPS` stayed stuck at v1/v2 tickle values (`8–22 HP` = **1.7%–3.3%** of Boss HP!), modules cost `900–28,000 cr`, refills gave `+1` shot for `450–1,000 cr`, and runs started with `0` free charges. | Cut unlock costs **`-49.3%` to `-51.8%`**, bundle refill packs (`+4`/`+5` rounds -> **`-78.3%` to `-81.2%` cheaper per charge**), grant **1 FREE READY CHARGE at the start of EVERY run**, cut Claw-Capacitor recharge `4 -> 3` hits (max `3` banked), massively buff ground AoE squad-wipes, and raise Boss damage to **`15.6%–20.9%` Boss Max HP** (`56/68/84/112/144/184 HP`, hard `<= 22%` anti-oneshot ceiling) + heavy Poise shock + instant telegraph/shield disruption! |
| **3** | *"Апгрейды хотелось бы чтобы сильнее влияли на геймплей, раз уж такие дорогие."* | v4 stat pips gave tiny flat bumps (`+4 m/s`, `+12 HP/pip`, `+4m` magnet) with zero gameplay-changing milestone perks and no cooldown/boost scaling track. | Every pip visibly transforms combat: **Speed** (`+6..7 m/s`, `+8%` accel, `+6%` chain agility, **Lv.3+ `SONIC SLIPSTREAM`** `-20%` AA DR + Mach trail), **Shield** (**`+22 HP/pip`**, **`-7%` Hazard/Blast DR**, **Lv.2+ `HULL AUTO-REGEN` `+4 HP/s`** after `5s` safe, **Lv.4+ `REACTIVE AEGIS` `12m` knockback ring**), **Magnet/Claw** (`+8%` grab radius, `+7%` chain retract, **`+12%` Boss Break**, **Lv.3+ `HEAVY CRATER SLAM` `+35%`** explosive throw shockwave), plus **Global `REACTOR CORE`** (4 pips: `+15%` Boost Duration, **`-12%/pip` Ult Cooldown**, `+5` Global PWR)! |
| **4** | *"Плюс не всегда оправдано вкладывать бабки в корабль, если можно просто накопить на новый. Надо это отдельно продумать."* | v4 ship upgrades only benefited that one ship and vanished the moment you bought Ship `N+1`; saving raw crystals for Ship `N+1` skipped "sunk" upgrade costs. | **3 Synergistic Systems** permanently invert the math: **(1) Permanent `FLEET MASTERY`** (`+2%` Global Crystals [cap `+80%`], `+2%` Global Claw Power [cap `+80%`], `+3` Global Fleet `PWR` per pip across ALL 6 ships), **(2) Progressive `TRADE-IN DISCOUNT`** (`-15% OFF` Ship `N+1` at `>=50%` pips; **`-28% OFF`** at `100%` maxed — saving `47,550–88,800 cr`!), and **(3) Power Overlap Curve** (Upgraded Ship `N` decisively beats Stock Ship `N+1` in PWR, HP, and Combat Power). **Proof:** Smart Upgrader beats Pure-Skip Hoarder by **`-64.5 min`** to Ch.6 (`5.31h` vs `6.38h`) AND enters Bosses 0–3 **`+26%` to `+104%` stronger**! |

---

## Pillar 1 — Killing the `"REINFORCED!"` 15× Notification Spam Bug

### 1.1 Exact Root-Cause Diagnosis (Verified Against `GameObj.java` & `RebornShipSystems.java`)
Inspected `verify_reborn_v4_jadx\sources\com\fgol\game\GameObj.java` (`L513–518`, `L532–538`, `L1920–1940`) and `RebornShipSystems.java` (`L393–394`, `L532–535`, `L888–915`):

1. **Primary Cause (Design Spam):** Vanilla `GameObj.initNewObj()` sets `this.uid = nextUID++` (starting at `1000`; `reset()` sets `-1`; `requestDelete()` sets `-2`). In v4, `RebornShipSystems.onClawGrab()` triggers:
   ```java
   GameApp.gameScreen.addWorldTextMessageAtWorldPos("REINFORCED!", 0xFFFF9933, obj.fpPos);
   ```
   on **every unique vehicle grabbed**. Since Mustax grabs 15–30 different cars/trucks/tanks during a normal run, `"REINFORCED!"` spams across the screen 15+ times!
2. **Secondary Cause A (`uid == 0` / Reload UID Collision):** `mustaxBoostedUids = new int[64]` is zero-initialized. Any mock/edge object with `uid == 0` collides with empty slots, and `GameObj.loadState()` resets `nextUID = 1000`, allowing newly spawned objects after a load to reuse UIDs already in the ring buffer.
3. **Secondary Cause B (Object Pooling Caveat):** `World.allocateGameObj()` preallocates and recycles `GameObj` instances. Checking object reference *alone* (`mustaxBoostedObjs[i] == obj`) would falsely skip a recycled vehicle that got a new `uid`.
4. **Secondary Cause C (Continue Reload Durability Stacking):** `mustaxBoostedUids` is cleared on reload/Continue, so re-grabbing a previously reinforced car after a Continue could add another `+2` to `numHitsToDestroy` (`+4` total) AND re-fire `"REINFORCED!"`.

### 1.2 Exact v5 Code Spec (`RebornShipSystems.java` — Owner: `@ship-mechanics-dev`)

Replace lines `393–394`, `532–535`, and `888–915` in `RebornShipSystems.java`:

```java
// Zero-alloc 64-slot identity + UID ring buffer (handles uid==0 mocks AND pooled GameObj reuse!)
private static final int MUSTAX_RING_SIZE = 64;
private static final GameObj[] mustaxBoostedObjs = new GameObj[MUSTAX_RING_SIZE];
private static final int[] mustaxBoostedIdHashes = new int[MUSTAX_RING_SIZE];
private static final int[] mustaxBoostedUids = new int[MUSTAX_RING_SIZE];
private static int mustaxBoostCursor = 0;

// STRICT ONCE-PER-RUN GATE for "REINFORCED!" floating world text (persisted in runstate v3!)
private static boolean mustaxReinforcedToastShownThisRun = false;

// Subtle visual clamp pulse timer (0.30s amber flash on every silent reinforcement)
private static int fpMustaxClampFlashTimer = 0;
private static final int MUSTAX_CLAMP_FLASH_DUR_FP = 19661; // 0.30s
```

In `resetAll()`:
```java
for (int i = 0; i < MUSTAX_RING_SIZE; i++) {
    mustaxBoostedObjs[i] = null;
    mustaxBoostedIdHashes[i] = 0;
    mustaxBoostedUids[i] = -1;
}
mustaxBoostCursor = 0;
mustaxReinforcedToastShownThisRun = false;
fpMustaxClampFlashTimer = 0;
```

In `onClawGrab(GameObj obj)` (Mustax passive block):
```java
if (ship == ShipBridge.SHIP_MUSTAX && obj.type == 1 && obj.fpMass >= 98304) {
    int idHash = System.identityHashCode(obj);
    int uid = obj.uid;
    boolean alreadyBoosted = false;
    for (int i = 0; i < MUSTAX_RING_SIZE; i++) {
        if (mustaxBoostedObjs[i] == obj
                && mustaxBoostedIdHashes[i] == idHash
                && mustaxBoostedUids[i] == uid) {
            alreadyBoosted = true;
            break;
        }
    }
    if (!alreadyBoosted) {
        mustaxBoostedObjs[mustaxBoostCursor] = obj;
        mustaxBoostedIdHashes[mustaxBoostCursor] = idHash;
        mustaxBoostedUids[mustaxBoostCursor] = uid;
        mustaxBoostCursor = (mustaxBoostCursor + 1) & (MUSTAX_RING_SIZE - 1);

        // Anti-stack cap against vanilla base durability (survives Continue reload without +4 stacking!)
        int maxAllowedHits = Integer.MAX_VALUE;
        if (obj.subType >= 0 && obj.subType < ObjInteractive.cSpawnData.length
                && ObjInteractive.cSpawnData[obj.subType] != null
                && ObjInteractive.cSpawnData[obj.subType].length > 7) {
            maxAllowedHits = ObjInteractive.cSpawnData[obj.subType][7] + 2;
        }
        if (obj.numHitsToDestroy > 0 && obj.numHitsToDestroy < maxAllowedHits) {
            int addHits = Math.min(2, maxAllowedHits - obj.numHitsToDestroy);
            obj.numHitsToDestroy += addHits;
            if (obj.numHitsToChangeState > 0) {
                obj.numHitsToChangeState += addHits;
            }
        }

        // Subtle tactile feedback on EVERY newly reinforced vehicle (ZERO text spam!)
        fpMustaxClampFlashTimer = MUSTAX_CLAMP_FLASH_DUR_FP;
        playSfxDebounced(60, 62);
        vibrateSafe(12);

        // Floating world text AT MOST ONCE PER RUN!
        if (!mustaxReinforcedToastShownThisRun) {
            mustaxReinforcedToastShownThisRun = true;
            if (GameApp.gameScreen != null) {
                GameApp.gameScreen.addWorldTextMessageAtWorldPos(
                    "REINFORCED!", 0xFFFF9933, obj.fpPos);
            }
        }
    }
}
```

**Visual & Persistence Notes:**
- In `paintWorldOverlay()`: when `fpMustaxClampFlashTimer > 0` and player holds a vehicle, draw a crisp expanding amber clamp ring (`0xCCFFAA33`, radius `1.6m -> 2.8m`, alpha fade over `0.30s`) + subtle amber corner clamp brackets on the held car. Tick `fpMustaxClampFlashTimer = Math.max(0, fpMustaxClampFlashTimer - fpDt)` in `process()`.
- In `saveRunState` / `loadRunState`: bump `RUNSTATE_VERSION` from `2 -> 3`, writing/reading `out.writeBoolean(mustaxReinforcedToastShownThisRun)` (keep full backward compatibility for v1/v2 streams by defaulting to `false` when `version < 3`).

---

## Pillar 2 — Ultimates ("Ульта" / Ship Special Modules) Overhaul

### 2.1 Affordable Unlock & Generous Multi-Round Refill Packs
Every Tactical Module unlock is slashed **`-49.3%` to `-51.8%`**, unlocking immediately grants **`+4` or `+5` full rounds** (`STARTER_AMMO_ON_UNLOCK`), and every refill pack grants **`+4` or `+5` rounds** at a **`-78.3%` to `-81.2%`** lower cost per charge!

| Ship | Module Name | v4 Unlock | **v5 Unlock** (`cWeaponCosts`) | Cut | v4 Refill (1 rd) | **v5 Pack (`AMMO_COSTS` / Rounds)** | Cost/Charge Cut | **v5 Max Ammo** (`cMaxShipAmmo`) | **Starter Rounds** | Base CD (`s`) | **Reactor Lv.4 CD (`-48%`)** |
|---|---|---|---|---|---|---|---|---|---|---|---|
| **S0 SCOUT** | `EMP DISRUPTER` | 900 | **450** | -50.0% | 450 | **350 cr / +4 RDS** (`87.5/rd`) | **-80.6%** | **8** | **4** | `7.5s` | **`3.9s`** |
| **S1 MUSTAX** | `KINETIC PULSE` | 2,200 | **1,100** | -50.0% | 550 | **450 cr / +4 RDS** (`112.5/rd`) | **-79.5%** | **8** | **4** | `9.0s` | **`4.7s`** |
| **S2 HORNET** | `PRECISION LANCE` | 4,200 | **2,100** | -50.0% | 650 | **550 cr / +4 RDS** (`137.5/rd`) | **-78.8%** | **10** | **4** | `8.0s` | **`4.2s`** |
| **S3 TALONATOR** | `GRAVITY WELL` | 7,500 | **3,800** | -49.3% | 750 | **650 cr / +4 RDS** (`162.5/rd`) | **-78.3%** | **10** | **4** | `11.0s` | **`5.7s`** |
| **S4 XENOCLAW** | `MICRO-SWARM` | 13,000 | **6,500** | -50.0% | 850 | **800 cr / +5 RDS** (`160.0/rd`) | **-81.2%** | **12** | **5** | `11.5s` | **`6.0s`** |
| **S5 SOLARIS-0** | `SINGULARITY BEAM` | 28,000 | **13,500** | -51.8% | 1,000 | **950 cr / +5 RDS** (`190.0/rd`) | **-81.0%** | **12** | **5** | `14.0s` | **`7.3s`** |

**Exact Java Constants (`ShipBridge.java`):**
```java
public static final int[] BASE_WEAPON_COSTS = { 450, 1100, 2100, 3800, 6500, 13500 };
public static final int[] AMMO_COSTS = { 350, 450, 550, 650, 800, 950 };
public static final int[] AMMO_PER_PACK_BY_SHIP = { 4, 4, 4, 4, 5, 5 };
public static final int[] MAX_SHIP_AMMO = { 8, 8, 10, 10, 12, 12 };
public static final int[] STARTER_AMMO_ON_UNLOCK = { 4, 4, 4, 4, 5, 5 };
```
*Note for `ShipBridge.handleWeaponOrAmmoPurchase()` & `layoutWeaponRow()`:* Refill purchase adds `AMMO_PER_PACK_BY_SHIP[curShip]` clamped to `MAX_SHIP_AMMO[curShip]`; row text reads `"+4 PACK / 350 CR"` (or `"+5 PACK / 800 CR"`), strict universal uppercase ASCII.

### 2.2 Tactical Capacitor v5 — 1 FREE Start Charge Every Run + Faster 3-Hit Recharge
Players NEVER have to hoard crystals or skip using their Ultimate out of stinginess:

| Constant (`RebornShipSystems.java`) | v4 | **v5** | Gameplay Effect |
|---|---|---|---|
| `CAP_RUN_START_FREE_CHARGES` | `0` | **`1`** | Every fresh run starts with **`1 FREE READY CHARGE`** (`CAP +1` lit in HUD) as soon as the current ship's Tactical Module is unlocked! *(Zeroed by `applyContinueAntiExploitFloor()` on mid-run Continue restore so kill-restart cannot farm infinite free casts!)* |
| `CAP_UNITS_PER_CHARGE` | `4` | **`3`** | Claw mastery hits (`throw/whip/slam/abduction` streak units) recharge a FREE Ult charge **25% faster** (`3` hits -> `CAP +1`!). |
| `CAP_MAX_FREE_CHARGES` | `2` | **`3`** | Bank up to **3 FREE charges** (`CAP_BADGE_LABELS = { "", "CAP +1", "CAP +2", "CAP +3" }`, draw **3 capacitor pip dots** on HUD button!). |
| Consumption Priority | Free first | **Free first** | Firing an Ult ALWAYS spends `freeModuleCharges` first before consuming purchased `ammoBank[ship]`. |

### 2.3 Real Ultimate Power — Devastating Ground AoE & Meaningful Boss Chunks (`15.6%–20.9%`)

#### A. Ground & Air Devastation Buffs (`RebornShipSystems.java`)

| Ship | Module | v4 Ground Spec | **v5 Overhauled Ground Spec (Feel Like a Real Ultimate!)** | Screen Shake / Haptic / VFX |
|---|---|---|---|---|
| **S0 SCOUT** | **EMP DISRUPTER** | `24m`, `3.5s` stun, `3` hits | **`30m` radius** (`fpRadius = 1966080`), **`4.5s` EMP stun** (`294912`), **`6` hits** to all ground/air/turrets/choppers, **instant vaporizes all hostile rockets/bullets** inside `30m`, **`+1` hit bonus vs armored targets**! | Shake `7`, Haptic `45ms`, double cyan plasma shock-rings + EMP arc bolts |
| **S1 MUSTAX** | **KINETIC PULSE** | `20m`, `5` hits (`3` tank), `-22 m/s` | **`26m` radius** (`1703936`), **`8` hits** to infantry/cars/choppers, **`5` hits** to tanks/armored turrets, launches intact vehicles upward at **`-30 m/s`** into chain collisions, vaporizes incoming missiles! | Shake `9`, Haptic `60ms`, double amber compression rings + dust crater blast |
| **S2 HORNET** | **PRECISION LANCE** | `4` bolts @ `85 m/s`, `4` hits/bolt | **`6` hyper-velocity homing rail bolts** @ **`96 m/s`**, **`8` hits/bolt** (shreds 6 separate choppers/tanks/AA batteries across the screen in 0.4s!), pierces shields! | Shake `8`, Haptic `50ms`, 6 crimson laser-lance trails + impact sparks |
| **S3 TALONATOR** | **GRAVITY WELL** | `18m` pull (6 objs), `14m` nova `4` hits | **`24m` singularity pull** capturing up to **`10` vehicles/soldiers/choppers** for `1.35s` -> **`20m` implosion nova dealing `8` hits** + crushing everything in the vortex into a huge crystal shower! | Shake `11`, Haptic `75ms`, violet gravity swirl + blinding implosion ring |
| **S4 XENOCLAW** | **MICRO-SWARM** | `6` seekers @ `56 m/s`, `4` hits, `+2` HP | **`8` autonomous plasma seekers** @ **`68 m/s`**, **`6` hits vs ground / `8` hits vs air**, each kill leeches **`+4 HP`** (up to **`+16 HP`** hull repair per cast!) + strips enemy missiles! | Shake `8`, Haptic `55ms`, 8 neon-lime homing ribbons + bio-mend pulse |
| **S5 SOLARIS-0** | **SINGULARITY BEAM** | `26m`, `2.2m` width, `3` hits × `5` ticks | **`34m` orbital beam**, **`3.2m` incineration corridor**, **`5` hits/tick × `7` ticks = `35` hits total**, melts entire armored convoys, bunkers, and squadrons in one sweeping beam! | Shake `12`, Haptic `90ms`, blinding gold-white core beam + scorched ground embers |

#### B. Boss Impact, Poise Shock & Strict Anti-Oneshot Balance (`RebornShipSystems.java` & `RebornBosses.java`)
Sync **`MODULE_BOSS_CAPS`** (`RebornShipSystems.java`) and **`SHIP_MODULE_BOSS_CAPS`** (`RebornBosses.java`) **1:1** (eliminating the v4 mismatch `{8,12,12,14,15,22}` vs `{10,14,15,16,18,28}`!):

```java
// SYNCED 1:1 in BOTH RebornShipSystems.java AND RebornBosses.java:
public static final int[] MODULE_BOSS_CAPS = { 56, 68, 84, 112, 144, 184 };
public static final int[] MODULE_BOSS_POISE = { 45, 55, 50, 65, 65, 95 };
public static final int[] MODULE_COOLDOWNS_FP = {
    491520,  // S0 SCOUT:     7.5s
    589824,  // S1 MUSTAX:    9.0s
    524288,  // S2 HORNET:    8.0s
    720896,  // S3 TALONATOR: 11.0s
    753664,  // S4 XENOCLAW:  11.5s
    917504   // S5 SOLARIS-0: 14.0s
};
// Apex I..V Rematch Scaling (in RebornBosses.onShipSpecialModuleHit):
private static final int[] APEX_ULT_SCALE_PERC = { 100, 118, 136, 154, 172, 190 };
```

**Hard Anti-Oneshot Formula (Inside `RebornBosses.onShipSpecialModuleHit()`):**
```java
int rawCap = SHIP_MODULE_BOSS_CAPS[shipIdx];
int apexRank = getActiveApexRank(); // 0 for story, 1..5 for Apex rematches
int scaledCap = (rawCap * APEX_ULT_SCALE_PERC[Math.max(0, Math.min(5, apexRank))] + 50) / 100;
// Universal per-cast ceiling: NEVER exceeds 22% of current bossMaxHp (stops Solaris-0 vs Valkyrie cheese!)
int pctCap = (bossMaxHp * 22 + 50) / 100;
int finalDmg = Math.min(Math.min(rawDmg, scaledCap), pctCap);
```

**Guaranteed Tactical Boss Disruption on Every Ult Hit (in `RebornBosses.onShipSpecialModuleHit()`):**
1. **Poise Shock:** Add `MODULE_BOSS_POISE[shipIdx]` directly to `bossPoiseAccum` (`45–95` poise!). One Ult + one heavy claw throw guarantees a **`STAGGERED!`** window!
2. **Telegraph Interrupt:** If the boss is currently in `STATE_TELEGRAPH`, cancel the attack telegraph immediately, reset `fpStateTimer`, and pop `"DISRUPTED!"` (`0xFF33EEFF`)!
3. **Shield / Defense Counterplay (No More `0 DMG` Frustration!):**
   - **EMP Disrupter / Gravity Well / Singularity Beam** immediately shatter active `SHIELD` / `AEGIS` barriers AND stun/dislodge 1 active satellite (`Valkyrie` Drone Pod / `Icarus` Relay Pod / `Archon` Crystal).
   - **Kinetic Pulse / Precision Lance / Micro-Swarm** pierce `Carapace` & `Mirage` DR (`100%` damage through Mirage/Carapace, immediately dispel 1 Mirage clone or stun 1 satellite).
   - **Project Icarus Full Aegis (2 intact relays):** Instead of `0 DMG` bounce, Ult deals **50% mitigated damage** AND immediately **stuns + cracks 1 Relay Pod** for easy claw snatch!

#### C. Verified Boss TTK & Anti-Cheese Matrix (From `simulate_economy_v5.py`)

| Ship | Tier-Matched Boss (HP) | v5 Ult Boss Dmg | **% Boss HP** | Casts to Solo | **Valkyrie Cap Check** | Claw-Only TTK | **Hybrid Claw+Ult TTK** | Claw DPS > Ult Base DPS? |
|---|---|---:|---:|---:|---:|---:|---:|:---:|
| **S0 SCOUT** | VALKYRIE (360) | **56 HP** | **15.6%** | `6.4` | `15.6%` (`<=22%`) | `34.9s` | **`21.8s`** (`-38%`) | YES (`10.3 > 7.5`) |
| **S1 MUSTAX** | VALKYRIE (360) | **68 HP** | **18.9%** | `5.3` | `18.9%` (`<=22%`) | `30.0s` | **`17.0s`** (`-43%`) | YES (`12.0 > 7.6`) |
| **S2 HORNET** | ICARUS (480) | **84 HP** | **17.5%** | `5.7` | `21.9%` (`<=22%`) | `38.8s` | **`22.9s`** (`-41%`) | YES (`12.4 > 10.5`) |
| **S3 TALONATOR** | NIGHTSHADE (640) | **112 HP** | **17.5%** | `5.7` | `21.9%` (`<=22%`) | `49.9s` | **`29.5s`** (`-41%`) | YES (`12.8 > 10.2`) |
| **S4 XENOCLAW** | ARCHON-ZERO (880) | **144 HP** | **16.4%** | `6.1` | `21.9%` (`<=22%`) | `66.8s` | **`40.8s`** (`-39%`) | YES (`13.2 > 12.5`) |
| **S5 SOLARIS-0** | ARCHON-ZERO (880) | **184 HP** | **20.9%** | `4.8` | `21.9%` (`<=22%`) | `61.3s` | **`32.4s`** (`-47%`) | YES (`14.4 > 13.1`) |

> **Design Proof:** Ultimates now feel genuinely badass (~16–21% Boss chunk + huge squad clear + ~40% faster Hybrid TTK), yet Claw-First combat remains undisputed king (every ship requires 4.8–6.4 casts to solo, Claw DPS beats Ult base DPS on all 6 ships, and Claw combos feed the 3-hit Capacitor!).

---

## Pillar 3 — High-Impact Upgrades, Tangible Milestone Perks & Reactor Core

### 3.1 Recalibrated Ship Pip Ranges & Curves (`ShipBridge.java`)

Every ship can now reach high-impact Milestone Perks (`Speed Lv.3`, `Shield Lv.2/Lv.4`, `Magnet Lv.3`) on its own track!
*(Compared to v4: Scout gained `+1` Magnet pip so it can unlock Lv.3 Crater Slam; Mustax & Hornet gained `+1` Shield pip so they can unlock Lv.4 Reactive Aegis!)*

```java
// MIN_UPGRADES_MIRROR (Speed, Shield, Magnet)
{ {1,1,1}, {1,2,2}, {3,2,3}, {2,3,3}, {4,4,4}, {5,5,5} }
// MAX_UPGRADES_MIRROR (Speed, Shield, Magnet) -> Bought Pips = {9, 10, 11, 11, 12, 12} (Total = 65 Fleet Pips!)
{ {4,4,4}, {4,6,5}, {7,6,6}, {5,7,7}, {8,8,8}, {9,9,9} }
```

**Overhauled Stat Lookup Curves (`ShipBridge.buildSpeedLevels` / `buildShieldLevels` / `buildMagnetLevels`):**
```java
// Speed (indices 0..9 — used by ShipStats.cSpeedLevels; +6..7 m/s per level instead of +4!)
public static int[] buildSpeedLevels()  { return new int[] { 1, 40, 46, 52, 58, 64, 70, 76, 83, 90 }; }
// Shield Duration seconds (indices 0..9 — used by ShipStats.cShieldLevels)
public static int[] buildShieldLevels() { return new int[] { 1,  3,  5,  7,  9, 11, 13, 15, 18, 22 }; }
// Magnet Radius meters (indices 0..9 — used by ShipStats.cMagnetLevels; stronger pull at every pip!)
public static int[] buildMagnetLevels() { return new int[] { 1,  5, 10, 15, 20, 26, 32, 38, 44, 52 }; }
```

**Exact Per-Pip Upgrade Cost Table (`ShipBridge.buildUpgradeCosts()`):**

| Ship | Speed Pips (`stat 0`) | Shield Pips (`stat 1`) | Magnet/Claw Pips (`stat 2`) | Total Pips | Total Ship Upgrade Cost |
|---|---|---|---|---:|---:|
| **S0 SCOUT** | `300, 600, 1000` | `300, 600, 1000` | `300, 650, 1050` | **9** | `5,800 cr` |
| **S1 MUSTAX** | `650, 1250, 2000` | `700, 1300, 2100, 3100` | `650, 1300, 2050` | **10** | `15,100 cr` |
| **S2 HORNET** | `1350, 2200, 3300, 4600` | `1400, 2300, 3400, 4800` | `1350, 2250, 3350` | **11** | `30,300 cr` |
| **S3 TALONATOR** | `2500, 3800, 5500` | `2600, 4000, 5800, 8000` | `2500, 3800, 5600, 7600` | **11** | `51,700 cr` |
| **S4 XENOCLAW** | `4500, 6800, 9500, 12500` | `4600, 7000, 9800, 13000` | `4400, 6600, 9200, 12200` | **12** | `100,100 cr` |
| **S5 SOLARIS-0** | `10500, 15500, 21500, 29000` | `10500, 15500, 21500, 29000` | `10000, 15000, 20500, 27500` | **12** | `226,000 cr` |

### 3.2 Stat-by-Stat Gameplay Impact & Milestone Perks (Bought Pips = `level - minLevel`)

#### Stat 0 — SPEED (`THRUST & SLIPSTREAM`)
- **Per Pip (`speedPips = 1..4`):**
  - Top flight speed jumps **`+6` to `+7 m/s`** via `cSpeedLevels`.
  - **Flight Thrust & Inertia Snap (`+8%/pip`):** Applied in `RebornShipSystems.process()` as snappy micro-thrust assistance when player velocity aligns with touch-steer input (`+8%..+32%` snappier direction reversals!).
  - **Chain Swing Agility (`+6%/pip`):** Applied inside `RebornShipSystems.getChainSnapRate()` (and whip velocity scaling), making claw whips dramatically crisper!
  - **High-Speed Evasion DR (`+5%/pip`):** When flying at `>= 60%` max speed, incoming AA/bullet/missile damage scales down by `5% * speedPips`.
- **MILESTONE PERK — `LV.3+ SONIC SLIPSTREAM` (`speedPips >= 3`):**
  - While moving at `>= 55%` top speed: flat **`-20%` AA / Bullet / Blast Damage Reduction** (stacks multiplicatively with Shield Hazard DR, capped at total `-55%` DR so player never becomes invulnerable), **`+12%` bonus chain whip swing speed**, AND renders **crisp cyan-white Mach afterburner slipstream ribbons** trailing off the saucer rim!
  - Hangar dynamic line: `THRUST +6M/S +8% ACCEL - LV3: SLIPSTREAM -20% AA DR`

#### Stat 1 — SHIELD (`HULL PLATING & AEGIS`)
- **Per Pip (`shieldPips = 1..4`):**
  - **Max HP Gain Jumped `+12 -> +22 HP/pip`!** (`HP_PER_SHIELD_PIP = 22` in `ShipBridge.java`):
    - Scout: `125 -> 191 HP` (`+53%`)
    - Mustax: `165 -> 253 HP` (`+53%`)
    - Hornet: `205 -> 293 HP` (`+43%`)
    - Talonator: `275 -> 363 HP` (`+32%`)
    - Xenoclaw: `315 -> 403 HP` (`+28%`)
    - Solaris-0: `370 -> 458 HP` (`+24%`)
    - **CRITICAL:** Update `ShipBridge.getMaxPossibleShipHealth()` to return **`458 << 16`** (`30015488`) so the HUD health bar never overflows!
  - **Hazard / Blast / AA Damage Reduction (`-7%/pip`, up to `-28%`):** `HAZARD_RES_PER_SHIELD_PIP = 7` inside `ShipBridge.getEffectiveDamageScale()` / `RebornShipSystems.getPlayerIncomingDamageScaleFP()`.
- **MILESTONE PERK 1 — `LV.2+ HULL AUTO-REGEN` (`shieldPips >= 2`):**
  - **Zero-Smali Damage Detection:** Inside `RebornShipSystems.process()`, track `int lastObservedPlayerHp` and `int fpTimeSinceLastDamage`. Whenever `player.fpHealth < lastObservedPlayerHp`, reset `fpTimeSinceLastDamage = 0` (and check Reactive Aegis trigger!). Whenever `fpTimeSinceLastDamage >= 327680` (`5.0s` without damage) and `player.fpHealth > 0 && player.fpHealth < player.stats.fpMaxHealth`:
    - Regenerate **`+4.0 HP/sec`** (`+2 HP` every `0.5s` tick = `131072` FP health per `32768` FP sec) with a soft emerald-cyan hull shimmer ring on the saucer!
    - Completely solves chip-damage attrition during long Nevada raids without trivializing burst boss damage!
- **MILESTONE PERK 2 — `LV.4+ REACTIVE AEGIS SHOCKWAVE` (`shieldPips >= 4`):**
  - Available on **Mustax, Hornet, Talonator, Xenoclaw, and Solaris-0** (`maxShieldPips == 4`)!
  - Whenever the player takes a heavy hit (`damage >= 18 HP`, i.e., `deltaHp >= 1179648`, OR any boss missile/explosion hit) while `fpReactiveAegisCd <= 0`:
    - Automatically unleashes a **`12.0m` cyan-gold Aegis Shock-Ring** (`786432` FP radius) that **vaporizes/reflects hostile rockets & bullets**, knocks back nearby choppers/vehicles (`+3` hits), grants `0.45s` brief mercy stagger protection, pops `"AEGIS PULSE!"` (`0xFF66EEFF`, throttled to cooldown), plays `SFX 65`, vibrates `30ms`, and enters a **`12.0s` cooldown** (`786432` FP)!
  - Hangar dynamic line: `HULL +22 HP -7% DR - LV2: REGEN +4/S - LV4: AEGIS RING`

#### Stat 2 — MAGNET / CLAW (`GRAV-CLAW & CRATER SLAM`)
- **Per Pip (`magnetPips = 1..4`):**
  - Crystal Magnet Radius increases sharply via `cMagnetLevels` (`5m -> 52m`).
  - **Claw Grab Assist Radius (`+8%/pip`):** Widens grab snap generosity on moving cars, choppers, and boss satellites inside `RebornShipSystems`.
  - **Chain Retract & Whip Snap Speed (`+7%/pip`):** Applied directly inside `RebornShipSystems.getChainSnapRate()` (ZERO `ChainLink.smali` edits!).
  - **Boss Claw Armor-Break (`+12%/pip`, up to `+48%`!):** Multiplies ALL claw throw, whip, crater slam, and satellite-counter damage against bosses inside `RebornShipSystems.getBossClawDamageMultiplierFP()`.
  - **Lift Tier Scaling:** Retains v3/v4 Heavy Lift threshold (`+1` lift tier at `magnetPips >= 2`).
- **MILESTONE PERK — `LV.3+ HEAVY CRATER SLAM` (`magnetPips >= 3`):**
  - Available on **ALL 6 SHIPS** (including Scout, which now has 3 Magnet pips)!
  - Any thrown or whipped heavy vehicle (`fpMass >= 98304`, mass `>= 1.5`) impacting ground/enemies/boss triggers an **`8.5m` explosive kinetic crater shockwave** (`557056` FP radius) dealing **`+4` AoE hits** to nearby ground squads/cars/structures AND **`+35%` bonus boss slam/throw damage** + `Effects 46/14` shock dust + shake `6`!
  - **Talonator Synergy (`TITAN CRATER OVERDRIVE`):** When Talonator (whose innate passive already creates a slam ring) hits Magnet `Lv.3+`, its slam radius expands to **`11.0m`**, deals **`5` AoE hits**, and adds **`+12` flat shockwave damage** vs bosses!
  - Hangar dynamic line: `CLAW +8% GRAB +12% BOSS DMG - LV3: CRATER SLAM +35%`

### 3.3 Global `REACTOR CORE` Upgrade Track (Boost Duration + Ult Cooldown + Fleet PWR)

**Zero-Layout-Shift Architecture (Verified Directly Against `ScreenUpgrades.java`):**
Vanilla `ScreenUpgrades.shipPowerups` is **already `new int[3]`** (`ScreenUpgrades.java:103`), `saveData()` already serializes all 3 ints (`L939–942`), `resetData()` already zeroes all 3 (`L970–972`), and `ShipBridge.loadDataSafe()` already reads and clamps all 3! Adding `j = 2` (`REACTOR CORE`) inside `eSectionPowerups` places it at **Row 12** — safely *after* `isTitleRow` (`0, 3, 5, 9`) with **100% backward save compatibility** and **ZERO new icons** (reuses existing `"symbol-energy"` from `/upgrades.is`)!

| Reactor Level | Cost (`cPowerupCosts[2]`) | **Boost Duration Bonus** | **Ult Cooldown Cut** (Hard Floor `3.8s`) | **Global Fleet PWR** | Cumulative Cost |
|---:|---:|---:|---:|---:|---:|
| **Lv.1** | `1,500 cr` | **`+15%`** | **`-12%`** | **`+5 PWR`** | `1,500 cr` |
| **Lv.2** | `3,800 cr` | **`+30%`** | **`-24%`** | **`+10 PWR`** | `5,300 cr` |
| **Lv.3** | `8,200 cr` | **`+45%`** | **`-36%`** | **`+15 PWR`** | `13,500 cr` |
| **Lv.4 (MAX)** | `16,500 cr` | **`+60%`** (`6.4s / 8.0s / 9.6s`) | **`-48%`** (`3.9s – 7.3s`) | **`+20 PWR`** | `30,000 cr` |

**Exact Constants (`ShipBridge.java`):**
```java
public static final int POWERUP_REACTOR_CORE = 2;
public static int[] buildMaxPowerups() { return new int[] { 8, 2, 4 }; }
public static int[][] buildPowerupCosts() {
    return new int[][] {
        { 500, 1000, 1800, 3200, 5500, 9000, 14000, 22000 }, // j=0: More Crystals (8 pips, 57,000 cr)
        { 2500, 5000 },                                       // j=1: Extra Lives (consumable)
        { 1500, 3800, 8200, 16500 }                           // j=2: REACTOR CORE (4 pips, 30,000 cr)
    };
}
public static String[] buildPowerupNames() {
    return new String[] { "MoreCrystals", "Lives", "ReactorCore" };
}
// Append "symbol-energy" to row 3 of strItemIcons, and
// "REACTOR CORE: +15% BOOST DUR, -12% ULT CD, +5 PWR" to row 3 of strItemDescs!
```
**Application in `RebornShipSystems.java`:**
- Effective Ult Cooldown: `int cd = (MODULE_COOLDOWNS_FP[ship] * (100 - reactorLv * 12)) / 100; if (cd < 249037) cd = 249037;` (`3.8s` floor).
- Effective Earned Boost Duration: `int dur = (BOOST_DURATIONS_FP[boostIdx] * (100 + reactorLv * 15)) / 100;`.
- Effective Vanilla Shield Pickup Time: bonus `+15% * reactorLv` applied cleanly on activation!

---

## Pillar 4 — Permanently Solving *"Why Upgrade Ship N Instead of Saving for Ship N+1?"*

Three interlocking systems ensure **every single crystal spent upgrading Scout, Mustax, Hornet, Talonator, or Xenoclaw permanently pays dividends for the entire rest of the game**:

### 4.1 System 1 — Permanent `FLEET MASTERY` (Shared Across ALL 6 Ships — ZERO New Save Fields!)
Computed live from `ShipBridge.shipUpgradesMirror`:
```java
public static int getTotalFleetBoughtPips() {
    int total = 0;
    for (int s = 0; s < NUM_SHIPS; s++) {
        for (int stat = 0; stat < 3; stat++) {
            int bought = shipUpgradesMirror[s][stat] - MIN_UPGRADES_MIRROR[s][stat];
            if (bought > 0) total += bought;
        }
    }
    return total; // Range: 0 .. 65
}
```
Every upgrade pip bought on **ANY** ship permanently grants across your **ENTIRE HANGAR**:
1. **`+2%` Global Crystal Bonus / pip** (capped at **`+80%`** at `40` pips):
   - Method: `ShipBridge.getFleetMasteryCrystalBonusPct()` -> `Math.min(80, getTotalFleetBoughtPips() * 2)`.
   - Applied at run banking inside `CampaignBridge.onGameOver()` (via `GameScreen.cellGameOver` — **ZERO `GameOverScreen.smali` edits!**) AND `CampaignBridge.onEndGame()`.
   - Leaves vanilla `ObjCrystal.cNumAwarded = { 10, 50, 250, 1000 }` 100% pure!
2. **`+2%` Global Claw Slam / Throw / Counter Power / pip** (capped at **`+80%`** at `40` pips):
   - Method: `ShipBridge.getFleetMasteryClawDamageBonusPct()` -> `Math.min(80, getTotalFleetBoughtPips() * 2)`.
   - Applied directly inside `RebornShipSystems.getBossClawDamageMultiplierFP()`.
3. **`+3` Global Fleet `PWR` / pip** (uncapped — up to `+195` Fleet PWR across all 65 pips!):
   - Shared across ALL 6 ships so buying pips on Scout/Mustax directly carries your PWR forward into Hornet, Talonator, Xenoclaw, and `SOLARIS-0`!

### 4.2 System 2 — Progressive `TRADE-IN DISCOUNT` on Next Ship (`-15%` / `-28%` OFF!)
Upgrading Ship `N` directly slashes the crystal price of Ship `N+1` (rounded to nearest `50 cr`):
- **Tier 1 (`>= 50%` of Ship `N`'s max pips bought, i.e. `bought * 2 >= maxPips`):** **`-15% OFF`** Ship `N+1`!
- **Tier 2 (`100%` of Ship `N`'s pips MAXED):** **`-28% OFF`** Ship `N+1`!

| Target Ship (`N+1`) | Prior Ship (`N`) Thresholds (`50%` / `100%`) | Base Sticker Cost | **`-15%` Trade-In Cost** | Savings (`%` of 50% Pip Cost Reimbursed!) | **`-28%` Maxed Cost** | Max Savings |
|---|---|---:|---:|---|---:|---:|
| **T2 MUSTAX** | SCOUT (`5/9` / `9/9`) | `4,600 cr` | **`3,900 cr`** | **`-700 cr`** (`33.3%` cashback!) | **`3,300 cr`** | **`-1,300 cr`** |
| **T3 HORNET** | MUSTAX (`5/10` / `10/10`) | `15,500 cr` | **`13,200 cr`** | **`-2,300 cr`** (`50.5%` cashback!) | **`11,150 cr`** | **`-4,350 cr`** |
| **T4 TALONATOR** | HORNET (`6/11` / `11/11`) | `35,000 cr` | **`29,750 cr`** | **`-5,250 cr`** (`48.4%` cashback!) | **`25,200 cr`** | **`-9,800 cr`** |
| **T5 XENOCLAW** | TALONATOR (`6/11` / `11/11`) | `72,000 cr` | **`61,200 cr`** | **`-10,800 cr`** (`56.2%` cashback!) | **`51,850 cr`** | **`-20,150 cr`** |
| **T6 SOLARIS-0** | XENOCLAW (`6/12` / `12/12`) | `190,000 cr` | **`161,500 cr`** | **`-28,500 cr`** (`84.1%` cashback!) | **`136,800 cr`** | **`-53,200 cr`** |
| **TOTAL (T2–T6)** | — | **`317,100 cr`** | **`269,550 cr`** | **`47,550 cr` SAVED!** | **`228,300 cr`** | **`88,800 cr` SAVED!** |

**Zero-Smali Live Price Injection (`ShipBridge.java`):**
```java
public static final int[] BASE_SHIP_COSTS = { 0, 4600, 15500, 35000, 72000, 190000 };

public static int getTradeInDiscountPct(int shipIdx) {
    if (shipIdx <= 0 || shipIdx >= NUM_SHIPS) return 0;
    int prev = shipIdx - 1;
    int bought = getShipBoughtPips(prev);
    int maxPips = getShipMaxPips(prev);
    if (maxPips <= 0) return 0;
    if (bought >= maxPips) return 28;
    if (bought * 2 >= maxPips) return 15;
    return 0;
}

public static int getEffectiveShipCost(int shipIdx) {
    int base = BASE_SHIP_COSTS[shipIdx];
    int disc = getTradeInDiscountPct(shipIdx);
    if (disc <= 0) return base;
    int discounted = (base * (100 - disc) + 50) / 100;
    return ((discounted + 25) / 50) * 50; // Crisp nearest-50 rounding
}
```
Call `applyLiveShipCosts()` inside **both** `ShipBridge.onUpgradesOpen(su)` AND `ShipBridge.onUpgradesLayoutStart(su)` so `ScreenUpgrades.cShipCosts[s] = getEffectiveShipCost(s)` updates live BEFORE Hangar tabs, cost labels, affordability checks, and `FrontEnd.totalCrystals -= cShipCosts[ship]` execute!

### 4.3 System 3 — Power Overlap Curve (`Upgraded Ship N > Fresh Stock Ship N+1`) & Recalibrated Barriers

**v5 Unified Ship `PWR` Formula (`ShipBridge.getShipPowerRating(int s)`):**
```java
public static final int[] BASE_SHIP_PWR = { 10, 22, 40, 62, 88, 124 };
// PWR(s) = BASE_SHIP_PWR[s]
//        + getShipBoughtPips(s) * 5
//        + getTotalFleetBoughtPips() * 3
//        + (isWeaponUnlocked(s) ? 10 : 0)
//        + getReactorCoreLevel() * 5
```

**Verified Power Overlap Table (From `simulate_economy_v5.py`):**

| Comparison (`Ship N` Upgraded vs. Fresh Stock `Ship N+1`) | PWR (`60%` / `Max` vs. Stock `N+1`) | Max HP (Max `N` vs. Stock `N+1`) | Active Perks | Combat Score (Max `N` vs. Stock `N+1`) | Ship `N+1` Max Ceiling |
|---|---|---|---|---|---|
| **SCOUT** vs. Stock **MUSTAX** | **`60` / `92`** vs. `37` / `49` | **`191`** vs. `165` | `3` vs. `0` | **`412.9`** vs. `244.2` (**+69%**) | `139 PWR / 253 HP` |
| **MUSTAX** vs. Stock **HORNET** | **`80` / `112`** vs. `58` / `70` | **`253`** vs. `205` | `4` vs. `0` | **`534.1`** vs. `257.9` (**+107%**) | `168 PWR / 293 HP` |
| **HORNET** vs. Stock **TALONATOR** | **`106` / `138`** vs. `83` / `95` | **`293`** vs. `275` | `4` vs. `0` | **`580.5`** vs. `287.7` (**+102%**) | `193 PWR / 363 HP` |
| **TALONATOR** vs. Stock **XENOCLAW** | **`128` / `160`** vs. `109` / `121` | **`363`** vs. `315` | `4` vs. `0` | **`650.0`** vs. `299.9` (**+117%**) | `227 PWR / 403 HP` |
| **XENOCLAW** vs. Stock **SOLARIS-0** | **`154` / `194`** vs. `145` / `160` | **`403`** vs. `370` | `4` vs. `0` | **`693.3`** vs. `337.6` (**+105%**) | `266 PWR / 458 HP` |

**Recalibrated Campaign Barriers, Stage PWR, Sector Rec PWR & Drop Zones (`CampaignManager.java`):**
Because Fleet Mastery (`+3 PWR/pip`) and Reactor Core (`+5 PWR/pip`) elevate mid-to-late PWR cleanly, recalibrate `CampaignManager.java` constants 1:1 with the v5 curve so all 5 Meridian Barriers remain airtight anti-skip gates while rewarding upgraded players:

```java
// 5 Hard Physical Meridian Barriers (B1..B5)
public static final int[] BARRIER_REQ_PWR = { 24, 35, 75, 125, 200 };

// 22 Story Stages + Apex Rec PWR (matches CAMPAIGN_STAGES_V5 1:1)
public static final int[] STAGE_REQ_PWR = {
     10,  28,  38,             // Ch.1 (1A..1C)
     45,  60,  72,  82,        // Ch.2 (2A..2D Valkyrie)
     85, 108, 122, 134,        // Ch.3 (3A..3D Icarus)
    135, 160, 178, 192,        // Ch.4 (4A..4D Nightshade)
    200, 212, 224, 236,        // Ch.5 (5A..5D Vault)
    245, 255, 265,             // Ch.6 (6A..6C Archon-Zero)
    280                        // Sovereign Apex I..V
};

// getSectorRecPwr(int tileX, int tileY) — Soft Threat Gear-Check (1.35x-1.50x under-PWR dmg):
//   Sector I   (Pastures):       10
//   Sector II  (tileX < 112):    28
//   Sector III (tileX >= 430):   60
//   Sector IV  (tileX >= 716):  108
//   Sector V   (tileX >= 896):  160
//   Sector VI  (Deep Vault):    215

// MapScreen Drop-Zone costs (unchanged — already balanced!) & updated PWR gates:
public static final int[] MAP_DROP_ZONE_COSTS   = { 0, 1200, 4500, 14000, 28000 };
public static final int[] MAP_DROP_ZONE_REQ_PWR = { 0,   24,   60,   155,   225 };
```

---

## Section 5 — Cross-Module API, UI Copy & Minimal Smali Delta Map

All in-game HUD / Hangar strings MUST obey **strict universal uppercase BitmapFont ASCII** (`A-Z 0-9 + - / : ! % . ( ) SPACE`, NO lowercase, NO `|`, NO `"`, NO Unicode!).

### 5.1 Owner: `@ship-mechanics-dev`
1. **`ShipBridge.java`:**
   - Update `BASE_SHIP_COSTS`, `BASE_WEAPON_COSTS`, `AMMO_COSTS`, `AMMO_PER_PACK_BY_SHIP`, `MAX_SHIP_AMMO`, `STARTER_AMMO_ON_UNLOCK`, `BASE_SHIP_PWR`, `MIN_UPGRADES_MIRROR`, `MAX_UPGRADES_MIRROR`, `buildUpgradeCosts()`, `buildSpeedLevels()`, `buildShieldLevels()`, `buildMagnetLevels()`, `buildPowerupCosts()`.
   - Add 4 new `<clinit>` builders: `buildMaxPowerups()`, `buildItemIcons()`, `buildPowerupNames()`, `buildItemDescs()`.
   - Update `HP_PER_SHIELD_PIP = 22`, `HAZARD_RES_PER_SHIELD_PIP = 7`, `getMaxPossibleShipHealth()` -> `458 << 16`.
   - Implement Fleet Mastery & Trade-In helpers:
     - `public static int getTotalFleetBoughtPips()`
     - `public static int getFleetMasteryCrystalBonusPct()` (`Math.min(80, pips * 2)`)
     - `public static int getFleetMasteryClawDamageBonusPct()` (`Math.min(80, pips * 2)`)
     - `public static int getReactorCoreLevel()` (`ScreenUpgrades.getPowerupCount(2)`)
     - `public static int getTradeInDiscountPct(int shipIdx)` (`0 / 15 / 28`)
     - `public static int getEffectiveShipCost(int shipIdx)`
     - `public static int getShipPowerRating(int shipIdx)` (new formula!)
     - `public static void applyLiveShipCosts()` (called in `onUpgradesOpen` & `onUpgradesLayoutStart`)
   - Update Hangar Dynamic Strings (`refreshHangarDynamicStrings` & `layoutWeaponRow` — strict ASCII):
     - Ship description banner appends live Fleet Mastery & Trade-In status:
       - Owned ship: `PWR 95 - FLEET +24% CR +24% CLAW`
       - Locked ship with discount: `TRADE-IN -15% OFF (SAVE 2300 CR)` or `MAX TRADE-IN -28% OFF (SAVE 4350 CR)`
       - Locked ship without discount: `UPGRADE PREV SHIP 50% FOR -15% OFF`
     - Weapon row (unlocked): `8 / 10 RDS - +4 PACK 550 CR - FREE START CHARGE`
     - Upgrade rows show active milestone unlock badges (`[ACTIVE]` once threshold met!):
       - Speed: `THRUST +6M/S +8% ACCEL - LV3 SLIPSTREAM`
       - Shield: `HULL +22HP -7% DR - LV2 REGEN - LV4 AEGIS`
       - Magnet: `CLAW +8% GRAB +12% BOSS - LV3 CRATER SLAM`
     - Powerup row `j = 2`: `REACTOR CORE: +15% BOOST, -12% ULT CD, +5 PWR`
2. **`RebornShipSystems.java`:**
   - Implement Pillar 1 `"REINFORCED!"` fix (64-slot `(obj, idHash, uid)` ring buffer, `ObjInteractive.cSpawnData` durability cap, `mustaxReinforcedToastShownThisRun` + `RUNSTATE_VERSION = 3`, amber clamp ring flash + debounced click).
   - Implement Pillar 2 Ultimates: `CAP_RUN_START_FREE_CHARGES = 1` (awarded in `onRunStart()` if `isWeaponUnlocked(ship)`, cleared in `applyContinueAntiExploitFloor()`), `CAP_UNITS_PER_CHARGE = 3`, `CAP_MAX_FREE_CHARGES = 3` (3 HUD pip dots), updated `MODULE_BOSS_CAPS`, `MODULE_BOSS_POISE`, `MODULE_COOLDOWNS_FP`, Reactor Core `-12%/pip` CD scaling (`3.8s` floor) & `+15%/pip` Boost Duration scaling, and buffed ground AoE/hits/VFX/shake for all 6 modules.
   - Implement Pillar 3 Milestone Perks:
     - Speed: `+8%/pip` flight thrust assist, `+6%/pip` chain snap in `getChainSnapRate()`, `+5%/pip` speed AA DR, **Lv.3+ Sonic Slipstream** (`-20%` AA DR at `>=55%` speed + `+12%` whip speed + Mach trail lines).
     - Shield: `-7%/pip` Hazard/Blast DR, **Lv.2+ Out-of-Combat Hull Auto-Regen** (`+4 HP/s` after `5.0s` without damage via `lastObservedPlayerHp` delta — zero smali!), **Lv.4+ Reactive Aegis Shockwave** (`12m` ring on `>= 18 HP` hit, `12s` CD).
     - Magnet/Claw: `+8%/pip` grab radius, `+7%/pip` chain retract, `+12%/pip` Boss Break + Fleet Mastery `+2%/pip` Claw Power (cap `+80%`) inside `getBossClawDamageMultiplierFP()`, **Lv.3+ Heavy Crater Slam** (`8.5m` shockwave `+4` AoE hits `+35%` boss slam dmg; Talonator overdrive `11.0m` / `5` hits / `+12` flat dmg).
3. **Minimal Smali Delta (`ScreenUpgrades.smali` ONLY — 8 lines in `<clinit>`!):**
   - Right after existing `strTitles = ShipBridge.buildSectionTitles();` (`L154`), invoke:
     - `ScreenUpgrades.cMaxPowerups = ShipBridge.buildMaxPowerups();`
     - `ScreenUpgrades.strItemIcons = ShipBridge.buildItemIcons();`
     - `ScreenUpgrades.strPowerupNames = ShipBridge.buildPowerupNames();`
     - `ScreenUpgrades.strItemDescs = ShipBridge.buildItemDescs();`
   - **ZERO** smali edits to `ShipStats.smali`, `ChainLink.smali`, `ObjPlayer.smali`, or `GameOverScreen.smali`!

### 5.2 Owner: `@boss-ai-dev`
1. **`RebornBosses.java`:**
   - Sync `SHIP_MODULE_BOSS_CAPS = { 56, 68, 84, 112, 144, 184 }` and `MODULE_BOSS_POISE = { 45, 55, 50, 65, 65, 95 }`.
   - Enforce `pctCap = (bossMaxHp * 22 + 50) / 100` anti-oneshot ceiling + `APEX_ULT_SCALE_PERC = { 100, 118, 136, 154, 172, 190 }`.
   - Implement guaranteed Poise shock, `STATE_TELEGRAPH` interruption (`"DISRUPTED!"`), and defense counterplay (EMP/GravWell/Beam shatter shields & dislodge satellites; Kinetic/Lance/Swarm pierce Carapace/Mirage DR; Icarus full Aegis deals 50% dmg + stuns/cracks 1 Relay Pod).
   - Ensure boss claw damage path reads `RebornShipSystems.getBossClawDamageMultiplierFP()` (which now includes Magnet `+12%/pip` + Fleet Mastery `+2%/pip` + Lv.3 Crater Slam `+35%`).

### 5.3 Owner: `@campaign-engine-dev`
1. **`CampaignManager.java`:**
   - Update `BARRIER_REQ_PWR = { 24, 35, 75, 125, 200 }`, `STAGE_REQ_PWR` (22+1 table above), `getSectorRecPwr()` (`10 / 28 / 60 / 108 / 160 / 215`), and `MAP_DROP_ZONE_REQ_PWR = { 0, 24, 60, 155, 225 }`.
   - Ensure `getPlayerPowerRating()` delegates cleanly to `ShipBridge.getShipPowerRating(ShipBridge.getCurrentShip())` (so Barrier checks & HUD reflect Fleet Mastery + Reactor Core live!).
2. **`CampaignBridge.java`:**
   - In `onGameOver()` (ZERO `GameOverScreen.smali` edits!): read `int fleetPct = ShipBridge.getFleetMasteryCrystalBonusPct();` and apply `(GameScreen.cellGameOver.bonusTotal * fleetPct + 50) / 100` bonus crystals directly to `FrontEnd.totalCrystals` and `GameScreen.cellGameOver.bonusTotal`, update `textTotalCrystals` (`TOTAL + (+XX% FLEET)`), call `GameScreen.cellGameOver.layout()` + `GameApp.saveOptions()`.
   - In `onEndGame()` (Pause -> End Game banking): apply the identical `fleetPct` multiplier to `banked` before adding to `FrontEnd.totalCrystals`.
3. **`CampaignHud.java`:**
   - On Game Over Progress Card & Hangar / Pause Dossier: show live compact Fleet Mastery line (e.g. `FLEET MASTERY: +36% CR / +36% CLAW`) so the player visibly feels every ship upgrade paying off across their entire hangar!

---

## Section 6 — Mathematical Simulation Proof (`simulate_economy_v5.py` — EXIT 0)

Executed `python scratch\reborn\qa\simulate_economy_v5.py` (**Exit Code `0`**, ALL invariants passed):

### 6.1 3-Way Core Strategy Showdown (Proving "Upgrade Ship N" Beats "Pure-Skip Saving"!)

| Strategy (Core Player) | Ch.1–6 Clear | `SOLARIS-0` Unlock | 100% Max + Apex V | Wipes | Trade-In Saved | Fleet Pips | Verdict |
|---|---:|---:|---:|---:|---:|---:|---|
| **SMART UPGRADER** (`60–75%` pips + Ult + Reactor) | **`5.31h` (`319m`)** | **`5.86h` (`351m`)** | **`6.71h`** | **5** | **`47,550 cr`** | **48** | **OPTIMAL WINNER (`-64.5m` faster than Skip!)** |
| **100% MAXER** (Max Ship `N` -> `-28%` Ship `N+1`) | **`5.54h` (`333m`)** | **`6.20h` (`372m`)** | **`7.05h`** | **4** | **`88,800 cr`** | **65** | **BEATS PURE-SKIP BY `-50.5m`!** |
| **PURE-SKIP HOARDER** (Skip upgrades, save raw) | `6.38h` (`383m`) | `6.39h` (`384m`) | `7.68h` | 8 | `28,500 cr` | 27 | **Strictly dominated in BOTH speed & power!** |

**Boss Entry Combat Power Comparison (Smart Upgrader vs. Pure-Skip Hoarder):**
- **Boss 0 (`HIVE-CARRIER VALKYRIE`):** Upgrader `476.4` vs. Pure-Skip `233.0` (**`+104.4%` stronger!**)
- **Boss 1 (`PROJECT ICARUS`):** Upgrader `565.4` vs. Pure-Skip `381.3` (**`+48.3%` stronger!**)
- **Boss 2 (`NIGHTSHADE-9`):** Upgrader `627.4` vs. Pure-Skip `466.1` (**`+34.6%` stronger!**)
- **Boss 3 (`ARCHON-ZERO`):** Upgrader `834.5` vs. Pure-Skip `662.9` (**`+25.9%` stronger!**)

### 6.2 Multi-Hour Campaign Depth Preserved (Smart Upgrader Across Player Skill Tiers)

| Player Profile | Runs (Wipes) | Ch.1 | Ch.2 | Ch.3 | Ch.4 | Ch.5 | **Ch.6 Climax** | **`SOLARIS-0`** | **100% + Apex V** | Bounty Share | Max Milestone Gap |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| **SKILLED** | 52 (2) | 0.34h | 1.07h | 1.97h | 2.95h | 4.06h | **`4.46h`** | **`4.96h`** | **`5.74h`** | 7.6% | `22.2m` |
| **CORE** | 54 (5) | 0.39h | 1.32h | 2.24h | 3.43h | 4.72h | **`5.31h`** | **`5.86h`** | **`6.71h`** | 7.7% | `24.6m` |
| **CASUAL** | 59 (8) | 0.46h | 1.61h | 2.77h | 4.11h | 5.78h | **`6.46h`** | **`6.94h`** | **`8.10h`** | 7.6% | `33.3m` |

- **Anti-Skip Barrier Audit:** All 5 Hard Meridian Barriers (`B1..B5`: `PWR 24 / 35 / 75 / 125 / 200` + Ship Tiers `T1..T5` + Chapters `0..4`) strictly block Run #1 Scout (`PWR 10`)!
- **Bounty Restraint:** Story bounties remain `7.6%–7.7%` of total income (gameplay destruction + Fleet Mastery crystals drive the economy, never free hand-outs).
- **Zero Dead Zones:** Core Smart Upgrader hits a meaningful unlock/upgrade/stage/boss milestone at least every `<= 24.6 min` across the entire 6.7-hour arc!
