# Grabatron: REBORN — Master Systems, Economy & Combat Balance Specification

**Owner:** `@balance-architect` (Chief Systems & Balance Architect)  
**Verified By:** [`simulate_balance.py`](design/simulate_balance.py) (exit code `0`, 6/6 invariants PASS)  
**Aligned With:** `LORE_BIBLE.md` (*Protocol Eclipse*), `STORY_SCRIPT.md`, and pristine vanilla Grabatron 1.5.5 (`jadx_out`)  
**Enforced By:** `@ship-mechanics-dev`, `@boss-ai-dev`, `@campaign-engine-dev`, `@input-physics-dev`, and `@qa-verifier`

---

## 0. Design Pillars & Root-Cause Postmortem of Legacy v5 Failures

Every number in this specification exists to eliminate the four balance defects reported by the user in Overdrive v5:

| Legacy v5 Defect | Root Cause in Legacy Code | REBORN Structural Fix |
|---|---|---|
| **1. Crystal Inflation ("кристаллы даются за всё подряд")** | `EconomyRebalance` inflated crystal values 2–2.5× (`25/100/500/2000`), `DlcMissionManager` dumped `+40,000` free recovery crystals + `+73,500` across 12 contracts + endless bounties + `+60,000` pylon/boss black-crystal piñatas (`+173,500` freebies!). | **Pure vanilla crystal values `{10, 50, 250, 1000}`.** ZERO recovery handouts, ZERO contract spam, ZERO boss black-crystal showers. Only **6 one-time Chapter bounties (`28,000 cr` total = 10.1% of campaign income)**; **~90% of wealth MUST be earned through gameplay skill.** |
| **2. OP Spammable Weapons ("оружие OP, можно спамить, слишком дешевое")** | Ammo was `150 cr` for `+2` shots (`75 cr/shot`), auto-refilled FREE to `3` every run, `0.45s` global cooldown, `999` max ammo, `42m` instant-kill Smart Nuke, `12`-missile Cluster spam, and `24`-tick Orbital Death Ray melting bosses. | **ZERO free per-run ammo refills.** Ammo costs **`450–1,000 cr` per single charge** (`10%–35%` of a run's income), strict max ammo **`3..8`**, hard per-ship cooldowns **`7.5s–14.0s`**, NO screen-wipe nukes, and **strict per-cast Boss Damage Caps (`8–22 HP`)** so Claw Throws (`24–29 HP`, `0s` CD, `0 cr`) deal **`3.74×–4.81×` higher sustained Boss DPS!** |
| **3. Free Ship #6 Gift ("последний корабль бесплатно выдался")** | `ArsenalBridge.unlockOmegaXAndWeapon()` gifted Ship 5 + its weapon + 5 ammo for free on Contract #12 / retroactive President check. | **`SOLARIS-0` (Ship 5) is NEVER gifted for free.** Requires **BOTH** beating Chapter 6 Climax (`ARCHON-ZERO`) to unlock the **Blueprint** (`CampaignManager.isShip6BlueprintUnlocked() == true`) **AND** paying **`105,000` earned crystals** in Hangar (plus `24,000 cr` for its module). |
| **4. Identical Ship Feel ("нет ощущений отличий по механике")** | All 6 ships shared identical chain length, chain snap speed, grab radius, throw velocity, inertia, and passive mechanics; only raw HP/speed table rows changed. | **6 distinct gameplay archetypes** modulating real engine physics (`ObjPlayer` handling/inertia/claw-deployed speed/abduction speed, `ChainLink` reach/expand speed, `ObjInteractive` throw velocity & slam mass) + **6 always-on unique Passives** + **6 balanced Tactical Modules**. |

---

## 1. Economy & Crystal Discipline (ZERO INFLATION!)

### 1.1 Crystal Denominations (Exact Vanilla — DO NOT INFLATE!)
Keep `ObjCrystal.cNumAwarded` **100% untouched vanilla** (aliased by `GameOverScreen.crystalsMultiplier`):

| Crystal Type | Enum | Value | Notes |
|---|---:|---:|---|
| Red Crystal | `0` | **`10`** | Standard civilian/car/ground drop |
| Green Crystal | `1` | **`50`** | Buildings, tanks, soldiers, choppers |
| Blue Crystal | `2` | **`250`** | Choppers, elite tanks, score milestones, ambient missions |
| Black Crystal | `3` | **`1,000`** | Rare high-tier Area 51 / hard chopper / 1M-point drop |

- **FORBIDDEN:** Do NOT multiply `ObjCrystal.cNumAwarded`. Do NOT spawn multi-Black-Crystal piñatas on boss/structure kills (bosses drop at most `2` Blue crystals + `1` tactical ammo charge if module unlocked; their main crystal reward is the tightly budgeted one-time Chapter Milestone Bounty below).
- **Skill Income Baseline (verified against `SpawnerManager.crystalSpawnTable` + `ObjPlayer.cScoreCrystalsTable`):**
  - Ship 0 (`SCOUT`, Lv0–1): **`~1,200 – 1,280 cr/run`**
  - Ship 1 (`MUSTAX`, Lv1–2): **`~2,330 – 2,470 cr/run`**
  - Ship 2 (`HORNET`, Lv2–3): **`~3,900 – 4,100 cr/run`**
  - Ship 3 (`TALONATOR`, Lv3–4): **`~5,720 – 6,055 cr/run`**
  - Ship 4 (`XENOCLAW`, Lv4–5): **`~7,900 – 8,335 cr/run`**
  - Ship 5 (`SOLARIS-0`, Lv6–8): **`~9,600 – 10,600 cr/run`**

### 1.2 One-Time Chapter Milestone Bounties (ONLY 6 in Entire Campaign)
Awarded **once per save** in `CampaignManager` (`reborn_campaign.bin`), saved atomically via `GameApp.saveOptions()`:

| Chapter | Title | Key Objective / Duel Boss | One-Time Bounty | Unlock Reward |
|---:|---|---|---:|---|
| **Ch.1** | `BROKEN SIGNAL` | Destroy Western Power Plant (`Mission 13`, tile `25`) | **`+500 cr`** | Clue 1/6 |
| **Ch.2** | `IRON CANYON` | Defeat Boss 0: **`VALKYRIE-07`** (Canyon open sky) | **`+1,500 cr`** | Clue 2/6 |
| **Ch.3** | `BLIND SKY` | Destroy Radar (`Mission 29`) & defeat Boss 1: **`PROJECT ICARUS`** | **`+3,000 cr`** | Clue 3/6 |
| **Ch.4** | `PROTOCOL ECLIPSE` | Defeat Boss 2: **`NIGHTSHADE-9`** (Area 51 Surface) | **`+5,000 cr`** | Clue 4/6 |
| **Ch.5** | `THE DEEP VAULT` | Rescue 5 Kin (`Mission 27`) & extract `PRES. HALE` (`Mission 40`) | **`+6,000 cr`** | Clue 5/6 |
| **Ch.6** | `ECLIPSE REBORN` | Defeat Boss 3: **`ARCHON-ZERO`** (Open-sky 3-phase climax) | **`+12,000 cr`** | Clue 6/6 + **`SOLARIS-0` Blueprint** (unlocks Hangar purchase ONLY — NOT free!) |
| **TOTAL** | — | **All 6 Story Milestones Combined** | **`28,000 cr`** | **10.1% of Core / 13.8% of Saver total income** |

**Post-Campaign Sovereign Mastery (Rival Rematch — Repeatable after Ch.6 Clear):**
- Defeating a rematched rival boss awards a modest skill bounty (**strictly max 1× per boss per run** to prevent infinite single-run loops):
  - `VALKYRIE-07` Rematch: **`+600 cr`**
  - `PROJECT ICARUS` Rematch: **`+900 cr`**
  - `NIGHTSHADE-9` Rematch: **`+1,200 cr`**
  - `ARCHON-ZERO` Rematch: **`+1,800 cr`**

### 1.3 Ship Costs, Unlock Gates & Earned Pacing
**CRITICAL IMPLEMENTATION RULE (`ScreenUpgrades.open()`):** Vanilla `ScreenUpgrades.open()` hard-overwrites `cShipCosts[1..4]` on every open (including a 50% weekend sale check). `@ship-mechanics-dev` / `@campaign-engine-dev` MUST patch `ScreenUpgrades.open()` to enforce the exact `REBORN` costs below on every open — **NO weekend 50% discount bypass!**

| Ship | Name | Cost (`cShipCosts`) | Unlock Gate | Pure Runs (No Bounty) | Core Player Milestone (With Upgrades/Modules/Zones) |
|---:|---|---:|---|---:|---|
| **0** | `SCOUT` | **`0`** | Starter | 0 | Run 0 |
| **1** | `MUSTAX` | **`3,000`** | Crystals only | `2.34` runs | **Run 3** (`+3` runs) |
| **2** | `HORNET` | **`9,500`** | Crystals only | `3.85` runs | **Run 9** (`+6` runs; Saver `+4`) |
| **3** | `TALONATOR` | **`22,500`** | Crystals only | `5.48` runs | **Run 18** (`+9` runs; Saver `+5`) |
| **4** | `XENOCLAW` | **`52,000`** | Crystals only | `8.59` runs | **Run 30** (`+12` runs; Saver `+9`) |
| **5** | `SOLARIS-0` | **`105,000`** | **`CampaignManager.isShip6BlueprintUnlocked()` (Ch.6 Clear) AND `105,000 cr`!** | `12.60` runs | **Run 47** (`+17` runs after Xenoclaw; Saver Run 33 / `+12`, strictly AFTER Ch.6 clear!) |

- **Ship 5 Pre-Blueprint UI Behavior (`ScreenUpgrades`):** While `!CampaignManager.isShip6BlueprintUnlocked()`, Ship 5 tab shows `"BEAT CH.6"` (red), its Buy Ship button is hidden/disabled even if `totalCrystals >= 105,000`, and tapping it displays a clean ASCII notice: `"COMPLETE CH.6 ECLIPSE REBORN TO UNLOCK SOLARIS-0 BLUEPRINT"`. After Ch.6 clear, the tab shows `"105000"` and requires paying the full `105,000` crystals!

### 1.4 Stat Upgrade Tables (`ShipStats` & `ScreenUpgrades`)
All 6-ship arrays MUST be built inside `<clinit>` via `ShipBridge.build*()` (ART `static final` safe).

- **`cSpeedLevels[0..9]`:** `{1, 40, 44, 48, 52, 56, 60, 65, 70, 76}`
- **`cShieldLevels[0..9]`:** `{1, 3, 5, 6, 7, 9, 11, 13, 15, 18}` (seconds of shield pickup duration)
- **`cMagnetLevels[0..9]`:** `{1, 4, 8, 12, 16, 20, 24, 28, 34, 40}` (metres crystal magnet radius)
- **`cCrystalLevels[0..8]`:** `{40, 47, 54, 61, 68, 76, 84, 92, 100}` (exact vanilla `%` drop rate)

| Ship | `cShipData` (`maxAmmo, maxExtraLives, maxHP`) | `cMinUpgrades` `(Spd, Shd, Mag)` | `cMaxUpgrades` `(Spd, Shd, Mag)` | Speed Costs | Shield Costs | Magnet Costs | Total Upgrades |
|---:|---|---|---|---|---|---|---:|
| **0 `SCOUT`** | `{3, 0, 125}` | `{1, 1, 1}` | `{3, 3, 2}` | `{300, 650}` | `{300, 650}` | `{350}` | `2,250` |
| **1 `MUSTAX`** | `{4, 1, 160}` | `{1, 2, 2}` | `{4, 4, 4}` | `{600, 1200, 1900}` | `{800, 1600}` | `{700, 1400}` | `8,200` |
| **2 `HORNET`** | `{5, 2, 190}` | `{3, 2, 3}` | `{6, 5, 5}` | `{1500, 2400, 3600}` | `{1400, 2200, 3200}` | `{1400, 2400}` | `18,100` |
| **3 `TALONATOR`** | `{6, 3, 265}` | `{2, 4, 4}` | `{5, 7, 7}` | `{2800, 4200, 6000}` | `{3000, 4500, 6500}` | `{2800, 4200, 6000}` | `40,000` |
| **4 `XENOCLAW`** | `{7, 4, 295}` | `{5, 5, 5}` | `{8, 8, 8}` | `{5000, 7500, 10000}` | `{5000, 7500, 10000}` | `{4500, 7000, 9500}` | `66,000` |
| **5 `SOLARIS-0`** | `{8, 5, 340}` | `{6, 6, 6}` | `{9, 9, 9}` | `{9000, 13500, 18500}` | `{9000, 13500, 18500}` | `{8500, 12500, 17500}` | `120,500` |

*(Verified: `cUpgradeCosts[k][j].length == cMaxUpgrades[k][j] - cMinUpgrades[k][j]` for all `k=0..5, j=0..2`!)*

### 1.5 Drop Zones & Powerup Costs
- **Map Drop-Zone Costs (`MapScreen.cStartPointCost`):**
  - `0: Country` = **`0`** (always unlocked)
  - `1: PowerPlant` = **`1,200`**
  - `2: Canyon` = **`4,000`**
  - `3: Area51` = **`12,000`**
  - `4: Bunker` = **`26,000`**
  *(Players can always fly to any sector manually for free, or buy convenient staging drop zones.)*
- **More Crystals Powerup (`cPowerupCosts[0]`, 8 steps `40% -> 100%`):**
  - **`{500, 1000, 1800, 3200, 5500, 9000, 14000, 22000}`** (Total `57,000 cr`; verified ROI `6.2–16.7` runs for Lv1–5, prestige scaling for Lv6–8!)
- **Extra Lives Powerup (`cPowerupCosts[1]`, max `2` stocked, consumable):**
  - **`{2500, 6000}`** (Meaningful boss-run insurance, never spammable.)

### 1.6 Clean v5 -> REBORN Save Migration & Anti-Bloat Policy
To ensure players upgrading directly over `Grabatron_1.5.5_HD_Overdrive_v5.apk` (same keystore) experience true balanced progression without corrupted saves:
1. **Isolated Campaign File (`reborn_campaign.bin`):** Completely ignores legacy `dlc_missions.bin`. Every player starts fresh at Chapter 1 (`BROKEN SIGNAL`) with zero stale v5 contract/recovery flags.
2. **One-Time First-Boot Economy Sanitization** (executed ONCE when `reborn_campaign.bin` does not yet exist, then sets `migrationApplied = true` and persists both files atomically):
   - **Revoke v5 Free Ship #6 Bug:** If `ScreenUpgrades.shipUnlocked[5]` was `true` before `reborn_campaign.bin` existed, set `shipUnlocked[5] = false`, `weaponUnlocked[5] = false`, and if `ScreenUpgrades.ship == 5`, set `ship` to highest unlocked `0..4`. *(Vanilla ships `0..4` and their upgrades are NEVER revoked!)*
   - **Clamp Inflated Ammo:** Clamp `ScreenUpgrades.shipAmmo` to `min(shipAmmo, cMaxShipAmmo[ship])` (max `3..8`) on every load.
   - **Soft-Normalize v5 `+40,000` Crystal Bloat:** ONLY on that one-time migration when `reborn_campaign.bin` is first created, if `FrontEnd.totalCrystals > 15000`, normalize `FrontEnd.totalCrystals = 5000` and queue a one-time Comms notice (`"REBORN ECONOMY CALIBRATED - FRESH CAMPAIGN READY"`). Legitimate vanilla balances `<= 15,000` (and brand-new `0` saves) are untouched!
3. **Full Clean Reset:** Vanilla Options `Reset Data` ALSO deletes `reborn_campaign.bin` (+ `.bak`) so players who want a 100% pure ground-up run from Ship 0 + `0` crystals can do so in one tap.

---

## 2. Claw-First Weapon & Tactical Module Balance (ZERO OP SPAM!)

### 2.1 Iron Laws of REBORN Combat
1. **ZERO Free Starter-Ammo Refill:** `MIN_STARTER_AMMO_PER_RUN = 0`! Unlocking a Tactical Module grants **`1` single test charge** (`STARTER_AMMO_ON_UNLOCK = 1`), NEVER `3` or `10`.
2. **Real Tiered Ammo Pricing (`+1` Charge per Purchase):** `AMMO_PER_PACK = 1` (NOT `+2`!). Each charge costs **`450 – 1,000 cr`** depending on active ship (`10.2% – 35.1%` of one run's income).
3. **Claw-Earned Field Ammo Drops (Rare & Skill-Gated):**
   - Defeating a Chapter Duel Boss drops **`+1` tactical charge** (if current ship's module is unlocked and ammo `< maxAmmo`).
   - Destroying an **Elite Tank (`subType 33`)** or **Hard Army Chopper (`subType 2`)** strictly via **Claw Throw / Claw Slam** (NEVER via a Tactical Module kill!) has a **15% chance** to grant `+1` tactical charge (hard **`45.0s` drop cooldown**, max **`2` field ammo drops per run**).
4. **Hard Cooldowns (`7.5s – 14.0s`) + HUD Cooldown Bar:** Every activation triggers a per-ship cooldown enforced in `RebornShipSystems` (both touch and gamepad `X`/`R1`) and displayed cleanly as a fill bar / seconds readout at `ctrlWeapon`.
5. **Claw > Module Damage Hierarchy (PROVEN BY `simulate_balance.py`):**
   - **Heavy Claw Throw** (Tank / Fuel Truck / Boulder, `mass >= 3.0`): **`24 HP` base** (`26–29 HP` with ship modifiers) + **Instant Shield/Armor Shatter** + **`1.4s` Stagger** (`0s` CD, `0 cr`).
   - **Medium Claw Throw** (Car / Jeep / Oil Drum / Boss Drop-Pod, `mass 0.5–2.9`): **`16 HP` base** + **Shield Shatter** + **`1.0s` Stagger**.
   - **Claw Whip-Slam** (swinging grabbed object without release, `0.65s` CD): **`15 HP` heavy / `10 HP` medium** (damages held vehicle so it breaks after 2–3 slams, encouraging release throws!).
   - **Empty High-Speed Claw Lash** (`clawSpeed > 20 m/s`, `0.55s` CD): **`7 HP`** (`9 HP` on Scout) — emergency aerial chip, NEVER breaks boss shields.
   - **Reflected Boss Missile** (via Aegis Reflect boost, `SOLARIS-0` Auto-Parry, or Scout Whip-Swat): **`26 HP`** + **INSTANT SHIELD SHATTER** + **`1.8s` Stagger**!
   - **Tactical Module Boss Damage Cap:** Strictly enforced inside `RebornBosses.damageBossInRadius(..., boolean isModuleWeapon)` and per-cast cap accumulator (`castId` / `castDamageDealt`) so multi-hit/multi-projectile/beam modules can **NEVER** exceed their exact per-cast Boss Cap!

### 2.2 All 6 Tactical Modules — Exact Combat & Economy Specs

| Ship | Module Name | Unlock Cost | Ammo Cost (`+1`) | Max Ammo | Hard CD | Boss Cap / Cast | Max Module Boss DPS | Claw-First Boss DPS (Ratio) | Exact Mechanics & Anti-OP Bounds |
|---:|---|---:|---:|---:|---:|---:|---:|---:|---|
| **0** | **`EMP DISRUPTER`** | `900` | **`450`** | `3` | **`7.5s`** | **`8 HP`** | `1.07` | `5.13` (**`4.81×`**) | `22m` cyan pulse (down from 34m): vaporizes enemy rockets/bullets, stuns tanks/turrets/choppers for `3.0s`, deals `2` hits to mobs. On Bosses: **`8 HP` max**, **interrupts active boss charge telegraph** (does NOT break full shields). |
| **1** | **`KINETIC PULSE`** | `2,200` | **`550`** | `4` | **`9.0s`** | **`12 HP`** | `1.33` | `5.67` (**`4.25×`**) | **Replaces broken Smart Nuke!** Tight `18m` shock-ring (NO `instantDestructionHit` screen-wipe!): clears soldiers, launches cars/tanks upward into mid-air for instant claw catches, deals `4` hits to armor. On Bosses: **`12 HP` max** + heavy knockback. |
| **2** | **`PRECISION LANCE`** | `4,000` | **`650`** | `5` | **`8.0s`** | **`12 HP`** | `1.50` | `5.60` (**`3.74×`**) | **Replaces 9-bolt spam!** Fires **`4`** fast bolts (`0.11s` burst, `82 m/s`) targeting nearest airborne/turret threat (`3` hits/bolt vs choppers). On Bosses: `3 HP/bolt`, hard cap **`12 HP` total/cast** (blocked by active shields). |
| **3** | **`GRAVITY WELL`** | `7,200` | **`750`** | `6` | **`11.0s`** | **`14 HP`** | `1.27` | `5.52` (**`4.34×`**) | `18m` vortex pulls up to 6 ground vehicles/troops/drums under your claw for `1.2s` (easy multi-slam/throw setup!), then pops a `14m` pulse (`3` hits). On Bosses: **`14 HP` max** + slows boss movement **`35%` for `2.5s`** (rips stealth cloak on Boss 2!). |
| **4** | **`MICRO-SWARM`** | `12,500` | **`850`** | `7` | **`10.5s`** | **`15 HP`** | `1.43` | `5.43` (**`3.80×`**) | **Replaces 12-missile Cluster!** Fires **`5`** agile micro-seekers prioritizing choppers/SAMs/turrets (`2` seekers kill a tank, `3` kill a chopper). On Bosses: `3 HP/seeker`, hard cap **`15 HP` total/cast** (blocked by active shields). |
| **5** | **`SINGULARITY BEAM`** | `24,000` | **`1,000`** | `8` | **`14.0s`** | **`22 HP`** | `1.57` | `6.53` (**`4.16×`**) | **Replaces 24-tick Death Ray!** `0.35s` charge -> **`1.40s` narrow focused lance** (`26m` reach, `1.8m` width, **`7` ticks @ `0.20s`**). Vaporizes projectiles in line, shatters boss shield on tick 3, hard cap **`22 HP` total across ENTIRE beam** (`3 HP/tick + 1` pop — still less than ONE `28 HP` `SOLARIS-0` heavy claw throw!). |

### 2.3 Earned-Only Tactical Boosts (Tightened from v5 — ZERO Run-Start Freebies!)
Sync with `@input-physics-dev` (`Y=0`, `B=1`, `L1/L2=2` -> `RebornShipSystems.tryTriggerTacticalBoostFromGamepad(int idx)`):
- **Starting Reserve Charges at Run Start:** **`{0, 0, 0}`** (ZERO free charges — replaces v5's `{1, 1, 1}`!)
- **Max Stored Charges:** **`1` per type** (down from 3).
- **How Earned (100% Claw-Skill):**
  - Reaching **X8 Killstreak** (vanilla `scoreMultiplier == 8`) grants `+1` charge to the lowest-count boost (`35.0s` streak-grant cooldown).
  - **12% chance** on **Elite Tank / Hard Chopper Claw-Kill** to drop a glowing field orb (`45.0s` drop cooldown, max **`1`** boost orb in world, ZERO mission-spam drops!).
- **Global Activation Cooldown:** **`18.0s`** between ANY two boost activations (eliminates permanent boost chaining!).
- **Tightened Durations & Bounds:**
  - `idx 0` — **`PHASE FOCUS` (`4.5s`)**: `0.55×` world/projectile slow while UFO & claw stay `1.0×` snappy (down from `0.40×` `7.0s`).
  - `idx 1` — **`AEGIS REFLECT` (`5.0s`)**: Active `6.5m` parry aura bouncing enemy rockets/boss missiles straight back (`26 HP` + instant boss shield shatter; down from `10.0s`).
  - `idx 2` — **`TITAN CLAW` (`6.5s`)**: `1.35×` claw scale & `1.30×` throw velocity (down from `1.60×` / `1.80×` `12.0s` + NO full-screen magnet override!).

---

## 3. Six Distinct Ship Archetypes — Exact Physics & Passive Specs

**ART `static final` Safety Note (per `@reborn-integrator` #69):** Never mutate `ObjPlayer.cfp*` or `ChainLink.cfp*` `static final` constants! Apply all per-ship modifiers cleanly via `ShipBridge` / `RebornShipSystems` helper getters called at the usage sites in `ObjPlayer.updateMovementControl()`, `ObjPlayer.checkClawGrab()`, `ObjPlayer.abductPauseStart()`, `ObjPlayer.inflictCollDamage()`, `ChainLink.init()` / `updateMovementFirstPass()`, and `ObjInteractive.aiGotoStateDropped()`.

| Ship # & Name | Archetype Feel | Hull HP | Handling (`inertia_mult`, `claw_out_speed`) | Chain & Claw Physics (`reach`, `snap_spd`, `grab_r`, `throw_vel`) | Boss Claw/Throw Dmg Mult | Always-On Unique Passive Mechanic (Gameplay-Defining!) |
|---|---|---:|---|---|---:|---|
| **0 `SCOUT`** | **Light Harrier / Whip-Skirmisher** | `125` | `1.15×` snappy accel, `0.88` speed with claw out (vanilla `0.80`) | Reach `0.95×` (`11.9m`), **Snap `1.30×`** (`5452595` FP), Grab `1.00×` (`4.0m`), Throw `1.00×` | `1.00×` (`24` heavy / `16` med) | **QUICK-WHIP DEFLECT:** Fastest chain extension/retraction (`+30%`); empty fast claw lash (`>20 m/s`) deals **`9 HP`** (vs `7`) to bosses AND **swats enemy rockets out of midair** within `2.6m` of the claw tip (`0.8s` internal CD, bounces rocket back if aimed!). |
| **1 `MUSTAX`** | **Armored Brawler / Wrecking Ram** | `160` | `0.85×` heavy momentum feel, `0.82` claw-out speed | Reach `1.00×` (`12.5m`), Snap `0.95×`, Grab `1.05×` (`4.2m`), **Throw `1.28×`** | **`1.20×`** (**`29` heavy** / `19` med) | **WRECKING RAM:** Takes **`-25%` collision/impact damage** (`ObjPlayer.inflictCollDamage`); grabbed vehicles gain **`+2` bonus durability hits** before shattering in your claw (reusable flying wrecking ball!) + **`+20%` boss slam & throw damage**. |
| **2 `HORNET`** | **Aerial Interceptor / Sniper-Claw** | `190` | **`1.38×` razor turn/accel**, `0.90` claw-out speed | **Reach `1.24×` (`15.5m`!)**, Snap `1.18×`, Grab `0.95×` (`3.8m`), Throw `1.18×` | **`1.15×`** (`28` heavy / `18` med) | **AIR SUPERIORITY:** `+24%` longer sniper chain plucks choppers & reaches aerial bosses safely; **High-Speed Evasion**: flying `>= 85%` top speed grants **`-30%` incoming bullet/rocket damage** (`visual cyan slipstream`); **`+15%` bonus damage vs airborne choppers & aerial bosses**. |
| **3 `TALONATOR`** | **Siege Dreadnought / Grav-Lifter** | `265` | `0.78×` steady fortress, **`0.96` ZERO heavy-carry drag!** | Reach `1.05×` (`13.1m`), Snap `0.90×`, **Grab `1.35×` (`5.4m`!)**, Throw `1.15×` | **`1.12×`** (`27` heavy / `18` med) | **GRAV-CRUSHER:** Massive `5.4m` grab claw snags moving tanks/boulders effortlessly with zero weight slowdown (`cfpInertiaBlendHeavy` boosted `1.25×`); throwing any object `mass >= 2.0` triggers a **`7.5m` Kinetic Impact Crater** on impact (AoE `3` hits to nearby enemies + **`+25%` longer boss stagger**!). |
| **4 `XENOCLAW`** | **Predator Siphon / Vampire Harvester** | `295` | `1.22×` predator agility, `0.88` claw-out speed | Reach `1.12×` (`14.0m`), Snap `1.15×`, Grab `1.15×` (`4.6m`), Throw `1.15×` | `1.08×` (`26` heavy / `17` med) | **BIO-SIPHON & RAPID ABDUCT:** **2× faster abduction beam** (`fpAbductPauseTimer = 32768`, `0.50s` vs `1.00s`!); **Vampire Leech (`2.0s` ICD)**: claw-throw kills heal **`+4 HP`**, abductions heal **`+8 HP`**, boss claw slams/throws heal **`+7 HP`** — sustains through aggressive melee! |
| **5 `SOLARIS-0`** | **Precursor Apex / Phase Sovereign** | `340` | `1.32×` precision Sovereign, `0.94` claw-out speed | **Reach `1.20×` (`15.0m`)**, Snap `1.22×`, Grab `1.22×` (`4.9m`), **Throw `1.32×`** | **`1.15×`** (`28` heavy / `18` med) | **SOLAR AEGIS AUTO-PARRY:** Every **`12.0s`**, a golden harmonic halo charges around `SOLARIS-0`. When an enemy/boss missile enters `4.5m` while charged, it **auto-reflects that missile back at the attacker** (`26 HP` + instant shield shatter!) and starts its `12.0s` recharge! Plus **`+15%` claw-throw/slam damage** & custom HD Precursor hull/claw art (`ship6_hull`, `ship6_claw`). |

---

## 4. Four Aerial Duel Bosses — Exact HP, Damage, Anti-Cheese & Fairness Specs

**GOLDEN LAW:** ZERO static ground towers/pylons! All 4 bosses are mobile, ICARUS-grade aerial rivals in verified open sky using brand-new HD sprites (`boss_valkyrie`, `boss_icarus`, `boss_nightshade`, `boss_archon`).

### 4.1 Global Boss Combat Rules (Enforced in `RebornBosses`)
1. **Run-Progress Damage Normalization:** Vanilla `GameLogic.fpDamageMultiplier` scales `1.0× -> 3.0×` late in a run (`progress >= 250`). Boss-owned projectiles and beams MUST clamp effective `fpDamageMultiplier` to **`<= 1.25×`** (by pre-scaling `fpDamage` against `game.fpDamageMultiplier`) so late-run bosses NEVER randomly 1-shot players!
2. **Player Multi-Hit Protection:** Beams and multi-bolt spreads enforce **`0.38s` player hit i-frames** so overlapping bolts/beam frames deal clean, predictable damage.
3. **100% Offscreen & Environment Immunity:** Bosses take ZERO damage while offscreen and ZERO damage from stray world cars/SAMs/explosions — ONLY validated player claw slams, player-thrown objects (`thrownObjs` tracker), player/reflected rockets, and bounded Tactical Module hits!
4. **Open-Sky Claw Fodder Guarantee:** During an active boss duel, if `< 2` grabbable vehicles/boulders/crates exist within `38m` of player X, the boss periodically ejects a **grabbable Armored Ordnance Pod / Explosive Fuel Drum** (`mass 2.0`, deals full medium-throw `16 HP` + shield shatter!) OR slow-arc reflectable heavy rocket — guaranteeing the player NEVER runs dry of claw-physics counterplay!
5. **Per-Cast Module Damage Cap Enforcement:** `RebornBosses.damageBossInRadius(int[] pos, int radius, int rawDmg, boolean isModuleWeapon, int castId, int castCap)` tracks `lastModuleCastId` and `lastModuleCastDmg`, clamping total damage from any single module activation strictly to `castCap` (`8 / 12 / 12 / 14 / 15 / 22 HP`).

### 4.2 Exact Boss Parameter & TTK Table (Verified by `simulate_balance.py`)

| Boss ID & Name (Chapter) | Expected Ship Tier (HP) | Boss Max HP | Hit i-Frames | Attack Cadence & Telegraph | Actual Player HP Damage per Hit | Defensive Mechanic & Claw Counterplay | Verified TTK (Claw-Only / Hybrid) | Full-Ammo Module Dump % (Anti-Cheese) | Missiles to Kill Player |
|---|---|---:|---:|---|---|---|---|---|---|
| **Boss 0: `VALKYRIE-07`** (Ch.2 `IRON CANYON`, `boss_valkyrie`) | Ship 0–1 (`125–160 HP`) | **`175`** | `0.24s` | `3.2s` cycle / **`0.95s`** amber-red flare | 3-bolt cannon: **`5 HP/bolt`**; 3-rocket wide fan: **`18 HP/rocket`** | **Armored Nose Cone** (`22%` uptime during strafe: `0.55×` module dmg). **Claw-thrown cars/tanks or reflected rockets shatter armor (`+8` bonus dmg + `1.5s` stagger, `1.25×` vuln)!** | Scout: **`44.7s` / `39.1s`**; Mustax: **`41.0s` / `35.3s`** | `12.4% – 24.7%` (**PASS**) | `6.9× – 8.9×` (**FAIR**) |
| **Boss 1: `PROJECT ICARUS`** (Ch.3 `BLIND SKY`, `boss_icarus`) | Ship 1–2 (`160–190 HP`) | **`200`** | `0.22s` | `2.6s` cycle / **`0.75s`** crimson charge | 3-shot plasma sweep: **`9 HP/bolt`**; Twin homing rockets: **`22 HP/rocket`** | **Cyclic Energy Shield** (`5.0s` open / `2.5s` shield): **100% blocks normal modules & empty claw**, but **Claw-thrown vehicles (`mass>=1.5`) or Reflected Missiles INSTANTLY SHATTER shield (`+10` bonus dmg + `1.6s` stun)!** | Mustax: **`45.7s` / `40.7s`**; Hornet: **`46.2s` / `40.5s`** | `16.1% – 20.1%` (**PASS**) | `7.3× – 8.6×` (**FAIR**) |
| **Boss 2: `NIGHTSHADE-9`** (Ch.4 `PROTOCOL ECLIPSE`, `boss_nightshade`) | Ship 2–3 (`190–265 HP`) | **`240`** | `0.22s` | `2.4s` cycle / **`0.80s`** violet laser-lock | 4-bolt dart burst: **`10 HP/bolt`**; Twin pincer dart missiles: **`25 HP/rocket`** | **Optical Cloak Dash** (`2.2s` shimmer strafe taking `0.50×` module dmg). **Any Claw Slam/Throw, Reflect, EMP, or Gravity Well rips cloak (`+10` bonus dmg + `1.8s` overload `1.25×` vuln)!** | Hornet: **`54.2s` / `45.9s`**; Talonator: **`54.9s` / `47.5s`** | `21.5% – 30.1%` (**PASS**) | `7.6× – 10.6×` (**FAIR**) |
| **Boss 3: `ARCHON-ZERO: FIRST VESSEL`** (Ch.6 `ECLIPSE REBORN`, `boss_archon`) | Ship 3–4 (`265–295 HP`) | **`310`** | `0.20s` | `2.2s` cycle / **`1.10s`** red beam aim laser | **P1 (100–65%):** Plasma volley `11 HP` + Pincer missiles `28 HP`. **P2 (65–30%):** adds Sweeping Orbital Beam (`18 HP`, `0.38s` i-frame). **P3 (<30%):** Core Overload (`1.20×` dmg taken, faster sweep!) | **Harmonic Phase Barriers** at `65%` and `30%` (`3.0s` aura, `0.25×` module dmg): **Shattered immediately by Claw-Thrown Tanks/Boulders, Reflected Missiles, or `SOLARIS-0` Beam Tick 3 (`+12` bonus dmg + `1.8s` stagger)!** | Talonator: **`70.0s` / `60.7s`**; Xenoclaw: **`71.1s` / `60.5s`** *(SOLARIS-0 Rematch: `60.0s` / `50.3s`)* | `22.2% – 27.8%` *(SOLARIS-0 Rematch max `56.8%` over `112s` & `8,000 cr`!)* (**PASS**) | `9.5× – 10.5×` *(SOLARIS-0 `12.1×`)* (**FAIR**) |

---

## 5. Mathematical Verification Summary (`simulate_balance.py`)

Executed via `python scratch\reborn\design\simulate_balance.py` (**exit code `0`** — ALL 6 assertions PASS):

1. **Claw-First Dominance (All 6 Ships):** Claw DPS (`5.13 – 6.53 HP/s`) beats maximum theoretical Tactical Module DPS (`1.07 – 1.57 HP/s`) by **`3.74× – 4.81×`**. Every ship's free Heavy Claw Throw (`24 – 29 HP`) exceeds its own paid Tactical Module Boss Cap (`8 – 22 HP`).
2. **Boss TTK & Anti-Cheese (All 4 Bosses + Rematch):** Intended Hybrid & Claw-Only duels fall strictly inside **`35.3s – 71.1s`** across all expected ship tiers; full-ammo module dumps deal only **`12.4% – 30.1%`** of boss HP on progression ships (`56.8%` max even on endgame `SOLARIS-0` rematching `ARCHON-ZERO` over `112s`!).
3. **Zero-Inflation Economy & Earned Milestones:**
   - **Core Balanced Player:** `S1 MUSTAX` @ **Run 3** (`+3`), `S2 HORNET` @ **Run 9** (`+6`), `S3 TALONATOR` @ **Run 18** (`+9`), `S4 XENOCLAW` @ **Run 30** (`+12`), **Ch.6 Clear @ Run 31**, **`S5 SOLARIS-0` @ Run 47** (`+17` after Xenoclaw). Story bounties = **`10.1%`** of lifetime income (`249,575` runs vs `28,000` story).
   - **Disciplined Claw-Saver:** `S1` @ **Run 3** (`+3`), `S2` @ **Run 7** (`+4`), `S3` @ **Run 12** (`+5`), `S4` @ **Run 21** (`+9`), **Ch.6 Clear @ Run 29**, **`S5 SOLARIS-0` @ Run 33** (`+12`). Story bounties = **`13.8%`**.
   - **Module-Spammer Tax Proof:** Spamming paid ammo every run burns **`239,600 cr`** in ammo, delaying Ship 4 to **Run 42** (`+18` runs!) and failing to afford `SOLARIS-0` even by Run 74 — proving ammo pricing creates real tactical discipline!

---

## 6. Phase 2 Code-Review Enforcement Checklist (`@balance-architect` + `@qa-verifier`)

Before Phase 2 sign-off, `@balance-architect` will audit `@ship-mechanics-dev`, `@boss-ai-dev`, and `@campaign-engine-dev` source files to verify:
- [ ] `ObjCrystal.cNumAwarded` is NEVER inflated (stays `{10, 50, 250, 1000}`).
- [ ] `ScreenUpgrades.open()` enforces Reborn `cShipCosts = {0, 3000, 9500, 22500, 52000, 105000}` (no vanilla overwrite, no weekend 50% bypass).
- [ ] `SOLARIS-0` (Ship 5) is strictly gated behind `CampaignManager.isShip6BlueprintUnlocked()` AND `totalCrystals >= 105000` — ZERO code paths ever set `shipUnlocked[5] = true` for free!
- [ ] ZERO automatic free starter-ammo refills in `newGame()` / `onRunStart()`; `STARTER_AMMO_ON_UNLOCK == 1`; `AMMO_PER_PACK == 1`; `cAmmoCostPerShip = {450, 550, 650, 750, 850, 1000}`; `cMaxShipAmmo = {3, 4, 5, 6, 7, 8}`.
- [ ] Hard Tactical Module cooldowns (`7.5s, 9.0s, 8.0s, 11.0s, 10.5s, 14.0s`) and per-cast Boss Caps (`8, 12, 12, 14, 15, 22 HP`) are enforced on BOTH touch and gamepad fire paths.
- [ ] Boost charges initialize to `{0, 0, 0}` at run start, max `1` stored, `18.0s` global activation CD.
- [ ] All 6 ship physics modifiers (handling/inertia, claw-out speed, chain reach, snap speed, grab radius, throw vel, unique passives) are live at usage-site hooks without mutating ART `static final` fields.
- [ ] All 4 Bosses match exact HP (`175, 200, 240, 310`), i-frames (`0.24, 0.22, 0.22, 0.20s`), normalized projectile damage (`<= 1.25×` progress cap), open-sky claw fodder guarantee, and one-time Chapter bounties (`500, 1500, 3000, 5000, 6000, 12000`).
