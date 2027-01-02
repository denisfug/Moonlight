#!/usr/bin/env python3
"""Desenha a abertura do Moonlight a partir da arte da logo.
   python3 render_intro.py saida.mp4 [audio.wav]      vídeo inteiro
   python3 render_intro.py folha.png --sheet          quadros para conferir
   --wide                                             deitado, 1280x720, para a TV
Roteiro (tempo do vídeo-modelo, tocado 1,3x): estrela risca a lua, lua se enche,
foguete dá a volta, POW, logo cai no lugar, letras e frase."""
import sys, math, random, subprocess, pathlib
import cv2, numpy as np, skia
HERE = pathlib.Path(__file__).parent
FONT = HERE.parent.parent / 'android/app/src/main/res/font'
W, H, FPS, RATE, END = 864, 1920, 30, 1.3, 6.4
C = lambda h, a=255: skia.Color(h >> 16, h >> 8 & 255, h & 255, a)
NAVY, NIGHT2, CREAM, YEL, PERI, PINK = 0x14284B, 0x1E3866, 0xFDF0D5, 0xF9C04E, 0xA9C2F7, 0xF9AFC3

# ---------- peças da arte ----------
def load():
    im = cv2.imread(str(HERE / 'logo_claro.png')); h, w = im.shape[:2]
    m = np.zeros((h + 2, w + 2), np.uint8); t = (14,) * 3
    cv2.floodFill(im.copy(), m, (5, 5), 0, t, t, cv2.FLOODFILL_FIXED_RANGE | cv2.FLOODFILL_MASK_ONLY | 255 << 8)
    solid = (m[1:-1, 1:-1] == 0).astype(np.uint8)
    n, lab, st, cen = cv2.connectedComponentsWithStats(solid, connectivity=8)
    big = 1 + st[1:, 4].argmax()
    def sprite(mask):
        a = cv2.GaussianBlur(mask.astype(np.uint8) * 255, (3, 3), 0)
        return skia.Image.fromarray(np.ascontiguousarray(np.dstack([im[..., ::-1], a])), skia.kRGBA_8888_ColorType, skia.kUnpremul_AlphaType)
    main = sprite(lab == big)
    bits = [(sprite(lab == i), *cen[i]) for i in range(1, n) if i != big and st[i, 4] > 60]
    bits.sort(key=lambda b: math.atan2(b[2] - 600, b[1] - 600))
    # foguete: o que o contorno fecha dentro do polígono
    ink = im.astype(int).sum(2) < 230
    poly = np.array([(690, 505), (730, 420), (850, 415), (930, 405), (1040, 350), (1200, 350), (1205, 400), (1130, 520), (1040, 585), (1000, 640),
                     (860, 745), (790, 745), (812, 712), (860, 641), (871, 622), (846, 616), (822, 621), (818, 610), (792, 562), (800, 545), (803, 528), (811, 514), (797, 504), (760, 503)], np.int32)
    pm = np.zeros((h, w), np.uint8); cv2.fillPoly(pm, [poly], 1)
    free = (pm & ~ink).astype(np.uint8); edge = pm - cv2.erode(pm, np.ones((5, 5), np.uint8))
    _, fl = cv2.connectedComponents(free, connectivity=4)
    out = np.setdiff1d(np.unique(fl[(edge > 0) & (free > 0)]), [0])
    r = (pm.astype(bool) & ~np.isin(fl, out)).astype(np.uint8)
    _, rl, rs, _ = cv2.connectedComponentsWithStats(r, connectivity=8)
    return main, bits, sprite(rl == 1 + rs[1:, 4].argmax())
MAIN, BITS, ROCKET = load()
RC = (930, 545)                       # centro do foguete na arte
SAMP = skia.SamplingOptions(skia.FilterMode.kLinear, skia.MipmapMode.kLinear)

