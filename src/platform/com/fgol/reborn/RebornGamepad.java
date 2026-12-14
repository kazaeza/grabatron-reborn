package com.fgol.reborn;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyEvent;
import android.view.MotionEvent;
import com.fgol.game.FrontEnd;
import com.fgol.game.GameScreen;
import com.fgol.game.PlatformBridge;
import com.fgol.lib.gfx.BaseScreen;
import com.fgol.lib.gfx.ClipRect;
import com.fgol.lib.gui.BitmapFont;
import com.fgol.platform.graphics.fgolCanvas;
import com.fgol.platform.graphics.fgolGraphics;
import com.fgol.platform.system.Host;

/**
 * Grabatron: REBORN - Native Bluetooth Gamepad, Ritmix GP-030BT Calibration,
 * Anti-Mouse Guard & Touch-Like Continuous-Swing + 0ms Spring-Proof Right-Stick Claw Physics.
 *
 * Right-Stick Claw Behavior (designed for real 12mm physical thumbsticks + 30Hz BT):
 * - Empty Claw (mag >= 0.24 or R2/A): Deploys claw (held = true) and gently guides it toward
 *   (rsX, rsY) at 10..24 m/s so snagging targets is effortless without whipping the claw away.
 *   Releasing RS retracts cleanly (or keeps grabbed target via vanilla firstRelease) with a
 *   tight 90ms opposite-axis bounce guard (zero sluggish lockout!).
 * - Carrying an Object (mag >= 0.22): Drives GameLogic.fpSwipeVel continuously by blending
 *   the sustained stick-deflection vector (20..76 m/s — keeps the chain swung high UP/SIDE/DIAG
 *   even while held on the plastic rim!) PLUS instantaneous stick-movement whip boost (clamped
 *   to GameLogic.cfpMaxSwipeSpeed = 100 m/s). Circling the rim builds huge pendulum momentum!
 * - Spring-Proof Aim/Whip Lock + 0ms Instant Release: While mag >= 0.35 and outward/orbiting
 *   (dMag >= -0.04 or tangential), lockedThrowVel tracks the live throw vector (guaranteed
 *   >= 76 m/s swipe -> >= 57 m/s launch at outer rim). The instant the spring snaps inward
 *   (dMag < -0.06), lockedThrowVel freezes so centering-spring return NEVER weakens or reverses
 *   the throw. The exact frame RS drops into center (mag < 0.22) OR crosses zero from rim,
 *   released = true fires IMMEDIATELY (0ms lag!) with fpSwipeVel = lockedThrowVel.
 * - Clean R2 / A Assist: RS centered -> calm straight-down drop (fpSwipeVel = 0);
 *   RS aimed -> instant full-power throw along exact RS aim vector (with overshoot protection).
 */
public final class RebornGamepad {

    // Calibration & anti-drift constants (migrates seamlessly from legacy dlc_gamepad_cal)
    private static final String CAL_PREFS_NAME = "reborn_gamepad_cal";
    private static final String LEGACY_CAL_PREFS_NAME = "dlc_gamepad_cal";
    private static final float STICK_DEADZONE = 0.22f;
    private static final float MAX_FLAT_DEADZONE = 0.32f;
    private static final float MAX_CENTER_CLAMP = 0.65f;
    private static final float AUTO_ZERO_MAX_HYPOT = 0.50f;
    private static final float EXTREME_RESTING_THRESHOLD = 0.85f;
    private static final float MIN_ASYM_SPAN = 0.35f;

    // Right-Stick Touch-Like Continuous Swing + Spring-Proof 0ms Throw constants
    private static final float RS_TOUCH_DOWN_MAG = 0.22f;          // Carrying engage threshold
    private static final float RS_TOUCH_UP_MAG = 0.22f;            // Carrying 0ms center release threshold
    private static final float RS_EMPTY_DOWN_MAG = 0.24f;          // Empty claw deploy threshold
    private static final float RS_EMPTY_UP_MAG = 0.18f;            // Empty claw retract threshold
    private static final float RS_CENTER_SETTLE_MAG = 0.16f;       // True resting center settle threshold
    private static final float RS_EMPTY_MIN_MPS = 10.0f;           // Empty claw gentle guidance min
    private static final float RS_EMPTY_MAX_MPS = 24.0f;           // Empty claw gentle guidance max
    private static final float RS_CARRY_DEFLECT_MIN_MPS = 20.0f;   // Carrying continuous deflection min
    private static final float RS_CARRY_DEFLECT_MAX_MPS = 76.0f;   // Carrying continuous rim-hold swing
    private static final float RS_WHIP_DELTA_GAIN = 3.6f;          // Movement whip boost (m/s per stick-unit/s)
    private static final float RS_WHIP_DELTA_MAX_MPS = 45.0f;      // Max instantaneous whip burst
    private static final float RS_THROW_LOCK_MIN_MAG = 0.35f;      // Min mag to update lockedThrowVel
    private static final float RS_THROW_RIM_MAG = 0.72f;           // Outer rim mag for guaranteed full throw
    private static final float RS_THROW_RIM_MIN_MPS = 80.0f;       // >=80 m/s swipe (-> >=60 m/s launch!) at rim
    private static final float RS_THROW_LOCK_DMAG_MIN = -0.04f;    // Outward / orbiting lock update threshold
    private static final float RS_SPRING_FREEZE_DMAG = -0.06f;     // Immediate spring-freeze on inward snap
    private static final float SPRING_FREEZE_RADIAL_VEL = -2.2f;   // Sustained inward snap velocity freeze (u/s)
    private static final float RS_SPRING_FREEZE_COS_MIN = 0.65f;   // Predominantly inward (protects circle whips!)
    private static final float RS_CROSS_ZERO_PREV_MAG = 0.45f;     // Rim threshold for 0ms cross-zero release
    private static final float SPRING_OVERSHOOT_MAX_MAG = 0.68f;   // Max Ritmix spring bounce overshoot
    private static final float RS_MOVE_EPSILON = 0.002f;
    private static final int RS_WHIP_DECAY_GRACE_MS = 38;          // Protects 30Hz BT whip continuity on 120Hz

    // Tight directional opposite-axis bounce guard (ZERO sluggish 240ms lockout, 30Hz-BT 120Hz safe!)
    private static final int POST_RELEASE_BOUNCE_GUARD_MS = 90;
    private static final int POST_RELEASE_OPPOSITE_TAIL_MS = 45;
    private static final int POST_RELEASE_CENTER_SETTLE_MS = 50;
    private static final float POST_RELEASE_OVERSHOOT_MAX_MAG = 0.68f;
    private static final int POST_RELEASE_OVERRIDE_MIN_MS = 32;

    // Ergonomic R2 / A assist constants
    private static final int TAP_DEPLOY_PULSE_MS = 120;
    private static final float AIM_MEMORY_MIN_MAG = 0.28f;
    private static final int AIM_MEMORY_VALID_MS = 90;
    private static final float OVERSHOOT_CANCEL_COS = -0.35f;
    private static final float MID_FLIGHT_CAL_MAX_HYPOT = 0.55f;

    // Triggers, cursor, and toast timing
    private static final float TRIGGER_PRESS_THRESHOLD = 0.35f;
    private static final float TRIGGER_RELEASE_THRESHOLD = 0.20f;
    private static final float HAT_DEADZONE = 0.35f;
    private static final float CURSOR_SPEED_PX_PER_SEC = 265.0f;
    private static final int CURSOR_IDLE_HIDE_MS = 3000;
    private static final int TOAST_FIRST_DETECT_MS = 4500;
    private static final int TOAST_CALIBRATED_MS = 3500;
    private static final int PAUSE_DEBOUNCE_MS = 220;

    // Strict universal ASCII (verified in largefont, mediumfont, smallfont - zero '|' or '"')
    private static final String DETECT_LINE_1 = "GAMEPAD READY: LS FLY - RS SWIPE CLAW - R2/A DROP";
    private static final String DETECT_LINE_2 = "X/R1 MOD - Y FOCUS - B AEGIS - L1/L2 TITAN - L3+R3 CAL";
    private static final String CAL_LINE_1 = "STICKS CALIBRATED! LS FLY - RS SWIPE CLAW - R2/A DROP";
    private static final String CAL_LINE_2 = "X/R1 MOD - Y FOCUS - B AEGIS - L1/L2 TITAN - START PAUSE";

    private static final Object STATE_LOCK = new Object();

    // Detection, mode latch & active controller identity (for anti-mouse-hover guard)
    private static volatile boolean gamepadDetected = false;
    private static volatile boolean gamepadFlightLatched = false;
    private static volatile boolean inFlightCached = false;
    private static volatile int activeGamepadDeviceId = Integer.MIN_VALUE;
    private static volatile String activeGamepadName = null;
    private static volatile int activeGamepadVidPid = 0;

    // Per-device calibration state (under STATE_LOCK)
    private static int calibratedDeviceId = Integer.MIN_VALUE;
    private static String calibratedDeviceKey = "default";
    private static boolean hasRawMotionSnapshot = false;
    private static boolean zPairBlockedByExtreme = false;
    private static boolean rxPairBlockedByExtreme = false;
    private static boolean zPairUnipolarBlocked = false;
    private static boolean rxPairUnipolarBlocked = false;

    // Per-axis raw snapshots (under STATE_LOCK)
    private static float lastRawLX = 0.0f;
    private static float lastRawLY = 0.0f;
    private static float lastRawZ = 0.0f;
    private static float lastRawRZ = 0.0f;
    private static float lastRawRX = 0.0f;
    private static float lastRawRY = 0.0f;

    // Calibrated resting zero-center offsets (under STATE_LOCK)
    private static float centerLX = 0.0f;
    private static float centerLY = 0.0f;
    private static float centerZ = 0.0f;
    private static float centerRZ = 0.0f;
    private static float centerRX = 0.0f;
    private static float centerRY = 0.0f;

    // Processed calibrated stick axes (UI thread writes, GL thread reads under STATE_LOCK)
    private static float leftStickX = 0.0f;
    private static float leftStickY = 0.0f;
    private static float rightStickX = 0.0f;
    private static float rightStickY = 0.0f;
    private static float rightStickNormX = 0.0f;
    private static float rightStickNormY = 0.0f;
    private static float rightStickPreDzMag = 0.0f;
    private static float hatX = 0.0f;
    private static float hatY = 0.0f;

    // Zero-alloc scratch buffers (under STATE_LOCK)
    private static final float[] scratchLeft = new float[2];
    private static final float[] scratchRightZ = new float[2];
    private static final float[] scratchRightR = new float[2];

    // Digital D-Pad keys
    private static boolean dpadLeft = false;
    private static boolean dpadRight = false;
    private static boolean dpadUp = false;
    private static boolean dpadDown = false;

    // Physical button / trigger hold masks (deduplicates dual digital+analog triggers)
    private static int actionAHoldMask = 0;
    private static int triggerL2HoldMask = 0;
    private static boolean analogLTriggerDown = false;
    private static boolean analogRTriggerDown = false;
    private static boolean thumbLHeld = false;
    private static boolean thumbRHeld = false;
    private static boolean transientResetPending = false;

    // Edge-queued UI->GL events
    private static boolean actionAPressedPending = false;
    private static boolean actionAReleasedPending = false;
    private static boolean fireModulePending = false;
    private static int boostPendingMask = 0;
    private static boolean pauseTogglePending = false;
    private static boolean menuBackPending = false;
    private static int hangarScrollPending = 0;
    private static boolean toastPendingFirst = false;
    private static boolean toastPendingCalibrated = false;

    // GL-thread 1:1 Virtual Touchpad Right-Stick Claw state (zero per-frame allocations)
    private static boolean clawHeldForFlight = false;
    private static boolean clawReleasedPending = false;
    private static boolean buttonThrowPending = false;
    private static boolean suppressABtnUntilRelease = false;
    private static boolean suppressRsUntilCenter = false;
    private static int suppressRsCenterSettleMs = 0;
    private static float suppressRsDirX = 0.0f;
    private static float suppressRsDirY = 0.0f;
    private static boolean suppressRsHasDir = false;
    private static boolean btnDeployActive = false;
    private static int tapDeployPulseMs = 0;

    // Right-stick continuous swing, whip velocity & spring-proof throw lock state
    private static int flightClockMs = 0;
    private static boolean virtDown = false;
    private static float virtOldRsX = 0.0f;
    private static float virtOldRsY = 0.0f;
    private static float virtOldRsMag = 0.0f;
    private static int virtLastChangeClockMs = 0;
    private static float prevFrameRsX = 0.0f;
    private static float prevFrameRsY = 0.0f;

