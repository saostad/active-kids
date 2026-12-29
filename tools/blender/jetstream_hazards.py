"""Bake four side obstacles and a low and high barrier for each sector.

Run python3 tools/blender/jetstream_hazards.py. Local X spans [-5,5] and
is mapped onto the actual collision interval. Y is height, negative Z faces
the approaching pilot. Paint, lighting and moving parts travel with the mesh.
"""
from math import cos, sin, pi, tau, hypot
from pathlib import Path
import struct

out = Path(__file__).resolve().parents[2] / 'app/src/main/assets/jetstream'
IRON, STEEL, GOLD, WHITE, RED = 0x27314D, 0x7A93AC, 0xFFAF25, 0xE5F5FF, 0xE64224
ICE, TEAL, INDIGO = 0x62EAFF, 0x159EC9, 0x364891
BARK, WOOD, LEAF, LIME = 0x713A26, 0xBD6C35, 0x16794B, 0x96D334
JADE, SAND, CLAY, SHALE = 0x287671, 0xFFB557, 0xCC5027, 0x783B42
LAMP, ROTOR, SWAY = 1, 2, 4
data = bytearray()
parts = []
colliders = bytearray()


def face(points, color, flags=0):
    for j in range(2,len(points)):
        a,b,c = points[0],points[j-1],points[j]
        u,v,w = (t-s for s,t in zip(a,b))
        i,k,l = (t-s for s,t in zip(a,c))
        x,y,z = v*l-w*k, w*i-u*l, u*k-v*i
        n = hypot(x,y,z)
        if n < .0001:
            continue
        # Two-sided lighting baked in the neutral orientation.
        light = min(255,round(142+102*abs(.52*x+.77*y-.36*z)/n))
        for x,y,z in (a,b,c):
            data.extend(struct.pack('<hhhBB4B',round(x*128),round(y*128),round(z*128),flags,light,
                                    color>>16,(color>>8)&255,color&255,255))


def loft(rows,color,flags=0):
    begin = len(data)
    for a,b in zip(rows,rows[1:]):
        for i in range(len(a)):
            face([a[i-1],a[i],b[i],b[i-1]],color,flags)
    face(rows[0],color,flags)
    face(rows[-1],color,flags)
    # Solid primitives become compound collision boxes. Thin leaves and
    # single-sided petals are decorative, not a solid wall around a plant.
    parts.append((begin,len(data),flags))


def box(x,y,z,w,h,d,color,tilt=0,flags=0):
    # Bevel the silhouette and the front rim, so sunlight catches the edges.
    cut = min(.16, w*.18, h*.18, d*.24)
    def row(depth, inset):
        u,v = w/2-inset,h/2-inset
        k = min(cut,u*.5,v*.5)
        return [(x+a*cos(tilt)-b*sin(tilt),y+a*sin(tilt)+b*cos(tilt),depth)
                for a,b in [(-u+k,-v),(u-k,-v),(u,-v+k),(u,v-k),
                            (u-k,v),(-u+k,v),(-u,v-k),(-u,-v+k)]]
    loft([row(z-d/2,cut),row(z-d/2+cut,0),row(z+d/2,0)],color,flags)


def pillar(x,y,z,r,h,color,top=1,dx=0,n=8,flags=0):
    def row(t,k):
        return [(x+t*dx+r*k*cos(i*tau/n),y+t*h,z+r*k*sin(i*tau/n)) for i in range(n)]
    loft([row(0,1),row(1,top)],color,flags)


def disc(x,y,z,r,color,flags=0,n=20):
    loft([[(x+k*cos(i*tau/n),y+k*sin(i*tau/n),z+d) for i in range(n)]
          for d,k in [(0,r-min(.09,r*.17)),(.095,r),(.32,r)]],color,flags)


def strata(x,z,r,h,lean):
    for a,b,k,t,color in [(0,.27,1,.91,SHALE),(.27,.61,.92,.8,CLAY),(.61,.69,.82,.79,SAND),
                          (.69,.91,.79,.66,CLAY),(.91,1,.85,.81,SAND)]:
        pillar(x+lean*a,h*a,z,r*k,(b-a)*h,color,t/k,lean*(b-a),7)


