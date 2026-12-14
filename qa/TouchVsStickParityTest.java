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
 * Grabatron: REBORN v5 - True 1:1 Touch vs Right-Stick Trajectory Parity Comparator.
 *
 * Executes the EXACT vanilla physics pipeline TWICE for every real gameplay maneuver:
 *   Run A: Real Touchscreen pointer events (BaseScreen.pointerX/Y, keysDown(256), keysReleased(256))
 *   Run B: Right-Stick MotionEvents (including Ritmix GP-030BT +0.35..+0.50 spring overshoot
 *          at BOTH 60Hz AND 120Hz/30Hz-BT!)
 *
 * Wired directly against REAL compiled production bytecode:
 *   - com.fgol.reborn.RebornGamepad
 *   - com.fgol.game.PlatformBridge
 * and exact vanilla physics replicas:
 *   - GameLogic.refreshControlTouch()
 *   - ChainLink torque pendulum model (useRealChainPhysics = true)
 *   - ObjPlayer.updateClawControl() (with exact vanilla firstRelease swallow)
 *   - ObjInteractive.aiGotoStateDropped()
 */
public final class TouchVsStickParityTest {

    static final class TestHost extends GameApp {
        TestHost(File dir) {
            this.filesDir = dir;
            Host.instance = this;
            Host.loaded = true;
            Host.hasFocus = true;
            Host.applicationPaused = false;
        }
    }

    static final class TrajectoryOutcome {
        boolean grabbed;
        boolean dropped;
        int droppedCount;
        int releaseFrame;
        int deployEvents;
        int finalChainState;
        float peakSwipeSpeedMps;
        float finalSwipeSpeedMps;
        float releaseSwipeSpeedMps;
        float launchVxMps;
        float launchVyMps;
        float launchSpeedMps;
        double chainPeakDeg;
    }

    static final class TestRow {
        final String id;
        final String name;
        final boolean passed;
        final String detail;
        TestRow(String id, String name, boolean passed, String detail) {
            this.id = id;
            this.name = name;
            this.passed = passed;
            this.detail = detail;
        }
    }

    interface MotionSampler {
        void sample(int tMs, float[] outXY);
    }

    private static final List<TestRow> rows = new ArrayList<TestRow>();
    private static final float TOUCH_CENTER_X = 357.0f;
    private static final float TOUCH_CENTER_Y = 160.0f;
    private static final float TOUCH_SWIPE_RADIUS_PX = 160.0f;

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
        if (tempDir != null) {
            deleteRecursive(tempDir);
        }
        tempDir = new File(System.getProperty("java.io.tmpdir"), "grabatron_v5_parity_" + System.nanoTime());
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
        GameScreen.dpad[0] = 0;
        GameScreen.dpad[1] = 0;
        GameScreen.showExtraLifeDialog = false;
        gameScreen.controlList.removeElement(GameScreen.cellExtraLife);
        // Position pause button in real top-right HUD corner (not covering full screen)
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

    private static void sendRs(InputDevice dev, float z, float rz) {
        sendAxes(dev, 0f, 0f, z, rz, 0f, 0f);
    }

    private static void sendAxes(InputDevice dev, float lx, float ly, float z, float rz, float lt, float rt) {
        MotionEvent ev = new MotionEvent(MotionEvent.ACTION_MOVE, InputDevice.SOURCE_JOYSTICK, dev)
                .setAxis(MotionEvent.AXIS_X, lx)
                .setAxis(MotionEvent.AXIS_Y, ly)
                .setAxis(MotionEvent.AXIS_Z, z)
                .setAxis(MotionEvent.AXIS_RZ, rz)
                .setAxis(MotionEvent.AXIS_LTRIGGER, lt)
                .setAxis(MotionEvent.AXIS_RTRIGGER, rt);
        RebornGamepad.onGenericMotionEvent(ev);
    }

    private static void sendKey(InputDevice dev, int action, int keyCode) {
        KeyEvent ev = new KeyEvent(action, keyCode, dev.getSources(), dev, 0);
        RebornGamepad.onKeyEvent(ev);
    }

    /** Executes one exact vanilla APK frame (including ChainLink pendulum physics). */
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

