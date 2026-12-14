package com.fgol.reborn;

import com.fgol.game.*;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Exercise the real duel collision path with synthetic FGOL contact samples. */
public final class BossCounterTest {
    private static final int M = 1 << 16;
    private static final int X = 920 << 20;
    private static final int Y = 140 * M;
    private static int checks;
    private static final ObjPlayer player = new ObjPlayer();

    private static Field field(String key) throws Exception {
        Field field = RebornBosses.class.getDeclaredField(key);
        field.setAccessible(true);
        return field;
    }

    private static int[] pair(String key) throws Exception {
        return (int[]) field(key).get(null);
    }

    private static void set(String key, Object value) throws Exception {
        field(key).set(null, value);
    }

    private static int value(String key) throws Exception {
        return field(key).getInt(null);
    }

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private static void invokeWithPlayer(String method) throws Exception {
        Method fn = RebornBosses.class.getDeclaredMethod(method, ObjPlayer.class);
        fn.setAccessible(true);
        fn.invoke(null, player);
    }

    private static void setup(int boss, int hp) throws Exception {
        GameScreen.game = new GameLogic();
        GameLogic.world = new TiledLevel();
        GameLogic.player = player;
        player.fpPos[0] = TiledLevel.fpGameCameraX = X - 14 * M;
        player.fpPos[1] = TiledLevel.fpGameCameraY = Y;
        player.fpVel[0] = M;
        player.chainState = 0;
        RebornBosses.reset();
        set("activeBossId", boss);
        set("bossMaxHp", hp);
        set("bossHp", hp);
        set("defenseActive", true);
        pair("bossPos")[0] = X;
        pair("bossPos")[1] = Y;
    }

    private static void throwCargo(int offsetY, int vy, boolean module) throws Exception {
        GameObj cargo = new GameObj();
        cargo.fpPos[0] = X;
        cargo.fpPos[1] = Y + offsetY * M;
        cargo.fpVel[1] = vy * M;
        cargo.fpMass = M;
        GameLogic.world.vecObjectList.add(cargo);
        RebornBosses.registerPlayerThrownObj(cargo, module, 123);
        invokeWithPlayer("checkBossCollisions");
    }

    private static void lash(int x, int y, int speed) throws Exception {
        player.chainState = ObjPlayer.eChainStateDown;
        player.fpPosClaw[0] = X + x * M;
        player.fpPosClaw[1] = Y + y * M;
        player.fpVelClaw[0] = speed * M;
        invokeWithPlayer("checkBossCollisions");
    }

    private static void valkyrie() throws Exception {
        setup(RebornBosses.BOSS_VALKYRIE, 360);
        set("fpBayOpenTimer", M);
        throwCargo(-2, 30, false);
        check(value("fpBayOpenTimer") == M && value("bossHp") > 340, "dorsal impact stays armored");
        throwCargo(2, -30, false);
        check(value("fpBayOpenTimer") == 0 && value("bossHp") <= 314, "upward throw jams bay");
        int after = value("bossHp");
        invokeWithPlayer("checkBossCollisions");
        check(value("bossHp") == after, "same thrown object cannot score twice");
        setup(RebornBosses.BOSS_VALKYRIE, 360);
        set("fpBayOpenTimer", M);
        throwCargo(2, -30, true);
        check(value("fpBayOpenTimer") == M, "module flak cannot collect manual counter");
    }

    private static void icarus() throws Exception {
        setup(RebornBosses.BOSS_ICARUS, 480);
        int[] state = pair("satState");
        state[0] = state[1] = 1;
        pair("satX")[0] = X - 8 * M;
        pair("satX")[1] = X + 8 * M;
        pair("satY")[0] = pair("satY")[1] = Y + 6 * M;
        lash(-7, 3, 5);
        check(state[0] == 1, "idle claw cannot cut");
        lash(-7, 3, 32);
        check(state[0] == 0 && state[1] == 1 && field("defenseActive").getBoolean(null), "one link remains");
        lash(7, 3, 32);
        check(state[1] == 1, "no double cut on same swing");
        set("fpEmptyLashCooldown", 0);
        lash(7, 3, 32);
        check(state[1] == 0 && !field("defenseActive").getBoolean(null), "last cable drops shield");
        check(value("fpStaggerTimer") > 0, "last cut opens a hit window");
    }

    private static void nightshade() throws Exception {
        setup(RebornBosses.BOSS_NIGHTSHADE, 640);
        ((boolean[]) field("mirageActive").get(null))[0] = true;
        pair("mirageX")[0] = X + 11 * M;
        pair("mirageY")[0] = Y;
        lash(11, 0, 30);
        check(value("fpRevealReticleTimer") > 0, "last decoy leaves a mark");
        int before = value("bossHp");
        set("fpEmptyLashCooldown", 0);
        lash(0, 0, 30);
        check(before - value("bossHp") >= 64 && value("fpRevealReticleTimer") == 0, "manual follow-up spends mark");
        set("fpHitIFrames", 0);
        set("fpEmptyLashCooldown", 0);
        before = value("bossHp");
        lash(0, 0, 30);
        check(before - value("bossHp") < 20, "repeated lash gets ordinary damage");
    }

    private static void archon() throws Exception {
        setup(RebornBosses.BOSS_ARCHON, 880);
        set("bossPhase", 2);
        set("reportedHalfOrP2", true);
        set("fpTelegraphTimer", M);
        set("nextAttackKind", 2);
        invokeWithPlayer("updateTelegraphAimLine");
        int[] left = pair("telegraphAimEnd").clone();
        int[] right = pair("beamEndPos2").clone();
        check(left[1] > Y && right[1] < Y, "two distinct warnings bracket central gap");
        set("fpTelegraphTimer", M / 4);
        player.fpPos[1] = Y + 10 * M;
        Method release = RebornBosses.class.getDeclaredMethod("updateBossAttacks",
                ObjPlayer.class, boolean.class, boolean.class, int.class);
        release.setAccessible(true);
        release.invoke(null, player, true, true, M / 4);
        check(java.util.Arrays.equals(left, pair("beamEndPos"))
                && java.util.Arrays.equals(right, pair("beamEndPos2")), "beam follows warning after dodge");
        throwCargo(2, -30, false);
        check(value("bossHp") > 850, "late throw misses charge window");

        setup(RebornBosses.BOSS_ARCHON, 880);
        set("fpTelegraphTimer", M);
        set("nextAttackKind", 2);
        set("fpHyperArmorTimer", M);
        throwCargo(2, -30, false);
        check(value("bossHp") == 796 && value("fpTelegraphTimer") == 0, "cargo interrupts charge");
        check(value("attackIndex") == 1 && value("fpStaggerTimer") == 0, "attack spent without bypassing armor");
    }

    public static void main(String[] args) throws Exception {
        valkyrie();
        icarus();
        nightshade();
        archon();
        System.out.println("Boss counter checks passed: " + checks);
    }
}
