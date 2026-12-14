package com.fgol.game;

import com.fgol.lib.gui.BitmapFont;
import com.fgol.lib.sys.FixedPoint;
import com.fgol.lib.sys.VecMath;
import com.fgol.platform.system.SoundBank;
import com.fgol.reborn.CampaignManager;
import com.fgol.reborn.RadioRelay;
import com.fgol.reborn.RebornShipSystems;
import java.util.Vector;

/**
 * Package-private bridge inside com.fgol.game for Grabatron: REBORN v5
 * Original Character ("RADIO DALE 51.9") & Custom Interactive Landmark
 * ("PARANOIA RADIO SHACK").
 *
 * Mirrors BossBridge's verified Shadow Grabbable ObjInteractive(eTypeA51Crate)
 * proxy architecture so both the detachable Rooftop Signal Dish (slot 0) and
 * Radio Dale (slot 1) inherit 100% native ObjPlayer claw physics, Touch swipe
 * throws, v5 1:1 Virtual Touchpad Right Stick whip-slingshot, and SOLARIS-0
 * closed-claw rendering — with ZERO edits to vanilla SpawnerManager/ObjHuman!
 *
 * Strictly obeys RENDER_AUDIT.md: ZERO raw GL calls, ZERO BaseScreen refs,
 * ZERO per-frame heap allocations, ZERO invalid Effects or SoundBank IDs.
 */
public final class NpcBridge {

    public static final int SLOT_DISH = 0;
    public static final int SLOT_DALE = 1;
    private static final int MAX_NPC_PROXIES = 2;

    private static final int ANGLE_90 = 4194304;
    private static final int ANGLE_MASK = 16777215;

    private static final GameObj[] activeProxies = new GameObj[MAX_NPC_PROXIES];

    // Deduplication buffer for thrown vehicles/blasts smashing PARANOIA RADIO SHACK
    private static final int MAX_SHACK_HIT_TRACK = 8;
    private static final GameObj[] shackHitObjs = new GameObj[MAX_SHACK_HIT_TRACK];
    private static final int[] shackHitTimers = new int[MAX_SHACK_HIT_TRACK];
    private static int shackHitCursor = 0;

    // Scratch buffers (ZERO per-frame heap allocations!)
    private static final int[] tempSpawnPos = new int[2];
    private static final int[] tempDelta = new int[2];

    private NpcBridge() {
    }

    /**
     * Resets all bridge scratch trackers (called on new run / reset / Continue load).
     */
    public static void resetTrackers() {
        for (int i = 0; i < MAX_SHACK_HIT_TRACK; i++) {
            shackHitObjs[i] = null;
            shackHitTimers[i] = 0;
        }
        shackHitCursor = 0;
    }

    /**
     * Dynamically resolves Nevada terrain floor Y at fpX (16.16 FP metres) via TiledLevel,
     * falling back cleanly to binary-verified level1.bin floor height (15204352 = 232.00m).
     */
    public static int getTerrainGroundY(int fpX, int fallbackGroundY) {
        TiledLevel tl = GameScreen.tiledLevel;
        if (tl == null) {
            return fallbackGroundY;
        }
        int y = tl.getFloorWorldSpace(fpX, 14 << 20);
        if (y <= 65536) {
            y = tl.getFloorWorldSpace(fpX, 10 << 20);
        }
        return (y > 65536) ? y : fallbackGroundY;
    }

    /**
     * Returns true iff obj is an active Shadow NPC proxy (Signal Dish or Radio Dale).
     * Wired into BossBridge.isBossProxyObj() for 100% native claw lift & whip parity.
     */
    public static boolean isNpcProxyObj(GameObj obj) {
        if (obj == null) {
            return false;
        }
        return activeProxies[0] == obj || activeProxies[1] == obj;
    }

