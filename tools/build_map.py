#!/usr/bin/env python3
"""يولّد app/src/main/assets/map.txt من بيانات Natural Earth (ملكية عامة).
الاستعمال من جذر المشروع: python3 tools/build_map.py <مجلد geojson>"""
import json, sys

src = sys.argv[1]
NAMES = ["Damascus", "Rif Dimashq", "Quneitra", "Dar`a", "As Suwayda'", "Homs (Hims)", "Hamah",
         "Tartus", "Lattakia", "Idlib", "Aleppo", "Ar Raqqah", "Hasaka (Al Haksa)", "Dayr Az Zawr"]

def load(name):
    with open(f"{src}/{name}.geojson", encoding="utf-8") as f:
        return json.load(f)["features"]

def rings(geom):
    polys = [geom["coordinates"]] if geom["type"] == "Polygon" else geom["coordinates"]
    return [p[0] for p in polys]

def simplify(pts, eps):
    """Douglas-Peucker"""
    keep = {0, len(pts) - 1}
    stack = [(0, len(pts) - 1)]
    while stack:
        a, b = stack.pop()
        (x0, y0), (x1, y1) = pts[a], pts[b]
        dx, dy = x1 - x0, y1 - y0
        n = dx * dx + dy * dy
        best, far = eps, -1
        for i in range(a + 1, b):
            x, y = pts[i]
            t = max(0, min(1, ((x - x0) * dx + (y - y0) * dy) / n)) if n else 0
            d = ((x - x0 - t * dx) ** 2 + (y - y0 - t * dy) ** 2) ** .5
            if d > best:
                best, far = d, i
        if far >= 0:
            keep.add(far)
            stack += [(a, far), (far, b)]
    return [pts[i] for i in sorted(keep)]

def inside(x, y, ring):
    hit = False
    for i in range(len(ring)):
        (x0, y0), (x1, y1) = ring[i], ring[i - 1]
        if (y0 > y) != (y1 > y) and x < (x1 - x0) * (y - y0) / (y1 - y0) + x0:
            hit = not hit
    return hit

shapes = [[] for _ in NAMES]
for f in load("ne_10m_admin_1_states_provinces"):
    p = f["properties"]
    if p.get("admin") != "Syria":
        continue
    name = "Quneitra" if p["name"] == "UNDOF" else p["name"]
    shapes[NAMES.index(name)] += rings(f["geometry"])
# الجولان من القنيطرة (قرار مجلس الأمن 497)
for f in load("ne_10m_admin_0_disputed_areas"):
    p = f["properties"]
    if any("Golan" in str(v) for v in p.values()):
        shapes[2] += rings(f["geometry"])

# مراكز ومدن معروفة (مواقعها تقريبية)
TOWNS = {
    0: [("دمشق", 36.298, 33.510), ("المزة", 36.25, 33.50)],
    1: [("يبرود", 36.66, 33.97), ("الزبداني", 36.10, 33.72), ("معلولا", 36.55, 33.84), ("صيدنايا", 36.37, 33.70), ("دوما", 36.40, 33.57), ("النبك", 36.73, 34.02)],
    2: [("القنيطرة", 35.82, 33.12), ("خان أرنبة", 35.89, 33.18), ("فيق", 35.70, 32.78), ("مجدل شمس", 35.77, 33.27)],
    3: [("درعا", 36.10, 32.62), ("بصرى الشام", 36.48, 32.52), ("نوى", 36.04, 32.89), ("إزرع", 36.25, 32.87)],
    4: [("السويداء", 36.57, 32.71), ("شهبا", 36.63, 32.85), ("صلخد", 36.71, 32.49)],
    5: [("حمص", 36.72, 34.73), ("تدمر", 38.28, 34.55), ("القصير", 36.58, 34.51), ("الرستن", 36.73, 34.93)],
    6: [("حماة", 36.75, 35.13), ("السلمية", 37.05, 35.01), ("مصياف", 36.34, 35.07), ("محردة", 36.57, 35.25)],
    7: [("طرطوس", 35.89, 34.89), ("بانياس", 35.95, 35.18), ("صافيتا", 36.12, 34.82), ("أرواد", 35.86, 34.86)],
    8: [("اللاذقية", 35.79, 35.53), ("جبلة", 35.93, 35.36), ("القرداحة", 36.06, 35.46), ("الحفة", 36.04, 35.60)],
    9: [("إدلب", 36.63, 35.93), ("معرة النعمان", 36.68, 35.65), ("أريحا", 36.61, 35.81), ("جسر الشغور", 36.32, 35.81)],
    10: [("حلب", 37.16, 36.21), ("منبج", 37.95, 36.53), ("أعزاز", 37.05, 36.59), ("الباب", 37.52, 36.37), ("عفرين", 36.87, 36.51), ("عين العرب", 38.35, 36.85)],
    11: [("الرقة", 39.01, 35.95), ("الثورة", 38.55, 35.84), ("تل أبيض", 38.95, 36.69)],
    12: [("الحسكة", 40.75, 36.50), ("القامشلي", 41.22, 37.03), ("رأس العين", 40.07, 36.85), ("المالكية", 42.14, 37.17)],
    13: [("دير الزور", 40.14, 35.34), ("الميادين", 40.45, 35.02), ("البوكمال", 40.92, 34.45)],
}

out = []
for g, rs in enumerate(shapes):
    assert rs, NAMES[g]
    for r in rs:
        eps = 0.003 if g in (0, 2, 7) else 0.008
        r = r[:-1] if r[0] == r[-1] else r
        half = len(r) // 2
        s = simplify(r[:half + 1], eps)[:-1] + simplify(r[half:] + r[:1], eps)[:-1]
        out.append(f"G|{g}|" + " ".join(f"{x:.4f} {y:.4f}" for x, y in s))
for g, towns in TOWNS.items():
    for name, x, y in towns:
        ok = any(inside(x, y, r) for r in shapes[g])
        if not ok and name != "أرواد":  # أرواد جزيرة
            print("خارج حدود المحافظة، انحذفت:", NAMES[g], name, file=sys.stderr)
            continue
        out.append(f"C|{g}|{x} {y}|{name}")

with open("app/src/main/assets/map.txt", "w", encoding="utf-8") as f:
    f.write("\n".join(out) + "\n")
