#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

test -f pack/pack.toml
test -f pack/index.toml
test -f .pack-runtime/pack.toml
test -f .pack-runtime/index.toml
grep -q 'minecraft = "1.21.1"' pack/pack.toml
grep -q 'neoforge = "21.1.253"' pack/pack.toml
grep -q 'version = "' .pack-runtime/mods/automodpack.pw.toml
python3 - <<'PY'
from pathlib import Path
import hashlib, re
root = Path(".pack-runtime")
meta = (root / "mods/automodpack.pw.toml").read_bytes()
index = (root / "index.toml").read_bytes()
pack = (root / "pack.toml").read_text()
entry = re.search(rb'file = "mods/automodpack\.pw\.toml"\nhash = "([a-f0-9]{64})"', index)
assert entry and entry.group(1).decode() == hashlib.sha256(meta).hexdigest(), "Bad runtime AutoModpack metadata hash"
entry = re.search(r'\[index\]\nfile = "index\.toml"\nhash-format = "sha256"\nhash = "([a-f0-9]{64})"', pack)
assert entry and entry.group(1) == hashlib.sha256(index).hexdigest(), "Bad runtime Packwiz index hash"
import tomllib
mod = tomllib.loads(meta.decode())
assert mod["name"] == "AutoModpack" and mod["side"] == "both"
assert mod["download"]["url"].startswith("https://cdn.modrinth.com/data/k68glP2e/")
assert mod["download"]["hash-format"] == "sha512" and len(mod["download"]["hash"]) == 128
assert "4.0.5" not in mod["filename"], "Old AutoModpack version still selected"
assert not (root / "mods/dripsounds.pw.toml").exists(), "Drip Sounds must be removed"
assert not (root / "mods/minecart-speed.pw.toml").exists(), "Minecart Speed must be quarantined"
assert b'file = "mods/minecart-speed.pw.toml"' not in index, "Minecart Speed still in runtime index"
for slug in ("sounds", "presence-footsteps", "mru", "yacl"):
    metadata = root / f"mods/{slug}.pw.toml"
    assert metadata.is_file(), f"Missing audio mod {slug}"
    entry = re.search(rb'file = "mods/' + slug.encode() + rb'\.pw\.toml"\nhash = "([a-f0-9]{64})"', index)
    assert entry and entry.group(1).decode() == hashlib.sha256(metadata.read_bytes()).hexdigest(), f"Invalid checksum for {slug}"
    assert tomllib.loads(metadata.read_text())["side"] == "client", f"{slug} must be client-only"
worldedit = root / "mods/worldedit.pw.toml"
assert worldedit.is_file(), "WorldEdit missing from runtime"
assert b'file = "mods/worldedit.pw.toml"' in index
info = tomllib.loads(worldedit.read_text())
assert info["side"] == "server" and info["filename"] == "worldedit-mod-7.3.8.jar"
pearl = root / "mods/enderpearl-chunkload.pw.toml"
assert pearl.is_file(), "EnderPearl Chunkload missing from runtime"
assert b'file = "mods/enderpearl-chunkload.pw.toml"' in index
assert tomllib.loads(pearl.read_text())["side"] == "server", "EnderPearl Chunkload must be server-only"
assert info["download"]["hash-format"] == "sha512"
assert info["update"]["modrinth"]["version"] == "WTAFvuRx"
PY

# Keep the DH 3.4.0 (config schema v6) baseline deterministic. A mismatched
# _version makes DH reset the whole file to defaults.
test -f pack/config/DistantHorizons.toml
grep -q '^_version = 6$' pack/config/DistantHorizons.toml
grep -q '^numberOfThreads = 3$' pack/config/DistantHorizons.toml
grep -q '^threadRunTimeRatio = "0.6"$' pack/config/DistantHorizons.toml
grep -q '^maxGenerationRequestDistance = 2048$' pack/config/DistantHorizons.toml
grep -q '^DistantHorizons-3.4.0-' <(grep '^filename' pack/mods/distanthorizons.pw.toml | cut -d'"' -f2)

grep -q '^name: brainmeth1211$' compose.yaml
grep -q 'itzg/minecraft-server:java21' compose.yaml
grep -q 'container_name: brainmeth1211-allowance' compose.yaml
sh -n scripts/allowance.sh
sh -n scripts/allowance-scheduler.sh
# Verify server-side datapack payload before any server is started.
python3 scripts/verify-client-groups.py --pack-root .pack-runtime
python3 scripts/verify-collectibles.py
python3 scripts/verify-rewards.py
python3 scripts/verify-king-crown.py
python3 scripts/verify-bounties.py
python3 scripts/verify-board-select-guard.py
python3 scripts/verify-legendary-tickets.py
python3 scripts/verify-game-rules.py
python3 scripts/verify-minecart-speed.py
python3 scripts/verify-lobby.py
python3 scripts/verify-resource-packs.py
python3 scripts/verify-private-music.py
python3 scripts/verify-launch.py
python3 scripts/verify-improved-mobs.py
python3 scripts/verify-dragonfight.py
python3 scripts/verify-bomd.py
python3 scripts/verify-knocker.py
python3 scripts/verify-wither-reincarnated.py
python3 - <<'PY'
import ast
from pathlib import Path
for name in ("prepare-pack-v5.py", "configure-automodpack.py", "stage-client-mods.py", "stage-client-resourcepacks.py", "prepare-audio-mods.py", "prepare-qol-mods.py", "prepare-ui-mods.py", "prepare-falling-leaves.py", "prepare-client-extras.py", "prepare-effectual.py", "prepare-particle-rain.py", "prepare-no-chat-restrictions.py", "disable-minecart-speed.py", "prepare-collectibles.py", "lock-collectibles.py", "verify-collectibles.py", "verify-client-groups.py", "verify-resource-packs.py", "verify-lobby.py", "prepare-brainmeth-core.py", "prepare-worldedit.py", "prepare-pearl-chunkload.py", "install-antixray.py", "install-rei-server.py", "install-naturalist-lag-fix.py", "install-motdoftheday.py", "discord-motd.py", "configure-bountiful.py", "verify-bounties.py", "verify-launch.py", "verify-lobby.py"):
    ast.parse((Path("scripts") / name).read_text(encoding="utf-8"))
PY
docker compose config -q

echo "Validation passed: Compose + runtime Packwiz + AutoModpack v5 + Distant Horizons."
