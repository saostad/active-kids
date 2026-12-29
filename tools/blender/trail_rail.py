"""Snowbound railway and copper mine models. Run with python3 to refresh just
the two districts without rerigging the existing cast in Blender."""
import math


def build(Mesh, rgb):
    snow, navy, steel, gold, red, window = map(rgb, ('edfbff','182945','5d7899','ffb61d','e34229','12507b'))
    oak,iron, coal, copper, lamp = map(rgb, ('90442c','293044','392133','ee7231','fff38d'))
    models = {}

    def model(name):
        nonlocal m
        m = models[name] = Mesh()

    m = None

    def b(x,y,z,w,h,d,c,glow=0,cut=.04):
        m.box((x,y,z),(w,h,d),c,glow=glow,bevel=cut)

    def axle(x,y,z,r,c):
        m.tube([(x-.08,y,z),(x+.08,y,z)],[r,r],c,10)

    # All passing rolling stock has its leading face at local z=0.
    def train(name,paint,length):
        model(name)
        b(0,.44,length/2,1.79,.66,length-.06,navy)
        b(0,1.76,length/2,2.04,2.63,length,paint,cut=.26)
        b(0,2.01,length/2,2.08,1.18,length-.13,window,cut=.14)
        b(0,1.37,length/2,2.06,.16,length,snow)
        b(0,3.06,length/2,1.94,.28,length-.21,snow,cut=.13)
        b(0,.47,.08,1.88,.24,.34,steel)
        b(0,2.77,.025,1.03,.17,.09,navy)
        b(0,2.77,-.03,.72,.062,.036,gold,1)
        b(0,2,.045,.067,1.25,.09,navy)
        for side in (-1,1):
            b(.64*side,.95,.03,.42,.22,.19,lamp,1)
            for j in range(int(length/2)):
                b(1.025*side,2,1+j*2,.06,1.2,.15,paint)
            for z in (1,length-1):
                axle(.83*side,.34,z,.34,iron)
                b(.75*side,3.21,z,.21,.07,.6,gold,.35)
    train('block5',red,8)
    train('z5e',rgb('089bab'),11)

    for i,name in enumerate(['z5a','z5b','z5d']):
        model(name)
        paint=rgb(['e66133','3db5b4','edb132'][i])
        floors=(4,3,6)[i]
        h=3.1*floors
        b(0,h/2-1,0,7,h+2,7.65,paint,cut=.18)
        for floor in range(floors):
            y=floor*3.1+1.6
            for side in (-1,1):
                b(side*3.51,y,0,.1,1.94,6.62,navy)
                for j in (-1,0,1):
                    b(side*3.59,y,j*2.2,.085,1.64,1.89,window if (floor+j+i)%3 else lamp,.19)
                b(side*3.71,y-.99,0,.48,.15,7.09,snow)
            b(0,y,-3.86,5.8,1.67,.21,navy)
        b(0,h,0,7.67,.53,7.98,snow,cut=.21)
        b(1,h+.55,-1,2,1.2,1.8,steel)
        b(1,h+1.2,-1,2.2,.28,2,snow)
        for side in (-1,1):
            b(side*3.92,3,0,1.08,.64,7.24,red if i else gold)
            b(side*4,3.35,0,1.18,.18,7.32,snow)
    model('z5c')
    for s in (-1,1):
        b(s*5.6,3.1,0,.34,7.8,.44,steel)
        b(s*5.6,1,0,.53,.8,.55,gold)
        b(s*4.2,6.75,0,1.15,.18,.68,lamp,1)
    b(0,7,0,11.68,.37,.55,navy)
    b(0,7.27,0,11.8,.19,.7,snow)
    model('z5f')
    b(0,.62,0,.43,1.4,.46,steel)
    b(0,1.26,0,.42,.19,.45,lamp,1)
    b(0,1.55,0,.55,.25,.54,snow)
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
    # Timbered galleries, ore veins, industrial lanterns and rail switches.
    for name,i in [('z7a',0),('z7b',1)]:
        model(name)
        for j in range(3):
            h=3.4+1.1*((j+i)%3)
            m.ball((0,j*3.7-.8,0),(3.15+.62*math.sin(j+2*i),h,4.6),rgb(['502438','793836','9d4f34'][(i+j)%3]),(7,5),.1)
        for s in (-1,1):
            for j in range(4):
                m.ball((2.84*s,1+j*1.55,1.1*math.sin(j*2)),(.76,.43,1.04),gold if j==i else copper,(5,4),.4,.24)
    model('z7c')
    for s in (-1,1):
        b(s*5.24,3.15,0,.66,8.5,.81,oak)
        for y in (1.25,5.9):
            b(s*5.24,y,0,.76,.41,.95,iron)
        b(s*4.46,4.73,0,.34,.71,.49,lamp,1)
        b(s*4.46,5.24,0,.54,.33,.6,iron)
        b(s*4.9,5.2,0,.88,.12,.23,iron)
    b(0,7,0,11.9,.86,.88,oak)
    b(0,7.9,0,12.5,1.2,2.1,coal)
    model('z7e')
    b(0,1.35,0,.52,3.4,.48,iron)
    b(0,2.86,0,1.05,.71,.8,gold)
    b(0,2.85,-.44,.65,.35,.12,lamp,1)
    model('z7f')
    for j in range(3):
        m.ball((.34*j,.12,.25*j),(.47,.64+.2*j,.44),copper if j else coal,(5,4),.35)
    for name,loaded in [('z7d',False),('block7',True)]:
        model(name)
        h=1.18 if loaded else .62
        b(0,.34,0,1.38,.19,1.7,iron)
        for side in (-1,1):
            for z in (-.55,.55):
                axle(side*.63,.24,z,.24,iron)
                axle(side*.71,.24,z,.1,gold)
            b(side*.72,.36+h/2,0,.14,h,1.81,copper if not loaded else oak)
            b(0,.36+h/2,side*.86,1.56,h,.15,oak)
            b(side*.72,.36+h,0,.21,.13,1.94,iron)
            b(0,.36+h,side*.86,1.66,.13,.2,gold)
            b(side*.53,.5+h*.5,-.95,.19,.18,.13,red if loaded else lamp,.9)
        if loaded:
            for j in range(6):
                m.ball((.39*math.sin(j),1.69+.25*math.sin(j*3),.47*math.cos(j)),(.52,.6,.53),gold if j%2 else coal,(6,4))
            # The ridden cart is centred on the player, the oncoming one on its bumper.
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
    return models


if __name__ == '__main__':
    import struct
    import tempfile
    from pathlib import Path
    from trail_world import Mesh, rgb, write

    def read(data):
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

    target = Path(__file__).resolve().parents[2]/'app/src/main/assets/trail_dash/world.bin'
    original = target.read_bytes()
    rows, poses = read(original)
    with tempfile.TemporaryDirectory() as tmp:
        output = Path(tmp)/'rail.bin'
        write(output,build(Mesh,rgb),[])
        updates,_ = read(output.read_bytes())
        assert updates.keys() <= rows.keys()
        rows.update(updates)
    target.write_bytes(original[:8]+b''.join(rows.values())+poses)
