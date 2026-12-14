# GRABATRON: REBORN - COMPLETE IN-GAME STORY SCRIPT

> **Status:** Phase 1 Canonical Dialogue, HUD, Boss & Dossier Script (Synced with `LORE_BIBLE.md`)
> **Owner:** `@narrative-director`
> **Consumers:** `@campaign-engine-dev`, `@boss-ai-dev`, `@ship-mechanics-dev`, `@qa-verifier`

## STRICT BITMAP-FONT ASCII CONTRACT

Every single in-game string in this document (all values enclosed in code ticks inside **GAME STRINGS** tables/blocks) is strictly limited to Grabatron's universal BitmapFont ASCII character set:

```text
ALLOWED: [space] ! # $ % & ' ( ) * + , - . / 0-9 : ; < = > ? @ A-Z [ ] _
FORBIDDEN: | " \ ~ ^ ` { } lowercase non-ASCII em-dash smart-quotes Cyrillic
```

- **Comms Dialogue Line Budget:** Max **2 lines** per beat, max **58 chars** per line (clean legibility beside the `256x256` portrait box on Pixel 10 Pro).
- **Radar Objective Budget:** Max **48 chars** (single line above the bottom World Radar bar).
- **Dossier Clue Budget:** Title max **34 chars**; Body max **2 lines x 58 chars**.

---

## 1. SPEAKER REGISTRY (FOR `CommsDialogUI`)

| Speaker Constant | Speaker ID | HUD Callsign (ASCII) | Portrait Key (`assets/reborn/*.webp`) | Faction Accent ARGB |
| :--- | :---: | :--- | :--- | :--- |
| `SPEAKER_VEX` | `0` | `ARCHIVIST VEX` | `portrait_vex` | `0xFF38E8FF` |
| `SPEAKER_KANE` | `1` | `DIRECTOR KANE` | `portrait_kane` | `0xFFFF5533` |
| `SPEAKER_VANCE` | `2` | `ICARUS-1 VANCE` | `portrait_vance` | `0xFF4DA6FF` |
| `SPEAKER_HALE` | `3` | `PRES. HALE` | `portrait_hale` | `0xFFE8C85A` |
| `SPEAKER_ARCHON` | `4` | `ARCHON-ZERO` | `portrait_archon` | `0xFFFFD25A` |

---

## 2. IN-GAME COMMS DIALOGUES (CHAPTERS 1-6 + REMATCH)

Recommended display hold durations: `NORMAL = 5.2s`, `PRIORITY = 6.0s`, `COMBAT_SHORT = 4.2s`. Queue capacity `4`; priority story beats interrupt idle chatter cleanly without overlapping.

### CHAPTER 1: `CH.1: BROKEN SIGNAL`

```yaml
- id: CH1_START_1
  speaker: SPEAKER_VEX
  portrait: portrait_vex
  trigger: Run intro complete (Chapter 1 start)
  hold_sec: 5.5
  line1: UNIT-09, AN UNLOGGED SAM WALL SEALS THE EASTERN CANYON.
  line2: FLY WEST AND SHATTER THE POWER PLANT TO DROP THEIR GRID.

- id: CH1_START_2
  speaker: SPEAKER_KANE
  portrait: portrait_kane
  trigger: Queued immediately after CH1_START_1
  hold_sec: 5.2
  line1: YOU ARE LATE, LITTLE HARVESTER. WE KNEW YOU WERE COMING.
  line2: CROSS MY MISSILE WALL AND WE SCRAP YOUR HULL FOR PARTS.

- id: CH1_PLANT_NEAR
  speaker: SPEAKER_VEX
  portrait: portrait_vex
  trigger: Player enters Western Power Plant sector (tile <= 90, Ch.1)
  hold_sec: 4.5
  line1: COOLING TOWERS CONFIRMED. HIGH-VOLTAGE LINES RUN EAST.
  line2: HURL TRUCKS OR CRUSH THE REACTORS TO KILL THE SAM WALL.

- id: CH1_CLEAR_1
  speaker: SPEAKER_KANE
  portrait: portrait_kane
  trigger: Power Plant destroyed (Mission 13 complete -> Ch.1 Clear)
  hold_sec: 5.0
  line1: DAMN IT, THE GRID IS DARK! SAM BATTERIES ARE OFFLINE!
  line2: LOCK DOWN THE RED CANYON! DO NOT LET IT NEAR BOOM TOWN!

- id: CH1_CLEAR_2
  speaker: SPEAKER_ARCHON
  portrait: portrait_archon
  trigger: Queued after CH1_CLEAR_1 (First buried static signal)
  hold_sec: 5.5
  line1: [STATIC] ...THE FIRST CHAIN SNAPS IN THE WESTERN DUST...
  line2: ...UNIT-09... FLY EAST... THEY LIED ABOUT WHY YOU CAME.
```

### CHAPTER 2: `CH.2: IRON CANYON`

```yaml
- id: CH2_START
  speaker: SPEAKER_VEX
  portrait: portrait_vex
  trigger: Chapter 2 active on run resume / after CH1_CLEAR_2
  hold_sec: 5.0
  line1: IGNORE THAT SUB-SURFACE STATIC. IT IS HUMAN INTERFERENCE.
  line2: CROSS THE DEAD SAM WALL EAST INTO THE RED CANYON NOW.

- id: CH2_CANYON_ENTER
  speaker: SPEAKER_KANE
  portrait: portrait_kane
  trigger: Player crosses into Red Canyon (tile >= 460, Ch.2)
  hold_sec: 4.5
  line1: YOU MADE IT PAST THE WALL. IMPRESSIVE FOR A SCAVENGER.
  line2: SCRAMBLING VALKYRIE-07. PIN THIS THING IN THE CANYON!

- id: CH2_BOSS_SPAWN
  speaker: SPEAKER_KANE
  portrait: portrait_kane
  trigger: Boss 0 VALKYRIE-07 spawns in open sky (tile >= 520)
  hold_sec: 4.8
  line1: VALKYRIE-07 ON STATION! OPEN FIRE WITH SEEKER PODS!
  line2: WATCH ITS FLARE - SLAM HEAVY DEBRIS TO CRACK ITS ARMOR!

- id: CH2_BOSS_HALF
  speaker: SPEAKER_VEX
  portrait: portrait_vex
  trigger: VALKYRIE-07 HP <= 50%
  hold_sec: 4.2
  line1: VALKYRIE PLATING IS FAILING. DETECTING ARMADA ALLOYS!
  line2: FINISH THAT GUNSHIP AND RIP ITS BLACK-BOX TELEMETRY!

- id: CH2_CLEAR_1
  speaker: SPEAKER_VEX
  portrait: portrait_vex
  trigger: VALKYRIE-07 defeated (-> Ch.2 Clear, Clue 2 unlocked)
  hold_sec: 5.5
  line1: BLACK-BOX DECRYPTED: VANGUARD FIVE WERE TAKEN ALIVE HERE.
  line2: FIVE OF OUR KIN ARE CAGED DEEP UNDER AREA 51 TO THE EAST.

- id: CH2_CLEAR_2
  speaker: SPEAKER_ARCHON
  portrait: portrait_archon
  trigger: Queued after CH2_CLEAR_1
  hold_sec: 5.2
  line1: ASK YOUR ARCHIVIST WHY FIVE SCOUTS CAME BEFORE YOU...
  line2: AND HOW HUMANS ALREADY HAD CAGES BUILT FOR THEIR KIND.
```

### CHAPTER 3: `CH.3: BLIND SKY`

```yaml
- id: CH3_START
  speaker: SPEAKER_VEX
  portrait: portrait_vex
  trigger: Chapter 3 active on run resume / after CH2_CLEAR_2
  hold_sec: 5.0
  line1: PAST BOOM TOWN, A RADAR DISH GUIDES THEIR FIGHTER JETS.
  line2: SHATTER THE EASTERN RADAR AT TILE 835 TO CLEAR THE SKY.

- id: CH3_RADAR_NEAR
  speaker: SPEAKER_VANCE
  portrait: portrait_vance
  trigger: Player nears Eastern Radar Dish (tile >= 770, Ch.3)
  hold_sec: 4.8
  line1: THIS IS CAPT. VANCE, CALLSIGN ICARUS-1. HOLD YOUR LINE.
  line2: YOU TOUCH THAT RADAR DISH AND YOU ANSWER TO MY SAUCER.

- id: CH3_BOSS_SPAWN
  speaker: SPEAKER_VANCE
  portrait: portrait_vance
  trigger: Radar destroyed (Mission 29) -> Boss 1 PROJECT ICARUS spawns
  hold_sec: 5.0
  line1: RADAR IS DOWN. FINE - THEN LET US SETTLE THIS IN OPEN SKY!
  line2: PHASE SHIELD UP! SHOW ME WHAT AN ALIEN CLAW CAN DO!

- id: CH3_BOSS_HALF
  speaker: SPEAKER_VANCE
  portrait: portrait_vance
  trigger: PROJECT ICARUS HP <= 50%
  hold_sec: 5.0
  line1: SURPRISED BY MY HULL? YOUR FLEET WAS NOT THE FIRST HERE!
  line2: WE DUG UP AN ANCIENT SHIP UNDER AREA 51 FORTY YEARS AGO!

- id: CH3_CLEAR_1
  speaker: SPEAKER_VANCE
  portrait: portrait_vance
  trigger: PROJECT ICARUS defeated (-> Ch.3 Clear, Clue 3 unlocked)
  hold_sec: 5.8
  line1: THRUSTERS DEAD - EJECTING! KANE LIED ABOUT THE VAULT!
  line2: TAKE MY VAULT FREQUENCY. HEAR WHAT IS BURIED UNDER BASE!

- id: CH3_CLEAR_2
  speaker: SPEAKER_VEX
  portrait: portrait_vex
  trigger: Queued after CH3_CLEAR_1
  hold_sec: 5.2
  line1: UNIT-09! PURGE THAT HUMAN FREQUENCY IMMEDIATELY!
  line2: ABORT RESCUE ORDERS. SEAL AREA 51 AND AWAIT FLEET BURN.
```

### CHAPTER 4: `CH.4: PROTOCOL ECLIPSE`

```yaml
- id: CH4_START
  speaker: SPEAKER_ARCHON
  portrait: portrait_archon
  trigger: Chapter 4 active on run resume / after CH3_CLEAR_2
  hold_sec: 5.5
  line1: VANCE OPENED MY CHANNEL. I AM ARCHON-ZERO, FIRST VESSEL.
  line2: VEX KNEW I SLEPT HERE. YOUR FLEET FEARS WHAT I CARRY.

- id: CH4_A51_ENTER
  speaker: SPEAKER_VEX
  portrait: portrait_vex
  trigger: Player breaches Area 51 surface (tile >= 900, Ch.4)
  hold_sec: 5.2
  line1: UNIT-09, YOU HAVE BROKEN TETHER. PROTOCOL ECLIPSE ACTIVE.
  line2: DEPLOYING NIGHTSHADE-9. ERASE THE ROGUE AND THE VAULT.

- id: CH4_BOSS_SPAWN
  speaker: SPEAKER_VEX
  portrait: portrait_vex
  trigger: Boss 2 NIGHTSHADE-9 spawns in open sky (tile >= 920)
  hold_sec: 4.8
  line1: NIGHTSHADE-9 ENGAGED. NO SCOUT DEFIES THE CONCLAVE!
  line2: YOUR HARVEST ENDS ABOVE THESE SANDS, UNIT-09.

- id: CH4_BOSS_HALF
  speaker: SPEAKER_VANCE
  portrait: portrait_vance
  trigger: NIGHTSHADE-9 HP <= 50% (Emergency ground relay)
  hold_sec: 4.5
  line1: VANCE ON BACKUP COMMS! YOUR OWN FLEET IS HUNTING YOU!
  line2: WHIP AREA 51 ARMOR INTO ITS CLOAK TO RIP ITS VEIL OPEN!

- id: CH4_CLEAR
  speaker: SPEAKER_ARCHON
  portrait: portrait_archon
  trigger: NIGHTSHADE-9 defeated (-> Ch.4 Clear, Clue 4 unlocked)
  hold_sec: 5.5
  line1: THE CONCLAVE BLADE IS SHATTERED. THE SHAFT LIES OPEN.
  line2: DESCEND BENEATH AREA 51 AND BREAK KANE'S DEEP VAULT.
```

### CHAPTER 5: `CH.5: THE DEEP VAULT`

```yaml
- id: CH5_START
  speaker: SPEAKER_ARCHON
  portrait: portrait_archon
  trigger: Chapter 5 active on run resume / after CH4_CLEAR
  hold_sec: 5.2
  line1: DIVE DOWN THE AREA 51 SHAFT INTO THE DEEP BUNKER.
  line2: FREE YOUR FIVE CAGED KIN TO SNAP KANE'S NEURAL DAMPERS.

- id: CH5_BUNKER_ENTER
  speaker: SPEAKER_HALE
  portrait: portrait_hale
  trigger: Player descends into Deep Bunker (y_tile >= 16, Ch.5)
  hold_sec: 5.8
  line1: THIS IS PRESIDENT HALE. KANE LOCKED ME IN THIS REACTOR!
  line2: HE USED YOUR KIN TO SEDATE THE ANCIENT CORE. FREE THEM!

- id: CH5_KIN_HALF
  speaker: SPEAKER_HALE
  portrait: portrait_hale
  trigger: 3 of 5 Caged Alien Kin rescued in Ch.5
  hold_sec: 4.5
  line1: THREE KIN FREED - THE VAULT DAMPER COILS ARE BLOWING!
  line2: FIND THE LAST TWO CAGES BEFORE KANE COLLAPSES THE SHAFT!

- id: CH5_KIN_ALL
  speaker: SPEAKER_HALE
  portrait: portrait_hale
  trigger: All 5 Caged Alien Kin rescued (Mission 27 complete, Ch.5B)
  hold_sec: 5.2
  line1: ALL FIVE COMRADES ARE FREE! NOW PULL ME OUT OF HERE!
  line2: I HOLD THE FINAL VAULT CIPHER. BEAM ME UP FROM REACTOR!

- id: CH5_CLEAR_1
  speaker: SPEAKER_HALE
  portrait: portrait_hale
  trigger: President Hale abducted alive (Mission 40 -> Ch.5 Clear)
  hold_sec: 5.5
  line1: CIPHER UPLOADED! LISTEN - THE BEDROCK IS SPLITTING OPEN!
  line2: GET BACK TO THE SURFACE! THE FIRST VESSEL IS RISING!

- id: CH5_CLEAR_2
  speaker: SPEAKER_KANE
  portrait: portrait_kane
  trigger: Queued after CH5_CLEAR_1
  hold_sec: 5.2
  line1: VAULT BREACH! ARCHON-ZERO JUST TORE OUT OF THE DESERT!
  line2: ALL UNITS FALL BACK! IT IS CLIMBING INTO UPPER SKY!
```

### CHAPTER 6: `CH.6: ECLIPSE REBORN`

```yaml
- id: CH6_START
  speaker: SPEAKER_ARCHON
  portrait: portrait_archon
  trigger: Chapter 6 active on run resume / after CH5_CLEAR_2
  hold_sec: 5.2
  line1: ASCEND FROM THE BUNKER INTO THE OPEN DESERT SKY.
  line2: FORTY YEARS IN STONE HAVE ENDED. MEET ME IN THE LIGHT.

- id: CH6_BOSS_SPAWN
  speaker: SPEAKER_ARCHON
  portrait: portrait_archon
  trigger: Player reaches open sky in Ch.6 -> Boss 3 ARCHON-ZERO spawns
  hold_sec: 5.8
  line1: NO ARMADA MASTER. NO HUMAN CAGE. ONLY OPEN SKY REMAINS.
  line2: PROVE YOU OWN YOUR CLAW, UNIT-09 - CLAIM MY BLUEPRINT!

- id: CH6_BOSS_P2
  speaker: SPEAKER_VEX
  portrait: portrait_vex
  trigger: ARCHON-ZERO enters Phase 2 (HP <= 65%)
  hold_sec: 4.8
  line1: SURRENDER THE PRECURSOR CORE NOW, ROGUE SCOUT!
  line2: IF ITS OVERRIDE FIRES, THE ENTIRE ARMADA TETHER BREAKS!

- id: CH6_BOSS_P3
  speaker: SPEAKER_ARCHON
  portrait: portrait_archon
  trigger: ARCHON-ZERO enters Phase 3 (HP <= 30%)
  hold_sec: 4.8
  line1: SOLAR RINGS AT MAXIMUM RESONANCE! DO NOT HOLD BACK!
  line2: SHATTER MY ECLIPSE CORE AND BREAK YOUR CHAINS FOREVER!

- id: CH6_ENDING_1
  speaker: SPEAKER_ARCHON
  portrait: portrait_archon
  trigger: ARCHON-ZERO defeated (-> Ch.6 Clear, Blueprint Unlocked!)
  hold_sec: 6.2
  line1: WORTHY HEIR. SOVEREIGN OVERRIDE BROADCASTING TO ORBIT.
  line2: THE ARMADA TETHER IS ASH. SOLARIS-0 BLUEPRINT IS YOURS.

- id: CH6_ENDING_2
  speaker: SPEAKER_VANCE
  portrait: portrait_vance
  trigger: Queued after CH6_ENDING_1
  hold_sec: 5.5
  line1: VEX'S MOTHERSHIP JUST BROKE ORBIT. KANE IS IN CUSTODY.
  line2: HELL OF A FLIGHT, UNIT-09. SEE YOU IN OPEN SKIES.

- id: CH6_ENDING_3
  speaker: SPEAKER_HALE
  portrait: portrait_hale
  trigger: Queued after CH6_ENDING_2
  hold_sec: 5.8
  line1: EARTH HOLDS FIRE. NO MORE CAGES, NO MORE SECRET WARS.
  line2: EARN CRYSTALS TO FORGE SOLARIS-0 IN YOUR HANGAR, PILOT.
```

### POST-CAMPAIGN RIVAL REMATCH INTROS (`SOVEREIGN MASTERY`)

```yaml
- id: REMATCH_VALKYRIE
  speaker: SPEAKER_KANE
  portrait: portrait_kane
  trigger: Optional post-Ch.6 VALKYRIE-07 rematch spawns in Canyon
  hold_sec: 4.2
  line1: AUTOMATED MERIDIAN DRONE VALKYRIE-07 BACK ONLINE!
  line2: CLEAR THE CANYON AIRSPACE FOR A RIVAL BOUNTY!

- id: REMATCH_ICARUS
  speaker: SPEAKER_VANCE
  portrait: portrait_vance
  trigger: Optional post-Ch.6 PROJECT ICARUS rematch spawns near Radar
  hold_sec: 4.2
  line1: VANCE IN ICARUS-1. UP FOR A CLEAN SPARRING DUEL, PILOT?
  line2: NO HARD FEELINGS - SHOW ME THAT CLAW WORK AGAIN!

- id: REMATCH_NIGHTSHADE
  speaker: SPEAKER_VEX
  portrait: portrait_vex
  trigger: Optional post-Ch.6 NIGHTSHADE-9 rematch spawns over Area 51
  hold_sec: 4.2
  line1: ROGUE ARMADA HUNTER NIGHTSHADE-9 STILL LOCKED ON YOU.
  line2: BREAK ITS STEALTH VEIL AND CLAIM ITS BOUNTY!

- id: REMATCH_ARCHON
  speaker: SPEAKER_ARCHON
  portrait: portrait_archon
  trigger: Optional post-Ch.6 ARCHON-ZERO rematch spawns in high sky
  hold_sec: 4.2
  line1: SOLARIS ECHO ONLINE. TEST YOUR MASTERY AGAINST THE FIRST.
  line2: LET CLAW AND SOLAR RING CLASH ONCE MORE IN OPEN SKY!
```

---

## 3. CHAPTER TITLES & SINGLE-GOAL WORLD RADAR HEADERS

Every radar header replaces `<D>` with quantized meters (e.g., `240M`). All templates stay strictly **<= 48 chars** and obey the universal BitmapFont ASCII rule.

### Chapter Titles (Pause Dossier & Map Header)
| Chapter | Constant | Exact Title (ASCII) |
| :---: | :--- | :--- |
| `1` | `CH_TITLE_1` | `CH.1/6: BROKEN SIGNAL` |
| `2` | `CH_TITLE_2` | `CH.2/6: IRON CANYON` |
| `3` | `CH_TITLE_3` | `CH.3/6: BLIND SKY` |
| `4` | `CH_TITLE_4` | `CH.4/6: PROTOCOL ECLIPSE` |
| `5` | `CH_TITLE_5` | `CH.5/6: THE DEEP VAULT` |
| `6` | `CH_TITLE_6` | `CH.6/6: ECLIPSE REBORN` |
| `POST` | `CH_TITLE_POST` | `SOVEREIGN MASTERY [6/6]` |

### Active World Radar Objective Lines (ONE Goal on Screen at a Time)
| State | Direction / Condition | Exact Radar Header Template (ASCII) |
| :--- | :--- | :--- |
| **Ch.1** | West of player (`tile > 54`) | `<< <D>M CH.1: SHATTER POWER PLANT` |
| **Ch.1** | At Power Plant (`tile <= 54`) | `[ CH.1: DESTROY COOLING TOWERS ]` |
| **Ch.2A** | West of Canyon (`tile < 520`) | `CH.2: CROSS CANYON <D>M >>` |
| **Ch.2A** | In Canyon waiting open sky | `[ CH.2: HOLD OPEN SKY FOR VALKYRIE ]` |
| **Ch.2B** | Boss 0 active | `[ DUEL: DEFEAT VALKYRIE-07 ]` |
| **Ch.3A** | West of Radar (`tile < 805`) | `CH.3: EASTERN RADAR <D>M >>` |
| **Ch.3A** | East of Radar (`tile > 865`) | `<< <D>M CH.3: EASTERN RADAR` |
| **Ch.3A** | At Radar (`805..865`) | `[ CH.3: SHATTER RADAR DISH ]` |
| **Ch.3B** | Waiting open sky for ICARUS | `[ CH.3: HOLD OPEN SKY FOR ICARUS ]` |
| **Ch.3B** | Boss 1 active | `[ DUEL: DEFEAT PROJECT ICARUS ]` |
| **Ch.4A** | West of Area 51 (`tile < 920`) | `CH.4: AREA 51 SURFACE <D>M >>` |
| **Ch.4A** | At Area 51 waiting open sky | `[ CH.4: HOLD OPEN SKY - AMBUSH! ]` |
| **Ch.4B** | Boss 2 active | `[ DUEL: DEFEAT NIGHTSHADE-9 ]` |
| **Ch.5A** | West of Bunker (`tile < 992`) | `CH.5: AREA 51 BUNKER <D>M >>` |
| **Ch.5A** | Above shaft (`y_tile < 16`) | `[ CH.5: DESCEND INTO DEEP BUNKER ]` |
| **Ch.5A** | Underground (`<N>` = 0..4 kin) | `[ CH.5: FREE CAGED KIN (<N>/5) ]` |
| **Ch.5B** | Underground, 5/5 kin freed | `[ CH.5: EXTRACT PRES. HALE ALIVE ]` |
| **Ch.6A** | Still underground (`!openSky`) | `[ CH.6: ASCEND TO OPEN SKY! ]` |
| **Ch.6B** | Boss 3 active | `[ FINAL DUEL: DEFEAT ARCHON-ZERO ]` |
| **POST** | Ship #6 blueprint ready, unbought | `FORGE SOLARIS-0 IN HANGAR - OR DUEL!` |
| **POST** | Ship #6 owned, no active boss | `SOVEREIGN SKY: PATROL FOR RIVAL DUELS` |
| **POST** | Rematch boss active (`<NAME>`) | `[ RIVAL REMATCH: <NAME> ]` |

---

## 4. PAUSE & MAP DOSSIER: 6 UNLOCKED MYSTERY CLUES

Displayed cleanly in the Pause Story Dossier (`CLUES UNLOCKED: N/6`) so any returning player instantly remembers the full conspiracy and their current objective.

```yaml
- clue: 1
  unlocked_by: Chapter 1 Clear (Power Plant Destroyed)
  title: CLUE 1/6: PRE-WAR SAM GRID
  line1: HUMANS WIRED THE WESTERN POWER PLANT TO AN ANTI-SAUCER
  line2: SAM WALL BEFORE WE DROPPED. EARTH KNEW WE WERE COMING.

- clue: 2
  unlocked_by: Chapter 2 Clear (VALKYRIE-07 Defeated)
  title: CLUE 2/6: VANGUARD FIVE
  line1: VALKYRIE LOGS SHOW FIVE HARVESTER SCOUTS WERE CAPTURED
  line2: THREE WEEKS AGO AND CAGED DEEP BENEATH AREA 51.

- clue: 3
  unlocked_by: Chapter 3 Clear (PROJECT ICARUS Defeated)
  title: CLUE 3/6: THE FIRST WRECK
  line1: CAPT. VANCE REVEALED ICARUS WAS BUILT FROM AN ANCIENT
  line2: PRECURSOR SHIP DUG UP UNDER AREA 51 FORTY YEARS AGO.

- clue: 4
  unlocked_by: Chapter 4 Clear (NIGHTSHADE-9 Defeated)
  title: CLUE 4/6: PROTOCOL ECLIPSE
  line1: ARCHIVIST VEX SENT NIGHTSHADE-9 TO PURGE UNIT-09. THE
  line2: HARVESTER ARMADA FEARS WHAT SLEEPS INSIDE THE VAULT.

- clue: 5
  unlocked_by: Chapter 5 Clear (5 Kin Freed + President Extracted)
  title: CLUE 5/6: SOVEREIGN KEY
  line1: PRES. HALE CONFIRMS KANE USED OUR KIN AS NEURAL DAMPERS.
  line2: WITH THE LOCKS BROKEN, ARCHON-ZERO HAS RISEN TO THE SKY.

- clue: 6
  unlocked_by: Chapter 6 Clear (ARCHON-ZERO Defeated)
  title: CLUE 6/6: ECLIPSE REBORN
  line1: ARCHON-ZERO SHATTERED THE ARMADA LEASH AND GIFTED THE
  line2: SOLARIS-0 BLUEPRINT. COMMISSION IT IN THE HANGAR.
```

### Locked Clue / Dossier Fallback Strings (ASCII)
- `DOSSIER_LOCKED_TITLE`: `CLUES UNLOCKED: 0/6`
- `DOSSIER_LOCKED_LINE1`: `NO INTEL DECRYPTED YET. FOLLOW THE BOTTOM RADAR WEST`
- `DOSSIER_LOCKED_LINE2`: `TO SHATTER THE POWER PLANT AND UNCOVER THE CONSPIRACY.`
- `PAUSE_HEADER_FMT`: `<CH_TITLE>   -   CLUES <N>/6`
- `PAUSE_OBJ_PREFIX`: `GOAL: `

---

## 5. BOSS HUD NAMEPLATES, PHASE TAGS & COMBAT CALLOUTS (FOR `@boss-ai-dev`)

| Boss ID | Base HUD Title | Phase / Stagger HUD Tags | Offscreen Markers | World Combat Callouts |
| :---: | :--- | :--- | :--- | :--- |
| `0` | `VALKYRIE-07` | `VALKYRIE-07 [STAGGERED!]` | `< VALKYRIE` / `VALKYRIE >` | `ARMOR CRACKED!` / `VALKYRIE-07 DOWN!` |
| `1` | `PROJECT ICARUS` | `PROJECT ICARUS [SHIELDED]` / `PROJECT ICARUS [BROKEN!]` | `< ICARUS` / `ICARUS >` | `SHIELD SHATTERED!` / `ICARUS DISABLED!` |
| `2` | `NIGHTSHADE-9` | `NIGHTSHADE-9 [VEILED]` / `NIGHTSHADE-9 [EXPOSED!]` | `< NIGHTSHADE` / `NIGHTSHADE >` | `VEIL RIPPED!` / `NIGHTSHADE PURGED!` |
| `3` | `ARCHON-ZERO` | `ARCHON-ZERO [PHASE 1: RING]` / `ARCHON-ZERO [PHASE 2: SOLAR]` / `ARCHON-ZERO [FINAL: ECLIPSE]` | `< ARCHON` / `ARCHON >` | `RING SHATTERED!` / `SOLARIS-0 BLUEPRINT UNLOCKED!` |

### Arrival Warning Banners (2.5s Open-Sky Telegraph)
- `BOSS_WARN_0`: `INCOMING RIVAL: VALKYRIE-07`
- `BOSS_WARN_1`: `INCOMING RIVAL: PROJECT ICARUS`
- `BOSS_WARN_2`: `ARMADA PURGE: NIGHTSHADE-9`
- `BOSS_WARN_3`: `FINAL TRIAL: ARCHON-ZERO DESCENDING!`

---

## 6. MAP SCREEN SECTOR BRIEFS & LOADING FRAGMENTS

### 5 Map Screen Drop-Zone Briefs (`MapScreen`)
```yaml
- drop_id: 0
  header: SECTOR I: NEVADA PASTURES
  line1: QUIET RURAL DROP ZONE. HARVEST BIOMASS AND CRYSTALS.
  line2: SAM WALL SEALS THE EAST - FLY WEST FOR POWER PLANT.

- drop_id: 1
  header: SECTOR II: WESTERN POWER PLANT
  line1: HIGH-VOLTAGE COOLING TOWERS FEED KANE'S SAM WALL.
  line2: SHATTER THE REACTORS TO OPEN THE RED CANYON ROAD.

- drop_id: 2
  header: SECTOR III: IRON CANYON & BOOM TOWN
  line1: RED ROCK BRIDGES, TRAILERS AND NEON CASINO TOWERS.
  line2: MERIDIAN GUNSHIP PATROL ZONE AND ROAD TO THE RADAR.

- drop_id: 3
  header: SECTOR IV: AREA 51 PERIMETER
  line1: EASTERN RADAR DISH, SECRET HANGARS AND ARMORED GATES.
  line2: BREACH THE SURFACE TO REACH THE DEEP BUNKER SHAFT.

- drop_id: 4
  header: SECTOR V: THE DEEP VAULT
  line1: SUBTERRANEAN REACTORS HOLDING FIVE CAGED HARVESTER KIN.
  line2: PRES. HALE AND THE ANCIENT CRADLE LIE AT THE BOTTOM.
```

### Loading Screen Mystery Fragments (6 Rotating ASCII Tips)
```yaml
- TIP_1: YOUR CLAW IS DEADLIEST - HURL CARS AND TANKS TO SHATTER BOSS SHIELDS!
- TIP_2: THE EASTERN SAM WALL WAS BUILT BEFORE WE ARRIVED. HIT THE POWER PLANT WEST.
- TIP_3: EACH SHIP HAS A UNIQUE FLIGHT FEEL, PASSIVE TRAIT AND TACTICAL MODULE.
- TIP_4: WATCH BOSS TELEGRAPH FLARES - REFLECTED ROCKETS DEAL BONUS STAGGER!
- TIP_5: PAUSE ANYTIME TO READ YOUR STORY DOSSIER AND UNLOCKED MYSTERY CLUES.
- TIP_6: DEFEAT ARCHON-ZERO IN CHAPTER 6 TO UNLOCK THE SOLARIS-0 HANGAR BLUEPRINT.
```

---

## 7. HANGAR SHIP NAMES, MODULES & UNLOCK COPY (FOR `@ship-mechanics-dev` & `@campaign-engine-dev`)

```yaml
ships:
  - idx: 0
    name: SCOUT
    module: EMP DISRUPTER
    desc: HARVESTER HARRIER. NIMBLE HANDLING AND FAST ABDUCTION. MODULE: EMP DISRUPTER.
  - idx: 1
    name: MUSTAX
    module: KINETIC PULSE
    desc: HEAVY SALVAGE BRAWLER. CRUSHING CLAW THROWS AND ARMOR. MODULE: KINETIC PULSE.
  - idx: 2
    name: HORNET
    module: PRECISION LANCE
    desc: CANYON INTERCEPTOR. TOP SPEED AND AGILE DODGE. MODULE: PRECISION LANCE.
  - idx: 3
    name: TALONATOR
    module: GRAVITY WELL
    desc: SIEGE GRAV-LIFTER. HEAVY HULL AND TANK LIFT POWER. MODULE: GRAVITY WELL.
  - idx: 4
    name: XENOCLAW
    module: MICRO-SWARM
    desc: ARMADA PREDATOR. SIPHONS HULL ENERGY ON TAKEDOWNS. MODULE: MICRO-SWARM.
  - idx: 5
    name: SOLARIS-0
    module: SINGULARITY BEAM
    desc_locked: PRECURSOR ARK BLUEPRINT. DEFEAT ARCHON-ZERO IN CH.6 TO UNLOCK COMMISSION.
    desc_unlocked: PRECURSOR APEX ARK. MASTER CLAW RESONANCE AND SPEED. MODULE: SINGULARITY BEAM.

hangar_banners:
  ship6_locked_tag: CH.6 LOCK
  ship6_locked_dialog_title: BLUEPRINT LOCKED
  ship6_locked_dialog_body: DEFEAT ARCHON-ZERO IN CH.6 TO UNLOCK SOLARIS-0 BLUEPRINT!
  module_cooldown_toast: MODULE RECHARGING
  module_no_ammo_toast: NO MODULE CHARGES
  module_locked_toast: UNLOCK MODULE IN HANGAR
```
