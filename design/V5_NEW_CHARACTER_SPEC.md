# GRABATRON: REBORN v5 — ORIGINAL CHARACTER, LANDMARK BUILDING & SIDE-QUEST SPECIFICATION

> **Owner:** `@character-designer` (Lead Character & World-Building Architect)  
> **Downstream Consumers:** `@art-asset-director` (7 POT WebP sprites/portrait), `@boss-ai-dev` (`RebornNpcWorld.java` + `NpcBridge.java`), `@campaign-engine-dev` (`CommsDialogUI` Speaker 5, `CampaignManager` v4 side-quest persistence, `CampaignHud` radar blip & dossier line), `@reborn-integrator` (1-line `GameScreen.smali` depth hook + `RebornGfx` slots `322..328`), `@visual-playtest-qa` (`QA_SCENE_NEW_CHARACTER_BUILDING.png`)  
> **Creative Mandate:** An unforgettable, genuinely funny, claw-first playable original character + custom animated Nevada landmark building + trackable side mission + permanent perk that fits Grabatron's dark-comedy retro sci-fi world like a native feature — zero passive reskins, zero invasive vanilla spawner hacks, 100% verified against `level1.bin` and OpenGL ES 1.1 budgets.

---

## 1. ORIGINAL CHARACTER CONCEPT & ECLIPSE CONSPIRACY LORE

### 1.1 Identity & Silhouette — **"RADIO DALE" (`DALE "FREQUENCY" GARRETT`)**
Every existing ground human in Grabatron (Farmers, Cops, Soldiers, Commandos, Civilians, Scientists, Politicians) wears muted earth/blue/olive tones and **flees in terror** from your saucer. **RADIO DALE** inverts BOTH the silhouette and the AI:

| Attribute | Canonical Specification |
| :--- | :--- |
| **Display Name / HUD Callsign** | `RADIO DALE 51.9` |
| **Speaker Constant / ID** | `CommsDialogUI.SPEAKER_DALE = 5` (`NUM_SPEAKERS: 5 -> 6`) |
| **Portrait Key (`RebornGfx`)** | `portrait_dale` (`256x256` opaque `.webp`, slot `328`) |
| **Faction & Accent Color** | **Pirate Truth Radio (`STATION 51.9 FM`)** — Phosphor-Lime **`0xFF39FF88`** |
| **Signature Silhouette** | **Tall gleaming silver origami Tin-Foil Pyramid Cone Hat** (with crooked wire spire + blinking amber LED), oversized glowing lime-green **night-vision/oscilloscope goggles**, bright **high-vis safety-orange desert utility vest** over dusty flannel, jury-rigged CB battery backpack, waving a **chrome pirate bullhorn** straight UP at your saucer! |
| **World Scale (`16.16 FP`)** | **`4.0m x 4.0m`** (`262144` FP — ~`32x32` logical px at 1x zoom; slightly taller crest than vanilla `3.4m` humans due to his iconic silver foil pyramid cone, reading instantly on mobile screens without looking giant-scale). |
| **Personality & Voice** | Manic, gleeful, fast-talking desert pirate DJ who spent 12 years screaming alien conspiracies on AM/FM — and is **ecstatic** to finally be proven right when UNIT-09 hovers over his sheep pasture! Treats abduction like the scoop of a lifetime. |

### 1.2 Direct Lore Tie-In to *Protocol Eclipse*
- **Twelve Years Before UNIT-09:** Dale Garrett was a junior telemetry technician at **Area 51** until he accidentally wired a break-room oscilloscope into an unshielded basement grounding pipe — and picked up **40-year-old buried Precursor harmonic static (`ARCHON-ZERO`)** pulsing beneath the Deep Vault!
- **Banished by Director Kane:** Kane confiscated Dale's badge, erased his personnel file, declared him a desert crank, and dumped him west of the SAM Wall in **Nevada Pastures**.
- **Station 51.9 FM (`THE TINFOIL TRUTH`):** Dale built **`PARANOIA RADIO SHACK`** out of a corrugated tin trailer, car batteries, copper lightning coils, and a **stolen Meridian motorized parabolic Signal Dish** bolted to the roof. For a decade, local farmers laughed off his midnight broadcasts (*"THEY DUG UP A GOLDEN SHIP! KANE LOCKED FIVE ALIENS IN THE BASEMENT!"*) — until UNIT-09 drops straight out of Nevada's blue sky above his pasture!
- **The Comedy Payoff:** Unlike every terrified human in Nevada, Dale **sprints TOWARD your saucer** waving his bullhorn to livestream you on `51.9 FM`, mocking Director Kane on open frequencies — until his own triple-ply Reynolds Faraday Cone accidentally bounces your abduction beam!

---

## 2. COMPLETE COMMS SCRIPT (8 TRANSMISSIONS — STRICT UNIVERSAL BITMAPFONT ASCII)

Every in-game string below obeys Grabatron's universal BitmapFont ASCII contract (`ALLOWED: [space] ! # $ % & ' ( ) * + , - . / 0-9 : ; < = > ? @ A-Z [ ] _`; ZERO `|`, `"`, `\`, `~`, lowercase, Unicode, or Cyrillic; max **2 lines x 58 chars**).

