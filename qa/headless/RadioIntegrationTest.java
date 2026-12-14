package com.fgol.reborn;

import com.fgol.game.*;
import com.fgol.platform.system.Host;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.file.Files;

/** Drive the actual station tick and binary save readers with a scripted claw proxy. */
public final class RadioIntegrationTest {
    private static int checks;
    private static final int M = 1 << 16;
    private static final int X = (231 << 20) + (8 * M);
    private static final int ROOF = 232 * M - 552652;

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        checks++;
    }

    private static Field npc(String name) throws Exception {
        Field f = RebornNpcWorld.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static byte[] save() throws Exception {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        RebornNpcWorld.saveRunState(new DataOutputStream(data));
        return data.toByteArray();
    }

    private static void load(byte[] data) throws Exception {
        RebornNpcWorld.loadRunState(new DataInputStream(new ByteArrayInputStream(data)));
    }

    private static GameObj grabDish() throws Exception {
        GameObj proxy = new GameObj();
        proxy.fpPos[0] = X;
        proxy.fpPos[1] = ROOF - 8 * M;
        proxy.grabbed = true;
        GameLogic.player.grabbedObj = proxy;
        npc("dishState").setInt(null, npc("DISH_GRABBED").getInt(null));
        npc("dishProxy").set(null, proxy);
        return proxy;
    }

    public static void main(String[] args) throws Exception {
        Host.instance = new Host();
        Host.instance.root = Files.createTempDirectory("reborn-radio").toFile();
        try {
            GameLogic game = new GameLogic();
            GameLogic.world = new TiledLevel();
            GameLogic.player = new ObjPlayer();
            GameLogic.player.fpPos = new int[] { X, ROOF - 15*M };
            CampaignManager.load();
            RebornNpcWorld.onNewRun();
            RebornNpcWorld.process(game);
            check(CampaignManager.getSideQuestMask() == RadioRelay.DISCOVERED, "approach signal");
            grabDish();
            RebornNpcWorld.process(game);
            check(CampaignManager.getSideQuestDossierLine().contains("SOCKET"), "sampled target");
            load(save());
            check(npc("dishState").getInt(null) == 0 && !CampaignManager.isRadioDishRelayed(),
                    "interrupted lift is retryable without credit");
            GameObj dish = grabDish();
            RebornNpcWorld.process(game);
            dish.fpPos[1] = ROOF;
            RebornNpcWorld.process(game);
            GameLogic.player.grabbedObj = null; // physics adapter lacks vanilla release
            check(RebornNpcWorld.isDishRelayedThisRun(), "actual roof return");
            check(!CampaignManager.isRadioShackWrecked() && !CampaignManager.isPirateJammerUnlocked(),
                    "no false wreckage or premature unlock");
            check(CampaignManager.onRadioDaleAbducted(), "board after tuning");
            check(!CampaignManager.onRadioDaleAbducted(), "reward fires once");
            PlatformBridge.setActiveSaveSlot(1);
            CampaignManager.reloadForActiveSlot();
            check(!CampaignManager.isRadioDishRelayed(), "slot isolation");
            CampaignManager.onRadioShackWrecked();
            check(CampaignManager.onRadioDaleAbducted(), "old route works");
            PlatformBridge.setActiveSaveSlot(0);
            CampaignManager.reloadForActiveSlot();
            check(CampaignManager.isRadioDishRelayed() && CampaignManager.isPirateJammerUnlocked()
                    && !CampaignManager.isRadioShackWrecked(), "persisted calibration without salvage");
            RadioRelay relay = (RadioRelay) npc("relay").get(null);
            relay.rescue();
            byte[] data = save();
            load(data);
            check(relay.remaining() == RadioRelay.RESCUE_COOLDOWN, "cooldown persisted");
            // v1 has the same 28-byte prefix and no cooldown suffix.
            byte[] legacy = java.util.Arrays.copyOf(data, 28);
            legacy[3] = 1;
            load(legacy);
            check(relay.remaining() == 0 && RebornNpcWorld.isShackIntactThisRun(), "v1 continue");
            RebornNpcWorld.onModuleExplosion(new int[]{X, 228*M}, 12*M, 80);
            check(!RebornNpcWorld.isDishRelayedThisRun(), "destroyed transmitter offline");
            check(!RebornNpcWorld.isDaleAlive(), "death silences live operator");
            check(CampaignManager.isPirateJammerUnlocked(), "legacy reward retained");
            RebornNpcWorld.onNewRun();
            check(RebornNpcWorld.isDaleAlive() && RebornNpcWorld.isDishRelayedThisRun()
                    && !RebornNpcWorld.isDaleAboard(), "fresh flight requires passenger again");
            System.out.println("RadioIntegrationTest: " + checks + " passed");
        } finally {
            File[] files = Host.instance.root.listFiles();
            if (files != null) for (File file : files) Files.delete(file.toPath());
            Files.delete(Host.instance.root.toPath());
        }
    }
}
