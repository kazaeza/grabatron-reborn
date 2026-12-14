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
 * Grabatron: REBORN v6 - Real-Bytecode Right-Stick Continuous-Swing & 0ms Release Physics Suite.
 *
 * Verifies every v6 requirement directly against compiled RebornGamepad + PlatformBridge +
 * exact vanilla ChainLink / ObjPlayer / ObjInteractive physics:
 *   T01: Rim-hold UP-RIGHT sustains >60 m/s indefinitely (no decay to 0) + crisp 0ms launch
 *   T02: 360-deg 8-direction flicks release on exact frame 0 (>= 55 m/s) at 60Hz & 120Hz/30Hz-BT
 *   T03: 360-deg circular wrecking-ball whip (including wobbly human ellipse) builds huge momentum
 *   T04: Physical spring snapback, gentle relaxation & double-ring bounce NEVER throw backwards
 *   T05: Empty claw gentle 10..24 m/s guidance, deploy/retract, firstRelease carry & rapid 75ms re-flick
 *   T06: R2/A centered calm straight-down drop (0 m/s) vs aimed full-power throw + overshoot guard
 *   T07: 30Hz BT 1-packet flick & 120Hz flying with continuous Left Stick packets
 *   T08: Touch-only hybrid (Tilt & D-Pad) -> 0.000 m/s interference while gamepad connected
 *   T09: ExtraLife SAVE ME! revive (LIVE-BUG-1) & Pause->Flight suppression guard
 *   T10: Heavy drift auto-zero, L3+R3 cal, abductee safety, DualSense unipolar, anti-mouse & 3-Slot APIs
 */
public final class V6StickSwingPhysicsTest {

    private interface StickSampler {
        void sample(int tMs, float[] outXY);
    }

