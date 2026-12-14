package com.fgol.game;

import com.fgol.platform.system.SoundBank;
import com.fgol.reborn.RebornBosses;
import com.fgol.reborn.RebornShipSystems;
import java.util.Vector;

/**
 * Package-private bridge inside com.fgol.game for Grabatron: REBORN v3 Aerial Duel Bosses.
 *
 * Exposes verified open-sky tilemap/terrain queries, bounds-checked Effects spawning,
 * package-private ScreenUpgrades ship index lookup, Shadow Grabbable ObjInteractive proxy
 * handoff for Boss Drones / Relay Pods / Monolith Shards (100% native ObjPlayer claw &
 * RebornGamepad whip-slingshot parity), mid-boss powerup/heal caps, and ObjBlastRadius /
 * ObjBullet player damage normalization hooks.
 *
 * Strictly obeys RENDER_AUDIT.md: ZERO raw GL calls, ZERO Effects out-of-range IDs,
 * ZERO per-frame heap allocations.
 */
public final class BossBridge {

    private static final int SKY_RAY_FLAGS =
            CollRequest.eFlagTestMap
                    | CollRequest.eFlagGetPos
                    | CollRequest.eFlagGetNormal
                    | CollRequest.eFlagRayStopInSolidSpace; // 65795

    private static final int MAX_SATELLITE_PROXIES = 4;
    private static final GameObj[] activeProxies = new GameObj[MAX_SATELLITE_PROXIES];
    private static int allowedMidBossHealUid = -1;

    private static final int[] rayFrom = new int[2];
    private static final int[] rayTo = new int[2];
    private static final int[] tempSpawnPos = new int[2];
    private static final CollRequest skyRayReq = new CollRequest();

    private BossBridge() {
    }

    /**
     * Returns true if world point (fpX, fpY) is out of playable world bounds or inside solid terrain.
     */
    public static boolean isPointInSolidTerrain(int fpX, int fpY) {
        TiledLevel tl = GameScreen.tiledLevel;
        if (tl == null) {
            return false;
        }
        int maxX = TiledLevel.fpWorldMaxX - 524288;
        int maxY = TiledLevel.fpWorldMaxY - 65536;
        if (fpX < 524288 || fpX >= maxX || fpY < 65536 || fpY >= maxY) {
            return true;
        }
        return tl.collTestPointWorldSpace(fpX, fpY, false);
    }

    /**
     * True iff (fpX, fpY) is clear of solid terrain, has no ceiling above it,
     * and an upward tilemap raycast to the top of the sky hits nothing.
     */
    public static boolean hasOpenSkyAbove(int fpX, int fpY) {
        TiledLevel tl = GameScreen.tiledLevel;
        if (tl == null) {
            return true;
        }
        if (isPointInSolidTerrain(fpX, fpY)) {
            return false;
        }
        int ceilY = tl.getCeilingWorldSpace(fpX, fpY);
        if (ceilY > 0 && ceilY <= fpY) {
            return false;
        }
        skyRayReq.set(SKY_RAY_FLAGS, -1, -1);
        return !tl.collTestRay(skyRayReq, fpX, fpY, fpX, 65536);
    }

    /**
     * Downward raycast from upper sky (y = 1.0m) against tilemap AND static buildings/obstacles
     * (typeMask = 1 << eTypeObstacle = 8), returning the highest open-sky surface Y at fpX.
     */
    public static int getOpenSkySurfaceY(int fpX) {
        if (GameLogic.world == null || GameScreen.tiledLevel == null) {
            return 3932160;
        }
        int maxX = TiledLevel.fpWorldMaxX - 524288;
        int clampedX = fpX;
        if (clampedX < 524288) {
            clampedX = 524288;
        } else if (clampedX > maxX) {
            clampedX = maxX;
        }
        int maxY = TiledLevel.fpWorldMaxY - 65536;
        if (maxY <= 131072) {
            return 3932160;
        }
        rayFrom[0] = clampedX;
        rayFrom[1] = 65536;
        rayTo[0] = clampedX;
        rayTo[1] = maxY;
        skyRayReq.set(CollRequest.cReqTunnelingRayCast, 8, -1);
        if (GameLogic.world.testRay(skyRayReq, rayFrom, rayTo)) {
            if (skyRayReq.inSolidSpace) {
                return 65536;
            }
            return skyRayReq.fpHitPos[1];
        }
        return maxY;
    }