def mesa(i):
    if i==0:
        strata(0,0,4.5,8,0)
        strata(-3.6,-1.3,1.4,4.3,.35)
    elif i==1:
        for j in range(4):
            strata(-3.35+2.2*j,0,1.65,4.5+1.55*j,.16)
    elif i==2:
        strata(-2.3,0,2.7,10,.42)
        strata(2.1,0,2.9,6,-.4)
        strata(0,-1.5,1.75,4,.2)
    else:
        # Timber trestle and a sealed mine entrance in the sandstone.
        strata(1.6,1,3.4,8,-.2)
        box(-1,2.5,0,7.8,5,3,BARK)
        for x in (-4,2):
            box(x,3,-1.8,.7,6,.6,WOOD)
        for y in (1,3.4,5.4):
            box(-1,y,-2.25,7.6,.55,.48,SAND)
        box(-1,3,-2.6,6,.45,.36,WOOD,.51)


def crystal(x,z,r,h,dx,color):
    pillar(x,-.1,z,r,h*.69,color,.78,dx*.69,6)
    pillar(x+dx*.69,h*.69-.1,z,r*.78,h*.31,WHITE if color==ICE else ICE,0,dx*.31,6)


def ice(i):
    if i==0:
        pillar(0,-.35,0,5,2.6,TEAL,.96)
        for j in range(5):
            crystal((j-2)*1.5,(j%2)*1.6-1,1.65,[5,8,12,6,8][j],(j-2)*.42,ICE if j%2 else INDIGO)
    elif i==1:
        # Splintered ice shelf leaning out from the shore.
        for j in range(3):
            x = -3+j*3
            box(x,2+j,0,3.5,6+2*j,3.6,TEAL if j%2 else INDIGO,-.15)
            box(x+.5,5+j*2,0,3.7,.68,3.9,WHITE,-.15)
        for j in range(5):
            crystal(-3+j*1.35,-2,.81,2+j%3,-.45,ICE)
    elif i==2:
        # Icebreaker, head on, with portholes, wheelhouse and radio mast.
        for y,w,h,z,c in [(1,8,2,-.2,IRON),(2.4,9.9,1.65,-.2,RED),(3.42,10,.44,-.2,WHITE),
                          (4.45,6,1.85,.3,WHITE),(5.8,6.9,1.1,.3,IRON),(6.54,7.4,.42,.3,GOLD)]:
            box(0,y,z,w,h,3,c)
        for x in range(-3,4):
            box(x,5.85,-1.24,.76,.72,.16,ICE,flags=LAMP)
            disc(x*1.22,2.36,-1.79,.28,IRON)
        box(0,8,0,.25,3,.28,IRON)
        box(0,8.5,0,3,.18,.28,WHITE)
        box(0,9.6,0,.41,.44,.46,RED,flags=LAMP)
    else:
        # Striped lighthouse on a low island.
        pillar(0,0,0,5,3.35,INDIGO,.92)
        pillar(0,3.35,0,4.7,.48,WHITE,.86)
        for j in range(5):
            pillar(1,3.8+1.27*j,0,2.33-.2*j,1.28,RED if j%2==0 else WHITE,.92)
        pillar(1,10.15,0,2,.46,IRON)
        pillar(1,10.6,0,1.5,1.55,GOLD,flags=LAMP)
        pillar(1,12.15,0,2,1,RED,.12)


def crown(x,y,z,s):
    for j in range(7):
        a = tau*j/7
        tip = (x+s*2.6*cos(a),y+s*(.16+.48*sin(3*a)),z+s*2.6*sin(a))
        mid = (x+s*1.2*cos(a),y+s*.9,z+s*1.2*sin(a))
        for sign,color in [(-1,LEAF),(1,LIME)]:
            edge = (mid[0]-sign*s*.72*sin(a),mid[1]-.28,mid[2]+sign*s*.72*cos(a))
            face([(x,y,z),edge,mid],color,SWAY)
            face([mid,edge,tip],color,SWAY)


