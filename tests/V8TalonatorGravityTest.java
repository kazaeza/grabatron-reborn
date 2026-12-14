package com.fgol.game;

import com.fgol.lib.sys.FixedPoint;
import com.fgol.lib.sys.VecMath;
import com.fgol.reborn.CampaignManager;
import com.fgol.reborn.RebornShipSystems;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.Vector;

/**
 * Grabatron: REBORN v8 Track 1 Real-Bytecode JVM Verification Suite.
 * Proves:
 *   1. Talonator Gravity Well direct non-1-shot Anti-Air Lockdown (ObjArmyHelicopter & ObjPlane <= 3 hits/cast even at Reactor Core Lv.4 5.6s!)
 *   2. Talonator Gravity Well Orbital Anti-Air Flak Slingshot (orbiting cars launch @ 58..66 m/s along lead vector + homing curve!)
 *   3. Talonator Gravity Well Enemy Rocket Hijack (24m capture, isHeatSeeking=false, ignoreObjID=player.uid, collideTypeFlags=-1, skips subType 7)
 *   4. Talonator Gravity Well Final Implosion Slam (52 m/s downward ground slam when no air/boss nearby, air cap untouched)
 *   5. Talonator Passives: Magnetic Companion Tether (<=2 loose cars within 9.5m launched in volley) + Magnetic AA Throw Curve Assist
 *   6. Barrier Overload Integration (fast claw throw >=18 m/s + Tactical Modules cleanly call CampaignManager.tryOverloadBarrierAt)
 *   7. v8 Anti-Grind Economy Recalibration (88k Solaris-0, 65 exact upgrade pips, Trade-In Discounts, lossless save migration)
 */
public final class V8TalonatorGravityTest {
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

    private static void setStaticField(Class<?> cls, String name, Object val) throws Exception {
        Field f = cls.getDeclaredField(name);
        f.setAccessible(true);
        f.set(null, val);
    }

    private static Object getStaticField(Class<?> cls, String name) throws Exception {
        Field f = cls.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(null);
    }

    private static void initFixedPointAndEnv() {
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
        if (AnimData.animSets != null && AnimData.animSets.length > 160 && AnimData.animSets[160] == null) {
            AnimData.animSets[160] = new com.fgol.lib.gfx.ImageSequence[8];
        }
    }

    private static void patchUpgradesToV8() throws Exception {
        setStaticField(ScreenUpgrades.class, "shipUnlocked", ShipBridge.buildShipUnlocked());
        setStaticField(ScreenUpgrades.class, "weaponUnlocked", ShipBridge.buildWeaponUnlocked());
        setStaticField(ScreenUpgrades.class, "shipUpgrades", ShipBridge.buildShipUpgrades());
        setStaticField(ScreenUpgrades.class, "cShipCosts", ShipBridge.buildShipCosts());
        setStaticField(ScreenUpgrades.class, "cWeaponCosts", ShipBridge.buildWeaponCosts());
        setStaticField(ScreenUpgrades.class, "cPowerupCosts", ShipBridge.buildPowerupCosts());
        setStaticField(ScreenUpgrades.class, "cUpgradeCosts", ShipBridge.buildUpgradeCosts());

        int[][] v8Max = ShipBridge.buildMaxUpgrades();
        int[][] v8Min = ShipBridge.buildMinUpgrades();
        for (int s = 0; s < ScreenUpgrades.cMaxUpgrades.length && s < v8Max.length; s++) {
            for (int j = 0; j < 3; j++) {
                ScreenUpgrades.cMaxUpgrades[s][j] = v8Max[s][j];
                ScreenUpgrades.cMinUpgrades[s][j] = v8Min[s][j];
            }
        }
        int[] v8MaxE = ShipBridge.buildMaxEnergy();
        for (int s = 0; s < ScreenUpgrades.cMaxEnergy.length && s < v8MaxE.length; s++) {
            ScreenUpgrades.cMaxEnergy[s] = v8MaxE[s];
        }
        String[][] v8Descs = ShipBridge.buildItemDescs();
        for (int s = 0; s < ScreenUpgrades.strItemDescs.length && s < v8Descs.length; s++) {
            ScreenUpgrades.strItemDescs[s] = v8Descs[s];
        }
        int[][] v8ShipData = ShipBridge.buildShipData();
        for (int s = 0; s < ShipStats.cShipData.length && s < v8ShipData.length; s++) {
            for (int j = 0; j < 3; j++) {
                ShipStats.cShipData[s][j] = v8ShipData[s][j];
            }
        }
        String[] v8ShipDescs = ShipBridge.buildShipDescriptions();
        for (int s = 0; s < ScreenUpgrades.strShipDescritions.length && s < v8ShipDescs.length; s++) {
            ScreenUpgrades.strShipDescritions[s] = v8ShipDescs[s];
        }

        int[] pows = (int[]) getStaticField(ScreenUpgrades.class, "shipPowerups");
        if (pows != null) {
            for (int i = 0; i < pows.length; i++) {
                pows[i] = 0;
            }
        }
        ScreenUpgrades.ship = 0;
        ShipBridge.onExplicitUserResetAll();
    }

    private static void setShipPips(int shipIdx, int spdPips, int shdPips, int magPips) throws Exception {
        int[][] upgrades = (int[][]) getStaticField(ScreenUpgrades.class, "shipUpgrades");
        int[][] minU = ShipBridge.buildMinUpgrades();
        upgrades[shipIdx][0] = minU[shipIdx][0] + spdPips;
        upgrades[shipIdx][1] = minU[shipIdx][1] + shdPips;
        upgrades[shipIdx][2] = minU[shipIdx][2] + magPips;
        int prevShip = ScreenUpgrades.ship;
        ScreenUpgrades.ship = shipIdx;
        ShipBridge.syncUpgradesMirrorForActiveShip();
        ScreenUpgrades.ship = prevShip;
    }

