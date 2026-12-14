# GRABATRON: REBORN v9 — MASTER CONTENT, NARRATIVE & ECONOMY SPECIFICATION

> **Status:** Track B Master Design Specification (Doc + Sim Only — **ZERO `.java` edits** until Step 3 Planning Review!)
> **Owners:** `@narrative-director` (Canonical Lore Restoration, 12 Side Ops, 4 Underground Secrets, 6 Relics, 5 Ch.2–6 Story Twists, Rematch Scripts & ASCII Validation) + `@economy-combat-designer` (Engine-Verified Mechanics, `level1.bin` Audits, Combat/Relic Balance & Final Spec Merge) + `@balance-architect` (`sim_progression_v9b.py` Tuning & 6-Gate Economic Verification)
> **Downstream Step 3 Consumers:** `@ops-engineer` (`RebornOps.java`, `reborn_ops.bin`, `reborn_ops_runstate.bin`), `@campaign-engine-dev` (`CampaignManager.java`, `CampaignHud.java`, `CampaignBridge.java`, `RebornNpcWorld.java`), `@ship-mechanics-dev` (`ShipBridge.java`, `RebornShipSystems.java`), `@boss-ai-dev` (`RebornBosses.java`), `@reborn-integrator` (`PlatformBridge.java`)

---

## 0. DESIGN GOALS & STRICT ENGINE/ASCII CONTRACTS

### 0.1 Revision v9 Pillar Rules (User-Approved `#323`)
1. **Target Campaign Length:** **`3.5 – 4.5 hours` Typical** (`Casual <= 5.5h`, `Efficient >= 2.8h`) achieved strictly through **meaningful content** (12 Side Ops, 4 Metroidvania Underground Secrets, 15 Blueprint Fragments, 6 Relics, 3 Intra-Campaign Boss Rematches, 5 Ch.2–6 Story Twists, and `2A/3A/4A` Gate Skirmishes) — **ZERO empty grind!**
2. **Drought Ceiling:** Max gap without a new reward, unlock, Op, Secret, Rematch, or Story Twist **`<= 10.0 min`**.
3. **Zero New Graphics / Zero Map Edits:** 100% of Ops, Secrets, Relics, Rematches, and Twists use **existing `level1.bin` geometry/entities**, existing `objType`/`objClass`/`subType` hooks, existing 6 portraits (`SPEAKER_VEX..SPEAKER_DALE`), and existing `RebornUiPanel` primitives.
4. **Zero Save Breakage:** `reborn_campaign.bin` format stays 100% untouched. All new v9 Ops/Secrets/Fragments/Relics/Twists live in isolated per-slot **`reborn_ops.bin`** (+ `.bak`) and **`reborn_ops_runstate.bin`** owned by `@ops-engineer` (`#327`).
5. **Wall Breach (`THROW/ULT 3X`) Rule:** Strictly PWR-shortage bypass ONLY (`tier >= BARRIER_REQ_TIER[i] && pwr < BARRIER_REQ_PWR[i]`) — NEVER skips ship tiers.

### 0.2 Strict Universal BitmapFont ASCII Contract
Every single in-game string in this specification (all `line1`, `line2`, `title`, `radar`, `pause`, `toast`, `badge`, `relic_name` values) is strictly validated against Grabatron's universal BitmapFont ASCII charset:

