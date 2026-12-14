# Grabatron: REBORN v1 — Red-Team QA Audit (Graphics, HUD, GL State & Audio)

**Auditor:** `breaker-gfx-audio`  
**Target Artifact:** `Grabatron_Reborn_v1.apk` (decompiled via `verify_reborn_v1_jadx`, disassembled via `apktool_out`, cross-checked against clean-room `reborn/src` and packed `reborn/assets/packed/*.webp` + `res/raw/*.idx` / `*.pvr` / `*.ogg`)  
**Methodology:** Zero assumptions — every verdict below is proven directly from Dalvik smali / decompiled bytecode, binary `.idx`/`.pvr` headers, decoded WebP pixel coordinates, and exact fixed-point integer arithmetic.

---

## Executive Verdict & Severity Summary

**SHIP-READINESS VERDICT: NO-GO (4 `P0-CRITICAL`, 7 `P1-HIGH`, 5 `P2-POLISH`)**

The core rendering foundation is **solid** — `RebornGfx` sprites render **upright** (not upside-down), boss `flipX` + pitch rotation math is **correct**, `SOLARIS-0` in-flight hull/chain/claw socket alignment is **on-target**, all 19 SFX IDs map to **valid existing `.ogg` files**, `textureCache` slots (`300..500`) have **zero collision** with `R.raw.*` (`0..236`), and `GL_COLOR_ARRAY` is cleanly disabled on state transitions.

However, **four `P0-CRITICAL` visual/UI breakage defects** and **seven `P1-HIGH` audio/GL/HUD defects** reproduce deterministically in normal play on both Pixel 10 Pro (`714×320`) and classic `480×320`:

| ID | Severity | Area | Short Summary |
|---|---|---|---|
| **P0-GFX-01** | `P0-CRITICAL` | Hangar / `ShipBridge` | `SOLARIS-0` Hangar preview renders `149×149` inside a `112px` row (`18px` top/bottom overflow at `scrollY=0`) and **floats unclipped across all 6 Row-1 ship tabs when scrolling** (`glGraphics.clipRect` is a no-op; `RebornGfx` ignores `visibleRect`). |
| **P0-HUD-01** | `P0-CRITICAL` | Map / `CampaignHud` | At `714×320`, Map Dossier `(156,12)-(576,60)` **buries Power Plant (62% covered, `39×24px`) and Canyon (54% covered, `39×21px`) markers**, and silently suppresses the `"TARGET"` pill for **5 of 6 chapters** (Ch.1, 2, 3, 4, 6). |
| **P0-HUD-02** | `P0-CRITICAL` | HUD / `RebornGamepad` | Gamepad Toast Pill shares the exact same bottom-center anchor (`dh - safeBottom - 4`) as World Radar and renders on top: **100% obliterates `Campaign.WorldRadar`** at both `714×320` (`292×24px`) and `480×320` (`210×24px`), plus clips `CommsBox` (`379×3px`) and covers `Ship.TextWeapons` (`29×16px` at `480×320`). |
| **P0-HUD-03** | `P0-CRITICAL` | HUD / `CommsDialogUI` | At `480×320`, `CommsBox` `(30,233)-(450,281)` **collides directly with `Ship.ModulePill` (`75×13px`, 76% buried behind portrait) and `Ship.CtrlWeapon` (`18×11px`)** on every dialogue line. |
| **P1-AUD-01** | `P1-HIGH` | Audio / `SoundBank` | `sfxPlayStereo` only mutes (`setVolume(0,0)`) instead of calling `sfxPool.stop()` before overwriting `sfxStreamID[idx]`, leaking ghost streams against the **`cNumSFXStreams = 8`** cap and starving audible SFX. |
| **P1-AUD-02** | `P1-HIGH` | Audio / Modules & Bosses | Frame-0/1 double-triggers & burst spam: Precision Lance (`5× ID 25` in `0.33s`), Micro-Swarm (`6× ID 21` + `5× ID 1` simultaneous), Singularity Beam + Boss Hit (`ID 60` same-frame mute-leak every `0.20s`), Aegis Reflect multi-rocket loop, and Shielded Icarus unthrottled spam (`return 0` before `fpHitIFrames`). |
| **P1-AUD-03** | `P1-HIGH` | Audio / Lifecycle | `RebornDisplayAudio.onWindowFocusChanged(false)` kills & zeroes `sfxStreamID[i]` without resetting `GameSoundManager.sfxLooping[i]` -> **all looping world SFX stay permanently silent after focus return**. Also **TOCTOU race** in `SoundBank.sfxPlayStereo` (`isAudioAllowed()` checked outside `AUDIO_LOCK`) allows SFX to start after `autoPause()`. |
| **P1-GL-01** | `P1-HIGH` | GL / `SimpleGLRenderer` | If `loadTexureFromImage` fails (e.g., `1000ms` timeout on heavy context-loss resume), it calls `glBindTexture` + `glDeleteTextures` (leaving GL bound to `texId == 0`) without resetting `last_texture = -1` -> next sprite using stale `last_texture` skips bind and draws a **solid white/tinted square**. |
| **P1-HUD-04** | `P1-HIGH` | HUD / `RebornBosses` | Boss offscreen edge pills (`y ∈ [77..268]` / `[73..276]`) have zero HUD exclusion zones: collide with **`Ship.BoostBadges` (`92×59px`)**, **`Ship.ModulePill` (`96×13px`)**, **`Ship.CtrlWeapon` (`40×6px`)**, **`TopHUD.MissionInfo` (`94×36px`)**, and at `480×320` **`Campaign.CommsBox` (`71×43px`)**. |
| **P1-HUD-05** | `P1-HIGH` | HUD / Boss + Mission | `Boss.HPBar` overlaps **`TopHUD.MissionInfo`** (`20×20px` at `714×320`, `29×20px` at `480×320`) and **`Game.FixedWorldText`** (`251×4px` / `219×13px`), which also collides with `MissionInfo` and `BoostBadges`. |
| **P1-HUD-06** | `P1-HIGH` | HUD / `BitmapFont` | `BitmapFont.drawTextWithScale` (`fpScale != 65536`) **silently drops the caller's `ClipRect`** (`BitmapFont.java:229` calls `drawImageScaledClipped` which only clips to `BaseScreen.visibleRect`), rendering every `hudClip`/`textClip`/`uiClip` passed by Reborn code completely non-functional. |
| **P2-GFX-01** | `P2-POLISH` | Bosses / World | Circular boss hitboxes (`r=34–41px`) leave `22.5–29px` non-collidable overhang on `2:1` sprites; `drawEnergyRing` draws `124–152px` tall circles around `52–70px` tall bosses and leaks `BaseScreen.getScaledX` (`1.4875×` at `714×320`) into world-space radii. |
| **P2-GFX-02** | `P2-POLISH` | `SOLARIS-0` / `ShipBridge` | Static single-frame open claw (`ship6_claw.webp` only shrinks `1.10× -> 0.95×` on grab); extra `±4.22°` visual hull bank desyncs ~1.3px from `fpRot`; claw ignores `fpFadeAlpha`; `Ship6TabImage` kills `GuiControl`'s additive press-highlight glow. |
| **P2-GL-01** | `P2-POLISH` | GL / Blend & Batch | `RebornBosses.paintWorld` lacks initial `resetGraphicsState` (Archon beam & telegraph lines inherit `blendMode=1` if last layer 4–9 `GameObj` drew an additive arrow/glow); vanilla `BatchGLRenderer.drawLines2D` clamps at `767` segments (`2304` floats) into `1536`-float `line_pts` (latent OOB if `>511` chained same-color lines). |
| **P2-AUD-01** | `P2-POLISH` | Audio / Polish | `ID 23` (`pistol_01`) used for boss plasma volleys; `ID 66` (`electric_shock_loop`) played non-looping for weapon unlock & boosts; vanilla Pause menu stops `GameSoundManager.process()` without pausing active looping world SFX. |
| **P2-HUD-01** | `P2-POLISH` | HUD / Scaling | `BaseScreen.getScaledX` stretches Reborn HUD widths `1.4875×` on `714×320` (e.g., `136px` boost badges for `76px` text); `TopHUD.Crystals` overlaps full `TopHUD.HealthBarVis` by `9×18px` at `480×320`; `displayHeight > 360` HD branch (`"COMMS"` badge & tall panels) is **dead code** because `SimpleGLRenderer.onSurfaceChanged` hardcodes `viewHeight = 320`. |

---

## 1. Texture Orientation, UV Flip, Pivot & Model Alignment Audit

### 1.1 UV Orientation (`Sprite` & `SpriteEx`) — **VERIFIED PASS (UPRIGHT)**

