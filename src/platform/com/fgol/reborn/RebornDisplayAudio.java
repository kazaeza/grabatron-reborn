package com.fgol.reborn;

import android.app.Activity;
import android.content.Context;
import android.media.MediaPlayer;
import android.media.SoundPool;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.view.DisplayCutout;
import android.view.RoundedCorner;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import com.fgol.lib.gfx.BaseScreen;
import com.fgol.platform.display.SimpleGLRenderer;
import com.fgol.platform.system.Host;
import com.fgol.platform.system.SoundBank;
import java.lang.ref.WeakReference;

/**
 * Grabatron: REBORN - Edge-to-Edge Display (Android 16 / Pixel 10 Pro), Safe-Area Insets
 * & Synchronized Background Audio Lifecycle Engine.
 *
 * Guarantees:
 * 1. Edge-to-edge fullscreen without top black bars or bottom-glued letterboxing:
 *    - WindowInsetsController + setDecorFitsSystemWindows(false) + CUTOUT_MODE_ALWAYS (API 30+)
 *      / SHORT_EDGES (API 28-29), stripping system-bar padding on android.R.id.content.
 *    - Real DisplayCutout + RoundedCorner virtual game-space safe insets for HUD, menus & comms.
 * 2. Zero background audio leaks:
 *    - Synchronized single-owner MediaPlayer + SoundPool controller.
 *    - Immediately halts music & all SoundPool streams on focus loss, pause, stop, or destroy,
 *      eliminating UI/GL thread races and resuming cleanly only when resumed AND focused.
 */
public final class RebornDisplayAudio {

    @SuppressWarnings("deprecation")
    private static final int LEGACY_IMMERSIVE_FLAGS =
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;

    // -------------------------------------------------------------------------
    // Display & Safe-Area Inset State (virtual game coordinates, e.g. ~714x320)
    // -------------------------------------------------------------------------
    private static volatile int surfaceWidthPx = 0;
    private static volatile int surfaceHeightPx = 0;
    private static volatile int rawCutoutLeftPx = 0;
    private static volatile int rawCutoutRightPx = 0;
    private static volatile int rawCutoutTopPx = 0;
    private static volatile int rawCutoutBottomPx = 0;
    private static volatile int rawCornerHorizPx = 0;
    private static volatile int rawCornerVertPx = 0;

    private static volatile int safeLeft = 4;
    private static volatile int safeRight = 4;
    private static volatile int safeTop = 4;
    private static volatile int safeBottom = 6;
    private static volatile boolean hudLayoutDirty = true;

    private static WeakReference<View> listenerContentRef = null;

    // -------------------------------------------------------------------------
    // Synchronized Audio & Lifecycle State
    // -------------------------------------------------------------------------
    private static final Object AUDIO_LOCK = new Object();

    private static volatile boolean activityPaused = false;
    private static volatile boolean windowFocused = true;
    private static volatile boolean pauseMenuActive = false;

    private static java.lang.reflect.Method gsmExternalStopMethod = null;
    private static boolean gsmLookupAttempted = false;

    private static final long HAPTIC_MIN_INTERVAL_NS = 24000000L; // 24ms debounce
    private static long lastHapticNs = 0L;

    private static int[] musicFiles = null;
    private static MediaPlayer musicPlayer = null;
    private static int musicCurrent = -1;
    private static int musicVolume = 100;
    private static boolean musicLooping = false;
    private static boolean musicPausedBySuspend = false;

    private static SoundPool sfxPoolRef = null;
    private static int[] sfxStreamIdsRef = null;
    private static boolean[] sfxPlayingRef = null;
    private static boolean sfxAutoPaused = false;

    private RebornDisplayAudio() {
    }

    // =========================================================================
    // PUBLIC SAFE-AREA GETTERS (for GameScreen, Menus, CommsDialogUI & HUDs)
    // =========================================================================

    public static int getSafeLeft() {
        return safeLeft;
    }

    public static int getSafeRight() {
        return safeRight;
    }

    public static int getSafeTop() {
        return safeTop;
    }

    public static int getSafeBottom() {
        return safeBottom;
    }

    public static int getSafeWidth() {
        int w = BaseScreen.displayWidth - safeLeft - safeRight;
        return w > 320 ? w : 320;
    }

