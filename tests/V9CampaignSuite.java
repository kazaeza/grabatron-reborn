package com.fgol.game;

import com.fgol.lib.gfx.BaseScreen;
import com.fgol.lib.gfx.ClipRect;
import com.fgol.lib.gui.BitmapFont;
import com.fgol.lib.gui.control.GuiControl;
import com.fgol.lib.sys.FixedPoint;
import com.fgol.platform.graphics.fgolGraphics;
import com.fgol.platform.graphics.fgolImage;
import com.fgol.platform.system.Host;
import com.fgol.reborn.CampaignHud;
import com.fgol.reborn.CampaignManager;
import com.fgol.reborn.CommsDialogUI;
import com.fgol.reborn.RebornBosses;
import com.fgol.reborn.RebornDisplayAudio;
import com.fgol.reborn.RebornNpcWorld;
import com.fgol.reborn.RebornOps;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Vector;

/**
 * Grabatron: REBORN v9 — Persistent Real-Bytecode JVM Verification Suite for CampaignManager,
 * CampaignHud, CampaignBridge, RebornNpcWorld, and live RebornOps integration (Track A3 + Step 2).
 */
public final class V9CampaignSuite {

    private static Object UNSAFE;
    private static Method ALLOC_INST;
    private static int passed = 0;
    private static int failed = 0;

    private static void initUnsafe() throws Exception {
        Class<?> uc = Class.forName("sun.misc.Unsafe");
        Field f = uc.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        UNSAFE = f.get(null);
        ALLOC_INST = uc.getMethod("allocateInstance", Class.class);
    }

    @SuppressWarnings("unchecked")
    private static <T> T alloc(Class<T> cls) throws Exception {
        return (T) ALLOC_INST.invoke(UNSAFE, cls);
    }

    private static void assertTrue(String name, boolean cond) {
        if (cond) {
            passed++;
            System.out.println("  [PASS] " + name);
        } else {
            failed++;
            System.out.println("  [FAIL] " + name);
        }
    }

    private static void assertEq(String name, int expected, int actual) {
        if (expected == actual) {
            passed++;
            System.out.println("  [PASS] " + name + " (" + actual + ")");
        } else {
            failed++;
            System.out.println("  [FAIL] " + name + " expected=" + expected + " actual=" + actual);
        }
    }

    private static void setField(Class<?> cls, Object target, String fieldName, Object val) throws Exception {
        Class<?> c = cls;
        while (c != null) {
            try {
                Field f = c.getDeclaredField(fieldName);
                f.setAccessible(true);
                f.set(target, val);
                return;
            } catch (NoSuchFieldException ignored) {
                c = c.getSuperclass();
            }
        }
        throw new NoSuchFieldException(cls.getName() + "." + fieldName);
    }

    private static Object getField(Class<?> cls, Object target, String fieldName) throws Exception {
        Class<?> c = cls;
        while (c != null) {
            try {
                Field f = c.getDeclaredField(fieldName);
                f.setAccessible(true);
                return f.get(target);
            } catch (NoSuchFieldException ignored) {
                c = c.getSuperclass();
            }
        }
        throw new NoSuchFieldException(cls.getName() + "." + fieldName);
    }

    private static final class DrawRecord {
        final String kind;
        final String text;
        final int x, y, w, h, col;
        DrawRecord(String kind, String text, int x, int y, int w, int h, int col) {
            this.kind = kind;
            this.text = text;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.col = col;
        }
    }

    private static final class SpyGraphics extends fgolGraphics {
        List<DrawRecord> records;
        int curColor = -1;
        int curBlendColor = -1;
        int curBlendMode = 0;

        void clear() { records.clear(); }

        @Override public void setColor(int c) { curColor = c; }
        @Override public int getColor() { return curColor; }
        @Override public void setBlendColor(int c) { curBlendColor = c; }
        @Override public int getBlendColor() { return curBlendColor; }
        @Override public void setBlendMode(int m) { curBlendMode = m; }
        @Override public void setClip(int x, int y, int w, int h) {}
        @Override public void fillRect(int x, int y, int w, int h) {
            records.add(new DrawRecord("fillRect", null, x, y, w, h, curColor));
        }
        @Override public void drawLine(int x0, int y0, int x1, int y1) {
            records.add(new DrawRecord("line", null, x0, y0, x1, y1, curColor));
        }
        @Override public void fillTriangle(int x0, int y0, int x1, int y1, int x2, int y2) {
            records.add(new DrawRecord("tri", null, x0, y0, x1, y1, x2 * 10000 + y2));
        }
        @Override public void drawImage(fgolImage img, int x, int y) {}
        @Override public void drawRegion(fgolImage img, int sx, int sy, int sw, int sh, int tr, int x, int y) {}
        @Override public void drawRegionStretched(fgolImage img, int sx, int sy, int sw, int sh, int tr, int x, int y, int dw, int dh) {}
    }

    private static SpyFont createSpyFont(final SpyGraphics spy) throws Exception {
        SpyFont f = alloc(SpyFont.class);
        f.spy = spy;
        f.fpScale = 65536;
        return f;
    }

    private static final class SpyFont extends BitmapFont {
        SpyGraphics spy;
        SpyFont() { super((BitmapFont) null); }
        @Override public short getTextWidth(String s) {
            if (s == null) return 0;
            return (short) ((((long) s.length() * 6L) * (long) this.fpScale) >> 16);
        }
        @Override public void drawTextWithScale(fgolGraphics g, String s, int x, int y, ClipRect clip, int scale) {
            if (spy != null) {
                spy.records.add(new DrawRecord("text", s, x, y, scale, clip != null ? clip.h : 0, spy.curBlendColor));
            }
        }
    }

