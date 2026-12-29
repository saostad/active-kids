"""Render Trail Dash's act themes with the project's Jetstream instruments.
From the repository root: uv run --with numpy --with soundfile tools/audio/trail_score.py
All notes are synthesized here. No audio from the design references is used.
"""
from functools import lru_cache
from pathlib import Path
import numpy as np
import soundfile as sf
import jetstream as studio
from jetstream import time, hz, sr, tau, env, drums

# Each world has a home key, a scale, two featured instruments and three motifs.
# Motifs are scale steps over different bass and percussion arrangements per act.
MAJOR = (0, 2, 4, 5, 7, 9, 11)
DORIAN = (0, 2, 3, 5, 7, 9, 10)
LYDIAN = (0, 2, 4, 6, 7, 9, 11)
SCORE = (
    (36, MAJOR, 'pan', 'brass', (
        ('Sunlit Steps', 126, '02456542'), ('Splash Patrol', 135, '45217024'), ('Breaker Run', 148, '47765421'))),
    (38, LYDIAN, 'flute', 'bell', (
        ('Sky Gardens', 120, '24674312'), ('Wind Chimes', 132, '74023654'), ('Vault of Air', 144, '47342063'))),
    (33, DORIAN, 'wood', 'reed', (
        ('Firefly Relay', 128, '02425104'), ('Orchid Canopy', 137, '75421023'), ('Wild Roots', 150, '02045461'))),
    (40, MAJOR, 'bell', 'keys', (
        ('Crystal Ridge', 122, '74256754'), ('Northern Lights', 134, '21462547'), ('Icefall', 147, '02471452'))),
    (35, DORIAN, 'keys', 'brass', (
        ('First Train', 132, '04162542'), ('Roof Runner', 143, '27452145'), ('Last Express', 156, '44243201'))),
    (38, MAJOR, 'pluck', 'flute', (
        ('Paper Boats', 119, '24575412'), ('Ember Parade', 131, '75241245'), ('Harbor Lights', 146, '42451754'))),
    (33, DORIAN, 'reed', 'wood', (
        ('Copper Switch', 130, '02465421'), ('Deep Dynamo', 142, '44627410'), ('Furnace Heart', 154, '72023410'))),
    (36, LYDIAN, 'pulse', 'bell', (
        ('Ion Trail', 133, '36742310'), ('Night Signal', 142, '04736742'), ('Solar Flare', 155, '04742764'))),
    (31, DORIAN, 'brass', 'pulse', (
        ('Canyon Spark', 141, '72451024'), ('Cloud Chaser', 147, '02145724'), ('Reentry', 158, '47642014'))),
    (38, MAJOR, 'guitar', 'pan', (
        ('Salt Spray', 124, '24107542'), ('Race the Tide', 138, '56524201'), ('Beacon Rush', 152, '47721424'))),
    (35, LYDIAN, 'guitar', 'flute', (
        ('Skyline Relay', 132, '02357431'), ('Altitude', 144, '40753642'), ('Above the World', 153, '37315047'))),
)

@lru_cache(maxsize=256)
def note(instrument, midi, ms):
    t = time(ms/1000)
    p = hz(midi)*tau*t
    attack = .009
    if instrument in ('pan','wood','bell','keys'):
        ratio, decay, edge = {'pan':(2.008,5,1.18), 'wood':(3.94,9,.63),
                              'bell':(2.72,3.6,.78), 'keys':(1.002,4,.87)}[instrument]
        wave = np.sin(p + edge*np.sin(ratio*p)*np.exp(-t*11))
        wave += .26*np.sin(2.004*p)*np.exp(-t*17) + .17*np.sin(p*.997)
        wave *= np.exp(-t*decay)
        attack = .002
    elif instrument in ('pluck','guitar'):
        wave = sum(np.sin(k*p*(1+.00012*k))*np.exp(-(k*2+3)*t)/k for k in range(1,9))
        wave += .31*np.sin(.995*p)*np.exp(-5*t)
        if instrument == 'guitar':
            wave = .78*np.tanh(wave*2.4)
        attack = .003
    elif instrument == 'flute':
        phase = p + .075*np.sin(tau*5.4*t)
        wave = (.75*np.sin(phase)+.21*np.sin(2*phase)+.067*np.sin(3*phase))*np.exp(-1.8*t)
        attack = .028
    elif instrument in ('reed','pulse','brass'):
        phase = p + .35*np.sin(37*t)*t - 1.55*np.exp(-40*t)
        harmonics = {'brass':(1,2,3,4,5),'reed':(1,3,5,7),'pulse':(1,2,4,7)}[instrument]
        wave = sum((np.sin(phase*k)+.46*np.sin(phase*k*1.004))*np.exp(-t*k*1.4)/k for k in harmonics)
        wave = np.tanh(wave)
        attack = .018 if instrument == 'brass' else .008
    else:
        assert instrument == 'bass'
        wave = np.tanh(1.6*np.sin(p-1.05*np.exp(-68*t))+.33*np.sin(2*p)+.16*np.sin(3*p))*np.exp(-1.95*t)
    return (wave*env(t,attack,min(.068,t[-1]/3))).astype('float32')


