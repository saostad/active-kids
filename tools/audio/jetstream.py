"""Render the original Jetstream Rally score and racing samples with NumPy and ffmpeg.

Run python3 tools/audio/jetstream.py from the project root after rebuilding Trail Dash's impacts.
"""
from pathlib import Path
import subprocess

import numpy as np

raw = Path("app/src/main/res/raw")
assets = Path("app/src/main/assets/jetstream")
rng = np.random.default_rng(197)
sr = 44100
tau = 2*np.pi
sin, exp = np.sin, np.exp


def time(seconds):
    return np.arange(round(seconds*sr))/sr


def hz(midi):
    return 440*2**((midi-69)/12)


def noise(t, low, high, power=2):
    f = np.fft.rfftfreq(len(t), 1/sr)
    shape = (1-exp(-(f/low)**power))*exp(-(f/high)**power)
    a = np.fft.irfft(np.fft.rfft(rng.standard_normal(len(t)))*shape, n=len(t))
    return a/np.std(a)


def env(t, attack=.004, release=.045):
    return np.clip(np.minimum(t/attack, (t[-1]-t)/release), 0, 1)


def reverb(x, delays, gain):
    y = x.copy()
    for ms in delays:
        delay = round(ms*sr/1000)
        y[delay:] += gain*x[:-delay]
    return y


def drums():
    t = time(.43)
    phase = tau*(44*t+2.9*(1-exp(-t*36))+1.18*(1-exp(-t*390)))
    body = sin(phase)+.19*sin(2.01*phase)
    kick = np.tanh(2.8*body*exp(-t*9)) + .27*noise(t,1300,8700)*exp(-t*280)
    kick *= env(t,.0003,.041)
    t = time(.32)
    clap = np.zeros(len(t))
    for offset in (0,.009,.021,.031):
        clap += noise(t,650,8500)*exp(-np.maximum(t-offset,0)*55)*(t>=offset)
    snare = .52*sin(tau*(187*t+1.36*(1-exp(-t*85))))*exp(-t*25)
    clap = np.tanh((clap*.37+snare+noise(t,1350,6900)*.31*exp(-t*12))*1.8)*env(t,.0004)
    hat = noise(t,6700,15100,4)*exp(-t*54)*env(t,.0004)
    open_hat = noise(t,5500,13600,4)*exp(-t*15)*env(t,.001)
    return kick, clap, hat, open_hat


def hook(t, note, patch):
    # FM strike and detuned resonators through a driven midrange stage.
    p = tau*hz(note)*(t+.0007*(1-exp(-t*94))+.00022*sin(t*33)*t)
    ratios = (1.49, 2.026, 1.33, 2.49)
    a = sin(p+sin(p*ratios[patch])*exp(-t*11)*2.8)
    b = sin(p*1.502+.73*sin(3*p)) + .43*sin(2.011*p)
    chime = np.tanh((a+.58*b+.28*sin(p*.997))*2.15)
    return chime*(.83*exp(-t*9)+.17*exp(-t*2))*env(t,.002,.09)


def synth(t, root, patch):
    # Wide, slowly evolving fifths behind the short, percussive lead.
    a = np.zeros(len(t))
    for interval in (0,7,12,15+int(patch==2)):
        p = tau*hz(root+interval)*t
        for harmonic in range(1,8):
            a += sin(p*harmonic*(1+rng.uniform(-.006,.006))+rng.uniform(0,tau))/harmonic
    return np.tanh(.41*a)*env(t,.076,.25)