    private static void setShipAndPips(int shipIdx, int[] statsForShip, boolean weaponOn, int reactorLv, int moreCrystalsLv) throws Exception {
        ScreenUpgrades.ship = shipIdx;
        ScreenUpgrades.shipUnlocked = new boolean[]{true, shipIdx >= 1, shipIdx >= 2, shipIdx >= 3, shipIdx >= 4, shipIdx >= 5};
        ScreenUpgrades.weaponUnlocked = new boolean[]{weaponOn, weaponOn, weaponOn, weaponOn, weaponOn, weaponOn};
        int[][] min = ShipBridge.buildMinUpgrades();
        int[][] upg = new int[6][3];
        for (int s = 0; s < 6; s++) {
            upg[s][0] = min[s][0];
            upg[s][1] = min[s][1];
            upg[s][2] = min[s][2];
        }
        if (statsForShip != null) {
            upg[shipIdx][0] = min[shipIdx][0] + statsForShip[0];
            upg[shipIdx][1] = min[shipIdx][1] + statsForShip[1];
            upg[shipIdx][2] = min[shipIdx][2] + statsForShip[2];
        }
        int[] pow = new int[6];
        pow[0] = moreCrystalsLv;
        pow[2] = reactorLv;
        setField(ScreenUpgrades.class, null, "shipUpgrades", upg);
        setField(ScreenUpgrades.class, null, "shipPowerups", pow);
        // Sync ShipBridge mirrors too so PWR & MoreCrystals read live values identically!
        int[][] mirror = (int[][]) getField(ShipBridge.class, null, "shipUpgradesMirror");
        for (int s = 0; s < 6; s++) {
            mirror[s][0] = upg[s][0];
            mirror[s][1] = upg[s][1];
            mirror[s][2] = upg[s][2];
        }
        setField(ShipBridge.class, null, "reactorCoreMirror", reactorLv);
        try {
            setField(ShipBridge.class, null, "moreCrystalsMirror", moreCrystalsLv);
        } catch (Throwable ignored) {
        }
    }

    private static void setCampaignState(int ch, int stIdx, int stProg, int breachedMask, int ch5Kin) throws Exception {
        setField(CampaignManager.class, null, "chapter", ch);
        setField(CampaignManager.class, null, "stageIndex", stIdx);
        setField(CampaignManager.class, null, "stageProgress", stProg);
        setField(CampaignManager.class, null, "breachedBarrierMask", breachedMask);
        setField(CampaignManager.class, null, "persistedCh5Kin", ch5Kin);
        setField(CampaignManager.class, null, "ch5BunkerKinRescued", ch5Kin);
        setField(CampaignManager.class, null, "ch5KinFreed", ch5Kin >= 5);
        setField(CampaignManager.class, null, "loadedOnce", true);
        setField(CampaignManager.class, null, "migrationApplied", true);
        int[] hits = (int[]) getField(CampaignManager.class, null, "barrierOverloadHits");
        int[] cds = (int[]) getField(CampaignManager.class, null, "barrierOverloadCdMs");
        for (int i = 0; i < hits.length; i++) {
            hits[i] = 0;
            cds[i] = 0;
        }
    }

    private static final class TestHost extends GameApp {
        File testFilesDir;

        @Override
        public File getFilesDir() {
            return testFilesDir;
        }

        @Override
        public File getFileStreamPath(String name) {
            return new File(testFilesDir, name);
        }
    }

    private static void setupBaseWorld(File tmpDir) throws Exception {
        TestHost h = alloc(TestHost.class);
        h.testFilesDir = tmpDir;
        Host.instance = h;

        FixedPoint.sinlut = new int[257];
        for (int i = 0; i <= 256; i++) {
            FixedPoint.sinlut[i] = (int) (Math.sin((i * 2.0 * Math.PI) / 256.0) * 65536.0);
        }

        BaseScreen.displayWidth = 714;
        BaseScreen.displayHeight = 320;
        TiledLevel.fpGameCameraScaleX = 65536 * 8;
        TiledLevel.fpGameCameraScaleY = 65536 * 8;
        TiledLevel.fpWorldMaxX = 1149 << 20;
        TiledLevel.fpWorldMaxY = 42 << 20;

        GameLogic gl = alloc(GameLogic.class);
        gl.gameState = 2;
        gl.fpDifficulty = 0;
        gl.fpDamageMultiplier = 65536;
        gl.progress = 0;
        GameScreen.game = gl;
        GameScreen.cellGameOver = alloc(GameOverScreen.class);
        GameScreen.currentDialog = null;
        GameScreen.isGameOverSeq = false;

        World w = alloc(World.class);
        w.vecObjectList = new Vector<Object>();
        GameLogic.world = w;

        ObjPlayer pl = alloc(ObjPlayer.class);
        pl.fpPos = new int[]{250 << 20, 10 << 20};
        pl.fpLastPos = new int[]{250 << 20, 10 << 20};
        pl.fpLastGoodPos = new int[]{250 << 20, 10 << 20};
        pl.fpVel = new int[]{0, 0};
        pl.fpHealth = 100 << 16;
        pl.fpMaxHealth = 100 << 16;
        pl.crashState = 0;
        ObjPlayer.game = gl;
        GameLogic.player = pl;

        TiledLevel.fpGameCameraX = pl.fpPos[0];
        TiledLevel.fpGameCameraY = pl.fpPos[1];

        TiledLevel tl = alloc(TiledLevel.class);
        int cols = 1149 * 4 + 8;
        int[][] floorData = new int[1][cols];
        for (int cx = 0; cx < cols; cx++) {
            int tx = cx >> 2;
            floorData[0][cx] = (tx >= 854 && tx <= 868) ? (3 * 128 + 32) : (14 * 128);
        }
        int[] layers = new int[(cols >> 6) + 2];
        Arrays.fill(layers, 1);
        TiledLevel.mapFloorData = floorData;
        TiledLevel.mapCeilingData = new int[1][cols];
        TiledLevel.layersUsedArray = layers;
        TiledLevel.mapWidth = new int[]{1149};
        TiledLevel.mapHeight = new int[]{42};
        short[] md = new short[1149 * 42];
        Arrays.fill(md, (short) -1);
        TiledLevel.mapData = new short[][]{md};
        GameScreen.tiledLevel = tl;

        PlaneManager pm = alloc(PlaneManager.class);
        pm.shouldPlanesSpawn = true;
        PlaneManager.instance = pm;

        GameApp.lastFrameTime = 16;
        GameApp.fp_deltatime = 1048;
        FrontEnd.totalCrystals = 0;
        RebornBosses.reset();
        RebornOps.resetOpsDataToEmpty();
        CommsDialogUI.clearAll();
    }

