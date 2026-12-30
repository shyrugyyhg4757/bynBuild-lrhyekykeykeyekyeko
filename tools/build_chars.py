#!/usr/bin/env python3
"""يحوّل شخصيات Microsoft Rocketbox (رخصة MIT) وحركاتها لملفات اللعبة.
https://github.com/microsoft/Microsoft-Rocketbox
الاستعمال من جذر المشروع: python3 tools/build_chars.py <مجلد Assets من المستودع>"""
import glob
import os
import struct
import sys

import numpy as np
from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import fbx  # noqa: E402

SRC = sys.argv[1]
OUT = "app/src/main/assets/chars"

# الترتيب هو رقم الشخصية داخل اللعبة (انظر Humans.kt)
CHARS = ["Male_Adult_08", "Male_Adult_07", "Male_Adult_17", "Male_Adult_20",
         "Female_Adult_06", "Female_Adult_01", "Female_Adult_07", "Female_Adult_14",
         "Male_Adult_03", "Male_Adult_19", "Male_Adult_05", "Male_Adult_14",
         "Female_Adult_10", "Female_Adult_12"]
# (الملف، أقصى مدة بالثواني، حلقة تحتاج دمج النهاية بالبداية)
CLIPS = [("static/{}_idle_neutral_01", 8.0, True), ("xy/{}_walk_neutral", 9.0, False),
         ("xy/{}_run_neutral", 9.0, False), ("static/{}_sit_chair_idle_neutral_01", 3.0, True),
         ("static/{}_crouch_idle", 3.0, True), ("static/{}_gestic_talk_neutral_01", 6.0, True)]


def euler(deg):
    x, y, z = np.radians(deg)
    cx, sx, cy, sy, cz, sz = np.cos(x), np.sin(x), np.cos(y), np.sin(y), np.cos(z), np.sin(z)
    rx = np.array([[1, 0, 0], [0, cx, -sx], [0, sx, cx]])
    ry = np.array([[cy, 0, sy], [0, 1, 0], [-sy, 0, cy]])
    rz = np.array([[cz, -sz, 0], [sz, cz, 0], [0, 0, 1]])
    return rz @ ry @ rx


def quat(m):
    t = np.trace(m)
    if t > 0:
        s = np.sqrt(t + 1) * 2
        q = [(m[2, 1] - m[1, 2]) / s, (m[0, 2] - m[2, 0]) / s, (m[1, 0] - m[0, 1]) / s, s / 4]
    else:
        i = int(np.argmax(np.diag(m)))
        j, k = (i + 1) % 3, (i + 2) % 3
        s = np.sqrt(max(1e-12, 1 + m[i, i] - m[j, j] - m[k, k])) * 2
        q = [0, 0, 0, (m[k, j] - m[j, k]) / s]
        q[i] = s / 4
        q[j] = (m[j, i] + m[i, j]) / s
        q[k] = (m[k, i] + m[i, k]) / s
    q = np.array(q)
    return q / np.linalg.norm(q)


class Scene:
    def __init__(self, path):
        root = fbx.parse(path)
        self.objects = root.one("Objects")
        self.links = root.one("Connections").kids
        self.models = {m.props[0]: m for m in self.objects.all("Model")}
        self.parent = {c.props[1]: c.props[2] for c in self.links
                       if c.props[0] == "OO" and c.props[1] in self.models and c.props[2] in self.models}
        self.byname = {m.props[1]: i for i, m in self.models.items()}

    def rotation(self, mid, lcl=None):
        t = self.models[mid].table()
        r = euler(t.get("Lcl Rotation", [0, 0, 0]) if lcl is None else lcl)
        return euler(t.get("PreRotation", [0, 0, 0])) @ r @ euler(t.get("PostRotation", [0, 0, 0])).T

    def position(self, mid):
        return np.array(self.models[mid].table().get("Lcl Translation", [0, 0, 0]), float)

    def world(self, mid):
        m = np.eye(4)
        m[:3, :3] = self.rotation(mid)
        m[:3, 3] = self.position(mid)
        return self.world(self.parent[mid]) @ m if mid in self.parent else m

    def sources(self, dst, kind):
        return [c.props[1] for c in self.links if c.props[2] == dst and c.props[0] == kind]


