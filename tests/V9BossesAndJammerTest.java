package com.fgol.game;

import com.fgol.lib.sys.FixedPoint;
import com.fgol.lib.sys.VecMath;
import com.fgol.reborn.CampaignManager;
import com.fgol.reborn.RebornBosses;
import com.fgol.reborn.RebornOps;
import com.fgol.reborn.RebornShipSystems;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Vector;

/**
 * Grabatron: REBORN v9 Track A2 Real-Bytecode JVM Verification Suite.
 * Proves all Boss Damage, Lockdown, Speed Cap, Apex IV-V Heal Orb, and Pirate Jammer fixes:
 *   1. registerPlayerThrownObj(obj, false/true) hits bosses & enforces module caps
 *   2. Magnet Lv.3+ / Talonator Crater Slam bonus bypasses fpHitIFrames (external hits still blocked)
 *   3. Nightshade Prism Mirage break uses Math.max(finalDmg, 34) (never nerfs heavy throws!)
 *   4. Icarus Aegis blocks Ult shield-shatter bypass + once-per-castId shatter cap on Valkyrie/Archon
 *   5. Same-cast multi-ticks (Hornet Lance / XenoClaw Swarm) bypass fpHitIFrames up to effectiveCap
 *   6. Boss cruise speed capped <= 1.05x active fpMovementSpeedFast (Story) & APEX-V <= 1.22x
 *   7. outOfDuel horizontal leash widened 60m -> 120m + underground pause preserves exact boss HP
 *   8. Apex IV-V allows 1 capped <=25 HP heal orb per 25s (deletes 2nd orb & Ultimate drops)
 *   9. Radio Dale Pirate Jammer scales hostile homing rocket turn step x0.82 continuously
 */