Tracing the full render pipeline from `RebornGfx.java` to OpenGL ES 1.1:
- **Decode & Upload:** `RebornGfx.decodeSinglePath` (`RebornGfx.java:306-310`) decodes `assets/reborn/*.webp` upright (`BitmapFactory.decodeStream`, `inScaled=false`, `inPremultiplied=false`, `ARGB_8888`) and sets `compressedFormat = 0` (`RebornGfx.java:44`), identical to `CompatGL.loadHDPNG` (`CompatGL.java:46`, empirically confirmed upright by extracting `largefont_00_16b.pvr` and `upgrades_00_16b.pvr`). `SimpleGLRenderer.loadTexureFromImage` (`SimpleGLRenderer.java:501`) uploads via `GLUtils.texImage2D(GL_TEXTURE_2D, 0, bitmap, 0)`, so `v = 0.0` is the **top** row and `v = 1.0` is the **bottom** row.
- **Projection:** `SimpleGLRenderer.initGLState` (`SimpleGLRenderer.java:403`) sets `glOrthof(0, viewWidth, 0, viewHeight, 0, 1)` — `glY = viewHeight` is top of screen, `glY = 0` is bottom.
- **`drawSprite` / `drawRegionStretched` (`Sprite` -> `CompatGL.drawSpriteQuad`):** Verified directly in `apktool_out/smali/com/fgol/platform/display/CompatGL.smali:420-750` (note: JADX's `f5 = f3; f3 = f5;` at `CompatGL.java:124-125` is a JADX artifact — smali properly swaps via temp register `v13`). For `compressedFormat == 0` and `!flipY`: `v0/v1` (`f4/f6`) are swapped so top vertices `(x, viewHeight - y)` receive `v = 0.0` (top) and bottom vertices `(x, viewHeight - y - dh)` receive `v = 1.0` (bottom) -> **UPRIGHT**.
- **`drawSpriteRotated` (`SpriteEx` -> `SimpleGLRenderer.drawSpriteEx` & `BatchGLRenderer.drawSpriteExs`):** Verified directly in `SimpleGLRenderer.smali:2133-2140` and `BatchGLRenderer.smali:651-658` (again, JADX's `u0 = u1; u1 = u0;` is a decompiler artifact; smali uses a temp register). At `r = 0` (`cosr = 1, sinr = 0`), `p0/p1` map to `y - (-ry) = y + ry` (top of screen) with `v0 = 0.0`, and `p2/p3` map to `y - ry` (bottom) with `v1 = 1.0` -> **UPRIGHT**.

### 1.2 Directional Boss `flipX` (`trans = 1`) + Rotation (`fpRot`) — **VERIFIED PASS**

- Pixel inspection of `boss_valkyrie.webp` (`512×256`) and `boss_nightshade.webp` (`512×256`) confirms both ships point **RIGHT (`+X`, `u -> 1.0`)**.
- When the player is to the left of the boss, `RebornBosses` sets `bossFacingRight = false` -> `z = true` -> `trans = 1`. Both `CompatGL.drawSpriteQuad` and `drawSpriteEx`/`drawSpriteExs` swap `u0 <-> u1` cleanly without touching `v0/v1` or shifting the center pivot -> nose points **LEFT** toward the player.
- Pitch math (`RebornBosses.java:967-983`): `drawSpriteEx` applies clockwise-positive rotation on screen (`+r` tilts right-pointing nose downward). When `!bossFacingRight`, `RebornBosses` negates the `bossVel[1]` contribution to `bossBankFP`, so diving (`+vy`) produces negative rotation (`CCW`), tilting the left-pointing nose **downward** toward the player. Verified mathematically correct in both directions.

### 1.3 `SOLARIS-0` Hull / Chain / Claw Alignment — **VERIFIED PASS (Flight), `P0-CRITICAL` (Hangar Preview)**

Measured directly from `ship6_hull.webp` (`512×256`, drawn `106×53 px` at `zoom=1.0`, `8 px/m`), `ship6_claw.webp` (`256×256`, drawn `57×57 px` open / `49×49 px` closed), `saucerblack.idx` (chain link `10×22 px`), and `ObjPlayer.java`:

| Attachment Point | Asset Pixel Measurement | Drawn Offset (`zoom=1.0`) | Physics / Code Coordinate | Delta & Verdict |
|---|---|---|---|---|
| **Hull Chain Emitter** | `ship6_hull.webp` cyan emitter at `(254.7, 212.8)` -> `dy = +0.3311·H` | `+17.5 px` below hull center | `ObjPlayer.getChainAttachPoint`: `+2.0 m` = **`+16.0 px`** | **1.5 px (dead center in emitter)** — PASS |
| **Claw Top Ring Socket** | `ship6_claw.webp` ring hole at `(128.1, 28.7)` -> `dy = -0.3878·H` | `-22.1 px` (open) / `-19.0 px` (closed) | `ObjPlayer.getClawAttachPoint`: `-2.25 m` = **`-18.0 px`** | **1.0–4.1 px** (sits on lower lip of ring; last `10×22` link bridges cleanly) — PASS |
| **Claw Grab Cavity** | Pincer inner cavity `y = 141..241` (`dy = +0.05..+0.44·H`) | `+2.9 .. +25.2 px` | `fpPosClawGrab`: `+1.2 m` = **`+9.6 px`** | **Centered inside pincers** — PASS |
| **Docked Claw (`chainState=0`)** | `CHAIN_REACH_MULT_FP[5] = 1.20×` | Claw center `+6.0 px` below hull center | Pincer tips frame emitter cleanly | **PASS** |
| **Hangar Row-1 Tab (`Ship6TabImage`)** | `ship6_hangar_icon.webp` (`512×512`) | `min(w, h) * 0.875` (`1:1` square) | `ShipBridge.java:192-209` | **No aspect squash** — PASS |

#### `[P0-GFX-01]` Hangar `SOLARIS-0` Preview Overflow & Unclipped Scroll Bleed Over Row-1 Ship Tabs
- **Locations:** `ShipBridge.java:368-449`, `ScreenUpgrades.java:658-710`, `glGraphics.java:81`
- **Root Cause & Exact Pixel Proof:**
  1. `ScreenUpgrades` Row 0 is `y = 0..53`, Row 1 (6 ship tabs) is `y = 53..106`, and Row 2 (scrollable `cellItems`) is `y = 106..320` (`h = 214`). At `scrollY = 0`, the ship description row (`cellItems` row 1) spans **`y = 119..231` (`h = 112 px`)**, centered at `y = 175`.
  2. `iconShip` inherits `ship-black-upgrade` frame 1 from `upgrades.idx`, whose dimensions are **`138×89`** (non-square!).
  3. `ShipBridge.paintShip6HangarPreview` (`ShipBridge.java:396-400`) computes:
     `s = max(clipRect.w, clipRect.h) = 138` -> `size = (138 * 108) / 100 = 149×149 px`!
  4. Centered at `y = 175`, the preview quad spans **`y = 101..249`**, overflowing **18 px above** the description row (crushing the `"SHIP DESCRIPTION"` header bar at `y = 106..119` AND poking **5 px into Row 1 ship tabs** even at `scrollY = 0`!) and **18 px below** into the Energy bar row (`y = 231..287`)!
  5. **Severe scroll bleed:** `glGraphics.clipRect` is an empty no-op (`glGraphics.java:81`) and `RebornGfx.drawSprite` does not clip against `BaseScreen.visibleRect`. `paintShip6HangarPreview` (`ShipBridge.java:389`) only aborts when `centerY + 89 < 106` (`centerY < 17`). Meanwhile `ScreenUpgrades.paint` (`ScreenUpgrades.java:699-706`) only masks Row 0 (`y = 0..53`), NEVER Row 1 (`y = 53..106`). Scrolling down causes the `149×149` `SOLARIS-0` ship, its `drawSolarHaloRing`, and its `CH.6 LOCK` badge to **float completely unclipped over the Row-1 ship tab strip** across `~89 px` of scroll travel!
- **Fix:** Size the Hangar preview from `min(clipRect.w, clipRect.h)` (`89 px`, e.g., `88×88` or `92×92` inside the `112 px` row) instead of `max`, and either clip against `BaseScreen.visibleRect` (strict `y0 >= cellClipRect[2][0].y0` and `y1 <= cellClipRect[2][0].y1` or partial UV crop) or overpaint Row 1 after `cellItems.paint`.

#### `[P2-GFX-01]` Boss Circular Hitbox vs `2:1` Visual Overhang & World-Space `getScaledX` Leak
- **Locations:** `RebornBosses.java:89-91, 2076, 2133-2134, 2176`
- **Evidence:** At `zoom = 1.0` (`8 px/m`): Valkyrie draws `116×58` (`hitRadius = 34 px`, `24 px` overhang on nose/tail); Icarus `105×52` (`hitRadius = 36 px`); Nightshade `113×56` (`hitRadius = 34 px`, `22.5 px` overhang); Archon `140×70` (`hitRadius = 41 px`, `29 px` overhang). Furthermore, `drawEnergyRing` uses radius `(w/2) + BaseScreen.getScaledX(4)` (`62–76 px` radius -> `124–152 px` tall circular ring around `52–70 px` tall hulls), and `BaseScreen.getScaledX` scales `1.4875×` on `714×320` inside world-space rendering (also in `paintTelegraphVisuals:2133` and `paintArchonBeam:2176`).
- **Fix:** Use elliptical rings (`rx = w*0.54, ry = h*0.62`, like `ShipBridge.drawSolarHaloRing`), scale world VFX offsets by `TiledLevel.fpCameraZoomScale` instead of `BaseScreen.getScaledX`, and consider capsule/two-circle hit checks for the `2:1` directional bosses.

#### `[P2-GFX-02]` `SOLARIS-0` Static Claw, Extra Bank Desync, Missing Claw Alpha Fade & Tab Highlight Suppression
- **Locations:** `ShipBridge.java:209, 215, 793-800, 835-846`, `GuiControl.java:81-88`
- **Evidence:**
  1. `ship6_claw.webp` has only 1 open-jaw frame; `paintCustomShipClaw` only shrinks scale (`1.10× -> 0.95×`) when `clawState == 2`, so pincers never close visually around grabbed enemies.
  2. `paintCustomShipHull` (`lines 835-846`) adds `±4.22°` (`i3 = i10 * 3`) visual bank not present in `ObjPlayer.fpRot`, slightly shifting the emitter relative to chain/sparks (~1.3 px at full strafe).
  3. `paintCustomShipClaw` (`line 799`) passes hard tint `-1`, ignoring `objPlayer.fpFadeAlpha` during death/respawn fade while the hull fades cleanly (`line 855`).
  4. `GuiControl.paint` (`lines 81-88`) renders a second additive pass (`setBlendMode(1)`, `setBlendColor(0x80E0E000)`) when highlighted/activated; `Ship6TabImage.paint` calls `RebornGfx.drawSprite(..., i2, 0)` which forces `blendMode = 0` and overwrites `blendColor`, neutralizing tap-highlight feedback on Tab 6.

---

## 2. Audio Overlap, SFX Spam, Sound ID & Lifecycle Forensic Audit

### 2.1 Exhaustive Sound ID Verification Table (All 44 Calls Across All 13 Reborn/Bridge Classes)

Every `SoundBank.sfxPlay` / `GameSoundManager` / `musicPlay` call across `RebornGfx`, `RebornBosses`, `RebornShipSystems`, `CampaignHud`, `CommsDialogUI`, `RebornGamepad`, `CampaignManager`, `RebornDisplayAudio`, `PlatformBridge`, `ShipBridge`, `BossBridge`, `CampaignBridge`, and `GfxBridge` was extracted and verified against `GameSoundManager.sfxfiles[0..184]` (`GameSoundManager.java:228`) and `apktool_out/res/raw/*.ogg`:

| SFX ID | `R.raw.*` Asset (`GameSoundManager.sfxfiles[id]`) | `.ogg` Exists / Size | Reborn / Bridge Callsites | Semantic Audit |
|---:|---|---|---|
| `0` | `R.raw.button` | YES (`4,771 B`) | `GameScreen` / `ScreenUpgrades` (via `PlatformBridge`) | PASS |
| `1` | `R.raw.explosion_giant` | YES (`32,678 B`) | `RebornBosses:1998, 2588`; `RebornShipSystems:1600, 1608` | PASS (spam risk — see P1-AUD-02) |
| `2` | `R.raw.explosion_large` | YES (`20,627 B`) | `RebornBosses:1626, 1978, 2588`; `RebornShipSystems:970, 1133` | PASS |
| `3` | `R.raw.explosion_medium` | YES (`21,945 B`) | `RebornBosses:1978, 2588`; `RebornShipSystems:1487` | PASS |
| `17` | `R.raw.impact_vehiclecrashonvehicle_01` | YES (`16,424 B`) | `RebornBosses:1680, 1715, 1758, 1793` | PASS |
| `21` | `R.raw.missilelauncher_01` | YES (`21,005 B`) | `RebornShipSystems:1152, 1642` | PASS (double-fire — see P1-AUD-02) |
| `23` | `R.raw.pistol_01` | YES (`11,953 B`) | `RebornBosses:1317` | **P2-POLISH** (tiny pistol pop for boss plasma volley) |
| `25` | `R.raw.rocketlauncher_01` | YES (`22,414 B`) | `RebornBosses:1270`; `RebornShipSystems:1138, 1446` | PASS (double-fire — see P1-AUD-02) |
| `31` | `R.raw.ship_clawgrab_metal_01` | YES (`16,495 B`) | `RebornBosses:1428` | PASS |
| `35` | `R.raw.ship_explode_01` | YES (`30,541 B`) | `RebornBosses:380, 1882, 1899` | PASS |
| `41` | `R.raw.ship_levelup` | YES (`47,235 B`) | `CampaignManager:1015`; `RebornShipSystems:595, 709` | PASS |
| `60` | `R.raw.bullet_impact_01` | YES (`7,287 B`) | `RebornBosses:1824, 1870`; `RebornShipSystems:903, 1711` | PASS (severe stacking — see P1-AUD-02) |
| `61` | `R.raw.bullet_impact_02` | YES (`8,455 B`) | `RebornBosses:1824, 1870` | PASS (unthrottled on shield — see P1-AUD-02) |
| `66` | `R.raw.electric_shock_loop` | YES (`21,386 B`) | `RebornShipSystems:725`; `ShipBridge:540` | **P2-POLISH** (loop clip played non-looping for UI unlock & boost) |
| `126` | `R.raw.ship_suction` | YES (`27,575 B`) | `RebornShipSystems:1125, 1147, 1164` | PASS |
| `176` | `R.raw.score_mega` | YES (`45,903 B`) | `RebornBosses:1999` | PASS |
| `180` | `R.raw.pickup_powerclaw` | YES (`48,222 B`) | `RebornBosses:669, 1073, 1094, 1340, 1938` | PASS |
| `181` | `R.raw.multiplier_01` | YES (`20,099 B`) | `RebornBosses:1150` | PASS |
| `183` | `R.raw.multiplier_03` | YES (`28,954 B`) | `RebornBosses:670, 1949` | PASS |

- **Result:** **0 out-of-bounds IDs, 0 `-1` silent slots, 0 wrong comical voices/animal sounds.** `CommsDialogUI` makes zero audio calls; `RebornGamepad.onKeyEvent` checks `keyEvent.getRepeatCount() <= 0` (`RebornGamepad.java:255`) so held buttons do not repeat menu/action SFX.

### 2.2 Critical & High Audio Defects

#### `[P1-AUD-01]` `SoundBank.sfxPlayStereo` Orphaned `SoundPool` Stream Leak Exhausts 8-Stream Budget
- **Location:** `SoundBank.java:93, 204, 218`
- **Proof:** `SoundBank` allocates `SoundPool(cNumSFXStreams = 8, ...)`. When re-playing an SFX ID whose `sfxStreamID[idx] != 0`, line 204 executes `sfxPool.setVolume(sfxStreamID[idx], 0.0f, 0.0f)` **instead of `sfxPool.stop(sfxStreamID[idx])`**, then overwrites `sfxStreamID[idx]` with the new stream handle at line 218.
- **Impact:** Rapidly re-triggered SFX (every burst listed in `P1-AUD-02`) leave **muted zombie streams occupying the 8 Android `SoundPool` hardware mixer slots** until each `.ogg` naturally finishes (~0.5–1.5s), causing subsequent explosions, pickups, and loops to be **silently dropped**. Furthermore, `stopAllSfx()` only iterates `sfxStreamID[]`, so orphaned streams cannot be stopped on pause/end-game!
- **Fix:** Replace `sfxPool.setVolume(sfxStreamID[idx], 0.0f, 0.0f)` with `sfxPool.stop(sfxStreamID[idx])` before overwriting `sfxStreamID[idx]`.

#### `[P1-AUD-02]` Severe Double-Triggers, Multi-Stream Stacking & Unthrottled Shield Spam
- **Locations & Exact Call Chains:**
  1. **Hornet Precision Lance (`RebornShipSystems.java:1138` + `1446`):** Cast plays `ID 25` (`rocketlauncher_01`) AND sets `fpLanceTimer = 0`, so `updateLance` immediately calls `spawnLanceBolt(0)` on the next frame playing `ID 25` again, then 3 more times every `0.11s` -> **5 streams of `ID 25` in `0.33s` (4 orphaned muted slots!)**.
  2. **Xenoclaw Micro-Swarm (`RebornShipSystems.java:1152` + `1642` + `1600/1608`):** Exact same frame-0/1 double-trigger of `ID 21` (`missilelauncher_01`) -> **6 streams in `0.36s`**, followed by up to **5 simultaneous `ID 1` (`explosion_giant`)** on seeker impacts (plus boss/enemy death blasts) -> saturates all 8 `SoundPool` streams and clips audio.
  3. **Solaris Singularity Beam (`RebornShipSystems.java:1711` + `RebornBosses.java:1870, 1899`):** Beam tick plays `ID 60` every `0.20s` (7× in `1.4s`) on the **exact same frame** boss damage plays `randRange(60, 61)` -> 50% immediate mute-orphan leak on `ID 60`, 50% harsh `60+61` double stack; tick 3 adds `ID 35` (3 simultaneous calls).
  4. **Aegis Reflect (`RebornShipSystems.java:903-907`):** When `includeBullets == true` (active Aegis Reflect boost), the rocket loop never `break`s, firing `SoundBank.sfxPlay(60)` **once per reflected rocket on the same frame**.
  5. **Shielded Icarus Unthrottled Spam (`RebornBosses.java:1822-1829`):** When `activeBossId == 1 && defenseActive`, `applyBossDamageInternal` plays `randRange(60, 61)` and immediately `return 0;` **BEFORE setting `fpHitIFrames`** (line 1865). Rapid multi-hit attacks (Micro-Swarm, Singularity Beam, multi-rocket volleys) trigger `ID 60/61` on every single hit with zero cooldown!
  6. **Boss Defeat Spike (`RebornBosses.java:1978, 1998-1999, 2588` + `CampaignManager.java:1015`):** `processBossDying` fires `randRange(2, 3)` 7× (`0.15s` apart), then `finishBossDefeat` fires `ID 1` + `ID 176` + `CampaignManager.grantCrystals` `ID 41` on the **exact same frame**, followed by 5× `randRange(1, 3)` @ `0.12s`.
- **Fix:** Remove the redundant cast-frame `sfxPlay` in Lance (`1138`) and Swarm (`1152`); add a `80–120ms` per-SFX debounce/throttle for `ID 1`, `ID 60/61`, and Aegis Reflect (fire once per frame max); skip `ID 60` in `RebornShipSystems:1711` when the beam hit a boss; set a `150ms` audio cooldown on Shielded Icarus (`1824`).

#### `[P1-AUD-03]` Permanent Looping-SFX Silence After Focus Loss + TOCTOU Background Audio Race
- **Locations:** `RebornDisplayAudio.java:472, 669-688, 749-773`, `SoundBank.java:187-218`, `GameSoundManager.java:719-760`
- **Proof:**
  1. **Dead looping SFX after focus loss:** When the notification shade drops, a call arrives, or the user switches apps, `RebornDisplayAudio.onWindowFocusChanged(false)` calls `stopAllSfxLocked(true)` (`RebornDisplayAudio.java:749-773`), which calls `sfxPool.stop(streamId)` and zeroes `sfxStreamIDRef[i] = 0` and `sfxPlayingRef[i] = false` — **WITHOUT clearing `GameSoundManager.sfxLooping[i]` or `GameSoundManager.objectTrackers[i]`**. On focus return, `GameSoundManager.processObjectEffects` (`GameSoundManager.java:719-760`) sees `sfxLooping[i] == true`, skips re-triggering (`sfxJustTriggered`), and calls `SoundBank.sfxSetVolumeStereo(i, ...)` which no-ops because `sfxStreamID[i] == 0`. Helicopter rotors, tank treads, fire, power-station hum, and low-energy alarm stay **permanently silent** until all emitting objects exit audio range.
  2. **TOCTOU background-audio leak:** `SoundBank.sfxPlayStereo` checks `RebornDisplayAudio.isAudioAllowed()` at line 187 **without holding `RebornDisplayAudio.AUDIO_LOCK`**. If the UI thread runs `suspendAudio()` (`sfxPool.autoPause()`) between line 187 and line 218, the GL thread invokes `sfxPool.play(...)` *after* `autoPause()`, leaking live audio while the app is backgrounded or screen-off.
- **Fix:** Expose a `GameSoundManager.onExternalSfxStopped()` (or invoke `SoundBank.sfxPauseAll()`/`sfxUnpauseAll()` instead of destructive `stopAllSfxLocked` on transient focus loss, and clear `sfxLooping[]`/`objectTrackers[]` whenever streams are force-stopped); guard `sfxPlayStereo`'s `isAudioAllowed()` + `sfxPool.play()` check inside `RebornDisplayAudio.AUDIO_LOCK` (or call `isAudioAllowed()` again after `play()` and immediately `stop()` if suspended).

#### `[P2-AUD-01]` Semantic SFX Picks & In-Game Pause Menu Does Not Pause Looping World SFX
- **Locations:** `RebornBosses.java:1317`, `RebornShipSystems.java:725`, `ShipBridge.java:540`, `GameScreen.java:546-556, 633`
- **Evidence:** Boss plasma/solar volleys trigger `ID 23` (`pistol_01.ogg`); Hangar weapon unlock and Boost activation play `ID 66` (`electric_shock_loop.ogg`) non-looping. Additionally, opening `menuPause` halts `GameScreen.process()` -> `GameSoundManager.process()` without pausing `SoundBank`, so looping helicopter/tank/fire/low-energy SFX drone on indefinitely while paused.

---

## 3. HUD Overlap, Safe-Area Cutout & Multi-Resolution Exact Pixel Audit

### 3.1 Verified Engine Metrics (`displayHeight == 320`, `isHD == false`)
Parsed directly from `res/raw/*.idx` and `res/raw/mb5_16b.pvr`:
- **Fonts:** `fontSmall` (`iFontHeight=16`, `getFontHeight(1.0)=14`, 91 chars); `FrontEnd.font` (`iFontHeight=21`, `getFontHeight(1.0)=19`, 60 chars uppercase); `fontGame` (`iFontHeight=28`, `getFontHeight(1.0)=26`, 60 chars uppercase); `fontScore` (`iFontHeight=16`, 16 chars). **Zero missing punctuation glyphs** (`[ ] < > & + : / - ' ! .` all present!).
- **Sprites:** `menu` `22×22`, `trophy` `19×16`, `score` `108×25`, `red-crystal` `18×18`, `health[0,1]` `111×24`, `ship-life` `24×18`, `weaponmissile` `40×40`, `info-box` `7×62` (caps extend 7px outside `clipRect`!), `button` `146×33`, `dpad` `128×128`, `map-marker` `39×39`, `engage`/`back` `93×37`, `mb5_16b.pvr` `512×512`, `ship-black-upgrade[0,1]` `69×47` / `138×89`.
- **Important Engine Finding:** `SimpleGLRenderer.onSurfaceChanged` (`SimpleGLRenderer.java:111`) hardcodes `viewHeight = 320` on ALL devices. Therefore `BaseScreen.fp_sx = 97484 (1.4875×)` on `714×320` while `fp_sy = 65536 (1.0×)`, AND every `displayHeight > 360` branch in `CampaignHud` and `CommsDialogUI` is **unreachable dead code**.

### 3.2 Exact Pixel Rectangles `(x0, y0) -> (x1, y1)` — Pixel 10 Pro Widescreen `714×320` (`safeL=34, safeR=16, safeT=8, safeB=14`)

| UI Element | Exact Pixel Rect `(x0, y0) -> (x1, y1)` | Size (`W×H`) | Safe-Area / Visual Notes |
|---|---|---:|---|
| `TopHUD.Menu` | `(45, 17) -> (67, 39)` | `22×22` | Inside safe area |
| `TopHUD.BestScore` | `(127, 20) -> (206, 36)` | `79×16` | Inside safe area |
| `TopHUD.Score` | `(289, 16) -> (397, 41)` | `108×25` | Inside safe area |
| `TopHUD.Crystals` | `(458, 19) -> (539, 37)` | `81×18` | Inside safe area |
| `TopHUD.HealthBarVis` | `(587, 16) -> (698, 40)` | `111×24` | Right-justified to `safeL+safeW=698` via `CellLayout.paint` clamp |
| `TopHUD.Lives(5)` | `(578, 45) -> (698, 63)` | `120×18` | Below Health bar |
| `TopHUD.MissionInfo` (painted w/ 7px caps) | `(38, 51) -> (260, 113)` | `222×62` | `clipRect` `(45,58)-(253,106)` stretched `1.4875×` by `getScaledX(140)`! |
| `Boss.HPBar` (Archon P3 / Valkyrie) | `(240, 44) -> (491, 71)` | `251×27` | **OVERLAPS `MissionInfo` (`20×20px`) & `FixedWorldText` (`251×4px`)** |
| `Boss.EdgeLeft` (Y clamp range) | `(36, 77) -> (132, 268)` | `96×191` | **OVERLAPS `MissionInfo`, `ModulePill`, `CtrlWeapon`, `FixedWorldText`** |
| `Boss.EdgeRight` (Y clamp range) | `(600, 77) -> (696, 268)` | `96×191` | **OVERLAPS ALL 3 `BoostBadges` (`92×59px`) & `FixedWorldText`** |
| `Ship.CtrlWeapon` | `(38, 262) -> (78, 302)` | `40×40` | Bottom-left safe area |
| `Ship.TextWeapons('99')` | `(82, 286) -> (111, 302)` | `29×16` | Right of weapon button |
| `Ship.ModulePill` (`SINGULARITY BEAM`) | `(36, 245) -> (135, 258)` | `99×13` | Above weapon button |
| `Ship.BoostBadges(3)` | `(556, 86) -> (692, 145)` | `136×59` | Width inflated `1.4875×` by `getScaledX(92)=136` |
| `TopHUD.Multiplier(X8)` | `(646, 275) -> (691, 301)` | `45×26` | Bottom-right safe area |
| `Campaign.WorldRadar` | `(220, 278) -> (512, 302)` | `292×24` | **100% BURIED under `Gamepad.ToastPill`!** |
| `Campaign.CommsBox` | `(156, 225) -> (576, 273)` | `420×48` | Internal fit clean (L2 `257..269 < 273`); bottom clipped `379×3px` by Toast |
| `Gamepad.ToastPill` | `(176, 270) -> (555, 302)` | `379×32` | **OBLITERATES `WorldRadar` (`292×24px`) + clips `CommsBox` (`379×3px`)** |
| `Game.FixedWorldText(y=80)` | `(95, 67) -> (618, 93)` | `523×26` | Overlaps `MissionInfo`, `Boss.HPBar`, `BoostBadges`, `Boss.Edge` |
| `Touch.DPad` (dynamic at touch) | `cx±64, cy±64` | `128×128` | Transient on touch; covers bottom-left if thumb rests near `CtrlWeapon` |
| `Pause.MenuButtons` | `(283, 57) -> (429, 258)` | `146×201` | Centered |
| `Pause.SideDossier` | `(466, 53) -> (686, 261)` | `220×208` | **PASS** (`37px` clear gap to right of pause buttons; internal fit clean) |
| `Map.Dossier` | `(156, 12) -> (576, 60)` | `420×48` | **BURIES `PowerPlant` (`39×24px`) & `Canyon` (`39×21px`)** |
| `Map.Markers` `[0..4]` | `0:(139,190)-(178,229)` · `1:(167,36)-(206,75)` · `2:(430,39)-(469,78)` · `3:(305,66)-(344,105)` · `4:(474,215)-(513,254)` | `39×39` ea | **`TARGET` pill suppressed on Zones 1, 2, 3 (`y=20,23,50 < 64`) = 5/6 chapters!** |
| `Hangar.Row1Tabs(6)` | `y = 53..106`, `110×53` ea (`Tab5: 587..698`) | `664×53` | Tab 5 `"SOLARIS-0"` badge `53×10` fits cleanly |
| `Hangar.SolarisPreview` (`scrollY=0`) | `y = 101..249` inside Row 2 Desc `119..231` | `149×149` | **`P0-GFX-01`: `18px` overflow up (`5px` into Row 1!), `18px` down; unclipped over Row 1 on scroll!** |

### 3.3 Exact Pixel Rectangles `(x0, y0) -> (x1, y1)` — Classic 3:2 `480×320` (`safeL=4, safeR=4, safeT=4, safeB=6`)

| UI Element | Exact Pixel Rect `(x0, y0) -> (x1, y1)` | Size (`W×H`) | Collision / Verdict Notes |
|---|---|---:|---|
| `TopHUD.Crystals` vs `HealthBarVis` | `(293, 16)-(374, 34)` vs `(365, 13)-(476, 37)` | `81×18` / `111×24` | **`P2-HUD-01`: `9×18px` overlap** at full health bar scale (`Xenoclaw`/`SOLARIS-0`) |
| `TopHUD.MissionInfo` (painted w/ 7px caps) | `(5, 47) -> (159, 109)` | `154×62` | **OVERLAPS `Boss.HPBar` (`29×20px` Archon / `4×20px` Valkyrie)** |
| `Boss.HPBar` (Archon P3 / Valkyrie) | `(130, 40) -> (349, 67)` / `(155, 40) -> (325, 67)` | `219×27` / `170×27` | Overlaps `MissionInfo` & wrapped `FixedWorldText` (`y=54..106`) |
| `Boss.EdgeLeft` / `Boss.EdgeRight` | `(5, 73)-(101, 276)` / `(379, 73)-(475, 276)` | `96×203` ea | **OVERLAPS `BoostBadges` (`91×59px`), `CommsBox` (`71×43px` BOTH sides!), `ModulePill` (`95×13px`), `CtrlWeapon` (`40×6px`), `MissionInfo` (`89×29px`)** |
| `Ship.CtrlWeapon` + `TextWeapons('99')` | `(8, 270)-(48, 310)` + `(52, 294)-(81, 310)` | `40×40` + `29×16` | `CtrlWeapon` clipped by `CommsBox`; `TextWeapons` 100% covered by `Gamepad.ToastPill`! |
| `Ship.ModulePill` (`SINGULARITY BEAM`) | `(6, 253) -> (105, 266)` | `99×13` | **`P0-HUD-03`: 76% BURIED (`75×13px`) behind `Campaign.CommsBox`!** |
| `Ship.BoostBadges(3)` | `(378, 82) -> (470, 141)` | `92×59` | Overlaps `Boss.EdgeRight` (`91×59px`) & `FixedWorldText` (`92×24px`) |
| `TopHUD.Multiplier(X8)` | `(426, 283) -> (471, 309)` | `45×26` | Overlaps `Gamepad.ToastPill` (`3×26px`) |
| `Campaign.WorldRadar` | `(135, 286) -> (345, 310)` | `210×24` | **`P0-HUD-02`: 100% BURIED under `Gamepad.ToastPill`!** |
| `Campaign.CommsBox` | `(30, 233) -> (450, 281)` | `420×48` | **`P0-HUD-03`: crushes `ModulePill` (`75×13px`) & `CtrlWeapon` (`18×11px`)**; clipped by Toast (`379×3px`) |
| `Gamepad.ToastPill` | `(50, 278) -> (429, 310)` | `379×32` | **`P0-HUD-02`: obliterates `WorldRadar` (`210×24px`) & `TextWeapons` (`29×16px`), clips `CommsBox` & `Multiplier`** |
| `Pause.Menu` + `CompactBars` | Menu `(167,57)-(313,258)` · Top `(14,8)-(466,42)` · Bot `(14,270)-(466,310)` | `146×201` / `452×34` / `452×40` | **PASS** (`15px` top gap, `12px` bottom gap, zero overlap) |
| `Map.Dossier` + `Markers` | Dossier `(65,8)-(414,56)` · `1:(99,66)-(138,105)` · `2:(287,68)-(326,107)` | `349×48` / `39×39` | Markers don't overlap Dossier at `480×320`, **BUT `"TARGET"` pill is still suppressed on Zones 1 & 2 (`y=50,52 < 60`)!** |
| `Hangar.Row1Tabs(6)` + `SolarisPreview` | Tabs `78×53` ea (vanilla icon `69×47`, badge `53×10`); Preview `y=101..249` | `149×149` | Row-1 tabs fit; **`P0-GFX-01` preview overflows & bleeds over Row 1 identically** |

### 3.4 Actionable Fixes for HUD Collisions
- **`[P0-HUD-01]` Map Screen:** Anchor `Map.Dossier` at the bottom or left/top-compact (`h=36` or only show on top when `y` of top markers is shifted down in `PlatformBridge.mapPointToScreenY` — e.g., bias map crop downward by `~28px` on widescreen), and place `"TARGET"` pill **below** the marker (`marker.y1 + 3`) whenever `above < dossierBottom + 4` instead of suppressing it!
- **`[P0-HUD-02]` Gamepad Toast:** Anchor `RebornGamepad.paintToast` at the **top-center** (`safeTop + 44` when no boss, or above `CommsBox` when in flight, or `y = safeTop + 6` on menus) — NEVER at `dh - safeBottom - 4` on top of the persistent World Radar!
- **`[P0-HUD-03]` Comms Box (`480×320`):** When `safeW < 660`, either cap `CommsBox` width to `safeW - 115` (`~356px`) shifted right of `CtrlWeapon` (`x0 >= 112`) or raise `CommsBox` `y` to clear `ModulePill.y0 - 4` (`y1 <= 249` -> `y = 201..249`) on narrow `480×320` viewports!
- **`[P1-HUD-04]` Boss Offscreen Edge Indicators:** Clamp `Boss.EdgeLeft` Y to `[missionBottom + 4 .. modulePillTop - fontH - 6]` and `Boss.EdgeRight` Y to `[boostBadgesBottom + 4 .. multiplierTop - fontH - 6]` (and above `CommsBox.y0` when `CommsDialogUI.isActive()` on `480×320`).
- **`[P1-HUD-05]` Boss HP Bar vs MissionInfo / FixedWorldText:** On `714×320`, stop using `BaseScreen.getScaledX(140)` for `cellMissionInfo.w` (keep unscaled `140px`, matching `480×320`), and shift `GameScreen.addWorldTextMessageFixed` down to `y = safeTop + 82` (below Boss HP Bar `y1 = 71`).
- **`[P1-HUD-06]` `BitmapFont.drawTextWithScale` Clipping:** Pass `rect` into `drawImageScaledClipped` (or intersect against `BaseScreen.pushVisibleRect(cliprect)` before drawing scaled glyphs, popping afterward) so caller `ClipRect`s actually clip!

---

## 4. Black-Square, Texture Reload & GL State Regression Audit

### 4.1 Verified Safe GL Invariants (`PASS`)
- **`GL_COLOR_ARRAY` (`32886`) Leak Check — PASS:** `fillRectVertexColoured` (`Background.java`, `ParallaxObjects.java`, `TiledLevel.java`) enters `glState = 3` (`glEnableClientState(32886)`). Verified in `SimpleGLRenderer.java:412, 546, 555` that `initGLState`, `setGLState(case 0)`, and `setGLState(case 3)` all call `glDisableClientState(32886)`. No Reborn class calls `fillRectVertexColoured`. `PODModel` is unused dead code; `CompatGL.drawSplashQuad` runs only in the separate `GLQueryRenderer` context.
- **`textureCache[512]` Slot Collision Check — PASS:** Inspected `com.fgol.grabatron1.R.raw`: `237` entries occupying low-16-bit slots **`0..236`**. `RebornGfx` allocates slots **`300..500`** (`FIRST_CACHE_SLOT=300, MAX_ASSETS=201`), and dynamic `fgolImage` uses **`511`**. Zero overlap.
- **Color Alpha Byte (`0xAARRGGBB`) Check — PASS:** Audited every `setColor` and `setBlendColor` call across all 13 Reborn & Bridge classes in JADX + clean-room sources — zero accidental `0x00RRGGBB` invisible colors.
- **Draw-List Pool Budget Check — PASS:** Peak simultaneous combat frame (Archon Boss + RebornShipSystems + WorldRadar + CommsBox + Gamepad Toast + Cursor + vanilla `GameScreen`):
  - `Line2D`: ~200–300 / `1024` (`< 30%`)
  - `Triangle2D`: ~170 / `1024` (`< 17%`)
  - `SpriteEx`: ~375 Reborn HUD glyphs + ~450–600 world = ~850–1000 / `2048` (`< 50%`; `BatchGLRenderer.drawSpriteExs` chunks >128 sprites safely via `cMaxPolygonsPerDraw / 2`)
  - `BlendMode`: ~10–20 / `1024` (deduplicated by `glGraphics.lastQueuedBlendMode`, reset each frame via `glGraphics.setCanvas` -> `GfxBridge.onFrameBegin()`)
- **Bitmap Memory & `onSurfaceCreated` Reload — PASS (with `P1-GL-01` caveat):** `SimpleGLRenderer.loadTexureFromImage` (`line 503`) immediately calls `image.bitmap.recycle(); image.bitmap = null;` after `GLUtils.texImage2D` (`!isDynamic`). Total GPU footprint of all 12 Reborn WebPs is `5.0 MB` RGBA8888 VRAM with zero retained Java `Bitmap` heap. On EGL context loss (`onSurfaceCreated`), `invalidateCachedTextures()` + `RebornGfx.onGlSurfaceCreated()` properly trigger `RebornImage.reload()` on next draw.

### 4.2 Confirmed GL State & Black/White-Square Regressions

#### `[P1-GL-01]` Stale `last_texture` After Failed `loadTexureFromImage` Renders `texId == 0` White/Tinted Squares
- **Location:** `SimpleGLRenderer.java:482-496, 532-534, 623-635`
- **Bytecode Proof:**
  1. Suppose GL currently has texture `T` bound (`last_texture == T`).
  2. `setGLTexture(gl, imgB)` finds `textureCache[slotB] == -1` and calls `loadTexureFromImage`.
  3. Line 484 calls `gl.glBindTexture(3553, textureName2)` — **replacing GL's active binding** before checking reload success!
  4. If reload exceeds `cMaxTextureLoadTime = 1000 ms` (line 493 — realistic on resume after context loss when vanilla atlases + 12 Reborn WebPs reload synchronously!) or `decodeAssetBitmap` / GL upload fails, lines 494/533 call `gl.glDeleteTextures(1, ...)` and return `-1`. Per OpenGL ES 1.1 spec §3.8.12, deleting the currently bound texture resets `GL_TEXTURE_BINDING_2D` to **`0`**.
  5. `setGLTexture` caches `-1` and returns `false` at line 629 **WITHOUT resetting `last_texture = -1`!**
  6. The very next draw in the same frame that uses texture `T` evaluates `if (last_texture != textureID)` (`line 631`) as **FALSE (`T == T`)**, skips `glBindTexture`, and draws quads with **`texId == 0` -> solid white/tinted squares** until another distinct texture forces a rebind!
- **Fix:** Set `last_texture = -1;` unconditionally inside `loadTexureFromImage` right after `glBindTexture` (or inside `setGLTexture` whenever `loadTexureFromImage` is invoked).

#### `[P2-GL-01]` Unreset `blendMode` Entering `RebornBosses.paintWorld` + `BatchGLRenderer.drawLines2D` 512-Segment Array Cap Bug
- **Locations:** `GameScreen.java:697-698`, `RebornBosses.java:2027-2066`, `BatchGLRenderer.java:185-202`, `SimpleGLRenderer.java:73`
- **Proof:**
  1. `GameScreen.java:697-698` calls `drawGameObjects(g, 4, 9)` directly before `RebornBosses.paintWorld(g)` without `AnimSprite.resetTintColor(g)`. Any kill/abduction arrow (`GameObj:583`, `ObjAnimal:765`, `ObjHuman:935`) or additive effect painted last in layers `4..9` leaves `blendMode = 1` active during `paintArchonBeam` (`2054`) and `paintTelegraphVisuals` (`2056`) until `RebornGfx.drawSprite(..., 0)` resets it at `2066`. Add `RebornGfx.resetGraphicsState(fgolgraphics)` at the top of `RebornBosses.paintWorld`.
  2. `SimpleGLRenderer.line_pts` has length `cMaxPolygonsPerDraw * 6 = 1536` floats (`511` connected polyline segments max), but `BatchGLRenderer.drawLines2D` (`line 185`) caps `batch_length` at `cMaxPolygonsPerDraw * 3 - 1 = 767` (`2304` floats -> `ArrayIndexOutOfBoundsException` if >511 connected same-color `drawLine` calls are ever chained). Fix line 185 to `cMaxPolygonsPerDraw * 2 - 1` (`511`).

---

## 5. Phase 4D Re-Verification — `Grabatron_Reborn_v2.apk`

**Re-Verification Target:** `scratch\Grabatron_Reborn_v2.apk` (`verify_reborn_v2_jadx` + `apktool_out` smali)  
**REMAINING DEFECTS:** **`0` P0-CRITICAL, `0` P1-HIGH, `2` minor P2-POLISH**  
**FINAL GFX / HUD / GL / AUDIO VERDICT: GO (SHIP READY)**

### 5.1 Defect Closure Matrix (All 16 v1 Findings Audited Against v2 Bytecode & Exact Pixel Math)

| ID | v1 Severity | v2 Status | Bytecode / Pixel Verification Proof |
|---|---|---|---|
| **P0-GFX-01** | `P0-CRITICAL` | **FIXED** | `ShipBridge.paintShip6HangarPreview:414-478` sizes from `min(138, 89) = 89×89` (`y = 131..220`, `±3px` bob `128..223` inside `119..231` row), renders via `RebornGfx.drawSpriteClippedY:152-202` with mathematically verified upright partial UV crop (`CompatGL.drawSpriteQuad`), and gates halo ring + `CH.6 LOCK` badge strictly inside Row 2 `[s..i]` -> **0px bleed over Row-1 tabs**. |
| **P0-HUD-01** | `P0-CRITICAL` | **FIXED** | `CampaignHud.paintMapDossier:502-710` moves `Map.Dossier` to `(411,260)-(696,306)` on `714×320` (**0px overlap** with all 5 markers `max y1=254`, `Engage` `(310,267)-(403,304)`, `Back` `(38,267)-(131,304)`) and keeps `(65,7)-(414,53)` on `480×320` (**0px overlap** with all 5 markers `min y0=66`). `"TARGET"` pill flips cleanly `ABOVE -> BELOW -> SIDE` (smali confirmed single draw, 6/6 chapters visible on both resolutions). |
| **P0-HUD-02** | `P0-CRITICAL` | **FIXED** | `RebornGamepad.paintToast:2306-2382` moved to top-center (`safeTop+42` no-boss / `safeTop+66` boss-active): **0px overlap** with `WorldRadar`, `CommsBox`, `CtrlWeapon`, `TextWeapons`, `ModulePill`, `Multiplier`, `Boss.HPBar`, and at `714×320` **0px overlap with ALL persistent HUD elements** (`MissionInfo x1=192 < 199`, `BoostBadges x0=604 > 532`). |
| **P0-HUD-03** | `P0-CRITICAL` | **FIXED** | `CommsDialogUI.computeBoxTopY:121-138` raises `CommsBox` to `(30,198)-(450,246)` on `<600px` (`480×320`) -> **0px overlap** with `ModulePill` (`y0=253`), `CtrlWeapon` (`y0=270`), `WorldRadar`, `TextWeapons`, `Multiplier`, and `Boss.Edge*` (`y1=185 < 198`). |
| **P1-AUD-01** | `P1-HIGH` | **FIXED** | `SoundBank.sfxPlayStereo:215` -> `RebornDisplayAudio.playSfxSynchronized:515-517` -> `stopSfxStream:690-700` calls `setLoop(0); setVolume(0,0); stop(prevId);` before playing new stream (zero orphaned `SoundPool` slots). |
| **P1-AUD-02** | `P1-HIGH` | **FIXED** | Cast-frame double-fires removed in Lance (`RebornShipSystems:1404-1407`) & Swarm (`1417-1420`); `playSfxDebounced` (`90ms` on `ID 1`/`60`) wired to Swarm impacts (`1884, 1895`), Aegis Reflect single post-loop call (`1163`), and Beam (`2083-2085`, skipped on boss hit); Shielded Icarus throttled via `fpShieldClangSfxCd=9830` (`RebornBosses:2010-2013`); boss hits throttled via `fpHitSfxCd=5243` (`2073-2076`); defeat `ID 176` staggered into `updateExplosionChain` (`2940`). |
| **P1-AUD-03** | `P1-HIGH` | **FIXED** | `onHostWindowFocusChanged(false)` calls `suspendAudio(false)` -> `pauseAllSfxLocked()` (`autoPause`), resumed via `autoResume()`; destructive `stopAllSfxLocked` invokes `GameSoundManager.onExternalSfxStopped()` (verified in `GameSoundManager.java`) clearing `sfxLooping[]`/`objectTrackers[]`; `playSfxSynchronized` holds `AUDIO_LOCK` across `isAudioAllowed()` + `stop` + `play`. |
| **P1-GL-01** | `P1-HIGH` | **FIXED** | `SimpleGLRenderer.loadTexureFromImage:486` unconditionally sets `last_texture = -1;` right after `glBindTexture`, eliminating stale-bind `texId == 0` white/tinted squares on timeout/error. |
| **P1-HUD-04** | `P1-HIGH` | **FIXED** | `RebornBosses.paintHud:2581-2587` clamps Left `[safeTop+114..dh-safeB-82]` (`120..236` / `116..243`) and Right `[safeTop+136..dh-safeB-54]` (`142..264` / `138..271`) + `<= CommsDialogUI.getActiveBoxTopY()-24` (`185`) when Comms active on `<600px` -> **0px overlap** with `MissionInfo`, `BoostBadges`, `ModulePill`, `CtrlWeapon`, `Multiplier`, `WorldRadar`, and `CommsBox` at both resolutions. |
| **P1-HUD-05** | `P1-HIGH` | **FIXED** | `GameScreen.showMissionInfo:313` uses unscaled `w=140` (`x=38..192` @ `714×320`, `5..159` @ `480×320`) vs `Boss.HPBar` (`x=268..464, y=44..66` / `x=162..318, y=40..60`) -> **0px overlap** (`76px` / `3px` clear). `addWorldTextMessageFixed:1082` shifted to `safeTop+104` -> **0px overlap** with `Boss.HPBar`. |
| **P1-HUD-06** | `P1-HIGH` | **FIXED** | `BitmapFont.drawTextWithScale:202-210` + `GfxBridge.pushFontClipRect/popFontClipRect` intersects caller `ClipRect` with `BaseScreen.visibleRect` in a `try/finally` block (clipped on both X & Y in `ImageSequence.drawImageScaledClipped:325-330`). |
| **P2-GFX-01** | `P2-POLISH` | **FIXED** | `RebornBosses.paintWorld:2300-2435` uses `drawEllipticalRing` + `worldMetersToScreenPx` (zero `BaseScreen.getScaledX` in world space). |
| **P2-GFX-02** | `P2-POLISH` | **FIXED** | `ShipBridge:206-209` preserves Tab-6 additive highlight; `940-971` applies `fpFadeAlpha` + golden plasma grip arc on grab; `1006` removes desync bank offset. |
| **P2-GL-01** | `P2-POLISH` | **FIXED** | `RebornBosses.paintWorld:2259` resets graphics state at entry; `BatchGLRenderer.drawLines2D:185` caps at `cMaxPolygonsPerDraw * 2 - 1 = 511` matching `line_pts[1536]`. |
| **P2-AUD-01** | `P2-POLISH` | **FIXED** | Boss volleys switched to `ID 57` (`R.raw.tank_01`, `39,140 B`) / `ID 80` (`R.raw.neon_rip`, `17,674 B`); boosts/unlock switched to `ID 180` (`pickup_powerclaw`) / `ID 41` (`ship_levelup`) — **all 18 v2 SFX IDs verified valid in `res/raw/*.ogg`**. Pause menu calls `RebornDisplayAudio.onPauseMenuChanged(true/false)` (`GameScreen:554, 576, 876`). |
| **P2-HUD-01** | `P2-POLISH` | **PARTIAL (OK)** | `BoostBadges` fixed at `90px` width (no `1.4875×` stretch). Remaining non-blocking `P2-POLISH`: (1) vanilla `480×320` `TopHUD.Crystals` vs full-width `HealthBar` `9×18px` touch + transient 3.5s `Gamepad.Toast` / wide `FixedWorldText` grazing `MissionInfo`/`BoostBadges` corners on narrow `480×320` only; (2) dead `displayHeight > 360` HD branch (harmless). |

### 5.2 Regression Scan (`Grabatron_Reborn_v2.apk`)
- **Zero-alpha color regression scan across all v2 Reborn/Bridge classes:** **0 hits**.
- **All 18 distinct v2 SFX IDs (`1, 2, 3, 17, 21, 25, 31, 35, 41, 57, 60, 61, 80, 126, 176, 180, 181, 183`):** **18/18 valid, non-`-1`, existing `.ogg` files in `res/raw/`**.
- **`RebornGfx.drawSpriteClippedY` state hygiene & UV math:** Guards all degenerate inputs, restores `blendColor`, resets additive `blendMode`, crops source Y upright.


---

## 7. Phase 5C — `LIVE-BUG-3` (Invisible Boss Sprites on Pixel 10 Pro Android 16 PowerVR/ANGLE) Forensic Root Cause & Independent Verification

**Auditor:** `breaker-gfx-audio` (Strike Team 1 w/ `@vfx-renderer-auditor`)
**Target Audited:** `Grabatron_Reborn_v2.apk` (direct `apktool` smali disassembly + binary WebP/HDPV audit) -> Phase 5C `scratch/reborn/src/gfx/com/fgol/reborn/RebornGfx.java`

### 7.1 Verified Forensic Findings in `Grabatron_Reborn_v2.apk`
1. **Ruled Out (Verified Clean in v2 APK):**
   - All 12 `assets/reborn/*.webp` entries exist in `Grabatron_Reborn_v2.apk`, stored uncompressed (`comp=0`), 4-byte `zipalign` verified, valid `VP8X+ALPH+VP8` bitstreams (`30–45%` non-zero alpha).
   - `RebornBosses.paintWorld` (`v2_smali:8940-9240`), `RebornGfx.drawSprite`, `glGraphics`, `SimpleGLRenderer` (`textureCache[512]` slots `300..500`), `BatchGLRenderer`, and `CompatGL.drawSpriteQuad` had exact register wiring and UV swaps; user saw boss rings drawn with the identical `(sx, sy, drawW, drawH)` immediately after line 2301.
2. **Exact Divergences Between Working Vanilla Textures (76/76 visible) and Invisible v2 Bosses:**
   - **Decode Path (`nativeDecodeAsset` + permanent `sMissing` poisoning):** Vanilla `CompatGL.loadHDPNG` wraps `openRawResource` in `DataInputStream` (`nativeDecodeStream`), whereas v2 `RebornGfx.decodeSinglePath` passed raw `AssetManager.AssetInputStream` directly (`nativeDecodeAsset`) with `inPremultiplied=false`, zero fallback, and permanent `sMissing[i]=true` poisoning on any single decode failure.
   - **Non-Square Texture Dimensions:** 76/76 vanilla textures (`54` `HDPV` + `22` `DDS`) are **100% square Power-Of-Two** (`256×256`..`2048×2048`). All 4 `boss_*.webp` and `ship6_hull.webp` are **non-square `512×256`**.
   - **Upload Path (`GLUtils.texImage2D` vs Native `glTexImage2D`):** `GLUtils.texImage2D(GL_TEXTURE_2D, 0, unpremulBitmap, 0)` on Android 16 / PowerVR / ANGLE-Vulkan silently fails in `SimpleGLRenderer.loadTexureFromImage` (`glGetError()!=0` -> deletes texture, returns `-1`, `setGLTexture=false` -> invisible boss quad while rings & HP bar still render).

### 7.2 Independent Adversarial Verification of Phase 5C Fix (`RebornGfx.java`, 0 Smali Patches)
- **Full Production Build:** `javac --release 8 -Xlint:all,-options` across all 14/14 studio Java files against `android-37.0/android.jar` + `grabatron_classpath.jar`: **`JAVAC_EXIT=0`** (0 errors, 0 warnings).
- **API 24–27 Class-Loader Isolation (`javap -v`):** `RebornGfx.class` has **`0` references** to `android/graphics/ImageDecoder`; all 16 references are cleanly isolated in `RebornGfx$Api28Decoder.class` behind `Build.VERSION.SDK_INT >= 28`.
- **DEX Packaging (`d8 --min-api 24`):** **`D8_EXIT=0`** (`298,960` bytes).
- **Static Audit (`audit_reborn.py --phase2`):** **`PASS` (`pass=25, warn=0, fail=0`)**, `751` BitmapFont ASCII strings clean, `16/16` packed WebPs (`379.0 KB`).
- **16-Case Adversarial JVM GL-Pipeline & Real-Pixel Suite (`RebornGfxPipelineSuite`):** **`16 / 16 PASSED, 0 FAILED`**:
  - `T01`–`T03`: Hostile Android 16 Pixel 10 Pro mode (rejects `AssetInputStream`+unpremul, rejects `GLUtils.texImage2D`+unpremul, rejects non-square textures) — unrotated `CompatGL.drawSpriteQuad`, rotated `SimpleGLRenderer.drawSpriteEx` (`116.0×57.8 px`, exact `2.01:1` aspect), and `flipX=true` all upload as `512×512` native `glTexImage2D` (`0x8058`) and sample upright exact RGBA quadrants.
  - `T04`–`T05`: Premultiplied-only `BitmapFactory` fallback recovers exact straight RGBA `(199,100,50,128)` vs `(200,100,50,128)` (zero dark fringe); API 28+ `ImageDecoder` fallback succeeds when all `BitmapFactory` paths fail.
  - `T06`–`T07` & `T14`: `drawSpriteClippedY` crops upright on both square (`512×512`) and non-square (`512×256`) assets without bleeding into padding; 1px bottom (`glRow=255`) and right (`x=256`) clamp gutters verified exact.
  - `T08`–`T10` & `T16`: EGL context-loss `onSurfaceCreated` -> `RebornImage.reload()` repopulates `compressedTexture` cleanly after post-upload release; transient non-FNFE I/O error throttles for `500ms` then auto-recovers; genuine `FileNotFoundException` negative-caches safely with zero `texId==0`; `unloadAll()` deletes GPU textures and reloads deterministically on slots `300..315`.
  - `T11`–`T13`: All 16 canonical slots (`300..315`) + legacy `"ship6_claw"` alias (slot `302`), `drawPortrait` upright & blendColor restore, and `BatchGLRenderer.drawSpriteExs` multi-sprite batching (3 consecutive rotated satellites + 2 flipped Nightshade mirages) all verified exact.
  - `T15`: **All 16 REAL `scratch/reborn/assets/packed/*.webp` pixel payloads** end-to-end through `RebornGfx` -> `SimpleGLRenderer` -> `CompatGL`/`SpriteEx`: **`16/16` exact assets, `4096/4096` bit-exact RGBA pixel parity (`tol=0`), `670` opaque rotated boss samples** under hostile Android 16 mode.

**Phase 5C Strike Team 1 Verdict:** **GO (`0 P0-CRITICAL`, `0 P1-HIGH`, `0 P2-POLISH`)** — ready for `Grabatron_Reborn_v3.apk` integration!


---

## 8. Phase 5E — Final Red-Team Verification of Shipped `Grabatron_Reborn_v3.apk` + `verify_reborn_v3_jadx`

- **Shipped APK (`39,673,928 B` < `50 MB`):** Exact **`16/16`** canonical v3 `assets/reborn/*.webp` entries (`comp=0` STORED, 4-byte ZIP data-offset aligned `mod 4 == 0`, 100% SHA-256 parity with `reborn/assets/packed/`, `0` stale `ship6_claw.webp`).
- **`LIVE-BUG-3` Verified Directly in Shipped `classes2.dex` (`dexdump -d` + `verify_reborn_v3_jadx`):** Confirmed `RebornGfx` ships `GL_RGBA8_FMT = 32856 (0x8058)`, `GL_UNSIGNED_BYTE_TYPE = 5121 (0x1401)`, `ByteBuffer.allocateDirect`, `BitmapFactory.decodeByteArray` (`0` `decodeStream` calls), `FileNotFoundException`-only `sMissing`, `getContentWidth`/`getContentHeight`, and `ImageDecoder` 100% isolated inside `RebornGfx$Api28Decoder` (`0` refs in main `RebornGfx`).
- **Renderer & Z-Order Hooks Verified in `verify_reborn_v3_jadx`:** `SimpleGLRenderer.onSurfaceCreated` -> `RebornGfx.onGlSurfaceCreated()`, native `0x8058` `glTexImage2D`, `last_texture = -1`, `BatchGLRenderer.drawLines2D` `x2` cap, `glGraphics` pools (`2048/2048/1024/1024/1024`), World Z-order (`boss < barriers < frontClouds < shipOverlay`), HUD Z-order (`shipHud < bossHud < campaignHud`), `ObjPlayer.paint` -> `ShipBridge` SOLARIS-0 claw/hull, `OptionsScreen` Patches 6A/6B/6C (`0` stale Patch 7A refs).
- **Draw-Pool Budgets (Worst-Case Archon P3 + Dual Beams + 4 Shards + Full HUD):** Triangles `~170/1024` (`16.6%`), Lines `~188/1024` (`18.4%`), Sprites `~120/2048` (`5.9%`), SpriteExs `~20/2048` (`1.0%`), BlendModes `~35/1024` (`3.4%`) — all well under `< 50%` with balanced additive/normal/reset hygiene (`0` black/white square paths).
- **Multi-Res Layout (`714×320` w/ Pixel 10 Pro cutouts & `480×320`):** `0px` overlap across Top HUD, Boss HP Bar, Comms Box, World Radar, Module Pill, Hangar Row-1/Row-2 clipped preview, Map Dossier, and `OptionsScreen` (`"OPTIONS"` row 0 `y=14..38`, Save-Status pill `y=63..78`, 4-button `menuButtons` row 1 `y=80..320`).
- **Audio SFX Audit (`verify_reborn_v3_jadx`):** **`62/62`** `sfxPlay` calls across all shipped Reborn/Bridge classes use **18 distinct valid `GameSoundManager` IDs** (`0` invalid IDs, `0` `loop=true` calls, `0` thrust/siren/ambient/animal mismatches).

**FINAL PHASE 5E VERDICT: GO (`0 P0-CRITICAL`, `0 P1-HIGH`, `0 P2-POLISH`)**


---

## 9. Phase 5F / v4 Final Red-Team Verification (`Grabatron_Reborn_v4.apk`, `39,866,940 B`)

**Audited Artifacts:**
- Shipped APK: `scratch\Grabatron_Reborn_v4.apk` (`39,866,940 B`, `classes.dex` SHA `d08fa59d0705`, `classes2.dex` SHA `def2604974b1`)
- Decompiled v4 tree: `scratch\verify_reborn_v4_jadx\sources\com\fgol\` + raw `apktool_out\smali\com\fgol\platform\display\CompatGL.smali` + `dexdump -d` directly on extracted `classes2.dex`
- Real packed assets: `22/22` WebPs in `scratch\reborn\assets\packed\` & inside `Grabatron_Reborn_v4.apk`
- Real `.idx` glyph & UI metrics parsed from shipped `res/raw/{smallfont,mediumfont,largefont,menu,options}.idx`
- Adversarial JVM GL Pipeline Suite (`RebornGfxPipelineSuite.java` upgraded to **17 cases**, including **all 22 real packed v4 WebPs** + `CompatGL` Patch D `V4-TILE-SEAMS-01`)

### 9.1 `CompatGL.drawSpriteQuad` Patch D (`V4-TILE-SEAMS-01`) & Vanilla Parity — **PASS**
- **Raw Smali Proof (`CompatGL.smali:461-590`):** When `img.pointSampling == true && sprite.h >= 16 && sprite.w >= 16`, applies exact `1.0f` logical-px UV inset (`u0 += ooWidth`, `u1 -= ooWidth`, `v0 += ooHeight`, `v1 -= ooHeight`) strictly **BEFORE** `compressedFormat == 0x8c02 || 0x8058` V-flip (`L485-505`) and `trans` mirror/flip swaps (`L508-590`). Zero register clobber.
- **Strict Scope Isolation:** Whole-APK `pointSampling` scan confirms ONLY `TiledLevel.imgTiles` (`L445`) and `TiledLevel.imgTiles2` (`L456`) set `pointSampling = true`. `0` fonts, UI sprites, buildings, or `RebornGfx` assets are affected.
- **Activation on Both 1x and Zoomed Tiles (`TiledLevel.java:219, 309` + `glGraphics.java:144-169`):** `sprite.w = sprite.h = realTileWidth = 128 >= 16` in both `drawTiles` (`drawRegion`) and `drawTilesScaled` (`drawRegionStretched`), so Patch D fires cleanly at every zoom scale and all 4 tile transforms (`0, 1, 2, 6`). Verified by JVM test `T17-CompatGL-PatchD-TileSeamInset` (**PASS**).
- **Vanilla `res/raw/*` Parity:** **`237 / 237`** files SHA-256 byte-identical to `Grabatron_1.5.5_HD_Android16_Pixel10Pro.apk` (`diffs=0`).

### 9.2 Exact `22/22` v4 WebP Packaging, `RebornGfx` Bytecode & Adversarial JVM Suite — **PASS**
- **APK ZIP Forensics:** Exact `22/22` `assets/reborn/*.webp` entries, `0` missing, `0` extra, `0` stale `ship6_claw.webp`, **`22/22` `comp=0` (STORED)**, **`22/22` 4-byte ZIP data-offset aligned (`mod4 == 0`)**, **`22/22` SHA-256 byte-identical** to `scratch\reborn\assets\packed\`.
- **Direct `dexdump -d` on Shipped `classes2.dex`:**
  - `RebornGfx.CANONICAL_ASSET_COUNT = 22`, slots `300..321`, `GL_RGBA8_FMT = 0x8058` (`32856`), `GL_UNSIGNED_BYTE_TYPE = 0x1401` (`5121`).
  - `packBitmapToSquarePotRgba`: verified `Bitmap.getPixels` -> `ByteBuffer.allocateDirect` (`nativeOrder`) -> unpremultiply check (`Bitmap.isPremultiplied`) -> square-POT RGBA8888 pack + `recycleQuietly`.
  - `BitmapFactory.decodeByteArray` (`1` ref, `0` `decodeStream`); `FileNotFoundException`-only `sMissing`; `ImageDecoder` strictly isolated to `Lcom/fgol/reborn/RebornGfx$Api28Decoder;` (`5` refs) & `$1` (`12` refs) — **`0` refs** in main `RebornGfx` or any other class.
- **Adversarial Android 16 / Pixel 10 Pro PowerVR+ANGLE JVM Suite (`RebornGfxPipelineSuite`):** **`17 / 17 PASS` (`0` FAIL)**, including:
  - `T11-All22CanonicalV4-Slots300to321-LegacyAlias`: `uploaded=22/22, slotsExact=true, aliasOk=true`
  - `T15-Real22PackedWebPsV4-PixelExactEndToEnd`: **`exactAssets=22/22, exactPixels=5632/5632, opaqueBossRotSamples=1023`** (100% bit-exact RGBA pixel parity on all 22 real v4 WebPs under hostile non-square + `GLUtils` rejection!)
  - `T17-CompatGL-PatchD-TileSeamInset`: `all4TransInset=true, nonTileUntouched=true, smallUntouched=true`.

### 9.3 v4 Boss & `SOLARIS-0` Animations: Pixel Registration, Anchors, Blend Hygiene & Draw-Pool Budgets — **PASS**
- **Real-Pixel Registration Proof (Pure-PIL Sub-Pixel Shift Search in `[-8..+8]`):**
  - `boss_valkyrie.webp` vs `boss_valkyrie_bay_open.webp` (`512x256`): Alpha silhouette best shift = **`(+0, +0)`**, upper-45% RGBA best shift = **`(+0, +0)`** (`0px` hull jitter; ventral bay opens downward from `y=210` to `y=227`).
  - `boss_icarus.webp` vs `boss_icarus_pulse.webp` (`512x256`): Alpha silhouette best shift = **`(+0, +0)`**, upper-40% RGBA best shift = **`(+0, +0)`** (`0px` jitter).
  - `boss_nightshade.webp` vs `boss_nightshade_burn.webp` (`512x256`): Alpha silhouette best shift = `(+0, +1)` (`bbox y=[49..205]` vs `[48..204]`, `= 0.27` logical px at render size — sub-pixel invisible, zero visible jitter).
  - `ship6_claw_open.webp` vs `ship6_claw_closed.webp` (`256x256`): Best shift = **`(+0, +0)`**, both start at exact top socket `y=12`.
  - Rotating rings (`rotClip == False`): `boss_archon_ring.webp` (`512x512`, `CoM_off=(-0.5,-0.5)`, `r=[147.0..223.2] < 256.0`, `32.8px` corner margin); `ship6_halo_ring.webp` (`256x256`, `CoM_off=(-0.5,-0.6)`, `r=[76.2..108.0] < 128.0`, `20.0px` corner margin).
  - `ship6_thruster_flare.webp` (`256x256`, `bbox=[x:62..192, y:14..241]`, `peakRowY=73` = `28.5%`): `ShipBridge.java:1286-1306` attaches twin plumes at `±18% drawW, +30% drawH` + gimballed `+28% drawSize` along `(-sin(i38), +cos(i38))` (exact `glRotatef` Y-down handedness match), drawn BEFORE `ship6_hull` (`L1318`), placing nozzle peak right at ventral hull edge (`+44% drawH`) with zero gap or overlap bleed.
- **Shipped Bytecode & Blend Hygiene (`RebornBosses.paintWorld` via `dexdump`, `ShipBridge`, `RebornShipSystems`, `RebornUiPanel`):**
  - All 4 v4 boss animations (`boss_valkyrie_bay_open`, `boss_icarus_pulse`, `boss_nightshade_burn`, dual CW/CCW `boss_archon_ring`) verified live in shipped `classes2.dex`.
  - **`0` raw GL calls** outside `RebornGfx`; all `BLEND_ADDITIVE` blocks strictly paired with `BLEND_NORMAL` restore + `RebornGfx.resetGraphicsState(g)`; `0` black/white square risks.
- **Worst-Case v4 Frame Primitive-Pool Budgets (vs `glGraphics` Pools):**
  - `Sprites`: `~400 / 2048` (**`19.5%`** `< 50%`)
  - `SpriteExs`: `~207 / 2048` (**`10.1%`** `< 50%`)
  - `Triangles`: `~356 / 1024` (**`34.8%`** `< 50%`)
  - `Lines`: `~460 / 1024` theoretical ceiling / `~290 / 1024` (`28.3%`) realistic single-ship peak (**`44.9%`** `< 50%`)
  - `BlendModes`: `~54 / 1024` (**`5.3%`** `< 50%`)

### 9.4 Full v4 Audio SFX & BitmapFont ASCII Audit — **PASS**
- **Shipped SFX Scan (16 Reborn/Bridge classes in `verify_reborn_v4_jadx`):** `98` `sfxPlay`/`musicPlay` references verified against `GameSoundManager`'s `186` real IDs (`[0..185]`):
  - **`0` invalid IDs**, **`0` `loop=true`** (verified JADX folded `z5`/`z6`/`r14` == `false` at `RebornBosses:1960, 2196, 3441, 3522, 3589`, and dynamic IDs resolve to valid constants `2, 3, 57, 60, 61, 80`), **`0` per-frame SFX spam** across all v4 animations & `SaveSlotsScreen` UI (`CampaignBridge:1316, 1349, 1366, 1624, 1656, 1712` only fire on discrete click/switch/wipe events).
- **BitmapFont ASCII Cleanliness:** **`0` non-ASCII string literals** across all 16 Reborn/Bridge classes.

### 9.5 Exact Pixel Layout Audit (`714x320` Pixel 10 Pro `34/16/8/14` & `480x320` Classic 3:2) — **FAIL (`1 P1-HIGH` + `2 P2-POLISH` in `SaveSlotsScreen`)**
Decoded exact `.idx` metrics from shipped `Grabatron_Reborn_v4.apk` (`smallfont` `h=16`, `mediumfont` `h=21`, `largefont` `h=28`, `menu.idx` `back=93x37`, `about/options/help/fgol=42x39`, `options.idx` `vibrate-on=125x37`):
- **Gameplay HUD / Boss Bar / Comms / Radar / Module Pill / Boost Badges / Hangar:** Unchanged from v3 sign-off -> **`0px` overlap (`PASS`)**.
- **`FrontEnd` Main Menu Row 3 (`SAVE SLOT 1`):** `SaveSlotsMainButtonImage` computes `140x30` (more compact than vanilla `hiscores` `195x35`), leaving `+132px` clearance to `Options`/`Help` on `714x320` and `+59px` on `480x320` -> **`0px` overlap (`PASS`)**.
- **`OptionsScreen` (`RESET PROGRESS` + Status Pill):** `OPTIONS` title `[22..48]`, status pill `[52..68]` (`+4px` gap), 4 buttons total `148px` inside `213px` row1 (`+65px` spare) -> **`0px` overlap (`PASS`)**.
- **`SaveSlotsScreen` (`CampaignBridge.java`) — 3 Concrete UI Defects Found (All 0-Smali Java Fixes):**

| ID | Severity | Location | Mathematical Proof (Exact Real `.idx` Metrics) | 0-Smali Fix (`CampaignBridge.java`) |
|---|---|---|---|---|
| **`P1-GFX-V4-01`** | **`P1-HIGH`** | `CampaignBridge.java:1267-1303` (`SaveSlotsScreen.paint`) | `SAVE SLOTS` title (`largefont` `h=28`, `fpScale=55705` `0.85` -> `23px` + `1px` shadow) occupies `y=[safeTop+3.5 .. safeTop+27.5]` (`[11.5..35.5]` on `714x320`, `[3.5..27.5]` on `480x320`), while subtitle/toast (`smallfont` `h=16`, `fpScale=45875` `0.70` -> `11px`) starts at `y=safeTop+24` (`[safeTop+23.5 .. safeTop+34.5]`). **Guaranteed `4.0px` vertical text-on-text overlap on BOTH `714x320` AND `480x320`** (while `+5.5px` unused gap remains below subtitle before Slot 1 at `safeTop+40`). | Lower title `fpScale` `55705 -> 45875` (`0.70`, `19px` + `1px` shadow -> `y=[safeTop+3.5..safeTop+23.5]`) and move subtitle `y` from `safeTop+24 -> safeTop+26` (`y=[safeTop+25.5..safeTop+36.5]` -> `+2.0px` clean gap below title and `+3.5px` above Slot 1!). |
| **`P2-GFX-V4-01`** | **`P2-POLISH`** | `CampaignBridge.java:1188-1204` (`SaveSlotsScreen.layout`) | Reads `safeLeft/Right/Top` but omits `safeBottom = RebornDisplayAudio.getSafeBottom()`. `PlatformBridge.afterFrontEndScreenOpen` pushes `BACK` (`ctrlRightSoftKey`, `93x37`) up to `y = H - safeBottom - 39` (`y=267` at `safeBottom=14`). On `714x320` Slot 3 (`x=[136..520], y=[200..268]`) clears `BACK` (`x=[38..131]`) by `5px` horizontally (`0px` overlap), and `480x320` has `safeBottom=0` (`21px` clearance), **but** on narrower 16:9 notched devices (`568x320`, `safeBottom=14..20`) Slot 3 (`x=[54..438], y=[200..268]`) overlaps `BACK` (`x=[24..117], y=[267..304]`) by **`63x1..7px`**. | Compute `int safeBottom = RebornDisplayAudio.getSafeBottom(); int availBottom = i5; int backTop = (i4 - safeBottom) - 39; if (backTop < availBottom) availBottom = backTop;` and use `availBottom` in `i11` -> Slot 3 finishes at `y<=259` (`+8px` guaranteed clearance above `BACK` on every aspect ratio). |
| **`P2-GFX-V4-02`** | **`P2-POLISH`** | `CampaignBridge.java:1523-1560` (`SlotWipeButtonImage.paint`) | `SaveSlotsScreen.refreshSlotSummaries()` disables empty slots' `WIPE` button via `greyed=true, enabled=false`. `GuiControl.paint()` passes `blendColor = 0x5FFFFFFF` (`1610612735`), but `SlotWipeButtonImage.paint()` only checks highlight colors (`-2139062144 / -2132746016`) and overwrites `blendColor` with bright `-5397`, rendering empty slots' disabled `WIPE` button in full active crimson identical to occupied slots. | Detect `boolean isGreyed = (blendColor == 0x5FFFFFFF);` -> render dim slate panel (`accent=0xFF5A6470`, `alpha=110`, skip crimson inner fill, label `0x8899A4B4`) so empty vs populated `WIPE` buttons are immediately legible. |

**PHASE 5F (v4) GFX/AUDIO VERDICT: NO-GO PENDING 0-SMALI `CampaignBridge.java` FIX (`0 P0-CRITICAL` | `1 P1-HIGH` (`P1-GFX-V4-01`) | `2 P2-POLISH` (`P2-GFX-V4-01`, `P2-GFX-V4-02`)) — ALL Tile-Seam, 22-WebP, Boss/`SOLARIS-0` Animation, Draw-Pool, Blend-Hygiene, and Audio Checks PASS.**


---

## 10. Phase 5F Final Re-Verification Sign-Off (`Grabatron_Reborn_v4.apk`, `39,871,036 B`) — **GO**

Re-verified directly against the rebuilt, signed **`scratch\Grabatron_Reborn_v4.apk`** (`39,871,036 B`, `classes.dex` SHA `d08fa59d0705`, `classes2.dex` `335,680 B` SHA `7ee3b3a6111f`) and refreshed `scratch\verify_reborn_v4_jadx\`:

- **`P1-GFX-V4-01` CLOSED (Decompiled `CampaignBridge.java:1296-1331` + Exact `.idx` Math):**
  - Title `SAVE SLOTS` at `fpScale = 45875` (`0.70x`) draws `y = [safeTop+3.5 .. safeTop+22.5]` (`+23.5` w/ shadow); subtitle/toast at `y = safeTop + 26` draws `y = [safeTop+25.5 .. safeTop+36.5]` -> **`+3.0px` gap (`+2.0px` w/ shadow)** below title AND **`+3.5px` gap** above Slot 1 (`safeTop + 40`) on BOTH `714x320` AND `480x320` (**`0px` overlap**).
- **`P2-GFX-V4-01` CLOSED (Decompiled `CampaignBridge.java:1215-1223` + Exact Multi-Aspect Math):**
  - `SaveSlotsScreen.layout()` clamps `availBottom = min(clipH, dh - RebornDisplayAudio.getSafeBottom() - 39)`.
  - Verified **`0px` overlap** between Slot 3 and `BACK` button (`ctrlRightSoftKey`) on **`714x320`** (`safe=34/16/8/14`: Slot 3 `y=[194..259]` vs `BACK` `y=[267..304]`, `+8px` Y clearance), **`480x320`** (`safe=0/0/0/0`: Slot 3 `y=[192..260]` vs `BACK` `y=[281..318]`, `+21px` Y clearance), AND **`568x320`** (`16:9`, `safe=20/20/8/14`: Slot 3 `y=[194..259]` vs `BACK` `y=[267..304]`, `+8px` Y clearance). Card internal gaps remain `+7px`/`+6px`/`+10px` (`h=65`).
- **`P2-GFX-V4-02` CLOSED (Decompiled `CampaignBridge.java:1601-1638`):**
  - `SlotWipeButtonImage.paint()` checks `blendColor == 1610612735` (`0x5FFFFFFF`) and draws muted slate panel (`0xFF5A6470`, `alpha=110`, no crimson fill, muted text `0x8899A4B4`) for disabled empty-slot `WIPE` buttons while keeping populated slots bright crimson.
- **Zero-Regression Re-Check on Final APK (`39,871,036 B`):**
  - **`22/22` `assets/reborn/*.webp`:** `comp=0` STORED, 4-byte aligned (`bad_comp=0, bad_align=0, bad_hash=0`), `0` stale `ship6_claw.webp`.
  - **`237/237` `res/raw/*`:** SHA-256 byte-identical to HD baseline (`diffs=0`).
  - **`dexdump -d` on final `classes2.dex` (`335,680 B`, `27` classes):** `RebornGfx` intact (`allocateDirect`, `decodeByteArray`, `FileNotFoundException`-only `sMissing`), `ImageDecoder` strictly isolated to `RebornGfx$Api28Decoder*` (`0` refs elsewhere).
  - **Adversarial JVM GL Pipeline Suite (`RebornGfxPipelineSuite`):** **`17 / 17 PASS`** (**`22/22` real WebPs, `5,632/5,632` bit-exact RGBA pixels** + `T17` `CompatGL` Patch D).
  - **Full Audio & Hygiene Scan:** `100` `sfxPlay`/`musicPlay` refs across all 16 classes (including new `dialogContinueRun` `sfxPlay(0, false, 100, 0)` discrete clicks at `CampaignBridge:1345, 1359`) -> **`0` invalid IDs**, **`0` `loop=true`**, **`0` raw GL outside `RebornGfx`**, **`0` non-ASCII literals**.

**FINAL PHASE 5F (v4) VERDICT: GO (`0 P0-CRITICAL`, `0 P1-HIGH`, `0 P2-POLISH`) — `Grabatron_Reborn_v4.apk` APPROVED FOR TELEGRAM RELEASE.**


---

## 11. Phase 6D — Final Red-Team GFX & Audio Verification (`Grabatron_Reborn_v5.apk`)

**Target Artifact Audited:**
- Signed APK: `scratch\Grabatron_Reborn_v5.apk` (**`41,194,606 B` / `39.29 MiB`**, SHA-256 `865d787658b8066fca5d30d1dd5b16ff18e2b359eb6fa5fedc200f9f32024cd4`)
- Shipped DEX: `classes.dex` (`1,193,968 B`), `classes2.dex` (`382,516 B`, `29` classes disassembled via `dexdump -d`)
- Decompiled Tree: `scratch\verify_reborn_v5_jadx\sources\com\fgol\`
- Verdict (**GFX & Audio Gate**): **`GO` (`0 P0-CRITICAL` | `0 P1-HIGH` | `0 P2-POLISH`)**

### 11.1 29/29 `assets/reborn/*.webp`, `RebornGfx` GL Pipeline & 17-Case Adversarial JVM Suite
- **APK Asset Integrity (`audit_v5_full.py`):** Exact **`29 / 29`** WebPs matching `scratch\reborn\assets\packed\*.webp` (`bad_hash=0`, `bad_comp=0` all `STORED`, `bad_align=0` all 4-byte ZIP aligned, `0` missing, `0` extra files, `0` stale `ship6_claw.webp`).
- **7 New v5 Asset Pixel Anchors:**
  - `bldg_radio_shack.webp` & `bldg_radio_shack_ruin.webp` (`512x256`): both have identical **`groundBaseY = 241 / 256` (`94.1%`)** -> `0px` vertical footprint jump on collapse.
  - `npc_dale_walk1.webp` & `npc_dale_walk2.webp` (`128x128`): both have exact **`headY = 16, footY = 117, spanH = 102`** -> `0px` vertical walk jitter; `npc_dale_flail.webp` (`128x128`) centered clean.
  - `bldg_radio_dish.webp` (`256x256`): max opaque radius `77.9 px < 128 px` (`50.1 px` rotation safety margin, `0` clipping); red-amber beacon at `-58% * halfD` flush on top dish rim.
  - `portrait_dale.webp` (`256x256`): full-bleed opaque (`edgeMaxA = 255`), zero edge halo.
- **Bytecode & API Isolation (`dexdump -d classes2.dex`):** `RebornGfx` uses `decodeByteArray=1`, `decodeStream=0`, `allocateDirect=1` (`0x8058`/`0x1401` direct `glTexImage2D` square-POT `512x256 -> 512x512` + 1px bottom clamp gutter), `FileNotFoundException=1`; `android.graphics.ImageDecoder` strictly isolated inside `RebornGfx$Api28Decoder` (`5` refs) & `$1` (`12` refs) (`0` outer refs).
- **Upgraded 17-Case Adversarial JVM GL Suite (`RebornGfxPipelineSuite`, compiled `--release 8` against v5 `RebornGfx.java` + all `29` exported real v5 WebPs):**
  - **`17 / 17 PASSED, 0 FAILED`** (under hostile Pixel 10 Pro / PowerVR + ANGLE constraints rejecting asset-stream unpremul, `GLUtils` unpremul, and non-square textures).
  - `T11`: All **`29 / 29`** canonical v5 keys load into exact cache slots **`300..328`** (`ship6_claw` legacy alias -> slot `302`).
  - `T15`: **`29 / 29`** real packed v5 WebPs pass pixel-exact end-to-end sampling (**`7,424 / 7,424`** exact RGBA pixels, `1,023` opaque rotated boss samples).
  - `T17`: Verified v5 `CompatGL.drawSpriteQuad` **`0.5f` logical-px UV inset** across all 4 transforms (`0, 1, 2, 6`), with non-tile sprites (`pointSampling=false`) and small glyphs (`w < 16`) 100% untouched.

### 11.2 Seamless Tile Atlas Overrides (`V4-VIS-01`) & `CompatGL` Patch D
- **`res/raw/*` Diff vs HD Baseline (`Grabatron_1.5.5_HD_Android16_Pixel10Pro.apk`):** Exact **`235 / 237`** vanilla HD files byte-identical + exact **`2 / 2`** intentional v5 `HDPV` tile-atlas overrides (`environmenttile1_16b.gif` `1,018,876 B`, `level1parallax_16b.gif` `1,632,590 B`) SHA-256 identical to `scratch\reborn\assets\raw_overrides\`.
- **Direct Lossless `HDPV` Pixel Audit (`audit_v5_deep.py`):** Both shipped overrides decode cleanly as `2048x2048` lossless `VP8L` RGBA WebPs with `0 / 0` white-fringe transparent edge texels and dead-flat interior terrain seams (`Tile 44 dLR=0.17, dTB=0.04`; `Tile 20 dLR=0.01, dTB=0.00`; `Tile 21 dLR=0.02, dTB=0.01`).
- **Bytecode Verification (`CompatGL.java:119-142` & `TiledLevel.java:445,456`):** `pointSampling = true` is set ONLY on `TiledLevel.imgTiles` and `imgTiles2`. In `CompatGL.drawSpriteQuad`, the `0.5f * ooWidth` / `0.5f * ooHeight` inset executes strictly BEFORE `compressedFormat == 35842 || 32856` V-flip and `trans` (`1/2/6`) swaps.

### 11.3 Render Hygiene, `<= 24`-Tile Guards, Z-Order, Zero-Alloc & Pool Budgets
- **`<= 24`-Tile `worldToScreenPos` Guards (`classes2.dex`):** All `6` callers in `classes2.dex` audited — `CampaignHud.paintWorldBarriers`, `RebornBosses.safeWorldToScreenPos`, `RebornNpcWorld.safeWorldToScreenPos`, and `RebornShipSystems.isNearCameraSafe` (`25,165,824` = `24` tiles) enforce the safe camera radius; `ShipBridge` world-to-screen helpers are used exclusively on player-attached / camera-guarded objects.
- **Zero Per-Frame Render Heap Allocations (`classes2.dex` `dexdump -d`):** **`0`** `new-instance`/`new-array` opcodes across ALL in-flight gameplay & HUD `paint*`/`draw*` methods (`RebornBosses`, `RebornNpcWorld`, `RebornShipSystems`, `CampaignHud`, `CommsDialogUI`, `RebornGamepad`, `RebornUiPanel`, `RebornGfx`, `ShipBridge`, `BossBridge`, `NpcBridge`). Only 1 cache-miss `StringBuilder` exists in Options-screen `CampaignBridge.paintOptionsSaveStatus` (fires only when cached save-status strings change, never per frame).
- **Z-Order & Unconditional Hooks (`GameScreen.java:702-727`, `RebornBosses.paintWorld` DEX `@0005`, `RebornBosses.paintHud:5057`):**
  - `drawTiles(0)` < `RebornNpcWorld.paintWorldBehindPlayer` (Shack & Dish) < `drawGameObjects(4, 9)` (Player UFO, Chain, Claw) < `RebornBosses.paintWorld` -> **`@0005` unconditional `RebornNpcWorld.paintWorldForeground`** (Dale, Tractor Beam, Tin-Foil Hat, EMP Ring — proven in DEX bytecode BEFORE `activeBossId == -1` at `@0008`!) < `CampaignBridge.paintWorldBarriers` < `RebornShipSystems.drawWorldOverlay` < `drawHud` < `RebornBosses.paintHud` -> unconditional `RebornNpcWorld.paintHudOverlay` < `CampaignBridge.paintHudAndComms`.
- **`V4-VIS-02` Nightshade Thrusters (`classes2.dex`):** `RebornBosses.paintThrusterPlumes` invokes `drawPlumeCone = 6` and `drawRibbonQuad = 0` — tapered plasma cones verified in shipped DEX.
- **Raw GL & Blend Hygiene:** `0` raw GL calls outside `RebornGfx`; `syncBlendMode(1) -> syncBlendMode(0)` balanced across all new v5 VFX (`SONIC SLIPSTREAM`, `HULL AUTO-REGEN`, `REACTIVE AEGIS`, `HEAVY CRATER SLAM`, `RebornNpcWorld` arcs/beams/EMP); `symbol-energy` verified present in shipped `res/raw/upgrades.idx` for `REACTOR CORE`.
- **Worst-Case v5 Frame Draw-Pool Utilization (Archon P3 + Shards + Beam + Singularity + Reactive Aegis + Crater Slam + Slipstream + Radio Shack + Dish + Dale + Full HUD):**
  - Sprites `<= 225 / 2048` (**11.0%**), Lines `<= 290 / 2048` (**14.2%**), Triangles `<= 195 / 1024` (**19.0%**), Rectangles `<= 130 / 1024` (**12.7%**), Blend Modes `<= 32 / 1024` (**3.1%**) — all `< 20%` (well under the `50%` safety ceiling).

### 11.4 HUD Overlap Audit (`714x320` Notched & `480x320` Classic, Boss Active & Inactive)
- **Top Center Stack:** Top Score `[sT+2 .. sT+34]` -> Boss HP Bar (`RebornBosses.paintHud:5088`, `[sT+36 .. sT+60]`, `+2px` gap) -> `51.9 FM JAMMER` Pill (`[sT+64 .. sT+79]` when Boss active, `+4px` gap; `[sT+38 .. sT+53]` when Boss inactive, `+4px` gap) -> Crystal Sonar Pill (`[pillBot+3 .. pillBot+17]`, max bottom `sT+96`, clearing `CommsBox` by **`+104px`–`+125px`**).
- **Bottom Stack (`V4-VIS-04` Verified):**
  - `714x320` (`safe=34,16,8,14`): `CommsBox` `x=[208..524], y=[221..269]` clears `ModPill` horizontally (`x=[38..144]`, `+64px` gap) and clears `WorldRadar` vertically (`y=[282..304]`, `+13px` panel / `+11px` shadow gap).
  - `480x320` (`safe=0,0,0,0`): `CommsDialogUI.computeBoxTopY` places `CommsBox` at `y=[200..248]` (shadow `250`), clearing `ModPill` (`y=[259..277]` above `35px` `gfxGuiBomb` at `y=281..316`) cleanly with `0px` overlap.
- **Total Overlaps Across Both Resolutions & Both Boss States:** **`0` overlaps**.

### 11.5 Full v5 Audio & SFX Forensic Audit (All 18 Shipped Reborn/Bridge Classes)
- **Exhaustive Scan (`113` `sfxPlay`/`musicPlay` calls vs `186` real `GameSoundManager.sfxfiles` IDs `[0..185]`):**
  - **`0`** invalid/out-of-bounds/`-1` IDs; **`0`** `loop=true` leaks; **`0`** non-ASCII string literals.
  - **All New v5 SFX Verified Valid & Non-Looping (`cDoesSfxLoop[id] == false`):**
    - `RebornShipSystems`: Reactive Aegis **`179`** (`R.raw.pickup_armour`); `REINFORCED!` clink **`60`** (`R.raw.bullet_impact_01`, rate-limited `90ms` in `playSfxDebounced`); crater/detonation **`1`** (`R.raw.explosion_giant`, rate-limited `90ms`).
    - `RebornNpcWorld`: Dish rip **`59`** (`R.raw.billboard_rip`), Dale grab **`85`** (`R.raw.ship_clawgrab_soft_01`), Dale picked up **`138`** (`R.raw.redneck_pickedup_by_ufo`), Tin-Foil bounce **`145`** (`R.raw.no`) + **`80`** (`R.raw.neon_rip`, gated by `1.20s` `fpTinfoilBlockCd = 78643`), Tin-Foil shatter **`70`** (`R.raw.glass_bottle_smash_01`), Shack collapse **`132`** (`R.raw.impact_building_collapse_01`), Dale slam **`8`** (`R.raw.impact_bodyonground_01`), Tractor beam **`126`** (`R.raw.ship_suction`), Abduction complete **`41`** (`R.raw.ship_levelup`) + **`103`** (`R.raw.civilian_male_sucked_into_ufo`).
  - **0 per-frame SFX spam paths detected.**

**FINAL PHASE 6D (v5) GFX & AUDIO VERDICT: `GO` (`0 P0-CRITICAL` | `0 P1-HIGH` | `0 P2-POLISH`).**


---

## 12. Phase 7 — Final Red-Team GFX & Audio Verification (`Grabatron_Reborn_v6.apk`)

**Target Artifact Audited:**
- Signed APK: `scratch\Grabatron_Reborn_v6.apk` (**`41,211,161 B` / `39.30 MiB`**, SHA-256 `5b5968e80488d9422f4bdb1942f24f54fa5ea0655f3b0c3b54a17c79e2fab0c4`)
- Shipped DEX: `classes.dex` (`1,193,940 B`), `classes2.dex` (`388,424 B`, `29` classes disassembled via `dexdump -d`)
- Compiled Resources: `resources.arsc` verified via `aapt2 dump resources` (`build-tools\37.0.0`)
- Decompiled Tree: `scratch\verify_reborn_v6_jadx\sources\com\fgol\`
- Verdict (**GFX & Audio Gate**): **`GO` (`0 P0-CRITICAL` | `0 P1-HIGH` | `0 P2-POLISH`)**

### 12.1 All 5 Android 16 / Pixel 10 Pro Top-of-Screen Flickering Bar Cures — 5 / 5 Verified in Shipped APK
1. **Per-Frame Black GL Clear (`V6-1A/1B/1C`):**
   - `BatchGLRenderer.onDrawFrame` (`L28-29`) & `SimpleGLRenderer.onDrawFrame` (`L373-374`): inject `gl.glClearColor(0.0f, 0.0f, 0.0f, 1.0f); gl.glClear(16384);` immediately after `processImageUploadAndDeletions(gl)` — eliminates rotating ANGLE/Vulkan triple-buffer garbage at top edge in both menu & gameplay.
   - `SimpleGLRenderer.onSurfaceCreated` (`L420`): initial gray `0.5f` clear replaced with `gl.glClearColor(0.0f, 0.0f, 0.0f, 1.0f)`.
2. **Bogus `@style/Theme.None` View Background Purged (`V6-2A/2B`):**
   - `Host.onStart` (`L553`) & `Host.finishedLoading` (`L666`): removed `getIdentifier("@style/Theme.None", ...)` + `setBackgroundResource(...)` and explicitly clear backgrounds via `this.qview.setBackgroundDrawable(null)` and `this.view.setBackgroundDrawable(null)`.
3. **Android 15/16 SystemUI Scrim & Loop Elimination (`RebornDisplayAudio.java`):**
   - `applyFullscreen` (`L117-129`): clears `FLAG_TRANSLUCENT_STATUS | FLAG_TRANSLUCENT_NAVIGATION | FLAG_FORCE_NOT_FULLSCREEN` (`0x0C000800`); on API 30+ explicitly clears deprecated `FLAG_FULLSCREEN` (`1024`) while adding `FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS | FLAG_LAYOUT_IN_SCREEN | FLAG_KEEP_SCREEN_ON` (`0x80000180`); sets `statusBarColor(0)` & `navigationBarColor(0)`; on API 29+ disables scrim enforcement via `setStatusBarContrastEnforced(false)` & `setNavigationBarContrastEnforced(false)`.
   - `onSurfaceChanged` (`L331-346`): guards `runOnUiThread(applyFullscreen)` behind `sizeChanged` (`i != surfaceWidthPx || i2 != surfaceHeightPx`), eliminating redundant SystemUI fight loops.
4. **Compiled `resources.arsc` `style/Theme.Logo (v30)` (`V6-3`, `aapt2 dump resources`):**
   - Verified directly in shipped binary `resources.arsc`: `0x01010450=true` (`windowDrawsSystemBarBackgrounds`), `0x01010451=@0x0106000d` (`statusBarColor=@android:color/transparent`), `0x01010452=@0x0106000d` (`navigationBarColor=@android:color/transparent`), `0x01010586=3` (`layoutInDisplayCutoutMode=always`), `0x01010604=false` (`enforceStatusBarContrast`), `0x01010605=false` (`enforceNavigationBarContrast`).
5. **Full-Screen Top/Bottom Overscan (`-2..-4px`, `V6-4A/4B` + `PlatformBridge`):**
   - `FrontEnd.drawEmptyBackground` (`L1014, 1018`): `(-2, -2, displayWidth + 4, displayHeight + 4)` (and centered menu backgrounds in `res/raw/` are `1024x1024` / `2048x2048` `HDPV`, overscanning `320px` vertically by hundreds of px).
   - `Background.paint` (`L45-48`): draws solid sky cap `0xFF1C2836` (`-14931914`, exact channel match to `MakeColour(28, 40, 54, 255)`) over `(-2, -4, displayWidth + 4, skyY + 5)` whenever `skyY > -4`.
   - `PlatformBridge.drawGameOverBackground` (`L1380, 1387, 1417`): all 3 draw/fill paths overscan `(-2, -2, i3 + 4, i4 + 4)` with balanced `RebornGfx.resetGraphicsState(fgolgraphics)`.

### 12.2 Living Articulated Valkyrie Rig, `31/31` WebPs, `2/2` Seamless Tiles & 18-Case Adversarial JVM Suite
- **APK Asset Integrity (`audit_v6_full.py`):** Exact **`31 / 31`** `assets/reborn/*.webp` (`slots 300..330`, `comp=0` STORED, 4B aligned, SHA-256 identical to `packed/`, `0` missing, `0` extra).
  - `boss_valkyrie.webp` (`512x256`, `edgeMaxA=0`) & `boss_valkyrie_bay_open.webp` (`512x256`, `edgeMaxA=0`): clean-painted static sockets (`0` double-ghosting).
  - `boss_valkyrie_nacelle.webp` (`256x256`, `edgeMaxA=0`, `rMax = 89.0 < 128.0` -> `39px` rotation margin, `0` clipping).
  - `boss_valkyrie_turret.webp` (`256x256`, `edgeMaxA=0`, `rMax = 109.9 < 128.0` -> `18.1px` rotation margin, `0` clipping).
- **Upgraded 18-Case Adversarial JVM GL Suite (`RebornGfxPipelineSuite`, `--release 8` vs v6 `RebornGfx.java` + all `31` WebPs extracted from `Grabatron_Reborn_v6.apk`):**
  - **`18 / 18 PASSED, 0 FAILED`** under hostile Pixel 10 Pro PowerVR + ANGLE constraints.
  - **`T11`:** `31 / 31` canonical v6 keys -> exact cache slots `300..330` (`boss_valkyrie_nacelle` = `329`, `boss_valkyrie_turret` = `330`, `ship6_claw` -> `302`).
  - **`T15`:** **`31 / 31`** real v6 APK WebPs pass pixel-exact end-to-end sampling (**`7,936 / 7,936`** exact RGBA pixels, `1,094` opaque rotated boss samples).
  - **`T18` (`ValkyrieV6ArticulatedRig-NozzleAndTurretVectors`):** Mathematically and pixel-verified `RebornBosses.paintValkyrieArticulatedParts` rotation/flipX/atan2 geometry against `SimpleGLRenderer.drawSpriteEx`: nacelle exhaust nozzles point symmetrically down-back (`(-23.3, +5.8)` right-facing / `(+23.3, +5.8)` left-facing) right onto the plume anchor, and chin turret barrels track right (`+10.9, +7.1`) and left (`-10.9, +7.1`) while keeping the top optic upright (`topY = -10.9`, zero vertical flip).
  - **`T17`:** `0.5f` Patch D UV inset verified across all 4 transforms (`0, 1, 2, 6`), `pointSampling` strictly restricted to `TiledLevel.imgTiles` & `imgTiles2`.
- **Seamless `HDPV` Tile Overrides:** Exact `235 / 237` HD `res/raw/*` byte-identical + `2 / 2` lossless `2048x2048` `HDPV` overrides (`environmenttile1_16b.gif` `1,018,876 B`, `level1parallax_16b.gif` `1,632,590 B`) byte-identical to `raw_overrides/`.
- **DEX Bytecode Hygiene (`dexdump -d classes2.dex`, `388,424 B`):**
  - `RebornGfx`: `decodeByteArray=1`, `decodeStream=0`, `allocateDirect=1`, `ImageDecoder` strictly isolated to `Api28Decoder*` (`0` outer refs).
  - `RebornBosses.paintValkyrieArticulatedParts` (`1,425` code units): **`0` allocations**, **`0` unguarded `worldToScreenPos`** (`safeWorldToScreenPos` used on `telegraphAimEnd`), **`12` balanced `setBlendMode` calls (`6` paired `1 -> 0` blocks, `0` early returns inside additive blocks)**, `paintWorld` still invokes `RebornNpcWorld.paintWorldForeground` unconditionally at `@0005` before `activeBossId == -1` (`@0008`).
  - **Zero per-frame render heap allocations** across ALL gameplay/HUD `paint*`/`draw*` methods in `classes2.dex` (only 1 cache-miss Options-screen `StringBuilder` in `CampaignBridge.paintOptionsSaveStatus`); all `6` `TiledLevel.worldToScreenPos` callers camera-guarded; `0` raw GL outside `RebornGfx`; `0` non-ASCII literals; worst-case v6 GL draw pools stay `<= 21.5%` (`< 50%` ceiling).

### 12.3 Full v6 Audio & SFX Forensic Audit
- Exhaustive scan across all shipped Reborn/Bridge classes (`84` `SoundBank.sfxPlay` calls vs `GameSoundManager.sfxfiles[0..184]`): **`0` invalid/`-1` IDs, `0` `loop=true` leaks, `0` per-frame SFX spam paths**.
- New v6 Dale death splat (`6` = `R.raw.impact_bodycrush_01`), direct crystal bounty chime (`41` = `R.raw.ship_levelup`), and all boss/module/NPC SFX are valid non-looping IDs; `RebornNpcWorld` has `0` `CommsDialogUI` refs and clean HUD/Radar footprint.

**FINAL PHASE 7 (v6) GFX & AUDIO VERDICT: `GO` (`0 P0-CRITICAL` | `0 P1-HIGH` | `0 P2-POLISH`).**


---

## 13. Phase 8 — Final Red-Team GFX & Audio Verification (`Grabatron_Reborn_v7.apk`)

**Target Artifact Audited:**
- Signed APK: `scratch\Grabatron_Reborn_v7.apk` (**`42,477,671 B` / `40.51 MiB`**, SHA-256 `41fb2ce7c34c436c8ecc6faca1111406b89c1ee07374c1230e70f87a6ec8b4fc`)
- Shipped DEX: `classes.dex` (`1,193,940 B`), `classes2.dex` (`393,660 B`, `29` classes disassembled via `dexdump -d`)
- Compiled Resources: `resources.arsc` verified via `aapt2 dump resources` (`build-tools\37.0.0`)
- Decompiled Tree: `scratch\verify_reborn_v7_jadx\sources\com\fgol\`
- Verdict (**GFX & Audio Gate**): **`GO` (`0 P0-CRITICAL` | `0 P1-HIGH` | `0 P2-POLISH`)**

### 13.1 41/41 `assets/reborn/*.webp`, 10/10 3D Sprite Sheets & 20-Case Adversarial JVM GL Suite
- **APK Asset Integrity (`audit_v7_full.py`):** Exact **`41 / 41`** `assets/reborn/*.webp` (`1,878.1 KiB`, slots `300..340`, `comp=0` STORED, 4B aligned, SHA-256 matched to `packed/`, `bad_pot=0`, `0` missing, `0` extra/stale).
- **10/10 Multi-Frame 3D Sheet Cell-Gutter & Baseline Audit (directly from shipped APK ZIP):**
  - Every single one of the `10` sheets (`56` cells across `1024x1024`, `1024x512`, `512x512`) has **`border1pxMaxA = 0`** and **`minMrg = 10..14 px`** -> `0%` possibility of `GL_LINEAR` neighbor-cell bleed!
  - `bldg_radio_shack.webp` (`512x256`) & `bldg_radio_shack_ruin.webp` (`512x256`): identical **`baseY = 247 / 256` (`96.48%`)** (`SHACK_CENTER_ABOVE_GROUND = 272384` -> dead flush on soil, `0px` collapse shift); flat corrugated roofline at `y = 70 / 256`.
  - `bldg_radio_dish_sheet.webp` (`512x512`, `2x2` of `256x256`): all 4 frames locked at **`bots = [239, 239, 239, 239]`** (`DISH_MOUNT_OFFSET_Y = 552652` -> `~0.3 px` bolted flush onto Shack roofline).
  - `npc_dale_sheet.webp` (`1024x512`, `4x2` of `256x256`): all 6 grounded frames locked at **`bots = 241`** (`DALE_CENTER_ABOVE_GROUND = 116736` -> `~0.09 px` dead flush on Nevada soil, `0px` walk jitter).
- **Upgraded 20-Case Adversarial JVM GL Suite (`RebornGfxPipelineSuite`, `--release 8` against v7 `RebornGfx.java` + all `41` WebPs extracted from `Grabatron_Reborn_v7.apk`):**
  - **`20 / 20 PASSED, 0 FAILED`** under hostile Pixel 10 Pro PowerVR + ANGLE constraints.
  - **`T11`:** All **`41 / 41`** canonical v7 keys load into exact cache slots **`300..340`** (`ship6_claw` -> `302`).
  - **`T15`:** All **`41 / 41`** real v7 APK WebPs pass pixel-exact end-to-end sampling (**`10,496 / 10,496`** exact RGBA pixels, `1,708` opaque rotated boss samples).
  - **`T19` (`RealV7-DrawSpriteFrame-AllCells-Row0Top-NonSq1024x512`):** Executed `RebornGfx.drawSpriteFrame` across EVERY cell of `boss_valkyrie_sheet` (`1024x1024`, `2x4`), `ship6_solaris_sheet` (`1024x1024`, `2x4`), **`npc_dale_sheet` (`1024x512` non-square padded to `1024x1024` POT, `4x2`)**, and `bldg_radio_dish_sheet` (`512x512`, `2x2`) under all 4 `{fpRot=0, fpRot!=0} x {flipX=false, flipX=true}` modes: **`28 / 28` exact cells, `7,168 / 7,168` exact RGBA pixels**, proving `0x8058` bottom-up row `0` = top, `1px` inset zero bleed, and exact aspect ratios.
  - **`T20` (`DrawSpriteFrameClippedY-ZeroBleedAndStateRestore`):** Verified exact Y-clipping and blend/tint restoration on `ship6_solaris_sheet` (`2x4`) and `npc_dale_sheet` (`4x2`).

### 13.2 DEX Bytecode Render Hygiene, Flat-Sticker Purge & v6 Anti-Regression
- **Flat 2D Valkyrie Sticker Purge (`verify_reborn_v7_jadx\RebornBosses.java`):** `boss_valkyrie_nacelle = 0`, `boss_valkyrie_turret = 0`, `paintValkyrieArticulatedParts = 0`; all `7` boss/minion 3D sheets + `npc_dale_sheet` + `bldg_radio_dish_sheet` + `ship6_solaris_sheet` wired via `RebornGfx.drawSpriteFrame` (`14` call sites across `ShipBridge`, `RebornBosses`, `RebornNpcWorld`).
- **Zero-Alloc, Blend Balance & Guards (`dexdump -d classes2.dex`):**
  - **`0`** per-frame render heap allocations across ALL gameplay/HUD `paint*`/`draw*` methods (only 1 cache-miss Options-screen `StringBuilder` in `CampaignBridge.paintOptionsSaveStatus`).
  - **Even/Balanced Blend Modes:** `RebornBosses` (`setBlendMode=26`, `resetGraphicsState=8`), `RebornNpcWorld` (`setBlendMode=14`, `resetGraphicsState=6`), `ShipBridge` (`syncBlendMode=10`, `resetGraphicsState=6`).
  - `RebornBosses.paintWorld` invokes `RebornNpcWorld.paintWorldForeground` unconditionally at `@0005` strictly before `activeBossId == -1` (`@0008`); all `6` `TiledLevel.worldToScreenPos` callers camera-guarded; `ImageDecoder` strictly isolated to `RebornGfx$Api28Decoder*` (`0` outer refs); `0` raw GL outside `RebornGfx`; `0` non-ASCII; `84 / 84` valid non-looping `SoundBank.sfxPlay` calls (`0` invalid/`-1`, `0` `loop=true`).
- **Zero Regressions on v6 Top-Bar Cures & Seamless Tiles:**
  - All `5 / 5` Android 16 top-bar cures verified live in shipped v7 APK (`BatchGLRenderer` & `SimpleGLRenderer` `glClear(16384)` + black `onSurfaceCreated`, `Host` `Theme.None` purged + `setBackgroundDrawable(null)`, `RebornDisplayAudio` API 30+ `clearFlags(1024)` + `contrastEnforced(false)`, binary `resources.arsc` `style/Theme.Logo (v30)` verified via `aapt2`, and `-2..-4px` overscan in `FrontEnd`, `Background`, `PlatformBridge`).
  - Exact `235 / 237` HD `res/raw/*` byte-identical + `2 / 2` lossless `HDPV` tile overrides + `CompatGL.drawSpriteQuad:119-126` `0.5f` Patch D inset strictly before `0x8c02`/`0x8058` V-flip.

**FINAL PHASE 8 (v7) GFX & AUDIO VERDICT: `GO` (`0 P0-CRITICAL` | `0 P1-HIGH` | `0 P2-POLISH`).**


---

## 14. Phase 9 — Final Red-Team GFX & Audio Verification (`Grabatron_Reborn_v8.apk`)

**Target Artifact Audited:**
- Signed APK: `scratch\Grabatron_Reborn_v8.apk` (**`42,371,175 B` / `40.41 MiB`**, SHA-256 `57c6064a19037013a32cac5b48c7c467c2a900e419c1b61dcf7a1cdf961c6520`)
- Shipped DEX: `classes.dex` (`1,193,940 B`), `classes2.dex` (`414,116 B`, `29` classes disassembled via `dexdump -d`)
- Compiled Resources: `resources.arsc` verified via `aapt2 dump resources` (`build-tools\37.0.0`)
- Decompiled Tree: `scratch\verify_reborn_v8_jadx\sources\com\fgol\`
- Verdict (**GFX & Audio Gate**): **`GO` (`0 P0-CRITICAL` | `0 P1-HIGH` | `0 P2-POLISH`)**

### 14.1 New v8 Ship #6 ("SOLARIS-0 Solar Scarab Sovereign") WebPs & 20-Case Adversarial JVM GL Suite
- **APK Asset Integrity (`audit_v8_full.py`):** Exact **`41 / 41`** `assets/reborn/*.webp` (`1,765.3 KiB`, slots `300..340`, `comp=0` STORED, 4B aligned, SHA-256 matched to `packed/`, `bad_pot=0`, `0` missing/extra).
- **Direct Shipped-APK Pixel Audit of All 5 New v8 Ship #6 WebPs:**
  - `ship6_solaris_sheet.webp` (`1024x1024`, `2x4` of `512x256` cells, slot `335`): **`border1pxMaxA = 0`**, **`minMrg = 10 px`** (`0%` `GL_LINEAR` neighbor bleed), chassis center-of-mass locked at **`massCy = 135.6..136.2 px`** across ALL 8 frames (`F0..F7`, `<= 0.6 px` variance -> zero banking pop!), **`totalMagSpill = 0 px`** across all 8 frames including `F6 Overdrive`.
  - `ship6_hull.webp` (`512x256`, `edgeMaxA=0`, `magSpillPx=0`) & `ship6_hangar_icon.webp` (`512x512`, `edgeMaxA=0`, `magSpillPx=0`, `bbox=(24,144)..(487,367)`).
  - `ship6_claw_open.webp` (`256x256`) & `ship6_claw_closed.webp` (`256x256`): `edgeMaxA = 0`, **`magSpillPx = 0`**, top turquoise wrist-hub orb centers locked at **`(127.1, 34.0)` OPEN vs `(127.5, 34.6)` CLOSED** (`<= 0.6 px` delta, locked to `claw_socket_target_px [128, 34]` -> zero clamp jitter).
- **20-Case Adversarial JVM GL Suite (`RebornGfxPipelineSuite`, `--release 8` against v8 `RebornGfx.java` + all `41` WebPs extracted straight from `Grabatron_Reborn_v8.apk`):**
  - **`20 / 20 PASSED, 0 FAILED`** under hostile Pixel 10 Pro PowerVR + ANGLE constraints: **`T11`** `41/41` slots `300..340`; **`T15`** **`41/41`** real v8 APK WebPs pixel-exact (**`10,496 / 10,496`** exact RGBA pixels); **`T19`** **`28/28`** multi-frame cells including new v8 `ship6_solaris_sheet` + non-square `1024x512` `npc_dale_sheet` (**`7,168 / 7,168`** exact RGBA pixels, row `0` = top, `0px` bleed); **`T20`** `drawSpriteFrameClippedY` exact clip & blend/tint restore.

### 14.2 New v8 Talonator Gravity/AA VFX, Barrier Overload HUD & DEX Render Hygiene
- **Camera-Safe Guards (`RebornShipSystems.java` & `CampaignHud.java`):**
  - Talonator Gravity Well (`L4731-4801`): pulled orbiters (capped `4` tethers), locked-down AA helicopters/planes (capped `6` tethers), flak launch streaks (`4` slots, BOTH `flakStreakStart` & `flakStreakEnd`), and passive magnetic companion tethers (`L4439`) ALL enforce **`isNearCameraSafe(..., objPlayer)` (`<= 24` tiles)** before calling `ShipBridge.worldToScreen`!
  - `CampaignHud.paintWorldBarriers` (`L255-480`): enforces `<= 24`-tile guards on B1..B4 & B5, uses pre-allocated static final overload labels (`0` per-frame string concat), and clamps overload badges inside `[safeTop+46 .. displayHeight-safeBottom-70]` (`0px` HUD overlap).
- **Zero-Alloc, Blend Balance & Pool Ceilings (`dexdump -d classes2.dex`, `414,116 B`):**
  - **`0`** per-frame render heap allocations across ALL gameplay/HUD `paint*`/`draw*` methods (only 1 cache-miss Options-screen `StringBuilder` in `CampaignBridge.paintOptionsSaveStatus`).
  - **100% Even/Balanced Blend Modes:** `RebornBosses` (`setBlendMode=26`, `resetGraphicsState=8`), `RebornNpcWorld` (`setBlendMode=14`, `resetGraphicsState=6`), `ShipBridge` (`syncBlendMode=10`, `resetGraphicsState=6`), `RebornShipSystems` (`syncBlendMode=2`, `resetGraphicsState=3`), `CampaignHud` (`setBlendMode=0`, `resetGraphicsState=5`).
  - `RebornBosses.paintWorld` still invokes `RebornNpcWorld.paintWorldForeground` unconditionally at `@0005` strictly before `activeBossId == -1` (`@0008`); `ImageDecoder` strictly isolated to `Api28Decoder*` (`0` outer refs); `0` raw GL outside `RebornGfx`; worst-case combined v8 GL draw-list pools remain **`<= 23.0%`** (`< 50%` ceiling).
- **Zero Regressions on v6/v7 Top-Bar Cures & Seamless Tiles:** All `11 / 11` v6/v7 checks (`BatchGLRenderer`/`SimpleGLRenderer` `glClear(16384)` + black `onSurfaceCreated`, `Host` `Theme.None` purged + `setBackgroundDrawable(null)`, `RebornDisplayAudio` API 30+ `clearFlags(1024)` + `contrastEnforced(false)`, binary `resources.arsc` `style/Theme.Logo (v30)` verified via `aapt2`, `-2..-4px` overscan, `235/237` HD `res/raw/*` + `2/2` lossless `HDPV` tile overrides + `CompatGL` `0.5f` Patch D) **100% PASS**.

### 14.3 Full v8 Audio & SFX Forensic Audit
- Exhaustive scan across all `17` shipped Reborn/Bridge classes (`88 / 88` `SoundBank.sfxPlay` calls vs `GameSoundManager.sfxfiles[0..184]`): **`0` invalid/`-1` IDs, `0` `loop=true` leaks, `0` non-ASCII literals, `0` per-frame SFX spam**.
- New v8 SFX verified valid, non-looping & rate-limited: Talonator flak slingshot (`25` = `R.raw.rocketlauncher_01`, `0.45s` cadence), rocket hijack (`playSfxDebounced(60, 85)` `90ms` debounce), Barrier Overload hits (`60` / `132`, hard `450ms` per-barrier ICD), and `onMilitaryThreatDestroyed` (`0` spammy SFX, 16-slot UID dedup).

**FINAL PHASE 9 (v8) GFX & AUDIO VERDICT: `GO` (`0 P0-CRITICAL` | `0 P1-HIGH` | `0 P2-POLISH`).**


---

## 15. Phase 10 — Final Red-Team GFX & Audio Verification (`Grabatron_Reborn_v9.apk`)

**Target Artifact Audited:**
- Signed APK: `scratch\Grabatron_Reborn_v9.apk` (**`42,403,943 B` / `40.44 MiB`**, SHA-256 `fe6821843142cf282a6fced314d04398bd681a09d263e93b6b7358c5b7b29c12`)
- Shipped DEX: `classes.dex` (`1,194,548 B`), `classes2.dex` (`485,656 B`, `30` classes incl. `RebornOps`, disassembled via `dexdump -d`)
- Compiled Resources: `resources.arsc` verified via `aapt2 dump resources` (`build-tools\37.0.0`)
- Decompiled Tree: `scratch\verify_reborn_v9_jadx\sources\com\fgol\`
- Verdict (**GFX & Audio Gate**): **`GO` (`0 P0-CRITICAL` | `0 P1-HIGH` | `0 P2-POLISH`)**

### 15.1 Exact DEX Proof of v9 `CompatGL.drawSpriteQuad` Sub-Atlas `0.375f` Inset & 20-Case JVM GL Suite
- **`CompatGL.drawSpriteQuad` (`classes.dex` `@0fb492..@0fb4ec`, `dexdump -d`):**
  - `h < 16 || w < 16` (`@002b..@0031`) -> **`0.0f`** (small font glyphs / 8–12px icons untouched).
  - `pointSampling == true` (`@0033..@0039`) -> **`0.5f`** (`0x3f000000`) texel-center inset for 16px+ seamless tiles.
  - `pointSampling == false && compressedFormat == 0` (`@003a..@004e`) -> **`0.375f`** (`0x3ec00000`) ONLY when `u != 0 || v != 0 || w < origWidth || h < origHeight` (eliminates bilinear bleed on vanilla PNG/GIF sub-atlas sprites while leaving full-texture sprites untouched!).
  - `compressedFormat != 0` (`0x8058` `RebornGfx` WebPs & `0x8c02` PVR) -> skips `@003c -> @0058` (**`0.0f`** inset; zero side effects on `RebornGfx` sprites or `2x4`/`4x2` sheets).
- **APK Asset Integrity (`audit_v9_full.py`):** Exact **`41 / 41`** `assets/reborn/*.webp` (`1,765.3 KiB`, slots `300..340`, `comp=0` STORED, 4B aligned, SHA-256 parity with `packed/`, `bad_pot=0`, `0` missing/extra); **`235 / 237`** HD `res/raw/*` byte-identical + **`2 / 2`** lossless `HDPV` tile overrides (`environmenttile1_16b.gif`, `level1parallax_16b.gif`).
- **Upgraded 20-Case Adversarial JVM GL Suite (`RebornGfxPipelineSuite`, `--release 8` against v9 `RebornGfx.java` + all `41` WebPs extracted directly from `Grabatron_Reborn_v9.apk`):**
  - **`20 / 20 PASSED, 0 FAILED`** under hostile Pixel 10 Pro PowerVR + ANGLE constraints: **`T11`** `41/41` slots `300..340`; **`T15`** **`41/41`** real v9 APK WebPs pixel-exact (**`10,496 / 10,496`** exact RGBA pixels, `1,708` opaque rotated boss samples); **`T19`** **`28/28`** multi-frame sheet cells (**`7,168 / 7,168`** exact RGBA pixels); **`T17`** (`CompatGL-V9-Tile05AndSubAtlas0375Inset`) verified all 5 branches (`tile05=true`, `subAtlas0375=true`, `full0=true`, `reborn0x8058=true`, `small0=true`).

### 15.2 GL Blend Hygiene, Zero-Clutter Idle Flight, Clipped Text & HUD Overlap Audit
- **100% Unified Blend-Mode Hygiene (`dexdump -d classes2.dex`):**
  - **`0`** raw `fgolGraphics.setBlendMode` calls anywhere in `classes2.dex` outside `GfxBridge.syncBlendMode` & `GfxBridge.resetAnimSpriteState`!
  - All renderers routed cleanly through `GfxBridge.syncBlendMode` / `ShipBridge.syncBlendMode`: `RebornBosses` (`syncBlendMode=26`, `resetGraphicsState=8`), `RebornNpcWorld` (`syncBlendMode=14`, `resetGraphicsState=6`), `ShipBridge` (`syncBlendMode=4`, `resetGraphicsState=6`), `RebornShipSystems` (`syncBlendMode=2`, `resetGraphicsState=3`), `RebornUiPanel` (`syncBlendMode=14`), `CampaignHud` (`syncBlendMode=1`, `resetGraphicsState=5`).
  - **Proved `CampaignHud.drawWorldLightBeacon` (`L648-722`) Balanced:** `L648` enters `syncBlendMode(g, 1)`, draws additive beam/diamonds, and unconditionally invokes `RebornUiPanel.drawExpandingShockRing(..., true)` (`L671`, with `i30 >= 12` and non-zero alphas `0xCC`/`0x89` preventing any early return) which restores `GfxBridge.syncBlendMode(g, 0)` at `RebornUiPanel.java:798`; `drawArcadePanel` (`L701`) also enforces `syncBlendMode(g, 0)` at `L98`, and `paintWorldBarriers` calls `RebornGfx.resetGraphicsState(g)` at `L612`.
- **Zero Persistent Idle/Carry Flight Lines/Rings Across ALL 6 Ships:**
  - `RebornShipSystems.drawShipFlightSignature` (`L4468-4480`) contains **`0`** persistent lines, rings, passive tethers, or corner brackets across all 6 ships (Talonator passive tether completely purged; only brief triggered `fpMustaxPulseTimer` and `fpSiphonHaloTimer` impact/siphon pulses remain). `ShipBridge.paintCustomShipHull` / `paintCustomShipClaw` render only Solaris-0's WebP hull/claw/halo/flares and hit-triggered damage ripple.
- **Horizontal Clipped Text & Font Spacing (`GfxBridge`, `BitmapFont`, `ImageSequence`, `FrontEnd`):**
  - `BitmapFont.drawTextWithScale` (`L202`) wraps `drawText` in `GfxBridge.pushFontClipRect(cliprect)` / `finally { GfxBridge.popFontClipRect(); }` (stack depth `8`, intersected with `BaseScreen.visibleRect`, reset to `0` on `GfxBridge.onFrameBegin()`).
  - `ImageSequence.drawImageScaledClipped` (`L311-358`) mathematically verified across all 6 edge cases (unclipped, left-clipped, right-clipped, double-sided clipped, fully-outside L/R) -> exact source UV trim & zero stretch/distortion. `FrontEnd.fontSmall.iSpacing = 1` (non-HD) / `3` (HD) verified.
- **v9 HUD, Beacons, Active Op Pill & Pause Dossier Geometry (`0px` Overlap Proof):**
  - `drawWorldLightBeacon` (Stage 6B + `RebornOps` beacons) & `paintOpsHvtMarker` strictly enforce `<= 24`-tile camera/player guards before `TiledLevel.worldToScreenPos`.
  - **Active Op Pill (`CampaignHud.java:950-987`):** strictly gated on `!CommsDialogUI.isActive() && !RebornBosses.isBossActive()`, rendered with crisp `HUD_TEXT_WHITE` (`0xFFF4F9FF`) shadowed text; **`714x320` (`safe=34,16,8,14`):** `x=[208, 524]`, `y=[243, 257]` (`122px` clear of Module Pill, `84px` clear of left D-Pad); **`480x320`:** `x=[122, 357]`, `y=[257, 271]` (`55px` clear of Module Pill, `32px` clear of left D-Pad); **`1024x600`:** `x=[275, 749]` (`207px` clear).
  - **Pause Dossier (`L1248-1501`):** Side Card (`714x320`: `x=[460, 688]`, `18px` gap from Pause menu, `91px` clue headroom, stacked Active Op + Radio Dale + `SECRETS/RELICS/BP` + 6 clue pips + Solaris BP cleanly inside `y=284`); Compact Bars (`480x320`: `top=[3..45]`, `bot=[274..316]`, zero overflow).
- **Zero Per-Frame Allocations, GL Pool Headroom & v6/v7/v8 Anti-Regression:**
  - **`0`** per-frame steady-state render heap allocations in `classes2.dex` (only 1 change-gated `StringBuilder` in `CampaignBridge.paintOptionsSaveStatus`); `RebornBosses.paintWorld` still invokes `RebornNpcWorld.paintWorldForeground` at `@0005` before `activeBossId == -1` (`@0008`); `ImageDecoder` strictly isolated to `Api28Decoder*`.
  - **Worst-Case Peak v9 GL Pool Utilization (vs vanilla caps `2048/2048/1024/1024/1024`):** sprites **`35.1%`** (`719/2048`), lines **`25.5%`** (`522/2048`), tris **`23.4%`** (`240/1024`), rects **`14.1%`** (`144/1024`), blends **`10.0%`** (`102/1024`) — ALL well below the **`50%`** ceiling!
  - All **`5 / 5`** Android 16 top-bar cures (`resources.arsc` `style/Theme.Logo (v30)` verified via `aapt2` + GL clears + `Theme.None` purge + `RebornDisplayAudio` + `-2..-4px` overscan) **100% PASS**.

### 15.3 Full v9 Audio & SFX Forensic Audit
- Exhaustive scan across all **`18`** shipped Reborn/Bridge classes (including new `RebornOps.java`): **`96 / 96`** `SoundBank.sfxPlay` calls verified against `GameSoundManager.sfxfiles[0..184]` -> **`0` invalid/`-1` IDs, `0` `loop=true` leaks, `0` non-ASCII literals, `0` per-frame SFX spam**.
- All **`8 / 8`** new `RebornOps.java` SFX calls (`L953, L984, L1735, L1810, L1841, L1964, L2043, L2056`) play valid non-looping ID **`41`** (`R.raw.ship_levelup`, vol `90..100`) and are strictly one-shot state-transition / flag-gated (`!vipAboard`, vehicle kill, gate pass, `opsStepMask` bit set) — zero risk of per-frame audio stacking.

**FINAL PHASE 10 (v9) GFX & AUDIO VERDICT: `GO` (`0 P0-CRITICAL` | `0 P1-HIGH` | `0 P2-POLISH`).**
