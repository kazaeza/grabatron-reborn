package com.fgol.reborn;

import com.fgol.game.CampaignBridge;
import com.fgol.game.FrontEnd;
import com.fgol.game.GameLogic;
import com.fgol.game.GameScreen;
import com.fgol.game.GfxBridge;
import com.fgol.game.MapScreen;
import com.fgol.game.ShipBridge;
import com.fgol.game.TiledLevel;
import com.fgol.lib.gfx.BaseScreen;
import com.fgol.lib.gfx.ClipRect;
import com.fgol.lib.gui.BitmapFont;
import com.fgol.lib.gui.control.GuiControl;
import com.fgol.lib.sys.FixedPoint;
import com.fgol.platform.graphics.fgolGraphics;

/**
 * Grabatron: REBORN v3 - Glossy Arcade Campaign HUD, Meridian Sector Barrier Curtains,
 * 2D Deep Vault Direction Indicator, Full-Intel Pause Story Dossier, Clearance-Aware
 * Map Sector Dossier, and GameOver Post-Run Progress Cards.
 *
 * Strictly zero per-frame allocations inside paint(), full 0xAARRGGBB colors, universal
 * BitmapFont ASCII strings, 0px overlap verified at 714x320 and 480x320, and
 * RebornGfx.resetGraphicsState(g) at every paint exit.
 */
public final class CampaignHud {

    private static final String[] CLUE_COUNT_LABELS = {
        "CLUES 0/6",
        "CLUES 1/6",
        "CLUES 2/6",
        "CLUES 3/6",
        "CLUES 4/6",
        "CLUES 5/6",
        "CLUES 6/6"
    };

    private static final String LABEL_DOSSIER = "STORY DOSSIER";
    private static final String LABEL_NEXT_TAG = "TARGET";
    private static final String LABEL_LOCKED_TAG = "LOCKED";
    private static final String LABEL_THROW_ULT = "THROW/ULT 3X";
    private static final String LABEL_OVERLOAD_1 = "OVERLOAD 1/3";
    private static final String LABEL_OVERLOAD_2 = "OVERLOAD 2/3";
    private static final String LABEL_ONE_MORE_HIT = "1 MORE HIT!";
    private static final String LABEL_B5_LOCKED = "LOCKED: T5 PWR 160";
    private static final String LABEL_B5_CH_LOCKED = "LOCKED: STAGE 5A";
    private static final String LABEL_B5_SMASH = "PWR 160 THROW/ULT";
    private static final String LABEL_B5_OV1 = "SEAL OVERLOAD 1/3!";
    private static final String LABEL_B5_OV2 = "SEAL OVERLOAD 2/3!";
    private static final String[] LABEL_CH_GOALS = {
        "CH.1 GOAL",
        "CH.1 GOAL",
        "CH.2 GOAL",
        "CH.3 GOAL",
        "STAGE 5A GOAL"
    };
    private static final String[] BEACON_TITLES = {
        "BEACON 1",
        "BEACON 2",
        "BEACON 3"
    };
    private static final String LABEL_BEACON_SYNCED = "SYNCED";
    private static final String LABEL_BEACON_HOVER = "HOVER SKY";
    private static final String[] BEACON_SYNC_LABELS = {
        "SYNC 0%",
        "SYNC 10%",
        "SYNC 20%",
        "SYNC 30%",
        "SYNC 40%",
        "SYNC 50%",
        "SYNC 60%",
        "SYNC 70%",
        "SYNC 80%",
        "SYNC 90%",
        "SYNC 100%"
    };
    private static final String LABEL_BP_LOCKED = "SOLARIS-0: BEAT CH.6 FOR BLUEPRINT";
    private static final String LABEL_BP_READY = "SOLARIS-0: BLUEPRINT UNLOCKED (HANGAR)";
    private static final String LABEL_BP_OWNED = "SOLARIS-0: COMMISSIONED - APEX SKY";

    private static final int[] LANDMARK_TILES = {
        CampaignManager.TILE_POWER_PLANT,
        CampaignManager.TILE_SAM_WALL,
        CampaignManager.TILE_EASTERN_RADAR,
        CampaignManager.TILE_BUNKER_SHAFT,
        CampaignManager.TILE_BUNKER_SHAFT_EAST
    };

    private static final ClipRect hudClip = new ClipRect(0, 0, 480, 320);
    private static final int[] tmpWorld = new int[2];
    private static final int[] tmpScreen = new int[2];
    private static final int[] tmpWorld2 = new int[2];
    private static final int[] tmpScreen2 = new int[2];
    private static int animClockMs = 0;

    // Zero-alloc cached label strings refreshed only when underlying ints change
    private static int cachedPwrVal = -1;
    private static int cachedCluesVal = -1;
    private static int cachedApexVal = -1;
    private static int cachedStageVal = -1;
    private static int cachedBankVal = -1;
    private static int cachedFleetCrVal = -1;
    private static int cachedFleetClawVal = -1;
    private static int cachedNextShipCostVal = -1;
    private static int cachedNextShipDiscVal = -1;
    private static boolean cachedPirateJammerVal = false;
    private static String cachedPwrClueLine = "PWR 10 - CLUES 0/6";
    private static String cachedGameOverLeftLine2 = "PWR 10 - CLUES 0/6";
    private static String cachedStagePwrTag = "STAGE 1A - PWR 10";
    private static String cachedBankLine = "BANK: 0 CR";
    private static String cachedNextGoalLine = "NEXT: MUSTAX T2 (3200 CR)";
    private static String cachedFleetMasteryLine = "UPGRADE SHIPS FOR FLEET MASTERY (+2% CR/CLAW)";

    private CampaignHud() {
    }

    public static void tickAnimation(int deltaMs) {
        if (deltaMs > 0 && deltaMs <= 100) {
            animClockMs = (animClockMs + deltaMs) & 0x3FFFFFFF;
        }
    }

    private static int getSmoothPulse255(int periodMs) {
        if (periodMs <= 0) {
            return 255;
        }
        int phase = (int) ((((long) (animClockMs % periodMs)) * 16777216L) / (long) periodMs);
        int s = 0;
        if (FixedPoint.sinlut != null) {
            s = FixedPoint.sinLut(phase); // -65536 .. +65536
        }
        int norm = ((s + 65536) * 255) >> 17; // 0..255
        if (norm < 0) {
            norm = 0;
        } else if (norm > 255) {
            norm = 255;
        }
        return norm;
    }

    private static int safeGetActiveShipPwr() {
        try {
            return ShipBridge.getActiveShipPowerRating();
        } catch (Throwable ignore) {
            return 10;
        }
    }

    private static int safeGetFleetCrBonusPct() {
        try {
            int p = ShipBridge.getFleetMasteryCrystalBonusPct();
            return p < 0 ? 0 : (p > 60 ? 60 : p); // §8.4 Fleet Mastery crystal cap = 60%
        } catch (Throwable ignore) {
            return 0;
        }
    }

    private static int safeGetFleetClawBonusPct() {
        try {
            int p = ShipBridge.getFleetMasteryClawDamageBonusPct();
            return p < 0 ? 0 : (p > 80 ? 80 : p);
        } catch (Throwable ignore) {
            return 0;
        }
    }

    private static int findNextUnownedShipIdx() {
        for (int s = 1; s <= 5; s++) {
            if (!CampaignBridge.isShipOwned(s)) {
                return s;
            }
        }
        return -1;
    }

    private static void refreshStaticHudStringsIfChanged() {
        int pwr = safeGetActiveShipPwr();
        int clues = CampaignManager.getUnlockedClueCount();
        int apex = CampaignManager.getApexRank();
        int stage = CampaignManager.getStageIndex();
        int bank = FrontEnd.totalCrystals;
        int fleetCr = safeGetFleetCrBonusPct();
        int fleetClaw = safeGetFleetClawBonusPct();
        boolean pirate = CampaignManager.isPirateJammerUnlocked();
        int totalBonus = CampaignManager.getEffectiveCrystalBonusPct();

        int nextShip = findNextUnownedShipIdx();
        int nextCost = 0;
        int nextDisc = 0;
        if (nextShip >= 1) {
            try {
                nextCost = ShipBridge.getEffectiveShipCost(nextShip);
                nextDisc = ShipBridge.getTradeInDiscountPct(nextShip);
            } catch (Throwable ignore) {
            }
        }

        if (pwr != cachedPwrVal || clues != cachedCluesVal) {
            cachedPwrClueLine = "PWR " + pwr + " - CLUES " + clues + "/6";
        }
        if (pwr != cachedPwrVal || clues != cachedCluesVal || fleetCr != cachedFleetCrVal || pirate != cachedPirateJammerVal) {
            if (fleetCr > 0) {
                cachedGameOverLeftLine2 = "PWR " + pwr + " - FLEET +" + fleetCr + "% CR/CLAW";
            } else {
                cachedGameOverLeftLine2 = cachedPwrClueLine;
            }
        }
        if (pwr != cachedPwrVal || stage != cachedStageVal || apex != cachedApexVal) {
            cachedStagePwrTag = CampaignManager.getCurrentStageCode() + " - PWR " + pwr;
        }
        if (fleetCr != cachedFleetCrVal || fleetClaw != cachedFleetClawVal || pirate != cachedPirateJammerVal) {
            if (fleetCr > 0) {
                cachedFleetMasteryLine = "FLEET MASTERY: +" + fleetCr + "% CR / +" + fleetClaw + "% CLAW";
            } else {
                cachedFleetMasteryLine = "UPGRADE SHIPS FOR FLEET MASTERY (+2% CR/CLAW)";
            }
        }
        if (bank != cachedBankVal || stage != cachedStageVal || apex != cachedApexVal
                || fleetCr != cachedFleetCrVal || pirate != cachedPirateJammerVal
                || nextCost != cachedNextShipCostVal || nextDisc != cachedNextShipDiscVal) {
            if (totalBonus > 0) {
                cachedBankLine = "BANK: " + bank + " CR (+" + totalBonus + "%)";
            } else {
                cachedBankLine = "BANK: " + bank + " CR";
            }
            cachedNextGoalLine = CampaignManager.getNextUnlockGoalLine();
        }
        cachedPwrVal = pwr;
        cachedCluesVal = clues;
        cachedApexVal = apex;
        cachedStageVal = stage;
        cachedBankVal = bank;
        cachedFleetCrVal = fleetCr;
        cachedFleetClawVal = fleetClaw;
        cachedPirateJammerVal = pirate;
        cachedNextShipCostVal = nextCost;
        cachedNextShipDiscVal = nextDisc;
    }

    // =========================================================================
    // 0. WORLD-SPACE MERIDIAN CONTAINMENT BARRIER CURTAINS (#135 + #136)
    // =========================================================================