    /**
     * Allocates a hidden ObjInteractive(eTypeA51Crate) physics proxy for slot 0 (Dish) or slot 1 (Dale).
     * Uses numHitsToDestroy = 99 & hidden = true so vanilla MissionManager never counts it AND
     * BossBridge.clearAllSatelliteProxies() (P1-V3-01) auto-purges any orphaned proxy on Continue!
     */
    public static GameObj spawnNpcProxy(int slot, int fpX, int fpY, int fpMass) {
        if (slot < 0 || slot >= MAX_NPC_PROXIES) {
            return null;
        }
        releaseNpcProxy(slot);
        World w = GameLogic.world;
        if (w == null) {
            return null;
        }
        GameObj raw = w.allocateGameObj(GameObj.eObjInteractive);
        if (!(raw instanceof ObjInteractive)) {
            return null;
        }
        ObjInteractive proxy = (ObjInteractive) raw;
        tempSpawnPos[0] = fpX;
        tempSpawnPos[1] = fpY;
        proxy.initNewObj(tempSpawnPos, null, ObjInteractive.eTypeA51Crate);
        proxy.fpPos[0] = fpX;
        proxy.fpPos[1] = fpY;
        proxy.fpLastPos[0] = fpX;
        proxy.fpLastPos[1] = fpY;
        proxy.fpVel[0] = 0;
        proxy.fpVel[1] = 0;
        proxy.fpMass = fpMass > 0 ? fpMass : 65536;
        proxy.numHitsToChangeState = 99;
        proxy.numHitsToDestroy = 99;
        proxy.hidden = true;
        proxy.isAbductionTarget = false;
        proxy.canRotate = true;
        proxy.atRest = false;
        proxy.atRestFrames = 0;
        proxy.wakeFromRest();
        proxy.setAIState(GameObj.eAIStateIdle);
        proxy.refreshCollision();
        w.refreshObjInCollWorld(proxy);
        activeProxies[slot] = proxy;
        return proxy;
    }

    /**
     * Executes ObjPlayer's exact native claw clamp handoff on a freshly spawned NPC proxy.
     * Preserves 100% native Touch swipe-fling, v5 1:1 Virtual Touchpad Right Stick whip-slingshot,
     * and SOLARIS-0 articulated closed-claw visual state.
     */
    public static boolean attachProxyToPlayerClaw(ObjPlayer player, GameObj proxy, int sfxId, boolean triggerReinforce) {
        if (player == null || proxy == null || proxy.deleted || player.grabbedObj != null) {
            return false;
        }
        proxy.fpPos[0] = player.fpPosClawGrab[0];
        proxy.fpPos[1] = player.fpPosClawGrab[1];
        proxy.fpLastPos[0] = player.fpPosClawGrab[0];
        proxy.fpLastPos[1] = player.fpPosClawGrab[1];
        proxy.fpLocalPos[0] = 0;
        proxy.fpLocalPos[1] = 0;
        proxy.fpLocalRot = 0;
        proxy.grabbed = true;
        proxy.isAbductionTarget = false;
        proxy.hidden = true;
        proxy.setAIState(GameObj.eAIStateGrabbed);

        player.grabbedObj = proxy;
        player.grabbedObjLocked = true;
        player.lastGrabbedObj = null;

        int animIdx = AnimData.findAnim(player.animSetClaw, 2);
        if (animIdx >= 0 && player.animSpriteClaw != null && AnimData.animSets != null
                && player.animSetClaw >= 0 && player.animSetClaw < AnimData.animSets.length
                && AnimData.animSets[player.animSetClaw] != null
                && animIdx < AnimData.animSets[player.animSetClaw].length) {
            player.animSpriteClaw.startAnim(
                    AnimData.animSets[player.animSetClaw][animIdx], animIdx, false, false, false, 327680);
        }
        player.clawState = ObjPlayer.eClawStateClosing;

        if (player.chainState == ObjPlayer.eChainStateExpanding) {
            player.chainSlowExpand = true;
            proxy.fpVel[0] = 0;
            proxy.fpVel[1] = 0;
            proxy.fpRotSpeed = 0;
            proxy.resetAllForce();
            player.fpVelClaw[0] = 0;
            player.fpVelClaw[1] = 0;
        }

        proxy.refreshCollision();
        if (triggerReinforce) {
            RebornShipSystems.onClawGrab(proxy);
        }
        if (sfxId >= 0) {
            SoundBank.sfxPlay(sfxId, false, 100, 0);
        }
        return true;
    }

