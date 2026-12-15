#!/usr/bin/env python3
"""Work out exactly what was copied with the Creative Potion. Read-only.

  scripts/dupe-trace.py SERVER_DATA_DIR [--day 2026-12-15] [--json out.json]

SERVER_DATA_DIR is the folder holding world/ and logs/ (e.g. prod-1211).

How it works:
  * the server log gives the moment each Creative Potion second started
    ("Creative Potion true Creative activated for NAME")
  * Creative placement doesn't use the item up, so every shulker box that
    player placed during one of those seconds is a copy
  * Ledger (world/ledger/ledger.db) logs every item taken out of or put into
    each placed copy, with its full item data, until the copy is broken
  * copied items = what was taken out of each copy minus what was put back in,
    plus the copy's shulker box itself
"""
import argparse, glob, gzip, json, re, sqlite3, time
from collections import Counter, defaultdict
from pathlib import Path

WINDOW_MS = 1500  # the Creative second is 20 ticks; allow for lag


def potion_seconds(logdir, day):
    stamp = time.strftime("%d%b%Y", time.strptime(day, "%Y-%m-%d"))
    acts = []
    for f in glob.glob(str(Path(logdir) / "*.log*")):
        opener = gzip.open if f.endswith(".gz") else open
        with opener(f, "rt", errors="replace") as fh:
            for line in fh:
                if "Creative Potion true Creative activated for" not in line or stamp not in line:
                    continue
                m = re.match(r"\[(\S+ [\d:]+)\.(\d+)\]", line)
                if not m: continue
                t = time.mktime(time.strptime(m.group(1), "%d%b%Y %H:%M:%S")) * 1000 + int(m.group(2))
                acts.append((int(t), line.split()[-1]))
    return sorted(set(acts))


def top_level(snbt):
    """id and count of the outermost item in an SNBT string (ignores nested items)."""
    out, depth, quoted, i = {}, 0, False, 0
    while i < len(snbt):
        ch = snbt[i]
        if quoted:
            if ch == "\\": i += 1
            elif ch == '"': quoted = False
        elif ch == '"': quoted = True
        elif ch in "{[": depth += 1
        elif ch in "}]": depth -= 1
        elif depth == 1 and (i == 0 or snbt[i - 1] in "{,") :
            m = re.match(r'count:(\d+)', snbt[i:])
            if m: out["count"] = int(m.group(1))
            m = re.match(r'id:"([^"]+)"', snbt[i:])
            if m: out["id"] = m.group(1)
        i += 1
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("data_dir")
    ap.add_argument("--day", default=time.strftime("%Y-%m-%d"))
    ap.add_argument("--json")
    a = ap.parse_args()
    data = Path(a.data_dir)

    acts = potion_seconds(data / "logs", a.day)
    if not acts:
        print("No Creative Potion uses found in the logs for", a.day); return
    by_player = defaultdict(list)
    for t, who in acts: by_player[who].append(t)
    print("%d potion seconds on %s, %s to %s: %s" % (
        len(acts), a.day, time.strftime("%H:%M", time.localtime(acts[0][0] / 1000)),
        time.strftime("%H:%M", time.localtime(acts[-1][0] / 1000)),
        ", ".join("%s %d" % (w, len(ts)) for w, ts in by_player.items())))

    db = sqlite3.connect("file:%s?mode=ro" % (data / "world" / "ledger" / "ledger.db"), uri=True)
    start = acts[0][0] - 60000
    events = db.execute(
        "select timestamp, player_name, action_type, pos_x, pos_y, pos_z, world, block_state, extra_data "
        "from logs where timestamp >= ? order by timestamp, id", (start,)).fetchall()
    at = defaultdict(list)
    for e in events: at[(e[6], e[3], e[4], e[5])].append(e)

    def during(t, who, width=WINDOW_MS):
        return any(s <= t <= s + width for s in by_player.get(who, ()))

    placed = [e for e in events if e[2] == "BLOCK_PLACE" and "shulker_box" in (e[7] or "")]
    copies = [e for e in placed if during(e[0], e[1])]
    late = sum(1 for e in placed if not during(e[0], e[1]) and during(e[0], e[1], 3000))
    print("%d shulkers placed during potion seconds (%d more placed 1.5-3s after one, not counted)\n"
          % (len(copies), late))

    totals = defaultdict(Counter)     # player -> item id -> count
    exact = defaultdict(Counter)      # player -> full item SNBT -> count (items with components)
    unbroken, unparsed = 0, 0
    for p in copies:
        who = p[1]
        box = re.search(r"\{([^}]+)\}", p[7]).group(1)
        totals[who][box] += 1
        broke = False
        for e in at[(p[6], p[3], p[4], p[5])]:
            if e[0] < p[0] or e is p: continue
            if e[2] in ("BLOCK_BREAK", "BLOCK_PLACE"):
                broke = True; break
            if e[2] != "CONTAINER_TRANSACTION" or not e[8] or "|" not in e[8]: continue
            kind, snbt = e[8].split("|", 1)
            sign = 1 if kind == "REMOVED" else -1
            item = top_level(snbt)
            if "id" not in item: unparsed += 1; continue
            totals[who][item["id"]] += sign * item.get("count", 1)
            if snbt.startswith("{components:"):
                exact[who][snbt] += sign
        unbroken += not broke

    for who, items in totals.items():
        n = sum(1 for p in copies if p[1] == who)
        print("== %s: %d copied shulkers. Copied items:" % (who, n))
        for item, count in sorted(items.items(), key=lambda kv: -kv[1]):
            if count > 0: print("  %7d  %s" % (count, item))
        print()
    if unbroken: print("%d copies were never broken: they may still be standing in the world." % unbroken)
    if unparsed: print("%d log entries couldn't be read." % unparsed)

    if a.json:
        Path(a.json).write_text(json.dumps({
            "day": a.day, "potion_seconds": acts,
            "copies": [{"time": p[0], "player": p[1], "world": p[6], "pos": p[3:6]} for p in copies],
            "totals": {w: {k: v for k, v in c.items() if v > 0} for w, c in totals.items()},
            "exact_items": {w: {k: v for k, v in c.items() if v > 0} for w, c in exact.items()},
        }, indent=1))
        print("Wrote", a.json)


if __name__ == "__main__":
    main()