    public static void paintWorldBarriers(fgolGraphics g) {
        if (g == null || GameScreen.game == null || GameScreen.game.gameState != 2
                || GameLogic.player == null || GameLogic.player.fpPos == null) {
            return;
        }
        int dw = BaseScreen.displayWidth;
        int dh = BaseScreen.displayHeight;
        if (dw <= 0 || dh <= 0) {
            return;
        }
        BitmapFont font = FrontEnd.fontSmall;
        if (font == null) {
            font = FrontEnd.font;
        }
        int safeT = RebornDisplayAudio.getSafeTop();
        int safeB = RebornDisplayAudio.getSafeBottom();
        int ptx = TiledLevel.worldToTileX(GameLogic.player.fpPos[0]);
        int pty = GameLogic.player.fpPos[1] >> 20;
        int camTileX = TiledLevel.worldToTileX(TiledLevel.fpGameCameraX);

        int curtainY = safeT + 34;
        int curtainBot = dh - safeB - 32;
        int curtainH = curtainBot - curtainY;
        if (curtainH < 40) {
            curtainY = 0;
            curtainH = dh;
        }

        // Vertical barriers B1..B4 (t112, t430, t716, t896)
        // Guard BOTH player and camera |dxTiles| <= 24 BEFORE worldToScreenPos() to prevent 32-bit int wrap!
        for (int i = 0; i < 4; i++) {
            if (!CampaignManager.isBarrierLockedForCurrentShip(i)) {
                continue;
            }
            int dxTiles = CampaignManager.BARRIER_TILE_X[i] - ptx;
            int camDxTiles = CampaignManager.BARRIER_TILE_X[i] - camTileX;
            if (dxTiles < -24 || dxTiles > 24 || camDxTiles < -24 || camDxTiles > 24) {
                continue;
            }
            tmpWorld[0] = CampaignManager.BARRIER_TILE_X[i] << 20;
            tmpWorld[1] = GameLogic.player.fpPos[1];
            TiledLevel.worldToScreenPos(tmpScreen, tmpWorld);
            int sx = tmpScreen[0];
            if (sx < -24 || sx > dw + 24) {
                continue;
            }
            int accent = CampaignManager.BARRIER_ACCENT_COLORS[i];
            boolean repulsing = CampaignManager.isBarrierRepulsing(i);
            int ovHits = CampaignManager.getBarrierOverloadHits(i);
            boolean ovFlash = CampaignManager.isBarrierOverloadFlashing(i);
            boolean canOv = CampaignManager.canOverloadBarrier(i);
            boolean chLocked = CampaignManager.isBarrierBlockedByChapter(i);
            RebornUiPanel.drawSectorBarrierCurtain(g, sx, curtainY, curtainH, animClockMs, repulsing || ovFlash, accent);

            // v8/v9 Crackling overload spark arcs strictly clamped inside curtain band [curtainY..curtainBot]
            if (ovHits > 0 || ovFlash) {
                int sparkColor = (ovHits >= 2 || ovFlash) ? 0xFF55FFA8 : 0xFFFFEE55;
                int seed = (animClockMs >> 5) + (i * 19);
                int segs = (ovHits >= 2 || ovFlash) ? 6 : 4;
                int stepY = curtainH / (segs + 1);
                g.setBlendColor(-1);
                g.setColor(sparkColor);
                for (int s = 1; s <= segs; s++) {
                    int sy0 = curtainY + (s * stepY);
                    int dir = (((seed + s * 7) & 1) == 0) ? 1 : -1;
                    int jag = 5 + ((seed + s * 13) & 7);
                    g.drawLine(sx, sy0, sx + (dir * jag), sy0 + 6);
                    g.drawLine(sx + (dir * jag), sy0 + 6, sx - (dir * (jag >> 1)), sy0 + 13);
                }
            }

            // Diegetic compact lock / overload sign floating cleanly on the barrier curtain (V-01 + L-06)
            if (font != null) {
                String topText;
                String botText;
                int topCol;
                int botCol;
                int pillAccent = accent;
                if (ovHits >= 2) {
                    topText = LABEL_OVERLOAD_2;
                    botText = LABEL_ONE_MORE_HIT;
                    topCol = 0xFF55FFA8;
                    botCol = RebornUiPanel.HUD_TEXT_WHITE;
                    pillAccent = 0xFF55FFA8;
                } else if (ovHits == 1) {
                    topText = LABEL_OVERLOAD_1;
                    botText = LABEL_THROW_ULT;
                    topCol = 0xFFFFEE55;
                    botCol = 0xFF55FFA8;
                    pillAccent = 0xFFFFCC33;
                } else if (canOv) {
                    topText = CampaignManager.BARRIER_SHORT_TAGS[i];
                    botText = LABEL_THROW_ULT;
                    topCol = 0xFFFFE299;
                    botCol = 0xFF55FFA8;
                } else if (chLocked) {
                    topText = LABEL_LOCKED_TAG;
                    botText = LABEL_CH_GOALS[i];
                    topCol = 0xFFFF5555;
                    botCol = 0xFFFFD866;
                } else {
                    topText = LABEL_LOCKED_TAG;
                    botText = CampaignManager.BARRIER_SHORT_TAGS[i];
                    topCol = 0xFFFF5555;
                    botCol = 0xFFFFE299;
                }
                int pillW = 78;
                int pillH = 25;
                int px = sx - (pillW >> 1);
                if (px < 8) {
                    px = 8;
                }
                if (px + pillW > dw - 8) {
                    px = dw - 8 - pillW;
                }
                int py = (dh >> 1) - 18;
                if (py < safeT + 46) {
                    py = safeT + 46;
                }
                if (py + pillH > dh - safeB - 70) {
                    py = dh - safeB - 70 - pillH;
                }
                RebornUiPanel.drawArcadePanel(g, px, py, pillW, pillH, 2, pillAccent, 224, false);
                drawClippedFittedShadowed(g, font, topText, px + 5, py + 4, pillW - 10, 32768, topCol, px, py, pillW, pillH);
                drawClippedFittedShadowed(g, font, botText, px + 5, py + 14, pillW - 10, 32768, botCol, px, py, pillW, pillH);
            }
        }

        // Horizontal Deep Vault Blast Seal B5 (tileY = 16, tileX = 992..1148)
        // Strict <= 24 tile player+camera proximity & endpoint clamping BEFORE worldToScreenPos()!
        if (CampaignManager.isBarrierLockedForCurrentShip(CampaignManager.BARRIER_B5_DEEP_VAULT)) {
            int dyTiles = CampaignManager.BARRIER_VAULT_TILE_Y - pty;
            if (ptx >= CampaignManager.BARRIER_VAULT_MIN_X - 24 && ptx <= 1148 + 24
                    && camTileX >= CampaignManager.BARRIER_VAULT_MIN_X - 24 && camTileX <= 1148 + 24
                    && dyTiles >= -24 && dyTiles <= 24) {
                int leftTile = ptx - 24;
                if (camTileX - 24 > leftTile) {
                    leftTile = camTileX - 24;
                }
                if (leftTile < CampaignManager.BARRIER_VAULT_MIN_X) {
                    leftTile = CampaignManager.BARRIER_VAULT_MIN_X;
                }
                int rightTile = ptx + 24;
                if (camTileX + 24 < rightTile) {
                    rightTile = camTileX + 24;
                }
                if (rightTile > 1148) {
                    rightTile = 1148;
                }
                if (rightTile > leftTile) {
                    tmpWorld[0] = leftTile << 20;
                    tmpWorld[1] = CampaignManager.BARRIER_VAULT_TILE_Y << 20;
                    tmpWorld2[0] = rightTile << 20;
                    tmpWorld2[1] = CampaignManager.BARRIER_VAULT_TILE_Y << 20;
                    TiledLevel.worldToScreenPos(tmpScreen, tmpWorld);
                    TiledLevel.worldToScreenPos(tmpScreen2, tmpWorld2);
                    int sy = tmpScreen[1];
                    if (sy >= -20 && sy <= dh + 20) {
                        int lx = tmpScreen[0];
                        int rx = tmpScreen2[0];
                        if (lx < 0) {
                            lx = 0;
                        }
                        if (rx > dw) {
                            rx = dw;
                        }
                        if (rx > lx + 8) {
                            boolean rep = CampaignManager.isBarrierRepulsing(CampaignManager.BARRIER_B5_DEEP_VAULT);
                            int b5Ov = CampaignManager.getBarrierOverloadHits(CampaignManager.BARRIER_B5_DEEP_VAULT);
                            boolean b5Flash = CampaignManager.isBarrierOverloadFlashing(CampaignManager.BARRIER_B5_DEEP_VAULT);
                            boolean b5CanOv = CampaignManager.canOverloadBarrier(CampaignManager.BARRIER_B5_DEEP_VAULT);
                            boolean b5ChLocked = CampaignManager.isBarrierBlockedByChapter(CampaignManager.BARRIER_B5_DEEP_VAULT);
                            RebornUiPanel.drawHorizontalBarrierCurtain(g, lx, rx, sy, animClockMs, rep || b5Flash, 0xFFFF2244);
                            if (b5Ov > 0 || b5Flash) {
                                int sparkCol = (b5Ov >= 2 || b5Flash) ? 0xFF55FFA8 : 0xFFFFEE55;
                                int seed = (animClockMs >> 5) + 91;
                                int span = rx - lx;
                                int stepX = span / 5;
                                if (stepX >= 12) {
                                    g.setBlendColor(-1);
                                    g.setColor(sparkCol);
                                    for (int s = 1; s <= 4; s++) {
                                        int sx0 = lx + (s * stepX);
                                        int dir = (((seed + s * 5) & 1) == 0) ? 1 : -1;
                                        int jag = 4 + ((seed + s * 11) & 5);
                                        g.drawLine(sx0, sy, sx0 + 6, sy + (dir * jag));
                                        g.drawLine(sx0 + 6, sy + (dir * jag), sx0 + 12, sy - (dir * (jag >> 1)));
                                    }
                                }
                            }
                            if (font != null) {
                                String b5Text;
                                int b5Accent = 0xFFFF2244;
                                int b5TxtCol = 0xFFFFD866;
                                if (b5Ov >= 2) {
                                    b5Text = LABEL_B5_OV2;
                                    b5Accent = 0xFF55FFA8;
                                    b5TxtCol = 0xFF55FFA8;
                                } else if (b5Ov == 1) {
                                    b5Text = LABEL_B5_OV1;
                                    b5Accent = 0xFFFFCC33;
                                    b5TxtCol = 0xFFFFEE55;
                                } else if (b5CanOv) {
                                    b5Text = LABEL_B5_SMASH;
                                    b5TxtCol = 0xFF55FFA8;
                                } else if (b5ChLocked) {
                                    b5Text = LABEL_B5_CH_LOCKED;
                                } else {
                                    b5Text = LABEL_B5_LOCKED;
                                }
                                int pillW = 108;
                                int pillH = 16;
                                int cx = (lx + rx) >> 1;
                                int px = cx - (pillW >> 1);
                                if (px < 8) {
                                    px = 8;
                                }
                                if (px + pillW > dw - 8) {
                                    px = dw - 8 - pillW;
                                }
                                int py = sy - 20;
                                if (py < safeT + 44) {
                                    py = sy + 6;
                                }
                                RebornUiPanel.drawArcadePanel(g, px, py, pillW, pillH, 2, b5Accent, 224, false);
                                drawClippedFittedShadowed(g, font, b5Text, px + 5, py + 4, pillW - 10, 32768, b5TxtCol, px, py, pillW, pillH);
                            }
                        }
                    }
                }
            }
        }

        // L-02: Stage 6B Visible Sky Harmonic Beacons (vertical light pillars + pulsing sky rings + live sync!)
        if (CampaignManager.getStageIndex() == CampaignManager.STAGE_6B) {
            paintStage6BSkyBeacons(g, dw, dh, safeT, safeB, curtainY, curtainH, ptx, pty, camTileX, font);
        }

        // §2.1 / §7.3: Generalized RebornOps World Beacons (Delivery, Exfil, Blitz Gates, Zone Hold, Secrets) & Live HVT Chevron!
        paintOpsWorldBeacons(g, dw, dh, safeT, safeB, curtainY, curtainH, ptx, pty, camTileX, font);
        paintOpsHvtMarker(g, dw, dh, safeT, safeB, ptx, camTileX, font);

        RebornGfx.resetGraphicsState(g);
    }

