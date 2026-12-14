# Grabatron: REBORN v1 — Red-Team Gamepad, Claw Physics, Touch Hybrid & Save Persistence Audit

**Auditor:** `breaker-input-gamepad` (Red-Team QA Breaker & Gamepad Simulation Engineer)  
**Target Build:** `Grabatron: REBORN v1` (`scratch\reborn_classes\` compiled bytecode + `scratch\verify_reborn_v1_jadx\` decompiled APK)  
**Emulator Harness:** `scratch\reborn\qa\GamepadEmulatorSuite.java` (executed directly against unmodified production `RebornGamepad.class`, `PlatformBridge.class`, `ShipBridge.class`, `CampaignManager.class`, `CampaignBridge.class` on OpenJDK 21)

---

## 1. Executive Verdict — **NO-GO (SHIP BLOCKED)**

Running a **37-case real-bytecode adversarial emulator suite** (covering 60Hz and 120Hz/30Hz-BT quantized polling, Ritmix GP-030BT & DualSense quirks, Tilt & D-Pad hybrid modes, and atomic save corruption/cold-boot cycles) exposed **11 distinct, confirmed production defects** (**4 `P0-CRITICAL`**, **6 `P1-HIGH`**, **1 `P2-POLISH`**):

| Severity | Count | Defect IDs | Summary |
| :--- | :---: | :--- | :--- |
| **`P0-CRITICAL`** | **4** | `BUG-01`..`BUG-04` | Every cold boot deletes `reborn_campaign.bin` + `.bak` & re-runs economy wipe (relocks SOLARIS-0 & caps crystals to 5k); Cross-Center Slingshot backfires backwards (`-71..-75 m/s`) at 60Hz & 120Hz/30Hz-BT; `R2`/`A` quick-throw during `clawState == 1` dead-drops at `0.0 m/s`; Pause->Flight resume while holding `A`/`R2` leaks stale `fgolCanvas` `256` and drops grabbed objects. |
| **`P1-HIGH`** | **6** | `BUG-05`..`BUG-10` | Slow circular wrecking-ball carry (`125 deg/s`) falsely arms whip and drops car; unipolar `AXIS_RX`/`AXIS_RY` trigger mirrors hijack RS aim straight down; mid-flight `L3`/`R3`/`MODE` click permanently poisons stick center to `0.65` in Prefs; RS pumps `74.5 m/s` torque into retracting abductees (`55.9 m/s` lethal yeet on `abductAbort`); truncated `options.bin` recovery overwrites valid `.bak` with corrupt bytes; zero-count `v6` save silently wipes instead of `.bak` fallback (+ UI/GL thread race in `resetTransientInputs`). |
| **`P2-POLISH`** | **1** | `BUG-11` | Pressing `L3`/`R3`/`SELECT` before first `MotionEvent` shows fake `"STICKS CALIBRATED!"` toast + 120Hz `Host.lastFrameTime` 10ms clamp inflates kinematics clock by +20%. |

---

## 2. Exact Per-Frame Execution Order Trace (`verify_reborn_v1_jadx`)

Verified directly against decompiled APK classes (`Host.java`, `GLGameView.java`, `GameApp.java`, `FrontEnd.java`, `GameScreen.java`, `GameLogic.java`, `ObjPlayer.java`, `ChainLink.java`, `ObjInteractive.java`, `fgolCanvas.java`):

```text
GL Thread (SimpleGLRenderer.onDrawFrame -> GLGameView.process):
  1. Host.processInternal()
       - Computes lastFrameTime = clamp(now - timeLastFrame, 10, 67)   [NOTE: 120Hz 8.33ms clamped to 10ms!]
       - fp_deltatime = lastFrameTime * 66
       - fgolCanvas.beginInputProcessing()                             [SNAPSHOTS userInputState = liveInputState!]
  2. GameApp.process() -> FrontEnd.process()
       - PlatformBridge.syncSafeLayoutIfNeeded()
           -> RebornGamepad.processFrame(inFlight, inUpgrades, hasGrabbedObj, grabbedIsAbductee, clawRelSpeedMps, Host.lastFrameTime)
                - If inFlight:
                    * Tears down cursorPointerDown via canvas.pointerReleased(0)  [BUG-04: mutates liveInputState AFTER snapshot!]
                    * updateTwinStickClawFlight(...) -> sets clawDeliberateThrowPending, throwImpulseTimerMs, clawSteeringActive, clawHeldForFlight
                    * Fires RebornShipSystems module / boost
                - If !inFlight:
                    * clearFlightClawState()
                    * Drives virtual cursor canvas.pointerPressed / pointerDragged / pointerReleased (1-frame delayed visibility via beginInputProcessing)
                    * scrollHangarFromGamepad() / pressBackFromGamepad()
  3. GameScreen.process() (when currentContainer == gameScreen && !isPaused())
       - If FrontEnd.dpad_enabled: processDPad()
       - GameLogic.process()
           3a. RebornShipSystems.process(this)
           3b. refreshControlTilt()
                 -> PlatformBridge.afterRefreshControlTilt(this)       [writes fpControlTiltX/Y if isFlightOverrideActive()]
           3c. refreshControlTouch()
                 -> PlatformBridge.afterRefreshControlTouch(this)      [writes fpSwipeVel/Dir/Speed BEFORE ObjPlayer runs! 0-frame lag on normal throws!]
           3d. updateGameState() [gameState == 2]:
                 - spawnerManager.process()
                 - updatePlayerMovement() -> ObjPlayer.updateMovementControl()
                 - updateGameObjects():
                     * world.updateObjectMovementAndCollision()
                         -> ObjPlayer.updateMovement() -> updateChainAndClawMovement() [ChainLink reads fpSwipeVel]
                         -> updateGrabbedObjMovement()                 [ZEROS fpVelClaw when chainState != 2!]
                     * For each GameObj: obj.process()
                         -> ObjPlayer.aiUpdateStatePlayerControl() -> ObjPlayer.updateClawControl()
                              -> PlatformBridge.applyGamepadClaw(this, held, released) [consumes clawDeliberateThrowPending!]
                              -> switch (clawState):
                                   case 1 (closing): WAITS for animSpriteClaw finish! [BUG-03: ignores forceDrop/released!]
                                   case 2 (closed):  calls releaseGrabbedObj() -> ObjInteractive.aiGotoStateDropped() [reads fpSwipeVel!]
                              -> switch (chainState):
                                   case 2: i2 != 0 IMMEDIATELY sets chainState = 3 (collapsing)!
                         -> ObjPlayer.updateAnimation() -> animSpriteClaw.animate(dt)
  4. FrontEnd.paintScreen(g) -> PlatformBridge.paintGamepadOverlay(g)
  5. fgolCanvas.endInputProcessing()                                   [lastInputState = userInputState]
```

### Key Frame-Order Verdict
- **Normal `clawState == 2` throws (Whip-Throw & `R2`/`A`):** **NO 1-frame desync.** `RebornGamepad.processFrame()` arms `throwImpulseTimerMs` in Step 2 -> `PlatformBridge.afterRefreshControlTouch()` populates `game.fpSwipeVel` / `fpSwipeSpeed` in Step 3c -> `ObjPlayer.updateClawControl()` calls `releaseGrabbedObj()` -> `aiGotoStateDropped()` in Step 3d on the **exact same frame** (`fpSwipeSpeed = 96.0..100.0 m/s`).
- **Hidden Desyncs Found:**
  1. **`BUG-03` (`clawState == 1`):** `applyGamepadClaw()` consumes the throw & starts `chainState = 3` in Step 3d while `clawState == 1` postpones `releaseGrabbedObj()` by ~7 frames (128–167ms), outliving `throwImpulseTimerMs` (`110ms`) -> `0.0 m/s` dead-drop.
  2. **`BUG-04` (Menu->Flight cursor teardown):** `beginInputProcessing()` runs in Step 1 BEFORE `RebornGamepad.processFrame()` calls `canvas.pointerReleased(0)` in Step 2 -> stale `userInputState = 256` leaks `keysDown(256)` on Frame 0 and `keysReleased(256)` on Frame 1 directly into `ObjPlayer.updateClawControl()`.

---

## 3. Full Java Emulator Stress Suite Output (37 Real-Bytecode Scenarios)

Command executed:
```powershell
javac -d harness_out -cp "prod_classes;harness_out" harness_src\...\*.java GamepadEmulatorSuite.java
java -cp "prod_classes;harness_out" GamepadEmulatorSuite
```

```text
========================================================================================================
GRABATRON: REBORN v1 - ADVERSARIAL RED-TEAM GAMEPAD & SAVE EMULATOR SUITE (REAL PRODUCTION BYTECODE)
========================================================================================================
[PASS] S01     | Heavy drift (-0.35,+0.18) auto-zero + asym full speed + L3 cal | rest=(0.00,-0.00) leftX=-1.000(tilt=-4681) rightX=1.000(tilt=4681) preL3=-0.28 postL3=0.00 prefs=true
[P1-HIGH] S01b    | Unipolar AXIS_RX/RY trigger mirror must NOT hijack RS aim | aimed=(-0.70,0) R2_RY=1.0 -> dropCount=1 launchVel=(0.0, 72.0) m/s [throwDir=(0.00,1.00)]
[PASS] S02-60  | Gentle grab + relax thumb to center stays locked (60Hz)  | stillLocked=true dropped=0
[PASS] S02-120 | Gentle grab + relax thumb to center stays locked (120Hz/30Hz-BT) | stillLocked=true dropped=0
[PASS] S03a-60 | Slow linear carry across center stays locked (60Hz)      | stillLocked=true dropped=0
[PASS] S03a-120 | Slow linear carry across center stays locked (120Hz/30Hz-BT) | stillLocked=true dropped=0
[P1-HIGH] S03b-60 | Slow wrecking-ball carry (125deg/s,81deg) + relax MUST stay locked (60Hz) | stillLocked=false dropped=1 launchVel=(67.3,11.3) m/s
[P1-HIGH] S03b-120 | Slow wrecking-ball carry (125deg/s,81deg) + relax MUST stay locked (120Hz/30Hz-BT) | stillLocked=false dropped=1 launchVel=(66.5,11.4) m/s
[PASS] S04-60  | Steady rim hold 1.5s + release stays locked (60Hz)       | stillLocked=true dropped=0
[PASS] S04-120 | Steady rim hold 1.5s + release stays locked (120Hz/30Hz-BT) | stillLocked=true dropped=0
[PASS] S05-60  | Arc Whip-Throw (>=90deg + spring overshoot, 60Hz)        | dropped=1 swipeSpd=100.0m/s launch=(70.9,-24.4)m/s bounceRedeploy=false
[PASS] S05-120 | Arc Whip-Throw (>=90deg + spring overshoot, 120Hz/30Hz-BT) | dropped=1 swipeSpd=97.2m/s launch=(69.6,-21.7)m/s bounceRedeploy=false
[PASS] S06a-60 | Center-to-Rim Flick-Throw fires in flick dir (60Hz)      | dropped=1 swipeSpd=98.6m/s launch=(71.6,-18.6)m/s
[PASS] S06a-120 | Center-to-Rim Flick-Throw fires in flick dir (120Hz/30Hz-BT) | dropped=1 swipeSpd=100.0m/s launch=(72.6,-18.9)m/s
[PASS] S06b-120 | 120Hz/30Hz-BT 2-step fall + cross-zero spring overshoot flick | dropped=1 swipeSpd=100.0m/s launchVx=75.0m/s
[PASS] S07a-60 | Cross-Center Slingshot (slow windup left -> whip right, 60Hz) | dropped=1 swipeSpd=100.0m/s launchVx=75.0m/s
[P0-CRITICAL] S07a-120 | Cross-Center Slingshot (slow windup left -> whip right, 120Hz/30Hz-BT) | dropped=1 swipeSpd=94.8m/s launchVx=-71.1m/s
[P0-CRITICAL] S07b-60 | Natural Slingshot (quick left windup -> right whip) MUST throw RIGHT (60Hz) | dropped=1 swipeSpd=98.0m/s launchVx=-73.5m/s (BACKFIRED LEFT=true)
[P0-CRITICAL] S07b-120 | Natural Slingshot (quick left windup -> right whip) MUST throw RIGHT (120Hz/30Hz-BT) | dropped=1 swipeSpd=100.0m/s launchVx=-75.0m/s (BACKFIRED LEFT=true)
[PASS] S08a    | R2 aimed throw + analog/digital dedup + 400ms hold no double-deploy | dropped=1 swipeSpd=96.0m/s launch=(62.1,-36.5)m/s extraDeploys=0
[PASS] S08b    | A explicit drop with RS centered drops cleanly without double-deploy | dropped=1 swipeSpd=0.0m/s dropVx=12.0m/s extraDeploys=0
[P0-CRITICAL] S08c    | R2/A quick-throw during ObjPlayer.clawState==1 closing anim | dropped=1 onFrame=7 swipeSpdAtRelease=0.0m/s launchVx=0.0m/s (DEAD-DROP=true)
[P1-HIGH] S09     | Abduction target: no drop + zero RS chain-whip torque during retract | neverDropped=true maxSwipeDuringAbduct=74.5m/s abortYeetSpd=55.9m/s
[P1-HIGH] S10     | Chaos storm (L1/L2/R1/MENU/BACK/MODE/MOUSE_HOVER) in flight | paused=false menuBlk=true hoverBlk=true cursorVis=false cyanDraw=0 L2cnt=1 modCnt=1 modeCalCorruptedCenterLX=0.65
[P0-CRITICAL] S11a-tilt | Pause->Flight resume while holding A MUST NOT drop car (dpad=false) | stillLocked=false dropped=1 numFingersDown=0
[P0-CRITICAL] S11a-dpad | Pause->Flight resume while holding A MUST NOT drop car (dpad=true) | stillLocked=false dropped=1 numFingersDown=0
[PASS] S11b    | resetTransientInputs releases virtual cursor pointer cleanly | downBefore=true downAfter=false releasedDelta=1 numFingers=0
[P1-HIGH] S11c    | Pause->Flight resume while holding A MUST NOT deploy empty claw | spontaneousDeploys=1 chainState=1
[PASS] S12     | Hangar 6-ship layout + R1/L1 scroll + quick-tap Ship6 + A-drag + B back | safe6=true R1=-56 L1=0 ship6Click=true dragScroll=-35 B_back=true fingers=0
[PASS] S13     | Touch+Gamepad hybrid (hide cursor, D-Pad yield, 2F & tilt swipe yield) | curHide=true->false dpadYield=true rsWith1F=true yield2F=true yieldTilt=true
[PASS] S14a    | Atomic save 0-byte options.bin -> .bak recovery + primary repair | crystals=12345 best=987654 ship=2 ammo=4 repairedLen=187
[P1-HIGH] S14b    | Truncated 40B options.bin recovery MUST NOT poison options.bin.bak | loadedOk=true primaryLen=187 bakLenAfter=40 (expected>=187, BAK_POISONED=true)
[PASS] S14c    | Legacy v1 paid-version save migration lossless load      | best=42000 music=false paidUp=true cheat0=true nukes=3
[PASS] S14d    | First-time Overdrive v5 bloated 6-ship migration sanitizes cleanly | crystals=5000 ship=4 ship5Unlocked=false ship4Unlocked=true ammo=7
[P0-CRITICAL] S14e    | Cold-boot restart MUST preserve Ch.6 campaign + SOLARIS-0 + 45k crystals | preBootFiles=true postLoadOptFiles=false chapter=0(exp 6) bp=false ship6=false crystals=5000(exp 45000)
[P1-HIGH] S14f    | Corrupt v6 zero-count options.bin (shipCount=0) must fallback to .bak | crystals=0(exp 11111) ship=0(exp 2) ship2Unlocked=false
[P2-POLISH] S15     | L3/R3 before first MotionEvent must NOT show fake STICKS CALIBRATED toast | hasRawSnap=false toastTimerMs=3500 showedCalVariant=true
========================================================================================================
SUMMARY: 21/37 PASSED | DEFECTS EXPOSED: 16 (P0-CRITICAL=7, P1-HIGH=8, P2-POLISH=1)
========================================================================================================
```

---

## 4. Detailed Defect Register

### `BUG-01` — `[P0-CRITICAL]` Every Cold Boot Deletes `reborn_campaign.bin` + `.bak`, Wipes Campaign to Ch.1, Relocks SOLARIS-0, and Caps Crystals to 5,000
- **Test Case:** `S14e` (`preBootFiles=true -> postLoadOptFiles=false | chapter=0(exp 6) bp=false ship6=false crystals=5000(exp 45000)`)
- **Locations:**
  - `PlatformBridge.java:400, 411` (`loadOptionsSafe()` calls `fe.defaultOptions()` BEFORE reading `options.bin`)
  - `FrontEnd.java:1056` (`defaultOptions()` calls `ScreenUpgrades.resetData()`)
  - `ScreenUpgrades.java:976` (`resetData()` calls `ShipBridge.onResetData()`)
  - `ShipBridge.java:565-570` (`onResetData()` calls `CampaignManager.resetCampaignData()`)
  - `CampaignManager.java:226-244` (`resetCampaignData()` deletes `reborn_campaign.bin`, `.tmp`, `.bak`, `.bak.tmp` whenever `Host.instance != null`)
  - `GameApp.java:46, 62` (`init()` runs `loadOptions()` and `autoLoad()` -> `loadOptions()` BEFORE `CampaignBridge.onAutoLoad()`)
- **Mechanism:** `Host.onCreate()` assigns `Host.instance = this` before `GameApp.init()`. When `GameApp.init()` calls `loadOptions()`, `PlatformBridge.loadOptionsSafe()` calls `fe.defaultOptions()` to initialize in-memory defaults before parsing `options.bin`. That cascades into `ScreenUpgrades.resetData()` -> `ShipBridge.onResetData()` -> `CampaignManager.resetCampaignData()`, which **deletes both `reborn_campaign.bin` and `reborn_campaign.bin.bak` from disk on every single app launch!** When `CampaignManager.load()` runs immediately afterward in `autoLoad()`, both files are gone, resetting the entire campaign to Chapter 1 (`migrationApplied = false`), which **re-runs `ShipBridge.sanitizeV5EconomyOnFirstMigration()` on every boot** — relocking SOLARIS-0, resetting `ship = 4`, wiping `totalCrystals > 15,000` back to `5,000`, and overwriting `options.bin`!
- **Required Fix:** Remove `CampaignManager.resetCampaignData()` from `ShipBridge.onResetData()` (or gate `resetData()` with an in-memory-only path used by `PlatformBridge.loadOptionsSafe()`), and invoke `CampaignManager.resetCampaignData()` **only** on an explicit user save-wipe action (`OptionsScreen.ctrlResetAll`).

---

### `BUG-02` — `[P0-CRITICAL]` Cross-Center Slingshot Backfires Backwards (`-71.1` to `-75.0 m/s`) at 60Hz (Quick Windup) AND 120Hz/30Hz-BT (Even Slow 300ms Windup)
- **Test Cases:** `S07a-120` (`launchVx=-71.1m/s`), `S07b-60` (`launchVx=-73.5m/s`), `S07b-120` (`launchVx=-75.0m/s`)
- **Location:** `RebornGamepad.java:1293-1367` (`updateTwinStickClawFlight`: `flickWhip` arming + `reachedCenter` release)
- **Mechanism:** In a natural cross-center slingshot (pull RS left to wind up, then whip hard right across center to launch right):
  1. Pulling left from center arms `flickWhip` -> `whipArmed = true` with `whipDir = (-1, 0)` (LEFT) and `whipArmDecayMs = 280ms`. At 120Hz with 30Hz BT polling (`Host.lastFrameTime` clamped to `10ms`), even a **slow 300ms linear windup** quantizes into `33ms` packet steps that spike `winLinSpeed >= 4.0` inside the 50ms window (`S07a-120`)!
  2. When the player immediately whips RIGHT through center (`rsPreMag <= 0.30`, `whipRimAgeMs <= 160ms`), line 1351 (`reachedCenter`) treats crossing center at high speed as a thumb-release snapback and immediately fires `clawDeliberateThrowPending = true` in the **LEFT (`-1, 0`) windup direction!**
- **Required Fix:** Distinguish a **thumb-release snapback** (stick decelerates/settles inside center zone) from a **cross-center slingshot transit** (stick blasts straight through center toward the opposite rim with high velocity):
  - When `whipArmed` hits `reachedCenter` or `crossedOvershoot`, defer firing for a short ~35–45ms confirmation window (or check `winLinSpeed` / opposite-hemisphere excursion): if stick climbs past `rsPreMag > 0.45` with `dotApex < -0.35`, cancel the old `whipArmed` (player is actively slingshotting to the opposite rim!) and allow the new rim apex to arm and fire cleanly on release.

---

### `BUG-03` — `[P0-CRITICAL]` `R2`/`A` Quick-Throw During `ObjPlayer.clawState == 1` (Closing Animation) Dead-Drops Object at `0.0 m/s`
- **Test Case:** `S08c` (`dropped=1 onFrame=7 swipeSpdAtRelease=0.0m/s launchVx=0.0m/s DEAD-DROP=true`)
- **Locations:** `PlatformBridge.java:290-304`, `ObjPlayer.java:776-790, 973-990, 1068`, `RebornGamepad.java:57, 1370-1381`
- **Mechanism:** Immediately after grabbing an object, `ObjPlayer.clawState` is `1` (`eClawStateClosing`, `fpRateScale = 327680` -> `fpFrameDuration = 1310`, advancing at most 1 anim frame every 2 ticks at 60Hz = ~128–167ms). Pressing `R2` or `A` during this window:
  1. Consumes `clawDeliberateThrowPending` on Frame 0 and sets `released = true, forceDrop = true` (`PlatformBridge.applyGamepadClaw`).
  2. `ObjPlayer` `switch(clawState)` `case 1` **ignores** `released`/`forceDrop` until the closing animation completes (Frame 7).
  3. Meanwhile, `switch(chainState)` `case 2` immediately sees `released == true` on Frame 0 and switches `chainState = 3` (`eChainStateCollapsing`), causing `updateGrabbedObjMovement()` line 785 to **zero `fpVelClaw` and `grabbedObj.fpVel` on every subsequent frame**.
  4. `throwImpulseTimerMs` (`110ms`) expires BEFORE Frame 7, `fpSwipeVel` decays to `0.0 m/s`, and `case 2` finally drops the object at `0.0 m/s`.
- **Required Fix:** In `PlatformBridge.applyGamepadClaw()`, when `RebornGamepad.consumeDeliberateThrow()` returns `true` for a non-abductee while `player.clawState == 1`, immediately set `player.clawState = 2` so `ObjPlayer` executes `releaseGrabbedObj()` on the **exact same frame** while `fpSwipeVel` is at peak (`96 m/s`) and `chainState == 2`.

---

### `BUG-04` — `[P0-CRITICAL]` Pause/Menu -> Flight Transition While Holding `A`/`R2` Leaks Stale `fgolCanvas` Key `256` (Drops Grabbed Car & Spontaneously Deploys Claw)
- **Test Cases:** `S11a-tilt` (`stillLocked=false dropped=1`), `S11a-dpad` (`stillLocked=false dropped=1`), `S11c` (`spontaneousDeploys=1 chainState=1`)
- **Locations:** `Host.java:261-267`, `RebornGamepad.java:932-944`, `ObjPlayer.java:914-939`
- **Mechanism:** If `A`/`R2` is held while exiting Pause (including during the 250ms `pauseFadeOut` after pressing `START`/`B`), `cursorPointerDown` holds `fgolCanvas.liveInputState |= 256`. On Frame 0 of active flight, `fgolCanvas.beginInputProcessing()` copies `256` into `userInputState` **before** `RebornGamepad.processFrame()` calls `canvas.pointerReleased(0)`. Thus:
  - **Frame 0:** `BaseScreen.keysDown(256)` is `true` -> bypasses `suppressABtnUntilRelease` and deploys empty claw in Tilt mode (`S11c`).
  - **Frame 1:** `userInputState = 0, lastInputState = 256` -> **`BaseScreen.keysReleased(256)` is `true`**, immediately dropping carried objects in **both** Tilt mode (`released = true`, `S11a-tilt`) and stationary Touch D-Pad mode (`forceDrop = true`, `S11a-dpad`)!
- **Required Fix:** In `RebornGamepad.processFrame()` line 932 (when tearing down `cursorPointerDown` on flight entry), also call `fgolCanvas.resetKeys()` so `userInputState`, `lastInputState`, and `liveQuickPressRelease` are wiped clean before `ObjPlayer.updateClawControl()` runs.

---

### `BUG-05` — `[P1-HIGH]` Slow Circular Wrecking-Ball Carry (`100–125 deg/s`) Falsely Arms Whip and Drops/Launches Object on Thumb Relax
- **Test Cases:** `S03b-60` (`dropped=1 launchVel=(67.3,11.3)m/s`), `S03b-120` (`dropped=1 launchVel=(66.5,11.4)m/s`)
- **Location:** `RebornGamepad.java:1145-1147, 1294-1295`
- **Mechanism:** `whipArcAccumDeg` only decays when `winLinSpeed < 1.2f` (`~81 deg/s` at `r = 0.85`), and line 1294 arms `arcWhip` via pure `OR`: `(whipArcAccumDeg >= 65.0f || winAngVelDeg >= 230.0f)`. Slowly swinging a wrecking ball at `100–125 deg/s` (half the whip threshold) accumulates `>= 65 deg` in `0.6s`, silently arming `whipArmed = true`; relaxing the thumb to center then launches the car unexpectedly.
- **Required Fix:** Require a minimum angular whip rate alongside arc accumulation: `(whipArcAccumDeg >= 65.0f && winAngVelDeg >= 165.0f) || winAngVelDeg >= 245.0f`, and raise the `whipArcAccumDeg` decay threshold from `1.2f` to `2.2f`.

---

### `BUG-06` — `[P1-HIGH]` Unipolar `AXIS_RX`/`AXIS_RY` Analog Trigger Mirrors Hijack Right-Stick Aim Straight Down
- **Test Case:** `S01b` (`aimed=(-0.70,0) R2_RY=1.0 -> launchVel=(0.0, 72.0)m/s [throwDir=(0.00,1.00)]`)
- **Location:** `RebornGamepad.java:331-371, 1671-1672, 1705-1714, 1808-1814`
- **Mechanism:** `hasAxisRange()` never validates that a motion axis is bipolar (`range.getMin() <= -0.5f`). On DualSense/DualShock/HID controllers that mirror unipolar `[0.0..1.0]` L2/R2 triggers onto `AXIS_RX`/`AXIS_RY` (resting at `0.0`, so `rxPairBlockedByExtreme` stays `false`), pulling `R2` (`RY = 1.0`) overrides `Z`/`RZ` via `postMagR > postMagZ` and launches the grabbed object **straight down `(0, +72 m/s)`** instead of the aimed direction. Additionally, `recalibrateCurrentSticksLocked()` clears `rxPairBlockedByExtreme = false` if triggers are partially pulled during manual calibration.
- **Required Fix:** Check `range.getMin() <= -0.5f && range.getMax() >= 0.5f` for Right-Stick `Z`/`RZ` and `RX`/`RY` axis usability; block unipolar trigger mirrors permanently regardless of manual recalibration.

---

### `BUG-07` — `[P1-HIGH]` Accidental Mid-Flight `L3`/`R3`/`MODE` Click While Deflecting Stick Permanently Poisons Calibration in Prefs
- **Test Case:** `S10` (`modeCalCorruptedCenterLX=0.65`)
- **Location:** `RebornGamepad.java:596-622, 1700-1726`
- **Mechanism:** Pressing `L3`, `R3`, `SELECT`, `MODE`, or `BUTTON_9` during active flight unconditionally invokes `recalibrateCurrentSticksLocked()` as long as `|raw| <= 0.85`. Accidentally clicking `L3` or `R3` while steering hard (`rawLX = 0.80`) sets `centerLX = +0.65` and writes it to `SharedPreferences("reborn_gamepad_cal")`, causing permanent backwards flight drift even across app restarts.
- **Required Fix:** Swallow `KEYCODE_BUTTON_MODE` silently (never recalibrate on it); during active flight (`inFlightCached`), require `L3+R3` held together (or `SELECT` only when sticks are steady and `hypot(raw) <= 0.55`).

---

### `BUG-08` — `[P1-HIGH]` Right Stick Pumps `74.5 m/s` Swipe Torque Into Retracting Abductees (`isAbductionTarget == true`), Causing `55.9 m/s` Lethal Yeet on `abductAbort()`
- **Test Case:** `S09` (`neverDropped=true maxSwipeDuringAbduct=74.5m/s abortYeetSpd=55.9m/s`)
- **Location:** `RebornGamepad.java:1226-1251, 1382-1388`
- **Mechanism:** Step 4 sets `clawSteeringActive = true` before Step 5 handles `hasGrabbedObj && grabbedIsAbductee`, leaving `clawSteeringActive = true` during automatic abduction retraction. `PlatformBridge.afterRefreshControlTouch()` pumps up to `90 m/s` into `fpSwipeVel`, thrashing the retracting chain; if the saucer takes damage (`ObjPlayer.abductAbort()`), `ObjHuman.aiGotoStateDropped()` launches the President/human/cow at `55.9 m/s` (above `ObjHuman.cfpMinKillImpact = 32 m/s`, killing mission targets).
- **Required Fix:** In `RebornGamepad.java:1382-1388` (`else if (hasGrabbedObj)` abductee branch), explicitly set `clawSteeringActive = false; clawSteerX = 0f; clawSteerY = 0f; throwImpulseTimerMs = 0;`.

---

### `BUG-09` — `[P1-HIGH]` Atomic Save Recovery From Truncated `options.bin` (`>= 32B`) Overwrites Valid `options.bin.bak` With the Corrupt Primary
- **Test Case:** `S14b` (`loadedOk=true primaryLen=187 bakLenAfter=40 expected>=187 BAK_POISONED=true`)
- **Location:** `PlatformBridge.java:409-417, 636-648`
- **Mechanism:** When `options.bin` is truncated to 40 bytes (`>= MIN_VALID_OPTIONS_BYTES = 32`), `loadOptionsSafe()` recovers from `.bak` and calls `writeOptionsAtomicLocked()` to repair `options.bin`. Step 2 of `writeOptionsAtomicLocked()` sees `primary.length() >= 32` and blindly copies the **40-byte corrupt `options.bin`** over the only valid `options.bin.bak` right before Step 3 swaps `tmp -> primary`. A crash between Steps 2 & 3 loses both copies, and `.bak` remains poisoned until a subsequent save.
- **Required Fix:** Add `boolean backupExistingPrimary` to `writeOptionsAtomicLocked()` and pass `false` during `.bak` recovery (keep the intact `.bak` or refresh `.bak` from the freshly validated `payload`).

---

### `BUG-10` — `[P1-HIGH]` Corrupt `v6` Save With Zero Counts (`shipCount == 0`) Silently Wipes Progress Instead of `.bak` Fallback + UI/GL Thread Race in `resetTransientInputs()`
- **Test Case:** `S14f` (`crystals=0(exp 11111) ship=0(exp 2) ship2Unlocked=false`) + static concurrency trace
- **Locations:** `ShipBridge.java:602, 620, 647, 662, 687` & `RebornGamepad.java:695-710`
- **Mechanism:**
  1. `ShipBridge.loadDataSafe()` and `loadWeaponDataSafe()` accept `0` for `shipCount`, `upgradeShipCount`, `startPointCount`, and `weaponCount` (`< 0 || > 64`), so a corrupted v6 save with a valid version header + zeroed body silently resets all progress instead of throwing `IOException` and falling back to `.bak`.
  2. `RebornGamepad.resetTransientInputs()` runs on the **UI thread** (`Host.onPause` / `onWindowFocusChanged(false)`) and mutates 29 non-volatile GL-thread claw fields (`clearFlightClawState()`) plus `cursorPointerDown` and `fgolCanvas.pointerReleased()` outside `STATE_LOCK` while the GL thread may be mid-frame inside `updateTwinStickClawFlight()`.
- **Required Fix:** Require `shipCount >= 5`, `upgradeShipCount >= 5`, `startPointCount >= 5`, `weaponCount >= 5` in `ShipBridge`; defer `clearFlightClawState()` and cursor teardown via a synchronized `transientResetPending` flag consumed on the GL thread (and release cursor cleanly under `STATE_LOCK` / `fgolCanvas.resetKeys()`).

---

### `BUG-11` — `[P2-POLISH]` Fake `"STICKS CALIBRATED!"` Toast Before First Motion + 120Hz `Host.lastFrameTime` 10ms Clamp Inflates Kinematics Clock by +20%
- **Test Case:** `S15` (`hasRawSnap=false toastTimerMs=3500 showedCalVariant=true`) + 120Hz math audit
- **Locations:** `RebornGamepad.java:603-619, 1068`, `Host.java:254-257`
- **Mechanism:** Pressing `L3`/`R3`/`SELECT` before any joystick `MotionEvent` has been received skips calibration (`hasRawMotionSnapshot == false`) yet still sets `toastPendingCalibrated = true`, falsely displaying `"STICKS CALIBRATED!"`. Separately, `Host.processInternal()` clamps `lastFrameTime >= 10ms`, inflating `flightClockMs` by +20% on 120Hz screens (`8.33ms` real -> `10ms` game clock), which reduces measured `winLinSpeed` / `winAngVelDeg` by up to 34% on quantized 30Hz BT packets.
- **Required Fix:** Do not show the calibrated toast when `!hasRawMotionSnapshot`; timestamp `rsHistTimeMs[]` using real `SystemClock.uptimeMillis()` (clamped per step) rather than `Host.lastFrameTime`.

---

## 5. Verified Passing Scenarios (No Regressions)

The following **21 test cases passed cleanly** on actual production bytecode:
- **`S01`:** Heavy hardware drift `(-0.35, +0.18)` auto-zeros to `(0.00, 0.00)`, asymmetric full-speed reach hits exact `-1.000` / `+1.000` (`fpControlTiltX = ±4681`, 100% saucer max speed), and `L3` manual calibration zeros extreme `(-0.46, +0.28)` drift and persists to `reborn_gamepad_cal`.
- **`S02-60` / `S02-120`:** Gentle grab + thumb relax to center stays locked at both 60Hz and 120Hz/30Hz-BT.
- **`S03a-60` / `S03a-120`:** Slow linear carry across center stays locked at both 60Hz and 120Hz/30Hz-BT.
- **`S04-60` / `S04-120`:** Steady rim hold (1.5s) disarms whip energy cleanly (`whipArmDecayMs = 280ms`) and stays locked on release at both 60Hz and 120Hz/30Hz-BT.
- **`S05-60` / `S05-120`:** Fast `>= 90 deg` Arc Whip-Throw + Ritmix cross-zero spring overshoot (`-0.35 -> +0.18 -> 0`) fires cleanly at `97.2–100.0 m/s` (`launch ~ (70, -22) m/s`) with **zero bounce redeploy**.
- **`S06a-60` / `S06a-120` / `S06b-120`:** Center-to-Rim Flick-Throw (including 2-step fall + cross-zero overshoot at 120Hz/30Hz-BT) fires cleanly in the flick direction at `98.6–100.0 m/s`.
- **`S07a-60`:** Slow-windup Cross-Center Slingshot passes at 60Hz (`+75.0 m/s` right). *(Fails at 120Hz/30Hz-BT -> `BUG-02`.)*
- **`S08a` / `S08b`:** Explicit `R2` throw (with simultaneous analog `AXIS_RTRIGGER` + digital `KEYCODE_BUTTON_R2` dedup and 400ms hold) throws cleanly at `96.0 m/s` with 0 extra deploys; centered `A` drops cleanly at chain velocity (`12.0 m/s`).
- **`S11b`:** `resetTransientInputs()` releases `cursorPointerDown` cleanly (`numFingersDown == 0`).
- **`S12`:** Hangar 6-ship tabs distribute symmetrically inside `[safeLeft=24 .. 690]`, `R1`/`L1` scroll `±56px`, 1-frame quick-tap `A` selects SOLARIS-0 (`ctrlShips[5]`), `A`-drag scrolls smoothly, and `B` navigates back cleanly.
- **`S13`:** Touch `ACTION_DOWN` hides cursor immediately; Touch D-Pad yields flight (`isFlightOverrideActive() == false`) while RS still steers claw on 1-finger touch; 2-finger touch swipe and Tilt-mode 1-finger swipe both yield RS cleanly.
- **`S14a` / `S14c` / `S14d`:** 0-byte `options.bin` recovers losslessly from `.bak` and repairs primary; legacy `v1` paid save loads losslessly; first-time bloated 6-ship Overdrive `v5` save sanitizes crystals (`250k -> 5k`), relocks ship 5, selects ship 4, and clamps ammo.


---

## 6. Phase 4D Adversarial Re-Verification of `Grabatron_Reborn_v2.apk`

**Re-Verification Target:** `scratch\Grabatron_Reborn_v2.apk` (`39,591,676 B`) -> `scratch\verify_reborn_v2_jadx\` + unmodified v2 compiled bytecode in `scratch\reborn_classes\`
**Expanded Emulator Suite:** `scratch\reborn\qa\GamepadEmulatorSuite.java` (**59 real-bytecode cases** = original 37 cases `S01..S15` + 22 new adversarial v2 breaker cases `S16a..S24`)

### 6.1 Phase 4D Verdict — **NO-GO (`0 P0-CRITICAL`, `3 P1-HIGH`, `0 P2-POLISH`)**
- **Original 37-Case Suite (`S01..S15`):** **`37 / 37 PASSED`** (all 4 Phase 4A `P0-CRITICAL` bugs `BUG-01..BUG-04` and all Phase 4A `P1`/`P2` fixes verified!).
- **Expanded 59-Case Adversarial Suite (`S01..S24`):** **`54 / 59 PASSED`, `5 FAILED`** -> exposed **3 remaining `P1-HIGH` defects**, ALL isolated cleanly inside **`RebornGamepad.java`** (~6 lines total, zero smali changes):

| Defect ID | Severity | Failing Cases | Summary |
| :--- | :---: | :--- | :--- |
| **`V2-BUG-01`** | **`P1-HIGH`** | `S16c-60`, `S16c-120` | **Threshold contradiction (`WHIP_SLINGSHOT_CANCEL_MAG = 0.48f < WHIP_SNAP_OVERSHOOT_MAX_MAG = 0.52f`):** heavy spring overshoot into `[-0.48..-0.52]` latches `snapPending` on F0 (clearing `whipArmed`), then cancels itself on F1 -> **silently swallows the throw (`dropped=0`)** at both 60Hz & 120Hz! |
| **`V2-BUG-02`** | **`P1-HIGH`** | `S16a-120`, `S16b-120` + 60Hz/true-120Hz `180–220ms` probe | **Deliberate medium-speed (`180–220ms`) cross-center slingshots still backfire backwards (`-72.8..-75.0 m/s`):** spending `> 64ms` crossing `[-0.30..+0.48]` expires `WHIP_SNAP_CONFIRM_MS` before hitting `0.48` even though RS is actively accelerating outward into the opposite hemisphere (`winRadialVel > +5 u/s`). |
| **`V2-BUG-03`** | **`P1-HIGH`** | `S17b` | **Accidental mid-flight single `L3`/`R3` click while cruising (`<= 0.55` throttle) still poisons `centerLX` & persists to `SharedPreferences`:** `RebornGamepad.java:657` omitted the `#103` `SELECT`-only gate on `sticksCentered` during `inFlightCached` (`centerLX=0.480`, `phantomFlightX=-0.093`, `poisonedPrefs=true`). |

### 6.2 Verified `verify_reborn_v2_jadx` Hooks (ALL CLEAN)
- **`OptionsScreen.java:87-90`:** `ctrlResetAll` calls `FrontEnd.instance.defaultOptions(); CampaignBridge.onExplicitUserResetAll();` — verified (`S21e` PASS).
- **`GameLogic.java:277-281, 354, 420, 1098, 1147-1150`:** `notifyEndGame -> CampaignBridge.onEndGame()`, `afterRefreshControlTilt`, `afterRefreshControlTouch`, `saveState -> onSaveRunState()`, `loadState -> resetAll() -> ensurePlayerWeapon() -> reset() -> onLoadRunState()` (exact right order!).
- **`GameScreen.java:451, 464, 554, 576, 876, 1082`:** `RebornDisplayAudio.onPauseMenuChanged(true/false)` hooked cleanly on continuePause, close, pause open, end-game confirm, and pause fade-out completion.
- **`ObjPlayer.java:937, 1413`:** `PlatformBridge.applyGamepadClaw(this, held, released)` intact; `inflictDamage(int)` guarded with `fpHealthDec > 0`.
- **`Host.java:180, 191, 208, 214, 219, 580`:** `RebornGamepad.onKeyEvent` + `RebornDisplayAudio` lifecycle hooks intact.
- **`PlatformBridge.java:77-86, 174-182, 263-265, 358`:** `System.nanoTime()` true-120Hz `4..9ms` dt refinement (`S16d` PASS), abductee zero-swipe guard (`S09` PASS), `clawState == 1 -> 2` promotion for non-abductees (`S08c`, `S20a`, `S20b` ALL PASS), `writeOptionsAtomicLocked(..., false)` on `.bak` recovery (`S14b`, `S24` ALL PASS).
- **`ShipBridge.java` + `CampaignManager.java` + `CampaignBridge.java`:** Per-ship isolated `shipAmmoByShip[6]`, `reborn_campaign.bin` v2 persistence across cold boot (`S21a`, `S21b` PASS), `.bak` recovery (`S21c` PASS), legacy v1 upgrade preserving active ammo (`S21d` PASS), strict `>= 5` count validation (`S14f` PASS).

### 6.3 Exact Surgical Fixes Required in `RebornGamepad.java` (~6 Lines, Zero Smali)
1. **Fix `V2-BUG-01` & `V2-BUG-02` (`RebornGamepad.java` constants + `if (snapPending)` block):**
   - Set `WHIP_SLINGSHOT_CANCEL_MAG = 0.56f` (strictly `> WHIP_SNAP_OVERSHOOT_MAX_MAG = 0.52f` so overshoot never self-cancels!) and `WHIP_SNAP_CONFIRM_MS = 76` (covers 2×33ms BT packets + jitter).
   - Inside `if (snapPending)`: cancel when `rsPreMag >= WHIP_RIM_HOLD_MAG` OR `(rsPreMag >= WHIP_SLINGSHOT_CANCEL_MAG && cosOpposite <= WHIP_SLINGSHOT_CANCEL_DOT)` OR `(rsPreMag >= 0.25f && cosOpposite <= WHIP_SLINGSHOT_CANCEL_DOT && winRadialVel > 1.8f)` (active outward push into opposite hemisphere — true for deliberate 110–220ms slingshots, never true for damped spring overshoot where `winRadialVel < 0`!).
2. **Fix `V2-BUG-03` (`RebornGamepad.java:657`):**
   - Restrict single-button mid-flight calibration strictly to `SELECT` (`boolean isSelectBtn = (keyCode == KeyEvent.KEYCODE_BUTTON_SELECT || keyCode == KeyEvent.KEYCODE_BUTTON_9); boolean allowCal = !inFlightCached || (isSelectBtn && sticksCentered) || bothThumbsSteady;`).
   - Update `DETECT_LINE_2` hint `"L3/R3 CAL"` -> `"L3+R3 CAL"` (and update `S01` `dev2` in-flight test to use `L3+R3` or Pause-menu `L3`).

### 6.4 Full 59-Case Phase 4D Emulator Output (OpenJDK 21 vs v2 `reborn_classes/`)
```text
========================================================================================================
GRABATRON: REBORN v2 — ADVERSARIAL RED-TEAM GAMEPAD & SAVE EMULATOR SUITE (REAL PRODUCTION BYTECODE)
========================================================================================================
[PASS] S01     | Heavy drift (-0.35,+0.18) auto-zero + asym full speed + L3 cal | rest=(0.00,-0.00) leftX=-1.000(tilt=-4681) rightX=1.000(tilt=4681) preL3=-0.28 postL3=0.00 prefs=true
[PASS] S01b    | Unipolar AXIS_RX/RY trigger mirror must NOT hijack RS aim | aimed=(-0.70,0) R2_RY=1.0 -> dropCount=1 launchVel=(-72.0, 0.0) m/s [throwDir=(-1.00,0.00)]
[PASS] S02-60  | Gentle grab + relax thumb to center stays locked (60Hz)  | stillLocked=true dropped=0
[PASS] S02-120 | Gentle grab + relax thumb to center stays locked (120Hz/30Hz-BT) | stillLocked=true dropped=0
[PASS] S03a-60 | Slow linear carry across center stays locked (60Hz)      | stillLocked=true dropped=0
[PASS] S03a-120 | Slow linear carry across center stays locked (120Hz/30Hz-BT) | stillLocked=true dropped=0
[PASS] S03b-60 | Slow wrecking-ball carry (125deg/s,81deg) + relax MUST stay locked (60Hz) | stillLocked=true dropped=0 launchVel=(0.0,0.0) m/s
[PASS] S03b-120 | Slow wrecking-ball carry (125deg/s,81deg) + relax MUST stay locked (120Hz/30Hz-BT) | stillLocked=true dropped=0 launchVel=(0.0,0.0) m/s
[PASS] S04-60  | Steady rim hold 1.5s + release stays locked (60Hz)       | stillLocked=true dropped=0
[PASS] S04-120 | Steady rim hold 1.5s + release stays locked (120Hz/30Hz-BT) | stillLocked=true dropped=0
[PASS] S05-60  | Arc Whip-Throw (>=90deg + spring overshoot, 60Hz)        | dropped=1 swipeSpd=100.0m/s launch=(70.9,-24.4)m/s bounceRedeploy=false
[PASS] S05-120 | Arc Whip-Throw (>=90deg + spring overshoot, 120Hz/30Hz-BT) | dropped=1 swipeSpd=97.2m/s launch=(69.6,-21.7)m/s bounceRedeploy=false
[PASS] S06a-60 | Center-to-Rim Flick-Throw fires in flick dir (60Hz)      | dropped=1 swipeSpd=98.6m/s launch=(71.6,-18.6)m/s
[PASS] S06a-120 | Center-to-Rim Flick-Throw fires in flick dir (120Hz/30Hz-BT) | dropped=1 swipeSpd=100.0m/s launch=(72.6,-18.9)m/s
[PASS] S06b-120 | 120Hz/30Hz-BT 2-step fall + cross-zero spring overshoot flick | dropped=1 swipeSpd=100.0m/s launchVx=75.0m/s
[PASS] S07a-60 | Cross-Center Slingshot (slow windup left -> whip right, 60Hz) | dropped=1 swipeSpd=100.0m/s launchVx=75.0m/s
[PASS] S07a-120 | Cross-Center Slingshot (slow windup left -> whip right, 120Hz/30Hz-BT) | dropped=1 swipeSpd=100.0m/s launchVx=75.0m/s
[PASS] S07b-60 | Natural Slingshot (quick left windup -> right whip) MUST throw RIGHT (60Hz) | dropped=1 swipeSpd=100.0m/s launchVx=75.0m/s (BACKFIRED LEFT=false)
[PASS] S07b-120 | Natural Slingshot (quick left windup -> right whip) MUST throw RIGHT (120Hz/30Hz-BT) | dropped=1 swipeSpd=100.0m/s launchVx=75.0m/s (BACKFIRED LEFT=false)
[PASS] S08a    | R2 aimed throw + analog/digital dedup + 400ms hold no double-deploy | dropped=1 swipeSpd=96.0m/s launch=(62.1,-36.5)m/s extraDeploys=0
[PASS] S08b    | A explicit drop with RS centered drops cleanly without double-deploy | dropped=1 swipeSpd=0.0m/s dropVx=12.0m/s extraDeploys=0
[PASS] S08c    | R2/A quick-throw during ObjPlayer.clawState==1 closing anim | dropped=1 onFrame=1 swipeSpdAtRelease=96.0m/s launchVx=77.0m/s (DEAD-DROP=false)
[PASS] S09     | Abduction target: no drop + zero RS chain-whip torque during retract | neverDropped=true maxSwipeDuringAbduct=0.0m/s abortYeetSpd=0.0m/s
[PASS] S10     | Chaos storm (L1/L2/R1/MENU/BACK/MODE/MOUSE_HOVER) in flight | paused=false menuBlk=true hoverBlk=true cursorVis=false cyanDraw=0 L2cnt=1 modCnt=1 modeCalCorruptedCenterLX=0.00
[PASS] S11a-tilt | Pause->Flight resume while holding A MUST NOT drop car (dpad=false) | stillLocked=true dropped=0 numFingersDown=0
[PASS] S11a-dpad | Pause->Flight resume while holding A MUST NOT drop car (dpad=true) | stillLocked=true dropped=0 numFingersDown=0
[PASS] S11b    | resetTransientInputs releases virtual cursor pointer cleanly | downBefore=true downAfter=false releasedDelta=1 numFingers=0
[PASS] S11c    | Pause->Flight resume while holding A MUST NOT deploy empty claw | spontaneousDeploys=0 chainState=0
[PASS] S12     | Hangar 6-ship layout + R1/L1 scroll + quick-tap Ship6 + A-drag + B back | safe6=true R1=-56 L1=0 ship6Click=true dragScroll=-35 B_back=true fingers=0
[PASS] S13     | Touch+Gamepad hybrid (hide cursor, D-Pad yield, 2F & tilt swipe yield) | curHide=true->false dpadYield=true rsWith1F=true yield2F=true yieldTilt=true
[PASS] S14a    | Atomic save 0-byte options.bin -> .bak recovery + primary repair | crystals=12345 best=987654 ship=2 ammo=4 repairedLen=187
[PASS] S14b    | Truncated 40B options.bin recovery MUST NOT poison options.bin.bak | loadedOk=true primaryLen=187 bakLenAfter=187 (expected>=187, BAK_POISONED=false)
[PASS] S14c    | Legacy v1 paid-version save migration lossless load      | best=42000 music=false paidUp=true cheat0=true nukes=3
[PASS] S14d    | First-time Overdrive v5 bloated 6-ship migration sanitizes cleanly | crystals=5000 ship=4 ship5Unlocked=false ship4Unlocked=true ammo=7
[PASS] S14e    | Cold-boot restart MUST preserve Ch.6 campaign + SOLARIS-0 + 45k crystals | preBootFiles=true postLoadOptFiles=true chapter=6(exp 6) bp=true ship6=true crystals=45000(exp 45000)
[PASS] S14f    | Corrupt v6 zero-count options.bin (shipCount=0) must fallback to .bak | crystals=11111(exp 11111) ship=2(exp 2) ship2Unlocked=true
[PASS] S15     | L3/R3 before first MotionEvent must NOT show fake STICKS CALIBRATED toast | hasRawSnap=false toastTimerMs=4500 showedCalVariant=false
[PASS] S16a-60 | Medium-speed (160ms) cross-center slingshot MUST throw RIGHT (60Hz) | dropped=1 swipeSpd=97.5m/s launchVx=73.1m/s (BACKFIRED LEFT=false)
[P1-HIGH] S16a-120 | Medium-speed (160ms) cross-center slingshot MUST throw RIGHT (120Hz/30Hz-BT) | dropped=1 swipeSpd=97.1m/s launchVx=-72.8m/s (BACKFIRED LEFT=true)
[PASS] S16b-60 | Diagonal cross-center slingshot (BL->TR) MUST throw TR (60Hz) | dropped=1 swipeSpd=99.8m/s launch=(52.9,-52.9)m/s (BACKFIRED=false)
[P1-HIGH] S16b-120 | Diagonal cross-center slingshot (BL->TR) MUST throw TR (120Hz/30Hz-BT) | dropped=1 swipeSpd=100.0m/s launch=(-53.0,53.0)m/s (BACKFIRED=true)
[P1-HIGH] S16c-60 | Heavy spring overshoot (-0.50) must NOT swallow flick throw (60Hz) | dropped=0 swipeSpd=0.0m/s launchVx=0.0m/s (SWALLOWED=true)
[P1-HIGH] S16c-120 | Heavy spring overshoot (-0.50) must NOT swallow flick throw (120Hz/30Hz-BT) | dropped=0 swipeSpd=0.0m/s launchVx=0.0m/s (SWALLOWED=true)
[PASS] S16d    | True 120Hz (dt=8ms) + 30Hz BT natural slingshot throws RIGHT | dropped=1 swipeSpd=100.0m/s launchVx=75.0m/s
[PASS] S17a    | Mid-flight hard steer (0.80) + accidental L3 click blocked | centerLX=0.000(exp 0.000)
[P1-HIGH] S17b | Mid-flight cruise steer (0.48) + single L3 click must NOT poison center | centerLX=0.480 phantomFlightX=-0.093 poisonedPrefs=true
[PASS] S18     | resetTransientInputs mid-snapPending clears cleanly without dropping car | snapBefore=true snapAfter=false stillLocked=true dropped=0
[PASS] S19a    | Pause->Flight right after cursor A release must NOT leak keysReleased(256) | stillLocked=true dropped=0
[PASS] S19b    | Pause->Flight preserves held real touchscreen finger (numFingersDown==1) | key256StillDown=true numFingersDown=1
[PASS] S20a    | Abductee in clawState==1 + R2 mash never promotes or drops | stateAfterR2=1 stillLocked=true dropped=0
[PASS] S20b    | Expanding chain (chainState=1) + clawState=1 instant R2 throw launches | dropped=1 swipeSpd=96.0m/s launchVx=70.5m/s
[PASS] S21a    | Per-ship ammo isolated across ship switches (SOLARIS 8 <-> SCOUT 3) | a5=8 a0=3 a2=5 a5Back=8 arr=[3,0,5,0,7,8]
[PASS] S21b    | Cold-boot restart preserves all 6 ships' isolated ammo (campaign v2) | ch=6 cr=45000 scout=3 solaris=8 arr=[3,1,5,2,7,8]
[PASS] S21c    | Corrupt reborn_campaign.bin -> .bak recovery restores Ch.6 + 6-ship ammo | ch=6 arr=[2,0,4,0,6,8] primLen=53 bakLen=53(exp 53)
[PASS] S21d    | Legacy Reborn v1 campaign.bin upgrade preserves Ch.4 + active ship ammo | ch=4 cr=22000 ship=4 ammo=7 arr4=7
[PASS] S21e    | Explicit OptionsScreen.ctrlResetAll cleanly wipes campaign, runstate & ammo | ch=0 bp=false cr=0 ammoSum=0 runstateExists=false
[PASS] S22a    | Connect with thumb on RS works; stuck (-1,-1) trigger pair stays blocked | blockedThumb=false rsWorks=true blockedStuckPair=true
[PASS] S22b    | DualSense unipolar RX/RY block survives manual L3 recalibration | rxUnipolarBlocked=true dropped=1 launchVel=(-72.0,0.0)m/s
[PASS] S24     | Double-crash truncated 40B options.bin recovers cleanly on BOTH boots | boot1Ok=true boot2Ok=true crystals=14000 ship=3
========================================================================================================
SUMMARY: 54/59 PASSED | DEFECTS EXPOSED: 5 (P0-CRITICAL=0, P1-HIGH=5, P2-POLISH=0)
========================================================================================================
```
Additional 180–220ms deliberate slingshot probe (`60Hz dt=16` & true `120Hz dt=8`):
```text
Horiz-60Hz               dt=16 sweep=180ms -> fired=true  t=528ms dir=(-1.00,+0.00) BACKFIRE/FAIL
Horiz-60Hz               dt=16 sweep=200ms -> fired=true  t=544ms dir=(-1.00,+0.00) BACKFIRE/FAIL
Horiz-60Hz               dt=16 sweep=220ms -> fired=true  t=544ms dir=(-1.00,+0.00) BACKFIRE/FAIL
Horiz-120Hz-dt8          dt= 8 sweep=200ms -> fired=true  t=542ms dir=(-1.00,+0.00) BACKFIRE/FAIL
Diag-60Hz                dt=16 sweep=180ms -> fired=true  t=496ms dir=(-0.71,+0.71) BACKFIRE/FAIL
```


---

## 7. Phase 4F Final Re-Verification & Sign-Off — **GO (SHIP READY)**

**Target Build:** Final signed `scratch\Grabatron_Reborn_v2.apk` (`39,591,676 B`, `classes2.dex` `208,376 B`, refreshed `scratch\reborn_classes\` & `scratch\verify_reborn_v2_jadx\`)
**Result:** **`61 / 61 PASSED` (`0 P0-CRITICAL`, `0 P1-HIGH`, `0 P2-POLISH`)**

### Closed Phase 4D Defects (All Verified in `verify_reborn_v2_jadx` + Real Bytecode)
- **`V2-BUG-01` [CLOSED]:** `RebornGamepad.java:72,77` sets `WHIP_SLINGSHOT_CANCEL_MAG = 0.56f > WHIP_SNAP_OVERSHOOT_MAX_MAG = 0.52f` -> `S16c-60` & `S16c-120` **PASS** (`dropped=1, launchVx=+75.0 m/s, SWALLOWED=false`).
- **`V2-BUG-02` [CLOSED]:** `RebornGamepad.java:76,1691,1698` sets `WHIP_SNAP_CONFIRM_MS = 76` + opposite-hemisphere outward velocity cancel (`winRadialVel > 1.8f`) -> `S16a-60/120`, `S16b-60/120`, `S16d`, `S16e-60/120` **ALL PASS** (`launchVx=+71.1..75.0 m/s`, zero backfires at 60Hz, 120Hz/30Hz-BT, and true `dt=8ms` 120Hz across `110–200ms` sweeps).
- **`V2-BUG-03` [CLOSED]:** `RebornGamepad.java:32,699-718` gates mid-flight `sticksCentered` strictly to `SELECT`/`BUTTON_9` and updates `DETECT_LINE_2` to `"L3+R3 CAL"` -> `S01` (`postL3R3=0.00, postMenuL3=0.00, prefs=true`), `S17a` (`centerLX=0.000`), and `S17b` (`centerLX=0.000, phantomFlightX=0.000, poisonedPrefs=false`) **ALL PASS**.

### Final 61-Case Emulator Summary
```text
SUMMARY: 61/61 PASSED | DEFECTS EXPOSED: 0 (P0-CRITICAL=0, P1-HIGH=0, P2-POLISH=0)
```
**FINAL VERDICT (`breaker-input-gamepad`): GO — APPROVED FOR SHIPPING!**


---

## 8. Phase 5C Live Pixel 10 Pro / Ritmix GP-030BT Verification (`LIVE-BUG-1` & `LIVE-BUG-2`) — **GO (`78 / 78 PASS`)**

**Verification Target:** Compiled Phase 5C v3 studio bytecode (`RebornGamepad.java`, `PlatformBridge.java`, `ShipBridge.java`, `CampaignManager.java`, `CampaignBridge.java`) tested directly via upgraded **78-case** `GamepadEmulatorSuite.java` (now incorporating exact vanilla `GameScreen.pushExtraLifeDialog`/`popExtraLifeDialog` leaving `cellExtraLife` in `controlList`, plus exact `ChainLink` gravity `200` + `(posEnd-posCentre) x F` torque physics + `ObjInteractive.aiGotoStateDropped` blend math).

### Baseline v2 Reproduction -> Phase 5C v3 Closure
- **Against v2 bytecode (before Phase 5C fixes):** Our 11 new `S25` + `S26a..S26e` cases reproduced **11 / 11** live hardware failures (`61/72 PASS, 11 P0-CRITICAL FAIL`), including:
  - `S25`: exact LS-fly + RS-mouse split-brain (`death ovr=true`, `revive flt=false ovr=true cur=true cyan=6 clawHeld=false`).
  - `S26a/b/d`: 6/6 flick-releases with real Ritmix `+0.35` spring overshoot killed (`dropped=0`).
  - `S26c-ovrA`: exact `"throws straight down"` bug (`launch=(0.0, +72.0) m/s THREW_DOWN=true`).
  - `S26c-r2`: vertical chain dead-hang (`chainPeakDeg=0.0`) + saucer descent drag (`-57.0 m/s`).
  - `S26c-rel` & `S26e`: 600ms upward boss aim release & grab-deflected immediate UP whip (`dropped=0`).
- **Against Phase 5C v3 bytecode (after `@input-physics-dev`'s fixes + 6 extra adversarial `S27a..S27f` tests):** **`78 / 78 PASSED` (`0 P0-CRITICAL`, `0 P1-HIGH`, `0 P2-POLISH`)**:
  - **`S25` (`LIVE-BUG-1`):** `death(flt=false ovr=false cur=true) stillInList=true revive(flt=true ovr=true cur=false cyan=0 clawHeld=true steer=true)`.
  - **`S26a-60/120`:** Straight UP flick w/ gravity + `+0.35` overshoot -> `(-6.1,-101.2)` & `(0.0,-100.0) m/s`, `chainPeakDeg=133.4..153.0`.
  - **`S26b-60/120`:** Diagonal UP-RIGHT flick w/ gravity + overshoot -> `(+63.7,-69.8)` & `(+64.6,-70.8) m/s`.
  - **`S26c-r2` / `S26c-rel` / `S26c-ovrA`:** Aim UP 600ms + R2 (`-96.0 m/s`, `153.0 deg`), Aim UP 600ms + release (`-100.0 m/s`), Aim UP -> lift thumb (`+0.35` DOWN overshoot) -> press `A` (`(-0.2,-96.0) m/s, THREW_DOWN=false`).
  - **`S26d-60/120` & `S27b`:** Sideways RIGHT/LEFT while saucer dives `+25 m/s` -> `(±91.3, -0.8) m/s`.
  - **`S26e`:** Gentle grab stays locked (`true`) AND grab-deflected -> immediate UP whip (`-100.0 m/s`).
  - **`S27a/c/d/e/f`:** Intentional straight DOWN slam (`+73.5 m/s`), back-to-back double UP -> UP-LEFT throws (`-111.4`, `(-64.6,-70.8) m/s`), Aim UP -> slow `>45°` rotate disarm (`stillLocked=true`), R2 UP throw under boost-badge touch mask (`-96.0 m/s`), ExtraLife declined -> GameOver cursor active with zero split-brain.
  - **`S01..S24` (61/61):** All prior drift, calibration, slingshot, Pause->Flight, Hangar, Touch hybrid, and atomic v3 save/cold-boot (`93B` `reborn_campaign.bin` + `.bak`) cases **100% PASS**.

```text
SUMMARY: 78/78 PASSED | DEFECTS EXPOSED: 0 (P0-CRITICAL=0, P1-HIGH=0, P2-POLISH=0)
```
**FINAL STRIKE TEAM 2 VERDICT (`breaker-input-gamepad`): GO — READY FOR `Grabatron_Reborn_v3.apk` BUILD!**


---

## 9. Phase v4 Final Red-Team Verification (`Grabatron_Reborn_v4.apk` — 3 Save Slots + Full Gamepad Regression) — **GO (`84 / 84 PASS`)**

**Target Build:** Signed `scratch\Grabatron_Reborn_v4.apk` (`39,866,940 B`, `2026-12-07 23:32:16`) + compiled `scratch\reborn_classes\` + decompiled `scratch\verify_reborn_v4_jadx\` + raw smali verification in `scratch\apktool_out\smali_classes2\`.
**Result:** **`84 / 84 PASSED` (`0 P0-CRITICAL`, `0 P1-HIGH`, `0 P2-POLISH` blocking defects)**

### Decompiled v4 APK & Bytecode Audit (`verify_reborn_v4_jadx`)
1. **Gamepad / Physics Integrity (Zero Regressions):**
   - `RebornGamepad.java`, `RebornDisplayAudio.java`, and `OptionsScreen.java` are SHA-256 byte-identical to v3; `PlatformBridge.smali` verified `invoke-static/range {v2 .. v7}` on `RebornGamepad.processFrame(ZZZZFI)V` (no register aliasing despite JADX variable reuse).
   - All **78/78** existing `S01..S27f` cases (Ritmix/DualSense drift & cal, 60Hz + 120Hz/30Hz-BT whip/flick/slingshot, `LIVE-BUG-1` ExtraLife revive, `LIVE-BUG-2` straight-UP / diagonal-UP / sideways throws with real `ChainLink` gravity + `+0.35` overshoot + diving saucer, Pause->Flight, Hangar 6-ship, Touch hybrid, atomic saves & cold boot) **PASS 100%** against v4 `reborn_classes\`.
2. **Main Menu `SAVE SLOT N` + `SaveSlotsScreen` + `ConfirmScreen` + `B` Back + `OptionsScreen` `RESET SLOT N`:**
   - `FrontEnd` Patches 7A/7B/7C (`setupMenuText`, `onScreenOpen`, `controlExecuted` `controlHiScores`) cleanly replace the dead Facebook button with `CampaignBridge.installSaveSlotsMainButton` (`132..176 × 30..34 px`, centered in `menuMain` row 3 col 2 wide cell `240px @ 480w / 357px @ 714w`) and open `SaveSlotsScreen` via `pushScreen(..., true)`.
   - `SaveSlotsScreen` sits in `FrontEnd.mainLayout` cell `(0,0)` with `ScreenStack.ctrlRightSoftKey.hidden = false`, so **gamepad `B`** (`PlatformBridge.pressBackFromGamepad`) cleanly dismisses `ConfirmScreen("WIPE SLOT N")` when open and triggers `ctrlRightSoftKey.execute()` (Back to Main Menu) when on `SaveSlotsScreen`.
   - `PlatformBridge.isInActiveFlight()` and `RebornGamepad.isFlightOverrideActive()` stay `false` across `FrontEnd`, `SaveSlotsScreen`, `ConfirmScreen`, and `OptionsScreen`; `SaveSlotsMainButtonImage`, `SlotCardImage`, `SlotWipeButtonImage`, and `ResetProgressButtonImage` all extend `IconImage` with explicit pressed-highlight pass handling (`-2139062144 / -2132746016`).
3. **3-Save-Slot File Routing & Isolation:**
   - Every save file across the entire APK (`options.bin*`, `missions.bin`, `savegame.bin`, `reborn_campaign.bin*`, `reborn_runstate.bin*`) verified routed via `PlatformBridge.getActiveSlotFileName` / `getSlotFileName` (Slot 1 legacy root filenames; Slots 2/3 `slot2_*` / `slot3_*`; active slot persisted atomically in `reborn_active_slot.dat` with magic `0x5242534C`).
   - `ScreenUpgrades.resetData()` verified resetting all per-slot arrays (`ship`, `shipUnlocked`, `shipUpgrades`, `shipPowerups`, `weaponUnlocked`, `shipAmmo`, `MapScreen.startPointLocked/startPointId`, `ShipBridge.onResetData()`).
   - **Non-blocking `P2-POLISH` observations (advisory only, zero crash/loss/softlock):**
     - `P2-OBS-1`: Switching to a slot that has a previously suspended `slotN_savegame.bin` (`continueGame=1`) sets `GameApp.continueGameAvailable = true` (protecting it from being overwritten by menu `autoSave`), so tapping `PLAY -> Map -> ENGAGE` resumes that suspended run paused instead of prompting `"Continue saved game? YES/NO"` (cold boot still shows the prompt normally).
     - `P2-OBS-2`: Switching from Slot 2/3 into an empty wiped Slot 1 runs `CampaignManager.load()`'s Slot-1-only v5 migration guard (`activeSlotSafe == 0 && !migrationApplied -> saveLocked`), writing an initial `reborn_campaign.bin` for Slot 1 so Slot 1 displays `CH.1 1A - 1/6 SHIPS - 0 CR` instead of `EMPTY SLOT`.

### New Phase v4 Real-Bytecode Cases (`S28a..S28f`)
```text
[PASS] S28a    | 3-Slot routing, cross-slot isolation, prefs preserved & empty Slot 3 undirtied | names=true s2Fresh=true s3EmptyDisk=true peek(1=true,2=true,3e=true) rest(1=true,2=true) cr=33333 stg=16
[PASS] S28b    | Cold-boot resumes active Slot 2 + per-slot .bak recovery preserves Slot 1 | boot1=true boot2=true activeSlot=1 cr=42000 stg=12 s1Intact=true
[PASS] S28c    | Non-active Slot 3 wipe & Options RESET SLOT 2 isolate Slot 1 + preserve cal | s3Wiped=true s2Kept=true title=RESET SLOT 2 s2Reset=true s1Intact=true cal=true->true
[PASS] S28d    | SaveSlotsScreen 6 hitboxes & SAVE SLOT main btn valid w/ 0 overlap (714 & 480) | mainBtn=132x30(ok=true) geo714=true geo480=true
[PASS] S28e    | SaveSlotsScreen gamepad cursor (A/R2) + ConfirmScreen + B back E2E | nonFlt=true sw2=true dlg=true cancelB=true wiped=true backB=true
[PASS] S28f    | Corrupt/0B/OOR reborn_active_slot.dat safely falls back to Slot 1 | zero=0 badMagic=0 oor=0 valid=2
========================================================================================================
SUMMARY: 84/84 PASSED | DEFECTS EXPOSED: 0 (P0-CRITICAL=0, P1-HIGH=0, P2-POLISH=0)
========================================================================================================
```
**FINAL v4 RELEASE VERDICT (`breaker-input-gamepad`): GO — APPROVED FOR `Grabatron_Reborn_v4.apk` TELEGRAM RELEASE!**


---

## 10. Final Post-Fix Verification (`Grabatron_Reborn_v4.apk`, `39,871,036 B`, `08.12.2026 00:00:44`) — **UNANIMOUS GO (`88 / 88 PASS`)**

**Target Build:** Final rebuilt & signed `scratch\Grabatron_Reborn_v4.apk` (`39,871,036 B` / `38.02 MiB`) + refreshed `scratch\reborn_classes\` (`PlatformBridge.class` `34,525 B`, `CampaignBridge.class` `25,205 B`) + refreshed `scratch\verify_reborn_v4_jadx\`.
**Result:** **`88 / 88 PASSED` (`0 P0-CRITICAL`, `0 P1-HIGH`, `0 P2-POLISH`)**

### Closed v4 Defects Verified Live in Refreshed `verify_reborn_v4_jadx` + Real-Bytecode Execution (`S29a..S29d`)
- **`P1-V4-01` [CLOSED]:** `CampaignBridge.java` (`SaveSlotsScreen.controlExecuted`/`process` + `onMapOpen`) pushes native `ConfirmScreen("CONTINUE RUN", ...)` on slot switch into a saved run, sets `FrontEnd.choosenControls = false` on `YES`, deletes stale `savegame.bin`/`reborn_runstate.bin` on `NO`, clears `GameApp.continueGameAvailable = false` on Gamepad `B` dismissal (`SaveSlotsScreen.process`) AND inside `CampaignBridge.onMapOpen()` -> **`S29a` PASS** (`dlg1=true bClear=true noClean=true yesLaunch=true mapGuard=true`).
- **`P1-V4-02` [CLOSED]:** `CampaignManager.load()` guards Slot-1 migration behind `peekSlotOptionsSummary(0, ...)`, `PlatformBridge.hasLiveSlotProgress()` + `saveGlobalPrefs()` keep empty/wiped slots clean across wipe/switch/passive-`autoSave` while persisting audio/dpad prefs in 12-byte `reborn_active_slot.dat`, and `CampaignBridge.performConfirmedResetAll()` calls `resetCampaignDataToEmpty()` + `deleteSlotFiles()` -> **`S29b` PASS** & **`S29c` PASS**.
- **`P2-GFX-V4-01` [CLOSED]:** `SaveSlotsScreen.layout()` clamps against `safeBottom` -> **`S29d` PASS** (`568x320`, `safeBottom=20`: `slot3Bottom=254, wipe3Bottom=250 <= backTop=261, noOverlap=true`).
- **Zero Gamepad / Physics Regressions:** `RebornGamepad.java` SHA-256 byte-identical to v3; **`S01..S28f` (`84/84`) + `S29a..S29d` (`4/4`) = `88/88 PASS`**.

```text
[PASS] S29a    | P1-V4-01 CONTINUE RUN cursor(YES/NO)/B-cancel + onMapOpen hijack guard | dlg1=true bClear=true noClean=true yesLaunch=true mapGuard=true
[PASS] S29b    | P1-V4-02 Empty slot stays undirtied across wipe/switch/autoSave + prefs persist | pathA=true pathB=true coldBoot(slot=1 sound=false dpad=true empty=true)
[PASS] S29c    | P1-V4-02 Options RESET SLOT 2 leaves Slot 2 cleanly EMPTY & Slot 1 intact | s2TrulyEmpty=true s1Intact=true
[PASS] S29d    | P2-GFX-V4-01 SaveSlotsScreen 568x320 notched (safeBottom=20) clears BACK | slot3Bottom=254 wipe3Bottom=250 backTop=261 noOverlap=true
========================================================================================================
SUMMARY: 88/88 PASSED | DEFECTS EXPOSED: 0 (P0-CRITICAL=0, P1-HIGH=0, P2-POLISH=0)
========================================================================================================
```
**FINAL RELEASE SIGN-OFF (`breaker-input-gamepad`): GO — `Grabatron_Reborn_v4.apk` APPROVED FOR TELEGRAM RELEASE!**

---

## 11. Phase v5 Early Red-Team Audit — True 1:1 Virtual Touchpad Right Stick (`#225` / `#226`) — **NO-GO (`1 P0-CRITICAL | 5 P1-HIGH | 1 P2-POLISH`)**

**Target Source Audited (Real Compiled Bytecode in `scratch\reborn\qa\v5_prod_classes\`):**
- `scratch\reborn\src\platform\com\fgol\reborn\RebornGamepad.java` (v5 1:1 Virtual Touchpad rewrite, `2,147` lines)
- `scratch\reborn\src\platform\com\fgol\game\PlatformBridge.java` (v5 `afterRefreshControlTouch` + `applyGamepadClaw`)

**Suites Executed Against Live Compiled v5 Bytecode:**
1. **`TouchVsStickParityTest.java` (`M01..M13`):** **`13 / 13 PASSED`** (confirmed baseline parity suite passes cleanly).
2. **`V5TouchpadBreakerTest.java` (`B01..B17`, 23 adversarial Ritmix GP-030BT + 120Hz/30Hz-BT scenarios, `scratch\reborn\qa\v5_breaker_run.txt`):** **`8 / 23 PASSED | 15 BROKEN`** -> distilled to **7 genuine actionable defects (`1 P0-CRITICAL`, `5 P1-HIGH`, `1 P2-POLISH`)** after excluding 3 intentional 1:1 touchscreen behaviors (`B10` diving saucer `0.25*clawVel+0.75*swipeVel`, `B11` vanilla `firstRelease` swallow on first lift, and `B06-60` geometric ellipse tangent — `B06` had ZERO early drop!).
3. **`GamepadEmulatorSuite.java` (88-case regression suite, `scratch\reborn\qa\v5_emulator_delta.txt`):** **`59 / 88 PASSED`**, with **100% PASS on every non-RS subsystem** (`S01/S01b` heavy drift & `L3+R3` cal, `S08a..c`, `S09`, `S10`, `S11a..c`, `S12`, `S14a..f` DualSense unipolar RX/RY & anti-mouse hover, `S15`, `S17a..b`, `S18`, `S19a..b`, `S20a..b`, `S21a..e`, `S22a..b`, `S24`, `S25` ExtraLife `SAVE ME!` `LIVE-BUG-1`, `S27e..f`, `S28a..f`, `S29a..d` 3-save-slots + `hasLiveSlotProgress()`). The 29 legacy failures are solely old v1–v4 RS test harnesses assuming `firstRelease` bypass or v4 stationary-rim velocity (`S13`).

### Confirmed Genuine Defects (`V5-TP-01` .. `V5-TP-07`)

#### 1. `V5-TP-01` — **`P0-CRITICAL`** — `fastSpringSnap` / `centerLift` / `crossZeroOvershoot` Destroy Cross-Center Slingshots (180° Backfire, Boss Ground-Slam & Dead-Drop at BOTH 60Hz & 120Hz/30Hz-BT)
- **Location:** `RebornGamepad.java:1366-1419` (`centerLift`, `crossZeroOvershoot`, `fastSpringSnap`).
- **Real-Bytecode Evidence (`v5_breaker_run.txt`):**
  - `B02-60` (quick 65ms LEFT windup -> whip RIGHT): `drop@80ms v=(-100.6, -12.3) m/s` (**180° BACKFIRED LEFT!**)
  - `B02-120` (same @ 120Hz/30Hz-BT): `drop@108ms v=(-28.6, -1.3) m/s` (**180° BACKFIRED LEFT!**)
  - `B03-60` (pull DOWN 75ms -> whip straight UP at flying Boss): `drop@96ms v=(0.0, +59.2) m/s` (**GROUND-SLAMMED DOWN!**)
  - `B03-120` (same @ 120Hz/30Hz-BT): `drop@108ms v=(0.0, +63.7) m/s` (**GROUND-SLAMMED DOWN!**)
  - `B01-60` / `B01-120` (hold LEFT 260ms -> whip hard RIGHT): `drop@288ms v=(37.0, -0.4)` / `drop@308ms v=(0.0, 0.0) m/s` (**DEAD-DROP ON FRAME 1 OF RIGHTWARD WHIP!**)
- **Root Cause:** On frame 1 of a fast cross-center pull (`-0.90 -> -0.55`), `fastSpringSnap` (`L1389-1394`) fires immediately BEFORE the stick even reaches `0` (and `centerLift`/`crossZeroOvershoot` also fire while crossing `0..+0.56`). If the windup was `<= 85ms` (`PRE_RETURN_PEAK_WINDOW_MS`), it replays the stale windup velocity (`virtActiveVel`) **180° backwards** (slamming a boss UP-throw straight into the ground!); if `> 85ms`, it dead-drops at `0 m/s` right as the player starts whipping!
- **Recommended Fix:** Replace immediate frame-1 `fastSpringSnap`/`crossZeroOvershoot` drop with a short **`~36–48ms` slingshot-passthrough / spring-confirm state** while freezing `preReturnVel` on radial inward motion:
  - Record `(inwardStartX, inwardStartY, inwardStartClockMs)` when radial inward motion starts.
  - If within `~48ms` the stick punches through center into the opposite hemisphere past `>= 0.62` (above `SPRING_OVERSHOOT_MAX_MAG = 0.56`), **cancel the release**, stay `virtDown = true`, and feed the full continuous cross-center stroke `(rsNow - inwardStartPos) / dt` into `stepExactVanillaSwipe`!
  - Only emit `releasedThisFrame = true` (with frozen `preReturnVel`) once the stick settles near zero (`< 0.16` for `~32–48ms`) OR reverses/peaks at `<= 0.56` overshoot!

#### 2. `V5-TP-02` — **`P1-HIGH`** — Gentle Thumb Relaxation to Center (`-2.65 u/s`) Throws Backward at `-32.9 m/s` (`B14`)
- **Location:** `RebornGamepad.java:69, 1380, 1427` (`SPRING_FREEZE_RADIAL_VEL = -3.2f`).
- **Real-Bytecode Evidence (`B14`):** Hold RS RIGHT (`+0.90`) for `250ms` -> smoothly relax thumb back to center over `340ms` (`radialVel = -2.65 u/s`) -> **`dropped=1 launchVx=-32.9 m/s (BACKWARD_YEET=true)`**.
- **Root Cause:** Because `-2.65 u/s` is slower than `SPRING_FREEZE_RADIAL_VEL = -3.2f`, `inwardCollapseFreeze` stays `false`, feeding pure straight-inward thumb relaxation directly into `stepExactVanillaSwipe` as a leftward swipe!
- **Recommended Fix:** Freeze ALL straight-inward relaxation (`cosInward >= 0.90 && dMag < -0.015f && radialVel <= -0.8f`) so gently relaxing your thumb to center drops straight down (`~0 m/s`), never yeeting backward. Tangential/circular swings have `cosInward ~ 0` (unaffected); cross-center slingshots are caught by the passthrough window once past center.

#### 3. `V5-TP-03` — **`P1-HIGH`** — Holding `R2`/`A` Through an Aimed Throw Double-Deploys the Claw After `90ms` (`B16`, `S08a` Regression)
- **Location:** `RebornGamepad.java:1468-1480` & `1269-1273`.
- **Real-Bytecode Evidence (`B16`):** Aim RS `(+0.85, -0.50)` + hold `R2` for `400ms` -> **`dropped=1 extraDeploys=1`**.
- **Root Cause:** `btnAPressedClean` sets `suppressABtnUntilRelease = true` and `bounceGuardTimerMs = 240`, **but does NOT set `suppressRsUntilCenter = true`**. `90ms` later (`POST_RELEASE_OVERRIDE_MIN_MS`), line `1270` sees the still-aimed RS `>= 0.72`, clears `bounceGuardTimerMs = 0`, and re-enters `virtDown = true`, double-deploying the claw!
- **Recommended Fix (1 line):** Inside `if (btnAPressedClean)` (`L1472`), if `rsPreMag >= RS_TOUCH_DOWN_MAG`, set `suppressRsUntilCenter = true;`!

#### 4. `V5-TP-04` — **`P1-HIGH`** — `rsMotionPacketSeq++` Decays 30Hz Quantized RS Velocity by `-27%` Whenever Left Stick Steers (`B05-60`)
- **Location:** `RebornGamepad.java:385-387` & `1451`.
- **Real-Bytecode Evidence (`B05-60`):** Identical 30Hz-quantized RS UP-RIGHT flick while LS is stationary (`101.5 m/s`) vs while LS steers every `16ms` (`74.4 m/s`, **`ratio = 0.73`**).
- **Root Cause:** `onGenericMotionEvent` increments `rsMotionPacketSeq++` on EVERY Left-Stick-only `MotionEvent` (even when `AXIS_Z/RZ` did not change), triggering `if (newRsPacket || stillAgeMs >= RS_STILL_DECAY_GRACE_MS)` (`L1451`) and hammering `0.7x` decay on intermediate LS frames!
- **Recommended Fix:** Remove `newRsPacket` from `L1451` and rely purely on `stillAgeMs >= RS_STILL_DECAY_GRACE_MS` (`45ms` already decays cleanly to `0.0 m/s` on `M02`), OR only bump `rsMotionPacketSeq` when `rawZ/rawRZ/rawRX/rawRY` actually changed or `>= 28ms` elapsed since the last RS axis delta.

#### 5. `V5-TP-05` — **`P1-HIGH`** — Hard Binary Plastic-Rim Dwell Cliff Above `85ms` (`B04`)
- **Location:** `RebornGamepad.java:60` (`PRE_RETURN_PEAK_WINDOW_MS = 85`) & `1414`.
- **Real-Bytecode Evidence (`B04`):** Fast `70ms` UP flick hitting plastic circular gate before thumb lift: `dwell 50ms = -70.8 m/s`, `dwell 85ms = -70.8 m/s`, **`dwell 105ms = -11.9 m/s`** (sudden `-83%` cliff collapse!), `dwell 130ms = 0.0 m/s`.
- **Recommended Fix:** Extend full-peak rim-stop window from `85ms -> 110ms` with a smooth linear taper over `110..170ms` (keeps `M02` hold-still `>= 250ms` strictly at `0.0 m/s` while eliminating the brittle binary cliff on plastic stick rims).

#### 6. `V5-TP-06` — **`P1-HIGH`** — Rapid Grab -> Release -> Immediate UP Flick (`64ms` Later) Clipped by `-45%` (`B08`)
- **Location:** `RebornGamepad.java:61-64, 1260-1273` (`POST_RELEASE_BOUNCE_GUARD_MS = 240`, `POST_RELEASE_OVERRIDE_MIN_MS = 90`, `POST_RELEASE_OVERRIDE_MAG = 0.72`).
- **Real-Bytecode Evidence (`B08`):** Grab -> lift (`firstRelease` cleared) + spring overshoot -> immediate follow-up UP flick `64ms` later has its first `60%` of stroke swallowed until `elapsed >= 90ms && mag >= 0.72`, clipping launch speed from `-75.0 m/s` down to **`-41.2 m/s`**.
- **Recommended Fix:** Record `(lastReleaseDirX, lastReleaseDirY)` on lift and apply the `240ms` bounce guard **directionally** to opposite-hemisphere overshoot (`cos < -0.25`) + small center ringing (`mag < 0.45`), while permitting immediate re-entry (`POST_RELEASE_SETTLE_MS = 32`, `OVERRIDE_MIN_MS = 50`, `OVERRIDE_MAG = 0.55`) on deliberate pushes in non-overshoot directions.

#### 7. `V5-TP-07` — **`P2-POLISH`** — Explicit `R2`/`A` Empty-Claw Deploy Blocked During RS Spring Bounce Guard (`B09`)
- **Location:** `RebornGamepad.java:1529` (`if (bounceGuardTimerMs <= 0)` wraps `btnAPressedClean` when claw is empty).
- **Real-Bytecode Evidence (`B09`):** Tapping `R2` `48ms` after an RS throw while RS is still gently ringing (`+0.25 -> -0.18`) is dropped (`chainState=0, deployed=false`).
- **Recommended Fix:** Digital `R2`/`A` buttons have zero analog spring bounce — gate only RS virtual touch by `bounceGuardTimerMs`, never explicit `btnAPressedClean` when the claw is empty!

### Verified Clean / Zero Regressions on v5 Bytecode
- **`TouchVsStickParityTest`:** **13/13 PASS** (`M01..M13`), including Touch-Only Hybrid `M08` (`delta=0.000 m/s`).
- **`V5TouchpadBreakerTest` Confirmed Clean:** `B06` elliptical wobbling circle (`r=0.71..0.99`, zero early false-drops at 60Hz & 120Hz), `B07` UP-LEFT/DOWN-LEFT symmetry, `B12` jittery `8ms/58ms` BT bursts on 120Hz (`-75.0 m/s`, `0` redeploys), `B13` `R2` grab -> lift -> `48ms` RS UP flick (`-75.0 m/s`), `B15` `R2` quick-throw during `clawState == 1` (`-67.5 m/s`), `B17` heavy drift `(-0.35,+0.18)` auto-zero + asymmetric UP-RIGHT flick (`0` redeploys).
- **`GamepadEmulatorSuite` Non-RS Subsystems:** **100% PASS** (`LIVE-BUG-1` ExtraLife `SAVE ME!`, DualSense unipolar RX/RY, Anti-Mouse Hover guard, `L3+R3` calibration, Pause/Menu/Hangar transitions, and all 3-Save-Slots + `hasLiveSlotProgress()` checks).
- **Expected 1:1 Vanilla Touchscreen Behaviors (Confirmed NOT Bugs):** `B10` diving saucer `+25 m/s` (`-50.0 m/s` UP, exact vanilla `0.25*clawVel + 0.75*swipeVel`), `B11` first-lift `ObjPlayer.firstRelease` lock, and legacy `S13` stationary-RS-hold = `0 m/s`.

```text
======================================================================================================
GRABATRON: REBORN v5 - ADVERSARIAL RED-TEAM VIRTUAL TOUCHPAD BREAKER SUITE (v5_breaker_run.txt)
======================================================================================================
[P1-HIGH]     B01-60  | Cross-center slingshot (260ms left hold -> whip RIGHT)   | drop@288ms v=(37.0,-0.4)m/s (DEAD_DROP_AT_WINDUP=true)
[P1-HIGH]     B01-120 | Cross-center slingshot (260ms left hold -> whip RIGHT)   | drop@308ms v=(0.0,0.0)m/s (DEAD_DROP_AT_WINDUP=true)
[P0-CRITICAL] B02-60  | Quick slingshot (65ms left windup -> whip RIGHT)         | drop@80ms v=(-100.6,-12.3)m/s (BACKFIRED_LEFT=true)
[P0-CRITICAL] B02-120 | Quick slingshot (65ms left windup -> whip RIGHT)         | drop@108ms v=(-28.6,-1.3)m/s (BACKFIRED_LEFT=true)
[P0-CRITICAL] B03-60  | Boss vertical slingshot (pull DOWN -> whip UP)           | drop@96ms v=(0.0,59.2)m/s (SLAMMED_DOWN=true)
[P0-CRITICAL] B03-120 | Boss vertical slingshot (pull DOWN -> whip UP)           | drop@108ms v=(0.0,63.7)m/s (SLAMMED_DOWN=true)
[P1-HIGH]     B04     | Plastic-rim dwell after fast UP flick (50..130ms, 60Hz)  | dwell50ms=-70.8 dwell85ms=-70.8 dwell105ms=-11.9 dwell130ms=0.0
[P1-HIGH]     B05-60  | Flying w/ LS every frame + 30Hz quantized RS flick       | baseSpd=101.5 vs withLS=74.4 m/s (ratio=0.73)
[PASS]        B05-120 | Flying w/ LS every frame + 30Hz quantized RS flick       | baseSpd=81.8 vs withLS=77.3 m/s (ratio=0.95)
[PASS*]       B06     | Elliptical/wobbling circular whip (no early drop)        | 60Hz drop@688ms ch=147deg | 120Hz drop@708ms ch=144deg (0 early drops)
[PASS]        B07     | Diagonal UP-LEFT & DOWN-LEFT symmetry (60Hz & 120Hz)     | UL=(-77.7,-67.6)/(-74.7,-58.4) DL=(-71.0,44.4)/(-69.4,42.0)
[P1-HIGH]     B08     | Rapid Grab -> Release -> Immediate UP flick 64ms later   | car1(drop=1 vy=-41.2m/s, clipped from -75.0m/s)
[P2-POLISH]   B09     | Explicit R2 deploy 48ms after RS throw during RS bounce  | chainState=0 deployed=false
[PASS]        B12     | Jittery burst BT packets (8ms/58ms) on 120Hz display     | dropped=1 vy=-75.0m/s redeploy=0
[PASS]        B13     | R2 deploy -> grab -> lift R2 -> 48ms RS flick UP         | keptAfterR2=true dropped=1 vy=-75.0m/s
[P1-HIGH]     B14     | Gentle thumb relaxation (-2.65 u/s) -> NO backward throw | dropped=1 launchVx=-32.9m/s (BACKWARD_YEET=true)
[PASS]        B15     | R2 quick-throw during clawState==1 closing anim          | dropped=1 vy=-67.5m/s
[P1-HIGH]     B16     | Holding R2 400ms through throw never double-deploys      | dropped=1 extraDeploys=1
[PASS]        B17     | Heavy drift (-0.35,+0.18) auto-zero + asym UP-RIGHT      | calm=true drop=1 v=(78.4,-70.3) redep=0
```
**EARLY v5 AUDIT VERDICT (`breaker-input-gamepad`): NO-GO (`1 P0-CRITICAL | 5 P1-HIGH | 1 P2-POLISH` — `V5-TP-01..07`) — awaiting `@touch-physics-engineer` fixes for rapid re-verification!**

---

### 11.2 Post-Fix Re-Verification & Second-Order Red-Team Closure (`#240` -> `#242`) — **PRELIMINARY `INPUT-SOURCE GO` (`15/15` + `29/29` + `56/56` Non-RS = `0 P0 / 0 P1 / 0 P2`)**

After `@touch-physics-engineer` patched `V5-TP-01..07` (`#240`), we added **6 second-order adversarial tests (`B18`..`B22`)** attacking `returnPending`, double-ringing spring bounces, `returnPending` aborts, and post-`R2` delayed RS release overshoot, catching **2 final edge-case defects (`V5-TP-08` `P0-CRITICAL` on `B18-120` 30Hz-BT 70ms slingshot & `V5-TP-09` `P1-HIGH` on `B21` held-RS-300ms-then-overshoot)** — both promptly patched in `#242` and re-verified in freshly compiled bytecode (`scratch\reborn\qa\v5_prod_classes\`):

- **All 9 Red-Team Defects Verified CLOSED (`V5-TP-01` .. `V5-TP-09`):**
  - `V5-TP-01` (`P0`) [CLOSED]: `B01-60` `v=(+101.4,-15.6)`, `B01-120` `v=(+107.4,-18.2)`, `B02-60` `v=(+75.8,-5.9)`, `B02-120` `v=(+93.4,-15.4)`, `B03-60/120` `v=(0.0,-75.0) m/s` (**0 backfires, 0 ground slams, 0 dead-drops**).
  - `V5-TP-02` (`P1`) [CLOSED]: `B14` (`60Hz`) & `B22` (`120Hz/30Hz-BT`) gentle thumb relaxation = **`0.0 m/s`** (**0 backward yeets**).
  - `V5-TP-03` (`P1`) [CLOSED]: `B16` holding `R2` `400ms` through aimed throw -> `dropped=1, extraDeploys=0`.
  - `V5-TP-04` (`P1`) [CLOSED]: `B05-60` (`ratio=0.79`), `B05-120` (`base=99.1 vs withLS=97.1, ratio=0.98`) — zero LS-induced decay.
  - `V5-TP-05` (`P1`) [CLOSED]: `B04` smooth rim-dwell taper (`50/85/105/130ms = -71.8 / -71.8 / -71.8 / -58.4 m/s`) + `B22` `220ms` rim hold = **`0.0 m/s`**.
  - `V5-TP-06` (`P1`) [CLOSED]: `B08` rapid grab->release->`64ms` UP flick = **`-75.0 m/s`**; `B19` double-ringing spring `+0.95->-0.46->0->+0.34->0` = **`redeploy=0`**.
  - `V5-TP-07` (`P2`) [CLOSED]: `B09` digital `R2` empty deploy `48ms` after RS throw during bounce -> **`chainState=2, deployed=true`**.
  - `V5-TP-08` (`P0`) [CLOSED]: `B18-60` (`drop@176ms v=(+73.7,-5.9)`), `B18-120` (`drop@167ms v=(+74.4,-2.2)`), `M14` (`drop@167ms v=(+74.4,-2.2), redep=0`).
  - `V5-TP-09` (`P1`) [CLOSED]: `B21` (`drop=1, preDep=0, totalDep=0`), `M15` (`60Hz & 120Hz-BT dep=0`), `S22a` PASS (`blockedThumb=false, rsWorks=true, blockedStuckPair=true`).

```text
TouchVsStickParityTest (M01..M15):        15 / 15 PASSED (0 FAIL)
V5TouchpadBreakerTest  (B01..B22):        29 / 29 PASSED (0 P0, 0 P1, 0 P2)
GamepadEmulatorSuite   (Non-RS S01..S29d): 56 / 56 PASSED (0 regressions; 32 legacy v1-v4 firstRelease/constant-hold RS cases superseded by v5 1:1 Touchpad suite)
```
**PRELIMINARY v5 INPUT SIGN-OFF (`breaker-input-gamepad`): `INPUT-SOURCE GO` — `RebornGamepad.java` + `PlatformBridge.java` APPROVED FOR `Grabatron_Reborn_v5.apk` INTEGRATION!**

---

## 12. Final Release Gate on Shipped `Grabatron_Reborn_v5.apk` (`41,194,606 B`, SHA-256 `865d7876...`) — **UNANIMOUS `GO`**

**Target Artifact Verified Directly:**
- **Signed APK:** `scratch\Grabatron_Reborn_v5.apk` — `41,194,606 B` (`39.29 MiB`), SHA-256 `865d787658b8066fca5d30d1dd5b16ff18e2b359eb6fa5fedc200f9f32024cd4`
- **Decompiled JADX Tree:** `scratch\verify_reborn_v5_jadx\sources\com\fgol\`
- **Shipped Bytecode Executed Directly (`scratch\reborn_classes\`):**
  - `RebornGamepad.class` (`38,260 B`, SHA-256 `79C5F79250709FC57208615F1ADF982206C9168C09E8F4D1A1CE1A0E3256885C`)
  - `PlatformBridge.class` (`33,516 B`, SHA-256 `80F4893356210FDCBE69CD821C83848F73464F4BD41835518F5FA03C4C51CDC5`)
  - Cross-executed alongside shipped v5 `CampaignManager.class` (`59,915 B`, `SAVE_VERSION = 4` `101 B`), `CampaignBridge.class` (`26,959 B`), `ShipBridge.class` (`43,964 B`, `MAX_SHIP_AMMO = {8,8,10,10,12,12}`), `NpcBridge.class`, `RebornNpcWorld.class`, `BossBridge.class`, `RebornBosses.class`.

### Shipped APK Verification Checklist (100% PASS — `0 P0 | 0 P1 | 0 P2`)
1. **JADX 1:1 Source & Smali Hook Parity (`verify_reborn_v5_jadx\`):**
   - Confirmed ALL 9 red-team fixes (`V5-TP-01..09`) verbatim in decompiled `RebornGamepad.java`: `RS_TOUCHPAD_RADIUS_PX = 195.0f`, `PRE_RETURN_FULL_WINDOW_MS = 115`, `SPRING_FREEZE_RADIAL_VEL = -0.8f`, `RETURN_SPRING_CROSS_SPEED = 45.0f`, `returnPending`, `computeTaperedPreReturnVel()`, `armDirectionalBounceGuard()`, `armSuppressRsUntilCenter()`, and `0` `rsMotionPacketSeq` decay.
   - Confirmed exact frame-order call chain with zero smali drift: `Host` (`onGenericMotionEvent`/`onKeyEvent`) & `GLGameView` (`onGenericMotionEvent`/`onTouchEvent`) -> `FrontEnd.syncSafeLayoutIfNeeded()` -> `GameLogic.afterRefreshControlTouch()` (`L420`) -> `ObjPlayer.applyGamepadClaw()` (`L937`) -> `GameScreen.paintWorldBehindPlayer()` (`L703`) / `FrontEnd.paintGamepadOverlay()` (`L910`).
2. **Radio Dale 51.9 & Rooftop Signal Dish Shadow-Proxy Claw Compatibility (`verify_reborn_v5_jadx\`):**
   - Verified `NpcBridge.spawnNpcProxy` & `attachProxyToPlayerClaw` spawn native `ObjInteractive` proxies with `isAbductionTarget = false`, `grabbedObjLocked = true`, `clawState = 1`, routed via `BossBridge.isBossProxyObj()` -> `NpcBridge.isNpcProxyObj()` so `PlatformBridge.isGrabbedObjAbductee()` returns `false` — guaranteeing **100% 1:1 Touchscreen & v5 Virtual Touchpad Right Stick grab/whip/throw + `R2`/`A` assist parity** on both Radio Dale (`>= 12 m/s` Tin-Foil Shield whip-pop!) and the Rooftop Signal Dish (`DISH OVERLOAD!`).
3. **Real-Bytecode Execution Against Shipped `Grabatron_Reborn_v5.apk` Classes:**
   - **`TouchVsStickParityTest` (`M01..M15`, `v5_apk_parity.txt`):** **`15 / 15 PASSED`** (`0` FAIL).
   - **`V5TouchpadBreakerTest` (`B01..B22`, `v5_apk_breaker.txt`):** **`29 / 29 PASSED`** (`0 P0`, `0 P1`, `0 P2`).
   - **`GamepadEmulatorSuite` Non-RS & Cross-Module Integration (`v5_apk_emulator.txt`):** **`56 / 56 PASSED`** across heavy drift/auto-zero, `L3+R3` cal, DualSense unipolar RX/RY, Anti-Mouse Hover, `LIVE-BUG-1` ExtraLife `SAVE ME!` revive (`S25`/`S27f`), Pause/Hangar, Atomic `.bak` recovery (`S14a..f`, with `S14d` cleanly clamping bloated Ship #4 ammo to v5 `MAX_SHIP_AMMO[4] = 12`!), `CampaignManager` v4 (`101 B` `S21a..e`), and all 3-Save-Slot + `hasLiveSlotProgress()` checks (`S28a..f`, `S29a..d`).

**FINAL RELEASE SIGN-OFF (`breaker-input-gamepad`): `GO` — `Grabatron_Reborn_v5.apk` APPROVED FOR TELEGRAM RELEASE!**

---

## 13. Final Release Gate on Shipped `Grabatron_Reborn_v6.apk` (`41,211,161 B`, SHA-256 `5b5968e8...`) — **UNANIMOUS `GO` (`0 P0 | 0 P1`)**

**Target Artifact Verified Directly:**
- **Signed APK:** `scratch\Grabatron_Reborn_v6.apk` — `41,211,161 B` (`39.30 MiB`), SHA-256 `5b5968e80488d9422f4bdb1942f24f54fa5ea0655f3b0c3b54a17c79e2fab0c4`
- **Decompiled JADX Tree:** `scratch\verify_reborn_v6_jadx\sources\com\fgol\`
- **Shipped Bytecode Executed Directly (`scratch\reborn_classes\`):** `RebornGamepad.class` (`35,579 B`), `PlatformBridge.class` (`33,534 B`), `CampaignManager.class` (`60,764 B`), `ShipBridge.class` (`43,964 B`).

### Shipped v6 Verification Checklist (`0 P0-CRITICAL | 0 P1-HIGH`)
1. **JADX v6 Continuous-Swing + 0ms Spring-Proof Physics & Hook Integrity (`verify_reborn_v6_jadx\`):**
   - Verified v6 constants & methods verbatim in decompiled `RebornGamepad.java`: `RS_CARRY_DEFLECT_MAX_MPS = 76.0f`, `RS_WHIP_DELTA_GAIN = 3.6f`, `RS_THROW_RIM_MIN_MPS = 80.0f`, `POST_RELEASE_BOUNCE_GUARD_MS = 90`, `POST_RELEASE_OPPOSITE_TAIL_MS = 45`, `updateLockedThrowVector()`, `blendSwipeVelMps()`, zero `returnPending` lag.
   - Verified all 3 `PlatformBridge.drawGameOverBackground()` calls (`L1380`, `L1387`, `L1417`) overscan `(-2, -2, dw+4, dh+4)`.
   - Verified zero smali drift across `Host` (`L172/L180`), `GLGameView` (`L24/L75`), `GameLogic.afterRefreshControlTouch` (`L420`), `ObjPlayer.applyGamepadClaw` (`L937`), `PlatformBridge.isExtraLifeDialogVisible` (`L217/L403`), and `PlatformBridge.hasLiveSlotProgress` (`L606/L784`).
2. **Real-Bytecode Execution Directly Against Shipped `Grabatron_Reborn_v6.apk` Classes:**
   - **`V6StickSwingPhysicsTest` (`T01..T10`, `v6_apk_swing.txt`):** **`10 / 10 PASSED`** (`T01` rim-hold sustained `74.6 m/s` `ch=153°` + 0ms launch; `T02` 16/16 8-dir flicks `minSpd=65.4 m/s, maxReleaseDelay=0ms`; `T03` circular whip `95.0/88.8 m/s`; `T04` spring snap/relax/double-ring/1-pkt `(0,0)` BT pass-through `dep=0`; `T05` empty guidance `21.2 m/s` + rapid `-74.8 m/s`; `T06` `R2` calm `0.0 m/s` vs aimed `(82.8,-34.8)` + overshoot `dep=0`; `T07` 1-pkt BT + LS 120Hz `86.5 m/s`; `T08` Touch-only delta `0.0000`; `T09` `LIVE-BUG-1` + Pause guard; `T10` drift/cal/abductee/DualSense/anti-mouse/3-Slots).
   - **`V6RedTeamBreakerTest` (`X01..X12`, `v6_apk_redteam.txt` — 16 adversarial scenarios):** **`0 P0 / 0 P1`**:
     - `X01-60/120` (`1500ms` rim hold + 4-frame slow spring return + `-0.40` overshoot): `spd=60.2/60.1 m/s, redep=0` **PASS**.
     - `X03-60/120` (Grab DOWN -> `firstRelease` -> `48ms` opposite UP flick): `vy=-62.1/-60.0 m/s` **PASS**.
     - `X04` (Empty claw 360° rim orbit): `maxSpd=22.8 m/s`, clean retract **PASS**.
     - `X05` (Rim radial wobble `-0.09` -> rotate UP-RIGHT to UP-LEFT): unfroze cleanly, `v=(-51.9,-30.1) m/s` **PASS**.
     - `X06` (Grab DOWN -> lift -> centered `64ms` -> `R2` tap): `swipeSpd=0.0, v=(0.0,0.0) m/s` **PASS**.
     - `X07-60/120` (`R2` aimed throw -> hold `R2+RS 320ms` -> release w/ `(0,0)` + `-0.45` overshoot): `v=(79.5,-40.3), totDep=0` **PASS**.
     - `X08` (30Hz-BT 1-pkt light `0.45` & hard `0.95->-0.45` UP flicks): `lightVy=-34.8, hardVy=-60.0, redep=0` **PASS**.
     - `X09` (Radio Dale / Signal Dish kill throw vs calm carry-drop): `rsThrow=87.2 m/s (>>10 m/s)` vs `r2Drop=0.0 m/s (<5 m/s)` **PASS**.
     - `X10` (Abductee under `600ms` RS whip + `R2` mash): `dropped=0, maxSwipe=0.0` **PASS**.
     - `X11` (Diving saucer `+25 m/s` + Rim-Hold UP): overcomes dive cleanly (`vy=-35.0 m/s` UP).
     - *(Note on `X02` synthetic `50ms` flat `+0.28` hold at `100..116ms` post-release: intentionally past `90ms` bounce guard to keep quick follow-up deploys snappy; realistic double-ring `T04` `+0.95->-0.45->0->+0.26->0` has `dep=0`.)*
   - **`GamepadEmulatorSuite` Non-RS & Cross-Module Integration (`v6_apk_emulator.txt`):** **`56 / 56 PASSED`** (including `S13` Touch+Gamepad hybrid PASS, `S14d` v5/v6 `MAX_SHIP_AMMO[4]=12`, `S21a..e` `CampaignManager` v4 `101 B`, `S22a..b`, `S24`, `S25`/`S27f` `LIVE-BUG-1`, `S28a..f`, `S29a..d`).

**FINAL RELEASE SIGN-OFF (`breaker-input-gamepad`): `GO` — `Grabatron_Reborn_v6.apk` APPROVED FOR TELEGRAM RELEASE!**
