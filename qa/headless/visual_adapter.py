"""Recording graphics fixtures for the opt-in visual QA (not device GL)."""
import re

def install(files, root):
    def edit(name, fn):
        p = next(p for p in files if p.stem == name)
        p.write_text(fn(p.read_text()))
    def replace_method(s,name,body):
        return re.sub(r'(public static \w+ '+name+r'\([^)]*\)\s*\{)[^}]*\}',lambda m:m[1]+body+'}',s)
    edit('fgolGraphics',lambda s:s[:s.index('public class')]+'''public class fgolGraphics {
        int color=-1, tint=-1;
        public int getBlendColor(){return tint;}
        public void setColor(int c){color=c;}
        public void setBlendColor(int c){tint=c;}
        public void setBlendMode(int a){}
        void op(String n,int... a){System.out.print(n);for(int i:a)System.out.print("\\t"+i);System.out.println();}
        public void fillRect(int... a){op("rect",color,a[0],a[1],a[2],a[3]);}
        public void drawLine(int... a){op("line",color,a[0],a[1],a[2],a[3]);}
        public void fillTriangle(int... a){op("tri",color,a[0],a[1],a[2],a[3],a[4],a[5]);}
        public void setClip(int... a){}
        public void portrait(String key,int x,int y,int w,int h,int alpha){
            System.out.printf("portrait\\t%d\\t%d\\t%d\\t%d\\t%d\\t%s%n",x,y,w,h,alpha,key);}
        public void text(String s,int x,int y,int cx,int cy,int cw,int ch,int scale){
            System.out.printf("text\\t%d\\t%d\\t%d\\t%d\\t%d\\t%d\\t%d\\t%d\\t%s%n",tint,x,y,cx,cy,cw,ch,scale,s);}
    }''')
    edit('BitmapFont',lambda s:s[:s.index('public class')]+'''public class BitmapFont {
        public int fpScale=65536;
        public int getTextWidth(String s){return (s.length()*8*fpScale)>>16;}
        public int getFontHeight(){return (12*fpScale)>>16;}
        public void drawTextWithScale(fgolGraphics g,String s,int x,int y,ClipRect c,int scale){
            g.text(s,x,y,c.x0,c.y0,c.w,c.h,scale);}
    }''')
    p = next(p for p in files if p.stem=='RebornUiPanel')
    src=next(root.glob('src/**/RebornUiPanel.java')).read_text()
    s=p.read_text().replace('DIR_DOWN=0,DIR_UP=1,HUD_TEXT_WHITE=-1','DIR_LEFT=0,DIR_RIGHT=1,DIR_UP=2,DIR_DOWN=3,HUD_TEXT_WHITE=0xFFF4F8FF,HUD_TEXT_SHADOW=0xAA000000')
    # Exact primitive math in the live helpers, rather than drawing new approximations.
    for name in ('drawDiamond','drawArrowTri','drawShadowedText','scaleAlpha'):
        m=re.search(r'(?:public|private) static \w+ '+name+r'\([^)]*\)\s*\{',src)
        start,end=m.start(),m.end(); depth=1
        while depth:
            depth+=(src[end]=='{')-(src[end]=='}'); end+=1
        s=re.sub(r'public static \w+ '+name+r'\([^)]*\)\s*\{[^}]*\}','',s)
        s=s.rstrip().removesuffix('}')+src[start:end]+'\n}'
    p.write_text(s)
    edit('RebornGfx',lambda s:replace_method(s,'drawPortrait','g.portrait(portraitKey,x,y,w,h,alpha);'))
    edit('RebornDisplayAudio',lambda s:replace_method(replace_method(replace_method(replace_method(s,'getSafeLeft','return 4;'),'getSafeRight','return 4;'),'getSafeTop','return 4;'),'getSafeBottom','return 6;'))
    edit('TiledLevel',lambda s:s.replace('public static void worldToScreenPos(int[] a,int[] b){}','public static void worldToScreenPos(int[] a,int[] b){ a[0]=com.fgol.lib.gfx.BaseScreen.displayWidth/2+(int)(((long)b[0]-fpGameCameraX)*16/1048576); a[1]=85+(int)(((long)b[1]-(14<<20))*16/1048576); }'))
