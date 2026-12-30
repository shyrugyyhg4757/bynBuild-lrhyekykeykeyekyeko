#!/usr/bin/env python3
"""يولّد كل خامات اللعبة (512x512) في app/src/main/assets/tex"""
import os, math, random
import numpy as np
from PIL import Image, ImageDraw, ImageFont, ImageFilter

S = 512
OUT = os.path.join(os.path.dirname(__file__), '..', 'app/src/main/assets/tex')
os.makedirs(OUT, exist_ok=True)
FONT = '/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'
rng = np.random.default_rng(7)
random.seed(7)


def noise(cells, seed=None):
    """ضجيج متكرر بلا درزات"""
    r = np.random.default_rng(seed) if seed is not None else rng
    g = r.random((cells, cells))
    t = np.arange(S) * cells / S
    i = t.astype(int)
    f = t - i
    f = f * f * (3 - 2 * f)
    i1 = (i + 1) % cells
    i %= cells
    top = g[np.ix_(i, i)] * (1 - f) + g[np.ix_(i, i1)] * f
    bot = g[np.ix_(i1, i)] * (1 - f) + g[np.ix_(i1, i1)] * f
    return top * (1 - f[:, None]) + bot * f[:, None]


def fbm(base=4, octaves=5):
    s, a, tot = 0, 1.0, 0
    for k in range(octaves):
        s = s + noise(base << k) * a
        tot += a
        a *= 0.55
    return s / tot


def flat(r, g, b):
    return np.ones((S, S, 3)) * np.array([r, g, b], float)


def shade(img, amt, base=4, octaves=6):
    return img * (1 + (fbm(base, octaves) - 0.5)[..., None] * amt)


def speck(img, amt):
    return img + ((noise(256) - 0.5) * amt)[..., None]


def save(name, img, alpha=None, q=88):
    a = np.clip(img, 0, 255).astype(np.uint8)
    if alpha is None:
        Image.fromarray(a).save(f'{OUT}/{name}.jpg', quality=q)
    else:
        al = np.clip(alpha, 0, 255).astype(np.uint8)
        Image.fromarray(np.dstack([a, al])).save(f'{OUT}/{name}.png', optimize=True)


