# LENS 2: WORLD MAP, 22-STAGE ROUTE & LEVEL DESIGN CLARITY AUDIT (REBORN v8)

> **Owners:** `@campaign-engine-dev` (`level1.bin` parser, `world_map_v9.png`, coordinate/HUD/barrier forensics) + `@narrative-director` (story/comms alignment, goal clarity, Metroidvania design & final merged report)
> **Scope:** Read-only code, binary map (`res/raw/level1.bin`: `1149 x 42` tiles = `18.38 km x 672 m`, `10` collision layers), font binary (`res/raw/smallfont.idx` + `smallfont_00_16b.pvr`), and user screenshot audit. **Zero live device runs claimed; zero source/asset files modified.**
> **Annotated World Map Render:** `scratch/reborn/design/REVISION_V9/world_map_v9.png` (Band 1: Sectors, Drop Zones & 22-Stage Route; Band 2: True `level1.bin` 2D Cross-Section, 12 Underground Caves, Barriers `B1..B5`, Hazards, Boss Arenas & 4 Black Relics; Band 3: Actionable Entity Density & Dead Zones).

---

## EXECUTIVE SUMMARY (14 RANKED FINDINGS: 4 `P0`, 8 `P1`, 2 `P2`)

Grabatron's vanilla `level1.bin` is a richer 2D sandbox than Reborn v8 currently uses: it hides **12 populated underground chambers (`1,454` entities)**, dramatic elevation shifts, and clear landmark silhouettes. Yet v8's 22-stage overlay turns it into a **linear 33.6 km corridor with 31% westward backtracking**, **10 generic "kill anything" filler stages**, **two lethal geometry/visibility traps** (unavoidable High-Alt Flak on the `tx=854..868` mountain ridge; completely invisible Stage 6B Sky Beacons), **misleading barrier & shaft navigation**, **immersion-breaking shop-tier dialogue stuffed into `ARCHON-ZERO`'s mouth**, and a **silently orphaned Radio Dale 51.9 FM side-quest** whose permanent reward is never announced.

---

## RANKED FINDINGS (`P0` / `P1` / `P2`)

### 1. `[P0]` User Screenshot Mysteries Solved: v3 `T4 TALONATOR` 32-Bit Wrap (Fixed in v8) + `[ ]B:` Font/Bevel Clip (STILL LIVE in v8)
- **Evidence:**
  - **User screenshots:** `.user_uploaded/media_1796674049505_531ffd7b.jpg` & `media_1796674050738_ef925fe3.jpg` (captured on **Reborn v3**, fingerprinted by `verify_reborn_v3_jadx/.../CampaignManager.java` `BARRIER_SHORT_TAGS = {"PWR 20", "T2 MUSTAX", "T3 HORNET", "T4 TALONATOR", "T5 XENOCLAW"}` and `[ 1B: UPGRADE SCOUT TO PWR 20 ]`).
  - **Mystery A (`LOCKED / T4 TALONATOR` in starter Pastures):** Radar blue chevron sits at `33.5%` of `1149` tiles (`tx ≈ 385`, 45 tiles west of `B2 tx=430`). In `TiledLevel.java:2119-2125` (`worldToScreenPos`), `x2 = (int)((((long)(in[0] - fpGameCameraX)) * ((long)fpGameCameraScaleX)) >> 16)`. At `cfpScreenPixelsPerMetreX = 524,288` (`TiledLevel.java:56`), `dx = 512` tiles yields `(512 << 20) * 524288 >> 16 = 4,294,967,296L = 2^32`, overflowing 32-bit `int` to `0` (screen center). In v3 (`verify_reborn_v3_jadx/.../CampaignHud.java:135-145`), `paintWorldBarriers()` had **no tile-distance guard**, so `B4` (`tx=896`, `+511` tiles east of `tx=385`) wrapped modulo `512` tiles straight onto screen center (`+115 px`). **Status in v8:** Fixed since v4 via `if (dxTiles < -24 || dxTiles > 24) continue;` (`CampaignHud.java:240-243, 330-332`) and tags updated to `{"PWR 18", "T2 PWR 30", "T3 PWR 52", "T4 PWR 82", "T5 PWR 116"}` (`CampaignManager.java:95-101`).
  - **Mystery B (`[ ]B:` illegible glyph — STILL LIVE in v8!):** Decoded `res/raw/smallfont.idx` + `smallfont_00_16b.pvr`: glyph `'1'` (`rect 33,108,6,16`) has a left-pointing top flag + right stem + left foot that collapses visually into `']'` (`rect 69,108,5,16`) once scaled to `~3 px` wide. Worse, `CampaignHud.java:453` checks `boolean isHD = dh > 360;` — **ALWAYS `false`** even on 1280p phones because `BaseScreen.displayHeight` is virtual `320` (`FrontEnd.java:164`), locking the radar to `stripH = 24 px`, `baseScale = 37683` (`0.575x`), and `ty = y + 4` (`CampaignHud.java:510-519`), jamming orange text directly into `RebornUiPanel.drawArcadePanel`'s `2 px` orange top stripe (`RebornUiPanel.java:193-195`). In v8, `CampaignManager.java:3891` STILL formats `"[ 1B: PWR 18 OR SMASH WEST WALL 3X ]"` -> still reads `[ ]B:`!
