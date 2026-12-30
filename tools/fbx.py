"""قارئ صغير لصيغة FBX الثنائية"""
import struct
import zlib
import numpy as np


class Node:
    def __init__(self, name, props, kids):
        self.name, self.props, self.kids = name, props, kids

    def all(self, name):
        return [k for k in self.kids if k.name == name]

    def one(self, name):
        for k in self.kids:
            if k.name == name:
                return k
        return None

    def table(self):
        """خصائص Properties70"""
        p = self.one("Properties70")
        return {} if p is None else {k.props[0]: k.props[4:] for k in p.kids}


def parse(path):
    data = open(path, "rb").read()
    assert data.startswith(b"Kaydara FBX Binary")
    wide = struct.unpack_from("<I", data, 23)[0] >= 7500
    head, hsize = ("<QQQ", 24) if wide else ("<III", 12)
    arrays = {"f": "<f4", "d": "<f8", "l": "<i8", "i": "<i4", "b": "i1"}
    scalars = {"Y": "<h", "C": "<?", "I": "<i", "F": "<f", "D": "<d", "L": "<q"}

    def node(o):
        end, count, _ = struct.unpack_from(head, data, o)
        o += hsize
        n = data[o]
        name = data[o + 1:o + 1 + n].decode()
        o += 1 + n
        if end == 0:
            return None, o
        props = []
        for _ in range(count):
            t = chr(data[o])
            o += 1
            if t in scalars:
                props.append(struct.unpack_from(scalars[t], data, o)[0])
                o += struct.calcsize(scalars[t])
            elif t in "SR":
                k = struct.unpack_from("<I", data, o)[0]
                raw = data[o + 4:o + 4 + k]
                props.append(raw.split(b"\x00\x01")[0].decode("utf-8", "replace") if t == "S" else raw)
                o += 4 + k
            else:
                length, enc, size = struct.unpack_from("<III", data, o)
                raw = data[o + 12:o + 12 + size]
                props.append(np.frombuffer(zlib.decompress(raw) if enc else raw, arrays[t], length))
                o += 12 + size
        kids = []
        while o < end:
            k, o = node(o)
            if k is None:
                break
            kids.append(k)
        return Node(name, props, kids), end

    o, top = 27, []
    while o < len(data) - hsize:
        n, o = node(o)
        if n is None:
            break
        top.append(n)
    return Node("", [], top)