def blocks(color, rows, cols, mortar=(150, 135, 110), gap=4, jitter=0.16, bevel=True, stagger=True, rough=0.22):
    img = flat(*mortar)
    hh = S / rows
    for r in range(rows):
        y0, y1 = int(r * hh), int((r + 1) * hh)
        w = S / cols
        off = (w / 2 if (r % 2 and stagger) else 0) + (random.random() * w * 0.2 if stagger else 0)
        for c in range(cols):
            x0 = int(c * w + off)
            x1 = int((c + 1) * w + off)
            k = 1 + (random.random() - 0.5) * jitter * 2
            col = np.array(color, float) * k
            xs = np.arange(x0 + gap // 2, x1 - gap // 2) % S
            ys = np.arange(y0 + gap // 2, y1 - gap // 2)
            if len(xs) == 0 or len(ys) == 0:
                continue
            img[np.ix_(ys, xs)] = col
            if bevel:
                img[np.ix_(ys[:5], xs)] = col * 1.13
                img[np.ix_(ys[-6:], xs)] = col * 0.8
                img[np.ix_(ys, xs[:4])] = col * 1.07
                img[np.ix_(ys, xs[-4:])] = col * 0.86
    img = shade(img, rough * 2, 6)
    return speck(img, 26)


def build_walls():
    save('00', speck(shade(flat(228, 228, 228), 0.08), 10))
    st = blocks((205, 183, 146), 8, 5, gap=5)
    st *= 1 - (np.clip(fbm(3) - 0.55, 0, 1) * 0.5)[..., None]
    save('01', st)
    save('02', blocks((226, 218, 200), 6, 3, (180, 172, 158), 3, 0.06, True, True, 0.08))
    ab = blocks((214, 196, 160), 8, 4, gap=4, jitter=0.08, rough=0.1)
    hh = S // 8
    for r in range(8):
        if r % 2:
            ab[r * hh:(r + 1) * hh] *= np.array([0.36, 0.33, 0.33])
    save('03', ab)
    pl = speck(shade(flat(222, 218, 208), 0.14, 3, 7), 20)
    pl *= 1 - (np.clip(noise(64) * 0.3 + fbm(2) - 0.72, 0, 1) * 0.35)[..., None]
    save('04', pl)
    # طينة قديمة مقشرة يبان تحتها الحجر
    old = speck(shade(flat(216, 208, 190), 0.25, 3, 7), 24)
    under = blocks((170, 138, 104), 12, 6, gap=5, jitter=0.25)
    mask = np.clip((fbm(4, 6) - 0.57) * 18, 0, 1)[..., None]
    old = old * (1 - mask) + under * mask
    edge = np.clip(1 - np.abs(fbm(4, 6) - 0.565) * 70, 0, 1)
    old *= 1 - (edge * 0.3)[..., None]
    streak = np.clip(noise(48)[0][None, :] - 0.55, 0, 1) * (1 - np.arange(S) / S)[:, None]
    old *= 1 - (streak * 0.45)[..., None]
    save('05', old)
    save('06', blocks((168, 132, 108), 10, 4, (150, 146, 140), 8, 0.14, False, True, 0.2))
    con = speck(shade(flat(152, 148, 142), 0.28, 3, 7), 28)
    for _ in range(90):
        x, y = random.randrange(S), random.randrange(S)
        con[y:y + random.randrange(2, 7), x:x + random.randrange(2, 7)] *= 0.6
    save('07', con)


def build_ground():
    a = speck(shade(flat(72, 72, 76), 0.22, 4, 7), 46)
    crack = np.abs(fbm(5, 5) - 0.5)
    a *= 1 - (np.clip(1 - crack * 110, 0, 1) * np.clip(fbm(3) * 3 - 1.5, 0, 1) * 0.4)[..., None]
    save('08', a)
    save('09', blocks((176, 162, 142), 12, 6, (112, 104, 94), 4, 0.12, True, True, 0.12))
    save('10', blocks((214, 204, 184), 4, 4, (150, 140, 124), 3, 0.07, False, False, 0.14))
    # حجر بازلت وأبيض بالأزقة القديمة
    img = flat(92, 84, 74)
    d = Image.new('RGB', (S * 3, S * 3), (92, 84, 74))
    dr = ImageDraw.Draw(d)
    n = 11
    cell = S / n
    for r in range(n):
        for c in range(n):
            x = c * cell + (cell / 2 if r % 2 else 0) + random.uniform(-6, 6)
            y = r * cell + random.uniform(-6, 6)
            k = random.uniform(0.78, 1.18)
            col = tuple(int(v * k) for v in (150, 138, 120))
            rx, ry = cell * random.uniform(0.42, 0.5), cell * random.uniform(0.4, 0.47)
            for ox in (0, S, S * 2):
                for oy in (0, S, S * 2):
                    dr.rounded_rectangle([x + ox - rx, y + oy - ry, x + ox + rx, y + oy + ry], 14, fill=col,
                                         outline=tuple(int(v * 0.72) for v in col), width=3)
    img = np.array(d.crop((S, S, S * 2, S * 2)), float)
    save('11', speck(shade(img, 0.3), 24))
    so = speck(shade(flat(152, 124, 92), 0.35, 4, 7), 40)
    for _ in range(900):
        x, y = random.randrange(S - 6), random.randrange(S - 6)
        so[y:y + random.randrange(2, 5), x:x + random.randrange(2, 6)] *= random.uniform(0.65, 1.35)
    save('12', so)
    gr = flat(92, 116, 48) * (0.7 + fbm(5, 6)[..., None] * 0.6)
    gr = speck(gr, 50)
    patch = np.clip(fbm(3, 4) * 4 - 2.2, 0, 1)[..., None]
    gr = gr * (1 - patch) + flat(146, 132, 76) * patch
    save('13', gr)


def build_materials():
    x = np.arange(S)
    wave = 0.82 + 0.28 * np.sin(x / S * 2 * math.pi * 16)
    m = flat(170, 176, 182) * wave[None, :, None]
    rust = np.clip(fbm(4) * 4 - 2.3, 0, 1)[..., None]
    m = m * (1 - rust) + flat(130, 76, 42) * rust
    save('14', speck(m, 18))
    w = flat(138, 92, 52)
    grain = noise(6) * 0.6 + noise(96) * 0.4
    grain = np.sin((grain * 9 + np.arange(S)[None, :] / S * 60)) * 0.5 + 0.5
    w *= (0.82 + 0.3 * grain)[..., None]
    for k in range(8):
        w[:, k * 64:k * 64 + 3] *= 0.45
        w[:, k * 64:k * 64 + 64] *= random.uniform(0.85, 1.12)
    save('15', speck(w, 14))
    ro = speck(shade(flat(150, 140, 126), 0.3, 4, 6), 50)
    save('16', ro)
    d = Image.new('RGB', (S, S), (130, 116, 100))
    dr = ImageDraw.Draw(d)
    for _ in range(700):
        cx, cy = random.randrange(S), random.randrange(S)
        r = random.choice([6, 9, 12, 18, 30])
        pts = [(cx + math.cos(a) * r * random.uniform(0.5, 1.3), cy + math.sin(a) * r * random.uniform(0.4, 1.1))
               for a in sorted(random.uniform(0, 6.28) for _ in range(5))]
        k = random.uniform(0.6, 1.4)
        base = random.choice([(150, 138, 118), (128, 122, 116), (160, 112, 86)])
        dr.polygon([(px + 3, py + 4) for px, py in pts], fill=(66, 58, 50))
        dr.polygon(pts, fill=tuple(min(255, int(v * k)) for v in base))
    save('17', speck(shade(np.array(d, float), 0.2), 30))
    aw = flat(236, 236, 232)
    for k in range(8):
        aw[:, k * 64:k * 64 + 32] = (140, 140, 140)
    aw *= (1 - (np.arange(S) > S - 60) * 0.18)[:, None, None]
    save('18', speck(shade(aw, 0.1), 16))
    # واجهة زجاجية للأبراج
    g = flat(58, 92, 116)
    yy = np.arange(S)[:, None]
    g = g * (1.45 - yy / S * 0.75)[..., None]
    g += (np.clip(fbm(2, 4) - 0.45, 0, 1) * 170)[..., None]
    alpha = np.full((S, S), 255.0)
    for r in range(4):
        for c in range(4):
            if random.random() < 0.34:
                alpha[r * 128 + 8:r * 128 + 120, c * 128 + 6:c * 128 + 122] = 190
            elif random.random() < 0.4:
                g[r * 128 + 8:r * 128 + 70, c * 128 + 6:c * 128 + 122] *= 1.25
    for k in range(4):
        g[:, k * 128:k * 128 + 7] = (196, 200, 204)
        g[k * 128:k * 128 + 12] = (188, 190, 192)
        alpha[:, k * 128:k * 128 + 7] = 255
        alpha[k * 128:k * 128 + 12] = 255
    save('19', g, alpha)
    # فسيفساء ذهبية وخضرا
    d = Image.new('RGB', (S, S), (178, 140, 62))
    dr = ImageDraw.Draw(d)
    for r in range(64):
        for c in range(64):
            k = random.uniform(0.82, 1.22)
            dr.rectangle([c * 8, r * 8, c * 8 + 6, r * 8 + 6], fill=(int(186 * k), int(146 * k), int(60 * k)))
    for cx in (128, 384):
        dr.rectangle([cx - 12, 230, cx + 12, 500], fill=(92, 66, 36))
        for _ in range(260):
            a, rr = random.uniform(0, 6.28), random.uniform(0, 1) ** 0.5
            px, py = cx + math.cos(a) * rr * 110, 190 + math.sin(a) * rr * 120
            col = random.choice([(34, 104, 70), (48, 132, 84), (22, 78, 62), (96, 140, 70)])
            dr.ellipse([px - 11, py - 7, px + 11, py + 7], fill=col)
    for y in (6, 492):
        for k in range(16):
            dr.polygon([(k * 32 + 16, y), (k * 32 + 28, y + 8), (k * 32 + 16, y + 16), (k * 32 + 4, y + 8)], fill=(30, 74, 110))
    save('20', speck(np.array(d, float), 12))
    rk = speck(shade(flat(162, 134, 104), 0.55, 3, 8), 30)
    strata = np.sin((np.arange(S)[:, None] / S * 14 + fbm(3) * 2.2) * 2 * math.pi)
    rk *= (1 + strata * 0.09)[..., None]
    save('21', rk)


def pic(color=(0, 0, 0, 0)):
    im = Image.new('RGBA', (S, S), color)
    return im, ImageDraw.Draw(im)


def finish(name, im, glow=None, dirt=0.14):
    a = np.array(im, float)
    rgb = speck(shade(a[..., :3], dirt), 10)
    al = a[..., 3]
    if glow is not None:
        al = np.where(np.array(glow) > 0, 190, al)
    save(name, rgb, al)


def glass(dr, box, lit=None):
    x0, y0, x1, y1 = box
    for k in range(int(y1 - y0)):
        t = k / max(1, y1 - y0)
        dr.line([(x0, y0 + k), (x1, y0 + k)], fill=(int(30 + 60 * (1 - t)), int(48 + 76 * (1 - t)), int(66 + 92 * (1 - t)), 255))
    w = x1 - x0
    dr.polygon([(x0 + w * 0.12, y1), (x0 + w * 0.42, y0), (x0 + w * 0.58, y0), (x0 + w * 0.28, y1)], fill=(150, 180, 205, 255))
    if lit:
        lit.rectangle(box, fill=255)


def build_windows():
    # شباك بأباجورات خضرا
    im, d = pic((206, 192, 164, 255))
    lit = Image.new('L', (S, S), 0)
    ld = ImageDraw.Draw(lit)
    d.rectangle([0, 0, S, 36], fill=(232, 222, 198, 255))
    d.rectangle([0, 36, S, 58], fill=(150, 136, 112, 255))
    d.rectangle([0, S - 46, S, S], fill=(226, 216, 192, 255))
    d.rectangle([108, 58, 404, 466], fill=(96, 80, 62, 255))
    glass(d, [128, 90, 384, 450], ld)
    for x in (128, 250, 372):
        d.rectangle([x, 76, x + 14, 456], fill=(238, 232, 218, 255))
        ld.rectangle([x, 76, x + 14, 456], fill=0)
    for y in (76, 190, 440):
        d.rectangle([128, y, 386, y + 14], fill=(238, 232, 218, 255))
        ld.rectangle([128, y, 386, y + 14], fill=0)
    for x0 in (12, 412):
        d.rectangle([x0, 62, x0 + 88, 462], fill=(38, 104, 82, 255))
        d.rectangle([x0 + 8, 72, x0 + 80, 452], fill=(48, 126, 98, 255))
        for y in range(86, 440, 24):
            d.rectangle([x0 + 12, y, x0 + 76, y + 8], fill=(24, 74, 58, 255))
            d.rectangle([x0 + 12, y + 8, x0 + 76, y + 12], fill=(88, 164, 132, 255))
    finish('22', im, lit)
    # شباك ألمنيوم بستارة
    im, d = pic((216, 210, 198, 255))
    lit = Image.new('L', (S, S), 0)
    ld = ImageDraw.Draw(lit)
    d.rectangle([20, 34, 492, 470], fill=(120, 112, 100, 255))
    d.rectangle([40, 52, 472, 456], fill=(196, 200, 204, 255))
    glass(d, [58, 70, 454, 440], ld)
    fold = random.choice([(206, 176, 138), (190, 160, 150)])
    for x in range(64, 224, 22):
        d.rectangle([x, 74, x + 13, 436], fill=(*fold, 255))
        d.rectangle([x + 13, 74, x + 21, 436], fill=(*(int(v * 0.72) for v in fold), 255))
    d.rectangle([248, 70, 266, 440], fill=(214, 218, 222, 255))
    ld.rectangle([248, 70, 266, 440], fill=0)
    d.rectangle([40, 56, 472, 112], fill=(170, 172, 176, 255))
    ld.rectangle([40, 56, 472, 112], fill=0)
    for y in range(62, 110, 10):
        d.line([(46, y), (466, y)], fill=(120, 124, 128, 255), width=3)
    d.rectangle([10, 466, 502, 494], fill=(236, 230, 218, 255))
    d.rectangle([10, 494, 502, 512], fill=(120, 112, 100, 255))
    finish('23', im, lit)
    # شباك دمشقي بقوس أبلق
    im, d = pic((204, 180, 142, 255))
    lit = Image.new('L', (S, S), 0)
    ld = ImageDraw.Draw(lit)
    for k in range(13):
        a0, a1 = 180 + k * 180 / 13, 180 + (k + 1) * 180 / 13
        col = (66, 54, 48) if k % 2 == 0 else (232, 220, 192)
        d.pieslice([46, 24, 466, 444], a0, a1, fill=(*col, 255))
    d.pieslice([106, 84, 406, 384], 180, 360, fill=(74, 48, 28, 255))
    d.rectangle([106, 232, 406, 468], fill=(74, 48, 28, 255))
    glass(d, [128, 236, 384, 450], ld)
    for cx, col in ((176, (190, 60, 40)), (256, (40, 120, 90)), (336, (40, 80, 160))):
        d.ellipse([cx - 34, 150, cx + 34, 222], fill=(*col, 255))
        ld.ellipse([cx - 34, 150, cx + 34, 222], fill=255)
    for x in range(128, 390, 64):
        d.rectangle([x - 5, 236, x + 5, 450], fill=(112, 76, 44, 255))
        ld.rectangle([x - 5, 236, x + 5, 450], fill=0)
    for y in range(236, 452, 70):
        d.rectangle([128, y - 5, 384, y + 5], fill=(112, 76, 44, 255))
        ld.rectangle([128, y - 5, 384, y + 5], fill=0)
    d.rectangle([80, 462, 432, 494], fill=(228, 214, 184, 255))
    finish('24', im, lit)
    # شباك أرضي بحديد
    im, d = pic((196, 172, 136, 255))
    lit = Image.new('L', (S, S), 0)
    ld = ImageDraw.Draw(lit)
    d.rectangle([44, 30, 468, 482], fill=(230, 218, 190, 255))
    d.rectangle([84, 80, 428, 436], fill=(90, 62, 40, 255))
    glass(d, [102, 98, 410, 418], ld)
    d.rectangle([248, 98, 264, 418], fill=(120, 86, 54, 255))
    ink = (28, 28, 30, 255)
    for x in range(108, 420, 44):
        d.rectangle([x, 80, x + 8, 436], fill=ink)
        ld.rectangle([x, 80, x + 8, 436], fill=0)
    for y in (140, 256, 372):
        d.rectangle([90, y, 422, y + 8], fill=ink)
        ld.rectangle([90, y, 422, y + 8], fill=0)
        for x in range(130, 420, 88):
            d.arc([x - 18, y - 34, x + 18, y + 2], 0, 360, fill=ink, width=6)
    d.rectangle([60, 446, 452, 480], fill=(150, 134, 108, 255))
    finish('25', im, lit)
    # شباك مكسور
    im, d = pic((150, 138, 120, 255))
    d.rectangle([70, 60, 442, 460], fill=(30, 26, 22, 255))
    d.rectangle([86, 76, 426, 446], fill=(14, 12, 10, 255))
    for _ in range(16):
        side = random.choice([(random.randrange(86, 426), 76), (86, random.randrange(76, 446)), (426, random.randrange(76, 446))])
        d.polygon([side, (side[0] + random.randrange(-70, 70), side[1] + random.randrange(10, 90)),
                   (side[0] + random.randrange(-30, 30), side[1] + 8)], fill=(92, 112, 124, 255))
    d.line([(86, 90), (300, 446)], fill=(84, 60, 40, 255), width=26)
    d.line([(96, 330), (426, 250)], fill=(96, 68, 44, 255), width=22)
    for _ in range(46):
        x, y = random.choice([random.randrange(20, 70), random.randrange(442, 492)]), random.randrange(40, 470)
        r = random.randrange(3, 14)
        d.ellipse([x - r, y - r, x + r, y + r], fill=(62, 54, 46, 255))
    soot = Image.new('L', (S, S), 0)
    ImageDraw.Draw(soot).ellipse([60, -60, 452, 150], fill=150)
    soot = soot.filter(ImageFilter.GaussianBlur(34))
    im.paste((24, 20, 18, 255), (0, 0), soot)
    finish('26', im, None, 0.3)
    # باب دمشقي
    im, d = pic((198, 176, 140, 255))
    for k in range(15):
        a0, a1 = 180 + k * 12, 192 + k * 12
        col = (64, 52, 46) if k % 2 == 0 else (230, 216, 188)
        d.pieslice([30, 10, 482, 462], a0, a1, fill=(*col, 255))
    d.rectangle([30, 236, 100, 512], fill=(226, 212, 182, 255))
    d.rectangle([412, 236, 482, 512], fill=(226, 212, 182, 255))
    d.pieslice([96, 76, 416, 396], 180, 360, fill=(84, 48, 24, 255))
    d.rectangle([96, 236, 416, 512], fill=(84, 48, 24, 255))
    for x in (110, 262):
        for y in (250, 372):
            d.rectangle([x, y, x + 140, y + 108], fill=(104, 62, 32, 255), outline=(52, 28, 12, 255), width=8)
            d.polygon([(x + 70, y + 16), (x + 124, y + 54), (x + 70, y + 92), (x + 16, y + 54)], outline=(146, 94, 50, 255), width=6)
    d.line([(256, 80), (256, 512)], fill=(34, 18, 8, 255), width=8)
    for x in range(120, 400, 34):
        for y in (238, 362, 492):
            d.ellipse([x - 5, y - 5, x + 5, y + 5], fill=(196, 160, 84, 255))
    for x in (232, 280):
        d.ellipse([x - 16, 340, x + 16, 372], outline=(212, 176, 92, 255), width=7)
    finish('27', im)


def shop(name, title, sign, goods):
    im, d = pic((150, 128, 100, 255))
    lit = Image.new('L', (S, S), 0)
    ld = ImageDraw.Draw(lit)
    d.rectangle([0, 0, S, 150], fill=(*sign, 255))
    d.rectangle([14, 14, 498, 136], outline=(232, 196, 108, 255), width=7)
    font = ImageFont.truetype(FONT, 66)
    tw = d.textlength(title, font=font, direction='rtl', language='ar')
    if tw > 440:
        font = ImageFont.truetype(FONT, int(66 * 440 / tw))
    d.text((256, 76), title, font=font, fill=(255, 244, 214, 255), anchor='mm', direction='rtl', language='ar')
    ld.text((256, 76), title, font=font, fill=255, anchor='mm', direction='rtl', language='ar')
    d.rectangle([24, 160, 488, 512], fill=(44, 30, 20, 255))
    d.rectangle([40, 176, 472, 500], fill=(122, 92, 60, 255))
    ld.rectangle([40, 176, 472, 500], fill=255)
    goods(d)
    for x in (24, 250, 476):
        d.rectangle([x, 160, x + 12, 512], fill=(70, 46, 26, 255))
    finish(name, im, lit, 0.18)


def shelves(d, ld_colors, shape):
    for row, y in enumerate((250, 340, 430)):
        d.rectangle([40, y, 472, y + 12], fill=(70, 46, 28, 255))
        x = 52
        while x < 456:
            col = random.choice(ld_colors)
            w = random.randrange(26, 46)
            h = random.randrange(36, 66)
            if shape == 'jar':
                d.rounded_rectangle([x, y - h, x + w, y - 2], 10, fill=(*col, 255))
                d.rectangle([x + 6, y - h - 7, x + w - 6, y - h + 2], fill=(200, 170, 90, 255))
                d.line([(x + 6, y - h + 8), (x + 6, y - 10)], fill=(240, 240, 240, 255), width=3)
            elif shape == 'roll':
                d.ellipse([x, y - w, x + w, y - 2], fill=(*col, 255))
                d.ellipse([x + w // 3, y - w * 2 // 3, x + w * 2 // 3, y - w // 3], fill=(60, 40, 30, 255))
            else:
                d.rectangle([x, y - h, x + w // 2, y - 2], fill=(*col, 255))
                d.line([(x, y - h + 10), (x + w // 2, y - h + 10)], fill=(240, 224, 170, 255), width=3)
                w //= 2
            x += w + 5
    d.rectangle([40, 456, 472, 500], fill=(96, 66, 40, 255))


def spices(d):
    shelves(d, [(196, 60, 30), (214, 150, 30), (110, 130, 40), (140, 70, 30)], 'jar')
    for k, col in enumerate([(188, 52, 28), (222, 160, 24), (106, 128, 44), (150, 96, 50)]):
        cx = 100 + k * 104
        d.pieslice([cx - 46, 434, cx + 46, 516], 180, 360, fill=(*col, 255))
        d.rectangle([cx - 50, 474, cx + 50, 500], fill=(176, 146, 100, 255))


def sweets(d):
    for y in (262, 350, 438):
        d.rectangle([48, y, 464, y + 14], fill=(226, 226, 230, 255))
        for x in range(62, 450, 38):
            for k in range(3):
                col = random.choice([(214, 150, 66), (190, 118, 44), (232, 190, 110)])
                d.ellipse([x + k % 2 * 6, y - 18 - k * 15, x + 30 + k % 2 * 6, y - k * 15], fill=(*col, 255))
                d.ellipse([x + 11 + k % 2 * 6, y - 13 - k * 15, x + 19 + k % 2 * 6, y - 6 - k * 15], fill=(100, 140, 50, 255))


def juices(d):
    d.rectangle([40, 176, 472, 500], fill=(70, 120, 120, 255))
    for y in (270, 360):
        d.rectangle([40, y, 472, y + 10], fill=(230, 230, 230, 255))
        for x in range(60, 450, 34):
            col = random.choice([(240, 140, 30), (250, 200, 40), (200, 40, 50), (100, 170, 60)])
            d.ellipse([x, y - 30, x + 30, y], fill=(*col, 255))
            d.ellipse([x + 6, y - 24, x + 13, y - 17], fill=(255, 240, 210, 255))
    d.rectangle([60, 410, 452, 500], fill=(214, 214, 220, 255))
    for x in range(100, 440, 110):
        col = random.choice([(232, 120, 40), (160, 30, 60), (232, 190, 40)])
        d.rounded_rectangle([x - 32, 372, x + 32, 456], 14, fill=(*col, 255), outline=(240, 240, 250, 255), width=5)


def build_shops():
    shop('28', 'بهارات الشام', (112, 40, 30), spices)
    shop('29', 'حلويات أبو العز', (40, 76, 60), sweets)
    shop('30', 'أقمشة الحرير', (58, 44, 92), lambda d: shelves(d, [(180, 40, 60), (40, 90, 150), (200, 170, 110), (60, 130, 100), (120, 60, 130)], 'roll'))
    shop('31', 'عصائر البلد', (170, 90, 22), juices)
    shop('32', 'مكتبة النوفرة', (38, 62, 96), lambda d: shelves(d, [(140, 40, 34), (30, 66, 110), (40, 100, 70), (190, 170, 130)], 'book'))
    # غلق محل مسكّر
    im, d = pic((130, 136, 142, 255))
    for y in range(0, S, 26):
        d.rectangle([0, y, S, y + 8], fill=(166, 172, 178, 255))
        d.rectangle([0, y + 18, S, y + 25], fill=(86, 90, 96, 255))
    d.rectangle([0, 0, 18, S], fill=(70, 72, 76, 255))
    d.rectangle([494, 0, S, S], fill=(70, 72, 76, 255))
    d.rectangle([236, 440, 276, 470], fill=(50, 50, 54, 255))
    for _ in range(5):
        x, y = random.randrange(60, 440), random.randrange(80, 380)
        d.line([(x, y), (x + random.randrange(-60, 60), y + random.randrange(10, 70))], fill=(150, 90, 60, 255), width=5)
    finish('33', im, None, 0.35)


def build_cutouts():
    im, d = pic()
    ink = (34, 34, 38, 255)
    d.rectangle([0, 60, S, 96], fill=ink)
    d.rectangle([0, 470, S, 500], fill=ink)
    for x in range(10, S, 64):
        d.rectangle([x, 60, x + 16, 500], fill=ink)
        d.arc([x + 14, 180, x + 68, 300], 0, 360, fill=ink, width=10)
    finish('34', im)
    for name, cols, narrow in (('35', [(58, 100, 36), (84, 128, 44), (44, 80, 32), (112, 146, 54)], False),
                               ('36', [(32, 70, 42), (46, 88, 52), (24, 56, 36)], True)):
        im, d = pic()
        for k in range(1500 if not narrow else 1800):
            if narrow:
                y = random.uniform(10, 505)
                half = 30 + 190 * math.sin(math.pi * min(1, (y / S) * 0.9 + 0.02)) * (0.35 + 0.65 * y / S)
                x = 256 + random.uniform(-half, half) * 0.95
                rx, ry = random.uniform(7, 13), random.uniform(14, 24)
            else:
                a, rr = random.uniform(0, 6.28), random.uniform(0, 1) ** 0.55
                x, y = 256 + math.cos(a) * rr * 236, 256 + math.sin(a) * rr * 236
                rx, ry = random.uniform(11, 20), random.uniform(7, 13)
            col = random.choice(cols)
            light = 1.25 - y / S * 0.5
            d.ellipse([x - rx, y - ry, x + rx, y + ry], fill=(*(min(255, int(v * light)) for v in col), 255))
        finish(name, im, None, 0.2)
    # مشربية خشبية
    im, d = pic((34, 22, 14, 255))
    wood, hi = (120, 80, 44, 255), (160, 112, 66, 255)
    for k in range(-S, S * 2, 46):
        d.line([(k, 0), (k + S, S)], fill=wood, width=12)
        d.line([(k, 0), (k - S, S)], fill=wood, width=12)
    for x in range(0, S, 46):
        for y in range(0, S, 46):
            d.ellipse([x - 8, y - 8, x + 8, y + 8], fill=hi)
    lit = Image.new('L', (S, S), 0)
    for x in (0, 164, 338, 496):
        d.rectangle([x, 0, x + 16, S], fill=wood)
    for y in (0, 130, 380, 496):
        d.rectangle([0, y, S, y + 16], fill=hi)
    finish('37', im)
    # غسيل منشور
    im, d = pic()
    d.line([(0, 40), (S, 52)], fill=(60, 60, 60, 255), width=8)
    x = 14
    while x < 460:
        w = random.randrange(70, 120)
        h = random.randrange(150, 320)
        col = random.choice([(220, 220, 216), (60, 90, 150), (170, 50, 50), (230, 190, 90), (70, 130, 110), (90, 90, 100)])
        d.polygon([(x, 48), (x + w, 50), (x + w - 6, 50 + h), (x + 6, 46 + h)], fill=(*col, 255))
        for k in range(3):
            d.line([(x + 14 + k * w // 3, 60), (x + 8 + k * w // 3, 36 + h)], fill=(*(int(v * 0.8) for v in col), 255), width=7)
        x += w + 14
    finish('38', im, None, 0.2)
    c = np.clip((fbm(4, 7) - 0.47) * 3.2, 0, 1) * 255
    save('39', np.dstack([c, fbm(8, 5) * 255, c]))
    yy, xx = np.mgrid[0:S, 0:S]
    r = np.hypot(xx - 255.5, yy - 255.5) / 255
    save('40', flat(0, 0, 0), np.clip((1 - r) * 1.7, 0, 1) * 170)
    im, d = pic((240, 232, 210, 255))
    d.rectangle([12, 12, 500, 500], outline=(160, 40, 30, 255), width=18)
    d.text((256, 190), 'للبيع', font=ImageFont.truetype(FONT, 160), fill=(160, 40, 30, 255), anchor='mm', direction='rtl', language='ar')
    d.text((256, 380), 'محل تجاري', font=ImageFont.truetype(FONT, 66), fill=(40, 40, 40, 255), anchor='mm', direction='rtl', language='ar')
    finish('41', im, None, 0.1)
    im, d = pic()
    for k in range(170):
        x = random.uniform(30, 482)
        h = random.uniform(150, 490) * (1 - abs(x - 256) / 420)
        col = random.choice([(108, 130, 50), (138, 146, 62), (86, 112, 40), (170, 158, 84)])
        d.polygon([(x - 7, 512), (x + 7, 512), (x + random.uniform(-50, 50), 512 - h)], fill=(*col, 255))
    finish('42', im, None, 0.2)
    # فولاذ دمشقي
    y, x = np.mgrid[0:S, 0:S] / S
    flow = np.sin((x * 9 + fbm(3, 5) * 3.4 + np.sin(y * 12.56) * 0.25) * 2 * math.pi)
    steel = flat(186, 192, 200) * (0.78 + 0.26 * flow)[..., None]
    save('43', speck(steel, 12))


build_walls()
build_ground()
build_materials()
build_windows()
build_shops()
build_cutouts()
total = sum(os.path.getsize(os.path.join(OUT, f)) for f in os.listdir(OUT))
print(len(os.listdir(OUT)), 'textures', total // 1024, 'KB')
