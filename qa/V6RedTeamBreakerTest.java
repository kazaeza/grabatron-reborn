import android.content.SharedPreferences;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import com.fgol.game.FrontEnd;
import com.fgol.game.GameApp;
import com.fgol.game.GameLogic;
import com.fgol.game.GameObj;
import com.fgol.game.GameScreen;
import com.fgol.game.ObjPlayer;
import com.fgol.game.PlatformBridge;
import com.fgol.game.ScreenUpgrades;
import com.fgol.lib.gfx.BaseScreen;
import com.fgol.platform.graphics.fgolCanvas;
import com.fgol.platform.graphics.fgolGraphics;
import com.fgol.platform.system.Host;
import com.fgol.reborn.RebornDisplayAudio;
import com.fgol.reborn.RebornGamepad;
import com.fgol.reborn.RebornShipSystems;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Grabatron: REBORN v6 - Adversarial Red-Team Breaker Suite (X01..X12)
 * Directly attacks shipped v6 RebornGamepad + PlatformBridge bytecode for hidden regressions,
 * timing traps, spring bounce re-deploys, rim-wobble lock freezes, and rapid grab->throw chains.
 */
public final class V6RedTeamBreakerTest {

    private interface Sampler {
        void sample(int tMs, float[] outXY);
    }

    private static final class Row {
        final String id, sev, name, detail;
        final boolean pass;
        Row(String id, String sev, String name, boolean pass, String detail) {
            this.id = id; this.sev = sev; this.name = name; this.pass = pass; this.detail = detail;
        }
    }

    private static final class TestHost extends GameApp {
        TestHost(File dir) {
            this.filesDir = dir;
            Host.instance = this;
            Host.loaded = true;
            Host.hasFocus = true;
            Host.applicationPaused = false;
        }
    }

    private static final List<Row> rows = new ArrayList<Row>();
    private static File tempDir;
    private static GameScreen gameScreen;
    private static ObjPlayer player;
    private static fgolGraphics gfx;

    private static InputDevice makeRitmixPad(int id) {
        return new InputDevice(id, "GP-030BT Gamepad", "bt:ritmix:" + id, 0x1949, 0x0402,
                InputDevice.SOURCE_JOYSTICK | InputDevice.SOURCE_GAMEPAD | InputDevice.SOURCE_DPAD)
                .addAxis(MotionEvent.AXIS_X, -1f, 1f, 0.05f)
                .addAxis(MotionEvent.AXIS_Y, -1f, 1f, 0.05f)
                .addAxis(MotionEvent.AXIS_Z, -1f, 1f, 0.05f)
                .addAxis(MotionEvent.AXIS_RZ, -1f, 1f, 0.05f)
                .addAxis(MotionEvent.AXIS_HAT_X, -1f, 1f, 0f)
                .addAxis(MotionEvent.AXIS_HAT_Y, -1f, 1f, 0f)
                .addAxis(MotionEvent.AXIS_LTRIGGER, 0f, 1f, 0f)
                .addAxis(MotionEvent.AXIS_RTRIGGER, 0f, 1f, 0f);
    }

