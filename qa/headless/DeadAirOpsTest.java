package com.fgol.game;

import com.fgol.platform.system.Host;
import com.fgol.reborn.CampaignManager;
import com.fgol.reborn.RebornOps;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import static com.fgol.reborn.RebornOps.*;

/** Real side-op callbacks on a deterministic, simulated map. No vanilla physics is run. */
public final class DeadAirOpsTest {
    private static int uid = 50;
    private static int checks;
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label + " / HUD " + getRadarOpLine());
        checks++;
    }

    private static void campaign(String field, int value) throws Exception {
        Field f = CampaignManager.class.getDeclaredField(field);
        f.setAccessible(true);
        f.setInt(null, value);
    }

    private static void chapter(int number) throws Exception {
        campaign("chapter", number - 1);
        campaign("stageIndex", new int[]{0, 0, 3, 7, 11, 15, 19}[number]);
        GameLogic.world.vecObjectList.clear();
    }

    private static GameObj obj(int cls, int sub, int x, int y) {
        GameObj o = new GameObj();
        o.uid = uid++;
        o.objType = cls == 27 ? 8 : 2;
        o.objClass = cls;
        o.subType = sub;
        o.numHitsToDestroy = 6;
        at(o,x,y);
        return o;
    }

    private static void at(GameObj o, int x, int y) {
        o.fpPos[0] = TiledLevel.tileCentreToWorldX(x);
        o.fpPos[1] = y << 20;
    }

    private static void fly(int x, int y, int ms) {
        at(GameLogic.player,x,y);
        for (; ms > 0; ms -= 100) processFrame(x, y, Math.min(ms, 100));
        String line = getRadarOpLine();
        if (line != null && (line.length() > 42 || !line.matches("[A-Z0-9 ./'%+:>-]+")))
            throw new AssertionError("Unsafe radar line " + line);
    }

    private static void grab(GameObj o) {
        o.grabbed = true;
        GameLogic.player.grabbedObj = o;
        onClawGrab(o);
    }

    private static void release(GameObj o, int speed) {
        GameLogic.player.grabbedObj = null;
        o.grabbed = false;
        o.fpVel[0] = speed << 16;
        onClawRelease(o, speed << 16);
    }

    private static void hit(GameObj o, int x, int y) {
        release(o, 16);
        at(o,x,y);
        fly(x,y,100);
    }

    private static void scenario() throws Exception {
        GameLogic.world = new TiledLevel();
        GameLogic.player = new ObjPlayer();
        chapter(1);
        resetOpsDataToEmpty();
        onNewGame();
        fly(239, 8, 100);
        GameObj car = obj(3,17,239,12);
        grab(car);
        release(car, 0);
        fly(239,8,200);
        check(!isOpCompleted(OP_1_1), "cannot repark the same car in place");
        at(car,245,12);
        grab(car);
        at(car,239,12);
        release(car,15);
        onWorldAction(3,8,27,0,350,8,uid++);
        fly(239,8,100);
        check(!isOpCompleted(OP_1_1), "a distant kill never turns a throw into a delivery");
        at(car,245,12);
        grab(car);
        at(car,239,12);
        release(car,0);
        fly(239,8,100);
        check(isOpCompleted(OP_1_1) && FrontEnd.totalCrystals == 950, "clean delivery");
        check(getBlueprintDiscountPct(1) == 6, "first fragment saves six percent");
        GameObj truck = obj(3,18,23,10);
        release(truck,15);
        fly(23,8,100);
        check(!isOpCompleted(OP_1_2), "release without flight");
        grab(truck);
        at(truck,25,10);
        fly(23,8,100);
        check(!isOpCompleted(OP_1_2), "regrab cancels shot");
        hit(truck,23,10);
        check(!isOpCompleted(OP_1_2), "release from inside relay rectangle cannot score");
        at(truck,30,10);
        release(truck,16);
        at(truck,23,10);
        truck.fpVel[0] = 0;
        fly(23,8,100);
        check(!isOpCompleted(OP_1_2), "stalled projectile cannot score");
        at(truck,30,10);
        hit(truck,23,10);
        check(isOpCompleted(OP_1_2), "transit through relay");
        check(getBlueprintDiscountPct(1) == 14, "both local jobs help the next purchase");
        chapter(2);
        fly(468,9,100);
        fly(542,10,500);
        check(isOpInProgress() && getActiveOpTargetTileX()==542,"high gate rejects a flat pass");
        fly(540,6,42000);
        check(!isOpCompleted(OP_2_1),"unfinished race");
        fly(580,9,90000);
        fly(468,9,100);
        fly(542,6,100);
        fly(616,9,100);
        check(isOpCompleted(OP_2_1),"retry after timeout");
        GameObj far = obj(27,0,550,8), near = obj(27,0,609,8);
        GameLogic.world.vecObjectList.add(far);
        GameLogic.world.vecObjectList.add(near);
        fly(610,8,2000);
        check(getHvtWorldPos()[0] == near.fpPos[0] && near.numHitsToDestroy == 6, "nearest real unit, untouched health");
        campaign("chapter", 2);
        fly(768,8,100);
        check(getActiveOpTargetTileX()==768,"distant HVT does not hide local work");
        campaign("chapter", 1);
        fly(580,8,100);
        fly(610,8,1500);
        check(!isOpCompleted(OP_2_2),"tap broken by distance");
        fly(610,8,1500);
        check(isOpCompleted(OP_2_2) && !hasActiveHvt(),"tap without kill");
        chapter(3);
        onWorldAction(1,3,1,0,760,12,uid++);
        int before = FrontEnd.totalCrystals;
        onWorldAction(3,8,27,0,710,8,uid++);
        check(FrontEnd.totalCrystals == before,"escort bonus escrow");
        saveRunState();
        // Convert v3 to its exact v2 prefix: 13 appended integers are absent.
        File oldRun = Host.instance.getFileStreamPath(CampaignManager.slotFileFor(0, "reborn_ops_runstate.bin"));
        byte[] oldBytes = Files.readAllBytes(oldRun.toPath());
        oldBytes[7] = 2;
        Files.write(oldRun.toPath(), java.util.Arrays.copyOf(oldBytes, oldBytes.length - 13*4));
        loadRunState();
        fly(695,9,800);
        check(isOpCompleted(OP_3_1) && FrontEnd.totalCrystals == before + 2450, "quick handoff after continue");
        fly(786,8,40000);
        fly(812,8,40000);
        check(!isOpCompleted(OP_3_2),"empty claw cannot tune relays");
        GameObj antenna = obj(8,0,786,10);
        grab(antenna);
        fly(786,8,4000);
        check(getActiveOpTargetTileX()==812, "west feed hands off to east");
        release(antenna,0);
        fly(812,8,4100);
        check(!isOpCompleted(OP_3_2),"drop pauses upload");
        at(antenna,812,10);
        grab(antenna);
        fly(812,8,4000);
        check(isOpCompleted(OP_3_2),"both relays tuned");
        release(antenna,0);
        chapter(4);
        GameObj armor = obj(14,0,945,12);
        GameLogic.world.vecObjectList.add(armor);
        fly(945,10,100);
        grab(armor);
        at(armor,945,8);
        fly(945,6,100);
        check(isOpCompleted(OP_4_1), "steal log before destroying armor");
        at(armor,1098,10);
        hit(armor,1104,10);
        check(getOpProgress(OP_4_2)==1, "west feed");
        saveRunState();
        reloadForActiveSlot();
        loadRunState();
        hit(armor,1120,10);
        check(!isOpCompleted(OP_4_2),"cannot use one UID for both, even after Continue");
        hit(obj(3,18,1114,10),1120,10);
        check(isOpCompleted(OP_4_2),"second independent feed");
        chapter(5);
        check(isOpUnlocked(OP_5_2),"reactor before exiting the vault");
        onWorldAction(3,2,3,35,1032,25,uid++);
        onWorldAction(3,2,3,35,1040,25,uid++);
        fly(1046,25,30000);
        check(getRadarOpLine().contains("MODULE"),"old idle core path removed");
        int key = uid++;
        onWorldAction(1,3,22,0,1051,25,key);
        for(int i=0;i<20;i++) onWorldAction(3,3,1,0,1051,25,uid++);
        onWorldAction(3,3,22,0,1051,25,key);
        check(getOpProgress(OP_5_2)==0,"key cannot become one of four guards");
        int guard = uid++;
        onWorldAction(0,3,22,0,1052,25,guard);
        check(getOpProgress(OP_5_2)==0,"unconfirmed action cannot clear guard");
        onWorldAction(1,3,22,0,1052,25,guard);
        saveRunState();
        loadRunState();
        onWorldAction(3,3,22,0,1052,25,guard);
        check(getOpProgress(OP_5_2)==1,"guard UID counted once across Continue");
        for(int i=0;i<3;i++) onWorldAction(1,3,22,0,1051+i,25,uid++);
        check(isOpCompleted(OP_5_2),"guard key and nonlethal sweep");
        onWorldAction(1,3,23,0,1090,30,uid++);
        fly(1110,21,100);
        check(getActiveOpTargetTileX()==1135,"closer exit");
        fly(1135,9,1500);
        check(isOpCompleted(OP_5_1),"eastern shaft extraction");
        chapter(6);
        hit(obj(3,17,1053,6),1060,6);
        check(!isOpCompleted(OP_6_1),"civilian tractor cannot spoof armor");
        hit(obj(14,0,1053,6),1060,6);
        check(isOpCompleted(OP_6_1),"airborne false echo");
        for (int i=0; i<3; i++) onWorldAction(3,9,31,0,1060,8,uid++);
        check(!isOpCompleted(OP_6_2),"still need on-site all clear");
        fly(960,7,100);
        check(getCompletedOpsCount()==12, "campaign ops end to end");
        int paid = FrontEnd.totalCrystals;
        reloadForActiveSlot();
        fly(960,7,100);
        check(getCompletedOpsCount()==12 && FrontEnd.totalCrystals==paid, "no repeat payout");
        CampaignManager.onRadioDishRelayed();
        onModuleImpact(TiledLevel.tileCentreToWorldX(229),24<<20,4<<20,0);
        check(isSecretCleared(SEC_1_DALE_VAULT), "dish unlocks vault without wrecking shack");
        onStageTransition(20,21);
        for(int i=0;i<3;i++) onWorldAction(1,3,1,0,980,10,uid++);
        check(!isTwistCleared(TWIST_CH6), "civilians do not clear last wave");
        for(int i=0;i<3;i++) onWorldAction(1,8,27,0,980,10,uid++);
        check(!isTwistCleared(TWIST_CH6), "abductions do not clear last wave");
        int aircraft = uid++;
        onWorldAction(0,8,27,0,980,10,aircraft);
        onWorldAction(3,8,27,0,980,10,aircraft);
        saveRunState();
        loadRunState();
        onWorldAction(3,8,27,0,980,10,aircraft);
        onWorldAction(3,8,27,0,980,10,uid++);
        check(!isTwistCleared(TWIST_CH6), "duplicate destruction cannot increase last wave");
        onWorldAction(3,8,27,0,980,10,uid++);
        check(isTwistCleared(TWIST_CH6),"aircraft clear last wave");
    }

    public static void main(String[] args) throws Exception {
        Host.instance = new Host();
        File dir = Files.createTempDirectory("dead-air-ops").toFile();
        Host.instance.root = dir;
        try {
            scenario();
            System.out.println("DeadAirOpsTest: " + checks + " passed");
        } finally {
            for (File file : dir.listFiles()) Files.delete(file.toPath());
            Files.delete(dir.toPath());
        }
    }
}
