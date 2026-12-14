# LENS 1 — Progression Timeline & Economy Pacing Audit (Grabatron: REBORN v8 → Revision v9)

> **Owners:** `@economy-combat-designer` (combat/economy audit & final synthesis) + `@balance-architect` (runnable simulator [`sim_progression_v9.py`](./sim_progression_v9.py), **exit 0**)
> **Audit Scope:** Strictly read-only audit of **v8** source (`scratch/reborn/src/` & `scratch/verify_reborn_v8_jadx/`). Zero code/asset edits. No device claim.

---

## Executive Scorecard — v8 Against Revision v9 Targets

| Criterion | v8 Actual (Typical `smart_upgrader`) | Casual / Efficient Range | v9 Target | Verdict |
|---|---:|---:|---|---|
| **Total Ch.1–6 Campaign Duration** | **124.9 min (`2.08 h`)** | `2.70 h` / `1.68 h` (`1.46 h` Dale loop) | `3–5 hours` (`180–300m`) | **FAIL (Too Short)** |
| **Solaris-0 Unlock / Full Apex I–V** | `158.1m (2.64h)` / `209.0m (3.48h)` | `3.55h–5.19h` / `2.13h–2.68h` | Post-Ch.6 earned | Compressed |
| **Longest Ch.1–6 Purchase Drought** | **33.5 min** (`69.5→103.0m`, saving for T5) | `37.5m` / `29.2m` (+`20.6m` for T4) | `<= 8–10 min` | **FAIL (`3.4×` Over)** |
| **Income Share (Ambient/Traffic vs Story+Combat)** | **`21.2%` vs `78.8%`** (`52.9%` Story Bounties alone) | `21.6%/78.4%` — `20.9%/79.1%` | Active combat > traffic, bounties modest (`~20–30%`) | **MIXED (Bounty-Dominated)** |
| **Upgrade ROI vs Hoarding / Skipping** | **Hoarder beats Upgrader by `-13.4m` (`-32.2m` Solaris)** | `smash3x_rusher`: **`-19.8m` (`-52.4m` Solaris)** | Upgrading current ship beats hoarding | **FAIL (Inverted in v8)** |

---

## 1. Complete v8 Economy Ledger (Verified Exact Code Constants)

### 1.1 Sinks (`538,300 CR` Full Sticker / `493,850 CR` Max `-28%` Trade-In)

| Ship (`ShipBridge.java:67-94, 271-351`) | Base Cost | `-15%` Trade | `-28%` Trade | Module | 50% Pips (`N`) | All Pips (`N`) | Base PWR / HP |
|---|---:|---:|---:|---:|---:|---:|---|
| **S0 SCOUT** (T1) | `0` | `0` | `0` | `400` | `1,750` (5) | `4,900` (9) | `10` / `125→191` |
| **S1 MUSTAX** (T2) | `3,200` | `2,700` | `2,300` | `900` | `3,500` (5) | `11,450` (10) | `22` / `165→253` |
| **S2 HORNET** (T3) | `9,500` | `8,100` | `6,850` | `1,600` | `7,200` (6) | `19,600` (11) | `40` / `205→293` |
| **S3 TALONATOR** (T4) | `20,000` | `17,000` | `14,400` | `2,800` | `11,600` (6) | `31,200` (11) | `62` / `275→363` |
| **S4 XENOCLAW** (T5) | `38,000` | `32,300` | `27,350` | `4,800` | `19,650` (6) | `57,650` (12) | `88` / `315→403` |
| **S5 SOLARIS-0** (T6) | `88,000` | `74,800` | `63,350` | `9,500` | `40,400` (6) | `120,200` (12) | `124` / `370→458` |
| **T1–T5 Campaign Subtotal** | **`70,700`** | **`60,100`** | **`50,900`** | **`10,500`** | **`43,700`** (28) | **`124,800`** (53) | — |
| **Global Sinks (`ShipBridge:284-290`, `CampaignManager:157`)** | **More Crystals (8 lv):** `57,000` (`500..22,000`) | **Reactor Core (4 lv):** `30,000` (`1,500..16,500`) | **Drop Zones (4):** `27,600` (`800/2,800/8,000/16,000`) | **Ammo Packs:** `350..950` (`+4/+5 rds`, effectively `~0` sink) | — | — | — |

