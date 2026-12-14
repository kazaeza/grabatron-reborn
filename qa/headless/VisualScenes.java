package com.fgol.reborn;
import com.fgol.game.*;
import com.fgol.lib.gfx.BaseScreen;
import com.fgol.lib.gui.BitmapFont;
import com.fgol.platform.graphics.fgolGraphics;
import com.fgol.platform.system.Host;
import java.io.File;

public class VisualScenes {
    static final ObjPlayer pilot=new ObjPlayer();
    static void fly(int x) {
        pilot.fpPos[0]=x<<20;pilot.fpPos[1]=8<<20;
        TiledLevel.fpGameCameraX=pilot.fpPos[0];
        CampaignManager.processFrame();
    }
    static void grab(int x) {
        GameObj o=new GameObj();o.uid=x;o.objType=4;o.objClass=8;
        o.fpPos[0]=x<<20;o.fpPos[1]=8<<20;pilot.grabbedObj=o;
        CampaignManager.onCargoGrab(o);
    }
    static void release(int x) {
        GameObj o=pilot.grabbedObj;o.fpPos[0]=x<<20;o.fpVel[0]=-14<<16;
        pilot.grabbedObj=null;CampaignManager.onCargoRelease(o,14<<16);
    }
    static void scene(String name,int width,boolean world,boolean pause) {
        BaseScreen.displayWidth=width;
        System.out.println("scene\t"+name+"\t"+width+"\t320");
        fgolGraphics g=new fgolGraphics();
        if(world)CampaignHud.paintWorldBarriers(g);
        if(pause)CampaignHud.paintPauseDossier(g);
        else CampaignHud.paintGameplayHudAndComms(g);
    }
    public static void main(String[] args)throws Exception {
        Host.instance=new Host();Host.instance.root=new File(args[0]);Host.instance.root.mkdirs();
        GameLogic.player=pilot;GameScreen.game=new GameLogic();GameLogic.world=new TiledLevel();
        GameApp.lastFrameTime=100;FrontEnd.fontSmall=new BitmapFont();FrontEnd.font=new BitmapFont();
        ShipBridge.tier=ShipBridge.liftTier=5;ShipBridge.power=180;
        CampaignManager.load();CampaignManager.onNewGame();
        fly(231);RebornNpcWorld.onNewRun();RebornNpcWorld.process(GameScreen.game);for(int i=0;i<5;i++)CommsDialogUI.update(100);
        scene("01_radio_wide",714,false,false);
        scene("02_radio_narrow",480,false,false);
        CampaignManager.onStageWorldAction(1,260,10,123);
        fly(90);grab(90);release(90);
        CampaignManager.onVanillaMissionSuccess(13);
        fly(470);grab(470);fly(483);fly(483);fly(483);
        CommsDialogUI.clearAll();RebornOps.onNewGame();fly(560);
        if(CampaignManager.getStageIndex()!=CampaignManager.STAGE_2C)
            throw new AssertionError(CampaignManager.getCurrentStageCode());
        scene("03_throw_zone",714,true,false);
    }
}
