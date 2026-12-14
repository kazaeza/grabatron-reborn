package com.fgol.game;

import com.fgol.lib.gfx.BaseScreen;
import com.fgol.lib.gfx.ClipRect;
import com.fgol.lib.gui.BitmapFont;
import com.fgol.lib.gui.control.ControlHandler;
import com.fgol.lib.gui.control.GuiControl;
import com.fgol.lib.gui.image.IconImage;
import com.fgol.lib.gui.layout.ScreenLayout;
import com.fgol.platform.graphics.fgolGraphics;
import com.fgol.platform.system.Host;
import com.fgol.platform.system.SoundBank;
import com.fgol.reborn.CampaignHud;
import com.fgol.reborn.CampaignManager;
import com.fgol.reborn.RebornBosses;
import com.fgol.reborn.RebornDisplayAudio;
import com.fgol.reborn.RebornGfx;
import com.fgol.reborn.RebornNpcWorld;
import com.fgol.reborn.RebornOps;
import com.fgol.reborn.RebornShipSystems;
import com.fgol.reborn.RebornUiPanel;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.util.Vector;

/**
 * Grabatron: REBORN v3 - Package-private bridge in com.fgol.game connecting vanilla screens
 * and managers (GameApp, GameScreen, GameOverScreen, MapScreen, MissionManager, ObjCrystal,
 * TipScreen) cleanly to com.fgol.reborn.{CampaignManager, CampaignHud, CommsDialogUI}.
 *
 * NOTE: ScreenUpgrades.smali and ShipStats.smali are owned 100% by ShipBridge (zero overlap!).
 */
public final class CampaignBridge {

    private static final int TIP_TOTAL_PAGES = 12; // 6 Field Tips + 6 Story Clues
    private static final String[] RESET_BTN_LABELS = {
        "RESET SLOT 1",
        "RESET SLOT 2",
        "RESET SLOT 3"
    };
    private static final String RESET_DIALOG_LINE1 = "WIPE SHIPS, CRYSTALS AND";
    private static final String RESET_DONE_BANNER =
        "SLOT PROGRESS WIPED - FRESH SAVE READY!";

    private static final String[] SLOT_MAIN_BTN_LABELS = {
        "SAVE SLOT 1",
        "SAVE SLOT 2",
        "SAVE SLOT 3"
    };
    private static final String[] SLOT_TITLES = {
        "SLOT 1",
        "SLOT 2",
        "SLOT 3"
    };
    private static final String SLOT_BADGE_ACTIVE = "[ACTIVE]";
    private static final String SLOT_BADGE_LOAD = "TAP TO LOAD";
    private static final String SLOT_BADGE_NEW = "NEW GAME";
    private static final String SLOT_WIPE_LABEL = "WIPE";
    private static final String SLOT_EMPTY_LINE2 = "EMPTY SLOT - NEW GAME";
    private static final String SLOT_EMPTY_LINE3 = "FRESH START - CH.1 BROKEN SIGNAL";
    private static final String SLOTS_SCREEN_TITLE = "SAVE SLOTS";
    private static final String SLOTS_SCREEN_SUBTITLE = "TAP A SLOT TO SWITCH - TAP WIPE TO RESET";

    private static ConfirmScreen dialogResetProgress = null;
    private static long resetConfirmedUntilMs = 0L;
    private static final ClipRect optionsUiClip = new ClipRect(0, 0, 480, 320);

    private static SaveSlotsScreen saveSlotsScreen = null;
    private static SaveSlotsMainButtonImage cachedMainSlotsBtnImg = null;
    private static final int[] tmpOptSummary = new int[4];
    private static final int[] tmpCampSummary = new int[4];

    // Zero-alloc cached save status text for OptionsScreen banner
    private static String cachedOptionsStatusText = "SLOT 1 - AUTO-SAVE ON - 1A - 1/6 SHIPS - 0 CR";
    private static int lastStatusSlot = -1;
    private static int lastStatusStage = -1;
    private static int lastStatusShips = -1;
    private static int lastStatusCrystals = -1;
    private static boolean lastStatusFlash = false;

    private CampaignBridge() {
    }

    // =========================================================================
    // 1. GameApp PERSISTENCE & STARTUP ECONOMY HOOKS
    // =========================================================================

    public static void onAutoLoad() {
        patchCrystalSpawnTable();
        applyMapAndTipOverrides();
        CampaignManager.load();
    }

    /**
     * §8.4 Road Traffic Crystal Drops (fixing E-09 zero-drop road vehicles):
     * Invoked from SpawnerManager.<clinit>() (V9-C5) AND idempotently on autoLoad().
     * Row 31 (eClassRoadCar): {50, 8, 0, 0} | Row 32 (eClassRoadArmyCar): {40, 25, 4, 0}.
     */
    public static void patchCrystalSpawnTable() {
        try {
            int[][] tbl = SpawnerManager.crystalSpawnTable;
            if (tbl != null) {
                if (tbl.length > 31) {
                    tbl[31] = new int[] { 50, 8, 0, 0 };
                }
                if (tbl.length > 32) {
                    tbl[32] = new int[] { 40, 25, 4, 0 };
                }
            }
        } catch (Throwable ignore) {
        }
    }

    /**
     * §8.1: Unlocks a free MapScreen Drop Zone cleanly (e.g., DZ2 Iron Canyon on Ch.1 clear!).
     */
    public static void unlockFreeDropZone(int zoneId) {
        if (MapScreen.startPointLocked != null && zoneId >= 0 && zoneId < MapScreen.startPointLocked.length) {
            MapScreen.startPointLocked[zoneId] = false;
        }
    }

    /**
     * §8.4: Reads MoreCrystals powerup level (0..8) for +3%/lv physical crystal pickup scaling.
     */
    public static int getMoreCrystalsLevel() {
        try {
            int lv = ShipBridge.getMoreCrystalsLevel();
            return lv < 0 ? 0 : (lv > 8 ? 8 : lv);
        } catch (Throwable ignore) {
        }
        try {
            int lv = ScreenUpgrades.getPowerupCount(0);
            return lv < 0 ? 0 : (lv > 8 ? 8 : lv);
        } catch (Throwable ignore) {
            return 0;
        }
    }

    public static void onAutoSave() {
        int slot = getActiveSlotSafe();
        if (shouldSaveActiveSlot(slot)) {
            CampaignManager.save();
        }
    }

    /**
     * BUG-01: Invoked ONLY from OptionsScreen.ctrlResetAll when the user explicitly requests
     * a full save-data wipe. Never called during cold-boot defaultOptions()!
     */
    public static void onExplicitUserResetAll() {
        ShipBridge.onExplicitUserResetAll();
        CampaignManager.resetCampaignData();
    }

    /**
     * P0-03 & P0-V2-01: Invoked from GameLogic.saveState() alongside savegame.bin.
     */
    public static void onSaveRunState() {
        CampaignManager.saveRunState();
    }

    /**
     * P0-03 & P0-V2-01: Invoked from GameLogic.loadState() on Continue Game (AFTER vanilla state load).
     */
    public static void onLoadRunState() {
        CampaignManager.loadRunState();
        syncWorldBlockerSpawners();
    }

    /**
     * P2-05 & LIVE-BUG-4: Invoked from GameLogic.notifyEndGame() (Pause -> End Game or GameOver -> Menu).
     * Banks legitimately collected in-run crystals once when exiting cleanly from Pause (preventing
     * accidental crystal loss on voluntary menu return without double-banking after GameOverScreen),
     * removes stale savegame.bin, and flushes options + missions + campaign atomically to disk.
     */
    public static void onEndGame() {
        // v6 P0 Crystal Guarantee: Flush any mid-explosion dying boss FIRST before reset()
        // so exiting during a boss's 1.1s death explosion NEVER drops boss credit or bounty!
        try {
            RebornBosses.flushDyingBossBeforeSave();
        } catch (Throwable ignore) {
        }
        GameLogic gl = GameScreen.game;
        if (gl != null && !GameScreen.isGameOverSeq && !gl.scoringLocked) {
            int banked = 0;
            if (gl.playerCrystalCount != null) {
                int[] mult = GameOverScreen.crystalsMultiplier;
                int n = gl.playerCrystalCount.length;
                if (mult != null && mult.length < n) {
                    n = mult.length;
                }
                for (int i = 0; i < n; i++) {
                    int c = gl.playerCrystalCount[i];
                    if (c > 0 && mult != null) {
                        banked += c * mult[i];
                    }
                    gl.playerCrystalCount[i] = 0;
                }
            }
            banked += computeLinearAlienBonus(gl.numRescuedAliens);
            gl.numRescuedAliens = 0;
            gl.playerCrystals = 0;
            gl.scoringLocked = true;
            if (banked > 0) {
                int bonusPct = CampaignManager.getEffectiveCrystalBonusPct();
                if (bonusPct > 0) {
                    banked += (banked * bonusPct + 50) / 100;
                }
                FrontEnd.totalCrystals += banked;
            }
            if (gl.playerScore > FrontEnd.bestScore) {
                FrontEnd.bestScore = gl.playerScore;
                if (GameApp.gameScreen != null) {
                    try {
                        GameApp.gameScreen.updateBestScore();
                    } catch (Throwable ignore) {
                    }
                }
            }
        }
        clearSavedMidRunFiles();
        CampaignManager.onEndGame();
        saveOptionsAndMissionsQuietly();
        RebornBosses.reset();
        RebornShipSystems.resetAll();
    }

    public static void applyMapAndTipOverrides() {
        int[] costs = MapScreen.cStartPointCost;
        if (costs != null) {
            int n = costs.length < CampaignManager.MAP_DROP_ZONE_COSTS.length
                ? costs.length
                : CampaignManager.MAP_DROP_ZONE_COSTS.length;
            for (int i = 0; i < n; i++) {
                costs[i] = CampaignManager.MAP_DROP_ZONE_COSTS[i];
            }
        }
        if (CampaignManager.getChapter() >= CampaignManager.CH_2_IRON_CANYON) {
            unlockFreeDropZone(2);
        }
        String[] tips = TipScreen.strTips;
        if (tips != null) {
            int n = tips.length < CampaignManager.LOADING_TIPS.length
                ? tips.length
                : CampaignManager.LOADING_TIPS.length;
            for (int i = 0; i < n; i++) {
                tips[i] = CampaignManager.LOADING_TIPS[i];
            }
        }
    }

    // =========================================================================
    // 2. GameScreen & GameOverScreen LIFECYCLE / HUD / BARRIERS / DOSSIER HOOKS
    // =========================================================================

    public static void onNewGame() {
        sanitizeDropZoneSpawns();
        // S-02 belt-and-suspenders: if vanilla already picked a bad DZ spawn before sanitize, snap cleanly
        if (GameLogic.player != null && GameLogic.player.fpPos != null && GameLogic.player.fpPos.length >= 2) {
            int area = FrontEnd.startArea;
            int tx = TiledLevel.worldToTileX(GameLogic.player.fpPos[0]);
            int ty = GameLogic.player.fpPos[1] >> 20;
            boolean bad = (area == 1 && tx > 105)
                || (area == 3 && tx < 910)
                || (area == 4 && ty < 18);
            if (bad && area >= 0 && area < 5
                    && TiledLevel.startPoints != null
                    && TiledLevel.numStartPointsInArea != null
                    && TiledLevel.numStartPointsInArea[area] > 0) {
                int sx = TiledLevel.startPoints[area][0][0];
                int sy = TiledLevel.startPoints[area][0][1];
                GameLogic.player.fpPos[0] = sx;
                GameLogic.player.fpPos[1] = sy;
                if (GameLogic.player.fpLastPos != null && GameLogic.player.fpLastPos.length >= 2) {
                    GameLogic.player.fpLastPos[0] = sx;
                    GameLogic.player.fpLastPos[1] = sy;
                }
                if (GameLogic.player.fpLastGoodPos != null && GameLogic.player.fpLastGoodPos.length >= 2) {
                    GameLogic.player.fpLastGoodPos[0] = sx;
                    GameLogic.player.fpLastGoodPos[1] = sy;
                }
            }
        }
        CampaignManager.onNewGame();
        CampaignManager.onDropZoneDeployed(FrontEnd.startArea);
        syncWorldBlockerSpawners();
        try {
            RebornNpcWorld.onNewRun();
        } catch (Throwable ignore) {
        }
    }

    /**
     * V9-GP-02: Automatically clears vanilla indestructible ObjWall.eTypeBlocker shafts whenever
     * unlocked by campaign progression (regardless of Drop Zone, mid-run stage advance, or Continue):
     *  - Power Station basement shaft (tx=17, ty=13) opens once Ch.1 is cleared (chapter >= CH_2)
     *    so SEC_3 is ALWAYS enterable from DZ0 / DZ1.
     *  - Area 51 Vault West shaft (tx=1000, ty=15) opens once STAGE_5B is reached (stageIndex >= 16)
     *    so surface players west of tx=1068 never hit a one-way wall!
     */
    public static void syncWorldBlockerSpawners() {
        try {
            if (CampaignManager.getChapter() >= CampaignManager.CH_2_IRON_CANYON
                    && ObjSpecialTrigger.spawnerPowerStationBlocker != null
                    && (ObjSpecialTrigger.spawnerPowerStationBlocker.state != 4
                        || ObjSpecialTrigger.spawnerPowerStationBlocker.lastSpawnedObj != null)) {
                ObjSpecialTrigger.forceTrigger(ObjSpecialTrigger.eTypeRemovePowerStationBlocker);
            }
        } catch (Throwable ignore) {
        }
        try {
            if (CampaignManager.getStageIndex() >= CampaignManager.STAGE_5B
                    && ObjSpecialTrigger.spawnerA51Blocker != null
                    && (ObjSpecialTrigger.spawnerA51Blocker.state != 4
                        || ObjSpecialTrigger.spawnerA51Blocker.lastSpawnedObj != null)) {
                ObjSpecialTrigger.forceTrigger(ObjSpecialTrigger.eTypeRemoveA51Blocker);
            }
        } catch (Throwable ignore) {
        }
    }