    public static void main(String[] args) throws Exception {
        initUnsafe();
        File rootDir = (args != null && args.length > 0) ? new File(args[0]) : new File(System.getProperty("java.io.tmpdir"));
        File tmpDir = new File(rootDir, "v9_camp_save");
        tmpDir.mkdirs();
        setupBaseWorld(tmpDir);

        SpyGraphics spy = alloc(SpyGraphics.class);
        spy.records = new ArrayList<DrawRecord>();
        spy.curColor = -1;
        spy.curBlendColor = -1;
        SpyFont spyFont = createSpyFont(spy);
        FrontEnd.font = spyFont;
        FrontEnd.fontSmall = spyFont;

        // =====================================================================
        // TEST 1 [S-01, §8.1]: Locked Barrier PWR {20,42,75,115,160} & Tier Gate
        // =====================================================================
        System.out.println("\n--- TEST 1 [S-01 / §8.1]: Locked Barrier PWR & Tier Gate ---");
        assertEq("BARRIER_REQ_PWR[0] == 20", 20, CampaignManager.BARRIER_REQ_PWR[0]);
        assertEq("BARRIER_REQ_PWR[1] == 42", 42, CampaignManager.BARRIER_REQ_PWR[1]);
        assertEq("BARRIER_REQ_PWR[2] == 75", 75, CampaignManager.BARRIER_REQ_PWR[2]);
        assertEq("BARRIER_REQ_PWR[3] == 115", 115, CampaignManager.BARRIER_REQ_PWR[3]);
        assertEq("BARRIER_REQ_PWR[4] == 160", 160, CampaignManager.BARRIER_REQ_PWR[4]);
        assertEq("MAP_DROP_ZONE_COSTS[2] == 0 (free Canyon DZ2!)", 0, CampaignManager.MAP_DROP_ZONE_COSTS[2]);
        assertEq("DZ1 req PWR == B1 (20)", 20, CampaignManager.MAP_DROP_ZONE_REQ_PWR[1]);
        assertEq("DZ2 req PWR == B2 (42)", 42, CampaignManager.MAP_DROP_ZONE_REQ_PWR[2]);
        assertEq("DZ3 req PWR == B4 (115)", 115, CampaignManager.MAP_DROP_ZONE_REQ_PWR[3]);
        assertEq("DZ4 req PWR == B5 (160)", 160, CampaignManager.MAP_DROP_ZONE_REQ_PWR[4]);

        setShipAndPips(0, new int[]{2, 0, 0}, false, 0, 0);
        setCampaignState(CampaignManager.CH_2_IRON_CANYON, CampaignManager.STAGE_2A, 0, 1, 0);
        assertTrue("Scout T1 CANNOT overload B2 (tier 1 < req 2)", !CampaignManager.canOverloadBarrier(CampaignManager.BARRIER_B2_SAM_WALL));

        setShipAndPips(1, new int[]{0, 0, 0}, false, 0, 0); // Stock Mustax T2 (PWR 22 < 42)
        setCampaignState(CampaignManager.CH_1_BROKEN_SIGNAL, CampaignManager.STAGE_1C, 0, 1, 0);
        assertTrue("Mustax T2 in Ch.1 CANNOT overload B2 (chapter < Ch.2)", !CampaignManager.canOverloadBarrier(CampaignManager.BARRIER_B2_SAM_WALL));
        assertTrue("B2 chapter-blocked in Ch.1", CampaignManager.isBarrierBlockedByChapter(CampaignManager.BARRIER_B2_SAM_WALL));

        setCampaignState(CampaignManager.CH_2_IRON_CANYON, CampaignManager.STAGE_2A, 0, 1, 0);
        int mustaxPwr = ShipBridge.getActiveShipPowerRating();
        assertTrue("Stock Mustax T2 PWR (" + mustaxPwr + ") < B2 req 42", mustaxPwr < 42);
        assertTrue("Mustax T2 in Ch.2 CAN overload B2", CampaignManager.canOverloadBarrier(CampaignManager.BARRIER_B2_SAM_WALL));

        setShipAndPips(1, new int[]{2, 2, 1}, true, 1, 0); // Mustax T2 PWR >= 42
        assertTrue("Upgraded Mustax T2 unlocks B2 cleanly", !CampaignManager.isBarrierLockedForCurrentShip(CampaignManager.BARRIER_B2_SAM_WALL));

        setShipAndPips(3, new int[]{2, 2, 2}, true, 2, 0); // Talonator T4 (< req tier 5)
        setCampaignState(CampaignManager.CH_5_THE_DEEP_VAULT, CampaignManager.STAGE_5B, 0, 15, 0);
        assertTrue("Talonator T4 CANNOT overload B5 Deep Vault", !CampaignManager.canOverloadBarrier(CampaignManager.BARRIER_B5_DEEP_VAULT));

        setShipAndPips(4, new int[]{0, 0, 0}, false, 0, 0); // Stock XenoClaw T5 (PWR 88 < 160)
        setCampaignState(CampaignManager.CH_5_THE_DEEP_VAULT, CampaignManager.STAGE_5A, 0, 15, 0);
        assertTrue("XenoClaw T5 in 5A CANNOT overload B5", !CampaignManager.canOverloadBarrier(CampaignManager.BARRIER_B5_DEEP_VAULT));
        setCampaignState(CampaignManager.CH_5_THE_DEEP_VAULT, CampaignManager.STAGE_5B, 0, 15, 0);
        assertTrue("XenoClaw T5 in 5B CAN overload B5", CampaignManager.canOverloadBarrier(CampaignManager.BARRIER_B5_DEEP_VAULT));

        // =====================================================================
        // TEST 2 [§8.4]: 40k STAGE_BOUNTIES, Effective Crystal Scaling & Road Drops
        // =====================================================================
        System.out.println("\n--- TEST 2 [§8.4]: 40k Stage Bounties, Crystal Multipliers & Road Drops ---");
        int stageSum = 0;
        for (int b : CampaignManager.STAGE_BOUNTIES) stageSum += b;
        assertEq("Total 22-stage STAGE_BOUNTIES == 40,000 CR", 40000, stageSum);

        CampaignBridge.patchCrystalSpawnTable();
        assertEq("RoadCar[31][0] == 50", 50, SpawnerManager.crystalSpawnTable[31][0]);
        assertEq("RoadCar[31][1] == 8", 8, SpawnerManager.crystalSpawnTable[31][1]);
        assertEq("RoadArmyCar[32][0] == 40", 40, SpawnerManager.crystalSpawnTable[32][0]);
        assertEq("RoadArmyCar[32][2] == 4", 4, SpawnerManager.crystalSpawnTable[32][2]);

        // Test combined effective crystal bonus %: Fleet (4 pips = +8%) + MoreCrystals Lv.4 (+12%) + Jammer (+10%) = +30%!
        setShipAndPips(0, new int[]{2, 1, 1}, false, 0, 4);
        setField(CampaignManager.class, null, "sideQuestMask", CampaignManager.SIDE_BIT_QUEST_COMPLETE);
        RebornOps.resetOpsDataToEmpty();
        assertEq("Effective crystal bonus == Fleet(8) + MoreCrystals(12) + Jammer(10) = 30%", 30, CampaignManager.getEffectiveCrystalBonusPct());

        // Military kill bonus (+65 Jet * 1.30 = +85 CR!)
        FrontEnd.totalCrystals = 0;
        CampaignManager.onMilitaryThreatDestroyed(0, 31, 7771, 250 << 20, 10 << 20);
        assertEq("Fighter Jet +65 CR scales cleanly by +30% -> 85 CR", 85, FrontEnd.totalCrystals);

        // =====================================================================
        // TEST 3 [§7.1]: 2A / 3A / 4A Gate Skirmishes (NO zero-combat line-cross!)
        // =====================================================================
        System.out.println("\n--- TEST 3 [§7.1]: 2A / 3A / 4A Gate Skirmishes ---");
        assertEq("STAGE_GOALS[2A] == 3", 3, CampaignManager.STAGE_GOALS[CampaignManager.STAGE_2A]);
        assertEq("STAGE_GOALS[3A] == 4", 4, CampaignManager.STAGE_GOALS[CampaignManager.STAGE_3A]);
        assertEq("STAGE_GOALS[4A] == 4", 4, CampaignManager.STAGE_GOALS[CampaignManager.STAGE_4A]);

        FrontEnd.totalCrystals = 0;
        setShipAndPips(1, new int[]{2, 2, 1}, true, 1, 0); // Mustax T2 >= 42 PWR
        setCampaignState(CampaignManager.CH_2_IRON_CANYON, CampaignManager.STAGE_2A, 0, 1, 0);
        setField(CampaignManager.class, null, "stageBountyClaimedMask", 0);
        GameLogic.player.fpPos[0] = 435 << 20; // Cross B2!
        GameLogic.player.fpPos[1] = 10 << 20;
        CampaignManager.processFrame();
        assertTrue("Crossing B2 sets breach bit 2", (CampaignManager.getBreachedBarrierMask() & 2) != 0);
        assertEq("Crossing B2 stays in STAGE_2A for 3-defender gate skirmish!", CampaignManager.STAGE_2A, CampaignManager.getStageIndex());

        CampaignManager.onStageWorldAction(0, 460, 10, 8001);
        String r2a = CampaignManager.getRadarObjectiveText();
        assertTrue("2A Gate Skirmish radar text clean (" + r2a + ")", "2A CANYON GATE: CLEAR 1/3 DEFENDERS".equals(r2a));
        CampaignManager.onStageWorldAction(0, 465, 10, 8002);
        CampaignManager.onStageWorldAction(3, 470, 10, 8003);
        assertEq("After 3 Canyon gatehouse kills -> STAGE_2B!", CampaignManager.STAGE_2B, CampaignManager.getStageIndex());
        assertEq("STAGE_2A awards exact 650 CR", 650, FrontEnd.totalCrystals);

        // =====================================================================
        // TEST 4 [§1.1, §1.2]: Lore Restoration, CH2_CLEAR_2, CH6_BOSS_P2 & Dale
        // =====================================================================
        System.out.println("\n--- TEST 4 [§1.1 / §1.2]: Canonical Lore & Radio Dale Restoration ---");
        // Verify CH1 clear unlocks DZ2 FREE + plays non-Hangarspeak ARCHON beat!
        MapScreen.startPointLocked = new boolean[]{false, true, true, true, true};
        CommsDialogUI.clearAll();
        CommsDialogUI.clearAll();
        setCampaignState(CampaignManager.CH_1_BROKEN_SIGNAL, CampaignManager.STAGE_1C, 0, 1, 0);
        CampaignManager.onVanillaMissionSuccess(13);
        assertTrue("Ch.1 clear auto-unlocks DZ2 Canyon FREE!", !MapScreen.startPointLocked[2]);
        String[] qL2 = (String[]) getField(CommsDialogUI.class, null, "qLine2");
        String curL2 = (String) getField(CommsDialogUI.class, null, "curLine2");
        int qHeadCh1 = ((Integer) getField(CommsDialogUI.class, null, "qHead")).intValue();
        boolean foundArchonLine = (curL2 != null && curL2.contains("THEY LIED"))
            || (qL2[qHeadCh1] != null && qL2[qHeadCh1].contains("THEY LIED"));
        assertTrue("CH1_CLEAR_2 restored without Hangarspeak ('THEY LIED ABOUT WHY YOU CAME')", foundArchonLine);

        // Verify CH2 clear enqueues BOTH VEX & restored ARCHON CH2_CLEAR_2!
        CommsDialogUI.clearAll();
        setCampaignState(CampaignManager.CH_2_IRON_CANYON, CampaignManager.STAGE_2D, 0, 3, 0);
        CampaignManager.onBossDefeated(CampaignManager.BOSS_VALKYRIE, false);
        int qCountCh2 = ((Integer) getField(CommsDialogUI.class, null, "qCount")).intValue();
        int curSpk = ((Integer) getField(CommsDialogUI.class, null, "curSpeaker")).intValue();
        int[] qSpk = (int[]) getField(CommsDialogUI.class, null, "qSpeaker");
        int qHead = ((Integer) getField(CommsDialogUI.class, null, "qHead")).intValue();
        assertTrue("CH2_CLEAR enqueues VEX then restored ARCHON CH2_CLEAR_2",
            curSpk == CommsDialogUI.SPEAKER_VEX && qCountCh2 >= 1 && qSpk[qHead] == CommsDialogUI.SPEAKER_ARCHON);

        // Verify CH6_BOSS_P2 enqueues BOTH VEX hijack AND ARCHON reply!
        CommsDialogUI.clearAll();
        setCampaignState(CampaignManager.CH_6_ECLIPSE_REBORN, CampaignManager.STAGE_6C, 0, 31, 5);
        setField(CampaignManager.class, null, "bossHalfBeatMask", 0);
        CampaignManager.onBossHpThreshold(CampaignManager.BOSS_ARCHON, 2);
        curSpk = ((Integer) getField(CommsDialogUI.class, null, "curSpeaker")).intValue();
        qHead = ((Integer) getField(CommsDialogUI.class, null, "qHead")).intValue();
        assertTrue("CH6_BOSS_P2 fires restored SPEAKER_VEX hijack + SPEAKER_ARCHON reply",
            curSpk == CommsDialogUI.SPEAKER_VEX && qSpk[qHead] == CommsDialogUI.SPEAKER_ARCHON);

        // Verify SPEAKER_DALE discovery & Pirate Jammer unlock comms!
        CommsDialogUI.clearAll();
        setField(CampaignManager.class, null, "sideQuestMask", 0);
        CampaignManager.onRadioDaleDiscovered();
        assertEq("Dale discovery enqueues SPEAKER_DALE", CommsDialogUI.SPEAKER_DALE, ((Integer) getField(CommsDialogUI.class, null, "curSpeaker")).intValue());
        CommsDialogUI.clearAll();
        CampaignManager.onRadioShackWrecked();
        boolean justUnlock = CampaignManager.onRadioDaleAbducted();
        assertTrue("Shack+Dale completes Pirate Jammer", justUnlock);
        assertEq("Pirate Jammer unlock enqueues SPEAKER_DALE", CommsDialogUI.SPEAKER_DALE, ((Integer) getField(CommsDialogUI.class, null, "curSpeaker")).intValue());

        // =====================================================================
        // TEST 5 [§5.1]: Intra-Campaign Boss Rematches & Nightshade Suppression
        // =====================================================================
        System.out.println("\n--- TEST 5 [§5.1]: Intra-Campaign Rematches & Nightshade Gate ---");
        CommsDialogUI.clearAll();
        setCampaignState(CampaignManager.CH_3_BLIND_SKY, CampaignManager.STAGE_3B, 0, 7, 0);
        CampaignManager.onBossSpawned(CampaignManager.BOSS_VALKYRIE, true);
        String remL1 = (String) getField(CommsDialogUI.class, null, "curLine1");
        assertTrue("Intra-campaign Valkyrie rematch never says 'NONE': " + remL1,
            remL1 != null && !remL1.startsWith("NONE") && remL1.contains("VALKYRIE"));

        // Nightshade intra-campaign rematch MUST be suppressed during STAGE_5A, 6A, 6B, 6C!
        RebornBosses.reset();
        RebornOps.onNewGame();
        setCampaignState(CampaignManager.CH_5_THE_DEEP_VAULT, CampaignManager.STAGE_5A, 0, 15, 0);
        setField(CampaignManager.class, null, "bossesDefeatedMask", 7);
        setField(CampaignManager.class, null, "globalRematchCooldownMs", 0);
        int[] rCds = (int[]) getField(CampaignManager.class, null, "rematchCooldownMs");
        Arrays.fill(rCds, 0);
        GameLogic.player.fpPos[0] = 960 << 20;
        GameLogic.player.fpPos[1] = 8 << 20;
        GameApp.lastFrameTime = 100;
        for (int f = 0; f < 35; f++) {
            CampaignManager.processFrame();
        }
        assertTrue("Nightshade rematch suppressed during STAGE_5A!", !RebornBosses.isBossActive() && !RebornBosses.isBossPending());

        // =====================================================================
        // TEST 6 [S-02..S-05, L-01, L-06, E-04, E-08]: Track A3 Regression Suite
        // =====================================================================
        System.out.println("\n--- TEST 6: Track A3 Softlock, Save, Flak, Held-Swing & Dale Regressions ---");
        // Stage 6B mask persistence
        setShipAndPips(4, new int[]{4, 4, 4}, true, 4, 0);
        setCampaignState(CampaignManager.CH_6_ECLIPSE_REBORN, CampaignManager.STAGE_6B, 0, 31, 5);
        setField(CampaignManager.class, null, "stage6BBeaconMask", 0);
        GameLogic.player.fpPos[0] = 1020 << 20;
        GameLogic.player.fpPos[1] = 8 << 20;
        for (int f = 0; f < 18; f++) CampaignManager.processFrame();
        assertEq("Stage 6B Beacon 1 synced -> mask 2", 2, CampaignManager.getStage6BBeaconMask());
        CampaignManager.save();
        setCampaignState(CampaignManager.CH_1_BROKEN_SIGNAL, CampaignManager.STAGE_1A, 0, 0, 0);
        CampaignManager.load();
        CampaignManager.onNewGame();
        assertEq("Stage 6B mask survives reload+onNewGame", 2, CampaignManager.getStage6BBeaconMask());
        assertEq("reborn_campaign.bin v4 format locked at exact 101 bytes", 101, (int) new File(tmpDir, "reborn_campaign.bin").length());

        // DZ4 spawn sanitization
        TiledLevel.startPoints = new int[5][20][2];
        TiledLevel.numStartPointsInArea = new int[5];
        TiledLevel.nextStartPointForArea = new int[5];
        TiledLevel.startPoints[4][0] = new int[]{1132 << 20, 2 << 20};
        TiledLevel.startPoints[4][1] = new int[]{1110 << 20, 32 << 20};
        TiledLevel.numStartPointsInArea[4] = 2;
        CampaignBridge.sanitizeDropZoneSpawns();
        assertEq("DZ4 flak spawn (1132,2) removed", 1, TiledLevel.numStartPointsInArea[4]);
        assertTrue("DZ4 remaining spawn strictly ty >= 18", (TiledLevel.startPoints[4][0][1] >> 20) >= 18);

        // Legacy options.bin v5 vs v6 + ObjPresident immunity
        File optFile = new File(tmpDir, "options.bin");
        DataOutputStream dos = new DataOutputStream(new FileOutputStream(optFile));
        dos.writeInt(5); dos.writeLong(0L); dos.writeLong(0L); dos.close();
        assertTrue("options.bin v5 -> legacy", CampaignBridge.isLegacyPreV6OptionsFile(0));
        dos = new DataOutputStream(new FileOutputStream(optFile));
        dos.writeInt(6); dos.writeLong(0L); dos.writeLong(0L); dos.close();
        assertTrue("options.bin v6 -> NOT legacy", !CampaignBridge.isLegacyPreV6OptionsFile(0));
        assertTrue("ObjPresident protected", CampaignBridge.isProtectedNpc(alloc(ObjPresident.class)));
        assertTrue("ObjCivilian not protected", !CampaignBridge.isProtectedNpc(alloc(ObjCivilian.class)));

        // Terrain-relative Flak & Planes
        GameLogic.player.fpPos[0] = 860 << 20;
        GameLogic.player.fpPos[1] = 2 << 20;
        assertTrue("Boom Town ridge safe from Flak", !CampaignManager.isHighAltRelativeClearanceExceeded(860 << 20, 2 << 20));
        assertTrue("Boom Town ridge blocks PlaneManager", !CampaignBridge.isPlaneSpawnAllowed());
        GameLogic.player.fpPos[0] = 960 << 20;
        assertTrue("Area 51 flat triggers Flak", CampaignManager.isHighAltRelativeClearanceExceeded(960 << 20, 2 << 20));
        assertTrue("Area 51 flat allows PlaneManager", CampaignBridge.isPlaneSpawnAllowed());

        // Held-claw swing 15 m/s overload
        setShipAndPips(1, new int[]{0, 0, 0}, false, 0, 0);
        setCampaignState(CampaignManager.CH_2_IRON_CANYON, CampaignManager.STAGE_2A, 0, 1, 0);
        GameLogic.player.fpPos[0] = 428 << 20;
        GameLogic.player.fpPos[1] = 10 << 20;
        ObjInteractive car = alloc(ObjInteractive.class);
        car.objType = 4;
        car.grabbed = true;
        car.fpPos = new int[]{430 << 20, 10 << 20};
        car.fpVel = new int[]{15 << 16, 0};
        GameLogic.world.vecObjectList.clear();
        GameLogic.world.vecObjectList.addElement(car);
        CampaignBridge.scanFastObjectsAgainstBarriers();
        assertEq("Held claw swing @ 15 m/s overloads B2", 1, CampaignManager.getBarrierOverloadHits(1));

        // Radio Dale repeat payout cap
        setField(CampaignManager.class, null, "sideQuestMask", 0);
        FrontEnd.totalCrystals = 0;
        RebornNpcWorld.onNewRun();
        Method mComplete = RebornNpcWorld.class.getDeclaredMethod("completeDaleAbduction", ObjPlayer.class);
        mComplete.setAccessible(true);
        mComplete.invoke(null, GameLogic.player);
        assertEq("1st Dale abduction direct bonus == 250", 250, FrontEnd.totalCrystals);
        FrontEnd.totalCrystals = 0;
        RebornNpcWorld.onNewRun();
        mComplete.invoke(null, GameLogic.player);
        assertEq("Repeat Dale abduction direct bonus == 0 (capped +50 crystal)", 0, FrontEnd.totalCrystals);

        // =====================================================================
        // TEST 7 [§1.2, §2.1, §7.2, §7.3, L-02, L-03, V-01..V-04]: HUD & Ops UI
        // =====================================================================
        System.out.println("\n--- TEST 7: 6-Sector Naming, Ops Beacons, Radar Op Pill, Pause Meta & Vault Arrow ---");
        assertTrue("DZ0 == SECTOR I: NEVADA PASTURES", "SECTOR I: NEVADA PASTURES".equals(CampaignManager.MAP_SECTOR_HEADERS[0]));
        assertTrue("DZ3 == SECTOR V: AREA 51 SURFACE", "SECTOR V: AREA 51 SURFACE".equals(CampaignManager.MAP_SECTOR_HEADERS[3]));
        assertTrue("DZ4 == SECTOR VI: THE DEEP VAULT", "SECTOR VI: THE DEEP VAULT".equals(CampaignManager.MAP_SECTOR_HEADERS[4]));

        // Generalized World Beacons + Active Op Pill + Pause Dossier footer
        CommsDialogUI.clearAll();
        RebornBosses.reset();
        RebornOps.resetOpsDataToEmpty();
        setCampaignState(CampaignManager.CH_3_BLIND_SKY, CampaignManager.STAGE_3B, 0, 0, 0);
        RebornOps.onNewGame();
        GameLogic.player.fpPos[0] = 768 << 20;
        GameLogic.player.fpPos[1] = 12 << 20;
        TiledLevel.fpGameCameraX = 768 << 20;
        TiledLevel.fpGameCameraY = 12 << 20;
        CampaignManager.processFrame(); // activates OP_3_1 (surface beacon at tx=768, ty=12)
        CommsDialogUI.clearAll();

        spy.clear();
        CampaignHud.paintWorldBarriers(spy);
        assertTrue("Generalized Ops beacon draws surface light pillar at tx=768 without errors", spy.records.size() > 0);

        // v9.1 Regression: Cave beacon (OP_5_1 tx=1085, ty=32) MUST NOT leak upward when player is on surface!
        setCampaignState(CampaignManager.CH_5_THE_DEEP_VAULT, CampaignManager.STAGE_5B, 0, 0, 0);
        RebornOps.onNewGame();
        GameLogic.player.fpPos[0] = 1085 << 20;
        GameLogic.player.fpPos[1] = 8 << 20;
        TiledLevel.fpGameCameraX = 1085 << 20;
        TiledLevel.fpGameCameraY = 8 << 20;
        CampaignManager.processFrame();
        CommsDialogUI.clearAll();
        spy.clear();
        CampaignHud.paintWorldBarriers(spy);
        assertTrue("v9.1: Cave beacon (ty=32) is strictly hidden when player/camera are on surface (ty=8)", spy.records.size() == 0);

        // Inside the cave near beacon (ty=32), cave beacon draws cleanly!
        GameLogic.player.fpPos[1] = 32 << 20;
        TiledLevel.fpGameCameraY = 32 << 20;
        CampaignManager.processFrame();
        spy.clear();
        CampaignHud.paintWorldBarriers(spy);
        assertTrue("v9.1: Cave beacon (ty=32) draws cleanly when player is inside cave (ty=32)", spy.records.size() > 0);

        // Reset to Ch.1 1A for Active Op Pill & Pause Dossier checks
        CommsDialogUI.clearAll();
        RebornOps.resetOpsDataToEmpty();
        setCampaignState(CampaignManager.CH_1_BROKEN_SIGNAL, CampaignManager.STAGE_1A, 0, 0, 0);
        GameLogic.player.fpPos[0] = 231 << 20;
        GameLogic.player.fpPos[1] = 10 << 20;
        TiledLevel.fpGameCameraX = 231 << 20;
        TiledLevel.fpGameCameraY = 10 << 20;
        CampaignManager.processFrame();
        CommsDialogUI.clearAll();

        spy.clear();
        CampaignHud.paintGameplayHudAndComms(spy);
        String opLine = RebornOps.getRadarOpLine();
        boolean sawOpPill = false;
        for (DrawRecord r : spy.records) {
            if ("text".equals(r.kind) && opLine != null && opLine.equals(r.text)) sawOpPill = true;
        }
        assertTrue("WorldRadar renders single Active Op Pill when !Comms && !Boss (" + opLine + ")", opLine != null && sawOpPill);

        // Verify Active Op Pill HIDES when CommsDialogUI is active (0px overlap!) & v9.1 comfortable hold duration (>= 7s)
        CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_VEX, "TEST COMMS LINE 1 WITH ENOUGH WORDS TO READ", "TEST COMMS LINE 2 FOR TIMING CHECK", 4000, true);
        for (int t = 0; t < 70; t++) {
            CommsDialogUI.update(100); // 7.0s elapsed -> MUST still be readable!
        }
        assertTrue("v9.1: CommsDialogUI stays readable past 7.0s for 2-line story messages", CommsDialogUI.isActive());
        spy.clear();
        CampaignHud.paintGameplayHudAndComms(spy);
        boolean sawOpPillDuringComms = false;
        for (DrawRecord r : spy.records) {
            if ("text".equals(r.kind) && opLine != null && opLine.equals(r.text)) sawOpPillDuringComms = true;
        }
        assertTrue("WorldRadar hides Active Op Pill while CommsBox is active (0px overlap)", !sawOpPillDuringComms);
        CommsDialogUI.clearAll();

