#!/usr/bin/env python3
"""Verify, scan, pack, check and restore Downwind's local build inputs.

The inputs live in the untracked `.native-work/` folder and are listed in `manifest.json` next to this
file ([docs/BUILD_INPUTS.md](../../docs/BUILD_INPUTS.md) explains them). Standard library only.

    python tools/build-inputs/build_inputs.py verify [--scope release|A|B|all]
    python tools/build-inputs/build_inputs.py scan   [--archive ID]
    python tools/build-inputs/build_inputs.py sanitize --staging DIR
    python tools/build-inputs/build_inputs.py backup  [--dry-run]       # the everyday command: new or changed ZIPs
    python tools/build-inputs/build_inputs.py pack    --archive ID --out DIR [--staging DIR]   # .tar.gz, for the optional encrypted route
    python tools/build-inputs/build_inputs.py check   ARCHIVE.zip|ARCHIVE.tar.gz
    python tools/build-inputs/build_inputs.py restore ARCHIVE.zip|ARCHIVE.tar.gz [--dest DIR] [--dry-run]
    python tools/build-inputs/build_inputs.py hash    PATH...

Nothing here uploads, deletes or overwrites anything. `restore` never replaces a file whose bytes differ
from the archive; it reports the conflict and exits with an error. `scan` reports findings by file and
category only and never prints the matching text.
"""
import argparse
import errno
import gzip
import hashlib
import io
import json
import os
import re
import shutil
import stat
import subprocess
import sys
import tarfile
import tempfile
import time
import zipfile
import zlib
from pathlib import Path, PurePosixPath

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[1]
MANIFEST = HERE / "manifest.json"
DEFAULT_ROOT = REPO / ".native-work"
INFO_NAME = "ARCHIVE-INFO.json"
FILES_NAME = "FILES.sha256"
CHUNK = 1 << 20
MAX_NESTED_DEPTH = 3
MAX_NESTED_BYTES = 512 << 20
MAX_RESTORE_BYTES = 4 << 30   # all payload bytes of one archive
MAX_MEMBER_BYTES = 2 << 30    # one file
MAX_MEMBERS = 5000
MAX_NAME_LENGTH = 240
SPACE_MARGIN = 256 << 20      # free space to keep beyond what a restore writes

# Findings that keep a file out of an archive unless the manifest entry lists the category in
# `scanAllow` after review. Patterns match bytes; matching text is never printed.
BLOCKING = {
    # A key header only counts when base64 key material follows it, so literal header strings inside
    # parsers and libraries are not reported.
    "private-key": re.compile(rb"-----BEGIN (?:[A-Z]+ )?PRIVATE KEY-----[\r\n ]*[A-Za-z0-9+/=]{40,}"),
    "github-token": re.compile(rb"(?:ghp_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{30,})"),
    "aws-access-key": re.compile(rb"(?<![A-Za-z0-9/+])AKIA[0-9A-Z]{16}(?![A-Za-z0-9/+=])"),
    "google-api-key": re.compile(rb"AIza[0-9A-Za-z_-]{35}"),
    "slack-token": re.compile(rb"xox[baprs]-[A-Za-z0-9-]{10,}"),
    "oauth-access-token": re.compile(rb"ya29\.[A-Za-z0-9_-]{20,}"),
    "authorization-header": re.compile(rb"[Aa]uthorization:\s*(?:Bearer|Basic)\s+[A-Za-z0-9+/=._~-]{16,}"),
    "cookie-header": re.compile(rb"(?i)(?:^|[\r\n])(?:set-)?cookie:\s*\S{8,}"),
    "signed-media-url": re.compile(
        rb"googlevideo\.com/videoplayback\?[^\s\"']{0,600}(?:expire|sig|lsig)=|[?&]expire=\d{10}[^\s\"']{0,300}[?&]l?sig=[A-Za-z0-9%_-]{20,}"
    ),
    "session-cookie-value": re.compile(rb"(?:SAPISID|__Secure-[13]PSID|LOGIN_INFO|SIDCC)=[A-Za-z0-9%_./-]{16,}"),
    "third-party-player-code": re.compile(rb"ytInitialPlayerResponse\s*=|var _yt_player\s*=|window\._yt_player\s*="),
}
# Reported but not blocking: the archives are private, and these only need an owner's glance.
WARNING = {
    "windows-user-path": re.compile(rb"[A-Za-z]:[\\/]+Users[\\/]+[A-Za-z0-9._-]+|/[a-z]/Users/[A-Za-z0-9._-]+"),
}
OVERLAP = 700


class ToolError(Exception):
    pass


# --- manifest ---------------------------------------------------------------------------------------

def load_manifest(path=None):
    with open(path or MANIFEST, encoding="utf-8") as handle:
        return json.load(handle)


def manifest_digest(path=None):
    return hashlib.sha256(Path(path or MANIFEST).read_bytes()).hexdigest()


def sha256_file(path):
    digest = hashlib.sha256()
    with open(path, "rb") as handle:
        for block in iter(lambda: handle.read(CHUNK), b""):
            digest.update(block)
    return digest.hexdigest()


def entry_files(entry):
    """Relative paths (under the root) and expected digests an entry covers."""
    if entry["kind"] == "file":
        return {entry["path"]: entry["sha256"]}
    return {f"{entry['path']}/{name}": digest for name, digest in entry["files"].items()}


def entry_root(entry, root, staging):
    """Where an entry's files live: `.native-work` normally, the staging folder for sanitized copies."""
    if entry.get("origin") == "sanitized":
        if staging is None:
            raise ToolError(f"Entry {entry['id']} holds sanitized copies. Run sanitize and pass --staging <folder>.")
        return Path(staging)
    return Path(root)


def archive_entries(manifest, archive_id):
    wanted = next((a for a in manifest["archives"] if a["id"] == archive_id), None)
    if wanted is None:
        raise ToolError(f"Unknown archive {archive_id!r}. Known: {', '.join(a['id'] for a in manifest['archives'])}")
    by_id = {e["id"]: e for e in manifest["inputs"]}
    return wanted, [by_id[i] for i in wanted["entries"]]