    /**
     * S-02: Filters out-of-bounds vanilla level1.bin Drop Zone startPoints in-place right after
     * TiledLevel.createSpawners() (and onNewGame belt-and-suspenders):
     *  - DZ1 (Power Plant, area 1): keep ONLY tx <= 105 (west of B1 @ tx=112)
     *  - DZ3 (Area 51 Surface, area 3): keep ONLY tx >= 910 (east of B4 @ tx=896)
     *  - DZ4 (Deep Vault, area 4): keep ONLY ty >= 18 (underground inside Vault, removes (1132, 2) flak spawn!)
     */
    public static void sanitizeDropZoneSpawns() {
        if (TiledLevel.startPoints == null || TiledLevel.numStartPointsInArea == null
                || TiledLevel.nextStartPointForArea == null) {
            return;
        }
        filterStartPointsForArea(1, Integer.MIN_VALUE, 105, Integer.MIN_VALUE);
        filterStartPointsForArea(3, 910, Integer.MAX_VALUE, Integer.MIN_VALUE);
        filterStartPointsForArea(4, Integer.MIN_VALUE, Integer.MAX_VALUE, 18);
    }

    private static void filterStartPointsForArea(int area, int minTx, int maxTx, int minTy) {
        if (area < 0 || area >= TiledLevel.startPoints.length
                || area >= TiledLevel.numStartPointsInArea.length
                || area >= TiledLevel.nextStartPointForArea.length) {
            return;
        }
        int[][] pts = TiledLevel.startPoints[area];
        if (pts == null) {
            return;
        }
        int count = TiledLevel.numStartPointsInArea[area];
        if (count <= 0) {
            return;
        }
        if (count > pts.length) {
            count = pts.length;
        }
        int write = 0;
        for (int i = 0; i < count; i++) {
            int[] pt = pts[i];
            if (pt == null || pt.length < 2) {
                continue;
            }
            int tx = TiledLevel.worldToTileX(pt[0]);
            int ty = pt[1] >> 20;
            if (tx < minTx || tx > maxTx || ty < minTy) {
                continue;
            }
            if (write != i) {
                pts[write][0] = pt[0];
                pts[write][1] = pt[1];
            }
            write++;
        }
        if (write > 0) {
            TiledLevel.numStartPointsInArea[area] = write;
            if (TiledLevel.nextStartPointForArea[area] < 0
                    || TiledLevel.nextStartPointForArea[area] >= write) {
                TiledLevel.nextStartPointForArea[area] = 0;
            }
        }
    }

    /**
     * E-08: Scales incoming ObjPlayer health damage by CampaignManager.getSectorDamageScaleForPlayer
     * and enforces the 1.35x cap on vanilla GameLogic.fpDamageMultiplier (prevents 3x stack!).
     */
    public static int scaleIncomingSectorDamage(ObjPlayer player, int fpHealthDec) {
        if (fpHealthDec <= 0) {
            return fpHealthDec;
        }
        if (GameScreen.game != null && GameScreen.game.fpDamageMultiplier > 88474) {
            GameScreen.game.fpDamageMultiplier = 88474;
        }
        int result = fpHealthDec;
        if (player != null && player.fpPos != null && player.fpPos.length >= 2) {
            int tx = TiledLevel.worldToTileX(player.fpPos[0]);
            int ty = player.fpPos[1] >> 20;
            int scaleFP = CampaignManager.getSectorDamageScaleForPlayer(tx, ty);
            if (scaleFP != 65536) {
                long scaled = (((long) fpHealthDec) * ((long) scaleFP)) >> 16;
                if (scaled < 1L) {
                    result = 1;
                } else if (scaled > (long) Integer.MAX_VALUE) {
                    result = Integer.MAX_VALUE;
                } else {
                    result = (int) scaled;
                }
            }
        }
        int hpLost = result >> 16;
        if (hpLost > 0) {
            try {
                RebornOps.onPlayerDamageTaken(hpLost);
            } catch (Throwable ignore) {
            }
        }
        return result;
    }

    /**
     * L-01: Terrain-relative floor tile Y query for High-Alt AA Flak & PlaneManager jet clearance.
     * Returns local surface floor tileY at (fpWorldX, fpWorldY), defaulting to 14 on null/0.
     */
    public static int getTerrainFloorTileY(int fpWorldX, int fpWorldY) {
        TiledLevel tl = GameScreen.tiledLevel;
        if (tl == null || TiledLevel.mapFloorData == null || TiledLevel.layersUsedArray == null) {
            return 14;
        }
        try {
            int floorWorldY = tl.getFloorWorldSpace(fpWorldX, fpWorldY);
            if (floorWorldY > 65536) {
                return floorWorldY >> 20;
            }
        } catch (Throwable ignore) {
        }
        return 14;
    }

    /**
     * L-01: Gates PlaneManager.process() jet spawns & "Too high!" warnings on:
     *  1) NO active Rival Boss duel (!RebornBosses.isBossActive())
     *  2) Terrain-relative clearance > 6 tiles above local ground (fixes Boom Town ridge ty=3.24!)
     *  3) Vanilla PlaneManager.shouldPlanesSpawn remains respected (Mission 29 Radar completion).
     */
    public static boolean isPlaneSpawnAllowed() {
        try {
            if (PlaneManager.instance != null && !PlaneManager.instance.shouldPlanesSpawn) {
                return false;
            }
        } catch (Throwable ignore) {
        }
        try {
            if (RebornBosses.isBossActive()) {
                return false;
            }
        } catch (Throwable ignore) {
        }
        if (GameLogic.player == null || GameLogic.player.fpPos == null || GameLogic.player.fpPos.length < 2) {
            return false;
        }
        int px = GameLogic.player.fpPos[0];
        int py = GameLogic.player.fpPos[1];
        int playerTy = py >> 20;
        int floorTy = getTerrainFloorTileY(px, py);
        return (floorTy - playerTy) > 6;
    }

    /**
     * S-05: Protects mission-critical Story NPCs (President Hale in Deep Vault) from accidental
     * rubble/explosion kills in ObjHuman.inflictCollDamage & ObjHuman.inflictPointDamage.
     */
    public static boolean isProtectedNpc(ObjHuman human) {
        return human instanceof ObjPresident;
    }

    public static void onGameProcess() {
        CampaignHud.tickAnimation(GameApp.lastFrameTime);
        CampaignManager.processFrame();
        // v6 P0 Crystal HUD Sync: Reflect live direct stage/boss bounties in top-right HUD (0 smali!)
        if (GameApp.gameScreen != null && GameScreen.game != null) {
            int directBounties = CampaignManager.getRunDirectBountyCrystals();
            if (directBounties > 0) {
                try {
                    GameApp.gameScreen.setCrystalsText(GameScreen.game.playerCrystals + directBounties);
                } catch (Throwable ignore) {
                }
            }
        }
    }

    /**
     * v3 World-space Meridian Sector Containment Barrier curtains (called in GameScreen.paint
     * directly after RebornBosses.paintWorld(g) so barriers render cleanly behind HUD & clouds).
     */
    public static void paintWorldBarriers(fgolGraphics g) {
        CampaignHud.paintWorldBarriers(g);
    }

    public static void paintHudAndComms(fgolGraphics g) {
        CampaignHud.paintGameplayHudAndComms(g);
    }

    public static void paintPauseDossier(fgolGraphics g) {
        if (GameScreen.currentDialog == GameScreen.menuPause) {
            CampaignHud.paintPauseDossier(g);
        }
    }

    /**
     * v3/v9 HUD anti-overlap (#133 + V-04): Moves vanilla GameScreen.addMissionMessage off bottom
     * CommsBox & WorldRadar up to clear mid-upper sky, and shifts cleanly below active Radio Dale
     * 51.9 FM Jammer / Sonar pills so banners NEVER collide!
     */
    public static int getMissionMessageY(int numMissionText) {
        int st = RebornDisplayAudio.getSafeTop();
        int baseOffset = 74;
        try {
            if (RebornNpcWorld.isOverdriveActive()) {
                baseOffset = RebornBosses.isBossActive() ? 116 : 102;
            }
        } catch (Throwable ignore) {
        }
        return st + baseOffset + ((numMissionText & 1) * BaseScreen.getScaledY(16));
    }

    /**
     * v3 HUD anti-overlap (#133): Moves vanilla GameScreen.addAbductText off CommsBox portrait
     * up to open mid-sky (y=120..148), clear of top HUD, Boss HP bar, and CommsBox.
     */
    public static int getAbductTextY(int numAbductText) {
        int st = RebornDisplayAudio.getSafeTop();
        int slot = numAbductText % 3;
        if (slot < 0) {
            slot = 0;
        }
        return st + 112 + (slot * BaseScreen.getScaledY(14));
    }

    public static void onGameOver() {
        // v6 P0 Crystal Guarantee: Flush any mid-explosion dying boss FIRST so its bounty is
        // credited & included in displayed GameOver totals before cleanup!
        try {
            RebornBosses.flushDyingBossBeforeSave();
        } catch (Throwable ignore) {
        }
        applyGameOverCrystalMasteryBonus();
        clearSavedMidRunFiles();
        CampaignManager.onGameOver();
        try {
            GameApp.saveMissions();
        } catch (Throwable ignore) {
        }
    }

    /**
     * v6 P0 Crystal Display + Fleet Mastery (+2%/pip, cap +80%) + PIRATE JAMMER (+10% CR):
     * - Applies mastery bonus to picked-up run crystals/aliens (gos.bonusTotal).
     * - Adds live run direct bounties (stage/boss) to displayed gos.textTotalCrystals
     *   WITHOUT double-adding them to FrontEnd.totalCrystals (already credited & saved on earn!).
     * - Handles gos.bonusTotal == 0 && runBounties > 0 cleanly (ZERO 0-crystal screen after boss kills!).
     */
    private static void applyGameOverCrystalMasteryBonus() {
        GameOverScreen gos = GameScreen.cellGameOver;
        if (gos == null) {
            return;
        }
        int fleetPct = safeGetFleetMasteryCrystalBonusPct();
        int piratePct = CampaignManager.isPirateJammerUnlocked() ? 10 : 0;
        int totalBonusPct = CampaignManager.getEffectiveCrystalBonusPct();
        int runBounties = CampaignManager.getRunDirectBountyCrystals();
        if (runBounties < 0) {
            runBounties = 0;
        }

        if (gos.textTotalCrystals != null) {
            gos.textTotalCrystals.fp_scale = 65536;
        }

        int extra = 0;
        if (gos.bonusTotal > 0 && totalBonusPct > 0) {
            extra = (gos.bonusTotal * totalBonusPct + 50) / 100;
            if (extra > 0) {
                gos.bonusTotal += extra;
                FrontEnd.totalCrystals += extra;
            }
        }

        int displayTotal = gos.bonusTotal + runBounties;
        if (extra <= 0 && runBounties <= 0) {
            return;
        }

        if (gos.textTotalCrystals != null) {
            String suffix = "";
            if (extra > 0) {
                if (totalBonusPct == fleetPct && fleetPct > 0) {
                    suffix = " (+" + fleetPct + "% FLEET)";
                } else if (totalBonusPct == piratePct && piratePct > 0) {
                    suffix = " (+10% JAMMER)";
                } else {
                    suffix = " (+" + totalBonusPct + "% CR)";
                }
            }
            String totalStr = displayTotal + suffix;
            if (gos.textTotalCrystals.font != null) {
                int boxW = (gos.clipRect != null && gos.clipRect.w > 120)
                    ? gos.clipRect.w
                    : (BaseScreen.displayWidth > 0 ? BaseScreen.displayWidth : 480);
                int maxCellW = (boxW * 3) / 13 - 4;
                if (maxCellW < 88) {
                    maxCellW = 88;
                }
                int saved = gos.textTotalCrystals.font.fpScale;
                gos.textTotalCrystals.font.fpScale = 65536;
                int rawW = gos.textTotalCrystals.font.getTextWidth(totalStr);
                gos.textTotalCrystals.font.fpScale = saved;
                if (rawW > maxCellW && rawW > 0) {
                    int fit = (int) ((65536L * (long) maxCellW) / (long) rawW);
                    if (fit < 29491) {
                        fit = 29491;
                    } else if (fit > 65536) {
                        fit = 65536;
                    }
                    gos.textTotalCrystals.fp_scale = fit;
                }
            }
            gos.textTotalCrystals.setText(totalStr);
        }

        try {
            gos.layout();
        } catch (Throwable ignore) {
        }
        if (extra > 0) {
            try {
                PlatformBridge.saveOptionsAtomic();
            } catch (Throwable ignore) {
                try {
                    GameApp.saveOptions();
                } catch (Throwable ignore2) {
                }
            }
        }
    }