def jungle(i):
    if i==0:
        # Guardian mask in a stepped shrine.
        for y,w,h,c in [(1,10,2,JADE),(2.35,9,.7,GOLD),(4.6,7.6,4,BARK),(6.8,9,.65,JADE),(7.5,6,.8,GOLD)]:
            box(0,y,0,w,h,3.6,c)
        for s in (-1,1):
            box(1.85*s,5.5,-2,3.25,.8,.6,JADE,.25*s)
            box(1.75*s,4.85,-2.2,1.54,.48,.36,GOLD,flags=LAMP)
            box(3.5*s,3.65,-2,.7,2.4,.7,LEAF)
        box(0,4.25,-2.38,1.05,2.25,1.3,SAND)
        box(0,2.94,-2.05,3.7,.52,.61,IRON)
        crown(0,8,0,1.55)
    elif i==1:
        # Fallen tree with cut end, branches and shelf fungi.
        box(0,2.2,0,9.4,4.1,3.3,BARK,.12)
        for j in range(3):
            box(-.4,1+j*1.1,-1.74,8.7,.16,.22,WOOD,.12)
        for r,c in [(2.3,WOOD),(1.93,SAND),(1.53,WOOD),(1.22,SAND),(.68,BARK)]:
            disc(-2.65,1.95,-2.7+r*.21,r,c)
        pillar(2,3,0,1.2,5,BARK,.48,-1)
        crown(1,8,0,1.5)
        for j in range(3):
            pillar(2+(-1)**j,4+j,-1,1.15,.42,RED,.76)
    elif i==2:
        # Giant river blossom.
        pillar(0,0,0,4.9,3,LEAF,.74)
        crown(0,3,-.3,1.78)
        for j in range(10):
            a=j*tau/10
            def petal(r,w,z):
                return (r*cos(a)-w*sin(a),5.8+r*sin(a)+w*cos(a),z)
            root=petal(.94,0,-.2)
            ridge=petal(3,0,-1.22)
            tip=petal(4.9,0,-.38)
            for side in (-1,1):
                edge=petal(3.1,1.06*side,.15)
                face([root,edge,ridge],0xBF194E,SWAY)
                face([ridge,edge,tip],0xF93C5E if j%2 else 0xFF932D,SWAY)
        disc(0,5.8,-1.2,1.95,BARK)
        disc(0,5.8,-1.4,1.65,GOLD)
        for j in range(18):
            a=j*tau/18
            disc(1.29*cos(a),5.8+1.29*sin(a),-1.49,.13,SAND,LAMP,6)
        disc(0,5.8,-1.58,.88,RED)
        disc(0,5.8,-1.67,.59,GOLD,LAMP)
    else:
        # Mangrove roots rising from the water, with a forked canopy.
        pillar(1,0,0,3.7,8,BARK,.56,-1)
        for s in (-1,1):
            pillar(3.2*s,0,0,1.8,4.6,WOOD,.58,-2*s)
            pillar(0,5,0,1.45,5+s,BARK,.38,2*s)
            crown(2*s,10+s,0,1.12)
        crown(0,7,-1,1.48)


def orbital(i):
    if i==0:
        # A free-floating sentry with an incandescent eye and rotating fins.
        for j in range(8):
            a=tau*j/8
            box(3.45*cos(a),5+3.45*sin(a),0,2.8,.66,1,STEEL,a,ROTOR)
            box(4.49*cos(a),5+4.49*sin(a),0,.58,1.9,1.15,GOLD,a,ROTOR|LAMP)
        for r,z,c,f in [(3.1,-.5,IRON,0),(2.7,-.85,WHITE,0),(2.44,-1.1,INDIGO,0),
                        (1.56,-1.5,RED,LAMP),(.82,-1.8,GOLD,LAMP)]:
            disc(0,5,z,r,c,f,12)
        for s in (-1,1):
            box(s*3.9,2,0,2.2,3,1,IRON)
            box(s*3.9,2,-.64,1.5,1,.2,RED,flags=LAMP)
    elif i==1:
        # A stranded lander with a glass cockpit and double booster pods.
        pillar(0,1,0,3.55,3.6,WHITE,.83)
        pillar(0,4.6,0,3,2.3,TEAL,.6)
        pillar(0,6.9,0,1.9,.6,GOLD,.85)
        for s in (-1,1):
            pillar(s*3.9,1,0,1.1,5,RED,.8)
            pillar(s*3.9,.1,0,.98,.9,IRON,.8)
            box(s*1.6,2.5,-3,1.4,.55,1,ICE,flags=LAMP)
    elif i==3:
        # Damaged solar sail tilted across the docking rail.
        for j in range(4):
            for k in range(4):
                x,y=(j-1.5)*1.95,(k-1.5)*1.95
                box(x*.94-y*.34,4+x*.34+y*.94,0,1.87,1.88,.52,INDIGO,.35)
                box(x*.94-y*.34,4+x*.34+y*.94,-.32,1.8,.1,.2,ICE,.35,LAMP)
        disc(0,4,-1,2,IRON)
        disc(0,4,-1.35,1.3,RED,LAMP)
    elif i==2:
        # Station core or communications satellite with panel wings.
        for s in (-1,1):
            box(3.32*s,3,0,3.36,5,1.5,INDIGO)
            for j in range(5):
                box(3.32*s,.55+j*1.2,-.84,3.36,.1,.24,ICE,flags=LAMP)
            box(3.3*s,3,-.84,.12,4.9,.2,STEEL)
        pillar(0,.16,0,2.07,6,IRON,.89)
        for j in range(4):
            pillar(0,1+j*1.47,0,2.15,.36,GOLD if j%2 else RED,flags=LAMP)
        pillar(0,6,0,.38,2,STEEL)
        pillar(0,7.5,0,.58,2,WHITE,6)
        pillar(0,9,0,.15,2.2,RED,flags=LAMP)


