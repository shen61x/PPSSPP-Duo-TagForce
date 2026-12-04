#!/usr/bin/env python3
"""Exercise the unsigned build checks with synthetic Git repositories and APKs."""
import contextlib
import hashlib
import io
import json
import os
from pathlib import Path
import runpy
import struct
import subprocess
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT / "publish/tagforce/tools" if (ROOT / "publish").is_dir() else ROOT / "tools"
HELPER = runpy.run_path(str(TOOLS / "github-apk.py"))
GLOBALS = HELPER["release_source"].__globals__


class Fixture(unittest.TestCase):
    def setUp(self):
        temp = ROOT / ".local"
        temp.mkdir(exist_ok=True)
        self.work = Path(self.enterContext(tempfile.TemporaryDirectory(dir=temp)))
        self.enterContext(patch.dict(os.environ, TMPDIR=str(self.work)))


class SourceTests(Fixture):
    def setUp(self):
        super().setUp()
        self.git("init", "--quiet", "-b", "main")
        self.git("config", "core.filemode", "false")
        self.git("config", "user.name", "TagForce Test")
        self.git("config", "user.email", "tagforce@example.invalid")
        (self.work / ".gitignore").write_text("build/\n")
        workflow = self.work / ".github/workflows"
        workflow.mkdir(parents=True)
        (workflow / "upstream.yml").write_text("# upstream\n")
        self.git("add", ".")
        self.git("commit", "--quiet", "-m", "Upstream")
        self.upstream = self.git("rev-parse", "HEAD")
        (self.work / "android").mkdir()
        (self.work / "android/build.gradle.kts").write_text(
            'val duoVersionName = "0.5.0"\nval duoVersionCode = 15\nval duoUpstreamVersion = "Duo 0.13.0"\n'
        )
        self.git("add", "android")
        self.tree = self.git("write-tree")
        (workflow / "tagforce.yml").write_text("# publication\n")
        (self.work / "tagforce").mkdir()
        (self.work / "tagforce/README.md").write_text("Project files\n")
        with (self.work / ".gitignore").open("a") as ignore:
            ignore.write("# >>> TagForce-Duo\n.local/\n# <<< TagForce-Duo\n")
        self.git("add", ".")
        self.patches = self.work / "patches"
        self.patches.mkdir()
        patch_data = (b"integration\n", b"APK\n")
        self.combined = hashlib.sha256(b"".join(patch_data)).hexdigest()
        lines = ["TagForce-Duo 0.5.0", "", "Generated from the released patches of TagForce-Duo 0.5.0 on duo-v0.13.0:"]
        for name, data in zip(HELPER["PATCHES"], patch_data):
            (self.patches / name).write_bytes(data)
            lines.append(f"  {hashlib.sha256(data).hexdigest()}  {name}")
        lines.extend((f"  combined {self.combined}",
                      f"Source tree (without tagforce/ and the publication files): {self.tree}"))
        self.message = "\n".join(lines)
        self.commit = self.git("commit-tree", self.git("write-tree"), "-p", self.upstream, "-m", self.message)
        self.main = self.git("commit-tree", self.git("write-tree"), "-p", self.commit, "-m", "Project files")
        self.enterContext(patch.dict(GLOBALS, UPSTREAM=self.upstream))

    def git(self, *args):
        return subprocess.check_output(("git", "-C", self.work, *args), text=True).strip()

    def source(self, commit=None, main=None, patches=None):
        return HELPER["release_source"](self.work, commit or self.commit, main or self.main, patches)

    def test_selects_release_and_verifies_local_patches(self):
        result = self.source(patches=self.patches)
        self.assertEqual(result["source_commit"], self.commit)
        self.assertEqual(result["workflow_commit"], self.main)
        self.assertEqual(result["upstream_commit"], self.upstream)
        self.assertEqual(result["source_tree"], self.tree)
        self.assertEqual(result["patch_sha256"], self.combined)
        self.assertEqual(result["version_code"], 15)
        self.assertEqual(result["version_name"], f"0.5.0 (Duo 0.13.0 / {self.combined[:12]})")

    def test_rejects_non_commit_inputs(self):
        for value in (self.commit[:12], "main", f"{self.commit}^", "--help"):
            with self.subTest(value=value), self.assertRaisesRegex(ValueError, "full lowercase"):
                self.source(commit=value)

    def test_rejects_commit_only_in_merged_side_branch(self):
        merged = self.git("commit-tree", self.git("write-tree"), "-p", self.upstream,
                          "-p", self.commit, "-m", "Merged")
        with self.assertRaisesRegex(ValueError, "first-parent"):
            self.source(main=merged)

    def test_rejects_publication_commit(self):
        with self.assertRaisesRegex(ValueError, "release source commit"):
            self.source(commit=self.main)

    def test_rejects_wrong_tree_and_changes_to_upstream_workflow(self):
        (self.work / ".github/workflows/upstream.yml").write_text("# different\n")
        self.git("add", ".github")
        changed = self.git("commit-tree", self.git("write-tree"), "-p", self.upstream, "-m", self.message)
        with self.assertRaisesRegex(ValueError, "tree mismatch"):
            self.source(commit=changed, main=changed)

    def test_rejects_invalid_footer_and_version(self):
        for message, expected in ((self.message.replace(self.combined, "wrong"), "patch metadata"),
                                  (self.message.replace("0.5.0", "0.5.1"), "version.*disagree")):
            with self.subTest(expected=expected), self.assertRaisesRegex(ValueError, expected):
                commit = self.git("commit-tree", self.git("write-tree"), "-p", self.upstream, "-m", message)
                self.source(commit=commit, main=commit)

    def test_rejects_wrong_patch_content(self):
        (self.patches / HELPER["PATCHES"][1]).write_bytes(b"edited")
        with self.assertRaisesRegex(ValueError, "Local patch bytes"):
            self.source(patches=self.patches)


