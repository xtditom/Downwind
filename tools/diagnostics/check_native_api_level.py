#!/usr/bin/env python3
"""Static check that an APK's native code asks for nothing newer than a minimum Android API level.

For every ELF file in the APK (lib/, assets/ and archives nested in them) it checks, against the NDK's stub
libraries for that level: each DT_NEEDED library exists in the APK or in the stubs; each strong undefined
dynamic symbol is defined by one of them; each required symbol version is defined; no standard DT_RELR
(Android 11+); and no Android ident note names a newer level.

This is static evidence only. It does not run anything, so it cannot show that the app works on that version.
"""
import argparse
import io
import os
import re
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

ELF_MAGIC = b"\x7fELF"


def elf_entries(archive, prefix=""):
    """Yields (name, bytes) for ELF files, looking inside nested ZIP archives too."""
    for info in archive.infolist():
        if info.is_dir():
            continue
        data = archive.read(info)
        name = prefix + info.filename
        if data[:4] == ELF_MAGIC:
            yield name, data
        elif data[:4] == b"PK\x03\x04":
            with zipfile.ZipFile(io.BytesIO(data)) as nested:
                yield from elf_entries(nested, name + "!")


def read_elf(readelf, path):
    out = subprocess.run(
        [str(readelf), "--wide", "--dyn-syms", "--dynamic-table", "--version-info", "--notes", str(path)],
        check=True, capture_output=True, text=True,
    ).stdout
    needed = re.findall(r"\(NEEDED\).*\[([^\]]+)\]", out)
    soname = re.search(r"\(SONAME\).*\[([^\]]+)\]", out)
    defined, undefined = set(), []
    for line in out.splitlines():
        fields = line.split()
        # Num: Value Size Type Bind Vis Ndx Name
        if len(fields) < 8 or not re.fullmatch(r"\d+:", fields[0]):
            continue
        bind, index, symbol = fields[4], fields[6], fields[7]
        name, _, version = symbol.replace("@@", "@").partition("@")
        if not name:
            continue
        if index == "UND":
            undefined.append((name, version, bind))
        elif bind in ("GLOBAL", "WEAK", "UNIQUE"):
            defined.add(name)
    definitions = out.split("Version definition section", 1)
    versions = set()
    if len(definitions) == 2:
        versions = set(re.findall(r"Name: (\S+)", definitions[1].split("Version needs section", 1)[0]))
    api = None
    note = re.search(r"NT_ANDROID_TYPE_IDENT\s*\n\s*description data: ((?:[0-9a-f]{2} ?){4})", out)
    if note:
        api = int.from_bytes(bytes.fromhex(note.group(1).replace(" ", "")), "little")
    return {
        "needed": needed,
        "soname": soname.group(1) if soname else None,
        "defined": defined,
        "undefined": undefined,
        "versions": versions,
        "relr": bool(re.search(r"0x0000000000000024\s+\((RELR)\)", out)),
        "api": api,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("apk", type=Path)
    parser.add_argument("--api", type=int, default=29)
    parser.add_argument("--ndk", type=Path, default=Path(os.environ.get("LOCALAPPDATA", "")) /
                        "Android/Sdk/ndk/28.2.13676358")
    args = parser.parse_args()

    toolchain = args.ndk / "toolchains/llvm/prebuilt/windows-x86_64"
    readelf = toolchain / "bin/llvm-readelf.exe"
    stubs = toolchain / f"sysroot/usr/lib/aarch64-linux-android/{args.api}"
    for required in (readelf, stubs / "libc.so"):
        if not required.is_file():
            parser.error(f"missing {required}")

    system = {path.name: read_elf(readelf, path) for path in stubs.glob("*.so")
              if path.read_bytes()[:4] == ELF_MAGIC}
    packaged = {}
    with tempfile.TemporaryDirectory() as work, zipfile.ZipFile(args.apk) as apk:
        for index, (name, data) in enumerate(elf_entries(apk)):
            path = Path(work) / f"{index}.elf"
            path.write_bytes(data)
            packaged[name] = read_elf(readelf, path)
    if not packaged:
        sys.exit("No ELF files found")

    libraries = dict(system)
    for name, elf in packaged.items():
        libraries[elf["soname"] or name.rsplit("/", 1)[-1]] = elf
        libraries.setdefault(name.rsplit("/", 1)[-1], elf)
    everything = set().union(*(elf["defined"] for elf in libraries.values()))
    versions = set().union(*(elf["versions"] for elf in libraries.values()))

    failures, outside_closure, weak_missing, noted = [], set(), set(), []
    for name, elf in sorted(packaged.items()):
        closure, pending = set(elf["defined"]), list(elf["needed"])
        seen = set()
        while pending:
            library = pending.pop()
            if library in seen:
                continue
            seen.add(library)
            if library not in libraries:
                failures.append(f"{name}: needs {library}, which is neither packaged nor in API {args.api}")
                continue
            closure |= libraries[library]["defined"]
            pending += libraries[library]["needed"]
        for symbol, version, bind in elf["undefined"]:
            if version and version not in versions:
                failures.append(f"{name}: {symbol} needs version {version}, not defined at API {args.api}")
            if symbol in closure:
                continue
            if bind == "WEAK":
                weak_missing.add(symbol)
            elif symbol in everything:
                outside_closure.add(f"{name}: {symbol}")
            else:
                failures.append(f"{name}: undefined symbol {symbol} is not available at API {args.api}")
        if elf["relr"]:
            failures.append(f"{name}: uses DT_RELR, which needs Android 11")
        if elf["api"] is not None:
            noted.append(elf["api"])
            if elf["api"] > args.api:
                failures.append(f"{name}: built for API {elf['api']}")

    print(f"{len(packaged)} ELF files checked against API {args.api}; "
          f"{len(noted)} carry an Android ident note (highest: {max(noted, default='none')})")
    print(f"{len(weak_missing)} weak symbols absent at API {args.api} (resolve to null): "
          f"{', '.join(sorted(weak_missing)) or 'none'}")
    print(f"{len(outside_closure)} symbols found only outside the file's own dependencies (resolved at load "
          "time by what is already loaded)")
    for line in sorted(outside_closure)[:20]:
        print(f"  {line}")
    if failures:
        print(f"FAILED ({len(failures)}):")
        for line in failures[:60]:
            print(f"  {line}")
        sys.exit(1)
    print(f"API {args.api} static check passed")


if __name__ == "__main__":
    main()
