/* Sky Relay. A small, stand-alone Mega Drive platform course for motion practice.
   All mutable state belongs to the emulated console, including the sound envelopes. */
typedef unsigned short u16;
typedef signed short s16;
typedef unsigned char u8;
typedef unsigned long u32;
typedef struct { s16 x, y, width; } Platform;
#include "tuning.h"
#include "tiles.h"

#define REG16(addr) (*(volatile u16 *)(addr))
#define REG8(addr) (*(volatile u8 *)(addr))
#define CTRL REG16(0xC00004)
#define CMD (*(volatile u32 *)0xC00004)
#define DATA REG16(0xC00000)
#ifdef SKY_RELAY_TEST
static volatile u8 PSG;
#else
#define PSG REG8(0xC00011)
#endif
#define PAD REG8(0xA10003)
#define COUNT(a) (sizeof(a)/sizeof((a)[0]))
#define SEND(addr, a) transfer(addr, a, COUNT(a))
#define FP 256

static void transfer(u32 cmd, const u16 *begin, u16 length) {
    CMD = cmd;
    while (length--) DATA = *begin++;
}

static void init(void) {
    static const u8 regs[] = {
        0x04, 0x14, 0x30, 0x34, 0x07, 0x78, 0, 1,
        0, 0, 0xff, 0, 0x81, 0x3f, 0, 2,
        1, 0, 0, 0, 0, 0, 0, 0
    };
    (void)CTRL;
    for (u16 i = 0; i < COUNT(regs); i++) CTRL = 0x8000 | (i << 8) | regs[i];
    CMD = 0x40000000;
    for (u16 i = 0; i < 32768u; i++) DATA = 0;
    CMD = 0x40000010;
    for (u16 i = 0; i < 40; i++) DATA = 0;
    SEND(0x40000000, tiles);
    SEND(0x40000003, terrain);   /* Plane A at C000. */
    SEND(0x60000003, horizon);   /* Plane B at E000. */
    SEND(0xC0000000, palette);
    CTRL = 0x8154;
    REG8(0xA10009) = 0x40;
    PAD = 0x40;
    PSG = 0x9f;
    PSG = 0xbf;
    PSG = 0xdf;
    PSG = 0xff;
}

enum { DOWN = 2, LEFT = 4, RIGHT = 8, B = 16, EXTERNAL_MUSIC = 32, START = 128 };
static u16 buttons(void) {
    PAD = 0;
    __asm__ volatile ("nop\n\tnop\n\tnop" ::: "memory");
    u16 low = PAD;
    PAD = 0x40;
    __asm__ volatile ("nop\n\tnop\n\tnop" ::: "memory");
    return (~(((low << 2) & 0xc0) | (PAD & 0x3f))) & 255;
}

static void tone(u16 voice, u16 pitch, u16 attenuation) {
    PSG = 0x80 | (voice << 5) | (pitch & 15);
    PSG = (pitch >> 4) & 63;
    PSG = 0x90 | (voice << 5) | attenuation;
}

static u16 sprites[4 * 44], n;
static void sprite(s16 x, s16 y, u16 pattern, u16 size) {
    u16 *s = sprites + 4 * n;
    s[0] = (y + 128) & 511;
    s[1] = size | ++n;
    s[2] = 0xe000 | pattern;
    s[3] = (x + 128) & 511;
}

static const s16 sway[] = {0,1,2,2,3,3,2,1,0,-1,-2,-2,-3,-3,-2,-1};
static const s16 px[] = {38,81,160,248,278};
static const s16 py[] = {184,127,75,127,184};
static const u16 notes[] = {
    428,339,285,214,254,285,339,285,381,302,254,190,214,254,302,339,
    508,381,320,254,285,320,381,428,571,428,339,285,320,339,428,508
};
static const s16 dx[] = {4,3,0,-3,-4,-3,0,3};
static const s16 dy[] = {0,3,4,3,0,-3,-4,-3};
static u16 tick, step, lastPad, face, onFloor, grace, buffer, pause, collected, score;
static u16 burst, ring, alarm, mute, clear, melody, chase, droneClock;
static s16 droneVelocity;
static s16 vx, vy, standing, burstX, burstY, droneX;
static long xpos, ypos;