        // Pause Dossier renders Dale line + SECRETS/RELICS/BP summary!
        spy.clear();
        GameScreen.menuPause = alloc(com.fgol.lib.gui.layout.MenuLayout.class);
        GameScreen.currentDialog = GameScreen.menuPause;
        CampaignHud.paintPauseDossier(spy);
        boolean sawDaleLine = false;
        boolean sawMetaLine = false;
        String expectedDale = CampaignManager.getSideQuestDossierLine();
        String expectedMeta = RebornOps.getPauseMetaSummaryLine();
        for (DrawRecord r : spy.records) {
            if ("text".equals(r.kind)) {
                if (expectedDale.equals(r.text)) sawDaleLine = true;
                if (expectedMeta != null && expectedMeta.equals(r.text)) sawMetaLine = true;
            }
        }
        assertTrue("Pause Dossier renders restored Radio Dale line (" + expectedDale + ")", sawDaleLine);
        assertTrue("Pause Dossier renders SECRETS/RELICS/BP meta summary (" + expectedMeta + ")", sawMetaLine);
        GameScreen.currentDialog = null;

        // 2D Vault Arrow routes horizontally to real shafts 1000 / 1135
        Method mArrow = CampaignHud.class.getDeclaredMethod("paint2DVaultArrowIfNeeded", fgolGraphics.class, int.class, int.class, int.class, int.class, boolean.class);
        mArrow.setAccessible(true);
        spy.clear();
        setCampaignState(CampaignManager.CH_5_THE_DEEP_VAULT, CampaignManager.STAGE_5B, 0, 31, 0);
        GameLogic.player.fpPos[0] = 1045 << 20;
        GameLogic.player.fpPos[1] = 8 << 20;
        mArrow.invoke(null, spy, 520, 280, 25, 700, false);
        DrawRecord arrowTri = null;
        for (DrawRecord r : spy.records) if ("tri".equals(r.kind)) arrowTri = r;
        assertTrue("5B surface (1045,8) arrow routes LEFT toward open shaft 1000", arrowTri != null && arrowTri.x < 532 && arrowTri.y == 292);