def render(world, act):
    key, scale, lead, reply, tracks = SCORE[world]
    title, bpm, motif = tracks[act]
    rng = np.random.default_rng(world*3+act)
    beat = 60/bpm
    bars = 32
    samples = round(beat*4*bars*sr)
    rhythm = np.zeros((samples,2),dtype='float32')
    tune = np.zeros_like(rhythm)
    kick, snare, hat, brush = drums()
    # Distinct grooves: beach syncopation, bells over half-time, jungle toms,
    # skating waltz accents, a rail rhythm, wood blocks and a galloping mine cart.
    kicks = ((0,6,10), (0,10), (0,3,8,11), (0,7,12), (0,4,7,10,12),
             (0,6,8), (0,3,8,10,14), (0,4,8,12), (0,3,6,10,12), (0,6,11,14), (0,3,8,14))[world]
    backbeat = ((4,12), (8,), (4,10,12), (6,14), (4,12),
                (4,11), (4,12), (4,12), (4,12), (3,12), (4,10,12))[world]
    def pitched(wave, ratio):
        return np.interp(np.arange(0,len(wave),ratio),np.arange(len(wave)),wave)
    snare = pitched(snare, (.98,1.27,.74,1.16,.92,1.36,.71,1.12,.83,1.05,1.08)[world])
    kick = pitched(kick, (.98,.86,1.13,1.1,1.06,.91,.78,1.04,.96,1.12,.94)[world])
    if world in (1,3,5):
        snare *= .38
    if world in (0,2,6,9):
        snare *= .61
    def add(bus, at, wave, gain, pan=0):
        left = round(at*beat*sr) % samples
        data = wave[:,None]*np.array([gain*(1-pan),gain*(1+pan)],dtype='float32')
        count = min(len(wave), samples-left)
        bus[left:left+count] += data[:count]
        if count < len(wave):
            bus[:len(wave)-count] += data[count:]

    def play(voice, step, octave, at, duration, level, pan=0):
        midi = key + 12*(octave+step//7) + scale[step%7]
        add(tune, at, note(voice,midi,round(beat*duration*1000)),level,pan)

    roots = ((0,4,5,3,0,2,3,4),(3,4,2,5,1,3,4,0),(5,3,0,4,5,1,3,4))[act]
    beats = ((0,3,6,10,12),(0,2,5,7,11,14),(0,2,4,7,10,12,14))[act]
    for bar in range(bars):
        # Carry the same tune across the tour as each district hands it to the next instrument.
        if world == 10:
            stops = (0, 5, 6, 4, 3, 2, 9, 1, 7, 8)
            district = stops[(bar * len(stops) // bars + 3*act) % len(stops)]
            lead, reply = SCORE[district][2:4]
        start = 4*bar
        root = roots[bar%8]
        if 16 <= bar < 24:
            root = roots[(bar+3)%8]
        if root > 4: root -= 7
        drop = bar in (7,15,23,31)
        interlude = 16 <= bar < 20
        for k in kicks:
            if not interlude or k == 0:
                add(rhythm,start+k/4,kick,.48 if interlude else .69)
        for k in backbeat:
            add(rhythm,start+k/4,snare,.33 if not drop else .24)
        if act == 2 and not drop:
            add(rhythm,start+3.75,kick,.34)
        if world in (0,2,5,6,9):
            for i,k in enumerate(((0,3,6,11,14) if world%2==0 else (2,5,10,13))):
                play('wood',root+2*(i%3),1 if world==6 else 2,start+k/4,.5,.23,.3*(-1)**i)
        for j in range(4):
            t = start+j
            if world not in (1,3) or j%2==0:
                add(rhythm,t+(.67 if world in (0,5,9) else .5),brush if j==3 and bar%2 else hat,.093,.31)
            if not interlude and world in (2,4,6,7,8):
                add(rhythm,t+.76,hat,.062,-.48)
            if world in (3,4,7,8):
                play('bell' if world==3 else 'pulse',root+(0,4,2,6)[j],2,t+.5,.54,.12,.4*(-1)**j)
            if drop and j==3:
                for i in range(4):
                    add(rhythm,t+i/4,snare,.12+i*.06,i*.18-.26)
            else:
                play('bass',root+(4 if j==3 and bar%2 else 0),0,t+(.25 if j%2 and world in (0,2,5,9) else 0),.81,.45)
                if not interlude and j%2==act%2:
                    play('bass',root,1,t+.75,.24,.25)
            if j%2==0:
                for i in (0,2,4):
                    play('keys' if world!=6 else 'pluck',root+i,1,t+.49,1.45,.175,(i-2)*.17)
            if world in (0,2,5,9):
                play('wood',root+(j%3)*2,1,t+.28,.48,.145,-.44)
        for i,k in enumerate(beats):
            if drop and k>=10: continue
            if interlude and i%2: continue
            step = int(motif[(i + 3*(bar%2) + (2 if bar%8>=4 else 0))%len(motif)])
            if bar%2: step = (step+root)%7
            if drop and i==0: step = 7
            at = start+k/4
            voice = reply if bar%4==3 or interlude else lead
            play(voice,step,3,at,1.16 if i%3==0 else .73,.34 if i%2 else .39,.11*(-1)**i)
            if (bar>=8 and i%2==0) or act==2:
                play(reply,step,2,at+.025,.77,.17,-.26)
            if bar>=24 and i%3==0:
                play(lead,step+2,3,at,.65,.122,.45)
    mix = rhythm+tune
    for delay, gain in ((.375,.147),(.75,.083),(1.5,.034)):
        mix += np.roll(tune[:,::-1],round(beat*delay*sr),axis=0)*gain
    mix = np.tanh(mix*.94)
    mix *= min(.90/np.max(abs(mix)),.153/np.sqrt(np.mean(mix**2)))
    dest=Path('app/src/main/res/raw')/f'music_dash_{world+1:02d}_{act+1}.ogg'
    with sf.SoundFile(dest,'w',samplerate=sr,channels=2,subtype='VORBIS',compression_level=.69) as song:
        for start in range(0,len(mix),8192):
            song.write(mix[start:start+8192])
    assert sf.info(dest).frames == len(mix)
    print(dest,title,bpm,len(mix),flush=True)

if __name__ == '__main__':
    for world in range(len(SCORE)):
        for act in range(3):
            render(world,act)
