package com.fgol.reborn;

import com.fgol.game.FrontEnd;
import com.fgol.lib.gfx.BaseScreen;
import com.fgol.lib.gfx.ClipRect;
import com.fgol.lib.gui.BitmapFont;
import com.fgol.platform.graphics.fgolGraphics;
import com.fgol.platform.system.SoundBank;

/**
 * Grabatron: REBORN v3 - Glossy Arcade Character Portrait Comms Box UI.
 *
 * Displays paced, non-overlapping 2-line ASCII story transmissions inside a chamfered
 * glossy RebornUiPanel with HD character portraits (assets/reborn/portrait_*.webp via
 * RebornGfx.drawPortrait), recessed portrait socket, faction accent stripe, smooth
 * 3-bar sinusoidal voice equalizer, subtle radio-chirp SFX on arrival, and Pixel 10 Pro /
 * 480x320 safe-area awareness. Zero heap allocations inside paint().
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
        "RADIO DALE 51.9"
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

    private static final String LABEL_COMMS_LIVE = "COMMS";
    private static final int QUEUE_CAP = 8;
    private static final int ENTER_MS = 200;
    private static final int EXIT_MS = 260;
    private static final int BREATH_GAP_MS = 240;
    private static final int MIN_INTERRUPT_HOLD_MS = 4500;

    private static final int[] qSpeaker = new int[QUEUE_CAP];
    private static final String[] qLine1 = new String[QUEUE_CAP];
    private static final String[] qLine2 = new String[QUEUE_CAP];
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
    private static int pulseClockMs = 0;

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
        int radarH = isHD ? 34 : 24;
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
        if (line1 == null || line1.length() == 0) {
            return;
        }
        if (speaker < 0 || speaker >= NUM_SPEAKERS) {
            speaker = SPEAKER_VEX;
        }
        if (line2 == null) {
            line2 = "";
        }
        // v9.1: Comfortable reading hold duration scaled by total message length (~8.5-13.5s)
        int textChars = line1.length() + line2.length();
        int readMs = 5600 + (textChars * 50);
        if (holdMs < readMs) {
            holdMs = readMs;
        }
        if (holdMs < 6800) {
            holdMs = 6800;
        } else if (holdMs > 13500) {
            holdMs = 13500;
        }

        // Deduplicate against currently displaying message
        if (active && curLine1 != null && curLine1.equals(line1)) {
            return;
        }
        // Deduplicate against queued messages
        for (int i = 0; i < qCount; i++) {
            int idx = (qHead + i) % QUEUE_CAP;
            if (qLine1[idx] != null && qLine1[idx].equals(line1)) {
                return;
            }
        }

        if (priority) {
            // Fast-fade non-priority chatter if it has already been readable for >= 1.8s
            if (active && !curPriority) {
                int targetEnd = elapsedMs + EXIT_MS;
                int minEnd = MIN_INTERRUPT_HOLD_MS + EXIT_MS;
                int fastHold = (targetEnd > minEnd ? targetEnd : minEnd) - EXIT_MS;
                if (fastHold < curHoldMs) {
                    curHoldMs = fastHold;
                }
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
                    }
                    kept++;
                }
            }
            qCount = kept;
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
        qHoldMs[tail] = holdMs;
        qPriority[tail] = priority;
        qCount++;

        if (!active && gapTimerMs <= 0) {
            popNext();
        }
    }

    private static void popNext() {
        if (qCount <= 0) {
            active = false;
            return;
        }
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
        // Subtle crisp radio-chirp SFX on incoming transmission (#133)
        try {
            SoundBank.sfxPlay(0, false, 48, 0);
        } catch (Throwable ignore) {
        }
    }

    public static void update(int deltaMs) {
        if (deltaMs < 0) {
            deltaMs = 0;
        } else if (deltaMs > 100) {
            deltaMs = 100;
        }
        pulseClockMs = (pulseClockMs + deltaMs) & 0x3FFFFFFF;

        if (!active) {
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

    /**
     * Paints the glossy beveled Character Portrait Comms Box cleanly above radarTopY.
     * Exact zero-overlap bounds preserved for both 714x320 and 480x320.
     */
    public static void paint(fgolGraphics g, int radarTopY) {
        if (g == null || !active || curLine1 == null) {
            return;
        }
        BitmapFont bodyFont = FrontEnd.fontSmall;
        BitmapFont hdrFont = FrontEnd.font;
        if (bodyFont == null) {
            bodyFont = hdrFont;
        }
        if (hdrFont == null) {
            hdrFont = bodyFont;
        }
        if (hdrFont == null || bodyFont == null) {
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

        // Compute enter/exit alpha (0..255) and slide offset
        int alpha = 255;
        int slideY = 0;
        if (elapsedMs < ENTER_MS) {
            int t = (elapsedMs * 255) / ENTER_MS;
            alpha = t;
            int inv = 255 - t;
            slideY = (inv * 14) / 255;
        } else {
            int exitStart = ENTER_MS + curHoldMs;
            if (elapsedMs > exitStart) {
                int rem = (exitStart + EXIT_MS) - elapsedMs;
                if (rem <= 0) {
                    return;
                }
                alpha = (rem * 255) / EXIT_MS;
                int inv = 255 - alpha;
                slideY = (inv * 8) / 255;
            }
        }
        if (alpha <= 4) {
            return;
        }

        boolean isHD = dh > 360;
        int boxH = isHD ? 68 : 48;
        int maxW = (safeW >= 660) ? (safeW - 190) : (safeW - 20);
        int boxW = isHD ? 560 : 420;
        if (boxW > maxW) {
            boxW = maxW;
        }
        if (boxW < 240) {
            boxW = 240;
        }

        int boxX = safeL + ((safeW - boxW) >> 1);
        // v9.1: On widescreen (e.g. Pixel 10 Pro 714x320), keep clear of bottom-left Module/Cap pill (<= safeL+176)
        if (!isHD && safeW >= 600) {
            int minLeft = safeL + 178;
            if (boxX < minLeft) {
                boxX = minLeft;
                int availW = (dw - safeR - 8) - boxX;
                if (availW >= 240 && boxW > availW) {
                    boxW = availW;
                }
            }
        }
        int boxY = computeBoxTopY(dh, safeT, safeB, safeW, radarTopY, isHD) + slideY;

        int accent = SPEAKER_ACCENTS[curSpeaker];
        int accentRgb = accent & 0x00FFFFFF;
        int cut = isHD ? 4 : 3;

        // 1. Glossy chamfered arcade hero panel + bold left faction stripe
        RebornUiPanel.drawArcadePanel(g, boxX, boxY, boxW, boxH, cut, accent, alpha, true);

        int stripeW = isHD ? 4 : 3;
        int stripeA = (alpha * 240) / 255;
        g.setBlendColor(-1);
        g.setColor((stripeA << 24) | accentRgb);
        g.fillRect(boxX + 1, boxY + cut, stripeW, boxH - (cut * 2));
        int sheenA = (alpha * 105) / 255;
        g.setColor((sheenA << 24) | 0x00FFFFFF);
        g.fillRect(boxX + 1 + stripeW, boxY + cut, 1, boxH - (cut * 2));

        // 2. Recessed Portrait Socket + HD Portrait + Corner Brackets + Top Glass Glint
        int pad = isHD ? 6 : 4;
        int portSize = boxH - (pad * 2);
        int portX = boxX + stripeW + pad + 2;
        int portY = boxY + pad;

        int socketA = (alpha * 225) / 255;
        int frameA = (alpha * 195) / 255;
        g.setColor((socketA << 24) | 0x050911);
        g.fillRect(portX - 1, portY - 1, portSize + 2, portSize + 2);

        RebornGfx.drawPortrait(g, PORTRAIT_KEYS[curSpeaker], portX, portY, portSize, portSize, alpha);

        // Subtle glass glint across portrait top + glowing 4-corner socket brackets
        int glintA = (alpha * 54) / 255;
        g.setBlendColor(-1);
        g.setColor((glintA << 24) | 0x00FFFFFF);
        g.fillRect(portX, portY, portSize, 1);

        int bLen = isHD ? 7 : 5;
        int px0 = portX - 1;
        int py0 = portY - 1;
        int px1 = portX + portSize;
        int py1 = portY + portSize;
        g.setColor((frameA << 24) | accentRgb);
        g.drawLine(px0, py0 + bLen, px0, py0);
        g.drawLine(px0, py0, px0 + bLen, py0);
        g.drawLine(px1 - bLen, py0, px1, py0);
        g.drawLine(px1, py0, px1, py0 + bLen);
        g.drawLine(px0, py1 - bLen, px0, py1);
        g.drawLine(px0, py1, px0 + bLen, py1);
        g.drawLine(px1 - bLen, py1, px1, py1);
        g.drawLine(px1, py1, px1, py1 - bLen);

        // 3. Text region (callsign header + 3-bar live voice equalizer + divider + 2 ASCII lines)
        int textX = portX + portSize + (isHD ? 10 : 7);
        int textW = (boxX + boxW - pad - 8) - textX;
        if (textW < 80) {
            RebornGfx.resetGraphicsState(g);
            return;
        }

        textClip.x0 = (short) textX;
        textClip.y0 = (short) boxY;
        textClip.w = (short) (textW + 4);
        textClip.h = (short) boxH;

        int hdrScale = isHD ? 36044 : 32768;
        int hdrY = boxY + (isHD ? 5 : 3);
        int eqW = 12;
        int eqH = isHD ? 11 : 8;
        int eqX = boxX + boxW - pad - 3 - eqW;
        int eqY = hdrY + (isHD ? 3 : 2);

        drawFittedText(
            g,
            hdrFont,
            SPEAKER_CALLSIGNS[curSpeaker],
            textX,
            hdrY,
            textW - (isHD ? 60 : 22),
            hdrScale,
            (alpha << 24) | accentRgb
        );

        // Smooth sinusoidal 3-bar animated voice equalizer (replaces v2 1-bit blinking square!)
        RebornUiPanel.drawArcadeEqualizer(g, eqX, eqY, eqH, pulseClockMs, accent, alpha);

        if (isHD && textW > 180) {
            int tagScale = 42598;
            int tagW = measureScaledWidth(bodyFont, LABEL_COMMS_LIVE, tagScale);
            int tagX = eqX - tagW - 6;
            if (tagX > textX + 100) {
                int tagA = (alpha * 170) / 255;
                g.setBlendColor((tagA << 24) | accentRgb);
                bodyFont.drawTextWithScale(g, LABEL_COMMS_LIVE, tagX, hdrY + 2, textClip, tagScale);
            }
        }

        // Luminous divider hairline under callsign
        int divY = boxY + (isHD ? 24 : 17);
        int divA = (alpha * 85) / 255;
        g.setBlendColor(-1);
        g.setColor((divA << 24) | accentRgb);
        g.fillRect(textX, divY, textW, 1);

        // Dialogue Line 1 & Line 2
        int bodyScale = isHD ? 55705 : 49152;
        int bodyColor = (alpha << 24) | 0x00F2F6FA;
        int line1Y = divY + (isHD ? 5 : 3);
        int lineStep = isHD ? 17 : 12;

        drawFittedText(g, bodyFont, curLine1, textX, line1Y, textW, bodyScale, bodyColor);
        if (curLine2 != null && curLine2.length() > 0) {
            drawFittedText(g, bodyFont, curLine2, textX, line1Y + lineStep, textW, bodyScale, bodyColor);
        }

        // v9.1: Subtle 1px remaining-time bar along bottom edge so player sees comms hold pacing
        if (curHoldMs > 0) {
            int holdElapsed = elapsedMs - ENTER_MS;
            if (holdElapsed < 0) {
                holdElapsed = 0;
            }
            int remMs = curHoldMs - holdElapsed;
            if (remMs > 0) {
                int barMaxW = boxW - (cut * 2) - 4;
                int barW = (int) ((((long) barMaxW) * ((long) remMs)) / (long) curHoldMs);
                if (barW > 0) {
                    int barA = (alpha * 140) / 255;
                    g.setBlendColor(-1);
                    g.setColor((barA << 24) | accentRgb);
                    g.fillRect(boxX + cut + 2, boxY + boxH - 2, barW, 1);
                }
            }
        }

        RebornGfx.resetGraphicsState(g);
    }

    static int measureScaledWidth(BitmapFont font, String text, int fpScale) {
        if (font == null || text == null || text.length() == 0) {
            return 0;
        }
        int saved = font.fpScale;
        font.fpScale = fpScale;
        int w = font.getTextWidth(text);
        font.fpScale = saved;
        return w;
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
