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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Grabatron: REBORN v5 - Ruthless Red-Team Breaker Suite for 1:1 Virtual Touchpad Right Stick.
 * Targets real-world Ritmix GP-030BT + 120Hz Pixel 10 Pro edge cases NOT covered by clean unit parity tests.
 */
public final class V5TouchpadBreakerTest {

    static final class TestHost extends GameApp {
        TestHost(File dir) {
            this.filesDir = dir;
            Host.instance = this;
            Host.loaded = true;
            Host.hasFocus = true;
            Host.applicationPaused = false;
        }
    }

    static final class Row {
        final String id, sev, name, detail;
        final boolean pass;
        Row(String id, String sev, String name, boolean pass, String detail) {
            this.id = id; this.sev = sev; this.name = name; this.pass = pass; this.detail = detail;
        }
    }

    interface Sampler { void sample(int tMs, float[] outXY); }

    private static final List<Row> rows = new ArrayList<Row>();
    private static TestHost host;
    private static FrontEnd frontEnd;
    private static GameScreen gameScreen;
    private static ObjPlayer player;
    private static fgolGraphics gfx;
    private static File tempDir;

    private static InputDevice makeRitmixPad(int id) {
        return new InputDevice(id, "GP-030BT", "bt:ritmix:gp030bt:" + id, 0x1949, 0x0402,
                InputDevice.SOURCE_JOYSTICK | InputDevice.SOURCE_GAMEPAD
                        | InputDevice.SOURCE_DPAD | InputDevice.SOURCE_KEYBOARD)
                .addAxis(MotionEvent.AXIS_X, -1f, 1f, 0.08f)
                .addAxis(MotionEvent.AXIS_Y, -1f, 1f, 0.08f)
                .addAxis(MotionEvent.AXIS_Z, -1f, 1f, 0.08f)
                .addAxis(MotionEvent.AXIS_RZ, -1f, 1f, 0.08f)
                .addAxis(MotionEvent.AXIS_HAT_X, -1f, 1f, 0f)
                .addAxis(MotionEvent.AXIS_HAT_Y, -1f, 1f, 0f)
                .addAxis(MotionEvent.AXIS_LTRIGGER, 0f, 1f, 0f)
                .addAxis(MotionEvent.AXIS_RTRIGGER, 0f, 1f, 0f);
    }

    private static void resetEnv() throws Exception {
        SharedPreferences.clearAll();
        if (tempDir != null) deleteRecursive(tempDir);
        tempDir = new File(System.getProperty("java.io.tmpdir"), "grabatron_v5_breaker_" + System.nanoTime());
        tempDir.mkdirs();

        host = new TestHost(tempDir);
        BaseScreen.displayWidth = 714;
        BaseScreen.displayHeight = 320;
        RebornDisplayAudio.safeLeft = 24;
        RebornDisplayAudio.safeRight = 24;
        RebornDisplayAudio.safeTop = 6;
        RebornDisplayAudio.safeBottom = 8;
        RebornDisplayAudio.hudLayoutDirty = false;

        frontEnd = new FrontEnd();
        GameApp.frontEnd = frontEnd;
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
        GameScreen.dpad[0] = 0; GameScreen.dpad[1] = 0;
        GameScreen.showExtraLifeDialog = false;
        gameScreen.controlList.removeElement(GameScreen.cellExtraLife);
        GameScreen.ctrlMenu.clipRect.x0 = 666; GameScreen.ctrlMenu.clipRect.y0 = 6;
        GameScreen.ctrlMenu.clipRect.w = 40; GameScreen.ctrlMenu.clipRect.h = 40;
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
        setStatic(RebornGamepad.class, "activeGamepadDeviceId", Integer.valueOf(Integer.MIN_VALUE));
        setStatic(RebornGamepad.class, "activeGamepadName", null);
        setStatic(RebornGamepad.class, "activeGamepadVidPid", Integer.valueOf(0));
        setStatic(RebornGamepad.class, "calibratedDeviceId", Integer.valueOf(Integer.MIN_VALUE));
        setStatic(RebornGamepad.class, "calibratedDeviceKey", "default");
        setStatic(RebornGamepad.class, "hasRawMotionSnapshot", Boolean.FALSE);
        setStatic(RebornGamepad.class, "zPairBlockedByExtreme", Boolean.FALSE);
        setStatic(RebornGamepad.class, "rxPairBlockedByExtreme", Boolean.FALSE);
        setStatic(RebornGamepad.class, "zPairUnipolarBlocked", Boolean.FALSE);
        setStatic(RebornGamepad.class, "rxPairUnipolarBlocked", Boolean.FALSE);
        setStatic(RebornGamepad.class, "centerLX", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "centerLY", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "centerZ", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "centerRZ", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "centerRX", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "centerRY", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "wasInFlightLastFrame", Boolean.FALSE);
        setStatic(RebornGamepad.class, "cursorVisible", Boolean.FALSE);
        setStatic(RebornGamepad.class, "toastTimerMs", Integer.valueOf(0));
        setStatic(PlatformBridge.class, "rsSwipeOwned", Boolean.FALSE);
        setStatic(PlatformBridge.class, "lastGamepadClockNs", Long.valueOf(0L));
        setStatic(PlatformBridge.class, "boostTouchSuppressPointerMask", Integer.valueOf(0));
    }

    private static void sendAxes(InputDevice dev, float lx, float ly, float z, float rz) {
        MotionEvent ev = new MotionEvent(MotionEvent.ACTION_MOVE, InputDevice.SOURCE_JOYSTICK, dev)
                .setAxis(MotionEvent.AXIS_X, lx)
                .setAxis(MotionEvent.AXIS_Y, ly)
                .setAxis(MotionEvent.AXIS_Z, z)
                .setAxis(MotionEvent.AXIS_RZ, rz);
        RebornGamepad.onGenericMotionEvent(ev);
    }

