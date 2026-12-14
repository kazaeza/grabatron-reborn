package com.fgol.reborn;

import com.fgol.game.FrontEnd;
import com.fgol.lib.gfx.BaseScreen;
import com.fgol.lib.gfx.ClipRect;
import com.fgol.lib.gui.BitmapFont;
import com.fgol.platform.graphics.fgolGraphics;
import com.fgol.platform.system.SoundBank;

/**
 * Two-line field radio. The current transmission stays on the pause screen
 * after it leaves the air, until the next one plays or a run is cleared.
 */
public final class CommsDialogUI {

    public static final int SPEAKER_VEX = 0;
    public static final int SPEAKER_KANE = 1;
    public static final int SPEAKER_VANCE = 2;
    public static final int SPEAKER_HALE = 3;
    public static final int SPEAKER_ARCHON = 4;
    public static final int SPEAKER_DALE = 5;
    public static final int NUM_SPEAKERS = 6;

    private static final String[] SPEAKER_CALLSIGNS = {
        "ARCHIVIST VEX",
        "DIRECTOR KANE",
        "ICARUS-1 VANCE",
        "PRES. HALE",
        "ARCHON-ZERO",
        "DALE / 51.9 FM"
    };

    private static final String[] PORTRAIT_KEYS = {
        "portrait_vex",
        "portrait_kane",
        "portrait_vance",
        "portrait_hale",
        "portrait_archon",
        "portrait_dale"
    };

    private static final int[] SPEAKER_ACCENTS = {
        0xFF38E8FF,
        0xFFFF5533,
        0xFF4DA6FF,
        0xFFE8C85A,
        0xFFFFD25A,
        0xFF39FF88
    };

    private static final int QUEUE_CAP = 8;
    private static final int ENTER_MS = 200;
    private static final int EXIT_MS = 260;
    private static final int BREATH_GAP_MS = 480;
    private static final int CHATTER_EXPIRY_MS = 6500;
    private static final int MIN_INTERRUPT_HOLD_MS = 3000;

    private static final int[] qSpeaker = new int[QUEUE_CAP];
    private static final String[] qLine1 = new String[QUEUE_CAP];
    private static final String[] qLine2 = new String[QUEUE_CAP];
    private static final int[] qAgeMs = new int[QUEUE_CAP];
    private static final int[] qHoldMs = new int[QUEUE_CAP];
    private static final boolean[] qPriority = new boolean[QUEUE_CAP];
    private static int qHead = 0;
    private static int qCount = 0;

    private static boolean active = false;
    private static int curSpeaker = SPEAKER_VEX;
    private static String curLine1 = "";
    private static String curLine2 = "";
    private static int curHoldMs = 5000;
    private static boolean curPriority = false;
    private static int elapsedMs = 0;
    private static int gapTimerMs = 0;
    private static int silenceMs = 0;

    private static final ClipRect textClip = new ClipRect(0, 0, 480, 320);

    private CommsDialogUI() {
    }

    public static void preloadPortraits() {
        RebornGfx.preload(
            PORTRAIT_KEYS[0],
            PORTRAIT_KEYS[1],
            PORTRAIT_KEYS[2],
            PORTRAIT_KEYS[3],
            PORTRAIT_KEYS[4],
            PORTRAIT_KEYS[5]
        );
    }

    public static String getSpeakerCallsign(int speaker) {
        if (speaker < 0 || speaker >= NUM_SPEAKERS) {
            return SPEAKER_CALLSIGNS[0];
        }
        return SPEAKER_CALLSIGNS[speaker];
    }

    public static String getSpeakerPortraitKey(int speaker) {
        if (speaker < 0 || speaker >= NUM_SPEAKERS) {
            return PORTRAIT_KEYS[0];
        }
        return PORTRAIT_KEYS[speaker];
    }

    public static int getSpeakerAccent(int speaker) {
        if (speaker < 0 || speaker >= NUM_SPEAKERS) {
            return SPEAKER_ACCENTS[0];
        }
        return SPEAKER_ACCENTS[speaker];
    }

    public static void clearAll() {
        active = false;
        curLine1 = "";
        curLine2 = "";
        silenceMs = 0;
        CampaignHud.resetRadarHints();
        elapsedMs = 0;
        gapTimerMs = 0;
        qHead = 0;
        qCount = 0;
        for (int i = 0; i < QUEUE_CAP; i++) {
            qLine1[i] = null;
            qLine2[i] = null;
            qPriority[i] = false;
        }
    }

    static String lastCallsign() {
        return SPEAKER_CALLSIGNS[curSpeaker];
    }

    static String lastLine1() {
        return curLine1;
    }

    static String lastLine2() {
        return curLine2;
    }

