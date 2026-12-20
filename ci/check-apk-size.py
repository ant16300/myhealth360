#!/usr/bin/env python3
"""Record APK size and check that obsolete standalone model weights are not packaged."""
import pathlib
import sys
import struct
import zipfile

apk = pathlib.Path(sys.argv[1])
size = apk.stat().st_size
print(f"{apk.name}: {size:,} bytes ({size / 1_000_000:.2f} MB)")
with zipfile.ZipFile(apk) as archive:
    abis = set()
    for entry in archive.infolist():
        name = entry.filename.lower()
        if name.endswith((".gguf", ".safetensors", ".litertlm", ".onnx", ".tflite", ".task")):
            raise SystemExit(f"Unexpected packaged model: {entry.filename}")
        if name.startswith("lib/") and name.endswith(".so"):
            abis.add(name.split("/")[1])
            if any(marker in name for marker in ("mz_local_model", "llama", "ggml")):
                raise SystemExit(f"Obsolete language-model runtime packaged: {entry.filename}")
            elf = archive.read(entry)
            if elf[:5] != b"\x7fELF\x02" or elf[5] != 1:
                raise SystemExit(f"Expected 64-bit little-endian ELF: {entry.filename}")
            phoff = struct.unpack_from("<Q", elf, 32)[0]
            phentsize, phnum = struct.unpack_from("<HH", elf, 54)
            if phentsize < 56 or phoff + phentsize * phnum > len(elf):
                raise SystemExit(f"Invalid ELF program header: {entry.filename}")
            for i in range(phnum):
                pos = phoff + i * phentsize
                ptype = struct.unpack_from("<I", elf, pos)[0]
                if ptype == 1:
                    offset, address = struct.unpack_from("<QQ", elf, pos + 8)
                    align = struct.unpack_from("<Q", elf, pos + 48)[0]
                    if align < 16384 or offset % 16384 != address % 16384:
                        raise SystemExit(f"16 KiB ELF alignment failure: {entry.filename}")
        if entry.file_size > 50_000_000:
            print(f"Review large packaged resource: {entry.filename} ({entry.file_size:,} bytes)")
    if abis != {"arm64-v8a", "x86_64"}:
        raise SystemExit(f"Unexpected native architectures: {sorted(abis)}")
print("APK inventory: approved 64-bit ABIs, 16 KiB ELF load segments, no obsolete language-model runtime or weights.")
