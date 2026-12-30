#!/usr/bin/env python3
"""
يولّد أصوات اللعبة: الكلام بصوت ذكاء اصطناعي (Piper ar_JO-kareem) والمؤثرات والموسيقى.
TTS_DIR لازم يشير لمجلد فيه tts.py (دالة synth) والنموذج.
"""
import os, re, sys, wave, subprocess, tempfile, math, random
import numpy as np

sys.path.insert(0, os.environ.get('TTS_DIR', '.'))
import tts

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'app/src/main/assets')
VOICE = ROOT + '/voice'
SFX = ROOT + '/sfx'
os.makedirs(VOICE, exist_ok=True)
os.makedirs(SFX, exist_ok=True)
SR = 22050

# (طبقة الصوت، حجم الحنجرة، طول الكلام)
SPEAKERS = {
    'nar': (0.96, 0.98, 1.12), 'jiddo': (0.84, 0.93, 1.2), 'shadi': (0.92, 0.96, 1.08), 'abdo': (1.08, 1.02, 1.04),
    'saeed': (0.98, 0.95, 1.06), 'villain': (0.78, 0.9, 1.1), 'thief': (1.14, 1.05, 0.98),
    'um': (1.52, 1.16, 1.1), 'rima': (1.74, 1.2, 1.02), 'manA': (1.0, 1.0, 1.0), 'manB': (1.12, 1.04, 1.0),
    'womanA': (1.66, 1.18, 1.02), 'womanB': (1.5, 1.15, 1.06),
}