    /**
     * Leak-free cleanup of a single NPC proxy slot (safe even if currently held in player claw!).
     */
    public static void releaseNpcProxy(int slot) {
        if (slot < 0 || slot >= MAX_NPC_PROXIES) {
            return;
        }
        GameObj proxy = activeProxies[slot];
        activeProxies[slot] = null;
        if (proxy != null) {
            ObjPlayer player = GameLogic.player;
            if (player != null && player.grabbedObj == proxy) {
                player.notifyGrabbedObjDeleted();
            }
            if (player != null && player.lastGrabbedObj == proxy) {
                player.lastGrabbedObj = null;
            }
            if (!proxy.deleted) {
                proxy.requestDelete();
            }
        }
    }

    /**
     * Releases both NPC proxies on world reset and Continue. Boss phases keep their own pool.
     */
    public static void clearAllNpcProxies() {
        for (int i = 0; i < MAX_NPC_PROXIES; i++) {
            releaseNpcProxy(i);
        }
        resetTrackers();
    }

    /**
     * Advances shack hit-dedup timers and scans for EVERY Grabatron impact on PARANOIA RADIO SHACK:
     *   - Player hull impact (40 HP, 0.55s cooldown); hovering over the socket is safe.
     *   - Swinging a HELD vehicle/crate/prop/animal/human into Shack (>= 5 m/s -> 45 HP!)
     *   - Throwing ANY vehicle/crate/cow/sheep/pig/goat/human/tank/boulder/rubble/rocket (>= 5 m/s -> 50 HP!)
     *   - Explosions (eObjBlastRadius -> 55 HP!)
     * Returns damage HP [0..55] and writes impact coordinates to outHitPos[0..1].
     */
    public static int scanThrownImpactOnShack(
            int shackX, int shackCenterY, int halfW, int halfH, int dt, int[] outHitPos) {
        for (int i = 0; i < MAX_SHACK_HIT_TRACK; i++) {
            if (shackHitTimers[i] > 0) {
                shackHitTimers[i] = shackHitTimers[i] > dt ? shackHitTimers[i] - dt : 0;
                if (shackHitTimers[i] == 0) {
                    shackHitObjs[i] = null;
                }
            }
        }
        ObjPlayer player = GameLogic.player;

        // 1. Player saucer body-slam / landing stomp (40 HP, 0.55s cooldown)
        if (player != null && !player.deleted && player.crashState == 0 && player.fpPos != null) {
            int pdx = player.fpPos[0] - shackX;
            if (pdx < 0) {
                pdx = -pdx;
            }
            int pdy = player.fpPos[1] - shackCenterY;
            if (pdy < 0) {
                pdy = -pdy;
            }
            if (pdx <= halfW + 180224 && pdy <= halfH + 163840 && !wasRecentlyShackHit(player)) {
                int pSpd = (player.fpVel != null) ? VecMath.len2d(player.fpVel) : 0;
                // Approaching the roof to place the dish must not count as repeated stomps.
                if (pSpd >= 524288) {
                    recordShackHit(player, 36045); // 0.55s stomp/slam cooldown
                    if (outHitPos != null) {
                        outHitPos[0] = player.fpPos[0];
                        outHitPos[1] = player.fpPos[1];
                    }
                    return 40;
                }
            }
        }

        World w = GameLogic.world;
        if (w == null || w.vecObjectList == null) {
            return 0;
        }
        Vector<?> list = w.vecObjectList;
        int n = list.size();
        for (int i = 0; i < n; i++) {
            GameObj obj = (GameObj) list.elementAt(i);
            if (obj == null || obj.deleted || obj.fpPos == null || obj == player
                    || isNpcProxyObj(obj) || BossBridge.isBossProxyObj(obj)) {
                continue;
            }
            int cls = obj.objClass;
            boolean isBlast = (cls == GameObj.eObjBlastRadius);
            boolean isThrowable = isShackImpactObjectClass(cls);
            if (!isBlast && !isThrowable) {
                continue;
            }
            int padX = isBlast ? 229376 : (obj.grabbed ? 163840 : 147456);
            int padY = isBlast ? 229376 : (obj.grabbed ? 163840 : 147456);
            int dx = obj.fpPos[0] - shackX;
            if (dx < 0) {
                dx = -dx;
            }
            if (dx > halfW + padX) {
                continue;
            }
            int dy = obj.fpPos[1] - shackCenterY;
            if (dy < 0) {
                dy = -dy;
            }
            if (dy > halfH + padY) {
                continue;
            }
            if (wasRecentlyShackHit(obj)) {
                continue;
            }
            if (isBlast) {
                recordShackHit(obj, 39322); // 0.60s per-blast dedup
                if (outHitPos != null) {
                    outHitPos[0] = obj.fpPos[0];
                    outHitPos[1] = obj.fpPos[1];
                }
                return 55;
            }
            // 2. Swinging ANY HELD vehicle/crate/prop/animal/human directly into the Shack!
            if (obj.grabbed) {
                if (obj.fpVel == null || VecMath.len2d(obj.fpVel) < 327680) continue;
                recordShackHit(obj, 36045); // 0.55s swing cooldown
                if (outHitPos != null) {
                    outHitPos[0] = obj.fpPos[0];
                    outHitPos[1] = obj.fpPos[1];
                }
                return 45;
            }
            // 3. Thrown/flung vehicles, crates, boulders, animals, humans, tanks, rockets (>= 5.0 m/s)
            if (obj.fpVel == null) {
                continue;
            }
            int spd = VecMath.len2d(obj.fpVel);
            if (spd < 327680) { // >= 5.0 m/s ignores wandering cows/sheep while catching every throw/drop!
                continue;
            }
            if ((cls == GameObj.eObjMovingCar || cls == GameObj.eObjTank)
                    && obj.aiState != GameObj.eAIStateDropped
                    && (player == null || player.lastGrabbedObj != obj)) {
                int absVy = obj.fpVel[1] < 0 ? -obj.fpVel[1] : obj.fpVel[1];
                if (absVy < 131072 && spd < 786432) {
                    continue; // ignore gentle horizontal ambient traffic
                }
            }
            recordShackHit(obj, 36045); // 0.55s per-object dedup
            if (outHitPos != null) {
                outHitPos[0] = obj.fpPos[0];
                outHitPos[1] = obj.fpPos[1];
            }
            return 50;
        }
        return 0;
    }

