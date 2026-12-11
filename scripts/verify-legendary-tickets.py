#!/usr/bin/env python3
"""Check Legendary Tickets: one hidden tick advancement per listed achievement,
gated by #enabled bm_tickets, rewarding a function that gives the right count."""
import json
from pathlib import Path
root = Path(__file__).resolve().parents[1] / "rules/brainmeth-rules"
data = root / "data/brainmeth"
tickets = json.loads((root / "LEGENDARY_TICKETS.json").read_text())
assert len(tickets) == 21 and sum(t["tickets"] for t in tickets) == 31
assert "minecraft:adventure/kill_all_mobs" in {t["advancement"] for t in tickets}
assert "deeperdarker:main/kill_warden" not in {t["advancement"] for t in tickets}  # farmable
give = (data / "function/tickets/give.mcfunction").read_text()
assert give.count("\ngive @s bountiful:bounty[") == 1
for part in ('bountiful:objects=[]', 'rarity:"RARE"', 'mystery_legendary', 'logicName:"minecraft:command"'):
    assert part in give, part
assert "scoreboard objectives add bm_tickets dummy" in (data / "function/load.mcfunction").read_text()
files = {p.stem for p in (data / "advancement/tickets").glob("*.json")}
assert files == {t["key"] for t in tickets}, files
for t in tickets:
    adv = json.loads((data / f"advancement/tickets/{t['key']}.json").read_text())
    assert "display" not in adv  # hidden: no new achievements shown to players
    gate, prop = adv["criteria"]["earned"]["conditions"]["player"]
    assert adv["criteria"]["earned"]["trigger"] == "minecraft:tick"
    assert gate["value"]["target"]["name"] == "#enabled" and gate["range"] == {"min": 1}
    assert prop["predicate"]["type_specific"]["advancements"] == {t["advancement"]: True}
    assert adv["rewards"] == {"function": f"brainmeth:tickets/earned/{t['key']}"}
    fn = (data / f"function/tickets/earned/{t['key']}.mcfunction").read_text()
    assert fn.count("function brainmeth:tickets/give\n") == t["tickets"], t
print("Legendary Tickets verified: 21 achievements, 31 tickets, gated by #enabled bm_tickets.")