    private static void sendKey(InputDevice dev, int action, int keyCode) {
        RebornGamepad.onKeyEvent(new KeyEvent(action, keyCode, dev.getSources(), dev, 0));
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
        int dropTimeMs = -1;
        while (t <= totalMs) {
            if (t + 1e-3 >= nextP) {
                s.sample((int) Math.round(t), xy);
                sendAxes(dev, 0f, 0f, xy[0], xy[1]);
                nextP += pStep;
            }
            int prevDrops = car.droppedCount;
            stepFrame((int) Math.round(fStep));
            if (car.droppedCount > prevDrops && dropTimeMs < 0) {
                dropTimeMs = (int) Math.round(t);
            }
            t += fStep;
        }
        return dropTimeMs;
    }

    // B01: Cross-Center Slingshot (Slow windup LEFT 250ms -> whip hard RIGHT -> release)
    private static void testB01_CrossCenterSlingshotSlowWindup(boolean is120) throws Exception {
        InputDevice dev = makeRitmixPad(101);
        GameObj car = setupCarrying(dev);
        int dropMs = runStick(dev, car, 650, is120, (t, out) -> {
            if (t < 260) { out[0] = -0.90f; out[1] = 0f; }
            else if (t < 370) {
                float u = (t - 260) / 110.0f;
                out[0] = -0.90f + 1.88f * u; // whip hard LEFT -> RIGHT
                out[1] = 0f;
            } else if (t < 405) { out[0] = -0.35f; out[1] = 0f; } // overshoot
            else { out[0] = 0f; out[1] = 0f; }
        });
        float vx = car.lastDropVelXFp / 65536f, vy = car.lastDropVelYFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (vx > 45f) && (dropMs >= 350);
        rec("B01-" + (is120 ? "120" : "60"), "P1-HIGH",
                "Cross-center slingshot (260ms left hold -> whip RIGHT)", ok,
                String.format("drop@%dms v=(%.1f,%.1f)m/s (DEAD_DROP_AT_WINDUP=%b)", dropMs, vx, vy, dropMs < 320));
    }