```yaml
- id: DALE_DISCOVER
  speaker: SPEAKER_DALE
  portrait: portrait_dale
  trigger: First time player enters within 28m of PARANOIA RADIO SHACK (tile 231)
  hold_sec: 5.2
  priority: false
  line1: LIVE ON 51.9 FM! I KNEW IT! SAUCER OVER THE SHEEP FIELD!
  line2: SUCK ON THAT, DIRECTOR KANE! BEAM ME UP, SPACE PAL!

- id: DALE_TINFOIL_BLOCK
  speaker: SPEAKER_DALE
  portrait: portrait_dale
  trigger: First time player pulls Dale toward saucer hull while Tin-Foil Shield is ON
  hold_sec: 5.4
  priority: true
  line1: HA! TRIPLE-PLY REYNOLDS FOIL! YOUR BEAM BOUNCED RIGHT OFF!
  line2: WRECK MY SHACK OR WHIP-SLAM ME TO KNOCK THIS CONE LOOSE!

- id: DALE_DISH_RIPPED
  speaker: SPEAKER_DALE
  portrait: portrait_dale
  trigger: Player grabs and rips the rotating Signal Dish off the Shack roof
  hold_sec: 4.8
  priority: false
  line1: HEY! PUT MY ROOF DISH DOWN! THAT COST SIXTY BUCKS AT JUNK!
  line2: WATCH WHERE YOU HURL IT - IT IS WIRED TO CAR BATTERIES!

- id: DALE_SHACK_WRECKED
  speaker: SPEAKER_DALE
  portrait: portrait_dale
  trigger: PARANOIA RADIO SHACK collapses into smoking ruin (Side-Quest Step 1)
  hold_sec: 5.0
  priority: true
  line1: MY SHACK! MY TAPE DECK! TEN YEARS OF AREA 51 BOOTLEGS!
  line2: WAIT - THAT BLAST BLEW MY FOIL SHIELD! MY BRAIN IS OPEN!

- id: DALE_HAT_KNOCKED
  speaker: SPEAKER_DALE
  portrait: portrait_dale
  trigger: Player knocks Dale's Tin-Foil Shell flying via Whip-Slam before wrecking Shack
  hold_sec: 4.8
  priority: true
  line1: WHOA! MY TRIPLE-PLY FOIL SHELL FLEW OFF! BRAIN EXPOSED!
  line2: LIFT ME UP TO YOUR HULL! LIVE INTERVIEW ON 51.9 FM!

- id: DALE_ABDUCTED_FIRST
  speaker: SPEAKER_DALE
  portrait: portrait_dale
  trigger: First-ever live abduction of Dale (SIGNAL BREAKER COMPLETE -> PIRATE JAMMER unlocked)
  hold_sec: 5.6
  priority: true
  line1: WOOHOO! BROADCASTING LIVE FROM INSIDE AN ALIEN SAUCER!
  line2: HIJACKED KANE'S AA GRID! PIRATE JAMMER PERK UNLOCKED!

- id: DALE_KANE_CAMEO
  speaker: SPEAKER_KANE
  portrait: portrait_kane
  trigger: Queued immediately after DALE_ABDUCTED_FIRST (Director Kane loses his mind)
  hold_sec: 5.2
  priority: false
  line1: WHO GAVE THAT KOOK AN ALIEN UPLINK?! MY AA GRID IS FRIED!
  line2: SHOOT DOWN THAT SAUCER BEFORE HE LEAKS THE BUNKER CODES!

- id: DALE_OVERDRIVE_REPEAT
  speaker: SPEAKER_DALE
  portrait: portrait_dale
  trigger: Subsequent sandbox runs when player re-abducts Dale -> 15s PIRATE RADIO OVERDRIVE
  hold_sec: 4.8
  priority: true
  line1: 51.9 FM BACK ON AIR! SCRAMBLING ALL ENEMY MISSILES NOW!
  line2: FOLLOW MY SONAR PINGS FOR HIDDEN NEVADA CRYSTAL STASHES!
```

---

## 3. CUSTOM INTERACTIVE ANIMATED LANDMARK BUILDING (`PARANOIA RADIO SHACK`)

### 3.1 Binary-Verified `level1.bin` Placement (Zero Collisions, Organic Discovery!)
Direct binary inspection of `scratch\apktool_out\res\raw\level1.bin` (`1149 x 42` tiles, `128` map-px/tile = `16.0m`/tile, `mapFloorData[0..9]`, `boundsMapCode[0]`, and `TiledLevel.startPoints[0]`) confirms the **single best flat open-sky meadow in Sector I**:

| Coordinate Parameter | Exact Verified Value | Proof & Gameplay Rationale |
| :--- | :--- | :--- |
| **Tile Coordinate** | **`SHACK_TILE_X = 231`** (center of flat span `tx = 228..233`) | **6 contiguous dead-flat grassy tiles (`96m` wide)** inside Sector I (`Farm` area `172..396`, strictly between Barrier B1 `tx=112` and Barrier B2 `tx=430`). |
| **World X (`16.16 FP`)** | **`242,745,344`** (`TiledLevel.tileCentreToWorldX(231)` = `3,704.0m`) | Literally **16 tiles (`256m`) EAST of first-run player spawn** (`startPoints[0][5] = tile (215, 10)`) and directly on the flight line to Stage 1A (`STAGE_TARGET_TILE_X[0] = 260`) — players spot it organically within their **first 1–3 minutes** AND pass it every time they return to Sector I! |
| **Verified Ground Surface Y** | **`mapY = 1856`** across `tx = 229..233` (`floor = [1856, 1856, 1856, 1856]`, `0px` slope!) -> **`fpGroundY = 15,204,352`** (`232.00m`, `tileY = 14.50`) | Runtime `NpcBridge.getTerrainGroundY(shackX)` dynamically queries `TiledLevel.getFloorWorldSpace(shackX, 14 << 20)` with fallback `15204352` so the shack base sits **0.0px flush** on grass with zero floating or clipping! |
| **Vanilla Clearance Audit** | **ZERO static buildings, trees, caves, or ceilings in `tx = 228..233`!** | Nearest trees: `TreeLargeA` at `tx=226` (`80m` W) & `TreeLargeB` at `tx=234` (`48m` E). Nearest building: `Farmhouse` at `tx=238` (`112m` E) with a parked `Car` at `tx=240` (ready ammo to throw into the Shack!) and grazing `Sheep` at `tx=229, 233` for instant Grabatron slapstick! |

### 3.2 Visual States, Animated Moving Parts & Procedural Broadcast VFX
1. **Intact Shack (`bldg_radio_shack.webp` `512x256` POT -> drawn `18.0m x 9.0m` = `1,179,648 x 589,824` FP):**
   - Grounded so sprite bottom aligns flush with `fpGroundY` (`centerY = fpGroundY - (shackH >> 1) + groundSinkPad`, where `groundSinkPad = 19661` = `0.30m` so the sandbag foundation hugs the turf cleanly).
   - Corrugated tin & sun-bleached desert timber pirate trailer-bunker with hazard-amber stripes, glowing phosphor-lime CRT oscilloscope window, copper grounding coils, stacked car batteries, and a central steel rooftop mast mount socket at `(shackX, shackY - 432538)` (`6.6m` above ground).
   - **Shack Integrity:** `100 HP` (destroyed in **1 hit** by throwing its own ripped Signal Dish, **2 hits** by thrown cars/boulders/sheep-flings, or **1–2** Ship Tactical Module blasts). Once damaged (`0 < hp < 100`), renders a sleek compact `44x5 px` amber health bar floating cleanly above the mast + light damage sparks (`Effects 23`).