- **Impact:** Players misread stage IDs (`[ ]B:`), squint at orange-on-orange clipped text on a 24 px bar, and saw ghost late-game barriers in v3.
- **Proposed Fix:**
  1. Strip outer `"[ "` / `" ]"` brackets from all `cachedRadarText` templates (`CampaignManager.java:3891-3972`) -> use clean `1B - PWR 18 OR THROW CAR 3X` (eliminating `[ 1` visual fusion).
  2. Render radar header in crisp `0xFFF5F8FF` white (not accent orange-on-orange) and bump non-HD strip height `24 -> 28 px` with `ty = y + 6` (`CampaignHud.java:454,514,519`).
  3. In `CampaignHud.java:240`, guard against camera `TiledLevel.fpGameCameraX >> 20` in addition to `ptx` so detached camera pans can never wrap.

---

### 2. `[P0]` Geometrically Impossible High-Alt AA Flak Trap on Boom Town -> Area 51 Ridge (`tx=854..868`)
- **Evidence:** `world_map_v9.png` (Band 2 red highlight box) + `level1.bin` collision scan (`TiledLevel.java:2237`): solid mountain rock rises to **`ty = 3.24`** across **`tx = 846..876`** (at `tx = 854..868`, open sky is only `ty = 0..3`; at `tx = 864..866`, `open_ty = 0..2`) with **ZERO underground tunnel** beneath the ridge. Yet `CampaignManager.java:2500-2520` fires `HIGH-ALT FLAK! DROP ALTITUDE!` (`12..16 HP / 1.15 s`) whenever `tileX >= 435 && tileY < 4` — leaving **`-12 m` of vertical clearance**! Also unguarded against `!RebornBosses.isBossActive()`, blasting players inside `Icarus` (`tx 760..895`) and `Archon` (`tx 940..1085`) duels.
- **Impact:** Players flying legally east from the Radar Dish (`tx=835`) to Area 51 (`tx=896`) are unavoidably bombarded by anti-cheese flak while the HUD screams to drop altitude into solid rock.
- **Proposed Fix:**
  1. Make flak terrain-relative: compute `int floorTy = TiledLevel.getFloorWorldSpace(px, py) >> 20;` and trigger flak ONLY when `tileY < 4 && (floorTy - tileY) > 6` (guarantees `>= 96 m` clearance above mountain peaks).
  2. Suppress High-Alt Flak whenever `RebornBosses.isBossActive()` (`CampaignManager.java:2500`).

---

### 3. `[P0]` Stage `6B: SKY BEACONS` Are 100% Invisible in World Space & Hover Directly Beneath Flak
- **Evidence:** `CampaignManager.java:259, 448, 2786-2829`: `STAGE_6B_BEACON_TILES = { 940, 1020, 1085 }` and `stage6BBeaconMask` are **`private` with ZERO getters**, and `CampaignHud.java` / `RebornBosses.java` contain **zero rendering code** for the 3 beacons. Players must dwell `1.6 s` within `±22` tiles at `tileY <= 11` (`CampaignManager.java:2790-2806`), trapped between ground fire and High-Alt AA Flak (`tileY < 4`), with only a 1D radar diamond (`tx`) and zero altitude/progress feedback. *(Bonus desync: `stage6BBeaconMask` is omitted from `reborn_campaign.bin` while `stageProgress` is saved -> hovering Beacon 0 across restarts completes 3/3.)*
- **Impact:** Right before the Chapter 6 climax, the player is told `[ 6B: SKY BEACONS (0/3) ]` and must guess invisible empty-sky coordinates and altitude bands with zero diegetic landmark.
- **Proposed Fix:**
  1. Expose `getStage6BBeaconTileX(int i)`, `isStage6BBeaconSynced(int i)`, and `getStage6BBeaconDwellPct()` in `CampaignManager` and persist `stage6BBeaconMask` in `reborn_campaign.bin`.
  2. Render towering vertical cyan-gold light columns + pulsing `ty=7` sky capture rings with live dwell fill bars in `CampaignHud.paintWorldBarriers()` (guarded by `|dxTiles| <= 24`).

---

### 4. `[P0]` `"SMASH 3X"` Barrier Prompts Mislead Players & Silently Ignore Grabbed-Car Swings and Ship Rams
- **Evidence:**
  - `CampaignHud.java:41, 294-298` prints `"SMASH 3X"` on the barrier pill; `CampaignManager.java:103-107, 3891-3936` prints `"OR SMASH WEST WALL 3X"` / `"OR SMASH VAULT SEAL 3X"` — AND `CampaignManager.java:3889-3937` prints `"OR SMASH ... 3X"` on the radar **even when `canOverloadBarrier(i)` is `false`** (e.g., wrong tier/PWR)!
  - Yet `CampaignBridge.java:679-687` **explicitly rejects held objects** (`if (obj.grabbed || (obj.objType != 4 && obj.objType != 2) ...) continue;` and requires speed `>= 18 m/s`) while `processWorldBarriers()` (`CampaignManager.java:2344-2405`) shocks player rams for `12..30 HP` with `0` overload credit. On horizontal `B5` (`ty=16, tx>=992`), players must hurl a released vehicle straight down a vertical rock shaft at `>= 18 m/s`!
