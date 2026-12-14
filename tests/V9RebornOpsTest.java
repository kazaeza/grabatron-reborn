package com.fgol.game;

import com.fgol.lib.gfx.BaseScreen;
import com.fgol.lib.sys.FixedPoint;
import com.fgol.platform.system.Host;
import com.fgol.reborn.CampaignManager;
import com.fgol.reborn.CommsDialogUI;
import com.fgol.reborn.RebornOps;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Vector;

/**
 * Grabatron: REBORN v9 Step 2 Real-Bytecode JVM Verification Suite for RebornOps.java.
 *
 * Proves all 5 required contract pillars against compiled studio bytecode + vanilla grabatron_classpath.jar:
 *   1. All 12 Side Ops (OP_1_1..OP_6_2) complete AND soft-reset cleanly on failure/escape/death,
 *      plus Clean Execution bonuses on OP_1_1 (+250), OP_2_1 (+350), OP_6_1 (+450), OP_6_2 (+450).
 *   2. All 4 Underground Secrets (SEC_1..SEC_4) reject below-ability/tier attempts (ZERO dwell bypasses!)
 *      and clear ONLY on their real gated physical/module action.
 *   3. 3/3 Blueprint Fragments grant -25% Hangar hull discount (verified with ShipBridge) & late
 *      fragments convert to +500 CR salvage if hull is already owned; all 6 Minor Relics cap cleanly.
 *   4. All 5 Chapter Story Twists (including TWIST_CH4 DZ3 jam & auto-clear) + 1x/run Intra-Campaign
 *      Boss Rematches survive Pause -> Continue via reborn_ops_runstate.bin, enforce missing-file
 *      anti-exploit floor, and suppress Nightshade on STAGE_5A/6A/6B/6C.
 *   5. Slots 1-3 save isolation (reborn_ops.bin + .bak via CampaignManager.slotFileFor), clean v8
 *      upgrade with missing reborn_ops.bin (0 crashes, 0 soiled empty slots), and .bak recovery.
 */
@SuppressWarnings({"rawtypes", "unchecked"})
public final class V9RebornOpsTest {

    private static Object UNSAFE;
    private static Method ALLOC_INST;
    private static int passed = 0;
    private static int failed = 0;
    private static File testRootDir;

    private static final String UNIVERSAL_ASCII =
        " !#$%&'()*+,-./0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ[]_";

    private static void initUnsafe() throws Exception {
        Class<?> uc = Class.forName("sun.misc.Unsafe");
        Field f = uc.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        UNSAFE = f.get(null);
        ALLOC_INST = uc.getMethod("allocateInstance", Class.class);
    }