```text
ALLOWED:   [space] ! # $ % & ' ( ) * + , - . / 0-9 : ; < = > ? @ A-Z [ ] _
FORBIDDEN: | " \ ~ ^ ` { } lowercase non-ASCII em-dash curly-quotes Cyrillic
```

- **Comms Dialogue (`CommsDialogUI`):** Max **2 lines x 56 chars** per beat.
- **WorldRadar / Active-Op Pill (`CampaignHud` `[V-02]`):** Max **42 chars**, **NO `[` `]` brackets** (prevents `[ 1B:` -> `[ ]B:` glyph fusion on `320p`), **NO `!` tails**.
- **Pause Dossier Line:** Max **48 chars**.
- **World Toast:** Max **42 chars**.
- **Op Title:** Max **22 chars** | **Secret / Relic / Twist Title:** Max **26 chars**.
- **Anti-Hangarspeak Law:** `ARCHON-ZERO`, `VEX`, `KANE`, `VANCE`, `HALE`, and `DALE` stay **100% in-character** — ZERO ship-tier shop instructions (`"FORGE MUSTAX TIER 2"`, `"COMMISSION TALONATOR T4"`, `"REACH PWR 116"`) inside character dialogue! PWR & Hangar guidance stays strictly in HUD/Hangar UI.

---

## 1. CANONICAL LORE & DIALOGUE RESTORATION (`CampaignManager.java` & `RebornNpcWorld.java`)

Fixes Lens 2 `[L-04]` (Hangarspeak overwriting `ARCHON-ZERO`/`VEX`, missing `CH2_CLEAR_2` and `CH6_BOSS_P2`) and `[L-05]` (orphaned `SPEAKER_DALE = 5` & unannounced `PIRATE JAMMER`).

### 1.1 Exact `CampaignManager.java` Dialogue Replacements & Restorations

Every replacement below drops straight into `CampaignManager.java` (`L2548-2614`, `L2994-3010`, `L3330-3346`, `L3503-3590`):

```yaml
- id: CH1_START_1
  location: CampaignManager.java:2551-2557
  speaker: SPEAKER_VEX
  hold_ms: 5500
  priority: false
  replaces: "Hangarspeak PWR 18 / SMASH WEST WALL 3X"
  line1: UNIT-09, AN UNLOGGED SAM WALL SEALS THE EASTERN CANYON.
  line2: FLY WEST AND SHATTER THE POWER PLANT TO DROP THEIR GRID.

- id: CH1_START_2
  location: CampaignManager.java:2558-2564
  speaker: SPEAKER_KANE
  hold_ms: 5200
  priority: false
  line1: YOU ARE LATE, LITTLE HARVESTER. WE KNEW YOU WERE COMING.
  line2: CROSS MY MISSILE WALL AND WE SCRAP YOUR HULL FOR PARTS.

- id: STAGE_1A_CLEAR
  location: CampaignManager.java:2994-3001
  speaker: SPEAKER_VEX
  hold_ms: 4800
  priority: true
  replaces: "REACH PWR 18 OR SMASH WEST WALL 3X!"
  line1: PASTURE SAMPLE LOGGED. MOVE WEST TO THE HV FENCE LINE.
  line2: BREAK THEIR PERIMETER AND KILL THE POWER PLANT TOWERS.

- id: CH1_CLEAR_1
  location: CampaignManager.java:3496-3502
  speaker: SPEAKER_KANE
  hold_ms: 5000
  priority: true
  line1: DAMN IT, THE GRID IS DARK! SAM BATTERIES ARE OFFLINE!
  line2: LOCK DOWN THE RED CANYON! DO NOT LET IT NEAR BOOM TOWN!

- id: CH1_CLEAR_2
  location: CampaignManager.java:3503-3509
  speaker: SPEAKER_ARCHON
  hold_ms: 5500
  priority: true
  replaces: "...FORGE MUSTAX TIER 2 AND BREACH THE EAST..."
  line1: [STATIC] ...THE FIRST CHAIN SNAPS IN THE WESTERN DUST...
  line2: ...UNIT-09... FLY EAST... THEY LIED ABOUT WHY YOU CAME.

- id: CH2_START
  location: CampaignManager.java:2567-2573
  speaker: SPEAKER_VEX
  hold_ms: 5000
  priority: false
  replaces: "COMMISSION MUSTAX TIER 2 TO PIERCE THE CANYON WALL."
  line1: IGNORE THAT SUB-SURFACE STATIC. IT IS HUMAN NOISE.
  line2: CROSS THE DEAD SAM WALL EAST INTO THE RED CANYON NOW.

- id: CH2_CLEAR_1
  location: CampaignManager.java:3527-3533
  speaker: SPEAKER_VEX
  hold_ms: 5400
  priority: true
  replaces: "...COMMISSION HORNET T3 FOR BOOM TOWN!"
  line1: BLACK-BOX DECRYPTED: VANGUARD FIVE WERE TAKEN ALIVE.
  line2: FIVE OF OUR KIN ARE CAGED DEEP UNDER AREA 51 EAST.

- id: CH2_CLEAR_2
  location: CampaignManager.java:3534 (RESTORED NEW ENQUEUE RIGHT AFTER CH2_CLEAR_1)
  speaker: SPEAKER_ARCHON
  hold_ms: 5200
  priority: true
  line1: ASK YOUR ARCHIVIST WHY FIVE SCOUTS CAME BEFORE YOU...
  line2: AND HOW HUMANS ALREADY HAD CAGES BUILT FOR THEIR KIND.

- id: CH3_START
  location: CampaignManager.java:2576-2582
  speaker: SPEAKER_VEX
  hold_ms: 5000
  priority: false
  replaces: "COMMISSION HORNET TIER 3 TO BREACH THE PHASE-LOCK WALL."
  line1: PAST BOOM TOWN, A RADAR DISH GUIDES THEIR FIGHTER JETS.
  line2: SHATTER THE EASTERN RADAR AT TILE 835 TO CLEAR THE SKY.

- id: CH4_START
  location: CampaignManager.java:2585-2591
  speaker: SPEAKER_ARCHON
  hold_ms: 5500
  priority: false
  replaces: "COMMISSION TALONATOR TIER 4 TO CRUSH AREA 51 ARMOR."
  line1: VANCE OPENED MY CHANNEL. I AM ARCHON-ZERO, FIRST VESSEL.
  line2: VEX KNEW I SLEPT HERE. YOUR FLEET FEARS WHAT I CARRY.

- id: CH4_CLEAR
  location: CampaignManager.java:3584-3590
  speaker: SPEAKER_ARCHON
  hold_ms: 5500
  priority: true
  replaces: "...THEN FORGE XENOCLAW T5 FOR THE VAULT."
  line1: THE CONCLAVE BLADE IS SHATTERED. THE SHAFT LIES OPEN.
  line2: DESCEND BENEATH AREA 51 AND BREAK KANE'S DEEP VAULT.

- id: CH5_START
  location: CampaignManager.java:2594-2600
  speaker: SPEAKER_ARCHON
  hold_ms: 5200
  priority: false
  replaces: "BREAK THE OUTER SHAFT, THEN FORGE XENOCLAW TIER 5."
  line1: DIVE DOWN THE AREA 51 SHAFT INTO THE DEEP BUNKER.
  line2: FREE YOUR FIVE CAGED KIN TO SNAP KANE'S NEURAL DAMPERS.

- id: STAGE_5A_CLEAR
  location: CampaignManager.java:3002-3009
  speaker: SPEAKER_ARCHON
  hold_ms: 5000
  priority: true
  replaces: "NOW COMMISSION XENOCLAW T5. REACH PWR 116..."
  line1: THE OUTER GARRISON FALLS. MY CRADLE CALLS FROM BELOW.
  line2: DROP DOWN THE WEST OR EAST SHAFT INTO KANE'S DEEP VAULT.

- id: CH6_START
  location: CampaignManager.java:2603-2609
  speaker: SPEAKER_ARCHON
  hold_ms: 5200
  priority: false
  line1: ASCEND FROM THE BUNKER INTO THE OPEN DESERT SKY.
  line2: FORTY YEARS IN STONE HAVE ENDED. MEET ME IN THE LIGHT.

- id: CH6_BOSS_P2_VEX
  location: CampaignManager.java:3330 (RESTORED AT ARCHON PHASE 2, HP <= 65%)
  speaker: SPEAKER_VEX
  hold_ms: 4800
  priority: true
  line1: SURRENDER THE PRECURSOR CORE NOW, ROGUE SCOUT!
  line2: IF ITS OVERRIDE FIRES, THE ENTIRE ARMADA TETHER BREAKS!

- id: CH6_BOSS_P2_ARCHON
  location: CampaignManager.java:3331 (QUEUED RIGHT AFTER CH6_BOSS_P2_VEX)
  speaker: SPEAKER_ARCHON
  hold_ms: 4600
  priority: true
  line1: HEAR YOUR MASTER BEG, UNIT-09. BREAK MY SOLAR PHALANX!
  line2: RIP MY ORBITING SHARDS AND HURL THEM INTO MY CORE!
```

### 1.2 Radio Dale 51.9 FM Restoration (`SPEAKER_DALE = 5`)
Fixes `SPEAKER_DALE` having `0` callers, `getSideQuestDossierLine()` having `0` callers, and `onRadioShackWrecked()`/`onRadioDaleAbducted()` discarding `justCompleted`:

```yaml
- id: DALE_DISCOVER
  speaker: SPEAKER_DALE
  portrait: portrait_dale
  trigger: First time player enters within 28m of PARANOIA RADIO SHACK (tx=231) on save (persisted via SIDE_BIT_DISCOVERED or once per fresh run until quest complete)
  hold_ms: 5200
  priority: false
  line1: LIVE ON 51.9 FM! I KNEW IT! SAUCER OVER THE SHEEP FIELD!
  line2: SUCK ON THAT, DIRECTOR KANE! BEAM ME UP, SPACE PAL!

- id: DALE_PIRATE_JAMMER_UNLOCK
  speaker: SPEAKER_DALE
  portrait: portrait_dale
  trigger: First time onRadioShackWrecked() OR onRadioDaleAbducted() returns justCompleted == true (1x per save!)
  hold_ms: 5600
  priority: true
  line1: BROADCASTING LIVE FROM YOUR HULL! KANE'S AA GRID FRIED!
  line2: PIRATE JAMMER ONLINE: -18% MISSILE TURN AND +10% LOOT!
  world_toast: PIRATE JAMMER UNLOCKED: -18% AA / +10% CR
  toast_color: 0xFF39FF88
```

- **UI Restoration (`CampaignHud.java`):**
  - Render 1 compact phosphor-lime (`0xFF39FF88`) diamond pip on the WorldRadar strip at `tx = 231` (pulsing before `SIGNAL BREAKER` complete; subtle steady dot while Dale is available this run).
  - Restore `CampaignManager.getSideQuestDossierLine()` in the Pause Story Dossier footer (right above the 6-pip Clue bar, `0px` overlap).

---

## 2. THE 12 SIDE OPS (`RebornOps.java` — 2 PER CHAPTER, CH.1–6)

All 12 Side Ops are **100% `level1.bin` entity-verified** (`#344`, `#345`, `#346`), use **zero new graphics**, require **zero invasive changes to vanilla claw grab physics** (`#343`), cover **ALL 8 non-farm quest archetypes** (limiting pure combat hunting strictly to **ONLY `1 / 12`** `<= 4`!), weave **3 genuine in-Op story twists** into *Protocol Eclipse*, and guarantee **zero softlocks** via explicit fail/soft-reset rules!

### 2.1 Ops Lifecycle, Zero-Hack Engine Hooks & Archetype Coverage (`RebornOps.java`)
- **Sequential Auto-Activation per Chapter:** Entering Chapter `C` unlocks `OP_C_1`; clearing `OP_C_1` (or entering its sector while `OP_C_1` is cleared) unlocks `OP_C_2`. Earlier unfinished Ops remain completable in any later chapter (zero missable Ops, Fragments, or Relics!).
- **Single Active Op Display & Generalized World Beacons (Zero New Graphics!):**
  - `RebornOps.getRadarOpLine()` renders ONE compact single-line Op pill above the WorldRadar ONLY when `!CommsDialogUI.isActive() && !RebornBosses.isBossActive()` (`#327`).
  - `CampaignHud` reuses the exact additive light-pillar, ground drop-ring, and directional target chevron primitives already built for Stage `6B` Sky Beacons (`RebornOps.getBeaconCount()`, `getBeaconTileX(i)`, `getBeaconTileY(i)`, `getBeaconColor(i)`, `getBeaconProgressPct(i)`, plus live HVT world chevron at `getHvtWorldPos()`).
- **Zero Invasive Vanilla Claw-Physics Contract (`#343`, `#345`):**
  - **Delivery (`Archetype 1`):** Uses non-abduction `ObjInteractive` cargo (`Tractor`, `Car`, `Pickup`, `Tank`, `ArmyCanvasTruck`, `ArmyOilTruck`) which NEVER auto-retract into the saucer — tracked cleanly via `!obj.grabbed && !obj.deleted && |dx| <= 8t && (speed < 10 m/s || obj.atRest)` (relaxed `#345` bounce tolerance prevents false misses on claw release!).
  - **Rescue-Escort (`Archetype 2`):** Because vanilla `ObjPlayer.java:1091` auto-retracts grabbed `ObjHuman` abduction targets (`action == 1`), Rescue-Escort runs cleanly as a **2-step zero-hack hold transport**: Step 1 abducts the marked VIP safely into your saucer hold (`vipAboard = true`, HUD badge `VIP ABOARD - FLY TO EXFIL`); Step 2 hauls the VIP **alive** to the Extraction Light Pillar `(tx, ty)` and holds `1.5s` to beam them out (death before extraction resets cleanly to Step 1!).
  - **Named HVT Hunt (`Archetype 3`):** Promotes 1 live spawned helicopter (`objType == 8`) or tank (`cls 14`) in `vecObjectList`, boosting its `numHitsToDestroy` **once** (guarded by `hvtUid`), rendering a live target chevron + radar ping, with clean `45s` lost/despawn soft-reset.
  - **Precision Throw / Sabotage (`Archetype 4`), Timed Blitz (`Archetype 5`), Zone Hold (`Archetype 6`), Clean Execution (`Archetype 7`), 2–3 Step Mini-Chain (`Archetype 8`):** Pure zero-alloc state machines in `RebornOps.processFrame()`, `onClawRelease()`, `onWorldAction()`, `onPlayerDamageTaken()`, and `onHighAltFlakHit()`.
- **Zero-Inflation Payouts & Optional Clean Execution Bonuses (`#342`, `#344`):**
  - Base Op payouts (`37,000 CR` across 12 Ops) remain 100% direct `grantOpsCrystals()` (unscaled by Fleet Mastery, locking Section 8's zero-inflation curve).
  - **4 Ops** (`OP_1_1`, `OP_2_1`, `OP_6_1`, `OP_6_2`) feature **Optional Clean Execution mastery bonuses** (`+250 / +350 / +450 / +450 CR` = **`+1,500 CR` exact max budget**). Failing the Clean condition **NEVER** fails the Op — it always awards full base CR + Fragment/Relic!
- **Archetype Distribution Summary (`11 / 12` Non-Farm Mechanics, ONLY `1 / 12` Combat Hunt `<= 4`!):**
  - `1. Delivery`: `OP_1_1`, `OP_6_1` | `2. Rescue-Escort`: `OP_3_1`, `OP_5_1` | `3. Named HVT Hunt`: `OP_2_2`, `OP_4_1` (Step 1) | `4. Precision Throw / Sabotage`: `OP_1_2`, `OP_4_2` | `5. Timed Blitz / Race`: `OP_2_1` (3-Gate Checkpoint Course!) | `6. Zone Hold / Defense`: `OP_3_2`, `OP_5_2` (Step 2) | `7. Clean Execution (Optional Bonus)`: `OP_1_1`, `OP_2_1`, `OP_6_1`, `OP_6_2` | `8. 2–3 Step Mini-Chain`: `OP_4_1` (2-step), `OP_5_2` (3-step) | **Sole Combat Hunt (`1/12`):** `OP_6_2` (Track A Killable Fighter Jets!).
  - **Built-In Story/Plot Twists inside Ops (`3` >= `2`):** `OP_1_2` (Power Plant hides a subterranean non-human energy siphon; Vex hurriedly orders a log purge!), `OP_3_1` (Boom Town informant reveals an Armada insider feeding Kane alien coordinates!), `OP_4_1` (Vex hijacks mid-Op comms admitting he sold Kane Armada alloy schematics in 1984!).

### 2.2 Master Table — All 12 Rewritten Side Ops (`OP_1_1` .. `OP_6_2`)

| Bit | ID / Ch / Title | Archetype(s) | Client | Start Trigger & Target Marker (`CampaignHud`) | Exact Zero-Hack Engine Mechanic (`level1.bin` Verified) | Fail / Abort & Soft-Reset Rule | Reward (+ Optional Clean Bonus & Time) |
| :-: | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `0` | **`OP_1_1`** (Ch.1)<br>`TRACTOR RESCUE` | **1. Delivery**<br>**7. Clean Execution** | `DALE` | **Start:** Ch.1 active & enter Pastures `tx 150..350` (Dale comms + lime radar blip).<br>**Marker:** Lime ground drop-ring + pillar at `(231, ground)`. | Grab any Pastures **Tractor (`cls 3 sub 17`, 4 at `202/245/270/340`) or Car/Pickup (`cls 3 sub 2/28`, 21 exist)** and drop grounded inside Dale's Shack beacon (`|tx - 231| <= 8`, `!obj.grabbed && !obj.deleted && (speed < 10 m/s || obj.atRest)`). | No hard fail! `25+` vehicles + respawns in Pastures; Op persists cleanly across runs. | **`+700 CR` + `T2 FRAG`**<br>*Clean Bonus (vehicle intact & `<= 25 HP` hull dmg): **`+250 CR`**!* (`~4.2m`) |
| `1` | **`OP_1_2`** (Ch.1)<br>`SIPHON SABOTAGE`<br>*(TWIST #1)* | **4. Precision Throw / Sabotage** | `VEX` | **Start:** Clear `OP_1_1` & cross `B1` (`tx <= 111`).<br>**Marker:** Cyan-amber target pillar over Power Plant Cooling Tower / Relay (`tx 14..32, ty <= 14`). | Grab **Fuel Truck (`cls 3 sub 18` at `41/44,12`) / Army Oil Truck (`sub 26` at `107,12`) / Oil Drum (`sub 19`, 5 exist)** and **hurl `>= 12 m/s`** (`onClawRelease`) straight into Power Plant Relay beacon (`tx 14..32, ty <= 14`). *(Twist: Vex panics when non-human siphon energy spikes & orders log purge!)* | Zero softlock: any `cls 3` object hurled `>= 12 m/s` into `tx 14..32, ty <= 14` counts if fuel tankers were already wrecked! | **`+900 CR` + `T2 FRAG`** (`~4.4m`) |
| `2` | **`OP_2_1`** (Ch.2)<br>`CANYON RUNNER` | **5. Timed Blitz / Race**<br>**7. Clean Execution** | `DALE` | **Start:** Ch.2 active & enter Canyon (`tx >= 430`).<br>**Markers:** 3 sequential light-pillar sky gates: **Gate A `(468, 9)`** -> **Mid-Gate B `(542, 8)`** -> **Finish Gate C `(616, 8)`** (`148t = 2,368m`, physics-verified `#345/#346` for `40 m/s` stock Mustax!). | Enter Gate A (`|dx|<=8t`) -> starts **`42.0s` clock** -> hit Mid-Gate B (`|dx|<=8t`) for **`+38.0s` checkpoint extension (`80s` total)** -> punch Finish Gate C (`|dx|<=8t`) under live SAM/Chopper fire! | Timeout or death pops `BLITZ MISSED - RE-ENTER GATE A` and immediately resets Gate A (`tx=468`) for instant retry! | **`+1,400 CR` + `T3 FRAG`**<br>*Clean Bonus (`<= 30 HP` dmg & `0` Flak hits): **`+350 CR`**!* (`~4.6m`) |
| `3` | **`OP_2_2`** (Ch.2)<br>`ACE GUNSHIP RED-1` | **3. Named HVT Hunt** | `KANE` | **Start:** Clear `OP_2_1` & enter Canyon (`tx 460..690`).<br>**Marker:** Crimson diamond HVT chevron on target + pulsing red radar pip tracking live `RED-1` `tx`. | Promotes 1 live Canyon helicopter (`objType == 8` — `PoliceChopper` at `529/565/624` or `ObjArmyHelicopter` `cls 27`) via `hvtUid`, boosting `numHitsToDestroy` `3x` once. Destroy `RED-1` to clear! | Lost/despawned `> 45s` or player death pops `HVT ESCAPED - RETURN TO CANYON` and cleanly releases `hvtUid` so next Canyon chopper promotes! | **`+1,700 CR` + `T3 FRAG`** (`~5.0m`) |
| `4` | **`OP_3_1`** (Ch.3)<br>`NEON INFORMANT`<br>*(TWIST #2)* | **2. Rescue-Escort** *(2-Step Native Abduct)* | `DALE` | **Start:** Ch.3 active & enter Boom Town (`tx >= 716`).<br>**Markers:** Step 1 lime VIP zone `(768, 12)`; Step 2 Canyon-border Extraction Pillar `(695, 10)`. | **Step 1:** Abduct `1` Boom Town VIP Human (`action==1, cls 1/13, tx 740..795` — `30+` exist) into saucer hold (`vipAboard=true`) -> fires **Mid-Op Twist Comms** revealing an Armada insider feeding Kane coords!<br>**Step 2:** Fly alive under `+0.15` Kane alert to Extraction Pillar `(695, 10)` (`|dx|<=7t, 1.5s`). | Dying in Step 2 pops `VIP LOST - ABDUCT NEW VIP IN TOWN` and cleanly resets `vipAboard=false` -> Step 1! | **`+2,200 CR` + `T4 FRAG`** (`~5.2m`) |
| `5` | **`OP_3_2`** (Ch.3)<br>`51.9 FM RELAY HOLD` | **6. Zone Hold / Defense** | `DALE` | **Start:** Clear `OP_3_1` & enter Boom Town (`tx 740..840`).<br>**Marker:** Tall phosphor-lime vertical pillar + pulsing sky Defense Ring at `(800, 9)` w/ live `0..35S` progress bar. | Hold inside Boom Town Relay Ring (`|tx - 800| <= 16t, ty <= 13`) for **`35.0s`** cumulative (`+4.0s` upload acceleration per air/military kill while active!). | Leaving ring pauses timer cleanly (never wipes progress!); death resets `35s` hold cleanly for next run. | **`+2,600 CR` + `T4 FRAG`** (`~5.4m`) |
| `6` | **`OP_4_1`** (Ch.4)<br>`IRON CONSPIRACY`<br>*(TWIST #3)* | **3. Named HVT Hunt**<br>**8. 2-Step Mini-Chain** | `ARCHON` + `VEX` | **Start:** Ch.4 active & cross `B4` (`tx >= 900, ty < 16`).<br>**Markers:** Step 1 gold chevron on `COMMAND TANK IRON-0` (`930..980`); Step 2 crimson armor zone (`1020..1095`). | **Step 1:** Destroy promoted HVT `COMMAND TANK IRON-0` (`cls 14`, `2.5x` hits via `hvtUid`). **MID-OP TWIST:** Vex hijacks comms admitting his **1984 alloy pact** with Kane!<br>**Step 2:** Destroy **`2`** marked Area 51 Tanks/Elite Tanks (`cls 14 sub 8/33` in `1020..1095`, 3 Elite Tanks at `1078..1082,13`). | HVT lost `> 45s` pops `IRON-0 LOST - RE-ENTER AREA 51` & re-promotes nearest tank; Step 1 stays banked in `reborn_ops.bin` on respawn! | **`+3,400 CR` + `T5 FRAG`** (`~5.6m`) |
| `7` | **`OP_4_2`** (Ch.4)<br>`ORBITAL ARRAY SMASH` | **4. Precision Throw / Sabotage** | `ARCHON` | **Start:** Clear `OP_4_1` on Area 51 surface.<br>**Marker:** Amber-cyan vertical array beacon over Eastern Comms Dish Array `(1112, 12)` (`5` `A51ComDish` at `1104..1120,13`). | Grab Area 51 **Tanks (`cls 14`, 12 exist) or Army Oil Trucks (`cls 3 sub 26`, 4 exist)** and **hurl `2` vehicles `>= 12 m/s`** into Eastern Comms Dish Array (`tx 1098..1126, ty <= 14`), UID-deduped. | Zero softlock: any `cls 3/14` vehicle hurled `>= 12 m/s` into `tx 1098..1126, ty <= 14` counts (`22+` vehicles); progress persists across runs! | **`+3,800 CR` + `T5 FRAG`** (`~5.4m`) |
| `8` | **`OP_5_1`** (Ch.5)<br>`VAULT EXTRACTION` | **2. Rescue-Escort** *(2-Step Underground)* | `ARCHON` | **Start:** Ch.5 active & descend into Deep Vault (`ty >= 16`).<br>**Markers:** Step 1 gold vault marker `(1085, 32)`; Step 2 Open-Sky Extraction Pillar at West Shaft `(1000, 9)`. | **Step 1:** Abduct `1` Deep Vault Scientist/Politician (`action==1, cls 23/17, ty >= 16` — `11` exist) carrying Archon's Ark Cipher -> `vipAboard=true`.<br>**Step 2:** Ascend out West/East Shaft (`1000`/`1135`) alive to Open-Sky Extraction Pillar `(1000, 9)` (`|dx|<=8t, ty<=11, 1.5s`). | Death before extraction pops `VIP LOST - ABDUCT VAULT STAFF AGAIN` and resets cleanly to Step 1 (`11` targets + respawns!). | **`+4,500 CR` + `T6 FRAG`** (`~5.6m`) |
| `9` | **`OP_5_2`** (Ch.5)<br>`CORE OVERLOAD` | **8. 3-Step Mini-Chain**<br>**6. Zone Hold** | `KANE` / `ARCHON` | **Start:** Clear `OP_5_1` inside Deep Vault (`ty >= 16`).<br>**Markers:** Step 1 Reactor Vessels `(1032, 26)`; Step 2 Core Ring `(1046, 25)`; Step 3 crimson Kempy zone `(1075, 28)`. | **Step 1:** Smash/hurl **`2`** Deep Vault **Reactor Vessels (`cls 3 sub 35`, 7 exist at `1009..1055,21..32`)**.<br>**Step 2:** Hold Reactor Core Ring `(1046, 25)` (`|dx|<=16t, ty>=18`) for **`20.0s`**.<br>**Step 3:** Clear **`4`** Kempy Commandos (`cls 22`, `45+` exist). | Completed steps stay permanently banked in `reborn_ops.bin`; active step resets cleanly on respawn! | **`+4,800 CR` + `RELIC_4: TITANIUM HULL PLATE`** (`~5.8m`) |
| `10` | **`OP_6_1`** (Ch.6)<br>`HEAVY SALVAGE DROP` | **1. Delivery**<br>**7. Clean Execution** | `VANCE` | **Start:** Ch.6 active & ascend to Area 51 surface (`ty < 16`).<br>**Marker:** Cobalt-gold ground drop-ring + pillar at Vance's Apron Beacon `(1060, 12)`. | Grab **`1` Area 51 Tank (`cls 14`) or Army Truck (`cls 3 sub 25/26`)** (`20+` exist) and drop grounded inside `(1060, 12)` (`|tx - 1060| <= 8`, `!obj.grabbed && !obj.deleted && (speed < 10 m/s || obj.atRest)`). | No hard fail! `20+` military vehicles + respawns on Area 51 surface; persists across runs. | **`+5,200 CR` + `T6 FRAG`**<br>*Clean Bonus (`<= 40 HP` dmg taken): **`+450 CR`**!* (`~5.2m`) |
| `11` | **`OP_6_2`** (Ch.6)<br>`AERIAL ACE HUNT` | **Combat Hunt (`#1/1 <= 4`)**<br>**7. Clean Execution** | `DALE` | **Start:** Clear `OP_6_1` in Ch.6 Open Sky (`tx >= 716`).<br>**Marker:** Pulsing lime upper-sky intercept ring at `(960, 7)` + radar progress counter. | Sole combat counter across all 12 Ops (showcasing Track A's killable Fighter Jets!): Down **`3`** Fighter Jets (`cls 31`) **OR** **`5`** combined Air (`cls 31/27`) in Open Sky (`tx >= 716, ty < 14`). | Zero hard fail! Progress persists cleanly across runs in `reborn_ops.bin`. | **`+5,800 CR` + `RELIC_5: SLIPSTREAM GYRO`**<br>*Clean Bonus (`0` Flak hits & `<= 50 HP` dmg): **`+450 CR`**!* (`~5.4m`) |

*(Client balance across 12 Ops: `DALE` x5, `ARCHON` x3.5, `KANE` x1.5, `VEX` x1.5 [Ch.1 + Ch.4 mid-Op hijack], `VANCE` x1 [Ch.6 ally!]. Optional Clean Execution Bonus Pool = `250 + 350 + 450 + 450 = +1,500 CR` exact!)*

### 2.3 Complete ASCII Scripts for All 12 Rewritten Side Ops (`<= 2 lines x 56 chars`)

```yaml
- id: OP_1_1
  title: TRACTOR RESCUE
  client: SPEAKER_DALE
  radar: OP 1.1 DELIVERY: DROP VEHICLE AT TX 231
  pause: OP 1.1 TRACTOR RESCUE - DROP AT SHACK (T2)
  toast: OP CLEAR: +700 CR + MUSTAX FRAG
  clean_toast: CLEAN DELIVERY BONUS: +250 CR
  briefing:
    line1: 51.9 FM MAYDAY! MY SHACK BATTERIES JUST DIED, SPACE PAL!
    line2: HAUL A TRACTOR OR CAR TO MY BEACON AT TILE 231 INTACT!
  debriefing:
    line1: YES! WIRED THAT ALTERNATOR IN - 51.9 FM IS LIVE AGAIN!
    line2: PULLED MUSTAX SALVAGE TELEMETRY OFF KANE'S GRID FOR YOU!

- id: OP_1_2
  title: SIPHON SABOTAGE
  client: SPEAKER_VEX
  radar: OP 1.2 SABOTAGE: HURL TANKER INTO PLANT
  pause: OP 1.2 SIPHON SABOTAGE - THROW AT PLANT (T2)
  toast: OP CLEAR: +900 CR + MUSTAX FRAG
  briefing:
    line1: ANOMALOUS POWER SPIKE AT THE WESTERN PLANT, UNIT-09.
    line2: HURL A FUEL TRUCK OR OIL DRUM INTO THEIR TOWER RELAY!
  debriefing:
    line1: WAIT - THAT LINE SIPHONS ALIEN ENERGY! PURGE THAT LOG!
    line2: FORGET WHAT YOU SCANNED. TAKE THIS MUSTAX FRAGMENT NOW.

- id: OP_2_1
  title: CANYON RUNNER
  client: SPEAKER_DALE
  radar_step1: OP 2.1 BLITZ: HIT GATE A AT TX 468
  radar_step2: OP 2.1 BLITZ: GATE B 542 -> C 616 <S>S
  pause: OP 2.1 CANYON RUNNER - 3-GATE BLITZ (T3)
  toast: OP CLEAR: +1400 CR + HORNET FRAG
  clean_toast: CLEAN BLITZ BONUS: +350 CR
  reset_toast: BLITZ MISSED - RE-ENTER GATE A
  briefing:
    line1: 51.9 FM DARE! RACE KANE'S CANYON GAUNTLET GATE TO GATE!
    line2: HIT TX 468, TAG CHECKPOINT 542, THEN PUNCH FINISH 616!
  debriefing:
    line1: WHOA! YOU SMOKED KANE'S CANYON SPEED TRAPS ON LIVE AIR!
    line2: INTERCEPTED A HORNET BLUEPRINT FRAGMENT ON THEIR FREQ!

- id: OP_2_2
  title: ACE GUNSHIP RED-1
  client: SPEAKER_KANE
  radar: OP 2.2 HVT RED-1: HUNT CANYON ACE
  pause: OP 2.2 ACE GUNSHIP RED-1 - CANYON HVT (T3)
  toast: HVT DOWN: +1700 CR + HORNET FRAG
  reset_toast: HVT ESCAPED - RETURN TO CANYON
  briefing:
    line1: RED-1 LAUNCHED! SHOW THAT ALIEN REAL CANYON AIRPOWER!
    line2: ARMORED GUNSHIP ON INTERCEPT - NO MERCY OVER RED ROCK!
  debriefing:
    line1: RED-1 IS BURNING! IT JUST SHOT DOWN MY BEST ACE PILOT!
    line2: [SCANNER] HORNET BLUEPRINT FRAGMENT PULLED FROM WRECK.

- id: OP_3_1
  title: NEON INFORMANT
  client: SPEAKER_DALE
  radar_step1: OP 3.1 INFORMANT: ABDUCT VIP TX 740-795
  radar_step2: OP 3.1 VIP ABOARD: FLY TO EXFIL TX 695
  pause: OP 3.1 NEON INFORMANT - EXFIL VIP (T4)
  toast: OP CLEAR: +2200 CR + TALONATOR FRAG
  reset_toast: VIP LOST - ABDUCT NEW VIP IN TOWN
  briefing:
    line1: 51.9 FM SCOOP! A MERIDIAN DEFECTOR IS HIDING IN TOWN!
    line2: BEAM UP A BOOM TOWN VIP AND HAUL THEM TO EXFIL TX 695!
  mid_twist:
    line1: VIP ABOARD! HE SAYS FIVE ALIENS ARE CAGED UNDER BASE...
    line2: AND AN ARMADA INSIDER FED KANE THEIR COORDS! FLY TO 695!
  debriefing:
    line1: INFORMANT SAFE! SOMEONE IN YOUR OWN FLEET SOLD YOU OUT!
    line2: HE DROPPED A TALONATOR FRAGMENT TO EVEN THE ODDS!

- id: OP_3_2
  title: 51.9 FM RELAY HOLD
  client: SPEAKER_DALE
  radar: OP 3.2 DEFEND RELAY 800: HOLD <S>/35S
  pause: OP 3.2 RELAY HOLD - DEFEND TX 800 35S (T4)
  toast: OP CLEAR: +2600 CR + TALONATOR FRAG
  briefing:
    line1: BOUNCED MY PIRATE JAMMER TO BOOM TOWN RELAY TILE 800!
    line2: HOLD THAT RING 35 SECONDS - KILLS SPEED UP THE UPLOAD!
  debriefing:
    line1: UPLOAD DONE! ALL OF NEVADA JUST HEARD KANE'S BUNKER LOG!
    line2: SNAGGED A TALONATOR BLUEPRINT FRAGMENT OFF THEIR COMMS!

- id: OP_4_1
  title: IRON CONSPIRACY
  client: SPEAKER_ARCHON
  mid_client: SPEAKER_VEX
  radar_step1: OP 4.1 HVT IRON-0: CRUSH COMMAND TANK
  radar_step2: OP 4.1 PURGE: DESTROY <N>/2 A51 TANKS
  pause: OP 4.1 IRON CONSPIRACY - HVT CHAIN (T5)
  toast: OP CLEAR: +3400 CR + XENOCLAW FRAG
  reset_toast: IRON-0 LOST - RE-ENTER AREA 51
  briefing:
    line1: COMMAND TANK IRON-0 ROLLS ON ARMADA ALLOY NEAR TX 950.
    line2: SHATTER ITS HULL AND EXPOSE HOW KANE GOT ARMADA METAL.
  mid_twist:
    line1: YES, UNIT-09 - I SOLD KANE THOSE ALLOY SPECS IN 1984.
    line2: NOW HIS ELITE TANKS WILL BURY YOU BOTH ABOVE THE VAULT!
  debriefing:
    line1: VEX ADMITTED HIS PACT WITH KANE. NEITHER EMPIRE IS PURE.
    line2: XENOCLAW BLUEPRINT FRAGMENT EXTRACTED FROM THE WRECKAGE.

- id: OP_4_2
  title: ORBITAL ARRAY SMASH
  client: SPEAKER_ARCHON
  radar: OP 4.2 ARRAY: HURL <N>/2 INTO DISHES 1112
  pause: OP 4.2 ORBITAL ARRAY - THROW 2 AT 1112 (T5)
  toast: OP CLEAR: +3800 CR + XENOCLAW FRAG
  briefing:
    line1: FIVE EASTERN COM DISHES AT TX 1112 LINK KANE TO VEX.
    line2: HURL 2 TANKS OR OIL TRUCKS INTO THAT ARRAY TO SEVER IT.
  debriefing:
    line1: THE ORBITAL LINK IS SHATTERED. VEX FLIES BLIND ABOVE US.
    line2: XENOCLAW BLUEPRINT FRAGMENT RECOVERED FROM THE RUINS.

- id: OP_5_1
  title: VAULT EXTRACTION
  client: SPEAKER_ARCHON
  radar_step1: OP 5.1 VAULT VIP: ABDUCT SCIENTIST DEEP
  radar_step2: OP 5.1 VIP ABOARD: ASCEND TO TX 1000
  pause: OP 5.1 VAULT EXTRACTION - EXFIL SKY (T6)
  toast: OP CLEAR: +4500 CR + SOLARIS FRAG
  reset_toast: VIP LOST - ABDUCT VAULT STAFF AGAIN
  briefing:
    line1: A VAULT ARCHIVIST CARRIES MY ORIGINAL ARK CIPHER KEY.
    line2: ABDUCT A VAULT SCIENTIST AND LIFT THEM TO OPEN SKY 1000.
  mid_step:
    line1: CIPHER BEARER ABOARD. ASCEND WEST OR EAST SHAFT ALIVE.
    line2: REACH THE SKY BEACON AT TX 1000 TO LOCK THE SCHEMATIC.
  debriefing:
    line1: THE ARK CIPHER SURVIVES IN OPEN LIGHT. WELL FLOWN.
    line2: SOLARIS-0 BLUEPRINT FRAGMENT RESTORED TO YOUR CORE.

- id: OP_5_2
  title: CORE OVERLOAD
  client: SPEAKER_KANE
  mid_client: SPEAKER_ARCHON
  radar_step1: OP 5.2 OVERLOAD: SMASH <N>/2 VESSELS
  radar_step2: OP 5.2 OVERLOAD: HOLD CORE 1046 <S>/20S
  radar_step3: OP 5.2 OVERLOAD: CLEAR <N>/4 KEMPY GUARD
  pause: OP 5.2 CORE OVERLOAD - 3-STEP CHAIN (RELIC)
  toast: OP CLEAR: +4800 CR + TITANIUM HULL
  briefing:
    line1: GUARD THE REACTOR VESSELS! DO NOT LET IT BLOW THE CORE!
    line2: ALL KEMPY TEAMS CONVERGE ON REACTOR DECK TILE 1046 NOW!
  mid_step:
    line1: VESSELS CRACKED! HOLD REACTOR RING 1046 FOR 20 SECONDS!
    line2: THEN CLEAR KANE'S 4 LAST COMMANDOS GUARDING THE PLATING.
  debriefing:
    line1: REACTOR OVERLOAD COMPLETE. KANE'S VAULT GUARD COLLAPSES.
    line2: RELIC RECOVERED: TITANIUM HULL PLATE (+12 MAX HP)!

- id: OP_6_1
  title: HEAVY SALVAGE DROP
  client: SPEAKER_VANCE
  radar: OP 6.1 SALVAGE: DROP TANK AT TX 1060
  pause: OP 6.1 HEAVY SALVAGE - DROP AT 1060 (T6)
  toast: OP CLEAR: +5200 CR + SOLARIS FRAG
  clean_toast: CLEAN DROP BONUS: +450 CR
  briefing:
    line1: VANCE HERE. NEED ONE OF KANE'S TANKS OR TRUCKS INTACT.
    line2: DROP A HEAVY VEHICLE AT MY APRON BEACON TX 1060 NOW.
  debriefing:
    line1: CLEAN DROP, UNIT-09! THAT PROVES KANE'S STOLEN TECH.
    line2: TRANSMITTING MY LAST SOLARIS-0 FRAGMENT - GO FINISH IT.

- id: OP_6_2
  title: AERIAL ACE HUNT
  client: SPEAKER_DALE
  radar: OP 6.2 ACE HUNT: <A>/3 JETS OR <B>/5 AIR
  pause: OP 6.2 AERIAL ACE HUNT - OPEN SKY (RELIC)
  toast: OP CLEAR: +5800 CR + SLIPSTREAM GYRO
  clean_toast: CLEAN AIRSPACE BONUS: +450 CR
  briefing:
    line1: 51.9 FM AIRSHOW! KANE SCRAMBLED HIS SUPERSONIC JETS!
    line2: SWAT 3 FIGHTER JETS OR 5 AIR TARGETS OUT OF OPEN SKY!
  debriefing:
    line1: UNBELIEVABLE! YOU JUST OUT-FLEW NEVADA'S TOP GUNS!
    line2: RELIC RECOVERED: SLIPSTREAM GYRO (+5% SPEED/CHAIN)!
```

---

## 3. THE 4 SECRET UNDERGROUND POCKETS (`level1.bin` TRUE METROIDVANIA ABILITY GATES)

All 4 pockets occupy **already-sculpted, populated underground chambers in vanilla `level1.bin`** (`0` map edits!). **ZERO dwell or alcove bypasses exist** — every Secret strictly requires bringing and using its true Ship Tier, Lift Tier, or Tactical Module ability!

### 3.1 Radar `?` Unlock, Teaser Toasts & Ability-Gate Contract
- **Discovery & Teaser Rule:** Approaching within `<= 20 tiles` horizontally of a Secret's entrance (or diving into its chamber BEFORE possessing its required ability/tier) sets `secretDiscoveredMask |= (1 << i)`, places a persistent pulsing gold **`?`** marker on the bottom WorldRadar at `SECRET_RADAR_TILE_X[i]`, renders a pulsing lock ring at the Secret's focal landmark, fires its 1-time Discovery Comms beat, and shows its rate-limited (`4.0s` ICD) **ASCII Teaser Toast** telling the player EXACTLY what ability/tier to return with! Nothing breaks, zero damage penalty.
- **Strict Ability-Gate Clear Rule:** A Secret clears **ONLY** when the player performs its required gated action (`secretClearedMask |= (1 << i)`), removing its `?` marker, playing `SoundBank.sfxPlay(41, false, 100, 0)`, awarding its one-time Reward + Audio-Log Clear Comms beat, and updating Pause Dossier **`SECRETS X/4 - RELICS Y/6 - BP Z/15`**.
- **Engine Verification Note (`ObjObstacle.java:97` + `#344`):** `SEC_3` (`tx 0..38, ty 15..28`) contains **EXACTLY `1`** `A51ControlPanel1` (`cls 2, subType 35`) at **`(16, 23)`** (flanked by `3` Scientists `cls 23` at `(15/17/19, 23)`) — and in `ObjObstacle.java:97`, `A51ControlPanel1` carries `flags = 10` (`eFlagDrawBackground | eFlagNoCollision`). Therefore `SEC_3` tracks **`onModuleImpact` (`<= 10t` of `(16, 23)`) OR heavy thrown impact (`>= 14 m/s`) at `(16, 23)` strictly while `Lift Tier >= 3`**, spawning `Effects 22/38/46` + screen shake — 100% engine-reliable, zero generic kill/dwell bypasses!

### 3.2 Complete Specification of Ability-Gated Secrets `SEC_1` .. `SEC_4`

| ID (Bit) | Name | `level1.bin` Box & Focal Landmark | Radar `?` `tx` | True Ability / Tier Gate (ZERO Dwell Bypass!) | Pre-Ability Teaser Toast (ASCII `<= 42`) | Exact Clear Rule (Zero Softlock) | One-Time Reward (+ Time) |
| :--- | :--- | :--- | :---: | :--- | :--- | :--- | :--- |
| **`SEC_1` (`0`)** | `51.9 FM CRYSTAL VAULT` | `tx 205..235, ty 16..28` — 4 Red Crystals `(229,25..27)`, Spy Kempy `(222,26)`, right under Dale's Shack `(231)` | `229` | **Dale's Shack Wrecked (`isRadioShackWrecked()`) + Active Vault Breach** (`onModuleImpact` OR whip/throw kill `>= 12 m/s`) | `VAULT SEALED - WRECK SHACK + USE MODULE` | Requires **`CampaignManager.isRadioShackWrecked()`** **AND** cracking vault seal via **ANY Tactical Module (`onModuleImpact` in `tx 205..235, ty >= 20`)** **OR** Whip/Throw kill (`>= 12 m/s`) on Vault Spy (`cls 22` at `222,26`). *(ZERO blind dwell bypass!)* | **`+600 CR` + `T2 FRAG`** (`~4.5m`) |
| **`SEC_2` (`1`)** | `PASTURES DEEP CAVERN` | `tx 266..315, ty 16..30` — **`SuperBoulder` (`cls 3, subType 34`) at `(301, 22)`** (natively Lift Tier 2 in `ShipBridge.canClawLiftObj()`!) | `301` | **`Lift Tier >= 2`** (**Mustax T2** or **Scout + 2 Magnet Pips**) physically lifting or smashing `SuperBoulder`! | `BOULDER TOO HEAVY - NEED LIFT TIER 2` | Strictly requires **`ShipBridge.getEffectiveClawLiftTier() >= 2`** physically lifting (`onClawGrab`) OR smashing **`SuperBoulder` (`cls 3 sub 34`) at `(301, 22)`** (post-smash fallback STILL requires `Lift Tier >= 2` + boulder throw/module at `(301,22)` — NEVER alcove walk-around!). | **`+1,400 CR` + `T3 FRAG` + `RELIC_0: KINETIC CLAMP`** (`~5.5m`) |
| **`SEC_3` (`2`)** | `MERIDIAN SUBSTATION ZERO` | `tx 0..35, ty 16..26` — 117 ents! **1 `A51ControlPanel1` (`cls 2, subType 35`) at `(16, 23)`** (flanked by `3` Scientists at `15/17/19,23`) directly beneath Ch.1 Power Plant! | `16` | **`Lift Tier >= 3`** (**Hornet T3** or **Mustax + 2 Magnet Pips**) + Tactical Module Overload at `(16, 23)`! | `PANEL SHIELDED - NEED TIER 3 + MODULE` | Strictly requires **`ShipBridge.getEffectiveClawLiftTier() >= 3`** **AND** overloading the **`1` `A51ControlPanel1` at `(16, 23)`** via **Tactical Module (`onModuleImpact <= 10t` of `(16,23)`)** OR fast heavy throw (`>= 14 m/s` at `(16,23)`), spawning `Effects 22/38/46`! *(NEVER below Lift Tier 3; zero soldier-kill bypass!)* | **`+2,200 CR` + `RELIC_1: CAPACITOR CELL`** (`~6.0m`) |
| **`SEC_4` (`3`)** | `IRON CANYON MEGA-CHASM` | `tx 540..612, ty 14..39` — 65t x 25t abyss! Precursor Vault Casket at **`(566, 35)`** between **2 Static Black Relics `(546,32)` & `(586,37)`** + 4 floor `BigBoulder`s | `572` | **`Lift Tier >= 4`** (**Talonator T4** or **Hornet + 2 Magnet Pips**) + Heavy Throw OR Tactical Module on Casket! | `VAULT CASKET LOCKED - NEED LIFT TIER 4` | Strictly requires **`ShipBridge.getEffectiveClawLiftTier() >= 4`** **AND** cracking the Chasm Floor Vault Casket `(566, 35)` via **Heavy Throw (`cls 3 >= 12 m/s`, 4 BigBoulders on floor!)** **OR** **Tactical Module (`onModuleImpact` in `tx 545..590, ty >= 30`)**! *(ZERO descend-only bypass!)* | **`+3,200 CR` + `RELIC_2: RESONANCE PRISM`** (`~6.0m`) |

### 3.3 Secret Discovery, Teaser & Audio-Log Clear Scripts (`<= 2 lines x 56 chars`)

```yaml
- id: SEC_1
  title: 51.9 FM CRYSTAL VAULT
  speaker: SPEAKER_DALE
  teaser_toast: VAULT SEALED - WRECK SHACK + USE MODULE
  toast: SECRET <M>/4: +600 CR + MUSTAX FRAG
  discover:
    line1: HEY! MY SECRET VAULT LOCKS TO THE RADIO SHACK POWER!
    line2: WRECK MY SHACK ABOVE THEN BLAST THE VAULT SEAL BELOW!
  clear:
    line1: MY EMERGENCY RED CRYSTALS AND A BOOTLEG MUSTAX TAPE!
    line2: KEEP IT, PAL - MUSTAX BLUEPRINT FRAGMENT UNLOCKED!

- id: SEC_2
  title: PASTURES DEEP CAVERN
  speaker: SPEAKER_ARCHON
  teaser_toast: BOULDER TOO HEAVY - NEED LIFT TIER 2
  toast: SECRET <M>/4: +1400 CR + HORNET FRAG
  discover:
    line1: A HEAVY SUPER BOULDER SEALS A BURIED VANGUARD CACHE.
    line2: ONLY A HEAVY SALVAGE CLAW CAN HAUL THAT STONE ASIDE.
  clear:
    line1: VANGUARD FIVE HID THIS CACHE BEFORE KANE TOOK THEM.
    line2: HORNET FRAGMENT AND KINETIC CLAMP RECOVERED!

- id: SEC_3
  title: MERIDIAN SUBSTATION ZERO
  speaker: SPEAKER_DALE
  teaser_toast: PANEL SHIELDED - NEED TIER 3 + MODULE
  toast: SECRET <M>/4: +2200 CR + CAPACITOR CELL
  discover:
    line1: WAIT - ARMORED AREA 51 PANELS UNDER THE POWER PLANT?!
    line2: TOO ARMORED FOR LIGHT GEAR - BLAST IT WITH TIER 3 TECH!
  clear:
    line1: SUBSTATION ZERO WAS SIPHONING PRECURSOR POWER WESTWARD.
    line2: RELIC RECOVERED: CAPACITOR CELL (-6% CD, +8% BOOST)!

- id: SEC_4
  title: IRON CANYON MEGA-CHASM
  speaker: SPEAKER_ARCHON
  teaser_toast: VAULT CASKET LOCKED - NEED LIFT TIER 4
  toast: SECRET <M>/4: +3200 CR + RESONANCE PRISM
  discover:
    line1: MY SEALED CASKET RESTS AT THE BOTTOM OF IRON CANYON.
    line2: ONLY GRAVITIC WEIGHT OR HEAVY SIEGE CAN CRACK THIS SEAL.
  clear:
    line1: THE CASKET OPENS. MERIDIAN BURIED MY SHARDS IN SHAME.
    line2: RELIC RECOVERED: RESONANCE PRISM (+8% CRYSTAL YIELD)!
```

---

## 4. MEANINGFUL PROGRESSION REWARDS: 15 BLUEPRINT FRAGMENTS & 6 RELICS

### 4.1 Blueprint Fragments (`3/tier` for `T2..T6` = `15` Total)
- **Effect:** Collecting **`3/3` fragments** for Hull Tier `s` (`1=Mustax .. 5=Solaris-0`) unlocks a permanent **`-25%` Blueprint Discount** on that hull in the Hangar (`ShipBridge.getEffectiveShipCost(s)`).
- **Combined Discount Cap (Zero Double-Stack Exploit):** Combined **multiplicatively** with Chassis Trade-In (`-20%` at `>=50%` pips / `-32%` at `100%` pips):
  - `0% Trade + BP (3/3)` = **`-25%`** (`0.75x`)
  - `50% Trade (-20%) + BP (-25%)` = `0.80 * 0.75 = 0.60x` (**`-40%`**)
  - `100% Trade (-32%) + BP (-25%)` = `0.68 * 0.75 = 0.51x` -> **hard-capped at `-48%` (`0.52x`)**!
- **Post-Purchase Salvage & Dynamic Counter Rule:** If the player already bought hull `s` before collecting its 3rd fragment, any late fragment converts immediately into **`+500 CR`** (`EXTRA BLUEPRINT SALVAGE: +500 CR`) so no Op/Secret/Rematch ever feels wasted! Because Ops, Secrets, and Rematches can be cleared in any order, `RebornOps` MUST format fragment toasts dynamically using `popcount(tierFragMask)` (`<K>/3`, switching to `<SHIP> BP -25% READY` when `K == 3`, or `+500 CR BP SALVAGE` when hull already owned) and Secret toasts dynamically using `popcount(secretClearedMask)` (`SECRET <M>/4`).
- **Hangar UI Badges (ASCII):** `BP 1/3 (-25% AT 3)`, `BP 2/3 (-25% AT 3)`, `BP -25% READY` (in radiant gold `0xFFFFD25A`).

| Hull Tier | Ship | Frag 1/3 Source | Frag 2/3 Source | Frag 3/3 Source | Natural Unlock Timing |
| :---: | :--- | :--- | :--- | :--- | :--- |
| **`T2`** | `MUSTAX` | `OP_1_1` (`TRACTOR RESCUE`) | `OP_1_2` (`SIPHON SABOTAGE`) | `SEC_1` (`51.9 FM CRYSTAL VAULT`) | End of Ch.1 (right before buying Mustax!) |
| **`T3`** | `HORNET` | `OP_2_1` (`CANYON RUNNER`) | `OP_2_2` (`ACE GUNSHIP RED-1`) | `SEC_2` (`PASTURES DEEP CAVERN`) | End of Ch.2 (right before buying Hornet!) |
| **`T4`** | `TALONATOR` | `OP_3_1` (`NEON INFORMANT`) | `OP_3_2` (`51.9 FM RELAY HOLD`) | **`VALKYRIE-07` Rematch #1** (Ch.3+) | End of Ch.3 (right before buying Talonator!) |
| **`T5`** | `XENOCLAW` | `OP_4_1` (`IRON CONSPIRACY`) | `OP_4_2` (`ORBITAL ARRAY SMASH`) | **`PROJECT ICARUS` Rematch #1** (Ch.4+) | End of Ch.4 (right before buying XenoClaw!) |
| **`T6`** | `SOLARIS-0` | `OP_5_1` (`VAULT EXTRACTION`) | `OP_6_1` (`HEAVY SALVAGE DROP`) | **`NIGHTSHADE-9` Rematch #1** (Ch.5+) | End of Ch.6 (right as Solaris-0 unlocks!) |

### 4.2 The 6 Permanent Minor Relics (`RELIC_0` .. `RELIC_5` — Zero OP Stacking!)

Every Relic stays strictly bounded inside Track A's safety caps (`-36%` combined module CD ceiling -> EMP `4.8s > 3.5s` stun, Gravity Well `33.8% <= 45%` uptime; max total HP bonus `+22` -> Solaris-0 max `480 HP`):

| Bit | Relic ID | Canonical Name (ASCII) | Source | Exact Mechanical Perk & Hook (`RebornOps` Getter) | Hard Safety Cap |
| :-: | :--- | :--- | :--- | :--- | :--- |
| `0` | `RELIC_0` | `KINETIC CLAMP` | `SEC_2` Pastures Cavern | **`+6%` Claw Throw & Slam Damage** (`getRelicThrowDamageBonusPct()`) | Additive inside `RebornShipSystems` throw/slam scaling |
| `1` | `RELIC_1` | `CAPACITOR CELL` | `SEC_3` Plant Sub-Facility | **`-6%` Module Cooldown + `+8%` Boost Duration** (`getRelicCooldownReductionPct()`, `getRelicBoostDurationBonusPct()`) | Combined `ReactorCore (-32% max) + Relic` **hard-capped at `-36%` max**! |
| `2` | `RELIC_2` | `RESONANCE PRISM` | `SEC_4` Canyon Mega-Chasm | **`+8%` Physical Crystal Pickup Yield** (`getRelicCrystalBonusPct()`) | Stacks cleanly alongside Fleet Mastery + Pirate Jammer on pickups |
| `3` | `RELIC_3` | `AEGIS PHASE MATRIX` | `TWIST_CH4` Tether Severed | **`+10` Max HP + `-5%` AA / Hazard Damage** (`getRelicBonusMaxHp()`, `getRelicHazardResistancePct()`) | Max HP cap `<= +22` combined; DR stays well under immunity |
| `4` | `RELIC_4` | `TITANIUM HULL PLATE` | `OP_5_2` Core Overload | **`+12` Max HP** (`getRelicBonusMaxHp()` -> `+22` total w/ `RELIC_3`) | Solaris-0 peak HP `458 + 22 = 480 << 16` |
| `5` | `RELIC_5` | `SLIPSTREAM GYRO` | `OP_6_2` Aerial Ace Hunt | **`+5%` Flight Speed & Chain Agility** (`getRelicSpeedBonusPct()`) | Capped strictly at `1.05x` top speed (respects boss cruise cap!) |

---

## 5. INTRA-CAMPAIGN BOSS REMATCHES (`1x/RUN` — KILLING T4/T5 DROUGHTS)

Solves Lens 1 `[E-02]` (`20.6m` and `33.5m` mid/late-game purchase droughts) by unlocking optional aerial duels **immediately after clearing each rival's chapter** instead of locking all rematches behind post-Ch.6!

### 5.1 Rules & Anti-Collision Safety (`RebornOps` + `CampaignManager`)
1. **Unlock & Arena Gates:**
   - **Valkyrie-07 Rematch:** Unlocked as soon as `chapter >= CH_3_BLIND_SKY` (`bossesDefeatedMask & 1 != 0`). Triggered by dwelling `2.8s` in open sky over Iron Canyon (`tx 490..705`).
   - **Project Icarus Rematch:** Unlocked as soon as `chapter >= CH_4_PROTOCOL_ECLIPSE` (`bossesDefeatedMask & 2 != 0`). Triggered by dwelling `2.8s` in open sky over Eastern Radar (`tx 780..885`).
   - **Nightshade-9 Rematch:** Unlocked as soon as `chapter >= CH_5_THE_DEEP_VAULT` (`bossesDefeatedMask & 4 != 0`). Triggered by dwelling `2.8s` in open sky over Area 51 (`tx 910..1030`) — **STRICTLY SUPPRESSED during active surface story stages `STAGE_5A`, `STAGE_6A`, `STAGE_6B`, `STAGE_6C`** (`#327`) so Nightshade never ambushes main objectives!
2. **Hard `1x/run` Limit:** Persisted in `reborn_ops_runstate.bin` (`int runRematchClaimedMask`) so Pause -> Continue NEVER resets the 1x/run cap!
3. **Banner Fix (`CampaignManager.java:3206-3209`, caught in `#327`):** When `getApexRank() == 0` (Ch.3–6), prefix rematch spawn banner with **`REMATCH: `** instead of `APEX_RANK_CODES[0]` (`"NONE"`!).
4. **Rewards:** Full `REMATCH_BOUNTIES` (`1,500 / 2,200 / 3,200 CR`) + Fleet-Mastery-scaled Blue Crystal Shower (`4 / 5 / 6` Blue) + **1st-Ever Intra-Campaign Rematch Blueprint Fragment (`T4 / T5 / T6 FRAG 3/3`)**!

### 5.2 Intra-Campaign Rematch Comms Scripts (`<= 2 lines x 56 chars`)

```yaml
- id: REMATCH_VALKYRIE_INTRA
  speaker_intro: SPEAKER_KANE
  speaker_win: SPEAKER_VANCE
  intro_l1: BACKUP HIVE-CARRIER VALKYRIE LAUNCHED IN IRON CANYON!
  intro_l2: CRUSH THAT REBOOTED GUNSHIP FOR HEAVY SALVAGE INTEL!
  win_l1: REBOOTED VALKYRIE SCRAPPED! HEAVY LIFTER CORE EXTRACTED!
  win_l2: TALONATOR FRAGMENT 3/3 COMPLETE (-25% HANGAR DISCOUNT)!
  toast: REMATCH WIN: +1500 CR + TALONATOR BP

- id: REMATCH_ICARUS_INTRA
  speaker_intro: SPEAKER_VANCE
  speaker_win: SPEAKER_VANCE
  intro_l1: VANCE IN ICARUS-1. WANT A LIVE SPARRING RUN OVER RADAR?
  intro_l2: BEAT MY PHASE SHIELD AND I WILL DROP CONCLAVE SPECS!
  win_l1: CLEAN FLYING, UNIT-09! SENDING ARMADA STEALTH LOGS NOW.
  win_l2: XENOCLAW FRAGMENT 3/3 COMPLETE (-25% HANGAR DISCOUNT)!
  toast: REMATCH WIN: +2200 CR + XENOCLAW BP

- id: REMATCH_NIGHTSHADE_INTRA
  speaker_intro: SPEAKER_VEX
  speaker_win: SPEAKER_ARCHON
  intro_l1: CONCLAVE BACKUP UNIT NIGHTSHADE-9 LOCKED ON YOUR TRAIL!
  intro_l2: RIP ITS PRISM VEIL AGAIN TO SEIZE ITS PRECURSOR CIPHER!
  win_l1: VEX'S SECOND ASSASSIN IS ASH. ITS CIPHER KEY IS YOURS.
  win_l2: SOLARIS-0 FRAGMENT 3/3 COMPLETE (-25% HANGAR DISCOUNT)!
  toast: REMATCH WIN: +3200 CR + SOLARIS-0 BP
```

---

## 6. THE 5 CHAPTER STORY TWISTS (`TWIST_CH2` .. `TWIST_CH6` — 1-STAGE EVENTS)

Every chapter from Ch.2 through Ch.6 gets **one memorable, zero-softlock mid-chapter story twist** tied directly to a **1-stage live gameplay event** built strictly on existing engine systems (`CampaignManager` sector difficulty/alert, `DropZone` temp lock, `onWorldAction` counters, `CommsDialogUI`). Each twist fires **once per save** (`twistClearedMask` in `reborn_ops.bin`) and guarantees a dual clear condition (combat OR timer/objective bypass) so no player can EVER softlock!

| Bit | Twist ID | Chapter & Trigger Point | Narrative Conspiracy Reveal | 1-Stage Live Gameplay Event (Zero Softlock!) | Reward (+ Est. Time) |
| :-: | :--- | :--- | :--- | :--- | :--- |
| `0` | `TWIST_CH2` | **Ch.2 (`2C -> 2D`)** right after Canyon Relay Purge | **`STOLEN ALLOY AMBUSH`:** Meridian's Canyon choppers & gunships carry **40-year-old Harvester Armada alloy plating** — yet Vex refuses to explain how humans got it! | **`30s` Canyon Hunter Surge:** Temp sector alert `+0.20` difficulty over `tx 430..715`. Clear by **killing `3` military units OR surviving `30s`** before `VALKYRIE-07` arrives. | **`+1,200 CR`** (`~4.0m`) |
| `1` | `TWIST_CH3` | **Ch.3 (`3B -> 3C`)** right after Boom Town Blackout | **`PHANTOM TRANSPONDER`:** Capt. Vance broadcasts **Vanguard Five's stolen Armada distress codes** to spoof your nav — proving Meridian cracked Harvester ciphers long ago! | **`35s` Radar Spoof Air Patrol:** Radar text scrambles briefly; fighter/chopper patrol spawns over `tx 716..895`. Clear by **downing `2` air units OR pushing east to `tx >= 820`**. | **`+1,600 CR`** (`~4.5m`) |
| `2` | `TWIST_CH4` | **Ch.4 (`4A -> 4B`)** right after Area 51 Gate Skirmish | **`TETHER SEVERED`:** Archivist Vex remotely locks your **Drop Zone 3 beacon** and leaks Unit-09's live coordinates straight to Kane's Area 51 armor division! | **Temp DZ3 Jam (`40s`) + Area 51 Kill-Order:** Temporary DZ3 recall jam for `40s` while Area 51 armor surges (`+0.20` alert). Clear by **destroying `4` A51 heavies (`cls 14/28/27/22`) OR surviving `40s`**. | **`+2,400 CR` + `RELIC_3: AEGIS PHASE MATRIX`** (`~5.0m`) |
| `3` | `TWIST_CH5` | **Ch.5 (`5C -> 5D`)** right after freeing the 5th Caged Kin | **`REACTOR LOCKDOWN`:** As Kane's neural dampers blow, he seals the executive blast doors and floods the reactor deck with his personal Kempy death squad to silence President Hale! | **Vault Reactor Surge:** Alert spike inside `tx 990..1148, ty >= 16`. Clear by **eliminating `4` Kempy Commandos (`cls 22`) OR extracting President Hale alive** (Hale is explosion-immune from Track A3!). | **`+3,000 CR`** (`~4.5m`) |
| `4` | `TWIST_CH6` | **Ch.6 (`6B -> 6C`)** right after syncing the 3rd Sky Beacon | **`ORBITAL ULTIMATUM`:** Vex breaks orbital silence and feeds live Armada targeting telemetry straight to Kane's last surface/air batteries — setting up Vex's live hijack in Archon Phase 2! | **`25s` Joint Surface Blockade Wave:** Final frantic air/surface wave over Area 51 (`tx >= 896, ty < 16`). Clear by **killing `3` threats OR holding open sky `25s`** right before Archon-Zero descends! | **`+3,500 CR`** (`~5.0m`) |

### 6.1 Complete ASCII Scripts for All 5 Story Twists (`<= 2 lines x 56 chars`)

```yaml
- id: TWIST_CH2
  title: STOLEN ALLOY AMBUSH
  radar: TWIST CH.2: SURVIVE 30S OR KILL <N>/3 ARMY
  toast: TWIST CLEAR: +1200 CR - VALKYRIE INBOUND
  start_speaker: SPEAKER_ARCHON
  start_l1: ALERT! CANYON GUNSHIPS BEAR HARVESTER ARMADA ALLOYS!
  start_l2: HOW DID HUMANS FORGE OUR METAL? BREAK THEIR 30S AMBUSH!
  clear_speaker: SPEAKER_ARCHON
  clear_l1: THAT ALLOY IS FORTY YEARS OLD. VEX STAYED SILENT.
  clear_l2: VALKYRIE-07 IS INBOUND - TAKE ITS BLACK-BOX RIGHT NOW!

- id: TWIST_CH3
  title: PHANTOM TRANSPONDER
  radar: TWIST CH.3: DOWN <N>/2 AIR OR REACH RADAR
  toast: TWIST CLEAR: +1600 CR - RADAR EXPOSED
  start_speaker: SPEAKER_VANCE
  start_l1: ICARUS-1 HERE. LIKE THAT SIGNAL? VANGUARD FIVE'S CODE!
  start_l2: WE CRACKED YOUR FREQ YEARS AGO. FLY THROUGH MY ESCORTS!
  clear_speaker: SPEAKER_VANCE
  clear_l1: SPOOF BROKEN! YOU FLEW RIGHT THROUGH OUR INTERCEPT NET!
  clear_l2: FINE - HIT THE RADAR AT TILE 835 AND FACE ME ONE ON ONE.

- id: TWIST_CH4
  title: TETHER SEVERED
  radar: TWIST CH.4: DZ3 JAM 40S OR KILL <N>/4 A51
  toast: TWIST CLEAR: +2400 CR + AEGIS MATRIX
  start_speaker: SPEAKER_VEX
  start_l1: DROP-ZONE BEACON LOCKED, UNIT-09. PROTOCOL ECLIPSE LIVE.
  start_l2: I HANDED YOUR COORDS TO KANE'S TANKS. PERISH TOGETHER.
  clear_speaker: SPEAKER_ARCHON
  clear_l1: VEX'S TETHER LOCK SHATTERED! YOU SURVIVED BOTH EMPIRES.
  clear_l2: SALVAGED AEGIS PHASE MATRIX (+10 HP, -5% HAZARD DR)!

- id: TWIST_CH5
  title: REACTOR LOCKDOWN
  radar: TWIST CH.5: CLEAR <N>/4 KEMPY OR EXTRACT
  toast: TWIST CLEAR: +3000 CR - EXTRACT HALE
  start_speaker: SPEAKER_KANE
  start_l1: DAMPERS ARE DEAD! SEAL THE SHAFT! KILL TEAM ON HALE NOW!
  start_l2: NEITHER THE PRESIDENT NOR THAT ALIEN LEAVES THIS VAULT!
  clear_speaker: SPEAKER_HALE
  clear_l1: KANE'S KILL SQUAD IS SCATTERED! SHAFT LOCK OVERRIDDEN!
  clear_l2: PULL ME OUT NOW, PILOT - BEFORE THE BEDROCK TEARS OPEN!

- id: TWIST_CH6
  title: ORBITAL ULTIMATUM
  radar: TWIST CH.6: SURVIVE 25S OR KILL <N>/3 WAVE
  toast: TWIST CLEAR: +3500 CR - ARCHON RISING
  start_speaker: SPEAKER_VANCE
  start_l1: BEACONS LOCKED! VEX IS FEEDING TARGETING DATA TO KANE!
  start_l2: HOLD OPEN SKY FOR 25 SECONDS OR BREAK THEIR LAST WAVE!
  clear_speaker: SPEAKER_ARCHON
  clear_l1: THE JOINT BLOCKADE BREAKS. MY RINGS REACH FULL CHARGE.
  clear_l2: RISE INTO THE SUN, UNIT-09. CLAIM YOUR SOVEREIGN SKY!
```

---

## 7. `2A / 3A / 4A` GATE SKIRMISHES, SECTOR NAMING & `RebornOps` INTEGRATION CONTRACT

### 7.1 `2A / 3A / 4A` Gate Skirmishes (Ending Zero-Combat Line-Cross Bounties `[E-07]`)
Crossing or overloading `B2`, `B3`, or `B4` permanently breaches the barrier (`breachedBarrierMask |= (1 << i)`), then immediately transitions the stage counter to a short beachhead firefight right past the wall (matching `1B` and `5B`):

| Stage | Barrier Breached | Skirmish Band (`tileX`) | Clear Target (Zero Softlock) | Radar Header (ASCII `<= 42`, No `[ ]` / `!`) |
| :---: | :---: | :--- | :--- | :--- |
| **`2A`** | `B2` (`tx=430`) | `tx 430..540, ty < 16` | Clear **`3`** Canyon Gatehouse Defenders (`any action 0/1/3`) | `2A CANYON GATE: CLEAR <N>/3 DEFENDERS` |
| **`3A`** | `B3` (`tx=716`) | `tx 716..800, ty < 16` | Clear **`4`** Boom Town Gatehouse Defenders (`any action 0/1/3`) | `3A BOOM TOWN GATE: CLEAR <N>/4 DEFENDERS` |
| **`4A`** | `B4` (`tx=896`) | `tx 896..1010, ty < 16` | Clear **`4`** Area 51 Gatehouse Defenders (`any action 0/1/3`) | `4A AREA 51 GATE: CLEAR <N>/4 DEFENDERS` |

### 7.2 Consistent 6-Sector Naming (`MapScreen` + `CampaignManager` `[L-08/14]`)
- DZ0 (`Country`): `SECTOR I: NEVADA PASTURES`
- DZ1 (`PowerPlant`): `SECTOR II: WESTERN POWER PLANT`
- DZ2 (`Canyon`): `SECTOR III-IV: CANYON & BOOM TOWN`
- DZ3 (`Area51`): `SECTOR V: AREA 51 SURFACE`
- DZ4 (`Bunker`): `SECTOR VI: THE DEEP VAULT`

### 7.3 Step-3 Clean Architecture & Persistence Contract (`@ops-engineer` `#327` / `#343`)
- **Isolated Per-Slot Files (Zero `reborn_campaign.bin` format change!):**
  - `slotN_reborn_ops.bin` (+ `.bak`): `version`, `opsCompletedMask` (12 bits), `opsStepMask` (persists completed Step 1/2 on multi-step chains `OP_4_1` & `OP_5_2`), `opsProgress[12]`, `secretDiscoveredMask` (4 bits), `secretClearedMask` (4 bits), `bpFragMask` (15 bits, 3/tier `T2..T6`), `relicMask` (6 bits), `twistClearedMask` (5 bits), `intraRematchFragMask` (3 bits).
  - `slotN_reborn_ops_runstate.bin`: `runRematchClaimedMask` (enforces `1x/run` across Continue!), `vipAboard` (`OP_3_1`/`OP_5_1`), active blitz/hold timers (`OP_2_1` `42s/+38s`, `OP_3_2` `35s`, `OP_5_2` `20s`), active twist timer/progress, Clean Execution run damage/flak counters (`OP_1_1`, `OP_2_1`, `OP_6_1`, `OP_6_2`).
  - `PlatformBridge.SLOT_WIPE_BASE_FILES` updated to include `reborn_ops.bin`, `.bak`, `.tmp`, `.bak.tmp`, `reborn_ops_runstate.bin`, `.tmp`.
- **Zero-Hack Engine Hooks (`RebornOps.java`):**
  - `onWorldAction(actionType, objType, objClass, subType, tileX, tileY, objUid)` (CampaignBridge)
  - `onClawGrab(GameObj obj)` & `onClawRelease(GameObj obj)` (RebornShipSystems — tracks Delivery cargo with `#345` `!grabbed && !deleted && (speed < 10 m/s || atRest)` drop rule, `SEC_2` `SuperBoulder` Lift Tier 2 grab/smash, and `OP_1_2`/`OP_4_2` precision throws via 8-slot static thrown-object monitor!)
  - `onModuleImpact(int fpX, int fpY, int radiusFp, int shipTier)` (RebornShipSystems — drives `SEC_1`/`SEC_3`/`SEC_4` true ability gates without touching vanilla `ObjObstacle` `flags=10` collision!)
  - `onPlayerDamageTaken(int hpLost)` & `onHighAltFlakHit()` (CampaignBridge / CampaignManager — powers optional Clean Execution bonuses on `OP_1_1`, `OP_2_1`, `OP_6_1`, `OP_6_2`!)
  - Generalized `CampaignHud` world beacons (`getBeaconCount()`, `getBeaconTileX(i)`, `getBeaconTileY(i)`, `getBeaconColor(i)`, `getBeaconProgressPct(i)`, `getHvtWorldPos()`) — **ZERO new sprites!**
- **Pause Meta Line (ASCII `<= 48 chars`):** `SECRETS X/4 - RELICS Y/6 - BP Z/15`
- **Zero-Alloc Hot Path:** All getters return primitives or pre-cached static `String`s (`getRadarOpLine()`, `getPauseOpLine()`, `getPauseMetaSummaryLine()`, `getBlueprintDiscountPct(shipIdx)`, `getRelicBonusMaxHp()`, `getRelicHazardResistancePct()`, `getRelicCooldownReductionPct()`, `getRelicBoostDurationBonusPct()`, `getRelicThrowDamageBonusPct()`, `getRelicCrystalBonusPct()`, `getRelicSpeedBonusPct()`).

---

## 8. LOCKED v9 ECONOMY, PWR, ROAD-DROP & COMBAT RE-TUNING (`sim_progression_v9b.py` VERIFIED — EXIT 0)

> **LOCKED & VERIFIED:** Every constant, formula, bounty, price, and gate below is synced **1:1** with `scratch/reborn/design/REVISION_V9/sim_progression_v9b.py` (**ALL 6 TRACK B GATES PASS, `exit 0`**) and Track A's locked combat/PWR rules (`#323`, `#326`, `#328`). Zero `.java` edits in Track B — Step 3 implementers copy these exact tables verbatim.

### 8.1 Non-Double-Counted Fleet PWR & Unified Barrier / Sector / Drop-Zone Gates

- **Formula (`ShipBridge.getShipPowerRating(int s)`, Track A1):**
  ```java
  PWR(s) = BASE_SHIP_PWR[s]
         + shipPips * 5
         + (totalFleetPips - shipPips) * 2
         + (isWeaponUnlocked(s) ? 10 : 0)
         + getReactorCoreLevel() * 5;
  ```
- **Exact Unified Arrays (`ShipBridge.java` + `CampaignManager.java`):**
  ```java
  // ShipBridge.java
  public static final int[] BASE_SHIP_PWR = { 10, 22, 40, 62, 88, 124 };

  // CampaignManager.java
  public static final int[] BARRIER_REQ_TIER      = { 1, 2, 3, 4, 5 };
  public static final int[] BARRIER_REQ_PWR       = { 20, 42, 75, 115, 160 };
  public static final int[] BARRIER_REQ_CHAPTER   = { 0, 1, 2, 3, 4 };
  // Sector Recommended PWR (CampaignManager.getSectorRecommendedPwr reads BARRIER_REQ_PWR directly):
  // Pastures = 10 | PowerPlant = 20 | IronCanyon = 42 | BoomTown = 75 | Area51Surface = 115 | DeepVault = 160
  public static final int[] MAP_DROP_ZONE_REQ_PWR = { 0, 20, 42, 115, 160 };
  public static final int[] MAP_DROP_ZONE_COSTS   = { 0, 600, 0, 4500, 8500 }; // DZ2 Canyon free on Ch.1 clear!
  ```
- **Synchronized Barrier Wall ASCII Strings (`CampaignManager.java:95-122`, strict universal ASCII — replace stale `18/30/52/82/116`):**
  ```java
  public static final String[] BARRIER_SHORT_TAGS = {
      "PWR 20", "T2 PWR 42", "T3 PWR 75", "T4 PWR 115", "T5 PWR 160"
  };
  public static final String[] BARRIER_LOCK_ALERTS = {
      "LOCKED: PWR 20 - OR THROW/ULT 3X!",
      "LOCKED: PWR 42 - OR THROW/ULT 3X!",
      "LOCKED: PWR 75 - OR THROW/ULT 3X!",
      "LOCKED: PWR 115 - OR THROW/ULT 3X!",
      "LOCKED: PWR 160 - OR THROW/ULT 3X!"
  };
  private static final String[] BARRIER_TIER_LOCK_ALERTS = {
      "LOCKED: WEST HV FENCE - NEED PWR 20",
      "LOCKED: CANYON GRID - NEED MUSTAX T2 (PWR 42)",
      "LOCKED: BOOM TOWN - NEED HORNET T3 (PWR 75)",
      "LOCKED: AREA 51 - NEED TALONATOR T4 (PWR 115)",
      "LOCKED: DEEP VAULT - NEED XENOCLAW T5 (PWR 160)"
  };
  ```
- **Verified Power Overlap Matrix (Track A1 Formula — `YES` on ALL 4 Ship Transitions):**

| Tier / Hull | `BasePWR` | Barrier `PWR` | Stock `PWR` (Upgrader) | Stock `PWR` (Hoarder) | Prev Ship 50%+Mod+RC | True Overlap (`Prev50% > StockNext`)? |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| `T1 SCOUT` | `10` | `20` (`B1`) | `10` | `10` | `—` | `N/A` |
| `T2 MUSTAX` | `22` | `42` (`B2`) | `37` | `22` | `45` | **`YES` (`45 > 37`)** |
| `T3 HORNET` | `40` | `75` (`B3`) | `65` | `44` | `72` | **`YES` (`72 > 65`)** |
| `T4 TALONATOR` | `62` | `115` (`B4`) | `104` | `70` | `110` | **`YES` (`110 > 104`)** |
| `T5 XENOCLAW` | `88` | `160` (`B5`) | `147` | `100` | `149` | **`YES` (`149 > 147`)** |
| `T6 SOLARIS-0` | `124` | `APEX` | `200` | `166` | `192` | Apex Endgame Chassis (`270` max!) |

*(Every stock `T2..T5` arrives `5–13 PWR` below its matching barrier, making `THROW/ULT 3X` a genuine skill shortcut on the **correct** hull tier — never a ship-skip exploit!)*

### 8.2 Locked Ship Hull, Module, Ammo, Upgrade & Global Sink Tables (`ShipBridge.java`)

```java
// ShipBridge.java — Locked v9 Costs
public static final int SHIP6_COST_BASE = 96000;
public static final int[] BASE_SHIP_COSTS   = { 0, 5200, 15500, 32000, 58000, 96000 }; // T2..T5=110,700; T6=96,000
public static final int[] BASE_WEAPON_COSTS = { 450, 1000, 1800, 3200, 5200, 9500 };   // sum = 21,150
public static final int[] AMMO_COSTS        = { 250, 300, 380, 460, 550, 650 };        // packs: {4,4,4,4,5,5}

// ShipBridge.buildPowerupCosts() — Re-priced Global Sinks (Zero 40h Trap!)
// [0] MoreCrystals (8 lv, sum = 30,400): +5%->3% spawn rate (65..100%) AND +3%/lv physical pickup value (+24% @ Lv.8)!
// [1] ExtraLives   (2 lv, sum = 6,500)
// [2] ReactorCore  (4 lv, sum = 18,400): +5 PWR/lv, -8%/lv Module CD (max -32%; -36% combined hard cap w/ RELIC_1!)
public static int[][] buildPowerupCosts() {
    return new int[][] {
        new int[] { 400, 800, 1400, 2200, 3400, 5000, 7200, 10000 },
        new int[] { 2000, 4500 },
        new int[] { 1000, 2400, 5200, 9800 }
    };
}
```

- **65-Pip Stat Upgrade Matrix (`ShipBridge.buildUpgradeCosts()`):** Unchanged (`S0=4,900`, `S1=11,450`, `S2=19,600`, `S3=31,200`, `S4=57,650`, `S5=120,200`; total `245,000 CR`).
- **`More Crystals` ROI Proof (`+3%/lv` pickup value + `cCrystalSpawnPerc` `65..100%`):**
  - `Lv.1 (400 CR)`: `+7.23%` eff gain -> **`0.37h`** payback | `Lv.2 (800)`: **`0.78h`** | `Lv.3 (1,400)`: **`1.44h`** | `Lv.4 (2,200)`: **`2.37h`** | `Lv.5 (3,400)`: **`3.83h`** | `Lv.6–8 (5k/7.2k/10k)`: Apex long-tail sinks (`6.60h..15.95h`).
- **Max HP & Combat Safety Caps (`ShipBridge.java` + `RebornShipSystems.java`):**
  - `getShipHealth()` adds `RebornOps.getRelicBonusMaxHp()` (`+10` from `RELIC_3`, `+12` from `RELIC_4` -> max `+22 HP`).
  - `getMaxPossibleShipHealth()` updates from `458 << 16` -> **`480 << 16`** (`370 base + 4*22 shield + 22 relics`).
  - Combined Module CD reduction (`ReactorCore` `-8%/lv` max `-32%` + `RELIC_1` `-6%`) **hard-capped at `-36%`** (EMP `4.80s > 3.5s` stun; Gravity Well `33.8% <= 45%` uptime).
  - `RELIC_5` speed/chain agility (`+5%`) strictly respects boss cruise speed cap (`<= 1.05x`).

### 8.3 Combined Blueprint (`-25%`) × Trade-In (`-20% / -32%`, Cap `-48%`) Hull Price Matrix

- **Exact Formula (`ShipBridge.getEffectiveShipCost(int s)`):**
  - Sequential unlock required: `s == 0 || shipUnlocked[s - 1]` (Track A1).
  - `bpPct = RebornOps.getBlueprintDiscountPct(s)` (`25` when `3/3` fragments owned, else `0`).
  - `tiPct = getTradeInDiscountPct(s)` (`20` if prev ship `>= 50%` pips, `32` if prev ship `100%` pips, else `0`).
  - Multiplicative combined factor: `mult = (100 - bpPct) * (100 - tiPct)` -> effective discount `effDiscPct = min(48, 100 - (mult + 50) / 100)`.
  - Rounded to nearest `50 CR`: `cost = ((BASE_SHIP_COSTS[s] * (100 - effDiscPct) / 100) + 25) / 50 * 50`.

| Hull | Sticker Cost | BP Only (`-25%`) | BP + 50% Trade-In (`-40%`) | BP + 100% Trade-In (`-48%` Cap) | Prev Ship 50% Pip Cost | Extra Trade-In Cash Saved |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| `T2 MUSTAX` | `5,200` | `3,900` | **`3,100`** | `2,700` | `1,750` | `+800 CR` |
| `T3 HORNET` | `15,500` | `11,650` | **`9,300`** | `8,050` | `3,500` | `+2,350 CR` |
| `T4 TALONATOR` | `32,000` | `24,000` | **`19,200`** | `16,650` | `7,200` | `+4,800 CR` |
| `T5 XENOCLAW` | `58,000` | `43,500` | **`34,800`** | `30,150` | `11,600` | `+8,700 CR` |
| `T6 SOLARIS-0` | `96,000` | `72,000` | **`57,600`** | `49,900` | `19,650` | `+14,400 CR` |
| **Total (`T2..T6`)** | **`206,700`** | **`155,050`** | **`124,000`** | **`107,450`** | **`43,700`** | **`+31,050 CR` (+ `51,650 BP` = `82,700` saved!)** |

### 8.4 Locked Zero-Inflation Income Ledger, Road Drops & Scaling Rules

1. **Trimmed 22-Stage Campaign Bounties (`CampaignManager.STAGE_BOUNTIES` — `40,000 CR` total, down from `93,450 CR`):**
   ```java
   public static final int[] STAGE_BOUNTIES = {
       350, 550, 900,             // Ch.1 (1A..1C = 1,800)
       650, 800, 950, 1800,       // Ch.2 (2A..2D = 4,200)
       900, 1100, 1300, 2500,     // Ch.3 (3A..3D = 5,800)
       1300, 1600, 1900, 3600,    // Ch.4 (4A..4D = 8,400)
       2000, 2200, 2500, 3300,    // Ch.5 (5A..5D = 10,000)
       2200, 2600, 5000           // Ch.6 (6A..6C = 9,800)
   };
   public static final int[] REMATCH_BOUNTIES    = { 1500, 2200, 3200, 4800 };          // +8%/Apex rank
   public static final int[] APEX_TRIAL_BOUNTIES = { 3000, 4200, 5800, 7800, 10500 };   // sum = 31,300
   ```
2. **Side Ops, Underground Secrets & Story Twists (`56,100 CR` Base + up to `+1,500 CR` Optional Clean Execution Bonus — Exact Direct `grantOpsCrystals()`):**
   - `12 Side Ops`: `700 + 900 + 1,400 + 1,700 + 2,200 + 2,600 + 3,400 + 3,800 + 4,500 + 4,800 + 5,200 + 5,800 = 37,000 CR`
   - `Optional Clean Execution Mastery Pool (4 Ops)`: `OP_1_1 (+250) + OP_2_1 (+350) + OP_6_1 (+450) + OP_6_2 (+450) = +1,500 CR max` (NEVER causes hard failure; typical player claims `~50% = +700 CR`)
   - `4 Underground Secrets`: `600 + 1,400 + 2,200 + 3,200 = 7,400 CR`
   - `5 Chapter Story Twists`: `1,200 + 1,600 + 2,400 + 3,000 + 3,500 = 11,700 CR`
   - **Rule:** Paid 100% via exact direct `grantOpsCrystals()` (zero Fleet Mastery inflation -> preserves tight T6 Solaris-0 transition at `59,780 CR` vs `57,600 CR`, leaving `1,630 CR` for Apex I–V!).
3. **Fleet Mastery & Pickup Scaling (`ShipBridge.java` + `RebornShipSystems.java`):**
   - `FLEET_MASTERY_CRYSTAL_PCT_PER_PIP = 2`, **`FLEET_MASTERY_CRYSTAL_CAP_PCT = 60`** (tightened from v5's `+80%` to kill late-game inflation!).
   - Combined Physical Pickup Multiplier = `100% + FleetMastery (<=60%) + MoreCrystals (lv*3%, <=24%) + PirateJammer (10%) + RELIC_2 (8%)`.
   - Applies strictly to: **all physical crystal pickups**, **military kill bonuses** (`Tank/SAM +45`, `Chopper +55`, `Fighter Jet +65` — Track A killable!), and **Boss / Rematch homing Blue crystal showers** (`4 / 5 / 6 / 8` Blue x `250 CR`).
4. **Road Traffic Crystal Drops (`SpawnerManager.crystalSpawnTable[31/32]` — fixing `E-09` zero-drop roads):**
   - Index `31` (`eClassRoadCar`): `{ 50, 8, 0, 0 }` (`~5.9 CR` avg @ `65%` spawn rate).
   - Index `32` (`eClassRoadArmyCar`): `{ 40, 25, 4, 0 }` (`~17.2 CR` avg @ `65%` spawn rate).
5. **Radio Dale 51.9 FM (`RebornNpcWorld.java`, Track A3):**
   - First clear per save: **`900 CR`** (`+400` Shack + `+500` Dale) + permanent `PIRATE JAMMER` (`-18%` AA turn, `+10%` physical crystal yield).
   - Repeat clears: capped at **`+50` Shack + `+50` Dale = `100 CR`** + `15s` Overdrive buff (`171 CR/min` ceiling -> strictly slower than normal combat!).

### 8.5 `sim_progression_v9b.py` Verification Scorecard, Income Share & 5-Strategy Verdict

Verified directly via `python scratch/reborn/design/REVISION_V9/sim_progression_v9b.py` (**`EXIT_CODE = 0`** — synced 1:1 with Step 1 rewritten 12 non-farm Ops, `+1,500 CR` Clean Execution pool [`0%` Cas / `50%` Typ / `100%` Eff], and 4 true ability-gated Secrets!):

| Gate | Requirement (`#323`, `#341`) | Verified v9b Result | Status |
| :--- | :--- | :--- | :---: |
| **GATE 1** | Typical Ch.1–6 duration in **`3.5 – 4.5h`** (`210 – 270m`) | **`223.2m (3.72h)`** (`61` runs, `5` wipes, `24/24` content, `6/6` Relics, `15/15` BP) | **`PASS`** |
| **GATE 2a** | Casual Ch.1–6 duration **`<= 5.5h`** (`330m`) | **`300.1m (5.00h)`** (`77` runs, `11` wipes, `24/24` content) | **`PASS`** |
| **GATE 2b** | Efficient Ch.1–6 duration **`>= 2.8h`** (`168m`) | **`181.7m (3.03h)`** (`59` runs, `2` wipes, `24/24` content, `100%` Clean Bonuses `+1,500 CR`) | **`PASS`** |
| **GATE 3** | Max Ch.1–6 drought without new reward/unlock/Op/Secret/Twist **`<= 10.0m`** | **Typical `9.1m`** (`OP 3-2`), **Efficient `7.5m`** (Casual `12.3m` incl. wipe retry; down from v8 `33.5m`!) | **`PASS`** |
| **GATE 4** | `smart_upgrader` strictly faster than `hoarder_legal` | **`223.2m (3.72h)` vs `246.2m (4.10h)`** (**`-23.0m`** faster to Ch.6/Solaris-0, **`-26.0m`** faster to Apex V!) | **`PASS`** |
| **GATE 5** | `smash3x_rusher` CANNOT skip ships (`tier >= BARRIER_REQ_TIER[i]`) | Owns **`[0, 1, 2, 3, 4, 5]`** (`306.8m / 5.11h`, `11` wipes — strictly PWR-shortage option!) | **`PASS`** |
| **GATE 6** | `dale_exploiter` pace advantage **`<= +5.0%`** | **`+0.00%`** (`223.2m` vs `223.2m` — Dale repeat loop completely neutralized!) | **`PASS`** |

#### 5-Strategy Head-to-Head Showdown (Typical Skill Profile)

| Strategy | Ch.1–6 Time | Solaris-0 Unlock | Apex V Clear | Wipes | Max Drought (Ch.1–6) | Ships Owned | End Bank |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **`smart_upgrader`** | **`223.2m (3.72h)`** | **`223.6m`** | **`286.2m`** | `5` | **`9.1m`** | `[0,1,2,3,4,5]` | `73,115 CR` |
| `maxer_28` (100% pips) | `228.0m (3.80h)` | `244.2m` | `295.0m` | `5` | `8.4m` | `[0,1,2,3,4,5]` | `41,013 CR` |
| `hoarder_legal` | `246.2m (4.10h)` | `246.6m` | `312.2m` | `5` | `9.0m` | `[0,1,2,3,4,5]` | `201,557 CR` |
| `smash3x_rusher` | `306.8m (5.11h)` | `307.2m` | `379.0m` | `11` | `12.9m` | `[0,1,2,3,4,5]` | `188,417 CR` |
| `dale_exploiter` | `223.2m (3.72h)` | `223.6m` | `286.2m` | `5` | `9.1m` | `[0,1,2,3,4,5]` | `73,115 CR` |

#### Chapter-by-Chapter Income Share & Milestone Pacing (Typical `smart_upgrader`)

| Chapter | Clear Min | Ships / Barriers Cleared | Amb+Dale | Story Bnty | Ops/Sec/Tw | Combat+Boss | Total CR | Amb% | Story% | Ops+Cmb% |
| :--- | :---: | :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **Ch.1** | `22.0m` | `B1 @ 9.9m`, `T2 Mustax @ 26.9m` | `6,143` | `1,800` | `2,450` | `1,979` | `12,372` | `49.7%` | `14.5%` | `35.8%` |
| **Ch.2** | `60.8m` | `B2 @ 26.9m`, `T3 Hornet @ 66.2m` | `4,837` | `4,200` | `5,700` | `7,696` | `22,433` | `21.6%` | `18.7%` | `59.7%` |
| **Ch.3** | `105.1m` | `B3 @ 66.2m`, `T4 Talonator @ 110.2m` | `9,090` | `5,800` | `8,600` | `14,501` | `37,991` | `23.9%` | `15.3%` | `60.8%` |
| **Ch.4** | `150.7m` | `B4 @ 110.2m`, `T5 Xenoclaw @ 155.8m` | `12,781` | `8,400` | `12,800` | `21,412` | `55,393` | `23.1%` | `15.2%` | `61.8%` |
| **Ch.5** | `187.3m` | `B5 @ 160.2m`, `RC Lv.4 @ 183.9m` | `12,372` | `10,000` | `12,300` | `21,375` | `56,046` | `22.1%` | `17.8%` | `60.1%` |
| **Ch.6** | `223.2m` | `Archon @ 223.2m (59,780 CR)` -> **`T6 Solaris-0 @ 223.6m (-57,600 CR, 1,630 left)`** | `5,817` | `9,800` | `14,950` | `15,558` | `46,124` | `12.6%` | `21.2%` | `66.1%` |
| **Ch.1–6 Sum** | **`3.72h`** | **`24/24` Content, `6/6` Relics, `15/15` BP** | **`51,040 (22.2%)`** | **`40,000 (17.4%)`** | **`56,800 (24.7%)`** | **`82,521 (35.8%)`** | **`230,359`** | **`22.2%`** | **`17.4%`** | **`60.5%`** |
| **Apex I–V** | `286.2m` | `Solaris Module + Pip 1..12 (PWR 270)` | `12,155` | `31,300` | `0` | `159,030` | `202,485` | `6.0%` | `15.5%` | `78.5%` |

### 8.6 Step-2 Code Implementation Handoff Map (By File Owner — Feasibility Verified `#348`, `#349`)

| Owner | Files Touched in Step 2 | Exact Spec Sections to Implement |
| :--- | :--- | :--- |
| **`@ops-engineer`** | `RebornOps.java` (new), `reborn_ops.bin`, `reborn_ops_runstate.bin` | Sections `2`, `3`, `4`, `5`, `6`, `7.3` (12 non-farm Ops across all 8 archetypes w/ Clean Bonuses & soft-resets, 4 true ability-gated Secrets w/ teaser toasts & zero dwell bypass, 15 BP Fragments w/ dynamic `<K>/3` & `+500 CR` salvage, 6 Relics, 5 Story Twists, `1x/run` Intra-Campaign Rematch guard, zero-alloc beacon & relic getters) |
| **`@campaign-engine-dev`** | `CampaignManager.java`, `CampaignHud.java`, `CampaignBridge.java`, `RebornNpcWorld.java` | Sections `1.1`, `1.2`, `2.1` (generalized `CampaignHud` additive light pillars/rings/HVT chevrons), `5.1` (`REMATCH: ` banner fix + Nightshade suppression on `5A/6A/6B/6C`), `7.1` (`2A/3A/4A` gate skirmishes), `7.2` (6-sector naming), `8.1` (`BARRIER_REQ_PWR {20,42,75,115,160}` + synced wall tags/alerts + `MAP_DROP_ZONE_COSTS {0,600,0,4500,8500}`), `8.4` (`STAGE_BOUNTIES` 40k) |
| **`@ship-mechanics-dev`** | `ShipBridge.java`, `RebornShipSystems.java` | Sections `4.1`–`4.2` (BP `-25%` × Trade-In `-20%/-32%` cap `-48%` + Hangar `BP` badge + Relic getters for HP/DR/CD/Boost/Throw/Loot/Speed + `onModuleImpact`/`onClawGrab`/`onClawRelease` hooks into `RebornOps`), `8.2` (`BASE_SHIP_COSTS`, `BASE_WEAPON_COSTS`, `AMMO_COSTS`, `buildPowerupCosts()`, `MoreCrystals +3%/lv` pickup value, `480 << 16` max HP), `8.4` (`FLEET_MASTERY_CRYSTAL_CAP_PCT = 60`) |
| **`@reborn-integrator`** | `PlatformBridge.java`, `SpawnerManager.smali` | Sections `7.3` (`SLOT_WIPE_BASE_FILES` add `reborn_ops.bin`/`reborn_ops_runstate.bin`), `8.4` (`SpawnerManager.crystalSpawnTable[31]={50,8,0,0}`, `[32]={40,25,4,0}`) |