    /**
     * Checks whether Radio Dale is struck on the ground by a thrown/swung car, tank, crate,
     * boulder, projectile, rocket, or explosion. Returns true on lethal impact!
     */
    public static boolean scanLethalImpactOnDale(int daleX, int daleCenterY, int hitRadiusFp) {
        World w = GameLogic.world;
        if (w == null || w.vecObjectList == null) {
            return false;
        }
        ObjPlayer player = GameLogic.player;
        tempSpawnPos[0] = daleX;
        tempSpawnPos[1] = daleCenterY;
        Vector<?> list = w.vecObjectList;
        int n = list.size();
        for (int i = 0; i < n; i++) {
            GameObj obj = (GameObj) list.elementAt(i);
            if (obj == null || obj.deleted || obj.fpPos == null || obj == player
                    || isNpcProxyObj(obj) || BossBridge.isBossProxyObj(obj)) {
                continue;
            }
            int cls = obj.objClass;
            if (cls == GameObj.eObjBlastRadius) {
                if (GameObj.isPointInsideRangeOfPoint(tempSpawnPos, obj.fpPos, hitRadiusFp + 262144)) {
                    return true;
                }
                continue;
            }
            if (!isShackImpactObjectClass(cls)) {
                continue;
            }
            if (!GameObj.isPointInsideRangeOfPoint(tempSpawnPos, obj.fpPos, hitRadiusFp + 131072)) {
                continue;
            }
            if (obj.grabbed || cls == GameObj.eObjRocket) {
                return true;
            }
            if (obj.fpVel == null) {
                continue;
            }
            int spd = VecMath.len2d(obj.fpVel);
            if (spd < 327680) { // >= 5.0 m/s
                continue;
            }
            if ((cls == GameObj.eObjMovingCar || cls == GameObj.eObjTank)
                    && obj.aiState != GameObj.eAIStateDropped
                    && (player == null || player.lastGrabbedObj != obj)) {
                int absVy = obj.fpVel[1] < 0 ? -obj.fpVel[1] : obj.fpVel[1];
                if (absVy < 131072 && spd < 786432) {
                    continue;
                }
            }
            return true;
        }
        return false;
    }