# {مذكر|مؤنث} للكلام الموجّه للاعب
LINES = {
    # ---- فيديو البداية ----
    'in1': ('nar', 'هَايْ الشَّامْ. أَقْدَمْ مَدِينِة عَمْ تِتْنَفَّسْ بِالعَالَمْ.'),
    'in2': ('nar', 'بَعْدْ غِيبِة طَوِيلِة، {رْجِعْتْ|رْجِعْتِي} عَلَيْهَا. وْمَا مَعَكْ وَلَا لِيرَة.'),
    'in3': ('jiddo', '{يَا اِبْنِي|يَا بِنْتِي}، أَنَا صَنَعْتْ سَيْفْ مَا اِنْصَنَعْ مِتْلُو. اِسْمُو سَيْفْ الشَّامْ.'),
    'in4': ('jiddo', 'وِخْفِتْ عَلَيْهْ مِنْ الطَّمَّاعِينْ، فَوَزَّعِتْ سِرُّو بِحَارَاتْ المَدِينِة.'),
    'in5': ('villain', 'هَالسَّيْفْ إِلِي أَنَا. وْمَا حَدَا رَحْ يُوصَلْ لُو قَبْلِي.'),
    'in6': ('nar', 'أَبُو اللَّيْلْ عَمْ يْدَوِّرْ عَلَيْهْ. وِالسِّبَاقْ بَلَّشْ هَلَّأْ.'),
    # ---- النهاية ----
    'end1': ('jiddo', 'عَفَاكْ {يَا بَطَلْ|يَا بَطَلِة}. وِصِلْتْ لِلْآخِرْ.'),
    'end2': ('jiddo', 'سِرّْ السَّيْفْ مُو بِالحَدِيدْ. سِرُّو بِالنَّاسْ يَلِّي سَاعَدُوكْ عَ الطَّرِيقْ.'),
    'end3': ('nar', 'وْرِجِعْ سَيْفْ الشَّامْ لَأَهْلُو. بَسّْ المَدِينِة لِسَّا مَلِيَانِة شِغِلْ وْحِكَايَاتْ.'),
    # ---- أم محمد ----
    'um1': ('um', 'أَهْلِينْ {حَبِيبِي|حَبِيبْتِي}! الحَمْدِلله عَ السَّلَامِة. جَدَّكْ تَرَكْ لَكْ أَمَانِة عِنْدِي.'),
    'um2': ('um', '{خُودْ|خِدِي} هَالتِّلِيفُونْ، فِيهْ أَرْقَامْ كِلّْ أَصْحَابُو. وْ{رُوحْ|رُوحِي} عَ الحَكَوَاتِي بِصَحِنْ الجَامِعْ.'),
    'um_tip': ('um', 'إِذَا ضِعْتْ، {اِفْتَحْ|اِفْتَحِي} الخَرِيطَة. وِالتَّكْسِي بْيَاخْدَكْ وَيْنْ مَا بِدَّكْ.'),
    # ---- الحكواتي ----
    'sh1': ('shadi', 'يَا هَلَا بِحَفِيدْ أَبُو الخِيرْ! جَدَّكْ كَانْ أَشْطَرْ سَيَّافْ بِالشَّامْ.'),
    'sh2': ('shadi', 'أَوَّلْ خَيْطْ عِنْدْ النَّحَّاسْ أَبُو عَبْدُو بِالحَمِيدِيِّة. بَسّْ دِيرْ بَالَكْ، أَبُو اللَّيْلْ عْيُونُو بِكِلّْ مَطْرَحْ.'),
    'sh3': ('shadi', 'أَلُو! اِلْحَقْنِي! فِيهْ حَرَامِي أَخَدْ المَخْطُوطَة وِهْرِبْ بِبَابْ تُومَا!'),
    'sh4': ('shadi', 'يِسْلَمُو إِيدِيكْ! المَخْطُوطَة بِتْقُولْ إِنُّو القِبْضَة عِنْدْ رِيمَا بِأَبُو رُمَّانِة.'),
    # ---- الفصل التاني ----
    'um3': ('um', 'أَلُو {يَا حَبِيبِي|يَا حَبِيبْتِي}! بُكْرَا فَرَحْ بِنْتْ الجِيرَانْ. {جِبْلَنَا|جِيبِيلْنَا} صِينِيِّةْ الحِلُو مِنْ المِيدَانْ.'),
    'um4': ('um', 'يِسْلَمُو! العَرُوسْ رَحْ تِفْرَحْ كْتِيرْ. {خُودْ|خِدِي} هَاي حِلْوَانَكْ.'),
    'sa3': ('saeed', 'أَلُو، فِيهْ زْبُونِة بِالمَزِّة نَاطْرَة غْرَاضْهَا. {وَصِّلْهُنْ|وَصِّلِيهُنْ} بِالسَّيَّارَة.'),
    'sa4': ('saeed', 'عَاشِتْ إِيدَكْ. الزْبُونِة مَبْسُوطَة، وْهَاي أُجْرْتَكْ.'),
    'ab3': ('abdo', 'أَلُو! اِلْحَقْ! صَنْدُوقْ النْحَاسْ اِنْسَرَقْ! السَّارِقْ هْرِبْ مِنْ جَنْبْ سَاحِةْ الأُمَوِيِّينْ!'),
    'ab4': ('abdo', 'الله يِخَلِّيكْ! هَالصَّنْدُوقْ فِيهْ شِغِلْ سَنِةْ كَامْلِة.'),
    'th3': ('thief', 'تِعِبْتْ! خُودْ صَنْدُوقَكْ وِاتْرُكْنِي.'),
    'sh5': ('shadi', 'أَلُو، جَدَّكْ تَرَكْ رِسَالِة أَخِيرَة تَحْتْ الرَّدِمْ بِجُوبَرْ. دِيرْ بَالَكْ عَ حَالَكْ.'),
    'sh6': ('shadi', 'الرِّسَالِة بِتْقُولْ: البَلَدْ بْتِتْعَمَّرْ بِإِيدِينْ أَهْلْهَا.'),
    'sh7': ('shadi', 'اللَّيْلِة السَّهْرَة عِنَّا، وِالحِكَايِة رَحْ تْكُونْ عَنَّكْ {إِنْتْ|إِنْتِي}. أَهْلًا وْسَهْلًا!'),
    'ri4': ('rima', 'أَلُو! اليُومْ رَالِي الشَّامْ. {اِرْكَبْ|اِرْكَبِي} سَيَّارْتَكْ {وْفَرْجِينَا|وْفَرْجِينَا} شَطَارْتَكْ.'),
    'ri5': ('rima', 'رْبِحْتْ الرَّالِي! كِلّْ الشَّامْ عَمْ تِحْكِي عَنَّكْ.'),
    'sh_tip': ('shadi', 'الحِكَايِة مَا بْتِخْلَصْ. {كَفِّي|كَفِّي} طَرِيقَكْ وِالله مْعَكْ.'),
    # ---- النحاس ----
    'ab0': ('abdo', 'أَلُو، أَنَا أَبُو عَبْدُو. {تَعَا|تَعِي} عَ الحَمِيدِيِّة، نَسِيتْ صُرِّةْ البْهَارَاتْ بِآخِرْ السُّوقْ.'),
    'ab1': ('abdo', '{جِبْلِي|جِيبِيلِي} الصُّرَّة، وِبْخَبِّرَكْ شُو تَرَكْ جَدَّكْ.'),
    'ab2': ('abdo', 'الله يِرْضَى عَلَيْكْ! جَدَّكْ كَتَبْ مَخْطُوطَة، وْهِيِّ عِنْدْ الحَكَوَاتِي مِنْ سْنِينْ.'),
    'ab_tip': ('abdo', 'المَحَلّ يَلِّي بِيْشْتِغِلْ مْنِيحْ، بَضَاعْتُو مَا بْتِخْلَصْ. {اِشْتْرِي|اِشْتْرِي} دُكَّانْ وِ{تَاجِرْ|تَاجْرِي}.'),
    # ---- ريما ----
    'ri1': ('rima', 'أَهْلًا! القِبْضَة عِنْدِي. بَسّْ سِتِّي مَرِيضَة بِالمِيدَانْ، وِالدَّوَا لَازِمْ يُوصَلْ بِسِرْعَة.'),
    'ri2': ('rima', '{خُودْ|خِدِي} السَّيَّارَة وْوَصِّلُو قَبْلْ مَا يِخْلَصْ الوَقْتْ.'),
    'ri3': ('rima', 'وِصِلْ الدَّوَا! شُكْرًا مِنْ قَلْبِي. القِبْضَة صَارِتْ إِلَكْ.'),
    'ri_tip': ('rima', 'سَلِّمِلِي عَ الشَّامْ. وْلَا {تِسْرَعْ|تِسْرَعِي} كْتِيرْ بِالسَّيَّارَة.'),
    # ---- العم سعيد ----
    'sa0': ('saeed', 'مَرْحَبَا، أَنَا العَمّ سَعِيدْ. عِنْدِي خَرِيطَة قَدِيمِة لَجَدَّكْ. {حَوِّلْ|حَوْلِي} لِي تِلْتْ مِيِّةْ لِيرَة مِنْ البَنْكْ.'),
    'sa1': ('saeed', 'وِصِلْ التَّحْوِيلْ. {تَعَا|تَعِي} لَعِنْدِي بِالمَزِّة.'),
    'sa2': ('saeed', 'شُوفْ الخَرِيطَة. الغِمْدْ مْخَبَّا بِبَيْتْ مْهَدَّمْ بِجَوْبَرْ. الحِيطَانْ هُونِيكْ عَمْ تُوقَعْ، دِيرْ بَالَكْ!'),
    # ---- أبو الليل ----
    'vi1': ('villain', 'أَخَدْتْ الغِمْدْ؟ شَاطِرْ. إِذَا بِدَّكْ النَّصْلْ، سَابِقْنِي بِالسَّيَّارَة.'),
    'vi2': ('villain', 'مِسْتَحِيلْ! رْبِحْتِ السِّبَاقْ، بَسّْ النَّصْلْ لِسَّا مَعِي!'),
    'vi3': ('villain', 'مَا رَحْ تِلْحَقْنِي!'),
    'vi4': ('villain', 'خَلَصْ، اِسْتَسْلَمِتْ. النَّصْلْ إِلَكْ. جَدَّكْ كَانْ أَذْكَى مِنِّي.'),
    'th1': ('thief', 'مَا بْتِلْحَقْنِي!'),
    'th2': ('thief', 'خَلَصْ خَلَصْ! {خُودْ|خِدِي} غْرَاضَكْ.'),
    'call_na': ('nar', '{وِصِلْتْ|وْصِلْتِي} لَنَصْبْ السَّيْفْ. {رَكِّبْ|رَكْبِي} القِطَعْ.'),
    # ---- الناس بالشارع ----
    'hiA': ('manA', 'أَهْلِينْ! يِسْعِدْ صَبَاحَكْ.'),
    'hiB': ('manB', 'هَلَا وَالله، شُو الأَخْبَارْ؟'),
    'hiC': ('womanA', 'أَهْلًا وْسَهْلًا، الله يَعْطِيكْ العَافْيِة.'),
    'hiD': ('womanB', 'مَرْحَبْتِينْ! الجَوّْ حِلُو اليَوْمْ، مَا؟'),
    'dirA': ('manA', 'بْسِيطَة! اِمْشِي عَ السَّهِمْ يَلِّي بِالخَرِيطَة، وْبْتُوصَلْ.'),
    'dirC': ('womanA', 'حَطِّيتْ لَكْ العَلَامِة عَ الخَرِيطَة، مَا بْتْضِيعْ.'),
    'jobB': ('manB', 'وَالله عِنْدِي غَرَضْ لَازِمْ يُوصَلْ. إِذَا بْتُوصِّلُو، إِلَكْ أُجْرَة مْنِيحَة.'),
    'jobD': ('womanB', 'يَا رِيتْ {تْسَاعِدْنِي|تْسَاعْدِينِي}! وَصِّلْ هَالغَرَضْ وِبَدْفَعْ لَكْ.'),
    'byeA': ('manA', 'الله مْعَكْ.'),
    'byeC': ('womanA', 'بْخَاطْرَكْ.'),
    'taxi': ('manB', 'يَلَّا عَ العِنْوَانْ، الله يْخَلِّيكْ لَا تِتْأَخَّرْ.'),
    'taxi2': ('manB', 'وْصِلْنَا! يِسْلَمُو، {تْفَضَّلْ|تْفَضَّلِي} الأُجْرَة.'),
}