    private static void setReactorCoreLevel(int lv) throws Exception {
        Field f = ShipBridge.class.getDeclaredField("reactorCoreMirror");
        f.setAccessible(true);
        f.setInt(null, lv);
    }

    private static final class TestHeli extends ObjArmyHelicopter {
        int hitsReceived = 0;

        TestHeli(int uid, int x, int y) {
            this.uid = uid;
            this.objType = 8;
            this.objClass = 27;
            this.numHitsToDestroy = 10;
            this.numDamageHits = 0;
            this.dying = false;
            this.deleted = false;
            this.onScreen = true;
            this.tryToShoot = true;
            this.attackBurstOn = true;
            this.fpFrontGunShotTimer = 0;
            this.fpMissileShotTimer = 0;
            this.fpAttackBurstTimer = 131072;
            this.fpPos = new int[] { x, y };
            this.fpVel = new int[] { 0, 0 };
            this.fpAIDesiredPos = new int[] { x, y - (6 << 16) };
            this.fpMaxYPosToAvoidGround = y + (10 << 16);
        }

        @Override
        public void requestDelete() {
            this.deleted = true;
        }

        @Override
        public void inflictPointDamage(int damage, boolean b1, boolean b2, boolean b3, int[] pos) {
            int hits = damage >> 22;
            if (hits < 1 && damage > 0) {
                hits = 1;
            }
            hitsReceived += hits;
            this.numDamageHits += hits;
            if (this.numDamageHits >= this.numHitsToDestroy) {
                this.dying = true;
                this.deleted = true;
            }
        }
    }

    private static final class TestPlane extends ObjPlane {
        int hitsReceived = 0;

        TestPlane(int uid, int x, int y, int vx) {
            this.uid = uid;
            this.objType = 9;
            this.objClass = 21;
            this.numHitsToDestroy = 10;
            this.numDamageHits = 0;
            this.forceExplode = false;
            this.deleted = false;
            this.onScreen = true;
            this.fpMaxSpeed = 1638400; // 25 m/s
            this.fpPos = new int[] { x, y };
            this.fpVel = new int[] { vx, 0 };
        }

        @Override
        public void initNewObj() {
        }

        @Override
        public void requestDelete() {
            this.deleted = true;
        }

        @Override
        public void inflictPointDamage(int damage, boolean b1, boolean b2, boolean b3, int[] pos) {
            int hits = damage >> 22;
            if (hits < 1 && damage > 0) {
                hits = 1;
            }
            hitsReceived += hits;
            this.numDamageHits += hits;
            if (this.numDamageHits >= this.numHitsToDestroy) {
                this.forceExplode = true;
                this.deleted = true;
            }
        }
    }

    private static final class TestCar extends ObjInteractive {
        int hitsReceived = 0;

        TestCar(int uid, int x, int y, int massFp) {
            this.uid = uid;
            this.objType = 4;
            this.objClass = 3;
            this.collideType = 3;
            this.fpMass = massFp;
            this.numHitsToDestroy = 6;
            this.deleted = false;
            this.onScreen = true;
            this.fpPos = new int[] { x, y };
            this.fpVel = new int[] { 0, 0 };
        }

        @Override
        public void wakeFromRest() {
        }

        @Override
        public void requestDelete() {
            this.deleted = true;
        }

        @Override
        public void inflictPointDamage(int damage, boolean b1, boolean b2, boolean b3, int[] pos) {
            int hits = damage >> 22;
            if (hits < 1 && damage > 0) {
                hits = 1;
            }
            hitsReceived += hits;
            this.numDamageHits += hits;
        }
    }

    private static final class TestInfantry extends ObjInteractive {
        int hitsReceived = 0;

        TestInfantry(int uid, int x, int y) {
            this.uid = uid;
            this.objType = 2;
            this.objClass = 12;
            this.collideType = 3;
            this.fpMass = 32768;
            this.numHitsToDestroy = 8;
            this.deleted = false;
            this.onScreen = true;
            this.fpPos = new int[] { x, y };
            this.fpVel = new int[] { 0, 0 };
        }

        @Override
        public void requestDelete() {
            this.deleted = true;
        }

        @Override
        public void inflictPointDamage(int damage, boolean b1, boolean b2, boolean b3, int[] pos) {
            int hits = damage >> 22;
            if (hits < 1 && damage > 0) {
                hits = 1;
            }
            hitsReceived += hits;
            this.numDamageHits += hits;
        }
    }

    private static final class TestRocket extends ObjRocket {
        TestRocket(int uid, int subType, int x, int y, int vx, int vy, int ignoreUid) {
            this.uid = uid;
            this.objType = 6;
            this.objClass = 11;
            this.subType = subType;
            this.isHeatSeeking = true;
            this.ignoreObjID = ignoreUid;
            this.collideTypeFlags = ObjPlane.cCollideMask; // -769 (vanilla strips aircraft collide bits!)
            this.fpPropelTime = 32768;
            this.deleted = false;
            this.onScreen = true;
            this.fpPos = new int[] { x, y };
            this.fpVel = new int[] { vx, vy };
        }

        @Override
        public void requestDelete() {
            this.deleted = true;
        }
    }