# ---------- ferramentas ----------
cl = lambda x, a=0., b=1.: max(a, min(b, x))
pr = lambda t, a, b: cl((t - a) / (b - a))
ease = lambda x: 1 - (1 - x) ** 3
inout = lambda x: x * x * (3 - 2 * x)
def spring(t, a, d=.55, bounce=9, damp=5.5):
    x = (t - a) / d
    return 0. if x <= 0 else 1 - math.exp(-damp * x) * math.cos(bounce * x)
def P(color, stroke=0, a=255):
    p = skia.Paint(AntiAlias=True, Color=C(color, int(a)))
    if stroke: p.setStyle(skia.Paint.kStroke_Style); p.setStrokeWidth(stroke); p.setStrokeCap(skia.Paint.kRound_Cap); p.setStrokeJoin(skia.Paint.kRound_Join)
    return p
def star4(c, x, y, r, col, line=None, lw=6, rot=0):
    if r < .5: return
    p = skia.Path()
    for i in range(4):
        a = math.radians(rot + 90 * i - 90); b = a + math.pi / 2; q = a + math.pi / 4
        if i == 0: p.moveTo(x + r * math.cos(a), y + r * math.sin(a))
        p.quadTo(x + .16 * r * math.cos(q), y + .16 * r * math.sin(q), x + r * math.cos(b), y + r * math.sin(b))
    p.close()
    if line is not None: c.drawPath(p, P(line, lw * 2))
    c.drawPath(p, P(col))
def spiky(cx, cy, r, n, k, rot):
    p = skia.Path()
    for i in range(n * 2):
        rr = r * (1 if i % 2 == 0 else k) * (1 + .13 * math.sin(i * 2.7)); a = rot + math.pi * i / n
        (p.lineTo if i else p.moveTo)(cx + rr * math.cos(a), cy + rr * math.sin(a))
    p.close(); return p
def spiral(cx, cy, r, turns, rot, part=1.):
    p = skia.Path(); N = 70
    for i in range(int(N * part) + 1):
        a = rot + turns * 2 * math.pi * i / N; rr = r * (i / N) ** .8
        (p.lineTo if i else p.moveTo)(cx + rr * math.cos(a), cy + rr * math.sin(a))
    return p

# ---------- lua ----------
OUT, INN = (631, 593, 416), (863, 513, 308)
def crescent(grow=0, shift=0):
    a, b = skia.Path(), skia.Path()
    a.addCircle(OUT[0], OUT[1], OUT[2] + grow); b.addCircle(INN[0] + shift, INN[1], INN[2] - grow - shift * .2)
    return skia.Op(a, b, skia.PathOp.kDifference_PathOp)
MOON, SHADE = crescent(), skia.Op(crescent(), crescent(0, -70), skia.PathOp.kDifference_PathOp)
def moonline():
    """contorno desenhado de uma vez: por fora e volta por dentro"""
    m = skia.PathMeasure(MOON, False); return m
CRATERS = [(455, 210 + 135, 34, 24, -35), (375, 445, 40, 60, 25), (440, 520, 17, 26, 20), (372, 655, 44, 60, -20), (468, 660, 18, 24, -30),
           (430, 800, 26, 20, 20), (545, 855, 62, 46, 25), (625, 800, 30, 20, 30), (712, 865, 36, 24, 10), (820, 905, 24, 16, -15), (895, 868, 30, 22, -20)]

# ---------- caminho do foguete: (tempo, x, y, escala) ----------
KEYS = [(1.62, 800, 700, .35), (1.85, 905, 760, .5), (2.1, 1075, 860, .72), (2.35, 1010, 1100, .8), (2.6, 760, 1190, .85), (2.85, 420, 1140, .9),
        (3.05, 175, 960, .92), (3.2, 215, 790, .95), (3.36, 560, 700, 1.0), (3.5, 930, 545, 1.05), (3.62, 1500, 250, 1.2)]