2. **Animated Rotating & Detachable Rooftop Signal Dish (`bldg_radio_dish.webp` `256x256` POT -> drawn `5.2m x 5.2m` = `340,787` FP):**
   - **Mounted State (`DISH_MOUNTED`):** Anchored cleanly at roof mast pivot `(shackX, fpGroundY - 432538)`. Continuously **sweeps smoothly left-to-right (`±42°` sinusoidal radar sweep @ `0.45 Hz`)** when idle, accelerating into an **excited continuous `360°` spin (`1.1 rev/s`)** whenever the player saucer enters within `38m`!
   - **Blinking Aviation Beacon:** Crisp red-amber LED beacon at mast tip (`g.fillRect` `3x3` core + `7x7` additive crimson glow pulsing at `1.2 Hz`).
   - **Pulsing Broadcast Wave Arcs:** While Shack is intact & Dish is mounted (and player within `40m`), emits **3 staggered expanding phosphor-lime / cyan radio wave arcs** (`0xAA39FF88` -> `0x0038E8FF`) upward from the Dish focus using batched `g.drawLine` (`3 arcs x 6 segs = 18 lines` total -> `< 1.8%` of OpenGL ES 1.1 `Line2D` pool!).
   - **Ripped / Throwable Claw Toy State (`DISH_GRABBED` -> `DISH_THROWN`):** See Section 4.2!
3. **Wrecked Smoking Ruin State (`bldg_radio_shack_ruin.webp` `512x256` POT -> drawn `18.0m x 9.0m`, pixel-locked 1:1 footprint!):**
   - On collapse: triggers `Effects 2` (`ePresetLargeExplosion`) + `Effects 3` (`ePresetSmokeCloud`) + `Effects 22` (`ePresetNeonSpark`) + `SoundBank.sfxPlay(132, false, 100, 0)` (`sfxImpactBuildingCollapse1`) + screen shake (`GameScreen.game.shakeCamera` or hit-stop)!
   - Emits gentle rising black rubble smoke (`Effects 14`/`15`, every `0.95s` while player within `40m`) + sporadic crackling cyan sparks (`Effects 46`, every `1.8s`).
   - Spawns **`+150 CR` crystal payout** (3 Green crystals via `ObjCrystal.spawnAtSafeRandomPos` or direct safe award) and triggers the Shack-Blast Tin-Foil Pop on Dale!

---

## 4. SIGNATURE CLAW-FIRST GAMEPLAY MECHANIC (100% NATIVE CLAW + WHIP PARITY)

### 4.1 Ground AI — The Anti-Civilian Fanboy
- **Patrol & Fanboy Chase (`DALE_GROUND`):**
  - Unlike fleeing vanilla humans, when the player saucer is within `42m` horizontally of the Shack (`tx = 231`), Radio Dale **sprints TOWARD `player.fpPos[0]`** at **`9.5 m/s`** (`622592` FP, clamped strictly to his safe flat pasture arena `[shackX - 34m .. shackX + 34m]` so he NEVER clips cliffs or trees!).
  - When directly beneath the saucer (`|dx| <= 4.0m`), he halts, faces the saucer, and **waves his chrome bullhorn frantically** (`npc_dale_walk1` <-> `npc_dale_walk2` at `4.5 Hz`, subtle `±1px` excited hop!). While sprinting, swaps `walk1` <-> `walk2` at `7.5 Hz` with `flipX = !facingRight` (sprites drawn facing RIGHT!).
  - Every `3.4s` while his Shack is intact & player is within `32m`, Dale broadcasts a cheeky harmless green-amber **"TINFOIL PING"** pulse ring upward (visual cue & comedic telegraph — zero unfair unavoidable chip damage!).

