#!/usr/bin/env python3
"""Find duplicated loot. Read-only: it never writes to the world.

  scripts/dupe-scan.py WORLD_DIR [--since "2026-12-15 10:00"] [--json out.json]

Run `save-all flush` first so the files on disk are current.

What it looks at:
  * every player's inventory and ender chest (world/playerdata)
  * every container block (chests, barrels, shulkers, hoppers...) in chunks
    saved since --since, in all dimensions
  * every entity holding items in those chunks (chest boats/minecarts,
    donkeys, item frames, dropped items...)
Shulker boxes and bundles are opened and searched too, however deeply nested.

What it reports:
  1. every Creative Potion and where it is
  2. shulker boxes that are exact copies of each other (same contents, slot for
     slot), which is what the shulker trick produces
  3. enchanted or named single items that are exact copies (same enchantments,
     same wear), which is what middle-click cloning produces
--json writes every finding with its exact location, for a later clean-up step.
"""
import argparse, gzip, json, struct, time, zlib
from collections import Counter, defaultdict
from concurrent.futures import ProcessPoolExecutor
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
        return list(buf[i:i + n]), i + n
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


def root_tag(raw):
    return nbt(raw, 3 + struct.unpack_from(">H", raw, 1)[0], 10)[0]


# ---- items ---------------------------------------------------------------

def is_item(v):
    return isinstance(v, dict) and isinstance(v.get("id"), str)

def count_of(item):
    return item.get("count", item.get("Count", 1))

def walk(item, where):
    """Yield (item, where) for the item and everything nested inside it."""
    yield item, where
    comps = item.get("components", {})
    inside = where + " > " + item["id"].split(":")[-1]
    for entry in comps.get("minecraft:container", []):
        if is_item(entry.get("item")): yield from walk(entry["item"], inside)
    for sub in comps.get("minecraft:bundle_contents", []):
        if is_item(sub): yield from walk(sub, inside)

def items_in(holder):
    """Item stacks directly held by a block entity, entity or player."""
    for key in ("Items", "Inventory", "EnderItems", "ArmorItems", "HandItems"):
        for v in holder.get(key, []) if isinstance(holder.get(key), list) else []:
            if is_item(v): yield key, v
    for key in ("Item", "item", "RecordItem", "Book", "body_armor_item", "SaddleItem"):
        if is_item(holder.get(key)): yield key, holder[key]

def signature(item):
    return json.dumps({"id": item["id"], "components": item.get("components", {})},
                      sort_keys=True, default=str)

def potion_kind(item):
    data = item.get("components", {}).get("minecraft:custom_data", {})
    return data.get("brainmeth_reward") if isinstance(data, dict) else None

COPYABLE = ("minecraft:enchantments", "minecraft:stored_enchantments", "minecraft:custom_name",
            "minecraft:trim", "minecraft:damage")

def summary(item):
    c = Counter()
    for entry in item.get("components", {}).get("minecraft:container", []):
        sub = entry.get("item", {})
        if is_item(sub): c[sub["id"].split(":")[-1]] += count_of(sub)
    return ", ".join("%d %s" % (n, k) for k, n in c.most_common(6)) + (" ..." if len(c) > 6 else "")


# ---- world files -----------------------------------------------------------

def dimensions(world):
    dims = {"overworld": world, "nether": world / "DIM-1", "end": world / "DIM1"}
    for d in (world / "dimensions").glob("*/*"):
        if d.is_dir(): dims["%s:%s" % (d.parent.name, d.name)] = d
    return {k: v for k, v in dims.items() if (v / "region").is_dir() or (v / "entities").is_dir()}

