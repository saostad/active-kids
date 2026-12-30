"""Build the original layered paintings and articulated flight sprites for Dawnwing.
From the repository root: uv run --with pillow --with numpy tools/dawnwing_art.py
"""
import math
import random
from pathlib import Path
from PIL import Image, ImageColor, ImageDraw, ImageFilter
import numpy as np

OUT = Path("app/src/main/assets/dawnwing")
OUT.mkdir(exist_ok=True)
INK = "131936"
GOLD = ("fff9ad", "ffb62e", "c55716")
TAU = 2 * math.pi


def rgb(x):
    return ImageColor.getrgb("#"+x) if isinstance(x, str) else x


def ramp(size, colors):
    w, h = size
    stops = np.array([rgb(c)[:3] for c in colors])
    y = np.linspace(0, len(stops)-1, h)
    vals = np.stack([np.interp(y, np.arange(len(stops)), ch) for ch in stops.T], axis=1)
    return Image.fromarray(np.broadcast_to(vals[:, None, :], (h, w, 3)).astype('uint8'))


def bez(start, *segments):
    points = [start]
    for s in segments:
        if len(s) == 2:
            points.append(s)
            continue
        x, y = points[-1]
        for i in range(1, 17):
            t = i/16
            u = 1-t
            points.append((x*u**3 + 3*s[0]*t*u*u + 3*s[2]*u*t*t + s[4]*t**3,
                           y*u**3 + 3*s[1]*t*u*u + 3*s[3]*u*t*t + s[5]*t**3))
    return points


class Art:
    def __init__(self, w, h, scale=2):
        self.s, self.size = scale, (w, h)
        self.im = Image.new("RGBA", (w*scale, h*scale))
        self.d = ImageDraw.Draw(self.im)

    def line(self, pts, color, width=1):
        self.d.line([(round(x*self.s), round(y*self.s)) for x, y in pts], rgb(color),
                    width=max(1, round(width*self.s)), joint="curve")

    def p(self, pts, color, edge=None, width=2):
        if isinstance(color, tuple) and isinstance(color[0], str):
            xs, ys = zip(*pts)
            x, y = int(min(xs)*self.s)-1, int(min(ys)*self.s)-1
            size = (int(max(xs)*self.s)-x+2, int(max(ys)*self.s)-y+2)
            mask = Image.new("L", size)
            ImageDraw.Draw(mask).polygon([(a*self.s-x, b*self.s-y) for a, b in pts], 255)
            self.im.paste(ramp(size, color), (x, y), mask)
        else:
            self.d.polygon([(x*self.s, y*self.s) for x, y in pts], rgb(color))
        if edge:
            self.line(pts + [pts[0]], edge, width)

    def oval(self, x, y, rx, ry, color, edge=None, width=2):
        if isinstance(color, tuple) and isinstance(color[0], str):
            self.p([(x+rx*math.cos(i*TAU/48), y+ry*math.sin(i*TAU/48)) for i in range(48)], color, edge, width)
        else:
            self.d.ellipse(((x-rx)*self.s, (y-ry)*self.s, (x+rx)*self.s, (y+ry)*self.s),
                           rgb(color), rgb(edge) if edge else None, max(1, int(width*self.s)))

    def glow(self, x, y, r, color, intensity=1):
        d = int(2*r*self.s)
        disk = Image.new("RGBA", (d, d), rgb(color))
        a = np.linspace(-1, 1, d, dtype=np.float32)**2
        disk.putalpha(Image.fromarray((np.maximum(0, 1-np.sqrt(a[:, None]+a))**2 * 255*intensity).astype('uint8')))
        self.im.alpha_composite(disk, (round(x*self.s-d/2), round(y*self.s-d/2)))

    def finish(self, name, outline=False):
        im = self.im.resize(self.size, Image.Resampling.LANCZOS)
        if outline:
            base = Image.new("RGBA", self.size, "#ffffe6")
            base.putalpha(im.getchannel('A').filter(ImageFilter.MaxFilter(5)))
            base.alpha_composite(im)
            im = base
        im.save(OUT/(name+".webp"), quality=94, method=5)
        return im