def farms(i):
    if i==0:
        # A stack of baled straw. Bands bind each individual bale.
        for j in range(3):
            for k in range(3-j):
                x,y=(k-1+j*.5)*3.25,1.28+j*2.57
                box(x,y,0,3.25,2.55,3,GOLD if k%2 else SAND)
                for sign in (-1,1):
                    box(x+sign*.88,y,0,.16,2.61,3.06,BARK)
    elif i==1:
        pillar(0,0,0,4,12,RED,n=12)
        for y in (1,7,11):
            pillar(0,y,0,4.09,.46,WHITE,n=12)
        pillar(0,12,0,4.5,3,STEEL,.1,n=12)
        for x in (-.9,.9):
            box(x,6,-4.05,.15,12,.24,IRON)
        for j in range(11):
            box(0,.7+j,-4.2,1.9,.14,.14,WHITE)
    elif i==2:
        # A combine with wide tyres, a threshing drum and an amber beacon.
        box(0,3,0,6.4,3.1,5,LEAF)
        box(0,5,0,5.7,3.7,3.5,INDIGO)
        box(0,5.61,-1.82,4.9,1.75,.19,TEAL)
        box(0,6.9,0,6.2,.44,4,GOLD)
        pillar(1.55,7,0,.48,.84,GOLD,flags=LAMP)
        for sign in (-1,1):
            box(3.59*sign,2.1,0,2.45,4.2,4,IRON)
            for j in range(5):
                box(3.59*sign,.37+.83*j,-2.1,2.42,.31,.29,STEEL)
            disc(sign*2,3.7,-2.62,.55,WHITE,LAMP)
        box(0,1.51,-3,10,1.6,1.39,RED)
        for j in range(12):
            box((j-5.5)*.81,1.31,-3.76,.27,1.95,.23,GOLD)
    else:
        # Mill. Rotor pivot matches the vertex shader.
        box(0,.48,0,10,.96,3.2,SHALE)
        pillar(0,0,0,3.2,8,WOOD,.68)
        for j in range(4):
            a=j*pi/2
            box(2.51*cos(a),5+2.51*sin(a),-3.1,4.5,1.05,.38,WHITE,a,ROTOR)
            box(4.1*cos(a),5+4.1*sin(a),-3.41,1,1.03,.29,RED,a,ROTOR)
        disc(0,5,-3.8,.87,GOLD)


def reef(i):
    if i==0:
        # Branching coral on a limestone base.
        pillar(0,-2,0,5,4,TEAL,.87)
        for k in range(5):
            x=(k-2)*1.8
            h=5+2*cos(k*4)
            pillar(x,.8,0,.57,h,0xE14464,.63)
            for s in (-1,1):
                pillar(x,1+h*.35,0,.42,1.42,0xFF8052,.72,s*.8)
                pillar(x+s*.8,2.4+h*.35,0,.31,1.52,0xFFA12E,.45)
    elif i==1:
        # Salvage bell suspended on a chain.
        pillar(0,1,0,4,5,GOLD,.77,n=12)
        pillar(0,6,0,3.1,2,GOLD,.46,n=12)
        for y in (1,1.62):
            pillar(0,y,0,4.25,.3,IRON)
        pillar(0,8,0,.39,15,IRON)
        for r,z,c in [(2,-3.7,IRON),(1.7,-3.97,WHITE),(1.44,-4.2,INDIGO),(.95,-4.37,ICE)]:
            disc(0,4.25,z,r,c)
    elif i==2:
        # A research sub, facing into the current.
        for r,z,c in [(3.4,-1,GOLD),(3.02,-1.33,WHITE),(2.66,-1.65,TEAL),(2.1,-1.97,INDIGO)]:
            disc(0,3.8,z,r,c)
        for s in (-1,1):
            disc(s*3.84,3,-1,1.14,RED)
            disc(s*3.84,3,-1.43,.76,ICE,LAMP)
        box(0,7.3,0,1.44,1.4,1.81,RED)
        box(0,8.4,0,.35,2.2,.44,IRON)
        box(0,9.43,-.33,.61,.68,1.3,GOLD)
        box(0,5.33,-2.12,2.05,.35,.21,ICE,flags=LAMP)
    else:
        for j in range(3):
            x=(j-1)*3
            h=6+3*j
            pillar(x,-3,0,1.63,h+3,JADE,.73,0,7)
            for y in (1,h-1):
                pillar(x,y,0,1.68,.66,ICE,flags=LAMP)
            pillar(x,h,0,1.84,.73,TEAL)
            pillar(x,h+.73,0,1.1,1.9,0xFF5245,.39)