        // MapScreen TARGET never stamps on locked DZ1
        spy.clear();
        setShipAndPips(0, new int[]{0, 0, 0}, false, 0, 0);
        setCampaignState(CampaignManager.CH_1_BROKEN_SIGNAL, CampaignManager.STAGE_1A, 0, 0, 0);
        MapScreen.startPointId = 0;
        MapScreen.ctrlStartPoint = new GuiControl[5];
        for (int i = 0; i < 5; i++) {
            GuiControl c = alloc(GuiControl.class);
            c.clipRect = new ClipRect(60 + i * 110, 120, 24, 24);
            MapScreen.ctrlStartPoint[i] = c;
        }
        CampaignHud.paintMapDossier(spy);
        DrawRecord targetTxt = null;
        for (DrawRecord r : spy.records) if ("text".equals(r.kind) && "TARGET".equals(r.text)) targetTxt = r;
        assertTrue("MapScreen TARGET falls back to unlocked DZ0 (never locked DZ1)", targetTxt != null && targetTxt.x < 120);

        // =====================================================================
        // TEST 8 [V9-GP-02, V9-GP-03, P2]: Shaft Blockers, Vault Jammer, RELIC_3 & Twist Guard
        // =====================================================================
        System.out.println("\n--- TEST 8 [V9-GP-02 / V9-GP-03]: Blocker Shafts, Vault Jammer & Twist Guard ---");
        // 8A: Blocker spawners stay sealed before unlock, open automatically on Ch.2+ (Power Plant) & Stage 5B+ (Vault)!
        Spawner spPower = alloc(Spawner.class);
        spPower.state = 1;
        spPower.lastSpawnedObj = null;
        Spawner spVault = alloc(Spawner.class);
        spVault.state = 1;
        spVault.lastSpawnedObj = null;
        ObjSpecialTrigger.spawnerPowerStationBlocker = spPower;
        ObjSpecialTrigger.spawnerA51Blocker = spVault;