    public static int getSafeHeight() {
        int h = BaseScreen.displayHeight - safeTop - safeBottom;
        return h > 240 ? h : 240;
    }

    public static boolean consumeHudLayoutDirty() {
        if (!hudLayoutDirty) {
            return false;
        }
        hudLayoutDirty = false;
        return true;
    }

    public static void markHudLayoutDirty() {
        hudLayoutDirty = true;
    }

    // =========================================================================
    // FULLSCREEN & DISPLAY CUTOUT HANDLING
    // =========================================================================

    @SuppressWarnings("deprecation")
    public static void applyFullscreen(Activity activity) {
        if (activity == null) {
            return;
        }
        try {
            Window window = activity.getWindow();
            if (window == null) {
                return;
            }

            window.clearFlags(
                    WindowManager.LayoutParams.FLAG_FORCE_NOT_FULLSCREEN
                            | WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
                            | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION
            );

            if (Build.VERSION.SDK_INT >= 30) {
                // On API 30+ (Android 11-16), never mix deprecated FLAG_FULLSCREEN with
                // WindowInsetsController (triggers a flickering SystemUI top status-bar scrim).
                window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
                window.addFlags(
                        WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                );
            } else {
                window.addFlags(
                        WindowManager.LayoutParams.FLAG_FULLSCREEN
                                | WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                );
            }

            window.setStatusBarColor(0);
            window.setNavigationBarColor(0);
            if (Build.VERSION.SDK_INT >= 29) {
                window.setStatusBarContrastEnforced(false);
                window.setNavigationBarContrastEnforced(false);
            }

            if (Build.VERSION.SDK_INT >= 28) {
                WindowManager.LayoutParams lp = window.getAttributes();
                int desiredMode = (Build.VERSION.SDK_INT >= 30)
                        ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                        : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                if (lp.layoutInDisplayCutoutMode != desiredMode) {
                    lp.layoutInDisplayCutoutMode = desiredMode;
                    window.setAttributes(lp);
                }
            }

            View decor = window.getDecorView();
            if (decor != null) {
                decor.setFitsSystemWindows(false);
                if (decor.getPaddingLeft() != 0 || decor.getPaddingTop() != 0
                        || decor.getPaddingRight() != 0 || decor.getPaddingBottom() != 0) {
                    decor.setPadding(0, 0, 0, 0);
                }
            }

            if (Build.VERSION.SDK_INT >= 30) {
                window.setDecorFitsSystemWindows(false);
                WindowInsetsController ctrl = window.getInsetsController();
                if (ctrl != null) {
                    ctrl.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                    ctrl.setSystemBarsBehavior(
                            WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    );
                }
            } else if (decor != null) {
                decor.setSystemUiVisibility(LEGACY_IMMERSIVE_FLAGS);
            }

            attachInsetListener(activity);
        } catch (Throwable ignored) {
        }
    }