    private static boolean isShackImpactObjectClass(int cls) {
        return cls == GameObj.eObjInteractive
                || cls == GameObj.eObjMovingCar
                || cls == GameObj.eObjTank
                || cls == GameObj.eObjThrownProjectile
                || cls == GameObj.eObjRubble
                || cls == GameObj.eObjRocket
                || cls == GameObj.eObjCow
                || cls == GameObj.eObjSheep
                || cls == GameObj.eObjPig
                || cls == GameObj.eObjGoat
                || cls == GameObj.eObjCivilian
                || cls == GameObj.eObjFarmer
                || cls == GameObj.eObjSoldier
                || cls == GameObj.eObjCop
                || cls == GameObj.eObjPolitician
                || cls == GameObj.eObjKempyCommando
                || cls == GameObj.eObjScientist
                || cls == GameObj.eObjRedneck
                || cls == GameObj.eObjPresident;
    }

    private static boolean wasRecentlyShackHit(GameObj obj) {
        for (int i = 0; i < MAX_SHACK_HIT_TRACK; i++) {
            if (shackHitObjs[i] == obj && shackHitTimers[i] > 0) {
                return true;
            }
        }
        return false;
    }

    private static void recordShackHit(GameObj obj, int fpCooldown) {
        shackHitObjs[shackHitCursor] = obj;
        shackHitTimers[shackHitCursor] = fpCooldown;
        shackHitCursor = (shackHitCursor + 1) % MAX_SHACK_HIT_TRACK;
    }