    private static int safeGetFleetMasteryCrystalBonusPct() {
        try {
            int p = ShipBridge.getFleetMasteryCrystalBonusPct();
            if (p < 0) {
                return 0;
            }
            return p > 60 ? 60 : p; // §8.4 tightened Fleet Mastery crystal cap = 60%
        } catch (Throwable ignore) {
            return 0;
        }
    }

    /**
     * v3 Economy Anti-Exploit (#136): Replaces vanilla quadratic N^2*10 alien rescue formula
     * in GameOverScreen.open() with linear N*40 capped at 800 cr/run (20 aliens).
     */
    public static int computeLinearAlienBonus(int numRescued) {
        if (numRescued <= 0) {
            return 0;
        }
        int bonus = numRescued * 40;
        return bonus > 800 ? 800 : bonus;
    }

    public static String getLinearAlienBonusLabel(int numRescued) {
        if (numRescued <= 0) {
            return "0 X 40";
        }
        return (numRescued > 20) ? (numRescued + " X 40 (CAP)") : (numRescued + " X 40");
    }

    /**
     * v3 Post-Run Campaign & PWR Summary Cards on GameOverScreen (#133 + #136):
     * Flanks ctrlGameOverUpgrade cleanly inside Row 9 with 0px overlap on 714x320 & 480x320.
     */
    public static void paintGameOverProgressCard(GameOverScreen gos, fgolGraphics g) {
        if (gos == null || g == null || gos.clipRect == null) {
            return;
        }
        int boxX0 = gos.clipRect.x0;
        int boxY0 = gos.clipRect.y0;
        int boxW = gos.clipRect.w;
        int boxH = gos.clipRect.h;

        int btnW = 93;
        int btnH = 37;
        int btnX0 = boxX0 + ((boxW - btnW) >> 1);
        int btnY0 = boxY0 + boxH - btnH - 4;
        if (GameOverScreen.ctrlGameOverUpgrade != null && GameOverScreen.ctrlGameOverUpgrade.clipRect != null) {
            btnW = GameOverScreen.ctrlGameOverUpgrade.clipRect.w;
            btnH = GameOverScreen.ctrlGameOverUpgrade.clipRect.h;
            btnX0 = boxX0 + GameOverScreen.ctrlGameOverUpgrade.clipRect.x0;
            btnY0 = boxY0 + GameOverScreen.ctrlGameOverUpgrade.clipRect.y0;
        }
        CampaignHud.paintGameOverProgressCards(g, boxX0, boxY0, boxW, boxH, btnX0, btnY0, btnW, btnH);
    }

    // =========================================================================
    // 3. MapScreen ECONOMY, CLEARANCE LOCK, DOSSIER & DEAD-IAP REMOVAL HOOKS
    // =========================================================================

    public static void onMapOpen() {
        // P1-V4-01: Entering MapScreen (via PLAY or Hangar -> REPLAY) starts a fresh drop-zone
        // deployment and must NEVER be hijacked by a stale mid-run continueGameAvailable flag!
        GameApp.continueGameAvailable = false;
        applyMapAndTipOverrides();
    }

    public static void paintMapDossier(fgolGraphics g) {
        CampaignHud.paintMapDossier(g);
    }

    /**
     * v3 Drop-Zone Clearance Lock (#136): Invoked from MapScreen.controlExecuted when ctrlEngage
     * is tapped. Blocks deploying or purchasing a Drop Zone whose story/chassis/PWR clearance
     * is not met, popping a crisp ASCII ConfirmScreen notice (zero dead IAP, zero sequence break!).
     */
    public static boolean checkMapDropZoneEngageAllowed(MapScreen ms, int zoneId) {
        if (CampaignManager.isDropZoneAllowed(zoneId)) {
            return true;
        }
        if (ms != null && FrontEnd.instance != null) {
            String reason = CampaignManager.getDropZoneLockReason(zoneId);
            MapScreen.dialogNotEnoughCrystals = new ConfirmScreen(
                "SECTOR LOCKED",
                reason + "\nUPGRADE SHIP IN HANGAR!",
                FrontEnd.gfxMenuYes,
                FrontEnd.gfxMenuNo
            );
            MapScreen.dialogNotEnoughCrystals.controlHandler = ms;
            FrontEnd.instance.pushDialog(MapScreen.dialogNotEnoughCrystals);
        }
        return false;
    }

    /**
     * Replaces vanilla MapScreen's dead 2012 IAP prompt when player lacks crystals
     * for a locked Drop Zone. Displays a clean ASCII notice; pressing Yes or No closes
     * cleanly without ever pushing dead FrontEnd.screenIAP.
     */
    public static void showMapNotEnoughCrystalsDialog(MapScreen ms, int cost) {
        if (ms == null || FrontEnd.instance == null) {
            return;
        }
        String msg = "UNLOCK COSTS " + cost + " CRYSTALS.\nNOT ENOUGH CRYSTALS YET!\nEARN MORE OR FLY THERE FREE.";
        MapScreen.dialogNotEnoughCrystals = new ConfirmScreen(
            "LOCKED SECTOR",
            msg,
            FrontEnd.gfxMenuYes,
            FrontEnd.gfxMenuNo
        );
        MapScreen.dialogNotEnoughCrystals.controlHandler = ms;
        FrontEnd.instance.pushDialog(MapScreen.dialogNotEnoughCrystals);
    }

    /**
     * Called when player taps Yes on MapScreen.dialogNotEnoughCrystals:
     * simply dismisses dialog cleanly (ZERO dead screenIAP push!).
     */
    public static void onMapNotEnoughCrystalsConfirm() {
        if (FrontEnd.instance != null) {
            FrontEnd.instance.popDialog();
        }
    }

    // =========================================================================
    // 4. MissionManager & ObjCrystal STORY + ANTI-EXPLOIT HOOKS
    // =========================================================================

    public static void onVanillaMissionSuccess(Mission m) {
        if (m == null || MissionManager.isSettingStartPoint) {
            return;
        }
        CampaignManager.onVanillaMissionSuccess(m.mEnum);
    }

    /**
     * v3 Drop-Zone Sequence-Break Guard (#136): Prevents MissionManager.setStartPoint()
     * from auto-completing Mission 13 / Mission 29 unless Ch.1 / Ch.3 were already legally cleared.
     */
    public static boolean allowDropZoneAutoComplete(int missionEnum) {
        return CampaignManager.allowDropZoneAutoComplete(missionEnum);
    }

    /**
     * v6 Auto-Homing Mission Crystals (#260): Full vanilla crystal reward on FIRST-EVER clear of a
     * vanilla mission; repeat clears spawn 1x Blue (250 cr). Every crystal auto-homes straight into
     * the saucer so high-speed flight NEVER leaves mission rewards floating behind!
     */
    public static void spawnMissionSuccessCrystals(Mission m) {
        if (m == null || GameLogic.player == null || GameLogic.player.fpPos == null) {
            return;
        }
        int[] playerPos = GameLogic.player.fpPos;
        if (CampaignManager.claimVanillaMissionFirstClear(m.mEnum)) {
            int crystalType = m.mSuccessCrystalType;
            int num = m.mSuccessCrystalNum;
            for (int i = 0; i < num; i++) {
                ObjCrystal c = ObjCrystal.spawnAtSafeRandomPos(playerPos, crystalType, 131072, 131072, true);
                makeCrystalAutoHoming(c);
            }
        } else {
            // Repeat mission clear: 1x Blue Crystal (250 cr), auto-homing!
            ObjCrystal c = ObjCrystal.spawnAtSafeRandomPos(playerPos, 2, 131072, 131072, true);
            makeCrystalAutoHoming(c);
        }
    }

    private static void makeCrystalAutoHoming(ObjCrystal c) {
        if (c == null) {
            return;
        }
        c.fpCollectLockTime = 9830; // 0.15s brief pop before streaking cleanly into player saucer
        c.autoCollecting = true;
        if (c.fpAutoCollectPos != null && c.fpAutoCollectPos.length >= 2
                && c.fpPos != null && c.fpPos.length >= 2) {
            c.fpAutoCollectPos[0] = c.fpPos[0];
            c.fpAutoCollectPos[1] = c.fpPos[1];
        }
        c.fpAutoCollectLerp = 0;
    }

    /**
     * v3 Static Black Relic 1x Filter (#136, P1-V3-03): Invoked at top of ObjCrystal.initNewObj().
     * Downgrades already-claimed level1.bin static Black Relics (1000 cr) to Blue (250 cr),
     * reading immutable spawner.fpPos (fallback c.fpPos) so magnet/wibble drift cannot bypass.
     */
    public static int filterCrystalSubType(ObjCrystal c) {
        if (c == null) {
            return 0;
        }
        int sub = c.subType;
        if (sub == 3 && c.spawner != null) {
            int[] pos = (c.spawner.fpPos != null && c.spawner.fpPos.length >= 2)
                ? c.spawner.fpPos : c.fpPos;
            if (pos != null && pos.length >= 2) {
                int tx = TiledLevel.worldToTileX(pos[0]);
                int ty = pos[1] >> 20;
                return CampaignManager.filterStaticBlackRelicType(tx, ty);
            }
        }
        return sub;
    }

    /**
     * v3 Static Black Relic Claim Tracker (#136, P1-V3-03): Invoked inside ObjCrystal.awardToPlayer().
     * Reads immutable spawner.fpPos (fallback c.fpPos) so high-speed 65-76 m/s fly-by magnet/wibble
     * drift NEVER shifts the coordinate out of staticRelicClaimedMask matching range!
     */
    public static void onCrystalAwarded(ObjCrystal c) {
        if (c == null || c.subType != 3 || c.spawner == null) {
            return;
        }
        int[] pos = (c.spawner.fpPos != null && c.spawner.fpPos.length >= 2)
            ? c.spawner.fpPos : c.fpPos;
        if (pos == null || pos.length < 2) {
            return;
        }
        int tx = TiledLevel.worldToTileX(pos[0]);
        int ty = pos[1] >> 20;
        CampaignManager.onStaticBlackRelicCollected(tx, ty);
    }

    /**
     * Tracks all vanilla kill (0), abduct (1), and destroy (3) actions for the 22-stage
     * campaign plus President Hale & Ch.5 Bunker Caged Kin rescues.
     */
    public static void onWorldAction(int actionType, GameObj actionObj) {
        if (actionObj == null) {
            return;
        }
        int fpX = 0;
        int fpY = 0;
        if (actionObj.fpPos != null && actionObj.fpPos.length >= 2
                && (actionObj.fpPos[0] != 0 || actionObj.fpPos[1] != 0)) {
            fpX = actionObj.fpPos[0];
            fpY = actionObj.fpPos[1];
        } else if (GameLogic.player != null && GameLogic.player.fpPos != null) {
            fpX = GameLogic.player.fpPos[0];
            fpY = GameLogic.player.fpPos[1];
        }
        int tileX = TiledLevel.worldToTileX(fpX);
        int tileY = fpY >> 20;

        // Feed kill/abduct/destroy events into 22-stage tactical progression & RebornOps (§2..§6)
        if (actionType == 0 || actionType == 1 || actionType == 3) {
            CampaignManager.onStageWorldAction(actionType, tileX, tileY, actionObj.uid,
                    actionObj.objType, actionObj.objClass);
            try {
                RebornOps.onWorldAction(actionType, actionObj.objType, actionObj.objClass,
                        actionObj.subType, tileX, tileY, actionObj.uid);
            } catch (Throwable ignore) {
            }
        }

        // v8 Active Combat Crystal Bonus: reward destroying military threats (+45 Heli, +55 Tank, +65 Jet)
        if (actionType == 3) {
            CampaignManager.onMilitaryThreatDestroyed(
                actionObj.objType, actionObj.objClass, actionObj.uid, fpX, fpY);
        }

        if (actionType != 1) {
            return;
        }
        if (actionObj instanceof ObjPresident) {
            CampaignManager.onPresidentAbducted();
        } else if (actionObj.animSet == 144) {
            CampaignManager.onAlienRescuedAt(tileX, tileY, actionObj.uid);
        }
    }

