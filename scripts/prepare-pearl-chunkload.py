#!/usr/bin/env python3
"""Add EnderPearl Chunkload (NeoForge 1.21.1) as a server-only Packwiz mod.

Backports 1.21.2+ behaviour: a thrown ender pearl keeps the chunk it is in
loaded while it flies, so long throws no longer freeze at the edge of the
simulation distance. Server-side only; clients need nothing.

CurseForge project 1577510, file 8269154 (enderpearlchunkload-1.21.1-1.6.0.jar).
CurseForge publishes no hash on its public page, so the JAR is downloaded
from the official CDN, checked to be a NeoForge mod JAR, and its SHA-512 is
printed. Paste that value into PINNED_SHA512 to lock it from then on.
"""
from __future__ import annotations

import argparse
import hashlib
from pathlib import Path
import re
import tempfile
import urllib.request
import zipfile

PROJECT_ID = 1577510
FILE_ID = 8269154
FILENAME = "enderpearlchunkload-1.21.1-1.6.0.jar"
URL = f"https://mediafilez.forgecdn.net/files/{FILE_ID // 1000}/{FILE_ID % 1000}/{FILENAME}"
PINNED_SHA512 = "9b202c4ef8f9f235523350fbedb2ad833779a2c27f99c5b7e88db349caa220a464818bbd269a840c91ebe45898ef9d5633e7243b984c9b270c31ef642f07394a"
META_NAME = "enderpearl-chunkload.pw.toml"


def sha256(blob: bytes) -> str:
    return hashlib.sha256(blob).hexdigest()


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--runtime-root", type=Path, required=True)
    args = ap.parse_args()
    root = args.runtime_root.resolve()

    destination = root / "files" / FILENAME
    destination.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=destination.parent, delete=False) as tmp:
        staging = Path(tmp.name)
    try:
        req = urllib.request.Request(URL, headers={"User-Agent": "Brainmeth-PearlChunkload-Pin/1.0"})
        digest = hashlib.sha512()
        with urllib.request.urlopen(req, timeout=90) as reply, staging.open("wb") as out:
            for chunk in iter(lambda: reply.read(1024 * 1024), b""):
                out.write(chunk)
                digest.update(chunk)
        actual = digest.hexdigest()
        if PINNED_SHA512 and actual != PINNED_SHA512:
            raise RuntimeError("EnderPearl Chunkload JAR SHA-512 mismatch")
        with zipfile.ZipFile(staging) as archive:
            if archive.testzip() is not None:
                raise RuntimeError("Corrupt EnderPearl Chunkload JAR")
            if "META-INF/neoforge.mods.toml" not in archive.namelist():
                raise RuntimeError("EnderPearl Chunkload JAR is not a NeoForge mod")
        staging.replace(destination)
    finally:
        staging.unlink(missing_ok=True)

    metadata = (
        'name = "EnderPearl Chunkload"\n'
        f'filename = "{FILENAME}"\n'
        'side = "server"\n'
        '[download]\n'
        f'url = "http://packwiz/files/{FILENAME}"\n'
        'hash-format = "sha512"\n'
        f'hash = "{actual}"\n\n'
        '[update]\n'
        '[update.curseforge]\n'
        f'file-id = {FILE_ID}\n'
        f'project-id = {PROJECT_ID}\n'
    )
    meta = root / "mods" / META_NAME
    if meta.exists():
        raise RuntimeError("EnderPearl Chunkload already present in runtime Packwiz")
    meta.write_text(metadata, encoding="utf-8")

    index_file = root / "index.toml"
    index = index_file.read_text(encoding="utf-8")
    index += (
        '\n[[files]]\n'
        f'file = "mods/{META_NAME}"\n'
        f'hash = "{sha256(metadata.encode("utf-8"))}"\n'
        'metafile = true\n'
    )
    index_file.write_text(index, encoding="utf-8")
    pack_file = root / "pack.toml"
    pack = pack_file.read_text(encoding="utf-8")
    pattern = r'(\[index\]\nfile = "index\.toml"\nhash-format = "sha256"\nhash = ")[a-f0-9]{64}(")'
    pack, count = re.subn(pattern, lambda m: m.group(1) + sha256(index.encode("utf-8")) + m.group(2), pack)
    if count != 1:
        raise RuntimeError("Cannot update Packwiz index hash for EnderPearl Chunkload")
    pack_file.write_text(pack, encoding="utf-8")
    state = "pinned" if PINNED_SHA512 else "UNPINNED - set PINNED_SHA512 to"
    print(f"Added EnderPearl Chunkload 1.6.0 server-only ({state} {actual})")


if __name__ == "__main__":
    main()
