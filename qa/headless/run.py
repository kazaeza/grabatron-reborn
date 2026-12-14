#!/usr/bin/env python3
"""Compile actual mod engines against intentionally limited, test-only engine adapters."""
import pathlib, re, shutil, subprocess, sys, tempfile
sys.dont_write_bytecode = True
root = pathlib.Path(__file__).resolve().parents[2]
sources = [next(root.glob('src/**/'+name+'.java')) for name in ('CampaignManager','RebornOps','RebornNpcWorld','CommsDialogUI','CampaignHud','RebornBosses')]
for helper in ('RadioRelay',):
    sources.extend(root.glob('src/**/'+helper+'.java'))
all_text = '\n'.join(p.read_text() for p in sources)
with tempfile.TemporaryDirectory(prefix='reborn-headless-') as tmp:
    tmp = pathlib.Path(tmp)
    files = []
    def write(pkg, name, body, imports=''):
        p = tmp / (name+'.java')
        p.write_text('package '+pkg+';\n'+imports+'\npublic class '+name+' {\n'+body+'\n}\n')
        files.append(p)
    game = 'com.fgol.game'
    imports = 'import com.fgol.game.*; import com.fgol.reborn.*; import com.fgol.platform.graphics.*; import com.fgol.lib.gfx.*; import com.fgol.lib.gui.*; import java.io.*;'
    # Stubs provide compile-time linkage only. Configurable values for simulated ship/slot state.
    overrides = {
      ('PlatformBridge','getActiveSaveSlot'): 'return slot;',
      ('PlatformBridge','getSlotFileName'): 'return slot==0?baseName:"slot"+(slot+1)+"_"+baseName;',
      ('PlatformBridge','getActiveSlotFileName'): 'return getSlotFileName(slot,baseName);',
      ('ShipBridge','getActiveShipTier'): 'return tier;',
      ('ShipBridge','getEffectiveClawLiftTier'): 'return liftTier;',
      ('ShipBridge','getActiveShipPowerRating'): 'return power;',
      ('CampaignBridge','isShipOwned'): 'return shipIdx<ShipBridge.tier;',
      ('NpcBridge','getTerrainGroundY'): 'return fallbackGroundY;',
      ('CampaignBridge','isShip6Owned'): 'return ShipBridge.tier==6;',
      ('CampaignBridge','getTerrainFloorTileY'): 'return terrainFloor;',
      ('CampaignBridge','isRadarClearedInWorld'): 'return radarCleared;',
      ('CampaignBridge','isPowerPlantClearedInWorld'): 'return plantCleared;',
      ('CampaignBridge','isVanillaMissionComplete'): 'return missions.contains(missionEnum);',
      ('CampaignBridge','getMissionGoalCount'): 'return missionGoals.getOrDefault(missionEnum,0);',
      ('CampaignBridge','forceCompleteRadarMission'): 'radarCleared=true;',
      ('CampaignBridge','forceCompletePowerPlantMission'): 'plantCleared=true;',
      ('BossBridge','raycastBeamEnd'): 'outEnd[0]=endX;outEnd[1]=endY;return false;',
      ('BossBridge','hasOpenSkyAbove'):'return true;',
      ('BossBridge','isHullInOpenSky'):'return true;',
    }
    extras = {'CampaignBridge':'public static boolean radarCleared,plantCleared; public static int terrainFloor=14; public static java.util.Set<Integer> missions=new java.util.HashSet<>(); public static java.util.Map<Integer,Integer> missionGoals=new java.util.HashMap<>();',
              'PlatformBridge':'public static int slot=0; public static void setActiveSaveSlot(int s){slot=s;}',
              'ShipBridge':'public static int tier=1,liftTier=1,power=10;',
              'NpcBridge':'public static final int SLOT_DISH=0,SLOT_DALE=1;',
              'RebornGfx':'public static final int BLEND_ADDITIVE=1,BLEND_NORMAL=0;',
              'RebornUiPanel':'public static final int DIR_DOWN=0,DIR_UP=1,HUD_TEXT_WHITE=-1;'}
    # Preserve the exact production implementations of the self-contained ammo-price rules.
    # Do not stub these methods: the economy regression runs their real source bodies.
    price_methods = ('getAmmoRefillCount','getAmmoRefillCost','getAmmoCostForShip',
                     'getMaxAmmoForShip','getAmmoPackSizeForShip','clampShipIdx')
    def extract_method(text, name):
        start = re.search(r'(?:public|private) static int '+name+r'\([^)]*\)\s*\{',text)
        if not start: raise ValueError('missing ship price method '+name)
        depth, end = 1, start.end()
        while depth:
            depth += (text[end]=='{') - (text[end]=='}')
            end += 1
        return text[start.start():end]
    for name in ('CampaignBridge','ShipBridge','PlatformBridge','BossBridge','NpcBridge','GfxBridge','RebornDisplayAudio','RebornShipSystems','RebornGfx','RebornUiPanel'):
        text = next(root.glob('src/**/'+name+'.java')).read_text()
        pkg = re.search(r'package (.*?);',text)[1]
        called = set(re.findall(r'\b'+name+r'\.(\w+)\s*\(', all_text))
        body = [extras.get(name,'')]
        if name == 'ShipBridge':
            for field in ('NUM_SHIPS','SHIP_SOLARIS','SHIP6_COST_BASE','BASE_SHIP_COSTS',
                          'AMMO_COSTS','AMMO_PER_PACK_BY_SHIP','MAX_SHIP_AMMO'):
                body.append(re.search(r'public static final int(?:\[\])? '+field+r'\s*=.*?;',text)[0])
            body.extend(extract_method(text,m) for m in price_methods)
        for match in re.finditer(r'public\s+static\s+(?:final\s+|synchronized\s+)?([\w\[\]]+)\s+(\w+)\s*\(([^)]*)\)\s*(?:throws [\w, ]+)?\{',text):
            ret, method, params = match.groups()
            if method not in called or (name=='ShipBridge' and method in price_methods): continue
            default = {'void':'','boolean':'return false;','int':'return 0;','long':'return 0L;'}.get(ret,'return null;')
            code = overrides.get((name,method),default)
            body.append(f'public static {ret} {method}({params}) {{ {code} }}')
        write(pkg,name,'\n'.join(body),imports)
    write(game,'GameApp','public static int lastFrameTime=16, fp_deltatime=1048; public static GameScreen gameScreen; public static void saveOptions(){}')
    write(game,'GameScreen','public static GameLogic game; public static com.fgol.lib.gui.control.GuiControl menuPause,currentDialog,ctrlPauseResume; public static boolean isGameOverSeq; public static boolean isPaused(){return false;} public static boolean isOnGameOverScreen(){return false;} public void addWorldTextMessageFixed(String s,int c,boolean b){} public void addWorldTextMessageAtWorldPos(String s,int c,int[] p){}')
    write(game,'GameLogic','public static ObjPlayer player; public static TiledLevel world; public int gameState=2,progress,fpDifficulty,fpDamageMultiplier; public void requestScreenShake(int a){}')
    write(game,'FrontEnd','public static int totalCrystals; public static BitmapFont font,fontSmall;',imports)
    write('com.fgol.lib.gfx','BaseScreen','public static int displayWidth=714,displayHeight=320;')
    write(game,'MapScreen','public static int startPointId; public static com.fgol.lib.gui.control.GuiControl ctrlEngage; public static com.fgol.lib.gui.control.GuiControl[] ctrlStartPoint;')
    write('com.fgol.lib.gui.control','GuiControl','public com.fgol.lib.gfx.ClipRect clipRect;')
    write(game,'TiledLevel','public static int fpGameCameraX,fpGameCameraY,fpWorldMaxX=1200<<20; public java.util.Vector<GameObj> vecObjectList=new java.util.Vector<>(); public static int worldToTileX(int x){return x>>20;} public static int tileCentreToWorldX(int x){return (x<<20)+(1<<19);} public static void worldToScreenPos(int[] a,int[] b){} public static void worldToScreenScale(int[] a,int[] b){}')
    write(game,'GameObj','public int[] fpPos=new int[2],fpVel=new int[2]; public int objClass,objType,subType,uid,numHitsToDestroy,numDamageHits,numHitsToChangeState,fpRot; public boolean deleted,grabbed,atRest,isAbductionTarget; public static final int eTypeNPC=1; public static boolean isPointInsideRangeOfPoint(int[] a,int[] b,int r){return Math.hypot((long)a[0]-b[0],(long)a[1]-b[1])<=r;}')
    write(game,'ObjHelicopter','', '') # replaced below
    files[-1].write_text('package com.fgol.game; public class ObjHelicopter extends GameObj { public boolean dying; }')
    write(game,'ObjPlayer','')
    files[-1].write_text('package com.fgol.game; public class ObjPlayer extends GameObj { public int fpHealth=125<<16,chainState,clawState,fpGrabLockTimer,crashState; public GameObj grabbedObj; public int[] fpPosClawGrab=new int[2]; public static final int eChainStateUp=0,eChainStateExpanding=1,eChainStateDown=2,eChainStateCollapsing=3,eClawStateOpen=0; public void awardPointsOnly(int a){} public void inflictDamage(int a){fpHealth-=a;} }')
    write('com.fgol.platform.system','Host','public static Host instance; public java.io.File root; public java.io.File getFileStreamPath(String s){return new java.io.File(root,s);}')
    write('com.fgol.platform.system','SoundBank','public static void sfxPlay(int a,boolean b,int c,int d){}')
    write('com.fgol.lib.sys','VecMath','public static int len2d(int[] a){return (int)Math.hypot(a[0],a[1]);}')
    write('com.fgol.lib.sys','FixedPoint','public static int[] sinlut; public static int sinLut(int a){return (int)(65536*Math.sin(a*2*Math.PI/16777216));}')
    write('com.fgol.lib.gfx','ClipRect','public int x,y,x0,y0,w,h; public ClipRect(){} public ClipRect(int a,int b,int c,int d){x=a;y=b;w=c;h=d;}')
    write('com.fgol.lib.gui','BitmapFont','public int fpScale; public int getTextWidth(String s){return s.length()*6;} public int getFontHeight(){return 8;} public void drawTextWithScale(fgolGraphics g,String s,int x,int y,ClipRect c,int scale){}',imports)
    write('com.fgol.platform.graphics','fgolGraphics','public void setColor(int a){} public void setBlendColor(int a){} public void setBlendMode(int a){} public void fillRect(int... a){} public void drawLine(int... a){} public void fillTriangle(int... a){} public void setClip(int... a){}')
    import boss_adapter
    boss_adapter.extend(files, write)
    visual = len(sys.argv) > 1 and sys.argv[1] == "--visual"
    if visual:
        import visual_adapter
        visual_adapter.install(files, root)
    syntax = pathlib.Path(__file__).with_name('SyntaxCheck.java')
    tests = sorted(p for p in pathlib.Path(__file__).parent.glob('*.java') if p!=syntax)
    tests = [p for p in tests if (p.stem == "VisualScenes") == visual]
    tests.extend([] if visual else root.glob('tests/RadioRelayTest.java'))
    tests.extend([] if visual else root.glob('tests/ClawEconomyRegressionTest.java'))
    cmd = [shutil.which('javac')] if shutil.which('javac') else ['java','-m','jdk.compiler/com.sun.tools.javac.Main']
    subprocess.run(cmd+['-d',str(tmp),str(syntax)],check=True)
    subprocess.run(['java','-cp',str(tmp),'SyntaxCheck']+list(map(str,sorted(root.glob('src/**/*.java')))),check=True)
    subprocess.run(cmd+['-d',str(tmp)]+list(map(str,files+sources+tests)),check=True)
    if visual:
        subprocess.run(["java","-cp",str(tmp),"com.fgol.reborn.VisualScenes",sys.argv[2]],check=True)
        sys.exit(0)
    print('Compiled real engines: '+', '.join(p.stem for p in sources),flush=True)
    failed=[]
    for test in tests:
        pkg = re.search(r'package (.*?);',test.read_text())[1]
        if subprocess.run(['java','-cp',str(tmp),pkg+'.'+test.stem]).returncode:
            failed.append(test.stem)
    if failed:
        sys.exit('Failed suites: '+', '.join(failed))