    // Live movement whip burst (decays smoothly when thumb stops on rim, leaving continuous rim-hold drive!)
    private static float whipBurstVxMps = 0.0f;
    private static float whipBurstVyMps = 0.0f;

    // Spring-proof aim/whip throw lock (updated while outward/orbiting >= 0.35, frozen on inward snap!)
    private static boolean springFreezeActive = false;
    private static float inwardAccumMag = 0.0f;
    private static float peakDeflectMag = 0.0f;
    private static float lastOutwardDirX = 0.0f;
    private static float lastOutwardDirY = 0.0f;
    private static boolean lockedThrowValid = false;
    private static int lockedThrowVelXFp = 0;
    private static int lockedThrowVelYFp = 0;

    // Output 16.16 fixed-point swipe velocity fed into GameLogic.fpSwipeVel
    private static boolean virtSwipeActive = false;
    private static int virtSwipeVelXFp = 0;
    private static int virtSwipeVelYFp = 0;

    // Directional post-release spring overshoot bounce absorber
    private static int bounceGuardTimerMs = 0;
    private static int bounceGuardCenterMs = 0;
    private static boolean bounceSawCenter = false;
    private static float bounceReleaseDirX = 0.0f;
    private static float bounceReleaseDirY = 0.0f;
    private static boolean bounceHasReleaseDir = false;

    // Last strong aim memory (strictly for R2/A ergonomic throw assist against spring bounce)
    private static boolean lastAimValid = false;
    private static float lastAimDirX = 0.0f;
    private static float lastAimDirY = 0.0f;
    private static float lastAimPeakMag = 0.0f;
    private static int lastAimAgeMs = AIM_MEMORY_VALID_MS + 1;

    // Output flight stick vectors consumed by PlatformBridge.afterRefreshControlTilt
    private static volatile float cachedFlightX = 0.0f;
    private static volatile float cachedFlightY = 0.0f;

    // GL-thread virtual cursor & toast rendering state
    private static float cursorX = -1.0f;
    private static float cursorY = -1.0f;
    private static boolean cursorVisible = false;
    private static boolean cursorPointerDown = false;
    private static boolean cursorPressedThisFrame = false;
    private static int cursorIdleMs = 0;
    private static int cursorPulseMs = 0;

    private static int toastTimerMs = 0;
    private static boolean toastShowCalibratedVariant = false;
    private static long lastPauseToggleMs = 0L;
    private static boolean wasInFlightLastFrame = false;

    private static final ClipRect hudClip = new ClipRect(0, 0, 480, 320);

    private RebornGamepad() {
    }

    // =========================================================================
    // ANDROID UI-THREAD INPUT INTERCEPTION, CALIBRATION & ANTI-MOUSE GUARD
    // =========================================================================

    public static boolean onGenericMotionEvent(MotionEvent ev) {
        if (ev == null) {
            return false;
        }
        int src = ev.getSource();
        InputDevice dev = ev.getDevice();
        int actionMasked = ev.getActionMasked();

        boolean hasJoyOrPad = ((src & InputDevice.SOURCE_CLASS_JOYSTICK) != 0)
                || ev.isFromSource(InputDevice.SOURCE_JOYSTICK)
                || ev.isFromSource(InputDevice.SOURCE_GAMEPAD)
                || ev.isFromSource(InputDevice.SOURCE_DPAD);

        boolean isMouseEvent = ev.isFromSource(InputDevice.SOURCE_MOUSE)
                || actionMasked == MotionEvent.ACTION_HOVER_MOVE
                || actionMasked == MotionEvent.ACTION_HOVER_ENTER
                || actionMasked == MotionEvent.ACTION_HOVER_EXIT
                || actionMasked == MotionEvent.ACTION_SCROLL
                || actionMasked == MotionEvent.ACTION_BUTTON_PRESS
                || actionMasked == MotionEvent.ACTION_BUTTON_RELEASE;

        // Anti-Mouse-Hover Guard during active flight (blocks Ritmix GP-030BT mouse-mode leaks)
        if (isMouseEvent && !hasJoyOrPad) {
            if (isFlightActiveSafe() && isGamepadRelatedDevice(dev)) {
                return true;
            }
            return false;
        }

        if (!hasJoyOrPad) {
            return false;
        }
        if (actionMasked != MotionEvent.ACTION_MOVE) {
            return isFlightActiveSafe() && isMouseEvent;
        }

        int devId = ev.getDeviceId();
        recordActiveGamepadIdentity(dev, devId);

        float rawLX = ev.getAxisValue(MotionEvent.AXIS_X);
        float rawLY = ev.getAxisValue(MotionEvent.AXIS_Y);
        float rawZ = ev.getAxisValue(MotionEvent.AXIS_Z);
        float rawRZ = ev.getAxisValue(MotionEvent.AXIS_RZ);
        float rawRX = ev.getAxisValue(MotionEvent.AXIS_RX);
        float rawRY = ev.getAxisValue(MotionEvent.AXIS_RY);

        boolean zUnipolar = isUnipolarAxisRange(dev, MotionEvent.AXIS_Z, src)
                || isUnipolarAxisRange(dev, MotionEvent.AXIS_RZ, src);
        boolean rUnipolar = isUnipolarAxisRange(dev, MotionEvent.AXIS_RX, src)
                || isUnipolarAxisRange(dev, MotionEvent.AXIS_RY, src);
        boolean hasZRange = !zUnipolar
                && (hasBipolarAxisRange(dev, MotionEvent.AXIS_Z, src)
                        || hasBipolarAxisRange(dev, MotionEvent.AXIS_RZ, src));
        boolean hasRRange = !rUnipolar
                && (hasBipolarAxisRange(dev, MotionEvent.AXIS_RX, src)
                        || hasBipolarAxisRange(dev, MotionEvent.AXIS_RY, src));

        float dzL = getStickDeadzone(dev, MotionEvent.AXIS_X, MotionEvent.AXIS_Y, src);
        float dzZ = getStickDeadzone(dev, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ, src);
        float dzR = getStickDeadzone(dev, MotionEvent.AXIS_RX, MotionEvent.AXIS_RY, src);

        float rawHX = ev.getAxisValue(MotionEvent.AXIS_HAT_X);
        float rawHY = ev.getAxisValue(MotionEvent.AXIS_HAT_Y);
        float hx = (Math.abs(rawHX) >= HAT_DEADZONE) ? (rawHX > 0.0f ? 1.0f : -1.0f) : 0.0f;
        float hy = (Math.abs(rawHY) >= HAT_DEADZONE) ? (rawHY > 0.0f ? 1.0f : -1.0f) : 0.0f;

        float lt = Math.max(ev.getAxisValue(MotionEvent.AXIS_LTRIGGER), ev.getAxisValue(MotionEvent.AXIS_BRAKE));
        float rt = Math.max(ev.getAxisValue(MotionEvent.AXIS_RTRIGGER), ev.getAxisValue(MotionEvent.AXIS_GAS));

        synchronized (STATE_LOCK) {
            lastRawLX = rawLX;
            lastRawLY = rawLY;
            lastRawZ = rawZ;
            lastRawRZ = rawRZ;
            lastRawRX = rawRX;
            lastRawRY = rawRY;
            hasRawMotionSnapshot = true;

            if (devId != calibratedDeviceId) {
                initDeviceCalibrationLocked(
                        dev, devId, rawLX, rawLY, rawZ, rawRZ, rawRX, rawRY,
                        hasZRange, hasRRange, zUnipolar, rUnipolar);
            } else {
                if (zUnipolar) {
                    zPairUnipolarBlocked = true;
                }
                if (rUnipolar) {
                    rxPairUnipolarBlocked = true;
                }
            }

            float normLX = normalizeCalibratedAxis(rawLX, centerLX);
            float normLY = normalizeCalibratedAxis(rawLY, centerLY);
            applyRadialDeadzoneAndCurve(normLX, normLY, dzL, scratchLeft);
            leftStickX = scratchLeft[0];
            leftStickY = scratchLeft[1];

            boolean zUsable = !zPairBlockedByExtreme && !zPairUnipolarBlocked
                    && (hasZRange || Math.abs(rawZ - centerZ) > 0.05f || Math.abs(rawRZ - centerRZ) > 0.05f);
            boolean rUsable = !rxPairBlockedByExtreme && !rxPairUnipolarBlocked
                    && (hasRRange || Math.abs(rawRX - centerRX) > 0.05f || Math.abs(rawRY - centerRY) > 0.05f);

            float normZ = 0.0f, normRZ = 0.0f, preMagZ = 0.0f;
            float normRX = 0.0f, normRY = 0.0f, preMagR = 0.0f;
            scratchRightZ[0] = 0.0f;
            scratchRightZ[1] = 0.0f;
            scratchRightR[0] = 0.0f;
            scratchRightR[1] = 0.0f;

            if (zUsable) {
                normZ = normalizeCalibratedAxis(rawZ, centerZ);
                normRZ = normalizeCalibratedAxis(rawRZ, centerRZ);
                preMagZ = hypot2(normZ, normRZ);
                applyRadialDeadzoneAndCurve(normZ, normRZ, dzZ, scratchRightZ);
            }
            if (rUsable) {
                normRX = normalizeCalibratedAxis(rawRX, centerRX);
                normRY = normalizeCalibratedAxis(rawRY, centerRY);
                preMagR = hypot2(normRX, normRY);
                applyRadialDeadzoneAndCurve(normRX, normRY, dzR, scratchRightR);
            }

            float postMagZ = (scratchRightZ[0] * scratchRightZ[0]) + (scratchRightZ[1] * scratchRightZ[1]);
            float postMagR = (scratchRightR[0] * scratchRightR[0]) + (scratchRightR[1] * scratchRightR[1]);
            boolean pickR = (postMagR > postMagZ) || (postMagR == postMagZ && preMagR > preMagZ);
            if (pickR) {
                rightStickX = scratchRightR[0];
                rightStickY = scratchRightR[1];
                rightStickNormX = normRX;
                rightStickNormY = normRY;
                rightStickPreDzMag = Math.min(1.0f, preMagR);
            } else {
                rightStickX = scratchRightZ[0];
                rightStickY = scratchRightZ[1];
                rightStickNormX = normZ;
                rightStickNormY = normRZ;
                rightStickPreDzMag = Math.min(1.0f, preMagZ);
            }

            hatX = hx;
            hatY = hy;

            if (!analogRTriggerDown && rt > TRIGGER_PRESS_THRESHOLD) {
                analogRTriggerDown = true;
                setActionABitLocked(4, true);
            } else if (analogRTriggerDown && rt < TRIGGER_RELEASE_THRESHOLD) {
                analogRTriggerDown = false;
                setActionABitLocked(4, false);
            }

            if (!analogLTriggerDown && lt > TRIGGER_PRESS_THRESHOLD) {
                analogLTriggerDown = true;
                setTriggerL2BitLocked(2, true);
            } else if (analogLTriggerDown && lt < TRIGGER_RELEASE_THRESHOLD) {
                analogLTriggerDown = false;
                setTriggerL2BitLocked(2, false);
            }

            boolean anyActive = (leftStickX != 0.0f || leftStickY != 0.0f
                    || rightStickX != 0.0f || rightStickY != 0.0f
                    || hx != 0.0f || hy != 0.0f
                    || lt > TRIGGER_PRESS_THRESHOLD || rt > TRIGGER_PRESS_THRESHOLD);
            if (anyActive) {
                markGamepadActiveLocked();
            }
        }
        return true;
    }