    /**
     * Reusable zero-alloc world-space additive light pillar + pulsing sky/ground ring + status pill
     * shared by Stage 6B Sky Beacons and all RebornOps beacons (Ops, Exfil, Blitz Gates, Hold, Secrets).
     * v9.1: Strict cave/surface layer isolation & true world-Y anchoring (pillars NEVER leak out of caves
     * or clamp/follow the player vertically!).
     */
    private static void drawWorldLightBeacon(
            fgolGraphics g,
            int dw, int dh,
            int safeT, int safeB,
            int pillarY, int pillarH,
            int btx, int bty,
            int rgb,
            String title,
            String status,
            int statusCol,
            int progressPct,
            boolean dimSynced,
            boolean highlightActive,
            BitmapFont font,
            int ptx, int pty, int camTileX,
            int pulse255) {
        int dxP = btx - ptx;
        int dxC = btx - camTileX;
        if (dxP < -24 || dxP > 24 || dxC < -24 || dxC > 24) {
            return;
        }
        int camTileY = TiledLevel.fpGameCameraY >> 20;
        boolean isCaveBeacon = (bty >= 16);
        int dyP = bty - pty;
        int dyC = bty - camTileY;
        if (isCaveBeacon) {
            // Strictly hide underground beacons whenever player/camera are on surface or >6 tiles vertically away
            if (pty < 14 || camTileY < 13 || dyP < -6 || dyP > 6 || dyC < -6 || dyC > 6) {
                return;
            }
        } else {
            // Strictly hide surface/sky beacons when player/camera are underground
            if (pty >= 16 || camTileY >= 16 || dyP < -14 || dyP > 14 || dyC < -14 || dyC > 14) {
                return;
            }
        }
        tmpWorld[0] = TiledLevel.tileCentreToWorldX(btx);
        tmpWorld[1] = (bty << 20) + 524288;
        TiledLevel.worldToScreenPos(tmpScreen, tmpWorld);
        int sx = tmpScreen[0];
        int sy = tmpScreen[1];
        if (sx < -32 || sx > dw + 32) {
            return;
        }
        if (isCaveBeacon && (sy < -64 || sy > dh + 64)) {
            return;
        }
        if (!isCaveBeacon && sy < -48) {
            return;
        }

        int accentArgb = 0xFF000000 | (rgb & 0x00FFFFFF);
        int cleanRgb = rgb & 0x00FFFFFF;

        // World-anchored vertical beam: compact local column inside caves (never pierces cave ceiling!),
        // upward sky column on surface (never pierces downward into ground!)
        int beamTop = isCaveBeacon ? (sy - 68) : pillarY;
        int beamBot = isCaveBeacon ? (sy + 12) : (sy + 6);
        int maxBot = pillarY + pillarH;
        if (beamTop < pillarY) {
            beamTop = pillarY;
        }
        if (beamBot > maxBot) {
            beamBot = maxBot;
        }
        int beamH = beamBot - beamTop;

        int outerA = dimSynced ? 22 : (highlightActive ? 48 : (28 + ((pulse255 * 20) / 255)));
        int coreA = dimSynced ? 56 : (highlightActive ? 116 : (68 + ((pulse255 * 40) / 255)));
        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);
        if (beamH > 4) {
            g.setColor((outerA << 24) | cleanRgb);
            g.fillRect(sx - 6, beamTop, 12, beamH);
            g.setColor((coreA << 24) | cleanRgb);
            g.fillRect(sx - 2, beamTop, 4, beamH);
            g.setColor((coreA << 24) | 0x00FFFFFF);
            g.drawLine(sx, beamTop, sx, beamBot);
        }

        // Strict world-Y ring anchor (ZERO screen-edge clamping so pillars NEVER follow the player!)
        int ringY = sy;
        int outerR = dimSynced ? 12 : (13 + ((pulse255 * 5) / 255));
        int innerR = dimSynced ? 6 : (7 + ((pulse255 * 3) / 255));
        int ringRot = (animClockMs * 10000) & 0xFFFFFF;
        if (ringY >= pillarY - 12 && ringY <= maxBot + 12) {
            RebornUiPanel.drawDiamond(g, sx, ringY, innerR, innerR, (0xEE << 24) | cleanRgb);
            RebornUiPanel.drawDiamond(g, sx, ringY, 3, 3, 0xFFFFFFFF);
            RebornUiPanel.drawExpandingShockRing(g, sx, ringY, outerR, outerR, ringRot, 24,
                    (0xB8 << 24) | cleanRgb, (0x77 << 24) | 0x00FFFFFF, true);
        }