HARAKAT = re.compile('[\u064b-\u0650\u0652\u0670]')


def variant(text, female):
    return re.sub(r'\{([^|{}]*)\|([^{}]*)\}', lambda m: m.group(2 if female else 1), text)


def write_wav(path, a):
    with wave.open(path, 'wb') as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes((np.clip(a, -1, 1) * 32767).astype(np.int16).tobytes())


def encode(a, out, filters=None, q=3):
    with tempfile.NamedTemporaryFile(suffix='.wav', delete=False) as t:
        write_wav(t.name, a)
    cmd = ['ffmpeg', '-v', 'error', '-y', '-i', t.name]
    if filters:
        cmd += ['-af', filters]
    cmd += ['-ar', str(SR), '-ac', '1', '-c:a', 'libvorbis', '-q:a', str(q), out]
    subprocess.run(cmd, check=True)
    os.unlink(t.name)


def duration(path):
    r = subprocess.run(['ffprobe', '-v', 'error', '-show_entries', 'format=duration', '-of', 'csv=p=0', path], capture_output=True, text=True)
    return float(r.stdout)


def voices():
    # إذا انكتبت أسماء جمل بسطر الأمر منولّدها هي بس ومنترك الباقي
    only = set(sys.argv[1:])
    rows = []
    if only:
        with open(f'{ROOT}/lines.txt', encoding='utf-8') as f:
            rows = [r for r in f.read().splitlines() if r.split('|')[0].removesuffix('_f') not in only]
    for key, (who, raw) in LINES.items():
        if only and key not in only:
            continue
        variants = [(key, variant(raw, False))]
        if variant(raw, True) != variant(raw, False):
            variants.append((key + '_f', variant(raw, True)))
        pitch, formant, length = SPEAKERS[who]
        for name, text in variants:
            a = tts.synth(text, length=length, noise=0.62, noise_w=0.72, seed=3)
            a = a / max(0.01, np.abs(a).max()) * 0.85
            a = np.concatenate([np.zeros(SR // 20), a, np.zeros(SR // 8)])
            f = [f'asetrate={int(SR * formant)}', f'aresample={SR}',
                 f'rubberband=pitch={pitch / formant:.4f}:tempo={1 / formant:.4f}:formant=preserved:pitchq=quality',
                 'highpass=f=70', 'equalizer=f=3000:t=q:w=1:g=2',
                 'acompressor=threshold=-18dB:ratio=2.5:attack=8:release=120', 'loudnorm=I=-16:TP=-1.5:LRA=9']
            if who == 'jiddo':
                f.append('aecho=0.85:0.6:55:0.18')
            if who == 'villain':
                f.append('aecho=0.8:0.5:30:0.2')
            path = f'{VOICE}/{name}.ogg'
            encode(a, path, ','.join(f))
            rows.append(f'{name}|{who}|{duration(path):.2f}|{HARAKAT.sub("", text)}')
    open(f'{ROOT}/lines.txt', 'w', encoding='utf-8').write('\n'.join(rows) + '\n')
    print(len(rows), 'voice lines')


# ---------- مؤثرات وموسيقى ----------
rng = np.random.default_rng(5)


def env(n, attack, release):
    e = np.ones(n)
    a, r = int(attack * SR), int(release * SR)
    e[:a] = np.linspace(0, 1, a)
    e[n - r:] *= np.linspace(1, 0, r)
    return e


def tone(f, dur, harmonics=(1,), decay=0.0):
    t = np.arange(int(dur * SR)) / SR
    s = sum(a * np.sin(2 * math.pi * f * (k + 1) * t) for k, a in enumerate(harmonics))
    return s * np.exp(-t * decay)


def pluck(f, dur, damp=0.996, bright=0.6):
    """وتر عود (Karplus-Strong)"""
    n = int(SR / f)
    buf = rng.uniform(-1, 1, n)
    for _ in range(int((1 - bright) * 6)):
        buf = 0.5 * (buf + np.roll(buf, 1))
    out = np.zeros(int(dur * SR))
    for i in range(len(out)):
        out[i] = buf[i % n]
        buf[i % n] = damp * 0.5 * (buf[i % n] + buf[(i + 1) % n])
    return out * env(len(out), 0.002, 0.05)


def mix(length, items):
    out = np.zeros(int(length * SR))
    for at, a, g in items:
        i = int(at * SR)
        j = i + len(a)
        if j <= len(out):
            out[i:j] += a * g
        else:  # يلف على أول الحلقة
            out[i:] += a[:len(out) - i] * g
            out[:j - len(out)] += a[len(out) - i:] * g
    return out


def norm(a, peak=0.8):
    return a / max(1e-6, np.abs(a).max()) * peak


D4 = 293.66


def note(semi):
    return D4 * 2 ** (semi / 12)


def effects():
    # رنة التلفون: لحن عود بمقام الحجاز
    seq = [0, 1, 4, 5, 7, 5, 4, 1]
    ring = mix(2.4, [(i * 0.16, pluck(note(s + 12), 0.5, 0.995, 0.9), 0.8) for i, s in enumerate(seq)] +
               [(1.3, pluck(note(12), 0.9, 0.997), 0.8), (1.3, pluck(note(19), 0.9, 0.997), 0.5)])
    encode(norm(ring, 0.85), f'{SFX}/ring.ogg')
    coin = mix(0.5, [(0, tone(1318, 0.25, (1, 0.4), 12), 0.6), (0.09, tone(1760, 0.4, (1, 0.4), 9), 0.7)])
    encode(norm(coin, 0.6), f'{SFX}/coin.ogg')
    click = tone(900, 0.05, (1, 0.3), 90)
    encode(norm(click, 0.4), f'{SFX}/click.ogg')
    horn = (tone(392, 0.55, (1, 0.6, 0.45, 0.25)) + tone(494, 0.55, (1, 0.6, 0.4, 0.2))) * env(int(0.55 * SR), 0.02, 0.08)
    encode(norm(horn, 0.7), f'{SFX}/horn.ogg')
    fail = mix(1.3, [(i * 0.22, pluck(note(s - 12), 0.8, 0.996, 0.4), 0.9) for i, s in enumerate([7, 5, 4, 0])])
    encode(norm(fail), f'{SFX}/fail.ogg')
    win = mix(1.7, [(i * 0.12, pluck(note(s), 0.9, 0.997, 0.9), 0.7) for i, s in enumerate([0, 4, 7, 12, 16, 19])] +
              [(0.75, tone(note(24), 0.9, (1, 0.3), 3), 0.25)])
    encode(norm(win), f'{SFX}/win.ogg')
    n = int(0.6 * SR)
    noise = rng.standard_normal(n)
    for _ in range(12):
        noise = 0.5 * (noise + np.roll(noise, 1))
    rock = noise * np.exp(-np.arange(n) / SR * 9) + tone(55, 0.6, (1, 0.5), 8) * 0.4
    encode(norm(rock, 0.95), f'{SFX}/rock.ogg')
    # محرك: حلقة ثانية كاملة
    t = np.arange(SR) / SR
    eng = sum(np.sin(2 * math.pi * 55 * k * t + k) / k ** 1.1 for k in range(1, 12))
    eng *= 1 + 0.35 * np.sin(2 * math.pi * 27 * t)
    hiss = rng.standard_normal(SR)
    for _ in range(8):
        hiss = 0.5 * (hiss + np.roll(hiss, 1))
    encode(norm(eng + hiss * 0.8, 0.6), f'{SFX}/engine.ogg')
    # أجواء المدينة: همهمة وعصافير وزمامير بعيدة
    length = 16
    hum = rng.standard_normal(length * SR)
    for _ in range(60):
        hum = 0.5 * (hum + np.roll(hum, 1))
    items = [(0, norm(hum, 0.25) * (1 + 0.3 * np.sin(np.arange(length * SR) / SR * 2 * math.pi / 8)), 1)]
    random.seed(3)
    for _ in range(26):
        at = random.uniform(0, length - 0.3)
        f0 = random.uniform(2600, 4200)
        tt = np.arange(int(0.09 * SR)) / SR
        chirp = np.sin(2 * math.pi * (f0 * tt + 9000 * tt ** 2)) * np.sin(math.pi * tt / 0.09)
        for k in range(random.randint(1, 3)):
            items.append(((at + k * 0.13) % (length - 0.1), chirp, 0.035))
    for at in (3.1, 9.4, 13.7):
        far = (tone(370, 0.3, (1, 0.5)) + tone(466, 0.3, (1, 0.4))) * env(int(0.3 * SR), 0.03, 0.1)
        items.append((at, far, 0.015))
    encode(mix(length, items), f'{SFX}/city.ogg', q=2)


def music():
    """لحن هادي بمقام الحجاز مع إيقاع دربكة، حلقة طويلة"""
    bpm = 84
    beat = 60 / bpm
    bars = 16
    length = bars * 4 * beat
    items = []
    scale = [0, 1, 4, 5, 7, 8, 10, 12, 13, 16]
    phrases = [
        [(0, 4), (1.5, 3), (2, 2), (3, 1)], [(0, 2), (1, 3), (1.5, 2), (2, 1), (3, 0)],
        [(0, 4), (0.5, 5), (1, 4), (2, 3), (2.5, 4), (3, 2)], [(0, 1), (1, 2), (2, 1), (2.5, 0)],
        [(0, 7), (1.5, 6), (2, 5), (3, 4)], [(0, 5), (0.5, 4), (1, 3), (1.5, 2), (2, 3), (3, 4)],
        [(0, 3), (1, 2), (1.5, 3), (2, 1), (3, 1)], [(0, 0), (2, 0), (2.5, -1)],
    ]
    for bar in range(bars):
        t0 = bar * 4 * beat
        ph = phrases[bar % 8]
        for at, deg in ph:
            semi = scale[deg] if deg >= 0 else -2
            octave = 12 if bar >= 8 else 0
            items.append((t0 + at * beat, pluck(note(semi + octave), 1.6, 0.9965, 0.75), 0.5))
        root = [-12, -12, -7, -11, -12, -5, -11, -12][bar % 8]
        items.append((t0, pluck(note(root - 12), 2.6, 0.998, 0.3), 0.55))
        items.append((t0 + 2 * beat, pluck(note(root - 5), 1.6, 0.997, 0.3), 0.3))
        for at, kind in [(0, 'd'), (0.5, 't'), (1.5, 't'), (2, 'd'), (3, 't'), (3.5, 'k')]:
            if kind == 'd':
                hit = tone(92, 0.28, (1, 0.3), 14)
                g = 0.55
            else:
                hit = rng.standard_normal(int(0.07 * SR))
                hit = (hit - np.roll(hit, 1)) * np.exp(-np.arange(len(hit)) / SR * 60)
                g = 0.11 if kind == 't' else 0.06
            items.append((t0 + at * beat, hit, g))
    out = mix(length, items)
    wet = out + 0.22 * np.roll(out, int(0.23 * SR)) + 0.12 * np.roll(out, int(0.41 * SR))
    encode(norm(wet, 0.7), f'{SFX}/music.ogg', q=3)


if __name__ == '__main__':
    voices()
    if not sys.argv[1:]:
        effects()
        music()
    total = sum(os.path.getsize(os.path.join(d, f)) for d in (VOICE, SFX) for f in os.listdir(d))
    print('audio', total // 1024, 'KB')