    public static boolean isActiveOrQueued() {
        return active || qCount > 0;
    }

    public static boolean isActive() {
        return active;
    }

    /**
     * Returns the current top Y coordinate of the Comms Box when active, or 9999 when inactive.
     * Computed directly from display/safe-area metrics so Boss edge indicators stay above CommsBox
     * on Frame 0 (even before CommsDialogUI.paint() executes later in the same frame).
     */
    public static int getActiveBoxTopY() {
        if (!active || curLine1 == null) {
            return 9999;
        }
        int dw = BaseScreen.displayWidth;
        int dh = BaseScreen.displayHeight;
        if (dw <= 0 || dh <= 0) {
            return 9999;
        }
        int safeL = RebornDisplayAudio.getSafeLeft();
        int safeR = RebornDisplayAudio.getSafeRight();
        int safeT = RebornDisplayAudio.getSafeTop();
        int safeB = RebornDisplayAudio.getSafeBottom();
        int safeW = dw - safeL - safeR;
        if (safeW < 240) {
            safeW = dw;
        }
        boolean isHD = dh > 360;
        int radarH = CampaignHud.radarHeight(isHD);
        int radarTopY = dh - safeB - radarH - (isHD ? 6 : 4);
        return computeBoxTopY(dh, safeT, safeB, safeW, radarTopY, isHD);
    }

    private static int computeBoxTopY(int dh, int safeT, int safeB, int safeW, int radarTopY, boolean isHD) {
        int boxH = isHD ? 68 : 48;
        int boxY;
        if (!isHD && safeW < 600) {
            // Narrow 3:2/4:3 (e.g. 480x320): clear ModulePill (y=248..266) & CtrlWeapon (y=270) completely
            // V4-VIS-04: 320 - 6 - 120 = 194 -> box spans y=194..242 (drop-shadow ends at y=245, clear above ModulePill!)
            boxY = dh - safeB - 120;
            int maxAboveRadar = radarTopY - boxH - 5;
            if (boxY > maxAboveRadar) {
                boxY = maxAboveRadar;
            }
        } else {
            // Widescreen (e.g. Pixel 10 Pro 714x320): centered above WorldRadar (y=225..273)
            boxY = radarTopY - boxH - (isHD ? 8 : 5);
        }
        int minY = safeT + (isHD ? 74 : 46);
        if (boxY < minY) {
            boxY = minY;
        }
        return boxY;
    }

    public static void enqueue(int speaker, String line1, String line2, int holdMs, boolean priority) {
        if (line1 == null || line1.length() == 0 || offAir(speaker)) {
            return;
        }
        if (speaker < 0 || speaker >= NUM_SPEAKERS) {
            speaker = SPEAKER_VEX;
        }
        if (line2 == null) {
            line2 = "";
        }
        // A short call need not cover the claw for nine seconds. Full story
        // sentences still get a little over 7 s for 75 characters. Caller
        // timing remains a lower bound, including on the last line of a scene.
        int readMs = 2000 + (line1.length() + line2.length()) * 73;
        holdMs = Math.min(13500, Math.max(3900, Math.max(holdMs, readMs)));

        // A reply can repeat a question. Even the same speaker can follow the
        // same first sentence with new instructions, so compare all fields.
        if ((active || silenceMs < CHATTER_EXPIRY_MS) && curSpeaker == speaker
                && line1.equals(curLine1) && line2.equals(curLine2)) {
            if (active && priority) {
                curPriority = true;
                curHoldMs = Math.max(curHoldMs, holdMs);
            }
            return;
        }
        for (int i = 0; i < qCount; i++) {
            int idx = (qHead + i) % QUEUE_CAP;
            if (qSpeaker[idx] == speaker && line1.equals(qLine1[idx]) && line2.equals(qLine2[idx])) {
                if (priority) {
                    qPriority[idx] = true;
                    qHoldMs[idx] = Math.max(qHoldMs[idx], holdMs);
                }
                return;
            }
        }

        if (priority) {
            // Finish a readable phrase before cutting to an urgent call.
            if (active && !curPriority) {
                curHoldMs = Math.min(curHoldMs, Math.max(MIN_INTERRUPT_HOLD_MS, elapsedMs - ENTER_MS));
            }
            // Drop non-priority queued filler so priority beats play promptly in order
            int kept = 0;
            for (int i = 0; i < qCount; i++) {
                int src = (qHead + i) % QUEUE_CAP;
                if (qPriority[src]) {
                    int dst = (qHead + kept) % QUEUE_CAP;
                    if (dst != src) {
                        qSpeaker[dst] = qSpeaker[src];
                        qLine1[dst] = qLine1[src];
                        qLine2[dst] = qLine2[src];
                        qHoldMs[dst] = qHoldMs[src];
                        qPriority[dst] = true;
                        qAgeMs[dst] = qAgeMs[src];
                    }
                    kept++;
                }
            }
            while (qCount > kept) {
                int discarded = (qHead + --qCount) % QUEUE_CAP;
                qLine1[discarded] = null;
                qLine2[discarded] = null;
            }
        }

        if (qCount >= QUEUE_CAP) {
            if (!priority) {
                return;
            }
            qHead = (qHead + 1) % QUEUE_CAP;
            qCount--;
        }

        int tail = (qHead + qCount) % QUEUE_CAP;
        qSpeaker[tail] = speaker;
        qLine1[tail] = line1;
        qLine2[tail] = line2;
        qAgeMs[tail] = 0;
        qHoldMs[tail] = holdMs;
        qPriority[tail] = priority;
        qCount++;

        if (!active && gapTimerMs <= 0) {
            popNext();
        }
    }