### 4.2 Dual Shadow-Proxy Claw Toys (Zero-Smali Native Physics Parity!)
Using the exact same bytecode-verified **Shadow Grabbable `ObjInteractive(eTypeA51Crate)` Proxy** pattern proven in `BossBridge.java` (`hidden = true`, `numHitsToDestroy = 99`, registered in `BossBridge.isBossProxyObj()` so `ShipBridge.canClawLiftObj()` AND `@touch-physics-engineer`'s v5 1:1 Virtual Touchpad Right Stick whip-slingshot work **100% natively!**):

| Interactive Toy | Proxy Mass | Grab Condition | Signature Claw Payoff |
| :--- | :---: | :--- | :--- |
| **1. Rooftop Signal Dish (`DISH_MOUNTED -> DISH_GRABBED -> DISH_THROWN`)** | `104858` (`1.6` crisp medium throw) | Open claw (`chainState 1/2`, `clawState 0`, `grabbedObj == null`) within `grabR + 2.4m` of mounted Dish. | **RIP!** Detaches Dish with `sfxBillboardRip = 59` + `Effects 22/37` + `DISH RIPPED!` callout + `DALE_DISH_RIPPED` comms! **Whip-throw Dish into Shack -> instant `100 HP` `DISH OVERLOAD!` one-shot collapse!** OR **whip-throw Dish into cops/cars/helicopters -> `12m` Pirate EMP Shock Burst** (`Effects 38 + 46`, stuns ground/air units `3.0s`, `+500 PTS`!) before shattering! |
| **2. Radio Dale (`DALE_GROUND -> DALE_GRABBED -> DALE_THROWN`)** | `39322` (`0.6` snappy light whip!) | Open claw within `grabR + 1.8m` of Dale (ground OR dizzy!). | **CLAMP!** Plays `sfxClawGrabSoft1 = 85` + `sfxRedneckPickedUpByUFO = 138`. Dale switches to **`npc_dale_flail.webp`** with lively `±18°` sinusoidal flailing wobble! Works identically on Touch AND Ritmix Gamepad! |

### 4.3 The Signature Twist — Tin-Foil Faraday Shield (`hatOn`) & Live Abduction
1. **Shielded State (`hatOn == true`):**
   - While Dale's **Tin-Foil Shield** is intact, pulling him up toward your saucer belly (`dist(dale, player) <= 5.4m` while `DALE_GRABBED` and chain retracting/short) triggers **`TINFOIL BLOCKED!`**:
     - Visible jagged silver-cyan static arc (`g.drawLine` bolt + `Effects 36 + 46`) snaps between saucer belly and Dale's crown!
     - Plays `sfxNo = 145` + `sfxNeonRip = 80`, pops floating world text **`TINFOIL BLOCKED!`**, queues `DALE_TINFOIL_BLOCK` comms (once per run), and nudges the chain downward (never deleting Dale — encouraging the player to **whip-throw him** OR **wreck his Shack**!).
2. **Two Skillful Ways to Pop His Tin-Foil Shell (`hatOn: true -> false`):**
   - **Method A — Whip-Slam / Toss Dale Once:** Grab Dale and **whip-throw or drop him** (`releaseSpeed >= 12 m/s` OR peak fall height `>= 4.5m`!). On impact with ground, Shack, vehicle, or wall:
     - **BONK!** Plays `sfxImpactBodyOnGround1 = 8` + `sfxGlassBottleSmash1 = 70` (metallic foil crinkle!).
     - **Zero-Softlock Guarantee:** Dale is **100% indestructible / non-lethal** (comedic cartoon durability!). He bounces onto his feet in **`DALE_DIZZY`** (`1.8s` with 3 orbiting golden cartoon stars above his head!), AND his **gleaming silver faceted Tin-Foil Cone Shell launches spinning skyward** (`hatParticle` flying in a high parabolic arc with white metallic glints & `Effects 45 + 46` for `2.2s`)!
     - Pops **`TINFOIL SHIELD POPPED!`** + queues `DALE_HAT_KNOCKED` comms!
   - **Method B — Smash `PARANOIA RADIO SHACK`:** Wrecking the Shack (with a thrown car, boulder, Ship Ult, OR its own ripped Signal Dish!) emits a pirate capacitor blowback that **instantly blasts Dale's Tin-Foil Shell sky-high** (`hatOn = false`, launches `hatParticle` + `DALE_SHACK_WRECKED` comms)!
3. **Unshielded Live Abduction (`hatOn == false -> DALE_ABDUCTING -> DALE_ABDUCTED`):**
   - While `hatOn == false`, a bright **pulsing phosphor-lime downward ABDUCT chevron** (`0xFF39FF88`) bobs above Dale's head (clear zero-confusion signifier!).
   - Grab Dale and lift/retract him within **`5.8m`** of `player.fpPos` (OR hold him for `0.6s` while retracting):
     - Enters **`DALE_ABDUCTING`** (`0.65s` dramatic capture — handled cleanly inside `RebornNpcWorld` so we NEVER risk an NPE in vanilla `ObjInteractive.getAbductString()`!):
     - Releases proxy cleanly (`NpcBridge.releaseDaleProxy()`), floats Dale straight upward into your saucer belly inside a **shimmering phosphor-lime conical Tractor Beam** (`RebornUiPanel` / filled translucent beam polygon + `Effects 21` `ePresetRing` + `SoundBank.sfxPlay(126, false, 100, 0)` `sfxShipSuction`)!
     - On arrival at hull (`0.65s`): plays `sfxShipLevelUp = 41` + `sfxCivilianMaleSuckedIntoUFO = 103`, calls `GameApp.gameScreen.addWorldTextMessageFixed("ABDUCTED RADIO DALE!", 0xFF39FF88, false)`, awards **`+350 CR`** (or **`+650 CR`** on first-ever Side-Quest completion!) + **`+5,000 PTS`** + **`+25%` Hull Repair**, triggers **`PIRATE RADIO OVERDRIVE` (`15.0s`)**, and marks Side-Quest Step 2 complete!

### 4.4 Live Buff Payoff — `PIRATE RADIO OVERDRIVE` (`15.0s` Repeatable Every Run!)
1. **Live `AA MISSILE SCRAMBLER` (`15.0s`):**
   - Every frame in `RebornNpcWorld.process()`, scans `GameLogic.world.vecObjectList` for active hostile `ObjRocket` instances (`obj.objClass == 11 && obj.subType != 7` — **NEVER** touches player missiles `subType == 7`!) within **`45m`** (`2,949,120` FP) of `player.fpPos`:
     - Sets **`rocket.isHeatSeeking = false`**!
     - Applies a smooth sinusoidal/chaotic angular deflection (`±65°/s` away from the player!) to `rocket.fpRot` & `rocket.fpVel`, emitting bright lime-cyan static sparks (`Effects 46`) every `0.15s` and popping `MISSILE JAMMED!` on the first scrambled missile!
     - Works against vanilla SAMs, rocket soldiers, helicopters, fighter jets, AND boss seeker rockets (making it an awesome tactical prep buff before challenging a boss or raiding Area 51!).
2. **Live `NEVADA CRYSTAL SONAR` (`15.0s`):**
   - Every `1.6s`, pulses an expanding translucent **phosphor-lime sonar ring** (`0x8839FF88`) centered on the saucer.
   - Highlights all uncollected `ObjCrystal` objects (and unclaimed Black Relics!) within **`120m`** (`7,864,320` FP) with glowing lime target diamonds in world space (guarded by `|dxTiles| <= 24`!) AND a crisp edge directional ping (`< CRYSTAL 85M` / `CRYSTAL 85M >`) for the nearest high-value crystal!
3. **Zero-Overlap Active Buff Badge:**
   - Displays a sleek chamfered phosphor-lime pill **`51.9 FM JAMMER 14S`** (pre-cached strings `0..15`, zero per-frame allocations!) tucked cleanly at top-center-right (`y = safeTop + 34`, or below Boss HP bar if a boss is active — `0px` overlap with Health bar, Score, Boost badges, Module pill, WorldRadar, and CommsBox on BOTH `714x320` AND `480x320`!).

---

## 5. DEDICATED SIDE MISSION (`SIGNAL BREAKER`) & PERMANENT REWARD (`PIRATE JAMMER`)

### 5.1 Mission Flow & Persistence (3-Save-Slot Isolated!)
- **Mission Title:** `SIDE OP: SIGNAL BREAKER`
- **2 Trackable Steps (Completed in ANY order, persisted per Save Slot in `reborn_campaign.bin` v4!):**
  - **Step 1 (`SIDE_BIT_SHACK_WRECKED = 1`):** Locate `PARANOIA RADIO SHACK` at Nevada Pastures (`tile 231`) and wreck it (by ripping & slamming its rooftop Signal Dish, whipping cars/boulders, or firing your Tactical Module).
  - **Step 2 (`SIDE_BIT_DALE_ABDUCTED = 2`):** Knock off Radio Dale's Tin-Foil Shield and abduct him alive!
- **One-Time Side-Quest Completion Reward (`SIDE_BIT_QUEST_COMPLETE = 4`):**
  - **First-Clear Crystal Bonus:** **`+300 CR`** extra on top of Dale's `+350 CR` abduction bounty (**`+650 CR` total** + `+150 CR` Shack wreckage = **`+800 CR`**, cleanly calibrated inside `@economy-combat-designer`'s Sector I early-game economy so it accelerates Scout's first upgrades without breaking the 4–6h campaign curve!).
  - **Permanent Unlockable Perk — `PIRATE JAMMER` (Persists forever on that Save Slot!):**
    1. **`-18%` Enemy Homing Missile Tracking Agility:** `NpcBridge.applyPermanentPirateJammer()` smoothly dampens hostile `ObjRocket.fpHeatSeekingRotSpeed` by `18%` (capped safely so rockets still look & feel dangerous, while giving agile flyers noticeably slicker dodge feel across all 6 chapters!).
    2. **`+10%` Pirate Tip-Off Crystal Bonus:** Permanently grants `+10%` extra crystal value on rescued/abducted humans & destroyed buildings (integrates cleanly alongside Fleet Mastery!).
    3. **Repeatable Sandbox Fun:** On every subsequent run, Dale stubbornly rebuilds `PARANOIA RADIO SHACK` at `tile 231` out of barn scrap — revisit him anytime (max `1x` per run) to rip his Dish, pop his Tin-Foil Shield, pocket `+350 CR`, and kick off a fresh `15s` **`PIRATE RADIO OVERDRIVE`**!

### 5.2 Clean HUD, WorldRadar & Pause Dossier Integration (Zero Clutter!)
Respecting `LORE_BIBLE.md`'s Golden UX Law ("ONE active campaign header at a time — zero competing side-contract HUD boxes!"):
1. **WorldRadar Strip (`CampaignHud.paintWorldRadarStrip()`):**
   - Adds **1 tiny phosphor-lime diamond beacon (`0xFF39FF88`)** directly on the existing horizontal radar track at `tile 231`:
     - Before `SIGNAL BREAKER` complete: gentle `1.4s` pulsing lime halo + 2px core diamond (invites natural exploration right next to your spawn!).
     - After `SIGNAL BREAKER` complete: subtle steady `2px` dim-lime beacon dot while Dale is still available this run (vanishes once abducted this run).
2. **Pause Story Dossier (`CampaignHud.paintPauseDossier()`):**
   - Adds **1 clean compact line** right above the 6-pip Clue Bar (verified `0px` overlap in BOTH `714x320` right-hand Dossier Card AND `480x320` compact bars!):
     - Undiscovered: `SIDE OP: 51.9 FM SIGNAL AT PASTURES E.`
     - In Progress (0/2 or 1/2): `SIGNAL BREAKER: WRECK SHACK + ABDUCT DALE` (or `SIGNAL BREAKER: POP TINFOIL + ABDUCT DALE` once Shack is wrecked!)
     - Completed: `PIRATE JAMMER ACTIVE (-18% AA / +10% CR)` in crisp phosphor-lime `0xFF39FF88`!
3. **`hasLiveCampaignProgress()` Safety (`P1-V4-02`):**
   - `CampaignManager.hasLiveCampaignProgress()` includes `|| sideQuestMask != 0` so completing any step of `SIGNAL BREAKER` marks the slot cleanly occupied without dirtying untouched empty slots!

---

## 6. EXACT VISUAL & ANIMATION SPEC FOR `@art-asset-director` (7 COMPACT POT WEBPs)

### 6.1 Aesthetic Style Lock (100% Unified with `v3`/`v4` & Vanilla HD!)
- **Sprites (`6` Transparent RGBA WebPs):** **Lineless glossy 2.5D painterly digital rendering** identical to `BOARD_REBORN_V3_ASSETS.png` & `BOARD_VANILLA_ENTITIES.png` — sculpted volumetric metallic/fabric/timber bevels, warm top-left Nevada desert sunlight speculars (`#FFF0C8`), deep grounded undersides (`#141822`), luminous emissive phosphor-lime (`#39FF88`) & amber (`#FFB038`) accents, **ZERO thick black comic ink outlines (`black_ink <= 15%`)**, readable on BOTH Nevada Day Sky (`#6FAEE0`) and Area 51 Night Sky (`#172235`)!
- **Portrait (`portrait_dale.webp`):** **Stylized Semi-Realistic Painted Arcade Illustration** 100% identical to `portrait_vex`, `portrait_kane`, `portrait_vance`, `portrait_hale`, and `portrait_archon` in `BOARD_REBORN_V3_ASSETS.png` — tight head-and-shoulders bust (`face/hat fills ~60% of frame`), dramatic **phosphor-lime (`#39FF88`) + warm amber CRT rim lighting**, moody dark radio-shack oscilloscope backdrop, **ZERO text, ZERO borders, ZERO scanlines**.

### 6.2 Master 7-Asset Budget Table (`RebornGfx` Slots `322..328` — Total `< 165 KB`!)

| `RebornGfx` ID | Slot | Asset Key (`assets/reborn/*.webp`) | POT Size | Chroma Key | World Size (`16.16 FP`) | Pivot / Frame-Lock Contract | Est. Size |
| :-: | :-: | :--- | :-: | :-: | :-: | :--- | :-: |
| `22` | `322` | **`npc_dale_walk1.webp`** | `128x128` | `#FF00FF` | `4.0m x 4.0m` (`262144`) | **Facing RIGHT** (`flipX` left). Stride A (left foot forward), bottom feet locked at **`y = 118`** (`10px` bottom pad), centered X=`64`. | ~10 KB |
| `23` | `323` | **`npc_dale_walk2.webp`** | `128x128` | `#FF00FF` | `4.0m x 4.0m` (`262144`) | **Facing RIGHT**, `frame_lock_ref="npc_dale_walk1"`! Stride B (right foot forward + bullhorn raised high waving!), feet locked at **`y = 118`**, `0px` jitter! | ~10 KB |
| `24` | `324` | **`npc_dale_flail.webp`** | `128x128` | `#FF00FF` | `4.0m x 4.0m` (`262144`) | **Facing RIGHT**, `frame_lock_ref="npc_dale_walk1"`! Grabbed/airborne comic flail (arms & legs splayed wide, clinging to bullhorn, centered at `(64, 64)` for smooth `fpRot` wobble!). | ~10 KB |
| `25` | `325` | **`bldg_radio_shack.webp`** | `512x256` | `#FF00FF` | `18.0m x 9.0m` (`1179648 x 589824`) | **Flat 2D side-elevation**, bottom sandbag foundation locked flush at **`y = 242`** (`14px` bottom pad), central rooftop steel dish-mount stub at exact **`(256, 56)`**! | ~38 KB |
| `26` | `326` | **`bldg_radio_shack_ruin.webp`** | `512x256` | `#FF00FF` | `18.0m x 9.0m` (`1179648 x 589824`) | **Flat 2D side-elevation**, **`frame_lock_ref="bldg_radio_shack"`**! Collapsed scorched ruin sharing 100% identical base width & bottom anchor **`y = 242`** (0px jump on collapse!). | ~34 KB |
| `27` | `327` | **`bldg_radio_dish.webp`** | `256x256` | `#FF00FF` | `5.2m x 5.2m` (`340787`) | **Centered rotation pivot (`128, 128`)**, `align_mode="centered_canvas"`, `>= 22px` rotation margin on all 4 sides so `fpRot` sweeps & spins `360°` with **ZERO corner clipping**! | ~18 KB |
| `28` | `328` | **`portrait_dale.webp`** | `256x256` | `opaque_portrait` | Comms `52x52` / Dossier | Tight bust facing **3/4 right**, `min_portrait_lum >= 72.0`, `#080C14` obsidian cast grade matching `VEX/KANE/VANCE/HALE/ARCHON`! | ~22 KB |
| | | **TOTAL (`7` NEW v5 ASSETS -> `29/29` IN `RebornGfx`)** | **100% POT** | | | **Slots `322..328` (`14.4%` of 201 cap)** | **`~142 KB` (`< 200 KB`!)** |

> **Chroma-Key Safety Choice (`#FF00FF` Magenta for all 6 sprites!):** Because Dale's goggles, CRT shack window, and parabolic dish receiver use **vivid phosphor-lime green (`#39FF88`)** and **teal-cyan**, pure **neon magenta (`#FF00FF`)** is 100% mathematically orthogonal to silver foil, safety-orange, denim, timber, rust, cyan, and lime-green — guaranteeing **0% green-spill erosion** in `pack_assets.py`!

### 6.3 Exact Copy-Ready `image-generator` Prompts (For `@art-asset-director` & `@coordinator`)
Save raw PNGs into `scratch\reborn\assets\generated\`, then pack via `pack_assets.py` (with `npc_dale_*`, `bldg_radio_*`, `portrait_dale` added to `MANIFEST` and a new `BOARD_REBORN_V5_NPC_ASSETS.png` Dual-Sky QA board!).

#### 1. `npc_dale_walk1.png` (`1:1` -> `128x128`, `#FF00FF` key)
> 2D side-scrolling arcade video game character sprite of RADIO DALE, an eccentric energetic Nevada desert conspiracy radio broadcaster in full-body side-profile running eagerly to the RIGHT (stride frame 1: left leg stepping forward, right leg back). Instantly recognizable bold silhouette: tall sculpted gleaming crinkled silver aluminum tin-foil pyramid cone hat on his head topped with a short wire antenna and warm amber tip, oversized glowing phosphor-lime night-vision goggles over wild grin, bright high-visibility safety-orange desert utility vest with pockets over a rolled-sleeve charcoal flannel shirt, compact dusty battery pack strapped to his back, dark jeans and work boots, holding up a chunky chrome-and-red pirate radio megaphone bullhorn forward-upward in his right hand. Smooth lineless 2.5D painterly digital game art style matching Grabatron HD characters (rich sculpted volumetric shading, warm top-left Nevada desert sunlight highlights, deep clean shadows, NO thick black comic outlines). Isolated single full-body figure centered cleanly on a 100% completely flat uniform solid pure #FF00FF neon magenta chroma-key background. CRISP HARD SILHOUETTE EDGES, ZERO outer glow bleeding onto magenta, ZERO drop shadow, ZERO ground line, ZERO text, generous empty magenta margin on all sides.

#### 2. `npc_dale_walk2.png` (`1:1` -> `128x128`, `#FF00FF` key)
> 2D side-scrolling arcade video game character sprite of the EXACT SAME character RADIO DALE (identical proportions, clothing, colors, and scale as walk frame 1) in full-body side-profile facing RIGHT (stride frame 2 / excited wave: right leg stepping forward, left leg back, leaning excitedly forward while thrusting his chunky chrome-and-red pirate radio bullhorn HIGH overhead toward the sky with his other arm waving enthusiastically). Same gleaming crinkled silver aluminum tin-foil pyramid cone hat with wire antenna, glowing phosphor-lime goggles, bright safety-orange desert utility vest over charcoal flannel, backpack battery unit, dark jeans and brown work boots. Smooth lineless 2.5D painterly digital game art style matching Grabatron HD characters, warm top-left sunlight speculars, NO thick black comic outlines. Isolated single full-body figure on a 100% completely flat uniform solid pure #FF00FF neon magenta chroma-key background. CRISP HARD SILHOUETTE EDGES, ZERO outer bloom, ZERO drop shadow, ZERO ground, ZERO text, generous clean magenta margin.

#### 3. `npc_dale_flail.png` (`1:1` -> `128x128`, `#FF00FF` key)
> 2D side-scrolling arcade video game character sprite of the EXACT SAME character RADIO DALE (identical proportions, outfit, and colors) caught mid-air in a hilarious frantic flailing dangling pose facing 3/4 RIGHT: body suspended off the ground with both boots kicking wildly apart, left arm flailing outward, right hand gripping his chrome-and-red bullhorn wildly, gleaming silver aluminum tin-foil pyramid cone hat slightly askew on his head with crooked wire spire, wide-eyed glee behind glowing phosphor-lime goggles, bright safety-orange utility vest flapping slightly, compact CB battery pack on back. Smooth lineless 2.5D painterly digital game art style matching Grabatron HD characters, warm top-left sunlight highlights, NO thick black comic outlines. Isolated single floating character centered cleanly on a 100% completely flat uniform solid pure #FF00FF neon magenta chroma-key background. CRISP HARD SILHOUETTE EDGES, ZERO outer glow, ZERO drop shadow, ZERO text, generous empty magenta margin on all four sides.

#### 4. `bldg_radio_shack.png` (`16:9` -> `512x256`, `#FF00FF` key)
> 2D side-scrolling arcade video game building sprite of PARANOIA RADIO SHACK, a quirky retro-sci-fi Nevada desert pirate radio outpost bunker-trailer viewed in strict flat 2D side elevation (2:1 horizontal proportion, flat horizontal base across the bottom). Weathered corrugated galvanized aluminum and sun-bleached timber shack reinforced with diagonal ochre-yellow and charcoal hazard warning stripes, stacked olive sandbags along the bottom base, a reinforced riveted metal door on the left, a glowing phosphor-lime CRT oscilloscope control window on the right casting subtle green interior glow, coiled copper Tesla grounding wires and jury-rigged car battery bank bolted to the exterior wall, and a sturdy central steel tripod roof pedestal stub at exact top-center (LEAVE TOP-CENTER OPEN ABOVE THE SHORT STEEL PEDESTAL — DO NOT DRAW A SATELLITE DISH ON TOP, because a separate rotating dish sprite attaches there!). Smooth lineless 2.5D painterly digital game art style matching Grabatron HD Nevada buildings: rich brushed metal & wood bevels, warm top-left desert sunlight highlights, grounded underside shading, NO thick black comic outlines. Isolated building on a 100% completely flat uniform solid pure #FF00FF neon magenta chroma-key background. CRISP HARD SILHOUETTE EDGES, ZERO outer glow bleeding onto magenta, ZERO sky, ZERO grass, ZERO drop shadow, ZERO text or numbers, generous clean magenta margin around all sides.

#### 5. `bldg_radio_shack_ruin.png` (`16:9` -> `512x256`, `#FF00FF` key)
> 2D side-scrolling arcade video game building sprite of the DESTROYED WRECKED RUIN state of PARANOIA RADIO SHACK viewed in strict flat 2D side elevation (exact same 2:1 footprint width and flat horizontal sandbag base as the intact shack). Collapsed caved-in corrugated galvanized aluminum roof bent inward in jagged metal sheets, snapped twisted steel roof tripod stub, shattered darkened oscilloscope window with exposed sparking copper wires and warm glowing orange-amber embers deep inside the rubble, scorched charcoal-stained hazard-yellow siding planks, overturned car battery casing, intact sandbag base holding the broken debris pile. Smooth lineless 2.5D painterly digital game art style matching Grabatron HD wrecked buildings, warm top-left desert sunlight highlights, NO thick black comic outlines. Isolated wrecked building on a 100% completely flat uniform solid pure #FF00FF neon magenta chroma-key background. CRISP HARD SILHOUETTE EDGES, ZERO smoke clouds or outer flame glow bleeding onto magenta, ZERO sky, ZERO grass, ZERO drop shadow, ZERO text, generous empty magenta margin.

#### 6. `bldg_radio_dish.png` (`1:1` -> `256x256`, `#FF00FF` key)
> 2D arcade video game sprite of a chunky scavenged motorized pirate-radio parabolic satellite dish assembly, strictly flat 2D side-angle view pointing upward-right at 35 degrees, perfectly centered inside a 1:1 square canvas around its central rotating swivel hub at exact canvas center. Heavy riveted brushed-titanium and weathered white-and-ochre military salvage dish bowl with dark gunmetal backing struts, hazard-yellow rim trim, three steel tripod feed-horn arms converging onto a glowing bright electric-cyan and phosphor-lime crystal transceiver emitter tip, plus coiled copper wire and a small red aviation warning LED module mounted on the rim. Smooth lineless 2.5D painterly digital game art style matching Grabatron HD hardware, crisp specular bevels, warm top-left sunlight highlights, NO thick black comic outlines. Isolated floating dish assembly on a 100% completely flat uniform solid pure #FF00FF neon magenta chroma-key background. CRISP HARD SILHOUETTE EDGES, ZERO outer bloom bleeding onto magenta, ZERO ground or building beneath it, ZERO drop shadow, ZERO text, generous empty magenta margin (at least 18% margin on every side for safe 360-degree rotation).

#### 7. `portrait_dale.png` (`1:1` -> `256x256`, `opaque_portrait`)
> Tight head-and-shoulders sci-fi video game comms portrait bust of RADIO DALE, a wild-eyed grinning 45-year-old eccentric Nevada desert pirate radio broadcaster turned 3/4 right, perfectly framed in a 1:1 square matching semi-realistic painted arcade character portraiture. Weathered sun-tanned desert face with an exuberant manic grin, scruffy graying stubble, wild tufts of sandy-gray hair sticking out from beneath a gleaming sculpted crinkled silver aluminum tin-foil pyramid cone hat with a tiny twisted copper wire antenna at its peak, oversized rugged dark-frame goggles with glowing phosphor-lime lenses pushed slightly forward (eyes still expressive and readable!), wearing a weathered high-visibility safety-orange utility vest over a dusty flannel collar with an old-school CB headset microphone clipped near his jaw. Moody dark interior of a cluttered desert radio shack background with softly blurred glowing phosphor-lime oscilloscope wave monitors and warm amber vacuum-tube glow. Dramatic vivid phosphor-lime (#39FF88) and warm amber side rim lighting carving his silhouette off the dark cabin. Stylized semi-realistic painted arcade digital illustration matching Grabatron cover art and director portraits — smooth volumetric painterly brushwork, crisp specular highlights, ZERO heavy ink crosshatching, ZERO flat vector style, NO text, NO letters, NO UI frame, NO borders, NO scanlines, NO watermark.

---

## 7. CLEAN-ROOM ENGINEERING BLUEPRINT (`RebornNpcWorld.java` + `NpcBridge.java`)

### 7.1 Zero-Invasive Architecture & Exact File Map
ZERO edits to `SpawnerManager.smali`, `ObjHuman.smali`, `ObjObstacle.smali`, or `savegame.bin`! All custom entity AI, animations, terrain snapping, Dish ripping, Tin-Foil physics, Tractor Abduction, and AA Missile Scrambling live in two clean-room classes:

| File | Package & Location | Responsibility |
| :--- | :--- | :--- |
| **`RebornNpcWorld.java`** | `com.fgol.reborn` (`scratch\reborn\src\bosses\com\fgol\reborn\`) | Complete zero-allocation state machine for **PARANOIA RADIO SHACK** (`tx=231`), rotating/rippable **Signal Dish**, **RADIO DALE** AI/animation/flail/dizzy/abduction, flying Tin-Foil Cone particle, `15s` **PIRATE RADIO OVERDRIVE** (AA Missile Scrambler + Crystal Sonar), and 2-pass world renderer (`paintWorldBehindPlayer` + `paintWorldForeground` + `paintHudOverlay`). |
| **`NpcBridge.java`** | `com.fgol.game` (`scratch\reborn\src\bosses\com\fgol\game\`) | Package-private bridge inside `com.fgol.game`: `getTerrainGroundY(fpX)`, `spawnNpcProxy(slot, fpX, fpY, fpMass)` (slots `0=Dish`, `1=Dale`), `attachProxyToPlayerClaw(player, proxy)`, `releaseNpcProxy(slot)`, `clearAllNpcProxies()` (including Continue-Game orphan purge matching `P1-V3-01`!), `isNpcProxyObj(obj)` (wired into `BossBridge.isBossProxyObj()`), `scrambleNearbyHostileRockets(playerPos, radiusFp, dt)`, `applyPermanentPirateJammer(dt)`, and `findNearestCrystals(playerPos, outBuf)`. |

### 7.2 Exact Minimal Integration Hooks (ONLY 1 New 1-Line Smali Hook!)

| Target | Exact Call | Why It's Zero-Risk |
| :--- | :--- | :--- |
| **1. `GameScreen.smali` (`paint`, 1 NEW line!)** | Insert **`invoke-static {p1}, Lcom/fgol/reborn/RebornNpcWorld;->paintWorldBehindPlayer(Lcom/fgol/platform/graphics/fgolGraphics;)V`** immediately AFTER `tiledLevel.drawTiles(g, 0)` and BEFORE `drawGameObjects(g, 4, 9)` (`p1 = v5 < 16` already verified!). | Guarantees `PARANOIA RADIO SHACK`, mounted Dish, and grounded Dale draw **ON TOP OF the grass tiles AND BEHIND the player saucer (`drawLayer=7`) & claw** — matching vanilla buildings 1:1! |
| **2. `RebornBosses.java` (0 smali!)** | - `RebornBosses.reset()` -> `RebornNpcWorld.reset()`<br>- `RebornBosses.process(gl)` -> `RebornNpcWorld.process(gl)`<br>- `RebornBosses.paintWorld(g)` -> `RebornNpcWorld.paintWorldForeground(g)` (grabbed/thrown Dale & Dish, flying foil cone, broadcast arcs, tractor beam!)<br>- `RebornBosses.paintHud(g)` -> `RebornNpcWorld.paintHudOverlay(g)` (`51.9 FM JAMMER` pill & Crystal Sonar pings!) | Piggybacks 100% on existing verified `RebornBosses` lifecycle hooks! |
| **3. `BossBridge.java` (0 smali!)** | `BossBridge.isBossProxyObj(obj)` returns `... || NpcBridge.isNpcProxyObj(obj)` + `clearAllSatelliteProxies()` calls `NpcBridge.clearAllNpcProxies()`. | Automatically grants Dale & the Ripped Signal Dish **100% native claw lift, Touch swipe-fling, v5 1:1 Virtual Touchpad Right Stick whip-slingshot, and `SOLARIS-0` closed-claw swap!** |
| **4. `RebornGfx.java` (0 smali!)** | Extend `CANONICAL_ASSET_KEYS` from `22 -> 29` adding slots **`322..328`** (`npc_dale_walk1`, `npc_dale_walk2`, `npc_dale_flail`, `bldg_radio_shack`, `bldg_radio_shack_ruin`, `bldg_radio_dish`, `portrait_dale`) + `ASSET_ID_*` constants. | Uses existing bulletproof `BitmapFactory -> ByteBuffer -> glTexImage2D` pipeline (0 black squares, EGL context-loss safe!). |
| **5. `CommsDialogUI.java` (0 smali!)** | Add `SPEAKER_DALE = 5` (`NUM_SPEAKERS = 6`), callsign `"RADIO DALE 51.9"`, portrait `"portrait_dale"`, accent `0xFF39FF88`, preload in `preloadPortraits()`. | Reuses glossy chamfered CommsBox + 3-bar sinusoidal equalizer + radio chirp SFX with zero new UI code! |
| **6. `CampaignManager.java` & `CampaignHud.java` (0 smali!)** | Bump `SAVE_VERSION: 3 -> 4` (backwards-compatible reader for `v1/v2/v3`!) adding `int sideQuestMask` (bits: `1=ShackWrecked`, `2=DaleAbducted`, `4=SignalBreakerComplete/PirateJammerUnlocked`) + `int daleAbductionCount`; wire `hasLiveCampaignProgress()` (`P1-V4-02`!), `CampaignBridge.onNewGame()` -> `RebornNpcWorld.onNewRun()`, `saveRunState`/`loadRunState`, radar lime blip at `tx=231`, and 1-line Pause Dossier status! | 100% 3-save-slot isolated (`slotN_reborn_campaign.bin`), zero corruption of existing v4 saves! |

### 7.3 Hard Engine Safety Invariants (Mandatory Checklist for `@boss-ai-dev` & `@qa-verifier`)
1. **32-Bit `worldToScreenPos` Overflow Guard (`MAX_SAFE_SCREEN_TILE_DIST = 24`):** NEVER call `TiledLevel.worldToScreenPos()` on Shack, Dish, Dale, Hat Particle, or Sonar Crystals without FIRST asserting `Math.abs((objFpX >> 20) - (playerFpX >> 20)) <= 24`!
2. **Zero Per-Frame Heap Allocations:** All positions, velocities, timers, cached countdown strings (`"51.9 FM JAMMER 15S"` .. `"51.9 FM JAMMER 1S"`), and crystal ping buffers MUST be pre-allocated static arrays!
3. **Full `0xAARRGGBB` Colors + `RebornGfx.resetGraphicsState(g)`:** Every `paint*()` exit calls `RebornGfx.resetGraphicsState(g)`. Zero raw GL calls outside `RebornGfx`.
4. **Zero Invalid `Effects` or `SoundBank` IDs:** Strictly use verified vanilla IDs (`Effects`: `2, 3, 14, 15, 21, 22, 23, 36, 37, 38, 45, 46`; `SoundBank`: `8, 31, 41, 59, 70, 80, 85, 103, 126, 132, 138, 145` — ALL `loop = false`!).
5. **Zero Softlock / Zero Orphan Proxies:** Dale cannot die from crushing/explosions; `onNewRun()`, `reset()`, `onEndGame()`, and `loadRunState()` ALWAYS release proxies cleanly (`NpcBridge.clearAllNpcProxies()`).
6. **OpenGL ES 1.1 Draw-Pool Budget:** Worst-case active frame around `PARANOIA RADIO SHACK` adds **`<= 4` `SpriteEx` quads** (`< 0.2%` of `2048`) and **`<= 32` `Line2D` segments** (`< 3.1%` of `1024`)!