    /**
     * Prepares a car already grabbed and carrying (after vanilla firstRelease was consumed by grab-lift!),
     * identical starting state for both Run A (Touch) and Run B (Right Stick).
     */
    private static GameObj setupCarryingCar(boolean connectGamepad, InputDevice dev) throws Exception {
        resetEnv();
        if (connectGamepad && dev != null) {
            sendRs(dev, 0f, 0f);
        }
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);
        setStatic(ObjPlayer.class, "firstRelease", Boolean.FALSE);
        stepFrame(16);
        player.deployEvents = 0;
        return car;
    }

    /**
     * Runs a Touchscreen swipe gesture on pointer 0 (Tilt mode):
     * pointerPressed at t=0 -> pointerDragged while t < liftAtMs -> pointerReleased at liftAtMs -> settle frames.
     */
    private static TrajectoryOutcome runTouchGesture(
            int totalMs, int liftAtMs, MotionSampler pixelPosSampler) throws Exception {
        GameObj car = setupCarryingCar(false, null);
        TrajectoryOutcome out = new TrajectoryOutcome();
        out.releaseFrame = -1;

        float[] pos = new float[2];
        boolean down = false;
        int frame = 0;
        for (int t = 0; t <= totalMs; t += 16) {
            if (t == 0) {
                pixelPosSampler.sample(0, pos);
                fgolCanvas.instance.pointerPressed(0, Math.round(pos[0]), Math.round(pos[1]));
                down = true;
            } else if (down && t < liftAtMs) {
                pixelPosSampler.sample(t, pos);
                fgolCanvas.instance.pointerDragged(0, Math.round(pos[0]), Math.round(pos[1]));
            } else if (down && t >= liftAtMs) {
                pixelPosSampler.sample(liftAtMs, pos);
                fgolCanvas.instance.pointerReleased(0, Math.round(pos[0]), Math.round(pos[1]));
                down = false;
            }
            int prevDrops = car.droppedCount;
            stepFrame(16);
            float spd = GameScreen.game.fpSwipeSpeed / 65536.0f;
            if (spd > out.peakSwipeSpeedMps) out.peakSwipeSpeedMps = spd;
            if (car.droppedCount > prevDrops && out.releaseFrame < 0) {
                out.releaseFrame = frame;
            }
            frame++;
        }

        out.grabbed = (player.grabbedObj == car);
        out.dropped = (car.droppedCount > 0);
        out.droppedCount = car.droppedCount;
        out.deployEvents = player.deployEvents;
        out.finalChainState = player.chainState;
        out.finalSwipeSpeedMps = GameScreen.game.fpSwipeSpeed / 65536.0f;
        out.releaseSwipeSpeedMps = car.lastDropSwipeSpeedFp / 65536.0f;
        out.launchVxMps = car.lastDropVelXFp / 65536.0f;
        out.launchVyMps = car.lastDropVelYFp / 65536.0f;
        out.launchSpeedMps = (float) Math.hypot(out.launchVxMps, out.launchVyMps);
        out.chainPeakDeg = player.chainPeakAbsDeg;
        return out;
    }

    /**
     * Runs a Right-Stick gesture at either 60Hz (16ms) OR 120Hz/30Hz-BT (8.33ms frames, 33.3ms BT packets!).
     */
    private static TrajectoryOutcome runStickGesture(
            int totalMs, boolean is120Hz30HzBt, MotionSampler stickSampler) throws Exception {
        InputDevice dev = makeRitmixPad(10);
        GameObj car = setupCarryingCar(true, dev);
        TrajectoryOutcome out = new TrajectoryOutcome();
        out.releaseFrame = -1;

        double frameStep = is120Hz30HzBt ? 8.3333 : 16.0;
        double packetStep = is120Hz30HzBt ? 33.3333 : 16.0;
        double realT = 0.0;
        double nextPacketT = 0.0;
        float[] rs = new float[2];
        int frame = 0;

        while (realT <= totalMs) {
            if (realT + 1e-6 >= nextPacketT) {
                stickSampler.sample((int) Math.round(realT), rs);
                sendRs(dev, rs[0], rs[1]);
                nextPacketT += packetStep;
            }
            int prevDrops = car.droppedCount;
            stepFrame((int) Math.round(frameStep));
            float spd = GameScreen.game.fpSwipeSpeed / 65536.0f;
            if (spd > out.peakSwipeSpeedMps) out.peakSwipeSpeedMps = spd;
            if (car.droppedCount > prevDrops && out.releaseFrame < 0) {
                out.releaseFrame = frame;
            }
            realT += frameStep;
            frame++;
        }

        out.grabbed = (player.grabbedObj == car);
        out.dropped = (car.droppedCount > 0);
        out.droppedCount = car.droppedCount;
        out.deployEvents = player.deployEvents;
        out.finalChainState = player.chainState;
        out.finalSwipeSpeedMps = GameScreen.game.fpSwipeSpeed / 65536.0f;
        out.releaseSwipeSpeedMps = car.lastDropSwipeSpeedFp / 65536.0f;
        out.launchVxMps = car.lastDropVelXFp / 65536.0f;
        out.launchVyMps = car.lastDropVelYFp / 65536.0f;
        out.launchSpeedMps = (float) Math.hypot(out.launchVxMps, out.launchVyMps);
        out.chainPeakDeg = player.chainPeakAbsDeg;
        return out;
    }

    /** Linear ramp helper with Ritmix spring snapback + opposite +0.35 overshoot. */
    private static void sampleFlickWithOvershoot(
            int tMs, int swipeDurMs, float dirX, float dirY, float overshootMag, float[] out) {
        if (tMs <= swipeDurMs) {
            float u = clamp01(tMs / (float) swipeDurMs);
            // Smooth push from center (0.10) to rim (1.00)
            float mag = 0.10f + (0.90f * u);
            out[0] = dirX * mag;
            out[1] = dirY * mag;
        } else if (tMs <= swipeDurMs + 16) {
            // Physical spring snaps rapidly inward
            out[0] = dirX * 0.48f;
            out[1] = dirY * 0.48f;
        } else if (tMs <= swipeDurMs + 48) {
            // Ritmix GP-030BT opposite-side spring overshoot!
            out[0] = -dirX * overshootMag;
            out[1] = -dirY * overshootMag;
        } else if (tMs <= swipeDurMs + 80) {
            out[0] = dirX * 0.12f;
            out[1] = dirY * 0.12f;
        } else {
            out[0] = 0.0f;
            out[1] = 0.0f;
        }
    }

    private static float angleDegDiff(float vxA, float vyA, float vxB, float vyB) {
        double a = Math.atan2(vyA, vxA);
        double b = Math.atan2(vyB, vxB);
        double d = Math.abs(Math.toDegrees(a - b));
        if (d > 180.0) d = 360.0 - d;
        return (float) d;
    }

    // =========================================================================
    // 10 MANDATORY PARITY MANEUVERS (+ 1 PROPORTIONAL SPEED + ERGONOMIC CHECKS)
    // =========================================================================

    /** 1. Deploy + Grab + Lift -> Stays Clamped (exact vanilla firstRelease parity!) */
    private static void test01_DeployGrabLiftFirstReleaseParity() throws Exception {
        // Run A: Touch deploy -> expand -> grab -> lift
        resetEnv();
        stepFrame(16);
        GameObj carA = new GameObj();
        fgolCanvas.instance.pointerPressed(0, 357, 160);
        for (int i = 0; i < 6; i++) {
            stepFrame(16);
            if (player.chainState == 2 && player.grabbedObj == null) {
                player.grabObjectImmediately(carA, false, 4);
            }
        }
        fgolCanvas.instance.pointerReleased(0, 357, 160);
        for (int i = 0; i < 12; i++) stepFrame(16);
        boolean touchClamped = (player.grabbedObj == carA && carA.droppedCount == 0 && player.chainState == 2);
        boolean touchFirstRelCleared = !getFirstRelease();

        // Run B1 (60Hz) & Run B2 (120Hz/30Hz-BT): RS deploy -> expand -> grab -> lift w/ +0.38 overshoot
        boolean rs60Ok = runGrabLiftStick(false);
        boolean rs120Ok = runGrabLiftStick(true);

        boolean pass = touchClamped && touchFirstRelCleared && rs60Ok && rs120Ok;
        record("M01", "Deploy + Grab + Lift -> stays clamped (firstRelease 1:1)", pass,
                String.format("Touch(clamped=%b,firstRel=%b) | RS-60Hz=%b | RS-120Hz+overshoot=%b",
                        touchClamped, !touchFirstRelCleared, rs60Ok, rs120Ok));
    }

    private static boolean runGrabLiftStick(boolean is120Hz) throws Exception {
        resetEnv();
        InputDevice dev = makeRitmixPad(11);
        sendRs(dev, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        double frameStep = is120Hz ? 8.3333 : 16.0;
        double packetStep = is120Hz ? 33.3333 : 16.0;
        double t = 0.0, nextPkt = 0.0;
        while (t <= 480.0) {
            if (t + 1e-6 >= nextPkt) {
                if (t < 130.0) {
                    sendRs(dev, 0.0f, 0.85f); // Push down to deploy & grab
                } else if (t < 165.0) {
                    sendRs(dev, 0.0f, 0.35f); // Spring snaps back
                } else if (t < 210.0) {
                    sendRs(dev, 0.0f, -0.38f); // Ritmix opposite overshoot!
                } else {
                    sendRs(dev, 0.0f, 0.0f); // Settled
                }
                nextPkt += packetStep;
            }
            stepFrame((int) Math.round(frameStep));
            if (player.chainState == 2 && player.grabbedObj == null && t < 130.0) {
                player.grabObjectImmediately(car, false, 4);
            }
            t += frameStep;
        }
        return (player.grabbedObj == car)
                && (car.droppedCount == 0)
                && (player.chainState == 2)
                && (!getFirstRelease());
    }

    /** 2. Hold Still While Carrying -> fpSwipeVel -> 0, Gentle Pendulum (NO runaway spin!) */
    private static void test02_HoldStillDecaysToZeroParity() throws Exception {
        // Run A: Touch down and HOLD STILL 450ms -> fpSwipeVel == 0, chain stays calm (0 deg), gentle drop!
        TrajectoryOutcome touch = runTouchGesture(520, 460, (t, out) -> {
            out[0] = TOUCH_CENTER_X;
            out[1] = TOUCH_CENTER_Y;
        });

        // Run B1 (60Hz) & B2 (120Hz/30Hz-BT): Push RS to rim (+0.95, 0) & HOLD STILL 460ms -> lift!
        // Proves ZERO runaway 90 m/s constant hold force: fpSwipeSpeed == 0, chain peak == 0 deg, calm drop!
        TrajectoryOutcome rs60 = runStickGesture(560, false, (t, out) -> {
            if (t < 460) { out[0] = 0.95f; out[1] = 0.0f; }
            else { out[0] = 0.0f; out[1] = 0.0f; }
        });
        TrajectoryOutcome rs120 = runStickGesture(560, true, (t, out) -> {
            if (t < 460) { out[0] = 0.95f; out[1] = 0.0f; }
            else { out[0] = 0.0f; out[1] = 0.0f; }
        });

        // Also test "move briefly then hold still 450ms" -> swipeVel decays to exact 0.0 m/s!
        TrajectoryOutcome rsMoveThenHold = runStickGesture(620, false, (t, out) -> {
            if (t < 80) {
                float u = clamp01(t / 80.0f);
                out[0] = 0.24f + (0.71f * u);
                out[1] = 0.0f;
            } else if (t < 520) {
                out[0] = 0.95f;
                out[1] = 0.0f;
            } else {
                out[0] = 0.0f;
                out[1] = 0.0f;
            }
        });

        boolean pass = touch.dropped && rs60.dropped && rs120.dropped && rsMoveThenHold.dropped
                && touch.peakSwipeSpeedMps == 0.0f
                && rs60.peakSwipeSpeedMps == 0.0f && rs60.chainPeakDeg < 1.0 && rs60.launchSpeedMps < 1.0f
                && rs120.peakSwipeSpeedMps == 0.0f && rs120.chainPeakDeg < 1.0 && rs120.launchSpeedMps < 1.0f
                && rsMoveThenHold.peakSwipeSpeedMps > 50.0f && rsMoveThenHold.releaseSwipeSpeedMps < 10.0f;

        record("M02", "Hold still while carrying -> fpSwipeVel->0 & calm pendulum", pass,
                String.format("Touch(pk=%.1f,v=%.1f) | RS60(pk=%.1f,ch=%.1f,v=%.1f) | RS120(pk=%.1f,ch=%.1f,v=%.1f) | MoveHold(pk=%.1f->rel=%.1f)",
                        touch.peakSwipeSpeedMps, touch.launchSpeedMps,
                        rs60.peakSwipeSpeedMps, rs60.chainPeakDeg, rs60.launchSpeedMps,
                        rs120.peakSwipeSpeedMps, rs120.chainPeakDeg, rs120.launchSpeedMps,
                        rsMoveThenHold.peakSwipeSpeedMps, rsMoveThenHold.releaseSwipeSpeedMps));
    }

    /** 3. Swipe UP + Lift -> Throws Straight UP (vy < -55 m/s, same quadrant & speed class as Touch!) */
    private static void test03_SwipeUpThrowParity() throws Exception {
        TrajectoryOutcome touch = runTouchGesture(240, 80, (t, out) -> {
            float u = clamp01(t / 80.0f);
            out[0] = TOUCH_CENTER_X;
            out[1] = 260.0f - (TOUCH_SWIPE_RADIUS_PX * u);
        });
        TrajectoryOutcome rs60 = runStickGesture(260, false,
                (t, out) -> sampleFlickWithOvershoot(t, 80, 0.0f, -1.0f, 0.35f, out));
        TrajectoryOutcome rs120 = runStickGesture(260, true,
                (t, out) -> sampleFlickWithOvershoot(t, 80, 0.0f, -1.0f, 0.35f, out));

        boolean pass = touch.dropped && rs60.dropped && rs120.dropped
                && touch.launchVyMps < -45.0f
                && rs60.launchVyMps < -55.0f && Math.abs(rs60.launchVxMps) < 10.0f
                && rs120.launchVyMps < -55.0f && Math.abs(rs120.launchVxMps) < 10.0f
                && rs60.deployEvents == 0 && rs120.deployEvents == 0;

        record("M03", "Swipe UP + Lift -> straight UP (vy < -55 m/s, 0ms lift)", pass,
                String.format("Touch(%.1f,%.1f) | RS60(%.1f,%.1f @f%d) | RS120(%.1f,%.1f @f%d) m/s",
                        touch.launchVxMps, touch.launchVyMps,
                        rs60.launchVxMps, rs60.launchVyMps, rs60.releaseFrame,
                        rs120.launchVxMps, rs120.launchVyMps, rs120.releaseFrame));
    }

    /** 4. Swipe UP-RIGHT + Lift -> Throws UP-RIGHT Into Aerial Boss! */
    private static void test04_SwipeUpRightAerialBossParity() throws Exception {
        final float d = 0.70710678f;
        TrajectoryOutcome touch = runTouchGesture(240, 80, (t, out) -> {
            float u = clamp01(t / 80.0f);
            out[0] = TOUCH_CENTER_X - 40.0f + (TOUCH_SWIPE_RADIUS_PX * d * u);
            out[1] = 240.0f - (TOUCH_SWIPE_RADIUS_PX * d * u);
        });
        TrajectoryOutcome rs60 = runStickGesture(260, false,
                (t, out) -> sampleFlickWithOvershoot(t, 80, d, -d, 0.35f, out));
        TrajectoryOutcome rs120 = runStickGesture(260, true,
                (t, out) -> sampleFlickWithOvershoot(t, 80, d, -d, 0.35f, out));

        float angDiff60 = angleDegDiff(touch.launchVxMps, touch.launchVyMps, rs60.launchVxMps, rs60.launchVyMps);
        float angDiff120 = angleDegDiff(touch.launchVxMps, touch.launchVyMps, rs120.launchVxMps, rs120.launchVyMps);

        boolean pass = touch.dropped && rs60.dropped && rs120.dropped
                && touch.launchVxMps > 30.0f && touch.launchVyMps < -30.0f
                && rs60.launchVxMps > 40.0f && rs60.launchVyMps < -40.0f
                && rs120.launchVxMps > 40.0f && rs120.launchVyMps < -40.0f
                && angDiff60 <= 12.0f && angDiff120 <= 12.0f;

        record("M04", "Swipe UP-RIGHT + Lift -> throws UP-RIGHT into aerial boss", pass,
                String.format("Touch(%.1f,%.1f) | RS60(%.1f,%.1f dA=%.1f) | RS120(%.1f,%.1f dA=%.1f)",
                        touch.launchVxMps, touch.launchVyMps,
                        rs60.launchVxMps, rs60.launchVyMps, angDiff60,
                        rs120.launchVxMps, rs120.launchVyMps, angDiff120));
    }

    /** 5. Swipe SIDEWAYS RIGHT + Lift -> Throws Sideways RIGHT! */
    private static void test05_SwipeSidewaysRightParity() throws Exception {
        TrajectoryOutcome touch = runTouchGesture(240, 80, (t, out) -> {
            float u = clamp01(t / 80.0f);
            out[0] = 260.0f + (TOUCH_SWIPE_RADIUS_PX * u);
            out[1] = TOUCH_CENTER_Y;
        });
        TrajectoryOutcome rs60 = runStickGesture(260, false,
                (t, out) -> sampleFlickWithOvershoot(t, 80, 1.0f, 0.0f, 0.35f, out));
        TrajectoryOutcome rs120 = runStickGesture(260, true,
                (t, out) -> sampleFlickWithOvershoot(t, 80, 1.0f, 0.0f, 0.35f, out));

        float angDiff60 = angleDegDiff(touch.launchVxMps, touch.launchVyMps, rs60.launchVxMps, rs60.launchVyMps);
        float angDiff120 = angleDegDiff(touch.launchVxMps, touch.launchVyMps, rs120.launchVxMps, rs120.launchVyMps);

        boolean pass = touch.dropped && rs60.dropped && rs120.dropped
                && touch.launchVxMps > 50.0f
                && rs60.launchVxMps > 55.0f && Math.abs(rs60.launchVyMps) < 25.0f
                && rs120.launchVxMps > 55.0f && Math.abs(rs120.launchVyMps) < 25.0f
                && angDiff60 <= 12.0f && angDiff120 <= 12.0f;

        record("M05", "Swipe SIDEWAYS RIGHT + Lift -> throws sideways RIGHT", pass,
                String.format("Touch(%.1f,%.1f) | RS60(%.1f,%.1f dA=%.1f) | RS120(%.1f,%.1f dA=%.1f)",
                        touch.launchVxMps, touch.launchVyMps,
                        rs60.launchVxMps, rs60.launchVyMps, angDiff60,
                        rs120.launchVxMps, rs120.launchVyMps, angDiff120));
    }

    /** 6. Circular Wrecking-Ball Whip + Lift -> Launches Tangentially with Chain Momentum! */
    private static void test06_CircularWreckingBallWhipParity() throws Exception {
        // Sweep CCW in Y-down screen coords from +380 deg to +20 deg (360 deg natural whip, ~1.39 rev/s):
        // At release angle a1 = +20 deg (x=+0.94, y=+0.34), CCW tangent is (+0.34, -0.94) = strong UP-RIGHT!
        final int spinDurMs = 720;
        final double a0 = Math.toRadians(380.0);
        final double a1 = Math.toRadians(20.0);

        TrajectoryOutcome touch = runTouchGesture(spinDurMs + 160, spinDurMs, (t, out) -> {
            double u = clamp01(t / (float) spinDurMs);
            double a = a0 + ((a1 - a0) * u);
            out[0] = TOUCH_CENTER_X + (float) (130.0 * Math.cos(a));
            out[1] = TOUCH_CENTER_Y + (float) (130.0 * Math.sin(a));
        });

        MotionSampler rsCircle = (t, out) -> {
            if (t <= spinDurMs) {
                double u = clamp01(t / (float) spinDurMs);
                double a = a0 + ((a1 - a0) * u);
                out[0] = (float) (0.90 * Math.cos(a));
                out[1] = (float) (0.90 * Math.sin(a));
            } else if (t <= spinDurMs + 16) {
                // Spring snaps straight inward from (+0.85, +0.31) toward (0,0)
                out[0] = 0.40f;
                out[1] = 0.15f;
            } else if (t <= spinDurMs + 48) {
                // Opposite overshoot
                out[0] = -0.32f;
                out[1] = -0.12f;
            } else {
                out[0] = 0.0f;
                out[1] = 0.0f;
            }
        };

        TrajectoryOutcome rs60 = runStickGesture(spinDurMs + 160, false, rsCircle);
        TrajectoryOutcome rs120 = runStickGesture(spinDurMs + 160, true, rsCircle);

        float angDiff60 = angleDegDiff(touch.launchVxMps, touch.launchVyMps, rs60.launchVxMps, rs60.launchVyMps);
        float angDiff120 = angleDegDiff(touch.launchVxMps, touch.launchVyMps, rs120.launchVxMps, rs120.launchVyMps);

        boolean pass = touch.dropped && rs60.dropped && rs120.dropped
                && touch.launchVxMps > 15.0f && touch.launchVyMps < -30.0f
                && rs60.launchVxMps > 15.0f && rs60.launchVyMps < -45.0f
                && rs120.launchVxMps > 15.0f && rs120.launchVyMps < -45.0f
                && rs60.chainPeakDeg >= 40.0 && rs120.chainPeakDeg >= 40.0
                && angDiff60 <= 18.0f && angDiff120 <= 22.0f;

        record("M06", "Circular wrecking-ball whip -> tangential + chain momentum", pass,
                String.format("Touch(%.1f,%.1f ch=%.0f) | RS60(%.1f,%.1f ch=%.0f dA=%.1f) | RS120(%.1f,%.1f ch=%.0f dA=%.1f)",
                        touch.launchVxMps, touch.launchVyMps, touch.chainPeakDeg,
                        rs60.launchVxMps, rs60.launchVyMps, rs60.chainPeakDeg, angDiff60,
                        rs120.launchVxMps, rs120.launchVyMps, rs120.chainPeakDeg, angDiff120));
    }

    /** 7. Downward Slam Swipe + Lift -> Throws DOWN Into Ground Tank! */
    private static void test07_DownwardSlamParity() throws Exception {
        TrajectoryOutcome touch = runTouchGesture(240, 80, (t, out) -> {
            float u = clamp01(t / 80.0f);
            out[0] = TOUCH_CENTER_X;
            out[1] = 80.0f + (TOUCH_SWIPE_RADIUS_PX * u);
        });
        TrajectoryOutcome rs60 = runStickGesture(260, false,
                (t, out) -> sampleFlickWithOvershoot(t, 80, 0.0f, 1.0f, 0.35f, out));
        TrajectoryOutcome rs120 = runStickGesture(260, true,
                (t, out) -> sampleFlickWithOvershoot(t, 80, 0.0f, 1.0f, 0.35f, out));

        boolean pass = touch.dropped && rs60.dropped && rs120.dropped
                && touch.launchVyMps > 45.0f
                && rs60.launchVyMps > 55.0f && Math.abs(rs60.launchVxMps) < 10.0f
                && rs120.launchVyMps > 55.0f && Math.abs(rs120.launchVxMps) < 10.0f;

        record("M07", "Downward slam swipe + Lift -> throws DOWN into ground tank", pass,
                String.format("Touch(%.1f,%.1f) | RS60(%.1f,%.1f) | RS120(%.1f,%.1f) m/s",
                        touch.launchVxMps, touch.launchVyMps,
                        rs60.launchVxMps, rs60.launchVyMps,
                        rs120.launchVxMps, rs120.launchVyMps));
    }

    /** 8. Touch-Only Hybrid (Playing with Finger While Gamepad Connected) -> 0 Interference! */
    private static void test08_TouchOnlyHybridZeroInterference() throws Exception {
        // Baseline: pure Touch swipe UP-RIGHT with NO gamepad connected
        final float d = 0.70710678f;
        TrajectoryOutcome pureTouch = runTouchGesture(220, 80, (t, out) -> {
            float u = clamp01(t / 80.0f);
            out[0] = 300.0f + (150.0f * d * u);
            out[1] = 240.0f - (150.0f * d * u);
        });

        // Hybrid Tilt mode: Gamepad IS connected & latched, RS resting at (0,0), player swipes with Finger 0!
        InputDevice dev = makeRitmixPad(18);
        GameObj carTilt = setupCarryingCar(true, dev);
        sendAxes(dev, 0.4f, 0.0f, 0.0f, 0.0f, 0f, 0f); // Activate/latch gamepad via LS, then center
        stepFrame(16);
        sendAxes(dev, 0.0f, 0.0f, 0.0f, 0.0f, 0f, 0f);
        stepFrame(16);
        for (int t = 0; t <= 220; t += 16) {
            float u = clamp01(t / 80.0f);
            int px = Math.round(300.0f + (150.0f * d * u));
            int py = Math.round(240.0f - (150.0f * d * u));
            if (t == 0) fgolCanvas.instance.pointerPressed(0, px, py);
            else if (t < 80) fgolCanvas.instance.pointerDragged(0, px, py);
            else if (t == 80) fgolCanvas.instance.pointerReleased(0, px, py);
            stepFrame(16);
        }
        float hybVx = carTilt.lastDropVelXFp / 65536.0f;
        float hybVy = carTilt.lastDropVelYFp / 65536.0f;

        // Hybrid D-Pad mode: Finger 0 on D-Pad, Finger 1 swipes UP while gamepad connected!
        GameObj carDpad = setupCarryingCar(true, dev);
        FrontEnd.dpad_enabled = true;
        GameScreen.dpad_pressed = true;
        sendAxes(dev, 0.0f, 0.0f, 0.0f, 0.0f, 0f, 0f);
        fgolCanvas.instance.pointerPressed(0, 60, 260);
        stepFrame(16);
        for (int t = 0; t <= 200; t += 16) {
            float u = clamp01(t / 80.0f);
            int py = Math.round(260.0f - (160.0f * u));
            if (t == 0) fgolCanvas.instance.pointerPressed(1, 520, py);
            else if (t < 80) fgolCanvas.instance.pointerDragged(1, 520, py);
            else if (t == 80) fgolCanvas.instance.pointerReleased(1, 520, py);
            stepFrame(16);
        }
        float dpadVy = carDpad.lastDropVelYFp / 65536.0f;

        float delta = (float) Math.hypot(hybVx - pureTouch.launchVxMps, hybVy - pureTouch.launchVyMps);
        boolean pass = (delta < 0.01f) && (carDpad.droppedCount == 1) && (dpadVy < -45.0f);

        record("M08", "Touch-only hybrid while gamepad connected -> 0 interference", pass,
                String.format("Pure(%.1f,%.1f) vs HybridTilt(%.1f,%.1f, d=%.3f) | HybridDpad(vy=%.1f)",
                        pureTouch.launchVxMps, pureTouch.launchVyMps, hybVx, hybVy, delta, dpadVy));
    }

    /** 9. ExtraLife SAVE ME! Revive -> RS Stays Claw (LIVE-BUG-1 0 regressions!) */
    private static void test09_ExtraLifeReviveLiveBug1() throws Exception {
        resetEnv();
        InputDevice dev = makeRitmixPad(19);
        sendRs(dev, 0f, 0f);
        stepFrame(16);

        // 1) Enter death ExtraLife dialog (gameState = 3, gameSubState = 0, cellExtraLife in controlList)
        GameScreen.game.gameState = 3;
        GameScreen.game.gameSubState = 0;
        GameScreen.showExtraLifeDialog = true;
        GameScreen.cellExtraLife.clipRect.y0 = 40;
        gameScreen.controlList.addElement(GameScreen.cellExtraLife);
        sendRs(dev, 0.5f, 0.0f);
        stepFrame(16);
        boolean deathNotFlight = !PlatformBridge.isInActiveFlight();
        boolean deathCursorOn = getStaticBool(RebornGamepad.class, "cursorVisible");

        // 2) Click SAVE ME! -> gameState returns to 2 while cellExtraLife is STILL sliding out in controlList!
        sendRs(dev, 0.0f, 0.0f);
        GameScreen.game.gameState = 2;
        GameScreen.showExtraLifeDialog = false;
        stepFrame(16);
        boolean reviveInFlight = PlatformBridge.isInActiveFlight();
        boolean reviveOverride = RebornGamepad.isFlightOverrideActive();
        boolean reviveCursorOff = !getStaticBool(RebornGamepad.class, "cursorVisible");

        // 3) Immediately deflect RS -> MUST deploy claw (NOT permanent mouse cursor!)
        sendRs(dev, 0.0f, 0.85f);
        stepFrame(16);
        boolean rsDeploysClaw = RebornGamepad.isClawHeld() && RebornGamepad.isVirtualFingerDown()
                && (player.chainState == 1);

        boolean pass = deathNotFlight && deathCursorOn && reviveInFlight && reviveOverride
                && reviveCursorOff && rsDeploysClaw;
        record("M09", "ExtraLife SAVE ME! revive -> RS stays claw (LIVE-BUG-1)", pass,
                String.format("death(flt=%b,cur=%b) -> revive(flt=%b,ovr=%b,curOff=%b,rsClaw=%b,chain=%d)",
                        deathNotFlight, deathCursorOn, reviveInFlight, reviveOverride,
                        reviveCursorOff, rsDeploysClaw, player.chainState));
    }

    /** 10. Spring Overshoot Bounce After Release -> 0 Accidental Re-Deploy or Reversed Throw! */
    private static void test10_SpringOvershootBounceGuard() throws Exception {
        // Brutal Ritmix GP-030BT double-oscillation bounce: +0.35 -> +0.50 -> -0.24 -> 0.0
        MotionSampler brutalBounce = (t, out) -> {
            if (t <= 80) {
                float u = clamp01(t / 80.0f);
                out[0] = 0.0f;
                out[1] = -(0.12f + 0.88f * u); // Flick UP
            } else if (t <= 96) {
                out[0] = 0.0f; out[1] = -0.45f; // Spring snapback
            } else if (t <= 128) {
                out[0] = 0.0f; out[1] = 0.35f;  // Overshoot 1 (DOWN)
            } else if (t <= 160) {
                out[0] = 0.0f; out[1] = 0.50f;  // Heavy overshoot peak (DOWN)
            } else if (t <= 192) {
                out[0] = 0.0f; out[1] = -0.24f; // Secondary bounce (UP)
            } else {
                out[0] = 0.0f; out[1] = 0.0f;   // Settled
            }
        };

        TrajectoryOutcome rs60 = runStickGesture(360, false, brutalBounce);
        TrajectoryOutcome rs120 = runStickGesture(360, true, brutalBounce);

        boolean pass = rs60.dropped && rs120.dropped
                && rs60.launchVyMps < -55.0f && rs120.launchVyMps < -55.0f
                && rs60.deployEvents == 0 && rs120.deployEvents == 0
                && rs60.finalChainState == 0 && rs120.finalChainState == 0;

        record("M10", "Heavy Ritmix bounce (+0.50/-0.24) -> 0 re-deploy/reverse", pass,
                String.format("RS60(vy=%.1f,redep=%d,chain=%d) | RS120(vy=%.1f,redep=%d,chain=%d)",
                        rs60.launchVyMps, rs60.deployEvents, rs60.finalChainState,
                        rs120.launchVyMps, rs120.deployEvents, rs120.finalChainState));
    }

    /** Bonus 11: Proportional Speed Parity (Slow vs Medium vs Fast Swipe — NOT binary 0/100!) */
    private static void test11_ProportionalSpeedParity() throws Exception {
        // Medium swipe RIGHT (190ms) vs Fast swipe RIGHT (75ms) on BOTH Touch and RS
        TrajectoryOutcome touchMed = runTouchGesture(340, 210, (t, out) -> {
            float u = clamp01(t / 210.0f);
            out[0] = 280.0f + (120.0f * u); // ~571 px/s -> ~53 m/s swipe -> ~38-45 m/s launch
            out[1] = TOUCH_CENTER_Y;
        });
        TrajectoryOutcome rsMed = runStickGesture(340, false, (t, out) -> {
            if (t <= 210) {
                float u = clamp01(t / 210.0f);
                out[0] = 0.24f + (0.66f * u); // 0.66 * 185 = 122 px over 210ms -> ~581 px/s!
                out[1] = 0.0f;
            } else {
                out[0] = 0.0f;
                out[1] = 0.0f;
            }
        });
        TrajectoryOutcome rsFast = runStickGesture(260, false,
                (t, out) -> sampleFlickWithOvershoot(t, 75, 1.0f, 0.0f, 0.35f, out));

        boolean pass = touchMed.dropped && rsMed.dropped && rsFast.dropped
                && rsMed.launchVxMps > 25.0f && rsMed.launchVxMps < 60.0f
                && rsFast.launchVxMps > rsMed.launchVxMps + 20.0f
                && Math.abs(rsMed.launchVxMps - touchMed.launchVxMps) < 18.0f;

        record("M11", "Proportional speed curve: Medium vs Fast matches Touch 1:1", pass,
                String.format("TouchMed=%.1f vs RSMed=%.1f m/s | RSFast=%.1f m/s",
                        touchMed.launchVxMps, rsMed.launchVxMps, rsFast.launchVxMps));
    }

    /** Bonus 12: Ergonomic R2/A Assist + Abductee Immunity + L3+R3 Calibration Intact */
    private static void test12_ErgonomicAssistAbducteeAndCal() throws Exception {
        // 1) Empty R2 tap deploys claw cleanly
        resetEnv();
        InputDevice dev = makeRitmixPad(22);
        sendRs(dev, 0f, 0f);
        stepFrame(16);
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2);
        stepFrame(16);
        sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2);
        boolean emptyR2Deployed = (player.chainState == 1);

        // 2) Carrying + Hold RS aimed UP 500ms (still) + tap R2 -> throws UP cleanly!
        GameObj carAim = setupCarryingCar(true, dev);
        sendRs(dev, 0.0f, -0.95f);
        for (int i = 0; i < 32; i++) stepFrame(16); // Hold still > 500ms so swipeVel == 0
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2);
        stepFrame(16);
        sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2);
        for (int i = 0; i < 6; i++) stepFrame(16);
        float r2AimVy = carAim.lastDropVelYFp / 65536.0f;

        // 3) Carrying + RS centered + tap A -> gentle drop!
        GameObj carDrop = setupCarryingCar(true, dev);
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A);
        stepFrame(16);
        sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_A);
        boolean aCenterDropped = (carDrop.droppedCount == 1) && (carDrop.lastDropSwipeSpeedFp == 0);

        // 4) Abductee in claw -> RS flick produces ZERO swipe velocity and NEVER drops!
        GameObj cow = setupCarryingCar(true, dev);
        cow.isAbductionTarget = true;
        float maxAbdSwipe = 0.0f;
        for (int t = 0; t <= 160; t += 16) {
            float[] out = new float[2];
            sampleFlickWithOvershoot(t, 80, 0.0f, -1.0f, 0.35f, out);
            sendRs(dev, out[0], out[1]);
            stepFrame(16);
            float spd = GameScreen.game.fpSwipeSpeed / 65536.0f;
            if (spd > maxAbdSwipe) maxAbdSwipe = spd;
        }
        boolean abdSafe = (player.grabbedObj == cow) && (cow.droppedCount == 0) && (maxAbdSwipe == 0.0f);

        // 5) L3+R3 calibration zeroes resting drift
        resetEnv();
        sendAxes(dev, -0.30f, 0.15f, -0.25f, 0.20f, 0f, 0f);
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_THUMBL);
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_THUMBR);
        sendAxes(dev, -0.30f, 0.15f, -0.25f, 0.20f, 0f, 0f);
        stepFrame(16);
        boolean calOk = (Math.abs(RebornGamepad.getFlightStickX()) < 0.01f)
                && (Math.abs(RebornGamepad.getFlightStickY()) < 0.01f)
                && !RebornGamepad.isVirtualFingerDown();

        // 6) Ultra-fast 1-packet 30Hz-BT flick UP (0 -> -0.95 -> +0.35 in 66ms) never dead-drops!
        TrajectoryOutcome rs1Pkt = runStickGesture(200, true, (t, out) -> {
            if (t < 33) { out[0] = 0.0f; out[1] = 0.0f; }
            else if (t < 66) { out[0] = 0.0f; out[1] = -0.95f; }
            else if (t < 100) { out[0] = 0.0f; out[1] = 0.35f; }
            else { out[0] = 0.0f; out[1] = 0.0f; }
        });

        boolean pass = emptyR2Deployed && (r2AimVy < -55.0f) && aCenterDropped && abdSafe && calOk
                && rs1Pkt.dropped && (rs1Pkt.launchVyMps < -55.0f) && (rs1Pkt.deployEvents == 0);
        record("M12", "R2/A assist + abductee + L3+R3 cal + 1-pkt 30Hz-BT flick", pass,
                String.format("r2Dep=%b r2AimVy=%.1f aDrop=%b abdSafe=%b cal=%b 1pktVy=%.1f",
                        emptyR2Deployed, r2AimVy, aCenterDropped, abdSafe, calOk, rs1Pkt.launchVyMps));
    }

    /** Bonus 13: Pause->Flight guard, Anti-Mouse Hover guard, DualSense unipolar RX/RY & 3-Slot APIs */
    private static void test13_RegressionGuardsAndPlatformApis() throws Exception {
        // 1) Pause -> Flight while holding A and RS deflected MUST NOT drop car or deploy claw!
        InputDevice dev = makeRitmixPad(23);
        GameObj car = setupCarryingCar(true, dev);
        GameScreen.currentDialog = GameScreen.menuPause;
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A);
        sendRs(dev, 0.0f, -0.85f);
        stepFrame(16);
        // Resume flight while A still held and RS still deflected
        GameScreen.currentDialog = null;
        for (int i = 0; i < 4; i++) stepFrame(16);
        boolean resumeCarSafe = (player.grabbedObj == car && car.droppedCount == 0);
        // Release A and recenter RS
        sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_A);
        sendRs(dev, 0.0f, 0.0f);
        stepFrame(16);
        resumeCarSafe = resumeCarSafe && (player.grabbedObj == car && car.droppedCount == 0);

        // 2) Anti-Mouse-Hover Guard blocks Ritmix companion mouse in flight
        InputDevice mouseDev = new InputDevice(24, "GP-030BT Mouse", "bt:ritmix:mouse:24", 0x1949, 0x0402,
                InputDevice.SOURCE_MOUSE);
        MotionEvent hoverEv = new MotionEvent(MotionEvent.ACTION_HOVER_MOVE, InputDevice.SOURCE_MOUSE, mouseDev);
        boolean hoverBlocked = RebornGamepad.onGenericMotionEvent(hoverEv);

        // 3) DualSense unipolar RX/RY trigger [0..1] must NEVER hijack RS virtual touchpad
        resetEnv();
        InputDevice ds = new InputDevice(25, "Wireless Controller", "bt:sony:dualsense:25", 0x054C, 0x0CE6,
                InputDevice.SOURCE_JOYSTICK | InputDevice.SOURCE_GAMEPAD | InputDevice.SOURCE_DPAD)
                .addAxis(MotionEvent.AXIS_X, -1f, 1f, 0.05f)
                .addAxis(MotionEvent.AXIS_Y, -1f, 1f, 0.05f)
                .addAxis(MotionEvent.AXIS_Z, -1f, 1f, 0.05f)
                .addAxis(MotionEvent.AXIS_RZ, -1f, 1f, 0.05f)
                .addAxis(MotionEvent.AXIS_RX, 0f, 1f, 0f)
                .addAxis(MotionEvent.AXIS_RY, 0f, 1f, 0f)
                .addAxis(MotionEvent.AXIS_LTRIGGER, 0f, 1f, 0f)
                .addAxis(MotionEvent.AXIS_RTRIGGER, 0f, 1f, 0f);
        MotionEvent dsEv = new MotionEvent(MotionEvent.ACTION_MOVE, InputDevice.SOURCE_JOYSTICK, ds)
                .setAxis(MotionEvent.AXIS_Z, 0.0f).setAxis(MotionEvent.AXIS_RZ, 0.0f)
                .setAxis(MotionEvent.AXIS_RX, 0.9f).setAxis(MotionEvent.AXIS_RY, 1.0f);
        RebornGamepad.onGenericMotionEvent(dsEv);
        stepFrame(16);
        boolean unipolarBlocked = !RebornGamepad.isVirtualFingerDown() && !RebornGamepad.isClawHeld();

        // 4) 3-Save-Slot & hasLiveSlotProgress() API sanity (in-flight -> true, fresh slot -> false)
        setStatic(PlatformBridge.class, "activeSaveSlot", Integer.valueOf(0));
        setStatic(PlatformBridge.class, "activeSlotLoadedOnce", Boolean.FALSE);
        setStatic(PlatformBridge.class, "activeSlotLoadedDir", null);
        int slot0 = PlatformBridge.getActiveSaveSlot();
        PlatformBridge.setActiveSaveSlot(1);
        int slot1 = PlatformBridge.getActiveSaveSlot();
        String s1Name = PlatformBridge.getActiveSlotFileName("options.bin");
        boolean liveInFlight = PlatformBridge.hasLiveSlotProgress();
        GameScreen.game.gameState = 0;
        FrontEnd.totalCrystals = 0;
        FrontEnd.bestScore = 0;
        FrontEnd.gameStarted = false;
        FrontEnd.choosenControls = false;
        ScreenUpgrades.resetData();
        boolean liveFreshMenu = PlatformBridge.hasLiveSlotProgress();
        PlatformBridge.setActiveSaveSlot(0);
        boolean slotsOk = (slot0 == 0) && (slot1 == 1) && "slot2_options.bin".equals(s1Name)
                && liveInFlight && !liveFreshMenu;

        boolean pass = resumeCarSafe && hoverBlocked && unipolarBlocked && slotsOk;
        record("M13", "Pause-resume, Anti-Mouse, DualSense RX/RY & 3-Slot APIs", pass,
                String.format("resumeSafe=%b hoverBlk=%b unipBlk=%b slots=%b(s0=%d,s1=%d,f=%s,inF=%b,fresh=%b)",
                        resumeCarSafe, hoverBlocked, unipolarBlocked, slotsOk,
                        slot0, slot1, s1Name, liveInFlight, liveFreshMenu));
    }

    /** Bonus 14: True 30Hz-BT (1000/30ms on 120Hz 1000/120ms) 70ms Cross-Center Slingshot (V5-TP-08) */
    private static void test14_True30HzBtFast70msSlingshot() throws Exception {
        InputDevice dev = makeRitmixPad(26);
        GameObj car = setupCarryingCar(true, dev);
        double fStep = 1000.0 / 120.0;
        double pStep = 1000.0 / 30.0;
        double realT = 0.0;
        double nextP = 0.0;
        int dropMs = -1;
        while (realT <= 420.0) {
            if (realT + 1e-6 >= nextP) {
                int t = (int) Math.round(realT);
                float rx;
                if (t < 65) {
                    rx = -(0.15f + 0.78f * (t / 65.0f));
                } else if (t < 135) {
                    rx = -0.93f + 1.91f * ((t - 65) / 70.0f);
                } else if (t < 170) {
                    rx = -0.35f;
                } else {
                    rx = 0.0f;
                }
                sendRs(dev, rx, 0.0f);
                nextP += pStep;
            }
            int prevDrops = car.droppedCount;
            stepFrame((int) Math.round(fStep));
            if (car.droppedCount > prevDrops && dropMs < 0) {
                dropMs = (int) Math.round(realT);
            }
            realT += fStep;
        }
        float vx = car.lastDropVelXFp / 65536.0f;
        float vy = car.lastDropVelYFp / 65536.0f;
        boolean pass = (car.droppedCount == 1) && (vx > 55.0f) && (dropMs >= 130) && (player.deployEvents == 0);
        record("M14", "True 30Hz-BT 70ms cross-center slingshot (V5-TP-08)", pass,
                String.format("drop@%dms v=(%.1f,%.1f)m/s redep=%d", dropMs, vx, vy, player.deployEvents));
    }

    /** Bonus 15: R2 Throw -> Hold RS 300ms (past bounceGuard) -> Overshoot Release (60Hz & 30Hz-BT, V5-TP-09) */
    private static void test15_R2ThrowHoldRs300msOvershootZeroRedeploy() throws Exception {
        // 1) 60Hz release: +0.85 -> +0.05 (16ms) -> -0.42 (16ms) -> -0.25 -> 0.0
        InputDevice dev60 = makeRitmixPad(27);
        GameObj c60 = setupCarryingCar(true, dev60);
        sendRs(dev60, 0.85f, -0.40f);
        stepFrame(16); stepFrame(16);
        sendKey(dev60, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2);
        stepFrame(16);
        sendKey(dev60, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2);
        for (int t = 0; t < 300; t += 16) {
            sendRs(dev60, 0.85f, -0.40f);
            stepFrame(16);
        }
        sendRs(dev60, 0.05f, -0.02f); stepFrame(16);
        sendRs(dev60, -0.42f, 0.20f); stepFrame(16);
        sendRs(dev60, -0.25f, 0.10f); stepFrame(16);
        sendRs(dev60, 0.0f, 0.0f); stepFrame(16); stepFrame(16);
        int dep60 = player.deployEvents;

        // 2) 120Hz/30Hz-BT release: +0.85 -> +0.05 (40ms!) -> -0.42 (40ms!) -> 0.0
        InputDevice dev120 = makeRitmixPad(28);
        GameObj c120 = setupCarryingCar(true, dev120);
        sendRs(dev120, 0.85f, -0.40f);
        for (int i = 0; i < 4; i++) stepFrame(10);
        sendKey(dev120, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2);
        stepFrame(10);
        sendKey(dev120, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2);
        for (int i = 0; i < 32; i++) stepFrame(10); // 320ms past bounceGuardTimerMs!
        sendRs(dev120, 0.05f, -0.02f);
        for (int i = 0; i < 4; i++) stepFrame(10); // 40ms at 0.05 (clears settle, arms directional bounceGuard!)
        sendRs(dev120, -0.42f, 0.20f);
        for (int i = 0; i < 4; i++) stepFrame(10); // opposite overshoot absorbed!
        sendRs(dev120, 0.0f, 0.0f);
        for (int i = 0; i < 4; i++) stepFrame(10);
        int dep120 = player.deployEvents;

        boolean pass = (c60.droppedCount == 1 && dep60 == 0) && (c120.droppedCount == 1 && dep120 == 0);
        record("M15", "R2 throw -> hold RS 300ms -> release overshoot (V5-TP-09)", pass,
                String.format("60Hz(drop=%d,dep=%d) | 120Hz-BT(drop=%d,dep=%d)",
                        c60.droppedCount, dep60, c120.droppedCount, dep120));
    }

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.US);
        System.out.println("======================================================================================================");
        System.out.println("GRABATRON: REBORN v5 - 1:1 VIRTUAL TOUCHPAD RIGHT STICK vs VANILLA TOUCHSCREEN PARITY COMPARATOR");
        System.out.println("======================================================================================================");

        test01_DeployGrabLiftFirstReleaseParity();
        test02_HoldStillDecaysToZeroParity();
        test03_SwipeUpThrowParity();
        test04_SwipeUpRightAerialBossParity();
        test05_SwipeSidewaysRightParity();
        test06_CircularWreckingBallWhipParity();
        test07_DownwardSlamParity();
        test08_TouchOnlyHybridZeroInterference();
        test09_ExtraLifeReviveLiveBug1();
        test10_SpringOvershootBounceGuard();
        test11_ProportionalSpeedParity();
        test12_ErgonomicAssistAbducteeAndCal();
        test13_RegressionGuardsAndPlatformApis();
        test14_True30HzBtFast70msSlingshot();
        test15_R2ThrowHoldRs300msOvershootZeroRedeploy();

        int passed = 0;
        for (TestRow r : rows) {
            if (r.passed) passed++;
        }
        System.out.println("======================================================================================================");
        System.out.printf("SUMMARY: %d/%d PASSED%n", passed, rows.size());
        System.out.println("======================================================================================================");

        if (tempDir != null) {
            deleteRecursive(tempDir);
        }
        if (passed != rows.size()) {
            System.exit(1);
        }
    }

    private static void record(String id, String name, boolean passed, String detail) {
        rows.add(new TestRow(id, name, passed, detail));
        System.out.printf("[%s] %-4s | %-57s | %s%n",
                passed ? "PASS" : "FAIL", id, name, detail);
    }

    private static float clamp01(float v) {
        return v < 0.0f ? 0.0f : (v > 1.0f ? 1.0f : v);
    }

    private static boolean getFirstRelease() throws Exception {
        Field f = ObjPlayer.class.getDeclaredField("firstRelease");
        f.setAccessible(true);
        return f.getBoolean(null);
    }

    private static boolean getStaticBool(Class<?> cls, String name) throws Exception {
        Field f = cls.getDeclaredField(name);
        f.setAccessible(true);
        return f.getBoolean(null);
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
            if (kids != null) {
                for (File k : kids) deleteRecursive(k);
            }
        }
        f.delete();
    }
}