- **Impact:** Players follow `"SMASH WALL 3X"` literally by ramming the barrier (losing HP) or swinging a held car into it (`0/3` hits!), concluding the overload mechanic is broken.
- **Proposed Fix:**
  1. In `CampaignBridge.scanFastObjectsAgainstBarriers()` (`L679`), accept **fast held-claw swings** (`obj.grabbed && speed >= 14 m/s`) in addition to released throws (`>= 14 m/s`), matching `NpcBridge.scanThrownImpactOnShack()` (`NpcBridge.java:317`).
  2. Change HUD/pill copy from `"SMASH 3X"` to `"THROW CAR / ULT 3X"` (`"THROW/ULT 3X"` on pill) and gate the radar `"OR THROW 3X"` suffix behind `canOverloadBarrier(i)`.

---

### 5. `[P1]` Narrative Immersion Break ("Hangarspeak"): `ARCHON-ZERO` & `VEX` Dialogue Overwritten with Ship-Tier Shop Prompts + Missing Ch.6 Antagonist Beat
- **Evidence:** Compare canonical `STORY_SCRIPT.md` against live v8 `CampaignManager.java`:
  - **Ancient Precursor God-AI reduced to a Hangar clerk:** `CampaignManager.java:3504-3506` (`CH1_CLEAR_2`, Archon's very first eerie whisper from under Nevada!) says `"...UNIT-09... FORGE MUSTAX TIER 2 AND BREACH THE EAST..."`; `L2585-2590` (`CH4_START`) **deleted Vex's betrayal reveal** (`"VEX KNEW I SLEPT HERE. YOUR FLEET FEARS WHAT I CARRY."`) and replaced it with `"COMMISSION TALONATOR TIER 4 TO CRUSH AREA 51 ARMOR."`; `L2596, 3005, 3587` repeat `"FORGE XENOCLAW TIER 5"`.
  - **Main antagonist vanishes before the finale:** `CH2_CLEAR_2` (Archon warning why 5 scouts were sent) and `CH6_BOSS_P2` (Vex's desperate Ch.6 scream as Archon's Override threatens the Armada tether) were cut (`CampaignManager.java:3330-3346`). Vex never speaks again after Ch.4!
  - **Contradicts v8 gameplay:** Comms demand `"COMMISSION MUSTAX T2 / HORNET T3 / TALONATOR T4 / XENOCLAW T5"`, even though v8 `SMASH 3X` explicitly lets players breach without buying those tiers!
- **Impact:** Shatters the sci-fi conspiracy tone right at the biggest mystery beats (`Ch.1` reveal, `Ch.4` twist, `Ch.6` climax) while feeding players stale ship-tier instructions.
- **Proposed Fix:**
  1. Restore pure in-character mystery dialogue from `STORY_SCRIPT.md` (`CH1_CLEAR_2`, `CH2_CLEAR_2`, `CH4_START`, `CH6_BOSS_P2`) across `CampaignManager.java:2548-2614, 3330-3346, 3503-3590` — keep PWR/ship prompts strictly in HUD/Hangar UI, NEVER in `ARCHON-ZERO`'s voice.
  2. Add a brief Ch.6 Phase 2 comms interruption from `ARCHIVIST VEX` (`"SURRENDER THE PRECURSOR CORE NOW, ROGUE SCOUT!"`) before Archon's Phase 3 line so the 3-way conflict resolves visibly on screen.

---

### 6. `[P1]` Radio Dale 51.9 FM (`RebornNpcWorld`) Silently Orphaned from UI — Zero Comms, Zero Dossier, Zero Reward Notification
- **Evidence:**
  - `CommsDialogUI.java:26,35,44,53,93` defines `SPEAKER_DALE = 5` (`"RADIO DALE 51.9"`) and preloads `portrait_dale.webp` into GPU memory every run, yet **`SPEAKER_DALE` has 0 callers anywhere in `src/`**.
  - `CampaignManager.java:277-281, 651-677` implements `getSideQuestDossierLine()` & `getSideQuestDossierColor()`, yet **`CampaignHud.java:855` removed it (`0` callers in `src/`)** and `LANDMARK_TILES` (`CampaignHud.java:53-58`) omits `TILE_RADIO_SHACK = 231`.
  - `RebornNpcWorld.java:703` (`CampaignManager.onRadioShackWrecked();`) and `L1031` (`CampaignManager.onRadioDaleAbducted();`) **discard the `boolean justCompleted` return value** — showing ZERO toast or comms when the player unlocks permanent `PIRATE JAMMER (-18% AA / +10% CR)`!
- **Impact:** Reborn's sole bespoke optional landmark/NPC (`1,633` lines of code + 3D sheets + portrait) has zero voice personality, zero Pause/Radar discoverability, and zero feedback upon completing its quest.
- **Proposed Fix:**
  1. Trigger 2 punchy one-time `SPEAKER_DALE` comms beats (`discoverTriggered` when approaching `tx=231`, plus quest completion announcing `"PIRATE JAMMER UNLOCKED: -18% AA / +10% CR!"` when `onRadioShackWrecked()` / `onRadioDaleAbducted()` returns `true`).
  2. Add a subtle green tick at `tx=231` on the radar strip and show `CampaignManager.getSideQuestDossierLine()` in the Pause Dossier's bottom footer once discovered.

---

### 7. `[P1]` Area 51 Bunker Shaft Coordinate Mismatch & Misleading 2D Arrow (`tx=1045` Solid Concrete vs Real Shafts `999..1001` & `1134..1136`)
- **Evidence:** `world_map_v9.png` (Band 2 green shaft callout) + `level1.bin` open-air scan across `ty = 14..18`: ONLY TWO vertical entrances enter the Deep Vault — **West Shaft `tx = 999..1001`** and **East Shaft `tx = 1134..1136`** (`tx = 1002..1133` is `132` tiles of impenetrable concrete at `ty = 14.5`). Yet:
  - `CampaignManager.java:268` defines `TILE_BUNKER_SHAFT = 1045` (Hale's underground reactor `(1045, 33)`).
  - `STAGE_TARGET_TILE_X[STAGE_5B..5D] = {1030, 1060, 1045}` (`L208`) and `STAGE_TARGET_TILE_X[STAGE_6A] = 980` (`L209`, solid rock `20` tiles west of the shaft!).
  - `CampaignHud.java:633-647` (`paint2DVaultArrowIfNeeded`) points **straight DOWN** into solid concrete whenever `ptx >= 988 && pty < 16` (`5B..5D`) and **straight UP** into solid concrete ceiling whenever `pty >= 13` (`6A`)!
- **Impact:** Players in Ch.5 & Ch.6 repeatedly dive or boost straight into solid Area 51 concrete obeying the HUD arrow, unsure where the actual shaft opening is.
- **Proposed Fix:**
  1. Set `TILE_BUNKER_SHAFT = 1000` (and recognize East Shaft `1135`).
  2. In `CampaignHud.paint2DVaultArrowIfNeeded()` (`L633-658`) & `refreshHudCache()` (`L3768-3777`), route surface players (`pty < 16` in `5B..5D`) and underground players (`pty >= 14` in `6A`) horizontally toward the nearest open shaft (`1000` or `1135`, within `±6` tiles) BEFORE flipping the arrow vertically DOWN/UP!

---

### 8. `[P1]` Drop-Zone Spawn Mismatches, Missing Boom Town DZ, Contradictory Lock PWRs & `TARGET` Badge Stamped on Locked Pins
- **Evidence:**
  - **`level1.bin` spawn points (`cStartPointCodes = {255, 252, 249, 250, 251}`, plotted on `world_map_v9.png` Band 1):**
    - **DZ1 PowerPlant (`code 252`):** `4/9` spawns (`tx = 119, 134, 146, 156`) drop you **EAST of `B1 (tx=112)`** (`44%` wrong side of wall!).
    - **DZ3 Area51 (`code 250`):** `3/13` spawns (`tx = 805, 843, 888`) drop you **WEST of `B4 (tx=896)`** (in Boom Town/Radar!).
    - **DZ4 Bunker (`code 251`):** `1/3` spawns (`(1132, 2)`) drops you on the **surface at `ty = 2 < 4` — directly inside High-Alt Flak!**
  - **Contradictory Lock PWRs:** `MAP_DROP_ZONE_REQ_PWR = {0, 18, 44, 78, 112}` (`CampaignManager.java:160-162, 875-885`) disagrees with `BARRIER_REQ_PWR = {18, 30, 52, 82, 116}` (`L86`): DZ2 asks `PWR 44` (`+14` above `B2`), while DZ3 (`78 < 82`) & DZ4 (`112 < 116`) let players buy & deploy inside a locked barrier (triggering Frame-1 teleport repulsion!).
  - **`MapScreen` `TARGET` badge on LOCKED pins (`4/6` chapters):** `CHAPTER_TARGET_DROP_ZONE = {1, 2, 2, 3, 4, 3, -1}` (`CampaignManager.java:306-308`) + `CampaignHud.java:1089-1164` puts the golden `TARGET` badge directly onto locked pins during `1A` (DZ1 locked), `2A` (DZ2 locked), `4A` (DZ3 locked), and `5A..5B` (DZ4 locked!).
  - **Missing Boom Town Drop Zone:** Dying in Ch.3 (`tx 716..835`) forces a `150..570`-tile (`2.4–9.1 km`) respawn commute.
- **Impact:** Players pay thousands of crystals for Drop Zones that spawn them on the wrong side of barriers or inside flak, and get told on `MapScreen` to click a `TARGET` pin that pops `"SECTOR LOCKED"`.
- **Proposed Fix:**
  1. Clamp `TiledLevel.startPoints` per DZ at deploy (`DZ1 tx <= 105`, `DZ3 tx >= 910`, `DZ4 ty >= 20`) and sync `MAP_DROP_ZONE_REQ_PWR` to `{0, 18, 30, 82, 116}`.
  2. In `CampaignManager.getRecommendedDropZone()` (`L984-990`), fall back to the highest *unlocked* Drop Zone when the target DZ is still locked (so `TARGET` NEVER marks a locked pin).
  3. Auto-unlock the matching Drop Zone free (or at `-50%`) upon breaching `B1/B2/B4/B5`, and add a Boom Town (`tx ~ 745`) spawn option or move DZ2 east upon Ch.3 start.

---

### 9. `[P1]` 22-Stage Route Slogs (`31%` Backtrack / `6.88 km` Haul), Dead Desert Under Stage `2C (tx=640)` & 10/22 Generic "Kill Anything" Stages
- **Evidence (`world_map_v9.png` Bands 1 & 3 + `CampaignManager.java:203-211, 2917-2981`):**
  - **Total zero-death linear distance = `2,100 tiles` (`33.60 km`):** East `1,215t` (`19.44 km`), **Westward Backtrack `648t` (`10.37 km` = `31%`)**, Vertical `52t` (`0.83 km`).
  - **Worst dead commute:** `1C (Power Plant tx=25)` -> `2A (SAM Wall tx=455)` = **`+430 tiles` (`6,880 m`, ~2.5–3 min of empty flight across already-cleared Pastures)** because DZ2 Canyon isn't unlocked yet!
  - **Three pointless yo-yo reversals:** `2C (640) -> 2D Valkyrie (560)` (`-80t`), `4C (1060) -> 4D Nightshade (960)` (`-100t`), `6B Beacons (940/1020/1085) -> 6C Archon (960)` (`-125t`).
  - **Dead stretch directly under Stage `2C RELAY PURGE (tx=640)`:** `world_map_v9.png` Band 3 proves `tx = 625..650` is the **longest empty stretch on the entire map (`26 tiles / 416 m`, `0` actionable entities)**; `tx = 600..649` has only `2` military units and `0` buildings!
  - **10 of 22 stages ignore `objType`/`objClass` (`CampaignManager.java:2917-2981`):** `2B CANYON AMBUSH` (10) & `2C RELAY PURGE` (6) share the exact `tx 430..716` band (abducting 6 goats clears `"RELAY PURGE"`!); `4B ARMOR SMASH` (10), `4C HANGAR SIEGE` (8), and `5A SHAFT SIEGE` (10) stack three identical kill-anything counters on the same `140`-tile Area 51 strip (`50%` of all 22 stages are crammed into the easternmost `22%` of the map!).
- **Impact:** Mid-campaign feels padded with repetitive "wreck N anything" chores, dead desert flying, and bizarre zig-zags backward to summon bosses.
- **Proposed Fix:**
  1. Re-anchor forward flow: move `2C` target to Iron Canyon military cluster (`tx=575`), summon `2D Valkyrie` forward at `tx=660`, `4D Nightshade` at `tx=1040`, and `6C Archon` at `tx=1060` (cuts `~305` tiles / `4.9 km` of yo-yo backtracking).
  2. Filter `onStageWorldAction()` by actual target class (`4B` tanks/military vehicles, `4C` Area 51 buildings/hangars, `2C` military/helis/AA) and trim redundant `5A` or merge `4B+4C` into one punchy siege.
  3. On Ch.1 completion, grant free Canyon Drop Zone access (or auto-prompt quick redeploy) to eliminate the `6.88 km` Ch.1->Ch.2 slog.

---

### 10. `[P1]` Stage `3C` Fallback Skips Vanilla `Mission 29` -> Endless Fighter Jets Bombing `PROJECT ICARUS` + Early-Clear Bounty Forfeits
- **Evidence:**
  - `CampaignManager.java:2943-2953` (`STAGE_3C` fallback): wrecking `6` arbitrary buildings/structures (`actionType == 3`) in `tx 800..895` calls `onCh3RadarCleared()` (`L3097-3110`), advancing immediately to `STAGE_3D (ICARUS DUEL)` **WITHOUT completing vanilla `Mission 29` or calling `SpawnerManager.setDeathZoneEnabled(2, false)`** (unlike Ch.1's `forceCompletePowerPlantMission()`, `L2645`)!
  - **Early-clear bounty skips:** Because `canOverloadBarrier(0)` is `true` at `STAGE_1A` (`BARRIER_REQ_CHAPTER[0] == 0`, `L1088`), smashing `B1` early and wrecking the Power Plant jumps straight to `STAGE_2A` (`L3071-3074`), **permanently forfeiting `STAGE_1A (450 cr) + STAGE_1B (800 cr) = 1,250 cr`**. Same in Ch.3: destroying Radar before `3B` jumps via `stageIndex = STAGE_3C` (`L3103-3105`), **forfeiting `3A (1,600) + 3B (2,200) = 3,800 cr`**!
- **Impact:** Players fighting `PROJECT ICARUS` get relentlessly carpet-bombed by vanilla's undefeated Fighter Jet Death Zone, while aggressive explorers permanently lose `1,250–3,800 cr` in skipped stage bounties.
- **Proposed Fix:**
  1. Inside `onCh3RadarCleared()` (`L3097`), call a `CampaignBridge.forceCompleteRadarMission()` mirror that executes `Mission 29.stopSuccess()` (disabling `PlaneManager.shouldPlanesSpawn` & Death Zone 2 cleanly).
  2. Gate `canOverloadBarrier(0)` behind `stageIndex >= STAGE_1B` (or retroactively pay skipped `stageBountyClaimedMask` bits on chapter clear).

---

### 11. `[P1]` Misleading Hazard & Upgrade Prompts: `"UPGRADE SHIELD LV.3!"`, `"UPGRADE CLAW"`, and False `"DANGER: REC PWR"` Banners
- **Evidence:**
  - **Vault Jammer (`CampaignManager.java:2526-2530` + `ShipBridge.java:2528-2533`):** Drains `-4 HP/s` when `getHazardResistancePerc() < 18` and flashes `"VAULT JAMMER - UPGRADE SHIELD LV.3!"`. Because `getHazardResistancePerc()` multiplies **bought pips above `MIN_UPGRADES_MIRROR[s][1]`** (`* 7%`), a brand-new `38,000 cr` **XenoClaw T5** (displaying **4 lit Shield bars**) has `0%` resistance and must buy **3 pips (`12,350 cr`, showing 7 lit bars!)** to stop `"UPGRADE SHIELD LV.3!"`!
  - **Claw Lift Tier (`ShipBridge.java:2507-2515, 2640`):** Blocks lifting Super Boulders (`T2`), Casino Signs/Uncracked Tanks (`T3`), A51 Ceramic Tanks (`T4`), and Vault Caged Kin (`T5`) with `"ARMOR TOO HEAVY - UPGRADE CLAW"` — **there is NO upgrade called "CLAW" in the Hangar** (the hidden `+1 Lift Tier` comes from buying `+2` `MAGNET` pips, which `ShipBridge.java:108` never even mentions!).
  - **False Danger Badge (`CampaignManager.java:86, 1197-1214, 3762-3763`):** `getSectorRecPwr` (`10/18/40/66/96/124`) sits `8–14 PWR` *higher* than `BARRIER_REQ_PWR` (`18/30/52/82/116`), immediately flashing `"DANGER: REC PWR 40 / 66 / 96 / 124"` on players who *legally* met the barrier PWR!
- **Impact:** Players buy upgrades or hunt Hangar menus that don't match what HUD warnings claim, eroding trust in every progression prompt.
- **Proposed Fix:**
  1. Compute Vault Jammer immunity from **absolute Shield level (`>= 5` or `>= 2` pips bought)** and change alert text to `"VAULT JAMMER - BUY +2 SHIELD PIPS!"` (or grant XenoClaw/Solaris native Vault Jammer immunity!).
  2. Change `"ARMOR TOO HEAVY - UPGRADE CLAW"` to `"NEED TIER X OR +2 MAGNET LIFT!"` and document `+2 MAG = +1 LIFT TIER` in `ENHANCEMENT_DESCS_V5[2]` (`ShipBridge.java:108`).
  3. Sync `getSectorRecPwr()` (`L1197-1214`) to `{10, 18, 30, 52, 82, 116}` to match `BARRIER_REQ_PWR` 1:1.

---

### 12. `[P1]` Zero True Metroidvania Exploration Loop — 11 of 12 Populated `level1.bin` Underground Caves (`382` Entities + 2 Relics) Are Completely Unused!
- **Evidence (`world_map_v9.png` Band 2 + `level1.bin` subterranean scan):** Aside from Area 51 Deep Vault (`tx 995..1144`, `1,072` ents), vanilla `level1.bin` ALREADY contains **11 richly sculpted, fully populated underground caves & sub-facilities (`382` entities + 2 of the 4 Black Relics!)** that v8 never names, marks, or gates:
  1. **Power Plant Sub-Facility** (`tx 3..31, ty 16..24`, `29t` wide, `114` ents + `A51CtrlPanel1 (16,23)` + Scientists & Kempy commandos!)
  2. **Power Plant Ridge Tunnel** (`tx 57..83, ty 10..17`, `27t` wide, `21` ents — runs directly beneath Vanilla DZ1!)
  3. **Dale's Underground Red-Crystal Vault** (`tx 205..230, ty 16..27`, `26t` wide, `16` ents + 4 Red Crystals right beneath Dale's Shack `tx=231`!)
  4. **Pastures Deep Cavern** (`tx 266..315, ty 16..30`, `50t` wide, `52` ents + **Super Boulder `119`** + Kempy/Elite Cops right beneath the starter zone!)
  5. **Iron Canyon Mega-Chasm** (`tx 544..608, ty 14..39`, **`65t` wide x `25t` deep**, `86` ents + **Black Relics `(546,32)` & `(586,37)`!**)
  6. **Pre-A51 Sub-Vault (`tx 924..949`, `25` ents)** + 5 smaller crystal pockets (`458..464`, `680..698`, `795..799`, `819..836`, `978..989`).
- **Impact:** All 5 barriers (`B1..B5`) are strictly linear main-road tollbooths. Players never experience the thrill of spotting a mysterious sealed cave in Pastures or Canyon on Run #1 and returning later with Mustax/Talonator/XenoClaw to crack it open.
- **Proposed Fix (Big Level-Design Blueprint — "5 Optional Precursor Vault Pockets" using existing `level1.bin` geometry, zero map edits!):**
  - Turn the 4 biggest early/mid caves into **named, radar-marked `?` Optional Metroidvania Pockets** gated by **ship abilities / Lift Tiers** (NOT linear story locks!):
    1. **`PASTURES DEEP CAVERN (tx 266..315)` — Early Tease!** Player sees the **Super Boulder (`id 119`)** plugging the cavern throat on Run #1 -> requires **Mustax T2 / Lift Tier 2** (`+1,200 cr` Cache + hidden Archon Audio Log!).
    2. **`DALE'S CRYSTAL VAULT (tx 205..230)` — Side-Op Tie-In!** Beneath Dale's Shack (`tx=231`); wrecking the Shack or popping the hatch opens a direct drop into the 4 Red Crystals + secret `+500 cr` Pirate Stash.
    3. **`POWER PLANT SUB-FACILITY (tx 3..31, ty 16..24)` — Mid-Game Return!** Secret Meridian black-site lab hidden right under Ch.1's cooling towers (`114` ents + `A51CtrlPanel1`!) — return with **Hornet T3 / Shield Lv.2+** to smash the panel for a **Permanent `+10% Module Cooldown` Relic**!
    4. **`IRON CANYON MEGA-CHASM (tx 544..608, ty 14..39)` — Heavy-Lift Vault!** `65t x 25t` vertical abyss housing **2 Static Black Relics** + heavy tanks — mark with pulsing gold `?` radar ping once flown over; returning with **Talonator T4** Gravity Well + Ceramic Tank lift turns it into an unforgettable vertical treasure dive!
  - Reveal each pocket on the bottom radar as a subtle `?` pip once discovered and show `SECRETS 0/4` in the Pause Dossier -> instant, authentic Metroidvania return excitement!

---

### 13. `[P2]` Stage `5B UNSEAL VAULT` Semantic Inversion & Inconsistent Barrier-Breach Rules
- **Evidence:** `CampaignManager.java:2485-2491, 2969-2973`: Breaching `B2`, `B3`, or `B4` immediately clears `2A`, `3A`, and `4A`. By contrast, breaching `B5` (`ty=16`) does **NOT** clear `STAGE_5B ("UNSEAL VAULT")` — the player must THEN kill `8` underground targets inside `tx >= 990, ty >= 16` *after* the Vault seal is already gone, while `B1` similarly leaves `STAGE_1B ("WEST HV BREACH")` unfinished until `4` more kills!
- **Impact:** Players breach the Vault laser seal, expect `"UNSEAL VAULT"` to complete, and get confused why the stage still reads `5B: UNSEAL VAULT (0/8)` inside an already-open vault.
- **Proposed Fix:** Rename `STAGE_5B` to `"VAULT DAMPERS"` (and `STAGE_1B` to `"WEST OUTPOST"`) once their barrier is breached, or make breaching `B5` cleanly complete `5B` and fold the `8` vault defenders into `5A`.

---

### 14. `[P2]` `MAP_SECTOR_HEADERS` 5-Sector vs `getSectorRecPwr` 6-Sector Numbering Mismatch
- **Evidence:** `CampaignManager.java:352-358` labels the 5 MapScreen Drop Zones `SECTOR I (Pastures)`, `SECTOR II (Power Plant)`, `SECTOR III (Iron Canyon)`, `SECTOR IV (Area 51 Surface)`, `SECTOR V (Deep Vault)` — omitting Boom Town/Radar completely — whereas `getSectorRecPwr()` (`L1197-1214`) partitions the world into **6 sectors** (`Sector IV = Boom Town/Radar`, `Sector V = Area 51`, `Sector VI = Deep Vault`).
- **Impact:** Minor world-geography confusion when comparing MapScreen labels against Sector III/IV/V lore references and Boom Town's `B3` barrier.
- **Proposed Fix:** Label MapScreen DZ3 as `SECTOR V: AREA 51 SURFACE` and DZ4 as `SECTOR VI: THE DEEP VAULT` (noting Boom Town / Sector IV east of Canyon on DZ2's brief), keeping sector numbering 100% consistent across code, MapScreen, and dossier.

---

## APPENDIX: 22-STAGE ROUTE & CLARITY QUICK-REFERENCE MATRIX (`level1.bin` + v8 `CampaignManager.java`)

| Stage | Name | Target `tx` | Leg `Δtx` (`m`) | Gate / Trigger | Key v8 Clarity / Level-Design Issue |
| :---: | :--- | :---: | :---: | :--- | :--- |
| `1A` | `PASTURE RECON` | `260` | `0` | 8 any (`112..430`) | `MapScreen` puts `TARGET` on locked DZ1; `B1` overloadable early (skips `1A/1B` = `-1,250 cr`). |
| `1B` | `WEST HV BREACH` | `92` | `-168` (`2.69 km` W) | `B1` (`PWR 18` / `3x`) + 4 (`<112`) | Radar `[ 1B:` reads `[ ]B:`; `"SMASH 3X"` rejects held swings/rams; 4/9 DZ1 spawns drop east of `B1`. |
| `1C` | `GRID BLACKOUT` | `25` | `-67` (`1.07 km` W) | Power Plant (`M13`) | `CH1_CLEAR_2` puts `"FORGE MUSTAX TIER 2"` in `ARCHON-ZERO`'s voice! |
| `2A` | `BREACH SAM WALL` | `455` | **`+430` (`6.88 km` E)** | `B2` (`T2 PWR 30` / `3x`) | **Longest dead backtrack on map** across cleared Pastures; DZ2 says `PWR 44` (`!=30`); `RecPWR 40` triggers false danger. |
| `2B` | `CANYON AMBUSH` | `560` | `+105` (`1.68 km` E) | 10 any (`430..716`) | Generic kill-anything counter; passes right over unused 65t Iron Canyon Mega-Chasm (`544..608`). |
| `2C` | `RELAY PURGE` | `640` | `+80` (`1.28 km` E) | 6 any (`430..716`) | Target `tx=640` sits dead center in **416m empty desert (`tx 625..650`, 0 entities!)**; goats count as relays. |
| `2D` | `HIVE-CARRIER DUEL` | `560` | `-80` (`1.28 km` W) | Boss 0 `Valkyrie` (`490..710`) | Unnecessary `-80t` yo-yo west; `CH2_CLEAR_2` Archon mystery beat dropped. |
| `3A` | `PHASE-LOCK BREACH` | `735` | `+175` (`2.80 km` E) | `B3` (`T3 PWR 52` / `3x`) | `RecPWR 66` triggers false danger at legal `PWR 52`; no Boom Town Drop Zone. |
| `3B` | `NEON BLACKOUT` | `765` | `+30` (`0.48 km` E) | 12 any (`716..840`) | Early Radar kill skips `3A+3B` (`-3,800 cr` lost forever). |
| `3C` | `RADAR ASSAULT` | `835` | `+70` (`1.12 km` E) | `M29` OR 6 destructs (`800..895`) | 6-destruct fallback **never disables vanilla Fighter Jet Death Zone 2!** |
| `3D` | `ICARUS DUEL` | `835` | `0` | Boss 1 `Icarus` (`760..895`) | Unavoidable **Flak Mountain Ridge (`tx 854..868`, `ty=3.24`)** overlaps eastern arena! |
| `4A` | `QUARANTINE BREACH` | `920` | `+85` (`1.36 km` E) | `B4` (`T4 PWR 82` / `3x`) | `CH4_START` deletes Vex betrayal for `"COMMISSION TALONATOR T4"`; DZ3 `PWR 78 < 82` + 3/13 spawns west of `B4`. |
| `4B` | `ARMOR SMASH` | `1030` | `+110` (`1.76 km` E) | 10 any (`>=896, y<16`) | Ignores `objClass` (soldiers/crates count as "Armor Smash"). |
| `4C` | `HANGAR SIEGE` | `1060` | `+30` (`0.48 km` E) | 8 any (`>=960, y<16`) | Identical kill-anything counter on same A51 strip as `4B`. |
| `4D` | `NIGHTSHADE DUEL` | `960` | `-100` (`1.60 km` W) | Boss 2 `Nightshade` (`>=920`) | `-100t` yo-yo west; `RecPWR 96` vs `82`. |
| `5A` | `SHAFT SIEGE` | `1005` | `+45` (`0.72 km` E) | 10 any (`>=920, y<16`) | 3rd straight generic surface counter on same A51 strip; `MapScreen` `TARGET` on locked DZ4. |
| `5B` | `UNSEAL VAULT` | `1030` | `+25` (`0.40 km` E) | `B5` (`T5 PWR 116` / `3x`) + 8 (`y>=16`) | Real shafts are `999..1001` & `1134..1136` (arrow points into solid concrete!); Vault Jammer lies `"SHIELD LV.3!"`. |
| `5C` | `VANGUARD RESCUE` | `1060` | `+30` (`0.48 km` E) | 5 Caged Kin (`x>=990, y>=16`) | Talonator (`<2 Mag`) `SMASH 3X` hard-softlocks on Lift Tier 5 (`"UPGRADE CLAW"` nonexistent stat!). |
| `5D` | `HALE EXTRACTION` | `1045` | `-15` (`0.24 km` W) | Abduct Hale (`M40`) | DZ4 spawn `(1132, 2)` drops player on surface inside High-Alt Flak! |
| `6A` | `ASCENT UNDER FIRE` | `980` | `-65` (`1.04 km` W) | 6 any (`>=896, y<=14`) | Target `tx=980` is solid rock west of shaft; 2D arrow points UP into concrete ceiling. |
| `6B` | `SKY BEACONS` | `940/1020/1085` | `+145` (`2.32 km`) | Dwell `1.6s` x3 (`y<=11`) | **100% invisible beacons** below High-Alt Flak + unsaved `stage6BBeaconMask`. |
| `6C` | `ARCHON CLIMAX` | `960` | `-125` (`2.00 km` W) | Boss 3 `Archon-Zero` (open sky) | `-125t` yo-yo west from Beacon 3; `VEX` missing from Phase 2 climax dialogue. |