    /**
     * v9 Active Barrier Overload Scanner (#292 + L-06): Zero-alloc scan inside GameLogic.world.vecObjectList
     * accepting BOTH thrown objects (!obj.grabbed) AND held-claw swings (obj.grabbed) of objType==4 || objType==2
     * at speed >= 14 m/s crossing within 6m of any nearby overloadable locked Meridian barrier!
     */
    public static void scanFastObjectsAgainstBarriers() {
        if (GameLogic.world == null || GameLogic.world.vecObjectList == null
                || GameLogic.player == null || GameLogic.player.fpPos == null) {
            return;
        }
        int ptx = TiledLevel.worldToTileX(GameLogic.player.fpPos[0]);
        int pty = GameLogic.player.fpPos[1] >> 20;
        boolean anyNear = false;
        for (int i = 0; i < 4; i++) {
            if (CampaignManager.canOverloadBarrier(i)) {
                int dt = CampaignManager.BARRIER_TILE_X[i] - ptx;
                if (dt >= -24 && dt <= 24) {
                    anyNear = true;
                    break;
                }
            }
        }
        boolean b5Near = CampaignManager.canOverloadBarrier(CampaignManager.BARRIER_B5_DEEP_VAULT)
            && ptx >= (CampaignManager.BARRIER_VAULT_MIN_X - 24)
            && pty >= (CampaignManager.BARRIER_VAULT_TILE_Y - 24)
            && pty <= (CampaignManager.BARRIER_VAULT_TILE_Y + 24);
        if (!anyNear && !b5Near) {
            return;
        }

        Vector<?> list = GameLogic.world.vecObjectList;
        int n = list.size();
        int range6m = 6 << 16; // 6.0m in 16.16 FP
        long minSpeedSq = 802816L; // (14 m/s >> 10)^2 = 896^2 (thrown OR held-claw swing!)
        for (int k = 0; k < n; k++) {
            Object raw = list.elementAt(k);
            if (!(raw instanceof GameObj)) {
                continue;
            }
            GameObj obj = (GameObj) raw;
            if ((obj.objType != 4 && obj.objType != 2)
                    || obj.fpPos == null || obj.fpVel == null) {
                continue;
            }
            long vx = obj.fpVel[0] >> 10;
            long vy = obj.fpVel[1] >> 10;
            if ((vx * vx) + (vy * vy) < minSpeedSq) {
                continue;
            }
            int ox = obj.fpPos[0];
            int oy = obj.fpPos[1];
            if (anyNear) {
                for (int i = 0; i < 4; i++) {
                    if (!CampaignManager.canOverloadBarrier(i)) {
                        continue;
                    }
                    int bx = CampaignManager.BARRIER_TILE_X[i] << 20;
                    int dx = ox - bx;
                    if (dx < 0) {
                        dx = -dx;
                    }
                    if (dx <= range6m) {
                        CampaignManager.tryOverloadBarrierFromProjectile(i, bx, oy);
                    }
                }
            }
            if (b5Near) {
                int otx = TiledLevel.worldToTileX(ox);
                if (otx >= CampaignManager.BARRIER_VAULT_MIN_X) {
                    int by = CampaignManager.BARRIER_VAULT_TILE_Y << 20;
                    int dy = oy - by;
                    if (dy < 0) {
                        dy = -dy;
                    }
                    if (dy <= range6m) {
                        CampaignManager.tryOverloadBarrierFromProjectile(
                            CampaignManager.BARRIER_B5_DEEP_VAULT, ox, by);
                    }
                }
            }
        }
    }

    // =========================================================================
    // 5. TipScreen FIELD GUIDE & UNLOCKED MYSTERY CLUES VIEWER
    // =========================================================================

    public static void updateTipScreen(TipScreen ts) {
        if (ts == null || ts.textMessage == null) {
            return;
        }
        wrapTipIndex(ts);
        int idx = ts.index;
        int pageNum = idx + 1;
        String numStr = (pageNum < 10 ? "0" : "") + pageNum;

        ts.textMessage.clearText();
        if (idx < 6) {
            ts.textMessage.formatText(
                FrontEnd.font,
                "FIELD GUIDE " + numStr + " / 12\n",
                45875,
                0xFFFFD866
            );
            if (ts.gfxTips != null && idx < ts.gfxTips.numFrames) {
                ts.textMessage.addImage(ts.gfxTips, idx);
            }
            ts.textMessage.formatText(
                FrontEnd.fontSmall,
                "\n" + CampaignManager.LOADING_TIPS[idx],
                55705,
                0xFFEEF4FA
            );
        } else {
            int clueIdx = idx - 6;
            boolean unlocked = (CampaignManager.getCluesMask() & (1 << clueIdx)) != 0;
            ts.textMessage.formatText(
                GameScreen.fontGame,
                "STORY DOSSIER " + numStr + " / 12\n\n",
                49152,
                0xFF38E8FF
            );
            if (unlocked) {
                ts.textMessage.formatText(
                    FrontEnd.font,
                    CampaignManager.CLUE_TITLES[clueIdx] + "\n\n",
                    57344,
                    0xFFFFD25A
                );
                ts.textMessage.formatText(
                    FrontEnd.fontSmall,
                    CampaignManager.CLUE_LINE1[clueIdx] + "\n" + CampaignManager.CLUE_LINE2[clueIdx],
                    65536,
                    0xFFEEF4FA
                );
            } else {
                ts.textMessage.formatText(
                    FrontEnd.font,
                    "CLUE " + (clueIdx + 1) + "/6: ENCRYPTED\n\n",
                    57344,
                    0xFFFF6644
                );
                ts.textMessage.formatText(
                    FrontEnd.fontSmall,
                    "ADVANCE THE CAMPAIGN TO DECRYPT THIS INTEL FILE.\nCURRENT: " + CampaignManager.getCurrentChapterTitle(),
                    65536,
                    0xFFB4C8DC
                );
            }
        }
        ts.textMessage.layout();
    }

    public static void wrapTipIndex(TipScreen ts) {
        if (ts == null) {
            return;
        }
        while (ts.index < 0) {
            ts.index += TIP_TOTAL_PAGES;
        }
        while (ts.index >= TIP_TOTAL_PAGES) {
            ts.index -= TIP_TOTAL_PAGES;
        }
    }

    // =========================================================================
    // 6. CROSS-PACKAGE QUERIES FOR CampaignManager & CampaignHud
    // =========================================================================

    public static boolean isShipOwned(int shipIdx) {
        return ScreenUpgrades.shipUnlocked != null
            && shipIdx >= 0
            && shipIdx < ScreenUpgrades.shipUnlocked.length
            && ScreenUpgrades.shipUnlocked[shipIdx];
    }

    public static void spawnEffect(int preset, int count, int[] fpPos, int fpScale) {
        try {
            if (GameScreen.effects != null && fpPos != null) {
                GameScreen.effects.create(preset, count, fpPos, fpScale);
            }
        } catch (Throwable ignore) {
        }
    }

    public static boolean isShip6Owned() {
        return isShipOwned(5);
    }

    public static boolean isVanillaMissionComplete(int missionEnum) {
        try {
            MissionManager mm = MissionManager.get();
            if (mm == null || missionEnum < 0 || missionEnum >= 41) {
                return false;
            }
            Mission m = mm.getMissionByEnum(missionEnum);
            return m != null && m.status == 0;
        } catch (Throwable t) {
            return false;
        }
    }

