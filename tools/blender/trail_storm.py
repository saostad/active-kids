"""Runtime meshes and seamless normal/roughness arrays for the glass causeway.
From the repository root run uv run --with numpy python -B tools/blender/trail_storm.py.
"""
from math import pi, sin, cos, sqrt
import random

TAU = pi * 2


def build(Mesh, rgb):
    result = {}
    iron, zinc, white, red, copper, dark, gold = map(rgb, (
        "1c303e", "78929c", "ede5d2", "c84227", "408083", "142130", "e39c3c"))

    def model(name):
        nonlocal m
        m = result["storm_" + name] = Mesh()

    def tube(points, radius, color, gloss=.65, sides=7, glow=0):
        m.tube(points, [radius]*len(points), color, sides, gloss, glow)

    def circle(y, r, thickness, color, glow=0, sections=24):
        path = [(r*cos(i*TAU/sections), y, r*sin(i*TAU/sections)) for i in range(sections+1)]
        tube(path, thickness, color, sides=5, glow=glow)

    def drum(bottom, top, r0, r1, color, gloss=.25, glow=0, n=24):
        m.tube([(0,bottom,0),(0,top,0)],[r0,r1],color,n,gloss,glow,flat=True)

    def bank(seed, width, height, depth):
        rng = random.Random(seed)
        strata = ("253947","364956","45575d","524e49","66635a","747062")
        # Independent, broken strata and seams in the stone.
        for j in range(15):
            a = j*2.39996
            f = sqrt(j/16)
            x = cos(a)*f*width*.94
            z = sin(a)*f*depth*.94
            y = height*(1-f*.66)*rng.uniform(.69,1.16)
            r = width*rng.uniform(.14,.48)
            center = (x,-1,z)
            levels = [-4, y*.16, y*.21, y*.58, y*.62, y*.94, y]
            base = [1.1,1,.93,.89,.81,.69,.44]
            pattern = [rng.uniform(.83,1.22) for _ in range(8)]
            rings = []
            for k, level in enumerate(levels):
                edge = []
                for i in range(8):
                    radius = pattern[i]*base[k]*r
                    phi = a+i*TAU/8
                    edge.append((x+cos(phi)*radius+level*.065, level+sin(phi)*r*.17, z+sin(phi)*radius))
                rings.append(edge)
            for k,(low,high) in enumerate(zip(rings,rings[1:])):
                for i in range(8):
                    quad = [low[i-1],low[i],high[i],high[i-1]]
                    shade = rgb(strata[max(0,min(5,k+rng.randrange(-2,2)))])
                    m.face(quad,shade,-.42,away=center)
            m.face(rings[-1],rgb("5a6949"),-.42,away=center)
            if j % 4 == 0:
                for k in range(6):
                    m.leaf((x,y-.12,z),(cos(a+k),rng.uniform(.6,1.4),sin(a+k)),
                           r*.93,.23,r*.45,rgb("284f45"),tip=rgb("86984a"),segments=4)
        for j in range(12):
            a = rng.random()*TAU
            m.rock((width*1.22*cos(a),.03,depth*1.22*sin(a)),(r*.64,.98,r*.79),
                   rgb("48555a"),seed+j,-.42,(6,4),.35)

    m = None
    model("reef")
    bank(342,6.5,10.7,4.2)
    model("stack")
    bank(71,4.5,15.3,4.3)

    # Tapered lighthouse, salt-streaked masonry, ribbed copper roof and Fresnel room.
    model("watch")
    drum(-17,-1.42,3.86,3.55,rgb("445464"),-.42)
    for y,r,c in ((-1.62,3.61,iron),(-1.22,3.76,zinc),(-.99,2.34,iron),(-.83,2.19,white)):
        drum(y,y+.19,r,r,c,.44)
    def taper(y): return 2.07 - .107*y
    for k in range(8):
        y = -.65+k*.94
        c = red if k in (1,2,5,6) else white
        drum(y,y+.94,taper(y),taper(y+.94),c,.24)
        if k%2 == 1: circle(y,taper(y),.038,iron)
    for j in range(5):
        a = -2.04+j*1.27
        for k in range(3):
            y = .3+2.66*k
            radius = taper(y)
            # Brass porthole surrounds with recessed dark panes.
            def point(at): return (cos(a)*at,y,sin(a)*at)
            tube([point(radius-.07),point(radius+.12)],.276,iron,sides=12)
            tube([point(radius+.11),point(radius+.166)],.213,copper,sides=12)
            tube([point(radius+.16),point(radius+.18)],.151,dark,-.8,sides=12)
    for y,r,h,c in [(6.76,1.65,.19,iron),(6.9,2.37,.26,red),(7.16,2.42,.14,white),(7.3,1.38,.3,iron),
                    (7.5,1.18,.22,gold),(9.34,1.4,.25,iron),(9.58,1.7,.16,copper)]:
        drum(y,y+h,r,r,c,.58)
    for j in range(16):
        a = j*TAU/16
        def p(r,y): return (cos(a)*r,y,sin(a)*r)
        tube([p(1.36,6.06),p(2.28,6.91)],.077,iron)
        tube([p(2.28,7.28),p(2.28,8.23)],.039,white)
        if j%2==0:
            tube([p(1.16,7.58),p(1.16,9.45)],.068,iron)
            tube([p(1.6,9.72),p(.23,10.74)],.045,iron)
    for y in (7.7,8.22): circle(y,2.29,.045,zinc)
    drum(9.71,10.8,1.66,.13,copper,.88)
    tube([(0,10.61,0),(0,12.25,0)],.057,iron)
    m.ball((0,10.87,0),.21,gold,(9,6))
    # The lens and point light share one centre in the engine.
    model("lens")
    drum(-.81,.81,1.13,1.13,rgb("ffbe48"),.78,1.,16)
    for i in range(6):
        circle((i-2.5)*.23,1.13,.044,rgb("fff4b2"),1.,16)
    model("pane")
    drum(-.81,.81,1.13,1.13,rgb("355269"),-.72,0.,16)

    model("railing")
    # One four-metre bay. All components stay outside the collision surface.
    for y,r,c in ((.66,.055,zinc),(.4,.032,iron)):
        tube([(0,y,-2),(0,y,2)],r,c)
    m.box((0,.13,0),(.26,.19,4.03),iron,bevel=.03,gloss=.84)
    m.box((0,.39,0),(.18,.87,.21),zinc,bevel=.033,gloss=.75)
    m.box((0,.82,0),(.24,.099,.27),gold,bevel=.022)
    m.box((0,.58,-.11),(.118,.14,.036),rgb("b3ffff"),glow=.86,bevel=.009)
    for s in (-1,1):
        tube([(0,.18,0),(0,.66,1.32*s)],.028,iron,sides=4)
        m.box((0,-.46,1.08*s),(.19,.9,.24),iron,bevel=.03)
    model("brace")
    m.box((0,-.42,0),(8.3,.15,.15),iron,bevel=.015)
    m.box((0,-1.10,0),(8.38,.14,.21),copper,bevel=.014)
    for i in range(8):
        tube([(i-4.,-.45,0),(i-3.5,-1.1,0),(i-3.,-.45,0)],.065,zinc,sides=4)
    return result


