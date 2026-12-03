#!/usr/bin/env python3
"""Exercise Fedora build safeguards without downloading submodules or requiring an SDK."""

from pathlib import Path
import re
import subprocess
import sys
import tempfile
import unittest
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parents[1]
SCRIPT = (ROOT / "tools/build-fedora.sh").read_text()
WORK = ROOT / ".local" / "fedora-test"
IDENTITY = ("-c", "user.name=TagForce test", "-c", "user.email=tagforce@example.invalid")


def git(path, *command, check=True):
    return subprocess.run(("git", "-C", path, *IDENTITY, *command),
                          capture_output=True, text=True, check=check)


class FedoraBuildTest(unittest.TestCase):
    def setUp(self):
        WORK.mkdir(parents=True, exist_ok=True)
        self.temp = tempfile.TemporaryDirectory(dir=WORK)
        self.addCleanup(self.temp.cleanup)
        self.path = Path(self.temp.name)

    def prepare_submodule(self):
        upstream = self.path / "submodule"
        source = self.path / "source"
        upstream.mkdir()
        source.mkdir()
        for repo in (upstream, source):
            git(repo, "init", "-q")
        for name in ("literal [a].txt", "staged deletion", "changed"):
            (upstream / name).write_text(name + "\n")
        git(upstream, "add", ".")
        git(upstream, "commit", "-qm", "Fixture contents")
        git(source, "-c", "protocol.file.allow=always", "submodule", "add", "-q",
            str(upstream), "ext/dependency")
        git(source, "commit", "-qm", "Pin dependency")
        body = SCRIPT.split("submodule foreach --recursive --quiet '\n", 1)[1].split("\n    '; then", 1)[0]
        return source, source / "ext/dependency", body

    def test_missing_paths_are_restored_and_second_run_is_clean(self):
        source, dependency, body = self.prepare_submodule()
        name = "literal [a].txt"
        (dependency / name).unlink()
        git(dependency, "rm", "-q", "--", "staged deletion")
        for _ in range(2):
            git(source, "submodule", "foreach", "--quiet", "--recursive", body)
            self.assertEqual(git(dependency, "status", "--porcelain").stdout, "")
            self.assertEqual((dependency / name).read_text(), name + "\n")
            self.assertEqual((dependency / "staged deletion").read_text(), "staged deletion\n")

    def test_existing_edits_are_preserved(self):
        source, dependency, body = self.prepare_submodule()
        (dependency / "changed").write_text("local edit\n")
        (dependency / "literal [a].txt").unlink()
        result = git(source, "submodule", "foreach", "--quiet", "--recursive", body, check=False)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("vorhandene Dateien bleiben erhalten", result.stderr)
        self.assertEqual((dependency / "changed").read_text(), "local edit\n")
        self.assertFalse((dependency / "literal [a].txt").exists())

    def test_staged_deletion_with_recreated_path_is_rejected(self):
        source, dependency, body = self.prepare_submodule()
        name = "staged deletion"
        git(dependency, "rm", "-q", "--", name)
        (dependency / name).write_text("keep this\n")
        result = git(source, "submodule", "foreach", "--quiet", "--recursive", body, check=False)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("würde eine vorhandene Datei berühren", result.stderr)
        self.assertEqual((dependency / name).read_text(), "keep this\n")

    def test_previous_checkout_and_submodules_are_reused_offline(self):
        block = SCRIPT.split("# BEGIN reuse\n", 1)[1].split("# END reuse", 1)[0]
        dependency = self.path / "dependency"
        superproject = self.path / "super"
        state = self.path / "state"
        for repo in (dependency, superproject):
            repo.mkdir()
            git(repo, "init", "-q")
        (dependency / "big.bin").write_text("ffmpeg stand-in\n")
        git(dependency, "add", ".")
        git(dependency, "commit", "-qm", "Dependency")
        git(superproject, "-c", "protocol.file.allow=always", "submodule", "add", "-q", str(dependency), "ffmpeg")
        git(superproject, "commit", "-qm", "Base")
        base = git(superproject, "rev-parse", "HEAD").stdout.strip()
        state.mkdir()
        old = state / "source-old"
        subprocess.run(("git", "clone", "-q", str(superproject), str(old)), check=True)
        git(old, "-c", "protocol.file.allow=always", "submodule", "update", "-q", "--init")
        newer = state / "source-newer-without-modules"
        subprocess.run(("git", "clone", "-q", "--no-recurse-submodules", str(superproject), str(newer)), check=True)
        new = state / "source-new"

        def shell(command):
            return subprocess.run(("bash", "-c", block + command), capture_output=True, text=True,
                                  env={"PATH": "/usr/bin:/bin", "state": str(state), "base": base, "HOME": str(self.path)})

        chosen = shell(f'previous_source "{new}"')
        self.assertEqual(chosen.stdout, str(old), "Checkout mit Submodulen hat Vorrang vor einem neueren ohne")
        dependency.rename(self.path / "gone")  # no network: the upstream is gone
        new.mkdir()
        git(new, "init", "-q")
        git(new, "fetch", "-q", "--depth", "1", "--no-tags", str(old), base)
        git(new, "checkout", "-q", "--detach", "FETCH_HEAD")
        result = shell(f'reuse_submodules "{old}" "{new}"')
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("übernommen", result.stdout)
        update = git(new, "-c", "protocol.file.allow=always", "submodule", "update", "-q", "--init", check=False)
        self.assertEqual(update.returncode, 0, update.stderr)
        self.assertEqual((new / "ffmpeg/big.bin").read_text(), "ffmpeg stand-in\n")
        self.assertTrue((old / "ffmpeg/big.bin").exists(), "Der alte Checkout bleibt unverändert")
        again = shell(f'reuse_submodules "{old}" "{new}"')
        self.assertNotIn("übernommen", again.stdout, "Vorhandene Submodule werden nicht überschrieben")

    def test_release_patches_jdk_and_downloads(self):
        block = SCRIPT.split("# BEGIN release\n", 1)[1].split("# END release", 1)[0]
        shared = self.path / "shared/patches"
        local = self.path / "local/patches"
        shared.mkdir(parents=True)
        for name in ("ppsspp-duo-tagforce3.patch", "ppsspp-duo-test-apk.patch"):
            (shared / name).write_text(name + " released\n")
        sums = subprocess.run(("sha256sum", "ppsspp-duo-tagforce3.patch", "ppsspp-duo-test-apk.patch"), cwd=shared,
                              capture_output=True, text=True, check=True).stdout
        (shared / "SHA256SUMS.txt").write_text(sums)

        def shell(command, **env):
            return subprocess.run(("bash", "-c", "jdk=17.0.21.1+2\n" + block + command), capture_output=True, text=True,
                                  env={"PATH": "/usr/bin:/bin", "HOME": str(self.path), **env})

        result = shell(f'import_patches "{shared.parent}" "{local}"')
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual((local / "ppsspp-duo-test-apk.patch").read_text(), "ppsspp-duo-test-apk.patch released\n")
        self.assertEqual(shell(f'check_patch_sums "{local}"').returncode, 0)
        (shared / "ppsspp-duo-tagforce3.patch").write_text("changed in the other copy\n")
        before = (local / "ppsspp-duo-tagforce3.patch").read_text()
        rejected = shell(f'import_patches "{shared}" "{local}"')
        self.assertNotEqual(rejected.returncode, 0, "Abweichende Prüfsumme wird abgelehnt")
        self.assertEqual((local / "ppsspp-duo-tagforce3.patch").read_text(), before, "Lokale Patches bleiben unverändert")
        (local / "SHA256SUMS.txt").write_text(sums.splitlines()[0] + "\n")
        self.assertNotEqual(shell(f'check_patch_sums "{local}"').returncode, 0, "Beide Patches müssen genannt sein")

        jdk = self.path / "jdks/temurin"
        (jdk / "bin").mkdir(parents=True)
        for tool in ("java", "javac"):
            (jdk / "bin" / tool).write_text('#!/bin/sh\necho \'OpenJDK Runtime Environment Temurin-17.0.21.1+2 (build 17.0.21.1+2)\' >&2\n')
            (jdk / "bin" / tool).chmod(0o755)
        other = self.path / "jdks/other"
        (other / "bin").mkdir(parents=True)
        for tool in ("java", "javac"):
            (other / "bin" / tool).write_text("#!/bin/sh\necho 'OpenJDK 21' >&2\n")
            (other / "bin" / tool).chmod(0o755)
        self.assertEqual(shell("find_jdk", JAVA_HOME=str(jdk)).stdout, str(jdk))
        self.assertNotEqual(shell("find_jdk", JAVA_HOME=str(other)).stdout, str(other), "Nur das gepinnte Temurin")
        sdk = self.path / "Android/Sdk"
        (sdk / "platforms").mkdir(parents=True)
        (sdk / "build-tools").mkdir()
        self.assertEqual(shell("find_sdk").stdout, str(sdk))

        apk = self.path / "TagForce-Duo-x-arm64.apk"
        apk.write_bytes(b"PK apk")
        downloads = self.path / "Downloads"
        copied = shell(f'copy_release "{apk}" 0.3.1 "{downloads}"')
        self.assertEqual(copied.returncode, 0, copied.stderr)
        self.assertEqual((downloads / "TagForce-Duo-0.3.1-arm64.apk").read_bytes(), b"PK apk")
        self.assertEqual(shell(f'copy_release "{apk}" 0.3.1 ""').returncode, 0, "Leeres Ziel: keine Kopie")
        self.assertEqual(sorted(p.name for p in downloads.iterdir()), ["TagForce-Duo-0.3.1-arm64.apk"])

    def test_certificate_digest_formats(self):
        block = SCRIPT.split("# BEGIN release\n", 1)[1].split("# END release", 1)[0]
        ours = "e830639c52687806231566842bfff436f37f09580b0a7b651ee3570982e03ae3"
        other = "0" * 64

        def digest(output):
            return subprocess.run(("bash", "-c", block + "certificate_digest"), input=output, capture_output=True,
                                  text=True, env={"PATH": "/usr/bin:/bin"})

        older = f"Signer #1 certificate DN: CN=TagForce-Duo\nSigner #1 certificate SHA-256 digest: {ours}\nSigner #1 certificate SHA-1 digest: abc\n"
        newer = (f"Verifies\nVerified using v2 scheme (APK Signature Scheme v2): true\nV2 Signer: certificate DN: CN=TagForce-Duo\n"
                 f"V2 Signer: certificate SHA-256 digest: {ours}\nV3.0 Signer: certificate SHA-256 digest: {ours}\n"
                 f"V3.0 Signer: certificate SHA-1 digest: abc\n")
        for name, output in (("Signer #1", older), ("V3.0 Signer", newer), ("gemischt", older + newer)):
            result = digest(output)
            self.assertEqual((result.returncode, result.stdout), (0, ours + "\n"), name)
        self.assertNotEqual(digest("Verifies\n").returncode, 0, "Ohne Zertifikat kein Ergebnis")
        self.assertNotEqual(digest(newer + f"V3.1 Signer: certificate SHA-256 digest: {other}\n").returncode, 0,
                            "Zwei verschiedene Zertifikate werden abgelehnt")
        self.assertNotEqual(digest(f"V3.0 Signer: certificate SHA-256 digest: {ours[:60]}\n").returncode, 0,
                            "Unvollständiger Wert wird abgelehnt")

    def test_auto_finds_project_keystore(self):
        project = self.path / "project"
        (project / "tools").mkdir(parents=True)
        (project / "tools/build-fedora.sh").write_text(SCRIPT)
        (project / ".local/signing").mkdir(parents=True)
        key = project / ".local/signing/tagforce-duo.p12"
        key.write_bytes(b"key")
        sdk = self.path / "Android/Sdk"
        (sdk / "platforms").mkdir(parents=True)
        (sdk / "build-tools").mkdir()
        jdk = self.path / "jdk"
        (jdk / "bin").mkdir(parents=True)
        for tool in ("java", "javac"):
            (jdk / "bin" / tool).write_text('#!/bin/sh\necho \'OpenJDK Runtime Environment Temurin-17.0.21.1+2 (build 17.0.21.1+2)\' >&2\n')
            (jdk / "bin" / tool).chmod(0o755)
        env = {"PATH": "/usr/bin:/bin", "HOME": str(self.path), "JAVA_HOME": str(jdk)}
        result = subprocess.run(("bash", str(project / "tools/build-fedora.sh"), "--auto"), capture_output=True, text=True, env=env)
        self.assertIn(f"Schlüssel {key}", result.stdout, result.stderr)
        explicit = self.path / "other.p12"
        explicit.write_bytes(b"other")
        result = subprocess.run(("bash", str(project / "tools/build-fedora.sh"), "--auto", str(explicit)), capture_output=True,
                                text=True, env=env)
        self.assertIn(f"Schlüssel {explicit}", result.stdout, "Ein angegebener Schlüssel hat Vorrang")
        key.unlink()
        result = subprocess.run(("bash", str(project / "tools/build-fedora.sh"), "--auto"), capture_output=True, text=True, env=env)
        self.assertEqual(result.returncode, 2)
        self.assertIn("tagforce-duo.p12", result.stderr)

    def test_updater_test_arguments(self):
        block = SCRIPT.split("# BEGIN release\n", 1)[1].split("# END release", 1)[0]
        for version, code, ok in (("0.5.1", "16", True), ("0.5.0", "15", True), ("0.5", "16", False), ("0.5.1-test", "16", False),
                                  ("0.5.1", "0", False), ("0.5.1", "x", False), ("", "", False), ("0.5.1", "-1", False)):
            result = subprocess.run(("bash", "-c", block + '\nupdater_test_valid "$1" "$2"', "test", version, code),
                                    capture_output=True, text=True)
            self.assertEqual(result.returncode == 0, ok, (version, code, result.stderr))
        project = self.path / "project"
        (project / "tools").mkdir(parents=True)
        (project / "tools/build-fedora.sh").write_text(SCRIPT)
        env = {"PATH": "/usr/bin:/bin", "HOME": str(self.path)}
        for args, message in ((("--updater-test", "0.5", "16", "--auto"), "Version wie 0.5.1"),
                              (("--updater-test", "0.5.1", "16", "--prepare"), "Aufruf")):
            result = subprocess.run(("bash", str(project / "tools/build-fedora.sh"), *args), capture_output=True, text=True, env=env)
            self.assertEqual(result.returncode, 2, result.stdout)
            self.assertIn(message, result.stderr)

    def cleanup_project(self):
        """An artificial project and build folder: current and older sources, APKs, reports, caches."""
        project = self.path / "project"
        (project / "tools").mkdir(parents=True)
        (project / "tools/build-fedora.sh").write_text(SCRIPT)
        patches = project / "patches"
        patches.mkdir()
        for name in ("ppsspp-duo-tagforce3.patch", "ppsspp-duo-test-apk.patch"):
            (patches / name).write_text(name + " 0.3.2\n")
        sums = subprocess.run(("sha256sum", "ppsspp-duo-tagforce3.patch", "ppsspp-duo-test-apk.patch"), cwd=patches,
                              capture_output=True, text=True, check=True).stdout
        (patches / "SHA256SUMS.txt").write_text(sums)
        current = subprocess.run("cat ppsspp-duo-tagforce3.patch ppsspp-duo-test-apk.patch | sha256sum", shell=True, cwd=patches,
                                 capture_output=True, text=True, check=True).stdout.split()[0]
        old = "a" * 64
        state = project / ".local/fedora-build"
        files = {
            f"source-{current}/README.md": "aktuell", f"source-{old}/README.md": "alt", "source-stage.Xy12/x": "abgebrochen",
            f"metadata-{current}/tagforce-duo-build.json": "{}", f"metadata-{old}/tagforce-duo-build.json": "{}",
            "apk/certificate.sha256": "e830\n", f"apk/build-{current}.badging.txt": "versionCode='13' versionName='0.3.2 (b7)'",
            f"apk/build-{old}.gradle.log": "alt", f"apk/TagForce-Duo-{current[:12]}-arm64.apk": "PK neu",
            f"apk/TagForce-Duo-{old[:12]}-arm64.apk": "PK alt", "tmp/TagForce-Duo-x-aligned.apk": "PK tmp",
            "tmp/libppsspp_jni.so": "so", "gradle/caches/modules-2/x.jar": "cache", "android/.android/x": "home",
        }
        for name, content in files.items():
            (state / name).parent.mkdir(parents=True, exist_ok=True)
            (state / name).write_text(content)
        downloads = self.path / "Downloads"
        downloads.mkdir()
        (downloads / "TagForce-Duo-0.3.2-arm64.apk").write_text("PK neu")
        (downloads / "TagForce-Duo-0.3.1-arm64.apk").write_text("PK alt")
        (downloads / "andere-App.apk").write_text("PK fremd")
        (project / "apk").mkdir()
        (project / "apk/TagForce-Duo-b7a23b585c1f-arm64.apk").write_text("PK alt")
        for keep in (".local/signing/tagforce-duo.p12", "rollback/0.3.1/README.md", "iso/spiel.iso", ".local/probe/x.ram"):
            (project / keep).parent.mkdir(parents=True, exist_ok=True)
            (project / keep).write_text("bleibt")
        shared = self.path / "shared/apk"
        shared.mkdir(parents=True)
        return project, state, current, old, downloads, shared

    def run_cleanup(self, project, downloads, *args):
        env = {"PATH": "/usr/bin:/bin", "HOME": str(self.path), "TAGFORCE_DOWNLOADS": str(downloads)}
        return subprocess.run(("bash", str(project / "tools/build-fedora.sh"), "--cleanup", *map(str, args)),
                              capture_output=True, text=True, env=env)

    @staticmethod
    def tree(root):
        return sorted(str(p.relative_to(root)) for p in root.rglob("*") if p.is_file())

    def test_cleanup_mode(self):
        project, state, current, old, downloads, shared = self.cleanup_project()
        everything = self.tree(self.path)
        refused = self.run_cleanup(project, downloads, "0.3.2", shared)
        self.assertEqual(refused.returncode, 2, "Ohne Sicherung keine Bereinigung")
        self.assertIn("Keine bytegleiche Sicherung", refused.stderr)
        (shared / "TagForce-Duo-0.3.2-arm64.apk").write_text("PK alt")
        self.assertEqual(self.run_cleanup(project, downloads, "0.3.2", shared).returncode, 2, "Sicherung mit anderem Inhalt zählt nicht")
        (shared / "TagForce-Duo-0.3.2-arm64.apk").write_text("PK neu")
        self.assertEqual(self.run_cleanup(project, downloads, "0.3.1", shared).returncode, 2, "Nur die Version der neuesten APK")
        self.assertEqual(self.run_cleanup(project, downloads, "0.3.2", state / "apk").returncode, 2, "Sicherung nicht im Build-Ordner")
        self.assertEqual(self.run_cleanup(project, downloads).returncode, 2, "Version und Sicherung sind Pflicht")
        self.assertEqual(self.tree(self.path), sorted(everything + ["shared/apk/TagForce-Duo-0.3.2-arm64.apk"]), "Abgelehnt: nichts gelöscht")

        preview = self.run_cleanup(project, downloads, "0.3.2", shared, "--preview")
        self.assertEqual(preview.returncode, 0, preview.stderr)
        expected = sorted([str(state / f"source-{old}"), str(state / "source-stage.Xy12"), str(state / f"metadata-{old}"),
                           str(state / f"apk/build-{old}.gradle.log"), str(state / f"apk/TagForce-Duo-{old[:12]}-arm64.apk"),
                           str(state / "tmp/TagForce-Duo-x-aligned.apk"), str(state / "tmp/libppsspp_jni.so"),
                           str(downloads / "TagForce-Duo-0.3.1-arm64.apk"), str(project / "apk/TagForce-Duo-b7a23b585c1f-arm64.apk")])
        listed = sorted(line.split("KB  ", 1)[1] for line in preview.stdout.splitlines() if "KB  " in line)
        self.assertEqual(listed, expected)
        self.assertIn("Vorschau: nichts gelöscht", preview.stdout)
        self.assertEqual(self.tree(self.path), sorted(everything + ["shared/apk/TagForce-Duo-0.3.2-arm64.apk"]), "Vorschau löscht nichts")

        done = self.run_cleanup(project, downloads, "0.3.2", shared)
        self.assertEqual(done.returncode, 0, done.stderr)
        for path in expected:
            self.assertFalse(Path(path).exists(), path)
        for kept in (state / f"source-{current}/README.md", state / f"metadata-{current}/tagforce-duo-build.json",
                     state / "apk/certificate.sha256", state / f"apk/build-{current}.badging.txt",
                     state / f"apk/TagForce-Duo-{current[:12]}-arm64.apk", state / "gradle/caches/modules-2/x.jar",
                     state / "android/.android/x", downloads / "TagForce-Duo-0.3.2-arm64.apk", downloads / "andere-App.apk",
                     project / ".local/signing/tagforce-duo.p12", project / "rollback/0.3.1/README.md", project / "iso/spiel.iso",
                     project / ".local/probe/x.ram", project / "patches/SHA256SUMS.txt", shared / "TagForce-Duo-0.3.2-arm64.apk"):
            self.assertTrue(kept.exists(), kept)
        self.assertIn("Build-Ordner", done.stdout)
        again = self.run_cleanup(project, downloads, "0.3.2", shared)
        self.assertEqual(again.returncode, 0, again.stderr)
        self.assertIn("0 Einträge", again.stdout, "Zweiter Lauf findet nichts mehr")

    def test_android_dependency_paths_match_pinned_gitlinks(self):
        dependencies = re.search(r"^android_submodules=\(\s*(.*?)\n\)", SCRIPT, re.M | re.S)
        self.assertIsNotNone(dependencies)
        paths = dependencies[1].split()
        self.assertEqual(len(paths), len(set(paths)))
        base = re.search(r"^base=([0-9a-f]{40})$", SCRIPT, re.M)[1]
        tree = git(ROOT / "emulator", "ls-tree", "-r", base).stdout.splitlines()
        gitlinks = {entry.split("\t", 1)[1] for entry in tree if entry.startswith("160000 commit ")}
        self.assertEqual(gitlinks - set(paths),
                         {"SDL/macOS", "frametests", "ios/MoltenVK", "libretro/libretro-common", "pspautotests"})
        self.assertFalse(set(paths) - gitlinks)

    def test_apk_verifier(self):
        code = SCRIPT.split("<<'CHECK_APK'\n", 1)[1].split("\nCHECK_APK", 1)[0]
        repo = self.path
        report = repo / "report"
        metadata = repo / "metadata.json"
        metadata.write_text("{}\n")
        manifest = repo / "report.manifest.txt"
        manifest.write_text("A: android:allowBackup=(type 0x12)0x0\n"
                            "E: receiver\n A: android:name=\"org.ppsspp.ppsspp.duo.games.tagforce.TagForce3UpdateReceiver\"\n")
        (repo / "report.nm.txt").write_text("\n".join(
            "Java_org_ppsspp_ppsspp_duo_DuoNative_" + name for name in (
                "nativeSetModuleWatches", "nativeGetWatchFrame", "nativeIsWatchEpochCurrent",
                "nativeIsDiscGenerationCurrent")))
        permissions = repo / "report.permissions.txt"
        updater = ("uses-permission: name='android.permission.INTERNET'\n"
                   "uses-permission: name='android.permission.REQUEST_INSTALL_PACKAGES'\n")
        permissions.write_text(updater)
        apk = repo / "synthetic.apk"
        with ZipFile(apk, "w") as archive:
            archive.write(metadata, "assets/tagforce-duo-build.json")
            for name in ("libppsspp_jni.so", "libc++_shared.so"):
                archive.writestr("lib/arm64-v8a/" + name, "")
        patch = "0123456789ab"
        prefix = ("package: name='org.tagforceduo.android' versionName='" + patch + "'\n"
                  "application-label:'PPSSPP-Duo'\n")
        badging = repo / "report.badging.txt"

        def check(min_sdk, passed, diagnostic="", mode="false", head=None):
            badging.write_text((head or prefix) + min_sdk + "\n")
            result = subprocess.run((sys.executable, "-c", code, apk, report, metadata, patch, mode),
                                    capture_output=True, text=True)
            self.assertEqual(result.returncode == 0, passed, result.stderr)
            self.assertIn(diagnostic, result.stderr)

        check("sdkVersion:'26'", True)
        check("minSdkVersion:'26'", True)
        check("minSdkVersion:'25'", False, "minSdkVersion")
        # The updater's two permissions are required, every other network or storage permission stays refused.
        permissions.write_text("uses-permission: name='android.permission.INTERNET'\n")
        check("minSdkVersion:'26'", False, "REQUEST_INSTALL_PACKAGES")
        permissions.write_text(updater + "uses-permission: name='android.permission.ACCESS_NETWORK_STATE'\n")
        check("minSdkVersion:'26'", False, "ACCESS_NETWORK_STATE")
        permissions.write_text(updater)
        manifest.write_text("A: android:allowBackup=(type 0x12)0x0\n")
        check("minSdkVersion:'26'", False, "Empfänger des Updaters")
        manifest.write_text("A: android:allowBackup=(type 0x12)0x0\nE: receiver\n A: android:name=\"x.TagForce3UpdateReceiver\"\n")
        # Updater test builds: own package and label, and they must carry the test feed; release APKs must not.
        test_head = ("package: name='org.tagforceduo.android.updatetest' versionName='" + patch + "'\n"
                     "application-label:'PPSSPP-Duo Updatertest'\n")
        check("minSdkVersion:'26'", False, "Testquelle", mode="true", head=test_head)
        check("minSdkVersion:'26'", False, "org.tagforceduo.android.updatetest", mode="true")
        with ZipFile(apk, "a") as archive:
            archive.writestr("classes2.dex", b"dex\x00TagForce-Duo-Updatertest-Feed: local release folder ")
        check("minSdkVersion:'26'", True, mode="true", head=test_head)
        check("minSdkVersion:'26'", False, "Testquelle")
        with ZipFile(apk, "w") as archive:
            archive.write(metadata, "assets/tagforce-duo-build.json")
            for name in ("libppsspp_jni.so", "libc++_shared.so"):
                archive.writestr("lib/arm64-v8a/" + name, "")
            archive.writestr("classes.dex", b"dex\x00org.ppsspp.ppsspp.duo.games.tagforce.TagForce3UpdateTestFeed")
        check("minSdkVersion:'26'", True)
        with ZipFile(apk, "a") as archive:
            archive.writestr("assets/karten-en.tsv", "")
        check("minSdkVersion:'26'", False, "Lokale Spieldaten")


if __name__ == "__main__":
    unittest.main()