public final class V9BossesAndJammerTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean cond) {
        if (cond) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL: " + name);
        }
    }

    private static void checkEq(String name, int actual, int expected) {
        if (actual == expected) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL: " + name + " expected=" + expected + " actual=" + actual);
        }
    }

    private static void setStatic(Class<?> cls, String name, Object val) throws Exception {
        Field f = cls.getDeclaredField(name);
        f.setAccessible(true);
        f.set(null, val);
    }

    private static Object getStatic(Class<?> cls, String name) throws Exception {
        Field f = cls.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(null);
    }

    private static int getStaticInt(Class<?> cls, String name) throws Exception {
        return ((Integer) getStatic(cls, name)).intValue();
    }

    private static boolean getStaticBool(Class<?> cls, String name) throws Exception {
        return ((Boolean) getStatic(cls, name)).booleanValue();
    }

    private static void initFixedPoint() {
        if (FixedPoint.sinlut == null) {
            FixedPoint.sinlut = new int[257];
            for (int i = 0; i <= 256; i++) {
                FixedPoint.sinlut[i] = (int) Math.round(Math.sin(i * Math.PI * 2.0 / 256.0) * 65536.0);
            }
        }
        if (FixedPoint.asinlut == null) {
            FixedPoint.asinlut = new int[256];
            for (int i = 0; i <= 64; i++) {
                double v = (i / 64.0) * 0.75;
                FixedPoint.asinlut[i] = (int) Math.round((Math.asin(v) / (Math.PI * 2.0)) * 16777216.0);
            }
            for (int i = 0; i < 191; i++) {
                double v = 0.75 + (i / 192.0) * 0.25;
                if (v > 1.0) {
                    v = 1.0;
                }
                FixedPoint.asinlut[65 + i] = (int) Math.round((Math.asin(v) / (Math.PI * 2.0)) * 16777216.0);
            }
        }
    }

    private static void patchUpgrades() throws Exception {
        setStatic(ScreenUpgrades.class, "shipUnlocked", ShipBridge.buildShipUnlocked());
        setStatic(ScreenUpgrades.class, "weaponUnlocked", ShipBridge.buildWeaponUnlocked());
        setStatic(ScreenUpgrades.class, "shipUpgrades", ShipBridge.buildShipUpgrades());
        setStatic(ScreenUpgrades.class, "cShipCosts", ShipBridge.buildShipCosts());
        setStatic(ScreenUpgrades.class, "cWeaponCosts", ShipBridge.buildWeaponCosts());
        setStatic(ScreenUpgrades.class, "cPowerupCosts", ShipBridge.buildPowerupCosts());
        setStatic(ScreenUpgrades.class, "cUpgradeCosts", ShipBridge.buildUpgradeCosts());
        int[][] maxU = ShipBridge.buildMaxUpgrades();
        int[][] minU = ShipBridge.buildMinUpgrades();
        for (int s = 0; s < ScreenUpgrades.cMaxUpgrades.length && s < maxU.length; s++) {
            for (int j = 0; j < 3; j++) {
                ScreenUpgrades.cMaxUpgrades[s][j] = maxU[s][j];
                ScreenUpgrades.cMinUpgrades[s][j] = minU[s][j];
            }
        }
    }

    private static void setShipAndMagPips(int shipIdx, int magPipsBought) throws Exception {
        ScreenUpgrades.ship = shipIdx;
        int[][] upg = (int[][]) getStatic(ScreenUpgrades.class, "shipUpgrades");
        int[][] minU = ShipBridge.buildMinUpgrades();
        for (int s = 0; s < upg.length && s < minU.length; s++) {
            upg[s][0] = minU[s][0];
            upg[s][1] = minU[s][1];
            upg[s][2] = minU[s][2];
        }
        upg[shipIdx][2] = minU[shipIdx][2] + magPipsBought;
        ShipBridge.syncUpgradesMirrorForActiveShip();
    }

    private static final class StubCar extends ObjInteractive {
        StubCar(int uid, int wx, int wy, int vx, int vy, int massFp) {
            this.uid = uid;
            this.objClass = GameObj.eObjInteractive;
            this.objType = GameObj.eTypeInteractive;
            this.fpPos = new int[] {wx, wy};
            this.fpLastPos = new int[] {wx, wy};
            this.fpVel = new int[] {vx, vy};
            this.fpMass = massFp;
            this.deleted = false;
            this.atRest = false;
            this.grabbed = false;
            this.collBody = new CollBody();
            this.collBody.primRough = new CollPrimitive();
            this.collBody.primRough.r0 = 196608;
            this.collBody.primRough.r1 = 196608;
        }

        @Override
        public void inflictPointDamage(int damage, boolean bulletHit, boolean heliBladeHit, boolean explosionHit, int[] fpHitPos) {
            // Stub: avoid vanilla explosion chains in headless tests
        }
    }

    private static final class StubPowerUp extends ObjPowerUp {
        StubPowerUp(int uid, int subType, int healHp) {
            this.uid = uid;
            this.objClass = GameObj.eObjPowerUp;
            this.subType = subType;
            this.fpHealthForCollecting = healHp << 16;
            this.deleted = false;
            this.fpPos = new int[] {0, 0};
        }

        @Override
        public void requestDelete() {
            this.deleted = true;
        }
    }

    private static final class StubRocket extends ObjRocket {
        StubRocket(int uid, int subType, boolean heatSeeking) {
            this.uid = uid;
            this.objClass = GameObj.eObjRocket;
            this.subType = subType;
            this.isHeatSeeking = heatSeeking;
            this.fpHeatSeekingRotSpeed = ObjRocket.cfpHeatSeekingRotSpeedSlow;
            this.deleted = false;
        }
    }

    private static final class StubTiledLevel extends TiledLevel {
        boolean forceUnderground = false;

        @Override
        public boolean collTestPointWorldSpace(int x, int y, boolean b) {
            return false;
        }

        @Override
        public int getCeilingWorldSpace(int x, int y) {
            return forceUnderground ? (y - 65536) : 0;
        }

        @Override
        public boolean collTestRay(CollRequest req, int x0, int y0, int x1, int y1) {
            return forceUnderground;
        }

        @Override
        public int getFloorWorldSpace(int x, int y) {
            return 232 << 16;
        }
    }

    private static final class StubWorld extends World {
        @Override
        public boolean testRay(CollRequest req, int[] from, int[] to) {
            if (req != null) {
                req.inSolidSpace = false;
                if (req.fpHitPos != null) {
                    req.fpHitPos[0] = from[0];
                    req.fpHitPos[1] = 232 << 16; // flat Nevada ground 232.0m
                }
            }
            return true;
        }

        @Override
        public int gatherObjectsInRange(GameObj[] out, int[] pos, int radius, int flags) {
            return 0;
        }
    }

    private static final class StubPlayer extends ObjPlayer {
        @Override
        public void awardPointsOnly(int pts) {
            // Headless test stub: avoid vanilla GameScreen score HUD deref
        }
    }

    private static StubTiledLevel stubLevel;
    private static StubWorld stubWorld;
    private static GameLogic stubGame;
    private static ObjPlayer stubPlayer;

    @SuppressWarnings("unchecked")
    private static void setupWorld(int playerX, int playerY, int fastSpeedMps) throws Exception {
        initFixedPoint();
        patchUpgrades();

        stubLevel = new StubTiledLevel();
        TiledLevel.fpWorldMaxX = 1149 << 20;
        TiledLevel.fpWorldMaxY = 42 << 20;
        TiledLevel.fpGameCameraX = playerX;
        TiledLevel.fpGameCameraY = playerY;
        TiledLevel.fpGameCameraScaleX = 524288;
        TiledLevel.fpGameCameraScaleY = 524288;
        TiledLevel.fpCameraZoomScale = 65536;
        TiledLevel.fpDisplayWidthMetres = 3932160;
        TiledLevel.fpDisplayHeightMetres = 2621440;
        GameScreen.displayWidth = 480;
        GameScreen.displayHeight = 320;
        GameScreen.tiledLevel = stubLevel;

        stubGame = new GameLogic();
        stubGame.gameState = 2;
        stubGame.fpDamageMultiplier = 65536;
        stubGame.rectVisible = new int[] {playerX - 1966080, playerY - 1310720, 3932160, 2621440};
        GameScreen.game = stubGame;
        GameApp.fp_deltatime = 1092; // 1/60s

        stubWorld = new StubWorld();
        stubWorld.vecObjectList = new Vector<GameObj>();
        GameLogic.world = stubWorld;

        stubPlayer = new StubPlayer();
        stubPlayer.uid = 1;
        stubPlayer.fpPos = new int[] {playerX, playerY};
        stubPlayer.fpVel = new int[] {0, 0};
        stubPlayer.fpPosClaw = new int[] {playerX, playerY + 131072};
        stubPlayer.fpPosClawGrab = new int[] {playerX, playerY + 131072};
        stubPlayer.fpVelClaw = new int[] {0, 0};
        stubPlayer.fpMovementSpeedFast = fastSpeedMps << 16;
        stubPlayer.fpMovementSpeedSlow = (fastSpeedMps * 88 / 100) << 16;
        stubPlayer.crashState = 0;
        stubPlayer.losingLastLife = false;
        stubPlayer.grabbedObj = null;
        GameLogic.player = stubPlayer;

        RebornBosses.reset();
        NpcBridge.resetTrackers();
    }

    private static void setupActiveBoss(int bossId, int hp, int apexRank, int bx, int by) throws Exception {
        setStatic(RebornBosses.class, "activeBossId", Integer.valueOf(bossId));
        setStatic(RebornBosses.class, "activeApexRank", Integer.valueOf(apexRank));
        setStatic(RebornBosses.class, "activeIsRematch", Boolean.valueOf(apexRank > 0));
        setStatic(RebornBosses.class, "bossDying", Boolean.FALSE);
        setStatic(RebornBosses.class, "defeatCommitted", Boolean.FALSE);
        setStatic(RebornBosses.class, "bossHp", Integer.valueOf(hp));
        setStatic(RebornBosses.class, "bossMaxHp", Integer.valueOf(hp));
        setStatic(RebornBosses.class, "bossPhase", Integer.valueOf(1));
        setStatic(RebornBosses.class, "fpHitIFrames", Integer.valueOf(0));
        setStatic(RebornBosses.class, "fpBumpCooldown", Integer.valueOf(655360));
        setStatic(RebornBosses.class, "defenseActive", Boolean.FALSE);
        setStatic(RebornBosses.class, "fpStaggerTimer", Integer.valueOf(0));
        setStatic(RebornBosses.class, "fpHyperArmorTimer", Integer.valueOf(0));
        setStatic(RebornBosses.class, "lastModuleCastId", Integer.valueOf(-1));
        setStatic(RebornBosses.class, "lastModuleCastDmgDealt", Integer.valueOf(0));
        setStatic(RebornBosses.class, "lastModuleCastShatterApplied", Boolean.FALSE);
        int[] bpos = (int[]) getStatic(RebornBosses.class, "bossPos");
        bpos[0] = bx;
        bpos[1] = by;
        int[] bvel = (int[]) getStatic(RebornBosses.class, "bossVel");
        bvel[0] = 0;
        bvel[1] = 0;
        setStatic(RebornBosses.class, "bossDesiredY", Integer.valueOf(by));
    }

    private static void invokeCheckBossCollisions() throws Exception {
        Method m = RebornBosses.class.getDeclaredMethod("checkBossCollisions", ObjPlayer.class);
        m.setAccessible(true);
        m.invoke(null, stubPlayer);
    }

    @SuppressWarnings("unchecked")
    private static void testRegisterPlayerThrownObjAndModuleCaps() throws Exception {
        int px = 520 << 20;
        int py = 160 << 16;
        setupWorld(px, py, 58);
        setShipAndMagPips(3, 0); // Talonator, 0 mag pips -> claw mult 1.12x
        setupActiveBoss(RebornBosses.BOSS_VALKYRIE, 360, 0, px + 327680, py - 131072);

        // 1A: Non-module thrown object (e.g. Talonator throw) hits boss cleanly
        StubCar car = new StubCar(101, px + 327680, py - 131072, 2621440, 0, 131072);
        stubWorld.vecObjectList.addElement(car);
        RebornBosses.registerPlayerThrownObj(car, false);
        invokeCheckBossCollisions();
        int hpAfterCar = getStaticInt(RebornBosses.class, "bossHp");
        check("T1A: registerPlayerThrownObj(false) deals real boss damage", hpAfterCar < 360 && hpAfterCar >= 330);

        // 1B: Module-flung Gravity Well flak cars (5 heavy cars) deal real damage AND strictly obey 22% cap (79 HP on 360 HP boss!)
        setupActiveBoss(RebornBosses.BOSS_VALKYRIE, 360, 0, px + 327680, py - 131072);
        stubWorld.vecObjectList.clear();
        for (int i = 0; i < 5; i++) {
            StubCar flak = new StubCar(200 + i, px + 327680, py - 131072, 3932160, 0, 262144);
            stubWorld.vecObjectList.addElement(flak);
            RebornBosses.registerPlayerThrownObj(flak, true);
        }
        invokeCheckBossCollisions();
        int hpAfterFlak = getStaticInt(RebornBosses.class, "bossHp");
        int dealtFlak = 360 - hpAfterFlak;
        int pctCap = (360 * 22 + 50) / 100; // 79 HP
        check("T1B: Module-flung flak cars damage boss (" + dealtFlak + " HP) and respect <=22% cap (" + pctCap + ")",
                dealtFlak >= 50 && dealtFlak <= pctCap);
    }

    @SuppressWarnings("unchecked")
    private static void testCraterSlamBonusBypassesHitIFrames() throws Exception {
        int px = 520 << 20;
        int py = 160 << 16;
        setupWorld(px, py, 58);
        setShipAndMagPips(3, 3); // Talonator + Magnet Lv.3 -> claw mult 1.12 * 1.36 * 1.06 = 1.61x
        setupActiveBoss(RebornBosses.BOSS_ARCHON, 880, 0, px + 327680, py - 131072);

        StubCar heavyTank = new StubCar(301, px + 327680, py - 131072, 2621440, 0, 262144); // heavy >= 196608
        stubWorld.vecObjectList.addElement(heavyTank);
        RebornBosses.registerPlayerThrownObj(heavyTank, false);
        invokeCheckBossCollisions();

        int hpAfterHeavy = getStaticInt(RebornBosses.class, "bossHp");
        int totalDealt = 880 - hpAfterHeavy;
        // Primary heavy throw (~42 HP) + Magnet Lv.3 (+35% = ~15) + Talonator TITAN CRATER (+12) = ~69 HP!
        // Without the i-frame bypass fix, totalDealt was ONLY ~42 HP!
        check("T2A: Heavy throw + Crater Slam bonus bypasses fpHitIFrames (dealt=" + totalDealt + " >= 60)", totalDealt >= 60);

        // Verify external non-callback non-module damage STILL respects fpHitIFrames!
        int hpBeforeExt = getStaticInt(RebornBosses.class, "bossHp");
        int iframes = getStaticInt(RebornBosses.class, "fpHitIFrames");
        check("T2B: fpHitIFrames still active after hit", iframes > 0);
        int[] bpos = (int[]) getStatic(RebornBosses.class, "bossPos");
        RebornBosses.damageBossInRadius(bpos, 262144, 25, false, -1, 25);
        int hpAfterExt = getStaticInt(RebornBosses.class, "bossHp");
        checkEq("T2C: External non-callback hit still blocked by fpHitIFrames", hpAfterExt, hpBeforeExt);
    }

    @SuppressWarnings("unchecked")
    private static void testNightshadeMirageNeverNerfsHeavyThrow() throws Exception {
        int px = 940 << 20;
        int py = 160 << 16;
        setupWorld(px, py, 70);
        setShipAndMagPips(3, 4); // Talonator + 4 Mag pips -> high heavy throw (> 50 HP!)
        setupActiveBoss(RebornBosses.BOSS_NIGHTSHADE, 640, 0, px + 327680, py - 131072);
        boolean[] mirAct = (boolean[]) getStatic(RebornBosses.class, "mirageActive");
        mirAct[0] = true;
        mirAct[1] = true;
        setStatic(RebornBosses.class, "defenseActive", Boolean.TRUE);

        StubCar heavyTank = new StubCar(401, px + 327680, py - 131072, 2621440, 0, 262144);
        stubWorld.vecObjectList.addElement(heavyTank);
        RebornBosses.registerPlayerThrownObj(heavyTank, false);
        invokeCheckBossCollisions();

        int dealtHeavy = 640 - getStaticInt(RebornBosses.class, "bossHp");
        check("T3A: Heavy throw into real Nightshade Mirage deals > 34 HP (dealt=" + dealtHeavy + ")", dealtHeavy > 42);
        check("T3B: All Nightshade mirages shattered on real hit", !mirAct[0] && !mirAct[1]);

        // Weak light throw (< 34 HP) still receives >= 34 HP Mirage Counter floor!
        setShipAndMagPips(0, 0); // Scout 0 pips -> light throw base 10 HP
        setupActiveBoss(RebornBosses.BOSS_NIGHTSHADE, 640, 0, px + 327680, py - 131072);
        mirAct[0] = true;
        setStatic(RebornBosses.class, "defenseActive", Boolean.TRUE);
        StubCar lightProp = new StubCar(402, px + 327680, py - 131072, 2621440, 0, 16384);
        stubWorld.vecObjectList.clear();
        stubWorld.vecObjectList.addElement(lightProp);
        RebornBosses.registerPlayerThrownObj(lightProp, false);
        invokeCheckBossCollisions();
        int dealtLight = 640 - getStaticInt(RebornBosses.class, "bossHp");
        check("T3C: Light throw into real Nightshade Mirage boosted to >= 34 HP (dealt=" + dealtLight + ")", dealtLight >= 34);
    }

    private static void testIcarusNoShatterBypassAndOncePerCastCap() throws Exception {
        int px = 800 << 20;
        int py = 160 << 16;
        setupWorld(px, py, 64);
        setupActiveBoss(RebornBosses.BOSS_ICARUS, 480, 0, px + 262144, py - 131072);
        setStatic(RebornBosses.class, "defenseActive", Boolean.TRUE);
        int[] satState = (int[]) getStatic(RebornBosses.class, "satState");
        satState[0] = 1; // SAT_ORBIT
        satState[1] = 1;
        int[] bpos = (int[]) getStatic(RebornBosses.class, "bossPos");

        // Scout EMP (ship 0, canShatterShield=true) must NOT shatter Icarus Aegis, must deal 50% (28 HP)
        RebornBosses.applyModuleHitToBoss(bpos, 327680, 56, 0, 10, 56, true, true, false, 0);
        check("T4A: Scout EMP does NOT shatter Icarus Aegis", getStaticBool(RebornBosses.class, "defenseActive"));
        checkEq("T4B: Scout EMP deals 50% mitigated damage through Icarus Aegis", 480 - getStaticInt(RebornBosses.class, "bossHp"), 28);

        // Talonator Gravity Well (ship 3, canShatterShield=true) & Solaris Beam (ship 5) must NOT shatter Icarus Aegis
        setStatic(RebornBosses.class, "fpHitIFrames", Integer.valueOf(0));
        RebornBosses.applyModuleHitToBoss(bpos, 327680, 100, 3, 11, 112, true, true, true, 0);
        check("T4C: Talonator Gravity Well does NOT shatter Icarus Aegis", getStaticBool(RebornBosses.class, "defenseActive"));

        RebornBosses.onModuleTacticalEffect(5, bpos, 327680, 3);
        check("T4D: Solaris tactical step 3 does NOT shatter Icarus Aegis", getStaticBool(RebornBosses.class, "defenseActive"));

        // On Valkyrie (where Shield-Breakers DO shatter), Solaris ticks 1 & 3 under same castId shatter AT MOST ONCE!
        setupActiveBoss(RebornBosses.BOSS_VALKYRIE, 360, 0, px + 262144, py - 131072);
        setStatic(RebornBosses.class, "defenseActive", Boolean.TRUE);
        setStatic(RebornBosses.class, "fpHyperArmorTimer", Integer.valueOf(294912)); // no stagger -> defense can re-arm
        RebornBosses.applyModuleHitToBoss(bpos, 327680, 26, 5, 55, 184, true, false, false, 0);
        int hpAfterTick1 = getStaticInt(RebornBosses.class, "bossHp");
        checkEq("T4E: Solaris tick 1 shatters Valkyrie (+10 bonus -> 36 HP)", 360 - hpAfterTick1, 36);
        check("T4F: Valkyrie defense dropped on tick 1", !getStaticBool(RebornBosses.class, "defenseActive"));

        // Re-arm defenseActive (simulating next-frame updateBossDefenseState under Hyper-Armor) & fire tick 3 same castId!
        setStatic(RebornBosses.class, "defenseActive", Boolean.TRUE);
        RebornBosses.applyModuleHitToBoss(bpos, 327680, 26, 5, 55, 184, true, false, false, 0);
        int hpAfterTick3 = getStaticInt(RebornBosses.class, "bossHp");
        // Must NOT shatter a second time (takes 0.40x carapace DR = 10 HP instead of 26+10 = 36 HP!)
        check("T4G: Solaris tick 3 same castId cannot double-shatter (dmg=" + (hpAfterTick1 - hpAfterTick3) + " <= 15)",
                (hpAfterTick1 - hpAfterTick3) <= 15 && getStaticBool(RebornBosses.class, "defenseActive"));
    }

    private static void testSameCastMultiTickBypassesHitIFrames() throws Exception {
        int px = 800 << 20;
        int py = 160 << 16;
        setupWorld(px, py, 64);
        setupActiveBoss(RebornBosses.BOSS_ARCHON, 880, 0, px + 262144, py - 131072);
        int[] bpos = (int[]) getStatic(RebornBosses.class, "bossPos");

        // 6 Hornet Precision Lance bolts (14 HP each = 84 HP) fired back-to-back on the EXACT SAME frame (0ms gap!)
        for (int i = 0; i < 6; i++) {
            boolean hit = RebornBosses.applyModuleHitToBoss(bpos, 196608, 14, 2, 77, 84, false, false, false, 0);
            check("T5A: Hornet Lance bolt #" + (i + 1) + " hits cleanly", hit);
        }
        checkEq("T5B: All 6 same-cast Hornet bolts land (84 HP total, zero i-frame drops)",
                880 - getStaticInt(RebornBosses.class, "bossHp"), 84);

        // Immediately firing a DIFFERENT castId (78) on same frame MUST still be blocked by fpHitIFrames!
        int hpBeforeDiffCast = getStaticInt(RebornBosses.class, "bossHp");
        RebornBosses.applyModuleHitToBoss(bpos, 196608, 14, 2, 78, 84, false, false, false, 0);
        checkEq("T5C: Different castId still respects fpHitIFrames", getStaticInt(RebornBosses.class, "bossHp"), hpBeforeDiffCast);

        // 8 XenoClaw Micro-Swarm seekers (18 HP each = 144 HP cap) on same frame!
        setupActiveBoss(RebornBosses.BOSS_ARCHON, 880, 0, px + 262144, py - 131072);
        for (int i = 0; i < 8; i++) {
            RebornBosses.applyModuleHitToBoss(bpos, 196608, 18, 4, 88, 144, false, false, false, 0);
        }
        checkEq("T5D: All 8 same-cast XenoClaw seekers land (144 HP total)",
                880 - getStaticInt(RebornBosses.class, "bossHp"), 144);
    }

    private static void testBossCruiseSpeedCaps() throws Exception {
        int px = 950 << 20;
        int py = 160 << 16;
        // Story Nightshade (64 m/s base) vs Fresh Talonator (46 m/s) -> must cap <= 1.05 * 46 = 48.3 m/s!
        setupWorld(px, py, 46);
        setupActiveBoss(RebornBosses.BOSS_NIGHTSHADE, 640, 0, px - 1310720, py - 131072); // 20m left, bossFlankRight=true -> cruises right
        setStatic(RebornBosses.class, "bossFlankRight", Boolean.TRUE);
        setStatic(RebornBosses.class, "fpAttackTimer", Integer.valueOf(-655360)); // prevent attack during cruise check
        int maxSpdObserved = 0;
        for (int f = 0; f < 90; f++) {
            RebornBosses.process(stubGame);
            int[] bv = (int[]) getStatic(RebornBosses.class, "bossVel");
            int spd = VecMath.len2d(bv);
            if (spd > maxSpdObserved) {
                maxSpdObserved = spd;
            }
        }
        int fairCapFp = (46 << 16) * 105 / 100 + 65536; // 48.3 + 1.0 m/s damping tolerance
        check("T6A: Story Nightshade cruise speed (" + (maxSpdObserved / 65536.0f) + " m/s) capped <= 1.05x Talonator 46 m/s",
                maxSpdObserved <= fairCapFp && maxSpdObserved > (30 << 16));

        // Verify APEX_SPEED_MULT_PERC[5] <= 122!
        int[] apexSpd = (int[]) getStatic(RebornBosses.class, "APEX_SPEED_MULT_PERC");
        check("T6B: APEX-V speed multiplier <= 122% (actual=" + apexSpd[5] + "%)", apexSpd[5] <= 122);
    }

    private static void testLeash120mAndUndergroundPausePreservesHp() throws Exception {
        int px = 550 << 20;
        int py = 160 << 16;
        setupWorld(px, py, 58);
        setupActiveBoss(RebornBosses.BOSS_VALKYRIE, 360, 0, px + (85 << 16), py - 131072); // 85m away (>60m, <120m!)
        setStatic(RebornBosses.class, "bossHp", Integer.valueOf(180));
        setStatic(RebornBosses.class, "fpAttackTimer", Integer.valueOf(-6553600));

        // Keep boss pinned ~85m away for 8.0s (480 frames) -> ZERO lockdown regen!
        int[] bpos = (int[]) getStatic(RebornBosses.class, "bossPos");
        for (int f = 0; f < 480; f++) {
            bpos[0] = stubPlayer.fpPos[0] + (85 << 16);
            RebornBosses.process(stubGame);
        }
        checkEq("T7A: 85m distance for 8.0s triggers ZERO lockdown regen (leash=120m)",
                getStaticInt(RebornBosses.class, "bossHp"), 180);

        // Now player ducks underground (!isPlayerInOpenSky) for 13.0s -> boss pauses WITHOUT healing, then resumes at exact 180 HP!
        stubLevel.forceUnderground = true;
        for (int f = 0; f < 780; f++) {
            RebornBosses.process(stubGame);
        }
        checkEq("T7B: 13s underground suspends active boss cleanly", RebornBosses.getActiveBossId(), RebornBosses.BOSS_NONE);
        check("T7C: Boss queued as pending during underground pause", RebornBosses.isBossPending());
        checkEq("T7D: Paused snapshot preserved exact 180 HP", getStaticInt(RebornBosses.class, "pausedBossHp"), 180);

        // Player returns to open sky -> boss re-spawns with preserved 180 HP (NOT reset to 360!)
        stubLevel.forceUnderground = false;
        for (int f = 0; f < 120; f++) {
            RebornBosses.process(stubGame);
            if (RebornBosses.isBossActive()) {
                break;
            }
        }
        checkEq("T7E: Boss resumed cleanly on surfacing", RebornBosses.getActiveBossId(), RebornBosses.BOSS_VALKYRIE);
        checkEq("T7F: Resumed boss preserved exact 180 HP (never 100%-reset!)",
                getStaticInt(RebornBosses.class, "bossHp"), 180);
    }

    @SuppressWarnings("unchecked")
    private static void testApexIVAndVHealOrbCap() throws Exception {
        int px = 950 << 20;
        int py = 160 << 16;
        setupWorld(px, py, 90);
        BossBridge.clearAllSatelliteProxies(); // resets allowedMidBossHealUid = -1

        StubPowerUp heal1 = new StubPowerUp(501, ObjPowerUp.eTypeHealth, 100);
        StubPowerUp heal2 = new StubPowerUp(502, ObjPowerUp.eTypeHealth, 80);
        StubPowerUp ult = new StubPowerUp(503, ObjPowerUp.eTypeUltimate, 0);
        stubWorld.vecObjectList.addElement(heal1);
        stubWorld.vecObjectList.addElement(heal2);
        stubWorld.vecObjectList.addElement(ult);

        boolean claimed = BossBridge.enforceMidBossPowerupCap(5, 25, true); // APEX-V!
        check("T8A: Apex V allows 1 health orb to claim window", claimed);
        check("T8B: Apex V 1st health orb NOT deleted", !heal1.deleted);
        checkEq("T8C: Apex V 1st health orb clamped to 25 HP", heal1.fpHealthForCollecting, 25 << 16);
        check("T8D: Apex V 2nd simultaneous health orb deleted", heal2.deleted);
        check("T8E: Ultimate drop still deleted during boss duel", ult.deleted);

        // Verify RebornBosses sets 25.0s (1638400 FP) cooldown on Apex V!
        BossBridge.clearAllSatelliteProxies();
        stubWorld.vecObjectList.clear();
        StubPowerUp healApex = new StubPowerUp(504, ObjPowerUp.eTypeHealth, 50);
        stubWorld.vecObjectList.addElement(healApex);
        setupActiveBoss(RebornBosses.BOSS_ARCHON, 1936, 5, px + 262144, py - 131072);
        setStatic(RebornBosses.class, "fpPowerupScanTimer", Integer.valueOf(0));
        setStatic(RebornBosses.class, "fpMidBossHealCooldown", Integer.valueOf(0));
        RebornBosses.process(stubGame);
        int cdApex5 = getStaticInt(RebornBosses.class, "fpMidBossHealCooldown");
        check("T8F: Apex V heal orb cooldown set to 25.0s (actual=" + (cdApex5 / 65536.0f) + "s)",
                cdApex5 >= 1630000 && cdApex5 <= 1638400);
    }

    private static void testPirateJammerContinuousTurnScaling() throws Exception {
        int px = 231 << 20;
        int py = 160 << 16;
        setupWorld(px, py, 46);

        StubRocket hostile = new StubRocket(601, ObjRocket.eTypeHeli, true);
        StubRocket playerMissile = new StubRocket(602, ObjRocket.eTypeMissilePlayer, true);
        StubRocket dumbRocket = new StubRocket(603, ObjRocket.eTypeTank, false);

        // Locked: 100% step
        setStatic(CampaignManager.class, "sideQuestMask", Integer.valueOf(0));
        checkEq("T9A: Pirate Jammer locked -> 100% turn step",
                NpcBridge.scaleRocketTurnStepForJammer(hostile, 100000), 100000);

        // Unlocked (SIDE_BIT_QUEST_COMPLETE): exact 82% (-18%) on frame 1 AND frame 120!
        int jamBit = getStaticInt(CampaignManager.class, "SIDE_BIT_QUEST_COMPLETE");
        setStatic(CampaignManager.class, "sideQuestMask", Integer.valueOf(jamBit));
        check("T9B: Pirate Jammer unlocked flag active", CampaignManager.isPirateJammerUnlocked());
        checkEq("T9C: Frame 1 hostile homing rocket turn step scaled x0.82",
                NpcBridge.scaleRocketTurnStepForJammer(hostile, 100000), 82000);
        // Simulate late flight (120 frames later at slow floor) -> STILL exact 82%!
        hostile.fpHeatSeekingRotSpeed = ObjRocket.cfpHeatSeekingRotSpeedSlow;
        checkEq("T9D: Frame 120 late-flight hostile rocket STILL scaled x0.82 (not 45ms!)",
                NpcBridge.scaleRocketTurnStepForJammer(hostile, 139810), (139810 * 82) / 100);

        // Player missile & non-homing rocket untouched!
        checkEq("T9E: Player missile untouched (100%)",
                NpcBridge.scaleRocketTurnStepForJammer(playerMissile, 100000), 100000);
        checkEq("T9F: Non-homing rocket untouched (100%)",
                NpcBridge.scaleRocketTurnStepForJammer(dumbRocket, 100000), 100000);
    }

    private static boolean isStrictAscii(String s) {
        if (s == null || s.length() == 0) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 32 || c > 95 || c == '"' || c == '\\') {
                return false;
            }
        }
        return true;
    }

    private static void testIntraCampaignRematchFlow() throws Exception {
        int px = 550 << 20;
        int py = 160 << 16;
        setupWorld(px, py, 58);

        // 1. All 4 rematch spawn warn banners: "REMATCH: " prefix, NO "NONE", strict ASCII, <= 42 chars
        for (int b = 0; b < 4; b++) {
            String warn = RebornBosses.getSpawnWarnBanner(b, true);
            check("T10A-" + b + ": Rematch banner starts with 'REMATCH: ' and has zero 'NONE' (" + warn + ")",
                    warn.startsWith("REMATCH: ") && !warn.contains("NONE") && warn.length() <= 42 && isStrictAscii(warn));
        }

        // 2. Verify Blue homing crystal shower counts match spec (4 / 5 / 6 / 8 Blue)
        int[] blueCounts = (int[]) getStatic(RebornBosses.class, "BOSS_HOMING_BLUE_CRYSTALS");
        check("T10B: Boss homing Blue crystal shower counts are {4, 5, 6, 8}",
                blueCounts != null && blueCounts.length == 4
                        && blueCounts[0] == 4 && blueCounts[1] == 5
                        && blueCounts[2] == 6 && blueCounts[3] == 8);

        // 3. Ch.3 Valkyrie Intra-Campaign Rematch: spawns at apexRank=0 with VALKYRIE [REMATCH] HUD title
        RebornOps.resetOpsDataToEmpty();
        RebornOps.onNewGame();
        setStatic(CampaignManager.class, "chapter", Integer.valueOf(CampaignManager.CH_3_BLIND_SKY));
        setStatic(CampaignManager.class, "stageIndex", Integer.valueOf(CampaignManager.STAGE_3A));
        setStatic(CampaignManager.class, "bossesDefeatedMask", Integer.valueOf(1));
        setStatic(CampaignManager.class, "apexRank", Integer.valueOf(0));

        check("T10C: Ch.3 Valkyrie intra-campaign rematch allowed by RebornOps",
                RebornOps.canTriggerIntraRematch(RebornBosses.BOSS_VALKYRIE));
        boolean spawnedValk = RebornBosses.summonChapterBoss(RebornBosses.BOSS_VALKYRIE, true);
        check("T10D: Ch.3 Valkyrie intra-campaign rematch spawns cleanly", spawnedValk);
        checkEq("T10E: Active boss is Valkyrie", RebornBosses.getActiveBossId(), RebornBosses.BOSS_VALKYRIE);
        check("T10F: Active boss flagged as rematch", RebornBosses.isActiveBossRematch());
        checkEq("T10G: Intra-campaign rematch stays at Apex Rank 0", RebornBosses.getActiveApexRank(), 0);
        checkEq("T10H: Intra-campaign Valkyrie uses Story base HP (360)", getStaticInt(RebornBosses.class, "bossMaxHp"), 360);
        String valkTitle = RebornBosses.getActiveHudTitle();
        check("T10I: Intra-campaign Valkyrie HUD title is 'VALKYRIE [REMATCH]' (no NONE!) actual=" + valkTitle,
                "VALKYRIE [REMATCH]".equals(valkTitle) && !valkTitle.contains("NONE"));

        // 4. saveRunState / loadRunState preserves (activeIsRematch=true, activeApexRank=0) cleanly
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);
        RebornBosses.saveRunState(dos);
        dos.flush();
        RebornBosses.reset();
        DataInputStream dis = new DataInputStream(new ByteArrayInputStream(baos.toByteArray()));
        RebornBosses.loadRunState(dis);
        checkEq("T10J: RunState restore preserves active Valkyrie", RebornBosses.getActiveBossId(), RebornBosses.BOSS_VALKYRIE);
        check("T10K: RunState restore preserves activeIsRematch=true & apexRank=0",
                RebornBosses.isActiveBossRematch() && RebornBosses.getActiveApexRank() == 0
                        && "VALKYRIE [REMATCH]".equals(RebornBosses.getActiveHudTitle()));

        // 5. Defeating Valkyrie intra-campaign rematch awards Talonator BP Fragment #3 and enforces 1x/run!
        Method finishDefeat = RebornBosses.class.getDeclaredMethod("finishBossDefeat", boolean.class);
        finishDefeat.setAccessible(true);
        finishDefeat.invoke(null, Boolean.FALSE);
        checkEq("T10L: Boss cleared after finishBossDefeat", RebornBosses.getActiveBossId(), RebornBosses.BOSS_NONE);
        check("T10M: 1x/run guard blocks repeat Valkyrie intra-campaign rematch in same run",
                !RebornOps.canTriggerIntraRematch(RebornBosses.BOSS_VALKYRIE));
        check("T10N: Valkyrie rematch awarded Talonator (ship 3) BP Fragment",
                RebornOps.getBlueprintFragments(3) >= 1);
        check("T10O: Second summonChapterBoss(VALKYRIE, true) in same run strictly rejected",
                !RebornBosses.summonChapterBoss(RebornBosses.BOSS_VALKYRIE, true)
                        && RebornBosses.getActiveBossId() == RebornBosses.BOSS_NONE);

        // 6. Ch.5/6 Nightshade suppression on STAGE_5A, STAGE_6A, STAGE_6B, STAGE_6C!
        RebornOps.onNewGame();
        setStatic(CampaignManager.class, "chapter", Integer.valueOf(CampaignManager.CH_5_THE_DEEP_VAULT));
        setStatic(CampaignManager.class, "bossesDefeatedMask", Integer.valueOf(7)); // Valkyrie + Icarus + Nightshade
        int[] suppressedStages = {
            CampaignManager.STAGE_5A,
            CampaignManager.STAGE_6A,
            CampaignManager.STAGE_6B,
            CampaignManager.STAGE_6C
        };
        for (int i = 0; i < suppressedStages.length; i++) {
            setStatic(CampaignManager.class, "stageIndex", Integer.valueOf(suppressedStages[i]));
            setStatic(CampaignManager.class, "chapter",
                    Integer.valueOf(suppressedStages[i] >= CampaignManager.STAGE_6A
                            ? CampaignManager.CH_6_ECLIPSE_REBORN
                            : CampaignManager.CH_5_THE_DEEP_VAULT));
            check("T10P-" + i + ": Nightshade rematch strictly suppressed on stage " + suppressedStages[i],
                    !RebornOps.canTriggerIntraRematch(RebornBosses.BOSS_NIGHTSHADE)
                            && !RebornBosses.summonChapterBoss(RebornBosses.BOSS_NIGHTSHADE, true)
                            && !RebornBosses.isBossPending());
        }

        // Safe stage STAGE_5B allows Nightshade intra-campaign rematch with clean NIGHTSHADE [REMATCH] title!
        setStatic(CampaignManager.class, "chapter", Integer.valueOf(CampaignManager.CH_5_THE_DEEP_VAULT));
        setStatic(CampaignManager.class, "stageIndex", Integer.valueOf(CampaignManager.STAGE_5B));
        check("T10Q: Nightshade intra-campaign rematch spawns on safe STAGE_5B",
                RebornBosses.summonChapterBoss(RebornBosses.BOSS_NIGHTSHADE, true));
        String nightTitle = RebornBosses.getActiveHudTitle();
        check("T10R: Nightshade rematch HUD title is 'NIGHTSHADE [REMATCH]' (no NONE!) actual=" + nightTitle,
                "NIGHTSHADE [REMATCH]".equals(nightTitle) && !nightTitle.contains("NONE"));
        checkEq("T10S: Nightshade intra-campaign rematch uses base 640 HP", getStaticInt(RebornBosses.class, "bossMaxHp"), 640);

        // 7. Stale pending Nightshade rematch is auto-cancelled if player enters STAGE_5A!
        RebornBosses.reset();
        setStatic(RebornBosses.class, "pendingBossId", Integer.valueOf(RebornBosses.BOSS_NIGHTSHADE));
        setStatic(RebornBosses.class, "pendingIsRematch", Boolean.TRUE);
        setStatic(RebornBosses.class, "fpPendingRetryTimer", Integer.valueOf(0));
        setStatic(CampaignManager.class, "stageIndex", Integer.valueOf(CampaignManager.STAGE_5A));
        RebornBosses.process(stubGame);
        check("T10T: Stale pending Nightshade rematch cancelled immediately on STAGE_5A",
                !RebornBosses.isBossPending() && RebornBosses.getActiveBossId() == RebornBosses.BOSS_NONE);

        // 8. Post-campaign Mastery Apex-I Rematch still scales HP + uses VALKYRIE [APEX-I]!
        RebornBosses.reset();
        setStatic(CampaignManager.class, "chapter", Integer.valueOf(CampaignManager.CH_COMPLETE_MASTERY));
        setStatic(CampaignManager.class, "stageIndex", Integer.valueOf(CampaignManager.STAGE_MASTERY));
        setStatic(CampaignManager.class, "apexRank", Integer.valueOf(1));
        check("T10U: Post-campaign Apex-I Valkyrie rematch spawns cleanly",
                RebornBosses.summonChapterBoss(RebornBosses.BOSS_VALKYRIE, true));
        checkEq("T10V: Post-campaign Apex-I activeApexRank == 1", RebornBosses.getActiveApexRank(), 1);
        checkEq("T10W: Post-campaign Apex-I Valkyrie scales HP to 450 (125%)", getStaticInt(RebornBosses.class, "bossMaxHp"), 450);
        check("T10X: Post-campaign Apex-I HUD title is 'VALKYRIE [APEX-I]'",
                "VALKYRIE [APEX-I]".equals(RebornBosses.getActiveHudTitle()));
    }

    public static void main(String[] args) throws Exception {
        testRegisterPlayerThrownObjAndModuleCaps();
        testCraterSlamBonusBypassesHitIFrames();
        testNightshadeMirageNeverNerfsHeavyThrow();
        testIcarusNoShatterBypassAndOncePerCastCap();
        testSameCastMultiTickBypassesHitIFrames();
        testBossCruiseSpeedCaps();
        testLeash120mAndUndergroundPausePreservesHp();
        testApexIVAndVHealOrbCap();
        testPirateJammerContinuousTurnScaling();
        testIntraCampaignRematchFlow();

        System.out.println("=== V9BossesAndJammerTest SUMMARY: " + passed + " PASS / " + failed + " FAIL ===");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
