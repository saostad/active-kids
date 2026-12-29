"""Original Sky Relay artwork. Emit 4bpp tiles and 64x32 name tables for the VDP."""
from math import sin, sqrt
from random import Random
from pathlib import Path
import sys

rng = Random(41)
# Genesis colours are written here as RGB, three bits per channel.
palettes = [
    "001 112 124 224 335 435 536 636 746 755 765 776 777 324 213 113",
    "000 102 113 224 335 446 535 645 124 135 246 356 467 657 756 776",
    "000 101 112 224 335 546 645 753 013 023 034 045 153 362 673 776",
    "000 101 112 223 334 610 730 751 775 777 134 046 167 477 603 741",
]
tiles, lookup, arrays = [], {}, {}


class Surface:
    def __init__(self, w, h):
        self.w, self.h = w, h
        self.pixels = [bytearray(w) for _ in range(h)]

    def box(self, x, y, w, h, color):
        left, right = max(0, x), min(self.w, x + w)
        if right <= left:
            return
        for row in range(max(0, y), min(self.h, y + h)):
            self.pixels[row][left:right] = bytes([color]) * (right - left)

    def oval(self, x, y, rx, ry, color):
        for j in range(-ry, ry + 1):
            dx = int(rx * sqrt(1 - (j / (ry + .25)) ** 2))
            self.box(x - dx, y + j, dx * 2 + 1, 1, color)

    def stamp(self, x, y, lines):
        for j, line in enumerate(lines):
            for i, ch in enumerate(line):
                if ch != '.':
                    self.box(x + i, y + j, 1, 1, int(ch, 16))

    def pattern(self, x, y):
        return bytes((self.pixels[y+j][x+i] << 4) | self.pixels[y+j][x+i+1]
                     for j in range(8) for i in range(0, 8, 2))

    def background(self, name, palette):
        table = []
        for y in range(0, 256, 8):
            for x in range(0, 512, 8):
                if y >= self.h or x >= self.w:
                    table.append(0)
                    continue
                cell = self.pattern(x, y)
                if cell not in lookup:
                    lookup[cell] = len(tiles)
                    tiles.append(cell)
                table.append(lookup[cell] | (palette(y) << 13))
        arrays[name] = table

    def sprite(self):
        # The VDP fetches each sprite top to bottom before moving one cell right.
        first = len(tiles)
        for x in range(0, self.w, 8):
            for y in range(0, self.h, 8):
                tiles.append(self.pattern(x, y))
        return first