        setCampaignState(CampaignManager.CH_1_BROKEN_SIGNAL, CampaignManager.STAGE_1B, 0, 1, 0);
        CampaignBridge.syncWorldBlockerSpawners();
        assertEq("Ch.1 keeps PowerStationBlocker sealed", 1, spPower.state);
        assertEq("Ch.1 keeps A51Blocker sealed", 1, spVault.state);

        setCampaignState(CampaignManager.CH_2_IRON_CANYON, CampaignManager.STAGE_2A, 0, 1, 0);
        CampaignBridge.syncWorldBlockerSpawners();
        assertEq("Ch.2+ auto-clears PowerStationBlocker (SEC_3 open from DZ0/DZ1!)", 4, spPower.state);
        assertEq("Ch.2 keeps A51Blocker sealed until Stage 5B", 1, spVault.state);

        setCampaignState(CampaignManager.CH_5_THE_DEEP_VAULT, CampaignManager.STAGE_5A, 0, 15, 0);
        CampaignBridge.syncWorldBlockerSpawners();
        assertEq("Stage 5A keeps A51Blocker sealed", 1, spVault.state);

        setCampaignState(CampaignManager.CH_5_THE_DEEP_VAULT, CampaignManager.STAGE_5B, 0, 15, 0);
        CampaignBridge.syncWorldBlockerSpawners();
        assertEq("Stage 5B+ auto-clears A51Blocker (Vault West shaft tx=1000 open!)", 4, spVault.state);