def scan_region(args):
    """One .mca file -> list of (where, slot, item). Runs in a worker process."""
    path, dim, kind, since = args
    out = []
    try: data = Path(path).read_bytes()
    except OSError: return out
    if len(data) < 8192: return out
    for n in range(1024):
        loc = struct.unpack_from(">I", data, 4 * n)[0]
        if not loc or struct.unpack_from(">I", data, 4096 + 4 * n)[0] < since: continue
        off = (loc >> 8) * 4096
        try:
            length, comp = struct.unpack_from(">IB", data, off)
            raw = data[off + 5: off + 4 + length]
            raw = zlib.decompress(raw) if comp == 2 else gzip.decompress(raw) if comp == 1 else raw
        except Exception:
            continue
        if b"Item" not in raw and b"item" not in raw: continue  # no containers here
        try: root = root_tag(raw)
        except Exception: continue
        holders = root.get("block_entities", []) if kind == "region" else root.get("Entities", [])
        for h in holders:
            if not isinstance(h, dict): continue
            if kind == "region":
                pos = "%d %d %d" % (h.get("x", 0), h.get("y", 0), h.get("z", 0))
            else:
                p = h.get("Pos", [0, 0, 0]); pos = "%d %d %d" % tuple(int(v // 1) for v in p)
            where = "%s %s %s" % (dim, pos, h.get("id", "?").split(":")[-1])
            for slot, item in items_in(h):
                out.append((where, slot, item))
            # Entities can ride others (e.g. a chest boat with a passenger).
            for rider in h.get("Passengers", []) if kind == "entities" else []:
                if isinstance(rider, dict):
                    for slot, item in items_in(rider):
                        out.append((where + " passenger " + rider.get("id", "?").split(":")[-1], slot, item))
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("world")
    ap.add_argument("--since", help='local time, e.g. "2026-12-15 10:00"; default: all chunks')
    ap.add_argument("--json")
    ap.add_argument("--min-copies", type=int, default=3,
                    help="how many identical enchanted items count as suspicious (default 3)")
    a = ap.parse_args()
    world = Path(a.world)
    since = int(time.mktime(time.strptime(a.since, "%Y-%m-%d %H:%M"))) if a.since else 0

    names = {}
    for cache in (world.parent / "usercache.json", world / "usercache.json"):
        if cache.exists():
            names.update({u["uuid"]: u["name"] for u in json.loads(cache.read_text())})

    found = []  # (where, slot, item) for every top-level stack
    for f in sorted((world / "playerdata").glob("*.dat")):
        try: p = root_tag(gzip.decompress(f.read_bytes()))
        except Exception: continue
        who = names.get(f.stem, f.stem)
        for slot, item in items_in(p):
            found.append(("player %s %s" % (who, "ender chest" if slot == "EnderItems" else "inventory"), slot, item))

    jobs = []
    for dim, d in dimensions(world).items():
        for kind in ("region", "entities"):
            for f in (d / kind).glob("r.*.mca"):
                if f.stat().st_mtime >= since:
                    jobs.append((str(f), dim, kind, since))
    t0 = time.time()
    with ProcessPoolExecutor() as pool:
        for part in pool.map(scan_region, jobs, chunksize=4):
            found.extend(part)
    print("Scanned %d region files and %d player files in %.0fs%s.\n" % (
        len(jobs), len(list((world / "playerdata").glob("*.dat"))), time.time() - t0,
        " (chunks saved since %s)" % a.since if a.since else ""))

    potions = Counter()
    shulkers = defaultdict(list)
    copies = defaultdict(list)
    for where, slot, top in found:
        for item, place in walk(top, where):
            if potion_kind(item) == "potion_creative":
                potions[place] += count_of(item)
            comps = item.get("components", {})
            if item["id"].endswith("shulker_box") and comps.get("minecraft:container"):
                shulkers[signature(item)].append((place, item))
            elif count_of(item) == 1 and any(k in comps for k in COPYABLE) \
                    and not item["id"].endswith("shulker_box"):
                copies[signature(item)].append((place, item))

    print("== 1. Creative Potions: %d" % sum(potions.values()))
    for place, n in potions.most_common():
        print("  %4d  %s" % (n, place))

    dup_shulkers = sorted(((s, v) for s, v in shulkers.items() if len(v) >= 2), key=lambda sv: -len(sv[1]))
    print("\n== 2. Identical filled shulker boxes: %d groups, %d boxes" % (
        len(dup_shulkers), sum(len(v) for _, v in dup_shulkers)))
    for _, v in dup_shulkers:
        print("  %d copies of %s holding: %s" % (len(v), v[0][1]["id"].split(":")[-1], summary(v[0][1])))
        for place, n in Counter(p for p, _ in v).most_common():
            print("      %3d  %s" % (n, place))

    dup_items = sorted(((s, v) for s, v in copies.items() if len(v) >= a.min_copies), key=lambda sv: -len(sv[1]))
    print("\n== 3. Identical enchanted/named items (%d+ copies): %d groups" % (a.min_copies, len(dup_items)))
    print("   (villager-traded enchanted books can legitimately match; judge those by numbers)")
    for _, v in dup_items:
        item = v[0][1]; comps = item.get("components", {})
        ench = comps.get("minecraft:enchantments", comps.get("minecraft:stored_enchantments", {}))
        ench = ench.get("levels", ench) if isinstance(ench, dict) else {}
        desc = ", ".join("%s %s" % (k.split(":")[-1], lv) for k, lv in ench.items()) if isinstance(ench, dict) else ""
        print("  %d copies of %s %s" % (len(v), item["id"].split(":")[-1], "(" + desc + ")" if desc else ""))
        for place, n in Counter(p for p, _ in v).most_common(8):
            print("      %3d  %s" % (n, place))

    if a.json:
        Path(a.json).write_text(json.dumps({
            "since": a.since,
            "creative_potions": [{"where": p, "count": n} for p, n in potions.most_common()],
            "shulker_groups": [{"copies": len(v), "contents": summary(v[0][1]), "item": v[0][1],
                                "where": [p for p, _ in v]} for _, v in dup_shulkers],
            "item_groups": [{"copies": len(v), "item": v[0][1], "where": [p for p, _ in v]}
                            for _, v in dup_items],
        }, indent=1, default=str))
        print("\nWrote %s" % a.json)


if __name__ == "__main__":
    main()
