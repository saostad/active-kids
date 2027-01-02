"""Build the eight original racers. Run with Python 3 from any directory.
The same rest skeleton drives running, boosting, sliding and kicking for every body.
"""
from pathlib import Path
import struct
import subprocess
import tempfile
from trail_world import Mesh, rgb, write, jets, JOINTS, RUN, BOOST

ASSETS = Path(__file__).resolve().parents[2] / 'app/src/main/assets/trail_dash'
# Suit, second material, trim, and map/jet accent.
CAST = {
    'orbit':  ('eff8ff', '234477', '11eece', '1bffcb'),
    'pip':    ('7de13c', '1b8351', 'ffcf28', 'a5f34b'),
    'ember':  ('df3342', '782451', 'ffbe33', 'ff5660'),
    'nori':   ('202e56', '1595c7', 'ff9e14', '60d4ff'),
    'lumi':   ('fff3ec', 'db3784', 'ffc4e9', 'ff81c7'),
    'echo':   ('8354e3', '342069', '26f0e9', 'a277ff'),
    'pebble': ('f7f0df', '242438', 'e55637', 'ffe4b2'),
    'kite':   ('ff8127', '914130', '00d7c6', 'ff9955'),
}
INK, MILK, BLACK, ROSE = map(rgb, ('152443', 'fffbec', '08152a', 'ff708e'))