    private static final class Row {
        final String id, name, detail;
        final boolean pass;
        Row(String id, String name, boolean pass, String detail) {
            this.id = id; this.name = name; this.pass = pass; this.detail = detail;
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
        tempDir = Files.createTempDirectory("reborn_v6_stick_").toFile();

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
        GameScreen.ctrlMenu.clipRect.x0 = 666;
        GameScreen.ctrlMenu.clipRect.y0 = 6;
        GameScreen.ctrlMenu.clipRect.w = 40;
        GameScreen.ctrlMenu.clipRect.h = 40;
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

    private static int runStick(InputDevice dev, GameObj car, int totalMs, boolean is120Hz, StickSampler s) {
        double fStep = is120Hz ? (1000.0 / 120.0) : 16.0;
        double pStep = is120Hz ? (1000.0 / 30.0) : 16.0;
        double t = 0.0, nextP = 0.0;
        float[] xy = new float[2];
        int dropMs = -1;
        while (t <= totalMs + 1e-6) {
            if (t + 1e-6 >= nextP) {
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

    // T01: Rim-hold UP-RIGHT sustains >60 m/s for 600ms (NEVER decays to 0) + crisp 0ms launch!
    private static void test01_RimHoldSustainsHighSwingAndLaunches() throws Exception {
        final float d = 0.70710678f;
        boolean okAll = true;
        StringBuilder sb = new StringBuilder();

        for (int mode = 0; mode < 2; mode++) {
            boolean is120 = (mode == 1);
            InputDevice dev = makeRitmixPad(201 + mode);
            GameObj car = setupCarrying(dev);
            double fStep = is120 ? (1000.0 / 120.0) : 16.0;
            double pStep = is120 ? (1000.0 / 30.0) : 16.0;
            double t = 0.0, nextP = 0.0;
            float spdAt200 = 0f, spdAt400 = 0f, spdAt600 = 0f;
            int dropMs = -1;

            while (t <= 800.0) {
                if (t + 1e-6 >= nextP) {
                    int ti = (int) Math.round(t);
                    if (ti <= 600) {
                        sendAxes(dev, 0f, 0f, d * 0.98f, -d * 0.98f); // Held at UP-RIGHT plastic rim!
                    } else if (ti <= 635) {
                        sendAxes(dev, 0f, 0f, -d * 0.35f, d * 0.35f); // Physical spring bounce!
                    } else {
                        sendAxes(dev, 0f, 0f, 0f, 0f);
                    }
                    nextP += pStep;
                }
                int prevDrops = car.droppedCount;
                stepFrame((int) Math.round(fStep));
                float curSpd = GameScreen.game.fpSwipeSpeed / 65536.0f;
                if (Math.abs(t - 200.0) <= fStep) spdAt200 = curSpd;
                if (Math.abs(t - 400.0) <= fStep) spdAt400 = curSpd;
                if (Math.abs(t - 590.0) <= fStep) spdAt600 = curSpd;
                if (car.droppedCount > prevDrops && dropMs < 0) {
                    dropMs = (int) Math.round(t);
                }
                t += fStep;
            }
            float vx = car.lastDropVelXFp / 65536.0f;
            float vy = car.lastDropVelYFp / 65536.0f;
            float spd = (float) Math.hypot(vx, vy);
            boolean ok = (spdAt200 > 65f) && (spdAt400 > 65f) && (spdAt600 > 65f)
                    && (player.chainPeakAbsDeg >= 60.0)
                    && (car.droppedCount == 1) && (dropMs >= 600 && dropMs <= 645)
                    && (vx > 35f && vy < -35f && spd >= 55f) && (player.deployEvents == 0);
            if (!ok) okAll = false;
            sb.append(String.format("%s(hold=%.1f/%.1f/%.1f ch=%.0f drop@%dms v=(%.1f,%.1f)) ",
                    is120 ? "120Hz" : "60Hz", spdAt200, spdAt400, spdAt600,
                    player.chainPeakAbsDeg, dropMs, vx, vy));
        }
        rec("T01", "Rim-hold UP-RIGHT sustains >60 m/s (no decay!) + 0ms launch", okAll, sb.toString().trim());
    }

    // T02: 360-degree 8-direction flicks release on EXACT frame 0 (>= 55 m/s) at 60Hz & 120Hz/30Hz-BT
    private static void test02_All360EightDirectionZeroLagFlicks() throws Exception {
        String[] names = { "U", "UR", "R", "DR", "D", "DL", "L", "UL" };
        float[][] dirs = {
            { 0f, -1f }, { 0.7071f, -0.7071f }, { 1f, 0f }, { 0.7071f, 0.7071f },
            { 0f, 1f }, { -0.7071f, 0.7071f }, { -1f, 0f }, { -0.7071f, -0.7071f }
        };
        boolean okAll = true;
        float minLaunchSpd = 999f;
        int maxReleaseDelay = 0;
        String worst = "";

        for (int mode = 0; mode < 2; mode++) {
            boolean is120 = (mode == 1);
            for (int i = 0; i < 8; i++) {
                final float dx = dirs[i][0];
                final float dy = dirs[i][1];
                InputDevice dev = makeRitmixPad(210 + mode * 10 + i);
                GameObj car = setupCarrying(dev);
                int dropMs = runStick(dev, car, 260, is120, (t, out) -> {
                    if (t < 80) {
                        float m = 0.15f + 0.85f * (t / 80.0f);
                        out[0] = dx * m; out[1] = dy * m;
                    } else if (t < 115) {
                        out[0] = -dx * 0.35f; out[1] = -dy * 0.35f; // Physical bounce crosses zero at t=80/100!
                    } else {
                        out[0] = 0f; out[1] = 0f;
                    }
                });
                float vx = car.lastDropVelXFp / 65536.0f;
                float vy = car.lastDropVelYFp / 65536.0f;
                float spd = (float) Math.hypot(vx, vy);
                float alignDot = (spd > 0.1f) ? (((vx * dx) + (vy * dy)) / spd) : -1f;
                int expectedCross = is120 ? 100 : 80;
                int delay = Math.abs(dropMs - expectedCross);
                if (spd < minLaunchSpd) minLaunchSpd = spd;
                if (delay > maxReleaseDelay) maxReleaseDelay = delay;
                boolean ok = (car.droppedCount == 1) && (spd >= 55f) && (alignDot >= 0.80f)
                        && (delay <= 20) && (player.deployEvents == 0);
                if (!ok) {
                    okAll = false;
                    worst += String.format("[%s-%s drop@%d v=(%.1f,%.1f) dot=%.2f redep=%d] ",
                            names[i], is120 ? "120" : "60", dropMs, vx, vy, alignDot, player.deployEvents);
                }
            }
        }
        String detail = okAll
                ? String.format("16/16 dirs PASS | minSpd=%.1f m/s | maxReleaseDelay=%dms | align>=0.80", minLaunchSpd, maxReleaseDelay)
                : "FAILS: " + worst.trim();
        rec("T02", "360-deg 8-direction flicks -> 0ms launch >=55 m/s (60/120Hz)", okAll, detail);
    }

    // T03: 360-deg Circular Wrecking-Ball Whip (including wobbly human ellipse) -> huge momentum!
    private static void test03_CircularWreckingBallWhipAndEllipticalOrbit() throws Exception {
        boolean okAll = true;
        StringBuilder sb = new StringBuilder();
        for (int mode = 0; mode < 2; mode++) {
            boolean is120 = (mode == 1);
            InputDevice dev = makeRitmixPad(240 + mode);
            GameObj car = setupCarrying(dev);
            // CCW orbit from +315 deg -> -45 deg (360 deg full whip ending UP-RIGHT!) with human radius wobble 0.75..0.98
            int dropMs = runStick(dev, car, 850, is120, (t, out) -> {
                if (t < 640) {
                    double u = t / 640.0;
                    double a = Math.toRadians(315.0 - 360.0 * u);
                    float r = 0.87f + 0.11f * (float) Math.sin(u * 4.0 * Math.PI);
                    out[0] = (float) (r * Math.cos(a));
                    out[1] = (float) (r * Math.sin(a));
                } else if (t < 675) {
                    out[0] = -0.32f; out[1] = +0.32f; // Spring snapback & overshoot
                } else {
                    out[0] = 0f; out[1] = 0f;
                }
            });
            float vx = car.lastDropVelXFp / 65536.0f;
            float vy = car.lastDropVelYFp / 65536.0f;
            float spd = (float) Math.hypot(vx, vy);
            boolean ok = (car.droppedCount == 1) && (dropMs >= 635)
                    && (player.chainPeakAbsDeg >= 110.0)
                    && (spd >= 60f) && (vy < -35f) && (player.deployEvents == 0);
            if (!ok) okAll = false;
            sb.append(String.format("%s(drop@%dms ch=%.0f v=(%.1f,%.1f) spd=%.1f) ",
                    is120 ? "120Hz" : "60Hz", dropMs, player.chainPeakAbsDeg, vx, vy, spd));
        }
        rec("T03", "Circular wrecking-ball whip (wobbly rim orbit) -> >=60 m/s", okAll, sb.toString().trim());
    }

    // T04: Spring Snap-Back, Gentle Relaxation & Double-Ringing Bounce NEVER Throw Backwards!
    private static void test04_SpringSnapbackNeverThrowsBackwards() throws Exception {
        // 4a) 2-frame spring snap (+0.95 -> +0.45 -> -0.38 -> 0)
        InputDevice dev1 = makeRitmixPad(250);
        GameObj c1 = setupCarrying(dev1);
        for (int t = 0; t <= 96; t += 16) { sendAxes(dev1, 0f, 0f, 0.95f, 0f); stepFrame(16); }
        sendAxes(dev1, 0f, 0f, 0.45f, 0f); stepFrame(16); // Inward snap (-0.50 -> FREEZE!)
        sendAxes(dev1, 0f, 0f, -0.38f, 0f); stepFrame(16); // Cross zero -> 0ms release RIGHT!
        sendAxes(dev1, 0f, 0f, 0f, 0f); stepFrame(16); stepFrame(16);
        float vx1 = c1.lastDropVelXFp / 65536.0f;

        // 4b) Slow gentle thumb relaxation (+0.90 -> 0.0 over 320ms) NEVER throws left (backward)!
        InputDevice dev2 = makeRitmixPad(251);
        GameObj c2 = setupCarrying(dev2);
        runStick(dev2, c2, 700, false, (t, out) -> {
            if (t < 200) { out[0] = 0.90f; out[1] = 0f; }
            else if (t < 520) { out[0] = 0.90f * (1f - (t - 200) / 320.0f); out[1] = 0f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        float vx2 = c2.lastDropVelXFp / 65536.0f;

        // 4c) Double-ringing Ritmix spring (+0.95 -> -0.48 -> 0.04 -> +0.34 -> -0.18 -> 0)
        InputDevice dev3 = makeRitmixPad(252);
        GameObj c3 = setupCarrying(dev3);
        for (int t = 0; t <= 80; t += 16) { sendAxes(dev3, 0f, 0f, 0.15f + 0.85f * (t / 80f), 0f); stepFrame(16); }
        float[] ring = { -0.48f, -0.38f, 0.04f, +0.34f, +0.26f, -0.18f, 0f, 0f, 0f };
        for (float rx : ring) { sendAxes(dev3, 0f, 0f, rx, 0f); stepFrame(16); }
        float vx3 = c3.lastDropVelXFp / 65536.0f;
        int dep3 = player.deployEvents;

        // 4d) Brutal heavy UP bounce (-1.0 -> -0.45 -> +0.35 -> +0.50 -> -0.24 -> 0) on 120Hz/30Hz-BT
        InputDevice dev4 = makeRitmixPad(253);
        GameObj c4 = setupCarrying(dev4);
        runStick(dev4, c4, 360, true, (t, out) -> {
            if (t <= 80) { out[0] = 0f; out[1] = -(0.12f + 0.88f * (t / 80.0f)); }
            else if (t <= 96) { out[0] = 0f; out[1] = -0.45f; }
            else if (t <= 128) { out[0] = 0f; out[1] = +0.35f; }
            else if (t <= 160) { out[0] = 0f; out[1] = +0.50f; }
            else if (t <= 192) { out[0] = 0f; out[1] = -0.24f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        float vy4 = c4.lastDropVelYFp / 65536.0f;
        int dep4 = player.deployEvents;

        // 4e) 120Hz/30Hz-BT 1-packet (0,0) center pass-through (35ms!) -> (-0.25,+0.25) opposite bounce MUST NOT re-deploy!
        InputDevice dev5 = makeRitmixPad(254);
        GameObj c5 = setupCarrying(dev5);
        runStick(dev5, c5, 300, true, (t, out) -> {
            if (t < 80) { out[0] = +0.71f; out[1] = -0.71f; }
            else if (t < 115) { out[0] = 0f; out[1] = 0f; }          // 1 BT packet sitting at 0 (40ms of 120Hz dtMs!)
            else if (t < 150) { out[0] = -0.25f; out[1] = +0.25f; }  // Opposite spring bounce arrives!
            else { out[0] = 0f; out[1] = 0f; }
        });
        float vx5 = c5.lastDropVelXFp / 65536.0f, vy5 = c5.lastDropVelYFp / 65536.0f;
        int dep5 = player.deployEvents;

        boolean ok = (c1.droppedCount == 1 && vx1 > 55f)
                && (c2.droppedCount == 1 && vx2 >= 0f)
                && (c3.droppedCount == 1 && vx3 > 55f && dep3 == 0)
                && (c4.droppedCount == 1 && vy4 < -55f && dep4 == 0)
                && (c5.droppedCount == 1 && vx5 > 15f && vy5 < -40f && Math.hypot(vx5, vy5) >= 60.0 && dep5 == 0);
        rec("T04", "Spring snapback, gentle relax & double-ring NEVER backfire", ok,
                String.format("2fSnap=%.1f relaxVx=%.1f dblRing(vx=%.1f,dep=%d) heavy120(vy=%.1f,dep=%d) bt0Pass(v=(%.1f,%.1f),dep=%d)",
                        vx1, vx2, vx3, dep3, vy4, dep4, vx5, vy5, dep5));
    }

    // T05: Empty Claw Gentle 10..24 m/s Guidance, Deploy/Retract, firstRelease Grab & Rapid 75ms Re-Flick!
    private static void test05_EmptyClawGuidanceGrabCarryAndRapidReflick() throws Exception {
        InputDevice dev = makeRitmixPad(260);
        resetEnv();
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);

        // 5a) Push empty RS (0.85, 0) -> deploys claw with gentle 10..24 m/s guidance!
        float maxEmptySpd = 0f;
        for (int i = 0; i < 6; i++) {
            sendAxes(dev, 0f, 0f, 0.85f, 0f);
            stepFrame(16);
            float s = GameScreen.game.fpSwipeSpeed / 65536.0f;
            if (s > maxEmptySpd) maxEmptySpd = s;
        }
        boolean emptyDeployed = (player.chainState == 1 || player.chainState == 2);
        boolean gentleGuide = (maxEmptySpd >= 10.0f && maxEmptySpd <= 24.5f);

        // 5b) Release empty RS without grabbing -> vanilla 0.5s fpAutoRetractTimer retracts cleanly to 0 with 0 redeploy!
        sendAxes(dev, 0f, 0f, -0.35f, 0f); stepFrame(16);
        sendAxes(dev, 0f, 0f, 0f, 0f);
        for (int i = 0; i < 42; i++) stepFrame(16);
        boolean retracted = (player.chainState == 0);

        // 5c) Deploy -> grab car -> lift RS -> vanilla firstRelease swallows lift -> car stays clamped!
        GameObj car = new GameObj();
        player.deployEvents = 0;
        for (int t = 0; t < 80; t += 16) {
            sendAxes(dev, 0f, 0f, 0f, 0.85f);
            stepFrame(16);
            if (player.chainState == 2 && player.grabbedObj == null) {
                player.grabObjectImmediately(car, true, 5);
            }
        }
        sendAxes(dev, 0f, 0f, 0f, -0.32f); stepFrame(16); // Lift + bounce
        sendAxes(dev, 0f, 0f, 0f, 0f); stepFrame(16); stepFrame(16); // Only 32ms center settle!
        boolean firstRelAfter = ((Boolean) getStatic(ObjPlayer.class, "firstRelease")).booleanValue();
        boolean keptAfterGrab = (player.grabbedObj == car && car.droppedCount == 0 && !firstRelAfter);

        // 5d) Rapid UP flick only 48ms after grab lift (proves tight 90ms guard has ZERO 240ms lockout!)
        for (int t = 0; t <= 80; t += 16) {
            sendAxes(dev, 0f, 0f, 0f, -(0.20f + 0.80f * (t / 80f)));
            stepFrame(16);
        }
        sendAxes(dev, 0f, 0f, 0f, +0.35f); stepFrame(16);
        sendAxes(dev, 0f, 0f, 0f, 0f); stepFrame(16); stepFrame(16);
        float throwVy = car.lastDropVelYFp / 65536.0f;

        boolean ok = emptyDeployed && gentleGuide && retracted && keptAfterGrab
                && (car.droppedCount == 1) && (throwVy < -55f);
        rec("T05", "Empty 10..24 m/s guidance, retract, firstRelease & rapid flick", ok,
                String.format("empDep=%b guideMax=%.1f retr=%b kept=%b rapidVy=%.1f",
                        emptyDeployed, maxEmptySpd, retracted, keptAfterGrab, throwVy));
    }

    // T06: Clean R2/A Calm Straight-Down Drop (0 m/s) vs Aimed Full-Power Throw + Overshoot Guard!
    private static void test06_R2ACalmDropVsAimedThrowAndOvershoot() throws Exception {
        // 6a) Carrying + RS centered -> tap R2 -> calm 0 m/s straight-down drop!
        InputDevice dev1 = makeRitmixPad(270);
        GameObj c1 = setupCarrying(dev1);
        sendKey(dev1, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2); stepFrame(16);
        sendKey(dev1, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2); stepFrame(16);
        float calmSpd = (float) Math.hypot(c1.lastDropVelXFp / 65536f, c1.lastDropVelYFp / 65536f);
        boolean calmOk = (c1.droppedCount == 1 && c1.lastDropSwipeSpeedFp == 0 && calmSpd < 1f);

        // 6b) Aim RS UP-RIGHT -> tap R2 -> instant full-power throw + hold RS 300ms + release -0.42 overshoot = 0 redeploy!
        InputDevice dev2 = makeRitmixPad(271);
        GameObj c2 = setupCarrying(dev2);
        sendAxes(dev2, 0f, 0f, 0.85f, -0.40f); stepFrame(16); stepFrame(16);
        sendKey(dev2, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2); stepFrame(16);
        sendKey(dev2, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2);
        for (int t = 0; t < 300; t += 16) { sendAxes(dev2, 0f, 0f, 0.85f, -0.40f); stepFrame(16); }
        sendAxes(dev2, 0f, 0f, 0.05f, -0.02f); stepFrame(16);
        sendAxes(dev2, 0f, 0f, -0.42f, +0.20f); stepFrame(16);
        sendAxes(dev2, 0f, 0f, -0.25f, +0.10f); stepFrame(16);
        sendAxes(dev2, 0f, 0f, 0f, 0f); stepFrame(16); stepFrame(16);
        float vx2 = c2.lastDropVelXFp / 65536f, vy2 = c2.lastDropVelYFp / 65536f;
        int dep2 = player.deployEvents;
        boolean aimOk = (c2.droppedCount == 1 && vx2 > 45f && vy2 < -20f && dep2 == 0);

        // 6c) Empty R2 tap 48ms after RS throw during bounce -> deploys immediately!
        InputDevice dev3 = makeRitmixPad(272);
        GameObj c3 = setupCarrying(dev3);
        for (int t = 0; t <= 64; t += 16) { sendAxes(dev3, 0f, 0f, 0f, -0.95f); stepFrame(16); }
        sendAxes(dev3, 0f, 0f, 0f, +0.30f); stepFrame(16); // Released on frame 0!
        player.chainState = 0; player.clawState = 0;
        sendAxes(dev3, 0f, 0f, 0f, +0.25f); stepFrame(16);
        sendAxes(dev3, 0f, 0f, 0f, -0.18f); stepFrame(16);
        sendKey(dev3, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2); stepFrame(16);
        sendKey(dev3, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2); stepFrame(16);
        boolean r2DeployOk = (c3.droppedCount == 1) && (player.chainState == 1 || player.chainState == 2);

        boolean ok = calmOk && aimOk && r2DeployOk;
        rec("T06", "R2/A calm 0 m/s drop vs aimed throw + overshoot & deploy", ok,
                String.format("calm=%.1f aim=(%.1f,%.1f,dep=%d) r2BounceDep=%b",
                        calmSpd, vx2, vy2, dep2, r2DeployOk));
    }

    // T07: 30Hz BT 1-Packet Flick + Flying w/ Continuous 120Hz Left Stick Packets
    private static void test07_30HzBt1PacketFlickAndContinuousLeftStick() throws Exception {
        // 7a) 1-packet 30Hz BT UP flick (0 -> -0.95 -> +0.35 -> 0) on 120Hz
        InputDevice dev1 = makeRitmixPad(280);
        GameObj c1 = setupCarrying(dev1);
        runStick(dev1, c1, 220, true, (t, out) -> {
            if (t < 33) { out[0] = 0f; out[1] = 0f; }
            else if (t < 66) { out[0] = 0f; out[1] = -0.95f; }
            else if (t < 100) { out[0] = 0f; out[1] = +0.35f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        float vy1 = c1.lastDropVelYFp / 65536f;
        int dep1 = player.deployEvents;

        // 7b) Continuous Left Stick motion every 8.33ms frame + 30Hz RS UP-RIGHT flick
        InputDevice dev2 = makeRitmixPad(281);
        GameObj c2 = setupCarrying(dev2);
        final float d = 0.70710678f;
        double fStep = 1000.0 / 120.0;
        double pStep = 1000.0 / 30.0;
        double t = 0.0, nextP = 0.0;
        float curRx = 0f, curRy = 0f;
        while (t <= 260.0) {
            if (t + 1e-6 >= nextP) {
                int ti = (int) Math.round(t);
                if (ti <= 90) { float m = 0.15f + 0.85f * (ti / 90f); curRx = d * m; curRy = -d * m; }
                else if (ti <= 125) { curRx = -d * 0.35f; curRy = d * 0.35f; }
                else { curRx = 0f; curRy = 0f; }
                nextP += pStep;
            }
            float lx = 0.6f * (float) Math.sin(t * 0.04);
            float ly = 0.4f * (float) Math.cos(t * 0.03);
            sendAxes(dev2, lx, ly, curRx, curRy); // Every single 120Hz frame!
            stepFrame((int) Math.round(fStep));
            t += fStep;
        }
        float vx2 = c2.lastDropVelXFp / 65536f, vy2 = c2.lastDropVelYFp / 65536f;
        float spd2 = (float) Math.hypot(vx2, vy2);
        boolean ok = (c1.droppedCount == 1 && vy1 <= -55f && dep1 == 0)
                && (c2.droppedCount == 1 && vx2 > 40f && vy2 < -40f && spd2 >= 60f);
        rec("T07", "30Hz-BT 1-pkt flick + flying w/ 120Hz LS MotionEvents", ok,
                String.format("1pktVy=%.1f(dep=%d) | withLS=(%.1f,%.1f spd=%.1f)", vy1, dep1, vx2, vy2, spd2));
    }

    // T08: Touch-Only Hybrid (Tilt & D-Pad) -> 0.000 m/s Interference While Gamepad Connected!
    private static void test08_TouchOnlyHybridZeroInterference() throws Exception {
        // Pure touch without gamepad
        resetEnv();
        GameObj cPure = new GameObj();
        player.grabObjectImmediately(cPure, true, 5);
        setStatic(ObjPlayer.class, "firstRelease", Boolean.FALSE);
        stepFrame(16);
        fgolCanvas.instance.pointerPressed(0, 320, 240); stepFrame(16);
        for (int i = 1; i <= 4; i++) {
            fgolCanvas.instance.pointerDragged(0, 320 + i * 28, 240 - i * 28);
            stepFrame(16);
        }
        fgolCanvas.instance.pointerReleased(0, 432, 128); stepFrame(16);
        float pVx = cPure.lastDropVelXFp / 65536f, pVy = cPure.lastDropVelYFp / 65536f;

        // Hybrid touch with gamepad connected & idle
        InputDevice dev = makeRitmixPad(290);
        GameObj cHyb = setupCarrying(dev);
        fgolCanvas.instance.pointerPressed(0, 320, 240); stepFrame(16);
        for (int i = 1; i <= 4; i++) {
            fgolCanvas.instance.pointerDragged(0, 320 + i * 28, 240 - i * 28);
            stepFrame(16);
        }
        fgolCanvas.instance.pointerReleased(0, 432, 128); stepFrame(16);
        float hVx = cHyb.lastDropVelXFp / 65536f, hVy = cHyb.lastDropVelYFp / 65536f;
        float diff = (float) Math.hypot(hVx - pVx, hVy - pVy);

        boolean ok = (cPure.droppedCount == 1 && cHyb.droppedCount == 1 && diff < 0.001f);
        rec("T08", "Touch-only hybrid while gamepad connected -> 0 interference", ok,
                String.format("Pure(%.1f,%.1f) vs Hybrid(%.1f,%.1f) delta=%.4f", pVx, pVy, hVx, hVy, diff));
    }

    // T09: ExtraLife SAVE ME! Revive (LIVE-BUG-1) & Pause->Flight Guard
    private static void test09_ExtraLifeReviveAndPauseGuard() throws Exception {
        InputDevice dev = makeRitmixPad(295);
        resetEnv();
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);

        // Death ExtraLife dialog -> cursor ON
        GameScreen.game.gameState = 3;
        GameScreen.game.gameSubState = 0;
        GameScreen.showExtraLifeDialog = true;
        gameScreen.controlList.addElement(GameScreen.cellExtraLife);
        sendAxes(dev, 0f, 0f, 0.5f, 0f);
        stepFrame(16);
        boolean deathCur = ((Boolean) getStatic(RebornGamepad.class, "cursorVisible")).booleanValue();

        // Click SAVE ME! -> returns to flight (gameState = 2) -> RS deploys claw immediately!
        sendAxes(dev, 0f, 0f, 0f, 0f);
        GameScreen.game.gameState = 2;
        GameScreen.showExtraLifeDialog = false;
        stepFrame(16);
        boolean revInFlt = PlatformBridge.isInActiveFlight();
        boolean revCurOff = !((Boolean) getStatic(RebornGamepad.class, "cursorVisible")).booleanValue();
        sendAxes(dev, 0f, 0f, 0f, 0.85f);
        stepFrame(16);
        boolean revClaw = RebornGamepad.isClawHeld() && (player.chainState == 1);

        // Pause->Flight resume while holding A & deflected RS -> zero accidental drop
        GameObj car = setupCarrying(dev);
        GameScreen.currentDialog = GameScreen.menuPause;
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A);
        sendAxes(dev, 0f, 0f, 0f, -0.85f);
        stepFrame(16);
        GameScreen.currentDialog = null;
        for (int i = 0; i < 4; i++) stepFrame(16);
        sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_A);
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        boolean pauseSafe = (player.grabbedObj == car && car.droppedCount == 0);

        boolean ok = deathCur && revInFlt && revCurOff && revClaw && pauseSafe;
        rec("T09", "ExtraLife SAVE ME! revive (LIVE-BUG-1) & Pause->Flight guard", ok,
                String.format("deathCur=%b revFlt=%b curOff=%b claw=%b pauseSafe=%b",
                        deathCur, revInFlt, revCurOff, revClaw, pauseSafe));
    }

    // T10: Drift Auto-Zero, L3+R3 Cal, Abductee Safety, DualSense RX/RY, Anti-Mouse & 3-Slot APIs
    private static void test10_CalibrationAbducteeGuardsAndSaveSlots() throws Exception {
        // 10a) Heavy drift (-0.35, +0.18) auto-zero + flick UP-RIGHT
        InputDevice devD = makeRitmixPad(301);
        resetEnv();
        sendAxes(devD, -0.35f, +0.18f, -0.35f, +0.18f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);
        setStatic(ObjPlayer.class, "firstRelease", Boolean.FALSE);
        stepFrame(16);
        boolean driftCalm = !RebornGamepad.isVirtualFingerDown() && GameScreen.game.fpSwipeSpeed == 0;
        runStick(devD, car, 240, false, (t, out) -> {
            if (t <= 80) { float u = t / 80f; out[0] = -0.35f + 1.30f * u; out[1] = +0.18f - 1.13f * u; }
            else if (t <= 112) { out[0] = -0.70f; out[1] = +0.50f; }
            else { out[0] = -0.35f; out[1] = +0.18f; }
        });
        boolean driftThrowOk = driftCalm && (car.droppedCount == 1)
                && (car.lastDropVelXFp / 65536f > 40f) && (car.lastDropVelYFp / 65536f < -40f)
                && (player.deployEvents == 0);

        // 10b) Abductee safety: zero RS swipe torque & cannot drop cow
        GameObj cow = new GameObj();
        cow.isAbductionTarget = true;
        player.grabObjectImmediately(cow, true, 5);
        float maxAbdSpd = 0f;
        for (int i = 0; i < 6; i++) {
            sendAxes(devD, 0f, 0f, 0.9f, -0.9f);
            stepFrame(16);
            float s = GameScreen.game.fpSwipeSpeed / 65536f;
            if (s > maxAbdSpd) maxAbdSpd = s;
        }
        boolean abdSafe = (player.grabbedObj == cow && cow.droppedCount == 0 && maxAbdSpd == 0f);

        // 10c) L3+R3 calibration zeroes drift
        resetEnv();
        InputDevice devC = makeRitmixPad(302);
        sendAxes(devC, -0.30f, 0.15f, -0.25f, 0.20f);
        sendKey(devC, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_THUMBL);
        sendKey(devC, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_THUMBR);
        sendAxes(devC, -0.30f, 0.15f, -0.25f, 0.20f);
        stepFrame(16);
        boolean calOk = Math.abs(RebornGamepad.getFlightStickX()) < 0.01f
                && Math.abs(RebornGamepad.getFlightStickY()) < 0.01f
                && !RebornGamepad.isVirtualFingerDown();

        // 10d) Anti-Mouse Hover Guard
        InputDevice mouse = new InputDevice(303, "GP-030BT Mouse", "bt:ritmix:m:303", 0x1949, 0x0402, InputDevice.SOURCE_MOUSE);
        boolean hoverBlk = RebornGamepad.onGenericMotionEvent(new MotionEvent(MotionEvent.ACTION_HOVER_MOVE, InputDevice.SOURCE_MOUSE, mouse));

        // 10e) DualSense unipolar RX/RY [0..1] blocked
        resetEnv();
        InputDevice ds = new InputDevice(304, "Wireless Controller", "bt:sony:ds:304", 0x054C, 0x0CE6,
                InputDevice.SOURCE_JOYSTICK | InputDevice.SOURCE_GAMEPAD)
                .addAxis(MotionEvent.AXIS_X, -1f, 1f, 0.05f).addAxis(MotionEvent.AXIS_Y, -1f, 1f, 0.05f)
                .addAxis(MotionEvent.AXIS_Z, -1f, 1f, 0.05f).addAxis(MotionEvent.AXIS_RZ, -1f, 1f, 0.05f)
                .addAxis(MotionEvent.AXIS_RX, 0f, 1f, 0f).addAxis(MotionEvent.AXIS_RY, 0f, 1f, 0f);
        RebornGamepad.onGenericMotionEvent(new MotionEvent(MotionEvent.ACTION_MOVE, InputDevice.SOURCE_JOYSTICK, ds)
                .setAxis(MotionEvent.AXIS_Z, 0f).setAxis(MotionEvent.AXIS_RZ, 0f)
                .setAxis(MotionEvent.AXIS_RX, 0.9f).setAxis(MotionEvent.AXIS_RY, 1.0f));
        stepFrame(16);
        boolean unipBlk = !RebornGamepad.isVirtualFingerDown() && !RebornGamepad.isClawHeld();

        // 10f) 3-Save-Slots & hasLiveSlotProgress()
        setStatic(PlatformBridge.class, "activeSaveSlot", Integer.valueOf(0));
        setStatic(PlatformBridge.class, "activeSlotLoadedOnce", Boolean.FALSE);
        setStatic(PlatformBridge.class, "activeSlotLoadedDir", null);
        PlatformBridge.setActiveSaveSlot(1);
        boolean liveInFlt = PlatformBridge.hasLiveSlotProgress();
        GameScreen.game.gameState = 0;
        FrontEnd.totalCrystals = 0; FrontEnd.bestScore = 0;
        FrontEnd.gameStarted = false; FrontEnd.choosenControls = false;
        ScreenUpgrades.resetData();
        boolean liveFresh = PlatformBridge.hasLiveSlotProgress();
        boolean slotsOk = "slot2_options.bin".equals(PlatformBridge.getActiveSlotFileName("options.bin"))
                && liveInFlt && !liveFresh;
        PlatformBridge.setActiveSaveSlot(0);

        boolean ok = driftThrowOk && abdSafe && calOk && hoverBlk && unipBlk && slotsOk;
        rec("T10", "Drift, L3+R3 cal, abductee, DualSense, anti-mouse & 3-Slots", ok,
                String.format("drift=%b abd=%b cal=%b mouse=%b unip=%b slots=%b",
                        driftThrowOk, abdSafe, calOk, hoverBlk, unipBlk, slotsOk));
    }

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.US);
        System.out.println("======================================================================================================");
        System.out.println("GRABATRON: REBORN v6 - CONTINUOUS-SWING & 0ms SPRING-PROOF RIGHT-STICK PHYSICS SUITE");
        System.out.println("======================================================================================================");

        test01_RimHoldSustainsHighSwingAndLaunches();
        test02_All360EightDirectionZeroLagFlicks();
        test03_CircularWreckingBallWhipAndEllipticalOrbit();
        test04_SpringSnapbackNeverThrowsBackwards();
        test05_EmptyClawGuidanceGrabCarryAndRapidReflick();
        test06_R2ACalmDropVsAimedThrowAndOvershoot();
        test07_30HzBt1PacketFlickAndContinuousLeftStick();
        test08_TouchOnlyHybridZeroInterference();
        test09_ExtraLifeReviveAndPauseGuard();
        test10_CalibrationAbducteeGuardsAndSaveSlots();

        int pass = 0;
        for (Row r : rows) if (r.pass) pass++;
        System.out.println("======================================================================================================");
        System.out.printf("V6 STICK PHYSICS SUMMARY: %d/%d PASSED%n", pass, rows.size());
        System.out.println("======================================================================================================");
        if (tempDir != null) deleteRecursive(tempDir);
        if (pass != rows.size()) System.exit(1);
    }

    private static void rec(String id, String name, boolean pass, String detail) {
        rows.add(new Row(id, name, pass, detail));
        System.out.printf("[%s] %-4s | %-60s | %s%n", pass ? "PASS" : "FAIL", id, name, detail);
    }

    private static Object getStatic(Class<?> cls, String name) throws Exception {
        Field f = cls.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(null);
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
