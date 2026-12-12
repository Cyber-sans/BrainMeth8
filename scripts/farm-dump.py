#!/usr/bin/env python3
"""Print a block-by-block map of part of the world, layer by layer, read straight
from the region files (no mods or WorldEdit needed). Run `save-all flush` first.

  scripts/farm-dump.py WORLD_DIR X1 Y1 Z1 X2 Y2 Z2

Each layer is a grid seen from above: north (negative Z) at the top, west on the
left. A '*' marks air that has block light above 0 (mobs cannot spawn there)."""
import math, struct, sys, zlib
from pathlib import Path

def nbt(buf, i, t):
    if t == 1: return struct.unpack_from(">b", buf, i)[0], i + 1
    if t == 2: return struct.unpack_from(">h", buf, i)[0], i + 2
    if t == 3: return struct.unpack_from(">i", buf, i)[0], i + 4
    if t == 4: return struct.unpack_from(">q", buf, i)[0], i + 8
    if t == 5: return struct.unpack_from(">f", buf, i)[0], i + 4
    if t == 6: return struct.unpack_from(">d", buf, i)[0], i + 8
    if t == 7:
        n = struct.unpack_from(">i", buf, i)[0]; i += 4
        return buf[i:i + n], i + n
    if t == 8:
        n = struct.unpack_from(">H", buf, i)[0]; i += 2
        return buf[i:i + n].decode("utf-8", "replace"), i + n
    if t == 9:
        et = buf[i]; n = struct.unpack_from(">i", buf, i + 1)[0]; i += 5
        out = []
        for _ in range(n):
            v, i = nbt(buf, i, et); out.append(v)
        return out, i
    if t == 10:
        out = {}
        while True:
            et = buf[i]; i += 1
            if et == 0: return out, i
            n = struct.unpack_from(">H", buf, i)[0]; i += 2
            name = buf[i:i + n].decode("utf-8", "replace"); i += n
            out[name], i = nbt(buf, i, et)
    if t == 11:
        n = struct.unpack_from(">i", buf, i)[0]; i += 4
        return list(struct.unpack_from(">%di" % n, buf, i)), i + 4 * n
    if t == 12:
        n = struct.unpack_from(">i", buf, i)[0]; i += 4
        return list(struct.unpack_from(">%dq" % n, buf, i)), i + 8 * n
    raise ValueError("bad NBT tag %d" % t)

def read_chunk(region_dir, cx, cz, cache={}):
    key = (cx, cz)
    if key in cache: return cache[key]
    path = region_dir / ("r.%d.%d.mca" % (cx >> 5, cz >> 5))
    sections = {}
    if path.exists():
        data = path.read_bytes()
        loc = struct.unpack_from(">I", data, 4 * ((cx & 31) + (cz & 31) * 32))[0]
        if loc:
            off = (loc >> 8) * 4096
            length, comp = struct.unpack_from(">IB", data, off)
            raw = data[off + 5: off + 4 + length]
            raw = zlib.decompress(raw) if comp == 2 else raw
            root, _ = nbt(raw, 3 + struct.unpack_from(">H", raw, 1)[0], 10)
            for s in root.get("sections", []):
                sections[s["Y"]] = s
    cache[key] = sections
    return sections

def block_at(region_dir, x, y, z):
    sec = read_chunk(region_dir, x >> 4, z >> 4).get(y >> 4)
    if not sec: return {"Name": "?"}, None
    idx = ((y & 15) << 8) | ((z & 15) << 4) | (x & 15)
    bs = sec.get("block_states", {})
    pal = bs.get("palette", [{"Name": "minecraft:air"}])
    if len(pal) == 1 or "data" not in bs:
        state = pal[0]
    else:
        bits = max(4, math.ceil(math.log2(len(pal))))
        per = 64 // bits
        word = bs["data"][idx // per] & 0xFFFFFFFFFFFFFFFF
        state = pal[(word >> ((idx % per) * bits)) & ((1 << bits) - 1)]
    light = sec.get("BlockLight")
    lv = None
    if light:
        b = light[idx >> 1] & 0xFF
        lv = (b >> 4) if idx & 1 else (b & 15)
    return state, lv

FIXED = {"air": ".", "cave_air": ".", "water": "~", "campfire": "F", "soul_campfire": "F",
         "hopper": "H", "chest": "C", "torch": "T", "wall_torch": "T", "glass": "G",
         "ladder": "L", "scaffolding": "L", "?": "?"}

def main():
    world = Path(sys.argv[1]); x1, y1, z1, x2, y2, z2 = map(int, sys.argv[2:8])
    region = world / "region"
    legend, used = {}, set(FIXED.values()) | {"*", "#", "O", "t", "_", "^", "c"}
    pool = iter("abdeghijkmnpqrsuvwxyzABDEIJKMNPQRSUVWXYZ0123456789")
    def sym(state):
        name = state["Name"].split(":")[-1]
        props = state.get("Properties", {})
        if name in FIXED: return FIXED[name]
        if name.endswith("_carpet"): legend["c"] = "carpet"; return "c"
        if name.endswith("_trapdoor"):
            s = "O" if props.get("open") == "true" else "t"
            legend[s] = "trapdoor, open" if s == "O" else "trapdoor, closed"; return s
        if name.endswith("_slab"):
            s = {"bottom": "_", "top": "^"}.get(props.get("type"), "#")
            legend[s] = {"_": "bottom slab", "^": "top slab", "#": "solid block"}[s]; return s
        if name in ("deepslate", "cobbled_deepslate", "stone", "tuff", "cobblestone", "andesite",
                    "diorite", "granite", "dirt", "gravel", "calcite", "smooth_basalt", "polished_deepslate"):
            legend["#"] = "stone-type solid (deepslate, tuff, stone, dirt...)"; return "#"
        for k, v in legend.items():
            if v == name: return k
        s = next(pool); legend[s] = name; return s
    lo, hi = min(y1, y2), max(y1, y2)
    xs = range(min(x1, x2), max(x1, x2) + 1); zs = range(min(z1, z2), max(z1, z2) + 1)
    for y in range(hi, lo - 1, -1):
        rows = []
        for z in zs:
            row = ""
            for x in xs:
                st, lv = block_at(region, x, y, z)
                s = sym(st)
                if s == "." and lv: s = "*"
                row += s
            rows.append("%5d %s" % (z, row))
        if all(set(r[6:]) <= {"#"} for r in rows): print("Y %d: all solid" % y); continue
        print("Y %d  (X %d..%d left to right)" % (y, xs[0], xs[-1]))
        print("\n".join(rows))
    print("\nLegend: . air  * lit air  ~ water  F campfire  H hopper  C chest  T torch  G glass  L ladder")
    for k, v in sorted(legend.items()): print("  %s %s" % (k, v))

main()