def racer(name, palette):
    base, dark, trim, accent = map(rgb, palette)
    m = Mesh()
    def joint(key):
        index = JOINTS.index(key)
        m.joint = lambda _: index

    def ball(x, y, z, size, color, gloss=.33, glow=0, seg=(12, 8)):
        m.ball((x,y,z), size, color, seg, gloss, glow)

    def pipe(path, radii, color, shine=.3):
        m.tube(path, radii, color, 10, shine)

    # A racing vest, neck ring and contrasting tread. The arms and legs rotate
    # about the same pivots as the shared stride, including the opposite arm swing.
    joint('hips')
    ball(0,.86,0,(.22,.18,.17),dark)
    joint('chest')
    ball(0,1.095,0,(.25,.295,.202),base)
    ball(0,1.05,.153,(.166,.192,.062),MILK)
    ball(0,1.24,0,(.295,.082,.245),trim)
    ball(0,1.09,.223,(.075,.075,.018),dark)
    ball(0,1.09,.239,(.05,.05,.016),trim,.45,.24)
    for side, suffix in ((1,'.L'),(-1,'.R')):
        joint('thigh'+suffix)
        pipe([(.108*side,.84,0),(.115*side,.48,-.005)],[.114,.077],dark)
        joint('knee'+suffix)
        ball(.115*side,.48,0,(.09,.094,.092),trim)
        pipe([(.115*side,.48,-.005),(.12*side,.16,0)],[.08,.062],base)
        joint('ankle'+suffix)
        ball(.12*side,.192,-.008,(.123,.115,.135),dark)
        ball(.12*side,.12,.082,(.16,.119,.258),trim,.58)
        ball(.12*side,.057,.073,(.166,.05,.264),MILK)
        ball(.12*side,.022,.076,(.153,.023,.254),INK)
        ball(.12*side,.157,.166,(.154,.068,.068),dark)
        ball(.12*side,.122,-.132,(.088,.038,.041),accent,.5,.38)
        joint('shoulder'+suffix)
        pipe([(.177*side,1.175,.013),(.243*side,.956,.004)],[.094,.066],dark)
        ball(.198*side,1.132,.025,(.12,.116,.115),base)
        joint('elbow'+suffix)
        pipe([(.243*side,.956,.004),(.29*side,.777,.028)],[.071,.076],base)
        ball(.286*side,.791,.029,(.106,.056,.11),trim)
        ball(.307*side,.691,.046,(.112,.114,.101),dark)
        ball(.256*side,.712,.128,.056,trim)

    # Back silhouettes are as important as the faces in a chase camera.
    joint('chest')
    if name in ('echo','ember'):
        for s in (-1,1):
            tip = (.62*s,1.39,-.27)
            for edge in [(.61*s,1.05,-.36),(.48*s,.972,-.38),(.335*s,.91,-.32)]:
                a,b = (.12*s,1.12,-.13),(.36*s,1.26,-.41)
                m.hull([(a,b,tip),(a,tip,edge),(a,edge,b),(b,edge,tip)],dark if name=='echo' else trim)
                pipe([a,b,edge],[.035,.022,.008],base)
            pipe([(.11*s,1.13,-.12),(.39*s,1.36,-.25),tip],[.061,.049,.012],trim if name=='echo' else dark)
    elif name in ('orbit','nori'):
        m.box((0,1.055,-.188),(.36,.34,.18),dark,bevel=.05,gloss=.56)
        for s in (-1,1):
            pipe([(.152*s,.855,-.21),(.152*s,1.204,-.21)],[.067,.091],MILK)
            ball(.152*s,.865,-.213,.066,trim,.4,.45)
        m.box((0,1.08,-.285),(.185,.118,.023),INK)
        for i in range(3):
            m.box(((i-1)*.055,1.08,-.302),(.03,.083,.012),trim,glow=.5)
    elif name == 'pip':
        for s in (-1,1):
            pipe([(0,.91,-.17),(.123*s,1.07,-.3),(.27*s,1.25,-.34)],[.036,.105,.005],dark)
    else:
        for s in (-1,1):
            pipe([(0,1.22,-.18),(.12*s,1.128,-.34),(.245*s,1.02,-.58)],[.079,.072,.022],trim)
    joint('hips')
    if name == 'kite':
        path=[(0,.83,-.095),(.1,.81,-.385),(.23,.97,-.625),(.33,1.15,-.758),(.42,1.27,-.79)]
        pipe(path,[.085,.164,.179,.119,.01],lambda t,a: MILK if t>.7 else base)
    elif name == 'ember':
        pipe([(0,.83,-.12),(0,.72,-.415),(0,.84,-.73),(0,1,-.795)],[.139,.112,.064,.012],base)
        ball(0,.97,-.779,(.063,.116,.067),trim,.27,.24)
    elif name in ('lumi','pebble'):
        ball(0,.827,-.214,.135,MILK if name=='lumi' else dark)

    joint('head')
    if name == 'orbit':
        m.box((0,1.579,.035),(.81,.604,.627),base,bevel=.118,gloss=.52)
        m.box((0,1.572,.313),(.744,.452,.163),dark,bevel=.072,gloss=.4)
        m.box((0,1.565,.377),(.66,.36,.077),BLACK,bevel=.038,gloss=.78)
        for s in (-1,1):
            ball(s*.133,1.569,.416,(.054,.095,.012),trim,.75,.72)
            ball(s*.407,1.556,.003,(.071,.156,.162),dark,.6)
            ball(s*.462,1.556,.003,(.025,.103,.112),trim,.7,.2)
        pipe([(0,1.823,0),(.106,2.006,-.047)],[.036,.018],dark)
        ball(.108,2.01,-.047,.075,trim,.67,.6)
        for i in range(3):
            m.box(((i-1)*.094,1.543,-.283),(.054,.14,.023),dark)
    else:
        tall = name == 'nori'
        ball(0,1.546,.031,(.396,.386 if tall else .332,.344),base,.38,seg=(20,14))
        if name == 'nori':
            # Aviator scarf, pilot goggles and a short golden bill.
            for s in (-1,1):
                ball(.127*s,1.546,.279,(.183,.223,.108),MILK)
                ball(.151*s,1.82,.231,(.16,.108,.067),trim,.5)
                ball(.151*s,1.82,.274,(.127,.082,.057),dark,.8)
            ball(0,1.432,.383,(.144,.071,.14),trim)
            ball(0,1.772,.002,(.353,.055,.331),trim)
        elif name == 'pip':
            ball(0,1.436,.267,(.306,.129,.12),rgb('e3f899'))
            for s in (-1,1):
                ball(.195*s,1.75,.116,(.184,.182,.186),base)
                ball(.195*s,1.77,.234,(.148,.14,.104),MILK)
                for i in range(2):
                    ball(s*(.122+.084*i),1.64,-.281+i*.034,(.041,.041,.033),dark)
            pipe([(-.16,1.445,.371),(0,1.412,.385),(.16,1.445,.371)],[.007,.013,.007],dark)
        elif name == 'ember':
            for s in (-1,1):
                pipe([(.243*s,1.731,-.03),(.319*s,1.918,-.192),(.32*s,2.004,-.337)],[.125,.075,.003],trim)
                ball(.086*s,1.424,.413,(.14,.102,.144),rgb('ff9961'))
                ball(.09*s,1.469,.54,(.024,.014,.02),INK)
            for i in range(3):
                pipe([(0,1.84-i*.1,-.04-i*.118),(0,2.015-i*.114,-.154-i*.16)],[.096,.005],dark)
        elif name == 'pebble':
            for s in (-1,1):
                ball(.296*s,1.783,.017,.154,dark)
                ball(.304*s,1.796,.137,(.085,.088,.031),ROSE)
                ball(.151*s,1.541,.349,(.114,.137,.049),dark)
            ball(0,1.431,.354,(.149,.105,.085),MILK)
            ball(0,1.467,.438,(.07,.041,.031),BLACK)
        else:
            for s in (-1,1):
                tip = (.265*s,2.145,-.147) if name=='lumi' else (.434*s,2.014,-.122)
                mid = (.204*s,1.964,-.018) if name=='lumi' else (.324*s,1.867,.012)
                outer = base if name!='echo' else dark
                pipe([(.221*s,1.698,0),mid,tip],[.114,.107 if name=='lumi' else .135,.038 if name=='lumi' else .007],outer)
                pipe([(.248*s,1.759,.108),(mid[0],mid[1],mid[2]+.089),(tip[0]*.96,tip[1]-.049,tip[2]+.041)],[.042,.054,.008],ROSE)
                ball(.085*s,1.431,.345,(.136,.089,.076),MILK)
                if name == 'kite':
                    pipe([(.23*s,1.458,.178),(.385*s,1.462,.126),(.504*s,1.49,-.032)],[.122,.081,.004],MILK)
            ball(0,1.486,.425,(.056,.033,.035),ROSE if name=='lumi' else BLACK)
            if name=='echo':
                for s in (-1,1):
                    pipe([(.091*s,1.41,.407),(.093*s,1.341,.413)],[.028,.003],MILK)
        for s in (-1,1):
            x,y,z = (.195,1.772,.33) if name=='pip' else (.149,1.582,.36)
            if name in ('nori','pebble'):
                z = .392
            if name not in ('pip','nori'):
                ball(x*s,y,z,(.088,.119,.046),MILK,.47)
            ball(x*s,y,z+.032,(.061,.089,.038),INK,.63)
            ball(x*s,y+.013,z+.058,(.045,.068,.022),BLACK)
            ball(x*s-.017,y+.051,z+.08,.022,MILK,.7,.58,(8,5))
            if name in ('pip','lumi','echo'):
                ball(.245*s,1.486,.31,(.064,.029,.035),ROSE)
    # A rolling protective shell uses the pilot's colours and a core on both sides.
    shell = Mesh()
    shell.ball((0,0,0),.617,lambda t,a: dark if int(a*8)%2 else base,(32,16),.59)
    for s in (-1,1):
        shell.ball((s*.55,0,0),(.102,.355,.355),trim,(12,8),.72)
        shell.ball((s*.617,0,0),(.065,.189,.189),accent,(12,8),.51,.48)
    return {name:m, name+'_ball':shell}


