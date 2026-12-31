/* Run the cartridge's actual simulation on the host. VDP and input ports are never touched. */
#define SKY_RELAY_TEST
#include "game.c"
#include <assert.h>
#include <stdio.h>

static void stand(s16 x, s16 platform) {
    xpos = FP * x;
    ypos = FP * pads[platform].y;
    onFloor = 1;
    standing = platform;
    vx = vy = face = alarm = buffer = grace = 0;
    droneClock = DRONE_PERIOD / 2;
    droneX = -30;
    droneVelocity = DRONE_STEP;
}

static void frames(int count, u16 held) {
    for (int i = 0; i < count; i++) {
        advance(held, 0);
        draw(held);
        assert(n <= COUNT(sprites) / 4);
    }
}

int main(void) {
    stand(160, 0);
    frames(3600, 0);
    assert(melody != 0);
    u16 phrase = melody;
    frames(BEAT_FRAMES, EXTERNAL_MUSIC);
    assert(!mute && melody == phrase);
    advance(EXTERNAL_MUSIC | B, B);
    assert(ring && !mute);
    frames(45, 0);
    assert(melody != phrase);
    assert(score == 0 && collected == 0);
    assert(touchesGem(263, 200, 278, 184, 1));
    assert(!touchesGem(252, 200, 278, 184, 1));
    face = 0x800;
    assert(touchesGem(53, 200, 38, 184, 1));

    stand(65, 0);
    advance(B, B);
    frames(45, B);
    assert(onFloor && standing == 1);
    frames(35, B);
    assert(onFloor && standing == 1);
    frames(25, DOWN);
    assert(onFloor && standing == 0);

    stand(120, 1);
    frames(6, RIGHT);
    assert(!onFloor && grace);
    advance(B, B);
    assert(vy < 0 && !grace);
    frames(40, RIGHT);
    assert(onFloor && standing == 3);

    stand(160, 0);
    onFloor = 0;
    ypos -= 3 * FP;
    vy = FP;
    advance(B, B);
    frames(3, 0);
    assert(!onFloor && vy < 0 && !buffer);

    stand(160, 0);
    droneX = 164;
    frames(1, DOWN);
    assert(!alarm);
    frames(1, 0);
    assert(alarm == RECOVER_FRAMES);
    frames(5, 0);
    assert(alarm == RECOVER_FRAMES - 5);

    /* Every gem is reachable from its own ledge, including the moving ones. */
    for (int pass = 0; pass < 2; pass++) {
        const u16 levels[] = {0, 1, 3, 2, 0};
        assert(chase == pass);
        for (int i = 0; i < 5; i++) {
            stand(gemX(i), levels[i]);
            if (pass && levels[i]) advance(B, B);
            for (int f = 0; f < 50 && !(collected & (1 << i)); f++) frames(1, 0);
            assert(collected & (1 << i));
        }
        assert(clear && score == 5 * (pass + 1));
        frames(RELAY_PAUSE, 0);
    }
    puts("Sky Relay passed two courses, idle, visor, jump, drop, recovery and drone checks");
}