def along(t):
    t = cl(t, KEYS[0][0], KEYS[-1][0] - 1e-6)
    i = next(k for k in range(len(KEYS) - 1) if KEYS[k + 1][0] > t)
    k = [KEYS[max(0, i - 1)], KEYS[i], KEYS[i + 1], KEYS[min(len(KEYS) - 1, i + 2)]]
    u = (t - k[1][0]) / (k[2][0] - k[1][0])
    f = lambda j: .5 * (2 * k[1][j] + (k[2][j] - k[0][j]) * u + (2 * k[0][j] - 5 * k[1][j] + 4 * k[2][j] - k[3][j]) * u * u + (3 * k[1][j] - k[0][j] - 3 * k[2][j] + k[3][j]) * u ** 3)
    return f(1), f(2), f(3)
def rocket(c, t):
    x, y, s = along(t); x2, y2, _ = along(t + .015); x1, y1, _ = along(t - .015)
    ang = math.degrees(math.atan2(y2 - y1, x2 - x1)); sp = math.hypot(x2 - x1, y2 - y1)
    st = cl(sp / 260, 0, .22)
    c.save(); c.translate(x, y); c.rotate(ang); c.scale(s * (1 + st), s * (1 - st * .6)); c.rotate(31); c.translate(-RC[0], -RC[1])
    c.drawImage(ROCKET, 0, 0, SAMP); c.restore()
