package com.fgol.reborn;

import com.fgol.game.*;
import com.fgol.platform.system.Host;
import java.io.File;
import java.nio.file.Files;
import java.nio.ByteBuffer;
import static com.fgol.reborn.CampaignManager.*;

/** Drive production callbacks, advancing all stages without setting private progress fields. */
public final class DeadAirRouteTest {
    private static int checks, nextUid = 10;
    private static final ObjPlayer pilot = new ObjPlayer();

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(getCurrentStageCode() + " " + message);
        checks++;
    }

    private static void stage(int expected) {
        check(getStageIndex() == expected, "expected " + STAGE_CODES[expected]);
    }

    private static void fly(int x, int y, int ticks) {
        pilot.fpPos[0] = x << 20;
        pilot.fpPos[1] = y << 20;
        for (int i = 0; i < ticks; i++) processFrame();
    }

    private static GameObj grab(int x) {
        GameObj obj = new GameObj();
        obj.uid = nextUid++;
        obj.objType = 4;
        obj.objClass = 8;
        obj.fpPos[0] = x << 20;
        obj.fpPos[1] = 12 << 20;
        pilot.grabbedObj = obj;
        onCargoGrab(obj);
        return obj;
    }

    private static void release(int x, int vx, int vy) {
        GameObj obj = pilot.grabbedObj;
        obj.fpPos[0] = x << 20;
        obj.fpVel[0] = vx << 16;
        obj.fpVel[1] = vy << 16;
        pilot.grabbedObj = null;
        onCargoRelease(obj, (int) Math.hypot(obj.fpVel[0], obj.fpVel[1]));
    }

    private static void reload() {
        save();
        reloadForActiveSlot();
        onNewGame();
    }

    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("dead-air-").toFile();
        try {
            Host.instance = new Host();
            Host.instance.root = root;
            GameLogic.world = new TiledLevel();
            GameLogic.player = pilot;
            GameScreen.game = new GameLogic();
            GameApp.lastFrameTime = 100;
            ShipBridge.tier = ShipBridge.liftTier = 5;
            ShipBridge.power = 180;
            load();
            onNewGame();
            fly(260, 9, 16);
            check(CommsDialogUI.lastLine1().contains("ROUTINE HARVEST"), "story opens before side jobs");
            for (int i = 0; i < 12; i++) onStageWorldAction(0, 260, 10, nextUid++);
            stage(STAGE_1A);
            onStageWorldAction(1, 260, 10, nextUid++);
            stage(STAGE_1B);
            fly(90, 10, 1);
            grab(90); release(90, 14, 0);
            stage(STAGE_1B);
            grab(90); release(90, -14, 0);
            stage(STAGE_1C);
            onVanillaMissionSuccess(13);
            stage(STAGE_2A);
            onBossDefeated(BOSS_VALKYRIE, false);
            stage(STAGE_2A);
            fly(470, 10, 1);
            for (int i = 0; i < 12; i++) onStageWorldAction(i % 4, 470, 10, nextUid++);
            stage(STAGE_2A);
            GameObj bait = grab(470);
            stage(STAGE_2B);
            fly(475, 10, 1);
            check(getStageProgress() == 5, "continuous tow");
            release(475, 0, 0);
            grab(475);
            fly(480, 10, 1);
            stage(STAGE_2B);
            fly(483, 10, 1);
            stage(STAGE_2C);
            release(560, 0, 0);
            onCargoRelease(bait, 18 << 16);
            stage(STAGE_2C);
            grab(560); release(560, 14, 0);
            stage(STAGE_2D);
            onBossDefeated(BOSS_VALKYRIE, false);
            stage(STAGE_3A);
            int afterBoss = FrontEnd.totalCrystals;
            onBossDefeated(BOSS_VALKYRIE, false);
            check(FrontEnd.totalCrystals == afterBoss, "duplicate boss death cannot pay again");
            fly(730, 11, 1);
            fly(734, 11, 1);
            fly(735, 5, 1);
            fly(737, 11, 1);
            stage(STAGE_3A);
            fly(743, 11, 1);
            stage(STAGE_3B);
            grab(755); release(755, 0, -13);
            stage(STAGE_3C);
            for (int i = 0; i < 10; i++) onStageWorldAction(3, 835, 9, nextUid++, 4, 8);
            stage(STAGE_3C);
            check(!CampaignBridge.radarCleared, "traffic cannot clear radar");
            CampaignBridge.radarCleared = true;
            fly(835, 10, 1);
            stage(STAGE_3D);
            onBossDefeated(BOSS_ICARUS, false);
            stage(STAGE_4A);
            fly(934, 10, 1);
            stage(STAGE_4A);
            pilot.chainState = ObjPlayer.eChainStateDown;
            fly(934, 10, 1);
            stage(STAGE_4B);
            onStageWorldAction(1, 940, 10, nextUid++, 4, 14);
            stage(STAGE_4B);
            onStageWorldAction(3, 941, 10, nextUid++, 4, 14);
            stage(STAGE_4C);
            grab(973); release(980, 22, 0);
            check(getStageProgress() == 0, "fast throw rejected");
            grab(980); release(980, 1, 1);
            check(getStageProgress() == 0, "stationary lift rejected");
            GameObj decoy = grab(973); release(980, 1, 1);
            saveRunState();
            loadRunState();
            pilot.grabbedObj = decoy;
            onCargoGrab(decoy);
            release(1030, 1, 1);
            stage(STAGE_4C);
            check(getTargetTileX() == 1030, "next transmitter");
            saveRunState();
            File run = new File(root, slotFile("reborn_runstate.bin"));
            byte[] oldRun = Files.readAllBytes(run.toPath());
            ByteBuffer.wrap(oldRun).putInt(4, 2);
            Files.write(run.toPath(), java.util.Arrays.copyOf(oldRun, oldRun.length - 4));
            int bountyBefore = getRunDirectBountyCrystals();
            loadRunState();
            check(bountyBefore > 0 && bountyBefore == getRunDirectBountyCrystals(), "legacy v2 run without decoy UID");
            check(!run.exists(), "Continue consumes runstate");
            reload();
            File campaign = new File(root, slotFile("reborn_campaign.bin"));
            check(campaign.length() == 101, "v4 byte layout");
            check(getStageProgress() == 1, "decoy checkpoint survives");
            byte[] checkpoint = Files.readAllBytes(campaign.toPath());
            byte[] legacy = checkpoint.clone();
            ByteBuffer.wrap(legacy).putInt(57, 7); // v9.1: seven of eight generic kills
            Files.write(campaign.toPath(), legacy);
            reloadForActiveSlot();
            stage(STAGE_4C);
            check(getStageProgress() == 0, "legacy kills are not planted decoys");
            Files.write(campaign.toPath(), checkpoint);
            reloadForActiveSlot();
            grab(980); release(980, 1, 1);
            stage(STAGE_4C);
            grab(1025); release(1030, 1, 1);
            stage(STAGE_4D);
            onBossDefeated(BOSS_NIGHTSHADE, false);
            stage(STAGE_5A);
            fly(1120, 10, 1);
            check(getTargetTileX() == 1135, "east entrance");
            grab(1135); release(1135, 0, 2);
            stage(STAGE_5B);
            fly(1135, 22, 1);
            stage(STAGE_5C);
            onAlienRescuedAt(1050, 28, 501);
            onAlienRescuedAt(1050, 28, 501);
            onAlienRescuedAt(1050, 8, 502);
            check(getCh5RescuedKinCount() == 1, "duplicate and surface rescues rejected");
            for (int i = 502; i <= 505; i++) onAlienRescuedAt(1050, 28, i);
            stage(STAGE_5D);
            onPresidentAbducted();
            stage(STAGE_6A);
            pilot.chainState = ObjPlayer.eChainStateUp;
            fly(1000, 8, 2);
            stage(STAGE_6A);
            pilot.chainState = ObjPlayer.eChainStateDown;
            fly(1000, 8, 1);
            stage(STAGE_6B);
            pilot.chainState = ObjPlayer.eChainStateUp;
            fly(1020, 8, 20);
            check(getStage6BBeaconMask() == 0, "no passive sync");
            pilot.chainState = ObjPlayer.eChainStateDown;
            fly(1020, 8, 8);
            check(getStage6BBeaconMask() == 2, "center beacon first");
            reload();
            check(getStage6BBeaconMask() == 2, "center beacon persisted");
            fly(1085, 8, 8);
            fly(940, 8, 8);
            stage(STAGE_6C);
            onBossDefeated(BOSS_ARCHON, false);
            stage(STAGE_MASTERY);
            check(isShip6BlueprintUnlocked() && getUnlockedClueCount() == 6, "story reward");
            reload();
            stage(STAGE_MASTERY);
            PlatformBridge.slot = 1;
            reloadForActiveSlot();
            stage(STAGE_1A);
            check(!isShip6BlueprintUnlocked(), "independent empty slot");
            onRadioDishRelayed();
            check(onRadioDaleAbducted(), "repair route unlocks");
            reload();
            check(isRadioDishRelayed() && !isRadioShackWrecked() && isPirateJammerUnlocked(), "repair persists");
            PlatformBridge.slot = 0;
            reloadForActiveSlot();
            check(!isRadioDishRelayed(), "station flags independent");
            stage(STAGE_MASTERY);
            System.out.println("DeadAirRouteTest: " + checks + " checks passed");
        } finally {
            for (File f : root.listFiles()) Files.delete(f.toPath());
            Files.delete(root.toPath());
        }
    }
}
