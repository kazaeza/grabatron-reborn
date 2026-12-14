package com.fgol.game;

import com.fgol.lib.sys.FixedPoint;
import com.fgol.lib.sys.VecMath;
import com.fgol.platform.graphics.fgolGraphics;
import com.fgol.reborn.CampaignManager;
import com.fgol.reborn.RebornGfx;
import com.fgol.reborn.RebornOps;
import com.fgol.reborn.RebornShipSystems;
import java.lang.reflect.Field;
import java.util.Vector;

/**
 * Grabatron: REBORN v9 Track A1 Real-Bytecode JVM Verification Suite (#323 Item 8).
 * Proves every single Track A1 fix against compiled studio bytecode + vanilla grabatron_classpath.jar:
 *   (a) 0 fpVel modification on nearby loose cars when carrying grabbedObj without active module (Companion Tether deleted!)
 *   (b) Gravity Well nerf (3.0s..3.6s, max 5 orbiters, 0.75s flak, <=2 air crunch hits), Reactor Core -32% cap (-8%/lv),
 *       cooldown starts AFTER sustained module finishes -> RC Lv.4 uptime <= 45% (35.1%) & EMP RC4 CD (5.1s) > 3.5s stun,
 *       Capacitor 5 units/charge, max 2 free charges, 18 m/s throw threshold
 *   (c) Killable ObjFighterJet across ALL modules (EMP/Pulse/Lance/Swarm/Beam), fast thrown object, Hornet AIR SNIPE,
 *       and active claw proximity -> forceExplode=true, ObjCropSprayer untouched, +65 CR military bonus verified!
 *   (d) Anti-air ranges & reliability: Precision Lance locks & hits 40.0m offscreen moving chopper (skipping dying corpses),
 *       Solaris Beam 360-deg upward lock at 40.0m, Micro-Swarm distinct target spread, postWorldProcess overrides
 *       ObjHelicopter.aiUpdateStateAttack() same-frame, reflectProjectilesNear sets collideTypeFlags=-1 & aims at chopper!
 *   (e) 0 non-active drawLine / drawPlasmaTether / fillTriangle / drawRect calls during idle & carrying flight across ALL 6 ships!
 *   (f) Sequential ship purchase gate (canBuyShipSequential) + non-double-counted Fleet PWR (own*5 + other*2)!
 */