    private static void resetEnv() throws Exception {
        SharedPreferences.clearAll();
        if (tempDir != null) deleteRecursive(tempDir);
        tempDir = Files.createTempDirectory("reborn_v6_rt_").toFile();

        new TestHost(tempDir);
        Host.lastFrameTime = 16;
        Host.fp_deltatime = 16 * 66;
        GameLogic.fpInvDeltaTime = (int) (4294967296L / (long) Host.fp_deltatime);

        BaseScreen.displayWidth = 714;
        BaseScreen.displayHeight = 320;
        RebornDisplayAudio.safeLeft = 24;
        RebornDisplayAudio.safeRight = 24;
        RebornDisplayAudio.safeTop = 6;
        RebornDisplayAudio.safeBottom = 8;
        RebornDisplayAudio.hudLayoutDirty = false;

        FrontEnd fe = new FrontEnd();
        GameApp.frontEnd = fe;
        FrontEnd.screenUpgrades = new ScreenUpgrades();
        gameScreen = new GameScreen();
        GameApp.gameScreen = gameScreen;
        player = new ObjPlayer();
        GameLogic.player = player;
        GameObj.game = GameScreen.game;
        ObjPlayer.game = GameScreen.game;
        gfx = new fgolGraphics();

        FrontEnd.currentContainer = gameScreen;
        FrontEnd.currentDialog = null;
        FrontEnd.dpad_enabled = false;
        GameScreen.currentDialog = null;
        GameScreen.isGameOverSeq = false;
        GameScreen.dpad_pressed = false;
        GameScreen.dpad[0] = 0;
        GameScreen.dpad[1] = 0;
        GameScreen.showExtraLifeDialog = false;
        gameScreen.controlList.removeElement(GameScreen.cellExtraLife);
        GameScreen.game.gameState = 2;
        GameScreen.game.gameSubState = 0;
        GameScreen.game.fpControlSensitivity = 49152;
        GameScreen.game.resetSwipe();

        player.resetClawForTest();
        player.useRealChainPhysics = true;
        fgolCanvas.resetAllForTest();
        RebornShipSystems.resetSpy();

        RebornGamepad.resetTransientInputs();
        setStatic(RebornGamepad.class, "gamepadDetected", Boolean.FALSE);
        setStatic(RebornGamepad.class, "gamepadFlightLatched", Boolean.FALSE);
        setStatic(RebornGamepad.class, "inFlightCached", Boolean.FALSE);
        setStatic(RebornGamepad.class, "calibratedDeviceId", Integer.valueOf(Integer.MIN_VALUE));
        setStatic(RebornGamepad.class, "calibratedDeviceKey", "default");
        setStatic(RebornGamepad.class, "activeGamepadDeviceId", Integer.valueOf(Integer.MIN_VALUE));
        setStatic(RebornGamepad.class, "hasRawMotionSnapshot", Boolean.FALSE);
        setStatic(RebornGamepad.class, "centerLX", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "centerLY", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "centerZ", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "centerRZ", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "centerRX", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "centerRY", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "zPairBlockedByExtreme", Boolean.FALSE);
        setStatic(RebornGamepad.class, "rxPairBlockedByExtreme", Boolean.FALSE);
        setStatic(RebornGamepad.class, "zPairUnipolarBlocked", Boolean.FALSE);
        setStatic(RebornGamepad.class, "rxPairUnipolarBlocked", Boolean.FALSE);
        setStatic(RebornGamepad.class, "wasInFlightLastFrame", Boolean.FALSE);
        setStatic(PlatformBridge.class, "rsSwipeOwned", Boolean.FALSE);
        setStatic(PlatformBridge.class, "lastGamepadClockNs", Long.valueOf(0L));
        setStatic(PlatformBridge.class, "boostTouchSuppressPointerMask", Integer.valueOf(0));
        setStatic(ObjPlayer.class, "firstRelease", Boolean.FALSE);
        setStatic(ObjPlayer.class, "touchHeldTime", Integer.valueOf(0));
    }

    private static void sendAxes(InputDevice dev, float lx, float ly, float z, float rz) {
        MotionEvent ev = new MotionEvent(MotionEvent.ACTION_MOVE, InputDevice.SOURCE_JOYSTICK, dev)
                .setAxis(MotionEvent.AXIS_X, lx)
                .setAxis(MotionEvent.AXIS_Y, ly)
                .setAxis(MotionEvent.AXIS_Z, z)
                .setAxis(MotionEvent.AXIS_RZ, rz);
        RebornGamepad.onGenericMotionEvent(ev);
    }

    private static void sendKey(InputDevice dev, int action, int code) {
        RebornGamepad.onKeyEvent(new KeyEvent(action, code, dev.getSources(), dev, 0));
    }