class ApkTests(Fixture):
    def setUp(self):
        super().setUp()
        self.metadata = self.work / "tagforce-duo-build.json"
        self.source = self.work / "source.json"
        common = dict.fromkeys(HELPER["SOURCE_KEYS"], "source evidence")
        self.metadata.write_text(json.dumps({**common, "toolchain": {}}))
        version_name = "0.5.0 (Duo 0.13.0 / abcdef123456)"
        self.source.write_text(json.dumps({**common, "version": "0.5.0", "version_code": 15,
                                           "version_name": version_name}))
        self.apk = self.work / "unsigned.apk"
        self.badging = f"package: name='org.tagforceduo.android' versionCode='15' versionName='{version_name}'\nsdkVersion:'26'"
        self.permissions = "\n".join(
            f"uses-permission: name='{name}'" for name in (
                "android.permission.INTERNET", "android.permission.REQUEST_INSTALL_PACKAGES",
                "org.tagforceduo.android.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
            )
        )

    def make_apk(self, **entries):
        contents = {
            "assets/tagforce-duo-build.json": self.metadata.read_bytes(),
            "lib/arm64-v8a/libppsspp_jni.so": b"jni",
            "lib/arm64-v8a/libc++_shared.so": b"c++",
            "classes.dex": b"dex",
        }
        with ZipFile(self.apk, "w") as archive:
            for name, contents in {**contents, **entries}.items():
                archive.writestr(name, contents)

    def verify(self):
        with patch.dict(GLOBALS, run=lambda *cmd: {"badging": self.badging, "permissions": self.permissions}[cmd[2]]):
            with contextlib.redirect_stdout(io.StringIO()):
                HELPER["verify_apk"](self.apk, self.source, self.metadata, self.work / "aapt2")

    def test_accepts_unsigned_release_apk(self):
        self.make_apk()
        self.verify()

    def test_rejects_signature_entries_and_signing_block(self):
        self.make_apk(**{"META-INF/RELEASE.RSA": b"v1 signature"})
        with self.assertRaisesRegex(ValueError, "JAR signing"):
            self.verify()
        self.make_apk()
        data = bytearray(self.apk.read_bytes())
        eocd = data.rindex(b"PK\x05\x06")
        central_offset = struct.unpack_from("<I", data, eocd + 16)[0]
        block = b"APK Sig Block 42"
        struct.pack_into("<I", data, eocd + 16, central_offset + len(block))
        self.apk.write_bytes(data[:central_offset] + block + data[central_offset:])
        with self.assertRaisesRegex(ValueError, "signing block"):
            self.verify()

    def test_rejects_wrong_metadata_abi_and_private_payload(self):
        for name, data, message in (
            ("assets/tagforce-duo-build.json", b"wrong", "Embedded build metadata"),
            ("lib/x86_64/libppsspp_jni.so", b"x86", "arm64-v8a"),
            ("assets/rom.iso", b"game", "Private or game data"),
            ("classes2.dex", b"TagForce-Duo-Updatertest-Feed", "updater test feed"),
        ):
            with self.subTest(name=name), self.assertRaisesRegex(ValueError, message):
                self.make_apk(**{name: data})
                self.verify()

    def test_rejects_wrong_version_and_permissions(self):
        self.make_apk()
        correct = self.badging
        self.badging = correct.replace("versionCode='15'", "versionCode='14'")
        with self.assertRaisesRegex(ValueError, "package or version"):
            self.verify()
        self.badging = correct
        self.permissions += "\nuses-permission: name='android.permission.CAMERA'"
        with self.assertRaisesRegex(ValueError, "Unexpected APK permissions"):
            self.verify()