    private static boolean offAir(int speaker) {
        return speaker == SPEAKER_DALE && !RebornNpcWorld.isDaleAlive();
    }

    private static void popNext() {
        // Local chatter loses its context while a story exchange is playing.
        while (qCount > 0 && (offAir(qSpeaker[qHead])
                || (!qPriority[qHead] && qAgeMs[qHead] >= CHATTER_EXPIRY_MS))) {
            qLine1[qHead] = null;
            qLine2[qHead] = null;
            qHead = (qHead + 1) % QUEUE_CAP;
            qCount--;
        }
        if (qCount <= 0) {
            active = false;
            return;
        }
        boolean openingCall = curLine1.length() == 0 || silenceMs >= 2400;
        silenceMs = 0;
        curSpeaker = qSpeaker[qHead];
        curLine1 = qLine1[qHead];
        curLine2 = qLine2[qHead];
        curHoldMs = qHoldMs[qHead];
        curPriority = qPriority[qHead];
        qLine1[qHead] = null;
        qLine2[qHead] = null;
        qHead = (qHead + 1) % QUEUE_CAP;
        qCount--;
        elapsedMs = 0;
        active = true;
        // One quiet squelch per exchange, even when speakers alternate.
        if (openingCall) {
            try {
                SoundBank.sfxPlay(0, false, 34, 0);
            } catch (Throwable ignore) {
            }
        }
    }

    public static void update(int deltaMs) {
        if (deltaMs < 0) {
            deltaMs = 0;
        } else if (deltaMs > 100) {
            deltaMs = 100;
        }
        for (int i = 0; i < qCount; i++) {
            qAgeMs[(qHead + i) % QUEUE_CAP] += deltaMs;
        }

        if (active && offAir(curSpeaker)) {
            active = false;
            gapTimerMs = BREATH_GAP_MS;
        }
        if (!active) {
            silenceMs = Math.min(CHATTER_EXPIRY_MS, silenceMs + deltaMs);
            if (gapTimerMs > 0) {
                gapTimerMs -= deltaMs;
            }
            if (gapTimerMs <= 0 && qCount > 0) {
                gapTimerMs = 0;
                popNext();
            }
            return;
        }

        elapsedMs += deltaMs;
        int totalMs = ENTER_MS + curHoldMs + EXIT_MS;
        if (elapsedMs >= totalMs) {
            active = false;
            elapsedMs = 0;
            gapTimerMs = BREATH_GAP_MS;
        }
    }