    private static ObjPlayer setupTalonatorWorld(GameLogic gl, Vector<GameObj> objs, int playerX, int playerY) throws Exception {
        ScreenUpgrades.ship = 0;
        ScreenUpgrades.shipUnlocked[RebornShipSystems.SHIP_TALONATOR] = true;
        ScreenUpgrades.weaponUnlocked[RebornShipSystems.SHIP_TALONATOR] = true;
        // Instantiate RebornShipSystems while ship==0 (safe against unpatched MissileWeapon.cNumMissiles len 5)
        RebornShipSystems sys = new RebornShipSystems();
        ScreenUpgrades.ship = RebornShipSystems.SHIP_TALONATOR;
        ShipBridge.syncUpgradesMirrorForActiveShip();

        gl.gameState = 2;
        GameScreen.game = gl;
        GameApp.fp_deltatime = 1092; // 60 fps
        World w = new World();
        w.vecObjectList = objs;
        GameLogic.world = w;
        GameObj.game = gl;

        ObjPlayer p = new ObjPlayer();
        p.uid = 100;
        p.fpPos = new int[] { playerX, playerY };
        p.fpVel = new int[] { 0, 0 };
        p.fpPosClaw = new int[] { playerX, playerY + 131072 };
        p.fpPosClawGrab = new int[] { playerX, playerY + 131072 };
        p.fpVelClaw = new int[] { 0, 0 };
        p.fpMovementSpeedFast = 1966080;
        p.fpMaxHealth = 240 << 16;
        p.fpHealth = 240 << 16;
        p.crashState = 0;
        p.losingLastLife = false;
        p.facingRight = true;
        p.weapon = sys;
        GameLogic.player = p;

        RebornShipSystems.resetAll(); // Fresh run grants 1 free Capacitor charge!
        return p;
    }

    private static double dotNorm(int ax, int ay, int bx, int by) {
        double al = Math.hypot((double) ax, (double) ay);
        double bl = Math.hypot((double) bx, (double) by);
        if (al < 1e-6 || bl < 1e-6) {
            return 0.0;
        }
        return (((double) ax * (double) bx) + ((double) ay * (double) by)) / (al * bl);
    }

    private static void integrateObj(GameObj obj, int dt) {
        if (obj == null || obj.deleted || obj.fpPos == null || obj.fpVel == null) {
            return;
        }
        obj.fpPos[0] += (int) ((((long) obj.fpVel[0]) * (long) dt) >> 16);
        obj.fpPos[1] += (int) ((((long) obj.fpVel[1]) * (long) dt) >> 16);
    }

    // =========================================================================
    // TEST 1: DIRECT NON-1-SHOT ANTI-AIR LOCKDOWN (HELICOPTER + PLANE)
    // =========================================================================
    private static void test1_DirectAntiAirLockdownNonOneShot() throws Exception {
        System.out.println("-- Test 1: Direct Anti-Air Lockdown (Non-1-Shot <=3 hits/cast even at Reactor Core Lv.4 5.6s) --");
        setReactorCoreLevel(0);
        checkEq("T1.1 Reactor Core Lv.0 vortex duration = 4.20s (275251 FP)",
            RebornShipSystems.getEffectiveVortexDurationFP(), 275251);
        setReactorCoreLevel(4);
        checkEq("T1.2 Reactor Core Lv.4 vortex duration = 5.60s (367003 FP)",
            RebornShipSystems.getEffectiveVortexDurationFP(), 367003);

        GameLogic gl = new GameLogic();
        Vector<GameObj> objs = new Vector<GameObj>();
        int px = 200 << 16;
        int py = 50 << 16;
        ObjPlayer p = setupTalonatorWorld(gl, objs, px, py);
        objs.add(p);

        // Place Army Helicopter 12m right & 6m above vortexCenter (inside 28m pull radius)
        TestHeli heli = new TestHeli(200, px + (12 << 16), py - (2 << 16));
        int initHeliY = heli.fpPos[1];
        int initAiDesY = heli.fpAIDesiredPos[1];
        // Place Fighter Jet 14m left & 4m above vortexCenter
        TestPlane plane = new TestPlane(201, px - (14 << 16), py, 1638400); // 25 m/s right
        objs.add(heli);
        objs.add(plane);

        check("T1.3 Talonator Gravity Well fires cleanly", RebornShipSystems.tryFireModuleFromGamepad());
        check("T1.4 Gravity Well is active", RebornShipSystems.isGravityWellActive());

        boolean sawJammed = false;
        boolean sawWobble = false;
        boolean sawPlaneDrag = false;
        // Tick 390 frames (6.5s @ 60fps > full 5.60s + 0.45s pop!)
        for (int f = 0; f < 390; f++) {
            RebornShipSystems.process(gl);
            if (f == 15) {
                sawJammed = !heli.tryToShoot && !heli.attackBurstOn
                    && heli.fpFrontGunShotTimer >= 65536 && heli.fpMissileShotTimer >= 65536;
                sawWobble = (heli.fpRot != 0) && (plane.fpRot != 0);
                sawPlaneDrag = (plane.fpVel[1] > 0) && (plane.fpVel[0] < 1638400);
            }
        }

        check("T1.5 Helicopter guns/missiles/burst jammed (tryToShoot=false, timers >= 1.0s)", sawJammed);
        check("T1.6 Helicopter & Plane visible gravity tilt wobble applied", sawWobble);
        check("T1.7 Helicopter fpAIDesiredPos biased downward toward vortex", heli.fpAIDesiredPos[1] > initAiDesY);
        check("T1.8 Helicopter fpPos pulled downward (above ground floor)",
            heli.fpPos[1] > initHeliY && heli.fpPos[1] <= heli.fpMaxYPosToAvoidGround);
        check("T1.9 Plane dragged off-axis vertically & horizontal speed bled", sawPlaneDrag);
        checkEq("T1.10 HARD NON-1-SHOT CAP: Helicopter took EXACTLY 3 crunch hits across full 5.6s + pop", heli.hitsReceived, 3);
        check("T1.11 Helicopter survived full cast (!deleted && !dying, 7/10 HP left)", !heli.deleted && !heli.dying);
        checkEq("T1.12 HARD NON-1-SHOT CAP: Plane took EXACTLY 3 crunch hits across full 5.6s + pop", plane.hitsReceived, 3);
        check("T1.13 Plane survived full cast (!deleted && !forceExplode, 7/10 HP left)", !plane.deleted && !plane.forceExplode);
        check("T1.14 Gravity Well cleanly deactivated after 5.6s + 0.45s pop", !RebornShipSystems.isGravityWellActive());
        checkEq("T1.15 Air locked pool cleanly cleared after cast", RebornShipSystems.getGravityWellAirLockedCount(), 0);

        setReactorCoreLevel(0);
    }