    @SuppressWarnings("deprecation")
    private static void attachInsetListener(Activity activity) {
        try {
            View content = activity.findViewById(android.R.id.content);
            if (content == null) {
                return;
            }
            stripPaddingRecursive(content);

            View prev = (listenerContentRef != null) ? listenerContentRef.get() : null;
            if (prev != content) {
                listenerContentRef = new WeakReference<View>(content);
                content.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                    @Override
                    public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                        stripPaddingRecursive(v);
                        extractInsets(insets);
                        if (Build.VERSION.SDK_INT >= 30) {
                            return WindowInsets.CONSUMED;
                        }
                        return insets.consumeSystemWindowInsets();
                    }
                });
            }

            WindowInsets rootInsets = content.getRootWindowInsets();
            if (rootInsets != null) {
                extractInsets(rootInsets);
            } else {
                content.requestApplyInsets();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void stripPaddingRecursive(View content) {
        try {
            content.setFitsSystemWindows(false);
            if (content.getPaddingLeft() != 0 || content.getPaddingTop() != 0
                    || content.getPaddingRight() != 0 || content.getPaddingBottom() != 0) {
                content.setPadding(0, 0, 0, 0);
            }
            if (content instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) content;
                int count = vg.getChildCount();
                for (int i = 0; i < count; i++) {
                    View child = vg.getChildAt(i);
                    if (child != null) {
                        child.setFitsSystemWindows(false);
                        if (child.getPaddingLeft() != 0 || child.getPaddingTop() != 0
                                || child.getPaddingRight() != 0 || child.getPaddingBottom() != 0) {
                            child.setPadding(0, 0, 0, 0);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void extractInsets(WindowInsets insets) {
        if (insets == null) {
            return;
        }
        int cLeft = 0;
        int cRight = 0;
        int cTop = 0;
        int cBottom = 0;
        int cornerH = 0;
        int cornerV = 0;

        try {
            if (Build.VERSION.SDK_INT >= 28) {
                DisplayCutout cutout = insets.getDisplayCutout();
                if (cutout != null) {
                    cLeft = cutout.getSafeInsetLeft();
                    cRight = cutout.getSafeInsetRight();
                    cTop = cutout.getSafeInsetTop();
                    cBottom = cutout.getSafeInsetBottom();
                }
            }
            if (Build.VERSION.SDK_INT >= 31) {
                int maxR = 0;
                RoundedCorner rc;
                rc = insets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT);
                if (rc != null && rc.getRadius() > maxR) maxR = rc.getRadius();
                rc = insets.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT);
                if (rc != null && rc.getRadius() > maxR) maxR = rc.getRadius();
                rc = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT);
                if (rc != null && rc.getRadius() > maxR) maxR = rc.getRadius();
                rc = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT);
                if (rc != null && rc.getRadius() > maxR) maxR = rc.getRadius();
                if (maxR > 0) {
                    // ~0.45 * radius keeps corner HUD controls clear of curved display edges
                    cornerH = (int) (maxR * 0.45f);
                    cornerV = (int) (maxR * 0.22f);
                }
            }
        } catch (Throwable ignored) {
        }

        rawCutoutLeftPx = cLeft;
        rawCutoutRightPx = cRight;
        rawCutoutTopPx = cTop;
        rawCutoutBottomPx = cBottom;
        rawCornerHorizPx = cornerH;
        rawCornerVertPx = cornerV;
        recomputeSafeInsets();
    }

    /**
     * Called from SimpleGLRenderer.onSurfaceChanged to compute viewWidth with float rounding.
     *
     * @return computed viewWidth (>= 320), or -1 if width/height are invalid.
     */
    public static int computeViewWidth(int surfaceWidth, int surfaceHeight) {
        if (surfaceWidth <= 0 || surfaceHeight <= 0) {
            return -1;
        }
        float aspect = (float) surfaceWidth / (float) surfaceHeight;
        int vw = Math.round(320.0f * aspect);
        if (vw < 320) {
            vw = 320;
        }
        return vw;
    }

    public static void onSurfaceChanged(int surfaceWidth, int surfaceHeight, int viewWidth, int viewHeight) {
        boolean sizeChanged = (surfaceWidth != surfaceWidthPx) || (surfaceHeight != surfaceHeightPx);
        surfaceWidthPx = surfaceWidth;
        surfaceHeightPx = surfaceHeight;
        recomputeSafeInsets(viewWidth, viewHeight);
        hudLayoutDirty = true;

        // Guard against SystemUI inset-fight loops: only re-apply fullscreen when dimensions actually changed.
        if (sizeChanged) {
            Host host = Host.instance;
            if (host != null) {
                try {
                    final Activity act = host;
                    act.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            applyFullscreen(act);
                        }
                    });
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static void recomputeSafeInsets() {
        int vw = BaseScreen.displayWidth > 0 ? BaseScreen.displayWidth : 480;
        int vh = BaseScreen.displayHeight > 0 ? BaseScreen.displayHeight : 320;
        recomputeSafeInsets(vw, vh);
    }

    private static void recomputeSafeInsets(int vw, int vh) {
        float sx = SimpleGLRenderer.scaleX;
        float sy = SimpleGLRenderer.scaleY;
        if (sx <= 0.01f && surfaceWidthPx > 0 && vw > 0) {
            sx = (float) surfaceWidthPx / (float) vw;
        }
        if (sy <= 0.01f && surfaceHeightPx > 0 && vh > 0) {
            sy = (float) surfaceHeightPx / (float) vh;
        }
        if (sx <= 0.01f) sx = 1.0f;
        if (sy <= 0.01f) sy = 1.0f;

        boolean wide = vw > 590;
        int minSide = wide ? 14 : 4;
        int cornerSide = (int) Math.ceil(rawCornerHorizPx / sx);
        if (cornerSide > minSide) {
            minSide = cornerSide;
        }

        int cutL = rawCutoutLeftPx > 0 ? ((int) Math.ceil(rawCutoutLeftPx / sx) + 4) : 0;
        int cutR = rawCutoutRightPx > 0 ? ((int) Math.ceil(rawCutoutRightPx / sx) + 4) : 0;
        int cutT = rawCutoutTopPx > 0 ? ((int) Math.ceil(rawCutoutTopPx / sy) + 2) : 0;
        int cutB = rawCutoutBottomPx > 0 ? ((int) Math.ceil(rawCutoutBottomPx / sy) + 2) : 0;

        int sl = cutL > minSide ? cutL : minSide;
        int sr = cutR > minSide ? cutR : minSide;
        int minTop = 4;
        int minBot = 6;
        int cornerV = (int) Math.ceil(rawCornerVertPx / sy);
        if (cornerV > minTop) minTop = cornerV;
        if (cornerV > minBot) minBot = cornerV;
        if (minTop > 10) minTop = 10;
        if (minBot > 12) minBot = 12;

        int st = cutT > minTop ? cutT : minTop;
        int sb = cutB > minBot ? cutB : minBot;

        // Clamp so inner playable HUD width is always >= 440 (or vw - 8 on narrow screens)
        int maxTotalH = vw - 440;
        if (maxTotalH < 8) {
            maxTotalH = 8;
        }
        if (sl + sr > maxTotalH) {
            float ratio = (float) maxTotalH / (float) (sl + sr);
            sl = (int) (sl * ratio);
            sr = (int) (sr * ratio);
        }
        if (st > 24) st = 24;
        if (sb > 24) sb = 24;

        if (sl != safeLeft || sr != safeRight || st != safeTop || sb != safeBottom) {
            safeLeft = sl;
            safeRight = sr;
            safeTop = st;
            safeBottom = sb;
            hudLayoutDirty = true;
        }
    }

    // =========================================================================
    // ACTIVITY LIFECYCLE HOOKS (AUDIO + DISPLAY)
    // =========================================================================

    public static void onHostCreate(Activity activity) {
        activityPaused = false;
        applyFullscreen(activity);
    }

    public static void onHostContentSet(Activity activity) {
        applyFullscreen(activity);
    }

    /**
     * Called right after super.onPause() in Host.onPause().
     * Halts GLGameView.process() via Host.hasFocus = false and kills all audio BEFORE
     * sensor/wakelock/GL pause/autoSave so no audio can leak or restart during minimize.
     */
    public static void onHostPauseBegin(Activity activity) {
        activityPaused = true;
        Host.hasFocus = false;
        RebornGamepad.resetTransientInputs();
        suspendAudio(true);
    }

    /**
     * Called at the end of Host.onPause() after view.onPause() and Host.applicationPaused = true.
     */
    public static void onHostPauseEnd() {
        activityPaused = true;
        Host.applicationPaused = true;
        Host.hasFocus = false;
        suspendAudio(true);
    }

    public static void onHostStop() {
        activityPaused = true;
        Host.applicationPaused = true;
        Host.hasFocus = false;
        suspendAudio(true);
    }

    public static void onHostDestroy() {
        activityPaused = true;
        windowFocused = false;
        Host.applicationPaused = true;
        Host.hasFocus = false;
        suspendAudio(true);
    }

    /**
     * Called at the end of Host.onResume() (replacing unconditional hasFocus = true).
     */
    public static void onHostResumeEnd(Activity activity) {
        applyFullscreen(activity);
        activityPaused = false;
        Host.applicationPaused = false;

        boolean focused = false;
        try {
            if (activity != null) {
                focused = activity.hasWindowFocus();
            }
        } catch (Throwable ignored) {
        }
        windowFocused = focused;
        Host.hasFocus = focused;
        if (focused) {
            resumeAudioIfAllowed();
        }
    }

    /**
     * Called from Host.onWindowFocusChanged(boolean).
     * Immediately silences audio when losing focus (Recents / App Switcher / Notification shade)
     * and resumes cleanly when focus returns and Activity is not paused.
     */
    public static void onHostWindowFocusChanged(Activity activity, boolean hasFocus) {
        windowFocused = hasFocus;
        Host.hasFocus = hasFocus && !activityPaused;
        if (hasFocus) {
            applyFullscreen(activity);
            if (!activityPaused) {
                resumeAudioIfAllowed();
            }
        } else {
            RebornGamepad.resetTransientInputs();
            suspendAudio(false);
        }
    }

    // =========================================================================
    // SYNCHRONIZED AUDIO ENGINE
    // =========================================================================

    public static boolean isAudioAllowed() {
        return !activityPaused && windowFocused && !Host.applicationPaused;
    }

    /**
     * Fires a safe Android haptic pulse (API 31+ VibratorManager, API 26+ VibrationEffect,
     * API 24-25 Vibrator fallback), honoring foreground lifecycle and 24ms debounce.
     * Invoked via PlatformBridge.triggerHaptic(int) which gates on FrontEnd.vibration.
     */
    @SuppressWarnings("deprecation")
    public static void triggerHapticPulse(int durationMs) {
        if (durationMs <= 0 || !isAudioAllowed()) {
            return;
        }
        int ms = durationMs > 250 ? 250 : durationMs;
        long now = System.nanoTime();
        synchronized (AUDIO_LOCK) {
            if (lastHapticNs != 0L && (now - lastHapticNs) < HAPTIC_MIN_INTERVAL_NS) {
                return;
            }
            lastHapticNs = now;
        }
        Host host = Host.instance;
        if (host == null) {
            return;
        }
        try {
            Vibrator vib = null;
            if (Build.VERSION.SDK_INT >= 31) {
                Object svc = host.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                if (svc instanceof VibratorManager) {
                    vib = ((VibratorManager) svc).getDefaultVibrator();
                }
            }
            if (vib == null) {
                Object svc = host.getSystemService(Context.VIBRATOR_SERVICE);
                if (svc instanceof Vibrator) {
                    vib = (Vibrator) svc;
                }
            }
            if (vib == null || !vib.hasVibrator()) {
                return;
            }
            if (Build.VERSION.SDK_INT >= 26) {
                vib.vibrate(VibrationEffect.createOneShot((long) ms, VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                vib.vibrate((long) ms);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Called from GameScreen when the in-game Pause Menu opens or closes (P2-AUD-01).
     * Pauses/resumes active looping world SoundPool streams cleanly without destroying stream IDs.
     */
    public static void onPauseMenuChanged(boolean paused) {
        synchronized (AUDIO_LOCK) {
            if (pauseMenuActive == paused) {
                return;
            }
            pauseMenuActive = paused;
            SoundPool pool = sfxPoolRef;
            if (paused) {
                if (pool != null) {
                    try {
                        pool.autoPause();
                        sfxAutoPaused = true;
                    } catch (Throwable ignored) {
                    }
                }
            } else if (isAudioAllowed()) {
                if (pool != null && sfxAutoPaused) {
                    try {
                        pool.autoResume();
                    } catch (Throwable ignored) {
                    }
                    sfxAutoPaused = false;
                }
            }
        }
    }

    /**
     * Synchronized SoundPool playback gate called by SoundBank.sfxPlayStereo (P1-AUD-01 + P1-AUD-03).
     * Holds AUDIO_LOCK across the lifecycle check, prior stream teardown, and SoundPool.play()
     * so background suspend can never race with SFX playback and re-triggered SFX never orphan
     * muted streams inside Android's 8-stream SoundPool mixer budget.
     */
    public static int playSfxSynchronized(
            SoundPool pool,
            int soundId,
            float volLeft,
            float volRight,
            int priority,
            int loopCount,
            int prevStreamId) {
        synchronized (AUDIO_LOCK) {
            if (pool == null || soundId == 0 || !SoundBank.soundEnabled || !isAudioAllowed()) {
                return 0;
            }
            if (pauseMenuActive && loopCount != 0) {
                return 0;
            }
            if (prevStreamId != 0) {
                stopSfxStream(pool, prevStreamId);
            }
            try {
                return pool.play(soundId, volLeft, volRight, priority, loopCount, 1.0f);
            } catch (Throwable ignored) {
                return 0;
            }
        }
    }

    public static void registerSoundPool(SoundPool pool, int[] streamIds, boolean[] playingFlags) {
        synchronized (AUDIO_LOCK) {
            sfxPoolRef = pool;
            sfxStreamIdsRef = streamIds;
            sfxPlayingRef = playingFlags;
            if ((!isAudioAllowed() || pauseMenuActive) && pool != null) {
                try {
                    pool.autoPause();
                    sfxAutoPaused = true;
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public static void musicSetFiles(int[] files) {
        synchronized (AUDIO_LOCK) {
            musicFiles = files;
            musicVolume = 100;
            musicCurrent = -1;
            musicLooping = false;
            musicPausedBySuspend = false;
        }
    }

    public static int musicGetCurrent() {
        synchronized (AUDIO_LOCK) {
            return musicCurrent;
        }
    }

    public static int musicGetVolume() {
        synchronized (AUDIO_LOCK) {
            return musicVolume;
        }
    }

    public static boolean musicLoad(int idx) {
        synchronized (AUDIO_LOCK) {
            return musicLoadLocked(idx);
        }
    }

    private static boolean musicLoadLocked(int idx) {
        releaseMusicLocked();
        if (musicFiles == null || idx < 0 || idx >= musicFiles.length) {
            musicCurrent = -1;
            return false;
        }
        Host host = Host.instance;
        if (host == null) {
            musicCurrent = -1;
            return false;
        }
        try {
            MediaPlayer mp = MediaPlayer.create(host, musicFiles[idx]);
            if (mp == null) {
                musicCurrent = -1;
                return false;
            }
            if (!isAudioAllowed() || !SoundBank.soundEnabled) {
                try {
                    mp.reset();
                    mp.release();
                } catch (Throwable ignored) {
                }
                musicCurrent = -1;
                return false;
            }
            musicPlayer = mp;
            musicCurrent = idx;
            musicPausedBySuspend = false;
            return true;
        } catch (Throwable ignored) {
            musicPlayer = null;
            musicCurrent = -1;
            return false;
        }
    }

    public static void musicPlay(int idx, boolean looping, int volume) {
        synchronized (AUDIO_LOCK) {
            if (!SoundBank.soundEnabled || !isAudioAllowed()) {
                return;
            }
            if (musicCurrent != idx || musicPlayer == null) {
                if (!musicLoadLocked(idx)) {
                    return;
                }
            }
            if (!SoundBank.soundEnabled || !isAudioAllowed() || musicPlayer == null) {
                releaseMusicLocked();
                return;
            }
            try {
                musicPlayer.setLooping(looping);
                float fVol = (volume >= 100) ? 1.0f : (volume <= 0 ? 0.0f : volume * 0.01f);
                musicPlayer.setVolume(fVol, fVol);
                if (!musicPlayer.isPlaying()) {
                    musicPlayer.start();
                }
                musicCurrent = idx;
                musicVolume = volume;
                musicLooping = looping;
                musicPausedBySuspend = false;
            } catch (Throwable t) {
                if (musicLoadLocked(idx) && musicPlayer != null && isAudioAllowed() && SoundBank.soundEnabled) {
                    try {
                        musicPlayer.setLooping(looping);
                        float fVol = (volume >= 100) ? 1.0f : (volume <= 0 ? 0.0f : volume * 0.01f);
                        musicPlayer.setVolume(fVol, fVol);
                        musicPlayer.start();
                        musicCurrent = idx;
                        musicVolume = volume;
                        musicLooping = looping;
                        musicPausedBySuspend = false;
                    } catch (Throwable ignored) {
                        releaseMusicLocked();
                    }
                }
            }
        }
    }

    public static void musicStop() {
        synchronized (AUDIO_LOCK) {
            releaseMusicLocked();
        }
    }

    public static void musicSetVolume(int vol) {
        synchronized (AUDIO_LOCK) {
            musicVolume = vol;
            if (musicPlayer != null) {
                try {
                    float fVol = (vol >= 100) ? 1.0f : (vol <= 0 ? 0.0f : vol * 0.01f);
                    musicPlayer.setVolume(fVol, fVol);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public static void stopSfxStream(SoundPool pool, int streamId) {
        if (pool == null || streamId == 0) {
            return;
        }
        try {
            pool.setLoop(streamId, 0);
            pool.setVolume(streamId, 0.0f, 0.0f);
            pool.stop(streamId);
        } catch (Throwable ignored) {
        }
    }

    public static void stopAllSfx() {
        synchronized (AUDIO_LOCK) {
            stopAllSfxLocked(false);
        }
    }

    public static void shutdownAudio() {
        synchronized (AUDIO_LOCK) {
            pauseMenuActive = false;
            releaseMusicLocked();
            stopAllSfxLocked(true);
            sfxPoolRef = null;
            sfxStreamIdsRef = null;
            sfxPlayingRef = null;
            sfxAutoPaused = false;
        }
    }

    private static void suspendAudio(boolean releaseMusic) {
        synchronized (AUDIO_LOCK) {
            if (releaseMusic) {
                releaseMusicLocked();
                stopAllSfxLocked(true);
            } else {
                // Transient focus loss (notification shade / app switcher): non-destructive pause
                // so looping world SFX (rotors, tanks, fire, alarms) resume seamlessly on refocus!
                if (musicPlayer != null) {
                    try {
                        if (musicPlayer.isPlaying()) {
                            musicPlayer.pause();
                            musicPausedBySuspend = true;
                        }
                    } catch (Throwable ignored) {
                        releaseMusicLocked();
                    }
                }
                pauseAllSfxLocked();
            }
        }
    }

    private static void resumeAudioIfAllowed() {
        synchronized (AUDIO_LOCK) {
            if (!isAudioAllowed()) {
                return;
            }
            if (sfxPoolRef != null && sfxAutoPaused && !pauseMenuActive) {
                try {
                    sfxPoolRef.autoResume();
                } catch (Throwable ignored) {
                }
                sfxAutoPaused = false;
            }
            if (musicPausedBySuspend) {
                musicPausedBySuspend = false;
                if (musicPlayer != null && SoundBank.soundEnabled && musicCurrent >= 0) {
                    try {
                        musicPlayer.setLooping(musicLooping);
                        float fVol = (musicVolume >= 100) ? 1.0f : (musicVolume <= 0 ? 0.0f : musicVolume * 0.01f);
                        musicPlayer.setVolume(fVol, fVol);
                        musicPlayer.start();
                    } catch (Throwable ignored) {
                        releaseMusicLocked();
                    }
                }
            }
        }
    }

    private static void pauseAllSfxLocked() {
        SoundPool pool = sfxPoolRef;
        if (pool != null) {
            try {
                pool.autoPause();
                sfxAutoPaused = true;
            } catch (Throwable ignored) {
            }
        }
    }

    private static void notifyGameSoundManagerSfxStopped() {
        try {
            if (!gsmLookupAttempted) {
                gsmLookupAttempted = true;
                Class<?> cls = Class.forName("com.fgol.game.GameSoundManager");
                gsmExternalStopMethod = cls.getMethod("onExternalSfxStopped");
            }
            if (gsmExternalStopMethod != null) {
                gsmExternalStopMethod.invoke(null);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void releaseMusicLocked() {
        musicPausedBySuspend = false;
        MediaPlayer mp = musicPlayer;
        musicPlayer = null;
        musicCurrent = -1;
        if (mp != null) {
            try {
                if (mp.isPlaying()) {
                    mp.pause();
                }
            } catch (Throwable ignored) {
            }
            try {
                mp.stop();
            } catch (Throwable ignored) {
            }
            try {
                mp.reset();
            } catch (Throwable ignored) {
            }
            try {
                mp.release();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void stopAllSfxLocked(boolean autoPausePool) {
        SoundPool pool = sfxPoolRef;
        if (pool != null) {
            if (autoPausePool) {
                try {
                    pool.autoPause();
                    sfxAutoPaused = true;
                } catch (Throwable ignored) {
                }
            }
            int[] ids = sfxStreamIdsRef;
            boolean[] playing = sfxPlayingRef;
            if (ids != null) {
                for (int i = 0; i < ids.length; i++) {
                    int sid = ids[i];
                    if (sid != 0) {
                        stopSfxStream(pool, sid);
                        ids[i] = 0;
                    }
                    if (playing != null && i < playing.length) {
                        playing[i] = false;
                    }
                }
            }
        }
        notifyGameSoundManagerSfxStopped();
    }
}