        if (font != null && title != null && title.length() > 0
                && ringY >= safeT + 26 && ringY <= dh - safeB - 34) {
            boolean showBar = progressPct >= 0 && progressPct <= 100;
            boolean hasSub = status != null && status.length() > 0;
            int pillW = 74;
            int pillH = showBar ? 28 : (hasSub ? 25 : 16);
            int px = sx - (pillW >> 1);
            if (px < 8) {
                px = 8;
            }
            if (px + pillW > dw - 8) {
                px = dw - 8 - pillW;
            }
            int py = ringY - outerR - pillH - 4;
            if (py < safeT + 40) {
                py = ringY + outerR + 4;
            }
            if (py + pillH > dh - safeB - 46) {
                py = dh - safeB - 46 - pillH;
            }
            RebornUiPanel.drawArcadePanel(g, px, py, pillW, pillH, 2, accentArgb, 224, false);
            drawClippedFittedShadowed(g, font, title, px + 5, py + 4, pillW - 10, 32768, RebornUiPanel.HUD_TEXT_WHITE, px, py, pillW, pillH);
            if (hasSub) {
                drawClippedFittedShadowed(g, font, status, px + 5, py + 14, pillW - 10, 32768, statusCol, px, py, pillW, pillH);
            }
            if (showBar) {
                int barX = px + 5;
                int barY = py + pillH - 4;
                int barW = pillW - 10;
                int fillW = (barW * progressPct) / 100;
                g.setBlendColor(-1);
                g.setColor(0xCC060C16);
                g.fillRect(barX, barY, barW, 2);
                if (fillW > 0) {
                    g.setColor(accentArgb);
                    g.fillRect(barX, barY, fillW, 2);
                }
            }
        }
    }

    /**
     * L-02: Renders the 3 Stage 6B Harmonic Sky Beacons (tx=940, 1020, 1085 @ ty=7.5) in world space.
     */
    private static void paintStage6BSkyBeacons(
            fgolGraphics g,
            int dw, int dh,
            int safeT, int safeB,
            int pillarY, int pillarH,
            int ptx, int pty, int camTileX,
            BitmapFont font) {
        int count = CampaignManager.getStage6BBeaconCount();
        int mask = CampaignManager.getStage6BBeaconMask();
        int activeIdx = CampaignManager.getStage6BActiveBeaconIdx();
        int dwellPerc = CampaignManager.getStage6BDwellPerc();
        int pulse255 = getSmoothPulse255(1000);

        for (int b = 0; b < count; b++) {
            int btx = CampaignManager.getStage6BBeaconTileX(b);
            boolean synced = (mask & (1 << b)) != 0;
            boolean syncing = !synced && activeIdx == b && dwellPerc > 0;
            int rgb = synced ? 0x0055FFA8 : (syncing ? 0x00FFD25A : 0x0038E8FF);
            String title = (b < BEACON_TITLES.length) ? BEACON_TITLES[b] : BEACON_TITLES[0];
            String status;
            int statusCol;
            if (synced) {
                status = LABEL_BEACON_SYNCED;
                statusCol = 0xFF55FFA8;
            } else if (syncing) {
                int bucket = dwellPerc / 10;
                if (bucket < 0) bucket = 0;
                if (bucket > 10) bucket = 10;
                status = BEACON_SYNC_LABELS[bucket];
                statusCol = 0xFFFFEE55;
            } else {
                status = LABEL_BEACON_HOVER;
                statusCol = 0xFF98F4FF;
            }
            drawWorldLightBeacon(g, dw, dh, safeT, safeB, pillarY, pillarH,
                    btx, 7, rgb, title, status, statusCol,
                    syncing ? dwellPerc : -1, synced, syncing, font, ptx, pty, camTileX, pulse255);
        }
    }

    /**
     * §2.1 / §7.3: Generalized RebornOps World Beacons (Ops zones, Exfil pillars, Blitz gates,
     * Zone Hold rings, and discovered Secret Lock rings) — ZERO new sprites, ZERO allocs!
     */
    private static void paintOpsWorldBeacons(
            fgolGraphics g,
            int dw, int dh,
            int safeT, int safeB,
            int pillarY, int pillarH,
            int ptx, int pty, int camTileX,
            BitmapFont font) {
        int count;
        try {
            count = RebornOps.getBeaconCount();
        } catch (Throwable ignore) {
            return;
        }
        if (count <= 0) {
            return;
        }
        int pulse255 = getSmoothPulse255(1000);
        for (int i = 0; i < count; i++) {
            try {
                int btx = RebornOps.getBeaconTileX(i);
                int bty = RebornOps.getBeaconTileY(i);
                int col = RebornOps.getBeaconColor(i);
                int pct = RebornOps.getBeaconProgressPct(i);
                String title = RebornOps.getBeaconTitle(i);
                String sub = RebornOps.getBeaconSubLabel(i);
                drawWorldLightBeacon(g, dw, dh, safeT, safeB, pillarY, pillarH,
                        btx, bty, col & 0x00FFFFFF, title, sub, 0xFF000000 | (col & 0x00FFFFFF),
                        pct, false, pct > 0, font, ptx, pty, camTileX, pulse255);
            } catch (Throwable ignore) {
            }
        }
    }

    /**
     * §2.1 / §7.3: Live World-Space Named HVT Reticle & HP Bar (OP_2_2 RED-1, OP_4_1 IRON-0),
     * strictly <= 24-tile player+camera guarded before worldToScreenPos()!
     */
    private static void paintOpsHvtMarker(
            fgolGraphics g,
            int dw, int dh,
            int safeT, int safeB,
            int ptx, int camTileX,
            BitmapFont font) {
        int[] hvtPos;
        int hvtCol;
        int hvtHpPct;
        String hvtLabel;
        try {
            if (!RebornOps.hasActiveHvt()) {
                return;
            }
            hvtPos = RebornOps.getHvtWorldPos();
            if (hvtPos == null || hvtPos.length < 2) {
                return;
            }
            hvtCol = RebornOps.getHvtColor();
            hvtHpPct = RebornOps.getHvtHpPct();
            hvtLabel = RebornOps.getHvtLabel();
        } catch (Throwable ignore) {
            return;
        }

        int htx = TiledLevel.worldToTileX(hvtPos[0]);
        int dxP = htx - ptx;
        int dxC = htx - camTileX;
        if (dxP < -24 || dxP > 24 || dxC < -24 || dxC > 24) {
            return;
        }
        tmpWorld[0] = hvtPos[0];
        tmpWorld[1] = hvtPos[1];
        TiledLevel.worldToScreenPos(tmpScreen, tmpWorld);
        int sx = tmpScreen[0];
        int sy = tmpScreen[1];
        if (sx < -24 || sx > dw + 24 || sy < -24 || sy > dh + 24) {
            return;
        }

        int pulse255 = getSmoothPulse255(800);
        int rgb = hvtCol & 0x00FFFFFF;
        int accentArgb = 0xFF000000 | rgb;
        int r = 16 + ((pulse255 * 5) / 255);
        int rot = (animClockMs * 14000) & 0xFFFFFF;
        RebornUiPanel.drawExpandingShockRing(g, sx, sy, r, r, rot, 8, accentArgb, 0xCCFFFFFF, true);

        // Downward HVT pointer chevron + compact HP bar & callsign above target
        int bob = (pulse255 * 3) / 255;
        int chevY = sy - r - 6 - bob;
        if (chevY < safeT + 44) {
            chevY = safeT + 44;
        }
        RebornUiPanel.drawArrowTri(g, sx, chevY, 4, RebornUiPanel.DIR_DOWN, accentArgb);
        if (font != null && hvtLabel != null && hvtLabel.length() > 0) {
            int pillW = 76;
            int pillH = 19;
            int px = sx - (pillW >> 1);
            if (px < 8) px = 8;
            if (px + pillW > dw - 8) px = dw - 8 - pillW;
            int py = chevY - pillH - 3;
            if (py < safeT + 36) py = sy + r + 5;
            if (py + pillH > dh - safeB - 40) py = dh - safeB - 40 - pillH;
            RebornUiPanel.drawArcadePanel(g, px, py, pillW, pillH, 2, accentArgb, 224, false);
            drawClippedFittedShadowed(g, font, hvtLabel, px + 4, py + 4, pillW - 8, 32768, accentArgb, px, py, pillW, pillH);
            int barX = px + 4;
            int barY = py + pillH - 4;
            int barW = pillW - 8;
            int clampedPct = hvtHpPct < 0 ? 0 : (hvtHpPct > 100 ? 100 : hvtHpPct);
            int fillW = (barW * clampedPct) / 100;
            g.setBlendColor(-1);
            g.setColor(0xCC060C16);
            g.fillRect(barX, barY, barW, 2);
            if (fillW > 0) {
                g.setColor(accentArgb);
                g.fillRect(barX, barY, fillW, 2);
            }
        }
    }

    // =========================================================================
    // 1. IN-FLIGHT GLOSSY WORLD RADAR + 2D VAULT ARROW + PORTRAIT COMMS BOX
    // =========================================================================

    public static void paintGameplayHudAndComms(fgolGraphics g) {
        if (g == null || GameScreen.game == null) {
            return;
        }
        if (GameScreen.game.gameState != 2 || GameScreen.isPaused()
                || GameScreen.isOnGameOverScreen() || GameScreen.isGameOverSeq) {
            return;
        }

        int dw = BaseScreen.displayWidth;
        int dh = BaseScreen.displayHeight;
        if (dw <= 0 || dh <= 0) {
            return;
        }

        int safeL = RebornDisplayAudio.getSafeLeft();
        int safeR = RebornDisplayAudio.getSafeRight();
        int safeB = RebornDisplayAudio.getSafeBottom();
        int safeW = dw - safeL - safeR;
        if (safeW < 240) {
            safeW = dw;
            safeL = 0;
        }

        boolean isHD = dh > 360;
        int stripH = isHD ? 34 : 27;
        int stripW = (safeW * 44) / 100;
        int minW = isHD ? 280 : 210;
        int maxW = isHD ? 450 : 320;
        if (stripW < minW) {
            stripW = minW;
        }
        if (stripW > maxW) {
            stripW = maxW;
        }
        if (stripW > safeW - 140 && safeW > 260) {
            stripW = safeW - 140;
        }
        if (stripW < 180) {
            stripW = 180;
        }

        int stripX = safeL + ((safeW - stripW) >> 1);
        int stripY = dh - safeB - stripH - (isHD ? 6 : 4);

        paintWorldRadarStrip(g, stripX, stripY, stripW, stripH, isHD);
        paint2DVaultArrowIfNeeded(g, stripX + stripW + 4, stripY + 1, stripH - 2, dw - safeR, isHD);

        // Soft-gate under-powered sector danger badge & single active Side Op pill (hidden while CommsBox active -> 0px overlap!)
        int stackTopY = stripY;
        String dangerText = CampaignManager.getSectorDangerText();
        BitmapFont smallFont = FrontEnd.fontSmall != null ? FrontEnd.fontSmall : FrontEnd.font;
        if (dangerText != null && !CommsDialogUI.isActive() && smallFont != null) {
            int dwPill = 118;
            int dhPill = 14;
            int dxPill = stripX + ((stripW - dwPill) >> 1);
            int dyPill = stackTopY - dhPill - 2;
            RebornUiPanel.drawArcadePanel(g, dxPill, dyPill, dwPill, dhPill, 2, 0xFFFF8822, 212, false);
            drawClippedFittedShadowed(g, smallFont, dangerText, dxPill + 6, dyPill + 4, dwPill - 12, 34406, 0xFFFFBB44, dxPill, dyPill, dwPill, dhPill);
            stackTopY = dyPill;
        }

        // §2.1: ONE compact Active Side Op / Story Twist pill above WorldRadar ONLY when !Comms && !Boss!
        boolean bossActive = false;
        try {
            bossActive = RebornBosses.isBossActive();
        } catch (Throwable ignore) {
        }
        if (!CommsDialogUI.isActive() && !bossActive && smallFont != null) {
            String opLine = null;
            int opAccent = 0xFF39FF88;
            try {
                opLine = RebornOps.getRadarOpLine();
                opAccent = RebornOps.getRadarOpColor();
            } catch (Throwable ignore) {
            }
            if (opLine != null && opLine.length() > 0) {
                int opBaseScale = isHD ? 40960 : 36044;
                int opTextW = CommsDialogUI.measureScaledWidth(smallFont, opLine, opBaseScale);
                int opPillW = opTextW + 14;
                int maxOpW = stripW + 24;
                if (maxOpW > safeW - 32) {
                    maxOpW = safeW - 32;
                }
                if (opPillW > maxOpW) {
                    opPillW = maxOpW;
                }
                if (opPillW < 130) {
                    opPillW = 130;
                }
                int opPillH = isHD ? 16 : 14;
                int opPillX = stripX + ((stripW - opPillW) >> 1);
                int opPillY = stackTopY - opPillH - 2;
                RebornUiPanel.drawArcadePanel(g, opPillX, opPillY, opPillW, opPillH, 2, opAccent, 216, false);
                drawClippedFittedShadowed(g, smallFont, opLine, opPillX + 6, opPillY + 4, opPillW - 12, opBaseScale, RebornUiPanel.HUD_TEXT_WHITE, opPillX, opPillY, opPillW, opPillH);
            }
        }

        CommsDialogUI.paint(g, stripY);
        RebornGfx.resetGraphicsState(g);
    }

    private static void paintWorldRadarStrip(
            fgolGraphics g, int x, int y, int w, int h, boolean isHD) {
        int accentCol = CampaignManager.getRadarObjectiveColor();

        // Glossy chamfered compact arcade panel
        RebornUiPanel.drawArcadePanel(g, x, y, w, h, isHD ? 4 : 3, accentCol, 222, false);

        // Single-goal objective header (cached String - zero allocations, V-02 crisp white + 1px shadow @ 0.675x!)
        BitmapFont font = FrontEnd.fontSmall;
        if (font == null) {
            font = FrontEnd.font;
        }
        String objText = CampaignManager.getRadarObjectiveText();
        if (font != null && objText != null && objText.length() > 0) {
            int maxTextW = w - 14;
            int baseScale = isHD ? 45875 : 44236; // 0.675x on 320p eliminates smallfont glyph collapse
            int scale = fitScale(font, objText, maxTextW, baseScale);
            int tw = CommsDialogUI.measureScaledWidth(font, objText, scale);
            int tx = x + ((w - tw) >> 1);
            int ty = y + (isHD ? 6 : 5);
            hudClip.x0 = (short) (x + 4);
            hudClip.y0 = (short) (y + 3);
            hudClip.w = (short) (w - 8);
            hudClip.h = (short) (h - 3);
            RebornUiPanel.drawShadowedText(g, font, objText, tx, ty, hudClip, scale, RebornUiPanel.HUD_TEXT_WHITE);
        }

        // Recessed World Radar Track bar
        int trackX = x + 8;
        int trackW = w - 16;
        int trackH = isHD ? 8 : 6;
        int trackY = y + h - trackH - (isHD ? 4 : 2);
        if (trackW < 40) {
            return;
        }

        g.setBlendColor(-1);
        g.setColor(0xDC040810);
        g.fillRect(trackX, trackY, trackW, trackH);
        g.setColor(0x883D607A);
        g.drawLine(trackX, trackY, trackX + trackW - 1, trackY);
        g.drawLine(trackX, trackY + trackH - 1, trackX + trackW - 1, trackY + trackH - 1);
        g.drawLine(trackX, trackY, trackX, trackY + trackH - 1);
        g.drawLine(trackX + trackW - 1, trackY, trackX + trackW - 1, trackY + trackH - 1);

        int worldMaxX = TiledLevel.fpWorldMaxX;
        if (worldMaxX <= 0) {
            worldMaxX = CampaignManager.WORLD_TILES_APPROX << 20;
        }

        // Subtle landmark graduation ticks
        g.setColor(0x667D9AB8);
        for (int i = 0; i < LANDMARK_TILES.length; i++) {
            int lx = worldXToRadarX(TiledLevel.tileCentreToWorldX(LANDMARK_TILES[i]), worldMaxX, trackX, trackW);
            g.drawLine(lx, trackY + 1, lx, trackY + trackH - 2);
        }

        // Crimson vertical locked-barrier pips (B1..B4)
        for (int i = 0; i < 4; i++) {
            if (CampaignManager.isBarrierLockedForCurrentShip(i)) {
                int bx = worldXToRadarX(CampaignManager.BARRIER_TILE_X[i] << 20, worldMaxX, trackX, trackW);
                g.setColor(0xEEFF3344);
                g.drawLine(bx, trackY - 1, bx, trackY + trackH);
            }
        }

        int pulse255 = getSmoothPulse255(1100);
        int midY = trackY + (trackH >> 1);

        // §1.2 Radio Dale 51.9 FM phosphor-lime diamond pip at tx=231 (pulsing before Pirate Jammer complete!)
        boolean daleDone = CampaignManager.isPirateJammerUnlocked();
        boolean daleAvail = false;
        try {
            daleAvail = RebornNpcWorld.isDaleAvailableThisRun() || RebornNpcWorld.isShackIntactThisRun();
        } catch (Throwable ignore) {
        }
        if (!daleDone || daleAvail) {
            int dxDale = worldXToRadarX(TiledLevel.tileCentreToWorldX(CampaignManager.TILE_RADIO_SHACK), worldMaxX, trackX, trackW);
            if (!daleDone) {
                int dHalo = 44 + ((pulse255 * 88) / 255);
                RebornUiPanel.drawDiamond(g, dxDale, midY, 4, 3, (dHalo << 24) | 0x0039FF88);
                RebornUiPanel.drawDiamond(g, dxDale, midY, 2, 2, 0xFF39FF88);
            } else {
                RebornUiPanel.drawDiamond(g, dxDale, midY, 2, 1, 0xAA39FF88);
            }
        }

        // §3.1 Discovered (uncleared) Underground Secret pulsing gold "?" / diamond markers on WorldRadar!
        try {
            int secCount = RebornOps.getSecretCount();
            for (int i = 0; i < secCount; i++) {
                if (RebornOps.isSecretDiscovered(i) && !RebornOps.isSecretCleared(i)) {
                    int stx = RebornOps.getSecretRadarTileX(i);
                    int sxSec = worldXToRadarX(TiledLevel.tileCentreToWorldX(stx), worldMaxX, trackX, trackW);
                    int sHalo = 42 + ((pulse255 * 96) / 255);
                    RebornUiPanel.drawDiamond(g, sxSec, midY, 4, 3, (sHalo << 24) | 0x00FFD25A);
                    RebornUiPanel.drawDiamond(g, sxSec, midY, 2, 2, 0xFFFFEE77);
                }
            }
        } catch (Throwable ignore) {
        }

        // §2.1 Active Side Op Target Blip + Named HVT Blip on WorldRadar!
        try {
            int opTx = RebornOps.getActiveOpTargetTileX();
            if (opTx >= 0) {
                int ox = worldXToRadarX(TiledLevel.tileCentreToWorldX(opTx), worldMaxX, trackX, trackW);
                int opCol = RebornOps.getRadarOpColor();
                RebornUiPanel.drawDiamond(g, ox, midY, 3, 2, 0xEE000000 | (opCol & 0x00FFFFFF));
            }
            if (RebornOps.hasActiveHvt()) {
                int[] hPos = RebornOps.getHvtWorldPos();
                if (hPos != null && hPos.length >= 1) {
                    int hx = worldXToRadarX(hPos[0], worldMaxX, trackX, trackW);
                    int hCol = RebornOps.getHvtColor();
                    int hHalo = 54 + ((pulse255 * 110) / 255);
                    RebornUiPanel.drawDiamond(g, hx, midY, 5, 4, (hHalo << 24) | (hCol & 0x00FFFFFF));
                    RebornUiPanel.drawDiamond(g, hx, midY, 2, 2, 0xFF000000 | (hCol & 0x00FFFFFF));
                }
            }
        } catch (Throwable ignore) {
        }

        // THE ONE Active Chapter Objective Blip (smooth sinusoidal diamond beacon!)
        int targetTileX = CampaignManager.getTargetTileX();
        if (targetTileX >= 0) {
            int tx = worldXToRadarX(TiledLevel.tileCentreToWorldX(targetTileX), worldMaxX, trackX, trackW);
            int haloA = 48 + ((pulse255 * 96) / 255);
            RebornUiPanel.drawDiamond(g, tx, midY, 5, 4, (haloA << 24) | 0x00FFD25A);
            RebornUiPanel.drawDiamond(g, tx, midY, 3, 2, 0xFFFFD25A);
        }

        // Active Rival Boss Blip (smooth crimson downward warning chevron!)
        try {
            if (RebornBosses.isBossActive()) {
                int[] bPos = RebornBosses.getActiveBossPos();
                if (bPos != null && bPos.length >= 1) {
                    int bx = worldXToRadarX(bPos[0], worldMaxX, trackX, trackW);
                    int haloA = 60 + ((pulse255 * 120) / 255);
                    RebornUiPanel.drawDiamond(g, bx, midY, 6, 4, (haloA << 24) | 0x00FF3344);
                    RebornUiPanel.drawArrowTri(g, bx, midY, 4, 3, 0xFFFF3344);
                }
            }
        } catch (Throwable ignore) {
        }

        // Player Blip (crisp cyan-white upward saucer chevron!)
        if (GameLogic.player != null && GameLogic.player.fpPos != null) {
            int px = worldXToRadarX(GameLogic.player.fpPos[0], worldMaxX, trackX, trackW);
            RebornUiPanel.drawArrowTri(g, px, midY, 4, 2, 0xFF38E8FF);
            RebornUiPanel.drawDiamond(g, px, midY, 2, 1, 0xFFFFFFFF);
        }
    }

    /**
     * 2D Deep Vault / Ascent Directional Arrow Pill (#133 + #138):
     * Points DOWN (dir=3) into the Area 51 Bunker Shaft during Stages 5B..5D,
     * navigates 2D underground toward Caged Kin / Pres. Hale, and points UP (dir=2)
     * during Stage 6A Ascent! Placed strictly to the right of WorldRadar (0px overlap!).
     */
    private static void paint2DVaultArrowIfNeeded(
            fgolGraphics g, int px, int py, int size, int maxRightX, boolean isHD) {
        int st = CampaignManager.getStageIndex();
        if (st < CampaignManager.STAGE_5B || st > CampaignManager.STAGE_6A) {
            return;
        }
        try {
            if (RebornBosses.isBossActive()) {
                return;
            }
        } catch (Throwable ignore) {
        }
        if (GameLogic.player == null || GameLogic.player.fpPos == null) {
            return;
        }
        // Keep well clear of bottom-right Multiplier (646 on 714x320, 426 on 480x320)
        if (px + size > maxRightX - 54) {
            return;
        }

        int ptx = TiledLevel.worldToTileX(GameLogic.player.fpPos[0]);
        int pty = GameLogic.player.fpPos[1] >> 20;
        int ttx = CampaignManager.getTargetTileX();
        int tty = CampaignManager.getTargetTileY();
        if (ttx < 0) {
            ttx = CampaignManager.TILE_BUNKER_SHAFT;
        }
        // L-03: Route strictly through real open level1.bin Vault shafts (tx=1000 West or tx=1135 East!)
        int shaftX = (ptx >= 1068)
            ? CampaignManager.TILE_BUNKER_SHAFT_EAST
            : CampaignManager.TILE_BUNKER_SHAFT;

        int dir;
        int arrowColor = 0xFFFFD25A;
        if (st == CampaignManager.STAGE_6A) {
            if (pty >= 14) {
                if (ptx < shaftX - 3) {
                    dir = 1; // RIGHT toward open Vault exit shaft
                    arrowColor = 0xFF38E8FF;
                } else if (ptx > shaftX + 3) {
                    dir = 0; // LEFT toward open Vault exit shaft
                    arrowColor = 0xFF38E8FF;
                } else {
                    dir = 2; // UP straight through open shaft!
                    arrowColor = 0xFF55FFA8;
                }
            } else {
                dir = (ttx < ptx) ? 0 : 1;
            }
        } else {
            // Stages 5B..5D (Deep Vault): route horizontally to nearest open shaft BEFORE pointing DOWN!
            if (pty < 16) {
                if (ptx < shaftX - 3) {
                    dir = 1; // RIGHT toward shaft entrance
                } else if (ptx > shaftX + 3) {
                    dir = 0; // LEFT toward shaft entrance
                } else {
                    dir = 3; // DOWN straight into open shaft!
                    arrowColor = 0xFF38E8FF;
                }
            } else {
                int dx = ttx - ptx;
                int dy = tty - pty;
                int adx = dx < 0 ? -dx : dx;
                int ady = dy < 0 ? -dy : dy;
                if (ady >= adx) {
                    dir = (dy >= 0) ? 3 : 2;
                } else {
                    dir = (dx >= 0) ? 1 : 0;
                }
            }
        }

        int pulse255 = getSmoothPulse255(900);
        int alpha = 190 + ((pulse255 * 65) / 255);
        RebornUiPanel.drawArcadePanel(g, px, py, size, size, 2, arrowColor, 224, false);
        RebornUiPanel.drawArrowTri(g, px + (size >> 1), py + (size >> 1), isHD ? 6 : 5, dir, (alpha << 24) | (arrowColor & 0x00FFFFFF));
    }

    private static int worldXToRadarX(int fpWorldX, int fpWorldMaxX, int trackX, int trackW) {
        if (fpWorldMaxX <= 0) {
            return trackX;
        }
        long clamped = fpWorldX;
        if (clamped < 0L) {
            clamped = 0L;
        } else if (clamped > (long) fpWorldMaxX) {
            clamped = fpWorldMaxX;
        }
        int innerW = trackW - 6;
        if (innerW < 1) {
            innerW = 1;
        }
        int offset = (int) ((clamped * (long) innerW) / (long) fpWorldMaxX);
        return trackX + 3 + offset;
    }

    // =========================================================================
    // 2. GLOSSY PAUSE SCREEN STORY DOSSIER (FULL INTEL LOG + PWR + STAGE)
    // =========================================================================

    public static void paintPauseDossier(fgolGraphics g) {
        if (g == null || GameScreen.currentDialog != GameScreen.menuPause) {
            return;
        }
        BitmapFont hdrFont = FrontEnd.font;
        BitmapFont bodyFont = FrontEnd.fontSmall;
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

        refreshStaticHudStringsIfChanged();

        int safeL = RebornDisplayAudio.getSafeLeft();
        int safeR = RebornDisplayAudio.getSafeRight();
        int safeT = RebornDisplayAudio.getSafeTop();
        int safeB = RebornDisplayAudio.getSafeBottom();
        boolean isHD = dh > 360;

        // Measure live right edge of the pause menu buttons so we NEVER overlap them
        int buttonsRight = (dw * 62) / 100;
        if (GameScreen.menuPause != null && GameScreen.menuPause.clipRect != null
                && GameScreen.ctrlPauseResume != null && GameScreen.ctrlPauseResume.clipRect != null) {
            int r = GameScreen.menuPause.clipRect.x0
                + GameScreen.ctrlPauseResume.clipRect.x0
                + GameScreen.ctrlPauseResume.clipRect.w;
            if (r > (dw >> 1) && r < dw - 40) {
                buttonsRight = r;
            }
        }

        int rightAvail = (dw - safeR - 12) - (buttonsRight + 14);
        if (rightAvail >= (isHD ? 235 : 175)) {
            int cardW = rightAvail;
            if (cardW > (isHD ? 330 : 228)) {
                cardW = isHD ? 330 : 228;
            }
            int cardX = dw - safeR - 10 - cardW;
            int cardH = isHD ? 300 : 230;
            int maxCardH = dh - safeT - safeB - 18;
            if (cardH > maxCardH) {
                cardH = maxCardH;
            }
            int cardY = safeT + ((dh - safeT - safeB - cardH) >> 1);
            paintPauseSideDossierCard(g, hdrFont, bodyFont, cardX, cardY, cardW, cardH, isHD);
        } else {
            paintPauseCompactDossierBars(g, hdrFont, bodyFont, safeL, safeR, safeT, safeB, dw, dh, isHD);
        }

        RebornGfx.resetGraphicsState(g);
    }

    private static void paintPauseSideDossierCard(
            fgolGraphics g,
            BitmapFont hdrFont,
            BitmapFont bodyFont,
            int x, int y, int w, int h,
            boolean isHD) {
        int speaker = CampaignManager.getDossierSpeaker();
        int accent = CommsDialogUI.getSpeakerAccent(speaker);
        int accentRgb = accent & 0x00FFFFFF;
        int clues = CampaignManager.getUnlockedClueCount();
        int latestClue = CampaignManager.getLatestClueIndex();
        int mask = CampaignManager.getCluesMask();

        // Glossy chamfered hero arcade panel
        RebornUiPanel.drawArcadePanel(g, x, y, w, h, isHD ? 4 : 3, accent, 238, true);

        int pad = isHD ? 10 : 7;
        int curY = y + pad;
        int innerW = w - (pad * 2);

        // Header: STORY DOSSIER (left) + STAGE XX - PWR YY (right)
        int tagScale = isHD ? 45875 : 36044;
        drawClippedFitted(g, bodyFont, LABEL_DOSSIER, x + pad, curY, innerW - 86, tagScale, accent, x, y, w, h);
        int stTagW = CommsDialogUI.measureScaledWidth(bodyFont, cachedStagePwrTag, tagScale);
        if (stTagW > 110) {
            stTagW = 110;
        }
        drawClippedFitted(g, bodyFont, cachedStagePwrTag, x + w - pad - stTagW, curY, stTagW + 4, tagScale, 0xFFFFD866, x, y, w, h);

        curY += isHD ? 17 : 12;
        g.setBlendColor(-1);
        g.setColor(0x66000000 | accentRgb);
        g.fillRect(x + pad, curY, innerW, 1);
        curY += isHD ? 7 : 5;

        // Portrait + Chapter Title + Active Stage Progress
        int portSize = isHD ? 50 : 34;
        int portX = x + pad;
        int portY = curY;
        g.setColor(0xE0050911);
        g.fillRect(portX, portY, portSize, portSize);
        RebornGfx.drawPortrait(g, CommsDialogUI.getSpeakerPortraitKey(speaker), portX, portY, portSize, portSize, 255);
        g.setColor(0xCC000000 | accentRgb);
        g.drawLine(portX - 1, portY - 1, portX + portSize, portY - 1);
        g.drawLine(portX - 1, portY + portSize, portX + portSize, portY + portSize);
        g.drawLine(portX - 1, portY - 1, portX - 1, portY + portSize);
        g.drawLine(portX + portSize, portY - 1, portX + portSize, portY + portSize);

        int infoX = portX + portSize + (isHD ? 9 : 6);
        int infoW = (x + w - pad) - infoX;
        int chScale = isHD ? 34406 : 27852;
        drawClippedFitted(g, hdrFont, CampaignManager.getCurrentChapterTitle(), infoX, portY, infoW, chScale, 0xFFFFFFFF, x, y, w, h);

        int goalScale = isHD ? 44236 : 36044;
        drawClippedFitted(g, bodyFont, CampaignManager.getActiveChapterProgressSummary(), infoX, portY + (isHD ? 19 : 13), infoW, goalScale, 0xFFFFD866, x, y, w, h);
        drawClippedFitted(g, bodyFont, CampaignManager.getRadarObjectiveText(), infoX, portY + (isHD ? 34 : 23), infoW, isHD ? 39321 : 32768, 0xFF9CD4FF, x, y, w, h);

        curY = portY + portSize + (isHD ? 9 : 6);
        g.setBlendColor(-1);
        g.setColor(0x44FFFFFF);
        g.fillRect(x + pad, curY, innerW, 1);
        curY += isHD ? 7 : 5;

        // Latest Mystery Clue (full 2 lines)
        String clueTitle;
        String cl1;
        String cl2;
        if (latestClue >= 0) {
            clueTitle = CampaignManager.CLUE_TITLES[latestClue];
            cl1 = CampaignManager.CLUE_LINE1[latestClue];
            cl2 = CampaignManager.CLUE_LINE2[latestClue];
        } else {
            clueTitle = CampaignManager.DOSSIER_LOCKED_TITLE;
            cl1 = CampaignManager.DOSSIER_LOCKED_LINE1;
            cl2 = CampaignManager.DOSSIER_LOCKED_LINE2;
        }

        int ctScale = isHD ? 45875 : 36044;
        int cbScale = isHD ? 42598 : 34406;
        drawClippedFitted(g, bodyFont, clueTitle, x + pad, curY, innerW, ctScale, 0xFFFFD25A, x, y, w, h);
        curY += isHD ? 15 : 11;
        drawClippedFitted(g, bodyFont, cl1, x + pad, curY, innerW, cbScale, 0xFFEAF2FA, x, y, w, h);
        curY += isHD ? 13 : 10;
        drawClippedFitted(g, bodyFont, cl2, x + pad, curY, innerW, cbScale, 0xFFEAF2FA, x, y, w, h);
        curY += isHD ? 16 : 12;

        // §1.2 + §2.1 + §7.3 Pause Dossier Footer: Active Op + Radio Dale + SECRETS/RELICS/BP Meta Summary (0px overlap!)
        int pipAreaY = y + h - (isHD ? 38 : 28);
        int metaLineY = pipAreaY - (isHD ? 15 : 11);
        int sideLineY = metaLineY - (isHD ? 14 : 10);
        int opLineY = sideLineY - (isHD ? 14 : 10);
        int perkDividerY = opLineY - (isHD ? 4 : 3);
        if (clues > 1) {
            int logScale = isHD ? 36044 : 29491;
            int logStep = isHD ? 12 : 9;
            for (int i = 0; i < 6; i++) {
                if (i == latestClue || (mask & (1 << i)) == 0) {
                    continue;
                }
                if (curY + logStep > perkDividerY - 2) {
                    break;
                }
                drawClippedFitted(g, bodyFont, CampaignManager.CLUE_SHORT_SUMMARIES[i], x + pad, curY, innerW, logScale, 0xFFB8D4EC, x, y, w, h);
                curY += logStep;
            }
        }

        int perkScale = isHD ? 36044 : 29491;
        g.setBlendColor(-1);
        g.setColor(0x4438E8FF);
        g.fillRect(x + pad, perkDividerY, innerW, 1);

        // Row A: Active Side Op (or Fleet Mastery when no active Op)
        String pauseOp = null;
        try {
            pauseOp = RebornOps.getPauseOpLine();
        } catch (Throwable ignore) {
        }
        if (pauseOp != null && pauseOp.length() > 0) {
            drawClippedFitted(g, bodyFont, pauseOp, x + pad, opLineY, innerW, perkScale, 0xFF7CFFB2, x, y, w, h);
        } else {
            drawClippedFitted(g, bodyFont, cachedFleetMasteryLine, x + pad, opLineY, innerW, perkScale, 0xFF66E8FF, x, y, w, h);
        }

        // Row B: Restored Radio Dale 51.9 FM / Pirate Jammer status (§1.2)
        drawClippedFitted(g, bodyFont, CampaignManager.getSideQuestDossierLine(), x + pad, sideLineY, innerW, perkScale, CampaignManager.getSideQuestDossierColor(), x, y, w, h);

        // Row C: SECRETS X/4 - RELICS Y/6 - BP Z/15 (§7.3)
        String metaLine = null;
        try {
            metaLine = RebornOps.getPauseMetaSummaryLine();
        } catch (Throwable ignore) {
        }
        if (metaLine != null && metaLine.length() > 0) {
            drawClippedFitted(g, bodyFont, metaLine, x + pad, metaLineY, innerW, perkScale, 0xFFFFD866, x, y, w, h);
        } else {
            drawClippedFitted(g, bodyFont, cachedFleetMasteryLine, x + pad, metaLineY, innerW, perkScale, 0xFF66E8FF, x, y, w, h);
        }

        // Glossy Beveled 6-Pip Mystery Clue Progress Bar
        int pipGap = 4;
        int pipW = (innerW - (pipGap * 5)) / 6;
        int pipH = isHD ? 7 : 5;
        g.setBlendColor(-1);
        for (int i = 0; i < 6; i++) {
            int px = x + pad + (i * (pipW + pipGap));
            boolean unlocked = (mask & (1 << i)) != 0;
            g.setColor(0xCC060C16);
            g.fillRect(px, pipAreaY, pipW, pipH);
            if (unlocked) {
                g.setColor(0xFFFFD25A);
                g.fillRect(px + 1, pipAreaY + 1, pipW - 2, pipH - 2);
                g.setColor(0x66FFFFFF);
                g.fillRect(px + 1, pipAreaY + 1, pipW - 2, 1);
            } else {
                g.setColor(0x553A5068);
                g.fillRect(px + 1, pipAreaY + 1, pipW - 2, pipH - 2);
            }
        }

        // Bottom Ship #6 Blueprint / Apex status line
        String bpText;
        int bpColor;
        if (CampaignBridge.isShip6Owned()) {
            bpText = LABEL_BP_OWNED;
            bpColor = 0xFF55F0FF;
        } else if (CampaignManager.isShip6BlueprintUnlocked()) {
            bpText = LABEL_BP_READY;
            bpColor = 0xFFFFD25A;
        } else {
            bpText = LABEL_BP_LOCKED;
            bpColor = 0xFF9EB4CC;
        }
        drawClippedFitted(g, bodyFont, bpText, x + pad, pipAreaY + pipH + (isHD ? 7 : 4), innerW, isHD ? 39321 : 32768, bpColor, x, y, w, h);
    }

    private static void paintPauseCompactDossierBars(
            fgolGraphics g,
            BitmapFont hdrFont,
            BitmapFont bodyFont,
            int safeL, int safeR, int safeT, int safeB,
            int dw, int dh,
            boolean isHD) {
        int barW = dw - safeL - safeR - 20;
        if (barW > 460) {
            barW = 460;
        }
        int barX = safeL + ((dw - safeL - safeR - barW) >> 1);
        int latestClue = CampaignManager.getLatestClueIndex();
        int mask = CampaignManager.getCluesMask();

        // Top compact glossy Chapter, Stage/PWR & Fleet Mastery bar (y=3..45, >=8px above menuPause y=53!)
        int topH = isHD ? 56 : 42;
        int topY = safeT + 3;
        RebornUiPanel.drawArcadePanel(g, barX, topY, barW, topH, 3, 0xFFFFD25A, 232, false);

        int pad = 8;
        drawClippedFitted(g, hdrFont, CampaignManager.getCurrentChapterTitle(), barX + pad, topY + 3, barW - 120, isHD ? 32768 : 26214, 0xFFFFFFFF, barX, topY, barW, topH);
        int tagScale = isHD ? 42598 : 34406;
        int cw = CommsDialogUI.measureScaledWidth(bodyFont, cachedStagePwrTag, tagScale);
        drawClippedFitted(g, bodyFont, cachedStagePwrTag, barX + barW - pad - cw, topY + 4, cw + 4, tagScale, 0xFFFFD866, barX, topY, barW, topH);
        drawClippedFitted(g, bodyFont, CampaignManager.getPauseGoalText(), barX + pad, topY + (isHD ? 22 : 17), barW - (pad * 2), isHD ? 42598 : 34406, 0xFF9CD4FF, barX, topY, barW, topH);

        int subRowY = topY + (isHD ? 39 : 29);
        int subScale = isHD ? 37683 : 31130;
        int innerBarW = barW - (pad * 2);
        String compactSub = null;
        try {
            compactSub = RebornOps.getPauseMetaSummaryLine();
        } catch (Throwable ignore) {
        }
        if (compactSub == null || compactSub.length() == 0) {
            compactSub = cachedFleetMasteryLine;
        }
        drawClippedFitted(g, bodyFont, compactSub, barX + pad, subRowY, innerBarW, subScale, 0xFFFFD866, barX, topY, barW, topH);

        // Bottom compact glossy Mystery Clue + 6-pip bar
        int botH = isHD ? 52 : 42;
        int botY = dh - safeB - botH - 4;
        RebornUiPanel.drawArcadePanel(g, barX, botY, barW, botH, 3, 0xFF38E8FF, 232, false);

        String title = (latestClue >= 0) ? CampaignManager.CLUE_TITLES[latestClue] : CampaignManager.DOSSIER_LOCKED_TITLE;
        String l1 = (latestClue >= 0) ? CampaignManager.CLUE_LINE1[latestClue] : CampaignManager.DOSSIER_LOCKED_LINE1;
        String l2 = (latestClue >= 0) ? CampaignManager.CLUE_LINE2[latestClue] : CampaignManager.DOSSIER_LOCKED_LINE2;
        int s = isHD ? 40960 : 34406;
        drawClippedFitted(g, bodyFont, title, barX + pad, botY + 3, barW - 96, s, 0xFFFFD25A, barX, botY, barW, botH);

        // 6 compact glossy pips on bottom-bar top-right
        int pipW = 10;
        int pipGap = 3;
        int pipsStartX = barX + barW - pad - (6 * pipW + 5 * pipGap);
        g.setBlendColor(-1);
        for (int i = 0; i < 6; i++) {
            int px = pipsStartX + (i * (pipW + pipGap));
            g.setColor((mask & (1 << i)) != 0 ? 0xFFFFD25A : 0x553A5068);
            g.fillRect(px, botY + 5, pipW, 4);
        }

        drawClippedFitted(g, bodyFont, l1, barX + pad, botY + (isHD ? 19 : 14), barW - (pad * 2), s, 0xFFEAF2FA, barX, botY, barW, botH);
        drawClippedFitted(g, bodyFont, l2, barX + pad, botY + (isHD ? 34 : 26), barW - (pad * 2), s, 0xFFEAF2FA, barX, botY, barW, botH);
    }

    // =========================================================================
    // 3. GLOSSY MAP SCREEN SECTOR DOSSIER, CLEARANCE BADGES & TARGET PILL
    // =========================================================================

    public static void paintMapDossier(fgolGraphics g) {
        if (g == null) {
            return;
        }
        BitmapFont hdrFont = FrontEnd.font;
        BitmapFont bodyFont = FrontEnd.fontSmall;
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

        refreshStaticHudStringsIfChanged();

        int safeL = RebornDisplayAudio.getSafeLeft();
        int safeR = RebornDisplayAudio.getSafeRight();
        int safeT = RebornDisplayAudio.getSafeTop();
        int safeB = RebornDisplayAudio.getSafeBottom();
        int safeW = dw - safeL - safeR;
        if (safeW < 240) {
            safeW = dw;
            safeL = 0;
        }
        boolean isHD = dh > 360;

        int boxH = isHD ? 70 : 50;
        int boxW;
        int boxX;
        int boxY;

        int engX0 = (dw - 93) >> 1;
        int engY0 = dh - safeB - 39;
        int engW = 93;
        int engH = 37;
        if (MapScreen.ctrlEngage != null && MapScreen.ctrlEngage.clipRect != null) {
            engX0 = MapScreen.ctrlEngage.clipRect.x0;
            engY0 = MapScreen.ctrlEngage.clipRect.y0;
            engW = MapScreen.ctrlEngage.clipRect.w;
            engH = MapScreen.ctrlEngage.clipRect.h;
        }
        int engX1 = engX0 + engW;

        if (!isHD && safeW >= 540) {
            // Widescreen (Pixel 10 Pro 714x320): 0px overlap with all 5 markers, Back, and Engage
            boxY = dh - safeB - boxH;
            if (engX0 > safeL + ((safeW * 60) / 100)) {
                int leftEdge = safeL + 114;
                int rightEdge = engX0 - 8;
                boxW = rightEdge - leftEdge;
                if (boxW > 436) {
                    boxW = 436;
                }
                if (boxW < 220) {
                    boxW = 220;
                }
                boxX = leftEdge + (((rightEdge - leftEdge) - boxW) >> 1);
            } else {
                boxX = engX1 + 8;
                boxW = (dw - safeR - 2) - boxX;
                if (boxW < 200) {
                    boxW = 200;
                    boxX = dw - safeR - 2 - boxW;
                }
            }
        } else {
            // Classic 3:2 / 4:3 (480x320): top-center (65,7)-(414,53), 13px clear above top pins
            boxW = (safeW * 74) / 100;
            int maxW = isHD ? 600 : 349;
            if (boxW > maxW) {
                boxW = maxW;
            }
            if (boxW < 240) {
                boxW = 240;
            }
            boxX = safeL + ((safeW - boxW) >> 1);
            boxY = safeT + (isHD ? 6 : 3);
        }

        int selZone = MapScreen.startPointId;
        if (selZone < 0 || selZone >= CampaignManager.MAP_SECTOR_HEADERS.length) {
            selZone = 0;
        }

        boolean zoneAllowed = CampaignManager.isDropZoneAllowed(selZone);
        int panelAccent = zoneAllowed ? 0xFF55FFA8 : 0xFFFF4444;

        // Glossy chamfered hero arcade panel
        RebornUiPanel.drawArcadePanel(g, boxX, boxY, boxW, boxH, isHD ? 4 : 3, panelAccent, 232, true);

        int pad = isHD ? 10 : 6;
        int innerW = boxW - (pad * 2);

        // Row 1: Active Chapter Title (left) + STAGE/PWR (right) — v9.1 inset cleanly below top panel border
        int topScale = isHD ? 34406 : 26214;
        int tagScale = isHD ? 44236 : 32768;
        int cw = CommsDialogUI.measureScaledWidth(bodyFont, cachedStagePwrTag, tagScale);
        if (cw > 110) {
            cw = 110;
        }
        drawClippedFitted(g, hdrFont, CampaignManager.getCurrentChapterTitle(), boxX + pad, boxY + (isHD ? 7 : 5), innerW - cw - 8, topScale, 0xFFFFD25A, boxX, boxY, boxW, boxH);
        drawClippedFitted(g, bodyFont, cachedStagePwrTag, boxX + boxW - pad - cw, boxY + (isHD ? 8 : 5), cw + 4, tagScale, 0xFF38E8FF, boxX, boxY, boxW, boxH);

        // Row 2: Selected Drop Zone Sector Header
        int secScale = isHD ? 44236 : 34406;
        drawClippedFitted(g, bodyFont, CampaignManager.MAP_SECTOR_HEADERS[selZone], boxX + pad, boxY + (isHD ? 26 : 17), innerW, secScale, 0xFFFFFFFF, boxX, boxY, boxW, boxH);

        // Row 3: Selected Drop Zone Narrative Brief
        int descScale = isHD ? 40960 : 31129;
        drawClippedFitted(g, bodyFont, CampaignManager.MAP_SECTOR_LINE1[selZone], boxX + pad, boxY + (isHD ? 41 : 27), innerW, descScale, 0xFFC5D8EC, boxX, boxY, boxW, boxH);

        // Row 4: Live Clearance Status (LOCKED red reason vs READY green/cyan brief)
        String row4 = zoneAllowed
            ? CampaignManager.MAP_SECTOR_LINE2[selZone]
            : CampaignManager.getDropZoneLockReason(selZone);
        int row4Col = zoneAllowed ? 0xFF98F5C8 : 0xFFFF6666;
        drawClippedFitted(g, bodyFont, row4, boxX + pad, boxY + (isHD ? 54 : 37), innerW, descScale, row4Col, boxX, boxY, boxW, boxH);

        // Draw compact crimson lock pips on currently locked Drop-Zone pins (0..4)
        if (MapScreen.ctrlStartPoint != null) {
            for (int i = 1; i < MapScreen.ctrlStartPoint.length; i++) {
                GuiControl pin = MapScreen.ctrlStartPoint[i];
                if (pin != null && !CampaignManager.isDropZoneAllowed(i)) {
                    int lx = pin.clipRect.x0 + (pin.clipRect.w >> 1);
                    int ly = pin.clipRect.y0 + pin.clipRect.h - 2;
                    RebornUiPanel.drawDiamond(g, lx, ly, 4, 3, 0xEEFF3344);
                    RebornUiPanel.drawDiamond(g, lx, ly, 2, 1, 0xFFFFFFFF);
                }
            }
        }

        // S-02: Highlight active Chapter's recommended Drop Zone pin with glossy TARGET badge,
        // NEVER stamping TARGET onto a locked Drop Zone pin (falls back to highest unlocked pin <= recZone)!
        int recZone = CampaignManager.getRecommendedDropZone();
        if (recZone > 0 && !CampaignManager.isDropZoneAllowed(recZone)) {
            int fallbackZone = 0;
            for (int z = recZone - 1; z >= 0; z--) {
                if (CampaignManager.isDropZoneAllowed(z)) {
                    fallbackZone = z;
                    break;
                }
            }
            recZone = fallbackZone;
        }
        if (recZone >= 0 && MapScreen.ctrlStartPoint != null && recZone < MapScreen.ctrlStartPoint.length
                && CampaignManager.isDropZoneAllowed(recZone)) {
            GuiControl pin = MapScreen.ctrlStartPoint[recZone];
            if (pin != null) {
                int pillTagScale = isHD ? 42598 : 34406;
                int tw = CommsDialogUI.measureScaledWidth(bodyFont, LABEL_NEXT_TAG, pillTagScale);
                int pillW = tw + 10;
                int pillH = isHD ? 16 : 14;
                int cx = pin.clipRect.x0 + (pin.clipRect.w >> 1);
                int px = cx - (pillW >> 1);
                if (px < safeL + 2) {
                    px = safeL + 2;
                }
                if (px + pillW > dw - safeR - 2) {
                    px = dw - safeR - 2 - pillW;
                }

                int pyAbove = pin.clipRect.y0 - pillH - 3;
                int pyBelow = pin.clipRect.y0 + pin.clipRect.h + 3;
                int pxFinal = px;
                int pyFinal;
                int ptrDir = 3; // 3=down (pill above pin), 2=up (pill below pin), -1=side

                if (pyAbove >= safeT + 2
                        && !rectsOverlapPadded(px, pyAbove, pillW, pillH, boxX, boxY, boxW, boxH, 2)
                        && !rectsOverlapPadded(px, pyAbove, pillW, pillH, engX0, engY0, engW, engH, 2)) {
                    pyFinal = pyAbove;
                    ptrDir = 3;
                } else if (pyBelow + pillH <= dh - safeB - 2
                        && !rectsOverlapPadded(px, pyBelow, pillW, pillH, boxX, boxY, boxW, boxH, 2)
                        && !rectsOverlapPadded(px, pyBelow, pillW, pillH, engX0, engY0, engW, engH, 2)) {
                    pyFinal = pyBelow;
                    ptrDir = 2;
                } else {
                    int pyMid = pin.clipRect.y0 + ((pin.clipRect.h - pillH) >> 1);
                    if (pyMid < safeT + 2) {
                        pyMid = safeT + 2;
                    }
                    if (pyMid + pillH > dh - safeB - 2) {
                        pyMid = dh - safeB - 2 - pillH;
                    }
                    int pxRight = pin.clipRect.x0 + pin.clipRect.w + 3;
                    int pxLeft = pin.clipRect.x0 - pillW - 3;
                    if (pxRight + pillW <= dw - safeR - 2
                            && !rectsOverlapPadded(pxRight, pyMid, pillW, pillH, boxX, boxY, boxW, boxH, 2)) {
                        pxFinal = pxRight;
                        ptrDir = 0;
                    } else if (pxLeft >= safeL + 2) {
                        pxFinal = pxLeft;
                        ptrDir = 1;
                    }
                    pyFinal = pyMid;
                }

                RebornUiPanel.drawArcadePanel(g, pxFinal, pyFinal, pillW, pillH, 2, 0xFFFFD25A, 232, false);
                drawClippedFittedShadowed(g, bodyFont, LABEL_NEXT_TAG, pxFinal + 5, pyFinal + 4, tw + 2, pillTagScale, 0xFFFFD25A, pxFinal, pyFinal, pillW, pillH);
                if (ptrDir == 3) {
                    RebornUiPanel.drawArrowTri(g, pxFinal + (pillW >> 1), pyFinal + pillH + 2, 3, 3, 0xFFFFD25A);
                } else if (ptrDir == 2) {
                    RebornUiPanel.drawArrowTri(g, pxFinal + (pillW >> 1), pyFinal - 2, 3, 2, 0xFFFFD25A);
                }
            }
        }

        RebornGfx.resetGraphicsState(g);
    }

    // =========================================================================
    // 4. GAME OVER POST-RUN CAMPAIGN & PWR PROGRESS CARDS (#133 + #136)
    // =========================================================================

    /**
     * Renders two sleek compact RebornUiPanel summary cards cleanly flanking the centered
     * GameOverScreen Upgrade/Next button inside Row 9 (guaranteed 0px overlap with all 9 upper
     * rows AND ctrlGameOverUpgrade on both 714x320 and 480x320!).
     */
    public static void paintGameOverProgressCards(
            fgolGraphics g,
            int boxX0, int boxY0, int boxW, int boxH,
            int btnX0, int btnY0, int btnW, int btnH) {
        if (g == null || boxW <= 0 || boxH <= 0) {
            return;
        }
        BitmapFont bodyFont = FrontEnd.fontSmall;
        if (bodyFont == null) {
            bodyFont = FrontEnd.font;
        }
        if (bodyFont == null) {
            return;
        }

        refreshStaticHudStringsIfChanged();

        int cardH = (btnH >= 28) ? 30 : 26;
        int cardY = btnY0 + ((btnH - cardH) >> 1);
        int maxBot = boxY0 + boxH - 4;
        if (cardY + cardH > maxBot) {
            cardY = maxBot - cardH;
        }
        if (cardY < boxY0 + 180) {
            cardY = boxY0 + boxH - cardH - 6;
        }

        int leftX = boxX0 + 8;
        int leftW = (btnX0 - 6) - leftX;
        if (leftW > 240) {
            leftW = 240;
            leftX = btnX0 - 6 - leftW;
        }
        if (leftW >= 110) {
            RebornUiPanel.drawArcadePanel(g, leftX, cardY, leftW, cardH, 2, 0xFF38E8FF, 224, false);
            drawClippedFitted(g, bodyFont, CampaignManager.getActiveChapterProgressSummary(), leftX + 6, cardY + 4, leftW - 12, 34406, 0xFFFFD866, leftX, cardY, leftW, cardH);
            drawClippedFitted(g, bodyFont, cachedGameOverLeftLine2, leftX + 6, cardY + 16, leftW - 12, 32768, 0xFF9CD4FF, leftX, cardY, leftW, cardH);
        }

        int rightX = btnX0 + btnW + 6;
        int rightW = (boxX0 + boxW - 8) - rightX;
        if (rightW > 240) {
            rightW = 240;
        }
        if (rightW >= 110) {
            boolean ready = cachedNextGoalLine.indexOf("READY") >= 0;
            int accent = ready ? 0xFF55FFA8 : 0xFFFFD25A;
            RebornUiPanel.drawArcadePanel(g, rightX, cardY, rightW, cardH, 2, accent, 224, false);
            drawClippedFitted(g, bodyFont, cachedBankLine, rightX + 6, cardY + 4, rightW - 12, 34406, 0xFFFFFFFF, rightX, cardY, rightW, cardH);
            drawClippedFitted(g, bodyFont, cachedNextGoalLine, rightX + 6, cardY + 16, rightW - 12, 32768, ready ? 0xFF55FFA8 : 0xFFFFD866, rightX, cardY, rightW, cardH);
        }

        RebornGfx.resetGraphicsState(g);
    }

    private static boolean rectsOverlapPadded(
            int ax, int ay, int aw, int ah,
            int bx, int by, int bw, int bh,
            int pad) {
        return ax < (bx + bw + pad)
            && (ax + aw + pad) > bx
            && ay < (by + bh + pad)
            && (ay + ah + pad) > by;
    }

    // =========================================================================
    // SHARED ZERO-ALLOCATION FITTED TEXT HELPER
    // =========================================================================

    private static int fitScale(BitmapFont font, String text, int maxW, int baseScale) {
        if (font == null || text == null || text.length() == 0 || maxW <= 8) {
            return baseScale;
        }
        int w = CommsDialogUI.measureScaledWidth(font, text, baseScale);
        if (w <= maxW || w <= 0) {
            return baseScale;
        }
        int s = (int) ((((long) baseScale) * ((long) maxW)) / (long) w);
        return (s < 19660) ? 19660 : s;
    }

    private static void drawClippedFitted(
            fgolGraphics g,
            BitmapFont font,
            String text,
            int x, int y,
            int maxW,
            int baseScale,
            int argbColor,
            int cx, int cy, int cw, int ch) {
        if (font == null || text == null || text.length() == 0 || maxW <= 8) {
            return;
        }
        int scale = fitScale(font, text, maxW, baseScale);
        hudClip.x0 = (short) cx;
        hudClip.y0 = (short) cy;
        hudClip.w = (short) cw;
        hudClip.h = (short) ch;
        g.setBlendColor(argbColor);
        font.drawTextWithScale(g, text, x, y, hudClip, scale);
    }

    private static void drawClippedFittedShadowed(
            fgolGraphics g,
            BitmapFont font,
            String text,
            int x, int y,
            int maxW,
            int baseScale,
            int argbColor,
            int cx, int cy, int cw, int ch) {
        if (font == null || text == null || text.length() == 0 || maxW <= 8) {
            return;
        }
        int scale = fitScale(font, text, maxW, baseScale);
        hudClip.x0 = (short) cx;
        hudClip.y0 = (short) cy;
        hudClip.w = (short) cw;
        hudClip.h = (short) ch;
        RebornUiPanel.drawShadowedText(g, font, text, x, y, hudClip, scale, argbColor);
    }
}
