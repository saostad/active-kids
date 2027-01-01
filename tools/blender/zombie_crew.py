"""Original articulated outfits for the sky bridge (8–15) and grocery store (16–23)."""
import math
from kit import blob, box, capsule, material

# Silhouette, jacket, headgear, trim
CREW = [
    ("power", "203858", "FC772B", "36EFFF"),
    ("courier", "E83540", "E83540", "FFCE44"),
    ("radio", "3467B9", "16295E", "48F3EC"),
    ("lamp", "E94F12", "FFAF12", "E3FF56"),
    ("climber", "1E96A8", "F45120", "FFD22D"),
    ("guard", "183B6B", "18234E", "FFD359"),
    ("weld", "B83739", "3B536A", "FF913A"),
    ("pilot", "008576", "07564E", "AEF34A"),
    ("checkout", "FFEDBC", "D62A49", "FFCF53"),
    ("produce", "284738", "52AF42", "F8B73E"),
    ("bread", "FDE2AE", "F4F0DD", "BE412F"),
    ("ice", "325FB5", "7BDCF4", "D0F9FF"),
    ("pizza", "66309E", "743DD7", "FFDD52"),
    ("flowers", "632B64", "E94989", "FADE39"),
    ("fish", "1E679D", "E8EDF7", "53CEF5"),
    ("freight", "D88722", "D3561B", "FECC54"),
]


def rgb(code):
    return tuple((x / 255) ** 2.2 for x in bytes.fromhex(code))


def outfits():
    for k, (style, shirt, hat, trim) in enumerate(CREW):
        yield (rgb(("92CB79", "A8D279", "86C996")[k % 3]), rgb(shirt),
               rgb(("435575", "414E68", "316178", "60503F")[k % 4]), rgb("553B38"), rgb(hat), style, rgb(trim))