class NativeTests(Fixture):
    def test_requires_matching_cmake_and_ndk_evidence(self):
        sdk = self.work / "sdk"
        ndk = sdk / "ndk/29/toolchains/llvm/prebuilt/linux-x86_64/bin"
        cmake = sdk / "cmake/3.31.6/bin/cmake"
        cache = self.work / "android/.cxx/optimized/hash/arm64-v8a/CMakeCache.txt"
        cache.parent.mkdir(parents=True)
        check = HELPER["native_evidence"]
        with self.assertRaisesRegex(ValueError, "cache.*missing"):
            check(self.work, sdk, "29", "3.31.6")
        cache.write_text(f"CMAKE_C_COMPILER:FILEPATH={ndk}/clang\nCMAKE_CXX_COMPILER:FILEPATH={ndk}/clang++\n"
                         f"CMAKE_COMMAND:INTERNAL={cmake}\n")
        with patch.dict(GLOBALS, run=lambda tool, flag: "cmake version 3.31.6" if tool == cmake else "Android clang"):
            with contextlib.redirect_stdout(io.StringIO()) as output:
                check(self.work, sdk, "29", "3.31.6")
            self.assertIn("Android clang", output.getvalue())
        cache.write_text(cache.read_text().replace(f"{ndk}/clang", "/opt/other/clang", 1))
        with self.assertRaisesRegex(ValueError, "pinned CMAKE_C_COMPILER"):
            check(self.work, sdk, "29", "3.31.6")

        # Android's CMake toolchain records its normal compiler variables in generated files.
        cache.write_text(f"CMAKE_COMMAND:INTERNAL={cmake}\n")
        compilers = cache.parent / "CMakeFiles/3.31.6"
        compilers.mkdir(parents=True)
        c_compiler = compilers / "CMakeCCompiler.cmake"
        c_compiler.write_text(f'set(CMAKE_C_COMPILER "{ndk}/clang")\n')
        (compilers / "CMakeCXXCompiler.cmake").write_text(f'set(CMAKE_CXX_COMPILER "{ndk}/clang++")\n')
        with patch.dict(GLOBALS, run=lambda tool, flag: "cmake version 3.31.6" if tool == cmake else "Android clang"):
            with contextlib.redirect_stdout(io.StringIO()):
                check(self.work, sdk, "29", "3.31.6")
        c_compiler.write_text('set(CMAKE_C_COMPILER "/opt/other/clang")\n')
        with self.assertRaisesRegex(ValueError, "CMakeCCompiler.cmake does not use pinned"):
            check(self.work, sdk, "29", "3.31.6")


if __name__ == "__main__":
    unittest.main()
