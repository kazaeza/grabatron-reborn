import android.content.SharedPreferences;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import com.fgol.game.CampaignBridge;
import com.fgol.game.ConfirmScreen;
import com.fgol.game.FrontEnd;
import com.fgol.game.GameApp;
import com.fgol.game.GameLogic;
import com.fgol.game.GameObj;
import com.fgol.game.GameScreen;
import com.fgol.game.IAPScreen;
import com.fgol.game.MapScreen;
import com.fgol.game.MissionManager;
import com.fgol.game.ObjPlayer;
import com.fgol.game.OptionsScreen;
import com.fgol.game.PlatformBridge;
import com.fgol.game.ScreenUpgrades;
import com.fgol.game.ShipBridge;
import com.fgol.lib.gfx.BaseScreen;
import com.fgol.lib.gui.control.GuiControl;
import com.fgol.lib.gui.layout.ScreenLayout;
import com.fgol.lib.gui.layout.ScreenStack;
import com.fgol.platform.graphics.fgolCanvas;
import com.fgol.platform.graphics.fgolGraphics;
import com.fgol.platform.system.Host;
import com.fgol.reborn.CampaignManager;
import com.fgol.reborn.RebornDisplayAudio;
import com.fgol.reborn.RebornGamepad;
import com.fgol.reborn.RebornShipSystems;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Grabatron: REBORN v1 — Adversarial Red-Team Gamepad & Save-Persistence Emulator Stress Suite.
 * Executes DIRECTLY against compiled production bytecode:
 *   - com.fgol.reborn.RebornGamepad
 *   - com.fgol.game.PlatformBridge
 *   - com.fgol.game.ShipBridge
 *   - com.fgol.reborn.CampaignManager
 *   - com.fgol.game.CampaignBridge
 * wired to the exact decompiled APK frame-order pipeline:
 *   Host.processInternal -> fgolCanvas.beginInputProcessing -> FrontEnd.process
 *   -> PlatformBridge.syncSafeLayoutIfNeeded (RebornGamepad.processFrame)
 *   -> GameScreen.process -> GameLogic.refreshControlTilt (afterRefreshControlTilt)
 *   -> GameLogic.refreshControlTouch (afterRefreshControlTouch)
 *   -> ObjPlayer.updateMovementControl -> ObjPlayer.updateGrabbedObjMovement
 *   -> ObjPlayer.updateClawControl (applyGamepadClaw) -> releaseGrabbedObj
 *   -> ObjInteractive.aiGotoStateDropped -> fgolCanvas.endInputProcessing
 */
public final class GamepadEmulatorSuite {

    static final class TestHost extends GameApp {
        TestHost(File dir) {
            this.filesDir = dir;
            Host.instance = this;
            Host.loaded = true;
            Host.hasFocus = true;
            Host.applicationPaused = false;
        }
    }

    static final class CaseResult {
        final String id;
        final String name;
        final boolean passed;
        final String severity; // OK / P0-CRITICAL / P1-HIGH / P2-POLISH
        final String detail;
        CaseResult(String id, String name, boolean passed, String severity, String detail) {
            this.id = id;
            this.name = name;
            this.passed = passed;
            this.severity = severity;
            this.detail = detail;
        }
    }

    private static final List<CaseResult> results = new ArrayList<CaseResult>();
    private static TestHost host;
    private static FrontEnd frontEnd;
    private static GameScreen gameScreen;
    private static ObjPlayer player;
    private static fgolGraphics gfx;
    private static File tempDir;

    // Virtual gamepad profiles
    private static InputDevice makeRitmixPad(int id) {
        return new InputDevice(id, "GP-030BT", "bt:ritmix:gp030bt:" + id, 0x1949, 0x0402,
                InputDevice.SOURCE_JOYSTICK | InputDevice.SOURCE_GAMEPAD | InputDevice.SOURCE_DPAD | InputDevice.SOURCE_KEYBOARD)
                .addAxis(MotionEvent.AXIS_X, -1f, 1f, 0.08f)
                .addAxis(MotionEvent.AXIS_Y, -1f, 1f, 0.08f)
                .addAxis(MotionEvent.AXIS_Z, -1f, 1f, 0.08f)
                .addAxis(MotionEvent.AXIS_RZ, -1f, 1f, 0.08f)
                .addAxis(MotionEvent.AXIS_HAT_X, -1f, 1f, 0f)
                .addAxis(MotionEvent.AXIS_HAT_Y, -1f, 1f, 0f)
                .addAxis(MotionEvent.AXIS_LTRIGGER, 0f, 1f, 0f)
                .addAxis(MotionEvent.AXIS_RTRIGGER, 0f, 1f, 0f);
    }

    private static InputDevice makeRitmixDualMouse(int id) {
        return new InputDevice(id, "GP-030BT Mouse", "bt:ritmix:mouse:" + id, 0x1949, 0x0402,
                InputDevice.SOURCE_MOUSE);
    }

    private static InputDevice makeDualSenseUnipolarTriggerPad(int id) {
        return new InputDevice(id, "Wireless Controller", "bt:sony:dualsense:" + id, 0x054C, 0x0CE6,
                InputDevice.SOURCE_JOYSTICK | InputDevice.SOURCE_GAMEPAD | InputDevice.SOURCE_DPAD)
                .addAxis(MotionEvent.AXIS_X, -1f, 1f, 0.05f)
                .addAxis(MotionEvent.AXIS_Y, -1f, 1f, 0.05f)
                .addAxis(MotionEvent.AXIS_Z, -1f, 1f, 0.05f)
                .addAxis(MotionEvent.AXIS_RZ, -1f, 1f, 0.05f)
                .addAxis(MotionEvent.AXIS_RX, 0f, 1f, 0f) // Unipolar L2 mirror [0..1]
                .addAxis(MotionEvent.AXIS_RY, 0f, 1f, 0f) // Unipolar R2 mirror [0..1]
                .addAxis(MotionEvent.AXIS_LTRIGGER, 0f, 1f, 0f)
                .addAxis(MotionEvent.AXIS_RTRIGGER, 0f, 1f, 0f);
    }

    // Current raw stick state for packet generation
    private static float curLX, curLY, curZ, curRZ, curRX, curRY, curLT, curRT;
    private static int simClawVelXFp = 0;
    private static int simClawVelYFp = 0;

    private static void resetEnvironment() throws Exception {
        SharedPreferences.clearAll();
        if (tempDir != null) {
            deleteRecursive(tempDir);
        }
        tempDir = new File(System.getProperty("java.io.tmpdir"), "grabatron_reborn_qa_" + System.nanoTime());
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
        FrontEnd.gameStarted = false;
        FrontEnd.choosenControls = false;
        FrontEnd.firstBootEver = true;
        FrontEnd.upgradingFromPaidVersion = false;
        FrontEnd.upgradingFromPreviousVersion = false;
        GameScreen.currentDialog = null;
        GameScreen.isGameOverSeq = false;
        GameScreen.dpad_pressed = false;
        GameScreen.dpad[0] = 0;
        GameScreen.dpad[1] = 0;
        GameScreen.pauseToggleCount = 0;
        GameScreen.resumeCount = 0;
        GameScreen.confirmNoCount = 0;
        GameScreen.popExtraLifeCount = 0;
        GameScreen.showExtraLifeDialog = false;
        gameScreen.controlList.removeElement(GameScreen.cellExtraLife);
        GameScreen.game.gameState = 2;
        GameScreen.game.fpControlSensitivity = 49152; // 0.75
        GameScreen.game.resetSwipe();
        player.resetClawForTest();
        fgolCanvas.resetAllForTest();
        RebornShipSystems.resetSpy();

        curLX = curLY = curZ = curRZ = curRX = curRY = curLT = curRT = 0f;
        simClawVelXFp = 0;
        simClawVelYFp = 0;

        // Hard-reset RebornGamepad & PlatformBridge static fields via reflection
        resetStaticGamepad();
        setStatic(PlatformBridge.class, "optionsLoadedOnce", Boolean.FALSE);
        setStatic(PlatformBridge.class, "rsSwipeOwned", Boolean.FALSE);
        setStatic(PlatformBridge.class, "cachedControlSensitivity", Integer.valueOf(0));
        setStatic(PlatformBridge.class, "lastGamepadClockNs", Long.valueOf(0L));
        setStatic(CampaignManager.class, "loadedOnce", Boolean.FALSE);
        setStatic(CampaignManager.class, "migrationApplied", Boolean.FALSE);
        setStatic(CampaignManager.class, "chapter", Integer.valueOf(0));
        setStatic(CampaignManager.class, "cluesMask", Integer.valueOf(0));
        setStatic(CampaignManager.class, "bossesDefeatedMask", Integer.valueOf(0));
        setStatic(CampaignManager.class, "ship6BlueprintUnlocked", Boolean.FALSE);
        setStatic(CampaignManager.class, "hasLoadedShipAmmo", Boolean.FALSE);
        setStaticOptional(CampaignManager.class, "stageIndex", Integer.valueOf(0));
        setStaticOptional(CampaignManager.class, "stageProgress", Integer.valueOf(0));
        setStaticOptional(PlatformBridge.class, "boostTouchSuppressPointerMask", Integer.valueOf(0));
        setStaticOptional(PlatformBridge.class, "activeSaveSlot", Integer.valueOf(0));
        setStaticOptional(PlatformBridge.class, "activeSlotLoadedOnce", Boolean.FALSE);
        setStaticOptional(PlatformBridge.class, "activeSlotLoadedDir", null);
        setStaticOptional(PlatformBridge.class, "hasGlobalPrefs", Boolean.FALSE);
        setStaticOptional(PlatformBridge.class, "globalPrefBits", Integer.valueOf(0));
        setStaticOptional(CampaignBridge.class, "saveSlotsScreen", null);
        setStaticOptional(CampaignBridge.class, "dialogResetProgress", null);
        setStaticOptional(CampaignBridge.class, "cachedMainSlotsBtnImg", null);
        ScreenStack.ctrlRightSoftKey.executeCount = 0;
        ScreenStack.ctrlRightSoftKey.hidden = false;
        GameApp.continueGameAvailable = false;
        MissionManager.get().completedMask = 0;
        ShipBridge.onResetData();
    }

    private static void resetStaticGamepad() throws Exception {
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
        setStatic(RebornGamepad.class, "thumbLHeld", Boolean.FALSE);
        setStatic(RebornGamepad.class, "thumbRHeld", Boolean.FALSE);
        setStatic(RebornGamepad.class, "transientResetPending", Boolean.FALSE);
        setStaticOptional(RebornGamepad.class, "snapPending", Boolean.FALSE);
        setStaticOptional(RebornGamepad.class, "snapConfirmTimerMs", Integer.valueOf(0));
        setStaticOptional(RebornGamepad.class, "snapCenterHoldMs", Integer.valueOf(0));
        setStaticOptional(RebornGamepad.class, "lastThrowPeakMag", Float.valueOf(0f));
        setStaticOptional(RebornGamepad.class, "grabInitDirX", Float.valueOf(0f));
        setStaticOptional(RebornGamepad.class, "grabInitDirY", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "lastRawLX", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "lastRawLY", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "lastRawZ", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "lastRawRZ", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "lastRawRX", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "lastRawRY", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "centerLX", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "centerLY", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "centerZ", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "centerRZ", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "centerRX", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "centerRY", Float.valueOf(0f));
        setStatic(RebornGamepad.class, "cursorX", Float.valueOf(-1f));
        setStatic(RebornGamepad.class, "cursorY", Float.valueOf(-1f));
        setStatic(RebornGamepad.class, "cursorVisible", Boolean.FALSE);
        setStatic(RebornGamepad.class, "cursorPointerDown", Boolean.FALSE);
        setStatic(RebornGamepad.class, "cursorPressedThisFrame", Boolean.FALSE);
        setStatic(RebornGamepad.class, "cursorIdleMs", Integer.valueOf(0));
        setStatic(RebornGamepad.class, "toastTimerMs", Integer.valueOf(0));
        setStatic(RebornGamepad.class, "lastPauseToggleMs", Long.valueOf(0L));
        setStatic(RebornGamepad.class, "wasInFlightLastFrame", Boolean.FALSE);
    }

    private static void setStatic(Class<?> cls, String name, Object val) throws Exception {
        Field f = cls.getDeclaredField(name);
        f.setAccessible(true);
        f.set(null, val);
    }

    private static void setStaticOptional(Class<?> cls, String name, Object val) {
        try {
            Field f = cls.getDeclaredField(name);
            f.setAccessible(true);
            f.set(null, val);
        } catch (Throwable ignored) {
        }
    }

    private static Object getStatic(Class<?> cls, String name) throws Exception {
        Field f = cls.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(null);
    }

    private static void sendAxes(InputDevice dev, float lx, float ly, float z, float rz) {
        curLX = lx; curLY = ly; curZ = z; curRZ = rz;
        MotionEvent ev = new MotionEvent(MotionEvent.ACTION_MOVE, InputDevice.SOURCE_JOYSTICK, dev)
                .setAxis(MotionEvent.AXIS_X, curLX)
                .setAxis(MotionEvent.AXIS_Y, curLY)
                .setAxis(MotionEvent.AXIS_Z, curZ)
                .setAxis(MotionEvent.AXIS_RZ, curRZ)
                .setAxis(MotionEvent.AXIS_RX, curRX)
                .setAxis(MotionEvent.AXIS_RY, curRY)
                .setAxis(MotionEvent.AXIS_LTRIGGER, curLT)
                .setAxis(MotionEvent.AXIS_RTRIGGER, curRT);
        RebornGamepad.onGenericMotionEvent(ev);
    }

    private static void sendFullAxes(InputDevice dev, float lx, float ly, float z, float rz, float rx, float ry, float lt, float rt) {
        curLX = lx; curLY = ly; curZ = z; curRZ = rz; curRX = rx; curRY = ry; curLT = lt; curRT = rt;
        MotionEvent ev = new MotionEvent(MotionEvent.ACTION_MOVE, InputDevice.SOURCE_JOYSTICK, dev)
                .setAxis(MotionEvent.AXIS_X, curLX)
                .setAxis(MotionEvent.AXIS_Y, curLY)
                .setAxis(MotionEvent.AXIS_Z, curZ)
                .setAxis(MotionEvent.AXIS_RZ, curRZ)
                .setAxis(MotionEvent.AXIS_RX, curRX)
                .setAxis(MotionEvent.AXIS_RY, curRY)
                .setAxis(MotionEvent.AXIS_LTRIGGER, curLT)
                .setAxis(MotionEvent.AXIS_RTRIGGER, curRT);
        RebornGamepad.onGenericMotionEvent(ev);
    }

    private static boolean sendKey(InputDevice dev, int action, int keyCode, int repeat) {
        int src = (dev != null) ? dev.getSources() : InputDevice.SOURCE_KEYBOARD;
        KeyEvent ev = new KeyEvent(action, keyCode, src, dev, repeat);
        return RebornGamepad.onKeyEvent(ev);
    }

    /**
     * Runs ONE EXACT production frame following the verified APK execution order:
     * Host.processInternal -> beginInputProcessing -> FrontEnd.process
     * -> PlatformBridge.syncSafeLayoutIfNeeded (RebornGamepad.processFrame)
     * -> GameScreen.process -> GameLogic.refreshControlTilt -> refreshControlTouch
     * -> ObjPlayer.updateMovementControl -> updateGrabbedObjMovement
     * -> ObjPlayer.updateClawControl -> animateClaw -> paintGamepadOverlay -> endInputProcessing.
     */
    private static void stepFrame(int dtMs) {
        // Exact Host.processInternal() clamp [10..67]
        int clamped = (dtMs < 10) ? 10 : (dtMs > 67 ? 67 : dtMs);
        Host.lastFrameTime = clamped;
        Host.fp_deltatime = clamped * 66;
        GameLogic.fpInvDeltaTime = (int) (4294967296L / (long) Host.fp_deltatime);

        fgolCanvas.beginInputProcessing();

        // 1) Top of FrontEnd.process(): PlatformBridge.syncSafeLayoutIfNeeded()
        PlatformBridge.syncSafeLayoutIfNeeded();

        // 2) Active screen processing
        if (PlatformBridge.isInActiveFlight()) {
            // GameScreen.process() -> GameLogic.process()
            GameScreen.game.refreshControlTilt();
            GameScreen.game.refreshControlTouch();
            player.updateMovementControl();
            // World.updateObjectMovementAndCollision -> ObjPlayer.updateMovement -> updateGrabbedObjMovement
            player.updateGrabbedObjMovement(simClawVelXFp, simClawVelYFp);
            // ObjPlayer.process -> updateAIState -> updateClawControl -> updateAnimation
            player.updateClawControl();
            player.animateClaw(Host.fp_deltatime);
        } else if (FrontEnd.currentContainer == FrontEnd.screenUpgrades && FrontEnd.currentDialog == null) {
            FrontEnd.screenUpgrades.process();
        }

        // 3) End of FrontEnd.paintScreen(): PlatformBridge.paintGamepadOverlay(g)
        PlatformBridge.paintGamepadOverlay(gfx);

        fgolCanvas.endInputProcessing();
    }

    /**
     * Runs a timed sequence of frames at either 60Hz (dt=16ms) or 120Hz (dt=8.33ms -> Host clamps 10ms)
     * with optional 30Hz Bluetooth packet quantization (new MotionEvent only every 33ms real time!).
     */
    interface StickProfile {
        void sample(int realTimeMs, float[] outRsXY);
    }

    private static void runTimedMotion(InputDevice dev, int durationMs, boolean is120Hz30HzBt, StickProfile profile) {
        double frameStepMs = is120Hz30HzBt ? 8.3333 : 16.0;
        double btPacketPeriodMs = is120Hz30HzBt ? 33.3333 : 16.0;
        double realT = 0.0;
        double nextPacketT = 0.0;
        float[] rs = new float[2];
        while (realT <= durationMs) {
            if (realT + 1e-6 >= nextPacketT) {
                profile.sample((int) Math.round(realT), rs);
                sendAxes(dev, curLX, curLY, rs[0], rs[1]);
                nextPacketT += btPacketPeriodMs;
            }
            stepFrame((int) Math.round(frameStepMs));
            realT += frameStepMs;
        }
    }