        // Null spawner safety
        ObjSpecialTrigger.spawnerPowerStationBlocker = null;
        ObjSpecialTrigger.spawnerA51Blocker = null;
        CampaignBridge.syncWorldBlockerSpawners();
        assertTrue("Null blocker spawners handled cleanly without NPE", true);

        // 8B: V9-GP-03 RELIC_3 is NEVER double-counted in safeGetHazardResistancePerc!
        RebornOps.resetOpsDataToEmpty();
        setField(RebornOps.class, null, "relicMask", 1 << 3); // RELIC_3 (+5% hazard DR)
        setShipAndPips(4, new int[]{0, 0, 0}, true, 0, 0); // Stock Xenoclaw T5 (Shield LV.4, 0 bought pips)
        Method mHazRes = CampaignManager.class.getDeclaredMethod("safeGetHazardResistancePerc", int.class);
        mHazRes.setAccessible(true);
        int xenRes = ((Integer) mHazRes.invoke(null, 4)).intValue();
        assertEq("RELIC_3 + 0 Shield pips -> exact 5% DR (NEVER double-counted to 10%!)", 5, xenRes);

        // 8C: V9-GP-03 Vault Jammer drains stock Xenoclaw (LV.4), spare Xenoclaw+1 pip (LV.5), spare stock Solaris-0 (LV.5)!
        Method mHazTick = CampaignManager.class.getDeclaredMethod("processSectorHazards", int.class, int.class, int.class);
        mHazTick.setAccessible(true);
        setField(CampaignManager.class, null, "vaultJammerTimerMs", 0);
        GameLogic.player.fpHealth = 200 << 16;
        GameLogic.player.fpMaxHealth = 200 << 16;
        mHazTick.invoke(null, 1005, 22, 600);
        assertTrue("Stock Xenoclaw (Shield LV.4) takes Vault Jammer tick", GameLogic.player.fpHealth < (200 << 16));

