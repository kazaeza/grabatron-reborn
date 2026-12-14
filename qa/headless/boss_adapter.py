"""Small FGOL combat fixtures. Physics, rendering, and AI movement stay out of scope."""


def extend(files, write):
    game = 'com.fgol.game'
    # Add only the members consumed by the duel engine to the common host types.
    additions = {
        'GameLogic': '''
            public int[] rectVisible = new int[4];
            public static int randRange(int a,int b){return a;}
            public static int moveValueWithDamping(int a,int b,int c,int d,int e){return a;}
            public static int moveAngleWithDamping(int a,int b,int c,int d,int e){return a;}
        ''',
        'GameScreen': 'public static int displayWidth=714,displayHeight=320;',
        'GameObj': '''
            public int fpMass;
            public static final int eObjRocket=100;
            public static boolean isVectorLengthInRange(int[] v,int r){return Math.hypot(v[0],v[1])<=r;}
            public void inflictPointDamage(int a,boolean b,boolean c,boolean d,int[] e){}
            public static class Body { public Body primRough; public int r0,r1; }
            public Body collBody;
        ''',
        'ObjPlayer': '''
            public int[] fpPosClaw=new int[2], fpVelClaw=new int[2];
            public int fpMovementSpeedFast;
            public boolean losingLastLife,forceDrop,ultimatePower;
        ''',
        'TiledLevel': 'public static int fpGameCameraScaleX=8<<16;',
        'FixedPoint': '''
            public static int asinLut(int a){return (int)(Math.asin(a/65536.0)*16777216/(2*Math.PI));}
        ''',
        'VecMath': '''
            public static int norm2d(int[] v,int[] out){
                int len=len2d(v);
                if(len>0){
                    out[0]=(int)((long)v[0]*65536/len);
                    out[1]=(int)((long)v[1]*65536/len);
                }
                return len;
            }
        '''
    }
    for path in files:
        if path.stem in additions:
            source = path.read_text().rsplit('}', 1)[0]
            path.write_text(source + additions[path.stem] + '\n}\n')
    write(game, 'MissionManager', 'public int currentPlace; public static MissionManager get(){return null;}')
    write(game, 'ObjInteractive', '')
    write(game, 'ObjCrystal', 'public static final int eTypeBlue=1;')
    for name, body in {
        'ObjRocket': '''
            public static final int eTypeMissilePlayer=1,eTypeFighterJet=2;
            public GameObj targetObj;
            public int ignoreObjID,fpPropelTime,tintColor,fpScale;
            public void setRotToPointInVelDirection(){}
            public void requestDelete(){deleted=true;}
            public static ObjRocket spawn(int a,int[] b,int[] c,int d){return null;}
        ''',
        'ObjBlastRadius': '''
            public static final int eTypeSmartBomb=1,eTypePlayerDeathNormal=2,eTypePlayerDeathFinal=3,eDataRadius=0;
            public int ignoreObjID;
            public static int[][] data=new int[0][];
        ''',
        'ObjBullet': '''
            public static final int eTypeHeli=1,cfpGlobalPlayerDamageScale=65536;
            public int fpDamage,tintColor,fpScale,fpLifeTime;
            public static ObjBullet spawn(int a,int[] b,int[] c){return null;}
        '''
    }.items():
        write(game, name, body)
        path = files[-1]
        path.write_text(path.read_text().replace('class '+name+' {', 'class '+name+' extends GameObj {'))