static s16 distance(s16 a, s16 b) { return a < b ? b - a : a - b; }
static s16 towards(s16 a, s16 b, s16 rate) {
    if (a < b) return a + rate > b ? b : a + rate;
    return a - rate < b ? b : a - rate;
}
static void shimmer(s16 x, s16 y) { burst = 15; burstX = x; burstY = y; }

/* The second pass requires taking off from each island and intercepting a drifting gem. */
static s16 gemX(u16 i) {
    if (!chase) return px[i];
    s16 phase = ((tick >> 1) + i * CHASE_RANGE) % (4 * CHASE_RANGE);
    return px[i] + CHASE_RANGE - distance(phase, 2 * CHASE_RANGE);
}
static s16 gemY(u16 i) {
    s16 lift = chase && i > 0 && i < 4 ? CHASE_RISE : 0;
    return py[i] - lift + sway[((tick / 5) + i * 3) & 15];
}

/* The visor projects in front of the boots. Test against the rounded helmet and the
   smaller torso separately, in the same coordinates used for the sprites. */
static u16 touchesGem(s16 x, s16 y, s16 cx, s16 cy, u16 duck) {
    s16 dx = distance(x + (face ? -3 : 3), cx);
    s16 dy = distance(y - (duck ? 10 : 22), cy);
    if (dx < HELMET_REACH && dy < HELMET_REACH &&
            dx * dx + dy * dy < HELMET_REACH * HELMET_REACH) return 1;
    return !duck && distance(x, cx) < BOOT_REACH && distance(y - 9, cy) < BOOT_REACH;
}

static void advance(u16 held, u16 pressed) {
    tick++;
    if (alarm) alarm--;
    if (clear && !--clear) {
        collected = 0;
        chase ^= 1;
    }
    if (burst) burst--;
    if (ring) ring--;
    if (mute) mute--;
    if (buffer) buffer--;
    if (grace) grace--;

    const u16 duck = (held & DOWN) && onFloor;
    s16 goal = (held & RIGHT) ? WALK_SPEED : (held & LEFT) ? -WALK_SPEED : 0;
    if (duck) goal = 0;
    if (goal) face = goal < 0 ? 0x800 : 0;
    if (alarm < RECOVER_FRAMES - STUN_FRAMES)
        vx = towards(vx, goal, goal ? RUN_ACCEL : (onFloor ? FLOOR_DRAG : AIR_DRAG));
    if (pressed & B) buffer = JUMP_BUFFER;
    if (duck && standing > 0) {
        onFloor = grace = 0;
        ypos += FP * 2;
    } else if (buffer && (onFloor || grace) && !duck) {
        vy = -LIFT_SPEED;
        onFloor = grace = buffer = 0;
        ring = 10;
        tone(1, 339, 9);
    }
    xpos += vx;
    if (xpos < 12 * FP) xpos = 12 * FP;
    if (xpos > 308 * FP) xpos = 308 * FP;
    s16 x = xpos / FP;
    long oldY = ypos;
    vy += GRAVITY;
    ypos += vy;
    onFloor = 0;
    for (u16 i = 0; i < COUNT(pads); i++) {
        const Platform *p = &pads[i];
        long height = (long)p->y * FP;
        if (oldY <= height && ypos >= height && vy > 0 &&
                x >= p->x - LAND_MARGIN && x < p->x + p->width + LAND_MARGIN) {
            if (vy > 5 * GRAVITY) shimmer(x, p->y);
            ypos = height;
            vy = 0;
            standing = i;
            onFloor = 1;
            grace = COYOTE_FRAMES;
        }
    }
    s16 y = ypos / FP;
    if (onFloor && vx) step++;
    else step = 0;

    for (u16 i = 0; i < COUNT(px); i++) {
        if ((collected & (1 << i)) || !touchesGem(x, y, gemX(i), gemY(i), duck)) continue;
        collected |= 1 << i;
        score = (u16)(score + 1) % 1000;
        shimmer(gemX(i), gemY(i));
        ring = CHIME_FRAMES;
        tone(1, notes[i] / 2, 7);
        if (collected == 31) clear = RELAY_PAUSE;
    }
    if (!--droneClock) {
        droneClock = DRONE_PERIOD;
        droneVelocity = -droneVelocity;
        droneX = droneVelocity < 0 ? 340 : -20;
    }
    if (droneX >= -25 && droneX <= 345) droneX += droneVelocity;
    const s16 droneTop = DRONE_Y + sway[(tick >> 2) & 15];
    if (!alarm && !duck && distance(x, droneX) < DRONE_HIT_X && y > droneTop + 2 && y - 31 < droneTop + 14) {
        alarm = RECOVER_FRAMES;
        vx = x < droneX ? -WALK_SPEED : WALK_SPEED;
        vy = -460;
        shimmer(x, y - 16);
        tone(1, 480, 11);
        ring = 6;
    }
    /* Active Kids holds C during vocal playback. Crystal, impact and jump cues stay on voice 1. */
    if (held & EXTERNAL_MUSIC) mute = 0;
    else if (tick % BEAT_FRAMES == 0) {
        tone(0, notes[melody++ & 31], 11);
        mute = 8;
    }
    if (!mute) PSG = 0x9f;
    else if (mute < 5) PSG = 0x90 | (15 - mute);
    if (!ring) PSG = 0xbf;
    else if (ring < 5) PSG = 0xb0 | (15 - ring);
    if (clear && (clear & 7) == 0) {
        tone(1, notes[(clear >> 3) & 7] / 2, 9);
        ring = 5;
    }
}