def track(name, bpm, key, changes, melody, patch):
    beat = 60/bpm
    bars = 32
    t = time(bars*4*beat)
    mix = np.zeros((len(t),2))
    music = np.zeros_like(mix)
    kick, clap, hat, oh = drums()
    cymbal = time(1.7)
    crash = noise(cymbal, 4100, 15800)*env(cymbal,.001)*exp(-cymbal*3)
    echo = np.zeros_like(mix)

    def put(bus, pos, wave, gain, pan=0):
        start = round(pos*beat*sr)
        data = wave[:len(bus)-start]*gain
        target = bus[start:start+len(data)]
        target[:,0] += data*(1-max(pan,0))
        target[:,1] += data*(1+min(pan,0))

    for bar in range(bars):
        pos = bar*4
        root = key+changes[(bar//2)%len(changes)]
        strip = bar in (7,15,23,31)
        lift = 14 <= bar <= 15
        if bar%8==0:
            put(mix,pos,crash,.21)
        if strip:
            sweep = time(beat*4)
            put(mix,pos,noise(sweep,1800,12000)*(sweep/sweep[-1])**2*env(sweep),.19)
        for k in range(4):
            start = pos+k
            if not (strip and k>=3) and not lift:
                put(mix,start,kick,1.01)
            if k%2==1:
                put(mix,start,clap,.65)
                put(mix,start+.032,clap,.16,-.43)
            put(mix,start+.5,oh,.184,.21)
            if bar%8 not in (0,1) or patch%2:
                for j in (0,.255,.766):
                    put(mix,start+j,hat,rng.uniform(.075,.143),rng.uniform(-.58,.58))
            if (strip and k==3) or lift:
                for j in range(4):
                    put(mix,start+j*.25,clap,.11+.07*j,.22*(-1)**j)
            if lift or (strip and k==3):
                continue
            note = root+(7 if k==3 and bar%4==1 else 0)
            bt = time(beat*1.02)
            f = hz(note)
            glide = 1+.34*exp(-bt*45)
            if k==3 and bar%4==2:
                glide += .498*np.clip((bt/beat-.55)*3,0,1)
            p = tau*f*np.cumsum(glide)/sr
            sub = np.tanh(2.38*(sin(p)+.21*sin(2*p)+.11*sin(3*p+.11*sin(7*p))))
            bass = sub+.16*sin(p*.997*2)+.09*sin(5*p)*sin(tau*bt/beat)
            put(music,start,bass*env(bt,.018,.05),.77)
        for pan in (-1,1):
            put(music,pos,synth(time(beat*4.2),root+24,patch),.14 if bar<16 else .185,pan)
        # Alternate a call and a reply. Leave a bar of air before the second drop.
        line = melody[(bar%2)]
        if bar==15:
            continue
        for index, (step, semis) in enumerate(line):
            if strip and step>=12:
                continue
            n = key+36+semis
            if bar%8>=4 and index%3==2:
                n += 12
            hit = hook(time(beat*1.5),n,patch)
            when = pos+step/4
            if bar%8!=6 or index%2==0:
                put(echo,when,hit,.31 if index%2 else .41,.12*(-1)**index)
            if bar>=16 and step%2==0:
                put(echo,when,hook(time(beat),n-12,patch),.23,.38*(-1)**index)
        if bar%4==3:
            # Formant-filtered synthetic chops for a rough, syncopated answer.
            for k, formants in enumerate(((650,1130,2720),(360,1690,2500),(550,960,2590))):
                vt = time(.29)
                fundamental = hz(root+12)
                p = tau*fundamental*(vt+.012*(1-exp(-vt*35)))
                vox = sum(sin(i*p)*sum(exp(-((fundamental*i-f)/110)**2) for f in formants) for i in range(2,35))
                put(music,pos+2+k*.52,np.tanh(vox)*env(vt,.015,.12),.21, .18*k-.2)
    for delay, gain in ((.75,.26),(1.5,.13),(2.25,.07)):
        d = round(beat*sr*delay)
        music[d:] += echo[:-d,::-1]*gain
    music += echo
    pump = .1+.9*(1-exp(-np.mod(t,beat)*11))**1.9
    mix += music*pump[:,None]
    mix = np.tanh(mix*1.19)*.89*env(t,.006,.19)[:,None]
    subprocess.run(["ffmpeg","-loglevel","error","-y","-f","f32le","-ar",str(sr),"-ac","2","-i","-",
                    "-c:a","libvorbis","-q:a","5",str(raw/f"music_{name}.ogg")],
                   input=mix.astype("<f4").tobytes(),check=True)


def effects():
    global sr
    sr = 22050
    def save(name, x, peak, fade=False):
        x = x-np.mean(x)
        if fade:
            x *= env(time(len(x)/sr), .005, .04)
        (x*(32760*peak/np.abs(x).max())).astype("<i2").tofile(assets/f"{name}.pcm")

    t = time(4)
    # All sustained tones contain an integer number of cycles for seamless looping.
    engine = .46*sin(tau*98*t+.31*sin(tau*4*t))+.26*sin(tau*196*t)
    engine += .15*sin(tau*314*t+sin(tau*1.75*t))+.11*sin(tau*347*t)
    engine += .055*sin(tau*1043*t+sin(tau*5*t))+.06*sin(tau*627*t)
    engine += noise(t,63,560)*.43+noise(t,780,2400)*.104
    save("engine",np.tanh(engine*.95),.175)
    air = noise(t,130,810)*.75+noise(t,540,4700)*.36+noise(t,4800,9700)*.082
    save("wind",air*(.9+.1*sin(tau*3*t)),.236)
    # Air buffeting beside the wall, with short swells instead of a metallic squeal.
    scrape = noise(t,180,980)*.62 + noise(t,800,2100)*.11
    for start in rng.uniform(0,3.85,78):
        local = time(.12)
        i = round(sr*start)
        scrape[i:i+len(local)] += .7*sin(tau*rng.uniform(160,440)*local)*exp(-local*42)*env(local)
    save("skim",scrape,.13)
    t = time(1.43)
    blast = noise(t,39,260)*exp(-4*t)+noise(t,300,3600)*exp(-2.7*t)*.52
    blast += .75*sin(tau*(120*t+290*t*t))*exp(-3*t)
    blast += .33*sin(tau*(510*t+460*t*t))*exp(-2.2*t)
    save("surge",reverb(blast*env(t,.04),[54,112,181],.19),.57)
    t = time(.65)
    slip = noise(t,105,960)+noise(t,1200,6700)*.32
    slip += .46*sin(tau*(480*t-305*t*t))
    save("pass",slip*env(t)*exp(-np.abs(t-.092)*9.6),.39)
    # Keep the original noise window so the seeded score and other cues stay identical.
    t = time(1.32)
    air = noise(t,110,470) + noise(t,360,1550)*.35
    for i in range(16):
        air += sin(tau*rng.uniform(145,390)*t)*exp(-rng.uniform(22,44)*t)*.09
    tap = np.fromfile("app/src/main/assets/trail_dash/sfx_crash.pcm", dtype="<i2") / 32767
    t = time(.31)
    impact = np.pad(tap, (0, len(t)-len(tap))) + .09*air[:len(t)]*exp(-t*12)*env(t,.014,.12)
    save("impact",impact,.46,fade=True)
    for name, f, duration in (("start",570,.19),("launch",1140,.56)):
        t = time(duration)
        save(name,(sin(tau*f*t)+.24*sin(tau*2*f*t))*exp(-4*t)*env(t),.22)
    for name, end in (("win",2),("loss",.55)):
        t = time(1.95)
        sweep = (sin(tau*119*(t+(end-1)*t*t/4))+.36*sin(tau*243*t)+noise(t,70,980)*.58)*exp(-1.9*t)
        save(name,reverb(sweep,[98,193,303],.31)*env(t,.033),.49)


if __name__ == "__main__":
    effects()
    track("redshift",142,29,[0,-2,3,-4],
          [[(0,12),(3,10),(5,7),(7,12),(10,15),(14,10)],[(0,7),(3,5),(6,7),(10,3),(12,7),(15,10)]],0)
    track("afterimage",144,30,[0,3,-2,-5],
          [[(0,7),(2,12),(5,7),(8,10),(11,12),(14,14)],[(0,15),(4,10),(7,14),(9,10),(12,7),(14,5)]],1)
    track("overrun",140,28,[0,0,5,3],
          [[(0,0),(3,7),(6,12),(8,15),(11,10),(13,12)],[(0,7),(2,5),(6,3),(9,7),(12,3),(15,2)]],2)
    track("terminal_arc",146,31,[0,-4,-2,-5],
          [[(0,10),(3,7),(5,10),(8,15),(10,12),(13,7)],[(0,5),(3,7),(6,3),(8,2),(11,5),(14,3)]],3)