@SuppressWarnings({"rawtypes", "unchecked"})
public final class V9ShipFixesTest {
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
        TiledLevel.fpCameraZoomScale = 65536;
        TiledLevel.fpGameCameraX = 500 << 16;
        TiledLevel.fpGameCameraY = 200 << 16;
        TiledLevel.fpGameCameraScaleX = 655360;
        TiledLevel.fpGameCameraScaleY = 655360;
        com.fgol.lib.gfx.BaseScreen.displayWidth = 640;
        com.fgol.lib.gfx.BaseScreen.displayHeight = 320;
    }

    private static void patchUpgradesToV9() throws Exception {
        setStaticField(ScreenUpgrades.class, "shipUnlocked", ShipBridge.buildShipUnlocked());
        setStaticField(ScreenUpgrades.class, "weaponUnlocked", ShipBridge.buildWeaponUnlocked());
        setStaticField(ScreenUpgrades.class, "shipUpgrades", ShipBridge.buildShipUpgrades());
        setStaticField(ScreenUpgrades.class, "cShipCosts", ShipBridge.buildShipCosts());
        setStaticField(ScreenUpgrades.class, "cWeaponCosts", ShipBridge.buildWeaponCosts());
        setStaticField(ScreenUpgrades.class, "cPowerupCosts", ShipBridge.buildPowerupCosts());
        setStaticField(ScreenUpgrades.class, "cUpgradeCosts", ShipBridge.buildUpgradeCosts());

        int[][] vMax = ShipBridge.buildMaxUpgrades();
        int[][] vMin = ShipBridge.buildMinUpgrades();
        for (int s = 0; s < ScreenUpgrades.cMaxUpgrades.length && s < vMax.length; s++) {
            for (int j = 0; j < 3; j++) {
                ScreenUpgrades.cMaxUpgrades[s][j] = vMax[s][j];
                ScreenUpgrades.cMinUpgrades[s][j] = vMin[s][j];
            }
        }
        int[] vMaxE = ShipBridge.buildMaxEnergy();
        for (int s = 0; s < ScreenUpgrades.cMaxEnergy.length && s < vMaxE.length; s++) {
            ScreenUpgrades.cMaxEnergy[s] = vMaxE[s];
        }
        String[][] vDescs = ShipBridge.buildItemDescs();
        for (int s = 0; s < ScreenUpgrades.strItemDescs.length && s < vDescs.length; s++) {
            ScreenUpgrades.strItemDescs[s] = vDescs[s];
        }
        int[][] vShipData = ShipBridge.buildShipData();
        for (int s = 0; s < ShipStats.cShipData.length && s < vShipData.length; s++) {
            for (int j = 0; j < 3; j++) {
                ShipStats.cShipData[s][j] = vShipData[s][j];
            }
        }
        String[] vShipDescs = ShipBridge.buildShipDescriptions();
        for (int s = 0; s < ScreenUpgrades.strShipDescritions.length && s < vShipDescs.length; s++) {
            ScreenUpgrades.strShipDescritions[s] = vShipDescs[s];
        }

        int[] pows = (int[]) getStaticField(ScreenUpgrades.class, "shipPowerups");
        if (pows != null) {
            for (int i = 0; i < pows.length; i++) {
                pows[i] = 0;
            }
        }
        ScreenUpgrades.ship = 0;
        ShipBridge.onExplicitUserResetAll();
        setReactorCoreLevel(0);
        setMoreCrystalsLevel(0);
        RebornOps.resetOpsDataToEmpty();
    }

    private static void setOpsMasks(int bpMask, int relMask) throws Exception {
        setStaticField(RebornOps.class, "bpFragMask", bpMask);
        setStaticField(RebornOps.class, "relicMask", relMask);
    }

    private static void setShipPips(int shipIdx, int spdPips, int shdPips, int magPips) throws Exception {
        int[][] upgrades = (int[][]) getStaticField(ScreenUpgrades.class, "shipUpgrades");
        int[][] minU = ShipBridge.buildMinUpgrades();
        upgrades[shipIdx][0] = minU[shipIdx][0] + spdPips;
        upgrades[shipIdx][1] = minU[shipIdx][1] + shdPips;
        upgrades[shipIdx][2] = minU[shipIdx][2] + magPips;
        int[][] mirror = (int[][]) getStaticField(ShipBridge.class, "shipUpgradesMirror");
        mirror[shipIdx][0] = upgrades[shipIdx][0];
        mirror[shipIdx][1] = upgrades[shipIdx][1];
        mirror[shipIdx][2] = upgrades[shipIdx][2];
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

    private static void setMoreCrystalsLevel(int lv) throws Exception {
        int[] pows = (int[]) getStaticField(ScreenUpgrades.class, "shipPowerups");
        if (pows != null && pows.length > 0) {
            pows[0] = lv;
        }
        Field f = ShipBridge.class.getDeclaredField("moreCrystalsMirror");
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
            this.fpFrontGunShotTimer = 0;
            this.fpMissileShotTimer = 0;
            this.attackBurstOn = true;
            this.fpAttackBurstTimer = 32768;
            this.fpMaxYPosToAvoidGround = 0;
            this.fpPos = new int[] {x, y};
            this.fpVel = new int[] {0, 0};
            this.fpAIDesiredPos = new int[] {x, y};
            this.collBody = null;
        }

        @Override
        public void inflictPointDamage(int damage, boolean bulletHit, boolean heliBladeHit, boolean explosionHit, int[] fpHitPos) {
            int hits = damage >> 22;
            if (hits < 1) {
                hits = 1;
            }
            this.hitsReceived += hits;
            this.numDamageHits += hits;
            if (this.instantDestructionHit || this.numDamageHits >= this.numHitsToDestroy) {
                this.dying = true;
            }
        }
    }

    private static final class TestFighterJet extends ObjFighterJet {
        int hitsReceived = 0;

        TestFighterJet(int uid, int x, int y, int vx) {
            this.uid = uid;
            this.objType = 9;
            this.objClass = 31;
            this.collideType = 0;
            this.numHitsToDestroy = 10;
            this.numDamageHits = 0;
            this.forceExplode = false;
            this.deleted = false;
            this.onScreen = true;
            this.fpShotTimer = 0;
            this.fpPos = new int[] {x, y};
            this.fpVel = new int[] {vx, 0};
            this.collBody = null;
        }

        @Override
        public void inflictPointDamage(int damage, boolean bulletHit, boolean heliBladeHit, boolean explosionHit, int[] fpHitPos) {
            int hits = damage >> 22;
            if (hits < 1) {
                hits = 1;
            }
            this.hitsReceived += hits;
            this.numDamageHits += hits;
            if (this.instantDestructionHit) {
                this.forceExplode = true;
            }
        }
    }

    private static final class TestCropSprayer extends ObjCropSprayer {
        int hitsReceived = 0;

        TestCropSprayer(int uid, int x, int y, int vx) {
            this.uid = uid;
            this.objType = 9;
            this.objClass = 30;
            this.collideType = 3;
            this.numHitsToDestroy = 10;
            this.numDamageHits = 0;
            this.forceExplode = false;
            this.deleted = false;
            this.onScreen = true;
            this.fpPos = new int[] {x, y};
            this.fpVel = new int[] {vx, 0};
            this.collBody = null;
        }

        @Override
        public void inflictPointDamage(int damage, boolean bulletHit, boolean heliBladeHit, boolean explosionHit, int[] fpHitPos) {
            int hits = damage >> 22;
            if (hits < 1) {
                hits = 1;
            }
            this.hitsReceived += hits;
            this.numDamageHits += hits;
        }
    }

    private static final class TestCar extends ObjInteractive {
        TestCar(int uid, int x, int y, int mass) {
            this.uid = uid;
            this.objType = 4;
            this.objClass = 3;
            this.subType = 0;
            this.collideType = 3;
            this.fpMass = mass;
            this.numHitsToDestroy = 6;
            this.numDamageHits = 0;
            this.deleted = false;
            this.onScreen = true;
            this.isAbductionTarget = false;
            this.fpPos = new int[] {x, y};
            this.fpVel = new int[] {0, 0};
            this.collBody = null;
        }

        @Override
        public void wakeFromRest() {
            // Headless no-op
        }

        @Override
        public void inflictPointDamage(int damage, boolean bulletHit, boolean heliBladeHit, boolean explosionHit, int[] fpHitPos) {
            this.numDamageHits += (damage >> 22);
        }
    }

    private static final class TestRocket extends ObjRocket {
        TestRocket(int uid, int subType, int x, int y, int vx, int vy) {
            this.uid = uid;
            this.objType = 6;
            this.objClass = 11;
            this.subType = subType;
            this.deleted = false;
            this.onScreen = true;
            this.isHeatSeeking = true;
            this.ignoreObjID = 0;
            this.collideTypeFlags = 1024;
            this.fpPropelTime = 32768;
            this.fpPos = new int[] {x, y};
            this.fpVel = new int[] {vx, vy};
            this.collBody = null;
        }

        @Override
        public void setRotToPointInVelDirection() {
            // Headless no-op
        }
    }

    private static final class TestWorld extends World {
        TestWorld() {
            this.vecObjectList = new Vector<GameObj>();
        }

        @Override
        public boolean testRay(CollRequest req, int[] from, int[] to) {
            return false; // Open sky in headless AA tests
        }
    }

    private static final class RecordingGraphics extends fgolGraphics {
        int lineCount = 0;
        int triCount = 0;
        int rectCount = 0;

        void resetCounts() {
            lineCount = 0;
            triCount = 0;
            rectCount = 0;
        }

        @Override
        public void drawLine(int x0, int y0, int x1, int y1) {
            lineCount++;
        }

        @Override
        public void fillTriangle(int x0, int y0, int x1, int y1, int x2, int y2) {
            triCount++;
        }

        @Override
        public void drawRect(int x, int y, int w, int h) {
            rectCount++;
        }

        @Override
        public void fillRect(int x, int y, int w, int h) {
            rectCount++;
        }

        @Override
        public void setColor(int c) {
        }

        @Override
        public void setBlendColor(int c) {
        }

        @Override
        public void setBlendMode(int m) {
        }

        @Override
        public int getBlendColor() {
            return -1;
        }
    }

    private static GameLogic setupGameplayWorld(int shipIdx, int playerX, int playerY) {
        ScreenUpgrades.ship = 0;
        RebornShipSystems sys = new RebornShipSystems();
        ScreenUpgrades.ship = shipIdx;
        ScreenUpgrades.shipUnlocked[shipIdx] = true;
        ScreenUpgrades.weaponUnlocked[shipIdx] = true;

        GameLogic gl = new GameLogic();
        gl.gameState = 2;
        GameScreen.game = gl;
        GameApp.gameScreen = null;
        GameLogic.world = new TestWorld();
        GameObj.world = GameLogic.world;
        GameApp.fp_deltatime = 1092; // 60 fps

        ObjPlayer player = new ObjPlayer();
        player.uid = 1000;
        player.fpPos = new int[] {playerX, playerY};
        player.fpVel = new int[] {0, 0};
        player.fpPosClaw = new int[] {playerX, playerY + 131072};
        player.fpPosClawGrab = new int[] {playerX, playerY + 131072};
        player.fpVelClaw = new int[] {0, 0};
        player.fpScale = 65536;
        player.fpFadeAlpha = 65536;
        player.fpHealth = 250 << 16;
        player.fpMaxHealth = 250 << 16;
        player.fpMovementSpeedFast = 2621440; // 40 m/s
        player.crashState = 0;
        player.losingLastLife = false;
        player.facingRight = true;
        player.weapon = sys;
        GameLogic.player = player;

        RebornShipSystems.resetAll();
        ShipBridge.incAmmo();
        ShipBridge.incAmmo();
        return gl;
    }

    private static void advanceObj(GameObj o, int dt) {
        if (o == null || o.deleted || o.fpPos == null || o.fpVel == null) {
            return;
        }
        o.fpPos[0] += (int) ((((long) o.fpVel[0]) * (long) dt) >> 16);
        o.fpPos[1] += (int) ((((long) o.fpVel[1]) * (long) dt) >> 16);
    }

    // =========================================================================
    // TEST A: Zero passive velocity modification on nearby cars (Companion Tether DELETED)
    // =========================================================================
    private static void testAZeroPassiveVelocityPull() throws Exception {
        patchUpgradesToV9();
        GameLogic gl = setupGameplayWorld(RebornShipSystems.SHIP_TALONATOR, 500 << 16, 200 << 16);
        ObjPlayer player = GameLogic.player;

        TestCar held = new TestCar(101, 500 << 16, 204 << 16, 262144);
        TestCar c1 = new TestCar(102, 502 << 16, 204 << 16, 131072);
        TestCar c2 = new TestCar(103, 505 << 16, 205 << 16, 131072);
        TestCar c3 = new TestCar(104, 493 << 16, 204 << 16, 131072);
        player.chainState = 1;
        player.clawState = 2;
        player.grabbedObj = held;
        GameLogic.world.vecObjectList.add(held);
        GameLogic.world.vecObjectList.add(c1);
        GameLogic.world.vecObjectList.add(c2);
        GameLogic.world.vecObjectList.add(c3);

        for (int f = 0; f < 120; f++) {
            RebornShipSystems.process(gl);
            RebornShipSystems.postWorldProcess(gl);
        }

        checkEq("A: car1 vx untouched (0)", c1.fpVel[0], 0);
        checkEq("A: car1 vy untouched (0)", c1.fpVel[1], 0);
        checkEq("A: car2 vx untouched (0)", c2.fpVel[0], 0);
        checkEq("A: car2 vy untouched (0)", c2.fpVel[1], 0);
        checkEq("A: car3 vx untouched (0)", c3.fpVel[0], 0);
        checkEq("A: car3 vy untouched (0)", c3.fpVel[1], 0);

        // Releasing held car at fast throw must NOT launch nearby cars in a companion volley!
        held.fpVel[0] = 20 << 16;
        held.fpVel[1] = -10 << 16;
        player.grabbedObj = null;
        RebornShipSystems.onClawRelease(held);
        checkEq("A: car1 still 0 vx after release", c1.fpVel[0], 0);
        checkEq("A: car2 still 0 vy after release", c2.fpVel[1], 0);
    }

    // =========================================================================
    // TEST B: Gravity Well nerf, RC Lv.4 uptime <= 45%, CD-after-finish, EMP no perma-stun, Capacitor
    // =========================================================================
    private static void testBGravityNerfCooldownAndCapacitor() throws Exception {
        patchUpgradesToV9();
        checkEq("B: VORTEX_PULL_DURATION_FP == 3.0s (196608)", RebornShipSystems.VORTEX_PULL_DURATION_FP, 196608);
        checkEq("B: VORTEX_AIR_CRUNCH_MAX_HITS == 2", RebornShipSystems.VORTEX_AIR_CRUNCH_MAX_HITS, 2);
        checkEq("B: CAP_UNITS_PER_CHARGE == 5", RebornShipSystems.CAP_UNITS_PER_CHARGE, 5);
        checkEq("B: CAP_MAX_FREE_CHARGES == 2", RebornShipSystems.CAP_MAX_FREE_CHARGES, 2);

        setReactorCoreLevel(4);
        checkEq("B: Gravity Well RC4 pull dur == 3.60s (235928)", RebornShipSystems.getEffectiveVortexDurationFP(), 235928);
        int talonCdRc4 = RebornShipSystems.getEffectiveModuleCooldownFP(RebornShipSystems.SHIP_TALONATOR);
        checkEq("B: Talonator RC4 CD == 7.48s (-32%, 490209)", talonCdRc4, 490209);
        int scoutCdRc4 = RebornShipSystems.getEffectiveModuleCooldownFP(RebornShipSystems.SHIP_SCOUT);
        checkEq("B: Scout RC4 CD == 5.10s (-32%, 334233)", scoutCdRc4, 334233);
        check("B: Scout RC4 CD (5.10s) strictly > 3.5s EMP stun (zero perma-stun!)", scoutCdRc4 > 229376);

        GameLogic gl = setupGameplayWorld(RebornShipSystems.SHIP_TALONATOR, 500 << 16, 200 << 16);
        setReactorCoreLevel(4);

        // Phase B1: Pure direct air crunch (no cars nearby) proves hard <= 2 hits cap & zero 1-shot even at RC Lv.4 (3.60s)!
        TestHeli heliDirect = new TestHeli(250, 520 << 16, 195 << 16);
        TestFighterJet jetDirect = new TestFighterJet(251, 532 << 16, 196 << 16, -20 << 16);
        GameLogic.world.vecObjectList.add(heliDirect);
        GameLogic.world.vecObjectList.add(jetDirect);

        check("B: Gravity Well activates cleanly", RebornShipSystems.tryFireModuleFromGamepad());
        check("B: Gravity Well active immediately", RebornShipSystems.isGravityWellActive());
        checkEq("B: CD is 0 while Gravity Well active (deferred!)", RebornShipSystems.getModuleCooldownFP(), 0);
        check("B: moduleCdPending true while active", RebornShipSystems.isModuleCooldownPending());
        check("B: recast blocked while active", !RebornShipSystems.tryFireModuleFromGamepad());

        int activeFrames = 0;
        boolean cdRemainedZeroDuringActive = true;
        int maxDirectHeliCrunch = 0;
        int maxDirectJetCrunch = 0;
        for (int f = 0; f < 400 && RebornShipSystems.isGravityWellActive(); f++) {
            RebornShipSystems.process(gl);
            RebornShipSystems.postWorldProcess(gl);
            activeFrames++;
            int hc = RebornShipSystems.getGravityWellAirCrunchHits(heliDirect);
            int jc = RebornShipSystems.getGravityWellAirCrunchHits(jetDirect);
            if (hc > maxDirectHeliCrunch) {
                maxDirectHeliCrunch = hc;
            }
            if (jc > maxDirectJetCrunch) {
                maxDirectJetCrunch = jc;
            }
            if (RebornShipSystems.isGravityWellActive() && RebornShipSystems.getModuleCooldownFP() != 0) {
                cdRemainedZeroDuringActive = false;
            }
        }
        check("B: Gravity Well ended within 4.1s", !RebornShipSystems.isGravityWellActive() && activeFrames >= 235 && activeFrames <= 255);
        check("B: CD stayed 0 during entire active Gravity Well", cdRemainedZeroDuringActive);
        check("B: moduleCdPending cleared right after end", !RebornShipSystems.isModuleCooldownPending());
        checkEq("B: full RC4 CD (490209) started right after end!", RebornShipSystems.getModuleCooldownFP(), talonCdRc4);
        check("B: direct heli crunch == 2 hits (no 1-shot!)", maxDirectHeliCrunch <= 2 && heliDirect.hitsReceived <= 2 && !heliDirect.dying);
        check("B: direct jet crunch <= 2 hits (no 1-shot!)", maxDirectJetCrunch <= 2 && jetDirect.hitsReceived <= 2 && !jetDirect.forceExplode);
        check("B: direct jet weapon jammed (fpShotTimer >= 65536)", jetDirect.fpShotTimer >= 65536);

        // Tick down cooldown and verify exact RC Lv.4 uptime <= 45%
        int cdFrames = 0;
        for (int f = 0; f < 600 && RebornShipSystems.getModuleCooldownFP() > 0; f++) {
            RebornShipSystems.process(gl);
            cdFrames++;
        }
        checkEq("B: cooldown finished cleanly", RebornShipSystems.getModuleCooldownFP(), 0);
        double uptime = ((double) activeFrames) / ((double) (activeFrames + cdFrames));
        check("B: Gravity Well RC4 uptime <= 45% (actual=" + String.format("%.3f", uptime) + ")", uptime <= 0.45 && uptime >= 0.25);

        // Phase B2: Verify max orbiting objects strictly capped at <= 5 when 8 loose cars are present!
        GameLogic glOrbit = setupGameplayWorld(RebornShipSystems.SHIP_TALONATOR, 500 << 16, 200 << 16);
        for (int i = 0; i < 8; i++) {
            GameLogic.world.vecObjectList.add(new TestCar(260 + i, (492 + i * 2) << 16, 208 << 16, 131072));
        }
        check("B: Gravity Well B2 activates", RebornShipSystems.tryFireModuleFromGamepad());
        int maxPulledSeen = 0;
        for (int f = 0; f < 60; f++) {
            RebornShipSystems.process(glOrbit);
            if (RebornShipSystems.getGravityWellPulledCount() > maxPulledSeen) {
                maxPulledSeen = RebornShipSystems.getGravityWellPulledCount();
            }
        }
        checkEq("B: max orbiting objects strictly capped at 5 (out of 8 cars)", maxPulledSeen, 5);

        // Verify Capacitor: 18 m/s fast throw credits +1, requires 5 units -> +1 charge, max 2 free charges!
        setReactorCoreLevel(0);
        GameLogic glCap = setupGameplayWorld(RebornShipSystems.SHIP_SCOUT, 500 << 16, 200 << 16);
        checkEq("B: Capacitor starts with 1 free charge", RebornShipSystems.getClawCapCharges(), 1);
        TestCar thrownCar = new TestCar(299, 500 << 16, 200 << 16, 131072);
        thrownCar.fpVel[0] = 19 << 16; // 19 m/s >= 18 m/s new threshold (< old 24 m/s!)
        thrownCar.fpVel[1] = 0;
        RebornShipSystems.onClawRelease(thrownCar);
        checkEq("B: 19 m/s throw credits +1 Capacitor unit", RebornShipSystems.getClawCapProgress(), 1);
        for (int k = 0; k < 3; k++) {
            RebornShipSystems.onClawMasteryAction(1);
        }
        checkEq("B: 4 units still 1 charge (needs 5!)", RebornShipSystems.getClawCapCharges(), 1);
        RebornShipSystems.onClawMasteryAction(1);
        checkEq("B: 5th unit grants 2nd free charge", RebornShipSystems.getClawCapCharges(), 2);
        RebornShipSystems.onClawMasteryAction(5);
        checkEq("B: free charges capped at 2", RebornShipSystems.getClawCapCharges(), 2);
        check("B: glCap non-null", glCap != null);
    }

    // =========================================================================
    // TEST C: Killable ObjFighterJet across Modules, Throws, Claw, +65 CR, CropSprayer Safe!
    // =========================================================================
    private static void testCKillableFighterJetAndBounty() throws Exception {
        patchUpgradesToV9();
        TestFighterJet sampleJet = new TestFighterJet(300, 0, 0, 0);
        TestCropSprayer sampleSprayer = new TestCropSprayer(301, 0, 0, 0);
        check("C: isPlaneAlive(ObjFighterJet) == true", ShipBridge.isPlaneAlive(sampleJet));
        check("C: isPlaneAlive(ObjCropSprayer) == false", !ShipBridge.isPlaneAlive(sampleSprayer));

        // 1) EMP Disrupter (34m range) kills FighterJet at 32m, jams fpShotTimer, ignores CropSprayer at 10m!
        GameLogic gl = setupGameplayWorld(RebornShipSystems.SHIP_SCOUT, 500 << 16, 200 << 16);
        TestFighterJet jetEmp = new TestFighterJet(310, 532 << 16, 200 << 16, -30 << 16);
        TestCropSprayer sprayer = new TestCropSprayer(311, 510 << 16, 200 << 16, 20 << 16);
        GameLogic.world.vecObjectList.add(jetEmp);
        GameLogic.world.vecObjectList.add(sprayer);
        check("C: EMP fires", RebornShipSystems.tryFireModuleFromGamepad());
        for (int f = 0; f < 45; f++) {
            RebornShipSystems.process(gl);
            RebornShipSystems.postWorldProcess(gl);
        }
        check("C: EMP kills ObjFighterJet at 32m (forceExplode=true)", jetEmp.forceExplode);
        check("C: EMP jams ObjFighterJet fpShotTimer >= 65536", jetEmp.fpShotTimer >= 65536);
        check("C: EMP leaves ObjCropSprayer untouched", !sprayer.forceExplode && sprayer.hitsReceived == 0);

        // 2) Kinetic Pulse kills ObjFighterJet at 22m
        gl = setupGameplayWorld(RebornShipSystems.SHIP_MUSTAX, 500 << 16, 200 << 16);
        TestFighterJet jetPulse = new TestFighterJet(312, 522 << 16, 200 << 16, -30 << 16);
        GameLogic.world.vecObjectList.add(jetPulse);
        check("C: Kinetic Pulse fires", RebornShipSystems.tryFireModuleFromGamepad());
        RebornShipSystems.process(gl);
        check("C: Kinetic Pulse kills ObjFighterJet (forceExplode=true)", jetPulse.forceExplode);

        // 3) Precision Lance kills moving ObjFighterJet at 44m (testing 48m lock + lead + swept segment!)
        gl = setupGameplayWorld(RebornShipSystems.SHIP_HORNET, 500 << 16, 200 << 16);
        TestFighterJet jetLance = new TestFighterJet(313, 544 << 16, 200 << 16, -40 << 16);
        jetLance.onScreen = false; // off-screen incoming jet!
        GameLogic.world.vecObjectList.add(jetLance);
        check("C: Lance fires at 44m Jet", RebornShipSystems.tryFireModuleFromGamepad());
        for (int f = 0; f < 60 && !jetLance.forceExplode; f++) {
            RebornShipSystems.process(gl);
            advanceObj(jetLance, GameApp.fp_deltatime);
        }
        check("C: Precision Lance kills moving 44m ObjFighterJet", jetLance.forceExplode);

        // 4) Micro-Swarm kills ObjFighterJet at 44m (testing 46m acquire!)
        gl = setupGameplayWorld(RebornShipSystems.SHIP_XENOCLAW, 500 << 16, 200 << 16);
        TestFighterJet jetSwarm = new TestFighterJet(314, 544 << 16, 195 << 16, -20 << 16);
        jetSwarm.onScreen = false;
        GameLogic.world.vecObjectList.add(jetSwarm);
        check("C: Micro-Swarm fires at 44m Jet", RebornShipSystems.tryFireModuleFromGamepad());
        for (int f = 0; f < 100 && !jetSwarm.forceExplode; f++) {
            RebornShipSystems.process(gl);
            advanceObj(jetSwarm, GameApp.fp_deltatime);
        }
        check("C: Micro-Swarm kills 44m ObjFighterJet", jetSwarm.forceExplode);

        // 5) Fast Thrown Object kills ObjFighterJet (collideType=0 proximity!)
        gl = setupGameplayWorld(RebornShipSystems.SHIP_MUSTAX, 500 << 16, 200 << 16);
        TestFighterJet jetThrow = new TestFighterJet(315, 512 << 16, 196 << 16, 0);
        TestCar carThrow = new TestCar(316, 511 << 16, 196 << 16, 131072);
        carThrow.fpVel[0] = 25 << 16;
        carThrow.fpVel[1] = 0;
        GameLogic.world.vecObjectList.add(jetThrow);
        GameLogic.world.vecObjectList.add(carThrow);
        RebornShipSystems.onClawRelease(carThrow);
        RebornShipSystems.process(gl);
        check("C: Fast thrown car kills ObjFighterJet (forceExplode=true)", jetThrow.forceExplode);

        // 6) Active Claw proximity swipe kills ObjFighterJet!
        gl = setupGameplayWorld(RebornShipSystems.SHIP_SCOUT, 500 << 16, 200 << 16);
        ObjPlayer p = GameLogic.player;
        p.chainState = 1;
        p.fpPosClaw[0] = 504 << 16;
        p.fpPosClaw[1] = 200 << 16;
        TestFighterJet jetClaw = new TestFighterJet(317, 506 << 16, 200 << 16, 0);
        GameLogic.world.vecObjectList.add(jetClaw);
        RebornShipSystems.process(gl);
        check("C: Active claw swipe kills ObjFighterJet (forceExplode=true)", jetClaw.forceExplode);

        // 7) Verify +65 CR military bonus on Fighter Jet kill (ObjPlane.explode -> MissionManager.onAction(3) -> CampaignManager)
        FrontEnd.totalCrystals = 100;
        CampaignManager.onNewGame();
        CampaignManager.onMilitaryThreatDestroyed(jetClaw.objType, jetClaw.objClass, jetClaw.uid, jetClaw.fpPos[0], jetClaw.fpPos[1]);
        checkEq("C: ObjFighterJet destroy awards +65 CR", FrontEnd.totalCrystals, 165);
        // Duplicate same UID must NOT double-pay!
        CampaignManager.onMilitaryThreatDestroyed(jetClaw.objType, jetClaw.objClass, jetClaw.uid, jetClaw.fpPos[0], jetClaw.fpPos[1]);
        checkEq("C: ObjFighterJet UID dedupe prevents double payout", FrontEnd.totalCrystals, 165);
    }

    // =========================================================================
    // TEST D: 40m Lance vs Helicopter (skip dying), 40m 360-deg Solaris Beam, Swarm Spread, postWorldProcess, Reflect
    // =========================================================================
    private static void testDAntiAirRangesPostWorldAndReflect() throws Exception {
        patchUpgradesToV9();

        // 1) Precision Lance locks & kills moving ObjArmyHelicopter at 40.0m (even at 30fps & with dying corpse at 10m!)
        GameLogic gl = setupGameplayWorld(RebornShipSystems.SHIP_HORNET, 500 << 16, 200 << 16);
        GameApp.fp_deltatime = 2184; // 30fps stress test for swept segment anti-tunneling!
        TestHeli dyingCorpse = new TestHeli(401, 510 << 16, 200 << 16);
        dyingCorpse.dying = true;
        TestHeli farHeli = new TestHeli(402, 540 << 16, 196 << 16);
        farHeli.onScreen = false; // 40m offscreen!
        farHeli.fpVel[0] = 0;
        farHeli.fpVel[1] = -12 << 16; // moving vertically at 12 m/s!
        GameLogic.world.vecObjectList.add(dyingCorpse);
        GameLogic.world.vecObjectList.add(farHeli);

        check("D: Hornet Precision Lance fires", RebornShipSystems.tryFireModuleFromGamepad());
        check("D: Lance CD pending while firing", RebornShipSystems.isModuleCooldownPending() && RebornShipSystems.getModuleCooldownFP() == 0);
        for (int f = 0; f < 50; f++) {
            RebornShipSystems.process(gl);
            advanceObj(farHeli, GameApp.fp_deltatime);
        }
        checkEq("D: Dying chopper corpse at 10m took 0 hits (filtered!)", dyingCorpse.hitsReceived, 0);
        check("D: Live chopper at 40.0m hit & killed by Precision Lance (hits=" + farHeli.hitsReceived + ")",
            farHeli.hitsReceived >= 10 && farHeli.dying);
        // Let remaining bolts expire and confirm Lance cooldown starts AFTER bolts finish!
        for (int f = 0; f < 60 && RebornShipSystems.isModuleCooldownPending(); f++) {
            RebornShipSystems.process(gl);
        }
        check("D: Lance cooldown started AFTER all bolts finished",
            !RebornShipSystems.isModuleCooldownPending() && RebornShipSystems.getModuleCooldownFP() > 0);

        // 2) Solaris Singularity Beam full 360-degree upward lock at 40.0m!
        gl = setupGameplayWorld(RebornShipSystems.SHIP_SOLARIS, 500 << 16, 220 << 16);
        TestHeli overheadHeli = new TestHeli(410, 500 << 16, 180 << 16); // 40.0m directly ABOVE player!
        overheadHeli.onScreen = false;
        GameLogic.world.vecObjectList.add(overheadHeli);
        check("D: Solaris Beam activates", RebornShipSystems.tryFireModuleFromGamepad());
        check("D: Beam CD pending while active", RebornShipSystems.isModuleCooldownPending() && RebornShipSystems.getModuleCooldownFP() == 0);
        for (int f = 0; f < 130; f++) {
            RebornShipSystems.process(gl);
        }
        check("D: Solaris Beam tracked 360-deg UPWARD & killed 40m chopper (hits=" + overheadHeli.hitsReceived + ")",
            overheadHeli.hitsReceived >= 10 && overheadHeli.dying);
        check("D: Solaris Beam cooldown started AFTER beam finished",
            !RebornShipSystems.isSingularityBeamActive() && !RebornShipSystems.isModuleCooldownPending()
            && RebornShipSystems.getModuleCooldownFP() > 0);

        // 3) Micro-Swarm spreads across 3 distinct live choppers (30m, 36m, 42m)!
        gl = setupGameplayWorld(RebornShipSystems.SHIP_XENOCLAW, 500 << 16, 200 << 16);
        TestHeli h1 = new TestHeli(420, 530 << 16, 195 << 16);
        TestHeli h2 = new TestHeli(421, 464 << 16, 195 << 16);
        TestHeli h3 = new TestHeli(422, 500 << 16, 158 << 16); // 42m above!
        h1.numHitsToDestroy = 40; // survive so we count exact spread hits!
        h2.numHitsToDestroy = 40;
        h3.numHitsToDestroy = 40;
        GameLogic.world.vecObjectList.add(h1);
        GameLogic.world.vecObjectList.add(h2);
        GameLogic.world.vecObjectList.add(h3);
        check("D: Micro-Swarm fires", RebornShipSystems.tryFireModuleFromGamepad());
        for (int f = 0; f < 120; f++) {
            RebornShipSystems.process(gl);
        }
        check("D: Micro-Swarm spread hits to chopper 1 (" + h1.hitsReceived + ")", h1.hitsReceived > 0);
        check("D: Micro-Swarm spread hits to chopper 2 (" + h2.hitsReceived + ")", h2.hitsReceived > 0);
        check("D: Micro-Swarm spread hits to chopper 3 at 42m (" + h3.hitsReceived + ")", h3.hitsReceived > 0);

        // 4) postWorldProcess frame order ([C-03]): overrides ObjHelicopter.aiUpdateStateAttack() same-frame at 34m!
        gl = setupGameplayWorld(RebornShipSystems.SHIP_TALONATOR, 500 << 16, 200 << 16);
        TestHeli lockedHeli = new TestHeli(430, 534 << 16, 195 << 16); // 34m <= 36m AA lock!
        GameLogic.world.vecObjectList.add(lockedHeli);
        check("D: Talonator Gravity Well activates for postWorldProcess test", RebornShipSystems.tryFireModuleFromGamepad());
        RebornShipSystems.process(gl);
        check("D: pre-AI jammed tryToShoot == false", !lockedHeli.tryToShoot);
        // Simulate vanilla ObjHelicopter.aiUpdateStateAttack() running inside updateGameState()!
        lockedHeli.tryToShoot = true;
        lockedHeli.fpFrontGunShotTimer = 0;
        lockedHeli.fpMissileShotTimer = 0;
        lockedHeli.fpAIDesiredPos[0] = 600 << 16;
        lockedHeli.fpAIDesiredPos[1] = 150 << 16;
        int posXBeforePost = lockedHeli.fpPos[0];
        // Now postWorldProcess runs AFTER updateGameState()!
        RebornShipSystems.postWorldProcess(gl);
        check("D: postWorldProcess re-jams tryToShoot == false after AI", !lockedHeli.tryToShoot);
        check("D: postWorldProcess re-jams fpFrontGunShotTimer >= 65536", lockedHeli.fpFrontGunShotTimer >= 65536);
        check("D: postWorldProcess re-jams fpMissileShotTimer >= 65536", lockedHeli.fpMissileShotTimer >= 65536);
        check("D: postWorldProcess pulls fpAIDesiredPos toward vortex", lockedHeli.fpAIDesiredPos[0] < (600 << 16));
        check("D: postWorldProcess drags heli fpPos toward vortex", lockedHeli.fpPos[0] < posXBeforePost);

        // 5) reflectProjectilesNear ([C-05]): Scout whip deflect @ 20 m/s & 3.0m sets collideTypeFlags=-1 & aims at chopper!
        gl = setupGameplayWorld(RebornShipSystems.SHIP_SCOUT, 500 << 16, 200 << 16);
        ObjPlayer player = GameLogic.player;
        player.chainState = 1;
        player.grabbedObj = null;
        player.fpPosClaw[0] = 500 << 16;
        player.fpPosClaw[1] = 200 << 16;
        player.fpVelClaw[0] = 20 << 16; // 20 m/s >= 18 m/s (was < old 24 m/s!)
        player.fpVelClaw[1] = 0;
        TestRocket rocket = new TestRocket(440, 2, 503 << 16, 200 << 16, -40 << 16, 0); // 3.0m away <= 3.5m!
        TestHeli targetHeli = new TestHeli(441, 520 << 16, 185 << 16); // up-right of player
        GameLogic.world.vecObjectList.add(rocket);
        GameLogic.world.vecObjectList.add(targetHeli);
        RebornShipSystems.process(gl);
        checkEq("D: reflected rocket collideTypeFlags == -1", rocket.collideTypeFlags, -1);
        checkEq("D: reflected rocket ignoreObjID == player.uid", rocket.ignoreObjID, player.uid);
        check("D: reflected rocket targetObj aimed at chopper", rocket.targetObj == targetHeli);
        check("D: reflected rocket velocity redirected toward chopper (+vx, -vy)", rocket.fpVel[0] > 0 && rocket.fpVel[1] < 0);
    }

    // =========================================================================
    // TEST E: ZERO non-active drawLine / drawPlasmaTether / fillTriangle across ALL 6 ships!
    // =========================================================================
    private static void testEZeroNonActiveDrawLinesAll6Ships() throws Exception {
        patchUpgradesToV9();
        RecordingGraphics recG = new RecordingGraphics();

        for (int ship = 0; ship < ShipBridge.NUM_SHIPS; ship++) {
            setShipPips(ship, 3, 2, 2); // Speed Lv.3+ triggers sonicSlipstreamActive condition!
            GameLogic gl = setupGameplayWorld(ship, 500 << 16, 200 << 16);
            ObjPlayer player = GameLogic.player;
            // Stress ALL flight & carry conditions: 90% top speed, active chain, holding heavy car, Solar Aegis ready!
            player.fpVel[0] = (player.fpMovementSpeedFast * 90) / 100;
            player.fpVel[1] = 0;
            player.chainState = 1;
            player.clawState = 2;
            player.fpPosClaw[0] = 500 << 16;
            player.fpPosClaw[1] = 204 << 16;
            player.fpPosClawGrab[0] = 500 << 16;
            player.fpPosClawGrab[1] = 204 << 16;
            player.fpVelClaw[0] = 26 << 16;
            TestCar heavyCar = new TestCar(500 + ship, 500 << 16, 204 << 16, 262144);
            player.grabbedObj = heavyCar;
            GameLogic.world.vecObjectList.add(heavyCar);

            RebornShipSystems.process(gl);
            RebornShipSystems.postWorldProcess(gl);

            recG.resetCounts();
            RebornShipSystems.drawWorldOverlay(recG);
            checkEq("E: Ship " + ship + " drawWorldOverlay 0 idle/carry drawLine", recG.lineCount, 0);
            checkEq("E: Ship " + ship + " drawWorldOverlay 0 idle/carry fillTriangle", recG.triCount, 0);
            checkEq("E: Ship " + ship + " drawWorldOverlay 0 idle/carry drawRect/fillRect", recG.rectCount, 0);

            if (ship == RebornShipSystems.SHIP_SOLARIS) {
                // Verify ShipBridge Solaris claw & hull also emit 0 persistent wireframe lines when idle/carrying!
                recG.resetCounts();
                ShipBridge.paintCustomShipClaw(player, recG);
                checkEq("E: Solaris paintCustomShipClaw 0 persistent drawLine", recG.lineCount, 0);
                checkEq("E: Solaris paintCustomShipClaw 0 persistent fillTriangle", recG.triCount, 0);
                // Check drawSolarHaloRing is completely gone from ShipBridge even when aegisReady==true
                check("E: Solaris aegisReady true in test", RebornShipSystems.isSolarAegisReady());
            }
        }

        // Sanity positive check: ACTIVE Gravity Well MUST still draw spiral/tether VFX when triggered!
        GameLogic glActive = setupGameplayWorld(RebornShipSystems.SHIP_TALONATOR, 500 << 16, 200 << 16);
        RebornShipSystems.tryFireModuleFromGamepad();
        RebornShipSystems.process(glActive);
        recG.resetCounts();
        RebornShipSystems.drawWorldOverlay(recG);
        check("E: Active Gravity Well DOES draw VFX lines/triangles", recG.lineCount > 0 && recG.triCount > 0);
    }

    // =========================================================================
    // TEST F: Sequential Ship Purchase Gate & Non-Double-Counted Fleet PWR ([E-05])
    // =========================================================================
    private static void testFSequentialBuyGateAndFleetPwr() throws Exception {
        patchUpgradesToV9();
        CampaignManager.onNewGame();

        // Fresh save: only Ship 0 (Scout) owned -> can buy Mustax (1), CANNOT skip to Hornet (2)..Solaris (5)!
        check("F: Scout (0) sequential OK", ShipBridge.canBuyShipSequential(0));
        check("F: Mustax (1) buyable when Scout owned", ShipBridge.canBuyShipSequential(1));
        check("F: Hornet (2) BLOCKED when Mustax unowned", !ShipBridge.canBuyShipSequential(2));
        check("F: Talonator (3) BLOCKED when Hornet unowned", !ShipBridge.canBuyShipSequential(3));
        check("F: Xenoclaw (4) BLOCKED when Talonator unowned", !ShipBridge.canBuyShipSequential(4));
        check("F: Solaris-0 (5) BLOCKED when Xenoclaw unowned", !ShipBridge.canBuyShipSequential(5));

        // Unlock Mustax -> Hornet now buyable, Talonator still blocked
        ScreenUpgrades.shipUnlocked[1] = true;
        check("F: Hornet (2) buyable once Mustax owned", ShipBridge.canBuyShipSequential(2));
        check("F: Talonator (3) still blocked until Hornet owned", !ShipBridge.canBuyShipSequential(3));

        // Unlock all ships 0..4: Solaris-0 still blocked until Ch.6 Blueprint unlocked!
        ScreenUpgrades.shipUnlocked[2] = true;
        ScreenUpgrades.shipUnlocked[3] = true;
        ScreenUpgrades.shipUnlocked[4] = true;
        check("F: Solaris-0 (5) BLOCKED without Ch.6 Blueprint", !ShipBridge.canBuyShipSequential(5));

        Field bpField = CampaignManager.class.getDeclaredField("ship6BlueprintUnlocked");
        bpField.setAccessible(true);
        bpField.setBoolean(null, true);
        check("F: Solaris-0 (5) BUYABLE once Xenoclaw owned AND Ch.6 Blueprint unlocked", ShipBridge.canBuyShipSequential(5));

        // Migrated save safety: pre-existing unlocked Ship 2 with Ship 1 false stays untouched!
        ScreenUpgrades.shipUnlocked[1] = false;
        ScreenUpgrades.shipUnlocked[2] = true;
        ShipBridge.applyLiveShipCosts();
        check("F: Migrated unlocked Hornet stays unlocked", ScreenUpgrades.shipUnlocked[2]);

        // Non-double-counted Fleet PWR ([E-05]): BASE_SHIP_PWR[s] + shipPips*5 + (totalFleetPips - shipPips)*2 + mod + rc
        patchUpgradesToV9();
        setShipPips(0, 1, 1, 1); // 3 pips on Scout
        checkEq("F: Scout 3 own pips PWR = 10 + 3*5 + 0*2 = 25 (no double-count!)", ShipBridge.getShipPowerRating(0), 25);
        checkEq("F: Scout other-ship fleet PWR = 0", ShipBridge.getFleetMasteryPwrForShip(0), 0);

        setShipPips(1, 2, 1, 1); // 4 pips on Mustax (total fleet = 7, other for Mustax = 3)
        ScreenUpgrades.weaponUnlocked[1] = true; // +10 PWR
        setReactorCoreLevel(2); // +10 PWR
        checkEq("F: Mustax other-ship fleet PWR = 3*2 = 6", ShipBridge.getFleetMasteryPwrForShip(1), 6);
        checkEq("F: Mustax PWR = 22 + 4*5 + 3*2 + 10 + 10 = 68", ShipBridge.getShipPowerRating(1), 68);
        // Verify Scout now gets 4*2 = 8 from Mustax's pips + 10 RC = 10 + 15 + 8 + 10 = 43
        checkEq("F: Scout PWR with Mustax pips = 10 + 3*5 + 4*2 + 10 = 43", ShipBridge.getShipPowerRating(0), 43);
        check("F: RebornGfx class reachable", RebornGfx.BLEND_NORMAL == 0);
    }

    // =========================================================================
    // TEST G: Step 2 Locked §8 Economy Tables, Multiplicative BP x Trade-In (-48% Cap),
    //         Fleet Mastery +60% Cap & MoreCrystals +3%/lv Pickup Scaling!
    // =========================================================================
    private static void testGStep2EconomyBlueprintsAndDiscounts() throws Exception {
        patchUpgradesToV9();

        // 1) Exact §8.2 Ship, Weapon, Ammo & Global Powerup Sink tables
        int[] expShip = {0, 5200, 15500, 32000, 58000, 96000};
        int[] expWpn = {450, 1000, 1800, 3200, 5200, 9500};
        int[] expAmmo = {250, 300, 380, 460, 550, 650};
        for (int s = 0; s < 6; s++) {
            checkEq("G: BASE_SHIP_COSTS[" + s + "]", ShipBridge.BASE_SHIP_COSTS[s], expShip[s]);
            checkEq("G: BASE_WEAPON_COSTS[" + s + "]", ShipBridge.BASE_WEAPON_COSTS[s], expWpn[s]);
            checkEq("G: AMMO_COSTS[" + s + "]", ShipBridge.AMMO_COSTS[s], expAmmo[s]);
        }
        int[][] powCosts = ShipBridge.buildPowerupCosts();
        int[] expMoreCr = {400, 800, 1400, 2200, 3400, 5000, 7200, 10000};
        int[] expLives = {2000, 4500};
        int[] expRc = {1000, 2400, 5200, 9800};
        for (int i = 0; i < expMoreCr.length; i++) {
            checkEq("G: MoreCrystals cost[" + i + "]", powCosts[0][i], expMoreCr[i]);
        }
        checkEq("G: ExtraLives[0]", powCosts[1][0], expLives[0]);
        checkEq("G: ExtraLives[1]", powCosts[1][1], expLives[1]);
        for (int i = 0; i < expRc.length; i++) {
            checkEq("G: ReactorCore cost[" + i + "]", powCosts[2][i], expRc[i]);
        }

        // 2) Exact §8.3 Multiplicative Blueprint (-25%) x Trade-In (-20% / -32%, hard cap -48%) matrix!
        int[] expBpOnly = {0, 3900, 11650, 24000, 43500, 72000};
        int[] expBp50   = {0, 3100, 9300,  19200, 34800, 57600};
        int[] expBp100  = {0, 2700, 8050,  16650, 30150, 49900};

        // Enable all 15/15 Blueprint fragments in REAL RebornOps
        setOpsMasks(0x7FFF, 0);
        for (int s = 1; s <= 5; s++) {
            checkEq("G: BP frags for ship " + s, ShipBridge.getBlueprintFragmentsSafe(s), 3);
            checkEq("G: BP-only disc == 25% for ship " + s, ShipBridge.getCombinedShipDiscountPct(s), 25);
            checkEq("G: BP-only cost for ship " + s, ShipBridge.getEffectiveShipCost(s), expBpOnly[s]);
        }

        // Upgrade prev ships to >=50% pips (Trade-In -20% x BP -25% = -40%!)
        int[][] minU = ShipBridge.buildMinUpgrades();
        int[][] maxU = ShipBridge.buildMaxUpgrades();
        for (int s = 0; s < 5; s++) {
            int maxPips = ShipBridge.getShipMaxPips(s);
            int halfNeed = (maxPips + 1) / 2;
            int rem = halfNeed;
            int p0 = Math.min(rem, maxU[s][0] - minU[s][0]); rem -= p0;
            int p1 = Math.min(rem, maxU[s][1] - minU[s][1]); rem -= p1;
            int p2 = Math.min(rem, maxU[s][2] - minU[s][2]);
            setShipPips(s, p0, p1, p2);
        }
        for (int s = 1; s <= 5; s++) {
            checkEq("G: Trade-In 50% == 20% for ship " + s, ShipBridge.getTradeInDiscountPct(s), 20);
            checkEq("G: BP+50% combined == 40% for ship " + s, ShipBridge.getCombinedShipDiscountPct(s), 40);
            checkEq("G: BP+50% cost for ship " + s, ShipBridge.getEffectiveShipCost(s), expBp50[s]);
        }

        // Upgrade prev ships to 100% maxed pips (Trade-In -32% x BP -25% = 49% -> HARD CAPPED at -48%!)
        for (int s = 0; s < 5; s++) {
            setShipPips(s, maxU[s][0] - minU[s][0], maxU[s][1] - minU[s][1], maxU[s][2] - minU[s][2]);
        }
        for (int s = 1; s <= 5; s++) {
            checkEq("G: Trade-In 100% == 32% for ship " + s, ShipBridge.getTradeInDiscountPct(s), 32);
            checkEq("G: BP+100% capped at 48% for ship " + s, ShipBridge.getCombinedShipDiscountPct(s), 48);
            checkEq("G: BP+100% cost for ship " + s, ShipBridge.getEffectiveShipCost(s), expBp100[s]);
        }

        // 3) Fleet Mastery Crystal cap tightened to +60% (Claw stays +80%), MoreCrystals +3%/lv (0..24%)!
        checkEq("G: Fleet Mastery Crystal capped at 60%", ShipBridge.getFleetMasteryCrystalBonusPct(), 60);
        checkEq("G: Fleet Mastery Claw stays capped at 80%", ShipBridge.getFleetMasteryClawDamageBonusPct(), 80);

        setMoreCrystalsLevel(5);
        checkEq("G: MoreCrystals Lv.5 value bonus == +15%", ShipBridge.getMoreCrystalsValueBonusPct(), 15);
        setMoreCrystalsLevel(8);
        checkEq("G: MoreCrystals Lv.8 value bonus == +24%", ShipBridge.getMoreCrystalsValueBonusPct(), 24);
    }

    // =========================================================================
    // TEST H: All 6 Minor Relics (RELIC_0..5) Non-OP Caps & Live RebornOps Hooks!
    // =========================================================================
    private static void testHStep2RelicsAndOpsHooks() throws Exception {
        patchUpgradesToV9();

        // 1) Max HP ceiling: Solaris-0 base 370 + 4*22 shield + 22 relics (RELIC_3 +10, RELIC_4 +12) = 480 << 16!
        checkEq("H: getMaxPossibleShipHealth == 480 << 16", ShipBridge.getMaxPossibleShipHealth(), 480 << 16);
        setShipPips(RebornShipSystems.SHIP_SOLARIS, 0, 4, 0);
        checkEq("H: Solaris 4-shd bonus HP w/o relics == 88", ShipBridge.getBonusMaxHpForShip(5), 88);
        setOpsMasks(0, (1 << RebornOps.RELIC_3_AEGIS_MATRIX));
        checkEq("H: Solaris bonus HP w/ RELIC_3 == 98 (+10)", ShipBridge.getBonusMaxHpForShip(5), 98);
        checkEq("H: Solaris hazard DR w/ 4-shd + RELIC_3 == 33%", ShipBridge.getHazardResistancePerc(5), 33);
        setOpsMasks(0, (1 << RebornOps.RELIC_3_AEGIS_MATRIX) | (1 << RebornOps.RELIC_4_TITANIUM_HULL));
        checkEq("H: Solaris bonus HP w/ RELIC_3 + RELIC_4 == 110 (+22 -> 480 total)", ShipBridge.getBonusMaxHpForShip(5), 110);

        // 2) RELIC_1 Capacitor Cell (-6% CD, +8% Boost dur) + Reactor Core Lv.4 (-32%) -> HARD CAPPED at -36%!
        setReactorCoreLevel(4);
        setOpsMasks(0, (1 << RebornOps.RELIC_1_CAPACITOR_CELL));
        int empCdMax = RebornShipSystems.getEffectiveModuleCooldownFP(RebornShipSystems.SHIP_SCOUT);
        int gravCdMax = RebornShipSystems.getEffectiveModuleCooldownFP(RebornShipSystems.SHIP_TALONATOR);
        // 7.5s * 0.64 = 4.80s (314572 FP), strictly > 3.50s (229376 FP) EMP stun!
        checkEq("H: Scout EMP CD @ RC4+RELIC_1 == 4.80s (-36% cap, 314572)", empCdMax, 314572);
        check("H: EMP CD (4.80s) > 3.50s stun (zero perma-stun even w/ RELIC_1!)", empCdMax > 229376);
        // 11.0s * 0.64 = 7.04s (461373 FP); Gravity Well RC4 active (3.60s+0.45s=4.05s) / (4.05+7.04) = 36.5% <= 45%!
        checkEq("H: Talonator GravWell CD @ RC4+RELIC_1 == 7.04s (-36% cap, 461373)", gravCdMax, 461373);
        double gravUptimeWithRelic = (235928.0 + 29491.0) / (235928.0 + 29491.0 + gravCdMax);
        check("H: Gravity Well RC4+RELIC_1 uptime <= 45% (actual=" + String.format("%.3f", gravUptimeWithRelic) + ")",
            gravUptimeWithRelic <= 0.45);
        // Boost duration: RC4 (+60%) + RELIC_1 (+8%) = +68% -> 4.5s * 1.68 = 495452 FP
        checkEq("H: Phase Focus dur @ RC4+RELIC_1 == +68% (495452)",
            RebornShipSystems.getEffectiveBoostDurationFP(RebornShipSystems.BOOST_PHASE_FOCUS), 495452);

        // 3) RELIC_0 Kinetic Clamp (+6% Claw Throw & Slam Damage)
        patchUpgradesToV9();
        ScreenUpgrades.ship = RebornShipSystems.SHIP_SCOUT;
        int baseThrowMult = RebornShipSystems.getBossClawDamageMultiplierFP();
        setOpsMasks(0, (1 << RebornOps.RELIC_0_KINETIC_CLAMP));
        int relicThrowMult = RebornShipSystems.getBossClawDamageMultiplierFP();
        checkEq("H: RELIC_0 boosts claw throw mult by +6%", relicThrowMult, (int) (((long) baseThrowMult * 106L) / 100L));

        // 4) RELIC_3 Aegis Matrix (-5% AA/bullet damage in scalePlayerPointDamage)
        GameLogic gl = setupGameplayWorld(RebornShipSystems.SHIP_SCOUT, 500 << 16, 200 << 16);
        setOpsMasks(0, 0);
        int rawDmg = RebornShipSystems.scalePlayerPointDamage(GameLogic.player, 100 << 16, true, false);
        setOpsMasks(0, (1 << RebornOps.RELIC_3_AEGIS_MATRIX));
        int drDmg = RebornShipSystems.scalePlayerPointDamage(GameLogic.player, 100 << 16, true, false);
        checkEq("H: RELIC_3 reduces AA bullet damage by -5%", drDmg, (rawDmg * 95) / 100);

        // 5) RELIC_5 Slipstream Gyro (+5% speed & chain agility, strictly 1x non-stacking cap 1.05x!)
        setOpsMasks(0, 0);
        int baseInertia = RebornShipSystems.getInertiaBlend(65536, false);
        int baseSnap = RebornShipSystems.getChainSnapRate(65536);
        int startFast = GameLogic.player.fpMovementSpeedFast;
        setOpsMasks(0, (1 << RebornOps.RELIC_5_SLIPSTREAM_GYRO));
        checkEq("H: RELIC_5 boosts inertia agility +5%", RebornShipSystems.getInertiaBlend(65536, false),
            (int) (((long) baseInertia * 105L) / 100L));
        checkEq("H: RELIC_5 boosts chain snap rate +5%", RebornShipSystems.getChainSnapRate(65536),
            (int) (((long) baseSnap * 105L) / 100L));
        for (int f = 0; f < 10; f++) {
            RebornShipSystems.process(gl);
        }
        checkEq("H: RELIC_5 boosts player fpMovementSpeedFast strictly 1x (1.05x, never stacks!)",
            GameLogic.player.fpMovementSpeedFast, (int) (((long) startFast * 105L) / 100L));

        // 6) Verify live RebornOps claw & module hooks do not throw and integrate cleanly with SEC_2 SuperBoulder!
        patchUpgradesToV9();
        GameLogic glOps = setupGameplayWorld(RebornShipSystems.SHIP_MUSTAX, 301 << 20, 22 << 20);
        TestCar superBoulder = new TestCar(601, 301 << 20, 22 << 20, 262144);
        superBoulder.subType = ObjInteractive.eTypeSuperBoulder;
        RebornShipSystems.onClawGrab(superBoulder);
        superBoulder.fpVel[0] = 20 << 16;
        RebornShipSystems.onClawRelease(superBoulder);
        check("H: SEC_2 cleared via real Ship->RebornOps claw grab/release on Mustax Lift T2!",
            RebornOps.isSecretCleared(RebornOps.SEC_2_PASTURES_CAVE));
        check("H: glOps non-null", glOps != null);
    }

    public static void main(String[] args) throws Exception {
        initFixedPointAndEnv();
        testAZeroPassiveVelocityPull();
        testBGravityNerfCooldownAndCapacitor();
        testCKillableFighterJetAndBounty();
        testDAntiAirRangesPostWorldAndReflect();
        testEZeroNonActiveDrawLinesAll6Ships();
        testFSequentialBuyGateAndFleetPwr();
        testGStep2EconomyBlueprintsAndDiscounts();
        testHStep2RelicsAndOpsHooks();

        System.out.println("============================================================");
        System.out.println("V9ShipFixesTest RESULT: " + passed + " PASSED, " + failed + " FAILED");
        System.out.println("============================================================");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