    // =========================================================================
    // TEST 2: ORBITAL ANTI-AIR FLAK SLINGSHOT (ORBIT + 58..66 M/S LEAD + HOMING)
    // =========================================================================
    private static void test2_OrbitalFlakSlingshot() throws Exception {
        System.out.println("-- Test 2: Orbital Anti-Air Flak Slingshot (Orbit -> 58..66 m/s Lead Launch -> Homing Curve) --");
        setReactorCoreLevel(0);
        GameLogic gl = new GameLogic();
        Vector<GameObj> objs = new Vector<GameObj>();
        int px = 300 << 16;
        int py = 50 << 16;
        ObjPlayer p = setupTalonatorWorld(gl, objs, px, py);
        objs.add(p);

        TestCar car1 = new TestCar(301, px - (10 << 16), py + (12 << 16), 196608);
        TestCar car2 = new TestCar(302, px + (8 << 16), py + (14 << 16), 196608);
        TestCar car3 = new TestCar(303, px + (15 << 16), py + (10 << 16), 196608);
        // Place helicopter 30m right & 8m above vortexCenter (outside 28m lockdown, inside 42m flak scan!)
        TestHeli heli = new TestHeli(310, px + (30 << 16), py - (4 << 16));
        heli.fpVel[0] = 524288; // moving 8 m/s right so lead prediction is exercised
        objs.add(car1);
        objs.add(car2);
        objs.add(car3);
        objs.add(heli);

        check("T2.1 Gravity Well activated", RebornShipSystems.tryFireModuleFromGamepad());

        // Tick 10 frames (~0.17s): all 3 cars captured into orbit and swirling!
        for (int f = 0; f < 10; f++) {
            RebornShipSystems.process(gl);
            integrateObj(car1, 1092);
            integrateObj(car2, 1092);
            integrateObj(car3, 1092);
        }
        checkEq("T2.2 All 3 ground cars captured into swirling orbital ring", RebornShipSystems.getGravityWellPulledCount(), 3);
        check("T2.3 Orbiting cars lifted with strong orbital velocity (> 8 m/s)", VecMath.len2d(car1.fpVel) > (8 << 16));

        // Continue ticking until first flak slingshot fires (~0.30s = frame 18-20)
        TestCar launchedCar = null;
        int launchSpeedFp = 0;
        double launchAimDot = 0.0;
        boolean launchedHomingFlag = false;
        int flakLaunches = 0;
        boolean[] alreadyLaunched = new boolean[3];
        TestCar[] cars = { car1, car2, car3 };

        for (int f = 10; f < 110; f++) {
            RebornShipSystems.process(gl);
            for (int c = 0; c < 3; c++) {
                if (!alreadyLaunched[c] && RebornShipSystems.isThrownObjectFlakHoming(cars[c])) {
                    alreadyLaunched[c] = true;
                    flakLaunches++;
                    int spd = VecMath.len2d(cars[c].fpVel);
                    if (launchedCar == null) {
                        launchedCar = cars[c];
                        launchSpeedFp = spd;
                        launchedHomingFlag = true;
                        launchAimDot = dotNorm(cars[c].fpVel[0], cars[c].fpVel[1],
                            heli.fpPos[0] - cars[c].fpPos[0], heli.fpPos[1] - cars[c].fpPos[1]);
                    }
                }
            }
            integrateObj(car1, 1092);
            integrateObj(car2, 1092);
            integrateObj(car3, 1092);
            integrateObj(heli, 1092);
        }

        check("T2.4 At least 2 orbiting cars slingshot-launched at helicopter", flakLaunches >= 2);
        check("T2.5 Launched car speed in 58..66 m/s (3801088..4325376 FP) [actual=" + (launchSpeedFp / 65536.0) + " m/s]",
            launchSpeedFp >= 3801088 && launchSpeedFp <= 4325376);
        check("T2.6 Launch velocity aimed along lead vector toward helicopter (dot > 0.85) [dot=" + launchAimDot + "]",
            launchAimDot > 0.85);
        check("T2.7 Launched car armed with thrownFlakHoming flag", launchedHomingFlag);
        check("T2.8 Slingshot flak cars actually damaged helicopter via homing impact", heli.hitsReceived >= 4);
    }

