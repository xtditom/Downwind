"""Tests for build_inputs.py. They use temporary folders only and never touch `.native-work`."""
import argparse
import contextlib
import errno
import hashlib
import io
import json
import os
import tarfile
import stat
import tempfile
import unittest
import zipfile
from unittest import mock
from pathlib import Path

import build_inputs as tool


def digest(data):
    return hashlib.sha256(data).hexdigest()


class Workspace:
    """A fake `.native-work` with two entries, one of them a set that holds two identical files."""

    def __init__(self, testcase):
        self.dir = tempfile.TemporaryDirectory()
        testcase.addCleanup(self.dir.cleanup)
        base = Path(self.dir.name)
        self.root, self.out, self.dest = base / "root", base / "out", base / "dest"
        for folder in (self.root / "inputs", self.root / "set"):
            folder.mkdir(parents=True)
        self.single = b"single input\n"
        self.twin = b"identical bytes\n" * 100
        (self.root / "inputs" / "one.bin").write_bytes(self.single)
        (self.root / "set" / "a.txt").write_bytes(self.twin)
        (self.root / "set" / "b.txt").write_bytes(self.twin)
        manifest = {
            "schema": 1,
            "archives": [{"id": "test-archive", "version": 1, "tier": "A", "title": "t", "entries": ["one", "twins"],
                          "cloudFolder": "01-Cat"}],
            "inputs": [
                {"id": "one", "kind": "file", "path": "inputs/one.bin", "tier": "A", "role": "release",
                 "size": len(self.single), "sha256": digest(self.single)},
                {"id": "twins", "kind": "set", "path": "set", "exact": True, "tier": "A", "role": "release",
                 "files": {"a.txt": digest(self.twin), "b.txt": digest(self.twin)}},
            ],
        }
        self.manifest_path = base / "manifest.json"
        self.manifest_path.write_text(json.dumps(manifest), encoding="utf-8")
        self.old_manifest = tool.MANIFEST
        tool.MANIFEST = self.manifest_path
        testcase.addCleanup(lambda: setattr(tool, "MANIFEST", self.old_manifest))

    def pack(self):
        args = argparse.Namespace(archive="test-archive", out=str(self.out), root=str(self.root), staging=None)
        with contextlib.redirect_stdout(io.StringIO()):
            tool.cmd_pack(args)
        return self.out / "downwind-test-archive-v1.tar.gz"


def quiet(function, *args):
    with contextlib.redirect_stdout(io.StringIO()):
        return function(*args)


class ManifestChecks(unittest.TestCase):
    def test_verify_reports_missing_and_mismatched_files(self):
        work = Workspace(self)
        manifest = tool.load_manifest()
        self.assertTrue(all(status == "OK" for entry in manifest["inputs"] for _, status in tool.check_entry(entry, work.root)))
        (work.root / "inputs" / "one.bin").write_bytes(b"changed")
        (work.root / "set" / "b.txt").unlink()
        (work.root / "set" / "extra.txt").write_bytes(b"not listed")
        statuses = {rel: status for entry in manifest["inputs"] for rel, status in tool.check_entry(entry, work.root)}
        self.assertEqual(statuses["inputs/one.bin"], "MISMATCH")
        self.assertEqual(statuses["set/b.txt"], "MISSING")
        self.assertEqual(statuses["set/extra.txt"], "UNLISTED")


class NameSafety(unittest.TestCase):
    def test_unsafe_names_are_rejected(self):
        for name in ("/etc/passwd", "../escape", "a/../../escape", "C:/x", "a\\b", "a//b", "", "inputs/./x", "x:stream"):
            with self.assertRaises(tool.ToolError, msg=name):
                tool.safe_relative(name)
        self.assertEqual(str(tool.safe_relative("inputs/one.bin")), "inputs/one.bin")