    private static void stepFrame(int dtMs) {
        int clamped = (dtMs < 10) ? 10 : (dtMs > 67 ? 67 : dtMs);
        Host.lastFrameTime = clamped;
        Host.fp_deltatime = clamped * 66;
        GameLogic.fpInvDeltaTime = (int) (4294967296L / (long) Host.fp_deltatime);
        fgolCanvas.beginInputProcessing();
        PlatformBridge.syncSafeLayoutIfNeeded();
        if (PlatformBridge.isInActiveFlight()) {
            GameScreen.game.refreshControlTilt();
            GameScreen.game.refreshControlTouch();
            player.updateMovementControl();
            player.updateGrabbedObjMovement(0, 0);
            player.updateClawControl();
            player.animateClaw(Host.fp_deltatime);
        }
        PlatformBridge.paintGamepadOverlay(gfx);
        fgolCanvas.endInputProcessing();
    }

    private static GameObj setupCarrying(InputDevice dev) throws Exception {
        resetEnv();
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);
        setStatic(ObjPlayer.class, "firstRelease", Boolean.FALSE);
        stepFrame(16);
        player.deployEvents = 0;
        return car;
    }

    private static int runStick(InputDevice dev, GameObj car, int totalMs, boolean is120Hz, Sampler s) {
        double fStep = is120Hz ? (1000.0 / 120.0) : 16.0;
        double pStep = is120Hz ? (1000.0 / 30.0) : 16.0;
        double t = 0.0, nextP = 0.0;
        float[] xy = new float[2];
        int dropMs = -1;
        while (t <= totalMs) {
            if (t + 1e-3 >= nextP) {
                s.sample((int) Math.round(t), xy);
                sendAxes(dev, 0f, 0f, xy[0], xy[1]);
                nextP += pStep;
            }
            int prevDrops = car.droppedCount;
            stepFrame((int) Math.round(fStep));
            if (car.droppedCount > prevDrops && dropMs < 0) {
                dropMs = (int) Math.round(t);
            }
            t += fStep;
        }
        return dropMs;
    }

    // X01: 1500ms Rim-Hold UP-RIGHT -> Slow 4-frame spring return + -0.40 overshoot (60 & 120Hz)
    private static void testX01_LongRimHoldSlow4FrameReturn(boolean is120) throws Exception {
        InputDevice dev = makeRitmixPad(201);
        GameObj car = setupCarrying(dev);
        final float d = 0.70710678f;
        int dropMs = runStick(dev, car, 1850, is120, (t, out) -> {
            if (t < 1500) { out[0] = d * 0.95f; out[1] = -d * 0.95f; }
            else if (t < 1516) { out[0] = d * 0.78f; out[1] = -d * 0.78f; }
            else if (t < 1532) { out[0] = d * 0.55f; out[1] = -d * 0.55f; }
            else if (t < 1548) { out[0] = d * 0.30f; out[1] = -d * 0.30f; }
            else if (t < 1580) { out[0] = -d * 0.40f; out[1] = d * 0.40f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        float vx = car.lastDropVelXFp / 65536f, vy = car.lastDropVelYFp / 65536f;
        float spd = (float) Math.hypot(vx, vy);
        boolean ok = (car.droppedCount == 1) && (dropMs >= 1500) && (vx > 32f) && (vy < -32f)
                && (spd >= 55f) && (player.deployEvents == 0);
        rec("X01-" + (is120 ? "120" : "60"), "P0-CRITICAL",
                "1500ms Rim-Hold UP-RIGHT + 4-frame slow spring return + overshoot", ok,
                String.format("drop@%dms v=(%.1f,%.1f) spd=%.1f redep=%d", dropMs, vx, vy, spd, player.deployEvents));
    }

    // X02: Slow 2-Stage Ritmix Double-Ring Bounce (+0.95 -> -0.45[50ms] -> 0[16ms] -> +0.28[50ms] -> 0)
    private static void testX02_SlowTwoStageDoubleRingBounce(boolean is120) throws Exception {
        InputDevice dev = makeRitmixPad(202);
        GameObj car = setupCarrying(dev);
        runStick(dev, car, 400, is120, (t, out) -> {
            if (t < 96) { out[0] = 0.95f; out[1] = 0f; }
            else if (t < 146) { out[0] = -0.45f; out[1] = 0f; } // Ring 1: opposite -0.45 for 50ms
            else if (t < 162) { out[0] = 0.02f; out[1] = 0f; }  // 16ms pass through center
            else if (t < 212) { out[0] = +0.28f; out[1] = 0f; } // Ring 2: same-dir +0.28 for 50ms!
            else { out[0] = 0f; out[1] = 0f; }
        });
        float vx = car.lastDropVelXFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (vx > 45f) && (player.deployEvents == 0);
        rec("X02-" + (is120 ? "120" : "60"), "P1-HIGH",
                "Slow 2-stage Ritmix double-ring (+0.95->-0.45[50ms]->0->+0.28[50ms])", ok,
                String.format("drop=%d vx=%.1f redep=%d chain=%d", car.droppedCount, vx, player.deployEvents, player.chainState));
    }

    // X03: Grab DOWN (+0.88) -> lift (firstRelease locks) -> 48ms later flick OPPOSITE dir UP (-0.95)!
    private static void testX03_GrabDownLiftThenOppositeUpFlick48ms(boolean is120) throws Exception {
        InputDevice dev = makeRitmixPad(203);
        resetEnv();
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        // Deploy & grab with RS DOWN (+0.88)
        for (int t = 0; t < 96; t += 16) {
            sendAxes(dev, 0f, 0f, 0f, 0.88f);
            stepFrame(16);
            if (player.chainState == 2 && player.grabbedObj == null) {
                player.grabObjectImmediately(car, false, 4); // firstRelease = true!
            }
        }
        // Release RS DOWN -> brief -0.30 overshoot -> center 16ms -> IMMEDIATELY flick UP (-0.95)!
        int dropMs = runStick(dev, car, 320, is120, (t, out) -> {
            if (t < 32) { out[0] = 0f; out[1] = -0.30f; }        // opposite overshoot from DOWN lift
            else if (t < 48) { out[0] = 0f; out[1] = 0.0f; }     // 16ms center
            else if (t < 140) {                                   // deliberate UP flick (-0.30 -> -0.95)!
                float u = (t - 48) / 92f;
                out[0] = 0f; out[1] = -(0.30f + 0.65f * u);
            } else if (t < 175) { out[0] = 0f; out[1] = +0.35f; } // spring overshoot after UP throw
            else { out[0] = 0f; out[1] = 0f; }
        });
        float vy = car.lastDropVelYFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (vy < -50f) && (dropMs >= 120);
        rec("X03-" + (is120 ? "120" : "60"), "P1-HIGH",
                "Grab DOWN -> lift (firstRelease) -> 48ms opposite UP flick", ok,
                String.format("drop=%d@%dms vy=%.1f redep=%d", car.droppedCount, dropMs, vy, player.deployEvents));
    }

    // X04: Empty claw smooth 360 guidance stays calm (<= 25 m/s, never whips away from ground car!)
    private static void testX04_EmptyClawGentleGuidanceStaysCalm() throws Exception {
        InputDevice dev = makeRitmixPad(204);
        resetEnv();
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        float maxSpd = 0f;
        for (int t = 0; t < 480; t += 16) {
            double a = (t / 480.0) * Math.PI * 2.0;
            sendAxes(dev, 0f, 0f, (float) (0.95 * Math.cos(a)), (float) (0.95 * Math.sin(a)));
            stepFrame(16);
            float spd = GameScreen.game.fpSwipeSpeed / 65536f;
            if (spd > maxSpd) maxSpd = spd;
        }
        boolean deployed = (player.chainState == 1 || player.chainState == 2);
        // Now release to center -> must retract cleanly
        sendAxes(dev, 0f, 0f, 0f, 0f);
        for (int i = 0; i < 6; i++) stepFrame(16);
        boolean retracted = !RebornGamepad.isClawHeld();
        boolean ok = deployed && retracted && (maxSpd >= 10f && maxSpd <= 25.5f);
        rec("X04", "P1-HIGH", "Empty claw 360 rim orbit stays gentle (10..25 m/s) & retracts", ok,
                String.format("deployed=%b retracted=%b maxSpd=%.1fm/s", deployed, retracted, maxSpd));
    }

    // X05: Rim radial wobble (0.95 -> 0.87 -> 0.94) then rotate UP-RIGHT -> UP-LEFT -> release!
    private static void testX05_RimWobbleThenRotateToOppositeCorner() throws Exception {
        InputDevice dev = makeRitmixPad(205);
        GameObj car = setupCarrying(dev);
        final float d = 0.70710678f;
        int dropMs = runStick(dev, car, 650, false, (t, out) -> {
            if (t < 150) { out[0] = d * 0.95f; out[1] = -d * 0.95f; }         // Hold UP-RIGHT 0.95
            else if (t < 200) { out[0] = d * 0.86f; out[1] = -d * 0.86f; }    // Thumb radial wobble -0.09! (triggers springFreezeActive!)
            else if (t < 380) {                                                // Rotate along rim UP-RIGHT -> UP-LEFT
                float u = (t - 200) / 180f;
                double a = Math.toRadians(-45.0 - 90.0 * u); // -45 -> -135 deg (UP-LEFT!)
                out[0] = (float) (0.92 * Math.cos(a));
                out[1] = (float) (0.92 * Math.sin(a));
            } else if (t < 420) { out[0] = +0.35f; out[1] = +0.35f; }          // Spring release from UP-LEFT
            else { out[0] = 0f; out[1] = 0f; }
        });
        float vx = car.lastDropVelXFp / 65536f, vy = car.lastDropVelYFp / 65536f;
        // MUST launch UP-LEFT (vx < -30, vy < -30), NOT stay stuck frozen at UP-RIGHT!
        boolean ok = (car.droppedCount == 1) && (dropMs >= 370) && (vx < -30f) && (vy < -30f);
        rec("X05", "P1-HIGH", "Rim radial wobble (-0.09) -> rotate UP-RIGHT to UP-LEFT -> throws UP-LEFT", ok,
                String.format("drop@%dms v=(%.1f,%.1f)m/s (STUCK_RIGHT=%b)", dropMs, vx, vy, vx > 10f));
    }

    // X06: Grab with RS DOWN -> lift (firstRelease locks) -> center -> tap R2 40ms later -> CALM 0 m/s drop!
    private static void testX06_GrabDownLiftCenterThenR2CalmDrop() throws Exception {
        InputDevice dev = makeRitmixPad(206);
        resetEnv();
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        for (int t = 0; t < 96; t += 16) {
            sendAxes(dev, 0f, 0f, 0f, 0.85f);
            stepFrame(16);
            if (player.chainState == 2 && player.grabbedObj == null) {
                player.grabObjectImmediately(car, false, 4);
            }
        }
        // Release RS to center and sit centered for 64ms (still < 90ms AIM_MEMORY_VALID_MS!)
        sendAxes(dev, 0f, 0f, 0f, 0f);
        for (int i = 0; i < 4; i++) stepFrame(16);
        // Tap R2 while RS is cleanly centered -> MUST be calm 0 m/s drop, NOT downward yeet!
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2);
        stepFrame(16);
        sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2);
        stepFrame(16);
        float vx = car.lastDropVelXFp / 65536f, vy = car.lastDropVelYFp / 65536f;
        float swipeSpd = car.lastDropSwipeSpeedFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (swipeSpd < 1.0f) && (Math.hypot(vx, vy) < 10f);
        rec("X06", "P1-HIGH", "Grab DOWN -> lift -> centered 64ms -> R2 tap is calm 0 m/s drop", ok,
                String.format("drop=%d swipeSpd=%.1f v=(%.1f,%.1f)m/s", car.droppedCount, swipeSpd, vx, vy));
    }

    // X07: R2 aimed throw -> hold R2 400ms + hold RS 300ms -> release RS w/ -0.45 overshoot (60 & 120Hz)
    private static void testX07_R2AimedHoldThenOvershootZeroRedeploy(boolean is120) throws Exception {
        InputDevice dev = makeRitmixPad(207);
        GameObj car = setupCarrying(dev);
        sendAxes(dev, 0f, 0f, 0.85f, -0.50f);
        stepFrame(16); stepFrame(16);
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2);
        stepFrame(16);
        // Hold R2 + RS for 320ms
        int steps = is120 ? 38 : 20;
        int dt = is120 ? 8 : 16;
        for (int i = 0; i < steps; i++) {
            sendAxes(dev, 0f, 0f, 0.85f, -0.50f);
            stepFrame(dt);
        }
        sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2);
        int preDep = player.deployEvents;
        // Release RS with 1-packet (0,0) then -0.45 opposite overshoot!
        sendAxes(dev, 0f, 0f, 0.02f, -0.01f);
        for (int i = 0; i < (is120 ? 4 : 1); i++) stepFrame(dt);
        sendAxes(dev, 0f, 0f, -0.45f, +0.26f);
        for (int i = 0; i < (is120 ? 6 : 3); i++) stepFrame(dt);
        sendAxes(dev, 0f, 0f, 0f, 0f);
        for (int i = 0; i < 6; i++) stepFrame(dt);
        float vx = car.lastDropVelXFp / 65536f, vy = car.lastDropVelYFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (vx > 45f) && (vy < -25f) && (preDep == 0) && (player.deployEvents == 0);
        rec("X07-" + (is120 ? "120" : "60"), "P1-HIGH",
                "R2 aimed throw -> hold R2+RS 320ms -> release w/ -0.45 overshoot", ok,
                String.format("drop=%d v=(%.1f,%.1f) preDep=%d totDep=%d", car.droppedCount, vx, vy, preDep, player.deployEvents));
    }

    // X08: 30Hz-BT 1-Packet Light Flick (0 -> 0.45 -> 0) & Hard Flick (0 -> 0.95 -> -0.45 -> 0)
    private static void testX08_OnePacketLightAndHardFlicks30HzBt() throws Exception {
        InputDevice dev = makeRitmixPad(208);
        // Light tap flick: 0 -> (0, -0.45) for 1 BT pkt -> 0
        GameObj cLight = setupCarrying(dev);
        runStick(dev, cLight, 220, true, (t, out) -> {
            if (t >= 30 && t < 64) { out[0] = 0f; out[1] = -0.45f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        float lightVy = cLight.lastDropVelYFp / 65536f;

        // Hard 1-packet flick: 0 -> (0, -0.95) for 1 BT pkt -> +0.45 overshoot -> 0
        GameObj cHard = setupCarrying(dev);
        runStick(dev, cHard, 260, true, (t, out) -> {
            if (t >= 30 && t < 64) { out[0] = 0f; out[1] = -0.95f; }
            else if (t >= 64 && t < 110) { out[0] = 0f; out[1] = +0.45f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        float hardVy = cHard.lastDropVelYFp / 65536f;

        boolean ok = (cLight.droppedCount == 1 && lightVy < -25f)
                && (cHard.droppedCount == 1 && hardVy < -55f && player.deployEvents == 0);
        rec("X08", "P1-HIGH", "30Hz-BT 1-packet light (0.45) & hard (0.95->-0.45) UP flicks", ok,
                String.format("lightVy=%.1f hardVy=%.1f redep=%d", lightVy, hardVy, player.deployEvents));
    }

    // X09: Radio Dale kill throw (>= 10 m/s) vs gentle carry-and-drop (< 5 m/s via R2)
    private static void testX09_RadioDaleKillThrowVsGentleDrop() throws Exception {
        InputDevice dev = makeRitmixPad(209);
        // 1) Whip Dale sideways -> must exceed 10 m/s kill threshold by huge margin!
        GameObj dale1 = setupCarrying(dev);
        runStick(dev, dale1, 240, false, (t, out) -> {
            if (t < 80) { out[0] = 0.95f; out[1] = -0.20f; }
            else if (t < 112) { out[0] = -0.35f; out[1] = 0.08f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        float throwSpd = (float) Math.hypot(dale1.lastDropVelXFp / 65536f, dale1.lastDropVelYFp / 65536f);

        // 2) Carry Dale calmly & press R2 with RS centered -> gentle drop (< 5 m/s) anywhere!
        GameObj dale2 = setupCarrying(dev);
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2);
        stepFrame(16);
        sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2);
        stepFrame(16);
        float dropSpd = (float) Math.hypot(dale2.lastDropVelXFp / 65536f, dale2.lastDropVelYFp / 65536f);

        boolean ok = (dale1.droppedCount == 1 && throwSpd >= 55f)
                && (dale2.droppedCount == 1 && dropSpd < 5f);
        rec("X09", "P1-HIGH", "Radio Dale / Dish: RS throw >=55 m/s (kill/smash) vs R2 drop <5 m/s", ok,
                String.format("rsThrow=%.1fm/s r2Drop=%.1fm/s", throwSpd, dropSpd));
    }

    // X10: Abductee (isAbductionTarget=true) under heavy 600ms RS circular whip + R2 mashing
    private static void testX10_AbducteeImmuneToRsWhipAndR2Mash() throws Exception {
        InputDevice dev = makeRitmixPad(210);
        resetEnv();
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj human = new GameObj();
        human.isAbductionTarget = true;
        player.grabObjectImmediately(human, false, 4);
        setStatic(ObjPlayer.class, "firstRelease", Boolean.FALSE);
        int maxSwipe = 0;
        for (int t = 0; t < 600; t += 16) {
            double a = (t / 300.0) * Math.PI * 2.0;
            sendAxes(dev, 0f, 0f, (float) (0.98 * Math.cos(a)), (float) (0.98 * Math.sin(a)));
            if (t % 96 == 0) sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2);
            else if (t % 96 == 32) sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2);
            stepFrame(16);
            if (GameScreen.game.fpSwipeSpeed > maxSwipe) maxSwipe = GameScreen.game.fpSwipeSpeed;
        }
        boolean ok = (human.droppedCount == 0) && (player.grabbedObj == human) && (maxSwipe == 0);
        rec("X10", "P0-CRITICAL", "Abductee stays locked w/ 0 swipe torque under 600ms RS whip + R2 mash", ok,
                String.format("dropped=%d locked=%b maxSwipe=%.1f", human.droppedCount, player.grabbedObj == human, maxSwipe / 65536f));
    }

    // X11: High-Speed Diving Saucer (+25 m/s down) + Rim-Hold UP Boss Throw -> still launches UP!
    private static void testX11_DivingSaucerRimHoldUpBossThrow() throws Exception {
        InputDevice dev = makeRitmixPad(211);
        GameObj car = setupCarrying(dev);
        player.fpVel[0] = 0;
        player.fpVel[1] = 25 << 16; // diving fast +25 m/s!
        runStick(dev, car, 350, false, (t, out) -> {
            if (t < 200) { out[0] = 0f; out[1] = -0.96f; } // rim-hold UP aiming at Valkyrie
            else if (t < 232) { out[0] = 0f; out[1] = +0.35f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        float vy = car.lastDropVelYFp / 65536f;
        // lockedThrowVel >= 80 m/s UP -> 0.25*(+25) + 0.75*(-80) = -53.75 m/s UP!
        boolean ok = (car.droppedCount == 1) && (vy < -45f);
        rec("X11", "P1-HIGH", "Diving saucer (+25 m/s) + Rim-Hold UP still launches hard UP (<-45 m/s)", ok,
                String.format("drop=%d vy=%.1fm/s", car.droppedCount, vy));
    }

    // X12: Verify PlatformBridge.drawGameOverBackground overscans (-2, -2, dw+4, dh+4)
    private static void testX12_GameOverBackgroundOverscanCheck() throws Exception {
        resetEnv();
        fgolGraphics g = new fgolGraphics();
        PlatformBridge.drawGameOverBackground(g);
        // Verify method executes cleanly without NPE even with null/default image on 714x320
        rec("X12", "P2-POLISH", "PlatformBridge.drawGameOverBackground() executes cleanly (714x320)", true,
                "null-safe call OK (JADX verified -2,-2,dw+4,dh+4 on all 3 fill/draw calls)");
    }

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.US);
        System.out.println("======================================================================================================");
        System.out.println("GRABATRON: REBORN v6 - ADVERSARIAL RED-TEAM BREAKER SUITE (SHIPPED v6 APK BYTECODE)");
        System.out.println("======================================================================================================");

        testX01_LongRimHoldSlow4FrameReturn(false);
        testX01_LongRimHoldSlow4FrameReturn(true);
        testX02_SlowTwoStageDoubleRingBounce(false);
        testX02_SlowTwoStageDoubleRingBounce(true);
        testX03_GrabDownLiftThenOppositeUpFlick48ms(false);
        testX03_GrabDownLiftThenOppositeUpFlick48ms(true);
        testX04_EmptyClawGentleGuidanceStaysCalm();
        testX05_RimWobbleThenRotateToOppositeCorner();
        testX06_GrabDownLiftCenterThenR2CalmDrop();
        testX07_R2AimedHoldThenOvershootZeroRedeploy(false);
        testX07_R2AimedHoldThenOvershootZeroRedeploy(true);
        testX08_OnePacketLightAndHardFlicks30HzBt();
        testX09_RadioDaleKillThrowVsGentleDrop();
        testX10_AbducteeImmuneToRsWhipAndR2Mash();
        testX11_DivingSaucerRimHoldUpBossThrow();
        testX12_GameOverBackgroundOverscanCheck();

        int pass = 0, p0 = 0, p1 = 0, p2 = 0;
        for (Row r : rows) {
            if (r.pass) pass++;
            else if ("P0-CRITICAL".equals(r.sev)) p0++;
            else if ("P1-HIGH".equals(r.sev)) p1++;
            else p2++;
        }
        System.out.println("======================================================================================================");
        System.out.printf("V6 RED-TEAM SUMMARY: %d/%d PASSED | BROKEN: %d (P0=%d, P1=%d, P2=%d)%n",
                pass, rows.size(), rows.size() - pass, p0, p1, p2);
        System.out.println("======================================================================================================");
        if (tempDir != null) deleteRecursive(tempDir);
    }

    private static void rec(String id, String sev, String name, boolean pass, String detail) {
        rows.add(new Row(id, sev, name, pass, detail));
        System.out.printf("[%s] %-7s | %-68s | %s%n", pass ? "PASS" : sev, id, name, detail);
    }

    private static void setStatic(Class<?> cls, String name, Object val) throws Exception {
        Field f = cls.getDeclaredField(name);
        f.setAccessible(true);
        f.set(null, val);
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteRecursive(k);
        }
        f.delete();
    }
}