def dragon(n):
    light, mid, dark, inner = [
        ("96fff7", "13cfce", "205599", "1c3074"),
        ("ffce86", "ff7351", "b53162", "582857"),
        ("fffaa4", "ffba35", "ed6425", "96373d")][n]
    skin = (light, mid, dark)
    a = Art(320, 220, 3)
    # Tail, dorsal fins and little swept-back hind legs.
    for x, y in [(51,135), (79,147), (107,143), (133,125), (155,113)]:
        a.p(bez((x-9,y+7),(x-17,y-16),(x+14,y-1),(x+12,y+14)), GOLD, INK, 4)
    a.p(bez((14,108),(45,158,89,151,131,127),(160,115,181,151,151,168),
            (98,193,34,161,14,108)),skin,INK,5)
    a.p(bez((11,85),(22,104,38,91,37,118),(28,111),(33,126,21,134,14,126),
            (0,117,14,101,11,85)),("fff7bf","ff962a","e53544"),INK,3)
    a.p(bez((20,108),(14,126),(27,119)), "ffef64")
    a.oval(143,167,25,14,inner,INK,5)
    a.oval(209,163,22,15,dark,INK,5)
    a.p(bez((104,144),(128,94,194,94,217,123),(254,164,187,183,157,174),
            (128,172,119,163,104,144)),skin,INK,5)
    a.p(bez((137,160),(165,141,194,146,207,126),(229,124,235,157,207,167),
            (179,178,155,170,137,160)),("fffbe3","ffce7a","e58653"),inner,2)
    for x in (164,181,198):
        a.line(bez((x,149),(x-5,155,x,168,x+6,171)),"bd754f",2)
    a.p(bez((151,151),(149,173,127,182,114,172),(116,158,135,170,134,148)),skin,INK,4)
    a.p(bez((206,140),(215,154,205,162,192,166),(177,171,175,158,184,153),
            (190,152,193,145,192,141)),skin,INK,4)
    for x,y in [(115,170),(121,174),(180,164),(187,166)]:
        a.p([(x+5,y-6),(x-4,y+2),(x+5,y+1)],"fff9d1",INK,1)
    # Head, horn bands, ear, cheeks, jaw and a luminous eye.
    a.p(bez((241,67),(240,45,272,52,279,19),(286,53,271,70,253,76)),GOLD,INK,4)
    a.p(bez((206,73),(174,64,148,44,148,33),(145,76,172,98,203,94)),skin,INK,5)
    a.p(bez((198,80),(172,69,166,68,158,58),(166,82,188,87,198,80)),"ffad53")
    a.p(bez((193,68),(203,41,266,44,274,78),(281,98,305,83,308,106),
            (318,132,281,150,239,145),(195,141,168,114,193,68)),skin,INK,5)
    a.p(bez((184,87),(173,76),(174,109,184,122,210,131),(212,110)),mid,INK,3)
    a.p(bez((205,120),(227,123,238,104,268,108),(295,111,304,108,307,118),
            (300,148,239,155,205,120)),("fffde1","ffcc87"))
    a.p(bez((217,66),(192,57,181,34,183,16),(194,38,212,30,234,53),
            (234,64,227,69,217,66)),GOLD,INK,4)
    a.line([(211,62),(220,45)],"d4712a",3)
    a.line([(198,51),(205,39)],"ffe18f",3)
    a.oval(248,90,23,26,"fffbe9",INK,4)
    a.oval(255,90,16,22,("171338","1b4076","47edff"),INK,2)
    a.oval(259,86,10,16,INK)
    a.oval(252,78,6.5,6.5,"ffffff")
    a.oval(265,94,2.8,3.2,"ffffff")
    a.oval(292,103,4.4,3.4,inner)
    a.line(bez((244,119),(259,132,290,131,305,118)), INK,3.6)
    a.p([(267,127),(271,135),(276,128)],"ffffff",INK,1)
    a.oval(219,109,10,5,"ff9c71")
    for x,y,r in [(198,87,4),(209,93,3),(203,98,2),(80,153,4),(96,151,3),(66,151,2)]:
        a.oval(x,y,r,r*.72,light)
    a.line(bez((233,56),(242,54,256,58,260,63)), "fffbe8",3)
    base = a.finish(f"body{n}",True)
    # A separate shoulder joint allows continuous bank and a folding stroke at the wrist.
    w = Art(180,150,3)
    membrane = ("fffaac","ffac39","ea4d46") if n != 1 else ("d1f7ff","5fe5f5","4874d9")
    w.p(bez((165,133),(123,38,77,25,14,11),(40,30,47,54,27,71),
            (56,63,82,80,66,99),(90,89,118,100,115,124),(136,113,147,131,165,140)),membrane,INK,5)
    for x,y in ((27,71),(66,99),(115,124)):
        w.line(bez((x,y),(x+16,y-4,76,48,94,50)), inner,5)
        w.line(bez((x+3,y-2),(x+15,y-6,76,46,94,48)),mid,2)
    w.p(bez((163,139),(119,88,101,53,80,46),(64,39,39,32,14,11),
            (42,23,75,18,104,42),(127,64,165,90,171,130)),skin,INK,4)
    w.line(bez((53,23),(114,32,136,88,151,102)), light,3)
    w.p(bez((92,36),(91,15),(115,40),(113,51)),GOLD,INK,3)
    wing = w.finish(f"wing{n}",True)
    if n == 0:
        icon = Image.new("RGBA",(328,328))
        icon.alpha_composite(base,(3,64))
        icon.alpha_composite(wing,(8,59))
        icon.save(OUT.parent/"menu"/"dawnwing.webp", quality=96)