    // =========================================================================
    // TEST 3: ENEMY ROCKET HIJACK (24M CAPTURE, RETARGET / OUTWARD, SKIP PLAYER)
    // =========================================================================
    private static void test3_EnemyRocketHijack() throws Exception {
        System.out.println("-- Test 3: Enemy Rocket Hijack (Enemy -> Retarget / Outward, Player subType 7 Untouched) --");
        GameLogic gl = new GameLogic();
        Vector<GameObj> objs = new Vector<GameObj>();
        int px = 400 << 16;
        int py = 50 << 16;
        ObjPlayer p = setupTalonatorWorld(gl, objs, px, py);
        objs.add(p);

        // Scenario A: Enemy rocket inside 24m WITH enemy chopper nearby -> retargets to chopper!
        TestHeli heli = new TestHeli(410, px + (25 << 16), py - (6 << 16));
        TestRocket enemyRkt = new TestRocket(420, 2, px + (10 << 16), py + (6 << 16), -1966080, -327680, heli.uid);
        TestRocket playerRkt = new TestRocket(421, 7, px + (5 << 16), py + (6 << 16), 1966080, 0, p.uid);
        objs.add(heli);
        objs.add(enemyRkt);
        objs.add(playerRkt);

        check("T3.1 Gravity Well activated (Scenario A)", RebornShipSystems.tryFireModuleFromGamepad());
        RebornShipSystems.process(gl);

        check("T3.2 Enemy rocket isHeatSeeking cleared", !enemyRkt.isHeatSeeking);
        checkEq("T3.3 Enemy rocket ignoreObjID set to player.uid (cannot hit Talonator!)", enemyRkt.ignoreObjID, p.uid);
        checkEq("T3.4 Enemy rocket collideTypeFlags restored to -1 (can hit aircraft!)", enemyRkt.collideTypeFlags, -1);
        check("T3.5 Enemy rocket targetObj retargeted to nearest helicopter", enemyRkt.targetObj == heli);
        check("T3.6 Hijacked rocket speed >= 60 m/s", VecMath.len2d(enemyRkt.fpVel) >= 3900000);
        double dotToHeli = dotNorm(enemyRkt.fpVel[0], enemyRkt.fpVel[1],
            heli.fpPos[0] - enemyRkt.fpPos[0], heli.fpPos[1] - enemyRkt.fpPos[1]);
        check("T3.7 Hijacked rocket velocity aimed directly at helicopter (dot > 0.95) [dot=" + dotToHeli + "]", dotToHeli > 0.95);
        check("T3.8 Player missile (subType 7) completely untouched",
            playerRkt.isHeatSeeking && playerRkt.fpVel[0] == 1966080 && playerRkt.fpVel[1] == 0);

        // Scenario B: Enemy rocket inside 24m with NO enemies nearby -> flung cleanly outward away from Talonator!
        Vector<GameObj> objs2 = new Vector<GameObj>();
        ObjPlayer p2 = setupTalonatorWorld(gl, objs2, px, py);
        objs2.add(p2);
        TestRocket loneRkt = new TestRocket(430, 4, px - (12 << 16), py + (4 << 16), 2621440, -131072, 999);
        objs2.add(loneRkt);

        check("T3.9 Gravity Well activated (Scenario B)", RebornShipSystems.tryFireModuleFromGamepad());
        RebornShipSystems.process(gl);

        double outwardDot = dotNorm(loneRkt.fpVel[0], loneRkt.fpVel[1],
            loneRkt.fpPos[0] - p2.fpPos[0], loneRkt.fpPos[1] - p2.fpPos[1]);
        check("T3.10 Lone enemy rocket hijacked & flung outward away from Talonator (dot > 0.95) [dot=" + outwardDot + "]",
            !loneRkt.isHeatSeeking && loneRkt.ignoreObjID == p2.uid && loneRkt.collideTypeFlags == -1 && outwardDot > 0.95);
    }

    // =========================================================================
    // TEST 4: FINAL IMPLOSION SLAM (DOWNWARD 52 M/S GROUND SLAM)
    // =========================================================================
    private static void test4_FinalImplosionGroundSlam() throws Exception {
        System.out.println("-- Test 4: Final Implosion Slam (52 m/s Ground Slam When No Air/Boss Nearby) --");
        setReactorCoreLevel(0);
        GameLogic gl = new GameLogic();
        Vector<GameObj> objs = new Vector<GameObj>();
        int px = 500 << 16;
        int py = 50 << 16;
        ObjPlayer p = setupTalonatorWorld(gl, objs, px, py);
        objs.add(p);

        TestCar car1 = new TestCar(501, px - (6 << 16), py + (8 << 16), 196608);
        TestCar car2 = new TestCar(502, px + (6 << 16), py + (8 << 16), 196608);
        TestInfantry soldier = new TestInfantry(503, px + (5 << 16), py + (10 << 16));
        objs.add(car1);
        objs.add(car2);
        objs.add(soldier);

        check("T4.1 Gravity Well activated", RebornShipSystems.tryFireModuleFromGamepad());
        boolean sawDownwardSlam = false;
        // 4.20s = 252 frames; tick 290 frames to cover full pull + implosion pop + finish
        for (int f = 0; f < 290; f++) {
            RebornShipSystems.process(gl);
            int spd1 = VecMath.len2d(car1.fpVel);
            if (car1.fpVel[1] > (30 << 16) && spd1 >= (48 << 16) && spd1 <= (56 << 16)) {
                sawDownwardSlam = true;
            }
        }
        check("T4.2 Remaining orbiters slammed violently downward @ ~52 m/s at implosion", sawDownwardSlam);
        check("T4.3 Ground infantry inside 22m took 6 implosion shockwave hits", soldier.hitsReceived >= 6);
        check("T4.4 Vortex cleanly finished and cleared orbit pool",
            !RebornShipSystems.isGravityWellActive() && RebornShipSystems.getGravityWellPulledCount() == 0);
    }