def check_entry(entry, root):
    """Return a list of (relpath, status) for every file the entry covers; status is OK, MISSING or MISMATCH."""
    results = []
    for rel, expected in entry_files(entry).items():
        target = root / rel
        if not target.is_file():
            results.append((rel, "MISSING"))
        elif sha256_file(target) != expected:
            results.append((rel, "MISMATCH"))
        else:
            results.append((rel, "OK"))
    if entry["kind"] == "set" and entry.get("exact"):
        base = root / entry["path"]
        known = set(entry["files"])
        if base.is_dir():
            for found in sorted(p for p in base.rglob("*") if p.is_file()):
                rel = found.relative_to(base).as_posix()
                if rel not in known:
                    results.append((f"{entry['path']}/{rel}", "UNLISTED"))
    return results


def selected(manifest, scope):
    for entry in manifest["inputs"]:
        if scope == "all" or (scope == "release" and entry["role"] == "release"):
            yield entry
        elif scope in ("A", "B", "C", "D") and entry["tier"] == scope:
            yield entry


def cmd_verify(args):
    manifest = load_manifest()
    root = Path(args.root)
    staging = Path(args.staging) if args.staging else None
    failures = skipped = 0
    for entry in selected(manifest, args.scope):
        if entry.get("origin") == "sanitized" and staging is None:
            print(f"SKIPPED  {entry['id']:<28} tier {entry['tier']}  sanitized copies need --staging")
            skipped += 1
            continue
        results = check_entry(entry, entry_root(entry, root, staging))
        bad = [r for r in results if r[1] != "OK"]
        label = f"{entry['id']:<28} tier {entry['tier']}  {entry['role']:<12}"
        if not bad:
            print(f"OK       {label} ({len(results)} file{'s' if len(results) != 1 else ''})")
            continue
        failures += 1
        for rel, status in bad[:8]:
            print(f"{status:<8} {label} {rel}")
        if len(bad) > 8:
            print(f"         ... and {len(bad) - 8} more for {entry['id']}")
    total = sum(1 for _ in selected(manifest, args.scope)) - skipped
    print(f"{total - failures} of {total} entries verified in scope {args.scope!r}" + (f" ({skipped} skipped)." if skipped else "."))
    return 1 if failures else 0


def cmd_hash(args):
    for name in args.paths:
        path = Path(name)
        print(f"{sha256_file(path)}  {path.stat().st_size}  {path.name}")
    return 0


# --- sensitive-content scan -------------------------------------------------------------------------

def scan_stream(read, findings, label, depth):
    """Scan a binary stream in chunks. `read(n)` returns bytes. Adds counts to findings[label][category]."""
    tail = b""
    found = findings.setdefault(label, {})
    patterns = {**BLOCKING, **WARNING}
    while True:
        block = read(CHUNK)
        if not block:
            break
        window = tail + block
        for category, pattern in patterns.items():
            hits = len(pattern.findall(window))
            if hits:
                found[category] = found.get(category, 0) + hits
        tail = window[-OVERLAP:]


def scan_nested(label, opener, findings, depth, names=()):
    """Scan the members of a zip or tar.gz opened by `opener`, one level down."""
    if depth > MAX_NESTED_DEPTH:
        findings.setdefault(label, {})["nested-too-deep-unscanned"] = 1
        return
    try:
        if names == "zip":
            with opener() as archive:
                for info in archive.infolist():
                    if info.is_dir():
                        continue
                    if info.file_size > MAX_NESTED_BYTES:
                        findings.setdefault(f"{label}::{info.filename}", {})["too-large-unscanned"] = 1
                        continue
                    try:
                        with archive.open(info) as member:
                            scan_member(f"{label}::{info.filename}", member.read, info.filename, findings, depth + 1)
                    except (RuntimeError, NotImplementedError):
                        findings.setdefault(f"{label}::{info.filename}", {})["encrypted-member-unscanned"] = 1
        else:
            with opener() as archive:
                for info in archive:
                    if not info.isreg():
                        continue
                    if info.size > MAX_NESTED_BYTES:
                        findings.setdefault(f"{label}::{info.name}", {})["too-large-unscanned"] = 1
                        continue
                    member = archive.extractfile(info)
                    scan_member(f"{label}::{info.name}", member.read, info.name, findings, depth + 1)
    except (zipfile.BadZipFile, tarfile.TarError, OSError, EOFError, RuntimeError, NotImplementedError):
        findings.setdefault(label, {})["unreadable-archive"] = 1


def scan_member(label, read, name, findings, depth):
    lowered = name.lower()
    data = None
    if lowered.endswith((".zip", ".whl", ".apk")):
        data = read()
        scan_stream(io.BytesIO(data).read, findings, label, depth)
        scan_nested(label, lambda d=data: zipfile.ZipFile(io.BytesIO(d)), findings, depth, "zip")
    elif lowered.endswith((".tar.gz", ".tgz", ".tar")):
        data = read()
        scan_stream(io.BytesIO(data).read, findings, label, depth)
        scan_nested(label, lambda d=data: tarfile.open(fileobj=io.BytesIO(d), mode="r:*"), findings, depth)
    else:
        scan_stream(read, findings, label, depth)


def scan_file(path, rel, findings):
    lowered = rel.lower()
    if lowered.endswith((".zip", ".whl", ".apk")):
        with open(path, "rb") as handle:
            scan_stream(handle.read, findings, rel, 0)
        scan_nested(rel, lambda: zipfile.ZipFile(path), findings, 0, "zip")
    elif lowered.endswith((".tar.gz", ".tgz", ".tar")):
        with open(path, "rb") as handle:
            scan_stream(handle.read, findings, rel, 0)
        scan_nested(rel, lambda: tarfile.open(path, "r:*"), findings, 0)
    else:
        with open(path, "rb") as handle:
            scan_stream(handle.read, findings, rel, 0)