    private static void record(String id, String name, boolean passed, String severity, String detail) {
        results.add(new CaseResult(id, name, passed, passed ? "PASS" : severity, detail));
        System.out.printf("[%s] %-7s | %-56s | %s%n",
                passed ? "PASS" : severity, id, name, detail);
    }

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.US);
        System.out.println("========================================================================================================");
        System.out.println("GRABATRON: REBORN v4 — ADVERSARIAL RED-TEAM GAMEPAD & 3-SLOT SAVE EMULATOR SUITE (REAL PRODUCTION BYTECODE)");
        Locale.setDefault(Locale.US);
        System.out.println("========================================================================================================");

        testS01_HeavyDriftAutoZeroAndManualCal();
        testS01b_UnipolarTriggerRxRyHijack();
        testS02_GentleGrabAndRelaxToCenter(false);
        testS02_GentleGrabAndRelaxToCenter(true);
        testS03a_SlowLinearCarryAcrossCenter(false);
        testS03a_SlowLinearCarryAcrossCenter(true);
        testS03b_SlowCircularWreckingBallAccidentalDrop(false);
        testS03b_SlowCircularWreckingBallAccidentalDrop(true);
        testS04_SteadyRimHold1500msThenRelease(false);
        testS04_SteadyRimHold1500msThenRelease(true);
        testS05_ArcWhipThrowWithSpringOvershoot(false);
        testS05_ArcWhipThrowWithSpringOvershoot(true);
        testS06a_CenterToRimFlickThrow(false);
        testS06a_CenterToRimFlickThrow(true);
        testS06b_TwoStepOvershootAt120Hz30HzBt();
        testS07a_CrossCenterSlingshotSlowWindup(false);
        testS07a_CrossCenterSlingshotSlowWindup(true);
        testS07b_CrossCenterSlingshotFastWindupBackfire(false);
        testS07b_CrossCenterSlingshotFastWindupBackfire(true);
        testS08a_ExplicitR2AThrowAimedAndDualDedup();
        testS08b_ExplicitAThrowCenteredDrop();
        testS08c_ClawState1ClosingAnimRaceOnR2Throw();
        testS09_AbductionTargetWhipAndAbortYeet();
        testS10_ChaosStormDuringFlight();
        testS11a_PauseFadeToFlightStaleCanvas256Leak(false);
        testS11a_PauseFadeToFlightStaleCanvas256Leak(true);
        testS11b_ResetTransientInputsStuckPointerCheck();
        testS11c_MenuToFlightEmptyClawSpontaneousDeploy();
        testS12_Hangar6ShipScrollingCursorAndBack();
        testS13_TouchGamepadHybridBothModes();
        testS14a_AtomicSave0ByteBakFallback();
        testS14b_AtomicSaveTruncatedPoisonsBak();
        testS14c_LegacyV1SaveMigration();
        testS14d_V5Bloated6ShipMigration();
        testS14e_ColdBootCampaignSaveDestruction();
        testS14f_CorruptV6ZeroCountsWipesInsteadOfBak();
        testS15_L3PressBeforeFirstMotionShowsFakeToast();
        // --- PHASE 4D ADVERSARIAL V2 BREAKER CASES ---
        testS16a_MediumSpeedCrossCenterSlingshot(false);
        testS16a_MediumSpeedCrossCenterSlingshot(true);
        testS16b_DiagonalCrossCenterSlingshot(false);
        testS16b_DiagonalCrossCenterSlingshot(true);
        testS16c_HeavySpringOvershoot050GapTrap(false);
        testS16c_HeavySpringOvershoot050GapTrap(true);
        testS16d_True120HzRealDt8msKinematics();
        testS16e_Deliberate200msSlingshot(false);
        testS16e_Deliberate200msSlingshot(true);
        testS17a_MidFlightAggressiveSteerL3Blocked();
        testS17b_MidFlightCruiseSteerSingleL3ClickPoison();
        testS18_ResetTransientInputsClearsSnapPendingOnGlThread();
        testS19a_PauseQuickTapAResumeNoClawDrop();
        testS19b_PauseToFlightPreservesActiveTouchDpadFinger();
        testS20a_ClawState1AbducteeR2MashNeverPromotes();
        testS20b_ClawState1ExpandingChainQuickThrow();
        testS21a_PerShipAmmoIsolationNoDeletionOnSwitch();
        testS21b_ColdBootPerShipAmmoPersistenceV2();
        testS21c_CorruptCampaignBinBakRestoresAmmo();
        testS21d_LegacyCampaignV1UpgradePreservesActiveAmmo();
        testS21e_ExplicitOptionsResetAllWipesCampaignAndAmmo();
        testS22a_RitmixConnectWithThumbDeflectedVsStuckTriggerPair();
        testS22b_DualSenseUnipolarSurvivesManualRecalibration();
        testS24_DoubleCrashTruncatedOptionsBakRecovery();
        // --- PHASE 5C LIVE PIXEL 10 PRO / RITMIX GP-030BT REGRESSION SUITE ---
        testS25_ExtraLifeSaveMeReviveRestoresFlightClawNotMouse();
        testS26a_StraightUpFlickReleaseWithGravityAndOvershoot(false);
        testS26a_StraightUpFlickReleaseWithGravityAndOvershoot(true);
        testS26b_DiagonalUpRightFlickReleaseWithGravity(false);
        testS26b_DiagonalUpRightFlickReleaseWithGravity(true);
        testS26c_AimUp600msThenR2AndChainSwingAssist();
        testS26c_AimUp600msThenReleaseThrowsUpward();
        testS26c_AimUp600msLiftThumbOvershootThenPressAThrowsUpward();
        testS26d_SidewaysRightFlickWhileDescendingWithGravity(false);
        testS26d_SidewaysRightFlickWhileDescendingWithGravity(true);
        testS26e_GrabDeflectedThenImmediateUpWhipAndGentleGrabStaysLocked();
        testS27a_IntentionalStraightDownSlamStillThrowsDownward();
        testS27b_SidewaysLeftFlickWhileDescendingWithGravity();
        testS27c_BackToBackDoubleUpThrowNoOvershootMemoryLeak();
        testS27d_AimUpThenSlowlyRotateDownDisarmsAndStaysLocked();
        testS27e_GamepadR2ThrowWorksCleanlyWithNewBoostTouchMask();
        testS27f_ExtraLifeDeclinedToGameOverCursorWorksNoSplitBrain();
        testS28a_ThreeSaveSlotsFileRoutingAndCrossSlotIsolation();
        testS28b_ColdBootActiveSlotResumeAndPerSlotBakRecovery();
        testS28c_NonActiveWipeAndOptionsResetSlotScopeIsolation();
        testS28d_SaveSlotsScreenLayoutHitboxesOn714And480NoOverlap();
        testS28e_SaveSlotsScreenGamepadCursorAR2AndBBackEndToEnd();
        testS28f_CorruptActiveSlotDatFallbackToSlot1();
        testS29a_ContinueRunPromptGamepadCursorYesNoAndBAndMapGuard();
        testS29b_EmptySlotNoDirtyAcrossWipeSwitchMinimizeAndGlobalPrefsColdBoot();
        testS29c_OptionsResetSlotLeavesEmptyCleanlyWithoutDirtyingDisk();
        testS29d_SaveSlotsScreenNotched568x320SafeBottomClearance();

        int passCount = 0, p0 = 0, p1 = 0, p2 = 0;
        for (CaseResult r : results) {
            if (r.passed) passCount++;
            else if ("P0-CRITICAL".equals(r.severity)) p0++;
            else if ("P1-HIGH".equals(r.severity)) p1++;
            else p2++;
        }
        Locale.setDefault(Locale.US);
        System.out.println("========================================================================================================");
        System.out.printf("SUMMARY: %d/%d PASSED | DEFECTS EXPOSED: %d (P0-CRITICAL=%d, P1-HIGH=%d, P2-POLISH=%d)%n",
                passCount, results.size(), results.size() - passCount, p0, p1, p2);
        Locale.setDefault(Locale.US);
        System.out.println("========================================================================================================");

        if (tempDir != null) deleteRecursive(tempDir);
    }

    // -------------------------------------------------------------------------
    // S01: Heavy hardware drift (-0.35, +0.18) auto-zero + L3/R3/SELECT + asymmetric full speed
    // -------------------------------------------------------------------------
    private static void testS01_HeavyDriftAutoZeroAndManualCal() throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);

        // Resting drift (-0.35, +0.18) on connect
        sendAxes(dev, -0.35f, +0.18f, -0.30f, +0.20f);
        stepFrame(16);
        float restX = RebornGamepad.getFlightStickX();
        float restY = RebornGamepad.getFlightStickY();

        // Asymmetric full LEFT (-1.0) and full RIGHT (+1.0)
        sendAxes(dev, -1.0f, +0.18f, -0.30f, +0.20f);
        stepFrame(16);
        float leftX = RebornGamepad.getFlightStickX();
        int leftTilt = GameScreen.game.fpControlTiltX;
        int leftDesVel = player.lastDesiredVelX;

        sendAxes(dev, +1.0f, +0.18f, -0.30f, +0.20f);
        stepFrame(16);
        float rightX = RebornGamepad.getFlightStickX();
        int rightTilt = GameScreen.game.fpControlTiltX;
        int rightDesVel = player.lastDesiredVelX;

        // Extreme drift exceeding auto-zero (hypot = 0.538 >= 0.50) + intentional L3+R3 mid-flight cal
        resetEnvironment();
        InputDevice dev2 = makeRitmixPad(8);
        sendAxes(dev2, -0.46f, +0.28f, 0f, 0f);
        stepFrame(16);
        float beforeCal = RebornGamepad.getFlightStickX();
        sendKey(dev2, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_THUMBL, 0);
        sendKey(dev2, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_THUMBR, 0);
        sendKey(dev2, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_THUMBR, 0);
        sendKey(dev2, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_THUMBL, 0);
        sendAxes(dev2, -0.46f, +0.28f, 0f, 0f);
        stepFrame(16);
        float afterL3R3 = RebornGamepad.getFlightStickX();

        // Verify persisted to reborn_gamepad_cal
        SharedPreferences.InMemoryPrefs store = (SharedPreferences.InMemoryPrefs) SharedPreferences.getStore("reborn_gamepad_cal");
        boolean savedInPrefs = !store.data.isEmpty();

        // Also verify single L3 in Pause menu calibrates extreme drift cleanly
        resetEnvironment();
        InputDevice dev3 = makeRitmixPad(10);
        GameScreen.currentDialog = GameScreen.menuPause;
        sendAxes(dev3, -0.46f, +0.28f, 0f, 0f);
        stepFrame(16);
        sendKey(dev3, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_THUMBL, 0);
        sendKey(dev3, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_THUMBL, 0);
        sendAxes(dev3, -0.46f, +0.28f, 0f, 0f);
        stepFrame(16);
        float afterMenuL3 = RebornGamepad.getFlightStickX();

        boolean ok = Math.abs(restX) < 0.001f && Math.abs(restY) < 0.001f
                && leftX <= -0.999f && rightX >= 0.999f
                && Math.abs(leftDesVel + player.fpMovementSpeedFast) < 2000
                && Math.abs(rightDesVel - player.fpMovementSpeedFast) < 2000
                && Math.abs(beforeCal) > 0.1f && Math.abs(afterL3R3) < 0.001f
                && Math.abs(afterMenuL3) < 0.001f && savedInPrefs;

        record("S01", "Heavy drift (-0.35,+0.18) auto-zero + asym full speed + L3+R3/menu-L3 cal", ok, "P1-HIGH",
                String.format("rest=(%.2f,%.2f) leftX=%.3f(tilt=%d) rightX=%.3f(tilt=%d) pre=%.2f postL3R3=%.2f postMenuL3=%.2f prefs=%b",
                        restX, restY, leftX, leftTilt, rightX, rightTilt, beforeCal, afterL3R3, afterMenuL3, savedInPrefs));
    }

    // -------------------------------------------------------------------------
    // S01b: Adversarial DualSense/HID unipolar AXIS_RX/AXIS_RY trigger hijack of RS!
    // -------------------------------------------------------------------------
    private static void testS01b_UnipolarTriggerRxRyHijack() throws Exception {
        resetEnvironment();
        InputDevice dev = makeDualSenseUnipolarTriggerPad(9);
        // Connect at rest (all 0.0 -> rxPairBlockedByExtreme stays FALSE!)
        sendFullAxes(dev, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f);
        stepFrame(16);

        // Grab car, aim RS LEFT (-0.70, 0.0), then pull R2 (AXIS_RTRIGGER=1.0 AND AXIS_RY=1.0)
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);
        for (int i = 0; i < 20; i++) {
            sendFullAxes(dev, 0f, 0f, -0.70f, 0f, 0f, 0f, 0f, 0f);
            stepFrame(16);
        }
        // Pull R2 -> triggers both RTRIGGER=1.0 and RY=1.0
        sendFullAxes(dev, 0f, 0f, -0.70f, 0f, 0f, 1.0f, 0f, 1.0f);
        stepFrame(16);

        float vx = car.lastDropVelXFp / 65536f;
        float vy = car.lastDropVelYFp / 65536f;
        // Player aimed LEFT (-0.70, 0.0), so car MUST launch LEFT (vx < -50, |vy| < 15), NOT straight DOWN!
        boolean ok = (car.droppedCount == 1) && (vx < -50f) && (Math.abs(vy) < 15f);
        record("S01b", "Unipolar AXIS_RX/RY trigger mirror must NOT hijack RS aim", ok, "P1-HIGH",
                String.format("aimed=(-0.70,0) R2_RY=1.0 -> dropCount=%d launchVel=(%.1f, %.1f) m/s",
                        car.droppedCount, vx, vy));
    }

    // -------------------------------------------------------------------------
    // S02: Gentle grab + relax thumb to center -> MUST STAY LOCKED
    // -------------------------------------------------------------------------
    private static void testS02_GentleGrabAndRelaxToCenter(boolean is120Hz) throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        String tag = is120Hz ? "120Hz/30Hz-BT" : "60Hz";
        sendAxes(dev, 0f, 0f, 0f, 0.85f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        // Hold down for 100ms then snap-relax thumb to (0,0) and stay 300ms
        runTimedMotion(dev, 400, is120Hz, (t, out) -> {
            if (t < 100) { out[0] = 0f; out[1] = 0.85f; }
            else { out[0] = 0f; out[1] = 0f; }
        });

        boolean ok = (player.grabbedObj == car) && (car.droppedCount == 0);
        record("S02-" + (is120Hz ? "120" : "60"), "Gentle grab + relax thumb to center stays locked (" + tag + ")", ok, "P0-CRITICAL",
                String.format("stillLocked=%b dropped=%d", player.grabbedObj == car, car.droppedCount));
    }

    // -------------------------------------------------------------------------
    // S03a: Slow linear wrecking-ball carry & pass through center -> MUST STAY LOCKED
    // -------------------------------------------------------------------------
    private static void testS03a_SlowLinearCarryAcrossCenter(boolean is120Hz) throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        String tag = is120Hz ? "120Hz/30Hz-BT" : "60Hz";
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        // Hold 300ms past grace, then slowly sweep (-0.7, 0) -> (+0.7, 0) -> (-0.7, 0) over 1400ms
        runTimedMotion(dev, 1700, is120Hz, (t, out) -> {
            if (t < 300) { out[0] = 0f; out[1] = 0f; }
            else {
                double phase = (t - 300) / 1400.0 * 2.0 * Math.PI;
                out[0] = (float) (0.70 * Math.sin(phase));
                out[1] = 0.15f;
            }
        });

        boolean ok = (player.grabbedObj == car) && (car.droppedCount == 0);
        record("S03a-" + (is120Hz ? "120" : "60"), "Slow linear carry across center stays locked (" + tag + ")", ok, "P0-CRITICAL",
                String.format("stillLocked=%b dropped=%d", player.grabbedObj == car, car.droppedCount));
    }

    // -------------------------------------------------------------------------
    // S03b: Adversarial slow circular wrecking-ball carry (100 deg/s, 80 deg arc) then center!
    // -------------------------------------------------------------------------
    private static void testS03b_SlowCircularWreckingBallAccidentalDrop(boolean is120Hz) throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        String tag = is120Hz ? "120Hz/30Hz-BT" : "60Hz";
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        // Past grace (300ms), slowly steer wrecking ball in calm 125 deg/s arc for 650ms (81 deg),
        // then relax thumb back to center! (Still nearly 2x slower than 230 deg/s whip threshold!)
        runTimedMotion(dev, 1200, is120Hz, (t, out) -> {
            if (t < 300) {
                out[0] = 0f; out[1] = 0f;
            } else if (t < 950) {
                double deg = ((t - 300) / 1000.0) * 125.0; // calm 125 deg/s (vs 230 deg/s whip!)
                double rad = Math.toRadians(90.0 - deg);
                out[0] = (float) (0.85 * Math.cos(rad));
                out[1] = (float) (0.85 * Math.sin(rad));
            } else {
                // Relax thumb to center (spring settles in 33ms)
                out[0] = 0f; out[1] = 0f;
            }
        });

        boolean ok = (player.grabbedObj == car) && (car.droppedCount == 0);
        record("S03b-" + (is120Hz ? "120" : "60"), "Slow wrecking-ball carry (125deg/s,81deg) + relax MUST stay locked (" + tag + ")",
                ok, "P1-HIGH",
                String.format("stillLocked=%b dropped=%d launchVel=(%.1f,%.1f) m/s",
                        player.grabbedObj == car, car.droppedCount, car.lastDropVelXFp / 65536f, car.lastDropVelYFp / 65536f));
    }

    // -------------------------------------------------------------------------
    // S04: Steady rim hold (1.5s) then gentle release -> MUST STAY LOCKED
    // -------------------------------------------------------------------------
    private static void testS04_SteadyRimHold1500msThenRelease(boolean is120Hz) throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        String tag = is120Hz ? "120Hz/30Hz-BT" : "60Hz";
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        // Snap to rim (arms whip initially), HOLD steady for 1.5s (must disarm after 280ms), then release!
        runTimedMotion(dev, 2200, is120Hz, (t, out) -> {
            if (t < 300) { out[0] = 0f; out[1] = 0f; }
            else if (t < 1850) { out[0] = 0.96f; out[1] = 0f; }
            else { out[0] = 0f; out[1] = 0f; }
        });

        boolean ok = (player.grabbedObj == car) && (car.droppedCount == 0);
        record("S04-" + (is120Hz ? "120" : "60"), "Steady rim hold 1.5s + release stays locked (" + tag + ")", ok, "P0-CRITICAL",
                String.format("stillLocked=%b dropped=%d", player.grabbedObj == car, car.droppedCount));
    }

    // -------------------------------------------------------------------------
    // S05: Arc Whip-Throw (>= 70 deg fast swing + release + spring overshoot)
    // -------------------------------------------------------------------------
    private static void testS05_ArcWhipThrowWithSpringOvershoot(boolean is120Hz) throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        String tag = is120Hz ? "120Hz/30Hz-BT" : "60Hz";
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        final boolean[] bounceRedeploy = { false };
        final int[] deployBefore = { player.deployEvents };

        // 0..300ms: center (past grace)
        // 300..480ms: fast 95-deg arc from bottom (0, +0.95) to right (+0.95, -0.08)
        // 480..546ms: release with Ritmix spring overshoot (-0.35, 0) -> (+0.18, 0) -> (0, 0)
        runTimedMotion(dev, 850, is120Hz, (t, out) -> {
            if (t < 300) { out[0] = 0f; out[1] = 0f; }
            else if (t <= 480) {
                double u = (t - 300) / 180.0;
                double rad = Math.toRadians(90.0 - 95.0 * u); // +90 (down) -> -5 (right-up)
                out[0] = (float) (0.95 * Math.cos(rad));
                out[1] = (float) (0.95 * Math.sin(rad));
            } else if (t <= 515) {
                out[0] = -0.35f; out[1] = 0f; // Ritmix cross-zero spring bounce!
            } else if (t <= 550) {
                out[0] = +0.18f; out[1] = 0f;
            } else {
                out[0] = 0f; out[1] = 0f;
            }
            if (car.droppedCount > 0 && RebornGamepad.isClawHeld()) {
                bounceRedeploy[0] = true;
            }
        });

        float swipeMps = car.lastDropSwipeSpeedFp / 65536f;
        float vx = car.lastDropVelXFp / 65536f;
        float vy = car.lastDropVelYFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (swipeMps > 50f) && (vx > 50f)
                && !bounceRedeploy[0] && (player.deployEvents == deployBefore[0]);
        record("S05-" + (is120Hz ? "120" : "60"), "Arc Whip-Throw (>=90deg + spring overshoot, " + tag + ")", ok, "P0-CRITICAL",
                String.format("dropped=%d swipeSpd=%.1fm/s launch=(%.1f,%.1f)m/s bounceRedeploy=%b",
                        car.droppedCount, swipeMps, vx, vy, bounceRedeploy[0]));
    }

    // -------------------------------------------------------------------------
    // S06a: Center-to-Rim Flick-Throw (fast snap to rim + release)
    // -------------------------------------------------------------------------
    private static void testS06a_CenterToRimFlickThrow(boolean is120Hz) throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        String tag = is120Hz ? "120Hz/30Hz-BT" : "60Hz";
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        // 0..300ms center, 300..370ms fast snap to (+0.96, -0.25), 370ms release to center
        runTimedMotion(dev, 600, is120Hz, (t, out) -> {
            if (t < 300) { out[0] = 0f; out[1] = 0f; }
            else if (t < 335) { out[0] = 0.55f; out[1] = -0.14f; }
            else if (t < 380) { out[0] = 0.96f; out[1] = -0.25f; }
            else { out[0] = 0f; out[1] = 0f; }
        });

        float swipeMps = car.lastDropSwipeSpeedFp / 65536f;
        float vx = car.lastDropVelXFp / 65536f;
        float vy = car.lastDropVelYFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (swipeMps > 50f) && (vx > 50f) && (vy < -10f);
        record("S06a-" + (is120Hz ? "120" : "60"), "Center-to-Rim Flick-Throw fires in flick dir (" + tag + ")", ok, "P0-CRITICAL",
                String.format("dropped=%d swipeSpd=%.1fm/s launch=(%.1f,%.1f)m/s",
                        car.droppedCount, swipeMps, vx, vy));
    }

    // -------------------------------------------------------------------------
    // S06b: Adversarial 30Hz BT 2-step fall + cross-zero overshoot at 120Hz (Host 10ms clamp)
    // -------------------------------------------------------------------------
    private static void testS06b_TwoStepOvershootAt120Hz30HzBt() throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(10);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        // 120Hz display + 30Hz BT: flick to (+0.98, 0), then mid-fall (+0.45, 0) -> overshoot (-0.42, 0) -> (-0.35, 0) -> (+0.12, 0)
        runTimedMotion(dev, 680, true, (t, out) -> {
            if (t < 300) { out[0] = 0f; out[1] = 0f; }
            else if (t < 366) { out[0] = 0.98f; out[1] = 0f; }
            else if (t < 400) { out[0] = 0.45f; out[1] = 0f; }  // intermediate sample drops prevFrameRsMag < 0.58
            else if (t < 433) { out[0] = -0.42f; out[1] = 0f; } // cross-zero overshoot!
            else if (t < 466) { out[0] = -0.35f; out[1] = 0f; }
            else { out[0] = 0.12f; out[1] = 0f; }
        });

        float swipeMps = car.lastDropSwipeSpeedFp / 65536f;
        float vx = car.lastDropVelXFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (swipeMps > 50f) && (vx > 50f);
        record("S06b-120", "120Hz/30Hz-BT 2-step fall + cross-zero spring overshoot flick", ok, "P1-HIGH",
                String.format("dropped=%d swipeSpd=%.1fm/s launchVx=%.1fm/s", car.droppedCount, swipeMps, vx));
    }

    // -------------------------------------------------------------------------
    // S07a: Cross-Center Slingshot (slow wind-up left, whip hard right, release)
    // -------------------------------------------------------------------------
    private static void testS07a_CrossCenterSlingshotSlowWindup(boolean is120Hz) throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        String tag = is120Hz ? "120Hz/30Hz-BT" : "60Hz";
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        // 0..300ms center, 300..750ms slow pull left to (-0.95, 0) & pause, 750..830ms whip right to (+0.95, 0), 830ms release
        runTimedMotion(dev, 1050, is120Hz, (t, out) -> {
            if (t < 300) { out[0] = 0f; out[1] = 0f; }
            else if (t < 600) { out[0] = (float) (-0.95 * ((t - 300) / 300.0)); out[1] = 0f; }
            else if (t < 750) { out[0] = -0.95f; out[1] = 0f; }
            else if (t < 785) { out[0] = 0.0f; out[1] = 0f; }
            else if (t < 835) { out[0] = 0.95f; out[1] = 0f; }
            else { out[0] = 0f; out[1] = 0f; }
        });

        float swipeMps = car.lastDropSwipeSpeedFp / 65536f;
        float vx = car.lastDropVelXFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (swipeMps > 50f) && (vx > 50f);
        record("S07a-" + (is120Hz ? "120" : "60"), "Cross-Center Slingshot (slow windup left -> whip right, " + tag + ")", ok, "P0-CRITICAL",
                String.format("dropped=%d swipeSpd=%.1fm/s launchVx=%.1fm/s", car.droppedCount, swipeMps, vx));
    }

    // -------------------------------------------------------------------------
    // S07b: Adversarial NATURAL Cross-Center Slingshot (quick wind-up left -> immediate whip right!)
    // -------------------------------------------------------------------------
    private static void testS07b_CrossCenterSlingshotFastWindupBackfire(boolean is120Hz) throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        String tag = is120Hz ? "120Hz/30Hz-BT" : "60Hz";
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        // 0..300ms center
        // 300..370ms QUICK wind-up LEFT to (-0.95, 0) (natural human slingshot pull!)
        // 370..410ms brief hold at (-0.95, 0)
        // 410..480ms whip HARD RIGHT through center (0,0) -> (+0.95, 0)
        // 480ms release to (0,0)
        runTimedMotion(dev, 700, is120Hz, (t, out) -> {
            if (t < 300) { out[0] = 0f; out[1] = 0f; }
            else if (t < 335) { out[0] = -0.55f; out[1] = 0f; }
            else if (t < 410) { out[0] = -0.95f; out[1] = 0f; }
            else if (t < 445) { out[0] = 0.05f; out[1] = 0f; }  // crossing center on way RIGHT!
            else if (t < 490) { out[0] = 0.95f; out[1] = 0f; }  // target apex RIGHT!
            else { out[0] = 0f; out[1] = 0f; }
        });

        float swipeMps = car.lastDropSwipeSpeedFp / 65536f;
        float vx = car.lastDropVelXFp / 65536f;
        // MUST launch RIGHT (vx > +50 m/s), NOT backfire LEFT (vx < -50 m/s) while crossing center!
        boolean ok = (car.droppedCount == 1) && (swipeMps > 50f) && (vx > 50f);
        record("S07b-" + (is120Hz ? "120" : "60"), "Natural Slingshot (quick left windup -> right whip) MUST throw RIGHT (" + tag + ")",
                ok, "P0-CRITICAL",
                String.format("dropped=%d swipeSpd=%.1fm/s launchVx=%.1fm/s (BACKFIRED LEFT=%b)",
                        car.droppedCount, swipeMps, vx, vx < -20f));
    }

    // -------------------------------------------------------------------------
    // S08a: Explicit R2/A Throw while aiming RS + dual digital+analog R2 dedup + no double deploy
    // -------------------------------------------------------------------------
    private static void testS08a_ExplicitR2AThrowAimedAndDualDedup() throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        sendAxes(dev, 0f, 0f, 0.85f, -0.50f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);
        for (int i = 0; i < 6; i++) stepFrame(16);

        int deploysBefore = player.deployEvents;
        // Fire BOTH analog AXIS_RTRIGGER=0.90 AND digital KEYCODE_BUTTON_R2 DOWN on same tick!
        sendFullAxes(dev, 0f, 0f, 0.85f, -0.50f, 0f, 0f, 0f, 0.90f);
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2, 0);
        stepFrame(16);

        // Hold R2 down for 400ms (longer than 300ms cooldown!) while recentering RS -> MUST NOT re-deploy!
        for (int i = 0; i < 25; i++) {
            sendFullAxes(dev, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0.90f);
            stepFrame(16);
        }
        sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2, 0);
        sendFullAxes(dev, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f);
        stepFrame(16);

        float swipeMps = car.lastDropSwipeSpeedFp / 65536f;
        float vx = car.lastDropVelXFp / 65536f;
        float vy = car.lastDropVelYFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (swipeMps > 80f) && (vx > 50f) && (vy < -25f)
                && (player.deployEvents == deploysBefore);
        record("S08a", "R2 aimed throw + analog/digital dedup + 400ms hold no double-deploy", ok, "P0-CRITICAL",
                String.format("dropped=%d swipeSpd=%.1fm/s launch=(%.1f,%.1f)m/s extraDeploys=%d",
                        car.droppedCount, swipeMps, vx, vy, player.deployEvents - deploysBefore));
    }

    // -------------------------------------------------------------------------
    // S08b: Explicit A drop while RS centered (no throw impulse -> natural chain velocity drop)
    // -------------------------------------------------------------------------
    private static void testS08b_ExplicitAThrowCenteredDrop() throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);
        simClawVelXFp = 12 << 16; // 12 m/s carry speed
        simClawVelYFp = 2 << 16;
        for (int i = 0; i < 20; i++) stepFrame(16); // > 220ms throw memory expiry

        int deploysBefore = player.deployEvents;
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A, 0);
        stepFrame(16);
        sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_A, 0);
        for (int i = 0; i < 12; i++) stepFrame(16);

        float swipeMps = car.lastDropSwipeSpeedFp / 65536f;
        float vx = car.lastDropVelXFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (swipeMps < 1.0f) && (Math.abs(vx - 12f) < 1f)
                && (player.deployEvents == deploysBefore);
        record("S08b", "A explicit drop with RS centered drops cleanly without double-deploy", ok, "P1-HIGH",
                String.format("dropped=%d swipeSpd=%.1fm/s dropVx=%.1fm/s extraDeploys=%d",
                        car.droppedCount, swipeMps, vx, player.deployEvents - deploysBefore));
    }

    // -------------------------------------------------------------------------
    // S08c: Adversarial ObjPlayer.clawState == 1 (closing anim) when R2/A throw triggers!
    // -------------------------------------------------------------------------
    private static void testS08c_ClawState1ClosingAnimRaceOnR2Throw() throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        sendAxes(dev, 0f, 0f, 0.95f, 0f);
        stepFrame(16);

        // Fresh grab: clawState = 1 (closing anim, 5 frames = ~160ms at 60Hz!)
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, false, 5);
        simClawVelXFp = 20 << 16;
        simClawVelYFp = 0;
        stepFrame(16); // t = 16ms, still clawState == 1

        // Player presses R2/A at t = 32ms to quick-throw car to the RIGHT!
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2, 0);
        stepFrame(16);
        sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2, 0);

        // Release RS and step frames until claw finishes closing & releases car
        sendAxes(dev, 0f, 0f, 0f, 0f);
        int releaseFrame = -1;
        for (int f = 1; f <= 20; f++) {
            stepFrame(16);
            if (car.droppedCount > 0 && releaseFrame == -1) {
                releaseFrame = f;
            }
        }

        float swipeMps = car.lastDropSwipeSpeedFp / 65536f;
        float vx = car.lastDropVelXFp / 65536f;
        // MUST launch at > 50 m/s RIGHT, NOT dead-drop at 0 m/s after throwImpulseTimerMs expires!
        boolean ok = (car.droppedCount == 1) && (swipeMps > 50f) && (vx > 50f);
        record("S08c", "R2/A quick-throw during ObjPlayer.clawState==1 closing anim", ok, "P0-CRITICAL",
                String.format("dropped=%d onFrame=%d swipeSpdAtRelease=%.1fm/s launchVx=%.1fm/s (DEAD-DROP=%b)",
                        car.droppedCount, releaseFrame, swipeMps, vx, Math.abs(vx) < 5f));
    }

    // -------------------------------------------------------------------------
    // S09: Abduction target (human/cow/kin/President) while RS whipping + R2/A + abductAbort
    // -------------------------------------------------------------------------
    private static void testS09_AbductionTargetWhipAndAbortYeet() throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);

        GameObj president = new GameObj();
        president.isAbductionTarget = true;
        player.grabObjectImmediately(president, true, 5);
        // Set chainState = 3 (retracting abductee into saucer)
        player.chainState = 3;

        float maxSwipeDuringAbduct = 0f;
        // Whip RS violently & press R2/A during abduction
        for (int i = 0; i < 20; i++) {
            double rad = (i / 20.0) * Math.PI;
            sendAxes(dev, 0f, 0f, (float) Math.cos(rad), (float) Math.sin(rad));
            if (i == 10) {
                sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2, 0);
            } else if (i == 12) {
                sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2, 0);
            }
            stepFrame(16);
            float spd = GameScreen.game.fpSwipeSpeed / 65536f;
            if (spd > maxSwipeDuringAbduct) maxSwipeDuringAbduct = spd;
        }

        boolean neverDropped = (player.grabbedObj == president) && (president.droppedCount == 0);

        // Now simulate saucer taking damage -> ObjPlayer.abductAbort() -> releaseGrabbedObj()
        // If RS leaked 90 m/s swipe torque during abduction, abductAbort() YEETS the President to death!
        player.abductAbort();
        float abortLaunchSpd = (float) Math.hypot(president.lastDropVelXFp / 65536f, president.lastDropVelYFp / 65536f);

        boolean ok = neverDropped && (maxSwipeDuringAbduct < 10.0f) && (abortLaunchSpd < 15.0f);
        record("S09", "Abduction target: no drop + zero RS chain-whip torque during retract", ok, "P1-HIGH",
                String.format("neverDropped=%b maxSwipeDuringAbduct=%.1fm/s abortYeetSpd=%.1fm/s",
                        neverDropped, maxSwipeDuringAbduct, abortLaunchSpd));
    }

    // -------------------------------------------------------------------------
    // S10: L1/L2/R1/R2/MENU/BACK/MODE/MOUSE_HOVER chaos storm during flight
    // -------------------------------------------------------------------------
    private static void testS10_ChaosStormDuringFlight() throws Exception {
        resetEnvironment();
        InputDevice pad = makeRitmixPad(7);
        InputDevice mouse = makeRitmixDualMouse(8);

        // Establish active gamepad identity & fly right
        sendAxes(pad, 0.8f, -0.4f, 0f, 0f);
        stepFrame(16);

        boolean menuBlocked = sendKey(pad, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MENU, 0);
        sendKey(pad, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MENU, 0);
        boolean backBlocked = sendKey(pad, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0);
        sendKey(pad, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0);
        boolean modeBlocked = sendKey(pad, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_MODE, 0);
        sendKey(pad, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_MODE, 0);
        boolean b11Blocked = sendKey(pad, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_11, 0);
        sendKey(pad, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_11, 0);

        // Dual L2 analog + digital simultaneously -> must fire boost[2] ONCE!
        sendFullAxes(pad, 0.8f, -0.4f, 0f, 0f, 0f, 0f, 0.95f, 0f);
        sendKey(pad, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_L2, 0);
        // L1, R1, X, Y, B
        sendKey(pad, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R1, 0);
        sendKey(pad, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B, 0);
        sendKey(pad, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_Y, 0);

        // Mouse hover / scroll / button press storm from Ritmix dual-interface mouse!
        boolean hoverBlocked = RebornGamepad.onGenericMotionEvent(new MotionEvent(MotionEvent.ACTION_HOVER_MOVE, InputDevice.SOURCE_MOUSE, mouse));
        boolean scrollBlocked = RebornGamepad.onGenericMotionEvent(new MotionEvent(MotionEvent.ACTION_SCROLL, InputDevice.SOURCE_MOUSE, mouse));
        boolean mbtnBlocked = RebornGamepad.onGenericMotionEvent(new MotionEvent(MotionEvent.ACTION_BUTTON_PRESS, InputDevice.SOURCE_MOUSE, mouse));

        gfx.resetCounts();
        stepFrame(16);

        // Release keys and check flight controls are NOT frozen
        sendKey(pad, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_L2, 0);
        sendKey(pad, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R1, 0);
        sendKey(pad, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_B, 0);
        sendKey(pad, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_Y, 0);
        // Note: KEYCODE_BUTTON_MODE recalibrated center to (0.8,-0.4) -> wait! CHECK THAT!
        float postModeCenterLX = ((Float) getStatic(RebornGamepad.class, "centerLX")).floatValue();
        sendFullAxes(pad, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f);
        stepFrame(16);

        boolean cursorVisible = ((Boolean) getStatic(RebornGamepad.class, "cursorVisible")).booleanValue();
        boolean paused = GameScreen.isPaused() || GameScreen.pauseToggleCount > 0;
        boolean l2Deduped = (RebornShipSystems.boostTriggerCounts[2] == 1);
        boolean modFired = (RebornShipSystems.fireModuleCount == 1);
        boolean modeCorruptedCenter = Math.abs(postModeCenterLX) > 0.5f;

        boolean ok = !paused && menuBlocked && backBlocked && modeBlocked && b11Blocked
                && hoverBlocked && scrollBlocked && mbtnBlocked
                && !cursorVisible && gfx.cyanDrawCount == 0
                && l2Deduped && modFired && !modeCorruptedCenter;

        record("S10", "Chaos storm (L1/L2/R1/MENU/BACK/MODE/MOUSE_HOVER) in flight", ok, "P1-HIGH",
                String.format("paused=%b menuBlk=%b hoverBlk=%b cursorVis=%b cyanDraw=%d L2cnt=%d modCnt=%d modeCalCorruptedCenterLX=%.2f",
                        paused, menuBlocked, hoverBlocked, cursorVisible, gfx.cyanDrawCount,
                        RebornShipSystems.boostTriggerCounts[2], RebornShipSystems.fireModuleCount, postModeCenterLX));
    }

    // -------------------------------------------------------------------------
    // S11a: Pause -> Flight transition while holding A / R2 (checks fgolCanvas 256 leak!)
    // -------------------------------------------------------------------------
    private static void testS11a_PauseFadeToFlightStaleCanvas256Leak(boolean dpadEnabled) throws Exception {
        resetEnvironment();
        FrontEnd.dpad_enabled = dpadEnabled;
        InputDevice pad = makeRitmixPad(7);

        // Carrying a car, player pauses (GameScreen.currentDialog = menuPause -> inFlight = false)
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);
        // Simulate prior throw/release earlier on this chain so firstRelease = false (normal mid-flight state)
        setStatic(ObjPlayer.class, "firstRelease", Boolean.FALSE);
        GameScreen.currentDialog = GameScreen.menuPause;
        stepFrame(16);

        // During pause (or pauseFadeOut), user presses & holds A (activates virtual cursor pointerPressed(0) -> liveInputState=256)
        sendKey(pad, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A, 0);
        stepFrame(16); // pointerPressed(0) called -> liveInputState = 256
        stepFrame(16); // userInputState = 256

        // Pause fadeout finishes -> currentDialog = null -> inFlight flips TRUE while A is still held!
        GameScreen.currentDialog = null;
        stepFrame(16); // Frame 0 of flight: RebornGamepad calls pointerReleased(0), BUT userInputState is STILL 256!
        stepFrame(16); // Frame 1 of flight: beginInputProcessing sets userInputState=0, lastInputState=256 -> keysReleased(256) FIRES!
        sendKey(pad, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_A, 0);
        stepFrame(16);

        boolean ok = (player.grabbedObj == car) && (car.droppedCount == 0);
        record("S11a-" + (dpadEnabled ? "dpad" : "tilt"),
                "Pause->Flight resume while holding A MUST NOT drop car (dpad=" + dpadEnabled + ")",
                ok, "P0-CRITICAL",
                String.format("stillLocked=%b dropped=%d numFingersDown=%d",
                        player.grabbedObj == car, car.droppedCount, fgolCanvas.numFingersDown));
    }

    // -------------------------------------------------------------------------
    // S11b: resetTransientInputs while virtual cursor pointer is down (no stuck pointer!)
    // -------------------------------------------------------------------------
    private static void testS11b_ResetTransientInputsStuckPointerCheck() throws Exception {
        resetEnvironment();
        InputDevice pad = makeRitmixPad(7);
        GameScreen.currentDialog = GameScreen.menuPause; // menu mode
        stepFrame(16);

        sendKey(pad, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A, 0);
        stepFrame(16);
        boolean downBefore = ((Boolean) getStatic(RebornGamepad.class, "cursorPointerDown")).booleanValue();
        int relBefore = fgolCanvas.releasedCount;

        RebornGamepad.resetTransientInputs();
        boolean downAfter = ((Boolean) getStatic(RebornGamepad.class, "cursorPointerDown")).booleanValue();
        int relAfter = fgolCanvas.releasedCount;

        boolean ok = downBefore && !downAfter && (relAfter == relBefore + 1) && (fgolCanvas.numFingersDown == 0);
        record("S11b", "resetTransientInputs releases virtual cursor pointer cleanly", ok, "P1-HIGH",
                String.format("downBefore=%b downAfter=%b releasedDelta=%d numFingers=%d",
                        downBefore, downAfter, relAfter - relBefore, fgolCanvas.numFingersDown));
    }

    // -------------------------------------------------------------------------
    // S12: Hangar 6-ship scrolling & buying via virtual cursor + L1/R1 + A drag + B back
    // -------------------------------------------------------------------------
    private static void testS12_Hangar6ShipScrollingCursorAndBack() throws Exception {
        resetEnvironment();
        InputDevice pad = makeRitmixPad(7);
        ScreenUpgrades su = FrontEnd.screenUpgrades;
        FrontEnd.currentContainer = su;
        FrontEnd.currentDialog = null;
        FrontEnd.gameStarted = true;
        ScreenStack.ctrlRightSoftKey.hidden = true;
        su.ctrlMainMenu.hidden = false;
        PlatformBridge.afterScreenUpgradesLayout(su);

        // Verify 6 ship tabs distributed inside [safeLeft=24 .. 714-24=690]
        boolean sixTabsInSafe = (su.cellClipRect[1][0].x0 == 24)
                && (su.cellClipRect[1][5].x0 + su.cellClipRect[1][5].w == 690);

        // Scroll down with R1, scroll up with L1
        sendKey(pad, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R1, 0);
        stepFrame(16);
        sendKey(pad, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R1, 0);
        int scrollAfterR1 = su.scrollY;

        sendKey(pad, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_L1, 0);
        stepFrame(16);
        sendKey(pad, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_L1, 0);
        int scrollAfterL1 = su.scrollY;

        // Place virtual cursor on SOLARIS-0 tab (ctrlShips[5]) and quick-tap A (same-frame down+up!)
        int tab5X = su.ctrlShips[5].clipRect.x0 + su.ctrlShips[5].clipRect.w / 2;
        int tab5Y = su.ctrlShips[5].clipRect.y0 + su.ctrlShips[5].clipRect.h / 2;
        setStatic(RebornGamepad.class, "cursorX", Float.valueOf(tab5X));
        setStatic(RebornGamepad.class, "cursorY", Float.valueOf(tab5Y));
        sendKey(pad, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A, 0);
        sendKey(pad, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_A, 0);
        stepFrame(16); // pointerPressed
        stepFrame(16); // keysDown + pointerReleased
        stepFrame(16); // keysReleased -> executes ctrlShips[5]!
        boolean clickedShip6 = (su.lastSelectedShipClick == 5);

        // Drag scroll with A held + Left Stick UP inside scrolling area (y=180)
        setStatic(RebornGamepad.class, "cursorX", Float.valueOf(350f));
        setStatic(RebornGamepad.class, "cursorY", Float.valueOf(200f));
        sendKey(pad, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A, 0);
        stepFrame(16);
        sendAxes(pad, 0f, -1.0f, 0f, 0f); // push LS UP -> cursor moves up -> scrolls down
        for (int i = 0; i < 8; i++) stepFrame(16);
        sendKey(pad, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_A, 0);
        sendAxes(pad, 0f, 0f, 0f, 0f);
        stepFrame(16);
        stepFrame(16);
        int scrollAfterDrag = su.scrollY;

        // B back -> executes ctrlMainMenu
        int mainExecBefore = su.ctrlMainMenu.executeCount;
        sendKey(pad, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B, 0);
        stepFrame(16);
        sendKey(pad, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_B, 0);
        boolean bExecutedMain = (su.ctrlMainMenu.executeCount == mainExecBefore + 1);

        boolean ok = sixTabsInSafe && scrollAfterR1 == -56 && scrollAfterL1 == 0
                && clickedShip6 && scrollAfterDrag < -20 && bExecutedMain && fgolCanvas.numFingersDown == 0;
        record("S12", "Hangar 6-ship layout + R1/L1 scroll + quick-tap Ship6 + A-drag + B back", ok, "P1-HIGH",
                String.format("safe6=%b R1=%d L1=%d ship6Click=%b dragScroll=%d B_back=%b fingers=%d",
                        sixTabsInSafe, scrollAfterR1, scrollAfterL1, clickedShip6, scrollAfterDrag, bExecutedMain, fgolCanvas.numFingersDown));
    }

    // -------------------------------------------------------------------------
    // S13: Touch + Gamepad simultaneous hybrid
    // -------------------------------------------------------------------------
    private static void testS13_TouchGamepadHybridBothModes() throws Exception {
        resetEnvironment();
        InputDevice pad = makeRitmixPad(7);

        // 1) In menu: cursor visible, then touch screen -> cursor MUST hide immediately
        GameScreen.currentDialog = GameScreen.menuPause;
        sendAxes(pad, 0.8f, 0f, 0f, 0f);
        stepFrame(16);
        boolean visBeforeTouch = ((Boolean) getStatic(RebornGamepad.class, "cursorVisible")).booleanValue();
        RebornGamepad.onTouchEvent(new MotionEvent(MotionEvent.ACTION_DOWN, 0, null));
        boolean visAfterTouch = ((Boolean) getStatic(RebornGamepad.class, "cursorVisible")).booleanValue();

        // 2) Enter flight cleanly with RS centered for 1 frame so suppressRsUntilCenter is clear
        GameScreen.currentDialog = null;
        FrontEnd.dpad_enabled = true;
        sendAxes(pad, 0f, 0f, 0f, 0f);
        stepFrame(16);

        // Touch D-Pad (1 finger down) yields flight, while RS still steers claw cleanly!
        GameScreen.dpad_pressed = true;
        GameScreen.dpad[0] = -40000;
        fgolCanvas.instance.pointerPressed(0, 100, 200);
        sendAxes(pad, 1.0f, 0f, 0.90f, 0f);
        stepFrame(16);
        stepFrame(16);
        boolean flightYieldedToDpad = !RebornGamepad.isFlightOverrideActive() && (GameScreen.game.fpControlTiltX < 0);
        boolean rsSteeredWhile1FingerDpad = (GameScreen.game.fpSwipeSpeed > 20 << 16) && (GameScreen.game.fpSwipeVel[0] > 20 << 16);

        // 3) 2-finger touch swipe while dpad_enabled=true -> RS MUST yield fpSwipeVel!
        fgolCanvas.instance.pointerPressed(1, 500, 240);
        stepFrame(16); // finger 1 down establishes fpOldScreenTouchPos=(500,240)
        fgolCanvas.instance.pointerDragged(1, 500, 160); // fast upward touch swipe (-80px vertical, 0px horiz)
        stepFrame(16);
        fgolCanvas.instance.pointerDragged(1, 500, 80);
        stepFrame(16);
        boolean rsYieldedTo2FingerSwipe = (GameScreen.game.fpSwipeVel[1] < -10 << 16);

        fgolCanvas.instance.pointerReleased(1, 500, 80);
        fgolCanvas.instance.pointerReleased(0, 100, 200);
        stepFrame(16);

        // 4) Tilt mode (dpad_enabled=false) + 1-finger touch swipe -> RS yields cleanly!
        FrontEnd.dpad_enabled = false;
        GameScreen.dpad_pressed = false;
        GameScreen.game.resetSwipe();
        fgolCanvas.instance.pointerPressed(0, 400, 240);
        stepFrame(16);
        fgolCanvas.instance.pointerDragged(0, 400, 140);
        stepFrame(16);
        boolean rsYieldedInTiltMode = (GameScreen.game.fpSwipeVel[1] < -10 << 16);
        fgolCanvas.instance.pointerReleased(0, 400, 140);
        stepFrame(16);

        boolean ok = visBeforeTouch && !visAfterTouch && flightYieldedToDpad
                && rsSteeredWhile1FingerDpad && rsYieldedTo2FingerSwipe && rsYieldedInTiltMode;
        record("S13", "Touch+Gamepad hybrid (hide cursor, D-Pad yield, 2F & tilt swipe yield)", ok, "P1-HIGH",
                String.format("curHide=%b->%b dpadYield=%b rsWith1F=%b yield2F=%b yieldTilt=%b",
                        visBeforeTouch, visAfterTouch, flightYieldedToDpad, rsSteeredWhile1FingerDpad,
                        rsYieldedTo2FingerSwipe, rsYieldedInTiltMode));
    }

    // -------------------------------------------------------------------------
    // S14a: 0-byte options.bin + valid options.bin.bak -> clean recovery
    // -------------------------------------------------------------------------
    private static void testS14a_AtomicSave0ByteBakFallback() throws Exception {
        resetEnvironment();
        // Write valid v6 save into options.bin.bak, 0-byte into options.bin
        FrontEnd.totalCrystals = 12345;
        FrontEnd.bestScore = 987654;
        ScreenUpgrades.shipUnlocked[2] = true;
        ScreenUpgrades.ship = 2;
        ScreenUpgrades.weaponUnlocked[2] = true;
        ScreenUpgrades.setAmmoCountForTest(4);
        byte[] validV6 = serializeCurrentOptions();

        writeRaw(new File(tempDir, "options.bin"), new byte[0]);
        writeRaw(new File(tempDir, "options.bin.bak"), validV6);

        PlatformBridge.loadOptionsSafe();
        File repaired = new File(tempDir, "options.bin");
        boolean ok = (FrontEnd.totalCrystals == 12345) && (FrontEnd.bestScore == 987654)
                && ScreenUpgrades.shipUnlocked[2] && (ScreenUpgrades.ship == 2)
                && ScreenUpgrades.weaponUnlocked[2] && (ScreenUpgrades.getAmmoCount() == 4)
                && repaired.length() >= 32;
        record("S14a", "Atomic save 0-byte options.bin -> .bak recovery + primary repair", ok, "P0-CRITICAL",
                String.format("crystals=%d best=%d ship=%d ammo=%d repairedLen=%d",
                        FrontEnd.totalCrystals, FrontEnd.bestScore, ScreenUpgrades.ship,
                        ScreenUpgrades.getAmmoCount(), repaired.length()));
    }

    // -------------------------------------------------------------------------
    // S14b: Truncated 40-byte options.bin + valid options.bin.bak -> check if .bak gets POISONED!
    // -------------------------------------------------------------------------
    private static void testS14b_AtomicSaveTruncatedPoisonsBak() throws Exception {
        resetEnvironment();
        FrontEnd.totalCrystals = 14000;
        FrontEnd.bestScore = 555000;
        ScreenUpgrades.shipUnlocked[3] = true;
        ScreenUpgrades.ship = 3;
        byte[] validV6 = serializeCurrentOptions();

        // Corrupt primary truncated to 40 bytes (>= MIN_VALID_OPTIONS_BYTES=32!)
        byte[] truncated40 = new byte[40];
        System.arraycopy(validV6, 0, truncated40, 0, 40);
        writeRaw(new File(tempDir, "options.bin"), truncated40);
        writeRaw(new File(tempDir, "options.bin.bak"), validV6);

        PlatformBridge.loadOptionsSafe();
        long bakLenAfter = new File(tempDir, "options.bin.bak").length();
        long primaryLenAfter = new File(tempDir, "options.bin").length();

        boolean loadedOk = (FrontEnd.totalCrystals == 14000) && (ScreenUpgrades.ship == 3);
        // .bak MUST STILL BE VALID (>= validV6.length), NOT overwritten with the 40-byte corrupt primary!
        boolean bakIntact = (bakLenAfter >= validV6.length);
        boolean ok = loadedOk && bakIntact;
        record("S14b", "Truncated 40B options.bin recovery MUST NOT poison options.bin.bak", ok, "P1-HIGH",
                String.format("loadedOk=%b primaryLen=%d bakLenAfter=%d (expected>=%d, BAK_POISONED=%b)",
                        loadedOk, primaryLenAfter, bakLenAfter, validV6.length, !bakIntact));
    }

    // -------------------------------------------------------------------------
    // S14c: Legacy v1 5-ship save migration
    // -------------------------------------------------------------------------
    private static void testS14c_LegacyV1SaveMigration() throws Exception {
        resetEnvironment();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);
        dos.writeInt(1);         // version 1
        dos.writeBoolean(true);  // sound
        dos.writeBoolean(false); // music
        dos.writeBoolean(true);  // vib
        dos.writeInt(32768);     // sens
        dos.writeInt(42000);     // bestScore
        dos.writeInt(2);         // 2 cheats
        dos.writeBoolean(true); dos.writeBoolean(true);  // cheat 0 bought
        dos.writeBoolean(true); dos.writeBoolean(false); // cheat 1 not bought
        dos.writeInt(3);         // 3 nukes
        dos.flush();
        writeRaw(new File(tempDir, "options.bin"), baos.toByteArray());

        PlatformBridge.loadOptionsSafe();
        boolean ok = (FrontEnd.bestScore == 42000) && !FrontEnd.gameMusic
                && FrontEnd.upgradingFromPaidVersion && FrontEnd.upgradingFromPreviousVersion
                && frontEnd.OLD_cheatsBought[0] && (frontEnd.OLD_totalNumberOfNukes == 3);
        record("S14c", "Legacy v1 paid-version save migration lossless load", ok, "P1-HIGH",
                String.format("best=%d music=%b paidUp=%b cheat0=%b nukes=%d",
                        FrontEnd.bestScore, FrontEnd.gameMusic, FrontEnd.upgradingFromPaidVersion,
                        frontEnd.OLD_cheatsBought[0], frontEnd.OLD_totalNumberOfNukes));
    }

    // -------------------------------------------------------------------------
    // S14d: v5/v6 6-ship bloated Overdrive save migration (first-time sanitize)
    // -------------------------------------------------------------------------
    private static void testS14d_V5Bloated6ShipMigration() throws Exception {
        resetEnvironment();
        FrontEnd.totalCrystals = 250000;
        FrontEnd.bestScore = 777000;
        ScreenUpgrades.shipUnlocked = new boolean[]{true, true, true, true, true, true};
        ScreenUpgrades.weaponUnlocked = new boolean[]{true, true, false, false, true, true};
        ScreenUpgrades.ship = 5;
        ScreenUpgrades.setAmmoCountForTest(99);
        writeRaw(new File(tempDir, "options.bin"), serializeCurrentOptions());

        PlatformBridge.loadOptionsSafe();
        CampaignManager.load(); // first-time migration (no reborn_campaign.bin yet)

        boolean ok = (FrontEnd.totalCrystals == 5000) && !ScreenUpgrades.shipUnlocked[5]
                && ScreenUpgrades.shipUnlocked[4] && (ScreenUpgrades.ship == 4)
                && !ScreenUpgrades.weaponUnlocked[5] && (ScreenUpgrades.getAmmoCount() <= 7);
        record("S14d", "First-time Overdrive v5 bloated 6-ship migration sanitizes cleanly", ok, "P1-HIGH",
                String.format("crystals=%d ship=%d ship5Unlocked=%b ship4Unlocked=%b ammo=%d",
                        FrontEnd.totalCrystals, ScreenUpgrades.ship, ScreenUpgrades.shipUnlocked[5],
                        ScreenUpgrades.shipUnlocked[4], ScreenUpgrades.getAmmoCount()));
    }

    // -------------------------------------------------------------------------
    // S14e: NUCLEAR COLD-BOOT PERSISTENCE TEST — Legitimate Ch.6 Clear + SOLARIS-0 + App Restart!
    // -------------------------------------------------------------------------
    private static void testS14e_ColdBootCampaignSaveDestruction() throws Exception {
        resetEnvironment();
        // 1) Simulate player legitimately completed Chapter 6, unlocked SOLARIS-0, has 45,000 crystals
        FrontEnd.totalCrystals = 45000;
        FrontEnd.bestScore = 1500000;
        ScreenUpgrades.shipUnlocked = new boolean[]{true, true, true, true, true, true};
        ScreenUpgrades.weaponUnlocked = new boolean[]{true, true, true, true, true, true};
        ScreenUpgrades.ship = 5;
        ScreenUpgrades.setAmmoCountForTest(8);
        setStatic(PlatformBridge.class, "optionsLoadedOnce", Boolean.TRUE);
        PlatformBridge.saveOptionsAtomic();

        // Save valid completed Ch.6 campaign file (reborn_campaign.bin + .bak)
        setStatic(CampaignManager.class, "loadedOnce", Boolean.TRUE);
        setStatic(CampaignManager.class, "chapter", Integer.valueOf(6));
        setStaticOptional(CampaignManager.class, "stageIndex", Integer.valueOf(22));
        setStatic(CampaignManager.class, "cluesMask", Integer.valueOf(63));
        setStatic(CampaignManager.class, "bossesDefeatedMask", Integer.valueOf(15));
        setStatic(CampaignManager.class, "ship6BlueprintUnlocked", Boolean.TRUE);
        setStatic(CampaignManager.class, "migrationApplied", Boolean.TRUE);
        CampaignManager.save();

        File campPrimary = new File(tempDir, "reborn_campaign.bin");
        File campBak = new File(tempDir, "reborn_campaign.bin.bak");
        boolean existedBeforeRestart = campPrimary.exists() && campBak.exists();

        // 2) Simulate EXACT GameApp.init() cold-boot sequence!
        //    GameApp.init(): line 46 loadOptions() -> line 62 autoLoad() -> loadOptions() + CampaignBridge.onAutoLoad()
        setStatic(PlatformBridge.class, "optionsLoadedOnce", Boolean.FALSE);
        setStatic(CampaignManager.class, "loadedOnce", Boolean.FALSE);
        GameApp.loadOptions(); // <-- calls PlatformBridge.loadOptionsSafe() -> fe.defaultOptions() -> ScreenUpgrades.resetData() -> ShipBridge.onResetData() -> CampaignManager.resetCampaignData()!!
        boolean campExistsAfterLoadOptions = campPrimary.exists() || campBak.exists();
        CampaignManager.load();

        int chapterAfter = CampaignManager.getChapter();
        boolean bpAfter = CampaignManager.isShip6BlueprintUnlocked();
        boolean ship6After = ScreenUpgrades.shipUnlocked[5];
        int crystalsAfter = FrontEnd.totalCrystals;

        boolean ok = existedBeforeRestart && campExistsAfterLoadOptions
                && (chapterAfter == 6) && bpAfter && ship6After && (crystalsAfter == 45000);
        record("S14e", "Cold-boot restart MUST preserve Ch.6 campaign + SOLARIS-0 + 45k crystals", ok, "P0-CRITICAL",
                String.format("preBootFiles=%b postLoadOptFiles=%b chapter=%d(exp 6) bp=%b ship6=%b crystals=%d(exp 45000)",
                        existedBeforeRestart, campExistsAfterLoadOptions, chapterAfter, bpAfter, ship6After, crystalsAfter));
    }

    // -------------------------------------------------------------------------
    // S11c: Menu->Flight while holding A with EMPTY claw (spontaneous claw deploy via stale 256!)
    // -------------------------------------------------------------------------
    private static void testS11c_MenuToFlightEmptyClawSpontaneousDeploy() throws Exception {
        resetEnvironment();
        FrontEnd.dpad_enabled = false;
        InputDevice pad = makeRitmixPad(7);
        GameScreen.ctrlMenu.clipRect.x0 = 0;
        GameScreen.ctrlMenu.clipRect.y0 = 0;
        GameScreen.ctrlMenu.clipRect.w = 32;
        GameScreen.ctrlMenu.clipRect.h = 32;
        GameScreen.currentDialog = GameScreen.menuPause;
        stepFrame(16);

        // Hold A on virtual cursor at screen center (357, 160), not on ctrlMenu
        sendKey(pad, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A, 0);
        stepFrame(16);
        stepFrame(16);

        int deploysBefore = player.deployEvents;
        // Transition to flight while A is still held
        GameScreen.currentDialog = null;
        stepFrame(16); // stale userInputState=256 -> held=true in ObjPlayer.updateClawControl!
        stepFrame(16);
        sendKey(pad, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_A, 0);
        stepFrame(16);

        boolean ok = (player.deployEvents == deploysBefore) && (player.chainState == 0);
        record("S11c", "Pause->Flight resume while holding A MUST NOT deploy empty claw", ok, "P1-HIGH",
                String.format("spontaneousDeploys=%d chainState=%d", player.deployEvents - deploysBefore, player.chainState));
    }

    // -------------------------------------------------------------------------
    // S14f: Corrupt v6 header with zero counts (shipCount=0) silently wipes instead of .bak fallback
    // -------------------------------------------------------------------------
    private static void testS14f_CorruptV6ZeroCountsWipesInsteadOfBak() throws Exception {
        resetEnvironment();
        FrontEnd.totalCrystals = 11111;
        FrontEnd.bestScore = 222222;
        ScreenUpgrades.shipUnlocked[2] = true;
        ScreenUpgrades.ship = 2;
        byte[] validBak = serializeCurrentOptions();

        // Write a corrupt v6 payload where version=6 and all remaining 60 bytes are 0x00 (shipCount=0!)
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);
        dos.writeInt(6);
        for (int i = 0; i < 60; i++) dos.writeByte(0);
        dos.flush();

        writeRaw(new File(tempDir, "options.bin"), baos.toByteArray());
        writeRaw(new File(tempDir, "options.bin.bak"), validBak);

        PlatformBridge.loadOptionsSafe();
        boolean ok = (FrontEnd.totalCrystals == 11111) && (ScreenUpgrades.ship == 2);
        record("S14f", "Corrupt v6 zero-count options.bin (shipCount=0) must fallback to .bak", ok, "P1-HIGH",
                String.format("crystals=%d(exp 11111) ship=%d(exp 2) ship2Unlocked=%b",
                        FrontEnd.totalCrystals, ScreenUpgrades.ship, ScreenUpgrades.shipUnlocked[2]));
    }

    // -------------------------------------------------------------------------
    // S15: Pressing L3/R3/SELECT before first joystick motion shows fake "STICKS CALIBRATED!" toast
    // -------------------------------------------------------------------------
    private static void testS15_L3PressBeforeFirstMotionShowsFakeToast() throws Exception {
        resetEnvironment();
        InputDevice pad = makeRitmixPad(7);
        // No MotionEvent yet -> hasRawMotionSnapshot == false!
        sendKey(pad, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_THUMBL, 0);
        sendKey(pad, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_THUMBL, 0);
        stepFrame(16);

        int toastTimer = ((Integer) getStatic(RebornGamepad.class, "toastTimerMs")).intValue();
        boolean showedCalVariant = ((Boolean) getStatic(RebornGamepad.class, "toastShowCalibratedVariant")).booleanValue();
        boolean hasSnap = ((Boolean) getStatic(RebornGamepad.class, "hasRawMotionSnapshot")).booleanValue();
        // Should NOT falsely claim "STICKS CALIBRATED!" when no raw snapshot was ever read!
        boolean ok = !(toastTimer > 0 && showedCalVariant && !hasSnap);
        record("S15", "L3/R3 before first MotionEvent must NOT show fake STICKS CALIBRATED toast", ok, "P2-POLISH",
                String.format("hasRawSnap=%b toastTimerMs=%d showedCalVariant=%b", hasSnap, toastTimer, showedCalVariant));
    }

    // =========================================================================
    // PHASE 4D ADVERSARIAL V2 BREAKER CASES (S16a .. S24)
    // =========================================================================

    // S16a: Medium-speed cross-center slingshot (160ms linear sweep -0.95 -> +0.95 = 11.9 u/s!)
    private static void testS16a_MediumSpeedCrossCenterSlingshot(boolean is120Hz) throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        String tag = is120Hz ? "120Hz/30Hz-BT" : "60Hz";
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        // 0..300ms center, 300..360ms quick windup LEFT to -0.95, 360..400ms hold -0.95,
        // 400..560ms linear 160ms sweep RIGHT (-0.95 -> +0.95, ~11.9 u/s!), 560..600ms apex +0.95, 600ms release
        runTimedMotion(dev, 850, is120Hz, (t, out) -> {
            if (t < 300) { out[0] = 0f; out[1] = 0f; }
            else if (t < 360) { out[0] = (float) (-0.95 * ((t - 300) / 60.0)); out[1] = 0f; }
            else if (t < 400) { out[0] = -0.95f; out[1] = 0f; }
            else if (t <= 560) {
                double u = (t - 400) / 160.0;
                out[0] = (float) (-0.95 + 1.90 * u);
                out[1] = 0f;
            } else if (t < 600) { out[0] = 0.95f; out[1] = 0f; }
            else { out[0] = 0f; out[1] = 0f; }
        });

        float swipeMps = car.lastDropSwipeSpeedFp / 65536f;
        float vx = car.lastDropVelXFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (swipeMps > 50f) && (vx > 50f);
        record("S16a-" + (is120Hz ? "120" : "60"), "Medium-speed (160ms) cross-center slingshot MUST throw RIGHT (" + tag + ")",
                ok, "P1-HIGH",
                String.format("dropped=%d swipeSpd=%.1fm/s launchVx=%.1fm/s (BACKFIRED LEFT=%b)",
                        car.droppedCount, swipeMps, vx, vx < -20f));
    }

    // S16b: Diagonal cross-center slingshot (bottom-left -> top-right, 110ms transit)
    private static void testS16b_DiagonalCrossCenterSlingshot(boolean is120Hz) throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        String tag = is120Hz ? "120Hz/30Hz-BT" : "60Hz";
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        runTimedMotion(dev, 800, is120Hz, (t, out) -> {
            if (t < 300) { out[0] = 0f; out[1] = 0f; }
            else if (t < 365) { out[0] = -0.68f; out[1] = +0.68f; }
            else if (t <= 475) {
                double u = (t - 365) / 110.0;
                out[0] = (float) (-0.68 + 1.36 * u);
                out[1] = (float) (+0.68 - 1.36 * u);
            } else if (t < 520) { out[0] = +0.68f; out[1] = -0.68f; }
            else { out[0] = 0f; out[1] = 0f; }
        });

        float swipeMps = car.lastDropSwipeSpeedFp / 65536f;
        float vx = car.lastDropVelXFp / 65536f;
        float vy = car.lastDropVelYFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (swipeMps > 50f) && (vx > 35f) && (vy < -35f);
        record("S16b-" + (is120Hz ? "120" : "60"), "Diagonal cross-center slingshot (BL->TR) MUST throw TR (" + tag + ")",
                ok, "P1-HIGH",
                String.format("dropped=%d swipeSpd=%.1fm/s launch=(%.1f,%.1f)m/s (BACKFIRED=%b)",
                        car.droppedCount, swipeMps, vx, vy, vx < -20f));
    }

    // S16c: Heavy Ritmix spring overshoot to -0.50 (inside [WHIP_SLINGSHOT_CANCEL_MAG=0.48 .. WHIP_SNAP_OVERSHOOT_MAX_MAG=0.52]!)
    private static void testS16c_HeavySpringOvershoot050GapTrap(boolean is120Hz) throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        String tag = is120Hz ? "120Hz/30Hz-BT" : "60Hz";
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        // Clean flick to +0.98, then aggressive Ritmix spring overshoot to -0.50 for 33ms -> +0.18 -> 0.0
        runTimedMotion(dev, 750, is120Hz, (t, out) -> {
            if (t < 300) { out[0] = 0f; out[1] = 0f; }
            else if (t < 365) { out[0] = +0.98f; out[1] = 0f; }
            else if (t < 400) { out[0] = -0.50f; out[1] = 0f; } // inside [0.48..0.52] cancel trap!
            else if (t < 435) { out[0] = +0.18f; out[1] = 0f; }
            else { out[0] = 0f; out[1] = 0f; }
        });

        float swipeMps = car.lastDropSwipeSpeedFp / 65536f;
        float vx = car.lastDropVelXFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (swipeMps > 50f) && (vx > 50f);
        record("S16c-" + (is120Hz ? "120" : "60"), "Heavy spring overshoot (-0.50) must NOT swallow flick throw (" + tag + ")",
                ok, "P1-HIGH",
                String.format("dropped=%d swipeSpd=%.1fm/s launchVx=%.1fm/s (SWALLOWED=%b)",
                        car.droppedCount, swipeMps, vx, car.droppedCount == 0));
    }

    // S16d: True 120Hz dtMs=8 real-clock kinematics (verifying BUG-11 nanoTime 8ms path!)
    private static void testS16d_True120HzRealDt8msKinematics() throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrameRealDt(8);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        // True 8ms GL frames + 33.3ms BT packets: natural quick-windup slingshot left -> whip right
        double realT = 0.0;
        double nextPkt = 0.0;
        while (realT <= 750.0) {
            if (realT + 1e-6 >= nextPkt) {
                int t = (int) Math.round(realT);
                float rx = 0f;
                if (t < 300) rx = 0f;
                else if (t < 335) rx = -0.55f;
                else if (t < 410) rx = -0.95f;
                else if (t < 445) rx = +0.05f;
                else if (t < 490) rx = +0.95f;
                else rx = 0f;
                sendAxes(dev, 0f, 0f, rx, 0f);
                nextPkt += 33.3333;
            }
            stepFrameRealDt(8);
            realT += 8.3333;
        }
        float swipeMps = car.lastDropSwipeSpeedFp / 65536f;
        float vx = car.lastDropVelXFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (swipeMps > 50f) && (vx > 50f);
        record("S16d", "True 120Hz (dt=8ms) + 30Hz BT natural slingshot throws RIGHT", ok, "P1-HIGH",
                String.format("dropped=%d swipeSpd=%.1fm/s launchVx=%.1fm/s", car.droppedCount, swipeMps, vx));
    }

    private static void stepFrameRealDt(int realDtMs) {
        Host.lastFrameTime = Math.max(10, realDtMs);
        Host.fp_deltatime = Host.lastFrameTime * 66;
        GameLogic.fpInvDeltaTime = (int) (4294967296L / (long) Host.fp_deltatime);
        fgolCanvas.beginInputProcessing();
        boolean inFlight = PlatformBridge.isInActiveFlight();
        boolean hasGrab = inFlight && player.grabbedObj != null;
        boolean abduct = hasGrab && player.grabbedObj.isAbductionTarget;
        RebornGamepad.processFrame(inFlight, false, hasGrab, abduct, 0f, realDtMs);
        if (inFlight) {
            GameScreen.game.refreshControlTilt();
            GameScreen.game.refreshControlTouch();
            player.updateMovementControl();
            player.updateGrabbedObjMovement(simClawVelXFp, simClawVelYFp);
            player.updateClawControl();
            player.animateClaw(Host.fp_deltatime);
        }
        PlatformBridge.paintGamepadOverlay(gfx);
        fgolCanvas.endInputProcessing();
    }

    // S16e: Deliberate 200ms cross-center slingshot at 60Hz (dt=16) & true 120Hz (dt=8ms) + 30Hz BT
    private static void testS16e_Deliberate200msSlingshot(boolean true120Hz) throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        String tag = true120Hz ? "true-120Hz/30Hz-BT" : "60Hz";
        sendAxes(dev, 0f, 0f, 0f, 0f);
        if (true120Hz) stepFrameRealDt(8); else stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        double frameStep = true120Hz ? 8.3333 : 16.0;
        double pktPeriod = true120Hz ? 33.3333 : 16.0;
        double realT = 0.0, nextPkt = 0.0;
        while (realT <= 950.0) {
            if (realT + 1e-6 >= nextPkt) {
                int t = (int) Math.round(realT);
                float rx;
                if (t < 300) rx = 0f;
                else if (t < 360) rx = (float) (-0.95 * ((t - 300) / 60.0));
                else if (t < 400) rx = -0.95f;
                else if (t <= 600) rx = (float) (-0.95 + 1.90 * ((t - 400.0) / 200.0));
                else if (t < 640) rx = +0.95f;
                else rx = 0f;
                sendAxes(dev, 0f, 0f, rx, 0f);
                nextPkt += pktPeriod;
            }
            if (true120Hz) stepFrameRealDt(8); else stepFrame(16);
            realT += frameStep;
        }
        float swipeMps = car.lastDropSwipeSpeedFp / 65536f;
        float vx = car.lastDropVelXFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (swipeMps > 50f) && (vx > 50f);
        record("S16e-" + (true120Hz ? "120" : "60"), "Deliberate 200ms cross-center slingshot MUST throw RIGHT (" + tag + ")",
                ok, "P1-HIGH",
                String.format("dropped=%d swipeSpd=%.1fm/s launchVx=%.1fm/s (BACKFIRED=%b)",
                        car.droppedCount, swipeMps, vx, vx < -20f));
    }

    // S17a: Mid-flight aggressive steering (rawLX=0.80) + accidental L3 click MUST be blocked
    private static void testS17a_MidFlightAggressiveSteerL3Blocked() throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        sendAxes(dev, 0.80f, 0f, 0f, 0f);
        stepFrame(16);
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_THUMBL, 0);
        sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_THUMBL, 0);
        stepFrame(16);
        float cLX = ((Float) getStatic(RebornGamepad.class, "centerLX")).floatValue();
        boolean ok = Math.abs(cLX) < 0.01f;
        record("S17a", "Mid-flight hard steer (0.80) + accidental L3 click blocked", ok, "P1-HIGH",
                String.format("centerLX=%.3f(exp 0.000)", cLX));
    }

    // S17b: Mid-flight cruise steering (rawLX=0.48) + accidental single L3 click poisons center & prefs?
    private static void testS17b_MidFlightCruiseSteerSingleL3ClickPoison() throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        // Player is actively flying right at 48% throttle and accidentally clicks L3 (single thumb, NOT L3+R3, NOT SELECT!)
        sendAxes(dev, 0.48f, 0f, 0f, 0f);
        stepFrame(16);
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_THUMBL, 0);
        sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_THUMBL, 0);
        // Return stick to true center (0,0)
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        float cLX = ((Float) getStatic(RebornGamepad.class, "centerLX")).floatValue();
        float phantomFlightX = RebornGamepad.getFlightStickX();
        SharedPreferences.InMemoryPrefs store = (SharedPreferences.InMemoryPrefs) SharedPreferences.getStore("reborn_gamepad_cal");
        boolean poisonedPrefs = !store.data.isEmpty();
        boolean ok = Math.abs(cLX) < 0.01f && Math.abs(phantomFlightX) < 0.01f && !poisonedPrefs;
        record("S17b", "Mid-flight cruise steer (0.48) + single L3 click must NOT poison center", ok, "P1-HIGH",
                String.format("centerLX=%.3f phantomFlightX=%.3f poisonedPrefs=%b", cLX, phantomFlightX, poisonedPrefs));
    }

    // S18: UI-thread resetTransientInputs clears armed whip & snapPending on next GL frame without dropping car
    private static void testS18_ResetTransientInputsClearsSnapPendingOnGlThread() throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        // Pass grace, flick to rim, snap to center so snapPending == true (mid 64ms confirm!)
        runTimedMotion(dev, 395, false, (t, out) -> {
            if (t < 300) { out[0] = 0f; out[1] = 0f; }
            else if (t < 365) { out[0] = 0.96f; out[1] = 0f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        boolean snapBefore = RebornGamepad.isVirtualFingerDown() || RebornGamepad.isClawHeld();

        // Simulate UI-thread onWindowFocusChanged(false) -> resetTransientInputs()
        RebornGamepad.resetTransientInputs();
        // Resume GL frames -> must clear active RS state cleanly without dropping car!
        for (int i = 0; i < 8; i++) stepFrame(16);
        boolean snapAfter = RebornGamepad.isVirtualFingerDown() || RebornGamepad.isClawHeld();
        boolean ok = !snapAfter && (player.grabbedObj == car) && (car.droppedCount == 0);
        record("S18", "resetTransientInputs clears active RS state cleanly without dropping car", ok, "P1-HIGH",
                String.format("activeBefore=%b activeAfter=%b stillLocked=%b dropped=%d",
                        snapBefore, snapAfter, player.grabbedObj == car, car.droppedCount));
    }

    // S19a: Quick-tap A on Pause RESUME where cursor just released on F(N-1) before flight enters F(N)
    private static void testS19a_PauseQuickTapAResumeNoClawDrop() throws Exception {
        resetEnvironment();
        FrontEnd.dpad_enabled = false;
        InputDevice pad = makeRitmixPad(7);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);
        setStatic(ObjPlayer.class, "firstRelease", Boolean.FALSE);
        GameScreen.currentDialog = GameScreen.menuPause;
        stepFrame(16);

        // Press A on F0 (cursor down), release A on F1 (cursor releases -> liveInputState=0, userInputState=256)
        sendKey(pad, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A, 0);
        stepFrame(16);
        sendKey(pad, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_A, 0);
        stepFrame(16); // pointerReleased(0) ran -> liveInputState=0, lastInputState=256!

        // Immediately enter flight on F2 (worst-case zero-fade transition where keysReleased(256) would fire!)
        GameScreen.currentDialog = null;
        stepFrame(16);
        stepFrame(16);

        boolean ok = (player.grabbedObj == car) && (car.droppedCount == 0);
        record("S19a", "Pause->Flight right after cursor A release must NOT leak keysReleased(256)", ok, "P0-CRITICAL",
                String.format("stillLocked=%b dropped=%d", player.grabbedObj == car, car.droppedCount));
    }

    // S19b: Pause->Flight while real touchscreen finger is held on D-Pad (numFingersDown==1)
    private static void testS19b_PauseToFlightPreservesActiveTouchDpadFinger() throws Exception {
        resetEnvironment();
        FrontEnd.dpad_enabled = true;
        InputDevice pad = makeRitmixPad(7);
        // Connect gamepad first so gamepadDetected == true
        sendAxes(pad, 0f, 0f, 0f, 0f);
        GameScreen.currentDialog = GameScreen.menuPause;
        stepFrame(16);

        // Real touchscreen finger touches D-Pad before pauseFadeOut finishes (cursorPointerDown == false, numFingersDown == 1)
        fgolCanvas.instance.pointerPressed(0, 80, 240);
        stepFrame(16);
        GameScreen.currentDialog = null;
        stepFrame(16);
        boolean key256StillDown = fgolCanvas.keysDown(256);
        int fingers = fgolCanvas.numFingersDown;
        fgolCanvas.instance.pointerReleased(0, 80, 240);

        boolean ok = key256StillDown && (fingers == 1);
        record("S19b", "Pause->Flight preserves held real touchscreen finger (numFingersDown==1)", ok, "P1-HIGH",
                String.format("key256StillDown=%b numFingersDown=%d", key256StillDown, fingers));
    }

    // S20a: Freshly grabbed Abductee in clawState==1 + R2/A mash MUST NOT promote clawState=2 or drop!
    private static void testS20a_ClawState1AbducteeR2MashNeverPromotes() throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        sendAxes(dev, 0f, 0f, 0.90f, 0f);
        stepFrame(16);
        GameObj kin = new GameObj();
        kin.isAbductionTarget = true;
        player.grabObjectImmediately(kin, false, 5); // clawState == 1!
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2, 0);
        stepFrame(16);
        int stateAfterR2 = player.clawState;
        sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2, 0);
        for (int i = 0; i < 6; i++) stepFrame(16);
        boolean ok = (stateAfterR2 == 1) && (player.grabbedObj == kin) && (kin.droppedCount == 0);
        record("S20a", "Abductee in clawState==1 + R2 mash never promotes or drops", ok, "P0-CRITICAL",
                String.format("stateAfterR2=%d stillLocked=%b dropped=%d", stateAfterR2, player.grabbedObj == kin, kin.droppedCount));
    }

    // S20b: Grabbing car while chainState==1 (expanding) & clawState==1 (closing) + instant R2 throw!
    private static void testS20b_ClawState1ExpandingChainQuickThrow() throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        sendAxes(dev, 0f, 0f, 0.95f, -0.20f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, false, 5);
        player.chainState = 1; // grabbed mid-expansion!
        stepFrame(16);

        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2, 0);
        stepFrame(16);
        sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2, 0);
        for (int i = 0; i < 5; i++) stepFrame(16);

        float swipeMps = car.lastDropSwipeSpeedFp / 65536f;
        float vx = car.lastDropVelXFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (swipeMps > 50f) && (vx > 50f);
        record("S20b", "Expanding chain (chainState=1) + clawState=1 instant R2 throw launches", ok, "P1-HIGH",
                String.format("dropped=%d swipeSpd=%.1fm/s launchVx=%.1fm/s", car.droppedCount, swipeMps, vx));
    }

    // S21a: Per-ship ammo isolation across all 6 ships (zero deletion when switching tabs!)
    private static void testS21a_PerShipAmmoIsolationNoDeletionOnSwitch() throws Exception {
        resetEnvironment();
        ScreenUpgrades.shipUnlocked = new boolean[]{true, true, true, true, true, true};
        ScreenUpgrades.weaponUnlocked = new boolean[]{true, true, true, true, true, true};
        int[] expected = new int[]{3, 0, 5, 0, 7, 8};
        ShipBridge.restoreShipAmmoArray(expected);

        ScreenUpgrades.ship = 5; ShipBridge.syncScreenAmmoToActiveShip();
        int a5 = ScreenUpgrades.getAmmoCount();
        ScreenUpgrades.ship = 0; ShipBridge.syncScreenAmmoToActiveShip();
        int a0 = ScreenUpgrades.getAmmoCount();
        ScreenUpgrades.ship = 2; ShipBridge.syncScreenAmmoToActiveShip();
        int a2 = ScreenUpgrades.getAmmoCount();
        ScreenUpgrades.ship = 5; ShipBridge.syncScreenAmmoToActiveShip();
        int a5Back = ScreenUpgrades.getAmmoCount();
        int[] copy = ShipBridge.getShipAmmoArrayCopy();

        boolean ok = (a5 == 8) && (a0 == 3) && (a2 == 5) && (a5Back == 8)
                && copy[0] == 3 && copy[2] == 5 && copy[4] == 7 && copy[5] == 8;
        record("S21a", "Per-ship ammo isolated across ship switches (SOLARIS 8 <-> SCOUT 3)", ok, "P0-CRITICAL",
                String.format("a5=%d a0=%d a2=%d a5Back=%d arr=[%d,%d,%d,%d,%d,%d]",
                        a5, a0, a2, a5Back, copy[0], copy[1], copy[2], copy[3], copy[4], copy[5]));
    }

    // S21b: Full Cold-Boot Restart preserves ALL 6 ships' isolated ammo in reborn_campaign.bin v2
    private static void testS21b_ColdBootPerShipAmmoPersistenceV2() throws Exception {
        resetEnvironment();
        FrontEnd.totalCrystals = 45000;
        ScreenUpgrades.shipUnlocked = new boolean[]{true, true, true, true, true, true};
        ScreenUpgrades.weaponUnlocked = new boolean[]{true, true, true, true, true, true};
        ScreenUpgrades.ship = 0; // Active ship = Scout (ammo 3), while Talonator has 5 & SOLARIS-0 has 8!
        ShipBridge.restoreShipAmmoArray(new int[]{3, 1, 5, 2, 7, 8});
        setStatic(PlatformBridge.class, "optionsLoadedOnce", Boolean.TRUE);
        PlatformBridge.saveOptionsAtomic();

        setStatic(CampaignManager.class, "loadedOnce", Boolean.TRUE);
        setStatic(CampaignManager.class, "chapter", Integer.valueOf(6));
        setStaticOptional(CampaignManager.class, "stageIndex", Integer.valueOf(22));
        setStatic(CampaignManager.class, "ship6BlueprintUnlocked", Boolean.TRUE);
        setStatic(CampaignManager.class, "migrationApplied", Boolean.TRUE);
        CampaignManager.save();

        // Simulate FULL cold boot (GameApp.init: loadOptions -> autoLoad -> loadOptions + CampaignBridge.onAutoLoad)
        setStatic(PlatformBridge.class, "optionsLoadedOnce", Boolean.FALSE);
        setStatic(CampaignManager.class, "loadedOnce", Boolean.FALSE);
        setStatic(CampaignManager.class, "hasLoadedShipAmmo", Boolean.FALSE);
        setStaticOptional(CampaignManager.class, "stageIndex", Integer.valueOf(0));
        ShipBridge.onResetData();
        GameApp.loadOptions();
        GameApp.loadOptions();
        CampaignBridge.onAutoLoad();

        int[] restored = ShipBridge.getShipAmmoArrayCopy();
        int activeScoutAmmo = ScreenUpgrades.getAmmoCount();
        ScreenUpgrades.ship = 5; ShipBridge.syncScreenAmmoToActiveShip();
        int solarisAmmo = ScreenUpgrades.getAmmoCount();

        boolean ok = (CampaignManager.getChapter() == 6) && CampaignManager.isShip6BlueprintUnlocked()
                && (FrontEnd.totalCrystals == 45000) && (activeScoutAmmo == 3) && (solarisAmmo == 8)
                && restored[0] == 3 && restored[1] == 1 && restored[2] == 5
                && restored[3] == 2 && restored[4] == 7 && restored[5] == 8;
        record("S21b", "Cold-boot restart preserves all 6 ships' isolated ammo (campaign v2)", ok, "P0-CRITICAL",
                String.format("ch=%d cr=%d scout=%d solaris=%d arr=[%d,%d,%d,%d,%d,%d]",
                        CampaignManager.getChapter(), FrontEnd.totalCrystals, activeScoutAmmo, solarisAmmo,
                        restored[0], restored[1], restored[2], restored[3], restored[4], restored[5]));
    }

    // S21c: Corrupt reborn_campaign.bin (truncated 12B) falls back to .bak & restores ammo without poisoning .bak
    private static void testS21c_CorruptCampaignBinBakRestoresAmmo() throws Exception {
        resetEnvironment();
        ScreenUpgrades.shipUnlocked = new boolean[]{true, true, true, true, true, true};
        ScreenUpgrades.weaponUnlocked = new boolean[]{true, true, true, true, true, true};
        ShipBridge.restoreShipAmmoArray(new int[]{2, 0, 4, 0, 6, 8});
        setStatic(CampaignManager.class, "loadedOnce", Boolean.TRUE);
        setStatic(CampaignManager.class, "chapter", Integer.valueOf(6));
        setStaticOptional(CampaignManager.class, "stageIndex", Integer.valueOf(22));
        setStatic(CampaignManager.class, "ship6BlueprintUnlocked", Boolean.TRUE);
        setStatic(CampaignManager.class, "migrationApplied", Boolean.TRUE);
        CampaignManager.save();

        File primary = new File(tempDir, "reborn_campaign.bin");
        File bak = new File(tempDir, "reborn_campaign.bin.bak");
        long origLen = bak.length();
        writeRaw(primary, new byte[12]); // corrupt primary!

        setStatic(CampaignManager.class, "loadedOnce", Boolean.FALSE);
        setStatic(CampaignManager.class, "chapter", Integer.valueOf(0));
        setStaticOptional(CampaignManager.class, "stageIndex", Integer.valueOf(0));
        ShipBridge.onResetData();
        CampaignManager.load();

        int[] arr = ShipBridge.getShipAmmoArrayCopy();
        boolean ok = (CampaignManager.getChapter() == 6) && CampaignManager.isShip6BlueprintUnlocked()
                && arr[0] == 2 && arr[2] == 4 && arr[4] == 6 && arr[5] == 8
                && primary.length() == origLen && bak.length() == origLen;
        record("S21c", "Corrupt reborn_campaign.bin -> .bak recovery restores Ch.6 + 6-ship ammo", ok, "P0-CRITICAL",
                String.format("ch=%d arr=[%d,%d,%d,%d,%d,%d] primLen=%d bakLen=%d(exp %d)",
                        CampaignManager.getChapter(), arr[0], arr[1], arr[2], arr[3], arr[4], arr[5],
                        primary.length(), bak.length(), origLen));
    }

    // S21d: Legacy Reborn v1 reborn_campaign.bin (28 bytes, version=1) -> v2 upgrade preserves active ship ammo
    private static void testS21d_LegacyCampaignV1UpgradePreservesActiveAmmo() throws Exception {
        resetEnvironment();
        FrontEnd.totalCrystals = 22000;
        ScreenUpgrades.shipUnlocked = new boolean[]{true, true, true, true, true, false};
        ScreenUpgrades.weaponUnlocked = new boolean[]{true, true, true, true, true, false};
        ScreenUpgrades.ship = 4;
        ScreenUpgrades.setAmmoCountForTest(7);
        writeRaw(new File(tempDir, "options.bin"), serializeCurrentOptions());

        // Write exact v1 reborn_campaign.bin (magic=0x52424350, ver=1, ch=4, clues=15, bosses=7, bounties=15, bp=false, mig=true, ch3=true, ch5k=false, ch5h=false)
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);
        dos.writeInt(0x52424350);
        dos.writeInt(1);
        dos.writeInt(4);
        dos.writeInt(15);
        dos.writeInt(7);
        dos.writeInt(15);
        dos.writeBoolean(false);
        dos.writeBoolean(true);
        dos.writeBoolean(true);
        dos.writeBoolean(false);
        dos.writeBoolean(false);
        dos.flush();
        writeRaw(new File(tempDir, "reborn_campaign.bin"), baos.toByteArray());

        PlatformBridge.loadOptionsSafe();
        CampaignManager.load();

        int[] arr = ShipBridge.getShipAmmoArrayCopy();
        boolean ok = (CampaignManager.getChapter() == 4) && (FrontEnd.totalCrystals == 22000)
                && (ScreenUpgrades.ship == 4) && (ScreenUpgrades.getAmmoCount() == 7) && (arr[4] == 7);
        record("S21d", "Legacy Reborn v1 campaign.bin upgrade preserves Ch.4 + active ship ammo", ok, "P1-HIGH",
                String.format("ch=%d cr=%d ship=%d ammo=%d arr4=%d",
                        CampaignManager.getChapter(), FrontEnd.totalCrystals, ScreenUpgrades.ship,
                        ScreenUpgrades.getAmmoCount(), arr[4]));
    }

    // S21e: Explicit OptionsScreen.ctrlResetAll wipe (FrontEnd.defaultOptions + CampaignBridge.onExplicitUserResetAll)
    private static void testS21e_ExplicitOptionsResetAllWipesCampaignAndAmmo() throws Exception {
        resetEnvironment();
        FrontEnd.totalCrystals = 45000;
        ScreenUpgrades.shipUnlocked = new boolean[]{true, true, true, true, true, true};
        ShipBridge.restoreShipAmmoArray(new int[]{3, 4, 5, 6, 7, 8});
        setStatic(CampaignManager.class, "loadedOnce", Boolean.TRUE);
        setStatic(CampaignManager.class, "chapter", Integer.valueOf(6));
        setStatic(CampaignManager.class, "ship6BlueprintUnlocked", Boolean.TRUE);
        setStatic(CampaignManager.class, "migrationApplied", Boolean.TRUE);
        CampaignManager.save();
        File runState = new File(tempDir, "reborn_runstate.bin");
        writeRaw(runState, new byte[64]);

        // Exact OptionsScreen.controlExecuted(ctrlResetAll) sequence!
        frontEnd.defaultOptions();
        CampaignBridge.onExplicitUserResetAll();

        int[] arr = ShipBridge.getShipAmmoArrayCopy();
        int ammoSum = arr[0] + arr[1] + arr[2] + arr[3] + arr[4] + arr[5];
        boolean ok = (CampaignManager.getChapter() == 0) && !CampaignManager.isShip6BlueprintUnlocked()
                && (FrontEnd.totalCrystals == 0) && (ammoSum == 0) && !runState.exists();
        record("S21e", "Explicit OptionsScreen.ctrlResetAll cleanly wipes campaign, runstate & ammo", ok, "P0-CRITICAL",
                String.format("ch=%d bp=%b cr=%d ammoSum=%d runstateExists=%b",
                        CampaignManager.getChapter(), CampaignManager.isShip6BlueprintUnlocked(),
                        FrontEnd.totalCrystals, ammoSum, runState.exists()));
    }

    // S22a: Ritmix connect with thumb pushing RS (+0.98) stays usable; stuck (-1.0,-1.0) trigger pair blocked
    private static void testS22a_RitmixConnectWithThumbDeflectedVsStuckTriggerPair() throws Exception {
        resetEnvironment();
        InputDevice pad = makeRitmixPad(7);
        // First MotionEvent ever has thumb pushing RS to (+0.98, 0.0)
        sendAxes(pad, 0f, 0f, +0.98f, 0f);
        stepFrame(16);
        boolean blockedThumb = ((Boolean) getStatic(RebornGamepad.class, "zPairBlockedByExtreme")).booleanValue();
        sendAxes(pad, 0f, 0f, 0f, 0f); // center & settle (>=64ms for V5-TP-09 center-settle + directional bounce guard)
        for (int i = 0; i < 5; i++) stepFrame(16);
        sendAxes(pad, 0f, 0f, +0.90f, 0f);
        stepFrame(16);
        boolean rsWorks = RebornGamepad.isRightStickClawSteering() && RebornGamepad.isClawHeld();

        // Now test broken pad whose Z/RZ rest at (-1.0, -1.0) (uninitialized trigger pair)
        resetEnvironment();
        InputDevice broken = makeRitmixPad(9);
        sendAxes(broken, 0f, 0f, -1.0f, -1.0f);
        stepFrame(16);
        boolean blockedStuckPair = ((Boolean) getStatic(RebornGamepad.class, "zPairBlockedByExtreme")).booleanValue();

        boolean ok = !blockedThumb && rsWorks && blockedStuckPair;
        record("S22a", "Connect with thumb on RS works; stuck (-1,-1) trigger pair stays blocked", ok, "P1-HIGH",
                String.format("blockedThumb=%b rsWorks=%b blockedStuckPair=%b", blockedThumb, rsWorks, blockedStuckPair));
    }

    // S22b: DualSense unipolar AXIS_RX/RY remains blocked even AFTER manual L3 recalibration!
    private static void testS22b_DualSenseUnipolarSurvivesManualRecalibration() throws Exception {
        resetEnvironment();
        InputDevice ds = makeDualSenseUnipolarTriggerPad(11);
        GameScreen.currentDialog = GameScreen.menuPause;
        sendFullAxes(ds, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f);
        stepFrame(16);
        // Manual recalibration in menu
        sendKey(ds, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_THUMBL, 0);
        sendKey(ds, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_THUMBL, 0);
        stepFrame(16);
        boolean unipolarStillBlocked = ((Boolean) getStatic(RebornGamepad.class, "rxPairUnipolarBlocked")).booleanValue();

        // Enter flight, aim RS LEFT (-0.70, 0) and pull R2 (RY=1.0 + RTRIGGER=1.0)
        GameScreen.currentDialog = null;
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);
        sendFullAxes(ds, 0f, 0f, -0.70f, 0f, 0f, 0f, 0f, 0f);
        stepFrame(16);
        sendFullAxes(ds, 0f, 0f, -0.70f, 0f, 0f, 1.0f, 0f, 1.0f);
        stepFrame(16);

        float vx = car.lastDropVelXFp / 65536f;
        float vy = car.lastDropVelYFp / 65536f;
        boolean ok = unipolarStillBlocked && (car.droppedCount == 1) && (vx < -50f) && (Math.abs(vy) < 15f);
        record("S22b", "DualSense unipolar RX/RY block survives manual L3 recalibration", ok, "P1-HIGH",
                String.format("rxUnipolarBlocked=%b dropped=%d launchVel=(%.1f,%.1f)m/s",
                        unipolarStillBlocked, car.droppedCount, vx, vy));
    }

    // S24: Double-crash truncated options.bin recovery (proves .bak stays permanently unpoisoned!)
    private static void testS24_DoubleCrashTruncatedOptionsBakRecovery() throws Exception {
        resetEnvironment();
        FrontEnd.totalCrystals = 14000;
        FrontEnd.bestScore = 555000;
        ScreenUpgrades.shipUnlocked[3] = true;
        ScreenUpgrades.ship = 3;
        byte[] validV6 = serializeCurrentOptions();

        byte[] truncated40 = new byte[40];
        System.arraycopy(validV6, 0, truncated40, 0, 40);
        writeRaw(new File(tempDir, "options.bin"), truncated40);
        writeRaw(new File(tempDir, "options.bin.bak"), validV6);

        // Crash 1 recovery
        PlatformBridge.loadOptionsSafe();
        boolean boot1Ok = (FrontEnd.totalCrystals == 14000) && (ScreenUpgrades.ship == 3);

        // Crash 2: primary truncated AGAIN to 40B -> must still recover from .bak!
        writeRaw(new File(tempDir, "options.bin"), truncated40);
        setStatic(PlatformBridge.class, "optionsLoadedOnce", Boolean.FALSE);
        PlatformBridge.loadOptionsSafe();
        boolean boot2Ok = (FrontEnd.totalCrystals == 14000) && (ScreenUpgrades.ship == 3);

        boolean ok = boot1Ok && boot2Ok;
        record("S24", "Double-crash truncated 40B options.bin recovers cleanly on BOTH boots", ok, "P1-HIGH",
                String.format("boot1Ok=%b boot2Ok=%b crystals=%d ship=%d",
                        boot1Ok, boot2Ok, FrontEnd.totalCrystals, ScreenUpgrades.ship));
    }

    // =========================================================================
    // PHASE 5C LIVE PIXEL 10 PRO / RITMIX GP-030BT REGRESSION SUITE (S25 .. S26e)
    // =========================================================================

    // S25: LIVE-BUG-1 — ExtraLife SAVE ME! revive leaves cellExtraLife in controlList;
    // RS MUST immediately return to claw flight (NOT virtual mouse cursor!) and LS/RS must never split-brain!
    private static void testS25_ExtraLifeSaveMeReviveRestoresFlightClawNotMouse() throws Exception {
        resetEnvironment();
        InputDevice pad = makeRitmixPad(7);
        sendAxes(pad, 0f, 0f, 0f, 0f);
        stepFrame(16);

        // 1) Player dies -> gameState = 3 (eStateDying), GameScreen.pushExtraLifeDialog() adds cellExtraLife to controlList!
        GameScreen.game.gameState = 3;
        GameScreen.pushExtraLifeDialog();
        sendAxes(pad, 0.8f, 0f, 0.8f, 0f);
        stepFrame(16);
        boolean duringDeathInFlight = PlatformBridge.isInActiveFlight();
        boolean duringDeathFlightOverride = RebornGamepad.isFlightOverrideActive(); // MUST be false (no LS flight while cursor active!)
        boolean duringDeathCursorVis = ((Boolean) getStatic(RebornGamepad.class, "cursorVisible")).booleanValue();

        // 2) Player buys SAVE ME! -> exact ExtraLifeScreen.controlExecuted(): popExtraLifeDialog() + nextGameState(2)!
        //    NOTE: cellExtraLife REMAINS inside gameScreen.controlList (exact vanilla APK behavior)!
        GameScreen.popExtraLifeDialog();
        GameScreen.game.gameState = 2;
        boolean stillInControlList = gameScreen.controlList.contains(GameScreen.cellExtraLife);

        // Center RS for 1 frame to clear entry suppress, then deflect RS to deploy & steer claw!
        sendAxes(pad, 0.9f, -0.3f, 0f, 0f);
        stepFrame(16);
        sendAxes(pad, 0.9f, -0.3f, 0.90f, -0.50f);
        gfx.resetCounts();
        stepFrame(16);

        boolean revivedInFlight = PlatformBridge.isInActiveFlight();
        boolean revivedCursorVis = ((Boolean) getStatic(RebornGamepad.class, "cursorVisible")).booleanValue();
        boolean revivedClawHeld = RebornGamepad.isClawHeld();
        boolean revivedClawSteering = RebornGamepad.isRightStickClawSteering();
        boolean revivedFlightOverride = RebornGamepad.isFlightOverrideActive();
        boolean ok = !duringDeathInFlight && !duringDeathFlightOverride && duringDeathCursorVis
                && stillInControlList && revivedInFlight && !revivedCursorVis && gfx.cyanDrawCount == 0
                && revivedClawHeld && revivedClawSteering && revivedFlightOverride;
        record("S25", "ExtraLife SAVE ME! revive returns RS to claw flight (NOT permanent mouse)", ok, "P0-CRITICAL",
                String.format("death(flt=%b ovr=%b cur=%b) stillInList=%b revive(flt=%b ovr=%b cur=%b cyan=%d clawHeld=%b steer=%b)",
                        duringDeathInFlight, duringDeathFlightOverride, duringDeathCursorVis, stillInControlList,
                        revivedInFlight, revivedFlightOverride, revivedCursorVis, gfx.cyanDrawCount, revivedClawHeld, revivedClawSteering));
    }

    // S26a: LIVE-BUG-2 — Straight UP (0, -1) flick-release from hanging chain with REAL ChainLink gravity & +0.35 downward overshoot!
    private static void testS26a_StraightUpFlickReleaseWithGravityAndOvershoot(boolean is120Hz) throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        String tag = is120Hz ? "120Hz/30Hz-BT" : "60Hz";
        player.useRealChainPhysics = true;
        player.chainAngleRad = 0.0; // hanging straight down!
        player.fpVel[0] = 0;
        player.fpVel[1] = 10 << 16; // slightly descending saucer (+10 m/s downward)
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        // 0..300ms center, 300..375ms flick straight UP (0, -0.98),
        // 375..410ms passes center (0, 0), 410..445ms Ritmix spring overshoot DOWNWARD (0, +0.35), 445ms settles (0, 0)!
        runTimedMotion(dev, 700, is120Hz, (t, out) -> {
            if (t < 300) { out[0] = 0f; out[1] = 0f; }
            else if (t < 335) { out[0] = 0f; out[1] = -0.58f; }
            else if (t < 380) { out[0] = 0f; out[1] = -0.98f; }
            else if (t < 415) { out[0] = 0f; out[1] = 0.0f; }
            else if (t < 450) { out[0] = 0f; out[1] = +0.35f; } // real Ritmix downward spring overshoot!
            else { out[0] = 0f; out[1] = 0f; }
        });

        float swipeMps = car.lastDropSwipeSpeedFp / 65536f;
        float vx = car.lastDropVelXFp / 65536f;
        float vy = car.lastDropVelYFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (swipeMps > 60f) && (vy < -60f);
        record("S26a-" + (is120Hz ? "120" : "60"), "Straight UP (0,-1) flick-release w/ gravity + overshoot -> vy<-60 (" + tag + ")",
                ok, "P0-CRITICAL",
                String.format("dropped=%d swipeSpd=%.1fm/s launch=(%.1f,%.1f)m/s chainPeakDeg=%.1f",
                        car.droppedCount, swipeMps, vx, vy, player.chainPeakAbsDeg));
    }

    // S26b: LIVE-BUG-2 — Diagonal UP-RIGHT (+0.70, -0.70) flick-release w/ real ChainLink gravity + overshoot
    private static void testS26b_DiagonalUpRightFlickReleaseWithGravity(boolean is120Hz) throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        String tag = is120Hz ? "120Hz/30Hz-BT" : "60Hz";
        player.useRealChainPhysics = true;
        player.chainAngleRad = 0.0;
        player.fpVel[0] = 0;
        player.fpVel[1] = 8 << 16;
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        runTimedMotion(dev, 700, is120Hz, (t, out) -> {
            if (t < 300) { out[0] = 0f; out[1] = 0f; }
            else if (t < 335) { out[0] = +0.42f; out[1] = -0.42f; }
            else if (t < 380) { out[0] = +0.71f; out[1] = -0.71f; }
            else if (t < 415) { out[0] = 0f; out[1] = 0f; }
            else if (t < 450) { out[0] = -0.25f; out[1] = +0.25f; } // opposite spring bounce
            else { out[0] = 0f; out[1] = 0f; }
        });

        float swipeMps = car.lastDropSwipeSpeedFp / 65536f;
        float vx = car.lastDropVelXFp / 65536f;
        float vy = car.lastDropVelYFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (vx > 40f) && (vy < -40f);
        record("S26b-" + (is120Hz ? "120" : "60"), "Diagonal UP-RIGHT (+0.7,-0.7) flick w/ gravity -> vx>40, vy<-40 (" + tag + ")",
                ok, "P0-CRITICAL",
                String.format("dropped=%d swipeSpd=%.1fm/s launch=(%.1f,%.1f)m/s", car.droppedCount, swipeMps, vx, vy));
    }

    // S26c-1: Aim UP (0, -0.95) for 600ms (boss aiming!) -> tap R2 -> strictly UPWARD + chain visually swings!
    private static void testS26c_AimUp600msThenR2AndChainSwingAssist() throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        player.useRealChainPhysics = true;
        player.chainAngleRad = 0.0; // hanging straight down
        player.fpVel[0] = 0;
        player.fpVel[1] = 15 << 16; // descending saucer
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        // Hold RS straight UP for 600ms aiming at boss, then tap R2!
        sendAxes(dev, 0f, 0f, 0f, -0.95f);
        for (int i = 0; i < 38; i++) stepFrame(16);
        double peakDegDuringAim = player.chainPeakAbsDeg;
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2, 0);
        stepFrame(16);
        sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2, 0);
        stepFrame(16);

        float vx = car.lastDropVelXFp / 65536f;
        float vy = car.lastDropVelYFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (vy < -60f) && (peakDegDuringAim >= 5.0);
        record("S26c-r2", "Aim UP 600ms + R2 tap -> vy<-60m/s + chain swing assist off dead-hang",
                ok, "P0-CRITICAL",
                String.format("dropped=%d launch=(%.1f,%.1f)m/s chainPeakDeg=%.1f(exp>=5.0)",
                        car.droppedCount, vx, vy, peakDegDuringAim));
    }

    // S26c-2: Aim UP (0, -0.95) for 600ms (past old 280ms decay!) then release to center -> throws UPWARD!
    private static void testS26c_AimUp600msThenReleaseThrowsUpward() throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        player.useRealChainPhysics = true;
        player.chainAngleRad = 0.0;
        player.fpVel[0] = 0;
        player.fpVel[1] = 10 << 16;
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        // 0..250ms center, 250..850ms aim UP (600ms steady hold aiming at boss!), 850ms release to center!
        runTimedMotion(dev, 1150, false, (t, out) -> {
            if (t < 250) { out[0] = 0f; out[1] = 0f; }
            else if (t < 850) { out[0] = 0f; out[1] = -0.95f; }
            else { out[0] = 0f; out[1] = 0f; }
        });

        float vx = car.lastDropVelXFp / 65536f;
        float vy = car.lastDropVelYFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (vy < -60f);
        record("S26c-rel", "Aim UP 600ms at boss then release RS -> throws strictly UPWARD (vy<-60)",
                ok, "P0-CRITICAL",
                String.format("dropped=%d launch=(%.1f,%.1f)m/s", car.droppedCount, vx, vy));
    }

    // S26c-3: Aim UP 600ms -> lift thumb off RS (Ritmix springs across zero to +0.35 DOWN!) -> press A 60ms later -> MUST THROW UP, NEVER DOWN!
    private static void testS26c_AimUp600msLiftThumbOvershootThenPressAThrowsUpward() throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        player.useRealChainPhysics = true;
        player.chainAngleRad = 0.0;
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        // Aim UP for 600ms
        sendAxes(dev, 0f, 0f, 0f, -0.95f);
        for (int i = 0; i < 38; i++) stepFrame(16);
        // Lift thumb off RS to hit A: spring snaps to +0.35 DOWN for 2 frames, then settles 0.0, then A pressed!
        sendAxes(dev, 0f, 0f, 0f, +0.35f);
        stepFrame(16);
        stepFrame(16);
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        if (car.droppedCount == 0) {
            sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A, 0);
            stepFrame(16);
            sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_A, 0);
            stepFrame(16);
        }

        float vx = car.lastDropVelXFp / 65536f;
        float vy = car.lastDropVelYFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (vy < -55f);
        record("S26c-ovrA", "Aim UP -> lift thumb (+0.35 DOWN overshoot) -> press A throws UP, NEVER DOWN",
                ok, "P0-CRITICAL",
                String.format("dropped=%d launch=(%.1f,%.1f)m/s (THREW_DOWN=%b)", car.droppedCount, vx, vy, vy > 10f));
    }

    // S26d: LIVE-BUG-2 — Sideways RIGHT (+1, 0) flick while saucer descending (+25 m/s) -> strong sideways, launchVy <= 0!
    private static void testS26d_SidewaysRightFlickWhileDescendingWithGravity(boolean is120Hz) throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        String tag = is120Hz ? "120Hz/30Hz-BT" : "60Hz";
        player.useRealChainPhysics = true;
        player.chainAngleRad = 0.0;
        player.fpVel[0] = 0;
        player.fpVel[1] = 25 << 16; // saucer descending fast at +25 m/s!
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        runTimedMotion(dev, 700, is120Hz, (t, out) -> {
            if (t < 300) { out[0] = 0f; out[1] = 0f; }
            else if (t < 335) { out[0] = +0.55f; out[1] = 0f; }
            else if (t < 380) { out[0] = +0.98f; out[1] = 0f; }
            else if (t < 415) { out[0] = 0f; out[1] = 0f; }
            else if (t < 450) { out[0] = -0.35f; out[1] = 0f; }
            else { out[0] = 0f; out[1] = 0f; }
        });

        float vx = car.lastDropVelXFp / 65536f;
        float vy = car.lastDropVelYFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (vx > 55f) && (vy <= 0.5f);
        record("S26d-" + (is120Hz ? "120" : "60"), "Sideways RIGHT (+1,0) while descending -> vx>55, vy<=0 (" + tag + ")",
                ok, "P0-CRITICAL",
                String.format("dropped=%d launch=(%.1f,%.1f)m/s", car.droppedCount, vx, vy));
    }

    // S26e: LIVE-BUG-2 — Immediate UP-whip right after grabbing with deflected RS + gentle grab stays locked!
    private static void testS26e_GrabDeflectedThenImmediateUpWhipAndGentleGrabStaysLocked() throws Exception {
        // Part 1: Gentle grab with RS down (0, +0.60) -> relax thumb gently to center -> MUST STAY LOCKED!
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        player.useRealChainPhysics = true;
        sendAxes(dev, 0f, 0f, 0f, +0.60f);
        stepFrame(16);
        GameObj car1 = new GameObj();
        player.grabObjectImmediately(car1, true, 5);
        for (int i = 0; i < 6; i++) stepFrame(16);
        sendAxes(dev, 0f, 0f, 0f, 0f);
        for (int i = 0; i < 20; i++) stepFrame(16);
        boolean gentleLocked = (player.grabbedObj == car1) && (car1.droppedCount == 0);

        // Part 2: Grab car while RS is deflected down (0, +0.80) -> immediately whip straight UP (0, -0.96) & release!
        resetEnvironment();
        InputDevice dev2 = makeRitmixPad(7);
        player.useRealChainPhysics = true;
        sendAxes(dev2, 0f, 0f, 0f, +0.80f);
        stepFrame(16);
        GameObj car2 = new GameObj();
        player.grabObjectImmediately(car2, true, 5);
        runTimedMotion(dev2, 500, false, (t, out) -> {
            if (t < 80) { out[0] = 0f; out[1] = +0.80f; }
            else if (t < 150) { out[0] = 0f; out[1] = 0.0f; }
            else if (t < 230) { out[0] = 0f; out[1] = -0.96f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        float vy2 = car2.lastDropVelYFp / 65536f;
        boolean immediateUpWorked = (car2.droppedCount == 1) && (vy2 < -55f);

        boolean ok = gentleLocked && immediateUpWorked;
        record("S26e", "Gentle grab stays locked AND grab-deflected -> immediate UP whip throws UP",
                ok, "P0-CRITICAL",
                String.format("gentleLocked=%b immediateUp(dropped=%d vy=%.1fm/s)", gentleLocked, car2.droppedCount, vy2));
    }

    // S27a: Intentional STRAIGHT DOWN (0, +0.98) flick-release still slams tanks DOWNWARD (vy > +60 m/s)!
    private static void testS27a_IntentionalStraightDownSlamStillThrowsDownward() throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        player.useRealChainPhysics = true;
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        runTimedMotion(dev, 700, false, (t, out) -> {
            if (t < 250) { out[0] = 0f; out[1] = 0f; }
            else if (t < 285) { out[0] = 0f; out[1] = +0.58f; }
            else if (t < 330) { out[0] = 0f; out[1] = +0.98f; }
            else if (t < 365) { out[0] = 0f; out[1] = 0f; }
            else if (t < 400) { out[0] = 0f; out[1] = -0.35f; } // upward spring overshoot
            else { out[0] = 0f; out[1] = 0f; }
        });

        float vy = car.lastDropVelYFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (vy > 60f);
        record("S27a", "Intentional straight DOWN (0,+1) flick still slams DOWN (vy>60)", ok, "P1-HIGH",
                String.format("dropped=%d launchVy=%.1fm/s", car.droppedCount, vy));
    }

    // S27b: Sideways LEFT (-1, 0) flick while saucer descending (+25 m/s) -> vx < -55, vy <= 0.5!
    private static void testS27b_SidewaysLeftFlickWhileDescendingWithGravity() throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        player.useRealChainPhysics = true;
        player.fpVel[1] = 25 << 16;
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        runTimedMotion(dev, 700, true, (t, out) -> {
            if (t < 300) { out[0] = 0f; out[1] = 0f; }
            else if (t < 335) { out[0] = -0.55f; out[1] = 0f; }
            else if (t < 380) { out[0] = -0.98f; out[1] = 0f; }
            else if (t < 415) { out[0] = 0f; out[1] = 0f; }
            else if (t < 450) { out[0] = +0.35f; out[1] = 0f; }
            else { out[0] = 0f; out[1] = 0f; }
        });

        float vx = car.lastDropVelXFp / 65536f;
        float vy = car.lastDropVelYFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (vx < -55f) && (vy <= 0.5f);
        record("S27b", "Sideways LEFT (-1,0) while descending (120Hz/30Hz-BT) -> vx<-55, vy<=0", ok, "P0-CRITICAL",
                String.format("dropped=%d launch=(%.1f,%.1f)m/s", car.droppedCount, vx, vy));
    }

    // S27c: Back-to-back double UP throws (car #1 UP -> car #2 UP-LEFT) -> no overshoot state leak!
    private static void testS27c_BackToBackDoubleUpThrowNoOvershootMemoryLeak() throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        player.useRealChainPhysics = true;
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);

        GameObj car1 = new GameObj();
        player.grabObjectImmediately(car1, true, 5);
        runTimedMotion(dev, 620, false, (t, out) -> {
            if (t < 220) { out[0] = 0f; out[1] = 0f; }
            else if (t < 290) { out[0] = 0f; out[1] = -0.96f; }
            else if (t < 325) { out[0] = 0f; out[1] = +0.32f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        float vy1 = car1.lastDropVelYFp / 65536f;

        // Immediately grab car #2 and flick UP-LEFT (-0.71, -0.71)!
        GameObj car2 = new GameObj();
        player.grabObjectImmediately(car2, true, 5);
        runTimedMotion(dev, 620, false, (t, out) -> {
            if (t < 220) { out[0] = 0f; out[1] = 0f; }
            else if (t < 290) { out[0] = -0.71f; out[1] = -0.71f; }
            else if (t < 325) { out[0] = +0.24f; out[1] = +0.24f; }
            else { out[0] = 0f; out[1] = 0f; }
        });
        float vx2 = car2.lastDropVelXFp / 65536f;
        float vy2 = car2.lastDropVelYFp / 65536f;

        boolean ok = (car1.droppedCount == 1) && (vy1 < -60f)
                && (car2.droppedCount == 1) && (vx2 < -40f) && (vy2 < -40f);
        record("S27c", "Back-to-back double UP -> UP-LEFT throws with overshoot (zero leak)", ok, "P1-HIGH",
                String.format("car1(drop=%d vy=%.1f) car2(drop=%d v=(%.1f,%.1f))",
                        car1.droppedCount, vy1, car2.droppedCount, vx2, vy2));
    }

    // S27d: Aim UP 300ms then change mind & slowly rotate (>45 deg) to DOWN -> disarms cleanly & stays locked!
    private static void testS27d_AimUpThenSlowlyRotateDownDisarmsAndStaysLocked() throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        player.useRealChainPhysics = true;
        sendAxes(dev, 0f, 0f, 0f, 0f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);

        // 0..250 center, 250..450 quick push UP (arms whip), 450..1250 calm 90 deg rotation (112 deg/s) -> release!
        runTimedMotion(dev, 1500, false, (t, out) -> {
            if (t < 250) { out[0] = 0f; out[1] = 0f; }
            else if (t < 450) { out[0] = 0f; out[1] = -0.92f; }
            else if (t < 1250) {
                double rad = Math.toRadians(-90.0 + ((t - 450) / 800.0) * 100.0); // slow 125 deg/s > 45 deg!
                out[0] = (float) (0.90 * Math.cos(rad));
                out[1] = (float) (0.90 * Math.sin(rad));
            } else {
                out[0] = 0f; out[1] = 0f;
            }
        });

        boolean ok = (player.grabbedObj == car) && (car.droppedCount == 0);
        record("S27d", "Aim UP then slowly rotate >45deg & relax disarms cleanly (stays locked)", ok, "P1-HIGH",
                String.format("stillLocked=%b dropped=%d", player.grabbedObj == car, car.droppedCount));
    }

    // S27e: Gamepad R2 UP throw still fires cleanly even if boostTouchSuppressPointerMask is set!
    private static void testS27e_GamepadR2ThrowWorksCleanlyWithNewBoostTouchMask() throws Exception {
        resetEnvironment();
        InputDevice dev = makeRitmixPad(7);
        player.useRealChainPhysics = true;
        sendAxes(dev, 0f, 0f, 0f, -0.95f);
        stepFrame(16);
        GameObj car = new GameObj();
        player.grabObjectImmediately(car, true, 5);
        for (int i = 0; i < 6; i++) stepFrame(16);

        // Simulate simultaneous finger-0 Boost badge tap suppression while pressing R2 on gamepad!
        setStaticOptional(PlatformBridge.class, "boostTouchSuppressPointerMask", Integer.valueOf(1));
        sendKey(dev, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_R2, 0);
        stepFrame(16);
        sendKey(dev, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_R2, 0);
        stepFrame(16);

        float vy = car.lastDropVelYFp / 65536f;
        boolean ok = (car.droppedCount == 1) && (vy < -60f);
        record("S27e", "Gamepad R2 UP throw works cleanly even during boost-badge touch mask", ok, "P1-HIGH",
                String.format("dropped=%d launchVy=%.1fm/s", car.droppedCount, vy));
    }

    // S27f: ExtraLife declined -> GameOverScreen: cursor active, no flight split-brain!
    private static void testS27f_ExtraLifeDeclinedToGameOverCursorWorksNoSplitBrain() throws Exception {
        resetEnvironment();
        InputDevice pad = makeRitmixPad(7);
        sendAxes(pad, 0f, 0f, 0f, 0f);
        stepFrame(16);

        // Death + ExtraLife visible -> decline -> popExtraLifeDialog -> GameOverScreen
        GameScreen.game.gameState = 3;
        GameScreen.game.gameSubState = 0;
        GameScreen.pushExtraLifeDialog();
        stepFrame(16);

        GameScreen.popExtraLifeDialog();
        GameScreen.game.gameSubState = 1;
        GameScreen.currentDialog = GameScreen.cellGameOver;
        sendAxes(pad, 0.8f, 0f, 0.8f, 0f);
        stepFrame(16);

        boolean inFlt = PlatformBridge.isInActiveFlight();
        boolean ovr = RebornGamepad.isFlightOverrideActive();
        boolean curVis = ((Boolean) getStatic(RebornGamepad.class, "cursorVisible")).booleanValue();
        boolean ok = !inFlt && !ovr && curVis;
        record("S27f", "ExtraLife declined -> GameOverScreen keeps cursor active, no split-brain", ok, "P1-HIGH",
                String.format("inFlight=%b flightOverride=%b cursorVisible=%b", inFlt, ovr, curVis));
    }

    // =========================================================================
    // PHASE v4: 3-SAVE-SLOT ARCHITECTURE + SAVE SLOTS UI + GAMEPAD CURSOR SUITE (S28a .. S28f)
    // =========================================================================

    // S28a: 3-Slot file routing (Slot 1 root, Slot 2 slot2_*, Slot 3 slot3_*), cross-slot isolation, prefs preserved, empty slot not dirtied!
    private static void testS28a_ThreeSaveSlotsFileRoutingAndCrossSlotIsolation() throws Exception {
        resetEnvironment();
        GameScreen.game.gameState = 0; // Main Menu / Save Slots screen!
        boolean namesOk = "options.bin".equals(PlatformBridge.getSlotFileName(0, "options.bin"))
                && "slot2_options.bin".equals(PlatformBridge.getSlotFileName(1, "options.bin"))
                && "slot3_options.bin".equals(PlatformBridge.getSlotFileName(2, "options.bin"));

        // Populate Slot 1 (active=0)
        FrontEnd.sound = false;
        FrontEnd.gameMusic = false;
        FrontEnd.vibration = false;
        FrontEnd.dpad_enabled = true;
        FrontEnd.totalCrystals = 7777;
        FrontEnd.bestScore = 12345;
        ScreenUpgrades.shipUnlocked = new boolean[]{true, true, false, false, false, false};
        ScreenUpgrades.weaponUnlocked = new boolean[]{true, true, false, false, false, false};
        ScreenUpgrades.ship = 1;
        ShipBridge.restoreShipAmmoArray(new int[]{3, 4, 0, 0, 0, 0});
        MissionManager.get().completedMask = 0x15;
        setStatic(PlatformBridge.class, "optionsLoadedOnce", Boolean.TRUE);
        setStatic(CampaignManager.class, "loadedOnce", Boolean.TRUE);
        setStatic(CampaignManager.class, "chapter", Integer.valueOf(1));
        setStaticOptional(CampaignManager.class, "stageIndex", Integer.valueOf(5));
        setStatic(CampaignManager.class, "migrationApplied", Boolean.TRUE);

        // Switch Slot 1 -> Slot 2 (flushes Slot 1 automatically, loads empty Slot 2!)
        CampaignBridge.switchActiveSaveSlot(1);
        boolean slot2Fresh = (PlatformBridge.getActiveSaveSlot() == 1)
                && (FrontEnd.totalCrystals == 0) && (FrontEnd.bestScore == 0)
                && (ScreenUpgrades.ship == 0) && (CampaignManager.getStageIndex() == 0)
                && (!FrontEnd.sound && !FrontEnd.gameMusic && !FrontEnd.vibration && FrontEnd.dpad_enabled);

        // Populate Slot 2
        FrontEnd.totalCrystals = 33333;
        FrontEnd.bestScore = 99999;
        ScreenUpgrades.shipUnlocked = new boolean[]{true, true, true, true, true, false};
        ScreenUpgrades.weaponUnlocked = new boolean[]{true, true, true, true, true, false};
        ScreenUpgrades.ship = 4;
        ShipBridge.restoreShipAmmoArray(new int[]{1, 2, 3, 4, 5, 0});
        MissionManager.get().completedMask = 0x2A;
        setStatic(CampaignManager.class, "chapter", Integer.valueOf(4));
        setStaticOptional(CampaignManager.class, "stageIndex", Integer.valueOf(16));

        // Switch Slot 2 -> Slot 3 (flushes Slot 2, leaves Slot 3 EMPTY!)
        CampaignBridge.switchActiveSaveSlot(2);
        boolean slot3EmptyOnDisk = !(new File(tempDir, "slot3_options.bin").exists())
                && !(new File(tempDir, "slot3_reborn_campaign.bin").exists());

        // Peek all 3 slots from disk!
        int[] o1 = new int[4], o2 = new int[4], o3 = new int[4];
        int[] c1 = new int[4], c2 = new int[4], c3 = new int[4];
        boolean p1 = PlatformBridge.peekSlotOptionsSummary(0, o1) && CampaignManager.peekSlotCampaignSummary(0, c1);
        boolean p2 = PlatformBridge.peekSlotOptionsSummary(1, o2) && CampaignManager.peekSlotCampaignSummary(1, c2);
        boolean p3Empty = !PlatformBridge.peekSlotOptionsSummary(2, o3) && !CampaignManager.peekSlotCampaignSummary(2, c3);

        // Switch Slot 3 -> Slot 1 -> verify Slot 1 fully restored AND Slot 3 STILL empty on disk!
        CampaignBridge.switchActiveSaveSlot(0);
        int[] ammo1 = ShipBridge.getShipAmmoArrayCopy();
        boolean s1Restored = (FrontEnd.totalCrystals == 7777) && (FrontEnd.bestScore == 12345)
                && (ScreenUpgrades.ship == 1) && (CampaignManager.getStageIndex() == 5)
                && (MissionManager.get().completedMask == 0x15)
                && ammo1[0] == 3 && ammo1[1] == 4 && ammo1[4] == 0
                && !(new File(tempDir, "slot3_options.bin").exists());

        // Switch Slot 1 -> Slot 2 -> verify Slot 2 fully restored!
        CampaignBridge.switchActiveSaveSlot(1);
        int[] ammo2 = ShipBridge.getShipAmmoArrayCopy();
        boolean s2Restored = (FrontEnd.totalCrystals == 33333) && (FrontEnd.bestScore == 99999)
                && (ScreenUpgrades.ship == 4) && (CampaignManager.getStageIndex() == 16)
                && (MissionManager.get().completedMask == 0x2A)
                && ammo2[0] == 1 && ammo2[4] == 5;

        boolean ok = namesOk && slot2Fresh && slot3EmptyOnDisk && p1 && p2 && p3Empty
                && o1[1] == 7777 && o1[2] == 2 && c1[2] == 5
                && o2[1] == 33333 && o2[2] == 5 && c2[2] == 16
                && s1Restored && s2Restored;
        record("S28a", "3-Slot routing, cross-slot isolation, prefs preserved & empty Slot 3 undirtied", ok, "P0-CRITICAL",
                String.format("names=%b s2Fresh=%b s3EmptyDisk=%b peek(1=%b,2=%b,3e=%b) rest(1=%b,2=%b) cr=%d stg=%d",
                        namesOk, slot2Fresh, slot3EmptyOnDisk, p1, p2, p3Empty, s1Restored, s2Restored,
                        FrontEnd.totalCrystals, CampaignManager.getStageIndex()));
    }

    // S28b: Cold-boot resumes active Slot 2 via reborn_active_slot.dat + corrupt slot2 primary recovers from slot2 .bak without hurting Slot 1!
    private static void testS28b_ColdBootActiveSlotResumeAndPerSlotBakRecovery() throws Exception {
        resetEnvironment();
        // Save Slot 1 progress first
        FrontEnd.totalCrystals = 1111;
        setStatic(PlatformBridge.class, "optionsLoadedOnce", Boolean.TRUE);
        setStatic(CampaignManager.class, "loadedOnce", Boolean.TRUE);
        setStatic(CampaignManager.class, "migrationApplied", Boolean.TRUE);
        PlatformBridge.saveOptionsAtomic();
        CampaignManager.save();

        // Switch to Slot 2 & save twice (so .bak exists!)
        CampaignBridge.switchActiveSaveSlot(1);
        FrontEnd.totalCrystals = 42000;
        ScreenUpgrades.shipUnlocked = new boolean[]{true, true, true, true, false, false};
        ScreenUpgrades.ship = 3;
        setStatic(CampaignManager.class, "chapter", Integer.valueOf(3));
        setStaticOptional(CampaignManager.class, "stageIndex", Integer.valueOf(12));
        PlatformBridge.saveOptionsAtomic();
        PlatformBridge.saveOptionsAtomic();
        CampaignManager.save();
        CampaignManager.save();

        // Simulate COLD BOOT #1 (wipe all static RAM state!)
        setStaticOptional(PlatformBridge.class, "activeSaveSlot", Integer.valueOf(0));
        setStaticOptional(PlatformBridge.class, "activeSlotLoadedOnce", Boolean.FALSE);
        setStaticOptional(PlatformBridge.class, "activeSlotLoadedDir", null);
        setStaticOptional(PlatformBridge.class, "hasGlobalPrefs", Boolean.FALSE);
        setStaticOptional(PlatformBridge.class, "globalPrefBits", Integer.valueOf(0));
        setStatic(PlatformBridge.class, "optionsLoadedOnce", Boolean.FALSE);
        setStatic(CampaignManager.class, "loadedOnce", Boolean.FALSE);
        setStatic(CampaignManager.class, "chapter", Integer.valueOf(0));
        setStaticOptional(CampaignManager.class, "stageIndex", Integer.valueOf(0));
        ShipBridge.onResetData();
        GameApp.loadOptions();
        CampaignBridge.onAutoLoad();

        boolean boot1Ok = (PlatformBridge.getActiveSaveSlot() == 1)
                && (FrontEnd.totalCrystals == 42000) && (ScreenUpgrades.ship == 3)
                && (CampaignManager.getStageIndex() == 12);

        // Corrupt Slot 2 primary files -> simulate COLD BOOT #2 -> recover from slot2_*.bak!
        writeRaw(new File(tempDir, "slot2_options.bin"), new byte[10]);
        writeRaw(new File(tempDir, "slot2_reborn_campaign.bin"), new byte[10]);
        setStaticOptional(PlatformBridge.class, "activeSaveSlot", Integer.valueOf(0));
        setStaticOptional(PlatformBridge.class, "activeSlotLoadedOnce", Boolean.FALSE);
        setStaticOptional(PlatformBridge.class, "activeSlotLoadedDir", null);
        setStaticOptional(PlatformBridge.class, "hasGlobalPrefs", Boolean.FALSE);
        setStaticOptional(PlatformBridge.class, "globalPrefBits", Integer.valueOf(0));
        setStatic(PlatformBridge.class, "optionsLoadedOnce", Boolean.FALSE);
        setStatic(CampaignManager.class, "loadedOnce", Boolean.FALSE);
        setStatic(CampaignManager.class, "chapter", Integer.valueOf(0));
        setStaticOptional(CampaignManager.class, "stageIndex", Integer.valueOf(0));
        GameApp.loadOptions();
        CampaignBridge.onAutoLoad();

        int[] s1Peek = new int[4];
        boolean s1Intact = PlatformBridge.peekSlotOptionsSummary(0, s1Peek) && s1Peek[1] == 1111;
        boolean boot2Ok = (PlatformBridge.getActiveSaveSlot() == 1)
                && (FrontEnd.totalCrystals == 42000) && (ScreenUpgrades.ship == 3)
                && (CampaignManager.getStageIndex() == 12) && s1Intact;

        boolean ok = boot1Ok && boot2Ok;
        record("S28b", "Cold-boot resumes active Slot 2 + per-slot .bak recovery preserves Slot 1", ok, "P0-CRITICAL",
                String.format("boot1=%b boot2=%b activeSlot=%d cr=%d stg=%d s1Intact=%b",
                        boot1Ok, boot2Ok, PlatformBridge.getActiveSaveSlot(), FrontEnd.totalCrystals,
                        CampaignManager.getStageIndex(), s1Intact));
    }

    // S28c: Non-active Slot 3 wipe leaves active Slot 2 & Slot 1 untouched; Options RESET SLOT 2 only resets Slot 2; gamepad cal survives!
    private static void testS28c_NonActiveWipeAndOptionsResetSlotScopeIsolation() throws Exception {
        resetEnvironment();
        // Save gamepad calibration first!
        InputDevice pad = makeRitmixPad(7);
        GameScreen.currentDialog = GameScreen.menuPause;
        sendAxes(pad, -0.25f, +0.12f, 0f, 0f);
        stepFrame(16);
        sendKey(pad, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_THUMBL, 0);
        sendKey(pad, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_THUMBL, 0);
        stepFrame(16);
        boolean calBefore = !((SharedPreferences.InMemoryPrefs) SharedPreferences.getStore("reborn_gamepad_cal")).data.isEmpty();

        // Populate Slot 1 (8000 CR, stg 4), Slot 2 (25000 CR, stg 11), Slot 3 (50000 CR, stg 20)
        setStatic(PlatformBridge.class, "optionsLoadedOnce", Boolean.TRUE);
        setStatic(CampaignManager.class, "loadedOnce", Boolean.TRUE);
        setStatic(CampaignManager.class, "migrationApplied", Boolean.TRUE);
        FrontEnd.totalCrystals = 8000;
        setStatic(CampaignManager.class, "chapter", Integer.valueOf(1));
        setStaticOptional(CampaignManager.class, "stageIndex", Integer.valueOf(4));
        CampaignBridge.switchActiveSaveSlot(1);
        FrontEnd.totalCrystals = 25000;
        setStatic(CampaignManager.class, "chapter", Integer.valueOf(3));
        setStaticOptional(CampaignManager.class, "stageIndex", Integer.valueOf(11));
        CampaignBridge.switchActiveSaveSlot(2);
        FrontEnd.totalCrystals = 50000;
        setStatic(CampaignManager.class, "chapter", Integer.valueOf(5));
        setStaticOptional(CampaignManager.class, "stageIndex", Integer.valueOf(20));
        // Switch back to Slot 2 active
        CampaignBridge.switchActiveSaveSlot(1);

        // 1) Wipe NON-ACTIVE Slot 3 while Slot 2 is active
        CampaignBridge.wipeSaveSlotConfirmed(2);
        int[] o3 = new int[4], c3 = new int[4];
        boolean s3Wiped = !PlatformBridge.peekSlotOptionsSummary(2, o3) && !CampaignManager.peekSlotCampaignSummary(2, c3);
        boolean s2UnchangedAfterS3Wipe = (PlatformBridge.getActiveSaveSlot() == 1)
                && (FrontEnd.totalCrystals == 25000) && (CampaignManager.getStageIndex() == 11);

        // 2) Trigger OptionsScreen RESET PROGRESS -> ConfirmScreen ("RESET SLOT 2") -> YES
        GameScreen.game.gameState = 0;
        GameScreen.currentDialog = null;
        OptionsScreen opt = new OptionsScreen();
        CampaignBridge.handleOptionsControl(opt, OptionsScreen.ctrlResetAll);
        ConfirmScreen dlg = (ConfirmScreen) FrontEnd.currentDialog;
        boolean dlgTitleOk = (dlg != null) && "RESET SLOT 2".equals(dlg.title);
        if (dlg != null) {
            CampaignBridge.handleOptionsControl(opt, dlg.ctrlYes);
        }
        boolean s2ResetOk = (FrontEnd.totalCrystals == 0) && (CampaignManager.getStageIndex() == 0)
                && (FrontEnd.currentDialog == null);
        int[] o1 = new int[4], c1 = new int[4];
        boolean s1StillIntact = PlatformBridge.peekSlotOptionsSummary(0, o1) && o1[1] == 8000
                && CampaignManager.peekSlotCampaignSummary(0, c1) && c1[2] == 4;
        boolean calAfter = !((SharedPreferences.InMemoryPrefs) SharedPreferences.getStore("reborn_gamepad_cal")).data.isEmpty();

        boolean ok = calBefore && s3Wiped && s2UnchangedAfterS3Wipe && dlgTitleOk && s2ResetOk && s1StillIntact && calAfter;
        record("S28c", "Non-active Slot 3 wipe & Options RESET SLOT 2 isolate Slot 1 + preserve cal", ok, "P0-CRITICAL",
                String.format("s3Wiped=%b s2Kept=%b title=%s s2Reset=%b s1Intact=%b cal=%b->%b",
                        s3Wiped, s2UnchangedAfterS3Wipe, dlg != null ? dlg.title : "null",
                        s2ResetOk, s1StillIntact, calBefore, calAfter));
    }

    // S28d: SaveSlotsScreen & SAVE SLOT main button geometry + zero overlap on 714x320 (Pixel 10 Pro notch) & 480x320!
    private static void testS28d_SaveSlotsScreenLayoutHitboxesOn714And480NoOverlap() throws Exception {
        resetEnvironment();
        // Main Menu SAVE SLOT button sizing
        GuiControl mainBtn = new GuiControl(true, "controlHiScores");
        CampaignBridge.installSaveSlotsMainButton(mainBtn);
        boolean mainBtnOk = !mainBtn.hidden && mainBtn.enabled && !mainBtn.greyed
                && mainBtn.clipRect.w >= 132 && mainBtn.clipRect.w <= 176
                && mainBtn.clipRect.h >= 30 && mainBtn.clipRect.h <= 34;

        // Open real CampaignBridge$SaveSlotsScreen via openSaveSlotsScreen()
        CampaignBridge.openSaveSlotsScreen();
        ScreenLayout slotsScreen = FrontEnd.currentContainer;
        Field fSel = slotsScreen.getClass().getDeclaredField("ctrlSelectSlot");
        Field fWipe = slotsScreen.getClass().getDeclaredField("ctrlWipeSlot");
        fSel.setAccessible(true);
        fWipe.setAccessible(true);
        GuiControl[] sel = (GuiControl[]) fSel.get(slotsScreen);
        GuiControl[] wipe = (GuiControl[]) fWipe.get(slotsScreen);

        boolean geo714 = verifySlotsGeometry(slotsScreen, sel, wipe, 714, 320, 28, 12, 0, 284);
        boolean geo480 = verifySlotsGeometry(slotsScreen, sel, wipe, 480, 320, 0, 0, 0, 284);

        boolean ok = mainBtnOk && geo714 && geo480;
        record("S28d", "SaveSlotsScreen 6 hitboxes & SAVE SLOT main btn valid w/ 0 overlap (714 & 480)", ok, "P1-HIGH",
                String.format("mainBtn=%dx%d(ok=%b) geo714=%b geo480=%b",
                        mainBtn.clipRect.w, mainBtn.clipRect.h, mainBtnOk, geo714, geo480));
    }

    private static boolean verifySlotsGeometry(ScreenLayout scr, GuiControl[] sel, GuiControl[] wipe,
            int dw, int dh, int sL, int sR, int sT, int row0H) {
        BaseScreen.displayWidth = dw;
        BaseScreen.displayHeight = dh;
        RebornDisplayAudio.safeLeft = sL;
        RebornDisplayAudio.safeRight = sR;
        RebornDisplayAudio.safeTop = sT;
        scr.clipRect.x0 = 0;
        scr.clipRect.y0 = 0;
        scr.clipRect.w = (short) dw;
        scr.clipRect.h = (short) row0H;
        scr.layout();
        int prevBottom = 0;
        for (int i = 0; i < 3; i++) {
            GuiControl c = sel[i];
            GuiControl w = wipe[i];
            if (c == null || w == null || c.hidden || w.hidden) return false;
            if (c.parentLayout != scr || w.parentLayout != scr) return false;
            if (c.clipRect.w < 180 || c.clipRect.h < 48) return false;
            if (w.clipRect.w < 56 || w.clipRect.h < 30) return false;
            // Inside safe horizontal area & above Back button row
            if (c.clipRect.x0 < sL || (w.clipRect.x0 + w.clipRect.w) > (dw - sR)) return false;
            if (c.clipRect.y0 < prevBottom || (c.clipRect.y0 + c.clipRect.h) > row0H) return false;
            if (w.clipRect.y0 < prevBottom || (w.clipRect.y0 + w.clipRect.h) > row0H) return false;
            // Zero horizontal overlap between Card and Wipe button
            if (c.clipRect.x0 + c.clipRect.w >= w.clipRect.x0) return false;
            prevBottom = Math.max(c.clipRect.y0 + c.clipRect.h, w.clipRect.y0 + w.clipRect.h);
        }
        return true;
    }

    // S28e: Full Virtual Gamepad Cursor (A + R2 clicks) + B Back on SaveSlotsScreen & ConfirmScreen("WIPE SLOT N")!
    private static void testS28e_SaveSlotsScreenGamepadCursorAR2AndBBackEndToEnd() throws Exception {
        resetEnvironment();
        InputDevice pad = makeRitmixPad(7);
        // Seed Slot 1 with real data so Slot 1 WIPE button is enabled!
        FrontEnd.totalCrystals = 15000;
        setStatic(PlatformBridge.class, "optionsLoadedOnce", Boolean.TRUE);
        setStatic(CampaignManager.class, "loadedOnce", Boolean.TRUE);
        setStatic(CampaignManager.class, "chapter", Integer.valueOf(2));
        setStaticOptional(CampaignManager.class, "stageIndex", Integer.valueOf(7));
        setStatic(CampaignManager.class, "migrationApplied", Boolean.TRUE);
        PlatformBridge.saveOptionsAtomic();
        CampaignManager.save();

        // Enter SaveSlotsScreen (non-flight!)
        GameScreen.game.gameState = 0;
        ScreenStack.ctrlRightSoftKey.hidden = false;
        ScreenStack.ctrlRightSoftKey.executeCount = 0;
        CampaignBridge.openSaveSlotsScreen();
        ScreenLayout slotsScreen = FrontEnd.currentContainer;
        slotsScreen.clipRect.x0 = 0; slotsScreen.clipRect.y0 = 0;
        slotsScreen.clipRect.w = 714; slotsScreen.clipRect.h = 284;
        slotsScreen.layout();

        Field fSel = slotsScreen.getClass().getDeclaredField("ctrlSelectSlot");
        Field fWipe = slotsScreen.getClass().getDeclaredField("ctrlWipeSlot");
        Field fHas = slotsScreen.getClass().getDeclaredField("slotHasData");
        fSel.setAccessible(true); fWipe.setAccessible(true); fHas.setAccessible(true);
        GuiControl[] sel = (GuiControl[]) fSel.get(slotsScreen);
        GuiControl[] wipe = (GuiControl[]) fWipe.get(slotsScreen);
        boolean[] hasData = (boolean[]) fHas.get(slotsScreen);

        sendAxes(pad, 0f, 0f, 0f, 0f);
        stepUiFrame(slotsScreen, 16);
        boolean notInFlight = !PlatformBridge.isInActiveFlight() && !RebornGamepad.isFlightOverrideActive();

        // 1) Click Slot 2 Card via Virtual Cursor + A!
        clickControlWithGamepadCursor(pad, slotsScreen, sel[1], KeyEvent.KEYCODE_BUTTON_A);
        boolean switchedToSlot2 = (PlatformBridge.getActiveSaveSlot() == 1);

        // 2) Click Slot 1 WIPE button via Virtual Cursor + R2!
        clickControlWithGamepadCursor(pad, slotsScreen, wipe[0], KeyEvent.KEYCODE_BUTTON_R2);
        ConfirmScreen wipeDlg = (ConfirmScreen) FrontEnd.currentDialog;
        boolean dialogOpened = (wipeDlg != null) && "WIPE SLOT 1".equals(wipeDlg.title);

        // 3) Press Gamepad B on ConfirmScreen -> MUST cancel dialog without wiping Slot 1!
        sendKey(pad, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B, 0);
        sendKey(pad, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_B, 0);
        stepUiFrame(slotsScreen, 16);
        int[] peekAfterCancel = new int[4];
        boolean cancelSafe = (FrontEnd.currentDialog == null)
                && PlatformBridge.peekSlotOptionsSummary(0, peekAfterCancel) && peekAfterCancel[1] == 15000;

        // 4) Open Slot 1 WIPE again via A, then click YES on ConfirmScreen via Virtual Cursor + A!
        clickControlWithGamepadCursor(pad, slotsScreen, wipe[0], KeyEvent.KEYCODE_BUTTON_A);
        ConfirmScreen wipeDlg2 = (ConfirmScreen) FrontEnd.currentDialog;
        if (wipeDlg2 != null) {
            clickControlWithGamepadCursor(pad, wipeDlg2, wipeDlg2.ctrlYes, KeyEvent.KEYCODE_BUTTON_A);
        }
        int[] peekAfterWipe = new int[4];
        boolean wipedClean = (FrontEnd.currentDialog == null)
                && !hasData[0] && wipe[0].greyed && !wipe[0].enabled
                && !PlatformBridge.peekSlotOptionsSummary(0, peekAfterWipe)
                && (PlatformBridge.getActiveSaveSlot() == 1);

        // 5) Press Gamepad B on SaveSlotsScreen -> MUST execute ScreenStack.ctrlRightSoftKey (Back to Main Menu)!
        sendKey(pad, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B, 0);
        sendKey(pad, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_B, 0);
        stepUiFrame(slotsScreen, 16);
        boolean backWorked = (ScreenStack.ctrlRightSoftKey.executeCount == 1);

        boolean ok = notInFlight && switchedToSlot2 && dialogOpened && cancelSafe && wipedClean && backWorked;
        record("S28e", "SaveSlotsScreen gamepad cursor (A/R2) + ConfirmScreen + B back E2E", ok, "P0-CRITICAL",
                String.format("nonFlt=%b sw2=%b dlg=%b cancelB=%b wiped=%b backB=%b",
                        notInFlight, switchedToSlot2, dialogOpened, cancelSafe, wipedClean, backWorked));
    }

    private static void stepUiFrame(ScreenLayout activeScreen, int dtMs) {
        Host.lastFrameTime = dtMs;
        Host.fp_deltatime = dtMs * 66;
        fgolCanvas.beginInputProcessing();
        PlatformBridge.syncSafeLayoutIfNeeded();
        if (FrontEnd.currentDialog != null) {
            FrontEnd.currentDialog.process();
        } else if (activeScreen != null) {
            activeScreen.process();
        }
        fgolCanvas.endInputProcessing();
    }

    private static void clickControlWithGamepadCursor(InputDevice pad, ScreenLayout screen, GuiControl target, int keyCode) throws Exception {
        float cx = target.clipRect.x0 + target.clipRect.w * 0.5f;
        float cy = target.clipRect.y0 + target.clipRect.h * 0.5f;
        setStatic(RebornGamepad.class, "cursorX", Float.valueOf(cx));
        setStatic(RebornGamepad.class, "cursorY", Float.valueOf(cy));
        setStatic(RebornGamepad.class, "cursorVisible", Boolean.TRUE);
        stepUiFrame(screen, 16);
        sendKey(pad, KeyEvent.ACTION_DOWN, keyCode, 0);
        stepUiFrame(screen, 16); // RebornGamepad calls pointerPressed -> liveInputState |= 256
        sendKey(pad, KeyEvent.ACTION_UP, keyCode, 0);
        stepUiFrame(screen, 16); // keysDown latched + RebornGamepad calls pointerReleased -> liveInputState &= ~256
        stepUiFrame(screen, 16); // keysReleased(256) latched -> GuiControl.execute() fires!
    }

    // S28f: Corrupt / truncated / out-of-range reborn_active_slot.dat safely falls back to Slot 1 (0)!
    private static void testS28f_CorruptActiveSlotDatFallbackToSlot1() throws Exception {
        resetEnvironment();
        File slotFile = new File(tempDir, "reborn_active_slot.dat");

        // 1) 0-byte file
        writeRaw(slotFile, new byte[0]);
        setStaticOptional(PlatformBridge.class, "activeSlotLoadedOnce", Boolean.FALSE);
        int sZero = PlatformBridge.getActiveSaveSlot();

        // 2) Bad magic + slot 2
        writeRaw(slotFile, new byte[]{0, 0, 0, 0, 0, 0, 0, 2});
        setStaticOptional(PlatformBridge.class, "activeSlotLoadedOnce", Boolean.FALSE);
        int sBadMagic = PlatformBridge.getActiveSaveSlot();

        // 3) Good magic + out-of-range slot 99
        writeRaw(slotFile, new byte[]{82, 66, 83, 76, 0, 0, 0, 99});
        setStaticOptional(PlatformBridge.class, "activeSlotLoadedOnce", Boolean.FALSE);
        int sOor = PlatformBridge.getActiveSaveSlot();

        // 4) Good magic + valid slot 2 (index 2 = Slot 3)
        writeRaw(slotFile, new byte[]{82, 66, 83, 76, 0, 0, 0, 2});
        setStaticOptional(PlatformBridge.class, "activeSlotLoadedOnce", Boolean.FALSE);
        int sValid = PlatformBridge.getActiveSaveSlot();

        boolean ok = (sZero == 0) && (sBadMagic == 0) && (sOor == 0) && (sValid == 2);
        record("S28f", "Corrupt/0B/OOR reborn_active_slot.dat safely falls back to Slot 1", ok, "P1-HIGH",
                String.format("zero=%d badMagic=%d oor=%d valid=%d", sZero, sBadMagic, sOor, sValid));
    }

    // =========================================================================
    // PHASE v4 FINAL FIX VERIFICATION (P1-V4-01, P1-V4-02, P2-GFX-V4-01): S29a .. S29d
    // =========================================================================

    private static void writeSavedMidRun(int slotIdx) throws Exception {
        File f = new File(tempDir, PlatformBridge.getSlotFileName(slotIdx, "savegame.bin"));
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);
        dos.writeInt(4);
        dos.writeInt(1); // continueGame = true
        dos.flush();
        writeRaw(f, baos.toByteArray());
    }

    // S29a (P1-V4-01): Slot-switch into saved mid-run pops CONTINUE RUN; B-cancel, NO cleanup, YES launch, & onMapOpen guard all work via gamepad!
    private static void testS29a_ContinueRunPromptGamepadCursorYesNoAndBAndMapGuard() throws Exception {
        resetEnvironment();
        GameScreen.game.gameState = 0;
        InputDevice pad = makeRitmixPad(7);
        // Seed Slot 2 with progress + saved mid-run!
        setStatic(PlatformBridge.class, "optionsLoadedOnce", Boolean.TRUE);
        setStatic(CampaignManager.class, "loadedOnce", Boolean.TRUE);
        setStatic(CampaignManager.class, "migrationApplied", Boolean.TRUE);
        FrontEnd.totalCrystals = 3000;
        PlatformBridge.saveOptionsAtomic();
        CampaignBridge.switchActiveSaveSlot(1);
        FrontEnd.totalCrystals = 9000;
        PlatformBridge.saveOptionsAtomic();
        writeSavedMidRun(1);
        CampaignBridge.switchActiveSaveSlot(0);

        // Open SaveSlotsScreen
        CampaignBridge.openSaveSlotsScreen();
        ScreenLayout slotsScreen = FrontEnd.currentContainer;
        slotsScreen.clipRect.x0 = 0; slotsScreen.clipRect.y0 = 0;
        slotsScreen.clipRect.w = 714; slotsScreen.clipRect.h = 284;
        slotsScreen.layout();
        Field fSel = slotsScreen.getClass().getDeclaredField("ctrlSelectSlot");
        fSel.setAccessible(true);
        GuiControl[] sel = (GuiControl[]) fSel.get(slotsScreen);
        sendAxes(pad, 0f, 0f, 0f, 0f);
        stepUiFrame(slotsScreen, 16);

        // 1) Click Slot 2 via gamepad A -> CONTINUE RUN dialog MUST pop up!
        clickControlWithGamepadCursor(pad, slotsScreen, sel[1], KeyEvent.KEYCODE_BUTTON_A);
        ConfirmScreen contDlg1 = (ConfirmScreen) FrontEnd.currentDialog;
        boolean dlg1Opened = (contDlg1 != null) && "CONTINUE RUN".equals(contDlg1.title) && GameApp.continueGameAvailable;

        // 2) Dismiss with Gamepad B -> SaveSlotsScreen.process() MUST clear continueGameAvailable!
        sendKey(pad, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B, 0);
        sendKey(pad, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_B, 0);
        stepUiFrame(slotsScreen, 16);
        stepUiFrame(slotsScreen, 16);
        boolean bDismissCleared = (FrontEnd.currentDialog == null) && !GameApp.continueGameAvailable;

        // 3) Switch Slot 1 -> Slot 2 again -> click NO via virtual cursor A -> clears flag AND deletes slot2_savegame.bin!
        clickControlWithGamepadCursor(pad, slotsScreen, sel[0], KeyEvent.KEYCODE_BUTTON_A);
        clickControlWithGamepadCursor(pad, slotsScreen, sel[1], KeyEvent.KEYCODE_BUTTON_A);
        ConfirmScreen contDlg2 = (ConfirmScreen) FrontEnd.currentDialog;
        if (contDlg2 != null) {
            clickControlWithGamepadCursor(pad, contDlg2, contDlg2.ctrlNo, KeyEvent.KEYCODE_BUTTON_A);
        }
        File slot2SaveGame = new File(tempDir, "slot2_savegame.bin");
        boolean noCleanedUp = (FrontEnd.currentDialog == null) && !GameApp.continueGameAvailable && !slot2SaveGame.exists();

        // 4) Re-create slot2_savegame.bin -> switch Slot 1 -> Slot 2 -> click YES via cursor A -> choosenControls=false & doLoadingScreen called!
        writeSavedMidRun(1);
        FrontEnd.choosenControls = true;
        frontEnd.doLoadingScreenCount = 0;
        clickControlWithGamepadCursor(pad, slotsScreen, sel[0], KeyEvent.KEYCODE_BUTTON_A);
        clickControlWithGamepadCursor(pad, slotsScreen, sel[1], KeyEvent.KEYCODE_BUTTON_A);
        ConfirmScreen contDlg3 = (ConfirmScreen) FrontEnd.currentDialog;
        if (contDlg3 != null) {
            clickControlWithGamepadCursor(pad, contDlg3, contDlg3.ctrlYes, KeyEvent.KEYCODE_BUTTON_A);
        }
        boolean yesLaunchedCleanly = (FrontEnd.currentDialog == null) && !FrontEnd.choosenControls && (frontEnd.doLoadingScreenCount == 1);

        // 5) CampaignBridge.onMapOpen() MUST always clear stale continueGameAvailable!
        GameApp.continueGameAvailable = true;
        CampaignBridge.onMapOpen();
        boolean mapGuardCleared = !GameApp.continueGameAvailable;

        boolean ok = dlg1Opened && bDismissCleared && noCleanedUp && yesLaunchedCleanly && mapGuardCleared;
        record("S29a", "P1-V4-01 CONTINUE RUN cursor(YES/NO)/B-cancel + onMapOpen hijack guard", ok, "P1-HIGH",
                String.format("dlg1=%b bClear=%b noClean=%b yesLaunch=%b mapGuard=%b",
                        dlg1Opened, bDismissCleared, noCleanedUp, yesLaunchedCleanly, mapGuardCleared));
    }

    // S29b (P1-V4-02): Wipe Slot 1 -> Slot 2 -> Slot 1 stays EMPTY; empty autoSave & audio toggles write 0 slot files YET survive cold boot!
    private static void testS29b_EmptySlotNoDirtyAcrossWipeSwitchMinimizeAndGlobalPrefsColdBoot() throws Exception {
        resetEnvironment();
        GameScreen.game.gameState = 0;
        // Populate Slot 1 then wipe it clean
        setStatic(PlatformBridge.class, "optionsLoadedOnce", Boolean.TRUE);
        setStatic(CampaignManager.class, "loadedOnce", Boolean.TRUE);
        setStatic(CampaignManager.class, "migrationApplied", Boolean.TRUE);
        FrontEnd.totalCrystals = 5000;
        PlatformBridge.saveOptionsAtomic();
        CampaignManager.save();
        CampaignBridge.wipeSaveSlotConfirmed(0);

        // Path A: Switch Slot 1 -> Slot 2 -> Slot 1 -> Slot 1 MUST remain completely empty on disk!
        CampaignBridge.switchActiveSaveSlot(1);
        CampaignBridge.switchActiveSaveSlot(0);
        boolean pathAEmpty = !(new File(tempDir, "options.bin").exists())
                && !(new File(tempDir, "reborn_campaign.bin").exists());

        // Path B: Switch to empty Slot 2, toggle sound=false & dpad=true, run passive autoSave -> 0 slot2_* files written!
        CampaignBridge.switchActiveSaveSlot(1);
        FrontEnd.sound = false;
        FrontEnd.dpad_enabled = true;
        PlatformBridge.saveOptionsAtomic();
        CampaignBridge.onAutoSave();
        boolean pathBEmpty = !(new File(tempDir, "slot2_options.bin").exists())
                && !(new File(tempDir, "slot2_reborn_campaign.bin").exists());

        // Cold boot into empty Slot 2 -> MUST resume Slot 2, stay empty, AND preserve sound=false & dpad=true via 12B reborn_active_slot.dat!
        setStaticOptional(PlatformBridge.class, "activeSaveSlot", Integer.valueOf(0));
        setStaticOptional(PlatformBridge.class, "activeSlotLoadedOnce", Boolean.FALSE);
        setStaticOptional(PlatformBridge.class, "activeSlotLoadedDir", null);
        setStaticOptional(PlatformBridge.class, "hasGlobalPrefs", Boolean.FALSE);
        setStaticOptional(PlatformBridge.class, "globalPrefBits", Integer.valueOf(0));
        setStatic(PlatformBridge.class, "optionsLoadedOnce", Boolean.FALSE);
        setStatic(CampaignManager.class, "loadedOnce", Boolean.FALSE);
        FrontEnd.sound = true;
        FrontEnd.dpad_enabled = false;
        GameApp.loadOptions();
        CampaignBridge.onAutoLoad();
        boolean coldBootPrefsOk = (PlatformBridge.getActiveSaveSlot() == 1)
                && !FrontEnd.sound && FrontEnd.dpad_enabled
                && !(new File(tempDir, "slot2_options.bin").exists())
                && !(new File(tempDir, "slot2_reborn_campaign.bin").exists());

        boolean ok = pathAEmpty && pathBEmpty && coldBootPrefsOk;
        record("S29b", "P1-V4-02 Empty slot stays undirtied across wipe/switch/autoSave + prefs persist", ok, "P1-HIGH",
                String.format("pathA=%b pathB=%b coldBoot(slot=%d sound=%b dpad=%b empty=%b)",
                        pathAEmpty, pathBEmpty, PlatformBridge.getActiveSaveSlot(), FrontEnd.sound, FrontEnd.dpad_enabled, coldBootPrefsOk));
    }

    // S29c (P1-V4-02 Path C): OptionsScreen RESET SLOT 2 leaves Slot 2 cleanly EMPTY (0 slot2 files) while preserving Slot 1!
    private static void testS29c_OptionsResetSlotLeavesEmptyCleanlyWithoutDirtyingDisk() throws Exception {
        resetEnvironment();
        GameScreen.game.gameState = 0;
        setStatic(PlatformBridge.class, "optionsLoadedOnce", Boolean.TRUE);
        setStatic(CampaignManager.class, "loadedOnce", Boolean.TRUE);
        setStatic(CampaignManager.class, "migrationApplied", Boolean.TRUE);
        FrontEnd.totalCrystals = 6400;
        PlatformBridge.saveOptionsAtomic();
        CampaignManager.save();
        CampaignBridge.switchActiveSaveSlot(1);
        FrontEnd.totalCrystals = 18000;
        PlatformBridge.saveOptionsAtomic();
        CampaignManager.save();

        OptionsScreen opt = new OptionsScreen();
        CampaignBridge.handleOptionsControl(opt, OptionsScreen.ctrlResetAll);
        ConfirmScreen dlg = (ConfirmScreen) FrontEnd.currentDialog;
        if (dlg != null) {
            CampaignBridge.handleOptionsControl(opt, dlg.ctrlYes);
        }
        int[] s2Opt = new int[4], s2Camp = new int[4], s1Opt = new int[4];
        boolean s2TrulyEmpty = !PlatformBridge.peekSlotOptionsSummary(1, s2Opt)
                && !CampaignManager.peekSlotCampaignSummary(1, s2Camp)
                && !(new File(tempDir, "slot2_options.bin").exists())
                && !(new File(tempDir, "slot2_reborn_campaign.bin").exists());
        boolean s1Intact = PlatformBridge.peekSlotOptionsSummary(0, s1Opt) && s1Opt[1] == 6400;

        boolean ok = s2TrulyEmpty && s1Intact;
        record("S29c", "P1-V4-02 Options RESET SLOT 2 leaves Slot 2 cleanly EMPTY & Slot 1 intact", ok, "P1-HIGH",
                String.format("s2TrulyEmpty=%b s1Intact=%b", s2TrulyEmpty, s1Intact));
    }

    // S29d (P2-GFX-V4-01): SaveSlotsScreen layout on 16:9 notched 568x320 (safeBottom=20) clears BACK button cleanly!
    private static void testS29d_SaveSlotsScreenNotched568x320SafeBottomClearance() throws Exception {
        resetEnvironment();
        GameScreen.game.gameState = 0;
        CampaignBridge.openSaveSlotsScreen();
        ScreenLayout slotsScreen = FrontEnd.currentContainer;
        Field fSel = slotsScreen.getClass().getDeclaredField("ctrlSelectSlot");
        Field fWipe = slotsScreen.getClass().getDeclaredField("ctrlWipeSlot");
        fSel.setAccessible(true); fWipe.setAccessible(true);
        GuiControl[] sel = (GuiControl[]) fSel.get(slotsScreen);
        GuiControl[] wipe = (GuiControl[]) fWipe.get(slotsScreen);

        BaseScreen.displayWidth = 568;
        BaseScreen.displayHeight = 320;
        RebornDisplayAudio.safeLeft = 20;
        RebornDisplayAudio.safeRight = 12;
        RebornDisplayAudio.safeTop = 0;
        RebornDisplayAudio.safeBottom = 20;
        slotsScreen.clipRect.x0 = 0; slotsScreen.clipRect.y0 = 0;
        slotsScreen.clipRect.w = 568; slotsScreen.clipRect.h = 283; // row0H without safeBottom
        slotsScreen.layout();

        int backTop = 320 - 20 - 39; // 261 (exact PlatformBridge.afterFrontEndScreenOpen shift!)
        int slot3Bottom = sel[2].clipRect.y0 + sel[2].clipRect.h;
        int wipe3Bottom = wipe[2].clipRect.y0 + wipe[2].clipRect.h;
        boolean clearsBack = (slot3Bottom <= backTop) && (wipe3Bottom <= backTop);
        boolean noCardOverlap = (sel[0].clipRect.y0 + sel[0].clipRect.h < sel[1].clipRect.y0)
                && (sel[1].clipRect.y0 + sel[1].clipRect.h < sel[2].clipRect.y0)
                && (sel[2].clipRect.x0 + sel[2].clipRect.w < wipe[2].clipRect.x0);

        boolean ok = clearsBack && noCardOverlap;
        record("S29d", "P2-GFX-V4-01 SaveSlotsScreen 568x320 notched (safeBottom=20) clears BACK", ok, "P2-POLISH",
                String.format("slot3Bottom=%d wipe3Bottom=%d backTop=%d noOverlap=%b",
                        slot3Bottom, wipe3Bottom, backTop, noCardOverlap));
    }

    private static byte[] serializeCurrentOptions() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);
        PlatformBridge.saveOptionsToStream(frontEnd, dos);
        return baos.toByteArray();
    }

    private static void writeRaw(File f, byte[] data) throws Exception {
        FileOutputStream fos = new FileOutputStream(f);
        try { fos.write(data); } finally { fos.close(); }
    }

    private static void deleteRecursive(File f) {
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) {
                for (File k : kids) deleteRecursive(k);
            }
        }
        f.delete();
    }
}
