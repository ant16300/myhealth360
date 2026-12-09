#!/usr/bin/env python3
"""Check the lightweight APK budget; model weights must be installed separately."""
import pathlib
import sys
import zipfile

apk = pathlib.Path(sys.argv[1])
budget = 100_000_000  # project target, not a RuStore requirement
size = apk.stat().st_size
print(f"{apk.name}: {size:,} bytes ({size / 1_000_000:.2f} MB)")
with zipfile.ZipFile(apk) as archive:
    for entry in archive.infolist():
        name = entry.filename.lower()
        if name.endswith((".gguf", ".safetensors", ".litertlm", ".onnx", ".tflite", ".task")):
            raise SystemExit(f"Unexpected packaged model: {entry.filename}")
        if entry.file_size > 50_000_000:
            raise SystemExit(f"Unexpected large packaged resource: {entry.filename}")
if size > budget:
    raise SystemExit("APK exceeds the project's 100 MB budget; review before release.")
print("APK size and separate model distribution checks passed.")