def scan_entries(entries, root, staging=None):
    """Return {file label: {category: count}} for every covered file that exists."""
    findings = {}
    for entry in entries:
        for rel in entry_files(entry):
            base = entry_root(entry, root, staging)
            if (base / rel).is_file():
                scan_file(base / rel, rel, findings)
    return {label: found for label, found in findings.items() if found}


def classify(findings, entry_of):
    """Split findings into blocking (per top-level file), allowed (reviewed) and warnings."""
    blocked, allowed, warnings = {}, {}, {}
    for label, found in findings.items():
        top = label.split("::", 1)[0]
        allow = set(entry_of.get(top, {}).get("scanAllow", []))
        for category, count in found.items():
            if category in WARNING or category.endswith("unscanned") or category == "unreadable-archive":
                warnings.setdefault(top, {})[category] = warnings.get(top, {}).get(category, 0) + count
            elif category in allow:
                allowed.setdefault(top, {})[category] = allowed.get(top, {}).get(category, 0) + count
            else:
                blocked.setdefault(top, {})[category] = blocked.get(top, {}).get(category, 0) + count
    return blocked, allowed, warnings


def entry_lookup(entries):
    lookup = {}
    for entry in entries:
        for rel in entry_files(entry):
            lookup[rel] = entry
    return lookup


def print_scan(blocked, allowed, warnings, scanned):
    print(f"Scanned {scanned} files. Findings are by file and category; matching text is never shown.")
    for title, group in (("BLOCKING (file excluded from archives)", blocked),
                         ("ALLOWED after review (manifest scanAllow)", allowed),
                         ("WARNING (included, owner to glance)", warnings)):
        if not group:
            print(f"{title}: none")
            continue
        print(f"{title}:")
        for top, categories in sorted(group.items()):
            print(f"  {top}: " + ", ".join(f"{c} x{n}" for c, n in sorted(categories.items())))


def cmd_scan(args):
    manifest = load_manifest()
    root = Path(args.root)
    if args.archive:
        entries = archive_entries(manifest, args.archive)[1]
    else:
        entries = [e for e in manifest["inputs"] if args.all or e["tier"] in ("A", "B")]
    findings = scan_entries(entries, root, Path(args.staging) if args.staging else None)
    blocked, allowed, warnings = classify(findings, entry_lookup(entries))
    print_scan(blocked, allowed, warnings, sum(len(entry_files(e)) for e in entries))
    if args.detail:
        print("Detail (file or archive member, category, count; no matching text):")
        for label, found in sorted(findings.items()):
            print(f"  {label}: " + ", ".join(f"{c} x{n}" for c, n in sorted(found.items())))
    return 1 if blocked else 0


# --- sanitized copies -------------------------------------------------------------------------------

PUBLIC_SAMPLE_IDS = {"jNQXAC9IVRw"}  # the project's public test video, safe to keep in records


def _video_id(match):
    return match.group(0) if match.group(2) in PUBLIC_SAMPLE_IDS else f"{match.group(1)}<private-video-id>{match.group(3)}"


SANITIZE_RULES = [
    (re.compile(r"(Downwind-)([A-Za-z0-9_-]{11})(-)"), _video_id),   # file names of the owner's own downloads
    (re.compile(r"/data/app/~~[^/\s]+/me\.ditom\.downwind-[^/\s]+"), "/data/app/<install-dir>"),
    (re.compile(r"\bu0_a\d+\b"), "u0_aNNN"),                           # per-install Android user id
    (re.compile(r"file:///[A-Za-z]:/\S*"), "<local-path>"),
    (re.compile(r"[A-Za-z]:[\\/][^\s\"']*"), "<local-path>"),
]
RESIDUAL = [
    re.compile(r"Downwind-(?!jNQXAC9IVRw)[A-Za-z0-9_-]{11}-"), re.compile(r"/data/app/~~"),
    re.compile(r"\bu0_a\d{2,}\b"), re.compile(r"[A-Za-z]:[\\/]"),
]


def sanitize_text(text):
    """Apply the fixed redaction rules and refuse to return text that still matches a residual pattern."""
    for pattern, replacement in SANITIZE_RULES:
        text = pattern.sub(replacement, text)
    for pattern in RESIDUAL:
        if pattern.search(text):
            raise ToolError("Sanitized text still matches a private-data pattern. Extend the rules before packing.")
    return text


def cmd_sanitize(args):
    """Write sanitized copies of listed evidence files into a staging folder outside the repository."""
    return sanitize_all(load_manifest(), Path(args.root), Path(args.staging).resolve())


def sanitize_all(manifest, root, staging):
    if REPO in staging.parents or staging == REPO:
        raise ToolError("Refusing to write sanitized copies inside the repository.")
    for entry in (e for e in manifest["inputs"] if e.get("origin") == "sanitized"):
        for rel, source in entry["sanitizedFrom"].items():
            original = root / source["path"]
            if not original.is_file() or sha256_file(original) != source["sha256"]:
                raise ToolError(f"Original for {rel} is missing or changed; refusing to sanitize it.")
            data = sanitize_text(original.read_text(encoding="utf-8")).encode("utf-8")
            digest = hashlib.sha256(data).hexdigest()
            expected = entry["files"].get(rel)
            target = staging / entry["path"] / rel
            target.parent.mkdir(parents=True, exist_ok=True)
            if target.exists():
                if target.read_bytes() != data:
                    raise ToolError(f"{rel} already exists in the staging folder with different bytes. Nothing replaced.")
            else:
                target.write_bytes(data)
            state = "matches the manifest" if expected == digest else "DIFFERS from the manifest"
            print(f"{rel}: {digest} ({state})")
            if expected != digest:
                return 1
    return 0


# --- packing -----------------------------------------------------------------------------------------

def git_commit():
    try:
        head = subprocess.run(["git", "-C", str(REPO), "rev-parse", "HEAD"], capture_output=True, text=True, check=True).stdout.strip()
        dirty = subprocess.run(["git", "-C", str(REPO), "status", "--porcelain"], capture_output=True, text=True, check=True).stdout.strip()
        return head, bool(dirty)
    except (OSError, subprocess.CalledProcessError):
        return "unknown", True