    public static int getMissionGoalCount(int missionEnum) {
        try {
            MissionManager mm = MissionManager.get();
            if (mm == null || missionEnum < 0 || missionEnum >= 41) {
                return 0;
            }
            Mission m = mm.getMissionByEnum(missionEnum);
            return m != null ? m.goalNumberCounter : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    /**
     * S-04 / P2-06: Returns true when Mission 13 (Western Power Plant) is completed OR all of its
     * spawned Power Plant structures have been destroyed (drops stale numTimesAttempted <= 0 gate!).
     */
    public static boolean isPowerPlantClearedInWorld() {
        return missionSiteCleared(13);
    }

    public static boolean isRadarClearedInWorld() {
        return missionSiteCleared(29);
    }

    private static boolean missionSiteCleared(int missionId) {
        try {
            MissionManager mm = MissionManager.get();
            if (mm == null) {
                return false;
            }
            Mission m = mm.getMissionByEnum(missionId);
            if (m == null) {
                return false;
            }
            if (m.status == 0) {
                return true;
            }
            if (m.spawnersOfInterest == null || m.spawnersOfInterest.size() == 0) {
                return false;
            }
            int totalSpawned = 0;
            int remaining = 0;
            int n = m.spawnersOfInterest.size();
            for (int i = 0; i < n; i++) {
                Spawner s = (Spawner) m.spawnersOfInterest.elementAt(i);
                if (s == null) {
                    continue;
                }
                if (s.numSpawned > 0) {
                    totalSpawned += s.numSpawned;
                }
                if (s.numSpawned == 0) {
                    int[] spawnTable = SpawnerManager.spawnTable[s.id];
                    remaining += (spawnTable != null && spawnTable.length > 2) ? spawnTable[2] : 1;
                } else if (s.numSleeping > 0) {
                    remaining += s.numSleeping;
                } else if (s.numActive > 0) {
                    remaining += s.numActive;
                }
            }
            return totalSpawned > 0 && remaining <= 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * P2-06: Completes vanilla Mission 13 cleanly so SAM Wall disables identically to normal completion.
     */
    public static void forceCompletePowerPlantMission() {
        try {
            MissionManager mm = MissionManager.get();
            if (mm == null) {
                return;
            }
            Mission m = mm.getMissionByEnum(13);
            if (m != null && m.status != 0) {
                if (m.numTimesAttempted <= 0) {
                    m.numTimesAttempted = 1;
                }
                m.stopSuccess();
            }
        } catch (Throwable ignore) {
        }
    }

    /**
     * S-04: Completes vanilla Mission 29 (Eastern Radar) cleanly when Stage 3C finishes via fallback
     * so vanilla Death Zone 2 infinite Fighter Jets stop spawning immediately!
     */
    public static void forceCompleteRadarMission() {
        try {
            MissionManager mm = MissionManager.get();
            if (mm == null) {
                return;
            }
            Mission m = mm.getMissionByEnum(29);
            if (m != null && m.status != 0) {
                if (m.numTimesAttempted <= 0) {
                    m.numTimesAttempted = 1;
                }
                m.stopSuccess();
            }
        } catch (Throwable ignore) {
        }
    }

    /**
     * S-05: Returns true ONLY if slot's persisted options.bin (or .bak) exists on disk with a
     * legacy pre-v6 format version (1..5). Returns false for v6+ REBORN saves and empty slots so
     * deleting/corrupting reborn_campaign.bin NEVER triggers crystal stripping on a v6+ save!
     */
    public static boolean isLegacyPreV6OptionsFile(int slot) {
        Host host = Host.instance;
        if (host == null) {
            return false;
        }
        String primaryName;
        String bakName;
        try {
            primaryName = PlatformBridge.getSlotFileName(slot, "options.bin");
            bakName = PlatformBridge.getSlotFileName(slot, "options.bin.bak");
        } catch (Throwable ignore) {
            primaryName = "options.bin";
            bakName = "options.bin.bak";
        }
        int ver = readOptionsFileVersion(host, primaryName);
        if (ver <= 0) {
            ver = readOptionsFileVersion(host, bakName);
        }
        return ver > 0 && ver < 6;
    }

    private static int readOptionsFileVersion(Host host, String fileName) {
        if (host == null || fileName == null) {
            return -1;
        }
        File f = null;
        try {
            f = host.getFileStreamPath(fileName);
        } catch (Throwable ignore) {
        }
        if (f == null || !f.exists() || f.length() < 16L) {
            try {
                File dir = host.getFilesDir();
                if (dir != null) {
                    f = new File(dir, fileName);
                }
            } catch (Throwable ignore) {
            }
        }
        if (f == null || !f.exists() || f.length() < 16L) {
            return -1;
        }
        FileInputStream fis = null;
        try {
            fis = new FileInputStream(f);
            DataInputStream dis = new DataInputStream(fis);
            return dis.readInt();
        } catch (Throwable ignore) {
            return -1;
        } finally {
            if (fis != null) {
                try {
                    fis.close();
                } catch (Throwable ignore) {
                }
            }
        }
    }

    /**
     * P0-02: Delegates per-ship ammo persistence array to ShipBridge.
     */
    public static int[] getShipAmmoArrayCopy() {
        return ShipBridge.getShipAmmoArrayCopy();
    }

    /**
     * P0-02: Restores persisted per-ship ammo array into ShipBridge.
     */
    public static void restoreShipAmmoArray(int[] arr) {
        ShipBridge.restoreShipAmmoArray(arr);
    }

    /**
     * One-time v5 -> REBORN economy sanitization delegate.
     */
    public static boolean sanitizeV5EconomyOnFirstMigration() {
        return ShipBridge.sanitizeV5EconomyOnFirstMigration();
    }

    // =========================================================================
    // 7. OptionsScreen VISIBLE RESET PROGRESS BUTTON, CONFIRMATION & SAVE STATUS
    // =========================================================================

    /**
     * Glossy crimson arcade button image extending IconImage so GuiControl natively
     * enables pressed highlight feedback on both touch and gamepad virtual cursor.
     */
    private static final class ResetProgressButtonImage extends IconImage {
        ResetProgressButtonImage() {
            super(null, 0);
            layout();
        }

        @Override
        public void layout() {
            int refW = 156;
            int refH = 32;
            if (OptionsScreen.ctrlVibrate != null && OptionsScreen.ctrlVibrate.controlImage != null
                    && OptionsScreen.ctrlVibrate.controlImage.clipRect != null) {
                int vw = OptionsScreen.ctrlVibrate.controlImage.clipRect.w;
                int vh = OptionsScreen.ctrlVibrate.controlImage.clipRect.h;
                if (vw > 40) {
                    refW = vw;
                }
                if (vh > 18) {
                    refH = vh;
                }
            }
            BitmapFont font = FrontEnd.font;
            if (font != null) {
                int savedScale = font.fpScale;
                font.fpScale = 52429; // 0.80x bold readable uppercase
                int tw = font.getTextWidth(RESET_BTN_LABELS[0]);
                int th = font.getFontHeight();
                font.fpScale = savedScale;
                if (tw + 26 > refW) {
                    refW = tw + 26;
                }
                if (th + 12 > refH) {
                    refH = th + 12;
                }
            }
            this.clipRect.w = (short) refW;
            this.clipRect.h = (short) refH;
        }

        @Override
        public void paint(fgolGraphics g) {
            if (g == null) {
                return;
            }
            int x = this.clipRect.x0;
            int y = this.clipRect.y0;
            int w = this.clipRect.w;
            int h = this.clipRect.h;
            if (w <= 4 || h <= 4) {
                return;
            }

            // Preserve GuiControl's second additive highlight pass on touch/gamepad press
            int prevBlendCol = g.getBlendColor();
            if (prevBlendCol == -2139062144 || prevBlendCol == -2132746016) {
                g.setColor(0x55FF4455);
                g.fillRect(x + 2, y + 2, w - 4, h - 4);
                RebornGfx.resetGraphicsState(g);
                return;
            }

            RebornUiPanel.drawArcadePanel(g, x, y, w, h, 4, 0xFFFF3B4E, 240, false);
            g.setColor(0x3C991122);
            g.fillRect(x + 4, y + 4, w - 8, h - 8);

            BitmapFont font = FrontEnd.font;
            if (font != null) {
                String label = RESET_BTN_LABELS[getActiveSlotSafe()];
                int scale = 52429; // 0.80x
                int savedScale = font.fpScale;
                font.fpScale = scale;
                int tw = font.getTextWidth(label);
                int th = font.getFontHeight();
                if (tw > w - 12 && tw > 0) {
                    scale = (int) ((((long) scale) * (long) (w - 12)) / (long) tw);
                    font.fpScale = scale;
                    tw = font.getTextWidth(label);
                    th = font.getFontHeight();
                }
                font.fpScale = savedScale;

                optionsUiClip.x0 = 0;
                optionsUiClip.y0 = 0;
                optionsUiClip.w = (short) BaseScreen.displayWidth;
                optionsUiClip.h = (short) BaseScreen.displayHeight;

                int tx = x + ((w - tw) >> 1);
                int ty = y + ((h - th) >> 1) + 1;

                g.setBlendColor(0xCC000000);
                font.drawTextWithScale(g, label, tx + 1, ty + 1, optionsUiClip, scale);
                g.setBlendColor(0xFFFFEAEB);
                font.drawTextWithScale(g, label, tx, ty, optionsUiClip, scale);
            }
            RebornGfx.resetGraphicsState(g);
        }
    }

    /**
     * Hook at end of OptionsScreen.<init>() right before layout():
     * Upgrades hidden ctrlResetAll into a visible crimson RESET PROGRESS button inside menuButtons.
     */
    public static void initOptionsResetButton(OptionsScreen os) {
        if (OptionsScreen.ctrlResetAll == null || OptionsScreen.menuButtons == null) {
            return;
        }
        OptionsScreen.ctrlResetAll.hidden = false;
        OptionsScreen.ctrlResetAll.enabled = true;
        OptionsScreen.ctrlResetAll.greyed = false;
        OptionsScreen.ctrlResetAll.controlImage = new ResetProgressButtonImage();
        OptionsScreen.ctrlResetAll.layout();
        if (OptionsScreen.menuButtons.controlList == null
                || !OptionsScreen.menuButtons.controlList.contains(OptionsScreen.ctrlResetAll)) {
            OptionsScreen.menuButtons.addControl(OptionsScreen.ctrlResetAll);
        }
    }

    /**
     * Hook in OptionsScreen.paint() right after super.paint(g):
     * Draws a crisp zero-alloc auto-save status readout (or post-wipe confirmation pill)
     * tucked cleanly in the lower margin of Row 0 below the OPTIONS header.
     */
    public static void paintOptionsSaveStatus(OptionsScreen os, fgolGraphics g) {
        if (os == null || g == null || FrontEnd.fontSmall == null) {
            return;
        }
        boolean isFlash = System.currentTimeMillis() < resetConfirmedUntilMs;
        int activeSlot = getActiveSlotSafe();
        int curStage = CampaignManager.getStageIndex();
        int owned = countOwnedShips();
        int crystals = FrontEnd.totalCrystals;
        if (lastStatusSlot != activeSlot || lastStatusStage != curStage || lastStatusShips != owned
                || lastStatusCrystals != crystals || lastStatusFlash != isFlash) {
            lastStatusSlot = activeSlot;
            lastStatusStage = curStage;
            lastStatusShips = owned;
            lastStatusCrystals = crystals;
            lastStatusFlash = isFlash;
            if (isFlash) {
                cachedOptionsStatusText = RESET_DONE_BANNER;
            } else {
                cachedOptionsStatusText = "SLOT " + (activeSlot + 1)
                    + " - AUTO-SAVE ON - "
                    + CampaignManager.getCurrentStageCode()
                    + " - " + owned + "/6 SHIPS - " + crystals + " CR";
            }
        }

        int dw = BaseScreen.displayWidth;
        int dh = BaseScreen.displayHeight;
        int sl = RebornDisplayAudio.getSafeLeft();
        int sr = RebornDisplayAudio.getSafeRight();
        int maxPillW = (dw - sl - sr) - 16;
        if (maxPillW < 180) {
            maxPillW = dw - 12;
        }

        BitmapFont font = FrontEnd.fontSmall;
        int scale = 52429; // ~0.80x crisp readout
        int savedScale = font.fpScale;
        font.fpScale = scale;
        int tw = font.getTextWidth(cachedOptionsStatusText);
        int th = font.getFontHeight();
        if (tw > maxPillW - 14 && tw > 0) {
            scale = (int) ((((long) scale) * (long) (maxPillW - 14)) / (long) tw);
            font.fpScale = scale;
            tw = font.getTextWidth(cachedOptionsStatusText);
            th = font.getFontHeight();
        }
        font.fpScale = savedScale;

        int pillW = tw + 14;
        int pillH = th + 6;
        if (pillH < 15) {
            pillH = 15;
        }
        int pillX = sl + (((dw - sl - sr) - pillW) >> 1);
        int pillY = 48;
        if (os.cellClipRect != null && os.cellClipRect.length > 0
                && os.cellClipRect[0] != null && os.cellClipRect[0].length > 0
                && os.cellClipRect[0][0] != null) {
            int row0Bottom = os.clipRect.y0 + os.cellClipRect[0][0].y0 + os.cellClipRect[0][0].h;
            pillY = row0Bottom - pillH - 2;
            if (pillY < os.clipRect.y0 + 36) {
                pillY = os.clipRect.y0 + 36;
            }
        }

        int accent = isFlash ? 0xFF55FFA8 : 0xFF38E8FF;
        int textCol = isFlash ? 0xFF88FFBB : 0xFFD8F4FF;
        RebornUiPanel.drawArcadePanel(g, pillX, pillY, pillW, pillH, 3, accent, 220, false);

        optionsUiClip.x0 = 0;
        optionsUiClip.y0 = 0;
        optionsUiClip.w = (short) dw;
        optionsUiClip.h = (short) dh;

        int tx = pillX + ((pillW - tw) >> 1);
        int ty = pillY + ((pillH - th) >> 1) + 1;
        g.setBlendColor(0xAA000000);
        font.drawTextWithScale(g, cachedOptionsStatusText, tx + 1, ty + 1, optionsUiClip, scale);
        g.setBlendColor(textCol);
        font.drawTextWithScale(g, cachedOptionsStatusText, tx, ty, optionsUiClip, scale);
        RebornGfx.resetGraphicsState(g);
    }

    /**
     * Hook replacing the tail of OptionsScreen.controlExecuted(ScreenLayout, GuiControl):
     * 1. Immediately persists audio/haptic preference toggles (ctrlSound/ctrlMusic/ctrlVibrate).
     * 2. Pops native Yes/No ConfirmScreen on ctrlResetAll (never wipes without explicit confirm).
     * 3. Handles ConfirmScreen NO (zero data lost) and YES (atomic full progress wipe).
     */
    public static void handleOptionsControl(OptionsScreen os, GuiControl control) {
        if (control == null) {
            return;
        }
        if (control == OptionsScreen.ctrlVibrate
                || control == OptionsScreen.ctrlSound
                || control == OptionsScreen.ctrlMusic) {
            try {
                PlatformBridge.saveOptionsAtomic();
            } catch (Throwable ignore) {
            }
            return;
        }

        if (control == OptionsScreen.ctrlResetAll) {
            try {
                SoundBank.sfxPlay(0, false, 100, 0);
            } catch (Throwable ignore) {
            }
            int slotNum = getActiveSlotSafe() + 1;
            dialogResetProgress = new ConfirmScreen(
                "RESET SLOT " + slotNum,
                RESET_DIALOG_LINE1 + "\n" + "STORY IN SLOT " + slotNum + "?",
                FrontEnd.gfxMenuYes,
                FrontEnd.gfxMenuNo
            );
            dialogResetProgress.controlHandler = os;
            if (FrontEnd.instance != null) {
                FrontEnd.instance.pushDialog(dialogResetProgress);
            }
            return;
        }

        if (dialogResetProgress != null) {
            if (control == dialogResetProgress.ctrlNo) {
                try {
                    SoundBank.sfxPlay(0, false, 100, 0);
                } catch (Throwable ignore) {
                }
                dialogResetProgress = null;
                if (FrontEnd.instance != null) {
                    FrontEnd.instance.popDialog();
                }
                return;
            }
            if (control == dialogResetProgress.ctrlYes) {
                performConfirmedResetAll(os);
            }
        }
    }

    /**
     * Package-visible helper exposing active reset dialog for headless JVM tests.
     */
    static ConfirmScreen getActiveResetDialog() {
        return dialogResetProgress;
    }

    private static void performConfirmedResetAll(OptionsScreen os) {
        dialogResetProgress = null;
        if (FrontEnd.instance != null) {
            FrontEnd.instance.popDialog();
        }

        // Preserve device audio/control preferences so progress wipe does not break UX toggles
        boolean keepSound = FrontEnd.sound;
        boolean keepMusic = FrontEnd.gameMusic;
        boolean keepVib = FrontEnd.vibration;
        boolean keepDpad = FrontEnd.dpad_enabled;
        boolean keepFbDone = FrontEnd.facebookLoginDone;

        // If Reset was triggered from the in-game Pause -> Options menu, abort the paused run
        // cleanly WITHOUT banking its pre-reset crystals!
        boolean wasInActiveRun = (GameScreen.game != null && GameScreen.game.gameState != 0);
        if (wasInActiveRun) {
            GameLogic gl = GameScreen.game;
            gl.scoringLocked = true;
            gl.playerCrystals = 0;
            gl.numRescuedAliens = 0;
            if (gl.playerCrystalCount != null) {
                for (int i = 0; i < gl.playerCrystalCount.length; i++) {
                    gl.playerCrystalCount[i] = 0;
                }
            }
            try {
                RebornDisplayAudio.onPauseMenuChanged(false);
            } catch (Throwable ignore) {
            }
            try {
                gl.notifyEndGame();
            } catch (Throwable ignore) {
            }
            GameScreen.currentDialog = null;
            GameScreen.isGameOverSeq = false;
            try {
                GameSoundManager.musicPlay(-1);
                GameSoundManager.sfxStopAll(0);
                SoundBank.sfxClearSavedLoops();
            } catch (Throwable ignore) {
            }
        }

        // 1. Reset vanilla ships, upgrades, powerups, drop zones, crystals & best score
        if (FrontEnd.instance != null) {
            FrontEnd.instance.defaultOptions();
        } else {
            FrontEnd.bestScore = 0;
            FrontEnd.level = 0;
            FrontEnd.startArea = 0;
            FrontEnd.totalCrystals = 0;
            ScreenUpgrades.resetData();
        }

        // Restore user's audio/control toggles & suppress dead 2012 upgrade/FB popups
        FrontEnd.sound = keepSound;
        FrontEnd.gameMusic = keepMusic;
        FrontEnd.vibration = keepVib;
        FrontEnd.dpad_enabled = keepDpad;
        FrontEnd.facebookLoginDone = keepFbDone;
        FrontEnd.firstBootEver = false;
        FrontEnd.upgradingFromPreviousVersion = false;
        FrontEnd.upgradingFromPaidVersion = false;
        IAPScreen.purchaseCount = 0;
        IAPScreen.earnCount = 0;
        GameApp.continueGameAvailable = false;

        // 2. Wipe per-ship isolated ammo, upgrade mirrors, campaign v3 save (+ .bak), runstate,
        //    and all active-slot disk files cleanly (P1-V4-02: matches SaveSlotsScreen -> WIPE so
        //    RESET SLOT N leaves the slot cleanly EMPTY SLOT - NEW GAME instead of writing a 0-CR save!)
        int activeSlot = getActiveSlotSafe();
        ShipBridge.onExplicitUserResetAll();
        CampaignManager.resetCampaignDataToEmpty();
        try {
            PlatformBridge.deleteSlotFiles(activeSlot);
        } catch (Throwable ignore) {
            clearActiveSlotVanillaAndBackupSaveFiles();
        }

        // 3. Reset vanilla missions state in memory
        try {
            MissionManager mm = MissionManager.get();
            if (mm != null) {
                mm.initAchState();
            }
        } catch (Throwable ignore) {
        }

        // 4. Refresh live UI text & Hangar/Map descriptors immediately
        try {
            ShipBridge.refreshHangarDynamicStrings();
        } catch (Throwable ignore) {
        }
        try {
            if (GameApp.gameScreen != null) {
                GameApp.gameScreen.updateBestScore();
            }
        } catch (Throwable ignore) {
        }

        // Force status pill rebuild & flash confirmation banner
        resetConfirmedUntilMs = System.currentTimeMillis() + 3800L;
        lastStatusSlot = -1;
        lastStatusStage = -1;
        lastStatusShips = -1;
        lastStatusCrystals = -1;

        try {
            SoundBank.sfxPlay(41, false, 85, 0);
        } catch (Throwable ignore) {
        }

        // If wiped from Pause -> Options, exit cleanly to the fresh Main Menu
        if (wasInActiveRun && FrontEnd.instance != null) {
            try {
                FrontEnd.instance.open();
            } catch (Throwable ignore) {
            }
        }
    }

    private static int getActiveSlotSafe() {
        try {
            int s = PlatformBridge.getActiveSaveSlot();
            if (s < 0 || s > 2) {
                return 0;
            }
            return s;
        } catch (Throwable ignore) {
            return 0;
        }
    }

    private static String activeSlotFile(String baseName) {
        try {
            return PlatformBridge.getActiveSlotFileName(baseName);
        } catch (Throwable ignore) {
            return baseName;
        }
    }

    private static int countOwnedShips() {
        int count = 0;
        if (ScreenUpgrades.shipUnlocked != null) {
            int n = ScreenUpgrades.shipUnlocked.length < 6 ? ScreenUpgrades.shipUnlocked.length : 6;
            for (int i = 0; i < n; i++) {
                if (ScreenUpgrades.shipUnlocked[i]) {
                    count++;
                }
            }
        }
        return count < 1 ? 1 : count;
    }

    private static void clearSavedMidRunFiles() {
        GameApp.continueGameAvailable = false;
        Host host = Host.instance;
        if (host == null) {
            return;
        }
        deleteHostFileQuietly(host, activeSlotFile("savegame.bin"));
        deleteHostFileQuietly(host, activeSlotFile("reborn_runstate.bin"));
        deleteHostFileQuietly(host, activeSlotFile("reborn_runstate.bin.tmp"));
    }

    private static void clearActiveSlotVanillaAndBackupSaveFiles() {
        Host host = Host.instance;
        if (host == null) {
            return;
        }
        deleteHostFileQuietly(host, activeSlotFile("savegame.bin"));
        deleteHostFileQuietly(host, activeSlotFile("missions.bin"));
        deleteHostFileQuietly(host, activeSlotFile("options.bin"));
        deleteHostFileQuietly(host, activeSlotFile("options.bin.tmp"));
        deleteHostFileQuietly(host, activeSlotFile("options.bin.bak"));
        deleteHostFileQuietly(host, activeSlotFile("options.bin.bak.tmp"));
    }

    private static void deleteHostFileQuietly(Host host, String name) {
        if (host == null || name == null) {
            return;
        }
        try {
            File f = host.getFileStreamPath(name);
            if (f != null && f.exists()) {
                f.delete();
            }
        } catch (Throwable ignore) {
        }
        try {
            File dir = host.getFilesDir();
            if (dir != null) {
                File f2 = new File(dir, name);
                if (f2.exists()) {
                    f2.delete();
                }
            }
        } catch (Throwable ignore) {
        }
    }

    private static void saveOptionsAndMissionsQuietly() {
        try {
            PlatformBridge.saveOptionsAtomic();
        } catch (Throwable ignore) {
        }
        try {
            GameApp.saveMissions();
        } catch (Throwable ignore) {
        }
    }

    // =========================================================================
    // 8. v4 MAIN MENU SAVE SLOTS BUTTON & 3-SLOT MANAGEMENT SCREEN
    // =========================================================================

    /**
     * Hook in FrontEnd.setupMenuText() and FrontEnd.onScreenOpen(menuMain):
     * Replaces the dead 2012 Facebook button (controlHiScores) with a glossy live
     * "SAVE SLOT N" button showing the currently active slot (1..3).
     */
    public static void installSaveSlotsMainButton(GuiControl ctrl) {
        if (ctrl == null) {
            return;
        }
        if (cachedMainSlotsBtnImg == null) {
            cachedMainSlotsBtnImg = new SaveSlotsMainButtonImage();
        }
        cachedMainSlotsBtnImg.layout();
        ctrl.controlImage = cachedMainSlotsBtnImg;
        ctrl.hidden = false;
        ctrl.enabled = true;
        ctrl.greyed = false;
        ctrl.layout();
    }

    /**
     * Hook in FrontEnd.controlExecuted() replacing Host.showFacebookLogin():
     * Pushes the 3-slot SaveSlotsScreen cleanly onto FrontEnd.
     */
    public static void openSaveSlotsScreen() {
        if (FrontEnd.instance == null) {
            return;
        }
        FrontEnd.instance.pushScreen(getOrCreateSaveSlotsScreen(), true);
    }

    /**
     * Package-visible helper for JVM unit & integration tests.
     */
    static SaveSlotsScreen getOrCreateSaveSlotsScreen() {
        if (saveSlotsScreen == null) {
            saveSlotsScreen = new SaveSlotsScreen();
        }
        return saveSlotsScreen;
    }

    /**
     * Glossy Main Menu button replacing dead Facebook icon on FrontEnd.controlHiScores.
     * Extends IconImage so GuiControl provides native touch & gamepad press highlight.
     */
    private static final class SaveSlotsMainButtonImage extends IconImage {
        SaveSlotsMainButtonImage() {
            super(null, 0);
            layout();
        }

        @Override
        public void layout() {
            int w = 132;
            int h = 30;
            BitmapFont font = FrontEnd.font;
            if (font != null) {
                int savedScale = font.fpScale;
                font.fpScale = 49152; // 0.75x crisp uppercase
                int tw = font.getTextWidth(SLOT_MAIN_BTN_LABELS[0]);
                int th = font.getFontHeight();
                font.fpScale = savedScale;
                if (tw + 24 > w) {
                    w = tw + 24;
                }
                if (th + 12 > h) {
                    h = th + 12;
                }
            }
            if (w > 176) {
                w = 176;
            }
            if (h > 34) {
                h = 34;
            }
            this.clipRect.w = (short) w;
            this.clipRect.h = (short) h;
        }

        @Override
        public void paint(fgolGraphics g) {
            if (g == null) {
                return;
            }
            int x = this.clipRect.x0;
            int y = this.clipRect.y0;
            int w = this.clipRect.w;
            int h = this.clipRect.h;
            if (w <= 4 || h <= 4) {
                return;
            }
            int prevBlendCol = g.getBlendColor();
            if (prevBlendCol == -2139062144 || prevBlendCol == -2132746016) {
                g.setColor(0x5538E8FF);
                g.fillRect(x + 2, y + 2, w - 4, h - 4);
                RebornGfx.resetGraphicsState(g);
                return;
            }

            RebornUiPanel.drawArcadePanel(g, x, y, w, h, 4, 0xFF38E8FF, 238, false);
            g.setColor(0x28103A52);
            g.fillRect(x + 4, y + 4, w - 8, h - 8);

            BitmapFont font = FrontEnd.font;
            if (font != null) {
                String label = SLOT_MAIN_BTN_LABELS[getActiveSlotSafe()];
                int scale = 49152; // 0.75x
                int savedScale = font.fpScale;
                font.fpScale = scale;
                int tw = font.getTextWidth(label);
                int th = font.getFontHeight();
                if (tw > w - 12 && tw > 0) {
                    scale = (int) ((((long) scale) * (long) (w - 12)) / (long) tw);
                    font.fpScale = scale;
                    tw = font.getTextWidth(label);
                    th = font.getFontHeight();
                }
                font.fpScale = savedScale;

                optionsUiClip.x0 = 0;
                optionsUiClip.y0 = 0;
                optionsUiClip.w = (short) BaseScreen.displayWidth;
                optionsUiClip.h = (short) BaseScreen.displayHeight;

                int tx = x + ((w - tw) >> 1);
                int ty = y + ((h - th) >> 1) + 1;
                g.setBlendColor(0xCC000000);
                font.drawTextWithScale(g, label, tx + 1, ty + 1, optionsUiClip, scale);
                g.setBlendColor(0xFFE8FAFF);
                font.drawTextWithScale(g, label, tx, ty, optionsUiClip, scale);
            }
            RebornGfx.resetGraphicsState(g);
        }
    }

    /**
     * Dedicated 3-Slot Save Management Screen (ScreenLayout pushed on FrontEnd).
     * Supports touch AND Bluetooth gamepad virtual cursor + A/R2 select + B back,
     * with 0px overlap on both 480x320 and 714x320 widescreen + safe-area insets.
     */
    static final class SaveSlotsScreen extends ScreenLayout implements ControlHandler {
        final GuiControl[] ctrlSelectSlot = new GuiControl[3];
        final GuiControl[] ctrlWipeSlot = new GuiControl[3];
        final boolean[] slotHasData = new boolean[3];
        final String[] slotLine2 = { SLOT_EMPTY_LINE2, SLOT_EMPTY_LINE2, SLOT_EMPTY_LINE2 };
        final String[] slotLine3 = { SLOT_EMPTY_LINE3, SLOT_EMPTY_LINE3, SLOT_EMPTY_LINE3 };

        ConfirmScreen dialogWipeSlot = null;
        ConfirmScreen dialogContinueRun = null;
        int pendingWipeSlot = -1;
        String toastText = null;
        int toastColor = 0xFF38E8FF;
        long toastUntilMs = 0L;

        SaveSlotsScreen() {
            this.controlHandler = this;
            for (int i = 0; i < 3; i++) {
                ctrlSelectSlot[i] = new GuiControl(true);
                ctrlSelectSlot[i].controlImage = new SlotCardImage(this, i);
                addControl(ctrlSelectSlot[i]);

                ctrlWipeSlot[i] = new GuiControl(true);
                ctrlWipeSlot[i].controlImage = new SlotWipeButtonImage();
                addControl(ctrlWipeSlot[i]);
            }
            layout();
        }

        @Override
        public void open() {
            super.open();
            toastText = null;
            toastUntilMs = 0L;
            dialogWipeSlot = null;
            dialogContinueRun = null;
            pendingWipeSlot = -1;
            refreshSlotSummaries();
            layout();
        }

        @Override
        public void close() {
            dialogWipeSlot = null;
            dialogContinueRun = null;
            pendingWipeSlot = -1;
            super.close();
        }

        @Override
        public void process() {
            // P1-V4-01: If player dismissed CONTINUE RUN or WIPE dialog via Gamepad B (popDialog),
            // clear stale dialog refs and continueGameAvailable so PLAY/MapScreen can never be hijacked!
            if (dialogContinueRun != null && FrontEnd.currentDialog == null) {
                dialogContinueRun = null;
                GameApp.continueGameAvailable = false;
            }
            if (dialogWipeSlot != null && FrontEnd.currentDialog == null) {
                dialogWipeSlot = null;
                pendingWipeSlot = -1;
            }
            super.process();
        }

        void refreshSlotSummaries() {
            int activeSlot = getActiveSlotSafe();
            for (int i = 0; i < 3; i++) {
                tmpOptSummary[0] = 0;
                tmpOptSummary[1] = 0;
                tmpOptSummary[2] = 1;
                tmpOptSummary[3] = 0;
                try {
                    PlatformBridge.peekSlotOptionsSummary(i, tmpOptSummary);
                } catch (Throwable ignore) {
                }

                tmpCampSummary[0] = 0;
                tmpCampSummary[1] = 0;
                tmpCampSummary[2] = 0;
                tmpCampSummary[3] = 0;
                try {
                    CampaignManager.peekSlotCampaignSummary(i, tmpCampSummary);
                } catch (Throwable ignore) {
                }

                boolean optExists = tmpOptSummary[0] != 0;
                boolean campExists = tmpCampSummary[0] != 0;
                int crystals = tmpOptSummary[1];
                int ships = tmpOptSummary[2];
                int best = tmpOptSummary[3];
                int ch = tmpCampSummary[1];
                int stIdx = tmpCampSummary[2];
                int apRank = tmpCampSummary[3];

                // For the active slot, reflect live RAM if progress exists before next disk flush
                if (i == activeSlot) {
                    int liveShips = countOwnedShips();
                    int liveStage = CampaignManager.getStageIndex();
                    int liveCh = CampaignManager.getChapter();
                    int liveApex = CampaignManager.getApexRank();
                    boolean hasLiveProgress = FrontEnd.totalCrystals > 0
                        || FrontEnd.bestScore > 0
                        || liveShips > 1
                        || liveStage > 0
                        || CampaignManager.getStageProgress() > 0
                        || CampaignManager.getUnlockedClueCount() > 0;
                    if (optExists || campExists || hasLiveProgress) {
                        optExists = true;
                        crystals = FrontEnd.totalCrystals;
                        ships = liveShips;
                        best = FrontEnd.bestScore;
                        ch = liveCh;
                        stIdx = liveStage;
                        apRank = liveApex;
                    }
                }

                if (ships < 1) {
                    ships = 1;
                } else if (ships > 6) {
                    ships = 6;
                }
                if (crystals < 0) {
                    crystals = 0;
                }
                if (best < 0) {
                    best = 0;
                }

                boolean hasData = optExists || campExists;
                slotHasData[i] = hasData;
                if (hasData) {
                    String stageTag = CampaignManager.formatStageSummaryTag(ch, stIdx, apRank);
                    slotLine2[i] = stageTag + " - " + ships + "/6 SHIPS - " + crystals + " CR";
                    slotLine3[i] = "BEST SCORE: " + best;
                } else {
                    slotLine2[i] = SLOT_EMPTY_LINE2;
                    slotLine3[i] = SLOT_EMPTY_LINE3;
                }
                ctrlWipeSlot[i].greyed = !hasData;
                ctrlWipeSlot[i].enabled = hasData;
            }
        }

        @Override
        public void layout() {
            int dw = BaseScreen.displayWidth > 0 ? BaseScreen.displayWidth : 480;
            int dh = BaseScreen.displayHeight > 0 ? BaseScreen.displayHeight : 320;
            int sl = RebornDisplayAudio.getSafeLeft();
            int sr = RebornDisplayAudio.getSafeRight();
            int st = RebornDisplayAudio.getSafeTop();
            int sb = RebornDisplayAudio.getSafeBottom();

            int containerW = this.clipRect.w > 0 ? this.clipRect.w : dw;
            int containerH = this.clipRect.h > 0 ? this.clipRect.h : (dh - 36);
            int safeBottomLimit = dh - sb - 39;
            int availBottom = containerH < safeBottomLimit ? containerH : safeBottomLimit;

            int usableLeft = sl + 10;
            int usableW = containerW - sl - sr - 20;
            if (usableW < 280) {
                usableLeft = 6;
                usableW = containerW - 12;
            }
            int stackW = usableW > 460 ? 460 : usableW;
            int stackX = usableLeft + ((usableW - stackW) >> 1);

            int startY = st + 40;
            int availH = availBottom - startY - 6;
            int gap = 8;
            int cardH = (availH - (gap * 2)) / 3;
            if (cardH > 68) {
                cardH = 68;
            } else if (cardH < 48) {
                cardH = 48;
                gap = 4;
            }

            int wipeW = 68;
            int wipeGap = 8;
            int cardW = stackW - wipeW - wipeGap;
            if (cardW < 180) {
                wipeW = 56;
                cardW = stackW - wipeW - wipeGap;
            }

            for (int i = 0; i < 3; i++) {
                int cy = startY + (i * (cardH + gap));
                ctrlSelectSlot[i].controlImage.clipRect.w = (short) cardW;
                ctrlSelectSlot[i].controlImage.clipRect.h = (short) cardH;
                ctrlSelectSlot[i].clipRect.x0 = (short) stackX;
                ctrlSelectSlot[i].clipRect.y0 = (short) cy;
                ctrlSelectSlot[i].clipRect.w = (short) cardW;
                ctrlSelectSlot[i].clipRect.h = (short) cardH;

                int wipeH = cardH - 8;
                if (wipeH < 30) {
                    wipeH = cardH;
                }
                ctrlWipeSlot[i].controlImage.clipRect.w = (short) wipeW;
                ctrlWipeSlot[i].controlImage.clipRect.h = (short) wipeH;
                ctrlWipeSlot[i].clipRect.x0 = (short) (stackX + cardW + wipeGap);
                ctrlWipeSlot[i].clipRect.y0 = (short) (cy + ((cardH - wipeH) >> 1));
                ctrlWipeSlot[i].clipRect.w = (short) wipeW;
                ctrlWipeSlot[i].clipRect.h = (short) wipeH;
            }
        }

        @Override
        public void paint(fgolGraphics g) {
            if (g == null) {
                return;
            }
            int dw = BaseScreen.displayWidth > 0 ? BaseScreen.displayWidth : 480;
            int dh = BaseScreen.displayHeight > 0 ? BaseScreen.displayHeight : 320;
            int st = RebornDisplayAudio.getSafeTop();

            // Dark translucent glass wash matching OptionsScreen legibility
            g.setColor(0x88050A14);
            g.fillRect(0, 0, dw, dh);

            optionsUiClip.x0 = 0;
            optionsUiClip.y0 = 0;
            optionsUiClip.w = (short) dw;
            optionsUiClip.h = (short) dh;

            // Header title ("SAVE SLOTS") - 0.70x scale clears subtitle by +2px on real 28px largefont
            BitmapFont titleFont = GameScreen.fontGame != null ? GameScreen.fontGame : FrontEnd.font;
            if (titleFont != null) {
                int scale = 45875; // 0.70x clean header (~19.6px on 28px largefont -> y=[st+3.5..st+23.5])
                int saved = titleFont.fpScale;
                titleFont.fpScale = scale;
                int tw = titleFont.getTextWidth(SLOTS_SCREEN_TITLE);
                titleFont.fpScale = saved;
                int tx = (dw - tw) >> 1;
                int ty = st + 4;
                g.setBlendColor(0xCC000000);
                titleFont.drawTextWithScale(g, SLOTS_SCREEN_TITLE, tx + 1, ty + 1, optionsUiClip, scale);
                g.setBlendColor(0xFFFFFFFF);
                titleFont.drawTextWithScale(g, SLOTS_SCREEN_TITLE, tx, ty, optionsUiClip, scale);
            }

            // Subtitle or temporary switch/wipe confirmation toast (y=[st+25.5..st+36.5], +2px below title, +3.5px above Slot 1)
            BitmapFont subFont = FrontEnd.fontSmall != null ? FrontEnd.fontSmall : FrontEnd.font;
            if (subFont != null) {
                boolean showToast = toastText != null && System.currentTimeMillis() < toastUntilMs;
                String sub = showToast ? toastText : SLOTS_SCREEN_SUBTITLE;
                int subCol = showToast ? toastColor : 0xFFAAD4EC;
                int scale = 45875; // 0.70x
                int saved = subFont.fpScale;
                subFont.fpScale = scale;
                int tw = subFont.getTextWidth(sub);
                int maxSubW = dw - 24;
                if (tw > maxSubW && tw > 0) {
                    scale = (int) ((((long) scale) * (long) maxSubW) / (long) tw);
                    subFont.fpScale = scale;
                    tw = subFont.getTextWidth(sub);
                }
                subFont.fpScale = saved;
                int tx = (dw - tw) >> 1;
                int ty = st + 26;
                g.setBlendColor(0xAA000000);
                subFont.drawTextWithScale(g, sub, tx + 1, ty + 1, optionsUiClip, scale);
                g.setBlendColor(subCol);
                subFont.drawTextWithScale(g, sub, tx, ty, optionsUiClip, scale);
            }

            RebornGfx.resetGraphicsState(g);
            super.paint(g);
        }

        @Override
        public void controlExecuted(ScreenLayout container, GuiControl control) {
            if (control == null) {
                return;
            }
            if (dialogContinueRun != null) {
                if (control == dialogContinueRun.ctrlNo) {
                    try {
                        SoundBank.sfxPlay(0, false, 100, 0);
                    } catch (Throwable ignore) {
                    }
                    dialogContinueRun = null;
                    GameApp.continueGameAvailable = false;
                    clearSavedMidRunFiles();
                    if (FrontEnd.instance != null) {
                        FrontEnd.instance.popDialog();
                    }
                    return;
                }
                if (control == dialogContinueRun.ctrlYes) {
                    try {
                        SoundBank.sfxPlay(0, false, 100, 0);
                    } catch (Throwable ignore) {
                    }
                    dialogContinueRun = null;
                    if (FrontEnd.instance != null) {
                        FrontEnd.instance.popDialog();
                        // P1-V4-01: Force cellChooseControls hop so GameScreen.open()'s popPreviousScreen()
                        // removes cellChooseControls cleanly instead of popping menuMain off ScreenStack!
                        FrontEnd.choosenControls = false;
                        FrontEnd.instance.doLoadingScreen();
                    }
                    return;
                }
            }

            if (dialogWipeSlot != null) {
                if (control == dialogWipeSlot.ctrlNo) {
                    try {
                        SoundBank.sfxPlay(0, false, 100, 0);
                    } catch (Throwable ignore) {
                    }
                    dialogWipeSlot = null;
                    pendingWipeSlot = -1;
                    if (FrontEnd.instance != null) {
                        FrontEnd.instance.popDialog();
                    }
                    return;
                }
                if (control == dialogWipeSlot.ctrlYes) {
                    int target = pendingWipeSlot;
                    dialogWipeSlot = null;
                    pendingWipeSlot = -1;
                    if (FrontEnd.instance != null) {
                        FrontEnd.instance.popDialog();
                    }
                    if (target >= 0 && target < 3) {
                        wipeSaveSlotConfirmed(target);
                        refreshSlotSummaries();
                        toastText = "SLOT " + (target + 1) + " WIPED CLEAN!";
                        toastColor = 0xFF55FFA8;
                        toastUntilMs = System.currentTimeMillis() + 3400L;
                    }
                    return;
                }
            }

            for (int i = 0; i < 3; i++) {
                if (control == ctrlSelectSlot[i]) {
                    int prev = getActiveSlotSafe();
                    if (i == prev) {
                        try {
                            SoundBank.sfxPlay(0, false, 100, 0);
                        } catch (Throwable ignore) {
                        }
                        toastText = "SLOT " + (i + 1) + " IS ALREADY ACTIVE!";
                        toastColor = 0xFF38E8FF;
                        toastUntilMs = System.currentTimeMillis() + 2400L;
                        return;
                    }
                    switchActiveSaveSlot(i);
                    refreshSlotSummaries();
                    toastText = "SWITCHED TO SLOT " + (i + 1) + "!";
                    toastColor = 0xFF38E8FF;
                    toastUntilMs = System.currentTimeMillis() + 3200L;
                    // P1-V4-01: If target slot has a saved mid-run, prompt player immediately instead
                    // of letting a stale continueGameAvailable flag hijack MapScreen or Hangar later!
                    if (GameApp.continueGameAvailable) {
                        int slotNum = i + 1;
                        dialogContinueRun = new ConfirmScreen(
                            "CONTINUE RUN",
                            "RESUME SAVED RUN" + "\n" + "IN SLOT " + slotNum + "?",
                            FrontEnd.gfxMenuYes,
                            FrontEnd.gfxMenuNo
                        );
                        dialogContinueRun.controlHandler = this;
                        if (FrontEnd.instance != null) {
                            FrontEnd.instance.pushDialog(dialogContinueRun);
                        }
                    }
                    return;
                }
                if (control == ctrlWipeSlot[i]) {
                    try {
                        SoundBank.sfxPlay(0, false, 100, 0);
                    } catch (Throwable ignore) {
                    }
                    pendingWipeSlot = i;
                    int slotNum = i + 1;
                    dialogWipeSlot = new ConfirmScreen(
                        "WIPE SLOT " + slotNum,
                        "DELETE ALL PROGRESS" + "\n" + "IN SLOT " + slotNum + "?",
                        FrontEnd.gfxMenuYes,
                        FrontEnd.gfxMenuNo
                    );
                    dialogWipeSlot.controlHandler = this;
                    if (FrontEnd.instance != null) {
                        FrontEnd.instance.pushDialog(dialogWipeSlot);
                    }
                    return;
                }
            }
        }
    }

    /**
     * Glossy Slot Card image (extends IconImage for native touch & gamepad highlight).
     * Zero per-frame heap allocations.
     */
    private static final class SlotCardImage extends IconImage {
        private final SaveSlotsScreen owner;
        private final int slotIndex;

        SlotCardImage(SaveSlotsScreen owner, int slotIndex) {
            super(null, 0);
            this.owner = owner;
            this.slotIndex = slotIndex;
        }

        @Override
        public void paint(fgolGraphics g) {
            if (g == null || owner == null) {
                return;
            }
            int x = this.clipRect.x0;
            int y = this.clipRect.y0;
            int w = this.clipRect.w;
            int h = this.clipRect.h;
            if (w <= 8 || h <= 8) {
                return;
            }
            int prevBlendCol = g.getBlendColor();
            if (prevBlendCol == -2139062144 || prevBlendCol == -2132746016) {
                g.setColor(0x4438E8FF);
                g.fillRect(x + 2, y + 2, w - 4, h - 4);
                RebornGfx.resetGraphicsState(g);
                return;
            }

            boolean isActive = (getActiveSlotSafe() == slotIndex);
            boolean hasData = owner.slotHasData[slotIndex];
            int accent = isActive ? 0xFF38E8FF : (hasData ? 0xFFFFC857 : 0xFF5A7A96);
            RebornUiPanel.drawArcadePanel(g, x, y, w, h, 4, accent, 232, isActive);

            optionsUiClip.x0 = (short) (x + 4);
            optionsUiClip.y0 = (short) (y + 2);
            optionsUiClip.w = (short) (w - 8);
            optionsUiClip.h = (short) (h - 4);

            BitmapFont medFont = FrontEnd.font;
            BitmapFont smFont = FrontEnd.fontSmall != null ? FrontEnd.fontSmall : FrontEnd.font;
            int padL = isActive ? 11 : 9;

            // Line 1: SLOT N + right-aligned status pill
            if (medFont != null) {
                String title = SLOT_TITLES[slotIndex];
                int scale = 52429; // 0.80x
                int tx = x + padL;
                int ty = y + 5;
                g.setBlendColor(0xCC000000);
                medFont.drawTextWithScale(g, title, tx + 1, ty + 1, optionsUiClip, scale);
                g.setBlendColor(isActive ? 0xFF88F4FF : 0xFFFFFFFF);
                medFont.drawTextWithScale(g, title, tx, ty, optionsUiClip, scale);
            }
            if (smFont != null) {
                String badge = isActive ? SLOT_BADGE_ACTIVE : (hasData ? SLOT_BADGE_LOAD : SLOT_BADGE_NEW);
                int bScale = 45875; // 0.70x
                int saved = smFont.fpScale;
                smFont.fpScale = bScale;
                int bw = smFont.getTextWidth(badge);
                smFont.fpScale = saved;
                int bx = x + w - bw - 10;
                int by = y + 7;
                g.setBlendColor(isActive ? 0xFF55FFA8 : (hasData ? 0xFFFFD866 : 0xFF8EA8BE));
                smFont.drawTextWithScale(g, badge, bx, by, optionsUiClip, bScale);
            }

            // Line 2: Campaign stage + Ships + Crystals (or EMPTY SLOT - NEW GAME)
            if (smFont != null) {
                String l2 = owner.slotLine2[slotIndex];
                int maxW = w - padL - 10;
                int scale = 49152; // 0.75x
                int saved = smFont.fpScale;
                smFont.fpScale = scale;
                int tw = smFont.getTextWidth(l2);
                if (tw > maxW && tw > 0) {
                    scale = (int) ((((long) scale) * (long) maxW) / (long) tw);
                }
                smFont.fpScale = saved;
                int tx = x + padL;
                int ty = y + ((h * 44) / 100);
                g.setBlendColor(0xAA000000);
                smFont.drawTextWithScale(g, l2, tx + 1, ty + 1, optionsUiClip, scale);
                g.setBlendColor(hasData ? 0xFFEEF6FF : 0xFF9AB4CC);
                smFont.drawTextWithScale(g, l2, tx, ty, optionsUiClip, scale);
            }

            // Line 3: Best Score or Fresh Start hint
            if (smFont != null) {
                String l3 = owner.slotLine3[slotIndex];
                int maxW = w - padL - 10;
                int scale = 42598; // 0.65x
                int saved = smFont.fpScale;
                smFont.fpScale = scale;
                int tw = smFont.getTextWidth(l3);
                if (tw > maxW && tw > 0) {
                    scale = (int) ((((long) scale) * (long) maxW) / (long) tw);
                }
                smFont.fpScale = saved;
                int tx = x + padL;
                int ty = y + ((h * 72) / 100);
                g.setBlendColor(hasData ? 0xFFFFD866 : 0xFF7B98B2);
                smFont.drawTextWithScale(g, l3, tx, ty, optionsUiClip, scale);
            }

            RebornGfx.resetGraphicsState(g);
        }
    }

    /**
     * Compact crimson WIPE button image (extends IconImage for native touch & gamepad highlight).
     */
    private static final class SlotWipeButtonImage extends IconImage {
        SlotWipeButtonImage() {
            super(null, 0);
        }

        @Override
        public void paint(fgolGraphics g) {
            if (g == null) {
                return;
            }
            int x = this.clipRect.x0;
            int y = this.clipRect.y0;
            int w = this.clipRect.w;
            int h = this.clipRect.h;
            if (w <= 4 || h <= 4) {
                return;
            }
            int prevBlendCol = g.getBlendColor();
            if (prevBlendCol == -2139062144 || prevBlendCol == -2132746016) {
                g.setColor(0x55FF4455);
                g.fillRect(x + 2, y + 2, w - 4, h - 4);
                RebornGfx.resetGraphicsState(g);
                return;
            }
            // P2-GFX-V4-02: Respect GuiControl's greyed blendColor (0x5FFFFFFF) on empty slots
            boolean isGreyed = (prevBlendCol == 0x5FFFFFFF);
            if (isGreyed) {
                RebornUiPanel.drawArcadePanel(g, x, y, w, h, 3, 0xFF5A6470, 110, false);
            } else {
                RebornUiPanel.drawArcadePanel(g, x, y, w, h, 3, 0xFFFF3B4E, 236, false);
                g.setColor(0x3C991122);
                g.fillRect(x + 3, y + 3, w - 6, h - 6);
            }

            BitmapFont font = FrontEnd.font;
            if (font != null) {
                int scale = 45875; // 0.70x
                int saved = font.fpScale;
                font.fpScale = scale;
                int tw = font.getTextWidth(SLOT_WIPE_LABEL);
                int th = font.getFontHeight();
                if (tw > w - 10 && tw > 0) {
                    scale = (int) ((((long) scale) * (long) (w - 10)) / (long) tw);
                    font.fpScale = scale;
                    tw = font.getTextWidth(SLOT_WIPE_LABEL);
                    th = font.getFontHeight();
                }
                font.fpScale = saved;

                optionsUiClip.x0 = 0;
                optionsUiClip.y0 = 0;
                optionsUiClip.w = (short) BaseScreen.displayWidth;
                optionsUiClip.h = (short) BaseScreen.displayHeight;

                int tx = x + ((w - tw) >> 1);
                int ty = y + ((h - th) >> 1) + 1;
                g.setBlendColor(isGreyed ? 0x55000000 : 0xCC000000);
                font.drawTextWithScale(g, SLOT_WIPE_LABEL, tx + 1, ty + 1, optionsUiClip, scale);
                g.setBlendColor(isGreyed ? 0x8899A4B4 : 0xFFFFEAEB);
                font.drawTextWithScale(g, SLOT_WIPE_LABEL, tx, ty, optionsUiClip, scale);
            }
            RebornGfx.resetGraphicsState(g);
        }
    }

    /**
     * Switches active save slot atomically: flushes current slot (unless empty untouched),
     * persists new slot index, loads target slot options/missions/campaign/continue availability,
     * preserves global audio/control toggles, and refreshes Hangar/HUD/BestScore state.
     */
    public static void switchActiveSaveSlot(int targetSlot) {
        if (targetSlot < 0 || targetSlot > 2) {
            return;
        }
        int prevSlot = getActiveSlotSafe();
        if (targetSlot == prevSlot) {
            return;
        }

        // Preserve global device preferences across slot switches
        boolean keepSound = FrontEnd.sound;
        boolean keepMusic = FrontEnd.gameMusic;
        boolean keepVib = FrontEnd.vibration;
        boolean keepDpad = FrontEnd.dpad_enabled;
        boolean keepFbDone = FrontEnd.facebookLoginDone;

        // Flush previous slot ONLY if it has existing files or real progress (never soil untouched empty slots!)
        if (shouldFlushSlotBeforeSwitch(prevSlot)) {
            try {
                PlatformBridge.saveOptionsForSlot(prevSlot);
            } catch (Throwable ignore) {
            }
            try {
                GameApp.saveMissions();
            } catch (Throwable ignore) {
            }
            CampaignManager.save();
        }

        // Persist new active slot index
        PlatformBridge.setActiveSaveSlot(targetSlot);

        // Load target slot options, missions, campaign & continue status
        PlatformBridge.loadOptionsForSlot(targetSlot);

        FrontEnd.sound = keepSound;
        FrontEnd.gameMusic = keepMusic;
        FrontEnd.vibration = keepVib;
        FrontEnd.dpad_enabled = keepDpad;
        FrontEnd.facebookLoginDone = keepFbDone;
        FrontEnd.firstBootEver = false;
        FrontEnd.upgradingFromPreviousVersion = false;
        FrontEnd.upgradingFromPaidVersion = false;
        try {
            SoundBank.enableSound(FrontEnd.sound);
        } catch (Throwable ignore) {
        }

        try {
            GameApp.loadMissions();
        } catch (Throwable ignore) {
        }

        CampaignManager.reloadForActiveSlot();

        try {
            GameApp.continueGameAvailable = GameApp.loadGame(true);
        } catch (Throwable ignore) {
            GameApp.continueGameAvailable = false;
        }

        try {
            ShipBridge.refreshHangarDynamicStrings();
        } catch (Throwable ignore) {
        }
        try {
            if (GameApp.gameScreen != null) {
                GameApp.gameScreen.updateBestScore();
            }
        } catch (Throwable ignore) {
        }

        // Invalidate cached Options status banner
        lastStatusSlot = -1;
        lastStatusStage = -1;
        lastStatusShips = -1;
        lastStatusCrystals = -1;

        try {
            SoundBank.sfxPlay(41, false, 85, 0);
        } catch (Throwable ignore) {
        }
    }

    private static boolean hasLiveNonDefaultProgression() {
        if (FrontEnd.totalCrystals > 0 || FrontEnd.bestScore > 0 || countOwnedShips() > 1) {
            return true;
        }
        if (CampaignManager.hasLiveCampaignProgress()) {
            return true;
        }
        if (GameScreen.game != null && GameScreen.game.canSave()) {
            return true;
        }
        if (ScreenUpgrades.weaponUnlocked != null) {
            for (int i = 0; i < ScreenUpgrades.weaponUnlocked.length; i++) {
                if (ScreenUpgrades.weaponUnlocked[i]) {
                    return true;
                }
            }
        }
        if (MapScreen.startPointLocked != null) {
            for (int i = 1; i < MapScreen.startPointLocked.length; i++) {
                if (!MapScreen.startPointLocked[i]) {
                    return true;
                }
            }
        }
        try {
            if (ScreenUpgrades.getPowerupCount(0) > 0
                    || ScreenUpgrades.getPowerupCount(1) > 0
                    || ShipBridge.getReactorCoreLevel() > 0) {
                return true;
            }
            for (int s = 0; s < 6; s++) {
                for (int stat = 0; stat < 3; stat++) {
                    if (ShipBridge.getStatPipsBought(s, stat) > 0) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignore) {
        }
        return false;
    }

    private static boolean shouldSaveActiveSlot(int slot) {
        if (hasLiveNonDefaultProgression()) {
            return true;
        }
        tmpOptSummary[0] = 0;
        try {
            PlatformBridge.peekSlotOptionsSummary(slot, tmpOptSummary);
        } catch (Throwable ignore) {
        }
        if (tmpOptSummary[0] != 0) {
            return true;
        }
        tmpCampSummary[0] = 0;
        try {
            CampaignManager.peekSlotCampaignSummary(slot, tmpCampSummary);
        } catch (Throwable ignore) {
        }
        return tmpCampSummary[0] != 0;
    }

    private static boolean shouldFlushSlotBeforeSwitch(int slot) {
        return shouldSaveActiveSlot(slot);
    }

    /**
     * Confirmed WIPE for a specific slot (0..2).
     * Non-active slot: deletes only that slot's disk files (active RAM untouched!).
     * Active slot: resets live RAM (preserving global audio/control toggles) and wipes that slot's disk files.
     */
    public static void wipeSaveSlotConfirmed(int slot) {
        if (slot < 0 || slot > 2) {
            return;
        }
        int activeSlot = getActiveSlotSafe();
        if (slot != activeSlot) {
            PlatformBridge.deleteSlotFiles(slot);
            try {
                SoundBank.sfxPlay(41, false, 85, 0);
            } catch (Throwable ignore) {
            }
            return;
        }

        boolean keepSound = FrontEnd.sound;
        boolean keepMusic = FrontEnd.gameMusic;
        boolean keepVib = FrontEnd.vibration;
        boolean keepDpad = FrontEnd.dpad_enabled;
        boolean keepFbDone = FrontEnd.facebookLoginDone;

        if (FrontEnd.instance != null) {
            FrontEnd.instance.defaultOptions();
        } else {
            FrontEnd.bestScore = 0;
            FrontEnd.level = 0;
            FrontEnd.startArea = 0;
            FrontEnd.totalCrystals = 0;
            ScreenUpgrades.resetData();
        }

        FrontEnd.sound = keepSound;
        FrontEnd.gameMusic = keepMusic;
        FrontEnd.vibration = keepVib;
        FrontEnd.dpad_enabled = keepDpad;
        FrontEnd.facebookLoginDone = keepFbDone;
        FrontEnd.firstBootEver = false;
        FrontEnd.upgradingFromPreviousVersion = false;
        FrontEnd.upgradingFromPaidVersion = false;
        IAPScreen.purchaseCount = 0;
        IAPScreen.earnCount = 0;
        GameApp.continueGameAvailable = false;

        ShipBridge.onExplicitUserResetAll();
        CampaignManager.resetCampaignDataToEmpty();
        PlatformBridge.deleteSlotFiles(slot);

        try {
            MissionManager mm = MissionManager.get();
            if (mm != null) {
                mm.initAchState();
            }
        } catch (Throwable ignore) {
        }
        try {
            ShipBridge.refreshHangarDynamicStrings();
        } catch (Throwable ignore) {
        }
        try {
            if (GameApp.gameScreen != null) {
                GameApp.gameScreen.updateBestScore();
            }
        } catch (Throwable ignore) {
        }

        lastStatusSlot = -1;
        lastStatusStage = -1;
        lastStatusShips = -1;
        lastStatusCrystals = -1;

        try {
            SoundBank.sfxPlay(41, false, 85, 0);
        } catch (Throwable ignore) {
        }
    }
}