    /**
     * Verifies an aerial hull box (center fpX/fpY, half-extents fpHalfW/fpHalfH) has open sky
     * overhead, all 4 corners outside solid rock, and an unobstructed horizontal span.
     */
    public static boolean isHullInOpenSky(int fpX, int fpY, int fpHalfW, int fpHalfH) {
        if (!hasOpenSkyAbove(fpX, fpY)) {
            return false;
        }
        int leftX = fpX - fpHalfW;
        int rightX = fpX + fpHalfW;
        int topY = fpY - fpHalfH;
        int botY = fpY + fpHalfH;
        if (isPointInSolidTerrain(leftX, topY)
                || isPointInSolidTerrain(rightX, topY)
                || isPointInSolidTerrain(leftX, botY)
                || isPointInSolidTerrain(rightX, botY)) {
            return false;
        }
        TiledLevel tl = GameScreen.tiledLevel;
        if (tl != null) {
            skyRayReq.set(SKY_RAY_FLAGS, -1, -1);
            if (tl.collTestRay(skyRayReq, leftX, fpY, rightX, fpY)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns true iff moving from (fromX, fromY) to (toX, toY) is clear of tilemap terrain.
     */
    public static boolean testMoveClearOfTerrain(int fromX, int fromY, int toX, int toY) {
        if (isPointInSolidTerrain(toX, toY)) {
            return false;
        }
        TiledLevel tl = GameScreen.tiledLevel;
        if (tl == null) {
            return true;
        }
        int maxX = TiledLevel.fpWorldMaxX - 524288;
        int maxY = TiledLevel.fpWorldMaxY - 65536;
        if (fromX < 524288 || fromX >= maxX || fromY < 65536 || fromY >= maxY) {
            return true;
        }
        skyRayReq.set(SKY_RAY_FLAGS, -1, -1);
        return !tl.collTestRay(skyRayReq, fromX, fromY, toX, toY);
    }

    /**
     * Raycasts a boss beam against world terrain, writing the impact point (or endX/endY if clear)
     * into outEnd[0..1]. Returns true if terrain terminated the beam.
     */
    public static boolean raycastBeamEnd(int startX, int startY, int endX, int endY, int[] outEnd) {
        outEnd[0] = endX;
        outEnd[1] = endY;
        TiledLevel tl = GameScreen.tiledLevel;
        if (tl == null) {
            return false;
        }
        int maxX = TiledLevel.fpWorldMaxX - 524288;
        int maxY = TiledLevel.fpWorldMaxY - 65536;
        int sx = startX < 524288 ? 524288 : (startX >= maxX ? maxX - 1 : startX);
        int sy = startY < 65536 ? 65536 : (startY >= maxY ? maxY - 1 : startY);
        int ex = endX < 524288 ? 524288 : (endX >= maxX ? maxX - 1 : endX);
        int ey = endY < 65536 ? 65536 : (endY >= maxY ? maxY - 1 : endY);
        skyRayReq.set(SKY_RAY_FLAGS, -1, -1);
        if (tl.collTestRay(skyRayReq, sx, sy, ex, ey)) {
            outEnd[0] = skyRayReq.fpHitPos[0];
            outEnd[1] = skyRayReq.fpHitPos[1];
            return true;
        }
        return false;
    }

    /**
     * Bounds-checked Effects.create wrapper (presets 0..49, default layer 2).
     */
    public static int spawnEffect(int preset, int count, int[] fpPos, int fpScale) {
        if (GameScreen.effects == null || fpPos == null || preset < 0 || preset >= Effects.eNumPresets || count <= 0) {
            return -1;
        }
        return GameScreen.effects.create(preset, count, fpPos, fpScale);
    }

    /**
     * Bounds-checked Effects.create wrapper with explicit draw layer (0=back, 1=mid, 2=front).
     */
    public static int spawnEffectLayer(int preset, int count, int[] fpPos, int fpScale, int layer) {
        if (GameScreen.effects == null || fpPos == null || preset < 0 || preset >= Effects.eNumPresets || count <= 0) {
            return -1;
        }
        int safeLayer = layer < 0 ? 0 : (layer > 2 ? 2 : layer);
        return GameScreen.effects.create(preset, count, fpPos, fpScale, safeLayer);
    }

    /**
     * Returns active ship index [0..5] from package-private ScreenUpgrades.
     */
    public static int getCurrentShip() {
        int s = ScreenUpgrades.ship;
        if (s < 0) {
            return 0;
        }
        if (s > 5) {
            return 5;
        }
        return s;
    }

    // =========================================================================
    // V3 SHADOW GRABBABLE SATELLITE PROXY HANDOFF (LOCKED API)
    // =========================================================================

    /**
     * Locked v3 API: returns true iff obj is an active hidden Boss Satellite proxy
     * (Valkyrie Wasp-Drone, Icarus Relay Pod, or Archon Monolith Shard).
     * Allows RebornGamepad & ShipBridge.canClawLiftObj to treat boss satellites as
     * native non-abductee throwable projectiles!
     */
    public static boolean isBossProxyObj(GameObj obj) {
        if (obj == null) {
            return false;
        }
        for (int i = 0; i < MAX_SATELLITE_PROXIES; i++) {
            if (activeProxies[i] == obj) {
                return true;
            }
        }
        return NpcBridge.isNpcProxyObj(obj);
    }

    /**
     * Returns the player's ship-scaled claw grab radius (16.16 FP metres) for satellite snatching.
     */
    public static int getClawGrabRadiusForSatellite() {
        return RebornShipSystems.getClawGrabRadius(ObjPlayer.cfpClawGrabSize >> 1);
    }

    /**
     * Allocates a hidden ObjInteractive(eTypeA51Crate) physics proxy at (fpX, fpY) for satellite slot [0..3].
     * hidden=true suppresses vanilla crate rendering & MissionManager counting while preserving
     * 100% native ObjPlayer claw physics, touch swipe-fling, and RebornGamepad whip-slingshot!
     */
    public static GameObj spawnSatelliteProxy(int slot, int fpX, int fpY, int fpMass) {
        if (slot < 0 || slot >= MAX_SATELLITE_PROXIES) {
            return null;
        }
        releaseSatelliteProxy(slot);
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
        proxy.fpMass = fpMass > 0 ? fpMass : 131072; // 2.0 medium-heavy crisp whip feel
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
     * Executes ObjPlayer's exact native claw grab handoff on a freshly spawned satellite proxy:
     * closes claw (clawState=1 -> 2, triggers SOLARIS-0 ship6_claw_closed!), engages chain pendulum,
     * and preserves 100% native touch & Ritmix GP-030BT whip-slingshot throw!
     */
    public static boolean attachSatelliteToPlayerClaw(ObjPlayer player, GameObj proxy) {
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
        player.clawState = ObjPlayer.eClawStateClosing; // 1 -> ObjPlayer promotes to 2 in ~2 frames (and BUG-03 handles Frame-0 whip!)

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
        RebornShipSystems.onClawGrab(proxy);
        SoundBank.sfxPlay(31, false, 100, 0);
        return true;
    }

    /**
     * Leak-free cleanup of a single satellite proxy slot (safe even if currently held by player!).
     */
    public static void releaseSatelliteProxy(int slot) {
        if (slot < 0 || slot >= MAX_SATELLITE_PROXIES) {
            return;
        }
        GameObj proxy = activeProxies[slot];
        activeProxies[slot] = null;
        if (proxy != null) {
            ObjPlayer player = GameLogic.player;
            if (player != null && player.grabbedObj == proxy) {
                player.notifyGrabbedObjDeleted();
            }
            if (!proxy.deleted) {
                proxy.requestDelete();
            }
        }
    }

    /**
     * Releases all active shadow satellite proxies AND purges any orphaned saved proxies
     * restored from savegame.bin on Continue Game (P1-V3-01: hidden A51Crate with
     * numHitsToDestroy >= 50). Safe even if currently clamped in ObjPlayer.grabbedObj!
     */
    public static void clearAllSatelliteProxies() {
        // This runs during phase changes, too. Dale owns his live proxies until
        // his own reset. Only unclaimed hidden crates are orphans on Continue.
        for (int i = 0; i < MAX_SATELLITE_PROXIES; i++) {
            releaseSatelliteProxy(i);
        }
        World w = GameLogic.world;
        if (w != null && w.vecObjectList != null) {
            ObjPlayer player = GameLogic.player;
            Vector<?> list = w.vecObjectList;
            int n = list.size();
            for (int i = 0; i < n; i++) {
                GameObj obj = (GameObj) list.elementAt(i);
                if (obj != null && !obj.deleted
                        && obj.objClass == GameObj.eObjInteractive
                        && obj.subType == ObjInteractive.eTypeA51Crate
                        && obj.hidden
                        && !NpcBridge.isNpcProxyObj(obj)
                        && obj.numHitsToDestroy >= 50) {
                    if (player != null && player.grabbedObj == obj) {
                        player.notifyGrabbedObjDeleted();
                    }
                    if (player != null && player.lastGrabbedObj == obj) {
                        player.lastGrabbedObj = null;
                    }
                    obj.hidden = true;
                    obj.requestDelete();
                }
            }
        }
        allowedMidBossHealUid = -1;
    }

    /**
     * Mid-boss sustain cap (v9): disables vanilla Ultimate Power drops during boss duels,
     * caps Health Orbs to maxHealHp (<= 25 HP), and allows at most 1 active orb per encounter
     * cooldown window (20s Story/Apex I-III, 25s Apex IV-V). Returns true if a new orb claimed it.
     */
    public static boolean enforceMidBossPowerupCap(int apexRank, int maxHealHp, boolean canAllowNewOrb) {
        World w = GameLogic.world;
        if (w == null || w.vecObjectList == null) {
            return false;
        }
        int maxHealFp = maxHealHp << 16;
        boolean claimedNew = false;
        boolean allowedStillAlive = false;
        Vector<?> list = w.vecObjectList;
        int n = list.size();
        for (int i = 0; i < n; i++) {
            GameObj obj = (GameObj) list.elementAt(i);
            if (obj == null || obj.deleted || obj.objClass != GameObj.eObjPowerUp) {
                continue;
            }
            if (!(obj instanceof ObjPowerUp)) {
                continue;
            }
            ObjPowerUp pu = (ObjPowerUp) obj;
            if (pu.subType == ObjPowerUp.eTypeUltimate) {
                pu.requestDelete();
            } else if (pu.subType == ObjPowerUp.eTypeHealth) {
                if (pu.uid == allowedMidBossHealUid) {
                    allowedStillAlive = true;
                    if (pu.fpHealthForCollecting > maxHealFp) {
                        pu.fpHealthForCollecting = maxHealFp;
                    }
                } else if (canAllowNewOrb && allowedMidBossHealUid < 0 && !claimedNew) {
                    allowedMidBossHealUid = pu.uid;
                    allowedStillAlive = true;
                    claimedNew = true;
                    if (pu.fpHealthForCollecting > maxHealFp) {
                        pu.fpHealthForCollecting = maxHealFp;
                    }
                } else {
                    pu.requestDelete();
                }
            }
        }
        if (allowedMidBossHealUid >= 0 && !allowedStillAlive) {
            allowedMidBossHealUid = -1;
        }
        return claimedNew;
    }

    /**
     * Legacy helper retained for binary compatibility; v3 bosses supply Drones/Pods/Shards instead of free crates.
     */
    public static GameObj spawnOrdnancePod(int fpX, int fpY, int fpVelX, int fpVelY) {
        World w = GameLogic.world;
        if (w == null || isPointInSolidTerrain(fpX, fpY)) {
            return null;
        }
        GameObj raw = w.allocateGameObj(GameObj.eObjInteractive);
        if (!(raw instanceof ObjInteractive)) {
            return null;
        }
        ObjInteractive pod = (ObjInteractive) raw;
        tempSpawnPos[0] = fpX;
        tempSpawnPos[1] = fpY;
        pod.initNewObj(tempSpawnPos, null, ObjInteractive.eTypeA51Crate);
        pod.fpPos[0] = fpX;
        pod.fpPos[1] = fpY;
        pod.fpLastPos[0] = fpX;
        pod.fpLastPos[1] = fpY;
        pod.fpVel[0] = fpVelX;
        pod.fpVel[1] = fpVelY;
        pod.fpMass = 131072;
        pod.numHitsToChangeState = 3;
        pod.numHitsToDestroy = 5;
        pod.atRest = false;
        pod.atRestFrames = 0;
        pod.wakeFromRest();
        pod.setAIState(GameObj.eAIStateIdle);
        pod.refreshCollision();
        w.refreshObjInCollWorld(pod);
        return pod;
    }

    /**
     * Spawns a physical ObjCrystal at pos and immediately engages native auto-homing flight
     * straight into the player saucer (fpCollectLockTime = 0.15s, autoCollecting = true) so
     * boss/NPC crystal showers visibly arc into the saucer and NEVER float abandoned offscreen!
     */
    public static ObjCrystal spawnHomingCrystal(int[] pos, int crystalType) {
        if (pos == null || pos.length < 2 || GameLogic.world == null || GameLogic.player == null
                || GameScreen.effects == null || GameLogic.player.losingLastLife) {
            return null;
        }
        int safeType = (crystalType < ObjCrystal.eTypeRed || crystalType > ObjCrystal.eTypeBlack)
                ? ObjCrystal.eTypeGreen : crystalType;
        int sx = pos[0];
        int sy = pos[1];
        int maxX = TiledLevel.fpWorldMaxX - 524288;
        int maxY = TiledLevel.fpWorldMaxY - 65536;
        if (maxX > 524288) {
            if (sx < 524288) {
                sx = 524288;
            } else if (sx > maxX) {
                sx = maxX;
            }
        }
        if (maxY > 65536) {
            if (sy < 65536) {
                sy = 65536;
            } else if (sy > maxY) {
                sy = maxY;
            }
        }
        tempSpawnPos[0] = sx;
        tempSpawnPos[1] = sy;
        ObjCrystal c = ObjCrystal.spawn(tempSpawnPos, safeType, false);
        if (c != null) {
            c.fpCollectLockTime = 9830; // 0.15s quick lock before collection snap
            c.autoCollecting = true;
            c.fpAutoCollectPos[0] = c.fpPos[0];
            c.fpAutoCollectPos[1] = c.fpPos[1];
            c.fpAutoCollectLerp = 0;
        }
        return c;
    }

    /**
     * Hook called from ObjBlastRadius.aiUpdateStateIdle() when obj.objClass == 0 (player).
     * Enforces v3 boss missile damage, per-projectile multi-hit scaling, and Apex scaling.
     */
    public static int adjustPlayerBlastDamage(ObjBlastRadius blast, int rawFpDamage) {
        return RebornBosses.adjustPlayerBlastDamage(blast, rawFpDamage);
    }

    /**
     * Hook called from ObjBullet.aiUpdateStateIdle() when obj.objClass == 0 (player).
     * Enforces v3 boss bolt damage, per-projectile multi-hit scaling, and Apex scaling.
     */
    public static int adjustPlayerBulletDamage(ObjBullet bullet, int rawFpDamage) {
        return RebornBosses.adjustPlayerBulletDamage(bullet, rawFpDamage);
    }
}
