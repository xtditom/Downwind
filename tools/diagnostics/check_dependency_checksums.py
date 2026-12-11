"""Re-downloads every checksum-only artifact in Gradle's verification metadata and compares its SHA-256.

Gradle records what its cache held when the metadata was written. Run this after regenerating it, so
that a second download agrees before the new entries are trusted. Signed artifacts are verified by
Gradle against the committed keyring and are not repeated here.

    python tools/diagnostics/check_dependency_checksums.py gradle/verification-metadata.xml
"""
import collections
import concurrent.futures
import hashlib
import sys
import urllib.error
import urllib.request
import xml.etree.ElementTree as ElementTree

# Maven Central is read through Google's mirror, which is not the host that Gradle downloaded from.
REPOSITORIES = (
    ("google-maven", "https://dl.google.com/dl/android/maven2/"),
    ("central-mirror", "https://maven-central.storage-download.googleapis.com/maven2/"),
    ("plugin-portal", "https://plugins.gradle.org/m2/"),
)


def checksum_entries(path):
    root = ElementTree.parse(path).getroot()
    namespace = {"v": root.tag.split("}")[0][1:]}
    for component in root.find("v:components", namespace):
        group, name, version = (component.get(key) for key in ("group", "name", "version"))
        for artifact in component:
            for entry in artifact:
                if entry.tag.endswith("sha256"):
                    accepted = {entry.get("value")} | {other.get("value") for other in entry}
                    yield f"{group.replace('.', '/')}/{name}/{version}/{artifact.get('name')}", accepted


def compare(item):
    path, accepted = item
    for label, base in REPOSITORIES:
        request = urllib.request.Request(base + path, headers={"User-Agent": "checksum-check"})
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                digest = hashlib.sha256(response.read()).hexdigest()
        except urllib.error.HTTPError:
            continue
        return path, label, digest in accepted
    return path, "not-found", False


def main(path):
    with concurrent.futures.ThreadPoolExecutor(12) as pool:
        results = list(pool.map(compare, checksum_entries(path)))
    print("checksum-only artifacts", len(results), dict(collections.Counter(label for _, label, _ in results)))
    failed = [(path, label) for path, label, matched in results if not matched]
    for path, label in failed:
        print("MISMATCH", label, path)
    print("FAIL" if failed or not results else "All checksums match a second download")
    return 1 if failed or not results else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))
