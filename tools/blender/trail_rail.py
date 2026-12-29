"""Models for the Snowline Express and Copper Run districts.

Run with python3 to replace just these meshes, preserving all rigged animations.
"""
import math


def build(Mesh, rgb):
    snow, navy, steel, gold, red, window = map(rgb, ('effbff', '1a284b', '657e9f', 'ffbc25', 'e44238', '237eda'))
    oak, iron, coal, copper, lamp = map(rgb, ('90442c', '293044', '392133', 'ee7231', 'fff38d'))
    ice, trim, teal, wood = map(rgb, ('a4dbff', 'f8dac2', '107785', '653538'))
    models = {}
    m = None

    def model(name):
        nonlocal m
        m = models[name] = Mesh()

    def b(x, y, z, w, h, d, c, glow=0, cut=0, gloss=.18):
        if c in (oak, wood):
            gloss = -.26  # signed material channel, see thing.frag
        if cut:
            m.box((x,y,z), (w,h,d), c, glow=glow, bevel=cut, gloss=gloss)
            return
        # Small details have no bevels. Darker end grain on downward faces.
        ring = [(x+i*w/2, z+j*d/2) for i,j in [(-1,-1),(1,-1),(1,1),(-1,1)]]
        low, high = [[(a,y+side*h/2,k) for a,k in ring] for side in (-1,1)]
        for i in range(4):
            m.face([low[i-1], high[i-1], high[i], low[i]], c, gloss, glow)
        m.face(high[::-1], c, gloss, glow)
        m.face(low, tuple(v*.66 for v in c), gloss, glow)

    def axle(x, y, z, r, c):
        m.tube([(x-.08,y,z),(x+.08,y,z)], [r,r], c, 12, .52)

    # Thin inset panels and glass have a gradient baked into four vertices.
    def panel(center, width, height, across, bottom, top, gloss=.22, glow=0):
        x, y, z = center
        dx, dz = across
        normal = (dz, 0, -dx)
        if gloss > .9:
            gloss = -gloss  # glass
        ids = [m.vert((x+u*dx*width, y+v*height, z+u*dz*width), normal, top if v>0 else bottom, gloss, glow)
               for u,v in [(-.5,-.5),(-.5,.5),(.5,.5),(.5,-.5)]]
        m.tri(*ids[:3])
        m.tri(ids[2],ids[3],ids[0])

    def train(name, paint, length):
        model(name)
        # Bands share the same rounded, raked cab profile. Its bumper meets the
        # collision plane at z=0. Only the side service car has a snowy roof rack.
        bands = [
            (.17,.73,.43,iron), (.47,.92,.12,navy), (.56,1,.04,steel),
            (.79,1.02,.02,paint), (1.24,1.045,.04,paint), (1.37,1.05,.08,trim),
            (1.51,1.05,.12,paint), (1.62,1.048,.14,navy), (2.59,1.02,.36,navy),
            (2.76,.99,.45,paint), (2.91,.91,.52,paint), (3,.77,.56,ice),
            (3.08,.68,.62,snow)]
        last = None
        for y, x, z, c in bands:
            corners = [(-x,z+.55),(-x*.95,z+.18),(-x*.76,z),(x*.76,z),(x*.95,z+.18),
                       (x,z+.55),(x,length-.36),(x-.18,length-.13),(.18-x,length-.13),(-x,length-.36)]
            row = [(a,y,k) for a,k in corners]
            if last:
                for j in range(len(row)):
                    m.face([last[j-1],last[j],row[j],row[j-1]], c, .46)
            last = row
        m.face(last, snow)
        m.face([(-.77,1.68,.135),(.77,1.68,.135),(.74,2.52,.323),(-.74,2.52,.323)],window,-.96)
        b(0,1.54,.12,1.44,.045,.18,steel)
        b(0,.57,.11,1.82,.22,.22,iron,cut=.07)
        b(0,.56,.028,.94,.12,.05,gold,.3)
        b(0,1.04,.018,.77,.25,.035,navy)
        for y in (.98,1.05,1.12):
            b(0,y,0,.68,.022,.02,steel)
        for side in (-1,1):
            m.ball((.665*side,1.06,.055),(.225,.155,.043),navy,(10,5))
            m.ball((.665*side,1.06,.022),(.174,.113,.029),lamp,(10,5),.34,1)
            for j in range(int(length/1.6)-1):
                z = 1.46+j*1.62
                panel((side*1.054,2.1,z),1.48,.82,(0,side),rgb('16468e'),rgb('5edafa'),.96)
                b(1.052*side,1.66,z,.038,.042,1.48,steel)
                if j==1:
                    b(1.061*side,1.58,z,.02,1.99,1.34,teal if name=='z5e' else wood)
                    for sign in (-1,1):
                        panel((1.079*side,2.04,z+sign*.31),.48,.76,(0,side),navy,ice,.92)
                    b(1.076*side,1.62,z,.02,1.83,.032,snow)
            for z in (1.16,length-1.1):
                axle(.83*side,.34,z,.34,iron)
                axle(.90*side,.34,z,.166,steel)
            b(side*.57,2.72,.39,.33,.076,.1,lamp,.9)
        b(0,3.1,length*.5,1.79,.23,length-.86,snow,cut=.19)
        b(0,3.22,1.42,1.35,.05,.65,ice)
        for j in range(5):
            b(0,3.25,1.2+j*.1,1.15,.025,.049,steel)
    train('block5',rgb('ff393f'),8)
    train('z5e',rgb('0ababc'),11)

    # Gabled chalets, a hotel with balconies, and an art deco station block.
    for i,name in enumerate(('z5a','z5b','z5d')):
        model(name)
        paint, shadow = [(rgb('e87558'),rgb('ad4552')), (rgb('54bbc3'),teal), (rgb('f9bb60'),rgb('d57542'))][i]
        floors = (3,2,5)[i]
        h = floors*3.08+3.16
        w = 7.6
        depth = 9.7
        b(0,h/2-1.7,0,w,h+3.4,depth,paint,cut=.16)
        b(0,1.3,0,w+.16,3.45,depth+.15,shadow)
        b(0,.26,0,w+.4,.64,depth+.33,navy)
        b(0,3,0,w+.5,.31,depth+.49,trim)
        b(0,3.25,0,w+.58,.21,depth+.53,snow)
        for x in (-2.1,0,2.1):
            panel((x,1.66,-4.96),1.85,2.24,(1,0),navy,window,.92)
        for side in (-1,1):
            for j in range(4):
                panel((side*3.9,1.65,(j-1.5)*2.15),1.92,2.25,(0,side),navy,window,.96)
            # Striped shop awnings and scalloped valances.
            for j in range(12):
                color = (red if i!=0 else teal) if j%2 else trim
                b(side*4.24,2.83,(j-5.5)*.70,1,.32,.7,color)
            b(side*4.18,3.04,0,1.12,.18,8.55,snow)
            b(side*3.83,h/2,-4.85,.32,h,.3,trim)
        for floor in range(floors):
            y = floor*3.08+4.82
            # Both track-facing walls and approaching faces have recessed sills.
            for dx,dz,n in ((1,0,3), (0,1,4), (0,-1,4)):
                for j in range(n):
                    along = (j-(n-1)*.5)*2.14
                    x,z = dx*along+dz*3.81, dz*along-dx*4.86
                    def pane(offset, dy, width, height, color, top=None, gloss=.22, glow=0):
                        panel((x+dz*offset,y+dy,z-dx*offset),width,height,(dx,dz),color,top or color,gloss,glow)
                    pane(0,.03,1.72,2.04,shadow)
                    pane(.022,-.06,1.58,1.93,trim)
                    if (j+floor*3+i*2)%7 == 0:
                        pane(.05,-.06,1.36,1.73,gold,lamp,.2,.48)
                    else:
                        pane(.05,-.06,1.36,1.73,rgb('225492'),rgb('67cefb'),.96)
                    pane(.07,-.06,.07,1.76,snow)
                    pane(.073,.28,1.39,.062,trim)
                    b(x+dz*.15,y-1.02,z-dx*.15,1.86 if dx else .4,.16,.4 if dx else 1.86,snow)
            if i==1 or (i==2 and floor%2==1):
                for side in (-1,1):
                    b(side*4.03,y-1.12,0,.75,.22,8.87,shadow)
                    b(side*4.42,y-.48,0,.08,.1,8.91,navy)
                    for j in range(-5,6):
                        b(side*4.42,y-.78,j*.87,.066,.63,.06,navy)
                    b(side*4.42,y-.41,0,.11,.1,8.91,snow)
        b(0,h,0,8.17,.45,10.22,shadow)
        b(0,h+.23,0,8.26,.35,10.32,snow,cut=.14)
        if i != 2:
            cap = h+3.35
            m.face([(-3.96,h,-4.9),(3.96,h,-4.9),(0,cap,-4.9)],paint)
            for side in (-1,1):
                for rise,c in [(0,navy),(.3,snow)]:
                    m.face([(0,cap+rise,-5.4),(0,cap+rise,5.4),(4.43*side,h+rise,5.4),(4.43*side,h+rise,-5.4)],c)
                m.tube([(0,cap+.08,-5.34),(4.46*side,h+.08,-5.34)],[.225,.225],snow,7)
            m.ball((0,h+1.48,-4.94),(.62,.62,.09),trim,(12,4))
            m.ball((0,h+1.48,-5.02),(.44,.44,.08),window,(12,4),.96)
        b(2.25,h+1.7,2,.94,3.79,.94,shadow)
        b(2.25,h+3.64,2,1.2,.27,1.2,snow,cut=.1)
    model('z5c')
    for side in (-1,1):
        b(side*4.96,3.1,0,.25,7.9,.32,navy)
        b(side*4.96,.72,0,.55,1.5,.52,steel)
        b(side*4.96,1.62,0,.4,.28,.39,gold)
        m.tube([(side*4.96,5.42,0),(side*3.23,6.92,0)],[.12,.12],steel,6)
        b(side*4.06,5.96,0,.59,1.61,.5,navy,cut=.11)
        for y,c in [(5.48, rgb('20ffd4')),(5.94,steel),(6.39,red)]:
            m.ball((side*4.06,y,-.26),(.19,.19,.065),c,(8,4),.28,.87 if y<5.5 else .1)
    b(0,7,0,10.3,.32,.52,steel)
    b(0,7.22,0,10.41,.23,.61,snow,cut=.11)
    model('metro_wire')
    for side in (-1,1):
        # Wires sag between crossbeams. Their end points line up every 24 m.
        cable = [(side*2.9, 6.85-1.06*math.sin(k*math.pi/8), k*3) for k in range(9)]
        m.tube(cable,[.031]*9,navy,4,caps=False)
    model('z5f')
    b(0,.61,0,.43,1.35,.46,steel)
    b(0,1.26,0,.42,.19,.45,lamp,1)
    b(0,1.55,0,.55,.25,.54,snow,cut=.08)
    model('snow_pine')
    b(0,.94,0,.36,2.4,.36,wood)
    for tier in range(3):
        r = 1.45-tier*.32
        y = 1.32+tier*1.19
        m.tube([(0,y-.22,0),(0,y+.12,0),(0,y+2,0)], [r*.64,r,.045],teal,10)
        m.tube([(0,y+.3,0),(0,y+.5,0),(0,y+2.28,0)], [r*.98,r*.95,.055],snow,10)
    m.ball((0,.23,0),(1.45,.67,1.48),snow,(10,5))
    for name in ('jump5','duck5'):
        model(name)
        for y in (.13,.49):
            b(0,y,0,1.97,.33,.4,red)
            for x in (-.65,0,.65):
                b(x,y,-.21,.32,.3,.035,snow)
        for side in (-1,1):
            b(side*.91,.69,0,.18,.18,.21,gold,1)
            if name == 'duck5':
                b(side*.91,1.1,0,.1,1.01,.11,steel)
                b(side*.91,1.65,0,.3,.3,.2,navy)
    # Basalt shelves, fractured walls and crystals with a lighter luminous tip.
    for i,name in enumerate(('z7a','z7b')):
        model(name)
        for j in range(3):
            color = rgb(['40243d','613045','703839'][(i+j)%3])
            m.rock((0,j*4-.4,0),(3.35+.4*math.sin(j+2*i),4.25,6.33),color,
                   seed=i*23+j,gloss=-.42,seg=(9,5),rough=.26)
        for side in (-1,1):
            for j in range(6):
                k = (j+2*i)%6
                height = 1+(k%3)*.64
                x = side*(2.6+.35*math.sin(k))
                y = .7+(j//3)*3.4
                z = j*1.54-3.8
                m.crystal((x,y,z),(x+side*.87,y+height,z+.37),.42,
                          [copper,rgb('19dccc'),rgb('a569ff')][(i+j//3)%3], glow=.37)
    model('z7c')
    for side in (-1,1):
        x = side*5.12
        b(x,3,0,.66,8.4,.85,oak,cut=.09)
        for y in (.4,1.1,5.9,7.1):
            b(x,y,0,.78,.29,1.02,iron)
            b(x,y,-.55,.25,.13,.08,steel)
        m.tube([(x,4.33,0),(side*2.97,6.85,0)],[.38,.38],wood,6,flat=True)
        # Pendant oil lamp and protective cage.
        x = side*4.19
        m.tube([(x,5.05,0),(x,6.9,0)],[.04,.04],iron,5)
        m.tube([(x,4.1,0),(x,4.73,0)],[.22,.28],lamp,8,glow=1)
        m.tube([(x,4.76,0),(x,5.1,0)],[.46,.095],copper,8)
        m.tube([(x,4,0),(x,4.11,0)],[.26,.32],iron,8)
        for i in range(4):
            b(x+.23*math.sin(i*1.57),4.42,.23*math.cos(i*1.57),.034,.64,.035,iron)
    b(0,7,0,11.9,.84,.89,oak,cut=.11)
    for j in range(5):
        b(0,7.54,j*.53-.98,12.5,.26,.5,wood)
    b(0,8.21,0,13,1.22,2.77,coal,cut=.42)
    model('lift_span')
    for side in (-1,1):
        b(side*3.2,6.42,6,.14,.14,12,iron)
        cable = [(side*3.66,6.67-.8*math.sin(math.pi*j/6),j*2) for j in range(7)]
        m.tube(cable,[.055]*7,iron,5,caps=False)
    # Small copper gondolas travel along the overhead conveyor. Origin at pulley.
    model('ore_bucket')
    axle(0,0,0,.19,steel)
    for side in (-1,1):
        m.tube([(side*.08,-.08,0),(side*.64,-1.32,0)],[.041,.041],steel,6)
    m.box((0,-1.57,0),(1.46,.69,1.62),wood,taper=1.35,bevel=.08)
    b(0,-1.29,0,1.71,.14,1.92,copper)
    for x in (-.51,.51):
        b(x,-1.61,-.85,.14,.58,.17,iron)
        b(x,-1.59,-.95,.09,.09,.035,gold,.4)
    for j in range(4):
        m.rock(((j%2-.5)*.66,-1.23,(j//2-.5)*.66),(.44,.29,.39),gold if j%2 else copper,j,seg=(6,4))
    model('z7e')
    b(0,1.35,0,.42,3.4,.48,iron)
    b(0,2.86,0,.83,.57,.78,copper,cut=.13)
    b(0,2.85,-.44,.54,.3,.12,lamp,1)
    model('z7f')
    for j in range(3):
        m.crystal((.22*j,.22,.23*j),(.53*j-.25,1.45+.47*j,.29*j),.38,copper if j else gold,5,glow=.44)
    for name,loaded in [('z7d',False),('block7',True)]:
        model(name)
        h = 1.28 if loaded else .68
        b(0,.33,0,1.43,.2,1.76,iron,cut=.055)
        for side in (-1,1):
            for z in (-.59,.59):
                axle(side*.61,.27,z,.267,iron)
                axle(side*.73,.27,z,.176,steel)
                axle(side*.79,.27,z,.075,gold)
            for k in range(3):
                size = .62+k*.06
                y = .41+h*(k+.5)/3
                b(side*size,y,0,.13,h*.3,1.74,wood if k==1 else oak)
                b(0,y,side*.85,2*size,h*.3,.13,oak if k==1 else wood)
            b(side*.755,.42+h,0,.155,.126,1.96,iron)
            b(0,.42+h,side*.87,1.65,.126,.17,copper,cut=.025)
            for end in (-1,1):
                x = side*.574
                b(x,.4+h/2,end*.929,.156,h,.065,iron)
                for y in (.53,.31+h):
                    m.ball((x,y,end*.976),.058,gold,(6,4),.9)
            b(side*.72,.37,0,.18,.1,1.73,copper)
            m.ball((side*.41,.45+h*.54,-.956),(.127,.127,.044),red if loaded else lamp,(8,4),.52,.91)
        b(0,.41+h*.53,.949,.87,.24,.04,iron)
        for j in range(-2,3):
            c = .16*j
            m.face([(c-.05,.33+h*.53,.98),(c+.04,.33+h*.53,.98),
                    (c+.12,.49+h*.53,.98),(c+.03,.49+h*.53,.98)],gold,.4,.25)
        if loaded:
            for j in range(6):
                m.rock((.39*math.sin(j),1.65+.27*math.sin(j*3),.47*math.cos(j)),(.47,.59,.53),
                       gold if j%2 else coal,j,seg=(6,4))
            cart = m
            model(name)
            m.join(cart, (0, 0, -min(v[0][2] for v in cart.verts)))
    model('jump7')
    for z in (-.36,0,.36):
        m.tube([(-.97,.34,z),(.97,.34,z)],[.32,.32],oak,9)
    for x in (-.62,.62):
        b(x,.39,0,.21,.74,1.32,gold)
    model('duck7')
    b(0,.28,0,2.08,.54,.61,iron)
    for x in (-.82,-.41,0,.41,.82):
        b(x,.29,-.32,.24,.49,.08,gold,.2)
    for s in (-1,1):
        b(s*.88,1.22,0,.11,1.5,.13,steel)
        b(s*.83,.12,-.38,.24,.2,.08,red,1)

    # Twelve-metre pieces follow each branch independently. Overlap at
    # the seams hides the outside scenery on the inside of tight bends.
    model('cave5')
    b(0,7.1,0,10.8,.85,12.8,navy)
    for s in (-1,1):
        b(s*5,2.94,0,.52,7.9,12.8,steel)
        b(s*4.72,2.5,0,.18,3.5,12.7,snow)
        b(s*4.6,1.8,0,.12,.44,12.7,red)
        b(s*4.6,.72,0,.22,.17,12.7,gold,.35)
        b(s*3.8,6.42,0,.55,.32,11.4,lamp,1)
        for z in (-5.8,0):
            b(s*4.6,3,z,.48,7,.42,navy)
            b(s*4.3,2.66,z,.18,.74,.32,gold,.6)
        for z in (-3,3):
            b(s*4.57,3.19,z,.2,1.27,3.9,window)
            b(s*4.43,3.19,z,.1,.14,3.2,snow,.45)
    b(0,6.4,-5.7,10.4,.56,.5,steel)
    b(0,6.32,-6,4,.26,.14,gold,.8)

    model('cave7')
    b(0,7.45,0,11.1,1.3,12.8,coal)
    for s in (-1,1):
        b(s*5,3,0,.6,8,12.8,coal)
        for y in (1,2,3,4,5,6):
            b(s*4.78,y,0,.37,.91,12.75,oak if y%2 else rgb('622e24'))
        for y in (2.35,2.75):
            m.tube([(s*4.49,y,-6.4),(s*4.49,y,6.4)],[.12,.12],copper,8)
        for z in (-5.6,0):
            b(s*4.57,3,z,.62,7.6,.58,oak)
            b(s*4.49,4.7,z,.77,.67,.71,iron)
            b(s*4.07,4.7,z,.26,.46,.52,lamp,1)
    for z in (-5.6,0):
        b(0,6.4,z,10.6,.92,.7,oak)
        b(0,5.94,z,2.1,.21,.58,iron)
        b(0,5.77,z,1.78,.15,.4,lamp,1)
    # The timing stripe and overhead banner occupy the same z plane on every road.
    model("goal")
    ink = rgb("10152b")
    for sign in (-1, 1):
        x = sign * 4.95
        b(x, 3.35, 0, .58, 6.7, .68, ink, cut=.08)
        b(x, .42, 0, 1, .84, 1, gold, cut=.11)
        b(x, 3.28, -.37, .24, 4.8, .07, teal, .85)
        b(x, 6.34, 0, .86, 1.8, .85, gold, cut=.10)
        for y in (5.88, 6.35, 6.82):
            m.ball((x, y, -.44), .17, lamp, (8, 6), .2, 1)
    b(0, 6.38, 0, 9.4, 1.72, .52, ink, cut=.08)
    for y in (5.56, 7.19):
        b(0, y, -.24, 9.3, .12, .16, gold, .75)
    for i in range(18):
        x = (i - 8.5) * .51
        for j in range(3):
            bright = (i + j) % 2 == 0
            c = snow if bright else ink
            glow = .62 if bright else .02
            b(x, 5.88 + j * .5, -.3, .51, .50, .09, c, glow)
            b(x, .038, (j - 1) * .51, .51, .06, .51, c, glow)
    return models


def read_world(data):
    import struct
    count, = struct.unpack_from('<I',data,4)
    pos = 8
    rows = {}
    for _ in range(count):
        start = pos
        size = data[pos]
        pos += 1
        name = data[pos:pos+size].decode()
        pos += size
        _,vertices,indices = struct.unpack_from('<fII',data,pos)
        pos += 12+16*vertices+2*indices
        rows[name] = data[start:pos]
    return rows, data[pos:]

if __name__ == '__main__':
    import struct
    import tempfile
    from pathlib import Path
    from trail_world import Mesh, rgb, write
    import trail_islands

    target = Path(__file__).resolve().parents[2]/'app/src/main/assets/trail_dash/world.bin'
    original = target.read_bytes()
    rows, poses = read_world(original)
    with tempfile.TemporaryDirectory() as tmp:
        output = Path(tmp)/'rail.bin'
        islands = trail_islands.build(Mesh, rgb)
        write(output, {**build(Mesh,rgb), **islands}, [])
        updates,_ = read_world(output.read_bytes())
        # The incremental baker can also start with an older world. Keep newly
        # introduced meshes in the same order regardless of the input revision.
        added = ('snow_pine', 'metro_wire', 'lift_span', 'ore_bucket', *islands)
        assert updates.keys() - rows.keys() <= set(added)
        for name in added:
            rows.pop(name, None)
        rows.update(updates)
        for name in added:
            rows[name] = rows.pop(name)
    target.write_bytes(original[:4]+struct.pack('<I',len(rows))+b''.join(rows.values())+poses)
