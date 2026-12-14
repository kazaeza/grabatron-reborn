#!/usr/bin/env python3
"""Reproducible visual inspection: production Java layout -> primitive trace -> PIL."""
import pathlib
import subprocess
import sys
import tempfile
from PIL import Image, ImageDraw, ImageFont

ROOT = pathlib.Path(__file__).resolve().parents[2]
OUT = ROOT / "qa/frames_dead_air"
S = 3
FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSansMono-Bold.ttf"

def rgba(argb):
    return ((argb>>16)&255,(argb>>8)&255,argb&255,(argb>>24)&255)

def composite(dst, layer):
    dst.alpha_composite(layer)

def text_layer(dst,args):
    color,x,y,cx,cy,cw,ch,scale = map(int,args[:8])
    text=args[8]
    # Adapter metrics: eight px per character and 12 px height at unit scale.
    # Stretch the fallback glyph run to those same measured dimensions.
    f=ImageFont.truetype(FONT,36)
    box=f.getbbox(text)
    if not text or box[2] <= box[0] or box[3] <= box[1]:
        return
    glyph=Image.new("L",(box[2]-box[0],box[3]-box[1]))
    ImageDraw.Draw(glyph).text((-box[0],-box[1]),text,font=f,fill=255)
    glyph=glyph.resize((max(1,round(len(text)*8*scale/65536*S)),max(1,round(10*scale/65536*S))),Image.Resampling.LANCZOS)
    c=rgba(color)
    glyph=glyph.point(lambda p:p*c[3]//255)
    ink=Image.new("RGBA",glyph.size,c[:3]+(0,))
    ink.putalpha(glyph)
    layer=Image.new("RGBA",dst.size)
    layer.paste(ink,(x*S,y*S))
    clip=(max(0,cx*S),max(0,cy*S),min(dst.width,(cx+cw)*S),min(dst.height,(cy+ch)*S))
    if clip[0]<clip[2] and clip[1]<clip[3]:
        dst.alpha_composite(layer.crop(clip),(clip[0],clip[1]))

def render(trace):
    OUT.mkdir(exist_ok=True)
    terrain=Image.open(ROOT/"qa/frames_v9/QA_SCENE_FARMLANDS_TILES.png").convert("RGBA")
    # The 2x existing terrain-only QA panel, without its caption or footer.
    terrain=terrain.crop((0,44,1428,684))
    dst=None
    def save():
        if dst is not None:
            # Keep the simulation label outside game-space, not as fabricated HUD.
            cap=Image.new("RGBA",(dst.width,dst.height+20*S),(15,21,28,255))
            cap.alpha_composite(dst)
            ImageDraw.Draw(cap).text((8*S,dst.height+5*S),
                "HEADLESS HUD SIMULATION  /  NOT DEVICE CAPTURE",
                font=ImageFont.truetype(FONT,10*S),fill=(193,209,214,255))
            cap.save(OUT/(name+".png"))
    for line in trace.splitlines():
        op,*args=line.split("\t")
        if op=="scene":
            save()
            name,w,h=args; w=int(w); h=int(h)
            off=(714-w)
            dst=terrain.crop((off,0,off+2*w,2*h)).resize((w*S,h*S),Image.Resampling.BICUBIC)
        elif dst is None:
            continue
        elif op=="text":
            text_layer(dst,args)
        elif op=="portrait":
            x,y,w,h,a=map(int,args[:5])
            im=Image.open(ROOT/"assets/packed"/(args[5]+".webp")).convert("RGBA")
            im=im.resize((w*S,h*S),Image.Resampling.LANCZOS)
            im.putalpha(im.getchannel("A").point(lambda p:p*a//255))
            dst.alpha_composite(im,(x*S,y*S))
        elif op in ("rect","line","tri"):
            color,*n=map(int,args)
            n=[x*S for x in n]
            l=Image.new("RGBA",dst.size)
            d=ImageDraw.Draw(l)
            if op=="rect":
                x,y,w,h=n
                if w>0 and h>0:d.rectangle((x,y,x+w-1,y+h-1),fill=rgba(color))
            elif op=="line":d.line(n,fill=rgba(color),width=S)
            else:d.polygon(n,fill=rgba(color))
            composite(dst,l)
    save()

if __name__=="__main__":
    with tempfile.TemporaryDirectory(prefix="visual-qa-") as save:
        trace=subprocess.check_output([sys.executable,str(ROOT/"qa/headless/run.py"),"--visual",save],text=True)
    render(trace)