class ArchiveRoundTrip(unittest.TestCase):
    def test_pack_check_restore_and_dedupe(self):
        work = Workspace(self)
        archive = work.pack()
        self.assertEqual(quiet(tool.cmd_check, argparse.Namespace(archive=str(archive))), 0)
        with tarfile.open(archive) as tar:
            kinds = {member.name: member.type for member in tar}
        self.assertEqual(kinds["set/b.txt"], tarfile.LNKTYPE)  # identical bytes stored once
        args = argparse.Namespace(archive=str(archive), dest=str(work.dest), dry_run=False)
        self.assertEqual(quiet(tool.cmd_restore, args), 0)
        self.assertEqual((work.dest / "set" / "b.txt").read_bytes(), work.twin)
        self.assertEqual((work.dest / "inputs" / "one.bin").read_bytes(), work.single)
        self.assertEqual(quiet(tool.cmd_restore, args), 0)  # second run: nothing to do

    def test_pack_is_repeatable(self):
        work = Workspace(self)
        first = tool.sha256_file(work.pack())
        work.out = work.out.parent / "out2"
        self.assertEqual(first, tool.sha256_file(work.pack()))

    def test_restore_never_overwrites_a_different_file(self):
        work = Workspace(self)
        archive = work.pack()
        (work.dest / "inputs").mkdir(parents=True)
        target = work.dest / "inputs" / "one.bin"
        target.write_bytes(b"someone else's file")
        with self.assertRaises(tool.ToolError):
            quiet(tool.cmd_restore, argparse.Namespace(archive=str(archive), dest=str(work.dest), dry_run=False))
        self.assertEqual(target.read_bytes(), b"someone else's file")
        self.assertFalse((work.dest / "set").exists())  # nothing was written

    def test_corrupt_archive_fails_the_check(self):
        work = Workspace(self)
        archive = work.pack()
        data = bytearray(archive.read_bytes())
        data[len(data) // 2] ^= 0xFF
        archive.write_bytes(bytes(data))
        try:
            result = quiet(tool.cmd_check, argparse.Namespace(archive=str(archive)))
        except (tool.ToolError, OSError, EOFError, tarfile.TarError):
            return  # a damaged stream may fail while reading, which also counts as detected
        self.assertNotEqual(result, 0)

    def test_pack_refuses_to_write_inside_the_repository(self):
        work = Workspace(self)
        args = argparse.Namespace(archive="test-archive", out=str(tool.REPO / "tools" / "never"), root=str(work.root), staging=None)
        with self.assertRaises(tool.ToolError):
            quiet(tool.cmd_pack, args)
        self.assertFalse((tool.REPO / "tools" / "never").exists())


class Scan(unittest.TestCase):
    def scan(self, data, allow=()):
        with tempfile.TemporaryDirectory() as folder:
            (Path(folder) / "f.bin").write_bytes(data)
            entry = {"id": "x", "kind": "file", "path": "f.bin", "sha256": "", "scanAllow": list(allow)}
            findings = tool.scan_entries([entry], Path(folder))
            return tool.classify(findings, tool.entry_lookup([entry]))

    def test_key_material_is_flagged_but_a_bare_header_is_not(self):
        key = b"-----BEGIN PRIVATE KEY-----\n" + b"A" * 64 + b"\n-----END PRIVATE KEY-----\n"
        blocked, _, _ = self.scan(key)
        self.assertIn("private-key", blocked["f.bin"])
        blocked, _, _ = self.scan(b"parser looks for -----BEGIN PRIVATE KEY----- here")
        self.assertEqual(blocked, {})

    def test_reviewed_categories_move_to_allowed(self):
        key = b"-----BEGIN RSA PRIVATE KEY-----\n" + b"B" * 64
        blocked, allowed, _ = self.scan(key, allow=["private-key"])
        self.assertEqual((blocked, list(allowed["f.bin"])), ({}, ["private-key"]))

    def test_base64_lookalikes_are_not_cloud_keys(self):
        blocked, _, _ = self.scan(b"xxAKIAAAAAAAAAAAAAAAAAAAAAA/yy")
        self.assertEqual(blocked, {})


# --- archive builder for hostile and edge-case archives ---------------------------------------------

def build_archive(path, members, files=None, sidecar=True):
    """Write a .tar.gz with the two metadata members first.

    members: list of (name, kind, payload) where kind is "file", "link" (payload = target name),
    "symlink" or "dir". `files` overrides the FILES.sha256 content ({name: digest}).
    """
    contents = {name: payload for name, kind, payload in members if kind == "file"}
    if files is None:
        files = {}
        for name, kind, payload in members:
            if kind == "file":
                files[name] = digest(payload)
            elif kind == "link" and payload in contents:
                files[name] = digest(contents[payload])
            else:
                files[name] = "0" * 64
    listing = "".join(f"{d}  {n}\n" for n, d in files.items()).encode()
    info = json.dumps({"archive": "t", "version": 1, "tier": "A", "baseCommit": "0" * 40, "manifestSha256": ""}).encode()
    with tarfile.open(path, "w:gz") as tar:
        for name, data in ((tool.INFO_NAME, info), (tool.FILES_NAME, listing)):
            item = tarfile.TarInfo(name)
            item.size = len(data)
            tar.addfile(item, io.BytesIO(data))
        for name, kind, payload in members:
            item = tarfile.TarInfo(name)
            if kind == "file":
                item.size = len(payload)
                tar.addfile(item, io.BytesIO(payload))
            elif kind == "link":
                item.type, item.linkname = tarfile.LNKTYPE, payload
                tar.addfile(item)
            elif kind == "symlink":
                item.type, item.linkname = tarfile.SYMTYPE, payload
                tar.addfile(item)
            else:
                item.type = tarfile.DIRTYPE
                tar.addfile(item)
    if sidecar:
        Path(str(path) + ".sha256").write_text(f"{tool.sha256_file(path)}  {Path(path).name}\n", encoding="ascii")
    return Path(path)


class Scratch:
    def __init__(self, testcase):
        self.dir = tempfile.TemporaryDirectory()
        testcase.addCleanup(self.dir.cleanup)
        self.base = Path(self.dir.name)
        self.dest = self.base / "dest"
        self.manifest = self.base / "manifest.json"
        self.manifest.write_text(json.dumps({"schema": 1, "archives": [], "inputs": []}), encoding="utf-8")
        old = tool.MANIFEST
        tool.MANIFEST = self.manifest
        testcase.addCleanup(lambda: setattr(tool, "MANIFEST", old))

    def archive(self, members, name="a.tar.gz", **kwargs):
        return build_archive(self.base / name, members, **kwargs)

    def restore(self, archive, dry_run=False):
        return quiet(tool.cmd_restore, argparse.Namespace(archive=str(archive), dest=str(self.dest), dry_run=dry_run))


class HostileArchives(unittest.TestCase):
    def refused(self, members, **kwargs):
        scratch = Scratch(self)
        archive = scratch.archive(members, **kwargs)
        with self.assertRaises(tool.ToolError):
            tool.inspect_archive(archive)
        with self.assertRaises(tool.ToolError):
            scratch.restore(archive)
        self.assertFalse(scratch.dest.exists() and any(scratch.dest.rglob("*")), "nothing may be written")

    def test_unsafe_member_names(self):
        for name in ("../escape.txt", "/abs.txt", "C:/drive.txt", "a/../../b.txt", "con.txt", "dir/NUL", "trail.",
                     "space ", "bad<name>.txt", "x" * 300):
            with self.subTest(name=name):
                self.refused([(name, "file", b"x")], files={name: digest(b"x")} if len(name) < 1000 else None)

    def test_names_that_differ_only_by_case(self):
        self.refused([("A.txt", "file", b"1"), ("a.txt", "file", b"2")])

    def test_member_types_other_than_files_and_links(self):
        self.refused([("link", "symlink", "/etc/passwd")])
        self.refused([("folder", "dir", None)])

    def test_unlisted_member(self):
        self.refused([("ok.txt", "file", b"x"), ("extra.txt", "file", b"y")], files={"ok.txt": digest(b"x")})

    def test_hard_link_targets(self):
        self.refused([("l.txt", "link", "later.txt"), ("later.txt", "file", b"x")])           # target comes later
        self.refused([("l.txt", "link", "missing.txt")])                                         # no such member
        self.refused([("l.txt", "link", tool.FILES_NAME)])                                       # a metadata member
        self.refused([("a.txt", "file", b"x"), ("l1.txt", "link", "a.txt"), ("l2.txt", "link", "l1.txt")])  # link to a link
        self.refused([("l.txt", "link", "../outside")])                                          # unsafe target

    def test_a_legitimate_hard_link_is_accepted(self):
        scratch = Scratch(self)
        archive = scratch.archive([("a.txt", "file", b"same"), ("b.txt", "link", "a.txt")])
        self.assertEqual(tool.inspect_archive(archive)["problems"], [])
        self.assertEqual(scratch.restore(archive), 0)
        self.assertEqual((scratch.dest / "b.txt").read_bytes(), b"same")

    def test_size_limits(self):
        scratch = Scratch(self)
        archive = scratch.archive([("a.txt", "file", b"0123456789"), ("b.txt", "file", b"0123456789x")])
        with mock.patch.object(tool, "MAX_RESTORE_BYTES", 15), self.assertRaises(tool.ToolError):
            tool.inspect_archive(archive)
        with mock.patch.object(tool, "MAX_MEMBER_BYTES", 10), self.assertRaises(tool.ToolError):
            tool.inspect_archive(archive)
        with mock.patch.object(tool, "MAX_MEMBERS", 1), self.assertRaises(tool.ToolError):
            tool.inspect_archive(archive)

    def test_a_member_whose_content_differs_from_the_listing_is_reported_and_not_restored(self):
        scratch = Scratch(self)
        archive = scratch.archive([("a.txt", "file", b"real")], files={"a.txt": digest(b"claimed")})
        self.assertTrue(tool.inspect_archive(archive)["problems"])
        with self.assertRaises(tool.ToolError):
            scratch.restore(archive)
        self.assertFalse((scratch.dest / "a.txt").exists())

    def test_missing_sidecar_fails_the_check(self):
        scratch = Scratch(self)
        archive = scratch.archive([("a.txt", "file", b"x")], sidecar=False)
        self.assertTrue(any("sha256" in p for p in tool.inspect_archive(archive)["problems"]))


class RepeatedChunkIncident(unittest.TestCase):
    """The first restore read the first block of a file over and over until the disk was full."""

    class Endless:
        def __init__(self):
            self.reads = 0

        def read(self, size=-1):
            self.reads += 1
            if self.reads > 1000:
                raise AssertionError("the copy did not stop")
            return b"A" * max(size, 1)

    def test_a_stream_that_repeats_is_stopped_at_the_declared_size(self):
        written = []
        with mock.patch.object(tool, "CHUNK", 8), self.assertRaises(tool.ToolError):
            tool.copy_bounded(self.Endless().read, written.append, 100)
        self.assertLessEqual(sum(map(len, written)), 100)

    def test_a_short_stream_is_an_error(self):
        data = io.BytesIO(b"short")
        with self.assertRaises(tool.ToolError):
            tool.copy_bounded(data.read, lambda block: None, 100)

    def test_write_member_leaves_no_partial_file_for_an_endless_stream(self):
        scratch = Scratch(self)
        scratch.dest.mkdir()
        stream = self.Endless()
        tar = mock.Mock()
        tar.extractfile.return_value = stream
        member = mock.Mock(mtime=0)
        member.name = "big.bin"
        with mock.patch.object(tool, "CHUNK", 8), self.assertRaises(tool.ToolError):
            tool.write_member(tar, member, 64, "0" * 64, scratch.dest / "big.bin", scratch.dest.resolve())
        self.assertEqual(list(scratch.dest.iterdir()), [])
        self.assertLessEqual(stream.reads, 64 // 8 + 1)

    def test_each_file_is_opened_once_per_pass_whatever_its_size(self):
        scratch = Scratch(self)
        payload = bytes(range(256)) * 40  # 10 KiB, 2,560 blocks of 4 bytes
        archive = scratch.archive([("big.bin", "file", payload), ("copy.bin", "link", "big.bin")])
        calls = []
        original = tarfile.TarFile.extractfile

        def counting(self_, member):
            calls.append(getattr(member, "name", member))
            return original(self_, member)

        with mock.patch.object(tool, "CHUNK", 4), mock.patch.object(tarfile.TarFile, "extractfile", counting):
            self.assertEqual(scratch.restore(archive), 0)
        # Two passes (inspect, write). tarfile also opens a link's target, so big.bin counts for copy.bin too.
        self.assertLessEqual(calls.count("big.bin"), 4)
        self.assertLessEqual(calls.count("copy.bin"), 2)
        self.assertEqual((scratch.dest / "big.bin").read_bytes(), payload)
        self.assertEqual((scratch.dest / "copy.bin").read_bytes(), payload)

    def test_restore_never_writes_more_than_the_archive_declares(self):
        scratch = Scratch(self)
        archive = scratch.archive([("a.bin", "file", b"x" * 5000), ("b.bin", "file", b"y" * 3000)])
        self.assertEqual(scratch.restore(archive), 0)
        total = sum(p.stat().st_size for p in scratch.dest.rglob("*") if p.is_file())
        self.assertEqual(total, 8000)
        self.assertEqual([p for p in scratch.dest.rglob("*.restoring")], [])


class DiskSpaceAndInterruption(unittest.TestCase):
    def two_files(self, scratch):
        return scratch.archive([("a.bin", "file", b"a" * 1000), ("b.bin", "file", b"b" * 1000)])

    def test_not_enough_free_space_refuses_before_writing(self):
        scratch = Scratch(self)
        archive = self.two_files(scratch)
        with mock.patch.object(tool, "free_space_at", return_value=tool.SPACE_MARGIN + 1999), \
                self.assertRaises(tool.ToolError) as caught:
            scratch.restore(archive)
        self.assertIn("free space", str(caught.exception))
        self.assertFalse(scratch.dest.exists() and any(scratch.dest.rglob("*")))

    def test_exactly_enough_space_is_accepted(self):
        scratch = Scratch(self)
        archive = self.two_files(scratch)
        with mock.patch.object(tool, "free_space_at", return_value=tool.SPACE_MARGIN + 2000):
            self.assertEqual(scratch.restore(archive), 0)

    def test_dry_run_writes_nothing_and_still_checks_space(self):
        scratch = Scratch(self)
        archive = self.two_files(scratch)
        self.assertEqual(scratch.restore(archive, dry_run=True), 0)
        self.assertFalse(scratch.dest.exists() and any(scratch.dest.rglob("*")))
        with mock.patch.object(tool, "free_space_at", return_value=0), self.assertRaises(tool.ToolError):
            scratch.restore(archive, dry_run=True)

    def test_space_check_counts_only_files_still_missing(self):
        scratch = Scratch(self)
        archive = self.two_files(scratch)
        scratch.restore(archive)
        with mock.patch.object(tool, "free_space_at", return_value=0):
            self.assertEqual(scratch.restore(archive), 0)  # everything is present: nothing to write

    def test_the_disk_filling_up_removes_the_partial_file_and_keeps_earlier_ones(self):
        scratch = Scratch(self)
        archive = self.two_files(scratch)
        real_fsync, calls = os.fsync, []

        def failing(fd):
            calls.append(fd)
            if len(calls) == 2:
                raise OSError(errno.ENOSPC, "No space left on device")
            return real_fsync(fd)

        with mock.patch.object(os, "fsync", failing), self.assertRaises(tool.ToolError) as caught:
            scratch.restore(archive)
        self.assertIn("disk filled up", str(caught.exception))
        self.assertTrue((scratch.dest / "a.bin").is_file())
        self.assertFalse((scratch.dest / "b.bin").exists())
        self.assertEqual(list(scratch.dest.rglob("*.restoring")), [])
        self.assertEqual(scratch.restore(archive), 0)  # a rerun completes the job
        self.assertEqual((scratch.dest / "b.bin").read_bytes(), b"b" * 1000)

    def test_an_interrupted_restore_keeps_finished_files_and_a_rerun_completes(self):
        scratch = Scratch(self)
        archive = self.two_files(scratch)
        original, count = tool.write_member, []

        def interrupted(*args, **kwargs):
            count.append(1)
            if len(count) == 2:
                raise KeyboardInterrupt
            return original(*args, **kwargs)

        with mock.patch.object(tool, "write_member", interrupted), self.assertRaises(KeyboardInterrupt):
            scratch.restore(archive)
        self.assertEqual((scratch.dest / "a.bin").read_bytes(), b"a" * 1000)
        self.assertFalse((scratch.dest / "b.bin").exists())
        self.assertEqual(scratch.restore(archive), 0)
        self.assertEqual((scratch.dest / "b.bin").read_bytes(), b"b" * 1000)

    def test_an_interruption_inside_a_copy_removes_the_temporary_file(self):
        scratch = Scratch(self)
        archive = self.two_files(scratch)
        with mock.patch.object(tool, "copy_bounded", side_effect=KeyboardInterrupt), self.assertRaises(KeyboardInterrupt):
            scratch.restore(archive)
        self.assertEqual(list(scratch.dest.rglob("*")), [])

    def test_a_temp_file_left_by_a_killed_process_is_cleaned_and_never_mistaken_for_the_result(self):
        scratch = Scratch(self)
        archive = self.two_files(scratch)
        scratch.dest.mkdir()
        (scratch.dest / "b.bin.restoring").write_bytes(b"half a fi")
        self.assertEqual(scratch.restore(archive), 0)
        self.assertEqual((scratch.dest / "b.bin").read_bytes(), b"b" * 1000)
        self.assertFalse((scratch.dest / "b.bin.restoring").exists())

    def test_a_truncated_archive_restores_nothing(self):
        scratch = Scratch(self)
        archive = self.two_files(scratch)
        data = archive.read_bytes()
        archive.write_bytes(data[: len(data) * 2 // 3])
        with self.assertRaises((tool.ToolError, EOFError, tarfile.TarError, OSError)):
            scratch.restore(archive)
        self.assertFalse(scratch.dest.exists() and any(scratch.dest.rglob("*")))


class ExistingFileProtection(unittest.TestCase):
    def test_an_identical_file_is_left_alone_and_a_different_one_blocks_everything(self):
        scratch = Scratch(self)
        archive = scratch.archive([("a.bin", "file", b"a"), ("b.bin", "file", b"b")])
        scratch.dest.mkdir()
        (scratch.dest / "a.bin").write_bytes(b"a")
        (scratch.dest / "b.bin").write_bytes(b"not b")
        with self.assertRaises(tool.ToolError):
            scratch.restore(archive)
        self.assertEqual((scratch.dest / "b.bin").read_bytes(), b"not b")

    def test_a_directory_at_the_target_is_a_conflict(self):
        scratch = Scratch(self)
        archive = scratch.archive([("a.bin", "file", b"a"), ("z.bin", "file", b"z")])
        (scratch.dest / "a.bin").mkdir(parents=True)
        with self.assertRaises(tool.ToolError):
            scratch.restore(archive)
        self.assertFalse((scratch.dest / "z.bin").exists())

    def test_a_file_that_appears_during_the_restore_is_not_replaced(self):
        scratch = Scratch(self)
        archive = scratch.archive([("a.bin", "file", b"a")])
        scratch.dest.mkdir()
        original = tool.publish

        def late(temporary, target):
            target.write_bytes(b"appeared late")
            return original(temporary, target)

        with mock.patch.object(tool, "publish", late), self.assertRaises(tool.ToolError):
            scratch.restore(archive)
        self.assertEqual((scratch.dest / "a.bin").read_bytes(), b"appeared late")
        self.assertEqual(list(scratch.dest.glob("*.restoring")), [])

    def test_a_symlink_at_the_target_or_in_the_path_is_refused(self):
        scratch = Scratch(self)
        archive = scratch.archive([("sub/a.bin", "file", b"a")])
        outside = scratch.base / "outside"
        outside.mkdir()
        scratch.dest.mkdir()
        try:
            os.symlink(outside, scratch.dest / "sub", target_is_directory=True)
        except (OSError, NotImplementedError):
            self.skipTest("symbolic links are not available here")
        with self.assertRaises(tool.ToolError):
            scratch.restore(archive)
        self.assertEqual(list(outside.iterdir()), [])


class Sanitizing(unittest.TestCase):
    def test_private_values_are_redacted_and_the_public_sample_is_kept(self):
        text = ("/data/app/~~AbC123==/me.ditom.downwind-XyZ==/base.apk user u0_a207\n"
                "Downwind-privateID01-1080p.mp4 Downwind-jNQXAC9IVRw-720p.mp4 at C:\\Users\\x\\y file:///D:/a/b.txt\n")
        result = tool.sanitize_text(text)
        for secret in ("AbC123", "u0_a207", "privateID01", "Users", "D:/"):
            self.assertNotIn(secret, result)
        self.assertIn("<install-dir>", result)
        self.assertIn("u0_aNNN", result)
        self.assertIn("<private-video-id>", result)
        self.assertIn("Downwind-jNQXAC9IVRw-720p.mp4", result)

    def test_text_that_still_looks_private_is_refused(self):
        with self.assertRaises(tool.ToolError):
            tool.sanitize_text("/data/app/~~onlyhalf/other.package-1/base.apk")


# --- the everyday ZIP backup -------------------------------------------------------------------------

class BackupWorkflow(unittest.TestCase):
    def setUp(self):
        self.work_ = Workspace(self)
        base = self.work_.root.parent
        self.cloud, self.scratch, self.staging = base / "cloud", base / "scratch", base / "staging"
        self.cloud.mkdir()

    def backup(self, **overrides):
        values = dict(archive=None, cloud=str(self.cloud), work=str(self.scratch), staging=str(self.staging),
                      root=str(self.work_.root), dry_run=False)
        values.update(overrides)
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = tool.cmd_backup(argparse.Namespace(**values))
        self.assertEqual(code, 0)
        return out.getvalue()

    def zips(self):
        return sorted(p.name for p in (self.cloud / "01-Cat").glob("*.zip")) if (self.cloud / "01-Cat").exists() else []

    def change_input(self, data):
        (self.work_.root / "inputs" / "one.bin").write_bytes(data)
        manifest = json.loads(self.work_.manifest_path.read_text())
        manifest["inputs"][0]["sha256"], manifest["inputs"][0]["size"] = digest(data), len(data)
        self.work_.manifest_path.write_text(json.dumps(manifest))

    def test_first_run_writes_a_verified_read_only_zip_and_leaves_no_scratch_files(self):
        self.backup()
        folder = self.cloud / "01-Cat"
        self.assertEqual(sorted(p.name for p in folder.iterdir()),
                         ["downwind-test-archive-v1.files.sha256", "downwind-test-archive-v1.zip", "downwind-test-archive-v1.zip.sha256"])
        for item in folder.iterdir():
            self.assertFalse(os.stat(item).st_mode & stat.S_IWRITE, item.name)
        self.assertEqual(list(self.scratch.iterdir()), [])
        self.assertEqual(quiet(tool.cmd_check, argparse.Namespace(archive=str(folder / "downwind-test-archive-v1.zip"))), 0)

    def test_the_zip_keeps_relative_paths_and_restores_with_the_normal_tool(self):
        self.backup()
        archive = self.cloud / "01-Cat" / "downwind-test-archive-v1.zip"
        with zipfile.ZipFile(archive) as zf:
            self.assertEqual(sorted(zf.namelist()), ["_backup/FILES.sha256", "_backup/INFO.json", "inputs/one.bin", "set/a.txt", "set/b.txt"])
        args = argparse.Namespace(archive=str(archive), dest=str(self.work_.dest), dry_run=False)
        self.assertEqual(quiet(tool.cmd_restore, args), 0)
        self.assertEqual((self.work_.dest / "inputs" / "one.bin").read_bytes(), self.work_.single)
        self.assertEqual((self.work_.dest / "set" / "b.txt").read_bytes(), self.work_.twin)
        self.assertFalse((self.work_.dest / "_backup").exists())
        self.assertEqual(quiet(tool.cmd_restore, args), 0)  # nothing left to do

    def test_an_unchanged_set_is_not_packaged_again(self):
        self.backup()
        before = {p.name: p.stat().st_mtime for p in (self.cloud / "01-Cat").iterdir()}
        self.assertIn("unchanged since v1", self.backup())
        self.assertEqual(before, {p.name: p.stat().st_mtime for p in (self.cloud / "01-Cat").iterdir()})

    def test_a_changed_input_makes_a_new_version_and_keeps_the_old_one(self):
        self.backup()
        v1 = self.cloud / "01-Cat" / "downwind-test-archive-v1.zip"
        first = v1.read_bytes()
        self.change_input(b"a newer input\n")
        self.backup()
        self.assertEqual(self.zips(), ["downwind-test-archive-v1.zip", "downwind-test-archive-v2.zip"])
        self.assertEqual(v1.read_bytes(), first)
        self.assertIn("unchanged since v2", self.backup())

    def test_an_existing_encrypted_version_with_the_same_content_counts_as_current(self):
        folder = self.cloud / "01-Cat"
        folder.mkdir()
        listing = tool.files_listing(tool.selected_files(tool.archive_entries(tool.load_manifest(), "test-archive")[1]))
        (folder / "downwind-test-archive-v1.tar.gz.gpg").write_bytes(b"encrypted")
        (folder / "downwind-test-archive-v1.files.sha256").write_bytes(listing)
        self.assertIn("unchanged since v1", self.backup())
        self.assertEqual(self.zips(), [])
        self.change_input(b"changed\n")
        self.backup()
        self.assertEqual(self.zips(), ["downwind-test-archive-v2.zip"])
        self.assertEqual((folder / "downwind-test-archive-v1.tar.gz.gpg").read_bytes(), b"encrypted")

    def test_a_dry_run_writes_nothing_to_the_cloud_folder(self):
        self.assertIn("would write", self.backup(dry_run=True))
        self.assertEqual(list(self.cloud.iterdir()), [])

    def test_a_changed_or_missing_input_stops_before_anything_is_written(self):
        (self.work_.root / "inputs" / "one.bin").write_bytes(b"not what the manifest says")
        with self.assertRaises(tool.ToolError):
            self.backup()
        self.assertEqual(list(self.cloud.iterdir()), [])

    def test_folders_must_be_sensible(self):
        with self.assertRaises(tool.ToolError):
            self.backup(cloud=str(self.cloud / "missing"))
        with self.assertRaises(tool.ToolError):
            self.backup(work=str(self.cloud / "scratch"))          # scratch inside the synchronized folder
        with self.assertRaises(tool.ToolError):
            self.backup(staging=str(tool.REPO / "tools" / "never"))  # inside the repository
        self.assertFalse((tool.REPO / "tools" / "never").exists())

    def test_restricted_material_is_refused_even_if_a_manifest_lists_it(self):
        for path in ("actual-player-e16/private/player.js", "sandbox-e25/replay-assets/a.bin", "keys/release.jks"):
            with self.subTest(path=path):
                entry = {"id": "x", "kind": "file", "path": path, "sha256": "0" * 64}
                with self.assertRaises(tool.ToolError):
                    tool.refuse_restricted([entry])

    def test_an_interrupted_run_leaves_the_cloud_folder_without_a_partial_version(self):
        with mock.patch.object(tool, "place", side_effect=[None, KeyboardInterrupt]), \
                mock.patch.object(os, "chmod"), self.assertRaises(KeyboardInterrupt):
            self.backup()
        self.assertEqual(self.zips(), [])  # the zip was never placed; the checksum comes last


def build_zip(path, items, sidecar=True):
    """items: list of (name, data, extra) where extra may hold flag_bits, attr and listed digest."""
    listing, names = {}, []
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as zf:
        for name, data, extra in items:
            item = zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0))
            item.compress_type = zipfile.ZIP_DEFLATED
            item.external_attr = extra.get("attr", 0o644 << 16)
            item.flag_bits |= extra.get("flag", 0)
            zf.writestr(item, data)
            if not name.endswith("/") and not name.startswith("_backup") and extra.get("list", True):
                listing[name] = extra.get("digest", digest(data))
        if "no_meta" not in [e.get("meta") for _, _, e in items]:
            for name, data in (("_backup/INFO.json", b'{"archive":"t","version":1,"tier":"A","baseCommit":"0"}'),
                               ("_backup/FILES.sha256", "".join(f"{d}  {n}\n" for n, d in listing.items()).encode())):
                zf.writestr(name, data)
    flagged = {name.encode() for name, _, extra in items if extra.get("flag")}
    if flagged:  # zipfile resets the flag bits when writing, so set the "encrypted" bit in the central directory by hand
        data = bytearray(Path(path).read_bytes())
        position = data.find(b"PK\x01\x02")
        while position != -1:
            name_length = int.from_bytes(data[position + 28:position + 30], "little")
            if bytes(data[position + 46:position + 46 + name_length]) in flagged:
                data[position + 8] |= 0x1
            position = data.find(b"PK\x01\x02", position + 4)
        Path(path).write_bytes(bytes(data))
    if sidecar:
        Path(str(path) + ".sha256").write_text(f"{tool.sha256_file(path)}  {Path(path).name}\n", encoding="ascii")
    return Path(path)


class HostileZips(unittest.TestCase):
    def refused(self, items, **kwargs):
        scratch = Scratch(self)
        archive = build_zip(scratch.base / "a.zip", items, **kwargs)
        with self.assertRaises(tool.ToolError):
            tool.inspect_zip(archive)
        with self.assertRaises(tool.ToolError):
            scratch.restore(archive)
        self.assertFalse(scratch.dest.exists() and any(scratch.dest.rglob("*")), "nothing may be written")

    def test_unsafe_names(self):
        for name in ("../escape.txt", "/abs.txt", "C:/drive.txt", "a/../../b.txt", "con.txt", "trail.", "a\\b.txt"):
            with self.subTest(name=name):
                self.refused([(name, b"x", {})])

    def test_case_collisions_and_duplicates(self):
        self.refused([("A.txt", b"1", {}), ("a.txt", b"2", {"list": False})])

    def test_links_and_encrypted_members(self):
        self.refused([("link", b"/etc/passwd", {"attr": 0o120777 << 16})])
        self.refused([("secret.txt", b"x", {"flag": 0x1})])

    def test_members_that_are_not_listed_or_sit_under_the_metadata_folder(self):
        self.refused([("ok.txt", b"x", {}), ("extra.txt", b"y", {"list": False})])
        self.refused([("_backup/other.txt", b"x", {"list": False})])

    def test_missing_metadata(self):
        self.refused([("a.txt", b"x", {"meta": "no_meta"})])

    def test_size_limits(self):
        scratch = Scratch(self)
        archive = build_zip(scratch.base / "a.zip", [("a.txt", b"0123456789", {})])
        with mock.patch.object(tool, "MAX_RESTORE_BYTES", 5), self.assertRaises(tool.ToolError):
            tool.inspect_zip(archive)
        with mock.patch.object(tool, "MAX_MEMBER_BYTES", 5), self.assertRaises(tool.ToolError):
            tool.inspect_zip(archive)

    def test_content_that_differs_from_the_list_is_reported_and_never_restored(self):
        scratch = Scratch(self)
        archive = build_zip(scratch.base / "a.zip", [("a.txt", b"real", {"digest": digest(b"claimed")})])
        self.assertTrue(tool.inspect_zip(archive)["problems"])
        with self.assertRaises(tool.ToolError):
            scratch.restore(archive)
        self.assertFalse((scratch.dest / "a.txt").exists())

    def test_a_damaged_zip_is_detected(self):
        scratch = Scratch(self)
        archive = build_zip(scratch.base / "a.zip", [("a.txt", bytes(range(256)) * 50, {})])
        data = bytearray(archive.read_bytes())
        data[60] ^= 0xFF
        archive.write_bytes(bytes(data))
        try:
            problems = tool.inspect_zip(archive)["problems"]
        except tool.ToolError:
            return
        self.assertTrue(problems)  # at least the checksum file no longer matches

    def test_folder_entries_from_other_tools_are_tolerated(self):
        scratch = Scratch(self)
        archive = build_zip(scratch.base / "a.zip", [("sub/", b"", {"attr": 0o40755 << 16}), ("sub/a.txt", b"x", {})])
        self.assertEqual(tool.inspect_zip(archive)["problems"], [])
        self.assertEqual(scratch.restore(archive), 0)
        self.assertEqual((scratch.dest / "sub" / "a.txt").read_bytes(), b"x")

    def test_zip_restore_keeps_the_existing_file_protection_and_space_check(self):
        scratch = Scratch(self)
        archive = build_zip(scratch.base / "a.zip", [("a.bin", b"a" * 1000, {}), ("b.bin", b"b" * 1000, {})])
        scratch.dest.mkdir()
        (scratch.dest / "b.bin").write_bytes(b"someone else's")
        with self.assertRaises(tool.ToolError):
            scratch.restore(archive)
        self.assertFalse((scratch.dest / "a.bin").exists())
        (scratch.dest / "b.bin").unlink()
        with mock.patch.object(tool, "free_space_at", return_value=0), self.assertRaises(tool.ToolError):
            scratch.restore(archive)
        self.assertEqual(scratch.restore(archive), 0)
        self.assertEqual(list(scratch.dest.rglob("*.restoring")), [])


if __name__ == "__main__":
    unittest.main()