# Local rotations about an already posed joint. Each child receives its parent's
# transform too, so the hand stays on the elbow and the foot follows the knee.
def stride_clip(name, original, frames):
    import math
    def rotate(parts, origin, ids, angle, a, b):
        c,s = math.cos(angle),math.sin(angle)
        joint = parts[ids[0]]
        def at(row):
            return sum(joint[row*4+i]*v for i,v in enumerate((*origin,1)))
        u,v = at(a),at(b)
        for key in ids:
            m = parts[key]
            for col in range(4):
                mid_a,mid_b = (u,v) if col==3 else (0,0)
                x,y = m[a*4+col]-mid_a,m[b*4+col]-mid_b
                m[a*4+col] = c*x-s*y+mid_a
                m[b*4+col] = s*x+c*y+mid_b
    poses = bytearray(original)
    for frame in range(frames-3):
        phase = 2*math.pi*(frame/24 if frame<24 else (frame-24)/16)
        mats = [list(struct.unpack_from('<12f',poses,(frame*len(JOINTS)+i)*48)) for i in range(len(JOINTS))]
        # Frog and hare spring from a paired leg plant instead of alternating feet.
        if name in ('pip','lumi'):
            for part in (4,5,6):
                mirrored = mats[part][:]
                for k in (1,2,3,4,8):
                    mirrored[k] *= -1
                mats[part+5] = mirrored
        for direction,index in ((1,7),(-1,12)):
            sweep = math.cos(phase)*direction
            arm = (index,index+1)
            shoulder = (.177*direction,1.175,.013)
            elbow = (.243*direction,.956,.004)
            # Arm spread and reach, in the runner's local space.
            spread,reach,bend = {
                'orbit': (.08, .42*sweep, -.46),
                'pip': (.47, -.56*math.cos(phase), .52),
                'ember': (.53+.33*math.sin(phase), -.25, .12),
                'nori': (.94, .61*sweep, .76),
                'lumi': (.19, -.47*math.sin(phase), -.29),
                'echo': (1.03+.20*math.sin(phase), .24, .72),
                'pebble': (.16, -.27*sweep, -.54),
                'kite': (.22, -.4, .54)
            }[name]
            rotate(mats,shoulder,arm,spread*direction,0,1)
            rotate(mats,shoulder,arm,reach,1,2)
            rotate(mats,elbow,(index+1,),bend,1,2)
        nod = {'orbit':.035,'pip':.18,'ember':.12,'nori':.17,'lumi':.13,'echo':.09,'pebble':.14,'kite':.18}[name]
        rotate(mats,(0,1.38,.025),(2,3),nod*math.sin(phase),0,1)
        for i,matrix in enumerate(mats):
            struct.pack_into('<12f',poses,(frame*len(JOINTS)+i)*48,*matrix)
    return bytes(poses)