    // =========================================================================
    // TEST 5: PASSIVE MAGNETIC COMPANION TETHER + PASSIVE AA THROW CURVE ASSIST
    // =========================================================================
    private static void test5_TalonatorPassives() throws Exception {
        System.out.println("-- Test 5: Talonator Passives (Magnetic Companion Volley + AA Throw Curve Assist) --");
        GameLogic gl = new GameLogic();
        Vector<GameObj> objs = new Vector<GameObj>();
        int px = 600 << 16;
        int py = 50 << 16;
        ObjPlayer p = setupTalonatorWorld(gl, objs, px, py);
        objs.add(p);

        TestCar heldCar = new TestCar(601, px, py + (6 << 16), 196608);
        TestCar comp1 = new TestCar(602, px - (4 << 16), py + (8 << 16), 131072); // inside 9.5m
        TestCar comp2 = new TestCar(603, px + (5 << 16), py + (9 << 16), 131072); // inside 9.5m
        TestCar comp3Extra = new TestCar(604, px + (3 << 16), py + (7 << 16), 131072); // 3rd car inside 9.5m -> cap at 2!
        TestCar farCar = new TestCar(605, px + (16 << 16), py + (6 << 16), 131072); // outside 9.5m
        TestCar abductObj = new TestCar(606, px - (2 << 16), py + (6 << 16), 65536);
        abductObj.isAbductionTarget = true; // must NEVER be tethered!

        objs.add(heldCar);
        objs.add(abductObj);
        objs.add(comp1);
        objs.add(comp2);
        objs.add(comp3Extra);
        objs.add(farCar);

        p.grabbedObj = heldCar;
        RebornShipSystems.process(gl);
        checkEq("T5.1 Magnetic Companion Tether caps at <= 2 loose objType==4 companions",
            RebornShipSystems.getTalonatorCompanionCount(), 2);
        check("T5.2 Abduction target NEVER pulled by companion tether",
            abductObj.fpVel[0] == 0 && abductObj.fpVel[1] == 0);
        check("T5.3 Far car (16m > 9.5m) NOT pulled by companion tether",
            farCar.fpVel[0] == 0 && farCar.fpVel[1] == 0);
        check("T5.4 Tethered companions gained magnetic pull velocity",
            VecMath.len2d(comp1.fpVel) > 0 && VecMath.len2d(comp2.fpVel) > 0);

        // Release/throw heldCar upward-right -> companions must launch in tight volley!
        p.grabbedObj = null;
        heldCar.fpVel[0] = 24 << 16; // 24 m/s right
        heldCar.fpVel[1] = -16 << 16; // 16 m/s up
        RebornShipSystems.onClawRelease(heldCar);

        checkEq("T5.5 Companion pool cleared immediately on claw release", RebornShipSystems.getTalonatorCompanionCount(), 0);
        double dot1 = dotNorm(comp1.fpVel[0], comp1.fpVel[1], heldCar.fpVel[0], heldCar.fpVel[1]);
        double dot2 = dotNorm(comp2.fpVel[0], comp2.fpVel[1], heldCar.fpVel[0], heldCar.fpVel[1]);
        int heldSpd = VecMath.len2d(heldCar.fpVel);
        int c1Spd = VecMath.len2d(comp1.fpVel);
        int c2Spd = VecMath.len2d(comp2.fpVel);
        check("T5.6 Companion 1 launched in tight volley along throw vector (dot > 0.98) [dot=" + dot1 + "]",
            dot1 > 0.98 && c1Spd >= (heldSpd * 85) / 100);
        check("T5.7 Companion 2 launched in tight volley along throw vector (dot > 0.98) [dot=" + dot2 + "]",
            dot2 > 0.98 && c2Spd >= (heldSpd * 85) / 100);
        check("T5.8 Unlinked far car untouched on volley release", farCar.fpVel[0] == 0 && farCar.fpVel[1] == 0);

        // 5b: Passive Magnetic AA Throw Curve Assist!
        Vector<GameObj> objsAA = new Vector<GameObj>();
        ObjPlayer pAA = setupTalonatorWorld(gl, objsAA, px, py);
        objsAA.add(pAA);
        // Heli 24m ahead-above (+16m X, -18m Y)
        TestHeli aaHeli = new TestHeli(620, px + (16 << 16), py - (18 << 16));
        TestCar aaCar = new TestCar(621, px, py, 131072);
        TestCar downCar = new TestCar(622, px, py, 131072);
        objsAA.add(aaHeli);
        objsAA.add(aaCar);
        objsAA.add(downCar);

        // Throw upward-diagonally off-axis (vx=+22 m/s, vy=-10 m/s -> ~30 deg off from heli!)
        aaCar.fpVel[0] = 22 << 16;
        aaCar.fpVel[1] = -10 << 16;
        RebornShipSystems.onClawRelease(aaCar);
        check("T5.9 Upward diagonal Talonator throw arms Passive AA Throw Curve Assist",
            RebornShipSystems.isThrownObjectFlakHoming(aaCar));

        double initialDot = dotNorm(aaCar.fpVel[0], aaCar.fpVel[1],
            aaHeli.fpPos[0] - aaCar.fpPos[0], aaHeli.fpPos[1] - aaCar.fpPos[1]);
        for (int f = 0; f < 10; f++) {
            RebornShipSystems.process(gl);
            integrateObj(aaCar, 1092);
        }
        double curvedDot = dotNorm(aaCar.fpVel[0], aaCar.fpVel[1],
            aaHeli.fpPos[0] - aaCar.fpPos[0], aaHeli.fpPos[1] - aaCar.fpPos[1]);
        check("T5.10 AA Throw Curve Assist visibly bent trajectory toward helicopter (" + initialDot + " -> " + curvedDot + ")",
            curvedDot > initialDot + 0.05);

        // Negative control: downward throw does NOT arm AA Curve Assist!
        downCar.fpVel[0] = 20 << 16;
        downCar.fpVel[1] = 14 << 16; // downward (+Y)
        RebornShipSystems.onClawRelease(downCar);
        check("T5.11 Downward throw does NOT arm AA Throw Curve Assist",
            !RebornShipSystems.isThrownObjectFlakHoming(downCar));
    }