def barrier(name, high):
    """The free span between the bank obstacle and the opposite wall.
    Cruise altitude is 2.59. Openings are below 2.04 or above 3.6.
    """
    if name == 'mesa':
        if high:
            # A suspended ore train, hanging from a timber trestle.
            box(0,7.6,0,10,.42,.7,WOOD)
            for i in range(5):
                x = i*2-4
                box(x,3.36,0,1.98,2.56,1.82,SHALE if i%2 else CLAY)
                box(x,4.53,0,2,.36,2,SAND)
                box(x,6,0,.17,3.1,.28,IRON)
                disc(x,7.3,-.58,.35,STEEL)
        else:
            # The wooden rail bridge is open between the diagonal braces.
            for x in range(-4,5,2):
                box(x,1.5,0,.34,3.3,1.2,BARK)
                for side in (-1,1):
                    box(x+.5*side,1.54,-.62,.21,2.72,.33,WOOD,side*.34)
                disc(x,2.78,-1,.18,GOLD)
            for y,c in [(.55,CLAY),(2.8,WOOD),(3.27,SAND)]:
                box(0,y,0,10,.48,1.62,c)
    elif name == 'jungle':
        if high:
            # A tangle of suspended roots under flowering vines.
            for j in range(19):
                x = j*.5-4.5
                length = 5.8+.47*sin(j*4.)
                pillar(x,8.5,0,.23,-length,BARK,.42,.22*sin(j),6)
                for y in (3.2+.4*cos(j),5+.62*sin(j),7+.43*cos(j)):
                    box(x,y,-.4,.77,.54,.43,LIME if j%3 else LEAF,sin(j+y),SWAY)
                if j%3==0:
                    disc(x,4.23,-.76,.3,0xFF5569)
                    disc(x,4.23,-.92,.13,GOLD,LAMP)
        else:
            for j in range(10):
                x = j-4.5
                pillar(x,-.3,0,.53,3.35+.32*sin(j),JADE,1,0,5)
                box(x,2.57,-.64,.68,.67,.26,GOLD,pi/4)
                box(x,2.57,-.8,.38,.38,.15,TEAL,pi/4,LAMP)
    elif name == 'farms':
        # A split rail fence and the striped arm of a railway crossing.
        for x in (-4.8,-2.4,0,2.4,4.8):
            if high:
                box(x,5.3,0,.17,5,.41,STEEL)
            else:
                box(x,1.68,0,.32,3.36,.55,WOOD)
        for j in range(3):
            box(0,2.42+j*.74 if high else .66+j*1.1,0,10,.48,.53,WHITE if high else SAND)
        if high:
            for i in range(10):
                box(i-4.5,2.42,-.32,.46,.47,.17,RED,.27)
            for x in (-3,0,3):
                disc(x,3.48,-.48,.36,RED,LAMP)
    elif name == 'reef':
        for i in range(9):
            x=i*1.08-4.32
            if high:
                pillar(x,10,0,.21,-7.37,TEAL,.91)
                disc(x,2.94,-.34,.53,0xF06791 if i%2 else 0xE9336F)
                disc(x,2.94,-.69,.23,ICE,LAMP)
            else:
                pillar(x,-1,0,.6,4+.42*sin(i),0xFF744F,.68)
                pillar(x,2,0,.58,.35,0xFFD551)
    elif name == 'frost':
        if high:
            # Steel dock crane and its hanging cargo net.
            box(0,6.9,0,10,.63,1.7,GOLD)
            for j in range(11):
                box(j-5,4.68,0,.084,4.79,.11,IRON)
            for j in range(6):
                box(0,2.34+.8*j,0,10,.09,.1,STEEL)
            for j in range(10):
                box(j-4.5,2.38,0,.97,.54,1.,RED if j%2 else WHITE)
        else:
            for j in range(7):
                x = (j-3)*1.4
                y = 2.64+.33*sin(j)
                pillar(x,-.4,0,.85,y+.4,TEAL,.9,0,6)
                pillar(x,y,0,.81,.48,WHITE,.82,0,6)
    elif name == 'salvage':
        y = 3.18 if high else 2.49
        for j in range(5):
            x = j*2-4
            box(x,y,0,1.96,2.03,.58,INDIGO)
            for k in range(4):
                box(x,y-.81+.54*k,-.33,1.94,.078,.08,TEAL,flags=LAMP)
            box(x,y,-.45,.078,2.07,.13,STEEL)
            box(x,y+(2.5 if high else -1.5),0,.3,3.2,.35,IRON)
    else:
        raise ValueError(name)