    private static <T> T alloc(Class<T> cls) throws Exception {
        return (T) ALLOC_INST.invoke(UNSAFE, cls);
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            passed++;
        } else {
            failed++;
            System.out.println("  [FAIL] " + name);
        }
    }

    private static void checkEq(String name, int expected, int actual) {
        if (expected == actual) {
            passed++;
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

    private static final class StubObj extends ObjInteractive {
        StubObj(int uid, int objClass, int objType, int subType, int tileX, int tileY) {
            this.uid = uid;
            this.objClass = objClass;
            this.objType = objType;
            this.subType = subType;
            this.fpPos = new int[] { TiledLevel.tileCentreToWorldX(tileX), tileY << 20 };
            this.fpLastPos = new int[] { this.fpPos[0], this.fpPos[1] };
            this.fpVel = new int[] { 0, 0 };
            this.deleted = false;
            this.grabbed = false;
            this.atRest = false;
            this.numHitsToDestroy = 6;
            this.numHitsToChangeState = 6;
            this.numDamageHits = 0;
        }
    }

    private static final class StubHeli extends ObjArmyHelicopter {
        StubHeli(int uid, int tileX, int tileY) {
            this.uid = uid;
            this.objClass = 27;
            this.objType = 8;
            this.subType = 0;
            this.fpPos = new int[] { TiledLevel.tileCentreToWorldX(tileX), tileY << 20 };
            this.fpLastPos = new int[] { this.fpPos[0], this.fpPos[1] };
            this.fpVel = new int[] { 0, 0 };
            this.deleted = false;
            this.dying = false;
            this.numHitsToDestroy = 10;
            this.numHitsToChangeState = 10;
            this.numDamageHits = 0;
        }
    }

    private static void deleteDirRecursive(File dir) {
        if (dir == null || !dir.exists()) {
            return;
        }
        File[] children = dir.listFiles();
        if (children != null) {
            for (int i = 0; i < children.length; i++) {
                if (children[i].isDirectory()) {
                    deleteDirRecursive(children[i]);
                } else {
                    children[i].delete();
                }
            }
        }
        dir.delete();
    }

    private static File makeFreshDir(String suffix) {
        File d = new File(testRootDir, suffix);
        deleteDirRecursive(d);
        d.mkdirs();
        return d;
    }

    private static void setupBaseWorld(File filesDir) throws Exception {
        TestHost host = alloc(TestHost.class);
        host.testFilesDir = filesDir;
        Host.instance = host;

        if (FixedPoint.sinlut == null) {
            FixedPoint.sinlut = new int[257];
            for (int i = 0; i <= 256; i++) {
                FixedPoint.sinlut[i] = (int) Math.round(Math.sin(i * 2.0 * Math.PI / 256.0) * 65536.0);
            }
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

        World world = alloc(World.class);
        world.vecObjectList = new Vector<Object>();
        GameLogic.world = world;

        ObjPlayer pl = alloc(ObjPlayer.class);
        pl.uid = 1;
        pl.fpPos = new int[] { TiledLevel.tileCentreToWorldX(260), 8 << 20 };
        pl.fpVel = new int[] { 0, 0 };
        pl.fpHealth = 100 << 16;
        pl.deleted = false;
        GameLogic.player = pl;

        // Initialize ScreenUpgrades & ShipBridge arrays for v9
        setField(ScreenUpgrades.class, null, "shipUnlocked", ShipBridge.buildShipUnlocked());
        setField(ScreenUpgrades.class, null, "weaponUnlocked", ShipBridge.buildWeaponUnlocked());
        setField(ScreenUpgrades.class, null, "shipUpgrades", ShipBridge.buildShipUpgrades());
        setField(ScreenUpgrades.class, null, "cShipCosts", ShipBridge.buildShipCosts());
        setField(ScreenUpgrades.class, null, "cWeaponCosts", ShipBridge.buildWeaponCosts());
        setField(ScreenUpgrades.class, null, "cPowerupCosts", ShipBridge.buildPowerupCosts());
        setField(ScreenUpgrades.class, null, "cUpgradeCosts", ShipBridge.buildUpgradeCosts());
        int[][] vMax = ShipBridge.buildMaxUpgrades();
        int[][] vMin = ShipBridge.buildMinUpgrades();
        for (int s = 0; s < ScreenUpgrades.cMaxUpgrades.length && s < vMax.length; s++) {
            for (int j = 0; j < 3; j++) {
                ScreenUpgrades.cMaxUpgrades[s][j] = vMax[s][j];
                ScreenUpgrades.cMinUpgrades[s][j] = vMin[s][j];
            }
        }
        ScreenUpgrades.ship = 0;
        int[][] mir = (int[][]) getField(ShipBridge.class, null, "shipUpgradesMirror");
        int[][] initUpg = ShipBridge.buildShipUpgrades();
        for (int s = 0; s < mir.length && s < initUpg.length; s++) {
            for (int j = 0; j < 3; j++) {
                mir[s][j] = initUpg[s][j];
            }
        }
        setField(ShipBridge.class, null, "reactorCoreMirror", 0);
        try {
            setField(ShipBridge.class, null, "moreCrystalsMirror", 0);
        } catch (Throwable ignored) {
        }

        FrontEnd.totalCrystals = 0;
        PlatformBridge.setActiveSaveSlot(0);
        CommsDialogUI.clearAll();

        // Reset CampaignManager & RebornOps cleanly
        setCampaign(CampaignManager.CH_1_BROKEN_SIGNAL, CampaignManager.STAGE_1A, 0, 0);
        RebornOps.resetOpsDataToEmpty();
    }

    private static void setCampaign(int chapter, int stageIdx, int sideQuestMask, int bossesDefeatedMask) throws Exception {
        setField(CampaignManager.class, null, "chapter", chapter);
        setField(CampaignManager.class, null, "stageIndex", stageIdx);
        setField(CampaignManager.class, null, "stageProgress", 0);
        setField(CampaignManager.class, null, "sideQuestMask", sideQuestMask);
        setField(CampaignManager.class, null, "bossesDefeatedMask", bossesDefeatedMask);
        setField(CampaignManager.class, null, "loadedOnce", true);
        setField(CampaignManager.class, null, "migrationApplied", true);
    }

    private static void setShipAndMagPips(int shipIdx, int magPipsBought) throws Exception {
        ScreenUpgrades.ship = shipIdx;
        boolean[] owned = (boolean[]) getField(ScreenUpgrades.class, null, "shipUnlocked");
        for (int s = 0; s < owned.length; s++) {
            owned[s] = (s <= shipIdx);
        }
        int[][] minU = ShipBridge.buildMinUpgrades();
        int[][] upg = (int[][]) getField(ScreenUpgrades.class, null, "shipUpgrades");
        int[][] mir = (int[][]) getField(ShipBridge.class, null, "shipUpgradesMirror");
        for (int s = 0; s < upg.length && s < minU.length; s++) {
            for (int j = 0; j < 3; j++) {
                upg[s][j] = minU[s][j];
                mir[s][j] = minU[s][j];
            }
        }
        upg[shipIdx][2] = minU[shipIdx][2] + magPipsBought;
        mir[shipIdx][2] = minU[shipIdx][2] + magPipsBought;
        ShipBridge.syncUpgradesMirrorForActiveShip();
    }

    private static void tickFrames(int tx, int ty, int totalMs, int stepMs) {
        int rem = totalMs;
        while (rem > 0) {
            int dt = rem > stepMs ? stepMs : rem;
            RebornOps.processFrame(tx, ty, dt);
            rem -= dt;
        }
    }

    private static void assertRadarFormat(String label, String line) {
        if (line == null) {
            return;
        }
        check(label + " radar len<=42 (" + line.length() + "): " + line, line.length() <= 42);
        boolean ok = true;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '[' || c == ']' || c == '!' || UNIVERSAL_ASCII.indexOf(c) < 0) {
                ok = false;
                break;
            }
        }
        check(label + " radar ASCII & no []!: " + line, ok);
    }

    // =========================================================================
    // SUITE 1: ALL 12 SIDE OPS (COMPLETION + SOFT-RESETS + CLEAN BONUSES)
    // =========================================================================

    private static void testAll12OpsCompletionSoftResetAndCleanBonuses() throws Exception {
        System.out.println("\n=== SUITE 1: ALL 12 SIDE OPS + SOFT-RESETS + CLEAN BONUSES ===");
        setupBaseWorld(makeFreshDir("suite1_ops"));

        // --- OP_1_1 TRACTOR RESCUE (Delivery + anti-ambient + bounce-safe + Clean +250) ---
        setCampaign(CampaignManager.CH_1_BROKEN_SIGNAL, CampaignManager.STAGE_1A, 0, 0);
        RebornOps.onNewGame();
        tickFrames(231, 10, 100, 50); // Discover OP_1_1
        assertRadarFormat("OP_1_1", RebornOps.getRadarOpLine());

        // Ambient ungrabbed tractor sitting at tx=231 MUST NOT auto-complete OP_1_1!
        StubObj ambientTractor = new StubObj(1100, 3, 2, 17, 231, 12);
        ambientTractor.atRest = true;
        GameLogic.world.vecObjectList.addElement(ambientTractor);
        tickFrames(231, 10, 200, 50);
        check("OP_1_1 ignores ambient ungrabbed tractor", !RebornOps.isOpCompleted(RebornOps.OP_1_1));

        // Player grabs tractor, releases fast (>= 12 m/s, !atRest) -> must NOT complete mid-flight
        StubObj hauledTractor = new StubObj(1101, 3, 2, 17, 231, 12);
        hauledTractor.grabbed = true;
        RebornOps.onClawGrab(hauledTractor);
        hauledTractor.grabbed = false;
        hauledTractor.atRest = false;
        hauledTractor.fpVel[0] = 14 << 16; // 14 m/s fast throw -> not gentle drop
        RebornOps.onClawRelease(hauledTractor, 14 << 16);
        tickFrames(231, 10, 100, 50);
        check("OP_1_1 rejects fast-moving throw (>=10 m/s)", !RebornOps.isOpCompleted(RebornOps.OP_1_1));

        // Now slows down to 4 m/s (bounce-safe < 10 m/s, !atRest) -> completes with Clean +250!
        FrontEnd.totalCrystals = 0;
        hauledTractor.fpVel[0] = 4 << 16;
        tickFrames(231, 10, 100, 50);
        check("OP_1_1 completes on gentle bounce-safe drop", RebornOps.isOpCompleted(RebornOps.OP_1_1));
        checkEq("OP_1_1 base + Clean CR (+700 +250)", 950, FrontEnd.totalCrystals);
        checkEq("OP_1_1 awards Mustax BP 1/3", 1, RebornOps.getBlueprintFragments(1));

        // Sub-check: OP_1_1 Clean bonus skipped when player took > 25 HP damage (Op STILL completes!)
        setupBaseWorld(makeFreshDir("suite1_op11_dirty"));
        setCampaign(CampaignManager.CH_1_BROKEN_SIGNAL, CampaignManager.STAGE_1A, 0, 0);
        RebornOps.onNewGame();
        tickFrames(231, 10, 100, 50);
        RebornOps.onPlayerDamageTaken(30); // > 25 HP
        StubObj dirtyCar = new StubObj(1102, 8, 2, 0, 231, 12);
        RebornOps.onClawGrab(dirtyCar);
        dirtyCar.atRest = true;
        RebornOps.onClawRelease(dirtyCar, 0);
        FrontEnd.totalCrystals = 0;
        tickFrames(231, 10, 100, 50);
        check("OP_1_1 dirty run still completes", RebornOps.isOpCompleted(RebornOps.OP_1_1));
        checkEq("OP_1_1 dirty skips Clean bonus (+700 only)", 700, FrontEnd.totalCrystals);

        // --- OP_1_2 SIPHON SABOTAGE (Precision Throw >= 12 m/s into tx 14..32) ---
        tickFrames(25, 10, 100, 50);
        assertRadarFormat("OP_1_2", RebornOps.getRadarOpLine());
        StubObj slowTanker = new StubObj(1201, 3, 2, 18, 22, 12);
        RebornOps.onClawRelease(slowTanker, 8 << 16); // 8 m/s < 12 m/s
        tickFrames(22, 10, 100, 50);
        check("OP_1_2 rejects slow throw (< 12 m/s)", !RebornOps.isOpCompleted(RebornOps.OP_1_2));

        StubObj fastTanker = new StubObj(1202, 3, 2, 18, 22, 12);
        FrontEnd.totalCrystals = 0;
        RebornOps.onClawRelease(fastTanker, 14 << 16); // 14 m/s >= 12 m/s
        check("OP_1_2 completes on fast throw into Power Plant", RebornOps.isOpCompleted(RebornOps.OP_1_2));
        checkEq("OP_1_2 grants +900 CR", 900, FrontEnd.totalCrystals);
        checkEq("OP_1_2 awards Mustax BP 2/3", 2, RebornOps.getBlueprintFragments(1));

        // --- OP_2_1 CANYON RUNNER (3-Gate Timed Blitz + Timeout Soft-Reset + Clean Flak Gate) ---
        setCampaign(CampaignManager.CH_2_IRON_CANYON, CampaignManager.STAGE_2A, 0, 0);
        tickFrames(468, 9, 50, 50); // Enter Gate A -> 42s timer live
        assertRadarFormat("OP_2_1 Gate B", RebornOps.getRadarOpLine());
        checkEq("OP_2_1 Gate B beacon at 542", 542, RebornOps.getBeaconTileX(0));
        // Expire 42s timer -> soft-reset cleanly back to Gate A!
        tickFrames(490, 9, 43000, 100);
        check("OP_2_1 timeout does NOT complete Op", !RebornOps.isOpCompleted(RebornOps.OP_2_1));
        checkEq("OP_2_1 timeout soft-resets beacon to Gate A (468)", 468, RebornOps.getBeaconTileX(0));

        // Retry Blitz cleanly: Gate A (468) -> 20s -> Gate B (542, +38s = 60s) -> 35s -> Finish (616)
        tickFrames(468, 9, 50, 50);
        tickFrames(500, 9, 20000, 100);
        tickFrames(542, 8, 50, 50);
        assertRadarFormat("OP_2_1 Gate C", RebornOps.getRadarOpLine());
        checkEq("OP_2_1 Finish beacon at 616", 616, RebornOps.getBeaconTileX(0));
        tickFrames(580, 8, 35000, 100); // Still 25s left thanks to +38s checkpoint!
        FrontEnd.totalCrystals = 0;
        tickFrames(616, 8, 50, 50);
        check("OP_2_1 completes after timeout soft-reset retry", RebornOps.isOpCompleted(RebornOps.OP_2_1));
        checkEq("OP_2_1 base + Clean CR (+1400 +350)", 1750, FrontEnd.totalCrystals);
        checkEq("OP_2_1 awards Hornet BP 1/3", 1, RebornOps.getBlueprintFragments(2));

        // Sub-check: OP_2_1 Flak hit skips Clean bonus cleanly
        setupBaseWorld(makeFreshDir("suite1_op21_flak"));
        setCampaign(CampaignManager.CH_2_IRON_CANYON, CampaignManager.STAGE_2A, 0, 0);
        tickFrames(468, 9, 50, 50);
        RebornOps.onHighAltFlakHit();
        tickFrames(542, 8, 50, 50);
        FrontEnd.totalCrystals = 0;
        tickFrames(616, 8, 50, 50);
        check("OP_2_1 with Flak hit still completes", RebornOps.isOpCompleted(RebornOps.OP_2_1));
        checkEq("OP_2_1 with Flak skips Clean (+1400 only)", 1400, FrontEnd.totalCrystals);

        // --- OP_2_2 ACE GUNSHIP RED-1 (HVT Promotion 3x both fields + 45s Escape Soft-Reset) ---
        GameLogic.world.vecObjectList.removeAllElements();
        StubHeli red1First = new StubHeli(2201, 550, 8);
        GameLogic.world.vecObjectList.addElement(red1First);
        tickFrames(540, 8, 50, 50);
        check("OP_2_2 promotes ObjHelicopter to RED-1", RebornOps.hasActiveHvt());
        checkEq("OP_2_2 boosts numHitsToDestroy 3x (30)", 30, red1First.numHitsToDestroy);
        checkEq("OP_2_2 boosts numHitsToChangeState 3x (30)", 30, red1First.numHitsToChangeState);
        check("OP_2_2 HVT label is HVT RED-1", "HVT RED-1".equals(RebornOps.getHvtLabel()));
        assertRadarFormat("OP_2_2", RebornOps.getRadarOpLine());

        // V9-GP-01: Pause -> Continue 3x in a row MUST keep RED-1 idempotent at 30 hits (NEVER 90/270)!
        red1First.numDamageHits = 12;
        for (int c = 0; c < 3; c++) {
            RebornOps.saveRunState();
            RebornOps.loadRunState();
            tickFrames(540, 8, 50, 50);
            check("V9-GP-01 RED-1 active after Continue #" + (c + 1), RebornOps.hasActiveHvt());
            checkEq("V9-GP-01 RED-1 numHitsToDestroy stays 30 on Continue #" + (c + 1), 30, red1First.numHitsToDestroy);
            checkEq("V9-GP-01 RED-1 numHitsToChangeState stays 30 on Continue #" + (c + 1), 30, red1First.numHitsToChangeState);
            checkEq("V9-GP-01 RED-1 HP pct stays 60% (18/30) on Continue #" + (c + 1), 60, RebornOps.getHvtHpPct());
        }

        // Escape outside Canyon (tx=200) for 46s -> HVT soft-resets cleanly, AND escaped UID survives Continue!
        tickFrames(200, 8, 46000, 100);
        check("OP_2_2 HVT soft-resets after 45s escape", !RebornOps.hasActiveHvt());
        check("OP_2_2 still incomplete after escape", !RebornOps.isOpCompleted(RebornOps.OP_2_2));
        RebornOps.saveRunState();
        RebornOps.loadRunState();
        tickFrames(540, 8, 50, 50);
        check("V9-GP-01 escaped RED-1 UID stays ignored after Pause -> Continue", !RebornOps.hasActiveHvt());

        // Return with a new live chopper -> promotes & kills cleanly
        StubHeli red1Retry = new StubHeli(2202, 560, 8);
        GameLogic.world.vecObjectList.addElement(red1Retry);
        tickFrames(555, 8, 50, 50);
        check("OP_2_2 re-promotes fresh RED-1 after soft-reset", RebornOps.hasActiveHvt());
        FrontEnd.totalCrystals = 0;
        RebornOps.onWorldAction(3, 8, 27, 0, 560, 8, 2202);
        check("OP_2_2 completes on RED-1 kill", RebornOps.isOpCompleted(RebornOps.OP_2_2));
        check("OP_2_2 clears HVT state on kill", !RebornOps.hasActiveHvt());
        checkEq("OP_2_2 grants +1700 CR", 1700, FrontEnd.totalCrystals);
        checkEq("OP_2_2 awards Hornet BP 2/3", 2, RebornOps.getBlueprintFragments(2));

        // --- OP_3_1 NEON INFORMANT (2-Step Abduction Rescue-Escort + Death Soft-Reset) ---
        setCampaign(CampaignManager.CH_3_BLIND_SKY, CampaignManager.STAGE_3A, 0, 0);
        RebornOps.onWorldAction(1, 3, 1, 0, 768, 12, 3101); // Step 1: Abduct Boom Town VIP
        tickFrames(760, 10, 50, 50);
        assertRadarFormat("OP_3_1 Exfil", RebornOps.getRadarOpLine());
        checkEq("OP_3_1 Exfil beacon moves to TX 695", 695, RebornOps.getBeaconTileX(0));

        // Die mid-escort -> clean soft-reset back to Step 1!
        RebornOps.onGameOver();
        tickFrames(760, 10, 50, 50);
        check("OP_3_1 death soft-resets VIP cleanly", !RebornOps.isOpCompleted(RebornOps.OP_3_1));
        checkEq("OP_3_1 beacon resets to VIP TX 768 after death", 768, RebornOps.getBeaconTileX(0));

        // Re-abduct & hold 1.5s at Exfil (695, 10)
        RebornOps.onWorldAction(1, 3, 13, 0, 770, 12, 3102);
        FrontEnd.totalCrystals = 0;
        tickFrames(695, 10, 1600, 100);
        check("OP_3_1 completes on 1.5s Exfil dwell", RebornOps.isOpCompleted(RebornOps.OP_3_1));
        checkEq("OP_3_1 grants +2200 CR", 2200, FrontEnd.totalCrystals);
        checkEq("OP_3_1 awards Talonator BP 1/3", 1, RebornOps.getBlueprintFragments(3));

        // --- OP_3_2 51.9 FM RELAY HOLD (35s cumulative + leave pause + +4s kill accel) ---
        tickFrames(800, 9, 15000, 100); // 15s inside ring
        assertRadarFormat("OP_3_2 Hold", RebornOps.getRadarOpLine());
        check("OP_3_2 not done at 15s", !RebornOps.isOpCompleted(RebornOps.OP_3_2));
        tickFrames(650, 9, 5000, 100); // Leave ring -> pauses, NEVER wipes!
        // 2 military/air kills in Boom Town (+8s -> 23s total)
        RebornOps.onWorldAction(3, 8, 27, 0, 810, 8, 3201);
        RebornOps.onWorldAction(3, 2, 14, 0, 795, 12, 3202);
        check("OP_3_2 at 23s after +8s kill accel", !RebornOps.isOpCompleted(RebornOps.OP_3_2));
        FrontEnd.totalCrystals = 0;
        tickFrames(800, 9, 12100, 100); // Remaining 12s -> 35s complete!
        check("OP_3_2 completes at 35s cumulative + kill accel", RebornOps.isOpCompleted(RebornOps.OP_3_2));
        checkEq("OP_3_2 grants +2600 CR", 2600, FrontEnd.totalCrystals);
        checkEq("OP_3_2 awards Talonator BP 2/3", 2, RebornOps.getBlueprintFragments(3));

        // --- OP_4_1 IRON CONSPIRACY (2-Step Chain: HVT IRON-0 + Escape Reset + Persistence + 2 Tanks) ---
        setCampaign(CampaignManager.CH_4_PROTOCOL_ECLIPSE, CampaignManager.STAGE_4A, 0, 0);
        GameLogic.world.vecObjectList.removeAllElements();
        StubObj iron0First = new StubObj(4101, 14, 2, 0, 950, 12);
        GameLogic.world.vecObjectList.addElement(iron0First);
        tickFrames(940, 10, 50, 50);
        check("OP_4_1 promotes tank to IRON-0", RebornOps.hasActiveHvt());
        checkEq("OP_4_1 IRON-0 numHitsToDestroy boosted 2.5x (15)", 15, iron0First.numHitsToDestroy);
        checkEq("OP_4_1 IRON-0 numHitsToChangeState boosted 2.5x (15)", 15, iron0First.numHitsToChangeState);
        check("OP_4_1 HVT label is HVT IRON-0", "HVT IRON-0".equals(RebornOps.getHvtLabel()));

        // V9-GP-01: Pause -> Continue 3x MUST keep IRON-0 idempotent at 15 hits (NEVER 37/92)!
        iron0First.numDamageHits = 5;
        for (int c = 0; c < 3; c++) {
            RebornOps.saveRunState();
            RebornOps.loadRunState();
            tickFrames(940, 10, 50, 50);
            check("V9-GP-01 IRON-0 active after Continue #" + (c + 1), RebornOps.hasActiveHvt());
            checkEq("V9-GP-01 IRON-0 numHitsToDestroy stays 15 on Continue #" + (c + 1), 15, iron0First.numHitsToDestroy);
            checkEq("V9-GP-01 IRON-0 numHitsToChangeState stays 15 on Continue #" + (c + 1), 15, iron0First.numHitsToChangeState);
        }

        // Escape Area 51 for 46s -> soft-reset cleanly
        tickFrames(400, 10, 46000, 100);
        check("OP_4_1 IRON-0 soft-resets after 45s escape", !RebornOps.hasActiveHvt());

        // Fresh IRON-0 at tx=990 -> destroy via reachedKill + duplicate onWorldAction same UID -> MUST NOT count as Step 2 tank!
        StubObj iron0Retry = new StubObj(4102, 14, 2, 0, 990, 12);
        GameLogic.world.vecObjectList.addElement(iron0Retry);
        tickFrames(980, 10, 50, 50);
        check("OP_4_1 re-promotes IRON-0", RebornOps.hasActiveHvt());
        iron0Retry.numDamageHits = iron0Retry.numHitsToDestroy;
        tickFrames(980, 10, 50, 50); // Triggers onActiveHvtKilled via reachedKill
        RebornOps.onWorldAction(3, 2, 14, 0, 990, 12, 4102); // Same frame destroy callback for IRON-0!
        check("OP_4_1 IRON-0 kill clears HVT & banks Step 1", !RebornOps.hasActiveHvt() && !RebornOps.isOpCompleted(RebornOps.OP_4_1));
        assertRadarFormat("OP_4_1 Step 2", RebornOps.getRadarOpLine());
        check("OP_4_1 IRON-0 did NOT double-count as 1/2 Step 2 tank (got: " + RebornOps.getRadarOpLine() + " prog=" + RebornOps.getOpProgress(RebornOps.OP_4_1) + ")",
            RebornOps.getRadarOpLine().indexOf("0/2") >= 0 && RebornOps.getOpProgress(RebornOps.OP_4_1) == 0);

        // Save & reload slot -> Step 1 must persist!
        RebornOps.reloadForActiveSlot();
        tickFrames(1020, 10, 50, 50);
        check("OP_4_1 Step 1 persists across reload", RebornOps.getRadarOpLine().indexOf("0/2") >= 0);

        // Destroy 2 A51 tanks -> completes OP_4_1!
        RebornOps.onWorldAction(3, 2, 14, 0, 1020, 12, 4110);
        check("OP_4_1 at 1/2 A51 tanks", !RebornOps.isOpCompleted(RebornOps.OP_4_1));
        FrontEnd.totalCrystals = 0;
        RebornOps.onWorldAction(3, 2, 14, 0, 1040, 12, 4111);
        check("OP_4_1 completes on 2nd A51 tank", RebornOps.isOpCompleted(RebornOps.OP_4_1));
        checkEq("OP_4_1 grants +3400 CR", 3400, FrontEnd.totalCrystals);
        checkEq("OP_4_1 awards XenoClaw BP 1/3", 1, RebornOps.getBlueprintFragments(4));

        // --- OP_4_2 ORBITAL ARRAY SMASH (Precision Throw x2 UID-deduped into 1098..1126) ---
        tickFrames(1110, 10, 50, 50);
        assertRadarFormat("OP_4_2", RebornOps.getRadarOpLine());
        StubObj slowArr = new StubObj(4200, 14, 2, 0, 1112, 12);
        RebornOps.onClawRelease(slowArr, 9 << 16); // < 12 m/s rejected
        check("OP_4_2 rejects slow throw (< 12 m/s)", !RebornOps.isOpCompleted(RebornOps.OP_4_2));

        StubObj fastArr1 = new StubObj(4201, 14, 2, 0, 1112, 12);
        RebornOps.onClawRelease(fastArr1, 15 << 16); // 1/2
        RebornOps.onClawRelease(fastArr1, 15 << 16); // Same UID deduped!
        check("OP_4_2 UID-dedups same vehicle", !RebornOps.isOpCompleted(RebornOps.OP_4_2));

        StubObj fastArr2 = new StubObj(4202, 3, 2, 18, 1120, 12);
        FrontEnd.totalCrystals = 0;
        RebornOps.onClawRelease(fastArr2, 14 << 16); // 2/2 -> Complete!
        check("OP_4_2 completes on 2nd distinct fast throw", RebornOps.isOpCompleted(RebornOps.OP_4_2));
        checkEq("OP_4_2 grants +3800 CR", 3800, FrontEnd.totalCrystals);
        checkEq("OP_4_2 awards XenoClaw BP 2/3", 2, RebornOps.getBlueprintFragments(4));

        // --- OP_5_1 VAULT EXTRACTION (Underground VIP Abduction + Death Soft-Reset + Sky Exfil) ---
        setCampaign(CampaignManager.CH_5_THE_DEEP_VAULT, CampaignManager.STAGE_5A, 0, 0);
        RebornOps.onWorldAction(1, 3, 23, 0, 1085, 32, 5101); // Abduct Vault Scientist
        tickFrames(1060, 28, 50, 50);
        assertRadarFormat("OP_5_1 Exfil", RebornOps.getRadarOpLine());
        checkEq("OP_5_1 Sky Exfil beacon at TX 1000", 1000, RebornOps.getBeaconTileX(0));
        RebornOps.onGameOver(); // Death resets cleanly to Step 1
        tickFrames(1060, 28, 50, 50);
        check("OP_5_1 death soft-resets cleanly", !RebornOps.isOpCompleted(RebornOps.OP_5_1));
        checkEq("OP_5_1 beacon resets to Vault VIP 1085", 1085, RebornOps.getBeaconTileX(0));

        RebornOps.onWorldAction(1, 3, 17, 0, 1080, 30, 5102);
        FrontEnd.totalCrystals = 0;
        tickFrames(1000, 9, 1600, 100);
        check("OP_5_1 completes on Sky Exfil dwell", RebornOps.isOpCompleted(RebornOps.OP_5_1));
        checkEq("OP_5_1 grants +4500 CR", 4500, FrontEnd.totalCrystals);
        checkEq("OP_5_1 awards Solaris-0 BP 1/3", 1, RebornOps.getBlueprintFragments(5));

        // --- OP_5_2 CORE OVERLOAD (3-Step Chain: 2 Vessels UID-dedup -> 20s Hold -> 4 Kempy -> RELIC_4) ---
        StubObj vessel1 = new StubObj(5201, 3, 2, 35, 1032, 26);
        RebornOps.onClawRelease(vessel1, 14 << 16); // Vessel 1 hurled -> 1/2
        RebornOps.onWorldAction(3, 2, 3, 35, 1032, 26, 5201); // Same vessel explodes -> UID-deduped!
        tickFrames(1046, 25, 50, 50);
        assertRadarFormat("OP_5_2 Step 1", RebornOps.getRadarOpLine());
        check("OP_5_2 Vessel 1 hurl+explode stays 1/2", RebornOps.getRadarOpLine().indexOf("1/2") >= 0);

        RebornOps.onWorldAction(3, 2, 3, 35, 1040, 26, 5202); // Vessel 2 -> Step 1 banked!
        tickFrames(1046, 25, 10000, 100); // 10s hold
        assertRadarFormat("OP_5_2 Step 2", RebornOps.getRadarOpLine());
        tickFrames(1000, 25, 2000, 100); // Leave ring briefly -> pauses!
        tickFrames(1046, 25, 10100, 100); // Finish 20s -> Step 2 banked!
        assertRadarFormat("OP_5_2 Step 3", RebornOps.getRadarOpLine());

        RebornOps.onWorldAction(3, 3, 22, 0, 1060, 28, 5211);
        RebornOps.onWorldAction(3, 3, 22, 0, 1065, 28, 5212);
        RebornOps.onWorldAction(3, 3, 22, 0, 1070, 28, 5213);
        check("OP_5_2 at 3/4 Kempy", !RebornOps.isOpCompleted(RebornOps.OP_5_2));
        FrontEnd.totalCrystals = 0;
        RebornOps.onWorldAction(3, 3, 22, 0, 1075, 28, 5214);
        check("OP_5_2 completes on 4th Kempy", RebornOps.isOpCompleted(RebornOps.OP_5_2));
        checkEq("OP_5_2 grants +4800 CR", 4800, FrontEnd.totalCrystals);
        check("OP_5_2 grants RELIC_4 Titanium Hull (+12 HP)", RebornOps.getRelicBonusMaxHp() == 12);

        // --- OP_6_1 HEAVY SALVAGE DROP (Delivery at 1060 + Clean +450) ---
        setCampaign(CampaignManager.CH_6_ECLIPSE_REBORN, CampaignManager.STAGE_6A, 0, 0);
        tickFrames(1060, 10, 50, 50);
        assertRadarFormat("OP_6_1", RebornOps.getRadarOpLine());
        StubObj heavyTank = new StubObj(6101, 14, 2, 0, 1060, 12);
        RebornOps.onClawGrab(heavyTank);
        heavyTank.atRest = true;
        RebornOps.onClawRelease(heavyTank, 0);
        FrontEnd.totalCrystals = 0;
        tickFrames(1060, 10, 100, 50);
        check("OP_6_1 completes on heavy tank drop at 1060", RebornOps.isOpCompleted(RebornOps.OP_6_1));
        checkEq("OP_6_1 base + Clean CR (+5200 +450)", 5650, FrontEnd.totalCrystals);
        checkEq("OP_6_1 awards Solaris-0 BP 2/3", 2, RebornOps.getBlueprintFragments(5));

        // --- OP_6_2 AERIAL ACE HUNT (Path A: 3 Jets Clean +450 + RELIC_5) ---
        tickFrames(960, 8, 50, 50);
        assertRadarFormat("OP_6_2", RebornOps.getRadarOpLine());
        RebornOps.onWorldAction(3, 9, 31, 0, 900, 7, 6201);
        RebornOps.onWorldAction(3, 9, 31, 0, 950, 7, 6202);
        check("OP_6_2 at 2/3 Jets", !RebornOps.isOpCompleted(RebornOps.OP_6_2));
        FrontEnd.totalCrystals = 0;
        RebornOps.onWorldAction(3, 9, 31, 0, 1010, 7, 6203);
        check("OP_6_2 completes on 3rd Fighter Jet", RebornOps.isOpCompleted(RebornOps.OP_6_2));
        checkEq("OP_6_2 base + Clean CR (+5800 +450)", 6250, FrontEnd.totalCrystals);
        checkEq("OP_6_2 grants RELIC_5 Slipstream Gyro (+5% speed)", 5, RebornOps.getRelicSpeedBonusPct());

        // Path B: 5 Air kills (choppers) with Flak hit -> completes without Clean bonus (after OP_6_1 unlocked or CH_COMPLETE_MASTERY)
        setupBaseWorld(makeFreshDir("suite1_op62_air5"));
        setCampaign(CampaignManager.CH_6_ECLIPSE_REBORN, CampaignManager.STAGE_6A, 0, 0);
        // Verify sequential chapter unlock: OP_6_2 stays locked in Ch.6 until OP_6_1 is cleared!
        check("OP_6_2 sequentially locked in Ch.6 before OP_6_1", !RebornOps.isOpUnlocked(RebornOps.OP_6_2));
        // Complete OP_6_1 first to unlock OP_6_2 in Ch.6
        StubObj unlockTank = new StubObj(6240, 14, 2, 0, 1060, 12);
        RebornOps.onClawGrab(unlockTank);
        unlockTank.atRest = true;
        RebornOps.onClawRelease(unlockTank, 0);
        tickFrames(1060, 10, 100, 50);
        check("OP_6_2 unlocks immediately after OP_6_1", RebornOps.isOpUnlocked(RebornOps.OP_6_2));
        tickFrames(960, 8, 50, 50);
        RebornOps.onHighAltFlakHit();
        for (int k = 0; k < 4; k++) {
            RebornOps.onWorldAction(3, 8, 27, 0, 800 + k * 20, 8, 6250 + k);
        }
        check("OP_6_2 at 4/5 Air", !RebornOps.isOpCompleted(RebornOps.OP_6_2));
        FrontEnd.totalCrystals = 0;
        RebornOps.onWorldAction(3, 8, 27, 0, 920, 8, 6254);
        check("OP_6_2 completes on 5th Air kill", RebornOps.isOpCompleted(RebornOps.OP_6_2));
        checkEq("OP_6_2 dirty Flak skips Clean (+5800 only)", 5800, FrontEnd.totalCrystals);
    }

    // =========================================================================
    // SUITE 2: ALL 4 ABILITY-GATED UNDERGROUND SECRETS (ZERO DWELL BYPASS!)
    // =========================================================================

    private static void testAll4AbilityGatedSecretsZeroDwellBypass() throws Exception {
        System.out.println("\n=== SUITE 2: ALL 4 UNDERGROUND SECRETS (ZERO DWELL BYPASS) ===");
        setupBaseWorld(makeFreshDir("suite2_secrets"));
        setCampaign(CampaignManager.CH_1_BROKEN_SIGNAL, CampaignManager.STAGE_1A, 0, 0);
        setShipAndMagPips(0, 0); // Scout Mag Lv.0 -> Lift Tier 1

        // --- SEC_1: 51.9 FM Crystal Vault (Shack Wrecked + Module/Fast-Throw inside vault) ---
        tickFrames(229, 24, 15000, 100); // 15s dwell in vault
        check("SEC_1 discovered on entry", RebornOps.isSecretDiscovered(RebornOps.SEC_1_DALE_VAULT));
        check("SEC_1 NEVER clears on dwell alone", !RebornOps.isSecretCleared(RebornOps.SEC_1_DALE_VAULT));
        RebornOps.onModuleImpact(TiledLevel.tileCentreToWorldX(229), 24 << 20, 6 << 20, 0);
        check("SEC_1 rejects module BEFORE Radio Shack wrecked", !RebornOps.isSecretCleared(RebornOps.SEC_1_DALE_VAULT));

        // Wreck Dale's Shack (SIDE_BIT_SHACK_WRECKED = 1 << 0)
        setCampaign(CampaignManager.CH_1_BROKEN_SIGNAL, CampaignManager.STAGE_1A, 1, 0);
        // Surface EMP at ty=13 MUST NOT clear underground vault!
        RebornOps.onModuleImpact(TiledLevel.tileCentreToWorldX(229), 13 << 20, 6 << 20, 0);
        check("SEC_1 rejects surface module blast at ty=13", !RebornOps.isSecretCleared(RebornOps.SEC_1_DALE_VAULT));

        FrontEnd.totalCrystals = 0;
        RebornOps.onModuleImpact(TiledLevel.tileCentreToWorldX(229), 24 << 20, 4 << 20, 0);
        check("SEC_1 clears on underground module blast after Shack wrecked",
            RebornOps.isSecretCleared(RebornOps.SEC_1_DALE_VAULT));
        checkEq("SEC_1 grants +600 CR", 600, FrontEnd.totalCrystals);
        checkEq("SEC_1 awards Mustax BP frag", 1, RebornOps.getBlueprintFragments(1));

        // Sub-check: SEC_1 Path B (fast throw kill on Vault Spy cls 22)
        setupBaseWorld(makeFreshDir("suite2_sec1_spy"));
        setCampaign(CampaignManager.CH_1_BROKEN_SIGNAL, CampaignManager.STAGE_1A, 1, 0);
        StubObj thrownRock = new StubObj(7101, 3, 2, 0, 220, 22);
        RebornOps.onClawRelease(thrownRock, 15 << 16);
        RebornOps.onWorldAction(3, 3, 22, 0, 220, 22, 7102);
        check("SEC_1 Path B clears on fast throw kill of Vault Spy",
            RebornOps.isSecretCleared(RebornOps.SEC_1_DALE_VAULT));

        // --- SEC_2: Pastures Deep Cavern (Lift Tier >= 2 SuperBoulder) ---
        setupBaseWorld(makeFreshDir("suite2_sec234"));
        setCampaign(CampaignManager.CH_2_IRON_CANYON, CampaignManager.STAGE_2A, 0, 0);
        setShipAndMagPips(0, 0); // Lift Tier 1
        tickFrames(301, 22, 15000, 100);
        check("SEC_2 discovered on dwell", RebornOps.isSecretDiscovered(RebornOps.SEC_2_PASTURES_CAVE));
        check("SEC_2 NEVER clears on dwell", !RebornOps.isSecretCleared(RebornOps.SEC_2_PASTURES_CAVE));
        StubObj superBoulder = new StubObj(7201, 3, 2, 34, 301, 22);
        RebornOps.onClawGrab(superBoulder);
        RebornOps.onModuleImpact(TiledLevel.tileCentreToWorldX(301), 22 << 20, 4 << 20, 0);
        RebornOps.onWorldAction(3, 2, 3, 34, 301, 22, 7201);
        check("SEC_2 rejects Lift Tier 1 grab/module/smash", !RebornOps.isSecretCleared(RebornOps.SEC_2_PASTURES_CAVE));

        // Upgrade to Lift Tier 2 (Mustax stock) -> lifting SuperBoulder clears SEC_2!
        setShipAndMagPips(1, 0); // Mustax -> Lift Tier 2
        FrontEnd.totalCrystals = 0;
        RebornOps.onClawGrab(superBoulder);
        check("SEC_2 clears on Lift Tier 2 SuperBoulder lift", RebornOps.isSecretCleared(RebornOps.SEC_2_PASTURES_CAVE));
        checkEq("SEC_2 grants +1400 CR", 1400, FrontEnd.totalCrystals);
        checkEq("SEC_2 awards Hornet BP frag", 1, RebornOps.getBlueprintFragments(2));
        checkEq("SEC_2 awards RELIC_0 Kinetic Clamp (+6% throw)", 6, RebornOps.getRelicThrowDamageBonusPct());

        // --- SEC_3: Meridian Substation Zero (Lift Tier >= 3 + Module/Heavy Throw at 16,23) ---
        tickFrames(16, 23, 15000, 100);
        check("SEC_3 discovered on dwell", RebornOps.isSecretDiscovered(RebornOps.SEC_3_SUBSTATION));
        check("SEC_3 NEVER clears on dwell", !RebornOps.isSecretCleared(RebornOps.SEC_3_SUBSTATION));
        // Still Lift Tier 2 -> MUST REJECT module, fast throw, AND basement guard kills + panel hover!
        RebornOps.onModuleImpact(TiledLevel.tileCentreToWorldX(16), 23 << 20, 4 << 20, 1);
        StubObj subThrow = new StubObj(7301, 3, 2, 0, 16, 23);
        RebornOps.onClawRelease(subThrow, 16 << 16);
        RebornOps.onWorldAction(3, 3, 12, 0, 16, 22, 7310);
        RebornOps.onWorldAction(1, 3, 23, 0, 18, 22, 7311);
        tickFrames(16, 23, 4500, 100); // Expire 4s thrown-object flight monitor before upgrading ship to Tier 3!
        check("SEC_3 rejects Lift Tier 2 module, fast throw, & basement sweep", !RebornOps.isSecretCleared(RebornOps.SEC_3_SUBSTATION));

        // Upgrade to Lift Tier 3 (Hornet stock, 0 mag pips -> baseTier=3) -> passive dwell STILL rejected!
        setShipAndMagPips(2, 0); // Hornet stock -> Lift Tier 3
        checkEq("Hornet stock effective Lift Tier == 3", 3, ShipBridge.getEffectiveClawLiftTier());
        tickFrames(16, 23, 5000, 100);
        check("V9-GP-02B SEC_3 rejects Lift Tier 3 passive dwell without engaging",
            !RebornOps.isSecretCleared(RebornOps.SEC_3_SUBSTATION));
        // Module impact clears SEC_3 immediately!
        FrontEnd.totalCrystals = 0;
        RebornOps.onModuleImpact(TiledLevel.tileCentreToWorldX(16), 23 << 20, 4 << 20, 2);
        check("SEC_3 clears on Lift Tier 3 module at Substation Zero",
            RebornOps.isSecretCleared(RebornOps.SEC_3_SUBSTATION));
        checkEq("SEC_3 grants +2200 CR", 2200, FrontEnd.totalCrystals);
        checkEq("SEC_3 awards RELIC_1 Capacitor Cell (-6% CD)", 6, RebornOps.getRelicCooldownReductionPct());
        checkEq("SEC_3 awards RELIC_1 Capacitor Cell (+8% Boost)", 8, RebornOps.getRelicBoostDurationBonusPct());

        // V9-GP-02B Sub-test A: Stock Hornet (Lift Tier 3, NO Tactical Module!) clears SEC_3 by sweeping 2 basement guards!
        setupBaseWorld(makeFreshDir("suite2_sec3_guards"));
        setCampaign(CampaignManager.CH_3_BLIND_SKY, CampaignManager.STAGE_3A, 0, 0);
        setShipAndMagPips(2, 0); // Hornet stock (Lift Tier 3)
        RebornOps.onWorldAction(3, 3, 12, 0, 14, 22, 7321); // Cop #1
        check("V9-GP-02B SEC_3 at 1/2 basement guards", !RebornOps.isSecretCleared(RebornOps.SEC_3_SUBSTATION));
        FrontEnd.totalCrystals = 0;
        RebornOps.onWorldAction(1, 3, 23, 0, 18, 22, 7322); // Scientist #2 abducted
        check("V9-GP-02B SEC_3 clears on 2 basement guards/scientists w/ stock Hornet T3",
            RebornOps.isSecretCleared(RebornOps.SEC_3_SUBSTATION));
        checkEq("V9-GP-02B SEC_3 basement sweep grants +2200 CR", 2200, FrontEnd.totalCrystals);

        // V9-GP-02B Sub-test B: Stock Hornet T3 engages 1 guard + 1.2s Control Panel bay overload at (16, 23)
        setupBaseWorld(makeFreshDir("suite2_sec3_overload"));
        setCampaign(CampaignManager.CH_3_BLIND_SKY, CampaignManager.STAGE_3A, 0, 0);
        setShipAndMagPips(2, 0); // Hornet stock (Lift Tier 3)
        RebornOps.onWorldAction(1, 3, 22, 0, 16, 22, 7331); // 1 Kempy Commando -> sec3Engaged=true
        check("V9-GP-02B SEC_3 not cleared after 1 guard alone", !RebornOps.isSecretCleared(RebornOps.SEC_3_SUBSTATION));
        FrontEnd.totalCrystals = 0;
        tickFrames(16, 23, 1300, 100); // 1.2s engaged panel-bay overload!
        check("V9-GP-02B SEC_3 clears on engaged 1.2s Control Panel overload w/ T3",
            RebornOps.isSecretCleared(RebornOps.SEC_3_SUBSTATION));
        checkEq("V9-GP-02B SEC_3 panel overload grants +2200 CR", 2200, FrontEnd.totalCrystals);

        // Restore SEC_4 test state (Hornet stock = Lift Tier 3)
        setupBaseWorld(makeFreshDir("suite2_sec4"));
        setCampaign(CampaignManager.CH_4_PROTOCOL_ECLIPSE, CampaignManager.STAGE_4A, 0, 0);
        setShipAndMagPips(2, 0);

        // --- SEC_4: Iron Canyon Mega-Chasm (Lift Tier >= 4 + Heavy Throw/Module at 545..590, ty>=30) ---
        tickFrames(572, 35, 15000, 100);
        RebornOps.onStaticBlackRelicCollected(572, 35);
        check("SEC_4 discovered via dwell/BlackRelic", RebornOps.isSecretDiscovered(RebornOps.SEC_4_MEGA_CHASM));
        check("SEC_4 NEVER clears on dwell or BlackRelic pickup", !RebornOps.isSecretCleared(RebornOps.SEC_4_MEGA_CHASM));
        // Still Lift Tier 3 (Hornet stock) -> MUST REJECT both module & fast throw!
        RebornOps.onModuleImpact(TiledLevel.tileCentreToWorldX(572), 35 << 20, 4 << 20, 2);
        StubObj chasmThrow1 = new StubObj(7401, 3, 2, 0, 572, 35);
        RebornOps.onClawRelease(chasmThrow1, 16 << 16);
        check("SEC_4 rejects Lift Tier 3 module & fast throw", !RebornOps.isSecretCleared(RebornOps.SEC_4_MEGA_CHASM));

        // Upgrade to Lift Tier 4 (Talonator stock or Hornet + 2 mag pips) -> heavy throw clears SEC_4!
        setShipAndMagPips(3, 0); // Talonator stock -> Lift Tier 4
        checkEq("Talonator stock effective Lift Tier == 4", 4, ShipBridge.getEffectiveClawLiftTier());
        FrontEnd.totalCrystals = 0;
        StubObj chasmThrow2 = new StubObj(7402, 3, 2, 0, 572, 35);
        RebornOps.onClawRelease(chasmThrow2, 14 << 16);
        check("SEC_4 clears on Lift Tier 4 heavy throw in Mega-Chasm",
            RebornOps.isSecretCleared(RebornOps.SEC_4_MEGA_CHASM));
        checkEq("SEC_4 grants +3200 CR", 3200, FrontEnd.totalCrystals);
        checkEq("SEC_4 awards RELIC_2 Resonance Prism (+8% crystal)", 8, RebornOps.getRelicCrystalBonusPct());
    }

    // =========================================================================
    // SUITE 3: BLUEPRINT FRAGMENTS (-25% DISCOUNT & +500 SALVAGE) + 6 RELICS
    // =========================================================================

    private static void testBlueprintsRelicsCapsAndLateSalvage() throws Exception {
        System.out.println("\n=== SUITE 3: BLUEPRINT FRAGMENTS (-25% / +500 SALVAGE) + 6 RELICS ===");
        setupBaseWorld(makeFreshDir("suite3_bp"));
        setCampaign(CampaignManager.CH_1_BROKEN_SIGNAL, CampaignManager.STAGE_1A, 1, 0);
        setShipAndMagPips(0, 0); // Only Scout owned (Mustax NOT owned)

        int fullMustaxCost = ShipBridge.getEffectiveShipCost(1); // 5,200 CR
        checkEq("Mustax 0/3 BP discount is 0%", 0, RebornOps.getBlueprintDiscountPct(1));

        // Collect 2/3 Mustax frags (OP_1_1 + OP_1_2) -> still 0% discount
        StubObj tr = new StubObj(8101, 3, 2, 17, 231, 12);
        RebornOps.onClawGrab(tr);
        tr.atRest = true;
        RebornOps.onClawRelease(tr, 0);
        tickFrames(231, 10, 100, 50);
        StubObj tk = new StubObj(8102, 3, 2, 18, 22, 12);
        RebornOps.onClawRelease(tk, 14 << 16);
        checkEq("Mustax 2/3 BP frags", 2, RebornOps.getBlueprintFragments(1));
        checkEq("Mustax 2/3 discount still 0%", 0, RebornOps.getBlueprintDiscountPct(1));
        checkEq("ShipBridge cost unchanged at 2/3", fullMustaxCost, ShipBridge.getEffectiveShipCost(1));

        // Collect 3rd Mustax frag (SEC_1) -> -25% Hangar discount!
        RebornOps.onModuleImpact(TiledLevel.tileCentreToWorldX(229), 24 << 20, 4 << 20, 0);
        checkEq("Mustax 3/3 BP frags", 3, RebornOps.getBlueprintFragments(1));
        checkEq("Mustax 3/3 BP discount is 25%", 25, RebornOps.getBlueprintDiscountPct(1));
        int expectedDiscounted = (fullMustaxCost * 75) / 100;
        checkEq("ShipBridge applies -25% BP discount on Mustax", expectedDiscounted, ShipBridge.getEffectiveShipCost(1));

        // Late fragment salvage test: Own Mustax FIRST, then complete SEC_1 -> +600 CR + 500 CR salvage = +1100 CR!
        setupBaseWorld(makeFreshDir("suite3_salvage"));
        setCampaign(CampaignManager.CH_1_BROKEN_SIGNAL, CampaignManager.STAGE_1A, 1, 0);
        setShipAndMagPips(1, 0); // Mustax ALREADY OWNED!
        FrontEnd.totalCrystals = 0;
        RebornOps.onModuleImpact(TiledLevel.tileCentreToWorldX(229), 24 << 20, 4 << 20, 1);
        checkEq("Already-owned hull late fragment converts to +500 CR salvage (+600 +500)", 1100, FrontEnd.totalCrystals);
        checkEq("Owned hull fragment still counted in mask", 1, RebornOps.getBlueprintFragments(1));

        // Verify all 6 Relics combined exact caps + pause summary string
        setField(RebornOps.class, null, "relicMask", 0x3F);
        setField(RebornOps.class, null, "secretClearedMask", 0x0F);
        setField(RebornOps.class, null, "secretDiscoveredMask", 0x0F);
        setField(RebornOps.class, null, "bpFragMask", 0x7FFF);
        tickFrames(260, 8, 50, 50);
        checkEq("All 6 Relics count == 6", 6, RebornOps.getRelicCount());
        checkEq("Combined Relic Max HP == 22 (+10 +12)", 22, RebornOps.getRelicBonusMaxHp());
        checkEq("Relic Hazard DR == 5%", 5, RebornOps.getRelicHazardResistancePct());
        checkEq("Relic CD Reduction == 6%", 6, RebornOps.getRelicCooldownReductionPct());
        checkEq("Relic Boost Duration == 8%", 8, RebornOps.getRelicBoostDurationBonusPct());
        checkEq("Relic Throw Dmg == 6%", 6, RebornOps.getRelicThrowDamageBonusPct());
        checkEq("Relic Crystal Bonus == 8%", 8, RebornOps.getRelicCrystalBonusPct());
        checkEq("Relic Speed Bonus == 5%", 5, RebornOps.getRelicSpeedBonusPct());
        check("Pause meta summary exact 4/4 6/6 15/15",
            "SECRETS 4/4 - RELICS 6/6 - BP 15/15".equals(RebornOps.getPauseMetaSummaryLine()));
        check("Pause meta summary len <= 42", RebornOps.getPauseMetaSummaryLine().length() <= 42);
    }

    // =========================================================================
    // SUITE 4: ALL 5 STORY TWISTS (DZ3 JAM & AUTO-CLEAR) + INTRA-CAMPAIGN REMATCHES
    // =========================================================================

    private static void testStoryTwistsAndIntraCampaignRematches() throws Exception {
        System.out.println("\n=== SUITE 4: STORY TWISTS & INTRA-CAMPAIGN REMATCHES (CONTINUE ANTI-EXPLOIT) ===");
        setupBaseWorld(makeFreshDir("suite4_twists_rematch"));

        // --- TWIST_CH2 (STAGE_2D: 30s or 3 military) ---
        setCampaign(CampaignManager.CH_2_IRON_CANYON, CampaignManager.STAGE_2D, 0, 0);
        RebornOps.onStageTransition(CampaignManager.STAGE_2C, CampaignManager.STAGE_2D);
        tickFrames(550, 8, 50, 50);
        check("TWIST_CH2 active on STAGE_2D", RebornOps.isTwistActive());
        check("TWIST_CH2 adds difficulty boost", RebornOps.getActiveTwistDifficultyBoostFP() > 0);
        assertRadarFormat("TWIST_CH2", RebornOps.getRadarOpLine());
        FrontEnd.totalCrystals = 0;
        RebornOps.onWorldAction(3, 8, 27, 0, 550, 8, 9201);
        RebornOps.onWorldAction(3, 8, 27, 0, 560, 8, 9202);
        RebornOps.onWorldAction(3, 2, 14, 0, 570, 12, 9203);
        check("TWIST_CH2 clears on 3 military kills", !RebornOps.isTwistActive());
        checkEq("TWIST_CH2 grants +1200 CR", 1200, FrontEnd.totalCrystals);

        // --- TWIST_CH3 (STAGE_3C: positional bypass tx >= 820) ---
        setCampaign(CampaignManager.CH_3_BLIND_SKY, CampaignManager.STAGE_3C, 0, 1);
        RebornOps.onStageTransition(CampaignManager.STAGE_3B, CampaignManager.STAGE_3C);
        tickFrames(760, 8, 50, 50);
        check("TWIST_CH3 active on STAGE_3C", RebornOps.isTwistActive());
        assertRadarFormat("TWIST_CH3", RebornOps.getRadarOpLine());
        FrontEnd.totalCrystals = 0;
        tickFrames(825, 8, 50, 50); // Reach tx >= 820 bypass!
        check("TWIST_CH3 clears on reaching Radar tx >= 820", !RebornOps.isTwistActive());
        checkEq("TWIST_CH3 grants +1600 CR", 1600, FrontEnd.totalCrystals);

        // --- TWIST_CH4 (STAGE_4B: DZ3 temp jam 40s -> clears & grants RELIC_3 Aegis Matrix) ---
        setCampaign(CampaignManager.CH_4_PROTOCOL_ECLIPSE, CampaignManager.STAGE_4B, 0, 3);
        RebornOps.onStageTransition(CampaignManager.STAGE_4A, CampaignManager.STAGE_4B);
        tickFrames(950, 10, 50, 50);
        check("TWIST_CH4 active on STAGE_4B", RebornOps.isTwistActive());
        check("TWIST_CH4 jams Drop Zone 3 while active", RebornOps.isDropZone3JammedByTwist());
        assertRadarFormat("TWIST_CH4", RebornOps.getRadarOpLine());
        FrontEnd.totalCrystals = 0;
        tickFrames(300, 10, 40100, 100); // Even outside Area 51, 40s ticks down so DZ3 NEVER jams forever!
        check("TWIST_CH4 auto-clears after 40s (zero softlock)", !RebornOps.isTwistActive());
        check("TWIST_CH4 unjams Drop Zone 3 on clear", !RebornOps.isDropZone3JammedByTwist());
        checkEq("TWIST_CH4 grants +2400 CR", 2400, FrontEnd.totalCrystals);
        checkEq("TWIST_CH4 awards RELIC_3 (+10 HP)", 10, RebornOps.getRelicBonusMaxHp());
        checkEq("TWIST_CH4 awards RELIC_3 (-5% Hazard DR)", 5, RebornOps.getRelicHazardResistancePct());

        // --- TWIST_CH5 (STAGE_5D: clears on President Hale extraction transition) ---
        setCampaign(CampaignManager.CH_5_THE_DEEP_VAULT, CampaignManager.STAGE_5D, 0, 7);
        RebornOps.onStageTransition(CampaignManager.STAGE_5C, CampaignManager.STAGE_5D);
        tickFrames(1050, 28, 50, 50);
        check("TWIST_CH5 active on STAGE_5D", RebornOps.isTwistActive());
        assertRadarFormat("TWIST_CH5", RebornOps.getRadarOpLine());
        FrontEnd.totalCrystals = 0;
        RebornOps.onStageTransition(CampaignManager.STAGE_5D, CampaignManager.STAGE_6A);
        check("TWIST_CH5 auto-clears on Hale extraction", !RebornOps.isTwistActive());
        checkEq("TWIST_CH5 grants +3000 CR", 3000, FrontEnd.totalCrystals);

        // --- TWIST_CH6 (STAGE_6C: 25s open sky) ---
        setCampaign(CampaignManager.CH_6_ECLIPSE_REBORN, CampaignManager.STAGE_6C, 0, 7);
        RebornOps.onStageTransition(CampaignManager.STAGE_6B, CampaignManager.STAGE_6C);
        tickFrames(950, 8, 50, 50);
        check("TWIST_CH6 active on STAGE_6C", RebornOps.isTwistActive());
        assertRadarFormat("TWIST_CH6", RebornOps.getRadarOpLine());
        FrontEnd.totalCrystals = 0;
        tickFrames(950, 8, 25100, 100);
        check("TWIST_CH6 clears after 25s open sky", !RebornOps.isTwistActive());
        checkEq("TWIST_CH6 grants +3500 CR", 3500, FrontEnd.totalCrystals);

        // --- INTRA-CAMPAIGN BOSS REMATCHES + NIGHTSHADE STAGE SUPPRESSION + CONTINUE CAP ---
        // Chapter 2: Valkyrie defeated in Ch.2 still NOT rematchable until Ch.3!
        setCampaign(CampaignManager.CH_2_IRON_CANYON, CampaignManager.STAGE_2D, 0, 1);
        check("Valkyrie rematch locked in Ch.2", !RebornOps.canTriggerIntraRematch(CampaignManager.BOSS_VALKYRIE));

        // Chapter 5: Valkyrie (0), Icarus (1), Nightshade (2) all defeated
        setCampaign(CampaignManager.CH_5_THE_DEEP_VAULT, CampaignManager.STAGE_5A, 0, 7);
        check("Valkyrie rematch unlocked in Ch.5", RebornOps.canTriggerIntraRematch(CampaignManager.BOSS_VALKYRIE));
        check("Icarus rematch unlocked in Ch.5", RebornOps.canTriggerIntraRematch(CampaignManager.BOSS_ICARUS));
        check("Nightshade rematch SUPPRESSED on STAGE_5A", !RebornOps.canTriggerIntraRematch(CampaignManager.BOSS_NIGHTSHADE));

        // Nightshade also suppressed on STAGE_6A, STAGE_6B, STAGE_6C!
        setCampaign(CampaignManager.CH_6_ECLIPSE_REBORN, CampaignManager.STAGE_6A, 0, 7);
        check("Nightshade rematch SUPPRESSED on STAGE_6A", !RebornOps.canTriggerIntraRematch(CampaignManager.BOSS_NIGHTSHADE));
        setCampaign(CampaignManager.CH_6_ECLIPSE_REBORN, CampaignManager.STAGE_6B, 0, 7);
        check("Nightshade rematch SUPPRESSED on STAGE_6B", !RebornOps.canTriggerIntraRematch(CampaignManager.BOSS_NIGHTSHADE));
        setCampaign(CampaignManager.CH_6_ECLIPSE_REBORN, CampaignManager.STAGE_6C, 0, 7);
        check("Nightshade rematch SUPPRESSED on STAGE_6C", !RebornOps.canTriggerIntraRematch(CampaignManager.BOSS_NIGHTSHADE));

        // Nightshade ALLOWED on STAGE_5B!
        setCampaign(CampaignManager.CH_5_THE_DEEP_VAULT, CampaignManager.STAGE_5B, 0, 7);
        check("Nightshade rematch ALLOWED on STAGE_5B", RebornOps.canTriggerIntraRematch(CampaignManager.BOSS_NIGHTSHADE));

        // Win Valkyrie rematch -> awards Talonator 3rd frag & caps Valkyrie 1x/run
        RebornOps.onBossDefeated(CampaignManager.BOSS_VALKYRIE, true);
        checkEq("Valkyrie rematch awards Talonator BP frag", 1, RebornOps.getBlueprintFragments(3));
        check("Valkyrie rematch capped 1x/run immediately", !RebornOps.canTriggerIntraRematch(CampaignManager.BOSS_VALKYRIE));
        check("Icarus rematch still open in same run", RebornOps.canTriggerIntraRematch(CampaignManager.BOSS_ICARUS));

        // Pause -> Save RunState -> Continue -> Verify 1x/run cap SURVIVES Continue & file is consumed-once!
        RebornOps.saveRunState();
        File rsFile = Host.instance.getFileStreamPath(CampaignManager.slotFileFor(0, "reborn_ops_runstate.bin"));
        check("reborn_ops_runstate.bin written on Pause", rsFile.exists() && rsFile.length() >= 40);

        RebornOps.loadRunState();
        check("reborn_ops_runstate.bin consumed-once (deleted) on Continue", !rsFile.exists());
        check("Valkyrie 1x/run cap SURVIVES Pause -> Continue", !RebornOps.canTriggerIntraRematch(CampaignManager.BOSS_VALKYRIE));
        check("Icarus rematch STILL open after Continue", RebornOps.canTriggerIntraRematch(CampaignManager.BOSS_ICARUS));

        // Anti-exploit floor: calling loadRunState() when file is missing locks ALL 3 rematches!
        RebornOps.loadRunState();
        check("Missing runstate locks Valkyrie (anti-exploit floor)", !RebornOps.canTriggerIntraRematch(CampaignManager.BOSS_VALKYRIE));
        check("Missing runstate locks Icarus (anti-exploit floor)", !RebornOps.canTriggerIntraRematch(CampaignManager.BOSS_ICARUS));
        check("Missing runstate locks Nightshade (anti-exploit floor)", !RebornOps.canTriggerIntraRematch(CampaignManager.BOSS_NIGHTSHADE));

        // Fresh New Run unlocks rematches again, and 2nd Valkyrie rematch does NOT re-award fragment!
        RebornOps.onNewGame();
        check("onNewGame resets 1x/run rematch cap", RebornOps.canTriggerIntraRematch(CampaignManager.BOSS_VALKYRIE));
        FrontEnd.totalCrystals = 0;
        RebornOps.onBossDefeated(CampaignManager.BOSS_VALKYRIE, true);
        checkEq("2nd Valkyrie rematch awards 0 extra fragments", 1, RebornOps.getBlueprintFragments(3));
        checkEq("2nd Valkyrie rematch awards 0 duplicate salvage CR", 0, FrontEnd.totalCrystals);
    }

    // =========================================================================
    // SUITE 5: 3-SLOT SAVE ISOLATION, CLEAN V8 UPGRADE & .BAK CORRUPTION RECOVERY
    // =========================================================================

    private static void testSlotIsolationV8UpgradeAndBackupRecovery() throws Exception {
        System.out.println("\n=== SUITE 5: 3-SLOT SAVE ISOLATION, V8 UPGRADE & .BAK RECOVERY ===");
        File dir = makeFreshDir("suite5_slots");
        setupBaseWorld(dir);

        // 1. Clean v8 upgrade: Slot 1 has a v8 reborn_campaign.bin ONLY (NO reborn_ops.bin!)
        File v8Camp = new File(dir, "reborn_campaign.bin");
        FileOutputStream fos = new FileOutputStream(v8Camp);
        fos.write(new byte[] { 0x47, 0x52, 0x43, 0x31, 0, 0, 0, 1 });
        fos.close();

        PlatformBridge.setActiveSaveSlot(0);
        RebornOps.reloadForActiveSlot();
        check("v8 upgrade loads with 0 crashes & empty Ops state", !RebornOps.hasLiveOpsProgress());
        RebornOps.save();
        check("v8 upgrade with 0 Ops progress creates 0 reborn_ops.bin files (P1-V4-02)",
            !new File(dir, "reborn_ops.bin").exists());

        // 2. Slot 1 completes OP_1_1 + SEC_1 -> writes reborn_ops.bin + .bak
        setCampaign(CampaignManager.CH_1_BROKEN_SIGNAL, CampaignManager.STAGE_1A, 1, 0);
        StubObj tr1 = new StubObj(9501, 3, 2, 17, 231, 12);
        RebornOps.onClawGrab(tr1);
        tr1.atRest = true;
        RebornOps.onClawRelease(tr1, 0);
        tickFrames(231, 10, 100, 50);
        RebornOps.onModuleImpact(TiledLevel.tileCentreToWorldX(229), 24 << 20, 4 << 20, 0);
        check("Slot 1 has OP_1_1 & SEC_1 done",
            RebornOps.isOpCompleted(RebornOps.OP_1_1) && RebornOps.isSecretCleared(RebornOps.SEC_1_DALE_VAULT));
        check("Slot 1 wrote reborn_ops.bin & .bak",
            new File(dir, "reborn_ops.bin").exists() && new File(dir, "reborn_ops.bin.bak").exists());

        // 3. Switch to Slot 2 (Ch.2 -> zero-missable carry-over allows OP_1_2 directly!) -> writes slot2_reborn_ops.bin
        PlatformBridge.setActiveSaveSlot(1);
        setCampaign(CampaignManager.CH_2_IRON_CANYON, CampaignManager.STAGE_2A, 0, 0);
        RebornOps.reloadForActiveSlot();
        check("Slot 2 starts completely isolated from Slot 1", !RebornOps.hasLiveOpsProgress());
        check("Slot 2 sees OP_1_1 incomplete", !RebornOps.isOpCompleted(RebornOps.OP_1_1));
        check("Zero-missable rule: OP_1_2 unlocked in Ch.2 even without OP_1_1", RebornOps.isOpUnlocked(RebornOps.OP_1_2));
        StubObj tk2 = new StubObj(9502, 3, 2, 18, 22, 12);
        RebornOps.onClawRelease(tk2, 14 << 16);
        check("Slot 2 completed OP_1_2", RebornOps.isOpCompleted(RebornOps.OP_1_2));
        check("Slot 2 wrote slot2_reborn_ops.bin & .bak",
            new File(dir, "slot2_reborn_ops.bin").exists() && new File(dir, "slot2_reborn_ops.bin.bak").exists());

        // 4. Switch to Slot 3 -> untouched empty slot MUST NOT create slot3_reborn_ops.bin!
        PlatformBridge.setActiveSaveSlot(2);
        RebornOps.reloadForActiveSlot();
        RebornOps.save();
        check("Slot 3 empty & isolated", !RebornOps.hasLiveOpsProgress());
        check("Slot 3 untouched creates 0 files on disk",
            !new File(dir, "slot3_reborn_ops.bin").exists() && !new File(dir, "slot3_reborn_ops.bin.bak").exists());

        // 5. Wipe Slot 2 -> deletes slot2_reborn_ops*, leaves Slot 1 untouched!
        PlatformBridge.setActiveSaveSlot(1);
        RebornOps.reloadForActiveSlot();
        RebornOps.resetOpsDataToEmpty();
        check("Slot 2 wipe deleted slot2_reborn_ops.bin & .bak",
            !new File(dir, "slot2_reborn_ops.bin").exists() && !new File(dir, "slot2_reborn_ops.bin.bak").exists());
        check("Slot 1 reborn_ops.bin untouched by Slot 2 wipe",
            new File(dir, "reborn_ops.bin").exists() && new File(dir, "reborn_ops.bin.bak").exists());

        // 6. Corrupt Slot 1 primary reborn_ops.bin -> verify atomic .bak fallback recovery!
        File primary1 = new File(dir, "reborn_ops.bin");
        FileOutputStream corrupt = new FileOutputStream(primary1, false);
        corrupt.write(new byte[] { 0x13, 0x37, 0x00, 0x00, 0x55, 0x66 });
        corrupt.close();

        PlatformBridge.setActiveSaveSlot(0);
        RebornOps.reloadForActiveSlot();
        check("Slot 1 recovered OP_1_1 from .bak after primary corruption", RebornOps.isOpCompleted(RebornOps.OP_1_1));
        check("Slot 1 recovered SEC_1 from .bak after primary corruption", RebornOps.isSecretCleared(RebornOps.SEC_1_DALE_VAULT));
        check("Slot 1 did NOT bleed OP_1_2 from Slot 2", !RebornOps.isOpCompleted(RebornOps.OP_1_2));
        check("Slot 1 re-healed primary reborn_ops.bin from .bak", primary1.length() >= 32);
    }

    private static void testV91KineticOpsAndChaseBonuses() throws Exception {
        System.out.println("\n=== SUITE 6: v9.1 KINETIC BOWLING / SKY CATAPULT & VIP CHASE BONUSES ===");
        // 1. OP_1_1 ROADBLOCK BOWLING: 3 throw smashes in Pastures -> completes with Clean +250 CR
        setupBaseWorld(makeFreshDir("suite6_op11_bowling"));
        setCampaign(CampaignManager.CH_1_BROKEN_SIGNAL, CampaignManager.STAGE_1A, 0, 0);
        RebornOps.onNewGame();
        tickFrames(231, 10, 100, 50);
        assertRadarFormat("OP_1_1_v91", RebornOps.getRadarOpLine());
        StubObj thrownCar = new StubObj(9101, 3, 2, 17, 231, 12);
        RebornOps.onClawRelease(thrownCar, 15 << 16);
        RebornOps.onWorldAction(3, 2, 8, 0, 233, 12, 9102);
        checkEq("OP_1_1 Roadblock Bowling smash 1/3", 1, RebornOps.getOpProgress(RebornOps.OP_1_1));
        RebornOps.onWorldAction(3, 2, 12, 0, 235, 12, 9103);
        checkEq("OP_1_1 Roadblock Bowling smash 2/3", 2, RebornOps.getOpProgress(RebornOps.OP_1_1));
        RebornOps.onWorldAction(3, 2, 12, 0, 236, 12, 9104);
        check("OP_1_1 Roadblock Bowling completes on 3rd throw smash", RebornOps.isOpCompleted(RebornOps.OP_1_1));
        checkEq("OP_1_1 Bowling base + Clean CR (+700 +250)", 950, FrontEnd.totalCrystals);

        // 2. OP_1_1 instant Air Strike clear via thrown-object helicopter kill
        setupBaseWorld(makeFreshDir("suite6_op11_airstrike"));
        setCampaign(CampaignManager.CH_1_BROKEN_SIGNAL, CampaignManager.STAGE_1A, 0, 0);
        RebornOps.onNewGame();
        tickFrames(231, 10, 100, 50);
        StubObj thrownCow = new StubObj(9110, 3, 2, 17, 240, 10);
        RebornOps.onClawRelease(thrownCow, 16 << 16);
        RebornOps.onWorldAction(3, 8, 27, 0, 242, 8, 9111);
        check("OP_1_1 instant Air Strike clear on thrown-object chopper kill", RebornOps.isOpCompleted(RebornOps.OP_1_1));
        checkEq("OP_1_1 Air Strike awards Clean bonus (+950)", 950, FrontEnd.totalCrystals);

        // 3. OP_6_1 SKY CATAPULT: instant clear on thrown-object Fighter Jet kill in Area 51
        setupBaseWorld(makeFreshDir("suite6_op61_catapult"));
        setCampaign(CampaignManager.CH_6_ECLIPSE_REBORN, CampaignManager.STAGE_6A, 5, 0);
        RebornOps.onNewGame();
        tickFrames(1040, 10, 100, 50);
        assertRadarFormat("OP_6_1_v91", RebornOps.getRadarOpLine());
        StubObj thrownTank = new StubObj(9120, 14, 2, 0, 1040, 10);
        RebornOps.onClawRelease(thrownTank, 15 << 16);
        RebornOps.onWorldAction(3, 9, 31, 0, 1044, 7, 9121);
        check("OP_6_1 Sky Catapult instant clear on thrown-object Fighter Jet kill", RebornOps.isOpCompleted(RebornOps.OP_6_1));
        checkEq("OP_6_1 Sky Catapult awards base + Clean CR (+5650)", 5650, FrontEnd.totalCrystals);

        // 4. OP_3_1 Hot-Exfil Chase Intercept Bonus (+250 CR once while VIP aboard)
        setupBaseWorld(makeFreshDir("suite6_op31_chase"));
        setCampaign(CampaignManager.CH_3_BLIND_SKY, CampaignManager.STAGE_3B, 3, 0);
        RebornOps.onNewGame();
        RebornOps.onWorldAction(1, 1, 13, 0, 760, 12, 9130); // VIP aboard
        int beforeChaseCr = FrontEnd.totalCrystals;
        RebornOps.onWorldAction(3, 8, 27, 0, 720, 9, 9131); // Drop chaser chopper
        checkEq("OP_3_1 Hot-Exfil awards +250 CR Chase Intercept Bonus", beforeChaseCr + 250, FrontEnd.totalCrystals);
        RebornOps.onWorldAction(3, 8, 27, 0, 710, 9, 9132); // 2nd kill does NOT double-award bonus
        checkEq("OP_3_1 Chase Bonus capped at 1x per exfil", beforeChaseCr + 250, FrontEnd.totalCrystals);
    }

    public static void main(String[] args) throws Exception {
        initUnsafe();
        testRootDir = new File(System.getProperty("java.io.tmpdir"), "grabatron_v9_ops_test_" + System.currentTimeMillis());
        testRootDir.mkdirs();
        try {
            testAll12OpsCompletionSoftResetAndCleanBonuses();
            testAll4AbilityGatedSecretsZeroDwellBypass();
            testBlueprintsRelicsCapsAndLateSalvage();
            testStoryTwistsAndIntraCampaignRematches();
            testSlotIsolationV8UpgradeAndBackupRecovery();
            testV91KineticOpsAndChaseBonuses();
        } finally {
            deleteDirRecursive(testRootDir);
        }

        System.out.println("\n====================================================");
        System.out.println("V9RebornOpsTest RESULTS: PASSED=" + passed + " FAILED=" + failed);
        System.out.println("====================================================");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