    // =========================================================================
    // TEST 6: BARRIER OVERLOAD INTEGRATION (THROW >=18 M/S + TACTICAL MODULES)
    // =========================================================================
    private static void test6_BarrierOverloadIntegration() throws Exception {
        System.out.println("-- Test 6: Barrier Overload Integration (Fast Throw + Modules -> CampaignManager.tryOverloadBarrierAt) --");
        CampaignManager.resetCampaignDataToEmpty();
        // Set Chapter 2 (index 1) so B2 SAM Wall (tileX=430, REQ_TIER=2, REQ_PWR=30) is LOCKED for Scout (T1, PWR 20) & overload-eligible!
        setStaticField(CampaignManager.class, "chapter", Integer.valueOf(CampaignManager.CH_2_IRON_CANYON));
        setStaticField(CampaignManager.class, "stageIndex", Integer.valueOf(CampaignManager.STAGE_2A));

        ScreenUpgrades.ship = 0;
        ScreenUpgrades.shipUnlocked[0] = true;
        ScreenUpgrades.weaponUnlocked[0] = true;
        ShipBridge.syncUpgradesMirrorForActiveShip();

        check("T6.1 SAM Wall Barrier (B2, tileX=430) starts locked for Scout (T1, PWR 20 < 30)",
            CampaignManager.isBarrierLockedForCurrentShip(CampaignManager.BARRIER_B2_SAM_WALL));
        check("T6.2 SAM Wall Barrier (B2) is chapter-eligible for Overload Breach",
            CampaignManager.canOverloadBarrier(CampaignManager.BARRIER_B2_SAM_WALL));
        checkEq("T6.3 Initial B2 overload hits = 0",
            CampaignManager.getBarrierOverloadHits(CampaignManager.BARRIER_B2_SAM_WALL), 0);

        GameLogic gl = new GameLogic();
        Vector<GameObj> objs = new Vector<GameObj>();
        int b2WorldX = CampaignManager.BARRIER_TILE_X[CampaignManager.BARRIER_B2_SAM_WALL] << 20;
        int worldY = 50 << 16;
        ObjPlayer p = setupTalonatorWorld(gl, objs, b2WorldX - (4 << 16), worldY);
        ScreenUpgrades.ship = 0;
        ShipBridge.syncUpgradesMirrorForActiveShip();
        RebornShipSystems.resetAll();
        objs.add(p);

        // Hit #1 via fast claw throw (>= 18 m/s) right near B2!
        TestCar fastCar = new TestCar(701, b2WorldX - (4 << 16), worldY, 131072);
        fastCar.fpVel[0] = 24 << 16; // 24 m/s >= 18 m/s
        fastCar.fpVel[1] = 0;
        RebornShipSystems.onClawRelease(fastCar);
        checkEq("T6.4 Fast claw throw (>=18 m/s) registers Barrier Overload 1/3",
            CampaignManager.getBarrierOverloadHits(CampaignManager.BARRIER_B2_SAM_WALL), 1);

        // Clear 450ms barrier overload ICD cleanly
        int[] cdArr = (int[]) getStaticField(CampaignManager.class, "barrierOverloadCdMs");
        cdArr[CampaignManager.BARRIER_B2_SAM_WALL] = 0;

        // Hit #2 via EMP Tactical Module activation near B2!
        check("T6.5 Scout EMP module fires near B2", RebornShipSystems.tryFireModuleFromGamepad());
        checkEq("T6.6 EMP Tactical Module registers Barrier Overload 2/3",
            CampaignManager.getBarrierOverloadHits(CampaignManager.BARRIER_B2_SAM_WALL), 2);

        // Clear 450ms ICD and deliver 3rd overload via fast claw throw -> PERMANENT BREACH!
        cdArr[CampaignManager.BARRIER_B2_SAM_WALL] = 0;
        TestCar finisherCar = new TestCar(702, b2WorldX - (3 << 16), worldY, 131072);
        finisherCar.fpVel[0] = 26 << 16;
        finisherCar.fpVel[1] = 0;
        RebornShipSystems.onClawRelease(finisherCar);
        check("T6.7 3rd Overload hit PERMANENTLY BREACHES SAM Wall Barrier (B2)!",
            !CampaignManager.isBarrierLockedForCurrentShip(CampaignManager.BARRIER_B2_SAM_WALL));
    }

