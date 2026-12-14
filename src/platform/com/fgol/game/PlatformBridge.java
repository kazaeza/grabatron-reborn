package com.fgol.game;

import com.fgol.lib.gfx.BaseScreen;
import com.fgol.lib.gfx.ClipRect;
import com.fgol.lib.gui.control.GuiContainer;
import com.fgol.lib.gui.control.GuiControl;
import com.fgol.lib.gui.layout.CellLayout;
import com.fgol.lib.gui.layout.ScreenLayout;
import com.fgol.lib.gui.layout.ScreenStack;
import com.fgol.lib.sys.VecMath;
import com.fgol.platform.graphics.fgolGraphics;
import com.fgol.platform.graphics.fgolImage;
import com.fgol.platform.system.Host;
import com.fgol.platform.system.SoundBank;
import com.fgol.reborn.CampaignManager;
import com.fgol.reborn.RebornDisplayAudio;
import com.fgol.reborn.RebornGamepad;
import com.fgol.reborn.RebornGfx;
import com.fgol.reborn.RebornShipSystems;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;

/**
 * Grabatron: REBORN - Package-private bridge in com.fgol.game for:
 * 1. Safe-area insets & widescreen layout fixes (GameScreen, GameOverScreen lit-band cover crop,
 *    FrontEnd, 6-ship ScreenUpgrades Hangar Row 1, MapScreen, TipScreen).
 * 2. Native Bluetooth Gamepad bridge (flight tilt override, True 1:1 Virtual Touchpad Right-Stick
 *    claw & swipe velocity, pause/back/scroll, virtual cursor & toast overlay).
 * 3. Bulletproof atomic synchronized options.bin + options.bin.bak save/load persistence with
 *    null-safe GameScreen.game handling.
 */
public final class PlatformBridge {

    public static final int NUM_SAVE_SLOTS = 3;

    private static final String ACTIVE_SLOT_FILE = "reborn_active_slot.dat";
    private static final String ACTIVE_SLOT_TMP_FILE = "reborn_active_slot.dat.tmp";
    private static final int ACTIVE_SLOT_MAGIC = 0x5242534C; // "RBSL"
    private static final int GLOBAL_PREFS_VALID_BIT = 0x00000100;
    private static final int GLOBAL_PREF_SOUND_BIT = 0x00000001;
    private static final int GLOBAL_PREF_MUSIC_BIT = 0x00000002;
    private static final int GLOBAL_PREF_VIBRATION_BIT = 0x00000004;
    private static final int GLOBAL_PREF_DPAD_BIT = 0x00000008;
    private static final int GLOBAL_PREF_FB_BIT = 0x00000010;
    private static final int DEFAULT_GLOBAL_PREF_FLAGS =
            GLOBAL_PREF_SOUND_BIT | GLOBAL_PREF_MUSIC_BIT | GLOBAL_PREF_VIBRATION_BIT;

    private static final String OPTIONS_FILE = "options.bin";
    private static final String OPTIONS_TMP_FILE = "options.bin.tmp";
    private static final String OPTIONS_BAK_FILE = "options.bin.bak";
    private static final String OPTIONS_BAK_TMP_FILE = "options.bin.bak.tmp";
    private static final int MIN_VALID_OPTIONS_BYTES = 32;

    private static final String[] SLOT_WIPE_BASE_FILES = {
        "options.bin",
        "options.bin.bak",
        "options.bin.tmp",
        "options.bin.bak.tmp",
        "missions.bin",
        "missions.bin.tmp",
        "savegame.bin",
        "savegame.bin.tmp",
        "reborn_runstate.bin",
        "reborn_runstate.bin.tmp",
        "reborn_campaign.bin",
        "reborn_campaign.bin.bak",
        "reborn_campaign.bin.tmp",
        "reborn_campaign.bin.bak.tmp",
        "reborn_ops.bin",
        "reborn_ops.bin.bak",
        "reborn_ops.bin.tmp",
        "reborn_ops.bin.bak.tmp",
        "reborn_ops_runstate.bin",
        "reborn_ops_runstate.bin.tmp"
    };

    private static final Object OPTIONS_IO_LOCK = new Object();
    private static volatile boolean optionsLoadedOnce = false;
    private static int cachedControlSensitivity = 0;
    private static int activeSaveSlot = 0;
    private static boolean activeSlotLoadedOnce = false;
    private static File activeSlotLoadedDir = null;
    private static boolean globalPrefsStored = false;
    private static int globalPrefBits = GLOBAL_PREFS_VALID_BIT | DEFAULT_GLOBAL_PREF_FLAGS;
    private static boolean reflectionLookedUp = false;
    private static Field fieldShipPowerups = null;
    private static Field fieldShipUpgrades = null;

    private static CellLayout cachedMainLayout = null;
    private static boolean rsSwipeOwned = false;
    private static long lastGamepadClockNs = 0L;
    private static int boostTouchSuppressPointerMask = 0;

    private PlatformBridge() {
    }