def deterministic_info(info, size=0, mtime=0, link=None):
    entry = tarfile.TarInfo(info)
    entry.uid = entry.gid = 0
    entry.uname = entry.gname = ""
    entry.mode = 0o644
    entry.mtime = mtime
    if link:
        entry.type = tarfile.LNKTYPE
        entry.linkname = link
    else:
        entry.size = size
    return entry


RESTRICTED_PREFIXES = ("actual-player-e16/private", "live-player-e17-followup/private",
                       "live-player-e17-capture/private", "sandbox-e25/replay-assets")
RESTRICTED_SUFFIXES = (".jks", ".keystore", ".p12", ".pfx", ".env", "cookies.txt")


def refuse_restricted(entries):
    """Second line of defence: a manifest edit must not be able to pull restricted material into a backup."""
    for entry in entries:
        for rel in entry_files(entry):
            low = rel.lower()
            if any(low == p or low.startswith(p + "/") for p in RESTRICTED_PREFIXES) or low.endswith(RESTRICTED_SUFFIXES):
                raise ToolError(f"{rel} is restricted material and may not be put in any archive.")


def selected_files(entries):
    return {rel: digest for e in entries for rel, digest in entry_files(e).items()}


def files_listing(members):
    return "".join(f"{digest}  {rel}\n" for rel, digest in sorted(members.items())).encode("utf-8")


def verify_inputs(entries, root, staging):
    for entry in entries:
        bad = [(rel, status) for rel, status in check_entry(entry, entry_root(entry, root, staging)) if status in ("MISSING", "MISMATCH")]
        if bad:
            raise ToolError(f"Input {entry['id']} does not match the manifest ({bad[0][1]}: {bad[0][0]}). Run verify first.")


def scan_and_select(entries, root, staging):
    """Scan the files, refuse a release-required file with a blocking finding, return (members, excluded, scan)."""
    findings = scan_entries(entries, root, staging)
    lookup = entry_lookup(entries)
    blocked, allowed, warnings = classify(findings, lookup)
    print_scan(blocked, allowed, warnings, sum(len(entry_files(e)) for e in entries))
    excluded = set(blocked)
    for rel in excluded:
        if lookup[rel]["role"] == "release":
            raise ToolError(f"A release-required file has blocking findings: {rel}. Nothing was packed.")
    members = {rel: d for rel, d in selected_files(entries).items() if rel not in excluded}
    return members, excluded, (blocked, allowed, warnings)


