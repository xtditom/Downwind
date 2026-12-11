"""Release APK gate: no debug-only content, ARM64 libraries only, and the JNI-bound members present.

R8 can remove a callback that only native code calls while the build still succeeds, so check the dex.

    python tools/diagnostics/check_release_apk.py <apk> <path to build-tools dexdump>
"""
import pathlib
import re
import subprocess
import sys
import tempfile
import zipfile

DEBUG_ONLY = re.compile(
    r"libnode|qjs|quickjs|evaluator|isolation|probe_child|v8_device|tls-probe|javascript-probe|media-fixtures"
    r"|downwind_transfer_(fixture|controlled)|metadata_preflight|/probe\.py|python3\.14/test/"
    r"|/_test|_ctypes_test|_xxtest|lib-dynload/xx", re.IGNORECASE)
ENGINE = "Lme/ditom/downwind/engine/"
# The names and signatures that tools/native-probe/python_bridge.c uses.
NATIVE_METHODS = ("initialize", "runScript", "runTransfer")
CALLBACKS = (("EvaluationTransport", ("evaluate", "([B)[B")), ("TransferPoll", ("poll", "(JJ)I")))


def classes(apk, dexdump, work):
    """Descriptor to (interfaces, methods) for every class in the APK."""
    found = {}
    for name in apk.namelist():
        if not re.fullmatch(r"classes\d*\.dex", name):
            continue
        dump = subprocess.run([dexdump, apk.extract(name, work)], capture_output=True, check=True)
        for block in re.split(r"\nClass #", dump.stdout.decode("utf-8", "replace")):
            descriptor = re.search(r"Class descriptor\s*:\s*'([^']+)'", block)
            if not descriptor:
                continue
            interfaces = block.partition("Interfaces")[2].partition("Static fields")[0]
            found[descriptor[1]] = (
                re.findall(r"'([^']+)'", interfaces),
                set(re.findall(r"name\s*:\s*'([^']+)'\s*\n\s*type\s*:\s*'([^']+)'", block)),
            )
    return found


def main(path, dexdump):
    problems = []
    with zipfile.ZipFile(path) as apk, tempfile.TemporaryDirectory() as work:
        for name in apk.namelist():
            # The ABI directory name would otherwise match "v8".
            if DEBUG_ONLY.search(name.replace("arm64-v8a/", "")):
                problems.append(f"debug-only content: {name}")
            if name.startswith("lib/") and not name.startswith("lib/arm64-v8a/"):
                problems.append(f"library for another ABI: {name}")
        found = classes(apk, dexdump, work)
    runtime = {method for method, _ in found.get(ENGINE + "PythonRuntime;", ([], set()))[1]}
    problems += [f"missing PythonRuntime.{method}" for method in NATIVE_METHODS if method not in runtime]
    for interface, method in CALLBACKS:
        implementations = [name for name, (interfaces, _) in found.items() if f"{ENGINE}{interface};" in interfaces]
        if not implementations:
            problems.append(f"no implementation of {interface}")
        problems += [f"{name} lacks {method[0]}{method[1]}" for name in implementations if method not in found[name][1]]
    for problem in problems:
        print(problem)
    print("FAIL" if problems else "Release APK checks passed")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(*sys.argv[1:]))
