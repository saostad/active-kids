"""Tidal Isles assets. Regenerate through trail_rail.py or the full world baker."""
from math import sin, cos, pi


def build(Mesh, rgb):
    meshes = {}
    wood, teak, brass, navy, white, coral, aqua, light, slate = map(
        rgb, ('59342a', 'bb713b', 'f5ae32', '143454', 'fff6dc', 'ed4233', '0ac5bc', 'ffea91', '344762'))

    def model(name):
        nonlocal m
        m = meshes[name] = Mesh()

    m = None

    def beam(a, b, r, color, end=None, glow=0):
        m.tube([a,b], [r,r if end is None else end], color, 8, .32, glow)

    # The shore program reads u, v and baked occlusion from the colour channel.
    for name, tile, w, h in [('tree',0,7.9,7.6), ('grass',1,3.8,2.92),
                             ('stack',2,17,23), ('bloom',3,5.1,3.8)]:
        model('shore_'+name)
        # Atlas silhouettes have irregular margins. Leave space around the stack
        # for the driftwood from the adjacent cell, even on lower mip levels.
        u0,v0,u1,v1 = [(.003,.003,.547,.476), (.41,.003,.997,.479),
                       (.009,.476,.419,.99), (.434,.488,.997,.99)][tile]
        for facing in (1,-1):
            points = []
            for x,y in [(-.5,0),(-.5,1),(.5,1),(.5,0)]:
                uv = (u0+(u1-u0)*(x+.5),v0+(v1-v0)*(1-y),y)
                points.append(m.vert((x*w*.89,y*h,x*w*.45*facing),(0,0,-1),uv,glow=tile/3))
            m.tri(*points[:3])
            m.tri(points[2],points[3],points[0])

    # A pole hurdle and the larger floating pontoon both sit on the deck.
    for name, half in [('jump9',1.01),('tide_boom',3.56)]:
        model(name)
        beam((-half,.38,0),(half,.38,0),.36,coral)
        for sign in (-1,1):
            for k in range(1 if half<2 else 3):
                x = sign*(half-.25-k*1.09)
                beam((x-.11,.38,0),(x+.11,.38,0),.38,white)
            m.ball((sign*(half-.15),.8,0),.12,light,(8,4),.45,1)
    for name, half in [('duck9',1.06),('tide_sail',3.61)]:
        model(name)
        beam((-half,.13,0),(half,.13,0),.13,wood)
        m.joint = lambda p: 4000+round(700*min(1,p[1]/2.4))
        count = 12 if half>2 else 4
        for i in range(count):
            a, b = half*(2*i/count-1),half*(2*(i+1)/count-1)
            m.face([(a,.21,0),(a,1.5,-.32),(b,1.5,-.32),(b,.21,0)],white if i%2 else coral)
            m.face([(a,1.5,-.32),(a,2.14,0),(b,2.14,0),(b,1.5,-.32)],white if i%2 else coral)
        m.joint = None
        for sign in (-1,1):
            beam((half*sign,.13,0),(half*sign,2.28,0),.082,brass)
            m.ball((half*sign,.1,0),.14,light,(8,4),.45,1)
            if half > 2:
                beam((half*sign,-1.54,0),(half*sign,2.65,0),.095,wood)
                beam((half*sign,-1.51,0),(half*sign,-1.18,0),.18,brass)
            else:
                beam((half*sign,2.27,0),(0,3.24,0),.032,navy)
        if half < 2:
            m.ball((0,3.41,0),(.74,.44,.59),aqua,(10,6),.44)
    model('block9')
    for j in range(2):
        y = .68+j*1.31
        m.box((0,y,0),(1.94,1.27,1.7),teak,bevel=.09)
        for x in (-.78,.78):
            m.box((x,y,0),(.16,1.29,1.79),wood)
        for direction in (-1,1):
            beam((-.71,y+.51*direction,-.88),(.71,y-.51*direction,-.88),.084,brass)
    model('tide_tern')
    m.ball((0,0,0),(.17,.15,.45),white,(9,5))
    beam((0,.06,-.39),(0,.045,-.69),.094,brass,.01)
    m.joint = lambda p: 1000+round(870*min(1,abs(p[0])))
    for side in (-1,1):
        m.face([(0,0,-.14),(.64*side,.22,-.18),(1.22*side,.14,.17),(.59*side,.21,.14),(0,0,.24)],white)
    model('tide_skiff')
    m.ball((0,.41,0),(1.76,1.23,4.56),navy,(13,8))
    m.ball((0,.82,0),(1.79,.81,4.57),white,(13,7))
    m.box((0,1.33,0),(2.85,.29,6.43),teak,bevel=.12)
    beam((0,1.4,0),(0,11.45,0),.105,wood)
    for sign in (-1,1):
        for k in range(7):
            a, b = k/7, (k+1)/7
            def rig(t,u):
                return (.93*sin(t*pi)+u*(1-t)*sign,1.95+t*(9 if sign>0 else 6.7),u*sign*(1-t)*4.44)
            m.face([rig(a,.05),rig(a,1),rig(b,1),rig(b,.05)],coral if (k+sign)%4==0 else white)
    m.face([(0,11.1,0),(0,11.93,0),(.28,11.37,1.93)],coral)
    model('tide_islet')
    m.rock((0,-1,0),(17,9,14),slate,2,seg=(11,7))
    m.ball((0,5,0),(12.6,3.2,9.4),rgb('72b944'),(12,6))
    for i in range(4):
        x = i*4-6
        m.box((x,8,0),(3.4,4.1,4),white)
        m.box((x,10.33,0),(4,.69,4.5),coral if i%2 else aqua)
        m.box((x,8.9,-2.06),(1.84,1.46,.18),navy)
    model('tide_piles')
    for sign in (-1,1):
        x = 3.79*sign
        beam((x,-21,0),(x,1.47,0),.25,wood)
        for y in (.22,.97,1.12):
            beam((x,y,0),(x,y+.1,0),.26,brass)
        beam((x,1.47,0),(x,1.66,0),.27,light,glow=.89)
    model('z9f')
    beam((0,-2,0),(0,1.48,0),.19,wood)
    beam((0,1.34,0),(0,1.6,0),.21,aqua,glow=.73)
    model('tide_flags')
    for sign in (-1,1):
        beam((sign*4.36,-1,0),(sign*4.36,7.7,0),.14,wood)
    def cord(x): return (x,6.2+.067*x*x,0)
    for j in range(13):
        x = (j-6)*.66
        a, b = cord(x-.33), cord(x+.33)
        beam(a,b,.035,navy)
        m.face([a,b,(x,cord(x)[1]-.8,.12)],[coral,aqua,brass,white][j%4],glow=.24)
        m.ball(a,.12,light,(6,4),glow=1)
    model('tide_wall')
    for k in range(5):
        m.rock((.5*sin(k),-1,k*2.76-5.5),(2.5,2.6,2.85),slate,k,seg=(7,4))
    model('tide_beacon')
    m.rock((0,-7,0),(4.33,10,4.33),slate)
    for j in range(6):
        y = j*1.47
        beam((0,y,0),(0,y+1.47,0),2.66-.21*j,white if j%2 else coral,2.45-.21*j)
    beam((0,8.82,0),(0,9.21,0),2.31,navy)
    beam((0,9.21,0),(0,10.79,0),1.15,light,glow=1)
    for x in (-.91,.91):
        for z in (-.91,.91):
            beam((x,9.2,z),(x,10.9,z),.12,navy)
    beam((0,10.8,0),(0,12.11,0),1.95,coral,.13)
    model('tide_lens')
    for sign in (-1,1):
        m.box((0,0,sign*1.44),(1.1,.77,.48),brass,glow=.8)
        m.ball((0,0,sign*1.74),(.43,.42,.24),light,(8,4),glow=1)
    # An open rock tunnel leaves the sea visible between the columns.
    model('cave9')
    for sign in (-1,1):
        m.rock((sign*6.3,2,0),(1.84,7.74,4.33),slate,2,seg=(9,6))
        beam((sign*4.8,1.2,0),(sign*4.8,2.4,0),.17,aqua,glow=.87)
    m.rock((0,8.78,0),(8.07,2.77,6.5),slate,7)
    # Steam crab with articulated legs, pincer tips and luminous eyes.
    model('tide_crab')
    m.ball((0,1,0),(1.52,.84,1),coral,(16,8),.63)
    m.ball((0,.7,-.22),(1.21,.47,.83),brass,(14,6),.66)
    for sign in (-1,1):
        x = sign*.61
        beam((x,1.24,-.2),(x,1.92,-.51),.12,navy)
        m.ball((x,1.91,-.51),.34,navy,(10,6))
        m.ball((x,1.91,-.79),.161,light,(8,4),glow=1)
        for i in range(3):
            m.joint = lambda p: (2000 if i%2 else 3000)+int(920*max(0,1-p[1]))
            beam((sign*.83,.77,i*.54-.56),(sign*1.95,1.03,i*.68-.7),.13,brass)
            beam((sign*1.95,1.03,i*.68-.7),(sign*2.18,0,i*.75-.76),.17,navy,.064)
        m.joint = lambda p: 1000+int(min(1,max(0,(abs(p[0])-1)*.8))*999)
        beam((sign*1.02,1,-.25),(sign*2.29,1.64,-.79),.21,navy)
        m.ball((sign*2.44,1.83,-.88),(.62,.51,.49),coral,(11,7),.57)
        for j in (-1,1):
            beam((sign*(2.44+.31*j),2.0,-.88),(sign*(2.44+.51*j),2.81,-.96),.269,coral,.054)
        m.joint = None
    return meshes