def cmd_pack(args):
    manifest = load_manifest()
    root, out = Path(args.root), Path(args.out).resolve()
    staging = Path(args.staging) if args.staging else None
    archive, entries = archive_entries(manifest, args.archive)
    refuse_restricted(entries)
    sources = {rel: entry_root(e, root, staging) / rel for e in entries for rel in entry_files(e)}
    if REPO in out.parents or out == REPO:
        raise ToolError("Refusing to write archives inside the repository. Choose a folder outside it.")
    verify_inputs(entries, root, staging)
    members, excluded, (blocked, allowed, warnings) = scan_and_select(entries, root, staging)
    members = dict(sorted(members.items()))
    out.mkdir(parents=True, exist_ok=True)
    stem = f"downwind-{archive['id']}-v{archive['version']}"
    target = out / f"{stem}.tar.gz"
    if target.exists():
        raise ToolError(f"{target.name} already exists in the output folder. Bump the archive version or choose another folder.")
    commit, dirty = git_commit()
    files_text = files_listing(members)
    info = {
        "archive": archive["id"], "version": archive["version"], "tier": archive["tier"],
        "baseCommit": commit, "treeWasDirty": dirty, "manifestSha256": manifest_digest(),
        "fileCount": len(members), "excludedByScan": sorted(excluded),
    }
    info_bytes = (json.dumps(info, indent=2, sort_keys=True) + "\n").encode("utf-8")
    first_seen, deduplicated = {}, 0
    partial = target.with_suffix(".partial")
    try:
        with open(partial, "wb") as raw:
            with gzip.GzipFile(filename="", fileobj=raw, mode="wb", mtime=0, compresslevel=9) as gz:
                with tarfile.open(fileobj=gz, mode="w", format=tarfile.GNU_FORMAT) as tar:
                    for name, data in ((INFO_NAME, info_bytes), (FILES_NAME, files_text)):
                        member = deterministic_info(name, size=len(data))
                        tar.addfile(member, io.BytesIO(data))
                    for rel, digest in members.items():
                        source = sources[rel]
                        if digest in first_seen:
                            tar.addfile(deterministic_info(rel, mtime=int(source.stat().st_mtime), link=first_seen[digest]))
                            deduplicated += 1
                            continue
                        first_seen[digest] = rel
                        member = deterministic_info(rel, size=source.stat().st_size, mtime=int(source.stat().st_mtime))
                        with open(source, "rb") as handle:
                            tar.addfile(member, handle)
        os.replace(partial, target)
    finally:
        if partial.exists():
            partial.unlink()
    archive_digest = sha256_file(target)
    (out / f"{target.name}.sha256").write_text(f"{archive_digest}  {target.name}\n", encoding="utf-8")
    (out / f"{stem}.files.sha256").write_bytes(files_text)
    sidecar = dict(info, archiveSha256=archive_digest, archiveBytes=target.stat().st_size, deduplicatedMembers=deduplicated,
                   scanBlocking=blocked, scanAllowed=allowed, scanWarnings=warnings)
    (out / f"{stem}.info.json").write_text(json.dumps(sidecar, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    print(f"Packed {len(members)} files ({deduplicated} stored as links to identical bytes) into {target.name}")
    print(f"  size   {target.stat().st_size}")
    print(f"  sha256 {archive_digest}")
    return 0


# --- reading archives safely -------------------------------------------------------------------------

RESERVED_NAMES = {"con", "prn", "aux", "nul", *(f"com{i}" for i in range(1, 10)), *(f"lpt{i}" for i in range(1, 10))}
BAD_CHARACTERS = re.compile(r'[<>:"|?*\x00-\x1f]')
DIGEST = re.compile(r"^[0-9a-f]{64}$")


def fmt(number):
    return f"{number:,}"


def safe_relative(name):
    """Accept only plain relative POSIX names that are also safe on Windows."""
    path = PurePosixPath(name)
    if (not name or len(name) > MAX_NAME_LENGTH or str(path) != name or path.is_absolute() or "\\" in name
            or BAD_CHARACTERS.search(name)):
        raise ToolError(f"Unsafe member name in archive: {name!r}")
    for part in path.parts:
        if part in (".", "..") or part != part.rstrip(". ") or part.split(".")[0].lower() in RESERVED_NAMES:
            raise ToolError(f"Unsafe member name in archive: {name!r}")
    return path


def copy_bounded(read, write, limit):
    """Copy a stream of exactly `limit` bytes and return its SHA-256.

    Never writes more than `limit` bytes, so a stream that repeats or never ends is stopped at the declared
    size instead of filling the disk.
    """
    digest = hashlib.sha256()
    total = 0
    while True:
        block = read(CHUNK)
        if not block:
            break
        total += len(block)
        if total > limit:
            raise ToolError(f"A stream is longer than its declared size of {fmt(limit)} bytes.")
        write(block)
        digest.update(block)
    if total != limit:
        raise ToolError(f"A stream ended after {fmt(total)} of its declared {fmt(limit)} bytes.")
    return digest.hexdigest()


def read_archive_metadata(tar):
    """Return (info, {relpath: sha256}) from the first two members, which must be the metadata."""
    data = {}
    for expected in (INFO_NAME, FILES_NAME):
        member = tar.next()
        if member is None or member.name != expected or not member.isreg() or member.size > (8 << 20):
            raise ToolError(f"Archive does not start with {expected}.")
        data[expected] = tar.extractfile(member).read()
    return json.loads(data[INFO_NAME]), parse_listing(data[FILES_NAME])


def parse_listing(data):
    """Parse `<sha256>  <relative path>` lines into {path: digest}, refusing unsafe or repeated names."""
    files, folded = {}, set()
    for line in data.decode("utf-8").splitlines():
        digest, _, rel = line.partition("  ")
        safe_relative(rel)
        if not DIGEST.match(digest) or rel in files or rel.lower() in folded:
            raise ToolError(f"Bad or duplicate line in the file list: {rel!r}")
        folded.add(rel.lower())
        files[rel] = digest
    if len(files) > MAX_MEMBERS:
        raise ToolError("Archive lists too many files.")
    return files


def inspect_archive(path):
    """Read an archive once. Validate every member, hash it within its declared size, and return a report.

    Raises ToolError for a structural problem (unsafe name, type, link, size or count). Content problems
    are collected in report["problems"].
    """
    archive = Path(path)
    problems = []
    sidecar = archive.with_name(archive.name + ".sha256")
    actual = sha256_file(archive)
    if sidecar.is_file():
        if sidecar.read_text(encoding="utf-8").split()[0] != actual:
            problems.append("archive digest does not match its .sha256 file")
    else:
        problems.append("no .sha256 file next to the archive")
    expected_by_path = {rel: d for e in load_manifest()["inputs"] for rel, d in entry_files(e).items()}
    members, regular, folded, total = [], {}, set(), 0
    with tarfile.open(archive, "r:gz") as tar:
        info, files = read_archive_metadata(tar)
        for position, member in enumerate(tar):
            if position < 2:
                continue  # the two metadata members were read above
            safe_relative(member.name)
            if len(members) >= MAX_MEMBERS:
                raise ToolError("Archive has too many members.")
            if member.name.lower() in folded:
                raise ToolError(f"Two members differ only by case: {member.name!r}")
            folded.add(member.name.lower())
            if member.name not in files:
                raise ToolError(f"Member is not listed in {FILES_NAME}: {member.name!r}")
            link = None
            if member.isreg():
                size = member.size
                if size > MAX_MEMBER_BYTES:
                    raise ToolError(f"Member is larger than the per-file limit: {member.name!r}")
                regular[member.name] = size
            elif member.islnk():
                link = member.linkname
                safe_relative(link)
                if link not in regular:  # a metadata file, a later member, another link or an unknown name
                    raise ToolError(f"Link {member.name!r} must point to an earlier regular member, not {link!r}.")
                size = regular[link]
            else:
                raise ToolError(f"Archive member {member.name!r} is not a regular file or a link to one.")
            total += size
            if total > MAX_RESTORE_BYTES:
                raise ToolError("Archive is larger than the restore safety limit.")
            digest = copy_bounded(tar.extractfile(member).read, lambda block: None, size)
            if files[member.name] != digest:
                problems.append(f"member differs from {FILES_NAME}: {member.name}")
            elif member.name in expected_by_path and expected_by_path[member.name] != digest:
                problems.append(f"member differs from the tracked manifest: {member.name}")
            members.append({"name": member.name, "size": size, "link": link, "mtime": int(member.mtime)})
    for rel in sorted(set(files) - {m["name"] for m in members}):
        problems.append(f"listed in {FILES_NAME} but missing: {rel}")
    return {"archive": archive, "sha256": actual, "info": info, "files": files, "members": members,
            "total": total, "problems": problems}


def inspect_any(path):
    return inspect_zip(path) if str(path).lower().endswith(".zip") else inspect_archive(path)


def cmd_check(args):
    report = inspect_any(args.archive)
    info = report["info"]
    print(f"Archive {report['archive'].name}: sha256 {report['sha256']}")
    print(f"  id {info['archive']} v{info['version']}, tier {info['tier']}, {len(report['members'])} payload files, "
          f"{fmt(report['total'])} bytes, base commit {info['baseCommit'][:12]}")
    if info.get("manifestSha256") != manifest_digest():
        print("  note: the manifest has changed since this archive was packed. Per-file digests above still apply.")
    for problem in report["problems"]:
        print(f"  PROBLEM: {problem}")
    print("  result:", "FAILED" if report["problems"] else "OK")
    return 1 if report["problems"] else 0


def free_space_at(path):
    probe = Path(path)
    while not probe.exists():
        probe = probe.parent
    return shutil.disk_usage(probe).free


def inside(real_root, candidate):
    root, other = os.path.normcase(str(real_root)), os.path.normcase(str(candidate))
    return other == root or other.startswith(root + os.sep)


def publish(temporary, target):
    """Move a finished file into place without ever replacing an existing one."""
    try:
        os.link(temporary, target)
    except FileExistsError:
        raise ToolError(f"{target.name} appeared while restoring. Nothing was replaced.")
    except OSError:  # a file system without hard links
        if os.path.lexists(target):
            raise ToolError(f"{target.name} appeared while restoring. Nothing was replaced.")
        os.rename(temporary, target)
        return
    os.unlink(temporary)


def write_member(tar, member, size, expected, target, real_dest):
    target.parent.mkdir(parents=True, exist_ok=True)
    if not inside(real_dest, os.path.realpath(target.parent)):
        raise ToolError(f"{member.name!r} would be written outside the destination (a link or junction in the path).")
    temporary = target.with_name(target.name + ".restoring")
    source = tar.extractfile(member)  # once per file: reading a fresh object each time repeats the first block
    try:
        with open(temporary, "xb") as out:
            digest = copy_bounded(source.read, out.write, size)
            out.flush()
            os.fsync(out.fileno())
        if digest != expected:
            raise ToolError(f"Digest mismatch after writing {member.name}.")
        os.utime(temporary, (member.mtime, member.mtime))
        publish(temporary, target)
    except OSError as error:
        if error.errno == errno.ENOSPC:
            raise ToolError(f"The disk filled up while writing {member.name}. The partial file was removed and "
                            "the files restored so far are complete. Free space and run restore again.") from error
        raise
    finally:
        if os.path.lexists(temporary):
            os.unlink(temporary)


def cmd_restore(args):
    archive = Path(args.archive)
    dest = Path(args.dest)
    report = inspect_any(archive)
    if report["problems"]:
        for problem in report["problems"]:
            print(f"  PROBLEM: {problem}")
        raise ToolError("Archive failed its integrity check. Nothing was restored.")
    real_dest = Path(os.path.realpath(dest))
    files, conflicts, present, planned, stale = report["files"], [], 0, {}, []
    for entry in report["members"]:
        target = real_dest / entry["name"]
        if os.path.lexists(target):
            if os.path.islink(target) or not target.is_file() or sha256_file(target) != files[entry["name"]]:
                conflicts.append(entry["name"])
            else:
                present += 1
            continue
        temporary = target.with_name(target.name + ".restoring")
        if os.path.lexists(temporary):
            stale.append(temporary)
        planned[entry["name"]] = entry
    if conflicts:
        for name in conflicts[:20]:
            print(f"CONFLICT {name}: a different file is already there. Move it aside and run restore again.")
        raise ToolError(f"{len(conflicts)} existing file(s) differ from the archive. Nothing was written.")
    needed = sum(entry["size"] for entry in planned.values())
    free = free_space_at(real_dest)
    if planned and free < needed + SPACE_MARGIN:
        raise ToolError(f"Not enough free space: {fmt(needed)} bytes plus a {fmt(SPACE_MARGIN)} byte margin are "
                        f"needed and {fmt(free)} are free. Nothing was written.")
    if args.dry_run:
        print(f"Dry run: would restore {len(planned)} file(s), {fmt(needed)} bytes; {present} already present and identical.")
        return 0
    for leftover in stale:
        print(f"Removing {leftover.name}, left behind by an interrupted restore.")
        leftover.unlink()
    restored = 0
    if archive.suffix.lower() == ".zip":
        with zipfile.ZipFile(archive) as zf:
            source = ZipSource(zf)
            for name, entry in planned.items():
                write_member(source, source.member(name), entry["size"], files[name], real_dest / name, real_dest)
                restored += 1
    else:
        with tarfile.open(archive, "r:gz") as tar:
            for position, member in enumerate(tar):
                if position < 2 or member.name not in planned:
                    continue
                entry = planned[member.name]
                write_member(tar, member, entry["size"], files[member.name], real_dest / member.name, real_dest)
                restored += 1
    print(f"Restored {restored} file(s), {fmt(needed)} bytes, under {real_dest.name}; {present} already present and identical.")
    return 0


# --- ZIP backups: the everyday route ------------------------------------------------------------------

BACKUP_DIR = "_backup"
ZIP_INFO = f"{BACKUP_DIR}/INFO.json"
ZIP_FILES = f"{BACKUP_DIR}/FILES.sha256"


class ZipSource:
    """Gives a ZipFile the two things write_member needs from a tar: extractfile() and a member with name and mtime."""

    def __init__(self, zf):
        self.zf = zf

    def member(self, name):
        item = self.zf.getinfo(name)
        stamp = time.mktime(item.date_time + (0, 0, -1)) if item.date_time[0] >= 1980 else 0
        return type("Member", (), {"name": name, "mtime": stamp})()

    def extractfile(self, member):
        return self.zf.open(member.name)


def zip_time(path):
    return time.gmtime(max(path.stat().st_mtime, 315532800))[:6]  # not before 1980, which ZIP cannot store


def write_zip(target, members, sources, info_bytes, files_text):
    """Write a ZIP with the payload at its relative paths and the file list and info under _backup/."""
    with zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED, compresslevel=6) as zf:
        for name, data in ((ZIP_FILES, files_text), (ZIP_INFO, info_bytes)):
            item = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
            item.compress_type, item.external_attr = zipfile.ZIP_DEFLATED, 0o644 << 16
            zf.writestr(item, data)
        for rel in sorted(members):
            source = sources[rel]
            item = zipfile.ZipInfo(rel, zip_time(source))
            item.compress_type, item.external_attr = zipfile.ZIP_DEFLATED, 0o644 << 16
            item.file_size = source.stat().st_size
            with open(source, "rb") as handle, zf.open(item, "w", force_zip64=item.file_size > (1 << 30)) as out:
                copy_bounded(handle.read, out.write, item.file_size)


def inspect_zip(path):
    """The ZIP counterpart of inspect_archive: validate every member, hash it within its declared size."""
    archive = Path(path)
    problems = []
    sidecar = archive.with_name(archive.name + ".sha256")
    actual = sha256_file(archive)
    if sidecar.is_file():
        if sidecar.read_text(encoding="utf-8").split()[0] != actual:
            problems.append("archive digest does not match its .sha256 file")
    else:
        problems.append("no .sha256 file next to the archive")
    expected_by_path = {rel: d for e in load_manifest()["inputs"] for rel, d in entry_files(e).items()}
    members, folded, total = [], set(), 0
    try:
        with zipfile.ZipFile(archive) as zf:
            items = zf.infolist()
            if len(items) > MAX_MEMBERS + 8:
                raise ToolError("Archive has too many members.")
            names = [i.filename for i in items]
            for needed in (ZIP_INFO, ZIP_FILES):
                if names.count(needed) != 1:
                    raise ToolError(f"Archive does not hold exactly one {needed}.")
                if zf.getinfo(needed).file_size > (8 << 20):
                    raise ToolError(f"{needed} is too large.")
            info, files = json.loads(zf.read(ZIP_INFO)), parse_listing(zf.read(ZIP_FILES))
            for item in items:
                name = item.filename
                if name in (ZIP_INFO, ZIP_FILES):
                    continue
                if name.endswith("/"):  # a folder entry written by some other tool: harmless, but the name must be safe
                    safe_relative(name[:-1])
                    continue
                safe_relative(name)
                if name == BACKUP_DIR or name.startswith(BACKUP_DIR + "/"):
                    raise ToolError(f"Unexpected member under {BACKUP_DIR}/: {name!r}")
                if name.lower() in folded:
                    raise ToolError(f"Two members are the same or differ only by case: {name!r}")
                folded.add(name.lower())
                if item.flag_bits & 0x1:
                    raise ToolError(f"Member is password protected: {name!r}")
                if item.compress_type not in (zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED):
                    raise ToolError(f"Member uses an unsupported compression method: {name!r}")
                kind = (item.external_attr >> 16) & 0o170000
                if kind not in (0, stat.S_IFREG):
                    raise ToolError(f"Archive member {name!r} is not a regular file.")
                if name not in files:
                    raise ToolError(f"Member is not listed in the file list: {name!r}")
                size = item.file_size
                if size > MAX_MEMBER_BYTES:
                    raise ToolError(f"Member is larger than the per-file limit: {name!r}")
                total += size
                if total > MAX_RESTORE_BYTES:
                    raise ToolError("Archive is larger than the restore safety limit.")
                with zf.open(item) as stream:
                    digest = copy_bounded(stream.read, lambda block: None, size)
                if files[name] != digest:
                    problems.append(f"member differs from the file list: {name}")
                elif name in expected_by_path and expected_by_path[name] != digest:
                    problems.append(f"member differs from the tracked manifest: {name}")
                members.append({"name": name, "size": size, "link": None, "mtime": 0})
    except (zipfile.BadZipFile, zlib.error, EOFError) as error:
        raise ToolError(f"Damaged ZIP archive: {error}") from error
    for rel in sorted(set(files) - {m["name"] for m in members}):
        problems.append(f"listed in the file list but missing: {rel}")
    return {"archive": archive, "sha256": actual, "info": info, "files": files, "members": members,
            "total": total, "problems": problems}


def existing_versions(folder, archive_id):
    """{version: set of file kinds} for every file of this archive id in a cloud category folder."""
    pattern = re.compile(r"-v(\d+)\.(zip|zip\.sha256|tar\.gz\.gpg|tar\.gz\.gpg\.sha256|tar\.gz|tar\.gz\.sha256|files\.sha256|info\.json)$")
    found, prefix = {}, f"downwind-{archive_id}"
    if folder.is_dir():
        for item in folder.iterdir():
            match = pattern.fullmatch(item.name[len(prefix):]) if item.name.startswith(prefix) else None
            if match:
                found.setdefault(int(match.group(1)), set()).add(match.group(2))
    return found


def place(temporary, target):
    """Move a finished file into place, across drives if needed, never replacing anything."""
    try:
        publish(temporary, target)
        return
    except ToolError:
        raise
    except OSError:
        pass  # another drive: copy, compare, then drop the temporary
    with open(temporary, "rb") as source, open(target, "xb") as out:
        shutil.copyfileobj(source, out, CHUNK)
        out.flush()
        os.fsync(out.fileno())
    if sha256_file(target) != sha256_file(temporary):
        os.unlink(target)
        raise ToolError(f"Copy of {target.name} did not match. It was removed.")
    os.unlink(temporary)


def default_folders():
    parent = REPO.parent
    return parent / "Downwind-cloud-backup", parent / "Downwind-private-backups"


def cmd_backup(args):
    """Package every approved archive whose content changed since its newest version. Never overwrites."""
    manifest = load_manifest()
    default_cloud, default_private = default_folders()
    cloud = Path(args.cloud).resolve() if args.cloud else default_cloud
    work = Path(args.work).resolve() if args.work else default_private / "work"
    staging = Path(args.staging).resolve() if args.staging else default_private / "staging"
    root = Path(args.root)
    for folder in (cloud, work, staging):
        if folder == REPO or REPO in folder.parents:
            raise ToolError("Refusing to use a folder inside the repository.")
    for folder in (work, staging):
        if inside(cloud, folder):
            raise ToolError("The work and staging folders must be outside the cloud folder, which is synchronized.")
    if not cloud.is_dir():
        raise ToolError("The cloud folder does not exist. Create it (and point Google Drive for desktop at it) or pass --cloud.")
    ids = [args.archive] if args.archive else [a["id"] for a in manifest["archives"]]
    wrote = 0
    for archive_id in ids:
        archive, entries = archive_entries(manifest, archive_id)
        refuse_restricted(entries)
        if any(e.get("origin") == "sanitized" for e in entries):
            sanitize_all(manifest, root, staging)
        verify_inputs(entries, root, staging)
        listing = files_listing(selected_files(entries))
        folder = cloud / archive["cloudFolder"]
        versions = existing_versions(folder, archive["id"])
        latest = max(versions, default=0)
        stem = f"downwind-{archive['id']}-v{latest}"
        recorded = folder / f"{stem}.files.sha256"
        if latest and recorded.is_file() and recorded.read_bytes() == listing:
            print(f"{archive['id']}: unchanged since v{latest}; nothing to do.")
            continue
        version = latest + 1
        stem = f"downwind-{archive['id']}-v{version}"
        if args.dry_run:
            print(f"{archive['id']}: would write {stem}.zip ({len(selected_files(entries))} files) into {archive['cloudFolder']}.")
            continue
        sources = {rel: entry_root(e, root, staging) / rel for e in entries for rel in entry_files(e)}
        members, excluded, _ = scan_and_select(entries, root, staging)
        listing = files_listing(members)
        commit, dirty = git_commit()
        info = {"archive": archive["id"], "version": version, "tier": archive["tier"], "baseCommit": commit,
                "treeWasDirty": dirty, "manifestSha256": manifest_digest(), "fileCount": len(members),
                "excludedByScan": sorted(excluded)}
        work.mkdir(parents=True, exist_ok=True)
        temp_zip = work / f"{stem}.zip"
        if temp_zip.exists():
            temp_zip.unlink()  # our own leftover from an interrupted run
        write_zip(temp_zip, members, sources, (json.dumps(info, indent=2, sort_keys=True) + "\n").encode("utf-8"), listing)
        digest = sha256_file(temp_zip)
        (work / f"{stem}.zip.sha256").write_text(f"{digest}  {stem}.zip\n", encoding="utf-8")
        (work / f"{stem}.files.sha256").write_bytes(listing)
        problems = inspect_zip(temp_zip)["problems"]
        if problems:
            raise ToolError(f"The new archive failed its own check: {problems[0]}. Nothing was copied to the cloud folder.")
        folder.mkdir(parents=True, exist_ok=True)
        for name in (f"{stem}.files.sha256", f"{stem}.zip", f"{stem}.zip.sha256"):  # the checksum last: its presence means complete
            place(work / name, folder / name)
            os.chmod(folder / name, stat.S_IREAD)
        if inspect_zip(folder / f"{stem}.zip")["problems"]:
            raise ToolError(f"{stem}.zip failed its check after copying. Do not rely on it.")
        size = (folder / f"{stem}.zip").stat().st_size
        print(f"{archive['id']}: wrote {stem}.zip, {fmt(size)} bytes, {len(members)} files, sha256 {digest}")
        wrote += 1
    if args.dry_run:
        print("Dry run: nothing was written to the cloud folder.")
    else:
        print(f"Done. {wrote} new archive(s). Google Drive for desktop uploads new files by itself; check its status icon.")
    return 0


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest="command", required=True)
    p = sub.add_parser("verify", help="check local inputs against the manifest")
    p.add_argument("--scope", default="release", choices=["release", "A", "B", "C", "D", "all"])
    p.add_argument("--root", default=str(DEFAULT_ROOT))
    p.add_argument("--staging", help="folder with sanitized copies, as written by sanitize")
    p.set_defaults(run=cmd_verify)
    p = sub.add_parser("scan", help="scan inputs for sensitive material (by file and category)")
    p.add_argument("--archive")
    p.add_argument("--all", action="store_true", help="include tier D inputs (slow: scans the NDK archive)")
    p.add_argument("--detail", action="store_true", help="list the archive members behind each finding")
    p.add_argument("--root", default=str(DEFAULT_ROOT))
    p.add_argument("--staging", help="folder with sanitized copies")
    p.set_defaults(run=cmd_scan)
    p = sub.add_parser("pack", help="write a versioned archive and its checksums outside the repository")
    p.add_argument("--archive", required=True)
    p.add_argument("--out", required=True)
    p.add_argument("--root", default=str(DEFAULT_ROOT))
    p.add_argument("--staging", help="folder with sanitized copies")
    p.set_defaults(run=cmd_pack)
    p = sub.add_parser("sanitize", help="write redacted copies of listed evidence files to a staging folder")
    p.add_argument("--staging", required=True)
    p.add_argument("--root", default=str(DEFAULT_ROOT))
    p.set_defaults(run=cmd_sanitize)
    p = sub.add_parser("backup", help="write new or changed approved inputs as versioned ZIPs into the cloud folder")
    p.add_argument("--archive", help="only this archive id (default: all)")
    p.add_argument("--cloud", help="the synchronized folder (default: Downwind-cloud-backup next to the clone)")
    p.add_argument("--work", help="scratch folder outside the cloud folder (default: Downwind-private-backups/work)")
    p.add_argument("--staging", help="where sanitized copies are kept (default: Downwind-private-backups/staging)")
    p.add_argument("--root", default=str(DEFAULT_ROOT))
    p.add_argument("--dry-run", action="store_true", help="show what would be written; the staging folder may still be filled")
    p.set_defaults(run=cmd_backup)
    p = sub.add_parser("check", help="validate an archive's integrity")
    p.add_argument("archive")
    p.set_defaults(run=cmd_check)
    p = sub.add_parser("restore", help="extract an archive without overwriting different files")
    p.add_argument("archive")
    p.add_argument("--dest", default=str(DEFAULT_ROOT))
    p.add_argument("--dry-run", action="store_true")
    p.set_defaults(run=cmd_restore)
    p = sub.add_parser("hash", help="print size and SHA-256 of files")
    p.add_argument("paths", nargs="+")
    p.set_defaults(run=cmd_hash)
    args = parser.parse_args(argv)
    try:
        return args.run(args)
    except ToolError as error:
        print(f"ERROR: {error}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