static void draw(u16 held) {
    s16 x = xpos / FP, y = ypos / FP;
    n = 0;
    u16 frame = !onFloor ? 6 : (held & DOWN) ? 7 : vx ? 1 + (step / 5) % 5 : 0;
    if (frame == 0 && (tick % IDLE_PERIOD) < IDLE_PERIOD / 2) frame = 3;
    if (!alarm || (alarm & 4)) sprite(x-16, y-32, pilots[frame] | face, 0xf00);
    if (onFloor) sprite(x-12, y-4, shade[0], 0x800);
    for (u16 i = 0; i < COUNT(px); i++) {
        if (collected & (1 << i)) {
            sprite(7 + i*17, 6, prism[0], 0x500);
        } else {
            s16 cx = gemX(i), cy = gemY(i);
            sprite(cx-8, cy-8, prism[0], 0x500);
            if (((tick + i*7) & 31) < 14) sprite(cx-2, cy-13, spark[0], 0);
            sprite(11 + i*17, 10, spark[0], 0);
        }
    }
    if (droneClock <= DRONE_LEAD)
        sprite(droneVelocity > 0 ? 301 : 3, DRONE_Y, warning[0], 0x500);
    if (droneX > -25 && droneX < 345)
        sprite(droneX-12, DRONE_Y + sway[(tick >> 2) & 15], drone[0], 0x900);
    if (pause) sprite(148, 4, pauseIcon[0], 0xa00);
    sprite(284, 5, digits[score/100], 0x100);
    sprite(293, 5, digits[(score/10)%10], 0x100);
    sprite(302, 5, digits[score%10], 0x100);
    for (u16 i = 0; i < 8; i++) {
        if (burst) {
            s16 d = 15 - burst;
            sprite(burstX - 4 + dx[i]*d/2, burstY - 4 + dy[i]*d/2 + d*d/16, spark[0], 0);
        }
        if (clear) sprite(18 + i*40, 194 - (s16)((u16)(tick * 3 + i*37) % 170), prism[0], 0x500);
    }
    sprites[4*n-3] &= 0xff00;
}

void game(void) {
    init();
    xpos = 160 * FP;
    ypos = 200 * FP;
    onFloor = 1;
    droneX = -30;
    droneVelocity = DRONE_STEP;
    droneClock = DRONE_PERIOD / 2;
    for (;;) {
        while (CTRL & 8) {}
        while (!(CTRL & 8)) {}
        transfer(0x70000003, sprites, 4*n);
        const u16 held = buttons(), pressed = held & ~lastPad;
        lastPad = held;
        if (pressed & START) {
            pause ^= 1;
            PSG = 0x9f;
            PSG = 0xbf;
        }
        if (!pause) advance(held, pressed);
        if (!pause || (pressed & START)) draw(held);
    }
}