def skeleton(scene):
    """أسماء العظام بترتيب يسبق فيه الأب أبناءه"""
    names = []

    def walk(mid):
        names.append(scene.models[mid].props[1])
        if names[-1] == "Bip01 Head":
            return
        for child, par in scene.parent.items():
            if par == mid and scene.models[child].props[2] in ("LimbNode", "Root"):
                walk(child)

    walk(scene.byname["Bip01"])
    return names


def character(name, bones):
    base = f"{SRC}/Avatars/Adults/{name}"
    sc = Scene(f"{base}/Export/{name}.fbx")
    geo = sc.objects.one("Geometry")
    mesh = next(i for i, m in sc.models.items() if m.props[2] == "Mesh")
    raw = geo.one("Vertices").props[0].reshape(-1, 3)
    to_world = sc.world(mesh)
    t = sc.models[mesh].table()
    geom = np.eye(4)
    geom[:3, :3] = euler(t.get("GeometricRotation", [0, 0, 0]))
    geom[:3, 3] = t.get("GeometricTranslation", [0, 0, 0])
    to_world = to_world @ geom
    pos = raw @ to_world[:3, :3].T + to_world[:3, 3]

    # العظام وأوزانها
    n = len(bones)
    bind = [sc.world(sc.byname[b]) for b in bones]
    weights = [[] for _ in range(len(pos))]
    for cl in sc.objects.all("Deformer"):
        if cl.props[2] != "Cluster" or cl.one("Indexes") is None:
            continue
        bone = next(sc.models[s].props[1] for s in sc.sources(cl.props[0], "OO") if s in sc.models)
        if bone in bones:
            b = bones.index(bone)
            bind[b] = cl.one("TransformLink").props[0].reshape(4, 4).T
        else:
            mid = sc.byname[bone]
            while sc.models[mid].props[1] not in bones:
                mid = sc.parent[mid]
            b = bones.index(sc.models[mid].props[1])
        for v, w in zip(cl.one("Indexes").props[0], cl.one("Weights").props[0]):
            weights[v].append((float(w), b))
    ids = np.zeros((len(pos), 4), np.uint8)
    wts = np.zeros((len(pos), 4), np.uint8)
    arm = np.zeros((len(pos), 4), np.uint8)
    arm_bones = {i for i, b in enumerate(bones) if any(k in b for k in ("UpperArm", "Forearm", "Hand", "Finger"))}
    for v, lst in enumerate(weights):
        merged = {}
        for w, b in lst:
            merged[b] = merged.get(b, 0) + w
        lst = [(w, b) for b, w in merged.items()]
        lst = sorted(lst, reverse=True)[:4] or [(1.0, bones.index("Bip01 Pelvis"))]
        total = sum(w for w, _ in lst)
        q = [int(round(w / total * 255)) for w, _ in lst]
        q[0] += 255 - sum(q)
        for k, ((_, b), x) in enumerate(zip(lst, q)):
            ids[v, k], wts[v, k] = b, x
        arm[v, 0] = min(255, sum(x for (_, b), x in zip(lst, q) if b in arm_bones))

    pvi = geo.one("PolygonVertexIndex").props[0]
    nrm_layer = geo.one("LayerElementNormal")
    normals = nrm_layer.one("Normals").props[0].reshape(-1, 3)
    uv_layer = geo.one("LayerElementUV")
    uvs = uv_layer.one("UV").props[0].reshape(-1, 2)
    uvi = uv_layer.one("UVIndex").props[0]
    mats = geo.one("LayerElementMaterial").one("Materials").props[0]
    matnames = [next(m.props[1] for m in sc.objects.all("Material") if m.props[0] == s).lower()
                for s in sc.sources(mesh, "OO") if any(m.props[0] == s for m in sc.objects.all("Material"))]
    section_of = [1 if "head" in m else 2 if "opacity" in m else 0 for m in matnames]

    rot = to_world[:3, :3]
    sections = [({}, [], []) for _ in range(3)]  # (فهرس الرؤوس، بيانات، مثلثات)
    poly, p = [], 0
    for i, vi in enumerate(pvi):
        v = int(vi if vi >= 0 else -vi - 1)
        poly.append((v, i))
        if vi < 0:
            index, data, tris = sections[section_of[mats[p] if len(mats) > 1 else mats[0]]]
            out = []
            for v, i in poly:
                nn = rot @ normals[i]
                nn = nn / (np.linalg.norm(nn) or 1)
                uv = uvs[uvi[i]]
                key = (v, int(uvi[i]), *np.round(nn, 2))
                if key not in index:
                    index[key] = len(data)
                    data.append(struct.pack("<3f3f2f4B4B4B", *(pos[v] / 100), *nn, uv[0], 1 - uv[1], *ids[v], *wts[v], *arm[v]))
                out.append(index[key])
            for k in range(1, len(out) - 1):
                tris += [out[0], out[k], out[k + 1]]
            poly, p = [], p + 1

    # ملف المجسّم
    blob = bytearray(struct.pack("<i", n))
    parents = [bones.index(sc.models[sc.parent[sc.byname[b]]].props[1]) if i else -1 for i, b in enumerate(bones)]
    blob += np.array(parents, "<i4").tobytes()
    local = [np.linalg.inv(bind[parents[i]]) @ bind[i] if i else bind[0] for i in range(n)]
    blob += np.array([m[:3, 3] / 100 for m in local], "<f4").tobytes()
    blob += np.array([quat(m[:3, :3]) for m in local], "<f4").tobytes()
    inverse = []
    for m in bind:
        m = m.copy()
        m[:3, 3] /= 100
        inverse.append(np.linalg.inv(m)[:3, :].reshape(-1))
    blob += np.array(inverse, "<f4").tobytes()
    for _, data, tris in sections:
        assert len(data) < 65536
        blob += struct.pack("<ii", len(data), len(tris)) + b"".join(data) + np.array(tris, "<u2").tobytes()
    idx = CHARS.index(name)
    open(f"{OUT}/{idx}.bin", "wb").write(blob)

    # الصور
    tex = f"{base}/Textures"

    def find(suffix):
        return glob.glob(f"{tex}/*_{suffix}.tga")[0]

    for part in ("body", "head"):
        Image.open(find(f"{part}_color")).convert("RGB").resize((1024, 1024), Image.LANCZOS) \
            .save(f"{OUT}/{idx}_{part}.jpg", quality=92)
        Image.open(find(f"{part}_normal")).convert("RGB").resize((512, 512), Image.LANCZOS) \
            .save(f"{OUT}/{idx}_{part}_n.jpg", quality=92)
    hair = Image.open(find("opacity_color")).convert("RGBA").resize((512, 512), Image.LANCZOS) \
        if glob.glob(f"{tex}/*_opacity_color.tga") else Image.new("RGBA", (4, 4))
    hair \
        .save(f"{OUT}/{idx}_hair.png", optimize=True)

    # صورة صغيرة لشاشة اختيار الشخصية
    print(name, "رؤوس", [len(s[1]) for s in sections], "مثلثات", sum(len(s[2]) for s in sections) // 3,
          "ارتفاع", round(float(pos[:, 1].max() / 100), 2))