### 1.2 Income Sources (Exact v8 Code Values)
- **`STAGE_BOUNTIES` (`CampaignManager.java:132-139`):** **22 stages = `93,450 CR`** (Ch.1 `2,850` / Ch.2 `7,700` / Ch.3 `11,800` / Ch.4 `18,200` / Ch.5 `24,400` / Ch.6 `28,500`). Alone exceeds T2–T5 full sticker price (`70,700 CR`) by `+22,750 CR`.
- **Boss Auto-Homing Blue Showers (`RebornBosses.java:297, 4065`):** `4 / 5 / 6 / 8` Blue (`1,000 / 1,250 / 1,500 / 2,000 CR` base = **`5,750 CR`**, scaled by Fleet Mastery `+80%` + Pirate Jammer `+10%` up to `1.90×`!).
- **Military Kill Bonuses (`CampaignManager.java:3025-3052`):** Direct **`+45 CR` Heli**, **`+55 CR` Tank**, **`+65 CR` Fighter Jet** (unscaled by Fleet Mastery / Pirate Jammer).
- **Vanilla Crystal Drops (`ObjCrystal.java:58`, `ShipStats.java:5`, `SpawnerManager.java:363`):** `{10, 50, 250, 1000}` with `cCrystalLevels = {65, 70, 75, 80, 85, 90, 94, 97, 100}` (`Spawner.java:480` `<=` yields `66%..100%`). Exact EV @ Lv.0 (`65%`): **RoadCar / RoadArmyCar = `0.0 CR`**, ParkedCar `9.1`, Farm/Other Bldg `45.5`, A51 Bldg `81.2`, Tank `29.9` (+55), EliteTank `75.1` (+55), Chopper 1/2/3 `65.0 / 120.2 / 186.9` (+45), Fighter Jet `0.0` (+65), Abduct Politician `211.2`.
- **Auto-Homing Vanilla Missions (`MissionManager.java:131-171`, `CampaignBridge.java:523`):** 41 first-clears = **`29,750 CR` base** (required M13/M29/M27 = `1,000` each; M32/M33 = `5,000` each; repeats `250 CR`), scaled by Fleet+Jammer.
- **Static Black Relics (`CampaignManager.java:165, 1234`):** 4 × `1,000 CR` base (1st claim; `250 CR` repeat).
- **Radio Dale & Shack (`RebornNpcWorld.java:698, 1029-1030`):** `+400` Shack homing + `+250` Dale homing + `+250` direct = **`900 CR` (Run #1) → `1,485 CR` (late)** repeatable **every single run** at `tx = 231`.
- **Post-Ch.6 Apex (`CampaignManager.java:147-154, 3440-3461`):** `REMATCH_BOUNTIES {1500, 2200, 3200, 4800}` (`+8%/Apex rank`) + `APEX_TRIAL_BOUNTIES {3000, 4200, 5800, 7800, 10500}` (`31,300 CR`) + 20 boss Blue showers (`28,750 CR` base).

---

## 2. Minute-by-Minute Progression Timeline (`sim_progression_v9.py`)

### 2.1 Milestone Summary — Barriers, Bosses, Ships & Droughts (Casual / Typical / Efficient)

| Milestone (`smart_upgrader`) | Casual (min) | Typical (min) | Efficient (min) | Notes (v8 Exact Code) |
|---|---:|---:|---:|---|
| **B1 West HV (`tx=112`, PWR 18)** | `4.3m` | **`3.5m`** | `2.9m` | Scout + EMP + 2 pips (`PWR 36`) |
| **Ch.1 Clear (`1C` Power Plant)** | `11.4m` | **`8.3m`** | `6.8m` | — |
| **T2 MUSTAX & B2 SAM Wall (`tx=430`, PWR 30)** | `12.3m` | **`8.9m`** | `7.2m` | Stock Mustax `PWR 37 > 30` (0 local pips!) |
| **Boss 1: VALKYRIE-07 (Ch.2 Clear)** | `29.8m` | **`22.1m`** | `15.5m` | Mustax `PWR 92`, CP `322` |
| **T3 HORNET & B3 Phase-Lock (`tx=716`, PWR 52)** | `30.7m` | **`22.7m`** | `15.9m` | Stock Hornet `PWR 75 > 52` & `> Sector IV 66`! |
| **Boss 2: PROJECT ICARUS (Ch.3 Clear)** | `52.0m` | **`33.8m`** | `24.9m` | Hornet `PWR 138` — **Ch.1–3 finishes in `33.8m`!** |
| **T4 TALONATOR & B4 A51 (`tx=896`, PWR 82)** | `75.5m` | **`54.4m`** | `42.9m` | **20.6m Typical drought** (`33.8→54.4m`); Stock `PWR 120 > 82` |
| **Boss 3: NIGHTSHADE-9 (Ch.4 Clear)** | `95.4m` | **`68.9m`** | `56.3m` | Talonator `PWR 178`, CP `498` |
| **T5 XENOCLAW & B5 Vault (`ty=16`, PWR 116)** | `132.9m` | **`103.0m`** | `85.9m` | **33.5m Typical drought** (`69.5→103.0m`); Stock `PWR 169 > 116` |
| **Ch.5 Clear (`5D` Hale Extraction)** | `146.0m` | **`115.9m`** | `93.8m` | — |
| **Boss 4: ARCHON-ZERO (Ch.6 Clear)** | **`162.0m (2.70h)`** | **`124.9m (2.08h)`** | **`101.0m (1.68h)`** | **Ch.6 lasts only `9.0 min`!** (`115.9→124.9m`) |
| **T6 SOLARIS-0 Commissioned** | `213.1m (3.55h)` | **`158.1m (2.64h)`** | `127.7m (2.13h)` | Bought during Apex-2→3 (`-15%` = `74,800 CR`) |
| **Apex I..V Complete (100% Solaris-0)** | `311.4m (5.19h)` | **`209.0m (3.48h)`** | `160.7m (2.68h)` | Apex I/II/III/IV/V: `143.7 / 157.5 / 176.4 / 190.2 / 209.0m` |
| **Longest Drought (Ch.1–6)** | **`37.5 min`** | **`33.5 min`** | **`29.2 min`** | Target `<= 8–10 min` (**FAIL**) |

### 2.2 Detailed Minute-by-Minute Log — Typical `smart_upgrader` (Fresh Save → Apex V)

| Min | Stage | Ship | PWR | Balance (CR) | Unlock / Purchase / Milestone Event |
|---:|---|---|---:|---:|---|
| `0.0` | `1A` | SCOUT | `10` | `0` | Fresh save start (`0 CR`, 1/6 ships) |
| `2.2` | `1A` | SCOUT | `10` | `1,041` | `STAGE 1A CLEAR` (`+450 CR`) |
| `2.8` | `1B` | SCOUT | `36` | `141` | Unlock `EMP DISRUPTER` (`-400`), Scout Pips `1–2/9` (`-500`) |
| `3.5` | `1B` | SCOUT | `36` | `1,067` | Side-Op `SIGNAL BREAKER` (Dale+Shack `+926 CR`, `+10%` Jammer); **B1 Breached** |
| `5.6` | `1B` | SCOUT | `36` | `3,569` | `STAGE 1B CLEAR` (`+800 CR`) |
| `8.3` | `1C` | SCOUT | `36` | `6,793` | **`CH.1 CLEAR (1C GRID BLACKOUT)`** (`+1,600 CR` + M13 `1,000` homing) |
| `8.9` | `2A` | **MUSTAX** | `37` | `2,843` | Scout Pips `3–5/9` (`-1,250`, unlocks `-15%`); **BUY T2 MUSTAX** (`-2,700`); **B2 Breached** |
| `10.7` | `2A` | MUSTAX | `37` | `4,397` | `STAGE 2A CLEAR` (`+1,100 CR` instant line-cross) |
| `13.6` | `2B` | MUSTAX | `37` | `8,552` | `STAGE 2B CLEAR` (`+1,400 CR`) |
| `14.2` | `2C` | MUSTAX | `92` | `1,352` | `KINETIC PULSE` (`-900`), `MoreCr Lv.1` (`-500`), `Reactor Lv.1` (`-1,500`), `DZ#1` (`-800`), Mustax Pips `1–5/10` (`-3,500`, `-15%`) |
| `16.3` | `2C` | MUSTAX | `92` | `5,294` | `STAGE 2C CLEAR` (`+1,800 CR`); `16.9m`: `MoreCr Lv.2` (`-1,000`) |
| `22.1` | `2D` | MUSTAX | `92` | `10,235` | **BOSS 1: `VALKYRIE-07` DEFEATED** (`+3,400` bounty `+1,300` shower) |
| `22.7` | `3A` | **HORNET** | `75` | `2,135` | **BUY T3 HORNET** (`-8,100`, saved `1,400`); **B3 Breached** (`PWR 75 > 52`) |
| `24.7` | `3A` | HORNET | `75` | `4,465` | `STAGE 3A CLEAR` (`+1,600 CR`) |
| `27.7` | `3B` | HORNET | `75` | `9,436` | `STAGE 3B CLEAR` (`+2,200 CR`) |
| `28.3` | `3C` | HORNET | `114` | `1,286` | `PRECISION LANCE` (`-1,600`), `Reactor Lv.2` (`-3,800`), Hornet Pips `1–3/11` (`-2,750`) |
| `30.8` | `3C` | HORNET | `114` | `6,689` | `STAGE 3C CLEAR` (`+2,800 CR`); `31.4m`: Hornet Pips `4–6/11` (`-4,450`, `-15%`, `PWR 138`) |
| `33.8` | `3D` | HORNET | `138` | `9,540` | **BOSS 2: `PROJECT ICARUS` DEFEATED** (`+5,200` bounty `+1,775` shower) |
| **`54.4`** | `4A` | **TALONATOR** | `120` | `2,129` | **[20.6m DROUGHT]** **BUY T4 TALONATOR** (`-17,000`, saved `3,000`); **B4 Breached** (`PWR 120 > 82`) |
| `57.2` | `4A` | TALONATOR | `130` | `235` | Unlock `GRAVITY WELL` (`-2,800`); `59.2m`: `4A CLEAR` (`+2,800`); `62.2m`: `4B CLEAR` (`+3,400`) |
| `62.8` | `4C` | TALONATOR | `162` | `1,022` | `DZ#2` (`-2,800`), Talonator Pips `1–4/11` (`-6,850`) |
| `65.5` | `4C` | TALONATOR | `162` | `10,051` | `STAGE 4C CLEAR` (`+4,200 CR`); `66.1m`: Talonator Pips `5–6/11` (`-4,750`, `-15%`, `PWR 178`) |
| `68.9` | `4D` | TALONATOR | `178` | `16,002` | **BOSS 3: `NIGHTSHADE-9` DEFEATED** (`+7,800` bounty `+2,310` shower) |
| `69.5` | `5A` | TALONATOR | `183` | `7,802` | `Reactor Lv.3` (`-8,200`); `72.4m`: `STAGE 5A CLEAR` (`+5,200`, bank `14,940`) |
| **`103.0`** | `5B` | **XENOCLAW** | `169` | `672` | **[33.5m DROUGHT]** **BUY T5 XENOCLAW** (`-32,300`, saved `5,700`); **B5 Breached** (`PWR 169 > 116`) |
| `109.3` | `5B` | XENOCLAW | `169` | `10,810` | `STAGE 5B CLEAR` (`+5,500`); `112.8m`: `STAGE 5C CLEAR` (`+6,200`, bank `20,509`) |
| `113.4` | `5D` | XENOCLAW | `219` | `109` | `MICRO-SWARM` (`-4,800`), Xenoclaw Pips `1–5/12` (`-15,600`) |
| `115.9` | `5D` | XENOCLAW | `219` | `9,350` | `CH.5 CLEAR (5D HALE)` (`+7,500`); `116.5m`: Xenoclaw Pip `6/12` (`-4,050`, `-15%`, `PWR 227`) |
| `118.6` | `6A` | XENOCLAW | `227` | `12,332` | `STAGE 6A CLEAR` (`+5,500`); `121.1m`: `6B CLEAR` (`+6,500`); `121.7m`: `DZ#3` (`-8,000`) |
| **`124.9`** | `6C` | XENOCLAW | `227` | `33,892` | **BOSS 4: `ARCHON-ZERO` DEFEATED** (`+16,500` bounty `+3,320` shower) → **CH.6 COMPLETE (`2.08 h`)** |
| `125.5` | `APEX-1` | XENOCLAW | `232` | `17,392` | `Reactor Lv.4` (`-16,500`); `143.7m`: `APEX-1` (`+3,000`); `157.5m`: `APEX-2` (`+4,200`, bank `67,784`) |
| `158.1` | `APEX-3` | **SOLARIS-0** | `228` | `11,816` | **BUY T6 SOLARIS-0** (`-74,800`, saved `13,200`); `163.2m`: `SINGULARITY BEAM` (`-9,500`) |
| `170.1–209.6` | `APEX-3..5` | SOLARIS-0 | `246→334` | `11,372` | Solaris Pips `1–12/12` (`-120,200`) + `APEX-3/4/5` (`176.4 / 190.2 / 209.0m`) → **100% Complete (`3.48 h`)** |

*(Casual & Efficient profiles follow the exact same purchase arc shifted by `~1.30×` / `~0.81×` — full minute-by-minute tables emitted cleanly by `python scratch/reborn/design/REVISION_V9/sim_progression_v9.py`.)*

---

## 3. Income Share & Strategy ROI Showdown

### 3.1 Chapter-by-Chapter Income Share (Typical `smart_upgrader`)

| Segment | Ambient / Missions / Relics | Dale (`tx=231`) | Story Bounties | Combat + Bosses | Total (CR) | **Ambient/Traffic %** | **Story + Combat %** |
|---|---:|---:|---:|---:|---:|---:|---:|
| **Ch.1** | `3,404` | `926` | `2,850` | `513` | `7,693` | `56.3%` | `43.7%` |
| **Ch.2** | `4,457` | `0` | `7,700` | `3,435` | `15,592` | `28.6%` | `71.4%` |
| **Ch.3** | `8,047` | `0` | `11,800` | `10,297` | `30,144` | `26.7%` | `73.3%` |
| **Ch.4** | `6,669` | `0` | `18,200` | `6,854` | `31,723` | `21.0%` | `79.0%` |
| **Ch.5** | `12,547` | `0` | `24,400` | `17,951` | `54,898` | `22.9%` | `77.1%` |
| **Ch.6** | `1,378` | `0` | `28,500` | `6,714` | `36,592` | **`3.8%`** | **`96.2%`** |
| **Ch.1–6 Total** | **`36,502`** | **`926`** | **`93,450` (`52.9%`)** | **`45,764` (`25.9%`)** | **`176,642`** | **`21.2%`** | **`78.8%`** |
| **Apex I–V** | `15,979` | `0` | `31,300` | `152,951` | `200,230` | `8.0%` | `92.0%` |

### 3.2 Upgrade ROI Head-to-Head Showdown (Typical Player — All 5 Strategies)

| Strategy | Ch.6 Clear | Solaris-0 | Apex V | Wipes | Drought (Ch.1–6) | Archon CP | End Bank (CR) | Verdict vs `smart_upgrader` |
|---|---:|---:|---:|---:|---:|---:|---:|---|
| `smart_upgrader` (50% pips / `-15%`) | `124.9m (2.08h)` | `158.1m` | `209.0m` | `6` | `33.5m` | `554` | `11,372` | Baseline |
| `maxer_28` (100% pips / `-28%`) | `176.1m (2.94h)` | `216.2m` | `255.1m` | `5` | `40.0m` | `621` | `10,500` | `+51.2m` slower (over-invests) |
| **`hoarder_legal`** (0–2 min pips) | **`111.5m (1.86h)`** | **`125.9m`** | **`190.6m`** | `7` | `23.7m` | `367` | **`131,491`** | **Beats Upgrader by `-13.4m` (`-32.2m` Solaris)!** |
| **`smash3x_rusher`** (Scout→Talonator) | **`105.1m (1.75h)`** | **`105.7m`** | **`189.1m`** | `11` | `30.3m` | `316` | **`194,589`** | **Skips T2/T3/T5; buys Solaris 36s after Ch.6!** |
| **`dale_exploiter`** (`tx=231` 35s loop) | **`87.6m (1.46h)`** | **`120.8m`** | **`171.6m`** | `6` | `10.5m` | `554` | `12,538` | **Collapses entire game via `2,546 CR/min` farm!** |

---

## 4. Ranked Findings (`5 P0` · `6 P1` · `3 P2` = 14 Findings)

### P0 — Critical Pacing, ROI & Progression Breaks

#### `[P0-1]` Campaign Duration Collapses to `1.68–2.70h` (Target `3–5h`) With a `33.8m` Ch.1–3 Sprint & `9.0m` Ch.6 Blink
- **Evidence:** v8 stacked **6 simultaneous buffs** without re-balancing total budget: `BASE_SHIP_COSTS` slashed `-30%..-54%` (`ShipBridge.java:67`), `buildUpgradeCosts` slashed `-17%..-48%` (`L317-350`), `STAGE_BOUNTIES` boosted to **`93,450 CR`** (`CampaignManager.java:132-139`), `ShipStats.cCrystalLevels` left at `{65..100}` (`ShipStats.java:5`), military kills adding `+45/+55/+65 CR` (`CampaignManager.java:3025-3052`), and `BOSS_HOMING_BLUE_CRYSTALS` (`4/5/6/8` Blue = `5,750 CR` base, `RebornBosses.java:297`). In `sim_progression_v9.py`, Typical clears Ch.1–3 in **`33.8m`**, Ch.6 in **`9.0m`**, and the full campaign in **`2.08h`** (Efficient **`1.68h`**, Casual **`2.70h`**).
- **Impact:** Players blow past Scout, Mustax, and Hornet before learning their kits, and the climax Chapter 6 finishes in a single 9-minute run instead of delivering a 3–5 hour arc.
- **Proposed Fix:** Trim `STAGE_BOUNTIES` back from `93,450 CR` to `~45,000–55,000 CR` (keeping bounties `~22–28%` of Ch.1–6 income), slightly raise T2–T5 hull costs (`4,200 / 12,500 / 26,000 / 52,000`) while raising mid-campaign stage goals/encounters so Ch.1–3 spans `~1.5–1.8h` and Ch.1–6 lands squarely at **`3.5–4.5h` Typical** (`3.0–5.2h` Efficient–Casual).

#### `[P0-2]` Upgrade ROI Inverted Again: Hoarding (`1.86h`) & `SMASH-3X` Skipping (`1.75h`) Outperform Upgrading (`2.08h`)
- **Evidence:** (1) In v8, `-15%` Trade-In is strictly net-negative on every tier (`ShipBridge.java:67,317-350`: Scout 50% costs `1,750` saving `500` [`+1,250` net]; Mustax `3,500` saving `1,400` [`+2,100`]; Hornet `7,200` saving `3,000` [`+4,200`]; Talonator `11,600` saving `5,700` [`+5,900`]; Xenoclaw `19,650` saving `13,200` [`+6,450`]). (2) Fleet Mastery `+2%/pip` (`ShipBridge.java:2383`) is bypassed by all direct bounties (`CampaignManager.java:3051, 3711`, `53%+` of income). (3) Cross-lens proof from Lens 3 (`#311`): **`CampaignManager.getSectorDamageScaleForPlayer()` (`L748-781`) has ZERO callers (100% dead code!)**, so under-upgraded hoarders take `1.00×` instead of `1.35×–1.50×`, AND Magnet Lv.3+ `+35%` Crater Slam boss bonus is dropped as `0 HP` by `fpHitIFrames` (`RebornBosses.java:3716-3721`). Thus `hoarder_legal` clears Ch.6 **`13.4m` faster** and `SOLARIS-0` **`32.2m` faster** with `+120,119 CR` surplus!
- **Impact:** Directly re-breaks the user's core complaint (*"why invest in Ship N when I can just save for Ship N+1?"*).
- **Proposed Fix:** (1) Wire `getSectorDamageScaleForPlayer()` into `ObjPlayer.inflictDamage()` & fix Crater Slam `fpHitIFrames` bypass (`#311`); (2) Raise Trade-In rebates to `-22%` (at `>=50%`) / `-40%` (at `100%`) OR make Fleet Mastery apply to military bonuses + boss showers + mission payouts; (3) Re-enable genuine Power Overlap where a 50%-upgraded Ship N clears faster & safer than stock Ship N+1.

#### `[P0-3]` `SMASH 3X` (`canOverloadBarrier`) + Non-Sequential Ship Purchase Lets Players Skip Mustax, Hornet & Xenoclaw Entirely
- **Evidence:** `CampaignManager.canOverloadBarrier()` (`L1096`) checks `tier >= (BARRIER_REQ_TIER[i] - 1) || pwr >= (BARRIER_REQ_PWR[i] - 28)` and permanently unlocks both barrier AND Drop Zone (`breachedBarrierMask`, `L841-853, 2460`). Meanwhile `ScreenUpgrades.java:782-791` & `ShipBridge.java:960-974` enforce zero sequential purchase order for T2–T5. Result (`sim_progression_v9.py` `smash3x_rusher`): Scout (`+2 pips = 500 CR`) smashes B1–B3, skips Mustax & Hornet, buys Talonator (`20,000`) + 2 Mag pips (`3,000`, `Effective Lift Tier 5` at `ShipBridge.java:2507-2515` for Stage 5C Kin!), smashes B4–B5, skips Xenoclaw, beats Archon at **`105.1m`**, and buys `SOLARIS-0` **36 seconds later (`105.7m`)**! *(Also causes a hard softlock if Talonator enters B5 with `<2` Mag pips — see Lens 5 `[P0-01]`.)*
- **Impact:** Three of the six handcrafted ships (`Mustax`, `Hornet`, `Xenoclaw`) become mathematically optimal to skip, destroying both progression feel and the Hangar economy.
- **Proposed Fix:** Change `canOverloadBarrier()` from `||` to **`&&`** requiring `tier >= BARRIER_REQ_TIER[i]` (so `SMASH 3X` is a skill bypass for **PWR shortage on the right chassis tier**, never a chassis-tier skip!), and require owning `shipUnlocked[s - 1]` to unlock Ship `s` (or gate `B2..B5` strictly on `tier >= reqTier`).

#### `[P0-4]` Two Massive Mid/Late-Game Purchase Droughts (`20.6m` for T4 Talonator & `33.5m` for T5 Xenoclaw — `3.4×` Over Target!)
- **Evidence:** In `sim_progression_v9.py` (`smart_upgrader`), Ch.1–3 flows rapidly (`<= 7m` gaps), then slams into two dead walls: **`33.8m→54.4m` (`20.6m` Typical / `23.4m` Casual)** saving `17,000 CR` for Talonator after Icarus, and **`69.5m→103.0m` (`33.5m` Typical / `37.5m` Casual)** saving `32,300 CR` for Xenoclaw after Nightshade. Root cause: (a) ship costs double steeply (`8.1k → 17k → 32.3k`) while `CampaignManager.java:2303-2324` restricts boss rematches strictly to post-Ch.6 (`chapter >= CH_COMPLETE_MASTERY`), leaving ZERO repeatable high-payout combat goals between chapters!
- **Impact:** Players experience a whiplash: instant unlocks for 30 minutes, followed by 20–37 minutes of repetitive Sector IV/V grinding with zero intermediate milestones.
- **Proposed Fix:** Unlock **optional Boss Rematches immediately after each chapter boss is defeated** (paying `REMATCH_BOUNTIES` once per run for fun skill-based crystal bursts!), smooth ship sticker steps, and introduce 1–2 mid-tier Hangar micro-milestones (e.g., affordable Reactor Core Lv.1–3 or optional cave Relic caches from Lens 2) so max drought stays **`<= 8–10 min`**.

#### `[P0-5]` Radio Dale & Shack (`tx = 231`, 6s East of Spawn) Is a `900–1,485 CR / 35s` Infinite Farm Loophole
- **Evidence:** `RebornNpcWorld.java:290` resets `shackState = SHACK_INTACT` and `daleState = DALE_GROUND` on every new run (`tx = 231`, 16 tiles east of spawn `tx = 215`). Wrecking the shack spawns `1 Blue + 3 Green = +400 CR` homing (`L698`), and abducting Dale spawns `5 Green = +250 CR` homing + `grantSideQuestCrystals(250)` direct (`L1029-1030`) = **`900 CR` on Run #1 → `1,485 CR` at `+90%` Fleet+Jammer**. Exiting via `Pause → End Game` banks all crystals (`CampaignBridge.java:127-161`). Yield: **`1,543–2,546 CR/min`** at zero threat, collapsing full `smart_upgrader` Ch.1–6 to **`87.6m (1.46h)`** (`dale_exploiter`).
- **Impact:** Trivially short-circuits the entire economy on Run #1 (unlocking Mustax in 3 minutes of zero-combat menu looping) and passively floods normal players passing east out of Pastures.
- **Proposed Fix:** Make the big payout (`+400` Shack + `+500` Dale) **one-time per save** gated on `SIDE_BIT_SHACK_WRECKED` / `SIDE_BIT_DALE_ABDUCTED` (`CampaignManager.java:272-274`), and downgrade repeat runs to `1x Green (+50 CR)` Shack + `1x Blue (+250 CR)` Dale + the `15s` Pirate Overdrive buff (capped once per 10 min or reduced `300 CR` total).

---

### P1 — High-Impact Economy & Gating Flaws

#### `[P1-6]` Double-Counted Fleet PWR (`+8 PWR/pip`) vs Slashed `BARRIER_REQ_PWR` Auto-Trivializes B2–B5 on Fresh Stock Ships
- **Evidence:** `ShipBridge.getShipPowerRating()` (`L2481-2491`) adds `shipPips * 5 + totalFleetPips * 3` — counting the active ship's own pips TWICE (`+8 PWR/pip`), while v8 slashed `BARRIER_REQ_PWR` from `{24,35,75,125,200}` to `{18,30,52,82,116}` (`CampaignManager.java:86`) and `getSectorRecPwr` to `{10,18,40,66,96,124}` (`L1197-1214`) without rescaling `BASE_SHIP_PWR {10,22,40,62,88,124}`. Consequently, every newly bought stock ship (`0` local pips) already clears its barrier AND sector Rec PWR: Mustax stock `37 > B2 30`; Hornet stock `75 > B3 52` & `> Sec IV 66`; Talonator stock `120 > B4 82` & `> Sec V 96`; Xenoclaw stock `169 > B5 116` & `> Sec VI 124`!
- **Impact:** PWR gates cease to exist after Minute 8, the `DANGER: REC PWR` loop never engages for normal upgraders, and Power Overlap (`Upgraded Ship N > Stock Ship N+1`) collapses in PWR terms for T4→T5.
- **Proposed Fix:** Count only *other* ships' pips in Fleet PWR (`(totalFleetPips - shipPips) * 2` + `shipPips * 5`) so active pips aren't double-counted, and re-align `BARRIER_REQ_PWR` & `getSectorRecPwr` cleanly to the resulting curve so every chapter requires ~2–4 upgrades on the active ship.

#### `[P1-7]` `More Crystals` (`57,000 CR`) & `Reactor Core` (`30,000 CR`) Forgotten at v5 Prices — `More Crystals Lv.5–8` Takes `13h–98.8h` to Break Even!
- **Evidence:** `ShipBridge.buildPowerupCosts()` (`L284-290`) still charges v5 prices (`MoreCrystals: {500,1000,1800,3200,5500,9000,14000,22000} = 57,000 CR`; `ReactorCore: {1500,3800,8200,16500} = 30,000 CR`), whereas `ShipStats.cCrystalLevels` (`ShipStats.java:5`) is vanilla `{65,70,75,80,85,90,94,97,100}` (only `1.538×` max on spawner drops ONLY). Exact break-even at `120` spawner CR/min (`sim_progression_v9.py` Audit B): Lv.4 `7.1h`, Lv.5 `13.0h`, Lv.6 `28.1h`, Lv.7 `60.9h`, **Lv.8 `98.8h` (`711,333` spawner CR needed!)**. Meanwhile `Reactor Lv.4` (`16,500 CR`) costs more than Hornet (`9,500`)!
- **Impact:** Uninformed players waste tens of thousands of crystals on a literal negative-ROI trap (`MoreCrystals Lv.4+`) and skip Reactor Core until post-campaign.
- **Proposed Fix:** Re-scale `MoreCrystals` to `{400, 800, 1400, 2200, 3400, 5000, 7200, 10000}` (`30,400 CR`) AND have it scale crystal *tier upgrade chance* or apply `+4%/lv` to all pickups; re-scale `ReactorCore` to `{1000, 2400, 5200, 9800}` (`18,400 CR`) so Lv.1–4 slot naturally into Ch.2–5!

#### `[P1-8]` Story Bounties (`52.9%` of Ch.1–6 Income) & Military Bonuses Bypass Fleet Mastery (`+80%`) + Pirate Jammer (`+10%`), and `+65 CR` Fighter Jet Is Effectively Dead
- **Evidence:** `CampaignManager.grantCrystals()` (`L3711`) and `onMilitaryThreatDestroyed()` (`L3051`) add straight to `FrontEnd.totalCrystals` and `runDirectBountyCrystals`, while `CampaignBridge.applyGameOverCrystalMasteryBonus()` (`L308-316`) & `onEndGame()` (`L155-161`) apply `getEffectiveCrystalBonusPct()` (`+2%/pip` up to `+80%` + `+10%` Jammer) ONLY to `gos.bonusTotal` (physical pickups + aliens). Over Ch.1–6 (`176,642 CR` total), `93,450 CR` (`52.9%`) is Story Bounties and `~18,000+ CR` is direct military bonuses — leaving `<38%` of income affected by Fleet Mastery! Furthermore, Lens 3 (`#315` `[P0-01]`) proves `ObjFighterJet` (`enableCollision=false`, `ObjFighterJet.java:25`) is untargetable/immortal across all 6 ships, making the advertised `+65 CR` jet combat bonus (`CampaignManager.java:3028-3030`) unearnable in practice.
- **Impact:** Slashes Fleet Mastery's real crystal ROI by more than half (directly causing `[P0-2]` hoarding victory) and makes `+45/+55/+65 CR` military kill bonuses stagnate late-game.
- **Proposed Fix:** Scale `onMilitaryThreatDestroyed()` bonuses (`+45/+55/+65`) by `100 + getEffectiveCrystalBonusPct()` (rewarding upgraded ships for aggressive combat!) and convert 25–30% of trimmed stage bounties into physical auto-homing crystal bursts so Fleet Mastery visibly multiplies active play.

#### `[P1-9]` Moving Road Traffic (`ObjMovingCar`) Drops Literally `0.0 CR` in Vanilla (`crystalSpawnTable[31/32] = [0,0,0,0]`)
- **Evidence:** `ObjMovingCar.java:654-659` calls `Spawner.checkSpawnRandomCrystal(fpPos, 31/32)` (`eCrystalSpawnRoadCar` / `eCrystalSpawnRoadArmyCar`), whose rows in `SpawnerManager.java:363` are both **`{0, 0, 0, 0}`**. All ambient Sector I crystal income actually comes from parked cars (`9.1 CR`), farm buildings (`45.5 CR`), civilians/animals (`2.9–11.7 CR`), and vanilla missions (`250–1,000 CR`).
- **Impact:** Players smashing highway traffic in Pastures/Canyon get zero crystals without understanding why — creating perceived "empty stretches" and dry runs in Ch.1–2.
- **Proposed Fix:** Patch `SpawnerManager.crystalSpawnTable[31]` (`RoadCar`) to `{50, 8, 0, 0}` (`9.0 CR` @ 100%, `5.9 CR` @ 65%) and `[32]` (`RoadArmyCar`) to `{40, 25, 4, 0}` (`26.5 CR` @ 100%) so highway chaos feels rewarding while still staying well below military Helis/Tanks/Jets (`85–232 CR`).

#### `[P1-10]` Dead, Write-Only & Contradictory Economy/PWR Tables Across `CampaignManager.java`
- **Evidence:** Four concrete code desyncs verified directly in v8:
  1. `CHAPTER_BOUNTIES` (`CampaignManager.java:142-144`, sum `42,000`) is **100% dead code** (zero readers; climaxes pay `STAGE_BOUNTIES`).
  2. `bountyClaimedMask` (`L407`, written at `L3489..3638`) is **write-only dead state** (never read; `stageBountyClaimedMask` gates payouts).
  3. `STAGE_REQ_PWR` (`L213-221`, peaks `166` in `6C` / `180` in `Apex`) is **100% unused** while live `getSectorRecPwr()` (`L1197-1214`) stays stuck at **`96`** on Area 51 Surface throughout ALL of Ch.6 (`6A–6C`, Archon-Zero)!
  4. `MAP_DROP_ZONE_REQ_PWR = {0, 18, 44, 78, 112}` (`L160-162`) contradicts `BARRIER_REQ_PWR = {18, 30, 52, 82, 116}` (`L86`): DZ2 (`44 > 30`) locks out legal Mustax players, while DZ3 (`78 < 82`) & DZ4 (`112 < 116`) let players buy a Drop Zone and get Frame-1 barrier-teleported on spawn (Lens 5 `[P0-02]`)!
- **Impact:** Confusing HUD messaging, silent balance-edit traps for future patches, and broken Drop-Zone purchases.
- **Proposed Fix:** Delete dead `CHAPTER_BOUNTIES` and `STAGE_REQ_PWR` (or derive Ch.6 Rec PWR from `stageIndex`), align `MAP_DROP_ZONE_REQ_PWR` 1:1 to `{0, 18, 30, 82, 116}`, and keep one canonical source of truth.

#### `[P1-11]` Instant Zero-Combat Stage Clear Bounties on `2A / 3A / 4A` (`5,500 CR` for Crossing a Line)
- **Evidence:** `CampaignManager.onBarrierLegallyBreached()` (`L2485-2491`) immediately completes `STAGE_2A` (`+1,100 CR`), `STAGE_3A` (`+1,600 CR`), and `STAGE_4A` (`+2,800 CR`) the frame the player crosses `B2/B3/B4` (or finishes 3rd overload throw), awarding **`5,500 CR`** for zero sector combat — unlike `1B` (4 kills) and `5B` (8 kills).
- **Impact:** Inflates free bounty surges right after buying T2/T3/T4 and makes 3 of the 22 stages feel like empty door-triggers rather than real beachhead battles.
- **Proposed Fix:** Require clearing 3–4 gatehouse defenders right beyond `B2/B3/B4` (matching `1B`/`5B`) to complete `2A/3A/4A`, OR cut breach-only bounties by 50% and move the crystals into `2B/3B/4B` combat objectives.

---

### P2 — Polish, Endgame & Telemetry Refinements

#### `[P2-12]` Tactical Module `AMMO_COSTS` (`350–950 CR`) Is Effectively a `0 CR` Sink
- **Evidence:** Every run grants `1` free charge (`RebornShipSystems.java:248`), every `3` claw hits grants `+1` free charge up to `3` banked (`L249-250`), unlocking a module grants `4–5` starter rounds (`ShipBridge.java:117`), and every boss kill grants `+1` stored charge (`RebornShipSystems.java:1463`). In `sim_progression_v9.py`, Typical spends only `3,600 CR` on ammo over 3.5h (`0.9%` of total spend; hoarders spend `0 CR`).
- **Impact:** Great for fun Ult usage, but Hangar ammo packs feel vestigial and `AMMO_COSTS` were also skipped during v8's price cut.
- **Proposed Fix:** Keep free Capacitor gameplay (players love using Ults!), cut `AMMO_COSTS` by ~30% (`250..650 CR`) for consistency, and display `"CAPACITOR: FREE CHARGE EVERY 3 CLAW HITS"` in the Hangar weapon row so players understand ammo packs are optional boss-rush reserves.

#### `[P2-13]` Post-Ch.6 `SOLARIS-0` (`74,800 CR` + `129,700 CR` Maxing) Creates Four `13–31m` Apex Droughts
- **Evidence:** In `sim_progression_v9.py`, post-Ch.6 Typical hits 4 droughts `> 10m`: `18.2m` (`APEX-1`), `13.8m` (`APEX-2`), `13.2m` (`APEX-4`), `18.8m` (`APEX-5`) — and Casual hits `20–31m` droughts waiting for `SOLARIS-0` (`74,800 CR`) and its `11,000–15,500 CR` late pips (`ShipBridge.java:346-349`).
- **Impact:** Once Ch.6 ends, players must run 2 full Apex tiers on Xenoclaw (`~33m` Typical / `~51m` Casual) before flying the headline reward ship `SOLARIS-0`.
- **Proposed Fix:** Lower `SOLARIS-0` sticker cost slightly (`88,000 → 68,000 CR`, `-15%` = `57,800 CR` / `-28%` = `48,950 CR`) so defeating Archon-Zero (`+16.5k` + shower) + clearing `APEX-1` puts `SOLARIS-0` in the player's hands within `~12–15 min`, letting players actually *use* `SOLARIS-0` across Apex II–V!

#### `[P2-14]` `onMilitaryThreatDestroyed()` Flushes Atomic Disk Saves Every `1.5s` in Combat & `onEndGame()` Hides Direct Bounties
- **Evidence:** `CampaignManager.java:3061-3067` calls `PlatformBridge.saveOptionsAtomic()` every `1,500 ms` during heavy military kills (up to `40` atomic temp-file writes/min in Area 51). Meanwhile `CampaignBridge.onEndGame()` (`L127-177`) banks pickups quietly without surfacing `runDirectBountyCrystals` (`stage + military + boss`), unlike `GameOverScreen`.
- **Impact:** Unnecessary flash I/O churn during intense firefights and minor player confusion when voluntarily exiting via Pause → End Game after earning direct combat bounties.
- **Proposed Fix:** Widen combat-kill save debounce from `1,500 ms` → `6,000 ms` (still flushed immediately on stage/boss/GameOver/Pause!), and append `+XXX CR BANKED` toast on voluntary Pause → End Game.

---

## 5. Recommended v9 Re-Tuning Target Envelope (Cohesive Fix)

| Lever | v8 Current | Recommended v9 Target | Expected Outcome |
|---|---|---|---|
| **Campaign Stage Bounties (`22`)** | `93,450 CR` (`52.9%` share) | **`~48,000 CR`** (`~24%` share) | Ends bounty-flood; restores `3.5–4.5h` Ch.1–6 arc |
| **Ships `T2–T6` Base Costs** | `3.2k / 9.5k / 20k / 38k / 88k` | **`4.2k / 12.5k / 26k / 48k / 68k`** | Smooth steps (kills `33.5m` T5 wall; earlier Solaris-0!) |
| **Trade-In Discount (`50%` / `100%`)** | `-15%` / `-28%` (net negative) | **`-22%` / `-40%`** + Fleet scales military `+45/55/65` | Upgrading Ship N strictly beats hoarding again! |
| **Powerups (`MoreCr` / `Reactor`)** | `57,000` / `30,000` (v5 prices) | **`30,400` / `18,400`** | Positive ROI; Reactor Lv.1–4 fills mid-game droughts |
| **Barrier `SMASH 3X` & Ship Unlock** | `tier >= req-1 \|\| pwr >= req-28`; non-seq buy | **`tier >= req && pwr >= req-20`**; sequential T2–T5 | Keeps skill bypass for PWR without skipping whole ships |
| **Boss Rematches & Radio Dale** | Rematch post-Ch.6 only; Dale `900–1485/run` | **Rematches open per-chapter**; Dale 1st-clear `900`, repeat `300` | Kills `20–33m` T4/T5 droughts & kills `2,546 CR/min` exploit |
| **Soft-Gate DR & Crater Slam Fix** | Dead `getSectorDamageScaleForPlayer`; Crater `0 HP` | Hook live into `ObjPlayer` + fix `fpHitIFrames` (`#311`) | Restores real survivability & combat ROI for upgrades |