    /**
     * Triggers a short Android Vibrator haptic pulse honoring FrontEnd.vibration.
     * Safe on Android 16 (Pixel 10 Pro), API 24-35, and headless JVM tests (clean no-op).
     */
    public static void triggerHaptic(int durationMs) {
        if (!FrontEnd.vibration || durationMs <= 0) {
            return;
        }
        int clamped = durationMs > 250 ? 250 : durationMs;
        try {
            RebornDisplayAudio.triggerHapticPulse(clamped);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Treats boss grabbable satellite proxies (Drones / Relay Pods / Monolith Shards) strictly
     * as normal throwable projectiles — NEVER as abduction targets — so native claw clamp and
     * Ritmix GP-030BT whip-slingshot physics work 100% cleanly on boss setpieces.
     */
    private static boolean isGrabbedObjAbductee(GameObj obj) {
        if (obj == null) {
            return false;
        }
        try {
            if (BossBridge.isBossProxyObj(obj)) {
                obj.isAbductionTarget = false;
                return false;
            }
        } catch (Throwable ignored) {
        }
        return obj.isAbductionTarget;
    }

    /**
     * Called at the end of BaseScreen.sizeChanged(int w, int h) (runs on GL thread).
     */
    public static void onDisplaySizeChanged() {
        GameScreen.displayWidth = BaseScreen.displayWidth;
        GameScreen.displayHeight = BaseScreen.displayHeight;
        RebornDisplayAudio.markHudLayoutDirty();
    }

    /**
     * Called once per frame at the top of FrontEnd.process() (GL thread).
     * Drives RebornGamepad per-frame logic (including live claw inertia speed) and re-layouts
     * active HUD/menu whenever display size or cutout insets change.
     */
    public static void syncSafeLayoutIfNeeded() {
        try {
            boolean inFlight = isInActiveFlight();
            boolean inUpgrades = (!inFlight
                    && FrontEnd.currentDialog == null
                    && FrontEnd.currentContainer == FrontEnd.screenUpgrades
                    && FrontEnd.screenUpgrades != null);
            boolean hasGrabbedObj = false;
            boolean grabbedIsAbductee = false;
            float clawRelSpeedMps = 0.0f;
            if (inFlight && GameLogic.player != null && GameLogic.player.grabbedObj != null) {
                hasGrabbedObj = true;
                grabbedIsAbductee = isGrabbedObjAbductee(GameLogic.player.grabbedObj);
                if (GameLogic.player.fpVelClaw != null && GameLogic.player.fpVel != null) {
                    float vx = (GameLogic.player.fpVelClaw[0] - GameLogic.player.fpVel[0]) * (1.0f / 65536.0f);
                    float vy = (GameLogic.player.fpVelClaw[1] - GameLogic.player.fpVel[1]) * (1.0f / 65536.0f);
                    clawRelSpeedMps = (float) Math.sqrt((vx * vx) + (vy * vy));
                }
            }
            if (inFlight) {
                if ((boostTouchSuppressPointerMask & 1) != 0
                        && !BaseScreen.keysDown(256) && !BaseScreen.keysReleased(256)) {
                    boostTouchSuppressPointerMask &= ~1;
                }
                if ((boostTouchSuppressPointerMask & 2) != 0
                        && !BaseScreen.keysDown(512) && !BaseScreen.keysReleased(512)) {
                    boostTouchSuppressPointerMask &= ~2;
                }
                if (!RebornGamepad.isVirtualCursorDown()) {
                    if (BaseScreen.keysPressed(256)) {
                        try {
                            if (RebornShipSystems.handleBoostBadgeTouch(
                                    BaseScreen.pointerX[0], BaseScreen.pointerY[0])) {
                                boostTouchSuppressPointerMask |= 1;
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                    if (BaseScreen.keysPressed(512)) {
                        try {
                            if (RebornShipSystems.handleBoostBadgeTouch(
                                    BaseScreen.pointerX[1], BaseScreen.pointerY[1])) {
                                boostTouchSuppressPointerMask |= 2;
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }
            } else {
                boostTouchSuppressPointerMask = 0;
            }
            int frameDtMs = Host.lastFrameTime;
            long nowNs = System.nanoTime();
            if (lastGamepadClockNs != 0L) {
                long realMs = (nowNs - lastGamepadClockNs) / 1000000L;
                if (realMs >= 4L && realMs < 10L && frameDtMs == 10) {
                    frameDtMs = (int) realMs;
                }
            }
            lastGamepadClockNs = nowNs;
            RebornGamepad.processFrame(
                    inFlight, inUpgrades, hasGrabbedObj, grabbedIsAbductee, clawRelSpeedMps, frameDtMs,
                    TiledLevel.cfpMetresPerScreenPixelX,
                    TiledLevel.cfpMetresPerScreenPixelY,
                    GameLogic.cfpSwipeSensitivity,
                    GameLogic.cfpMaxSwipeSpeed);
        } catch (Throwable ignored) {
        }

        if (!RebornDisplayAudio.consumeHudLayoutDirty()) {
            return;
        }
        try {
            GameScreen.displayWidth = BaseScreen.displayWidth;
            GameScreen.displayHeight = BaseScreen.displayHeight;

            ScreenLayout cur = ScreenStack.currentContainer;
            if (cur == null) {
                return;
            }
            if (cur == GameApp.gameScreen && GameApp.gameScreen != null) {
                GameApp.gameScreen.layout();
                if (GameScreen.currentDialog == GameScreen.menuPause && GameScreen.menuPause != null) {
                    GameScreen.updateMenuHeight(GameScreen.menuPause);
                } else if (GameScreen.currentDialog == GameScreen.cellGameOver && GameScreen.cellGameOver != null) {
                    GameScreen.cellGameOver.layout();
                }
                return;
            }
            if (cur == FrontEnd.splashScreen) {
                cur.clipRect.x0 = 0;
                cur.clipRect.y0 = 0;
                cur.clipRect.w = (short) BaseScreen.displayWidth;
                cur.clipRect.h = (short) BaseScreen.displayHeight;
                return;
            }
            if (cachedMainLayout != null) {
                cachedMainLayout.clipRect.x0 = 0;
                cachedMainLayout.clipRect.y0 = 0;
                cachedMainLayout.clipRect.w = (short) BaseScreen.displayWidth;
                cachedMainLayout.clipRect.h = (short) BaseScreen.displayHeight;
                cachedMainLayout.layout();
                afterFrontEndScreenOpen(cachedMainLayout, cur);
            } else {
                cur.clipRect.w = (short) BaseScreen.displayWidth;
                cur.clipRect.h = (short) BaseScreen.displayHeight;
                cur.layout();
            }
            if (cur == FrontEnd.screenTips && FrontEnd.screenTips != null) {
                afterTipScreenOpen(FrontEnd.screenTips);
            }
        } catch (Throwable ignored) {
        }
    }

    // =========================================================================
    // NATIVE BLUETOOTH GAMEPAD & INERTIA WHIP-THROW CLAW BRIDGE
    // =========================================================================

    /**
     * True strictly during active unpaused gameplay when flight controls own the gamepad
     * (all menus, Hangar, Map, Pause, Confirm, Extra Life, and Game Over use virtual cursor mode).
     */
    public static boolean isInActiveFlight() {
        if (GameApp.gameScreen == null || FrontEnd.currentContainer != GameApp.gameScreen) {
            return false;
        }
        if (FrontEnd.currentDialog != null) {
            return false;
        }
        if (GameScreen.game == null || GameScreen.game.gameState != 2) {
            return false;
        }
        if (GameScreen.isPaused() || GameScreen.isOnGameOverScreen() || GameScreen.isGameOverSeq) {
            return false;
        }
        if (GameScreen.currentDialog != null || isExtraLifeDialogVisible()) {
            return false;
        }
        return true;
    }

    private static boolean isExtraLifeDialogVisible() {
        if (GameScreen.game == null || GameScreen.game.gameState != 3 || GameScreen.game.gameSubState != 0) {
            return false;
        }
        if (GameScreen.currentDialog != null || GameScreen.isOnGameOverScreen() || GameScreen.isGameOverSeq) {
            return false;
        }
        if (GameScreen.cellExtraLife == null
                || GameApp.gameScreen == null
                || GameApp.gameScreen.controlList == null
                || !GameApp.gameScreen.controlList.contains(GameScreen.cellExtraLife)) {
            return false;
        }
        if (GameScreen.cellExtraLife.clipRect != null
                && BaseScreen.displayHeight > 0
                && GameScreen.cellExtraLife.clipRect.y0 >= BaseScreen.displayHeight) {
            return false;
        }
        return true;
    }

    /**
     * Called at the end of FrontEnd.paintScreen(fgolGraphics) right after drawForeground(g).
     * Draws virtual cyan crosshair cursor (outside active flight) and gamepad toast/hint pill.
     */
    public static void paintGamepadOverlay(fgolGraphics g) {
        try {
            RebornGamepad.paintOverlay(g, isInActiveFlight());
        } catch (Throwable ignored) {
        }
    }

    /**
     * Called at the end of GameLogic.refreshControlTilt().
     * Suppresses phone accelerometer drift when gamepad flight mode is latched and compensates
     * for fpControlSensitivity so Left Stick / D-Pad hits exact full saucer speed.
     */
    public static void afterRefreshControlTilt(GameLogic gl) {
        if (gl == null || !RebornGamepad.isFlightOverrideActive()) {
            return;
        }
        int fpSens = 65536 + gl.fpControlSensitivity;
        if (fpSens < 16384) {
            fpSens = 16384;
        }
        // ObjPlayer.updateMovementControl multiplies fpControlTilt by fpSens >> 16 and clamps to [-8192..+8192]
        float invScale = (8192.0f * 65536.0f) / (float) fpSens;
        gl.fpControlTiltX = Math.round(RebornGamepad.getFlightStickX() * invScale);
        gl.fpControlTiltY = Math.round(RebornGamepad.getFlightStickY() * invScale);
    }

    /**
     * Called at the end of GameLogic.refreshControlTouch().
     * Feeds the 1:1 Virtual Touchpad Right-Stick fpSwipeVel (computed using exact vanilla
     * cfpMetresPerScreenPixel * invDt * cfpSwipeSensitivity and 70/30 smoothing) into GameLogic
     * for ChainLink torque and ObjInteractive/ObjHuman aiGotoStateDropped, yielding cleanly
     * whenever real touchscreen finger-swiping is active or releasing.
     */
    public static void afterRefreshControlTouch(GameLogic gl) {
        if (gl == null || gl.fpSwipeVel == null || gl.fpSwipeDir == null) {
            return;
        }
        // Never fight active or releasing touchscreen finger-swiping (ignoring Boost badge taps)
        boolean touchSwiping = (FrontEnd.dpad_enabled
                && BaseScreen.numFingersDown == 2
                && (boostTouchSuppressPointerMask & 2) == 0)
                || (!FrontEnd.dpad_enabled
                && BaseScreen.keysDown(256)
                && (boostTouchSuppressPointerMask & 1) == 0);
        boolean touchReleased = (FrontEnd.dpad_enabled
                && BaseScreen.keysReleased(512)
                && (boostTouchSuppressPointerMask & 2) == 0)
                || (!FrontEnd.dpad_enabled
                && BaseScreen.keysReleased(256)
                && (boostTouchSuppressPointerMask & 1) == 0);
        if (touchSwiping || touchReleased) {
            rsSwipeOwned = false;
            return;
        }

        // Never inject RS swipe torque while retracting an abduction target (prevents abductAbort yeet)
        if (GameLogic.player != null && isGrabbedObjAbductee(GameLogic.player.grabbedObj)) {
            gl.fpSwipeVel[0] = 0;
            gl.fpSwipeVel[1] = 0;
            gl.fpSwipeDir[0] = 0;
            gl.fpSwipeDir[1] = 0;
            gl.fpSwipeSpeed = 0;
            rsSwipeOwned = false;
            return;
        }

        int maxSpeed = GameLogic.cfpMaxSwipeSpeed;
        if (maxSpeed <= 0) {
            maxSpeed = 6553600; // 100 << 16 fallback
        }

        if (RebornGamepad.isVirtualSwipeActive()) {
            gl.fpSwipeVel[0] = RebornGamepad.getVirtualSwipeVelX();
            gl.fpSwipeVel[1] = RebornGamepad.getVirtualSwipeVelY();
            applyNormalizedClampedSwipe(gl, maxSpeed);
            rsSwipeOwned = true;
            return;
        }

        if (rsSwipeOwned) {
            gl.fpSwipeVel[0] = 0;
            gl.fpSwipeVel[1] = 0;
            gl.fpSwipeDir[0] = 0;
            gl.fpSwipeDir[1] = 0;
            gl.fpSwipeSpeed = 0;
            rsSwipeOwned = false;
        }
    }

    private static void applyNormalizedClampedSwipe(GameLogic gl, int maxSpeed) {
        if (gl.fpSwipeVel[0] > -16 && gl.fpSwipeVel[0] < 16
                && gl.fpSwipeVel[1] > -16 && gl.fpSwipeVel[1] < 16) {
            gl.fpSwipeDir[0] = 0;
            gl.fpSwipeDir[1] = 0;
            gl.fpSwipeSpeed = 0;
            return;
        }
        int speed = VecMath.norm2d(gl.fpSwipeDir, gl.fpSwipeVel);
        if (speed > maxSpeed) {
            speed = maxSpeed;
            gl.fpSwipeVel[0] = (int) ((((long) gl.fpSwipeDir[0]) * ((long) speed)) >> 16);
            gl.fpSwipeVel[1] = (int) ((((long) gl.fpSwipeDir[1]) * ((long) speed)) >> 16);
        }
        gl.fpSwipeSpeed = speed;
    }

    /**
     * Called right before the vanilla firstRelease check in ObjPlayer.updateClawControl().
     * - Virtual Touchpad RS: emits held = true while deflected and released = true IMMEDIATELY (0ms)
     *   on lift/spring-return, allowing vanilla ObjPlayer (firstRelease && released) to swallow the
     *   first grab lift automatically and release on the second swipe lift with 100% vanilla physics!
     * - Ergonomic R2 / A Assist: deploys claw when empty; pressing R2/A while carrying releases
     *   cleanly with current swipe velocity (or aimed RS direction / gentle drop if centered).
     *
     * @return bitmask: bit 0 = held, bit 1 = released
     */
    public static int applyGamepadClaw(ObjPlayer player, boolean held, boolean released) {
        if (player != null && ObjPlayer.game != null && ObjPlayer.game.gameState == 2) {
            // Suppress accidental touch claw deploy/drop on a finger that tapped a Boost badge
            // (covers both Tilt mode finger 0 and D-Pad mode finger 0 quick-tap or finger 1 tap)
            boolean touchClawSuppressed = ((boostTouchSuppressPointerMask & 1) != 0)
                    || (FrontEnd.dpad_enabled && (boostTouchSuppressPointerMask & 2) != 0);
            if (touchClawSuppressed) {
                held = false;
                released = false;
                player.forceDrop = false;
            }
            if (RebornGamepad.consumeButtonThrow()) {
                if (player.grabbedObj != null && !isGrabbedObjAbductee(player.grabbedObj)) {
                    GameLogic gl = ObjPlayer.game;
                    if (gl != null && gl.fpSwipeVel != null && gl.fpSwipeDir != null) {
                        int maxSpeed = GameLogic.cfpMaxSwipeSpeed > 0 ? GameLogic.cfpMaxSwipeSpeed : 6553600;
                        if (RebornGamepad.isVirtualSwipeActive()) {
                            gl.fpSwipeVel[0] = RebornGamepad.getVirtualSwipeVelX();
                            gl.fpSwipeVel[1] = RebornGamepad.getVirtualSwipeVelY();
                            applyNormalizedClampedSwipe(gl, maxSpeed);
                            rsSwipeOwned = true;
                        } else {
                            gl.fpSwipeVel[0] = 0;
                            gl.fpSwipeVel[1] = 0;
                            gl.fpSwipeDir[0] = 0;
                            gl.fpSwipeDir[1] = 0;
                            gl.fpSwipeSpeed = 0;
                        }
                    }
                    held = false;
                    released = true;
                    ObjPlayer.firstRelease = false;
                    player.forceDrop = true;
                    if (player.clawState == 1) {
                        player.clawState = 2;
                    }
                }
            } else {
                if (RebornGamepad.consumeClawReleased()) {
                    released = true;
                }
                if (RebornGamepad.isClawHeld()) {
                    held = true;
                }
            }
        }
        return (held ? 1 : 0) | (released ? 2 : 0);
    }

    /**
     * Called on GL thread when START is pressed on gamepad.
     */
    public static void togglePauseFromGamepad() {
        try {
            if (GameApp.gameScreen == null || FrontEnd.currentContainer != GameApp.gameScreen) {
                return;
            }
            if (FrontEnd.currentDialog != null || GameScreen.game == null || GameScreen.game.gameState != 2) {
                return;
            }
            if (GameScreen.isOnGameOverScreen() || GameScreen.isGameOverSeq) {
                return;
            }
            if (GameScreen.currentDialog == null) {
                if (GameScreen.ctrlMenu != null) {
                    GameApp.gameScreen.controlExecuted(GameApp.gameScreen, GameScreen.ctrlMenu);
                }
            } else if (GameScreen.currentDialog == GameScreen.menuPause) {
                if (GameScreen.ctrlPauseResume != null) {
                    GameApp.gameScreen.controlExecuted(GameApp.gameScreen, GameScreen.ctrlPauseResume);
                }
            } else if (GameApp.gameScreen.screenConfirm != null
                    && GameScreen.currentDialog == GameApp.gameScreen.screenConfirm) {
                GameApp.gameScreen.controlExecuted(GameApp.gameScreen, GameApp.gameScreen.screenConfirm.ctrlNo);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Called on GL thread when B / gamepad-BACK is pressed outside active flight.
     */
    public static void pressBackFromGamepad() {
        try {
            if (FrontEnd.currentDialog != null && FrontEnd.instance != null) {
                FrontEnd.instance.popDialog();
                return;
            }
            if (GameApp.gameScreen != null && FrontEnd.currentContainer == GameApp.gameScreen) {
                if (GameScreen.currentDialog == GameScreen.menuPause && GameScreen.ctrlPauseResume != null) {
                    GameApp.gameScreen.controlExecuted(GameApp.gameScreen, GameScreen.ctrlPauseResume);
                    return;
                }
                if (GameApp.gameScreen.screenConfirm != null
                        && GameScreen.currentDialog == GameApp.gameScreen.screenConfirm) {
                    GameApp.gameScreen.controlExecuted(GameApp.gameScreen, GameApp.gameScreen.screenConfirm.ctrlNo);
                    return;
                }
                if (isExtraLifeDialogVisible()) {
                    GameScreen.popExtraLifeDialog();
                    return;
                }
                return;
            }
            if (ScreenStack.ctrlRightSoftKey != null && !ScreenStack.ctrlRightSoftKey.hidden) {
                ScreenStack.ctrlRightSoftKey.execute();
                return;
            }
            if (FrontEnd.currentContainer == FrontEnd.screenUpgrades
                    && FrontEnd.screenUpgrades != null
                    && FrontEnd.screenUpgrades.ctrlMainMenu != null
                    && !FrontEnd.screenUpgrades.ctrlMainMenu.hidden) {
                FrontEnd.screenUpgrades.ctrlMainMenu.execute();
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Called on GL thread when L1/L2 (negative dy = up) or R1 (positive dy = down) is pressed in Hangar.
     */
    public static void scrollHangarFromGamepad(int dy) {
        try {
            if (FrontEnd.currentContainer == FrontEnd.screenUpgrades
                    && FrontEnd.screenUpgrades != null
                    && FrontEnd.currentDialog == null) {
                FrontEnd.screenUpgrades.scroll(dy);
            }
        } catch (Throwable ignored) {
        }
    }

    // =========================================================================
    // 3 INDEPENDENT SAVE SLOTS & ATOMIC OPTIONS SAVE PERSISTENCE
    // =========================================================================

    private static int clampSlot(int slot) {
        if (slot < 0) {
            return 0;
        }
        if (slot >= NUM_SAVE_SLOTS) {
            return NUM_SAVE_SLOTS - 1;
        }
        return slot;
    }

    private static File getFilesDirSafe() {
        Host host = Host.instance;
        if (host == null) {
            return null;
        }
        try {
            return host.getFilesDir();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int packCurrentGlobalPrefBits() {
        int bits = GLOBAL_PREFS_VALID_BIT;
        if (FrontEnd.sound) {
            bits |= GLOBAL_PREF_SOUND_BIT;
        }
        if (FrontEnd.gameMusic) {
            bits |= GLOBAL_PREF_MUSIC_BIT;
        }
        if (FrontEnd.vibration) {
            bits |= GLOBAL_PREF_VIBRATION_BIT;
        }
        if (FrontEnd.dpad_enabled) {
            bits |= GLOBAL_PREF_DPAD_BIT;
        }
        if (FrontEnd.facebookLoginDone) {
            bits |= GLOBAL_PREF_FB_BIT;
        }
        return bits;
    }

    private static void applyGlobalPrefsLocked() {
        if (!globalPrefsStored) {
            return;
        }
        FrontEnd.sound = (globalPrefBits & GLOBAL_PREF_SOUND_BIT) != 0;
        FrontEnd.gameMusic = (globalPrefBits & GLOBAL_PREF_MUSIC_BIT) != 0;
        FrontEnd.vibration = (globalPrefBits & GLOBAL_PREF_VIBRATION_BIT) != 0;
        FrontEnd.dpad_enabled = (globalPrefBits & GLOBAL_PREF_DPAD_BIT) != 0;
        FrontEnd.facebookLoginDone = (globalPrefBits & GLOBAL_PREF_FB_BIT) != 0;
        try {
            SoundBank.enableSound(FrontEnd.sound);
        } catch (Throwable ignored) {
        }
    }

    private static void persistActiveSlotFileLocked(File filesDir, int slot, boolean includePrefs) {
        if (filesDir == null) {
            return;
        }
        boolean writePrefs = includePrefs || globalPrefsStored;
        byte[] payload = new byte[writePrefs ? 12 : 8];
        payload[0] = (byte) ((ACTIVE_SLOT_MAGIC >>> 24) & 0xFF);
        payload[1] = (byte) ((ACTIVE_SLOT_MAGIC >>> 16) & 0xFF);
        payload[2] = (byte) ((ACTIVE_SLOT_MAGIC >>> 8) & 0xFF);
        payload[3] = (byte) (ACTIVE_SLOT_MAGIC & 0xFF);
        payload[4] = (byte) ((slot >>> 24) & 0xFF);
        payload[5] = (byte) ((slot >>> 16) & 0xFF);
        payload[6] = (byte) ((slot >>> 8) & 0xFF);
        payload[7] = (byte) (slot & 0xFF);
        if (writePrefs) {
            int bits = globalPrefBits | GLOBAL_PREFS_VALID_BIT;
            payload[8] = (byte) ((bits >>> 24) & 0xFF);
            payload[9] = (byte) ((bits >>> 16) & 0xFF);
            payload[10] = (byte) ((bits >>> 8) & 0xFF);
            payload[11] = (byte) (bits & 0xFF);
        }

        File dest = new File(filesDir, ACTIVE_SLOT_FILE);
        File tmp = new File(filesDir, ACTIVE_SLOT_TMP_FILE);
        if (writeBytesSync(tmp, payload) && tmp.exists() && tmp.length() == payload.length) {
            if (!tmp.renameTo(dest)) {
                if (dest.exists()) {
                    dest.delete();
                }
                if (!tmp.renameTo(dest)) {
                    writeBytesSync(dest, payload);
                    tmp.delete();
                }
            }
        }
    }

    private static void ensureActiveSlotLoadedLocked(File filesDir) {
        if (filesDir == null) {
            return;
        }
        if (activeSlotLoadedOnce && activeSlotLoadedDir != null && filesDir.equals(activeSlotLoadedDir)) {
            return;
        }
        activeSlotLoadedDir = filesDir;
        activeSlotLoadedOnce = true;
        int parsed = 0;
        globalPrefsStored = false;
        globalPrefBits = GLOBAL_PREFS_VALID_BIT | DEFAULT_GLOBAL_PREF_FLAGS;
        File slotFile = new File(filesDir, ACTIVE_SLOT_FILE);
        if (slotFile.exists() && slotFile.length() >= 1L && slotFile.length() <= 64L) {
            byte[] data = readBytesSafe(slotFile);
            if (data != null) {
                if (data.length >= 8) {
                    int magic = ((data[0] & 0xFF) << 24)
                            | ((data[1] & 0xFF) << 16)
                            | ((data[2] & 0xFF) << 8)
                            | (data[3] & 0xFF);
                    int val = ((data[4] & 0xFF) << 24)
                            | ((data[5] & 0xFF) << 16)
                            | ((data[6] & 0xFF) << 8)
                            | (data[7] & 0xFF);
                    if (magic == ACTIVE_SLOT_MAGIC && val >= 0 && val < NUM_SAVE_SLOTS) {
                        parsed = val;
                        if (data.length >= 12) {
                            int prefs = ((data[8] & 0xFF) << 24)
                                    | ((data[9] & 0xFF) << 16)
                                    | ((data[10] & 0xFF) << 8)
                                    | (data[11] & 0xFF);
                            if ((prefs & GLOBAL_PREFS_VALID_BIT) != 0) {
                                globalPrefsStored = true;
                                globalPrefBits = prefs;
                            }
                        }
                    }
                } else if (data.length == 4) {
                    int val = ((data[0] & 0xFF) << 24)
                            | ((data[1] & 0xFF) << 16)
                            | ((data[2] & 0xFF) << 8)
                            | (data[3] & 0xFF);
                    if (val >= 0 && val < NUM_SAVE_SLOTS) {
                        parsed = val;
                    }
                } else if (data.length == 1) {
                    int val = data[0] & 0xFF;
                    if (val >= 0 && val < NUM_SAVE_SLOTS) {
                        parsed = val;
                    }
                }
            }
        }
        activeSaveSlot = parsed;
    }

    /**
     * Returns active save slot index: 0 (SLOT 1), 1 (SLOT 2), or 2 (SLOT 3).
     * Persisted atomically in reborn_active_slot.dat; defaults to 0 for 100% backwards compatibility.
     */
    public static int getActiveSaveSlot() {
        synchronized (OPTIONS_IO_LOCK) {
            ensureActiveSlotLoadedLocked(getFilesDirSafe());
            return activeSaveSlot;
        }
    }

    /**
     * Sets and atomically persists the active save slot index (0..2) in reborn_active_slot.dat,
     * preserving global device audio/control preferences alongside the active slot index.
     */
    public static void setActiveSaveSlot(int slot) {
        int clamped = clampSlot(slot);
        synchronized (OPTIONS_IO_LOCK) {
            File filesDir = getFilesDirSafe();
            if (filesDir != null) {
                ensureActiveSlotLoadedLocked(filesDir);
            }
            activeSaveSlot = clamped;
            activeSlotLoadedOnce = true;
            if (filesDir == null) {
                return;
            }
            activeSlotLoadedDir = filesDir;
            if (optionsLoadedOnce) {
                globalPrefBits = packCurrentGlobalPrefBits();
                globalPrefsStored = true;
            }
            persistActiveSlotFileLocked(filesDir, clamped, globalPrefsStored);
        }
    }

    /**
     * Atomically persists global device audio/control preferences (sound, music, vibration, dpad)
     * in reborn_active_slot.dat WITHOUT creating or dirtying any slot's options.bin.
     */
    public static void saveGlobalPrefs() {
        synchronized (OPTIONS_IO_LOCK) {
            File filesDir = getFilesDirSafe();
            if (filesDir == null) {
                return;
            }
            ensureActiveSlotLoadedLocked(filesDir);
            globalPrefBits = packCurrentGlobalPrefBits();
            globalPrefsStored = true;
            persistActiveSlotFileLocked(filesDir, activeSaveSlot, true);
        }
    }

    /**
     * v4 P1-V4-02: Returns true iff live in-memory profile holds any non-default player progress
     * (crystals, best score, unlocked ships/weapons/upgrades/powerups/ammo/drop-zones, campaign
     * progression, or an active saveable mid-run game). Used to keep untouched/wiped slots clean
     * ("EMPTY SLOT - NEW GAME") during passive autoSave() or Options audio toggles.
     */
    public static boolean hasLiveSlotProgress() {
        if (FrontEnd.totalCrystals > 0 || FrontEnd.bestScore > 0) {
            return true;
        }
        if (ScreenUpgrades.ship > 0) {
            return true;
        }
        boolean[] ships = ScreenUpgrades.shipUnlocked;
        if (ships != null) {
            for (int i = 1; i < ships.length; i++) {
                if (ships[i]) {
                    return true;
                }
            }
        }
        boolean[] weapons = ScreenUpgrades.weaponUnlocked;
        if (weapons != null) {
            for (int i = 0; i < weapons.length; i++) {
                if (weapons[i]) {
                    return true;
                }
            }
        }
        try {
            if (ScreenUpgrades.getAmmoCount() > 0) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        try {
            int[] allAmmo = ShipBridge.getShipAmmoArrayCopy();
            if (allAmmo != null) {
                for (int i = 0; i < allAmmo.length; i++) {
                    if (allAmmo[i] > 0) {
                        return true;
                    }
                }
            }
            for (int s = 0; s < ShipBridge.NUM_SHIPS; s++) {
                for (int stat = 0; stat < 3; stat++) {
                    if (ShipBridge.getStatPipsBought(s, stat) > 0) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        if (hasAnyPowerupOrRawUpgradeProgress()) {
            return true;
        }
        if (MapScreen.startPointId > 0) {
            return true;
        }
        boolean[] locked = MapScreen.startPointLocked;
        if (locked != null) {
            for (int i = 1; i < locked.length; i++) {
                if (!locked[i]) {
                    return true;
                }
            }
        }
        GameLogic gl = GameScreen.game;
        if (gl != null) {
            int gs = gl.gameState;
            if (gs == 2 || (gs == 3 && gl.gameSubState != 1)) {
                return true;
            }
        }
        try {
            if (CampaignManager.hasLiveCampaignProgress()) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean hasAnyPowerupOrRawUpgradeProgress() {
        try {
            if (!reflectionLookedUp) {
                reflectionLookedUp = true;
                try {
                    Field fp = ScreenUpgrades.class.getDeclaredField("shipPowerups");
                    fp.setAccessible(true);
                    fieldShipPowerups = fp;
                } catch (Throwable ignored) {
                }
                try {
                    Field fu = ScreenUpgrades.class.getDeclaredField("shipUpgrades");
                    fu.setAccessible(true);
                    fieldShipUpgrades = fu;
                } catch (Throwable ignored) {
                }
            }
            if (fieldShipPowerups != null) {
                int[] pups = (int[]) fieldShipPowerups.get(null);
                if (pups != null) {
                    for (int i = 0; i < pups.length; i++) {
                        if (pups[i] > 0) {
                            return true;
                        }
                    }
                }
            }
            if (fieldShipUpgrades != null) {
                int[][] upgs = (int[][]) fieldShipUpgrades.get(null);
                int[][] mins = ScreenUpgrades.cMinUpgrades;
                if (upgs != null && mins != null) {
                    int n = upgs.length < mins.length ? upgs.length : mins.length;
                    for (int s = 0; s < n; s++) {
                        if (upgs[s] != null && mins[s] != null) {
                            int m = upgs[s].length < mins[s].length ? upgs[s].length : mins[s].length;
                            for (int j = 0; j < m; j++) {
                                if (upgs[s][j] > mins[s][j]) {
                                    return true;
                                }
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /**
     * Maps a logical save filename to its per-slot file on disk:
     *   slot 0 -> baseName (100% backwards-compatible with existing saves)
     *   slot 1 -> "slot2_" + baseName
     *   slot 2 -> "slot3_" + baseName
     */
    public static String getSlotFileName(int slot, String baseName) {
        if (baseName == null || baseName.length() == 0) {
            return baseName;
        }
        int clamped = clampSlot(slot);
        if (clamped == 0) {
            return baseName;
        }
        return "slot" + (clamped + 1) + "_" + baseName;
    }

    /**
     * Shorthand resolving baseName for the currently active save slot.
     */
    public static String getActiveSlotFileName(String baseName) {
        return getSlotFileName(getActiveSaveSlot(), baseName);
    }

    public static void loadOptionsSafe() {
        loadOptionsForSlot(getActiveSaveSlot());
    }

    public static void saveOptionsAtomic() {
        saveOptionsForSlot(getActiveSaveSlot());
    }

    /**
     * Atomically loads options.bin (with .bak fallback and primary repair) for the given slot (0..2).
     * When loading an empty slot (no options.bin or .bak on disk), applies persisted global
     * audio/control preferences from reborn_active_slot.dat without creating an options.bin.
     */
    public static void loadOptionsForSlot(int slot) {
        int clamped = clampSlot(slot);
        synchronized (OPTIONS_IO_LOCK) {
            FrontEnd fe = GameApp.frontEnd;
            Host host = Host.instance;
            if (fe == null || host == null) {
                return;
            }
            File filesDir = host.getFilesDir();
            ensureActiveSlotLoadedLocked(filesDir);
            fe.defaultOptions();
            if (filesDir == null) {
                optionsLoadedOnce = true;
                return;
            }
            File primary = new File(filesDir, getSlotFileName(clamped, OPTIONS_FILE));
            File backup = new File(filesDir, getSlotFileName(clamped, OPTIONS_BAK_FILE));

            boolean loaded = tryLoadOptionsFile(fe, primary);
            if (!loaded) {
                fe.defaultOptions();
                loaded = tryLoadOptionsFile(fe, backup);
                if (loaded) {
                    optionsLoadedOnce = true;
                    writeOptionsAtomicLocked(fe, filesDir, clamped, false);
                } else if (globalPrefsStored) {
                    applyGlobalPrefsLocked();
                }
            }
            optionsLoadedOnce = true;
        }
    }

    /**
     * Atomically writes options.bin (+ safe .bak snapshot) for the given slot (0..2).
     * P1-V4-02: If the slot has no existing options.bin/.bak on disk AND hasLiveSlotProgress()
     * is false, skips creating a brand-new 0-CR options.bin (preserving "EMPTY SLOT - NEW GAME")
     * while persisting any global audio/control toggles cleanly in reborn_active_slot.dat.
     */
    public static void saveOptionsForSlot(int slot) {
        int clamped = clampSlot(slot);
        synchronized (OPTIONS_IO_LOCK) {
            FrontEnd fe = GameApp.frontEnd;
            Host host = Host.instance;
            if (fe == null || host == null || !optionsLoadedOnce) {
                return;
            }
            File filesDir = host.getFilesDir();
            if (filesDir == null) {
                return;
            }
            ensureActiveSlotLoadedLocked(filesDir);

            File primary = new File(filesDir, getSlotFileName(clamped, OPTIONS_FILE));
            File backup = new File(filesDir, getSlotFileName(clamped, OPTIONS_BAK_FILE));
            boolean slotHasOptionsOnDisk = (primary.exists() && primary.length() >= 16L)
                    || (backup.exists() && backup.length() >= 16L);

            int curPrefBits = packCurrentGlobalPrefBits();
            boolean prefsNonDefault = (curPrefBits != (GLOBAL_PREFS_VALID_BIT | DEFAULT_GLOBAL_PREF_FLAGS));

            if (!slotHasOptionsOnDisk && !hasLiveSlotProgress()) {
                if (prefsNonDefault || (globalPrefsStored && curPrefBits != globalPrefBits)) {
                    globalPrefBits = curPrefBits;
                    globalPrefsStored = true;
                    persistActiveSlotFileLocked(filesDir, activeSaveSlot, true);
                }
                return;
            }

            writeOptionsAtomicLocked(fe, filesDir, clamped, true);
            if ((prefsNonDefault || globalPrefsStored) && (!globalPrefsStored || curPrefBits != globalPrefBits)) {
                globalPrefBits = curPrefBits;
                globalPrefsStored = true;
                persistActiveSlotFileLocked(filesDir, activeSaveSlot, true);
            }
        }
    }

    /**
     * Non-destructively peeks [existsFlag, totalCrystals, unlockedShipCount, bestScore] from the
     * given slot's options.bin (with .bak fallback) WITHOUT mutating any live FrontEnd or
     * ScreenUpgrades state. Returns true iff a valid save file was read.
     */
    public static boolean peekSlotOptionsSummary(int slot, int[] outSummary) {
        if (outSummary == null || outSummary.length < 4) {
            return false;
        }
        outSummary[0] = 0;
        outSummary[1] = 0;
        outSummary[2] = 0;
        outSummary[3] = 0;

        int clamped = clampSlot(slot);
        synchronized (OPTIONS_IO_LOCK) {
            File filesDir = getFilesDirSafe();
            if (filesDir == null) {
                return false;
            }
            File primary = new File(filesDir, getSlotFileName(clamped, OPTIONS_FILE));
            if (tryPeekOptionsFile(primary, outSummary)) {
                return true;
            }
            File backup = new File(filesDir, getSlotFileName(clamped, OPTIONS_BAK_FILE));
            if (tryPeekOptionsFile(backup, outSummary)) {
                return true;
            }
            outSummary[0] = 0;
            outSummary[1] = 0;
            outSummary[2] = 0;
            outSummary[3] = 0;
            return false;
        }
    }

    /**
     * Cleanly wipes all per-slot save files (options, missions, savegame, runstate, campaign +
     * .bak/.tmp) for the specified slot (0..2) without touching any other slot or active-slot config.
     */
    public static void deleteSlotFiles(int slot) {
        int clamped = clampSlot(slot);
        synchronized (OPTIONS_IO_LOCK) {
            File filesDir = getFilesDirSafe();
            if (filesDir == null) {
                return;
            }
            for (int i = 0; i < SLOT_WIPE_BASE_FILES.length; i++) {
                try {
                    File f = new File(filesDir, getSlotFileName(clamped, SLOT_WIPE_BASE_FILES[i]));
                    if (f.exists()) {
                        f.delete();
                    }
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static boolean tryPeekOptionsFile(File file, int[] outSummary) {
        if (file == null || !file.exists() || file.length() < 16L) {
            return false;
        }
        FileInputStream fis = null;
        try {
            fis = new FileInputStream(file);
            DataInputStream dis = new DataInputStream(fis);
            return peekOptionsFromStreamStrict(dis, outSummary);
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (fis != null) {
                try {
                    fis.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static boolean peekOptionsFromStreamStrict(DataInputStream dis, int[] outSummary) throws IOException {
        int version = dis.readInt();
        int bestScore = 0;
        int totalCrystals = 0;
        int unlockedShips = 1;

        if (version == 6) {
            dis.readBoolean(); // sound
            dis.readBoolean(); // gameMusic
            dis.readBoolean(); // vibration
            dis.readBoolean(); // dpad_enabled
            dis.readInt();     // fpControlSensitivity
            bestScore = dis.readInt();
            totalCrystals = dis.readInt();
            if (totalCrystals < 0) {
                throw new IOException("Corrupt negative totalCrystals");
            }
            dis.readInt(); // purchaseCount
            dis.readInt(); // earnCount
            unlockedShips = peekScreenUpgradesData(dis);
            peekScreenUpgradesWeaponData(dis);
            dis.readBoolean(); // haveLikedGrabatron
            dis.readBoolean(); // facebookLoginDone
        } else if (version == 5) {
            dis.readBoolean();
            dis.readBoolean();
            dis.readBoolean();
            dis.readBoolean();
            dis.readInt();
            bestScore = dis.readInt();
            totalCrystals = dis.readInt();
            if (totalCrystals < 0) {
                throw new IOException("Corrupt negative totalCrystals");
            }
            dis.readInt();
            dis.readInt();
            unlockedShips = peekScreenUpgradesData(dis);
            dis.readBoolean(); // haveLikedGrabatron
            peekScreenUpgradesWeaponData(dis);
            dis.readBoolean(); // haveBoughtIndependenceDayPack
            dis.readBoolean(); // isIndependenceDayPackVisible
        } else if (version == 3) {
            dis.readBoolean();
            dis.readBoolean();
            dis.readBoolean();
            dis.readBoolean();
            dis.readInt();
            bestScore = dis.readInt();
            totalCrystals = dis.readInt();
            if (totalCrystals < 0) {
                throw new IOException("Corrupt negative totalCrystals");
            }
            dis.readInt();
            dis.readInt();
            unlockedShips = peekScreenUpgradesData(dis);
            dis.readBoolean(); // haveLikedGrabatron
        } else if (version == 2 || version == 1) {
            dis.readBoolean();
            dis.readBoolean();
            dis.readBoolean();
            dis.readInt();
            bestScore = dis.readInt();
            int cheats = dis.readInt();
            if (cheats < 0 || cheats > 64) {
                throw new IOException("Corrupt cheats count");
            }
            for (int i = 0; i < cheats; i++) {
                dis.readBoolean();
                dis.readBoolean();
            }
            dis.readInt(); // OLD_totalNumberOfNukes
            if (version == 2) {
                dis.readBoolean(); // dpad_enabled
            }
            totalCrystals = 0;
            unlockedShips = 1;
        } else {
            throw new IOException("Unsupported options version: " + version);
        }

        outSummary[0] = 1;
        outSummary[1] = totalCrystals;
        outSummary[2] = (unlockedShips < 1) ? 1 : (unlockedShips > 6 ? 6 : unlockedShips);
        outSummary[3] = (bestScore < 0) ? 0 : bestScore;
        return true;
    }

    private static int peekScreenUpgradesData(DataInputStream dis) throws IOException {
        dis.readInt(); // active ship
        int shipCount = dis.readInt();
        if (shipCount <= 0 || shipCount > 16) {
            throw new IOException("Corrupt shipCount: " + shipCount);
        }
        int unlockedCount = 0;
        for (int i = 0; i < shipCount; i++) {
            boolean unlocked = dis.readBoolean();
            if (i < 6 && (i == 0 || unlocked)) {
                unlockedCount++;
            }
        }
        int upgShips = dis.readInt();
        if (upgShips <= 0 || upgShips > 16) {
            throw new IOException("Corrupt upgrade ship count: " + upgShips);
        }
        for (int i = 0; i < upgShips; i++) {
            int cols = dis.readInt();
            if (cols < 0 || cols > 16) {
                throw new IOException("Corrupt upgrade cols: " + cols);
            }
            for (int j = 0; j < cols; j++) {
                dis.readInt();
            }
        }
        int powerupCount = dis.readInt();
        if (powerupCount < 0 || powerupCount > 32) {
            throw new IOException("Corrupt powerupCount: " + powerupCount);
        }
        for (int i = 0; i < powerupCount; i++) {
            dis.readInt();
        }
        int startCount = dis.readInt();
        if (startCount < 0 || startCount > 32) {
            throw new IOException("Corrupt startPoint count: " + startCount);
        }
        for (int i = 0; i < startCount; i++) {
            dis.readBoolean();
        }
        dis.readInt(); // startPointId
        return unlockedCount;
    }

    private static void peekScreenUpgradesWeaponData(DataInputStream dis) throws IOException {
        int weaponCount = dis.readInt();
        if (weaponCount < 0 || weaponCount > 16) {
            throw new IOException("Corrupt weaponCount: " + weaponCount);
        }
        for (int i = 0; i < weaponCount; i++) {
            dis.readBoolean();
        }
        dis.readInt(); // shipAmmo
    }

    public static void saveOptionsToStream(FrontEnd fe, DataOutputStream dos) {
        if (fe == null || dos == null) {
            return;
        }
        try {
            saveOptionsToStreamStrict(fe, dos);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public static void loadOptionsFromStream(FrontEnd fe, DataInputStream dis) {
        if (fe == null || dis == null) {
            return;
        }
        try {
            loadOptionsFromStreamStrict(fe, dis);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static boolean tryLoadOptionsFile(FrontEnd fe, File file) {
        if (file == null || !file.exists() || file.length() < 16L) {
            return false;
        }
        FileInputStream fis = null;
        try {
            fis = new FileInputStream(file);
            DataInputStream dis = new DataInputStream(fis);
            loadOptionsFromStreamStrict(fe, dis);
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (fis != null) {
                try {
                    fis.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static void saveOptionsToStreamStrict(FrontEnd fe, DataOutputStream dataStream) throws IOException {
        dataStream.writeInt(6);
        dataStream.writeBoolean(FrontEnd.sound);
        dataStream.writeBoolean(FrontEnd.gameMusic);
        dataStream.writeBoolean(FrontEnd.vibration);
        dataStream.writeBoolean(FrontEnd.dpad_enabled);
        int sens = (GameScreen.game != null) ? GameScreen.game.fpControlSensitivity : cachedControlSensitivity;
        cachedControlSensitivity = sens;
        dataStream.writeInt(sens);
        dataStream.writeInt(FrontEnd.bestScore);
        dataStream.writeInt(FrontEnd.totalCrystals);
        dataStream.writeInt(IAPScreen.purchaseCount);
        dataStream.writeInt(IAPScreen.earnCount);
        ScreenUpgrades.saveData(dataStream);
        ScreenUpgrades.saveWeaponData(dataStream);
        dataStream.writeBoolean(IAPScreen.haveLikedGrabatron);
        dataStream.writeBoolean(FrontEnd.facebookLoginDone);
        dataStream.flush();
    }

    private static void loadOptionsFromStreamStrict(FrontEnd fe, DataInputStream inputStream) throws IOException {
        int version = inputStream.readInt();
        if (version == 6) {
            FrontEnd.sound = inputStream.readBoolean();
            FrontEnd.gameMusic = inputStream.readBoolean();
            FrontEnd.vibration = inputStream.readBoolean();
            FrontEnd.dpad_enabled = inputStream.readBoolean();
            int sens = inputStream.readInt();
            cachedControlSensitivity = sens;
            if (GameScreen.game != null) {
                GameScreen.game.fpControlSensitivity = sens;
            }
            FrontEnd.bestScore = inputStream.readInt();
            int crystals = inputStream.readInt();
            if (crystals < 0) {
                throw new IOException("Corrupt negative totalCrystals");
            }
            FrontEnd.totalCrystals = crystals;
            IAPScreen.purchaseCount = inputStream.readInt();
            IAPScreen.earnCount = inputStream.readInt();
            ScreenUpgrades.loadData(inputStream);
            ScreenUpgrades.loadWeaponData(inputStream);
            IAPScreen.haveBoughtIndependenceDayPack = true;
            IAPScreen.isIndependenceDayPackVisible = false;
            IAPScreen.haveLikedGrabatron = inputStream.readBoolean();
            FrontEnd.facebookLoginDone = inputStream.readBoolean();
            FrontEnd.firstBootEver = false;
        } else if (version == 5) {
            FrontEnd.sound = inputStream.readBoolean();
            FrontEnd.gameMusic = inputStream.readBoolean();
            FrontEnd.vibration = inputStream.readBoolean();
            FrontEnd.dpad_enabled = inputStream.readBoolean();
            int sens = inputStream.readInt();
            cachedControlSensitivity = sens;
            if (GameScreen.game != null) {
                GameScreen.game.fpControlSensitivity = sens;
            }
            FrontEnd.bestScore = inputStream.readInt();
            int crystals = inputStream.readInt();
            if (crystals < 0) {
                throw new IOException("Corrupt negative totalCrystals");
            }
            FrontEnd.totalCrystals = crystals;
            IAPScreen.purchaseCount = inputStream.readInt();
            IAPScreen.earnCount = inputStream.readInt();
            ScreenUpgrades.loadData(inputStream);
            IAPScreen.haveLikedGrabatron = inputStream.readBoolean();
            ScreenUpgrades.loadWeaponData(inputStream);
            IAPScreen.haveBoughtIndependenceDayPack = inputStream.readBoolean();
            IAPScreen.isIndependenceDayPackVisible = inputStream.readBoolean();
            FrontEnd.upgradingFromPreviousVersion = true;
            FrontEnd.firstBootEver = false;
        } else if (version == 3) {
            FrontEnd.sound = inputStream.readBoolean();
            FrontEnd.gameMusic = inputStream.readBoolean();
            FrontEnd.vibration = inputStream.readBoolean();
            FrontEnd.dpad_enabled = inputStream.readBoolean();
            int sens = inputStream.readInt();
            cachedControlSensitivity = sens;
            if (GameScreen.game != null) {
                GameScreen.game.fpControlSensitivity = sens;
            }
            FrontEnd.bestScore = inputStream.readInt();
            int crystals = inputStream.readInt();
            if (crystals < 0) {
                throw new IOException("Corrupt negative totalCrystals");
            }
            FrontEnd.totalCrystals = crystals;
            IAPScreen.purchaseCount = inputStream.readInt();
            IAPScreen.earnCount = inputStream.readInt();
            ScreenUpgrades.loadData(inputStream);
            IAPScreen.haveLikedGrabatron = inputStream.readBoolean();
            FrontEnd.firstBootEver = false;
            FrontEnd.upgradingFromPreviousVersion = true;
        } else if (version == 2 || version == 1) {
            FrontEnd.sound = inputStream.readBoolean();
            FrontEnd.gameMusic = inputStream.readBoolean();
            FrontEnd.vibration = inputStream.readBoolean();
            int sens = inputStream.readInt();
            cachedControlSensitivity = sens;
            if (GameScreen.game != null) {
                GameScreen.game.fpControlSensitivity = sens;
            }
            FrontEnd.bestScore = inputStream.readInt();
            int cheats = inputStream.readInt();
            if (cheats < 0 || cheats > 64) {
                throw new IOException("Corrupt cheats count");
            }
            for (int i = 0; i < cheats; i++) {
                inputStream.readBoolean();
                boolean bought = inputStream.readBoolean();
                if (fe.OLD_cheatsBought != null && i < fe.OLD_cheatsBought.length) {
                    fe.OLD_cheatsBought[i] = bought;
                }
            }
            fe.OLD_totalNumberOfNukes = inputStream.readInt();
            if (version == 2) {
                FrontEnd.dpad_enabled = inputStream.readBoolean();
            }
            FrontEnd.upgradingFromPreviousVersion = true;
            FrontEnd.upgradingFromPaidVersion = true;
        } else {
            throw new IOException("Unsupported options version: " + version);
        }
        SoundBank.enableSound(FrontEnd.sound);
    }

    private static void writeOptionsAtomicLocked(FrontEnd fe, File filesDir, int slot, boolean backupExistingPrimary) {
        byte[] payload;
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream(256);
            DataOutputStream dos = new DataOutputStream(baos);
            saveOptionsToStreamStrict(fe, dos);
            payload = baos.toByteArray();
        } catch (Throwable ignored) {
            return;
        }
        if (payload == null || payload.length < MIN_VALID_OPTIONS_BYTES) {
            return;
        }

        File primary = new File(filesDir, getSlotFileName(slot, OPTIONS_FILE));
        File tmp = new File(filesDir, getSlotFileName(slot, OPTIONS_TMP_FILE));
        File backup = new File(filesDir, getSlotFileName(slot, OPTIONS_BAK_FILE));
        File bakTmp = new File(filesDir, getSlotFileName(slot, OPTIONS_BAK_TMP_FILE));

        // 1) Write & fsync new save to options.bin.tmp
        if (!writeBytesSync(tmp, payload)) {
            return;
        }
        if (!tmp.exists() || tmp.length() != payload.length) {
            return;
        }

        // 2) Preserve prior valid options.bin safely into options.bin.bak via bakTmp -> rename
        //    (skipped during .bak recovery so a truncated/corrupt primary can NEVER poison .bak!)
        if (backupExistingPrimary && primary.exists() && primary.length() >= MIN_VALID_OPTIONS_BYTES) {
            byte[] prevBytes = readBytesSafe(primary);
            if (prevBytes != null && prevBytes.length >= MIN_VALID_OPTIONS_BYTES) {
                if (writeBytesSync(bakTmp, prevBytes) && bakTmp.length() == prevBytes.length) {
                    if (!bakTmp.renameTo(backup)) {
                        if (backup.exists()) {
                            backup.delete();
                        }
                        bakTmp.renameTo(backup);
                    }
                }
            }
        }

        // 3) Atomically swap options.bin.tmp -> options.bin
        if (!tmp.renameTo(primary)) {
            if (primary.exists() && backup.exists() && backup.length() >= MIN_VALID_OPTIONS_BYTES) {
                primary.delete();
            }
            if (!tmp.renameTo(primary)) {
                writeBytesSync(primary, payload);
                tmp.delete();
            }
        }
    }

    private static boolean writeBytesSync(File dest, byte[] data) {
        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(dest, false);
            fos.write(data);
            fos.flush();
            try {
                fos.getFD().sync();
            } catch (Throwable ignored) {
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (fos != null) {
                try {
                    fos.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static byte[] readBytesSafe(File src) {
        FileInputStream fis = null;
        try {
            long len = src.length();
            if (len <= 0L || len > 65536L) {
                return null;
            }
            byte[] buf = new byte[(int) len];
            fis = new FileInputStream(src);
            int off = 0;
            while (off < buf.length) {
                int r = fis.read(buf, off, buf.length - off);
                if (r < 0) {
                    break;
                }
                off += r;
            }
            return (off == buf.length) ? buf : null;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (fis != null) {
                try {
                    fis.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    // =========================================================================
    // GameScreen HUD Safe Area (world fills 0..displayWidth x 0..displayHeight)
    // =========================================================================

    public static void beforeGameScreenLayout(GameScreen gs) {
        if (gs == null) {
            return;
        }
        int sl = RebornDisplayAudio.getSafeLeft();
        int sr = RebornDisplayAudio.getSafeRight();
        int st = RebornDisplayAudio.getSafeTop();
        int sb = RebornDisplayAudio.getSafeBottom();
        int safeW = BaseScreen.displayWidth - sl - sr;
        int safeH = BaseScreen.displayHeight - st - sb;
        if (safeW < 320) safeW = BaseScreen.displayWidth;
        if (safeH < 240) safeH = BaseScreen.displayHeight;

        gs.clipRect.x0 = (short) sl;
        gs.clipRect.y0 = (short) st;
        gs.clipRect.w = (short) safeW;
        gs.clipRect.h = (short) safeH;
    }

    public static void afterGameScreenLayout(GameScreen gs) {
        if (gs == null) {
            return;
        }
        GameScreen.displayWidth = BaseScreen.displayWidth;
        GameScreen.displayHeight = BaseScreen.displayHeight;

        int sr = RebornDisplayAudio.getSafeRight();
        int sb = RebornDisplayAudio.getSafeBottom();

        if (GameScreen.textMultiplier != null) {
            for (int i = 0; i < GameScreen.textMultiplier.length; i++) {
                if (GameScreen.textMultiplier[i] != null && GameScreen.textMultiplier[i].clipRect != null) {
                    ClipRect cr = GameScreen.textMultiplier[i].clipRect;
                    cr.x0 = (short) ((BaseScreen.displayWidth - sr - cr.w) - BaseScreen.getScaledX(5));
                    cr.y0 = (short) ((BaseScreen.displayHeight - sb - cr.h) - BaseScreen.getScaledY(5));
                }
            }
        }

        int safeH = gs.clipRect.h;
        if (GameScreen.ctrlWeapon != null && GameScreen.gfxGuiBomb != null) {
            GameScreen.ctrlWeapon.clipRect.x0 = (short) 4;
            GameScreen.ctrlWeapon.clipRect.y0 = (short) ((safeH - GameScreen.gfxGuiBomb.getRectHeight(0)) - 4);
            if (GameScreen.textWeapons != null && GameScreen.fontScore != null) {
                GameScreen.textWeapons.clipRect.x0 = (short) (GameScreen.gfxGuiBomb.getRectWidth(0)
                        + GameScreen.ctrlWeapon.clipRect.x0 + 4);
                GameScreen.textWeapons.clipRect.y0 = (short) ((safeH - GameScreen.fontScore.getFontHeight()) - 4);
            }
        }
    }

    public static boolean isControlBeingTouched(GuiControl ctrl) {
        if (ctrl == null || ctrl.hidden) {
            return false;
        }
        int px = BaseScreen.pointerX[0];
        int py = BaseScreen.pointerY[0];
        int ax = ctrl.getAbsoluteX();
        int ay = ctrl.getAbsoluteY();
        int b = ctrl.border;
        int x0 = ax - b;
        int y0 = ay - b;
        int x1 = ax + ctrl.clipRect.w + b;
        int y1 = ay + ctrl.clipRect.h + b;
        return px >= x0 && px <= x1 && py >= y0 && py <= y1;
    }

    // =========================================================================
    // GameOverScreen Fullscreen Background (Zero Top Black Strip) & Safe Box
    // =========================================================================

    public static void drawGameOverBackground(fgolGraphics g) {
        if (g == null) {
            return;
        }
        int dw = BaseScreen.displayWidth;
        int dh = BaseScreen.displayHeight;
        fgolImage img = GameOverScreen.imgBackground;
        if (img == null) {
            g.setColor(0xFF0A1624);
            g.fillRect(-2, -2, dw + 4, dh + 4);
            return;
        }
        int imgW = img.getWidth();
        int imgH = img.getHeight();
        if (imgW <= 0 || imgH <= 0 || dw <= 0 || dh <= 0) {
            g.setColor(0xFF0A1624);
            g.fillRect(-2, -2, dw + 4, dh + 4);
            return;
        }

        // Lit non-black vertical band of mb4go_16b.pvr (origY 140..440 out of 512)
        int litMinY = (imgH * 140) / 512;
        int litMaxY = (imgH * 440) / 512;
        int availH = litMaxY - litMinY;
        if (availH <= 0) {
            litMinY = 0;
            availH = imgH;
        }

        int cropH = (dh * imgW) / dw;
        if (cropH <= 0) {
            cropH = availH;
        }
        if (cropH > availH) {
            cropH = availH;
        }
        int cropY0 = litMinY + ((availH - cropH) / 2);
        if (cropY0 < litMinY) {
            cropY0 = litMinY;
        }
        if (cropY0 + cropH > litMinY + availH) {
            cropY0 = (litMinY + availH) - cropH;
        }

        RebornGfx.resetGraphicsState(g);
        g.drawRegionStretched(img, 0, cropY0, imgW, cropH, 0, -2, -2, dw + 4, dh + 4);
        RebornGfx.resetGraphicsState(g);
    }

    public static void beforeGameOverLayout(GameOverScreen gos) {
        if (gos == null) {
            return;
        }
        int sl = RebornDisplayAudio.getSafeLeft();
        int sr = RebornDisplayAudio.getSafeRight();
        int st = RebornDisplayAudio.getSafeTop();
        int sb = RebornDisplayAudio.getSafeBottom();
        int dw = BaseScreen.displayWidth;
        int dh = BaseScreen.displayHeight;
        int safeW = dw - sl - sr;
        int safeH = dh - st - sb;
        if (safeW < 320) safeW = dw;
        if (safeH < 240) safeH = dh;

        int w = (dw * 9) / 10;
        int maxW = safeW - 8;
        if (maxW > 300 && w > maxW) {
            w = maxW;
        }
        int h = (dh * 9) / 10;
        int maxH = safeH - 4;
        if (maxH > 220 && h > maxH) {
            h = maxH;
        }

        gos.clipRect.w = (short) w;
        gos.clipRect.h = (short) h;
        gos.clipRect.x0 = (short) (sl + ((safeW - w) / 2));
        gos.clipRect.y0 = (short) (st + ((safeH - h) / 2));
    }

    // =========================================================================
    // FrontEnd / Menu Safe Insets
    // =========================================================================

    public static void afterFrontEndScreenOpen(CellLayout mainLayout, ScreenLayout container) {
        if (mainLayout != null) {
            cachedMainLayout = mainLayout;
        }
        int sl = RebornDisplayAudio.getSafeLeft();
        int sr = RebornDisplayAudio.getSafeRight();
        int st = RebornDisplayAudio.getSafeTop();
        int sb = RebornDisplayAudio.getSafeBottom();
        int dw = BaseScreen.displayWidth;
        int dh = BaseScreen.displayHeight;

        if (FrontEnd.controlExit != null && FrontEnd.controlExit.clipRect != null) {
            FrontEnd.controlExit.clipRect.x0 = (short) (sl + 6);
            FrontEnd.controlExit.clipRect.y0 = (short) (st + 4);
        }

        if (ScreenStack.ctrlRightSoftKey != null && ScreenStack.ctrlRightSoftKey.clipRect != null) {
            ClipRect cr = ScreenStack.ctrlRightSoftKey.clipRect;
            if (cr.x0 < sl + 4) {
                cr.x0 = (short) (sl + 4);
            }
            int maxY = dh - sb - cr.h - 2;
            if (cr.y0 > maxY) {
                cr.y0 = (short) maxY;
            }
        }

        if (mainLayout != null && mainLayout.cellContainers != null
                && mainLayout.cellContainers.length > 1
                && mainLayout.cellContainers[1] != null
                && mainLayout.cellContainers[1].length > 2) {
            GuiContainer credits = mainLayout.cellContainers[1][2];
            if (credits != null && credits.clipRect != null) {
                int maxX = dw - sr - credits.clipRect.w - 4;
                if (credits.clipRect.x0 > maxX) {
                    credits.clipRect.x0 = (short) maxX;
                }
                int maxY = dh - sb - credits.clipRect.h - 2;
                if (credits.clipRect.y0 > maxY) {
                    credits.clipRect.y0 = (short) maxY;
                }
            }
        }

        if (container instanceof CellLayout
                && container != GameApp.gameScreen
                && container != FrontEnd.screenUpgrades) {
            CellLayout cl = (CellLayout) container;
            if (cl.cellContainers != null) {
                for (int r = 0; r < cl.cellRows; r++) {
                    if (cl.cellContainers[r] == null) continue;
                    int cols = cl.cellContainers[r].length;
                    if (cols >= 2) {
                        GuiContainer leftItem = cl.cellContainers[r][0];
                        if (leftItem != null && leftItem.clipRect != null && leftItem.clipRect.x0 < sl + 4) {
                            leftItem.clipRect.x0 = (short) (sl + 4);
                        }
                        GuiContainer rightItem = cl.cellContainers[r][cols - 1];
                        if (rightItem != null && rightItem.clipRect != null) {
                            int maxX = dw - sr - rightItem.clipRect.w - 4;
                            if (rightItem.clipRect.x0 > maxX) {
                                rightItem.clipRect.x0 = (short) maxX;
                            }
                        }
                    }
                }
            }
        }
    }

    // =========================================================================
    // ScreenUpgrades Widescreen + Safe-Area Fix (Supports 5 or 6 Ship Hangar)
    // =========================================================================

    public static void afterScreenUpgradesLayout(ScreenUpgrades su) {
        if (su == null) {
            return;
        }
        int sl = RebornDisplayAudio.getSafeLeft();
        int sr = RebornDisplayAudio.getSafeRight();
        int sb = RebornDisplayAudio.getSafeBottom();
        int dw = BaseScreen.displayWidth;
        int dh = BaseScreen.displayHeight;
        int safeW = dw - sl - sr;
        if (safeW < 320) safeW = dw;

        if (su.cellItems != null) {
            su.cellItems.clipRect.x0 = (short) sl;
            su.cellItems.clipRect.w = (short) Math.max(300, safeW - 10);
            su.cellItems.layout();
        }
        if (su.scrollBar != null) {
            su.scrollBar.clipRect.x0 = (short) (dw - sr - 8);
        }
        if (su.ctrlMainMenu != null) {
            su.ctrlMainMenu.clipRect.x0 = (short) (sl + 4);
            su.ctrlMainMenu.clipRect.y0 = (short) (dh - sb - su.ctrlMainMenu.clipRect.h - 2);
        }
        if (su.ctrlReplay != null) {
            su.ctrlReplay.clipRect.x0 = (short) (dw - sr - su.ctrlReplay.clipRect.w - 4);
            su.ctrlReplay.clipRect.y0 = (short) (dh - sb - su.ctrlReplay.clipRect.h - 2);
        }
        if (su.ctrlBuy != null && su.ctrlBuy.clipRect.x0 < sl + 4) {
            su.ctrlBuy.clipRect.x0 = (short) (sl + 4);
        }

        int maxRight = dw - sr - 4;
        if (su.textCrystalCount != null) {
            int over = (su.textCrystalCount.clipRect.x0 + su.textCrystalCount.clipRect.w) - maxRight;
            if (over > 0) {
                su.textCrystalCount.clipRect.x0 = (short) Math.max(sl, su.textCrystalCount.clipRect.x0 - over);
                if (su.iconCrystalCount != null) {
                    su.iconCrystalCount.clipRect.x0 = (short) Math.max(sl, su.iconCrystalCount.clipRect.x0 - over);
                }
            }
        }

        // Evenly distribute all ship tabs (6 ships including SOLARIS-0) inside [sl .. dw - sr]
        if (su.ctrlShips != null && su.ctrlShips.length > 0
                && su.cellClipRect != null && su.cellClipRect.length > 1
                && su.cellClipRect[1] != null) {
            int n = su.ctrlShips.length;
            if (su.cellClipRect[1].length < n) {
                n = su.cellClipRect[1].length;
            }
            if (n > 0) {
                int rowX = sl;
                int rowW = safeW;
                for (int i = 0; i < n; i++) {
                    int x0 = rowX + ((i * rowW) / n);
                    int x1 = rowX + (((i + 1) * rowW) / n);
                    int w = x1 - x0;
                    ClipRect cell = su.cellClipRect[1][i];
                    if (cell != null) {
                        cell.x0 = (short) x0;
                        cell.w = (short) w;
                    }
                    GuiControl ctrl = su.ctrlShips[i];
                    if (ctrl != null && ctrl.clipRect != null) {
                        ctrl.clipRect.x0 = (short) (x0 + ((w - ctrl.clipRect.w) / 2));
                        if (cell != null) {
                            ctrl.clipRect.y0 = (short) (cell.y0 + ((cell.h - ctrl.clipRect.h) / 2));
                        }
                    }
                }
            }
        }
    }

    public static void paintScreenUpgradesRow1Margins(fgolGraphics g, ScreenUpgrades su) {
        if (g == null || su == null || su.cellClipRect == null
                || su.cellClipRect.length <= 1 || su.cellClipRect[1] == null
                || su.cellClipRect[1].length == 0 || su.cellClipRect[1][0] == null) {
            return;
        }
        ClipRect first = su.cellClipRect[1][0];
        ClipRect last = su.cellClipRect[1][su.cellClipRect[1].length - 1];
        int rowY = first.y0;
        int rowH = first.h;
        if (rowH <= 0) {
            return;
        }
        g.setColor(-820238549);
        if (first.x0 > 0) {
            g.fillRect(0, rowY, first.x0, rowH);
        }
        if (last != null) {
            int rightStart = last.x0 + last.w;
            int rightW = BaseScreen.displayWidth - rightStart;
            if (rightW > 0) {
                g.fillRect(rightStart, rowY, rightW, rowH);
            }
        }
    }

    public static void afterScreenUpgradesOpen(ScreenUpgrades su) {
        if (su != null && su.cellItems != null) {
            su.cellItems.clipRect.x0 = (short) RebornDisplayAudio.getSafeLeft();
        }
    }

    // =========================================================================
    // MapScreen Widescreen Pin/Reticule Alignment + Engage Button Safe Margin
    // =========================================================================

    public static int mapPointToScreenX(int mapX) {
        fgolImage bg = (FrontEnd.instance != null) ? FrontEnd.instance.backgroundImage : null;
        if (bg == null) {
            return mapX;
        }
        int bgW = bg.getWidth();
        int dw = BaseScreen.displayWidth;
        if (bgW <= 0) {
            return mapX;
        }
        if (bgW >= dw) {
            int x0 = (-(bgW - dw)) / 2;
            return mapX + x0;
        }
        return (mapX * dw) / bgW;
    }

    public static int mapPointToScreenY(int mapY) {
        fgolImage bg = (FrontEnd.instance != null) ? FrontEnd.instance.backgroundImage : null;
        if (bg == null) {
            return mapY;
        }
        int bgW = bg.getWidth();
        int bgH = bg.getHeight();
        int dw = BaseScreen.displayWidth;
        int dh = BaseScreen.displayHeight;
        if (bgW <= 0 || bgH <= 0 || dw <= 0) {
            return mapY;
        }
        if (bgW >= dw) {
            int y0 = (-(bgH - dh)) / 2;
            return mapY + y0;
        }
        int cropH = (dh * bgW) / dw;
        if (cropH <= 0) {
            return mapY;
        }
        int cropY0 = (bgH - cropH) / 2;
        return ((mapY - cropY0) * dh) / cropH;
    }

    public static void afterMapScreenLayout(MapScreen ms) {
        if (ms == null) {
            return;
        }
        fgolImage bg = (FrontEnd.instance != null) ? FrontEnd.instance.backgroundImage : null;
        if (bg != null && MapScreen.ctrlStartPoint != null) {
            int screenScale = (bg.getWidth() == 1024) ? 1 : 2;
            for (int i = 0; i < MapScreen.ctrlStartPoint.length; i++) {
                GuiControl ctrl = MapScreen.ctrlStartPoint[i];
                if (ctrl != null && i < MapScreen.ptStartPoint.length) {
                    int mx = MapScreen.ptStartPoint[i][0] / screenScale;
                    int my = MapScreen.ptStartPoint[i][1] / screenScale;
                    int sx = mapPointToScreenX(mx);
                    int sy = mapPointToScreenY(my);
                    ctrl.clipRect.x0 = (short) (sx - (ctrl.clipRect.w / 2));
                    ctrl.clipRect.y0 = (short) (sy - (ctrl.clipRect.h / 2));
                }
            }
        }
        if (MapScreen.ctrlEngage != null) {
            int sb = RebornDisplayAudio.getSafeBottom();
            MapScreen.ctrlEngage.clipRect.x0 = (short) ((BaseScreen.displayWidth - MapScreen.ctrlEngage.clipRect.w) / 2);
            MapScreen.ctrlEngage.clipRect.y0 = (short) (BaseScreen.displayHeight - sb - MapScreen.ctrlEngage.clipRect.h - 2);
        }
    }

    // =========================================================================
    // TipScreen Safe Margin
    // =========================================================================

    public static void afterTipScreenOpen(TipScreen ts) {
        if (ts == null || ts.ctrlNext == null) {
            return;
        }
        int sr = RebornDisplayAudio.getSafeRight();
        int sb = RebornDisplayAudio.getSafeBottom();
        ts.ctrlNext.clipRect.x0 = (short) (BaseScreen.displayWidth - sr - ts.ctrlNext.clipRect.w - 4);
        int maxY = BaseScreen.displayHeight - sb - ts.ctrlNext.clipRect.h - 2;
        if (ts.ctrlNext.clipRect.y0 > maxY) {
            ts.ctrlNext.clipRect.y0 = (short) maxY;
        }
    }
}