def clip(path, bones, seconds, blend):
    sc = Scene(path)
    nodes = {m.props[0]: m for m in sc.objects.all("AnimationCurveNode")}
    curves = {c.props[0]: c for c in sc.objects.all("AnimationCurve")}
    target, series = {}, {}
    for c in sc.links:
        if c.props[0] == "OP" and c.props[1] in nodes and c.props[2] in sc.models:
            target[c.props[1]] = (c.props[2], c.props[3])
    for c in sc.links:
        if c.props[0] == "OP" and c.props[1] in curves and c.props[2] in target:
            cv = curves[c.props[1]]
            mid, prop = target[c.props[2]]
            series[(mid, prop, "XYZ".index(c.props[3][-1]))] = (
                cv.one("KeyTime").props[0] / 46186158000, cv.one("KeyValueFloat").props[0].astype(float))
    start = min(s[0][0] for s in series.values())
    length = max(s[0][-1] for s in series.values()) - start
    frames = int(round(min(seconds, length) * 30)) + 1
    times = start + np.arange(frames) / 30

    def sample(mid, prop, default):
        cols = []
        for a in range(3):
            s = series.get((mid, prop, a))
            if s is None:
                cols.append(np.full(frames, default[a]))
            else:
                v = np.degrees(np.unwrap(np.radians(s[1]))) if prop == "Lcl Rotation" else s[1]
                cols.append(np.interp(times, s[0], v))
        return np.stack(cols, 1)

    root = sc.byname["Bip01"]
    travel = sample(root, "Lcl Translation", sc.position(root))
    quats = np.zeros((frames, len(bones), 4))
    for b, name in enumerate(bones):
        mid = sc.byname.get(name)
        if mid is None:
            quats[:, b] = [0, 0, 0, 1]
            continue
        lcl = sample(mid, "Lcl Rotation", sc.models[mid].table().get("Lcl Rotation", [0, 0, 0]))
        for f in range(frames):
            quats[f, b] = quat(sc.rotation(mid, lcl[f]))
    speed = float((travel[-1, 2] - travel[0, 2]) / 100 / ((frames - 1) / 30))
    # نشيل التقدّم الأفقي ونبقي تمايل الجسم وارتفاعه
    travel[:, 2] -= np.linspace(travel[0, 2], travel[-1, 2], frames)
    travel[:, 0] -= np.linspace(travel[0, 0], travel[-1, 0], frames)
    for f in range(1, frames):
        flip = np.sum(quats[f] * quats[f - 1], 1) < 0
        quats[f, flip] *= -1
    if blend:  # نهاية ناعمة ترجع للبداية
        k = min(20, frames // 3)
        for j in range(k):
            f, a = frames - k + j, (j + 1) / (k + 1)
            first = quats[0].copy()
            first[np.sum(first * quats[f], 1) < 0] *= -1
            q = quats[f] * (1 - a) + first * a
            quats[f] = q / np.linalg.norm(q, axis=1, keepdims=True)
            travel[f] = travel[f] * (1 - a) + travel[0] * a
    out = bytearray(struct.pack("<if", frames, speed if "walk" in path or "run" in path else 0.0))
    for f in range(frames):
        out += (travel[f] / 100).astype("<f4").tobytes()
        out += np.round(quats[f] * 32767).astype("<i2").tobytes()
    print("  حركة", os.path.basename(path), frames, "إطار، سرعة", round(speed, 2))
    return bytes(out)


os.makedirs(OUT, exist_ok=True)
bones = skeleton(Scene(f"{SRC}/Avatars/Adults/{CHARS[0]}/Export/{CHARS[0]}.fbx"))
print(len(bones), "عظمة")
for name in CHARS:
    character(name, bones)
for g in "mf":
    blob = bytearray(struct.pack("<ii", len(CLIPS), len(bones)))
    for pattern, seconds, blend in CLIPS:
        kind, file = pattern.format(g).split("/")
        blob += clip(f"{SRC}/Animations/all_animations_max_motextr_{kind}/{file}.max.fbx", bones, seconds, blend)
    open(f"{OUT}/anim_{g}.bin", "wb").write(blob)
with open(f"{OUT}/bones.txt", "w") as f:
    f.write("\n".join(bones) + "\n")