    public static boolean onKeyEvent(KeyEvent ev) {
        if (ev == null) {
            return false;
        }
        int keyCode = ev.getKeyCode();

        // Only true phone hardware/system keys pass through to Android
        switch (keyCode) {
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_VOLUME_MUTE:
            case KeyEvent.KEYCODE_POWER:
            case KeyEvent.KEYCODE_HOME:
            case KeyEvent.KEYCODE_APP_SWITCH:
            case KeyEvent.KEYCODE_CAMERA:
                return false;
            default:
                break;
        }

        int action = ev.getAction();
        boolean fromGamepad = isFromGamepadDevice(ev);
        if (fromGamepad) {
            recordActiveGamepadIdentity(ev.getDevice(), ev.getDeviceId());
        }

        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) {
            return fromGamepad;
        }
        boolean isDown = (action == KeyEvent.ACTION_DOWN);
        boolean isRepeat = (ev.getRepeatCount() > 0);

        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (!fromGamepad && keyCode != KeyEvent.KEYCODE_ESCAPE) {
                return false;
            }
            if (isDown && !isRepeat) {
                synchronized (STATE_LOCK) {
                    markGamepadActiveLocked();
                    menuBackPending = true;
                }
            }
            return true;
        }

        // Never let a gamepad-emitted KEYCODE_MENU leak into Host.onKeyDown (forced pause / focus break)
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (!fromGamepad) {
                return false;
            }
            if (isDown && !isRepeat) {
                synchronized (STATE_LOCK) {
                    markGamepadActiveLocked();
                }
            }
            return true;
        }

        boolean shouldPersistCal = false;
        String persistKey = null;
        float pLX = 0f, pLY = 0f, pZ = 0f, pRZ = 0f, pRX = 0f, pRY = 0f;

        boolean handled = false;
        synchronized (STATE_LOCK) {
            switch (keyCode) {
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    dpadLeft = isDown;
                    if (isDown) markGamepadActiveLocked();
                    handled = true;
                    break;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    dpadRight = isDown;
                    if (isDown) markGamepadActiveLocked();
                    handled = true;
                    break;
                case KeyEvent.KEYCODE_DPAD_UP:
                    dpadUp = isDown;
                    if (isDown) markGamepadActiveLocked();
                    handled = true;
                    break;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    dpadDown = isDown;
                    if (isDown) markGamepadActiveLocked();
                    handled = true;
                    break;

                // Action A / R2: Explicit Claw Throw / Empty Deploy (flight) / Virtual Click (menus)
                case KeyEvent.KEYCODE_BUTTON_A:
                case KeyEvent.KEYCODE_BUTTON_1:
                    if (!isRepeat) {
                        setActionABitLocked(1, isDown);
                        if (isDown) markGamepadActiveLocked();
                    }
                    handled = true;
                    break;
                case KeyEvent.KEYCODE_BUTTON_R2:
                case KeyEvent.KEYCODE_BUTTON_8:
                    if (!isRepeat) {
                        setActionABitLocked(2, isDown);
                        if (isDown) markGamepadActiveLocked();
                    }
                    handled = true;
                    break;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_SPACE:
                    if (!isRepeat) {
                        setActionABitLocked(8, isDown);
                        if (isDown) markGamepadActiveLocked();
                    }
                    handled = true;
                    break;

                // Ship Tactical Module Trigger: X / BUTTON_3 / BUTTON_C
                case KeyEvent.KEYCODE_BUTTON_X:
                case KeyEvent.KEYCODE_BUTTON_3:
                case KeyEvent.KEYCODE_BUTTON_C:
                    if (isDown && !isRepeat) {
                        markGamepadActiveLocked();
                        fireModulePending = true;
                    }
                    handled = true;
                    break;

                // R1 / BUTTON_6: Ship Tactical Module (flight) / Hangar Scroll Down (menu)
                case KeyEvent.KEYCODE_BUTTON_R1:
                case KeyEvent.KEYCODE_BUTTON_6:
                    if (isDown) {
                        markGamepadActiveLocked();
                        if (!isRepeat) {
                            fireModulePending = true;
                        }
                        hangarScrollPending += 56;
                    }
                    handled = true;
                    break;

                // Y / BUTTON_4: Tactical Boost Slot 0 (safe no-op if unused by Balance Spec)
                case KeyEvent.KEYCODE_BUTTON_Y:
                case KeyEvent.KEYCODE_BUTTON_4:
                    if (isDown && !isRepeat) {
                        markGamepadActiveLocked();
                        boostPendingMask |= (1 << 0);
                    }
                    handled = true;
                    break;

                // B / BUTTON_2: Tactical Boost Slot 1 (flight) / Back & Dismiss (menu)
                case KeyEvent.KEYCODE_BUTTON_B:
                case KeyEvent.KEYCODE_BUTTON_2:
                    if (isDown && !isRepeat) {
                        markGamepadActiveLocked();
                        boostPendingMask |= (1 << 1);
                        menuBackPending = true;
                    }
                    handled = true;
                    break;

                // L1 / BUTTON_5 / BUTTON_Z: Tactical Boost Slot 2 (flight) / Hangar Scroll Up
                case KeyEvent.KEYCODE_BUTTON_L1:
                case KeyEvent.KEYCODE_BUTTON_5:
                case KeyEvent.KEYCODE_BUTTON_Z:
                    if (isDown) {
                        markGamepadActiveLocked();
                        if (!isRepeat) {
                            boostPendingMask |= (1 << 2);
                        }
                        hangarScrollPending -= 56;
                    }
                    handled = true;
                    break;

                // L2 / BUTTON_7: deduplicated with analog AXIS_LTRIGGER/AXIS_BRAKE
                case KeyEvent.KEYCODE_BUTTON_L2:
                case KeyEvent.KEYCODE_BUTTON_7:
                    if (!isRepeat) {
                        setTriggerL2BitLocked(1, isDown);
                        if (isDown) markGamepadActiveLocked();
                    }
                    handled = true;
                    break;

                // START / BUTTON_10: Pause / Resume Toggle
                case KeyEvent.KEYCODE_BUTTON_START:
                case KeyEvent.KEYCODE_BUTTON_10:
                    if (isDown && !isRepeat) {
                        markGamepadActiveLocked();
                        pauseTogglePending = true;
                    }
                    handled = true;
                    break;

                // MODE: swallow silently (never recalibrate or corrupt sticks mid-flight)
                case KeyEvent.KEYCODE_BUTTON_MODE:
                    if (isDown && !isRepeat) {
                        markGamepadActiveLocked();
                    }
                    handled = true;
                    break;

                // L3 / R3 / SELECT / BUTTON_9: Manual Stick Recalibration (guarded mid-flight)
                case KeyEvent.KEYCODE_BUTTON_THUMBL:
                case KeyEvent.KEYCODE_BUTTON_THUMBR:
                case KeyEvent.KEYCODE_BUTTON_SELECT:
                case KeyEvent.KEYCODE_BUTTON_9:
                    if (keyCode == KeyEvent.KEYCODE_BUTTON_THUMBL) {
                        thumbLHeld = isDown;
                    } else if (keyCode == KeyEvent.KEYCODE_BUTTON_THUMBR) {
                        thumbRHeld = isDown;
                    }
                    if (isDown && !isRepeat) {
                        markGamepadActiveLocked();
                        if (hasRawMotionSnapshot) {
                            boolean lsNearCenter = hypot2(lastRawLX, lastRawLY) <= MID_FLIGHT_CAL_MAX_HYPOT;
                            boolean zNearCenter = zPairUnipolarBlocked || zPairBlockedByExtreme
                                    || hypot2(lastRawZ, lastRawRZ) <= MID_FLIGHT_CAL_MAX_HYPOT;
                            boolean rNearCenter = rxPairUnipolarBlocked || rxPairBlockedByExtreme
                                    || hypot2(lastRawRX, lastRawRY) <= MID_FLIGHT_CAL_MAX_HYPOT;
                            boolean isSelectBtn = (keyCode == KeyEvent.KEYCODE_BUTTON_SELECT
                                    || keyCode == KeyEvent.KEYCODE_BUTTON_9);
                            boolean sticksCentered = lsNearCenter && zNearCenter && rNearCenter;
                            boolean bothThumbsSteady = thumbLHeld && thumbRHeld
                                    && hypot2(lastRawLX, lastRawLY) <= MAX_CENTER_CLAMP;
                            boolean allowCal = !inFlightCached || (isSelectBtn && sticksCentered) || bothThumbsSteady;
                            if (allowCal) {
                                if (calibratedDeviceId == Integer.MIN_VALUE && ev.getDevice() != null) {
                                    calibratedDeviceId = ev.getDeviceId();
                                    calibratedDeviceKey = buildDeviceKey(ev.getDevice());
                                }
                                recalibrateCurrentSticksLocked();
                                shouldPersistCal = true;
                                persistKey = calibratedDeviceKey;
                                pLX = centerLX;
                                pLY = centerLY;
                                pZ = centerZ;
                                pRZ = centerRZ;
                                pRX = centerRX;
                                pRY = centerRY;
                            }
                        }
                    }
                    handled = true;
                    break;

                case KeyEvent.KEYCODE_BUTTON_11:
                case KeyEvent.KEYCODE_BUTTON_12:
                case KeyEvent.KEYCODE_BUTTON_13:
                case KeyEvent.KEYCODE_BUTTON_14:
                case KeyEvent.KEYCODE_BUTTON_15:
                case KeyEvent.KEYCODE_BUTTON_16:
                    if (isDown && !isRepeat) {
                        markGamepadActiveLocked();
                    }
                    handled = true;
                    break;

                default:
                    if (fromGamepad) {
                        if (isDown && !isRepeat) {
                            markGamepadActiveLocked();
                        }
                        handled = true;
                    } else {
                        handled = false;
                    }
                    break;
            }
        }

        if (shouldPersistCal && persistKey != null) {
            saveCalibrationToPrefs(persistKey, pLX, pLY, pZ, pRZ, pRX, pRY);
        }
        return handled;
    }

    public static void onTouchEvent(MotionEvent ev) {
        if (ev == null) {
            return;
        }
        int act = ev.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_POINTER_DOWN) {
            cursorVisible = false;
            cursorIdleMs = CURSOR_IDLE_HIDE_MS;
        }
    }

    public static void resetTransientInputs() {
        boolean releaseCursor = false;
        int relX = 0;
        int relY = 0;
        synchronized (STATE_LOCK) {
            leftStickX = 0.0f;
            leftStickY = 0.0f;
            rightStickX = 0.0f;
            rightStickY = 0.0f;
            rightStickNormX = 0.0f;
            rightStickNormY = 0.0f;
            rightStickPreDzMag = 0.0f;
            hatX = 0.0f;
            hatY = 0.0f;
            dpadLeft = false;
            dpadRight = false;
            dpadUp = false;
            dpadDown = false;
            actionAHoldMask = 0;
            triggerL2HoldMask = 0;
            analogLTriggerDown = false;
            analogRTriggerDown = false;
            thumbLHeld = false;
            thumbRHeld = false;
            actionAPressedPending = false;
            actionAReleasedPending = false;
            fireModulePending = false;
            boostPendingMask = 0;
            pauseTogglePending = false;
            menuBackPending = false;
            hangarScrollPending = 0;
            cachedFlightX = 0.0f;
            cachedFlightY = 0.0f;
            transientResetPending = true;
            inFlightCached = false;

            if (cursorPointerDown) {
                cursorPointerDown = false;
                cursorPressedThisFrame = false;
                releaseCursor = true;
                relX = clampInt(Math.round(cursorX), 0, Math.max(0, BaseScreen.displayWidth - 1));
                relY = clampInt(Math.round(cursorY), 0, Math.max(0, BaseScreen.displayHeight - 1));
            }
        }

        if (releaseCursor) {
            try {
                fgolCanvas canvas = fgolCanvas.instance;
                if (canvas != null) {
                    canvas.pointerReleased(0, relX, relY);
                }
                fgolCanvas.resetKeys();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void clearFlightClawState() {
        clawHeldForFlight = false;
        clawReleasedPending = false;
        buttonThrowPending = false;
        suppressABtnUntilRelease = false;
        suppressRsUntilCenter = false;
        suppressRsCenterSettleMs = 0;
        suppressRsDirX = 0.0f;
        suppressRsDirY = 0.0f;
        suppressRsHasDir = false;
        btnDeployActive = false;
        tapDeployPulseMs = 0;
        flightClockMs = 0;
        virtDown = false;
        virtOldRsX = 0.0f;
        virtOldRsY = 0.0f;
        virtOldRsMag = 0.0f;
        virtLastChangeClockMs = 0;
        prevFrameRsX = 0.0f;
        prevFrameRsY = 0.0f;
        whipBurstVxMps = 0.0f;
        whipBurstVyMps = 0.0f;
        springFreezeActive = false;
        inwardAccumMag = 0.0f;
        peakDeflectMag = 0.0f;
        lastOutwardDirX = 0.0f;
        lastOutwardDirY = 0.0f;
        lockedThrowValid = false;
        lockedThrowVelXFp = 0;
        lockedThrowVelYFp = 0;
        virtSwipeActive = false;
        virtSwipeVelXFp = 0;
        virtSwipeVelYFp = 0;
        bounceGuardTimerMs = 0;
        bounceGuardCenterMs = 0;
        bounceSawCenter = false;
        bounceReleaseDirX = 0.0f;
        bounceReleaseDirY = 0.0f;
        bounceHasReleaseDir = false;
        lastAimValid = false;
        lastAimDirX = 0.0f;
        lastAimDirY = 0.0f;
        lastAimPeakMag = 0.0f;
        lastAimAgeMs = AIM_MEMORY_VALID_MS + 1;
    }

    // =========================================================================
    // GL-THREAD PER-FRAME PROCESSING & 1:1 VIRTUAL TOUCHPAD CLAW ACCESSORS
    // =========================================================================

    public static boolean isGamepadDetected() {
        return gamepadDetected;
    }

    public static boolean isVirtualCursorDown() {
        synchronized (STATE_LOCK) {
            return cursorPointerDown;
        }
    }

    public static boolean isFlightOverrideActive() {
        if (!gamepadFlightLatched || !inFlightCached) {
            return false;
        }
        if (FrontEnd.dpad_enabled && GameScreen.dpad_pressed) {
            return false;
        }
        return true;
    }

    public static float getFlightStickX() {
        return cachedFlightX;
    }

    public static float getFlightStickY() {
        return cachedFlightY;
    }

    /** True while virtual touchpad finger is down OR ergonomic R2/A deploy is held/pulsing. */
    public static boolean isClawHeld() {
        return clawHeldForFlight;
    }

    /** Consumes and returns true ONCE on the exact frame the virtual finger (or R2/A deploy) lifts. */
    public static boolean consumeClawReleased() {
        if (clawReleasedPending) {
            clawReleasedPending = false;
            return true;
        }
        return false;
    }

    /** Consumes and returns true ONCE when ergonomic R2/A is explicitly pressed while carrying. */
    public static boolean consumeButtonThrow() {
        if (buttonThrowPending) {
            buttonThrowPending = false;
            return true;
        }
        return false;
    }

    /** True when Virtual Touchpad (or R2/A throw) has an active or decaying fpSwipeVel vector. */
    public static boolean isVirtualSwipeActive() {
        return virtSwipeActive;
    }

    /** Exact vanilla 16.16 fixed-point swipe velocity X (m/s << 16). */
    public static int getVirtualSwipeVelX() {
        return virtSwipeVelXFp;
    }

    /** Exact vanilla 16.16 fixed-point swipe velocity Y (m/s << 16). */
    public static int getVirtualSwipeVelY() {
        return virtSwipeVelYFp;
    }

    /** True when the RS virtual finger is actively touching down on the virtual touchpad. */
    public static boolean isVirtualFingerDown() {
        return virtDown;
    }

    /** Backwards-compatible alias for tests/diagnostics checking whether RS claw is engaged. */
    public static boolean isRightStickClawSteering() {
        return virtDown;
    }

    public static void processFrame(
            boolean inFlight,
            boolean inUpgrades,
            boolean hasGrabbedObj,
            boolean grabbedIsAbductee,
            float clawRelSpeedMps,
            int dtMs) {
        processFrame(
                inFlight, inUpgrades, hasGrabbedObj, grabbedIsAbductee,
                clawRelSpeedMps, dtMs, 8192, 8192, 49152, 6553600);
    }

    public static void processFrame(
            boolean inFlight,
            boolean inUpgrades,
            boolean hasGrabbedObj,
            boolean grabbedIsAbductee,
            float clawRelSpeedMps,
            int dtMs,
            int fpMetresPerPxX,
            int fpMetresPerPxY,
            int fpSwipeSensitivity,
            int fpMaxSwipeSpeed) {

        inFlightCached = inFlight;

        if (dtMs < 1) {
            dtMs = 16;
        } else if (dtMs > 67) {
            dtMs = 67;
        }

        if (toastTimerMs > 0) {
            toastTimerMs -= dtMs;
            if (toastTimerMs < 0) {
                toastTimerMs = 0;
            }
        }
        cursorPulseMs = (cursorPulseMs + dtMs) % 2000;

        float fx, fy, mx, my;
        float rsNormX, rsNormY, rsPreMag;
        boolean aHeld;
        boolean aPressed, aReleased;
        boolean fireMod, pauseReq, backReq;
        int boostMask, scrollDelta;
        boolean firstToast, calToast;
        boolean doTransientReset;

        synchronized (STATE_LOCK) {
            doTransientReset = transientResetPending;
            transientResetPending = false;

            float dx = 0.0f;
            float dy = 0.0f;
            if (leftStickX != 0.0f || leftStickY != 0.0f) {
                dx = leftStickX;
                dy = leftStickY;
            } else if (hatX != 0.0f || hatY != 0.0f) {
                dx = hatX;
                dy = hatY;
            } else {
                if (dpadLeft) dx -= 1.0f;
                if (dpadRight) dx += 1.0f;
                if (dpadUp) dy -= 1.0f;
                if (dpadDown) dy += 1.0f;
                if (dx != 0.0f && dy != 0.0f) {
                    dx *= 0.70710678f;
                    dy *= 0.70710678f;
                }
            }
            fx = dx;
            fy = -dy; // Invert Android Y (-1=up) into GameLogic fpControlTiltY (+1=up)

            float mMagL = (dx * dx) + (dy * dy);
            float mMagR = (rightStickX * rightStickX) + (rightStickY * rightStickY);
            if (mMagR > mMagL) {
                mx = rightStickX;
                my = rightStickY;
            } else {
                mx = dx;
                my = dy;
            }

            rsNormX = rightStickNormX;
            rsNormY = rightStickNormY;
            rsPreMag = rightStickPreDzMag;

            aHeld = (actionAHoldMask != 0);
            aPressed = actionAPressedPending;
            aReleased = actionAReleasedPending;
            actionAPressedPending = false;
            actionAReleasedPending = false;

            fireMod = fireModulePending;
            fireModulePending = false;
            boostMask = boostPendingMask;
            boostPendingMask = 0;
            pauseReq = pauseTogglePending;
            pauseTogglePending = false;
            backReq = menuBackPending;
            menuBackPending = false;
            scrollDelta = hangarScrollPending;
            hangarScrollPending = 0;

            firstToast = toastPendingFirst;
            toastPendingFirst = false;
            calToast = toastPendingCalibrated;
            toastPendingCalibrated = false;
        }

        cachedFlightX = fx;
        cachedFlightY = fy;

        if (doTransientReset) {
            clearFlightClawState();
        }

        if (calToast) {
            toastShowCalibratedVariant = true;
            toastTimerMs = TOAST_CALIBRATED_MS;
        } else if (firstToast) {
            toastShowCalibratedVariant = false;
            toastTimerMs = TOAST_FIRST_DETECT_MS;
        }

        if (pauseReq) {
            long now = System.currentTimeMillis();
            if (now - lastPauseToggleMs >= PAUSE_DEBOUNCE_MS) {
                lastPauseToggleMs = now;
                try {
                    PlatformBridge.togglePauseFromGamepad();
                } catch (Throwable ignored) {
                }
            }
        }

        if (inFlight) {
            cursorVisible = false;
            boolean tearDownCursor = false;
            int tearX = 0;
            int tearY = 0;
            synchronized (STATE_LOCK) {
                if (cursorPointerDown) {
                    cursorPointerDown = false;
                    cursorPressedThisFrame = false;
                    tearDownCursor = true;
                    tearX = clampInt(Math.round(cursorX), 0, Math.max(0, BaseScreen.displayWidth - 1));
                    tearY = clampInt(Math.round(cursorY), 0, Math.max(0, BaseScreen.displayHeight - 1));
                }
            }
            if (tearDownCursor) {
                try {
                    fgolCanvas canvas = fgolCanvas.instance;
                    if (canvas != null) {
                        canvas.pointerReleased(0, tearX, tearY);
                    }
                    fgolCanvas.resetKeys();
                } catch (Throwable ignored) {
                }
            } else if (!wasInFlightLastFrame && gamepadDetected && fgolCanvas.numFingersDown == 0) {
                try {
                    fgolCanvas.resetKeys();
                } catch (Throwable ignored) {
                }
            }

            updateVirtualTouchpadClawFlight(
                    aHeld, aPressed, hasGrabbedObj, grabbedIsAbductee,
                    rsNormX, rsNormY, rsPreMag, dtMs,
                    fpMetresPerPxX, fpMetresPerPxY, fpSwipeSensitivity, fpMaxSwipeSpeed);

            if (fireMod) {
                try {
                    RebornShipSystems.tryFireModuleFromGamepad();
                } catch (Throwable ignored) {
                }
            }
            if ((boostMask & 1) != 0) {
                try {
                    RebornShipSystems.tryTriggerTacticalBoostFromGamepad(0);
                } catch (Throwable ignored) {
                }
            }
            if ((boostMask & 2) != 0) {
                try {
                    RebornShipSystems.tryTriggerTacticalBoostFromGamepad(1);
                } catch (Throwable ignored) {
                }
            }
            if ((boostMask & 4) != 0) {
                try {
                    RebornShipSystems.tryTriggerTacticalBoostFromGamepad(2);
                } catch (Throwable ignored) {
                }
            }
        } else {
            clearFlightClawState();

            int dw = BaseScreen.displayWidth;
            int dh = BaseScreen.displayHeight;
            if (dw <= 0) dw = 480;
            if (dh <= 0) dh = 320;
            if (cursorX < 0.0f || cursorY < 0.0f) {
                cursorX = dw * 0.5f;
                cursorY = dh * 0.5f;
            }

            boolean moved = false;
            if (mx != 0.0f || my != 0.0f) {
                float speedScale = (dw > 520) ? 1.18f : 1.0f;
                float step = (CURSOR_SPEED_PX_PER_SEC * speedScale * dtMs) / 1000.0f;
                cursorX = clampFloat(cursorX + (mx * step), 2.0f, (float) (dw - 3));
                cursorY = clampFloat(cursorY + (my * step), 2.0f, (float) (dh - 3));
                cursorVisible = true;
                cursorIdleMs = 0;
                moved = true;
            } else if (aPressed || aHeld || backReq || scrollDelta != 0) {
                cursorVisible = true;
                cursorIdleMs = 0;
            } else if (cursorVisible) {
                cursorIdleMs += dtMs;
                if (cursorIdleMs >= CURSOR_IDLE_HIDE_MS) {
                    cursorVisible = false;
                }
            }

            int cx = clampInt(Math.round(cursorX), 0, dw - 1);
            int cy = clampInt(Math.round(cursorY), 0, dh - 1);
            try {
                fgolCanvas canvas = fgolCanvas.instance;
                if (canvas != null) {
                    int cursorAction = 0; // 1=press, 2=drag, 3=release, 4=drag+release
                    synchronized (STATE_LOCK) {
                        if (aPressed && !cursorPointerDown) {
                            cursorPointerDown = true;
                            cursorPressedThisFrame = true;
                            cursorAction = 1;
                        } else if (cursorPointerDown) {
                            if (cursorPressedThisFrame) {
                                cursorPressedThisFrame = false;
                                if (!aHeld) {
                                    cursorPointerDown = false;
                                    cursorAction = moved ? 4 : 3;
                                } else if (moved) {
                                    cursorAction = 2;
                                }
                            } else if (!aHeld || aReleased) {
                                cursorPointerDown = false;
                                cursorAction = 3;
                            } else if (moved) {
                                cursorAction = 2;
                            }
                        }
                    }
                    if (cursorAction == 1) {
                        canvas.pointerPressed(0, cx, cy);
                    } else if (cursorAction == 2) {
                        canvas.pointerDragged(0, cx, cy);
                    } else if (cursorAction == 3) {
                        canvas.pointerReleased(0, cx, cy);
                    } else if (cursorAction == 4) {
                        canvas.pointerDragged(0, cx, cy);
                        canvas.pointerReleased(0, cx, cy);
                    }
                }
            } catch (Throwable ignored) {
            }

            if (inUpgrades && scrollDelta != 0) {
                try {
                    PlatformBridge.scrollHangarFromGamepad(scrollDelta);
                } catch (Throwable ignored) {
                }
            }
            if (backReq) {
                try {
                    PlatformBridge.pressBackFromGamepad();
                } catch (Throwable ignored) {
                }
            }
        }

        wasInFlightLastFrame = inFlight;
    }

    /**
     * v6 Touch-Like Continuous-Swing + Spring-Proof 0ms Release Right-Stick Claw Physics.
     * - Empty claw: deploys at mag >= 0.24 (or R2/A) and gently steers 10..24 m/s toward RS;
     *   retracts cleanly on release with only a tight 90ms opposite-axis bounce guard.
     * - Carrying: blends continuous stick-deflection vector (20..76 m/s so rim-hold sustains
     *   high chain aim without ever decaying to 0!) + instantaneous movement whip boost (clamped
     *   to cfpMaxSwipeSpeed = 100 m/s), locks throw velocity against physical spring snap-back,
     *   and releases IMMEDIATELY (0ms lag!) when RS drops < 0.22 or crosses zero from rim.
     * - Clean R2/A: RS centered -> calm straight-down drop (0 m/s); RS aimed -> full-power throw!
     */
    private static void updateVirtualTouchpadClawFlight(
            boolean aHeldRaw,
            boolean aPressed,
            boolean hasGrabbedObj,
            boolean grabbedIsAbductee,
            float rsNormX,
            float rsNormY,
            float rsPreMag,
            int dtMs,
            int fpMetresPerPxX,
            int fpMetresPerPxY,
            int fpSwipeSensitivity,
            int fpMaxSwipeSpeed) {

        flightClockMs += dtMs;
        clawReleasedPending = false;
        buttonThrowPending = false;

        if (fpMaxSwipeSpeed <= 0) {
            fpMaxSwipeSpeed = 6553600; // 100 << 16 fallback
        }
        float maxSpeedMps = fpMaxSwipeSpeed / 65536.0f;

        // 1) Decay timers
        if (tapDeployPulseMs > 0) {
            tapDeployPulseMs -= dtMs;
            if (tapDeployPulseMs < 0) tapDeployPulseMs = 0;
        }
        if (lastAimValid) {
            lastAimAgeMs += dtMs;
            if (lastAimAgeMs > AIM_MEMORY_VALID_MS) {
                lastAimValid = false;
            }
        }

        // Guard menu->flight entry so a held PLAY/RESUME click or menu RS move never leaks into flight
        if (!wasInFlightLastFrame) {
            if (aHeldRaw && !aPressed) {
                suppressABtnUntilRelease = true;
            }
            if (rsPreMag >= RS_TOUCH_DOWN_MAG) {
                armSuppressRsUntilCenter(rsNormX, rsNormY, rsPreMag);
            }
        }

        boolean btnAHeld = aHeldRaw;
        boolean btnAPressedClean = aPressed;
        if (suppressABtnUntilRelease) {
            btnAHeld = false;
            btnAPressedClean = false;
            if (!aHeldRaw) {
                suppressABtnUntilRelease = false;
            }
        }
        if (suppressRsUntilCenter) {
            if (rsPreMag <= RS_CENTER_SETTLE_MAG) {
                suppressRsCenterSettleMs += dtMs;
                if (suppressRsCenterSettleMs >= POST_RELEASE_CENTER_SETTLE_MS) {
                    suppressRsUntilCenter = false;
                    suppressRsCenterSettleMs = 0;
                    if (bounceGuardTimerMs <= 0) {
                        armDirectionalBounceGuard(suppressRsDirX, suppressRsDirY, suppressRsHasDir);
                    }
                }
            } else {
                suppressRsCenterSettleMs = 0;
                if (rsPreMag >= RS_TOUCH_DOWN_MAG) {
                    if (!suppressRsHasDir) {
                        suppressRsDirX = rsNormX / rsPreMag;
                        suppressRsDirY = rsNormY / rsPreMag;
                        suppressRsHasDir = true;
                    } else {
                        float cosHeld = ((rsNormX * suppressRsDirX) + (rsNormY * suppressRsDirY)) / rsPreMag;
                        if (cosHeld >= 0.25f) {
                            suppressRsDirX = rsNormX / rsPreMag;
                            suppressRsDirY = rsNormY / rsPreMag;
                        }
                    }
                }
            }
        }

        // 2) Abduction target: vanilla automatically retracts it into saucer (zero RS swipe torque!)
        if (hasGrabbedObj && grabbedIsAbductee) {
            virtDown = false;
            virtSwipeActive = false;
            virtSwipeVelXFp = 0;
            virtSwipeVelYFp = 0;
            whipBurstVxMps = 0.0f;
            whipBurstVyMps = 0.0f;
            springFreezeActive = false;
            inwardAccumMag = 0.0f;
            peakDeflectMag = 0.0f;
            lockedThrowValid = false;
            tapDeployPulseMs = 0;
            btnDeployActive = false;
            clawHeldForFlight = false;
            prevFrameRsX = rsNormX;
            prevFrameRsY = rsNormY;
            return;
        }

        // 3) Tight 90ms directional opposite-axis bounce guard (zero sluggish 240ms lockout!)
        if (bounceGuardTimerMs > 0) {
            bounceGuardTimerMs -= dtMs;
            if (bounceGuardTimerMs < 0) {
                bounceGuardTimerMs = 0;
            }
            if (bounceGuardTimerMs > 0) {
                if (rsPreMag <= RS_CENTER_SETTLE_MAG) {
                    bounceSawCenter = true;
                    bounceGuardCenterMs += dtMs;
                    if (bounceGuardCenterMs >= POST_RELEASE_CENTER_SETTLE_MS) {
                        bounceGuardTimerMs = 0;
                        bounceGuardCenterMs = 0;
                    }
                } else {
                    bounceGuardCenterMs = 0;
                    int elapsed = POST_RELEASE_BOUNCE_GUARD_MS - bounceGuardTimerMs;
                    boolean inOppositeHemisphere = false;
                    if (bounceHasReleaseDir && rsPreMag > 0.001f) {
                        float cosRel = ((rsNormX * bounceReleaseDirX) + (rsNormY * bounceReleaseDirY)) / rsPreMag;
                        inOppositeHemisphere = (cosRel < -0.25f);
                    }
                    if (inOppositeHemisphere && rsPreMag <= POST_RELEASE_OVERSHOOT_MAX_MAG) {
                        // Active physical opposite spring overshoot still in progress: brief tail absorbs secondary ring
                        if (bounceGuardTimerMs < POST_RELEASE_OPPOSITE_TAIL_MS) {
                            bounceGuardTimerMs = POST_RELEASE_OPPOSITE_TAIL_MS;
                        }
                    } else {
                        float prevBounceMag = hypot2(prevFrameRsX, prevFrameRsY);
                        boolean movingOutward = (rsPreMag > prevBounceMag + 0.03f);
                        if (elapsed >= POST_RELEASE_OVERRIDE_MIN_MS
                                && rsPreMag > POST_RELEASE_OVERSHOOT_MAX_MAG
                                && (bounceSawCenter || movingOutward)) {
                            bounceGuardTimerMs = 0;
                        } else if (!inOppositeHemisphere && bounceSawCenter
                                && elapsed >= POST_RELEASE_OVERRIDE_MIN_MS && rsPreMag >= 0.45f) {
                            bounceGuardTimerMs = 0;
                        }
                    }
                }
            }
        }

        // 4) Track brief pre-overshoot aim memory (solely to prevent opposite spring bounce during R2 tap)
        boolean oppositeAimOvershoot = isOppositeAimOvershoot(rsNormX, rsNormY, rsPreMag);
        if (!oppositeAimOvershoot && !springFreezeActive
                && rsPreMag >= AIM_MEMORY_MIN_MAG && rsPreMag > 0.001f) {
            float ux = rsNormX / rsPreMag;
            float uy = rsNormY / rsPreMag;
            boolean sameDir = lastAimValid && ((ux * lastAimDirX) + (uy * lastAimDirY)) >= 0.50f;
            lastAimDirX = ux;
            lastAimDirY = uy;
            lastAimPeakMag = sameDir ? Math.max(lastAimPeakMag, rsPreMag) : rsPreMag;
            lastAimAgeMs = 0;
            lastAimValid = true;
        }

        // 5) Right-Stick Continuous Swing + Spring-Proof 0ms Release Lifecycle
        boolean carryingThrowable = hasGrabbedObj && !grabbedIsAbductee;
        boolean rsEligible = !suppressRsUntilCenter && (bounceGuardTimerMs <= 0);
        boolean releasedThisFrame = false;
        float engageMag = carryingThrowable ? RS_TOUCH_DOWN_MAG : RS_EMPTY_DOWN_MAG;
        float releaseMag = carryingThrowable ? RS_TOUCH_UP_MAG : RS_EMPTY_UP_MAG;

        if (!virtDown) {
            if (rsEligible && rsPreMag >= engageMag) {
                // Engage RS claw control immediately!
                virtDown = true;
                virtOldRsX = rsNormX;
                virtOldRsY = rsNormY;
                virtOldRsMag = rsPreMag;
                virtLastChangeClockMs = flightClockMs;
                whipBurstVxMps = 0.0f;
                whipBurstVyMps = 0.0f;
                springFreezeActive = false;
                inwardAccumMag = 0.0f;
                peakDeflectMag = rsPreMag;
                float ux = rsNormX / rsPreMag;
                float uy = rsNormY / rsPreMag;
                lastOutwardDirX = ux;
                lastOutwardDirY = uy;
                lockedThrowValid = false;
                lockedThrowVelXFp = 0;
                lockedThrowVelYFp = 0;

                if (carryingThrowable) {
                    // Continuous deflection vector + 1-packet fast-flick kick (handles 30Hz BT flicks!)
                    float baseMps = computeCarryDeflectMps(rsPreMag);
                    float initVx = ux * baseMps;
                    float initVy = uy * baseMps;
                    if (rsPreMag >= RS_THROW_RIM_MAG) {
                        // Fast 1-packet rim jump (e.g. 0 -> 0.95 on 30Hz BT): immediate crisp whip kick
                        float kickMps = Math.min(maxSpeedMps, baseMps + 24.0f);
                        initVx = ux * kickMps;
                        initVy = uy * kickMps;
                    }
                    virtSwipeVelXFp = Math.round(initVx * 65536.0f);
                    virtSwipeVelYFp = Math.round(initVy * 65536.0f);
                    virtSwipeActive = true;
                    if (rsPreMag >= RS_THROW_LOCK_MIN_MAG) {
                        updateLockedThrowVector(ux, uy, rsPreMag, initVx, initVy, maxSpeedMps);
                    }
                } else {
                    // Empty claw: gentle guidance 10..24 m/s so snagging targets is easy & controlled
                    float guideMps = computeEmptyGuideMps(rsPreMag);
                    blendSwipeVelMps(ux * guideMps, uy * guideMps, dtMs, 0.28, fpMaxSwipeSpeed);
                    virtSwipeActive = true;
                }
            } else if (virtSwipeActive) {
                // Stick is at rest: smooth vanilla 70/30 decay to 0
                blendSwipeVelMps(0.0f, 0.0f, dtMs, 0.70, fpMaxSwipeSpeed);
                if (Math.abs(virtSwipeVelXFp) < 16 && Math.abs(virtSwipeVelYFp) < 16) {
                    virtSwipeVelXFp = 0;
                    virtSwipeVelYFp = 0;
                    virtSwipeActive = false;
                }
            }
        } else {
            // RS is actively engaged
            float dxRs = rsNormX - virtOldRsX;
            float dyRs = rsNormY - virtOldRsY;
            float moveDist = hypot2(dxRs, dyRs);
            boolean rsChanged = (moveDist >= RS_MOVE_EPSILON);
            int dtSampleMs = clampInt(flightClockMs - virtLastChangeClockMs, 10, 67);
            float dtSampleSec = dtSampleMs * 0.001f;

            boolean centerLift = (rsPreMag < releaseMag);
            boolean crossZeroFromRim = (peakDeflectMag >= RS_CROSS_ZERO_PREV_MAG || virtOldRsMag >= RS_CROSS_ZERO_PREV_MAG)
                    && (((rsNormX * lastOutwardDirX) + (rsNormY * lastOutwardDirY)) <= 0.0f)
                    && (rsPreMag <= SPRING_OVERSHOOT_MAX_MAG);

            if (centerLift || crossZeroFromRim) {
                // 0ms INSTANT RELEASE — zero returnPending lag!
                virtDown = false;
                releasedThisFrame = true;
                boolean hasDir = (peakDeflectMag >= RS_THROW_LOCK_MIN_MAG)
                        && (lastOutwardDirX != 0.0f || lastOutwardDirY != 0.0f);
                armDirectionalBounceGuard(lastOutwardDirX, lastOutwardDirY, hasDir);

                if (carryingThrowable) {
                    if (lockedThrowValid) {
                        virtSwipeVelXFp = lockedThrowVelXFp;
                        virtSwipeVelYFp = lockedThrowVelYFp;
                        virtSwipeActive = (Math.abs(virtSwipeVelXFp) >= 16 || Math.abs(virtSwipeVelYFp) >= 16);
                    } else {
                        virtSwipeVelXFp = 0;
                        virtSwipeVelYFp = 0;
                        virtSwipeActive = false;
                    }
                } else {
                    // Empty claw retract: decay gentle guidance cleanly to 0
                    blendSwipeVelMps(0.0f, 0.0f, dtMs, 0.70, fpMaxSwipeSpeed);
                    virtSwipeActive = (Math.abs(virtSwipeVelXFp) >= 16 || Math.abs(virtSwipeVelYFp) >= 16);
                }

                whipBurstVxMps = 0.0f;
                whipBurstVyMps = 0.0f;
                springFreezeActive = false;
                inwardAccumMag = 0.0f;
                peakDeflectMag = 0.0f;
                lockedThrowValid = false;
            } else if (!carryingThrowable) {
                // Empty claw active: gentle guidance toward RS (10..24 m/s), zero wild whipping
                float ux = (rsPreMag > 0.001f) ? (rsNormX / rsPreMag) : 0.0f;
                float uy = (rsPreMag > 0.001f) ? (rsNormY / rsPreMag) : 0.0f;
                if (rsPreMag > peakDeflectMag) {
                    peakDeflectMag = rsPreMag;
                }
                if (rsPreMag >= RS_EMPTY_DOWN_MAG) {
                    lastOutwardDirX = ux;
                    lastOutwardDirY = uy;
                }
                float guideMps = computeEmptyGuideMps(rsPreMag);
                blendSwipeVelMps(ux * guideMps, uy * guideMps, dtMs, 0.28, fpMaxSwipeSpeed);
                virtSwipeActive = true;
                if (rsChanged) {
                    virtOldRsX = rsNormX;
                    virtOldRsY = rsNormY;
                    virtOldRsMag = rsPreMag;
                    virtLastChangeClockMs = flightClockMs;
                }
            } else {
                // Carrying an object: CONTINUOUS RIM-HOLD SWING + MOVEMENT WHIP + SPRING-PROOF LOCK!
                float ux = (rsPreMag > 0.001f) ? (rsNormX / rsPreMag) : lastOutwardDirX;
                float uy = (rsPreMag > 0.001f) ? (rsNormY / rsPreMag) : lastOutwardDirY;

                float dMag = rsPreMag - virtOldRsMag;
                float cosInward = 0.0f;
                float radialVel = 0.0f;
                if (rsChanged && virtOldRsMag > 0.05f && moveDist > 0.0001f) {
                    float prevUx = virtOldRsX / virtOldRsMag;
                    float prevUy = virtOldRsY / virtOldRsMag;
                    cosInward = -(((dxRs * prevUx) + (dyRs * prevUy)) / moveDist);
                    radialVel = dMag / dtSampleSec;
                }

                // Detect inward centering-spring snapback (predominantly radial toward 0, never tangential circle whips!)
                boolean straightInward = rsChanged && (dMag < -0.015f) && (cosInward >= RS_SPRING_FREEZE_COS_MIN);
                boolean snapFreezeTrigger = rsChanged && (cosInward >= RS_SPRING_FREEZE_COS_MIN)
                        && (dMag < RS_SPRING_FREEZE_DMAG || radialVel <= SPRING_FREEZE_RADIAL_VEL);

                if (straightInward) {
                    inwardAccumMag += (-dMag);
                    if (snapFreezeTrigger || inwardAccumMag >= 0.12f) {
                        springFreezeActive = true;
                    }
                } else if (rsChanged && (dMag >= RS_THROW_LOCK_DMAG_MIN || cosInward < 0.55f)) {
                    // Actively pushing outward or orbiting around the rim -> unfreeze!
                    springFreezeActive = false;
                    inwardAccumMag = 0.0f;
                }

                if (springFreezeActive) {
                    // SPRING-FREEZE: hold lockedThrowVel steady so inward spring snap NEVER weakens or reverses throw!
                    if (lockedThrowValid) {
                        virtSwipeVelXFp = lockedThrowVelXFp;
                        virtSwipeVelYFp = lockedThrowVelYFp;
                        virtSwipeActive = true;
                    }
                    whipBurstVxMps = 0.0f;
                    whipBurstVyMps = 0.0f;
                } else {
                    // 1) Continuous stick-deflection vector (20..76 m/s — sustains high chain aim on plastic rim!)
                    float baseMps = computeCarryDeflectMps(rsPreMag);
                    float baseVx = ux * baseMps;
                    float baseVy = uy * baseMps;

                    // 2) Instantaneous stick-movement whip boost (30Hz-BT safe decay across 120Hz frames)
                    if (rsChanged) {
                        if (straightInward) {
                            // Never inject backward velocity during slight inward wobble
                            whipBurstVxMps *= 0.5f;
                            whipBurstVyMps *= 0.5f;
                        } else {
                            float rawWhipVx = (dxRs / dtSampleSec) * RS_WHIP_DELTA_GAIN;
                            float rawWhipVy = (dyRs / dtSampleSec) * RS_WHIP_DELTA_GAIN;
                            float wMag = hypot2(rawWhipVx, rawWhipVy);
                            if (wMag > RS_WHIP_DELTA_MAX_MPS && wMag > 0.001f) {
                                float s = RS_WHIP_DELTA_MAX_MPS / wMag;
                                rawWhipVx *= s;
                                rawWhipVy *= s;
                            }
                            whipBurstVxMps = (whipBurstVxMps * 0.35f) + (rawWhipVx * 0.65f);
                            whipBurstVyMps = (whipBurstVyMps * 0.35f) + (rawWhipVy * 0.65f);
                        }
                    } else {
                        int stillAgeMs = flightClockMs - virtLastChangeClockMs;
                        if (stillAgeMs >= RS_WHIP_DECAY_GRACE_MS) {
                            float decay = (float) Math.pow(0.72, (double) dtMs / 16.6666667);
                            whipBurstVxMps *= decay;
                            whipBurstVyMps *= decay;
                            if (Math.abs(whipBurstVxMps) < 0.25f) whipBurstVxMps = 0.0f;
                            if (Math.abs(whipBurstVyMps) < 0.25f) whipBurstVyMps = 0.0f;
                        }
                    }

                    // 3) Combine continuous deflection + whip boost, clamp to cfpMaxSwipeSpeed (100 m/s)
                    float targetVx = baseVx + whipBurstVxMps;
                    float targetVy = baseVy + whipBurstVyMps;
                    float targetMag = hypot2(targetVx, targetVy);
                    if (targetMag > maxSpeedMps && targetMag > 0.001f) {
                        float s = maxSpeedMps / targetMag;
                        targetVx *= s;
                        targetVy *= s;
                    }

                    // Responsive smoothing into live GameLogic.fpSwipeVel
                    blendSwipeVelMps(targetVx, targetVy, dtMs, 0.55, fpMaxSwipeSpeed);
                    virtSwipeActive = true;

                    // 4) Update spring-proof lockedThrowVel while outward or orbiting at mag >= 0.35
                    if (rsPreMag > peakDeflectMag) {
                        peakDeflectMag = rsPreMag;
                    }
                    if (!straightInward && rsPreMag >= RS_THROW_LOCK_MIN_MAG
                            && (!rsChanged || dMag >= RS_THROW_LOCK_DMAG_MIN || cosInward < 0.55f)) {
                        lastOutwardDirX = ux;
                        lastOutwardDirY = uy;
                        updateLockedThrowVector(ux, uy, rsPreMag, targetVx, targetVy, maxSpeedMps);
                    }
                }

                if (rsChanged) {
                    virtOldRsX = rsNormX;
                    virtOldRsY = rsNormY;
                    virtOldRsMag = rsPreMag;
                    virtLastChangeClockMs = flightClockMs;
                }
            }
        }

        // 6) Clean Ergonomic R2 / A Assist (empty deploy; carrying -> calm drop if RS centered, full throw if RS aimed)
        if (carryingThrowable) {
            tapDeployPulseMs = 0;
            if (btnAPressedClean) {
                buttonThrowPending = true;
                suppressABtnUntilRelease = true;
                if (rsPreMag >= RS_TOUCH_DOWN_MAG) {
                    armSuppressRsUntilCenter(rsNormX, rsNormY, rsPreMag);
                }
                btnDeployActive = false;
                boolean wasAimedLocked = lockedThrowValid;
                int savedLockVx = lockedThrowVelXFp;
                int savedLockVy = lockedThrowVelYFp;
                virtDown = false;
                whipBurstVxMps = 0.0f;
                whipBurstVyMps = 0.0f;
                springFreezeActive = false;
                inwardAccumMag = 0.0f;
                peakDeflectMag = 0.0f;
                lockedThrowValid = false;

                if (rsPreMag > 0.05f) {
                    armDirectionalBounceGuard(rsNormX / rsPreMag, rsNormY / rsPreMag, true);
                } else {
                    armDirectionalBounceGuard(0.0f, 0.0f, false);
                }

                // RS actively aimed -> full-power throw along exact RS vector; RS centered -> calm straight-down drop!
                if (oppositeAimOvershoot && lastAimValid) {
                    float aimSpeed = fpMaxSwipeSpeed * 0.92f;
                    virtSwipeVelXFp = Math.round(lastAimDirX * aimSpeed);
                    virtSwipeVelYFp = Math.round(lastAimDirY * aimSpeed);
                    virtSwipeActive = true;
                } else if (rsPreMag >= RS_TOUCH_DOWN_MAG && rsPreMag > 0.001f) {
                    float aimX = rsNormX / rsPreMag;
                    float aimY = rsNormY / rsPreMag;
                    float aimSpeed = fpMaxSwipeSpeed * 0.92f;
                    int aimVx = Math.round(aimX * aimSpeed);
                    int aimVy = Math.round(aimY * aimSpeed);
                    if (wasAimedLocked) {
                        double lockSq = ((double) savedLockVx * savedLockVx) + ((double) savedLockVy * savedLockVy);
                        double aimSq = ((double) aimVx * aimVx) + ((double) aimVy * aimVy);
                        double dot = ((double) savedLockVx * aimX) + ((double) savedLockVy * aimY);
                        if (lockSq > aimSq && dot > 0.0) {
                            aimVx = savedLockVx;
                            aimVy = savedLockVy;
                        }
                    }
                    virtSwipeVelXFp = aimVx;
                    virtSwipeVelYFp = aimVy;
                    virtSwipeActive = true;
                } else {
                    // RS centered -> clean calm straight-down drop (fpSwipeVel = 0)!
                    virtSwipeVelXFp = 0;
                    virtSwipeVelYFp = 0;
                    virtSwipeActive = false;
                }
            } else if (btnDeployActive && !btnAHeld) {
                // Releasing the R2/A button held during grab emits vanilla firstRelease lift
                btnDeployActive = false;
                if (!virtDown) {
                    releasedThisFrame = true;
                }
            }
        } else {
            // Digital R2/A empty-claw deploy is NEVER gated by analog RS bounce guard!
            if (btnAPressedClean) {
                tapDeployPulseMs = TAP_DEPLOY_PULSE_MS;
            }
            boolean wantBtnDeploy = btnAHeld || (tapDeployPulseMs > 0);
            if (btnDeployActive && !wantBtnDeploy && !virtDown) {
                releasedThisFrame = true;
            }
            btnDeployActive = wantBtnDeploy;
        }

        clawHeldForFlight = virtDown || btnDeployActive;
        clawReleasedPending = releasedThisFrame && !buttonThrowPending;
        prevFrameRsX = rsNormX;
        prevFrameRsY = rsNormY;
    }

    private static float computeEmptyGuideMps(float rsMag) {
        float t = clampFloat((rsMag - RS_EMPTY_DOWN_MAG) / (1.0f - RS_EMPTY_DOWN_MAG), 0.0f, 1.0f);
        return RS_EMPTY_MIN_MPS + ((RS_EMPTY_MAX_MPS - RS_EMPTY_MIN_MPS) * t);
    }

    private static float computeCarryDeflectMps(float rsMag) {
        float t = clampFloat((rsMag - RS_TOUCH_DOWN_MAG) / (1.0f - RS_TOUCH_DOWN_MAG), 0.0f, 1.0f);
        return RS_CARRY_DEFLECT_MIN_MPS + ((RS_CARRY_DEFLECT_MAX_MPS - RS_CARRY_DEFLECT_MIN_MPS) * t);
    }

    private static void updateLockedThrowVector(
            float ux, float uy, float rsMag,
            float targetVxMps, float targetVyMps, float maxSpeedMps) {
        float vx = targetVxMps;
        float vy = targetVyMps;
        float spd = hypot2(vx, vy);
        float minSpd;
        if (rsMag >= RS_THROW_RIM_MAG) {
            minSpd = RS_THROW_RIM_MIN_MPS;
        } else {
            float rimT = clampFloat((rsMag - RS_THROW_LOCK_MIN_MAG) / (RS_THROW_RIM_MAG - RS_THROW_LOCK_MIN_MAG), 0.0f, 1.0f);
            minSpd = 34.0f + ((RS_THROW_RIM_MIN_MPS - 34.0f) * rimT);
        }
        if (spd < minSpd) {
            if (spd > 1.0f) {
                float s = minSpd / spd;
                vx *= s;
                vy *= s;
            } else {
                vx = ux * minSpd;
                vy = uy * minSpd;
            }
            spd = minSpd;
        }
        if (spd > maxSpeedMps && spd > 0.001f) {
            float s = maxSpeedMps / spd;
            vx *= s;
            vy *= s;
        }
        lockedThrowVelXFp = Math.round(vx * 65536.0f);
        lockedThrowVelYFp = Math.round(vy * 65536.0f);
        lockedThrowValid = true;
    }

    private static void blendSwipeVelMps(float targetVxMps, float targetVyMps, int dtMs, double keepAt60Hz, int fpMaxSwipeSpeed) {
        double keep = Math.pow(keepAt60Hz, (double) clampInt(dtMs, 4, 67) / 16.6666667);
        double add = 1.0 - keep;
        int targetVxFp = Math.round(targetVxMps * 65536.0f);
        int targetVyFp = Math.round(targetVyMps * 65536.0f);
        int nextVx = (int) Math.round((virtSwipeVelXFp * keep) + (targetVxFp * add));
        int nextVy = (int) Math.round((virtSwipeVelYFp * keep) + (targetVyFp * add));
        if (nextVx > -16 && nextVx < 16 && nextVy > -16 && nextVy < 16) {
            virtSwipeVelXFp = 0;
            virtSwipeVelYFp = 0;
            return;
        }
        double mag = Math.sqrt(((double) nextVx * nextVx) + ((double) nextVy * nextVy));
        if (mag > (double) fpMaxSwipeSpeed && mag > 1.0) {
            double s = (double) fpMaxSwipeSpeed / mag;
            nextVx = (int) Math.round(nextVx * s);
            nextVy = (int) Math.round(nextVy * s);
        }
        virtSwipeVelXFp = nextVx;
        virtSwipeVelYFp = nextVy;
    }

    private static void armSuppressRsUntilCenter(float rsNormX, float rsNormY, float rsPreMag) {
        suppressRsUntilCenter = true;
        suppressRsCenterSettleMs = 0;
        if (rsPreMag > 0.05f) {
            suppressRsDirX = rsNormX / rsPreMag;
            suppressRsDirY = rsNormY / rsPreMag;
            suppressRsHasDir = true;
        } else {
            suppressRsDirX = 0.0f;
            suppressRsDirY = 0.0f;
            suppressRsHasDir = false;
        }
    }

    private static void armDirectionalBounceGuard(float dirX, float dirY, boolean hasDir) {
        bounceGuardTimerMs = POST_RELEASE_BOUNCE_GUARD_MS;
        bounceGuardCenterMs = 0;
        bounceSawCenter = false;
        bounceReleaseDirX = dirX;
        bounceReleaseDirY = dirY;
        bounceHasReleaseDir = hasDir;
    }

    private static boolean isOppositeAimOvershoot(float rsNormX, float rsNormY, float rsPreMag) {
        if (!lastAimValid || lastAimAgeMs > AIM_MEMORY_VALID_MS || lastAimPeakMag < 0.65f) {
            return false;
        }
        if (rsPreMag <= 0.001f || rsPreMag >= SPRING_OVERSHOOT_MAX_MAG) {
            return false;
        }
        float cosPrev = ((rsNormX * lastAimDirX) + (rsNormY * lastAimDirY)) / rsPreMag;
        return cosPrev <= OVERSHOOT_CANCEL_COS;
    }

    // =========================================================================
    // GL-THREAD OVERLAY RENDERING (VIRTUAL CURSOR + CONTROLS / CALIBRATION TOAST)
    // =========================================================================

    public static void paintOverlay(fgolGraphics g, boolean inFlight) {
        if (g == null) {
            return;
        }
        if (inFlight) {
            cursorVisible = false;
        }
        int dw = BaseScreen.displayWidth;
        int dh = BaseScreen.displayHeight;
        if (dw <= 0 || dh <= 0) {
            return;
        }

        boolean showToast = (toastTimerMs > 0);
        boolean showCursor = (!inFlight && cursorVisible);
        if (!showToast && !showCursor) {
            return;
        }
        RebornGfx.resetGraphicsState(g);
        if (showToast) {
            paintToast(g, dw, dh, inFlight);
        }
        if (showCursor) {
            paintCursor(g, dw, dh);
        }
        RebornGfx.resetGraphicsState(g);
    }

    private static void paintCursor(fgolGraphics g, int dw, int dh) {
        int cx = clampInt(Math.round(cursorX), 0, dw - 1);
        int cy = clampInt(Math.round(cursorY), 0, dh - 1);

        int pulsePhase = (cursorPulseMs < 1000) ? cursorPulseMs : (2000 - cursorPulseMs);
        int haloAlpha = 70 + ((pulsePhase * 65) / 1000);
        boolean pressed = cursorPointerDown;

        int armLen = pressed ? 5 : 7;
        int gap = pressed ? 2 : 3;
        int haloRadius = pressed ? 7 : 9;
        int accentRgb = pressed ? 0xFFE040 : 0x00F0FF;

        g.setColor((haloAlpha << 24) | accentRgb);
        g.fillRect(cx - haloRadius, cy - 2, (haloRadius * 2) + 1, 5);
        g.fillRect(cx - 2, cy - haloRadius, 5, (haloRadius * 2) + 1);
        g.drawRect(cx - haloRadius + 2, cy - haloRadius + 2, (haloRadius - 2) * 2, (haloRadius - 2) * 2);

        g.setColor(0xDD001420);
        g.fillRect(cx - gap - armLen - 1, cy - 2, armLen + 2, 5);
        g.fillRect(cx + gap, cy - 2, armLen + 2, 5);
        g.fillRect(cx - 2, cy - gap - armLen - 1, 5, armLen + 2);
        g.fillRect(cx - 2, cy + gap, 5, armLen + 2);

        g.setColor(0xFF000000 | accentRgb);
        g.fillRect(cx - gap - armLen, cy - 1, armLen, 3);
        g.fillRect(cx + gap + 1, cy - 1, armLen, 3);
        g.fillRect(cx - 1, cy - gap - armLen, 3, armLen);
        g.fillRect(cx - 1, cy + gap + 1, 3, armLen);

        g.setColor(0xFFFFFFFF);
        g.fillRect(cx - 1, cy - 1, 3, 3);
    }

    private static void paintToast(fgolGraphics g, int dw, int dh, boolean inFlight) {
        BitmapFont font = FrontEnd.fontSmall;
        if (font == null) {
            return;
        }
        String line1 = toastShowCalibratedVariant ? CAL_LINE_1 : DETECT_LINE_1;
        String line2 = toastShowCalibratedVariant ? CAL_LINE_2 : DETECT_LINE_2;

        int sl = RebornDisplayAudio.getSafeLeft();
        int sr = RebornDisplayAudio.getSafeRight();
        int st = RebornDisplayAudio.getSafeTop();
        int safeW = dw - sl - sr;
        if (safeW < 280) {
            safeW = dw;
            sl = 0;
        }

        int scale = 49152; // ~0.75x compact top pill (~24px tall, zero WorldRadar/Boss overlap)
        int saveScale = font.fpScale;
        font.fpScale = scale;
        int w1 = font.getTextWidth(line1);
        int w2 = font.getTextWidth(line2);
        int fh = font.getFontHeight();
        int maxTextW = (w1 > w2) ? w1 : w2;
        if (maxTextW > safeW - 16 && maxTextW > 0) {
            scale = (scale * (safeW - 16)) / maxTextW;
            if (scale < 32768) scale = 32768;
            font.fpScale = scale;
            w1 = font.getTextWidth(line1);
            w2 = font.getTextWidth(line2);
            fh = font.getFontHeight();
            maxTextW = (w1 > w2) ? w1 : w2;
        }
        font.fpScale = saveScale;

        int padX = 6;
        int padY = 2;
        int lineGap = 1;
        int boxW = maxTextW + (padX * 2);
        int boxH = (fh * 2) + lineGap + (padY * 2);
        int bx = sl + ((safeW - boxW) / 2);
        int by;
        if (inFlight) {
            boolean bossActive = false;
            try {
                bossActive = RebornBosses.isBossActive();
            } catch (Throwable ignored) {
            }
            by = bossActive ? (st + 66) : (st + 42);
        } else {
            // Menus / Hangar / Map: clears Hangar Row 0 & Map bottom dossier cleanly
            by = st + 56;
        }
        if (by < st + 4) {
            by = st + 4;
        }
        if (by + boxH > dh - 4) {
            by = Math.max(4, dh - boxH - 4);
        }

        int alpha = (toastTimerMs < 500) ? ((toastTimerMs * 255) / 500) : 255;
        int accentArgb = 0xFF000000 | (toastShowCalibratedVariant ? 0x38FF9C : 0x00E5FF);

        try {
            RebornUiPanel.drawArcadePanel(g, bx, by, boxW, boxH, 3, accentArgb, alpha, false);
        } catch (Throwable ignored) {
            int bgAlpha = (alpha * 204) / 255;
            g.setColor((bgAlpha << 24) | 0x061626);
            g.fillRect(bx, by, boxW, boxH);
            g.setColor((alpha << 24) | (accentArgb & 0x00FFFFFF));
            g.drawRect(bx, by, boxW - 1, boxH - 1);
        }

        hudClip.x0 = (short) bx;
        hudClip.y0 = (short) by;
        hudClip.w = (short) boxW;
        hudClip.h = (short) boxH;

        int tx1 = bx + ((boxW - w1) / 2);
        int tx2 = bx + ((boxW - w2) / 2);
        int ty1 = by + padY;
        int ty2 = ty1 + fh + lineGap;

        g.setBlendColor((alpha << 24) | (toastShowCalibratedVariant ? 0x5AFFB0 : 0x00F0FF));
        font.drawTextWithScale(g, line1, tx1, ty1, hudClip, scale);
        g.setBlendColor((alpha << 24) | 0xE6F7FF);
        font.drawTextWithScale(g, line2, tx2, ty2, hudClip, scale);
        g.setBlendColor(-1);
    }

    // =========================================================================
    // DEVICE DETECTION, CALIBRATION & AXIS MATH HELPERS
    // =========================================================================

    private static boolean isFlightActiveSafe() {
        if (inFlightCached) {
            return true;
        }
        try {
            return PlatformBridge.isInActiveFlight();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void recordActiveGamepadIdentity(InputDevice dev, int devId) {
        if (devId != Integer.MIN_VALUE) {
            activeGamepadDeviceId = devId;
        }
        if (dev != null) {
            try {
                String n = dev.getName();
                if (n != null && n.length() > 0) {
                    activeGamepadName = n;
                }
                int vp = (dev.getVendorId() << 16) | (dev.getProductId() & 0xFFFF);
                if (vp != 0) {
                    activeGamepadVidPid = vp;
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static boolean isFromGamepadDevice(InputEvent ev) {
        if (ev == null) {
            return false;
        }
        int src = ev.getSource();
        if (((src & InputDevice.SOURCE_CLASS_JOYSTICK) != 0)
                || ev.isFromSource(InputDevice.SOURCE_JOYSTICK)
                || ev.isFromSource(InputDevice.SOURCE_GAMEPAD)
                || ev.isFromSource(InputDevice.SOURCE_DPAD)) {
            return true;
        }
        if (activeGamepadDeviceId != Integer.MIN_VALUE && ev.getDeviceId() == activeGamepadDeviceId) {
            return true;
        }
        return isGamepadRelatedDevice(ev.getDevice());
    }

    private static boolean isGamepadRelatedDevice(InputDevice dev) {
        if (dev == null) {
            return false;
        }
        try {
            int dsrc = dev.getSources();
            if (((dsrc & InputDevice.SOURCE_CLASS_JOYSTICK) != 0)
                    || ((dsrc & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD)
                    || ((dsrc & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK)) {
                return true;
            }
            if (activeGamepadDeviceId != Integer.MIN_VALUE && dev.getId() == activeGamepadDeviceId) {
                return true;
            }
            String activeName = activeGamepadName;
            if (activeName != null) {
                String name = dev.getName();
                if (name != null) {
                    if (name.equals(activeName)
                            || (activeName.length() >= 4 && name.startsWith(activeName))
                            || (name.length() >= 4 && activeName.startsWith(name))) {
                        return true;
                    }
                }
            }
            int activeVp = activeGamepadVidPid;
            if (activeVp != 0) {
                int vp = (dev.getVendorId() << 16) | (dev.getProductId() & 0xFFFF);
                if (vp == activeVp) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static void initDeviceCalibrationLocked(
            InputDevice dev,
            int devId,
            float rawLX, float rawLY,
            float rawZ, float rawRZ,
            float rawRX, float rawRY,
            boolean hasZRange, boolean hasRRange,
            boolean zUnipolar, boolean rUnipolar) {

        calibratedDeviceId = devId;
        calibratedDeviceKey = buildDeviceKey(dev);

        zPairUnipolarBlocked = zUnipolar;
        rxPairUnipolarBlocked = rUnipolar;
        boolean zExtreme = (Math.abs(rawZ) > EXTREME_RESTING_THRESHOLD || Math.abs(rawRZ) > EXTREME_RESTING_THRESHOLD);
        boolean rExtreme = (Math.abs(rawRX) > EXTREME_RESTING_THRESHOLD || Math.abs(rawRY) > EXTREME_RESTING_THRESHOLD);
        boolean zBothNegOne = (rawZ < -0.95f && rawRZ < -0.95f);
        boolean rBothNegOne = (rawRX < -0.95f && rawRY < -0.95f);
        zPairBlockedByExtreme = zExtreme && (!hasZRange || hasRRange || zBothNegOne);
        rxPairBlockedByExtreme = rExtreme && (!hasRRange || hasZRange || rBothNegOne);

        if (loadCalibrationFromPrefsLocked(calibratedDeviceKey)) {
            return;
        }

        centerLX = 0.0f;
        centerLY = 0.0f;
        centerZ = 0.0f;
        centerRZ = 0.0f;
        centerRX = 0.0f;
        centerRY = 0.0f;

        if (Math.abs(rawLX) <= EXTREME_RESTING_THRESHOLD && Math.abs(rawLY) <= EXTREME_RESTING_THRESHOLD
                && hypot2(rawLX, rawLY) < AUTO_ZERO_MAX_HYPOT) {
            centerLX = clampCenter(rawLX);
            centerLY = clampCenter(rawLY);
        }
        if (hasZRange && !zPairBlockedByExtreme && !zPairUnipolarBlocked && hypot2(rawZ, rawRZ) < AUTO_ZERO_MAX_HYPOT) {
            centerZ = clampCenter(rawZ);
            centerRZ = clampCenter(rawRZ);
        }
        if (hasRRange && !rxPairBlockedByExtreme && !rxPairUnipolarBlocked && hypot2(rawRX, rawRY) < AUTO_ZERO_MAX_HYPOT) {
            centerRX = clampCenter(rawRX);
            centerRY = clampCenter(rawRY);
        }
    }

    private static void recalibrateCurrentSticksLocked() {
        if (Math.abs(lastRawLX) <= EXTREME_RESTING_THRESHOLD && Math.abs(lastRawLY) <= EXTREME_RESTING_THRESHOLD) {
            centerLX = clampCenter(lastRawLX);
            centerLY = clampCenter(lastRawLY);
        }
        if (!zPairUnipolarBlocked
                && Math.abs(lastRawZ) <= EXTREME_RESTING_THRESHOLD
                && Math.abs(lastRawRZ) <= EXTREME_RESTING_THRESHOLD) {
            centerZ = clampCenter(lastRawZ);
            centerRZ = clampCenter(lastRawRZ);
            zPairBlockedByExtreme = false;
        }
        if (!rxPairUnipolarBlocked
                && Math.abs(lastRawRX) <= EXTREME_RESTING_THRESHOLD
                && Math.abs(lastRawRY) <= EXTREME_RESTING_THRESHOLD) {
            centerRX = clampCenter(lastRawRX);
            centerRY = clampCenter(lastRawRY);
            rxPairBlockedByExtreme = false;
        }

        leftStickX = 0.0f;
        leftStickY = 0.0f;
        rightStickX = 0.0f;
        rightStickY = 0.0f;
        rightStickNormX = 0.0f;
        rightStickNormY = 0.0f;
        rightStickPreDzMag = 0.0f;
        cachedFlightX = 0.0f;
        cachedFlightY = 0.0f;
        toastPendingCalibrated = true;
    }

    private static boolean loadCalibrationFromPrefsLocked(String key) {
        if (tryLoadCalibrationFromStoreLocked(CAL_PREFS_NAME, key)) {
            return true;
        }
        // Seamless one-way fallback from legacy v4/v5 Ritmix GP-030BT calibration
        return tryLoadCalibrationFromStoreLocked(LEGACY_CAL_PREFS_NAME, key);
    }

    private static boolean tryLoadCalibrationFromStoreLocked(String prefsName, String key) {
        try {
            Host host = Host.instance;
            if (host == null || key == null) {
                return false;
            }
            SharedPreferences prefs = host.getSharedPreferences(prefsName, Context.MODE_PRIVATE);
            String p = sanitizePrefPrefix(key);
            if (!prefs.getBoolean(p + "saved", false)) {
                return false;
            }
            centerLX = clampCenter(prefs.getFloat(p + "cLX", 0.0f));
            centerLY = clampCenter(prefs.getFloat(p + "cLY", 0.0f));
            centerZ = clampCenter(prefs.getFloat(p + "cZ", 0.0f));
            centerRZ = clampCenter(prefs.getFloat(p + "cRZ", 0.0f));
            centerRX = clampCenter(prefs.getFloat(p + "cRX", 0.0f));
            centerRY = clampCenter(prefs.getFloat(p + "cRY", 0.0f));
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void saveCalibrationToPrefs(
            String key,
            float cLX, float cLY,
            float cZ, float cRZ,
            float cRX, float cRY) {
        try {
            Host host = Host.instance;
            if (host == null || key == null) {
                return;
            }
            SharedPreferences prefs = host.getSharedPreferences(CAL_PREFS_NAME, Context.MODE_PRIVATE);
            String p = sanitizePrefPrefix(key);
            prefs.edit()
                    .putBoolean(p + "saved", true)
                    .putFloat(p + "cLX", cLX)
                    .putFloat(p + "cLY", cLY)
                    .putFloat(p + "cZ", cZ)
                    .putFloat(p + "cRZ", cRZ)
                    .putFloat(p + "cRX", cRX)
                    .putFloat(p + "cRY", cRY)
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    private static String buildDeviceKey(InputDevice dev) {
        if (dev == null) {
            return "default";
        }
        try {
            String desc = dev.getDescriptor();
            if (desc != null && desc.length() > 0) {
                return desc;
            }
            String name = dev.getName();
            if (name != null && name.length() > 0) {
                return name;
            }
            return "v" + dev.getVendorId() + "p" + dev.getProductId();
        } catch (Throwable ignored) {
            return "default";
        }
    }

    private static String sanitizePrefPrefix(String key) {
        int h = key.hashCode();
        return "d" + Integer.toHexString(h) + "_";
    }

    private static boolean hasBipolarAxisRange(InputDevice dev, int axis, int src) {
        if (dev == null) {
            return false;
        }
        InputDevice.MotionRange r = dev.getMotionRange(axis, InputDevice.SOURCE_JOYSTICK);
        if (r == null) {
            r = dev.getMotionRange(axis, src);
        }
        return r != null && r.getMin() <= -0.5f && r.getMax() >= 0.5f;
    }

    private static boolean isUnipolarAxisRange(InputDevice dev, int axis, int src) {
        if (dev == null) {
            return false;
        }
        InputDevice.MotionRange r = dev.getMotionRange(axis, InputDevice.SOURCE_JOYSTICK);
        if (r == null) {
            r = dev.getMotionRange(axis, src);
        }
        return r != null && (r.getMin() > -0.5f || r.getMax() < 0.5f);
    }

    private static float getStickDeadzone(InputDevice dev, int axisX, int axisY, int src) {
        float dz = STICK_DEADZONE;
        if (dev != null) {
            InputDevice.MotionRange rx = dev.getMotionRange(axisX, InputDevice.SOURCE_JOYSTICK);
            if (rx == null) rx = dev.getMotionRange(axisX, src);
            if (rx != null && rx.getFlat() > dz) {
                dz = rx.getFlat();
            }
            InputDevice.MotionRange ry = dev.getMotionRange(axisY, InputDevice.SOURCE_JOYSTICK);
            if (ry == null) ry = dev.getMotionRange(axisY, src);
            if (ry != null && ry.getFlat() > dz) {
                dz = ry.getFlat();
            }
        }
        if (dz > MAX_FLAT_DEADZONE) {
            dz = MAX_FLAT_DEADZONE;
        }
        return dz;
    }

    private static float normalizeCalibratedAxis(float raw, float center) {
        float delta = raw - center;
        float span = (delta >= 0.0f) ? (1.0f - center) : (1.0f + center);
        if (span < MIN_ASYM_SPAN) {
            span = MIN_ASYM_SPAN;
        }
        return clampFloat(delta / span, -1.0f, 1.0f);
    }

    private static void applyRadialDeadzoneAndCurve(float x, float y, float deadzone, float[] out) {
        float mag = hypot2(x, y);
        if (mag <= deadzone || mag <= 0.0001f) {
            out[0] = 0.0f;
            out[1] = 0.0f;
            return;
        }
        float t = (mag - deadzone) / (1.0f - deadzone);
        if (t > 1.0f) {
            t = 1.0f;
        }
        float curved = t * (0.65f + (0.35f * t));
        float scale = curved / mag;
        out[0] = clampFloat(x * scale, -1.0f, 1.0f);
        out[1] = clampFloat(y * scale, -1.0f, 1.0f);
    }

    private static void markGamepadActiveLocked() {
        gamepadFlightLatched = true;
        if (!gamepadDetected) {
            gamepadDetected = true;
            toastPendingFirst = true;
        }
    }

    private static void setActionABitLocked(int bit, boolean pressed) {
        int prev = actionAHoldMask;
        if (pressed) {
            actionAHoldMask |= bit;
            if (prev == 0 && actionAHoldMask != 0) {
                actionAPressedPending = true;
            }
        } else {
            actionAHoldMask &= ~bit;
            if (prev != 0 && actionAHoldMask == 0) {
                actionAReleasedPending = true;
            }
        }
    }

    private static void setTriggerL2BitLocked(int bit, boolean pressed) {
        int prev = triggerL2HoldMask;
        if (pressed) {
            triggerL2HoldMask |= bit;
            if (prev == 0 && triggerL2HoldMask != 0) {
                boostPendingMask |= (1 << 2);
                hangarScrollPending -= 56;
            }
        } else {
            triggerL2HoldMask &= ~bit;
        }
    }

    private static float clampCenter(float v) {
        return clampFloat(v, -MAX_CENTER_CLAMP, MAX_CENTER_CLAMP);
    }

    private static float hypot2(float x, float y) {
        return (float) Math.sqrt((x * x) + (y * y));
    }

    private static float clampFloat(float v, float lo, float hi) {
        if (v < lo) return lo;
        if (v > hi) return hi;
        return v;
    }

    private static int clampInt(int v, int lo, int hi) {
        if (v < lo) return lo;
        if (v > hi) return hi;
        return v;
    }
}