def props():
    a = Art(224,248,3)
    bronze = ("f9cf69","b05f33","592f46")
    a.p(bez((111,20),(74,0,48,13,12,41),(56,32,47,70,100,58),(130,58),(152,70,177,32,212,41),
            (173,7,148,0,111,20)),bronze,INK,5)
    for d in (-1,1):
        for j in range(3):
            x = 112+d*(30+j*10)
            a.line([(x,49-j*8),(x+d*44,28-j*6)],"ffce62",3)
    a.oval(112,117,81,91,("497292","203363","271c49"),INK,7)
    a.oval(112,117,71,83,("347aa5","56d5ee","3a548c"),"ecb879",3)
    a.glow(112,102,83,"fffda3")
    for sign in (-1,1):
        x = 112+sign*66
        a.line(bez((112+sign*30,37),(x,49,x,157,x-8*sign,187)),INK,13)
        a.line(bez((112+sign*30,37),(x,49,x,157,x-8*sign,187)),bronze[0],4)
        a.oval(112+sign*78,120,12,20,bronze,INK,4)
    # The little captive peers over the lock.
    for sign in (-1,1):
        x=112+sign*30
        a.p([(x,94),(x+sign*14,57),(112+sign*9,78)],GOLD,INK,4)
    a.oval(112,103,41,34,("fff69e","ffb635","ff754b"),INK,4)
    for x in (93,131):
        a.oval(x,100,10,14,INK)
        a.oval(x-3,94,4,5,"ffffff")
    a.oval(112,113,6,5,INK)
    a.p([(34,167),(190,167),(179,201),(112,221),(45,201)],bronze,INK,6)
    a.p([(44,181),(180,181),(173,190),(51,190)],"ffe1a2")
    for x in (52,172):
        a.oval(x,179,6,6,INK)
    a.oval(112,33,23,18,GOLD,INK,4)
    a.oval(112,30,11,8,"16ecf1",INK,3)
    a.finish("cage",True)
    a = Art(138,148,3)
    for y,r,c in [(54,41,INK),(54,35,"fff3bb"),(54,23,INK),(55,16,"48568e")]:
        a.oval(69,y,r,r,c)
    octagon=[(13,64),(26,49),(112,49),(125,64),(125,118),(110,134),(28,134),(13,118)]
    a.p(octagon,GOLD,INK,7)
    a.line([(21,94),(21,67),(32,57),(106,57)],"fffad6",6)
    a.oval(69,82,15,15,INK)
    a.p([(69,83),(55,116),(83,116)],INK)
    a.finish("lock")
    a=Art(196,196,3)
    for i in range(10):
        t=i*TAU/10
        a.p([(98+r*math.cos(t+dt),98+r*math.sin(t+dt)) for r,dt in [(52,-.29),(94,.08),(53,.29)]],
            ("ffe198","f1383a","911343"),INK,5)
    a.oval(98,98,65,65,("ff917f","e51842","551440"),INK,6)
    a.oval(98,98,49,49,("361834","662244"),"ffbe7a",4)
    a.line([(52,67),(60,57),(82,43)],"ffffff",3)
    a.finish("thorn",True)
    a=Art(200,200,1)
    a.glow(100,100,100,"ffffff")
    a.finish("light")