def landscape():
    sky = Surface(320, 224)
    for y in range(96):
        band = (y + 4) // 11
        sky.box(0, y, 320, 1, band + 2)
        if (y + 4) % 11 in (9, 10):
            for x in range(y % 2, 320, 2):
                sky.box(x, y, 1, 1, band + 3)
    for i in range(62):
        x, y = rng.randrange(320), rng.randrange(68)
        sky.box(x, y, 1, 1, 12 if i % 4 else 8)
    sky.oval(222, 84, 45, 45, 10)
    sky.oval(222, 84, 39, 39, 11)
    sky.oval(222, 84, 35, 35, 12)
    for i in range(37):
        x, y = rng.randint(-18, 340), rng.randrange(32, 95)
        w = rng.randrange(3, 19)
        sky.oval(x, y, w, 1, 8)
        sky.box(x - w - 4, y + 1, w, 1, 10)
    sky.box(0, 96, 320, 128, 14)
    # Palette 1 begins on row 12 of the name table. Stay inside it.
    for y in range(96, 123):
        w = int(sqrt(39**2 - (y - 84)**2))
        sky.box(222 - w, y, 2*w + 1, 1, 15)
    for i in range(34):
        x = rng.randint(0, 315)
        y = rng.randrange(100, 122)
        sky.box(x, y, rng.randint(3, 22), 1, 13 if i % 3 else 6)
    for near in range(3):
        for x in range(320):
            y = max(96, int(120 + near * 18 + 14 * sin(x * .034 + near * 2.4) +
                            6 * sin(.127 * x) + 3 * sin(x * .27 + near) + rng.random() * 3))
            sky.box(x, y, 1, 224 - y, (6, 4, 2)[near])
            sky.box(x, y, 1, 2, (13, 7, 5)[near])
    for x, y, r in [(15, 159, 10), (131, 144, 5), (207, 156, 13), (162, 175, 18), (294, 159, 12)]:
        for j in range(-3, 5):
            sky.oval(x + j * r, y - rng.randint(0, r), r + 3, r, 13)
            sky.oval(x + j * r, y, r + 3, r, 6)
    # Floating rocks and a striped signal tower beyond the playable platforms.
    for cx, y, w in [(48, 64, 28), (294, 90, 20), (99, 80, 9), (250, 55, 8)]:
        for i in range(-w, w + 1):
            depth = int((w - abs(i)) * .78 + rng.random() * 3)
            sky.box(cx + i, y, 1, depth, 14 if (i // 4) % 3 else 13)
            sky.box(cx + i, y, 1, 2, 8)
        for i in range(4):
            x = cx + rng.randint(2, w - 1)
            for j in range(10):
                sky.box(x - j // 4, y - 9 + j, 1 + 2 * (j // 4), 1, 14)
    for j in range(23):
        w = 4 + j // 7
        sky.box(40 - w, 40 + j, w * 2, 1, 14)
        sky.box(41 - w, 40 + j, w * 2 - 2, 1, 11 if j // 5 % 2 == 0 else 7)
        sky.box(41 - w, 40 + j, 3, 1, 13)
    sky.box(33, 30, 14, 11, 14)
    sky.box(35, 33, 10, 6, 10)
    sky.box(40, 33, 4, 6, 12)
    for j in range(7):
        sky.box(40 - j, 25 + j, 1 + j * 2, 1, 14)
    for x, y in [(120, 55), (133, 51), (143, 57), (276, 32), (266, 28)]:
        sky.stamp(x, y, ['d...d','.d.d.','..d..'])
    sky.background('horizon', lambda y: 0 if y < 96 else 1)

    ledges = Surface(320, 224)
    for x, h in [(2, 57), (13, 37), (302, 41), (318, 73), (279, 30), (43, 21)]:
        ledges.box(x - 2, 200 - h, 4, h, 1)
        for j in range(3):
            for k in range(2 * h // 5):
                half = (k + j * 2) // 2
                y = 200 - h + j * h // 5 + k
                ledges.box(x - half, y, half * 2 + 1, 1, 9)
                ledges.box(x - half, y, half, 1, 2)
                ledges.box(x + half, y, 1, 1, 11)
    for x, y, width in pads:
        # Chipped basalt, warm rim-lit faces and hanging vines.
        for i in range(width):
            edge = min(i, width - 1 - i)
            d = 28 if y == 200 else min(34, 7 + edge // 2 + (i // 8 * 5) % 9)
            ledges.box(x + i, y, 1, d, 1)
            for j in range(5, d - 2):
                a = (i + j // 3) // 9
                b = (j - (i // 6) % 4) // 6
                color = [2,3,4,3,5,4,2,6][(a + 5 * b) % 8]
                if (i + j // 3) % 9 == 0 or j > d - 6:
                    color = 2
                elif (j - (i // 6) % 4) % 6 == 0:
                    color = 5
                ledges.box(x + i, y + j, 1, 1, color)
            ledges.box(x + i, y + 1, 1, rng.randrange(4, 8), 9)
            if rng.randrange(12) == 0:
                length = rng.randrange(6, 26)
                ledges.box(x + i, y + 3, 1, length, 11)
                for j in range(6, length, 5):
                    ledges.box(x + i - j % 2, y + j, 2, 2, 12)
            ledges.box(x + i, y, 1, 3, 13)
            ledges.box(x + i, y, 1, 1, 14)
            if rng.randrange(9) == 0:
                ledges.box(x + i, y - 2, 1, 3, 13)
            if rng.randrange(19) == 0:
                ledges.box(x + i, y - 4, 1, 5, 13)
                ledges.box(x + i - 1, y - 5, 3, 2, 15)
        if y != 200:
            for sign in (-1, 1):
                stem = x + 8 if sign < 0 else x + width - 9
                ledges.box(stem, y - 15, 2, 15, 2)
                ledges.box(stem, y - 16, 2, 2, 15)
                for j in range(6):
                    ledges.box(stem + (2 if sign > 0 else j - 7), y - 13 + j, 7 - j, 1, 6 if j > 0 else 7)
    ledges.background('terrain', lambda y: 2)


def pilot(frame):
    body = Surface(32, 32)
    crouch = frame == 7
    top = 12 if crouch else (1 if frame in (0, 3, 5) else 0)
    for i in range(13):
        y = 16 + top + int(1.6 * sin((i + frame * 3) / 3))
        body.box(i, y, 1, 4, 14)
        body.box(i, y, 1, 1, 5)
    if not crouch:
        for x, h in [((14, 4), (22, 4)), ((10, 6), (26, 6)), ((13, 6), (20, 2)),
                     ((19, 3), (13, 4)), ((24, 6), (11, 6)), ((18, 5), (15, 2)), ((9, 3), (23, 5))][frame]:
            for j in range(h):
                lx = 17 + (x - 17) * (j + 1) // h
                body.box(lx - 3, 23 + j, 6, 3, 1)
                body.box(lx - 2, 22 + j, 4, 3, 6)
            body.box(x - 3, 22 + h, 8, 4, 1)
            body.box(x + 1, 23 + h, 3, 1, 4)
        body.box(9, 17, 14, 9, 1)
        body.box(10, 17, 3, 7, 11)
        body.box(14, 18, 8, 6, 6)
        body.box(15, 21, 7, 2, 8)
        arm = 17 if frame == 6 else (21 if frame in (2, 3) else 14)
        body.oval(arm, 21 + top, 3, 4, 1)
        body.oval(arm, 19 + top, 2, 2, 7)
        body.oval(arm, 23 + top, 2, 1, 3)
    body.oval(18, 10 + top, 10, 9, 1)
    body.oval(18, 9 + top, 9, 8, 6)
    body.oval(18, 8 + top, 8, 6, 7)
    body.box(15, 2 + top, 3, 12, 8)
    body.oval(22, 10 + top, 8, 6, 1)
    body.oval(22, 10 + top, 7, 5, 10)
    body.oval(23, 9 + top, 6, 4, 11)
    body.oval(23, 8 + top, 5, 3, 12)
    body.oval(25, 7 + top, 2, 1, 9)
    body.box(18, 8 + top, 1, 3, 13)
    body.oval(11, 11 + top, 3, 3, 2)
    body.oval(11, 11 + top, 2, 2, 7)
    body.box(10, 10 + top, 2, 2, 8)
    body.box(12, 17 + top, 12, 2, 14)
    return body.sprite()


pads = [(0, 200, 320), (16, 148, 100), (204, 148, 100), (109, 96, 102)]
lookup[bytes(32)] = Surface(8, 8).sprite()
landscape()
arrays['pilots'] = [pilot(i) for i in range(8)]
gem = Surface(16, 16)
gem.stamp(0, 0, [
    '.......9........', '......989.......', '.....98889......', '....9888879.....',
    '...988987779....', '..98899777779...', '.9889997777779..', '988899997777779.',
    '.9778888777776..', '..97788877776...', '...977887776....', '....9778776.....',
    '.....97776......', '......976.......', '.......9........'])
arrays['prism'] = [gem.sprite()]
orb = Surface(24, 16)
orb.stamp(0, 0, [
    '........11111111........','.......1445555441.......','......14eeeee55541......',
    '1111114eeeeee55554111111','144441111111111111144441','..11119ee11111ee991111..',
    '....111444444444411.....','......122222222221......','......112222222211......',
    '.......111111111........','........1aaccaa1........','..........1111..........'])
arrays['drone'] = [orb.sprite()]
warning = Surface(16, 16)
warning.oval(8, 8, 7, 7, 1)
warning.oval(8, 8, 6, 6, 14)
warning.box(7, 3, 2, 7, 9)
warning.box(7, 11, 2, 2, 9)
arrays['warning'] = [warning.sprite()]
paused = Surface(24, 24)
paused.oval(12, 12, 11, 11, 1)
for x in (6, 14):
    paused.box(x, 5, 4, 14, 9)
arrays['pauseIcon'] = [paused.sprite()]
spark = Surface(8, 8)
spark.stamp(0, 0, ['...9...', '...9...', '..898..','9899989','..898..','...9...','...9...'])
arrays['spark'] = [spark.sprite()]
shadow = Surface(24, 8)
shadow.oval(12, 4, 11, 2, 2)
arrays['shade'] = [shadow.sprite()]
for i, mask in enumerate((0x3f, 6, 0x5b, 0x4f, 0x66, 0x6d, 0x7d, 7, 0x7f, 0x6f)):
    digit = Surface(8, 16)
    digit.box(0, 1, 8, 14, 1)
    for bit, (x, y, w, h) in enumerate(((2,2,4,2),(5,3,2,5),(5,8,2,5),
                                          (2,12,4,2),(1,8,2,5),(1,3,2,5),(2,7,4,2))):
        if mask & (1 << bit):
            digit.box(x, y, w, h, 9)
    arrays.setdefault('digits', []).append(digit.sprite())
arrays['palette'] = [(int(b) << 9) | (int(g) << 5) | (int(r) << 1)
                     for group in palettes for r, g, b in group.split()]
arrays['tiles'] = [int.from_bytes(tile[i:i+2], 'big') for tile in tiles for i in range(0, 32, 2)]
assert len(tiles) <= 1536, len(tiles)
assert len(arrays['palette']) == 64
with Path(sys.argv[1]).open('w') as out:
    for name, words in arrays.items():
        print('static const u16 ' + name + '[] = {', file=out)
        for start in range(0, len(words), 16):
            print('  ' + ','.join(hex(x) for x in words[start:start+16]) + ',', file=out)
        print('};', file=out)
    print('static const Platform pads[] = {', file=out)
    for x, y, width in pads:
        print('  {%d,%d,%d},' % (x, y, width), file=out)
    print('};', file=out)
print(len(tiles), 'VDP patterns')
