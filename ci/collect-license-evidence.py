#!/usr/bin/env python3
"""Inventory actual resolved artifacts and extract legal metadata without executing it."""
import hashlib
import io
import json
import pathlib
import re
import sys
import zipfile

out = pathlib.Path("license-evidence")
out.mkdir(exist_ok=True)
manifest = []
legal = re.compile(r"(?:^|/)(?:LICENSES?|LICENCE|NOTICE|COPYING|COPYRIGHT|THIRD[-_ ]PARTY(?:[-_ ]NOTICES?)?)(?:[._-][^/]*)?$", re.I)
def sha(data):
    return hashlib.sha256(data).hexdigest()

def collect(z, prefix, destination, result, nested=False):
    for entry in z.infolist():
        if entry.is_dir():
            continue
        name = entry.filename
        if legal.search(name):
            if entry.file_size > 4_000_000:
                raise ValueError("Oversized legal metadata: " + name)
            content = z.read(entry)
            label = prefix + name
            filename = sha(label.encode())[:16] + ".txt"
            (destination / filename).write_bytes(content)
            result.append({"entry": label, "file": filename, "sha256": sha(content)})
        elif not nested and name.lower().endswith(".jar"):
            if entry.file_size > 100_000_000:
                raise ValueError("Oversized nested archive: " + name)
            with zipfile.ZipFile(io.BytesIO(z.read(entry))) as child:
                collect(child, name + "!/", destination, result, True)

for i, line in enumerate(pathlib.Path("license-inputs.tsv").read_text().splitlines()):
    coordinate, path = line.split("\t", 1)
    artifact = pathlib.Path(path)
    folder = out / f"{i:04d}-{re.sub(r'[^a-zA-Z0-9._-]', '_', coordinate)}"
    folder.mkdir()
    with artifact.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    item = {"coordinate": coordinate, "artifact": artifact.name, "sha256": digest, "directory": folder.name, "notices": [], "pom": []}
    if zipfile.is_zipfile(artifact):
        with zipfile.ZipFile(artifact) as archive:
            collect(archive, "", folder, item["notices"])
    # Gradle caches POMs by hash adjacent to the binary artifact hash directory.
    for j, pom in enumerate(sorted(artifact.parent.parent.glob("*/*.pom"))):
        data = pom.read_bytes()
        filename = f"metadata-{j}.pom"
        (folder / filename).write_bytes(data)
        item["pom"].append({"file": filename, "sha256": sha(data)})
    manifest.append(item)
(out / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2))
print(f"Resolved artifacts: {len(manifest)}; legal metadata entries: {sum(len(x['notices']) for x in manifest)}")
print("No bundled license found:", ", ".join(x["coordinate"] for x in manifest if not x["notices"]))
print("Evidence only; missing metadata requires source verification.")