    // Fade in place. A vertical slide used to cross the radar and the narrow
    // screen's module button during the first and last frames of every call.
    public static void paint(fgolGraphics g, int radarTopY) {
        if (g == null || !active || curLine1 == null) {
            return;
        }
        BitmapFont bodyFont = FrontEnd.fontSmall;
        if (bodyFont == null) {
            bodyFont = FrontEnd.font;
        }
        if (bodyFont == null) {
            return;
        }

        int dw = BaseScreen.displayWidth;
        int dh = BaseScreen.displayHeight;
        if (dw <= 0 || dh <= 0) {
            return;
        }

        int safeL = RebornDisplayAudio.getSafeLeft();
        int safeR = RebornDisplayAudio.getSafeRight();
        int safeT = RebornDisplayAudio.getSafeTop();
        int safeB = RebornDisplayAudio.getSafeBottom();
        int safeW = dw - safeL - safeR;
        if (safeW < 240) {
            safeW = dw;
            safeL = 0;
        }

        int alpha = Math.min(255, elapsedMs * 255 / ENTER_MS);
        int remaining = ENTER_MS + curHoldMs - elapsedMs;
        if (remaining < 0) {
            alpha = Math.max(0, (EXIT_MS + remaining) * 255 / EXIT_MS);
        }
        if (alpha <= 4) {
            return;
        }

        boolean isHD = dh > 360;
        int boxH = isHD ? 68 : 48;
        int pad = isHD ? 6 : 4;
        int portSize = boxH - 2 * pad;
        int left = safeL + (!isHD && safeW >= 600 ? 178 : 8);
        int right = safeL + safeW - 8;
        int bodyScale = isHD ? 57344 : 49152;
        int lineW = Math.max(measureScaledWidth(bodyFont, curLine1, bodyScale),
                measureScaledWidth(bodyFont, curLine2, bodyScale));
        int textOffset = portSize + 3 * pad + 3;
        int boxW = Math.max(isHD ? 336 : 248, lineW + textOffset + pad + 12);
        boxW = Math.min(boxW, Math.min(isHD ? 560 : 420, right - left));
        if (boxW < textOffset + 88) {
            return;
        }
        int boxX = Math.max(left, safeL + ((safeW - boxW) >> 1));
        int boxY = computeBoxTopY(dh, safeT, safeB, safeW, radarTopY, isHD);
        int accent = SPEAKER_ACCENTS[curSpeaker];
        int rgb = accent & 0x00FFFFFF;
        CampaignHud.drawReceiver(g, boxX, boxY, boxW, boxH, accent, alpha);
        RebornGfx.drawPortrait(g, PORTRAIT_KEYS[curSpeaker],
                boxX + pad + 2, boxY + pad, portSize, portSize, alpha);

        int textX = boxX + textOffset;
        int textW = boxW - textOffset - pad - 3;
        textClip.x0 = (short) textX;
        textClip.y0 = (short) boxY;
        textClip.w = (short) textW;
        textClip.h = (short) boxH;
        int hdrY = boxY + (isHD ? 6 : 4);
        int headerScale = isHD ? 49152 : 42598;
        drawFittedText(g, bodyFont, SPEAKER_CALLSIGNS[curSpeaker], textX, hdrY,
                textW - 54, headerScale, (alpha << 24) | rgb);

        // A short tuning scale replaces the animated equalizer. Its needle
        // travels one way over the reading interval, then rests during fade.
        int dialX = textX + textW - 44;
        int dialY = hdrY + (isHD ? 6 : 4);
        g.setBlendColor(-1);
        g.setColor(((alpha / 3) << 24) | 0x00EBE6D8);
        g.fillRect(dialX, dialY, 41, 1);
        for (int tick = 0; tick <= 40; tick += 10) {
            g.fillRect(dialX + tick, dialY - 2, 1, 2);
        }
        int needle = 40 - 40 * Math.max(0, Math.min(remaining, curHoldMs)) / curHoldMs;
        g.setColor((alpha << 24) | rgb);
        g.fillRect(dialX + needle, dialY - 3, 2, 7);

        // Fit both lines together to avoid a sudden change in type size.
        if (lineW > textW - 5) {
            bodyScale = Math.max(19660, (bodyScale * (textW - 5)) / lineW);
        }
        int bodyColor = (alpha << 24) | 0x00FFF8E9;
        int lineStep = isHD ? 18 : 13;
        int firstY = boxY + (isHD ? 25 : 19);
        if (curLine2.length() == 0) {
            firstY += lineStep / 2;
        }
        drawFittedText(g, bodyFont, curLine1, textX, firstY, textW, bodyScale, bodyColor);
        drawFittedText(g, bodyFont, curLine2, textX, firstY + lineStep, textW, bodyScale, bodyColor);
        RebornGfx.resetGraphicsState(g);
    }

    static int measureScaledWidth(BitmapFont font, String text, int fpScale) {
        if (font == null || text == null || text.length() == 0) {
            return 0;
        }
        int saved = font.fpScale;
        font.fpScale = fpScale;
        try {
            return font.getTextWidth(text);
        } finally {
            font.fpScale = saved;
        }
    }

    static void drawFittedText(
            fgolGraphics g,
            BitmapFont font,
            String text,
            int x,
            int y,
            int maxW,
            int baseScale,
            int argbColor) {
        if (font == null || text == null || text.length() == 0 || maxW <= 8) {
            return;
        }
        int fitW = maxW - 4; // v9.1: 4px right-edge guard so trailing punctuation never clips
        if (fitW < 8) {
            fitW = maxW;
        }
        int scale = baseScale;
        int w = measureScaledWidth(font, text, scale);
        if (w > fitW && w > 0) {
            scale = (int) ((((long) baseScale) * ((long) fitW)) / (long) w);
            if (scale < 19660) {
                scale = 19660;
            }
        }
        g.setBlendColor(argbColor);
        font.drawTextWithScale(g, text, x, y, textClip, scale);
    }
}