def shade_vertices(start):
    """Bake soft contact shadows from three directions. No shadow passes at run time."""
    points = [(x/128,y/128,z/128) for x,y,z,*_ in struct.iter_unpack('<hhhBB4B',data[start:])]
    occluded = [0]*len(points)
    for sx,sz in [(.5,-.65),(-.48,-.32),(.08,.32)]:
        uv = [((x-sx*y)*8,(z-sz*y)*8,y) for x,y,z in points]
        depth = {}
        for j in range(0,len(uv),3):
            (u,v,h),(a,b,c),(d,e,f) = uv[j:j+3]
            det = (a-u)*(e-v)-(b-v)*(d-u)
            if abs(det)<.0001:
                continue
            for i in range(int(min(u,a,d))-1,int(max(u,a,d))+2):
                for k in range(int(min(v,b,e))-1,int(max(v,b,e))+2):
                    s = ((i-u)*(e-v)-(k-v)*(d-u))/det
                    t = ((k-v)*(a-u)-(i-u)*(b-v))/det
                    if s>=0 and t>=0 and s+t<=1:
                        depth[i,k] = max(depth.get((i,k),-100),h+s*(c-h)+t*(f-h))
        for i,(u,v,h) in enumerate(uv):
            if depth.get((round(u),round(v)),-100) > h+.32:
                occluded[i] += 1
    for i,count in enumerate(occluded):
        data[start+i*12+11] = 255-34*count


def bake(name, geometry):
    data.clear()
    counts = []
    for i in range(6):
        start = len(data)
        parts.clear()
        if i < 4:
            geometry(i)
        else:
            barrier(name, high=i==5)
            heights = [y/128 for _,y,*_ in struct.iter_unpack('<hhhBB4B', data[start:])]
            assert max(heights) <= 3.6 if i == 4 else min(heights) >= 2.04, (name,i,min(heights),max(heights))
        # All silhouettes occupy the exact collision width, including the animated fan.
        assert len(data)>start and (len(data)-start)%36 == 0
        width = max(abs(x[0]) for x in struct.iter_unpack('<hhhBB4B', data[start:]))
        for k in range(start,len(data),12):
            x = struct.unpack_from('<h',data,k)[0]
            struct.pack_into('<h',data,k,round(x*640/width))
        boxes = []
        for first,last,flags in parts:
            xs,ys,zs,*_ = zip(*struct.iter_unpack('<hhhBB4B',data[first:last]))
            if flags & ROTOR:
                # A spinning blade sweeps a disc, never the square enclosing it.
                for j in range(-4,5):
                    half = round(128*(25-j*j)**.5)
                    boxes.append((-half,half,576+128*j,704+128*j,min(zs),max(zs)))
            else:
                boxes.append((min(xs),max(xs),min(ys),max(ys),min(zs),max(zs)))
        boxes = list(dict.fromkeys(boxes))
        colliders.extend(struct.pack('<H',len(boxes)))
        for bounds in boxes:
            colliders.extend(struct.pack('<6h',*bounds))
        shade_vertices(start)
        counts.append((len(data)-start)//12)
    (out/(name+'_hazards.mesh')).write_bytes(struct.pack('<6I',*counts)+data)


if __name__ == '__main__':
    bake('mesa',mesa)
    # Same order as RallySector.
    bake('frost',ice)
    bake('jungle',jungle)
    bake('salvage',orbital)
    bake('farms',farms)
    bake('reef',reef)
    path = out.parents[1]/'resources'/'jetstream'/'contact.bin'
    path.parent.mkdir(parents=True,exist_ok=True)
    path.write_bytes(colliders)