    /**
     * Checks whether a thrown Signal Dish directly hits a hostile cop/soldier/tank/car/chopper.
     */
    public static boolean isThrownDishHittingEnemy(int dishX, int dishY, int hitRadiusFp) {
        World w = GameLogic.world;
        if (w == null || w.vecObjectList == null) {
            return false;
        }
        tempSpawnPos[0] = dishX;
        tempSpawnPos[1] = dishY;
        Vector<?> list = w.vecObjectList;
        int n = list.size();
        for (int i = 0; i < n; i++) {
            GameObj obj = (GameObj) list.elementAt(i);
            if (obj == null || obj.deleted || obj.fpPos == null || obj == GameLogic.player
                    || isNpcProxyObj(obj) || BossBridge.isBossProxyObj(obj)) {
                continue;
            }
            int cls = obj.objClass;
            if (cls == GameObj.eObjCop || cls == GameObj.eObjSoldier || cls == GameObj.eObjKempyCommando
                    || cls == GameObj.eObjTank || cls == GameObj.eObjMovingCar
                    || cls == GameObj.eObjArmyHelicopter || cls == GameObj.eObjMissileLauncher
                    || cls == GameObj.eObjFighterJet) {
                if (GameObj.isPointInsideRangeOfPoint(tempSpawnPos, obj.fpPos, hitRadiusFp)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Detonates the Ripped Signal Dish's 12m Pirate EMP Shock Burst against nearby hostile
     * cops, cars, soldiers, tanks, choppers, rockets, and bullets! Awards +500 PTS on hits.
     */
    public static int detonatePirateEmpBurst(int[] centerPos, int radiusFp) {
        if (centerPos == null) {
            return 0;
        }
        BossBridge.spawnEffect(38, 2, centerPos, 98304);
        BossBridge.spawnEffect(46, 6, centerPos, 85196);
        SoundBank.sfxPlay(80, false, 95, 0);

        World w = GameLogic.world;
        if (w == null || w.vecObjectList == null) {
            return 0;
        }
        int affected = 0;
        Vector<?> list = w.vecObjectList;
        int n = list.size();
        for (int i = 0; i < n; i++) {
            GameObj obj = (GameObj) list.elementAt(i);
            if (obj == null || obj.deleted || obj.fpPos == null || obj == GameLogic.player
                    || obj.isAbductionTarget || isNpcProxyObj(obj) || BossBridge.isBossProxyObj(obj)) {
                continue;
            }
            if (!GameObj.isPointInsideRangeOfPoint(centerPos, obj.fpPos, radiusFp)) {
                continue;
            }
            int cls = obj.objClass;
            if (cls == GameObj.eObjBullet || (cls == GameObj.eObjRocket && obj.subType != ObjRocket.eTypeMissilePlayer)) {
                obj.requestDelete();
                BossBridge.spawnEffect(46, 2, obj.fpPos, 58982);
                affected++;
                continue;
            }
            if (cls == GameObj.eObjCop || cls == GameObj.eObjSoldier || cls == GameObj.eObjKempyCommando
                    || cls == GameObj.eObjTank || cls == GameObj.eObjMovingCar
                    || cls == GameObj.eObjArmyHelicopter || cls == GameObj.eObjMissileLauncher
                    || cls == GameObj.eObjFighterJet || obj.objType == GameObj.eTypeHelicopter) {
                ShipBridge.applyEmpStunToEnemy(obj);
                obj.inflictPointDamage(131072, false, false, true, centerPos);
                BossBridge.spawnEffect(46, 3, obj.fpPos, 65536);
                affected++;
            }
        }
        if (affected > 0 && GameLogic.player != null) {
            GameLogic.player.awardPointsOnly(500);
        }
        return affected;
    }

    /**
     * Active 15s PIRATE RADIO OVERDRIVE AA Missile Scrambler:
     * Strips heat-seeking lock from hostile ObjRockets (subType != 7) within radiusFp (45m)
     * and smoothly deflects them away from the player saucer with cyan-lime static sparks!
     */
    public static int scrambleNearbyHostileRockets(
            int[] playerPos, int radiusFp, int dt, int clockMs, boolean emitSparks) {
        if (playerPos == null || GameLogic.world == null || GameLogic.world.vecObjectList == null) {
            return 0;
        }
        int scrambled = 0;
        Vector<?> list = GameLogic.world.vecObjectList;
        int n = list.size();
        for (int i = 0; i < n; i++) {
            GameObj obj = (GameObj) list.elementAt(i);
            if (obj == null || obj.deleted || obj.objClass != GameObj.eObjRocket || obj.fpPos == null) {
                continue;
            }
            if (!(obj instanceof ObjRocket)) {
                continue;
            }
            ObjRocket r = (ObjRocket) obj;
            if (r.grabbed || r.subType == ObjRocket.eTypeMissilePlayer) {
                continue;
            }
            if (!GameObj.isPointInsideRangeOfPoint(playerPos, r.fpPos, radiusFp)) {
                continue;
            }
            r.isHeatSeeking = false;
            r.fpHeatSeekingRotSpeed = 0;

            if (r.fpVel != null) {
                // Smooth +-65 deg/s chaotic angular deflection steered away from player!
                int sign = (((r.uid + (clockMs / 240)) & 1) == 0) ? 1 : -1;
                int angStep = (int) ((((long) sign * 3028764L) * (long) dt) >> 16); // ~65 deg/s
                int a = angStep & ANGLE_MASK;
                long s = FixedPoint.sinLut(a);
                long c = FixedPoint.sinLut((a + ANGLE_90) & ANGLE_MASK);
                int vx = r.fpVel[0];
                int vy = r.fpVel[1];
                int nvx = (int) ((((long) vx * c) >> 16) - (((long) vy * s) >> 16));
                int nvy = (int) ((((long) vx * s) >> 16) + (((long) vy * c) >> 16));
                // Also bias gently away from player so scrambled missiles veer cleanly wide
                tempDelta[0] = r.fpPos[0] - playerPos[0];
                tempDelta[1] = r.fpPos[1] - playerPos[1];
                int dist = VecMath.norm2d(tempDelta, tempDelta);
                if (dist > 65536) {
                    int push = (int) ((1966080L * (long) dt) >> 16);
                    nvx += (int) (((long) tempDelta[0] * (long) push) >> 16);
                    nvy += (int) (((long) tempDelta[1] * (long) push) >> 16);
                }
                r.fpVel[0] = nvx;
                r.fpVel[1] = nvy;
                r.setRotToPointInVelDirection();
            }
            if (emitSparks) {
                BossBridge.spawnEffect(46, 1, r.fpPos, 52429);
            }
            scrambled++;
        }
        return scrambled;
    }

    /**
     * v9 Permanent PIRATE JAMMER (-18% continuous hostile missile homing turn rate).
     * Hooked directly in ObjRocket.updateHeatSeeking() right before GameLogic.moveAngle(fpRot, r2, step)
     * so the -18% AA debuff lasts for the ENTIRE missile flight (fixing v8's 45ms decay-floor bug!).
     */
    public static int scaleRocketTurnStepForJammer(ObjRocket rocket, int step) {
        if (rocket == null || step <= 0 || rocket.subType == ObjRocket.eTypeMissilePlayer || !rocket.isHeatSeeking) {
            return step;
        }
        if (!CampaignManager.isPirateJammerUnlocked()) {
            return step;
        }
        return (step * 82) / 100;
    }

    /**
     * Retained for binary compatibility with RebornNpcWorld.process(); in v9 the exact -18%
     * Pirate Jammer turn-rate scaling is applied continuously via scaleRocketTurnStepForJammer()
     * in ObjRocket.updateHeatSeeking() (avoiding v8's 45ms decay floor and preventing double-dipping).
     */
    public static void applyPermanentPirateJammer() {
        // Continuous -18% scaling handled in ObjRocket.updateHeatSeeking() -> scaleRocketTurnStepForJammer().
    }

    /** Regular cargo and rescue targets count. Invisible encounter proxies do not. */
    public static boolean carriesRadioCargo(ObjPlayer player) {
        GameObj cargo = player.grabbedObj;
        return player.crashState == 0 && !player.deleted && cargo != null && !cargo.deleted
                && cargo.grabbed && !BossBridge.isBossProxyObj(cargo);
    }

    /** Read only. Overdrive will actually scramble the missile on this simulation tick. */
    public static boolean hasIncomingLock(ObjPlayer player) {
        World world = GameLogic.world;
        if (world == null || world.vecObjectList == null || player.fpPos == null) return false;
        Vector<?> list = world.vecObjectList;
        for (int i = 0, n = list.size(); i < n; i++) {
            Object item = list.elementAt(i);
            if (!(item instanceof ObjRocket)) continue;
            ObjRocket rocket = (ObjRocket) item;
            if (rocket.deleted || !rocket.isHeatSeeking || rocket.grabbed
                    || rocket.subType == ObjRocket.eTypeMissilePlayer
                    || rocket.fpPos == null || rocket.fpVel == null) continue;
            int vx = rocket.fpVel[0] - (player.fpVel == null ? 0 : player.fpVel[0]);
            int vy = rocket.fpVel[1] - (player.fpVel == null ? 0 : player.fpVel[1]);
            if (RadioRelay.closing(rocket.fpPos[0] - player.fpPos[0],
                    rocket.fpPos[1] - player.fpPos[1], vx, vy)) return true;
        }
        return false;
    }

    /**
     * Active 15s PIRATE RADIO OVERDRIVE Nevada Crystal Sonar:
     * Scans uncollected ObjCrystals within radiusFp (120m) into pre-allocated scratch arrays.
     */
    public static int scanNearbyCrystals(
            int[] playerPos, int radiusFp, int[] outX, int[] outY, int[] outType, int maxOut) {
        if (playerPos == null || outX == null || outY == null || outType == null || maxOut <= 0) {
            return 0;
        }
        World w = GameLogic.world;
        if (w == null || w.vecObjectList == null) {
            return 0;
        }
        int found = 0;
        Vector<?> list = w.vecObjectList;
        int n = list.size();
        for (int i = 0; i < n && found < maxOut; i++) {
            GameObj obj = (GameObj) list.elementAt(i);
            if (obj == null || obj.deleted || obj.objClass != GameObj.eObjCrystal || obj.fpPos == null) {
                continue;
            }
            if (obj instanceof ObjCrystal) {
                ObjCrystal c = (ObjCrystal) obj;
                if (c.collected) {
                    continue;
                }
            }
            if (GameObj.isPointInsideRangeOfPoint(playerPos, obj.fpPos, radiusFp)) {
                outX[found] = obj.fpPos[0];
                outY[found] = obj.fpPos[1];
                outType[found] = obj.subType;
                found++;
            }
        }
        return found;
    }

    /**
     * Spawns a radial fan of auto-homing physical ObjCrystals bursting out of (wx, wy)
     * straight into the player saucer via BossBridge.spawnHomingCrystal().
     */
    public static int spawnHomingCrystalBurst(int wx, int wy, int blueCount, int greenCount) {
        int total = (blueCount > 0 ? blueCount : 0) + (greenCount > 0 ? greenCount : 0);
        if (total <= 0 || GameLogic.world == null || GameLogic.player == null) {
            return 0;
        }
        int spawned = 0;
        int angStep = (ANGLE_MASK + 1) / total;
        int idx = 0;
        for (int b = 0; b < blueCount; b++) {
            int ang = (idx * angStep + (angStep >> 1)) & ANGLE_MASK;
            int rad = 117965 + ((idx & 1) * 65536); // 1.8m / 2.8m fan
            tempSpawnPos[0] = wx + (int) (((long) FixedPoint.sinLut((ang + ANGLE_90) & ANGLE_MASK) * (long) rad) >> 16);
            tempSpawnPos[1] = wy + (int) (((long) FixedPoint.sinLut(ang) * (long) rad) >> 16);
            if (BossBridge.spawnHomingCrystal(tempSpawnPos, ObjCrystal.eTypeBlue) != null) {
                spawned++;
            }
            idx++;
        }
        for (int g = 0; g < greenCount; g++) {
            int ang = (idx * angStep + (angStep >> 1)) & ANGLE_MASK;
            int rad = 104858 + ((idx & 1) * 65536); // 1.6m / 2.6m fan
            tempSpawnPos[0] = wx + (int) (((long) FixedPoint.sinLut((ang + ANGLE_90) & ANGLE_MASK) * (long) rad) >> 16);
            tempSpawnPos[1] = wy + (int) (((long) FixedPoint.sinLut(ang) * (long) rad) >> 16);
            if (BossBridge.spawnHomingCrystal(tempSpawnPos, ObjCrystal.eTypeGreen) != null) {
                spawned++;
            }
            idx++;
        }
        return spawned;
    }

    /**
     * Spawns 4 auto-homing crystals (1 Blue + 3 Green = +400 CR) bursting out of the collapsed Shack.
     */
    public static void spawnShackWreckageCrystals(int wx, int wy) {
        spawnHomingCrystalBurst(wx, wy - 131072, 1, 3);
    }

    /**
     * Awards crystals directly to the active save slot (never dirties untouched empty slots
     * because this only fires on real player Shack/Dale completion events!).
     */
    public static void awardCrystals(int amount) {
        if (amount <= 0) {
            return;
        }
        FrontEnd.totalCrystals += amount;
        PlatformBridge.saveOptionsAtomic();
    }

    /**
     * Safely repairs player saucer hull by pct% of fpMaxHealth (clamped to fpMaxHealth).
     */
    public static void healPlayerPercent(ObjPlayer player, int pct) {
        if (player == null || pct <= 0 || player.fpMaxHealth <= 0 || player.crashState != 0) {
            return;
        }
        int add = (int) (((long) player.fpMaxHealth * (long) pct) / 100L);
        player.fpHealth += add;
        if (player.fpHealth > player.fpMaxHealth) {
            player.fpHealth = player.fpMaxHealth;
        }
        if (ObjPlayer.shipStats != null) {
            player.updateHealthBar();
        }
    }

    /**
     * Requests vanilla camera screen shake safely.
     */
    public static void requestScreenShake(int fpAmp) {
        if (GameScreen.game != null) {
            GameScreen.game.requestScreenShake(fpAmp);
        }
    }

    /**
     * Displays world-space floating callout text safely.
     */
    public static void showWorldText(String text, int argbCol, int wx, int wy) {
        if (GameApp.gameScreen != null && text != null) {
            tempSpawnPos[0] = wx;
            tempSpawnPos[1] = wy;
            GameApp.gameScreen.addWorldTextMessageAtWorldPos(text, argbCol, tempSpawnPos);
        }
    }

    /**
     * Displays fixed HUD toast banner safely.
     */
    public static void showFixedBanner(String text, int argbCol, boolean flashing) {
        if (GameApp.gameScreen != null && text != null) {
            GameApp.gameScreen.addWorldTextMessageFixed(text, argbCol, flashing);
        }
    }

    public static int getDisplayWidth() {
        return GameScreen.displayWidth;
    }

    public static int getDisplayHeight() {
        return GameScreen.displayHeight;
    }

    public static BitmapFont getSmallFont() {
        return FrontEnd.fontSmall;
    }
}