    // B02: Cross-Center Slingshot (Quick windup LEFT 60ms -> whip hard RIGHT -> release)
    private static void testB02_CrossCenterSlingshotQuickWindup(boolean is120) throws Exception {
        InputDevice dev = makeRitmixPad(102);
        GameObj car = setupCarrying(dev);
        int dropMs = runStick(dev, car, 500, is120, (t, out) -> {
            if (t < 65) {
                float u = t / 65.0f;
                out[0] = -(0.15f + 0.78f * u); out[1] = 0f;
            } else if (t < 175) {
                float u = (t - 65) / 110.0f;
                out[0] = -0.93f + 1.91f * u; // whip hard RIGHT
                out[1] = 0f;
            } else if (t < 210) { out[0] = -0.35f; out[1] = 0f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        float vx = car.lastDropVelXFp / 65536f, vy = car.lastDropVelYFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (vx > 45f);
        rec("B02-" + (is120 ? "120" : "60"), "P0-CRITICAL",
                "Quick slingshot (65ms left windup -> whip RIGHT, NO 180 backfire)", ok,
                String.format("drop@%dms v=(%.1f,%.1f)m/s (BACKFIRED_LEFT=%b)", dropMs, vx, vy, vx < -15f));
    }

    // B03: Vertical Boss Slingshot (Pull DOWN 75ms -> whip straight UP at flying boss -> release)
    private static void testB03_VerticalBossSlingshotDownToUp(boolean is120) throws Exception {
        InputDevice dev = makeRitmixPad(103);
        GameObj car = setupCarrying(dev);
        int dropMs = runStick(dev, car, 500, is120, (t, out) -> {
            if (t < 75) {
                float u = t / 75.0f;
                out[0] = 0f; out[1] = 0.15f + 0.78f * u; // pull DOWN
            } else if (t < 185) {
                float u = (t - 75) / 110.0f;
                out[0] = 0f; out[1] = 0.93f - 1.91f * u; // whip straight UP at boss!
            } else if (t < 220) { out[0] = 0f; out[1] = +0.35f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        float vx = car.lastDropVelXFp / 65536f, vy = car.lastDropVelYFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (vy < -45f);
        rec("B03-" + (is120 ? "120" : "60"), "P0-CRITICAL",
                "Boss vertical slingshot (pull DOWN -> whip UP, NO ground slam)", ok,
                String.format("drop@%dms v=(%.1f,%.1f)m/s (SLAMMED_DOWN=%b)", dropMs, vx, vy, vy > 15f));
    }

    // B04: Natural Human Plastic-Rim Dwell (50ms, 85ms, 105ms, 130ms) after fast UP flick before lift
    private static void testB04_PlasticRimDwellCurve() throws Exception {
        int[] dwells = { 50, 85, 105, 130 };
        StringBuilder sb = new StringBuilder();
        boolean allOk = true;
        for (int dw : dwells) {
            InputDevice dev = makeRitmixPad(104 + dw);
            GameObj car = setupCarrying(dev);
            final int dwell = dw;
            runStick(dev, car, 450, false, (t, out) -> {
                if (t <= 70) {
                    float u = t / 70.0f;
                    out[0] = 0f; out[1] = -(0.12f + 0.88f * u);
                } else if (t <= 70 + dwell) {
                    out[0] = 0f; out[1] = -1.0f; // Thumb resting at plastic rim
                } else if (t <= 70 + dwell + 32) {
                    out[0] = 0f; out[1] = +0.35f;
                } else {
                    out[0] = 0f; out[1] = 0f;
                }
            });
            float vy = car.lastDropVelYFp / 65536f;
            sb.append(String.format("dwell%dms=%.1f ", dwell, vy));
            if (dwell <= 105 && vy > -45f) allOk = false;
        }
        rec("B04", "P1-HIGH", "Plastic-rim dwell after fast UP flick (50..130ms, 60Hz)", allOk, sb.toString().trim());
    }

    // B05: Coarse-ADC 30Hz BT RS while flying smoothly with 60Hz / 120Hz Left Stick (rsMotionPacketSeq decay attack!)
    private static void testB05_FlyingWithLeftStickQuantizedRsDecay(boolean is120) throws Exception {
        InputDevice dev = makeRitmixPad(110);
        // Baseline: UP-RIGHT flick with LS stationary (packets only at 30Hz)
        GameObj carBase = setupCarrying(dev);
        final float d = 0.70710678f;
        runStick(dev, carBase, 300, is120, (t, out) -> {
            if (t <= 90) { float u = t / 90f; float m = 0.12f + 0.88f * u; out[0] = d * m; out[1] = -d * m; }
            else if (t <= 125) { out[0] = -d * 0.35f; out[1] = d * 0.35f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        float baseSpd = (float) Math.hypot(carBase.lastDropVelXFp / 65536f, carBase.lastDropVelYFp / 65536f);

        // Adversarial: EXACT same 30Hz-quantized RS values, EXCEPT Left Stick moves every single 8ms/16ms frame!
        GameObj carLs = setupCarrying(dev);
        double fStep = is120 ? 8.3333 : 16.0;
        double rsStep = 33.3333; // 30Hz quantized RS ADC!
        double t = 0.0, nextRs = 0.0;
        float curZ = 0f, curRZ = 0f;
        while (t <= 300.0) {
            if (t + 1e-6 >= nextRs) {
                if (t <= 90) { float u = (float)(t / 90.0); float m = 0.12f + 0.88f * u; curZ = d * m; curRZ = -d * m; }
                else if (t <= 125) { curZ = -d * 0.35f; curRZ = d * 0.35f; }
                else { curZ = 0f; curRZ = 0f; }
                nextRs += rsStep;
            }
            // Left stick smoothly steering every frame -> generates MotionEvent with unchanged curZ/curRZ!
            float lx = (float) Math.sin(t * 0.015) * 0.85f;
            float ly = (float) Math.cos(t * 0.015) * 0.40f;
            sendAxes(dev, lx, ly, curZ, curRZ);
            stepFrame((int) Math.round(fStep));
            t += fStep;
        }
        float lsVx = carLs.lastDropVelXFp / 65536f, lsVy = carLs.lastDropVelYFp / 65536f;
        float lsSpd = (float) Math.hypot(lsVx, lsVy);
        float ratio = (baseSpd > 1f) ? (lsSpd / baseSpd) : 0f;
        boolean ok = (carLs.droppedCount == 1) && (ratio >= 0.78f) && (lsSpd >= 55f);
        rec("B05-" + (is120 ? "120" : "60"), "P1-HIGH",
                "Flying w/ LS every frame + 30Hz quantized RS flick (rsMotionPacketSeq)", ok,
                String.format("baseSpd=%.1f vs withLS=%.1f m/s (ratio=%.2f, v=(%.1f,%.1f))",
                        baseSpd, lsSpd, ratio, lsVx, lsVy));
    }

    // B06: Realistic Human Elliptical/Breathing Circular Whip (r varies 0.99 <-> 0.71!)
    private static void testB06_HumanEllipticalWobblingCircleWhip(boolean is120) throws Exception {
        InputDevice dev = makeRitmixPad(112);
        GameObj car = setupCarrying(dev);
        final int dur = 680;
        final double a0 = Math.toRadians(380.0), a1 = Math.toRadians(20.0);
        int dropMs = runStick(dev, car, dur + 180, is120, (t, out) -> {
            if (t <= dur) {
                double u = t / (double) dur;
                double a = a0 + (a1 - a0) * u;
                // Natural thumb wobble: radius breathes between 0.99 and 0.71 twice per rev!
                double r = 0.85 + 0.14 * Math.cos(2.0 * a);
                out[0] = (float) (r * Math.cos(a));
                out[1] = (float) (r * Math.sin(a));
            } else if (t <= dur + 32) {
                out[0] = -0.30f; out[1] = -0.10f;
            } else {
                out[0] = 0f; out[1] = 0f;
            }
        });
        float vx = car.lastDropVelXFp / 65536f, vy = car.lastDropVelYFp / 65536f;
        boolean earlyDrop = (dropMs >= 0 && dropMs < dur - 35);
        // Geometric tangent of r(a)=0.85+0.14*cos(2a) at a=20 deg has vx > 40, vy < -18; main hazard is early false-drop!
        boolean ok = !earlyDrop && (car.droppedCount == 1) && (vy < -18f) && (vx > 40f);
        rec("B06-" + (is120 ? "120" : "60"), "P1-HIGH",
                "Elliptical/wobbling human circular whip (r=0.71..0.99, no early drop)", ok,
                String.format("drop@%dms(exp>=%d) v=(%.1f,%.1f)m/s ch=%.0f",
                        dropMs, dur - 35, vx, vy, player.chainPeakAbsDeg));
    }

    // B07: Diagonal UP-LEFT Boss Throw & DOWN-LEFT Slam (symmetry check)
    private static void testB07_UpLeftAndDownLeftSymmetry(boolean is120) throws Exception {
        InputDevice dev = makeRitmixPad(114);
        final float d = 0.70710678f;
        GameObj c1 = setupCarrying(dev);
        runStick(dev, c1, 260, is120, (t, out) -> {
            if (t <= 80) { float m = 0.10f + 0.90f * (t / 80f); out[0] = -d * m; out[1] = -d * m; }
            else if (t <= 112) { out[0] = d * 0.35f; out[1] = d * 0.35f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        float vx1 = c1.lastDropVelXFp / 65536f, vy1 = c1.lastDropVelYFp / 65536f;

        GameObj c2 = setupCarrying(dev);
        runStick(dev, c2, 260, is120, (t, out) -> {
            if (t <= 80) { float m = 0.10f + 0.90f * (t / 80f); out[0] = -d * m; out[1] = d * m; }
            else if (t <= 112) { out[0] = d * 0.35f; out[1] = -d * 0.35f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        float vx2 = c2.lastDropVelXFp / 65536f, vy2 = c2.lastDropVelYFp / 65536f;

        boolean ok = (c1.droppedCount == 1 && vx1 < -40f && vy1 < -40f)
                && (c2.droppedCount == 1 && vx2 < -40f && vy2 > 40f);
        rec("B07-" + (is120 ? "120" : "60"), "P1-HIGH",
                "Diagonal UP-LEFT & DOWN-LEFT symmetry", ok,
                String.format("UL=(%.1f,%.1f) DL=(%.1f,%.1f)", vx1, vy1, vx2, vy2));
    }

    // B08: Rapid Grab -> Release (overshoot) -> Immediate UP Flick 100ms Later -> Re-Grab -> Second Flick!
    private static void testB08_RapidGrabReleaseImmediateFlickChain() throws Exception {
        InputDevice dev = makeRitmixPad(116);
        resetEnv();
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car1 = new GameObj();
        // 0..100ms: push RS down to deploy & grab car1
        for (int t = 0; t < 100; t += 16) {
            sendAxes(dev, 0f, 0f, 0f, 0.85f);
            stepFrame(16);
            if (player.chainState == 2 && player.grabbedObj == null) {
                player.grabObjectImmediately(car1, false, 4);
            }
        }
        // 100..150ms: lift RS with +0.35 overshoot -> settles at 150ms
        sendAxes(dev, 0f, 0f, 0f, -0.35f); stepFrame(16); stepFrame(16);
        sendAxes(dev, 0f, 0f, 0f, 0f); stepFrame(16); stepFrame(16); // only 32ms settled (<48ms!)
        // 164..244ms: IMMEDIATELY flick UP (64ms after lift!)
        for (int t = 0; t <= 80; t += 16) {
            float m = 0.15f + 0.85f * (t / 80f);
            sendAxes(dev, 0f, 0f, 0f, -m);
            stepFrame(16);
        }
        sendAxes(dev, 0f, 0f, 0f, +0.35f); stepFrame(16); stepFrame(16);
        sendAxes(dev, 0f, 0f, 0f, 0f);
        for (int i = 0; i < 6; i++) stepFrame(16);

        float vy1 = car1.lastDropVelYFp / 65536f;
        boolean ok = (car1.droppedCount == 1) && (vy1 < -50f);
        rec("B08", "P1-HIGH", "Rapid Grab -> Release -> Immediate UP flick 64ms later", ok,
                String.format("car1(drop=%d vy=%.1fm/s)", car1.droppedCount, vy1));
    }

    // B09: Empty-Claw Explicit R2 Tap 64ms AFTER RS Throw While RS Still Bouncing!
    private static void testB09_ExplicitR2DeployDuringPostThrowRsBounce() throws Exception {
        InputDevice dev = makeRitmixPad(118);
        GameObj car = setupCarrying(dev);
        // Fast UP flick & release -> enters bounceGuardTimerMs = 240!
        for (int t = 0; t <= 80; t += 16) {
            sendAxes(dev, 0f, 0f, 0f, -(0.12f + 0.88f * (t / 80f)));
            stepFrame(16);
        }
        sendAxes(dev, 0f, 0f, 0f, +0.30f); stepFrame(16); // released!
        // Retract claw cleanly to chainState == 0 (or test immediate R2 tap during bounce!)
        player.chainState = 0; player.clawState = 0;
        sendAxes(dev, 0f, 0f, 0f, +0.25f); stepFrame(16);
        sendAxes(dev, 0f, 0f, 0f, -0.18f); stepFrame(16);
        // Now 48ms after release, player explicitly presses R2 to deploy claw for next target!
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2);
        stepFrame(16);
        sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2);
        stepFrame(16);
        boolean deployed = (player.chainState == 1 || player.chainState == 2);
        rec("B09", "P2-POLISH", "Explicit R2 deploy 48ms after RS throw during RS bounce", deployed,
                String.format("chainState=%d deployed=%b", player.chainState, deployed));
    }

    // B10: Straight UP & Sideways RIGHT flicks while saucer DIVING FAST (+25 m/s downward!)
    private static void testB10_ThrowsWhileSaucerDivingFast25Mps() throws Exception {
        InputDevice dev = makeRitmixPad(120);
        // 1) Fast straight UP flick while diving +25 m/s
        GameObj cUp = setupCarrying(dev);
        player.fpVel[1] = 25 << 16;
        runStick(dev, cUp, 260, false, (t, out) -> {
            if (t <= 80) { out[0] = 0f; out[1] = -(0.12f + 0.88f * (t / 80f)); }
            else if (t <= 112) { out[0] = 0f; out[1] = 0.35f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        float upVy = cUp.lastDropVelYFp / 65536f;

        // 2) Medium straight UP flick (140ms) while diving +25 m/s
        GameObj cMed = setupCarrying(dev);
        player.fpVel[1] = 25 << 16;
        runStick(dev, cMed, 300, false, (t, out) -> {
            if (t <= 140) { out[0] = 0f; out[1] = -(0.12f + 0.88f * (t / 140f)); }
            else if (t <= 172) { out[0] = 0f; out[1] = 0.35f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        float medVy = cMed.lastDropVelYFp / 65536f;

        // 3) Sideways RIGHT flick while diving +25 m/s
        GameObj cSide = setupCarrying(dev);
        player.fpVel[1] = 25 << 16;
        runStick(dev, cSide, 260, false, (t, out) -> {
            if (t <= 80) { out[0] = 0.12f + 0.88f * (t / 80f); out[1] = 0f; }
            else if (t <= 112) { out[0] = -0.35f; out[1] = 0f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        float sideVx = cSide.lastDropVelXFp / 65536f, sideVy = cSide.lastDropVelYFp / 65536f;

        // Vanilla release math: 0.25*clawVel(+25) + 0.75*swipeVel(-75) = -50.0 m/s exact!
        boolean ok = (cUp.droppedCount == 1 && upVy <= -49.0f)
                && (cMed.droppedCount == 1 && medVy <= -35.0f)
                && (cSide.droppedCount == 1 && sideVx > 55f);
        rec("B10", "P1-HIGH", "UP & RIGHT flicks while saucer diving fast (+25 m/s)", ok,
                String.format("fastUpVy=%.1f medUpVy=%.1f side=(%.1f,%.1f)", upVy, medVy, sideVx, sideVy));
    }

    // B11: Grab with RS + NEVER Lift -> Giant 180 deg Whip -> Lift (firstRelease interaction check)
    private static void testB11_GrabHoldAndWhipWithoutIntermediateLift() throws Exception {
        InputDevice dev = makeRitmixPad(122);
        resetEnv();
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        // Deploy & grab while holding RS DOWN (+0.90) -> firstRelease is TRUE!
        for (int t = 0; t < 100; t += 16) {
            sendAxes(dev, 0f, 0f, 0f, 0.90f);
            stepFrame(16);
            if (player.chainState == 2 && player.grabbedObj == null) {
                player.grabObjectImmediately(car, true, 5);
            }
        }
        // Without releasing RS, sweep fast 180 deg arc around rim (90 deg -> -90 deg = UP!) and lift!
        for (int t = 0; t <= 220; t += 16) {
            double a = Math.toRadians(90.0 - 180.0 * (t / 220.0));
            sendAxes(dev, 0f, 0f, (float)(0.92 * Math.cos(a)), (float)(0.92 * Math.sin(a)));
            stepFrame(16);
        }
        sendAxes(dev, 0f, 0f, 0f, +0.35f); stepFrame(16);
        sendAxes(dev, 0f, 0f, 0f, 0f);
        for (int i = 0; i < 6; i++) stepFrame(16);

        // Exact 1:1 vanilla ObjPlayer.firstRelease behavior: first lift unlocks grab without dropping!
        boolean ok = (car.droppedCount == 0 && player.grabbedObj == car);
        rec("B11", "P2-POLISH", "Grab-hold -> immediate 180deg whip -> lift (vanilla firstRelease behavior)", ok,
                String.format("dropped=%d stillClamped=%b firstRelSwallowed=%b",
                        car.droppedCount, player.grabbedObj == car, car.droppedCount == 0));
    }

    // B12: Burst/Jittery 30Hz BT Packets on 120Hz Display (alternating 8ms / 58ms gaps!)
    private static void testB12_JitteryBurstBtPacketsOn120Hz() throws Exception {
        InputDevice dev = makeRitmixPad(124);
        GameObj car = setupCarrying(dev);
        int[] pktTimes = { 0, 8, 66, 74, 132, 140, 198 };
        float[] pktY   = { -0.15f, -0.35f, -0.96f, -0.50f, +0.35f, 0f, 0f };
        int pIdx = 0;
        for (int f = 0; f < 30; f++) {
            int t = (int) Math.round(f * 8.3333);
            while (pIdx < pktTimes.length && t >= pktTimes[pIdx]) {
                sendAxes(dev, 0f, 0f, 0f, pktY[pIdx]);
                pIdx++;
            }
            stepFrame(8);
        }
        float vy = car.lastDropVelYFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (vy < -45f) && (player.deployEvents == 0);
        rec("B12", "P1-HIGH", "Jittery burst BT packets (8ms/58ms) on 120Hz display", ok,
                String.format("dropped=%d vy=%.1fm/s redeploy=%d", car.droppedCount, vy, player.deployEvents));
    }

    // B13: R2 Deploy -> Grab -> Lift R2 -> Immediate RS Flick UP 48ms Later!
    private static void testB13_R2DeployGrabLiftThenImmediateRsFlickUp() throws Exception {
        InputDevice dev = makeRitmixPad(126);
        resetEnv();
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2);
        for (int i = 0; i < 6; i++) {
            stepFrame(16);
            if (player.chainState == 2 && player.grabbedObj == null) {
                player.grabObjectImmediately(car, true, 5);
            }
        }
        sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2);
        stepFrame(16); stepFrame(16); stepFrame(16); // 48ms later!
        boolean stillCarryingAfterR2Lift = (player.grabbedObj == car && car.droppedCount == 0);
        // Immediate RS flick UP!
        runStick(dev, car, 220, false, (t, out) -> {
            if (t <= 80) { out[0] = 0f; out[1] = -(0.12f + 0.88f * (t / 80f)); }
            else if (t <= 112) { out[0] = 0f; out[1] = +0.35f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        float vy = car.lastDropVelYFp / 65536f;
        boolean ok = stillCarryingAfterR2Lift && (car.droppedCount == 1) && (vy < -55f);
        rec("B13", "P1-HIGH", "R2 deploy -> grab -> lift R2 -> immediate RS flick UP (48ms)", ok,
                String.format("keptAfterR2=%b dropped=%d vy=%.1fm/s", stillCarryingAfterR2Lift, car.droppedCount, vy));
    }

    // B14: Slow Gentle Thumb Relaxation to Center (-2.6 u/s < SPRING_FREEZE_RADIAL_VEL=-3.2!) -> MUST NOT THROW BACKWARD!
    private static void testB14_SlowGentleThumbRelaxationNoBackwardThrow() throws Exception {
        InputDevice dev = makeRitmixPad(128);
        GameObj car = setupCarrying(dev);
        // Push RIGHT (+0.90), hold 250ms, then gently relax thumb back to center over 340ms (-2.65 u/s)!
        runStick(dev, car, 700, false, (t, out) -> {
            if (t < 250) { out[0] = 0.90f; out[1] = 0f; }
            else if (t < 590) {
                float u = (t - 250) / 340.0f;
                out[0] = 0.90f * (1.0f - u); // gentle -2.65 u/s relaxation!
                out[1] = 0f;
            } else {
                out[0] = 0f; out[1] = 0f;
            }
        });
        float vx = car.lastDropVelXFp / 65536f;
        // On a calm relaxation after holding steady RIGHT, must drop gently (|vx| < 10 m/s), NEVER yeet LEFT at -30 m/s!
        boolean ok = (car.droppedCount == 1) && (vx > -12.0f);
        rec("B14", "P1-HIGH", "Gentle thumb relaxation (-2.65 u/s) MUST NOT throw backward!", ok,
                String.format("dropped=%d launchVx=%.1fm/s (BACKWARD_YEET=%b)", car.droppedCount, vx, vx < -15f));
    }

    // B15: Fast Grab + Instant RS Flick During clawState == 1 (closing anim, 5 frames!)
    private static void testB15_ClawState1InstantR2VsRsLift() throws Exception {
        InputDevice dev = makeRitmixPad(130);
        resetEnv();
        sendAxes(dev, 0f, 0f, 0f, -0.95f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, false, 5); // clawState == 1!
        setStatic(ObjPlayer.class, "firstRelease", Boolean.FALSE);
        stepFrame(16);
        // Tap R2 while clawState == 1 -> MUST promote & launch UP!
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2);
        stepFrame(16);
        sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2);
        stepFrame(16);
        float vy = car.lastDropVelYFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (vy < -55f);
        rec("B15", "P1-HIGH", "R2 quick-throw during clawState==1 closing anim launches UP", ok,
                String.format("dropped=%d vy=%.1fm/s", car.droppedCount, vy));
    }

    // B16: Holding R2 Through Throw + Moving RS Must Never Double-Deploy or Stick
    private static void testB16_HoldR2ThroughThrowNeverDoubleDeploys() throws Exception {
        InputDevice dev = makeRitmixPad(132);
        GameObj car = setupCarrying(dev);
        sendAxes(dev, 0f, 0f, 0.85f, -0.50f);
        for (int i = 0; i < 6; i++) stepFrame(16);
        player.deployEvents = 0;
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2);
        for (int i = 0; i < 25; i++) stepFrame(16); // Hold R2 400ms!
        sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2);
        sendAxes(dev, 0f, 0f, 0f, 0f);
        for (int i = 0; i < 10; i++) stepFrame(16);
        boolean ok = (car.droppedCount == 1) && (player.deployEvents == 0);
        rec("B16", "P1-HIGH", "Holding R2 400ms through throw never double-deploys", ok,
                String.format("dropped=%d extraDeploys=%d", car.droppedCount, player.deployEvents));
    }

    // B17: Heavy Drift (-0.35, +0.18) Auto-Zero + Full-Speed Asymmetric UP-RIGHT Flick!
    private static void testB17_HeavyDriftAutoZeroAndAsymFlick() throws Exception {
        InputDevice dev = makeRitmixPad(134);
        resetEnv();
        // Connect with resting drift (-0.35, +0.18) on BOTH sticks!
        sendAxes(dev, -0.35f, +0.18f, -0.35f, +0.18f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);
        setStatic(ObjPlayer.class, "firstRelease", Boolean.FALSE);
        stepFrame(16);
        boolean calmAtRest = !RebornGamepad.isVirtualFingerDown() && GameScreen.game.fpSwipeSpeed == 0;
        // Flick UP-RIGHT from drifted rest (-0.35, +0.18) to raw (+0.95, -0.95) and spring back to drifted rest (-0.35, +0.18)!
        runStick(dev, car, 260, false, (t, out) -> {
            if (t <= 80) {
                float u = t / 80f;
                out[0] = -0.35f + 1.30f * u;
                out[1] = +0.18f - 1.13f * u;
            } else if (t <= 112) {
                out[0] = -0.70f; out[1] = +0.50f; // overshoot around drifted center!
            } else {
                out[0] = -0.35f; out[1] = +0.18f; // drifted rest
            }
        });
        float vx = car.lastDropVelXFp / 65536f, vy = car.lastDropVelYFp / 65536f;
        boolean ok = calmAtRest && (car.droppedCount == 1) && (vx > 40f) && (vy < -40f) && (player.deployEvents == 0);
        rec("B17", "P0-CRITICAL", "Heavy drift (-0.35,+0.18) auto-zero + asym UP-RIGHT flick + bounce", ok,
                String.format("calm=%b drop=%d v=(%.1f,%.1f) redep=%d", calmAtRest, car.droppedCount, vx, vy, player.deployEvents));
    }

    // B18: Ultra-fast 70ms Cross-Center Slingshot (1-packet cross-zero jump on 30Hz BT!)
    private static void testB18_UltraFast70msSlingshot1PacketCrossZero(boolean is120) throws Exception {
        InputDevice dev = makeRitmixPad(135);
        GameObj car = setupCarrying(dev);
        int dropMs = runStick(dev, car, 420, is120, (t, out) -> {
            if (t < 65) {
                float u = t / 65.0f;
                out[0] = -(0.15f + 0.78f * u); out[1] = 0f; // quick windup LEFT to -0.93
            } else if (t < 135) {
                float u = (t - 65) / 70.0f; // fast 70ms whip LEFT -> RIGHT (-0.93 -> +0.98 = 27.3 u/s!)
                out[0] = -0.93f + 1.91f * u;
                out[1] = 0f;
            } else if (t < 170) {
                out[0] = -0.35f; out[1] = 0f; // spring bounce
            } else {
                out[0] = 0f; out[1] = 0f;
            }
        });
        float vx = car.lastDropVelXFp / 65536f, vy = car.lastDropVelYFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (vx > 45f) && (dropMs >= 120);
        rec("B18-" + (is120 ? "120" : "60"), "P0-CRITICAL",
                "Ultra-fast 70ms slingshot (1-pkt cross-zero on 30Hz BT!)", ok,
                String.format("drop@%dms v=(%.1f,%.1f)m/s (BACKFIRED=%b)", dropMs, vx, vy, vx < -10f));
    }

    // B19: Heavy Double-Ringing Ritmix Spring Bounce (+0.95 -> -0.46 -> 0.0 -> +0.34 -> -0.18 -> 0)
    private static void testB19_DoubleRingingSpringBounceZeroRedeploy() throws Exception {
        InputDevice dev = makeRitmixPad(137);
        GameObj car = setupCarrying(dev);
        for (int t = 0; t <= 80; t += 16) {
            sendAxes(dev, 0f, 0f, 0.12f + 0.88f * (t / 80f), 0f);
            stepFrame(16);
        }
        // Ring 1: -0.46 overshoot -> center 16ms -> Ring 2: +0.34 (same dir!) -> -0.18 -> 0.0
        float[] ring = { -0.46f, -0.38f, 0.04f, +0.34f, +0.26f, -0.18f, 0.0f, 0.0f, 0.0f };
        for (float rx : ring) {
            sendAxes(dev, 0f, 0f, rx, 0f);
            stepFrame(16);
        }
        float vx = car.lastDropVelXFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (vx > 55f) && (player.deployEvents == 0);
        rec("B19", "P1-HIGH", "Double-ringing Ritmix spring (+0.95->-0.46->0->+0.34->0)", ok,
                String.format("drop=%d vx=%.1fm/s redeploy=%d chain=%d", car.droppedCount, vx, player.deployEvents, player.chainState));
    }

    // B20: returnPending Abort Back to Same Rim (+0.90 -> +0.52 -> +0.95 -> lift)
    private static void testB20_ReturnPendingAbortSameRimReengage() throws Exception {
        InputDevice dev = makeRitmixPad(139);
        GameObj car = setupCarrying(dev);
        int dropMs = runStick(dev, car, 420, false, (t, out) -> {
            if (t < 80) { out[0] = 0.20f + 0.72f * (t / 80f); out[1] = 0f; }
            else if (t < 112) { out[0] = 0.50f; out[1] = 0f; } // dip inward -> triggers returnPending!
            else if (t < 192) { out[0] = 0.50f + 0.48f * ((t - 112) / 80f); out[1] = 0f; } // re-push RIGHT!
            else if (t < 224) { out[0] = -0.35f; out[1] = 0f; } // lift + overshoot
            else { out[0] = 0f; out[1] = 0f; }
        });
        float vx = car.lastDropVelXFp / 65536f;
        // Half-span re-push (+0.50 -> +0.98 in 80ms) yields proportional ~32.6 m/s in exact vanilla math; key check is NO early drop!
        boolean ok = (car.droppedCount == 1) && (dropMs >= 180) && (vx > 28f);
        rec("B20", "P1-HIGH", "returnPending abort back to same rim (+0.92->+0.50->+0.98)", ok,
                String.format("drop@%dms(exp>=180) vx=%.1fm/s", dropMs, vx));
    }

    // B21: R2 Aimed Throw -> Keep Holding RS 300ms (past bounceGuard) -> Release RS w/ -0.42 Overshoot!
    private static void testB21_R2ThrowHoldRs300msThenReleaseOvershoot() throws Exception {
        InputDevice dev = makeRitmixPad(141);
        GameObj car = setupCarrying(dev);
        sendAxes(dev, 0f, 0f, 0.85f, -0.40f);
        stepFrame(16); stepFrame(16);
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2);
        stepFrame(16);
        sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2);
        // Keep holding RS steady for 300ms (past 240ms bounceGuardTimerMs!)
        for (int t = 0; t < 300; t += 16) {
            sendAxes(dev, 0f, 0f, 0.85f, -0.40f);
            stepFrame(16);
        }
        int deploysBeforeRelease = player.deployEvents;
        // Now release RS -> spring passes through 0.05 (1 frame!) and overshoots to (-0.42, +0.20)!
        sendAxes(dev, 0f, 0f, 0.05f, -0.02f); stepFrame(16);
        sendAxes(dev, 0f, 0f, -0.42f, +0.20f); stepFrame(16);
        sendAxes(dev, 0f, 0f, -0.25f, +0.10f); stepFrame(16);
        sendAxes(dev, 0f, 0f, 0.0f, 0.0f); stepFrame(16); stepFrame(16);
        boolean ok = (car.droppedCount == 1) && (deploysBeforeRelease == 0) && (player.deployEvents == 0);
        rec("B21", "P1-HIGH", "R2 throw -> hold RS 300ms -> release w/ -0.42 overshoot (0 redeploy)", ok,
                String.format("drop=%d preDep=%d totalDep=%d", car.droppedCount, deploysBeforeRelease, player.deployEvents));
    }

    // B22: Gentle thumb relaxation at 120Hz/30Hz-BT + Rim dwell 220ms drops calmly at 0 m/s
    private static void testB22_GentleRelax120HzAndLongDwellZero() throws Exception {
        InputDevice dev = makeRitmixPad(143);
        GameObj c1 = setupCarrying(dev);
        runStick(dev, c1, 720, true, (t, out) -> {
            if (t < 250) { out[0] = 0.90f; out[1] = 0f; }
            else if (t < 590) { out[0] = 0.90f * (1f - (t - 250) / 340f); out[1] = 0f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        float relaxVx = c1.lastDropVelXFp / 65536f;

        GameObj c2 = setupCarrying(dev);
        runStick(dev, c2, 460, false, (t, out) -> {
            if (t <= 70) { out[0] = 0f; out[1] = -(0.12f + 0.88f * (t / 70f)); }
            else if (t <= 290) { out[0] = 0f; out[1] = -1.0f; } // 220ms rim hold (>185ms taper end!)
            else if (t <= 322) { out[0] = 0f; out[1] = +0.35f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        float dwell220Vy = c2.lastDropVelYFp / 65536f;

        boolean ok = (c1.droppedCount == 1 && Math.abs(relaxVx) < 8f)
                && (c2.droppedCount == 1 && Math.abs(dwell220Vy) < 1f);
        rec("B22", "P1-HIGH", "Gentle relax @120Hz/30Hz-BT + 220ms rim dwell calm 0 m/s drop", ok,
                String.format("relax120Vx=%.1f dwell220Vy=%.1f m/s", relaxVx, dwell220Vy));
    }

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.US);
        System.out.println("======================================================================================================");
        System.out.println("GRABATRON: REBORN v5 - ADVERSARIAL RED-TEAM VIRTUAL TOUCHPAD BREAKER SUITE");
        System.out.println("======================================================================================================");

        testB01_CrossCenterSlingshotSlowWindup(false);
        testB01_CrossCenterSlingshotSlowWindup(true);
        testB02_CrossCenterSlingshotQuickWindup(false);
        testB02_CrossCenterSlingshotQuickWindup(true);
        testB03_VerticalBossSlingshotDownToUp(false);
        testB03_VerticalBossSlingshotDownToUp(true);
        testB04_PlasticRimDwellCurve();
        testB05_FlyingWithLeftStickQuantizedRsDecay(false);
        testB05_FlyingWithLeftStickQuantizedRsDecay(true);
        testB06_HumanEllipticalWobblingCircleWhip(false);
        testB06_HumanEllipticalWobblingCircleWhip(true);
        testB07_UpLeftAndDownLeftSymmetry(false);
        testB07_UpLeftAndDownLeftSymmetry(true);
        testB08_RapidGrabReleaseImmediateFlickChain();
        testB09_ExplicitR2DeployDuringPostThrowRsBounce();
        testB10_ThrowsWhileSaucerDivingFast25Mps();
        testB11_GrabHoldAndWhipWithoutIntermediateLift();
        testB12_JitteryBurstBtPacketsOn120Hz();
        testB13_R2DeployGrabLiftThenImmediateRsFlickUp();
        testB14_SlowGentleThumbRelaxationNoBackwardThrow();
        testB15_ClawState1InstantR2VsRsLift();
        testB16_HoldR2ThroughThrowNeverDoubleDeploys();
        testB17_HeavyDriftAutoZeroAndAsymFlick();
        testB18_UltraFast70msSlingshot1PacketCrossZero(false);
        testB18_UltraFast70msSlingshot1PacketCrossZero(true);
        testB19_DoubleRingingSpringBounceZeroRedeploy();
        testB20_ReturnPendingAbortSameRimReengage();
        testB21_R2ThrowHoldRs300msThenReleaseOvershoot();
        testB22_GentleRelax120HzAndLongDwellZero();

        int pass = 0, p0 = 0, p1 = 0, p2 = 0;
        for (Row r : rows) {
            if (r.pass) pass++;
            else if ("P0-CRITICAL".equals(r.sev)) p0++;
            else if ("P1-HIGH".equals(r.sev)) p1++;
            else p2++;
        }
        System.out.println("======================================================================================================");
        System.out.printf("BREAKER SUMMARY: %d/%d PASSED | BROKEN: %d (P0=%d, P1=%d, P2=%d)%n",
                pass, rows.size(), rows.size() - pass, p0, p1, p2);
        System.out.println("======================================================================================================");
        if (tempDir != null) deleteRecursive(tempDir);
    }

    private static void rec(String id, String sev, String name, boolean pass, String detail) {
        rows.add(new Row(id, sev, name, pass, detail));
        System.out.printf("[%s] %-7s | %-62s | %s%n", pass ? "PASS" : sev, id, name, detail);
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
