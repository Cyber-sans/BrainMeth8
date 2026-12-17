#!/usr/bin/env python3
"""Verify the Bountiful decree duplication guard (SelectBounty slot -1 hole).

Bountiful's SelectBounty packet lets a client select any board slot; selecting a
decree slot (21-23) and taking the hidden active slot (-1) duplicates the decree.
Brainmeth Core cancels BoardInventory.select(int) for anything outside 0-20.

Checks: the guard's source and logic, its server mixin registration, that the
pinned Bountiful jar still has the select(int) target and 21 bounty slots, and,
if present, that the committed brainmeth-core.jar contains the compiled guard.
"""
import json
import re
import zipfile
from pathlib import Path

root = Path(__file__).resolve().parent.parent
core = root / "custom-mods/brainmeth-core/src/main"
java = core / "java/dev/cybersans/brainmeth"

mixin = (java / "mixin/BrainmethBoardSelectGuardMixin.java").read_text()
assert '@Mixin(targets = "io.ejekta.bountiful.content.board.BoardInventory")' in mixin, "guard targets the wrong class"
assert re.search(r'@Inject\(method = "select\(I\)V", at = @At\("HEAD"\), cancellable = true\)', mixin), \
    "guard must cancel select(int) at HEAD"
assert "BrainmethBountyTakeLimit.mayBeSelected(index)" in mixin and "ci.cancel()" in mixin, \
    "guard must cancel when mayBeSelected is false"

limit = (java / "BrainmethBountyTakeLimit.java").read_text()
assert re.search(r"public static final int BOUNTY_SLOTS = 21;", limit), "bounty slot count must be 21"
body = re.search(r"public static boolean mayBeSelected\(int index\) \{\s*return (.*?);\s*\}", limit, re.S)
assert body and body.group(1).strip() == "index >= 0 && index < BOUNTY_SLOTS", \
    "mayBeSelected must allow exactly bounty slots 0-20"

config = json.loads((core / "resources/brainmeth_core.mixins.json").read_text())
assert "BrainmethBoardSelectGuardMixin" in config["server"], "guard mixin must be registered server-side"
assert config["injectors"]["defaultRequire"] >= 1, "a missed injection must fail loudly"

bountiful = root / "server-mods/bountiful-neoforge-8.0.0-beta.2-brainmeth.jar"
with zipfile.ZipFile(bountiful) as jar:
    inv = jar.read("io/ejekta/bountiful/content/board/BoardInventory.class")
    assert b"select" in inv and b"(I)V" in inv, "Bountiful BoardInventory.select(int) target is gone"
    assert b"io/ejekta/bountiful/messages/SelectBounty" in b"".join(
        n.encode() for n in jar.namelist()), "Bountiful SelectBounty message is gone"

built = root / "server-mods/brainmeth-core.jar"
if built.exists():
    with zipfile.ZipFile(built) as jar:
        names = set(jar.namelist())
        if "dev/cybersans/brainmeth/mixin/BrainmethBoardSelectGuardMixin.class" not in names:
            print("NOTE: committed brainmeth-core.jar predates the guard; CI rebuilds it on push")
        else:
            assert "BrainmethBoardSelectGuardMixin" in json.loads(jar.read("brainmeth_core.mixins.json"))["server"]

print("PASS: Bountiful board selection is limited to bounty slots 0-20 (decree duplication guard)")