def bake(target):
    from trail_rail import read_world
    rows, rig = read_world(target.read_bytes())
    bodies = {}
    for name,palette in CAST.items():
        bodies.update(racer(name,palette))
    bodies.update(jets({name:rgb(palette[3]) for name,palette in CAST.items()}))
    with tempfile.TemporaryDirectory() as tmp:
        batch = Path(tmp) / 'cast.bin'
        write(batch,bodies,[])
        updates,_ = read_world(batch.read_bytes())
        rows.update(updates)
    # Preserve the full animated cast when refreshing geometry. On a fresh
    # four-runner world generate the base cycles first, then run trail_motion.py.
    frames = rig[1]
    size = rig[0]*frames*12*4
    assert rig[0] == len(JOINTS) and len(rig) in (2+4*size, 2+(4+len(CAST))*size)
    if frames == RUN + BOOST + 3:
        rig = rig[:2+4*size] + b''.join(stride_clip(name, rig[2:2+size], frames) for name in CAST)
    else:
        assert len(rig) == 2+(4+len(CAST))*size
    target.write_bytes(b'TRW1'+struct.pack('<I',len(rows))+b''.join(rows.values())+rig)
    return frames


if __name__ == '__main__':
    frames = bake(ASSETS/'world.bin')
    with tempfile.TemporaryDirectory() as tmp:
        renderer = Path(tmp)/'portrait'
        subprocess.run(['c++','-std=c++17','-O2',Path(__file__).with_name('trail_portrait.cpp'),'-o',renderer],check=True)
        for i,name in enumerate(CAST):
            rgba = subprocess.check_output([renderer,ASSETS/'world.bin',name,str((i+4)*frames + (2 if i%2==0 else 14)),str(.39 if i%2==0 else -.39)])
            frame = Path(tmp)/'frame.png'
            subprocess.run(['ffmpeg','-v','error','-y','-f','rawvideo','-pix_fmt','rgba','-s','1024x1024',
                            '-i','pipe:0','-vf','scale=256:256:flags=lanczos',frame],input=rgba,check=True)
            subprocess.run(['cwebp','-quiet','-q','94',frame,'-o',ASSETS/('runner_'+name+'.webp')],check=True)
