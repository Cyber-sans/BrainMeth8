#!/usr/bin/env python3
"""Fail the build/deployment if Brainmeth Core cannot be discovered by NeoForge."""
from __future__ import annotations

import argparse
import sys
import tomllib
import zipfile
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument("jar", type=Path)
args = parser.parse_args()
jar = args.jar
if not jar.is_file():
    sys.exit(f"Missing compiled mod: {jar}")
with zipfile.ZipFile(jar) as archive:
    corrupted = archive.testzip()
    if corrupted is not None:
        sys.exit(f"Corrupted JAR entry: {corrupted}")
    descriptor = "META-INF/neoforge.mods.toml"
    if descriptor not in archive.namelist():
        sys.exit(f"Missing {descriptor}; this JAR will crash NeoForge")
    config = tomllib.loads(archive.read(descriptor).decode("utf-8"))
    if config.get("modLoader") != "javafml":
        sys.exit("Missing or invalid modLoader=javafml; this JAR will crash NeoForge")
    if not config.get("loaderVersion", "").startswith("["):
        sys.exit("Missing loaderVersion range; this JAR will crash NeoForge")
    if not any(mod.get("modId") == "brainmeth_core" for mod in config.get("mods", [])):
        sys.exit("Missing brainmeth_core mod identity")
    if "dev/cybersans/brainmeth/BrainmethCrownTaunts.class" not in archive.namelist():
        sys.exit("Missing daily Crown reminder scheduler")
    if "dev/cybersans/brainmeth/BrainmethKingCrown.class" not in archive.namelist():
        sys.exit("Missing Crown of Brainmeth ownership enforcement")
    if "dev/cybersans/brainmeth/BrainmethCore.class" not in archive.namelist():
        sys.exit("Compiled mod entrypoint is missing")
    mixins = "brainmeth_core.mixins.json"
    if mixins not in archive.namelist():
        sys.exit("Missing Brainmeth Mixin configuration")
    import json
    registered = json.loads(archive.read(mixins))["server"]
    if "BrainmethMinecartSpeedMixin" not in registered:
        sys.exit("Minecart speed mixin is not registered")
    speed_class = "dev/cybersans/brainmeth/mixin/BrainmethMinecartSpeedMixin.class"
    if speed_class not in archive.namelist():
        sys.exit("Missing compiled minecart speed mixin")
    for cls in ("BrainmethTomes", "BrainmethTomesClient"):
        if f"dev/cybersans/brainmeth/{cls}.class" not in archive.namelist():
            sys.exit(f"Missing Tome class {cls}")
    if "BrainmethRedSkyMixin" not in json.loads(archive.read(mixins)).get("client", []):
        sys.exit("Missing client red sky mixin registration")
    if "dev/cybersans/brainmeth/mixin/BrainmethRedSkyMixin.class" not in archive.namelist():
        sys.exit("Missing compiled client red sky mixin")
    if "dev/cybersans/brainmeth/BrainmethPearlLoader.class" not in archive.namelist():
        sys.exit("Missing charged pearl chunk loader")
    for cls in ("BrainmethRebalance", "BrainmethLegendaries", "BrainmethLegendariesClient",
                "BrainmethAntiGravity", "BrainmethThorsHammer", "BrainmethMagneto", "BrainmethSun"):
        if f"dev/cybersans/brainmeth/{cls}.class" not in archive.namelist():
            sys.exit(f"Missing great rebalance class {cls}")
    mixin_config = json.loads(archive.read(mixins))
    if "BrainmethWineYearsMixin" not in mixin_config.get("mixins", []):
        sys.exit("Exponential wine aging mixin is not registered")
    if "BrainmethBlimpSpeedMixin" not in mixin_config.get("mixins", []):
        sys.exit("Blimp half-speed mixin is not registered")
    if "BrainmethWineTooltipMixin" not in mixin_config.get("client", []):
        sys.exit("Wine tooltip mixin is not registered")
    # Bountiful decree duplication guard: SelectBounty may only select bounty slots 0-20.
    if "BrainmethBoardSelectGuardMixin" not in mixin_config.get("server", []):
        sys.exit("Bounty board select guard mixin is not registered")
    if "dev/cybersans/brainmeth/mixin/BrainmethBoardSelectGuardMixin.class" not in archive.namelist():
        sys.exit("Missing compiled bounty board select guard mixin")
print(f"PASS: NeoForge mod descriptor and Java entrypoint verified: {jar}")
