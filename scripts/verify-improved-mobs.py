#!/usr/bin/env python3
"""Validate Improved Mobs 1.21.1 safety override and raised difficulty ceiling.

Disable destructiveness; scale +0.5/day to 200. Clamp levels above 200.
Great rebalance: 2.5x max health, less gear, no random neutral aggression.
Dec 2026: damage/speed/projectile/explosion scaling reaches its full value at 200; weapon chance 40%.
"""
from __future__ import annotations
import tomllib
from pathlib import Path

root = Path(__file__).resolve().parents[1]
with (root / "rules/server-config/improvedmobs/common.toml").open("rb") as f:
    cfg = tomllib.load(f)

assert set(cfg) == {"general", "features", "ai", "equipment"}, set(cfg)
assert cfg["general"] == {"Difficulty Increase": ["0;min(difficulty + 0.05, 200)", "200;min(difficulty, 200)" ]}
assert cfg["features"] == {"Feature Blacklist": ["BLOCKBREAK", "STEAL"]}, cfg["features"]
assert cfg["ai"] == {"TNT Block Destruction": False, "Neutral Aggressive Chance": "0.005"}, cfg["ai"]
eq = cfg["equipment"]
assert eq["Equipment Chance"] == "0.1 + min(difficulty * 0.3 / 200, 0.3)"
assert eq["Additional Equipment Chance"] == "0.2 + min(difficulty * 0.2 / 200, 0.2)"
assert eq["Enchanting Chance"] == "0.2 + min(difficulty * 0.2 / 200, 0.2)"
assert eq["Main Hand Item Chance"] == "0.1 + min(difficulty * 0.3 / 200, 0.3)"
assert eq["Enchanting Calc"][-1] == "200;random_integer(10, 20)"
# Dec 2026: mob gear never gets Thorns.
assert eq["Enchanting Blacklist"] == ["minecraft:thorns"], eq.get("Enchanting Blacklist")
import json as _json
attrs = _json.loads((root / "rules/brainmeth-rules/data/improvedmobs/improvedmobs/config/attributes.json").read_text())
assert attrs["attributes"]["minecraft:generic.max_health"] == {"operation": "add_multiplied_base", "value": "min(difficulty * 1.5 / 200, 1.5)"}
assert attrs["attributes"]["minecraft:generic.attack_damage"]["value"] == "min(difficulty * 3 / 200, 3)"
assert attrs["attributes"]["minecraft:generic.movement_speed"]["value"] == "min(difficulty * 0.1 / 200, 0.1)"
# No size changes: the scale modifier is removed entirely (upstream default is random(-0.1, 0.1)).
assert "minecraft:generic.scale" not in attrs["attributes"]
assert attrs["additional"]["PROJECTILE_DAMAGE_MULTIPLIER"] == "1 + min(difficulty * 2 / 200, 2)"
assert attrs["additional"]["EXPLOSION_DAMAGE_MULTIPLIER"] == "1 + min(difficulty * 2 / 200, 2)"
items = cfg["equipment"]["Item Use Blacklist"]
assert len(items) == len(set(items))
assert {
    "bigbrain:buckler",
    "minecraft:tnt",
    "minecraft:lava_bucket",
    "minecraft:flint_and_steel",
    "minecraft:fire_charge",
    "supplementaries:bomb",
    "supplementaries:bomb_blue",
} <= set(items)

entity_use = eq["Entity Item Use Blacklist"]
assert len(entity_use) == len(set(entity_use))
assert all(len(e.split(";")) == 2 for e in entity_use), entity_use
# Upstream defaults must survive (setting the key replaces them).
assert {
    "minecraft:skeleton;BOW",
    "minecraft:wither_skeleton;BOW",
    "minecraft:stray;BOW",
    "minecraft:illusioner;BOW",
    "minecraft:drowned;TRIDENT",
    "minecraft:piglin;CROSSBOW",
    "minecraft:pillager;CROSSBOW",
    "minecraft:snow_golem;minecraft:snowball",
} <= set(entity_use)
# Dec 2026: zombified piglins never throw splash or lingering potions.
assert {"minecraft:zombified_piglin;minecraft:splash_potion", "minecraft:zombified_piglin;minecraft:lingering_potion"} <= set(entity_use)

mods = (root / "pack/base-mods.txt").read_text()
assert "https://modrinth.com/mod/improved-mobs/version/bgyn3PYl" in mods
import json
sides = json.loads((root / "pack/side-overrides.json").read_text())
assert "improved-mobs" in sides["server"]
deploy = (root / "scripts/deploy.sh").read_text()
assert 'IMPROVED_MOBS_CONFIG_DEST="$DATA_DIR/config/improvedmobs/common.toml"' in deploy
assert 'cp "$IMPROVED_MOBS_CONFIG_SOURCE" "$IMPROVED_MOBS_CONFIG_DEST"' in deploy
print("Improved Mobs validated: 0.5/day growth; 200 ceiling; 2.5x health, 4x damage at cap; 40% weapons; 0.5% neutral aggro; destructive additions disabled; zombified piglins never throw potions; no Thorns on mob gear.")