        setShipAndPips(4, new int[]{0, 1, 0}, true, 0, 0); // Xenoclaw +1 Shield pip -> LV.5!
        setField(CampaignManager.class, null, "vaultJammerTimerMs", 0);
        GameLogic.player.fpHealth = 200 << 16;
        mHazTick.invoke(null, 1005, 22, 600);
        assertEq("Xenoclaw +1 Shield pip (LV.5) IMMUNE to Vault Jammer", 200 << 16, GameLogic.player.fpHealth);

        setShipAndPips(5, new int[]{0, 0, 0}, true, 0, 0); // Stock Solaris-0 -> LV.5!
        setField(CampaignManager.class, null, "vaultJammerTimerMs", 0);
        GameLogic.player.fpHealth = 300 << 16;
        mHazTick.invoke(null, 1005, 22, 600);
        assertEq("Stock Solaris-0 (Shield LV.5) IMMUNE to Vault Jammer", 300 << 16, GameLogic.player.fpHealth);

        // 8D: P2 combined BP+Trade-In discount shown in getNextUnlockGoalLine()
        setShipAndPips(0, new int[]{0, 0, 0}, false, 0, 0); // Only Scout owned, 0 trade-in
        setField(RebornOps.class, null, "bpFragMask", 0x7); // 3/3 Mustax BP fragments -> -25% BP discount!
        FrontEnd.totalCrystals = 1000;
        String goalLine = CampaignManager.getNextUnlockGoalLine();
        assertTrue("getNextUnlockGoalLine shows combined BP -25% (" + goalLine + ")", goalLine.contains("-25%"));

        // 8E: P2 active Story Twist blocks overlapping Valkyrie auto-summon on STAGE_2D
        RebornBosses.reset();
        setCampaignState(CampaignManager.CH_2_IRON_CANYON, CampaignManager.STAGE_2D, 0, 3, 0);
        setField(CampaignManager.class, null, "bossSummonCooldownMs", 0);
        setField(RebornOps.class, null, "activeTwistId", 0); // TWIST_CH2 active!
        GameLogic.player.fpPos[0] = 540 << 20;
        GameLogic.player.fpPos[1] = 8 << 20;
        Method mCh2 = CampaignManager.class.getDeclaredMethod("processChapter2", int.class);
        mCh2.setAccessible(true);
        mCh2.invoke(null, 540);
        assertTrue("Active Story Twist suppresses overlapping STAGE_2D Valkyrie summon", !RebornBosses.isBossActive() && !RebornBosses.isBossPending());
        setField(RebornOps.class, null, "activeTwistId", -1);

        System.out.println("\n==========================================");
        System.out.println("V9 CAMPAIGN SUITE RESULT: PASS=" + passed + " FAIL=" + failed);
        System.out.println("==========================================");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
