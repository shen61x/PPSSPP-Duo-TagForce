#!/usr/bin/env python3
"""Exercise the Fedora handoff with synthetic archives, API responses and signer output."""
import hashlib
import getpass
import json
import os
from pathlib import Path
import runpy
import shutil
import stat
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import Mock, patch
from zipfile import ZipFile, ZipInfo

PROJECT = Path(__file__).resolve().parents[1]
SCRIPT = runpy.run_path(str(PROJECT / "tools/sign-github-apk.py"))
GLOBALS = SCRIPT["verify_run"].__globals__
REPO = SCRIPT["REPOSITORY"]
WORKFLOW_SHA = "1" * 40
SOURCE_SHA = "2" * 40
RUN = 1234
ATTEMPT = 2
APK = "TagForce-Duo-0.5.0-222222222222-arm64-unsigned.apk"
FILES = (APK, APK + ".sha256", "source.json", "submodules.txt", "toolchain.txt",
         "tagforce-duo-build.json", "apk-checks.txt")


class FedoraHandoffTests(unittest.TestCase):
    def setUp(self):
        temp = PROJECT / ".local"
        temp.mkdir(exist_ok=True)
        self.work = Path(self.enterContext(tempfile.TemporaryDirectory(dir=temp)))

    def run_fixture(self):
        return {
            "id": RUN, "run_attempt": ATTEMPT, "path": SCRIPT["WORKFLOW"],
            "event": "workflow_dispatch", "head_branch": "main", "head_sha": WORKFLOW_SHA,
            "status": "completed", "conclusion": "success", "display_title": f"Unsigned APK for {SOURCE_SHA}",
            "repository": {"full_name": REPO}, "head_repository": {"full_name": REPO},
        }

    def artifact_fixture(self):
        return {
            "id": 789, "name": f"tagforce-duo-unsigned-{RUN}-{ATTEMPT}", "expired": False, "size_in_bytes": 100,
            "digest": "sha256:" + "3" * 64,
            "workflow_run": {"id": RUN, "head_sha": WORKFLOW_SHA, "head_branch": "main"},
        }

    def test_requires_exact_successful_attempt_and_source(self):
        verify = SCRIPT["verify_run"]
        verify(self.run_fixture(), RUN, ATTEMPT, WORKFLOW_SHA, SOURCE_SHA)
        for key, wrong in (("id", RUN + 1), ("run_attempt", 1), ("path", ".github/workflows/other.yml"),
                           ("head_branch", "private-branch"), ("conclusion", "failure"), ("head_sha", SOURCE_SHA),
                           ("event", "push"), ("display_title", "Unsigned APK for another source"),
                           ("head_repository", {"full_name": "example/fork"})):
            with self.subTest(key=key), self.assertRaisesRegex(ValueError, key):
                verify({**self.run_fixture(), key: wrong}, RUN, ATTEMPT, WORKFLOW_SHA, SOURCE_SHA)

    def test_requires_one_live_artifact_with_digest(self):
        good = self.artifact_fixture()
        for artifacts, expected in (([good], None), ([], "exactly one"), ([good, good], "exactly one"),
                                    ([{**good, "expired": True}], "expired"),
                                    ([{**good, "digest": None}], "digest"),
                                    ([{**good, "workflow_run": {"id": 99}}], "belong"),
                                    ([{**good, "id": "-extra"}], "artifact ID")):
            with self.subTest(expected=expected), patch.dict(GLOBALS, github_json=lambda _: {"artifacts": artifacts}):
                if expected:
                    with self.assertRaisesRegex(ValueError, expected):
                        SCRIPT["artifact_of"](RUN, ATTEMPT, WORKFLOW_SHA)
                else:
                    self.assertEqual(SCRIPT["artifact_of"](RUN, ATTEMPT, WORKFLOW_SHA), good)

    def test_download_checks_size_and_digest(self):
        data = b"example zip bytes"
        command = (sys.executable, "-c", f"import sys; sys.stdout.buffer.write({data!r})")
        artifact = {**self.artifact_fixture(), "size_in_bytes": len(data),
                    "digest": "sha256:" + hashlib.sha256(data).hexdigest()}
        with patch.dict(GLOBALS, gh_command=lambda _: command):
            archive = self.work / "correct.zip"
            SCRIPT["download_artifact"](artifact, archive)
            self.assertEqual(archive.read_bytes(), data)
            for name, changes, error in (
                ("large", {"size_in_bytes": 2}, "exceeds"),
                ("wrong", {"digest": "sha256:" + "0" * 64}, "SHA-256"),
            ):
                with self.subTest(name=name), self.assertRaisesRegex(ValueError, error):
                    SCRIPT["download_artifact"]({**artifact, **changes}, self.work / name)

    def test_archive_contains_only_expected_regular_files(self):
        archive = self.work / "artifact.zip"
        output = self.work / "result"
        output.mkdir()
        with ZipFile(archive, "w") as zipped:
            for name in FILES:
                zipped.writestr(name, b"evidence")
        SCRIPT["unpack_artifact"](archive, output, APK)
        self.assertEqual({entry.name for entry in output.iterdir()}, set(FILES))
        with ZipFile(archive, "a") as zipped:
            zipped.writestr("../escaped", b"surprise")
        with self.assertRaisesRegex(ValueError, "exactly the expected"):
            SCRIPT["unpack_artifact"](archive, output, APK)
        self.assertFalse((self.work / "escaped").exists())

    def test_archive_rejects_symlink_before_extracting_it(self):
        archive = self.work / "artifact.zip"
        link = ZipInfo(APK)
        link.create_system = 3
        link.external_attr = (stat.S_IFLNK | 0o777) << 16
        with ZipFile(archive, "w") as zipped:
            zipped.writestr(link, b"../elsewhere.apk")
            for name in FILES[1:]:
                zipped.writestr(name, b"evidence")
        with self.assertRaisesRegex(ValueError, "entry type"):
            SCRIPT["unpack_artifact"](archive, self.work, APK)

    def test_reports_require_reviewed_pins_and_submodules(self):
        workflow = (PROJECT / "publish/github/workflows/tagforce-apk.yml"
                    if (PROJECT / "publish").is_dir() else PROJECT.parent / ".github/workflows/tagforce-apk.yml")
        # In the isolated public host test layout, the repository is the emulator symlink.
        if not workflow.is_file():
            workflow = PROJECT / "emulator/.github/workflows/tagforce-apk.yml"
        checkout = self.work / "repo"
        with patch.dict(GLOBALS, git=lambda *_: workflow.read_text()):
            pins, modules = SCRIPT["workflow_pins"](checkout, WORKFLOW_SHA)
        self.assertEqual(len(modules), 18)
        sha = "4" * 40
        links = "".join(f"160000 commit {sha}\t{path}\n" for path in sorted(modules))
        statuses = "".join(f" {sha} {path}\n" for path in sorted(modules))
        (self.work / "toolchain.txt").write_text(
            "Android SDK platform 37.0, revision 2\nAndroid Build Tools 37.0.0\n"
            "android/.cxx/optimized/somehash/arm64-v8a/CMakeCache.txt: NDK 29.0.14206865, CMake 3.31.6\n"
            "cmake version 3.31.6\nAndroid clang version 21\n"
        )
        metadata = self.work / "tagforce-duo-build.json"
        toolchain = {"jdk": "Temurin 17.0.21.1+2", "sdk": "37.0", "ndk": "29.0.14206865",
                     "cmake": "3.31.6", "gradle": "9.7.1", "agp": "9.4.1"}
        metadata.write_text(json.dumps({"toolchain": toolchain}))
        report = self.work / "submodules.txt"
        report.write_text(statuses)
        verify = SCRIPT["verify_build_reports"]
        source = {"source_commit": SOURCE_SHA}
        with patch.dict(GLOBALS, git=lambda *_: links):
            verify(self.work, source, pins, modules, checkout)
            report.write_text(statuses.replace(sha, "5" * 40, 1))
            with self.assertRaisesRegex(ValueError, "commit differs"):
                verify(self.work, source, pins, modules, checkout)
            report.write_text(statuses)
            metadata.write_text(json.dumps({"toolchain": {**toolchain, "agp": "9.0.0"}}))
            with self.assertRaisesRegex(ValueError, "toolchain differs"):
                verify(self.work, source, pins, modules, checkout)

    def test_signing_payload_check_and_wrong_key_rejection(self):
        original = self.work / "unsigned.apk"
        signed = self.work / "signed.apk"
        for apk, entries in ((original, {"classes.dex": b"one"}),
                             (signed, {"classes.dex": b"one", "META-INF/RELEASE.RSA": b"test"})):
            with ZipFile(apk, "w") as zipped:
                for name, data in entries.items():
                    zipped.writestr(name, data)
        SCRIPT["verify_application_payload"](original, signed)
        with ZipFile(signed, "w") as zipped:
            zipped.writestr("classes.dex", b"two")
        with self.assertRaisesRegex(ValueError, "changed APK contents"):
            SCRIPT["verify_application_payload"](original, signed)
        inspect = Mock(return_value=b"wrong certificate")
        with patch.dict(GLOBALS, read_passphrase=lambda: bytearray(b"fixture"), run_key_command=inspect), \
                patch("subprocess.run"):
            with self.assertRaisesRegex(ValueError, "local key"):
                SCRIPT["sign_apk"](original, signed, self.work, self.work / "key.p12", "tagforce-duo", self.work, {})
        inspect.assert_called_once()
        self.assertIn("-exportcert", inspect.call_args.args[0])

    def test_signing_accepts_numbered_and_scheme_specific_certificates(self):
        digest = SCRIPT["CERTIFICATE"]
        check = SCRIPT["verify_signing_certificate"]
        check(f"Verifies\nNumber of signers: 1\nSigner #1 certificate SHA-256 digest: {digest}\n")
        check(f"Verifies\r\nNumber of signers: 1\r\nV3.0 Signer: certificate SHA-256 digest: {digest}\r\n")
        check(f"Number of signers: 1\nV2 Signer: certificate SHA-256 digest: {digest.upper()}\n"
              f"V3.0 Signer: certificate SHA-256 digest: {digest}\n"
              f"Source Stamp Signer certificate SHA-256 digest: {'0' * 64}\n")

    def test_signing_rejects_foreign_missing_and_additional_certificates(self):
        digest = SCRIPT["CERTIFICATE"]
        row = f"V3.0 Signer: certificate SHA-256 digest: {digest}\n"
        count = "Number of signers: 1\n"
        for description, report in (
            ("missing count", row), ("extra signer", "Number of signers: 2\n" + row),
            ("duplicate count", count + count + row), ("missing certificate", count),
            ("wrong certificate", count + row.replace(digest, "1" * 64)),
            ("wrong certificate on older scheme", count + row + f"V2 Signer: certificate SHA-256 digest: {'1' * 64}\n"),
            ("same certificate, repeated label", count + row + row),
            ("same certificate from additional numbered signer", count + row.replace("V3.0 Signer:", "Signer #2")),
            ("unsupported signer format", count + row.replace("V3.0 Signer:", "Unknown Signer")),
            ("malformed digest", count + row.replace(digest, digest[:-1])),
            ("stamp only", count + f"Source Stamp Signer certificate SHA-256 digest: {digest}\n"),
        ):
            with self.subTest(description=description), self.assertRaises(ValueError):
                SCRIPT["verify_signing_certificate"](report)

    def test_no_terminal_fails_without_exposing_a_value(self):
        with patch.object(getpass, "getpass", side_effect=getpass.GetPassWarning), \
                self.assertRaisesRegex(ValueError, "interactive terminal"):
            SCRIPT["read_passphrase"]()

    def test_key_command_failure_keeps_diagnostics_private(self):
        sentinel = b"fixture that must stay private"
        result = subprocess.CompletedProcess((), 1, sentinel, sentinel)
        with patch("subprocess.run", return_value=result) as process, self.assertRaisesRegex(ValueError, "^key failed$"):
            SCRIPT["run_key_command"](("fixture-tool",), sentinel, {}, "key failed")
        self.assertTrue(process.call_args.kwargs["capture_output"])
        self.assertNotIn(sentinel, process.call_args.args[0])

    def test_java_17_overrides_java_25_and_rejects_an_explicit_wrong_jdk(self):
        jdk25 = self.work / "jdk-25"
        jdk17 = self.work / ".local/jdk-17.0.21"
        for directory in (jdk25, jdk17):
            (directory / "bin").mkdir(parents=True)
            for name in ("java", "keytool"):
                executable = directory / "bin" / name
                executable.touch()
                executable.chmod(0o700)

        def fake_java(command, **kwargs):
            self.assertNotIn("JDK_JAVA_OPTIONS", kwargs["env"])
            version = b"17" if command[0] == jdk17 / "bin/java" else b"25"
            return subprocess.CompletedProcess(command, 0, b"", b"    java.specification.version = " + version + b"\n")

        with patch.dict(os.environ, {"JAVA_HOME": str(jdk25), "JDK_JAVA_OPTIONS": "-Xmx1m"}), \
                patch("subprocess.run", side_effect=fake_java):
            jdk, env = SCRIPT["java_environment"](self.work, None)
            self.assertEqual(jdk, jdk17)
            self.assertEqual(env["JAVA_HOME"], str(jdk17))
            self.assertEqual(env["PATH"].split(os.pathsep)[0], str(jdk17 / "bin"))
            with self.assertRaisesRegex(ValueError, "Java 17"):
                SCRIPT["java_environment"](self.work, jdk25)

    def test_signing_checks_verified_certificate_and_writes_new_checksum(self):
        unsigned = self.work / "unsigned.apk"
        signed = self.work / "signed.apk"
        with ZipFile(unsigned, "w") as zipped:
            zipped.writestr("classes.dex", b"unchanged payload")
        certificate = b"synthetic certificate"
        digest = hashlib.sha256(certificate).hexdigest()
        calls = []
        one_line = "non-ASCII fixture ä\n".encode()
        secret = bytearray(one_line[:-1])
        prompt = Mock(return_value=secret)
        key_inputs = []
        java_environment = {"JAVA_HOME": str(self.work)}

        def fake_android_tool(command, **kwargs):
            self.assertEqual(kwargs["env"], java_environment)
            if "-exportcert" in command:
                self.assertEqual(command[-2:], ("-storepass:file", "/dev/stdin"))
                key_inputs.append(bytes(kwargs["input"]))
                return subprocess.CompletedProcess(command, 0, certificate, b"")
            if "sign" in command:
                self.assertIn("--ks-pass", command)
                self.assertEqual(command[command.index("--key-pass") + 1], "stdin")
                self.assertEqual(command[command.index("--ks-pass") + 1], "stdin")
                self.assertNotIn(one_line.decode().rstrip(), command)
                key_inputs.append(bytes(kwargs["input"]))
                shutil.copyfile(command[-1], signed)
                with ZipFile(signed, "a") as zipped:
                    zipped.writestr("META-INF/RELEASE.RSA", b"synthetic signature")
                return subprocess.CompletedProcess(command, 0, b"", b"")
            calls.append(tuple(command[1:3]))
            if command[1:3] == ("-P", "16"):
                shutil.copyfile(command[-2], command[-1])

        signature = f"Number of signers: 1\nV3.0 Signer: certificate SHA-256 digest: {digest}\n"
        with patch.dict(GLOBALS, CERTIFICATE=digest, read_passphrase=prompt), \
                patch("subprocess.check_output", return_value=signature) as verify, \
                patch("subprocess.run", side_effect=fake_android_tool):
            SCRIPT["sign_apk"](unsigned, signed, self.work, self.work / "key.p12", "tagforce-duo", self.work,
                               java_environment)
        self.assertEqual(verify.call_args.args[0][:4], (self.work / "bin/java", "-Dfile.encoding=UTF-8", "-jar",
                                                      self.work / "lib/apksigner.jar"))
        prompt.assert_called_once()
        self.assertEqual(key_inputs, [one_line, one_line * 2])
        self.assertEqual(secret, bytes(len(secret)))
        self.assertEqual(calls, [("-P", "16"), ("-c", "-P")])
        self.assertEqual(signed.with_suffix(".apk.sha256").read_text(),
                         f"{hashlib.sha256(signed.read_bytes()).hexdigest()}  signed.apk\n")
        self.assertEqual((self.work / "signature.txt").read_text(), signature)


if __name__ == "__main__":
    unittest.main()