def materials(path):
    # Eight tileable maps packed RG tangent normal, B perceptual roughness, A height.
    # Filtering periodic fields before differentiating makes every mip wrap cleanly.
    import numpy as np
    size = 256
    rng = np.random.default_rng(4202)
    y,x = np.mgrid[:size,:size]/size
    def noise(u,v):
        f = np.fft.fft2(rng.standard_normal((size,size)))
        w = np.fft.fftfreq(size)*size
        h = np.fft.ifft2(f*np.exp(-((w/u)**2 + (w[:,None]/v)**2))).real
        return h/h.std()
    def fbm(freq):
        return sum(noise(freq*k,freq*k)/k**.63 for k in (1,2,4,8,16))
    rock = fbm(10)
    pores = noise(87,87)
    tide = fbm(5)
    grain = noise(4,67)
    drops = np.maximum(0,noise(54,50)-1.45)
    fields = [
        (rock+.45*pores,.78,1.45),                          # basalt
        (grain+.45*noise(3,105)+.25*rock,.55,.64),          # wood
        (noise(8,95)*.6+.33*pores,.27,.12),                 # brushed steel
        (.19*rock+.59*pores,.62,.31),                       # painted ceramic
        (drops+.12*noise(6,13),.10,.28),                    # glass
        (tide+.25*noise(8,50),.18,1.73),                    # waves
        (noise(8,8)+.64*noise(18,18)+.4*fbm(38),.67,.55),   # scudding clouds
        (pores*.38+noise(19,18)*.15,.46,.14),               # cloth
    ]
    with path.open('wb') as f:
        for a,rough,amp in fields:
            dx,dy=[(np.roll(a,1,i)-np.roll(a,-1,i))*amp for i in (1,0)]
            norm = np.sqrt(1.+dx*dx+dy*dy)
            tex=np.stack([.5+.5*dx/norm,.5+.5*dy/norm,rough-.095*a,.5+.162*a],axis=2)
            f.write(np.round(np.clip(tex,0,1)*255).astype('uint8').tobytes())


if __name__ == "__main__":
    import struct
    import tempfile
    from pathlib import Path
    from trail_world import Mesh, rgb, write
    from trail_rail import read_world
    root = Path(__file__).resolve().parents[2]/"app/src/main/assets/trail_dash"
    target = root/"world.bin"
    rows, poses = read_world(target.read_bytes())
    with tempfile.TemporaryDirectory() as tmp:
        batch = Path(tmp)/"storm.bin"
        write(batch, build(Mesh,rgb), [])
        added, _ = read_world(batch.read_bytes())
        rows.update(added)
    target.write_bytes(b"TRW1"+struct.pack("<I",len(rows))+b"".join(rows.values())+poses)
    materials(root/"bridge.maps")
