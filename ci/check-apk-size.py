#!/usr/bin/env python3
"""Record APK size and check that obsolete standalone model weights are not packaged."""
import pathlib
import sys
import zipfile

apk = pathlib.Path(sys.argv[1])
size = apk.stat().st_size
print(f"{apk.name}: {size:,} bytes ({size / 1_000_000:.2f} MB)")
with zipfile.ZipFile(apk) as archive:
    for entry in archive.infolist():
        name = entry.filename.lower()
        if name.endswith((".gguf", ".safetensors", ".litertlm", ".onnx", ".tflite", ".task")):
            raise SystemExit(f"Unexpected packaged model: {entry.filename}")
        if entry.file_size > 50_000_000:
            print(f"Review large packaged resource: {entry.filename} ({entry.file_size:,} bytes)")
print("APK inventory recorded; no standalone language-model weight files detected.")