def scenery(zone):
    # Static sky and distant silhouettes, plus a separate looping midground.
    w,h=1920,1080
    rnd = random.Random(871 + zone)
    sky=Art(w,h,1)
    palette = [("194899","2bc4e6","9debf3","fff1bd","ffb579"),
               ("101746","372996","8059cf","6fc5fa","13165c"),
               ("2e163e","8e335d","fb6340","ffba55","461532")][zone]
    sky.im.paste(ramp((w,h),palette))
    sunX, sunY = [(1320,362),(855,362),(1250,470)][zone]
    sky.glow(sunX,sunY,580,"fff7be",.83)
    sky.oval(sunX,sunY,94,94,("fffefa","fff6b9") if zone!=1 else ("e6fdff","9db2ff"))
    if zone==1:
        sky.oval(sunX+42,sunY-28,85,85,"5846ad")
    for i in range(170):
        x=rnd.randint(0,w)
        y=rnd.randint(0,600)
        if zone==0 and y<180: continue
        if zone==1 or i%5==0:
            r=rnd.uniform(.6,2)
            sky.oval(x,y,r,r,"ffe5a8")
            if i%4==0:sky.glow(x,y,19,"ffb179")
    if zone!=1:
        for i in range(21):
            x,y=rnd.randrange(-180,w),rnd.randrange(100,620)
            a=rnd.randrange(25,100)
            cloud=Art(w,h,1)
            color="fffce2" if zone==0 else "ffab83"
            cloud.oval(x,y,a*2,a*.24,color)
            for j in range(5):
                r=a*rnd.uniform(.17,.74)
                cloud.oval(x+(j-2)*a*.57,y-r*.42,r*1.36,r,color)
            cloud.im.putalpha(cloud.im.getchannel('A').point(lambda v:v*.37))
            sky.im.alpha_composite(cloud.im)
    # Receding, faceted ranges. Shape, skyline and materials change with each realm.
    for row in range(3):
        baselines=[550,708,875]
        shades=[["7ec6d3","4799b2","225f89"],["8f82eb","5446af","2f2976"],["cd5a57","9c3852","502043"]][zone]
        for x in range(-200,w+200,136):
            y=baselines[row]+rnd.randrange(-158,79)
            reach=rnd.randint(120,280)
            if zone==0:
                peak=bez((x-reach,1100),(x-55,y+101,x-76,y,x-22,y),(x+91,y-16,x+40,y+62,x+reach,1090))
            elif zone==1:
                peak=[(x-reach,1140),(x-90,y+120),(x,y-77),(x+26,y+120),(x+reach,1140)]
            else:
                peak=[(x-reach,1130),(x-56,y+40),(x-32,y),(x+35,y-16),(x+109,y+95),(x+reach,1130)]
            sky.p(peak,(shades[row],shades[row],palette[-2]))
            if zone==2:
                sky.line([(x+33,y-14),(x+62,y+32),(x+70,y+31),(x+71,y+59)],"ff9948",4)
    if zone==0:
        for x,y,r in [(315,355,115),(1580,295,139),(940,580,65)]:
            sky.p([(x-r,y),(x+r,y),(x+r*.2,y+1.1*r),(x-r*.4,y+.7*r)],("53889d","3f89a7","84d8dd"))
            sky.oval(x,y,r,r*.21,("c2e492","79bc99"))
            for i in range(7):
                xx=x+r*rnd.uniform(-.79,.79)
                sky.oval(xx,y-18,r*.14,r*rnd.uniform(.12,.32),"60b396")
            for i in range(3):
                xx=x-r*.43+i*6
                sky.line([(xx,y+10),(xx,y+250-i*29)],"d6f4e8",3)
    if zone==2:
        for x,y in [(362,380),(1610,345),(770,510)]:
            for k in range(3):
                tx=x+k*52
                sky.p([(tx-26,810),(tx-14,y+45*k),(tx+13,y+45*k),(tx+24,810)],"752e49")
                sky.line([(tx-18,y+5+45*k),(tx+18,y+5+45*k)],"ffb347",6)
                sky.glow(tx,y+45*k,77,"ff9527")
    # Soft painted texture breaks up the large gradients.
    grain=np.random.default_rng(zone).normal(0,1.9,(h,w,1))
    sky.im=Image.fromarray(np.clip(np.asarray(sky.im)[:,:,:3]+grain,0,255).astype('uint8'))
    sky.finish(f"sky{zone}")
    layer=Art(w,h,1)
    if zone==0:
        for x,y,r in [(265,797,225),(1030,887,164),(1592,711,244)]:
            layer.p([(x-r,y),(x+r,y-15),(x+r*.72,y+r*.57),(x+r*.3,y+r*.56),
                     (x+18,y+r),(x-18,y+r),(x-r*.25,y+r*.6),(x-r*.76,y+r*.46)],
                    ("964e44","693f64","303962"),"43325e",4)
            for i in range(46):
                dx=rnd.uniform(-.86,.86)
                yy=y+r*rnd.uniform(-.11,.25)
                layer.p([(x+dx*r-22,yy),(x+dx*r+35,yy-9),(x+dx*r+15,yy+r*.27),
                         (x+dx*r-13,yy+r*.18)],("a26152","3b3859"))
            layer.oval(x,y-12,r,r*.15,("e4ff86","84cc51","17885c"),"134f52",4)
            for j in range(55):
                dx=rnd.uniform(-r,r)
                size=rnd.uniform(6,41)
                layer.oval(x+dx,y-14,size,size*.68,("c8ed56","1b9b59","185258"))
                if j%3==0:layer.oval(x+dx-4,y-25,6,6,"fff392")
            for j in range(16):
                px=x-r*.56+j*3
                layer.line([(px,y-10),(px,y+320)],rnd.choice(["90fff9","41cbea","defff7"]),4)
            if x == 1030:
                # Blossom boughs arch over the second islet.
                for dx in [-54, 59, 5]:
                    px=x+dx
                    top=y-rnd.randint(133,235)
                    layer.line(bez((x,y-24),(x-18,y-120,px,top+92,px,top)), "542b53",24)
                    layer.line(bez((x-5,y-24),(x-23,y-115,px-4,top+90,px-5,top)), "ad5863",7)
                    for j in range(18):
                        bx=px+rnd.randint(-83,83)
                        by=top+rnd.randint(-36,20)
                        layer.oval(bx,by,42,28,("ffdae0","fd759e","ac3b79"))
                        for k in range(6):
                            layer.oval(bx+rnd.randrange(-22,22),by-rnd.randint(3,23),4,3,"fff3d8")
                continue
            if x == 1592:
                # A copper-roofed aerie with a narrow balcony and lantern.
                for dx,dy in [(-84,0),(98,30),(10,-57)]:
                    px=x+dx
                    top=y-157+dy
                    layer.p([(px-38,y-24),(px-28,top),(px+28,top),(px+38,y-24)],("fff3b2","f68c5e"),INK,4)
                    layer.p([(px-53,top),(px,top-102),(px+53,top)],("85fbd5","24b1b8","1c538e"),INK,5)
                    layer.line([(px-42,top+5),(px+42,top+5)],"ffc64f",9)
                    layer.oval(px,top-103,9,10,GOLD,INK,2)
                    for bx in (-14,14):
                        layer.oval(px+bx,top+39,8,19,INK)
                        layer.oval(px+bx,top+40,5,14,"ffbc42")
                    layer.line([(px-39,top+66),(px+39,top+66)],"9a453c",8)
                    layer.glow(px,top+39,57,"ffe172")
                continue
            px=x+45
            layer.p([(px-70,y-20),(px-40,y-170),(px+40,y-170),(px+70,y-20)],
                    ("fffbc8","e8986f"),"573356",4)
            layer.p([(px-60,y-155),(px,y-231),(px+60,y-155)],("ff7056","99304c"),"5d2942",5)
            for j in range(5):
                layer.line([(px-46+j*5,y-160-j*8),(px+46-j*5,y-160-j*8)],"ff8e60",3)
            layer.oval(px,y-58,22,30,"5d3551")
            for side in (-1,1):
                layer.oval(px+side*28,y-108,11,17,"ffc659","552949",3)
            rotor=Art(266,266)
            for j in range(4):
                t=j*TAU/4+.56
                c,s=math.cos(t),math.sin(t)
                rotor.p([(133+l*c-a*s,133+l*s+a*c) for l,a in [(3,-4),(120,-6),(118,19),(42,15),(31,4)]],
                        ("fff7bd","f6bc63"),"87464c",4)
                for q in (55,75,95):
                    rotor.line([(133+q*c-a*s,133+q*s+a*c) for a in (-3,15)],"b56a3e",2)
            rotor.oval(133,133,15,15,GOLD,"694052",4)
            rotor.finish("rotor")
    elif zone==1:
        def crystal(x,y,r,direction):
            t=rnd.uniform(-.31,.31)
            pts=[(x+r*(u*math.cos(t)-v*math.sin(t)),y+direction*r*(v*math.cos(t)+u*math.sin(t)))
                 for u,v in ((-.19,0),(-.16,.79),(0,1),(.14,.71),(.20,0),(0,.58))]
            color=rnd.choice(["3ffbff","65aedb","b4a3ff","fa7bef"])
            layer.p(pts[:5],("1e2867","39308d",color),INK,3)
            layer.p([pts[1],pts[2],pts[5]],"d3fcff")
            layer.p([pts[3],pts[2],pts[5]],color)
            layer.line([pts[4],pts[3],pts[2],pts[1]],color,3)
            layer.line([pts[0],pts[5],pts[2]],"87e5ff",2)
            layer.glow(*pts[2],r*.45,color,.78)
        for j in range(72):
            x=rnd.randrange(90,w-90)
            crystal(x,1110,rnd.randint(80,305),-1)
            crystal(x,-38,rnd.randint(68,213),1)
        for x in (188,935,1680):
            crystal(x,1120,527,-1)
            crystal(x,-25,355,1)
        for i in range(38):
            x,y=rnd.randint(45,w-45),rnd.uniform(892,1060)
            layer.line([(x-30,y),(x+30,y-2)],"69e1f2",2)
    else:
        for x,y in [(190,778),(795,865),(1530,680)]:
            for k in range(7):
                px=x-90+k*37
                layer.p([(px,1079),(px,y+60),(px+22,y+60),(px+30,1079)],("ffca4f","ff721c","a42549"))
            layer.glow(x,y+177,230,"ff6917")
            layer.p([(x-171,y+50),(x+171,y+50),(x+145,y+151),(x-145,y+151)],
                    ("824555","2d1c3e"),INK,5)
            for j in range(9):
                layer.oval(x-120+j*30,y+98,7,7,"ff8433",INK,3)
            for dx in [-107,107]:
                for j in range(8):
                    h1= j*29
                    layer.oval(x+dx,h1,10 if j%2 else 6,20,"32223b","94454f",3)
                    layer.oval(x+dx,h1,4,10,"a56366")
                layer.oval(x+dx,215,20,21,"ff932a",INK,4)
                layer.glow(x+dx,215,76,"ff9633")
    layer.finish(f"land{zone}")


if __name__ == '__main__':
    for i in range(3):
        dragon(i)
        scenery(i)
    props()