    // =========================================================================
    // TEST 7: V8 ANTI-GRIND ECONOMY RECALIBRATION & LOSSLESS SAVE MIGRATION
    // =========================================================================
    private static void test7_V8EconomyAndSaves() throws Exception {
        System.out.println("-- Test 7: v8 Anti-Grind Economy Recalibration, Trade-In Discounts, ASCII & Saves --");
        patchUpgradesToV8();

        checkEq("T7.1 SHIP6_COST_BASE = 88000", ((Integer) getStaticField(ShipBridge.class, "SHIP6_COST_BASE")).intValue(), 88000);
        int[] expectedShips = { 0, 3200, 9500, 20000, 38000, 88000 };
        int[] actualShips = ShipBridge.buildShipCosts();
        for (int i = 0; i < 6; i++) {
            checkEq("T7.2 Ship cost[" + i + "]", actualShips[i], expectedShips[i]);
        }
        int[] expectedWeps = { 400, 900, 1600, 2800, 4800, 9500 };
        int[] actualWeps = ShipBridge.buildWeaponCosts();
        for (int i = 0; i < 6; i++) {
            checkEq("T7.3 Weapon cost[" + i + "]", actualWeps[i], expectedWeps[i]);
        }

        int[][][] upg = ShipBridge.buildUpgradeCosts();
        int[][] minU = ShipBridge.buildMinUpgrades();
        int[][] maxU = ShipBridge.buildMaxUpgrades();
        int[] expectedPipCounts = { 9, 10, 11, 11, 12, 12 };
        int[] expectedShipUpgSums = { 4900, 11450, 19600, 31200, 57650, 120200 };
        int grandPips = 0;
        int grandSum = 0;
        for (int s = 0; s < 6; s++) {
            int sPips = 0;
            int sSum = 0;
            for (int j = 0; j < 3; j++) {
                checkEq("T7.4 Pips length parity ship=" + s + " stat=" + j,
                    upg[s][j].length, maxU[s][j] - minU[s][j]);
                sPips += upg[s][j].length;
                for (int k = 0; k < upg[s][j].length; k++) {
                    sSum += upg[s][j][k];
                }
            }
            checkEq("T7.5 Ship " + s + " total pips", sPips, expectedPipCounts[s]);
            checkEq("T7.6 Ship " + s + " upgrade crystal sum", sSum, expectedShipUpgSums[s]);
            grandPips += sPips;
            grandSum += sSum;
        }
        checkEq("T7.7 Total fleet upgrade pips = 65", grandPips, 65);
        checkEq("T7.8 Total fleet upgrade crystal sum = 245000", grandSum, 245000);

        // Trade-In Discount verification on Ship #6 (88,000 base): 0% -> 88,000; 15% -> 74,800; 28% -> 63,350
        checkEq("T7.9 Solaris-0 0% Trade-In cost = 88000", ShipBridge.getEffectiveShipCost(5), 88000);
        setShipPips(4, 2, 2, 2); // 6/12 = 50% on XenoClaw -> 15% Trade-In
        checkEq("T7.10 Solaris-0 15% Trade-In discount", ShipBridge.getTradeInDiscountPct(5), 15);
        checkEq("T7.11 Solaris-0 15% Trade-In cost = 74800", ShipBridge.getEffectiveShipCost(5), 74800);
        setShipPips(4, 4, 4, 4); // 12/12 = 100% on XenoClaw -> 28% Trade-In
        checkEq("T7.12 Solaris-0 28% Trade-In discount", ShipBridge.getTradeInDiscountPct(5), 28);
        checkEq("T7.13 Solaris-0 28% Trade-In cost = 63350", ShipBridge.getEffectiveShipCost(5), 63350);

        // Strict ASCII check on Talonator Hangar descriptions
        String[] descs = ShipBridge.buildShipDescriptions();
        check("T7.14 Talonator Hangar desc updated & mentions GRAVITY/AA",
            descs[3].contains("GRAVITY") && descs[3].contains("AA"));
        String[] modDescs = (String[]) getStaticField(ShipBridge.class, "MODULE_SHORT_DESCS");
        String modDesc = modDescs[3];
        check("T7.15 Talonator module short desc mentions ORBITAL FLAK & AIR LOCKDOWN",
            modDesc.contains("ORBITAL FLAK") && modDesc.contains("AIR LOCKDOWN"));

        // Lossless 5-ship & 6-ship save roundtrip + corruption guard
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);
        dos.writeInt(3); // savedShip = Talonator
        dos.writeInt(6);
        for (int i = 0; i < 6; i++) {
            dos.writeBoolean(i <= 3);
        }
        dos.writeInt(6);
        for (int i = 0; i < 6; i++) {
            dos.writeInt(3);
            for (int j = 0; j < 3; j++) {
                dos.writeInt(minU[i][j] + (i == 3 ? 2 : 0));
            }
        }
        dos.writeInt(3);
        dos.writeInt(1);
        dos.writeInt(0);
        dos.writeInt(2); // Reactor Core Lv.2
        dos.writeInt(5);
        for (int i = 0; i < 5; i++) {
            dos.writeBoolean(i > 0);
        }
        dos.writeInt(0);
        dos.flush();

        int[][] upgOut = (int[][]) getStaticField(ScreenUpgrades.class, "shipUpgrades");
        int[] powOut = (int[]) getStaticField(ScreenUpgrades.class, "shipPowerups");
        ShipBridge.loadDataSafe(new DataInputStream(new ByteArrayInputStream(baos.toByteArray())), upgOut, powOut);
        checkEq("T7.16 Lossless 6-ship save restored active ship = Talonator (3)", ScreenUpgrades.ship, 3);
        checkEq("T7.17 Lossless 6-ship save restored Talonator stat pips = 6", ShipBridge.getShipBoughtPips(3), 6);
        checkEq("T7.18 Lossless 6-ship save restored Reactor Core Lv.2", ShipBridge.getReactorCoreLevel(), 2);

        // Corrupt ship count (99 > 64) MUST throw IOException!
        ByteArrayOutputStream bad = new ByteArrayOutputStream();
        DataOutputStream bdos = new DataOutputStream(bad);
        bdos.writeInt(0);
        bdos.writeInt(99);
        boolean threw = false;
        try {
            ShipBridge.loadDataSafe(new DataInputStream(new ByteArrayInputStream(bad.toByteArray())), upgOut, powOut);
        } catch (IOException expected) {
            threw = true;
        }
        check("T7.19 Corrupt save ship count (>64) throws IOException for backup recovery", threw);
    }

    public static void main(String[] args) throws Exception {
        initFixedPointAndEnv();
        patchUpgradesToV8();

        test1_DirectAntiAirLockdownNonOneShot();
        test2_OrbitalFlakSlingshot();
        test3_EnemyRocketHijack();
        test4_FinalImplosionGroundSlam();
        test5_TalonatorPassives();
        test6_BarrierOverloadIntegration();
        test7_V8EconomyAndSaves();

        System.out.println("====================================================");
        System.out.println("V8TalonatorGravityTest RESULT: " + passed + "/" + (passed + failed) + " PASS (failed=" + failed + ")");
        System.out.println("====================================================");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