def trail(c, t):
    a, b = 2.98, t - .035
    if b <= a: return
    N = 46; L, R = [], []
    for i in range(N + 1):
        q = a + (b - a) * i / N; x, y, _ = along(q); x2, y2, _ = along(q + .01); d = math.hypot(x2 - x, y2 - y) or 1
        nx, ny = -(y2 - y) / d, (x2 - x) / d; w = 60 * (i / N) ** .7
        L.append((x + nx * w, y + ny * w)); R.append((x - nx * w, y - ny * w))
    def poly(k0, k1, f):
        p = skia.Path(); pts = []
        for i in range(k0, k1 + 1): m = ((L[i][0] + R[i][0]) / 2, (L[i][1] + R[i][1]) / 2); pts.append((m[0] + (L[i][0] - m[0]) * f, m[1] + (L[i][1] - m[1]) * f))
        for i in range(k1, k0 - 1, -1): m = ((L[i][0] + R[i][0]) / 2, (L[i][1] + R[i][1]) / 2); pts.append((m[0] + (R[i][0] - m[0]) * f, m[1] + (R[i][1] - m[1]) * f))
        p.addPoly([skia.Point(*q) for q in pts], True); return p
    full = poly(0, N, 1); c.drawPath(full, P(NAVY, 40)); c.drawPath(full, P(YEL)); c.drawPath(poly(N // 2, N, .42), P(CREAM))
rnd = random.Random(4)
PUFFS = [(q, rnd.uniform(-26, 26), rnd.uniform(-26, 26), rnd.uniform(26, 50), i) for i, q in enumerate(np.arange(1.9, 3.02, .036))]
def puffs(c, t):
    live = [(q, dx, dy, r * (ease(pr(t, q, q + .16)) * (1 - inout(pr(t, q + .3, q + .85)))), i) for q, dx, dy, r, i in PUFFS if t > q]
    for grow, col in ((14, NAVY), (0, None)):
        for q, dx, dy, r, i in live:
            if r > 1:
                x, y, s = along(q - .06); c.drawCircle(x + dx, y + dy - 30 * (t - q), (r + grow) * (.6 + s * .5), P(col if col is not None else (CREAM, PERI, CREAM)[i % 3]))

# ---------- cenário ----------
rnd = random.Random(11)
SKY = [(rnd.uniform(30, W - 30), rnd.uniform(60, H - 60), rnd.uniform(6, 26), rnd.uniform(0, 1.1), rnd.choice([CREAM, YEL, PINK, PERI])) for _ in range(46)]
SKY = [s for i, s in enumerate(SKY) if not (60 < s[0] < W - 60 and 430 < s[1] < 1190) and all(math.hypot(s[0] - o[0], s[1] - o[1]) > 75 for o in SKY[:i])]
CX, CY, S = W / 2, 800, .66
WIDE = '--wide' in sys.argv; VW, VH, VK, VY = (1280, 720, .6, 965) if WIDE else (W, H, 1, H / 2)
if WIDE:      # a tela deitada mostra mais céu dos lados
    for _ in range(60):
        x, y = rnd.uniform(-600, W + 600), rnd.uniform(390, 1540); r = rnd.uniform(8, 30)
        if not -40 < x < W + 40 and all(math.hypot(x - o[0], y - o[1]) > 110 for o in SKY): SKY.append((x, y, r, rnd.uniform(0, 1.1), rnd.choice([CREAM, YEL, PINK, PERI])))
SWIRL = [(90, 330, 120, 2.2, .4), (790, 1480, 150, 2.4, 2), (800, 240, 80, 2, 3.4), (60, 1560, 100, 2.1, 5)]
def art(c, k=1., kx=1., ky=1., dy=0): c.translate(CX, CY + dy); c.scale(S * k * kx, S * k * ky); c.translate(-627, -627)
SLAB = skia.Typeface.MakeFromFile(str(FONT / 'alfa_slab_one.ttf')); BOLD = skia.Typeface.MakeFromFile(str(FONT / 'outfit_bold.ttf'))
def night(c, t):
    c.clear(C(NAVY)); g = ease(pr(t, 0, .9))
    c.drawPath(spiky(CX, CY, 880 * g, 11, .8, t * .12), P(0x19305A)); c.drawPath(spiky(CX, CY, 600 * g, 10, .82, -t * .15), P(NIGHT2))
    for x, y, r, n, rot in SWIRL: c.drawPath(spiral(x, y, r, n, rot + t * .25, ease(pr(t, .1, 1.1))), P(0x2C4A80, 13))
    for x, y, r, a, col in SKY:
        k = spring(t, a, .5) * (1 + .22 * math.sin(t * 5 + x)); (star4(c, x, y, r * k * 1.3, col) if r > 13 else c.drawCircle(x, y, max(0, r * k * .5), P(col)))
def moon(c, t):
    full = pr(t, 1.2, 1.62); sq = .09 * math.exp(-5 * max(0, t - 1.62)) * math.sin(22 * max(0, t - 1.62)) if t > 1.62 else 0
    c.save(); art(c, 1, 1 + sq, 1 - sq); shadow = pr(t, 1.45, 1.7)
    if shadow: c.save(); c.translate(26 * shadow, 30 * shadow); c.drawPath(MOON, P(0x5D7CC4)); c.restore()
    m = skia.PathMeasure(MOON, False); seg = skia.Path(); d = m.getLength() * inout(pr(t, .28, 1.22)); m.getSegment(0, d, seg, True)
    if full:
        c.save(); y0 = 177 + 850 * inout(full); wave = skia.Path(); wave.moveTo(100, 0); wave.lineTo(1200, 0)
        for i in range(23, -1, -1): wave.lineTo(100 + 1100 * i / 23, y0 + 26 * math.sin(i * .9 + t * 16) * (1 - full))
        wave.close(); c.clipPath(wave, True); c.drawPath(MOON, P(CREAM)); c.drawPath(SHADE, P(PERI)); c.restore()
        for i, (x, y, rx, ry, a) in enumerate(CRATERS):
            k = spring(t, 1.27 + .42 * (y - 177) / 850, .4)
            if k > 0: c.save(); c.translate(x, y); c.rotate(a); c.scale(k, k); c.drawOval(skia.Rect.MakeLTRB(-rx, -ry, rx, ry), P(NAVY)); c.drawArc(skia.Rect.MakeLTRB(-rx * .62, -ry * .62, rx * .62, ry * .62), 190, 80, False, P(0x3E5C99, 6)); c.restore()
    c.drawPath(seg, P(YEL if t < 1.3 else CREAM, 20))
    if .05 < t < 1.36:
        pos = m.getPosTan(d)[0] if d > 0 else skia.Point(*[MOON.getPoint(0).x(), MOON.getPoint(0).y()])
        k = spring(t, .05, .4) * (1 - pr(t, 1.24, 1.36)); star4(c, pos.x(), pos.y(), 92 * k, CREAM, YEL, 9, t * 260)
    c.restore()
def day(c, t):
    c.clear(C(CREAM)); q = ease(pr(t, 3.62, 4.3)); x = pr(t, 6.0, 6.32)
    k = 1 + .5 * x - 1.5 * x ** 3 if x < 1 else 0         # toma impulso e some: sobra só o creme
    c.save(); c.translate(CX, CY + 130); c.scale(k, k); c.translate(-CX, -CY - 130); logo(c, t, q); c.restore()
def logo(c, t, q):
    c.drawPath(spiky(CX, CY, 760 * spring(t, 3.62, .7), 14, .74, t * .1), P(0xFBE7BF))
    for x, y, r, n, rot in SWIRL: c.drawPath(spiral(x, y, r, n, rot + t * .25, q), P(0xF3D9A4, 13))
    for i, (x, y, r, a, col) in enumerate(SKY):
        if 1200 < y < 1560 and 0 < x < W: continue
        k = spring(t, 3.75 + a * .5, .5) * (1 + .15 * math.sin(t * 5 + x))
        if r > 13: star4(c, x, y, r * k * 1.5, (YEL, PINK, PERI)[i % 3], NAVY, 5)
        else: c.drawCircle(x, y, max(0, r * k * .6), P(NAVY))
    for i, col in enumerate((PINK, PERI)):
        u = pr(t, 3.7 + .1 * i, 4.3 + .1 * i)
        if 0 < u < 1: r = 200 + 760 * ease(u); w = 60 * (1 - u); c.drawCircle(CX, CY, r, P(NAVY, w + 14 * (1 - u))); c.drawCircle(CX, CY, r, P(col, w))
    x = t - 3.62; k = 1 + .32 * math.exp(-6 * x) * math.cos(17 * x); sq = .12 * math.exp(-5 * x) * math.sin(20 * x)
    c.save(); art(c, k, 1 + sq, 1 - sq, 7 * math.sin((t - 4.2) * 3) * pr(t, 4.4, 4.9)); c.drawImage(MAIN, 0, 0, SAMP)
    for i, (im, x0, y0) in enumerate(BITS):
        s = spring(t, 3.78 + .035 * i, .5)
        if s > 0: c.save(); c.translate(x0, y0); c.scale(s, s); c.rotate(12 * math.sin(t * 4 + i)); c.translate(-x0, -y0); c.drawImage(im, 0, 0, SAMP); c.restore()
    c.restore()
    f = skia.Font(SLAB, 100); word = 'MOONLIGHT'; ws = [f.measureText(ch) + 3 for ch in word]; x0 = CX - sum(ws) / 2; y0 = 1370
    for i, ch in enumerate(word):
        a = 4.0 + .075 * i; u = t - a
        if u > 0:
            drop = -340 * math.exp(-9 * u) * abs(math.cos(11 * u)); sq = .28 * math.exp(-7 * u) * math.sin(20 * u); rot = 16 * math.exp(-6 * u) * (1 if i % 2 else -1)
            c.save(); c.translate(x0 + ws[i] / 2, y0 + drop); c.rotate(rot); c.scale(1 + sq, 1 - sq); c.translate(-ws[i] / 2, 0)
            c.drawString(ch, 8, 9, f, P(NAVY, 15)); c.drawString(ch, 0, 0, f, P(NAVY, 15)); c.drawString(ch, 0, 0, f, P((YEL, PINK, PERI)[i % 3])); c.restore()
        x0 += ws[i]
    k = spring(t, 4.8, .6)
    if k > 0:
        f = skia.Font(BOLD, 37); s = 'Seu universo de entretenimento'; w = f.measureText(s) + 84
        c.save(); c.translate(CX, 1468); c.rotate(-2); c.scale(k, 2 - k if k > 1 else 1); r = skia.Rect.MakeLTRB(-w / 2, -40, w / 2, 40)
        c.save(); c.translate(6, 8); c.drawRoundRect(r, 40, 40, P(NAVY)); c.restore(); c.drawRoundRect(r, 40, 40, P(NAVY)); c.restore()
        c.save(); c.translate(CX, 1468); c.rotate(-2); c.clipRect(skia.Rect.MakeLTRB(-w, -50, -w / 2 + w * ease(pr(t, 4.88, 5.3)), 50)); c.drawString(s, -w / 2 + 42, 13, f, P(CREAM)); c.restore()
def frame(c, t):
    if t < 3.7:
        night(c, t)
        c.save(); sh = 14 * pr(t, 3.3, 3.5); c.translate(sh * math.sin(t * 90), sh * math.cos(t * 70))
        def fly():
            c.save(); art(c); puffs(c, t); trail(c, t)
            if t > 1.62: rocket(c, t)
            c.restore()
        if t < 1.95: fly(); moon(c, t)          # sai de trás da lua
        else: moon(c, t); fly()
        c.restore()
        for i, (col, k) in enumerate(((NAVY, 1.07), (YEL, 1.), (NAVY, .81), (PINK, .75), (NAVY, .55), (CREAM, .5))):
            u = pr(t, 3.42, 3.7) ** 1.7
            if u > 0: c.drawPath(spiky(CX, CY, 3000 * u * k, 13, .66, t), P(col))
    else: day(c, t)
def main():
    out = sys.argv[1]; surf = skia.Surface(VW, VH); c = surf.getCanvas(); c.translate(VW / 2, VH / 2); c.scale(VK, VK); c.translate(-CX, -VY); n = int(END / RATE * FPS)
    grab = lambda: surf.makeImageSnapshot().toarray(colorType=skia.kRGBA_8888_ColorType)[..., :3]
    if '--sheet' in sys.argv:
        ts = [.3, .8, 1.35, 1.6, 1.8, 2.1, 2.6, 3.05, 3.3, 3.45, 3.55, 3.63, 3.72, 3.9, 4.15, 4.5, 5.8, 6.2]; im = []
        for t in ts: frame(c, t); im.append(cv2.resize(grab(), (426, 240) if WIDE else (288, 640), interpolation=cv2.INTER_AREA))
        cv2.imwrite(out, np.vstack([np.hstack(im[i:i + 6]) for i in range(0, 18, 6)])[..., ::-1]); return
    aud = [a for a in sys.argv[2:] if not a.startswith('--')]
    cmd = ['ffmpeg', '-y', '-v', 'error', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-s', f'{VW}x{VH}', '-r', str(FPS), '-i', '-']
    if aud: cmd += ['-i', aud[0], '-map', '0:v', '-map', '1:a', '-c:a', 'aac', '-b:a', '128k']
    cmd += ['-vf', 'scale=out_color_matrix=bt709:out_range=tv,format=yuv420p', '-colorspace', 'bt709', '-color_primaries', 'bt709', '-color_trc', 'bt709',
            '-c:v', 'libx264', '-profile:v', 'main', '-crf', '20', '-preset', 'slow', '-movflags', '+faststart', '-t', f'{n / FPS}', out]
    p = subprocess.Popen(cmd, stdin=subprocess.PIPE)
    for i in range(n): frame(c, i / FPS * RATE); p.stdin.write(grab().tobytes())
    p.stdin.close(); sys.exit(p.wait())
main()