def equip(style, head, chest, hips, hat, shirt, accent):
    ink = material("Webbing", rgb("19243B"))
    ivory = material("Piping", rgb("FFF1CB"))
    steel = material("Steel", rgb("637D96"), .26)
    signal = material("Signal", rgb("64EEFF"), .2, emission=(.13, .72, 1))
    red = material("Berry", rgb("E82037"))
    green = material("Leaf", rgb("60A633"))
    gold = material("Gold", rgb("FFAD35"))
    sides = (-1, 1)

    def disc(pos, size, mat, parent=head):
        return blob("Detail", pos, size, mat, parent, outline=.006)

    def panel(pos, size, mat, parent=chest, bevel=.012):
        return box("Panel", pos, size, mat, parent, bevel=bevel, outline=.004)

    def line(a, b, radius, mat, parent=chest):
        return capsule("Trim", a, b, radius, mat, parent, outline=.003)

    def cap(brim):
        disc((0, -.024, 1.834), (.324, .299, .177), hat)
        disc((0, -.245, 1.824), (.313, .176, .031), brim)
        panel((0, -.319, 1.91), (.105, .022, .069), accent, head)
        disc((0, -.033, 2.01), (.044, .044, .032), brim)

    def earmuffs():
        for s in sides:
            disc((s*.312, -.033, 1.64), (.089, .113, .125), ink)
            disc((s*.362, -.086, 1.64), (.045, .084, .089), accent)
        line((.35, -.11, 1.65), (.18, -.302, 1.517), .018, ink, head)
        disc((.149, -.303, 1.515), (.057, .028, .032), steel)

    def overalls(bib):
        for s in sides:
            line((s*.143, -.115, 1.32), (s*.131, -.178, 1.125), .035, bib)
            disc((s*.13, -.205, 1.153), (.024, .012, .024), ivory, chest)
        panel((0, -.17, 1.008), (.365, .049, .31), bib, bevel=.026)
        panel((0, -.166, .86), (.43, .066, .163), bib, hips, .024)
        panel((0, -.201, .984), (.213, .027, .094), ink)
        panel((0, -.217, 1.025), (.23, .012, .022), ivory)

    if style in ("power", "lamp", "weld"):
        # Visor with a central ridge, bolt heads and a wide protective lip.
        disc((0, -.026, 1.84), (.343, .324, .205), hat)
        disc((0, -.066, 1.827), (.389, .363, .045), hat)
        line((0, -.355, 1.857), (0, -.06, 2.033), .041, accent, head)
        for s in sides:
            line((s*.18, -.13, 1.313), (s*.113, -.175, .958), .049, accent)
            panel((s*.218, -.145, .883), (.11, .1, .15), ink, hips)
            panel((s*.218, -.199, .918), (.094, .014, .035), steel, hips)
        if style == "lamp":
            disc((0, -.363, 1.916), (.115, .052, .107), ink)
            disc((0, -.408, 1.916), (.076, .031, .073), signal)
            panel((0, -.175, 1.03), (.48, .058, .068), ivory)
        if style == "power":
            for s in sides:
                # Twin glowing coils carry the bridge's shock-wave cue.
                line((s*.342, .183, 1.1), (s*.412, .184, 1.628), .109, ink)
                for i in range(4):
                    disc((s*(.38+.008*i), .18, 1.404+i*.073), (.129, .129, .035), signal, chest)
                panel((s*.263, -.026, 1.302), (.235, .31, .158), hat, chest, .056)
            disc((0, -.181, 1.121), (.158, .052, .158), ink, chest)
            disc((0, -.243, 1.121), (.118, .03, .118), signal, chest)
            line((.04, -.288, 1.205), (-.044, -.288, 1.115), .021, ink)
            line((-.044, -.288, 1.115), (.045, -.288, 1.115), .021, ink)
            line((.045, -.288, 1.115), (-.02, -.288, 1.04), .021, ink)
        if style == "weld":
            panel((0, -.331, 1.905), (.46, .095, .211), ink, head, .042)
            panel((0, -.384, 1.91), (.36, .022, .117), steel, head)
            panel((0, -.399, 1.922), (.31, .014, .046), signal, head)
            panel((0, -.182, 1.052), (.351, .041, .24), ink)
            for i in range(3):
                panel((0, -.214, 1.0+i*.054), (.24, .018, .022), accent)
    elif style in ("courier", "radio", "pilot", "climber", "guard"):
        if style == "guard":
            panel((0, -.034, 1.905), (.65, .519, .2), hat, head, .082)
            disc((0, -.229, 1.814), (.31, .196, .037), ink)
            disc((0, -.309, 1.916), (.067, .02, .082), accent)
            line((-.17, -.155, 1.29), (.15, -.176, .929), .032, ink)
            for s in sides:
                panel((s*.178, -.12, 1.284), (.148, .113, .036), accent)
        elif style in ("courier", "pilot"):
            disc((0, -.03, 1.825), (.329, .305, .2), hat)
            for s in sides:
                disc((s*.137, -.297, 1.858), (.136, .068, .102), ink)
                disc((s*.137, -.35, 1.858), (.092, .04, .072), signal if style == "courier" else accent)
            line((-.145, -.109, 1.323), (.145, -.109, 1.323), .069, accent)
            line((.09, .01, 1.31), (.48, .165, 1.45), .052, accent)
            line((.115, .01, 1.307), (.401, .176, 1.307), .049, accent)
            for s in sides:
                line((s*.135, -.182, 1.18), (0, -.194, 1.086), .031, ivory)
            if style == "pilot":
                earmuffs()
        else:
            if style == "radio":
                cap(ink)
                earmuffs()
                line((-.35, .156, 1.32), (-.459, .117, 1.96), .016, ink)
                disc((-.459, .117, 1.96), (.034, .034, .034), signal, chest)
                panel((-.149, -.179, 1.163), (.165, .077, .221), ink)
                for i in range(3):
                    panel((-.149, -.223, 1.124+.039*i), (.112, .014, .013), signal)
            else:
                disc((0, .065, 1.667), (.392, .356, .407), hat)
                for i in range(4):
                    arc = [(math.cos(t)*.205+.065, -.187-.013*i, 1.175+.17*math.sin(t)+.033*i)
                           for t in (math.pi*k/10 for k in range(11, 21))]
                    for a,b in zip(arc, arc[1:]):
                        line(a, b, .019, accent)
        panel((0, .164, 1.14), (.55, .264, .5), ink, chest, .077)
    else:
        # Store crew carry aisle-specific silhouettes. No cart or stop badge on enemies.
        overalls(hat if style in ("checkout", "produce", "flowers", "pizza") else shirt)
        if style in ("checkout", "produce", "flowers", "pizza", "freight"):
            cap(ink if style == "freight" else hat)
        if style == "checkout":
            earmuffs()
            panel((-.045, -.204, 1.107), (.192, .027, .077), ivory)
            for i in range(5):
                panel((-.12+.027*i, -.224, 1.11), (.009+.004*(i%2), .008, .048), ink)
            # A spool of curling receipt paper on the belt.
            disc((.225, -.149, .903), (.077, .081, .078), ivory, hips)
            panel((.223, -.198, .812), (.103, .018, .178), ivory, hips)
            for i in range(3):
                panel((.223, -.21, .78+.041*i), (.07, .01, .01), steel, hips)
        elif style == "produce":
            for s in sides:
                disc((.069*s, -.074, 2.001), (.124, .14, .143), red)
            line((0, -.084, 2.078), (.04, -.085, 2.177), .018, ink, head)
            disc((.115, -.092, 2.159), (.089, .04, .035), green)
            disc((0, -.215, 1.084), (.063, .028, .055), gold, chest)
        elif style == "bread":
            panel((0, -.054, 1.905), (.635, .539, .167), hat, head, .073)
            for i in range(-2,3):
                panel((i*.086, -.329, 1.917), (.03, .025, .105), accent, head)
            for s in sides:
                line((s*.25, .14, 1.02), (s*.492, .141, 1.694), .082, gold)
                for i in range(3):
                    x = .386+i*.034
                    line(((x-.047)*s, .06, 1.377+.094*i), ((x+.044)*s, .06, 1.41+.094*i), .014, ivory)
        elif style == "ice":
            disc((0, .048, 1.68), (.385, .34, .39), hat)
            for i in range(15):
                t = math.tau*i/15
                disc((.327*math.sin(t), -.116, 1.67+.325*math.cos(t)), (.073, .071, .073), ivory)
            for i in range(3):
                t = math.pi*i/3
                a,b = .105*math.cos(t), .105*math.sin(t)
                line((-a, -.242, 1.1-b), (a, -.242, 1.1+b), .014, accent)
        elif style == "pizza":
            for i in range(3):
                panel((0, .158, 1.205+.098*i), (.897, .377, .087), ivory, chest)
                panel((0, .061, 1.214+.098*i), (.91, .211, .027), red, chest)
            disc((0, -.215, 1.075), (.094, .033, .088), gold, chest)
            for x,z in ((.03,1.096),(-.04,1.101),(0,1.051)):
                disc((x,-.247,z),(.022,.013,.022),red,chest)
        elif style == "flowers":
            for x,z in ((-.21,1.925),(.015,2.022),(.252,1.89)):
                for i in range(6):
                    t = math.tau*i/6
                    disc((x+.074*math.sin(t), -.237, z+.074*math.cos(t)), (.05,.035,.049), ivory)
                disc((x,-.274,z), (.052,.037,.052), gold)
        elif style == "fish":
            disc((0, -.013, 1.885), (.342, .317, .143), hat)
            disc((0, -.073, 1.836), (.333, .286, .039), shirt)
            disc((0, -.222, 1.11), (.12, .032, .069), accent, chest)
            disc((-.09, -.252, 1.12), (.016, .012, .016), ink, chest)
            for s in sides:
                line((.08,-.217,1.11),(.147,-.217,1.11+.041*s),.018,accent)
        elif style == "freight":
            tape = material("Tape", rgb("FFE1A9"))
            for i in range(2):
                z = 1.17 + .344*i
                panel((0, .209, z), (.947-.071*i, .423, .336), gold, chest, .018)
                for s in sides:
                    panel((s*(.395-.035*i), -.011, z), (.055,.014,.332), tape)
                panel((0, -.009, z), (.952-.071*i, .022, .053), tape)
            for s in sides:
                line((s*.174,-.14,1.298),(s*.138,-.21,.953),.047,ink)
                panel((s*.161,-.209,1.125),(.108,.042,.085),accent)
