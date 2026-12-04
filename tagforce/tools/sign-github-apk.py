#!/usr/bin/env python3
"""Download and verify the selected TagForce-Duo build, then sign it locally on Fedora."""
import argparse
import getpass
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import platform
import re
import shutil
import stat
import subprocess
import sys
import tempfile
import warnings
from zipfile import BadZipFile, ZipFile

REPOSITORY = "shen61x/PPSSPP-Duo-TagForce"
WORKFLOW = ".github/workflows/tagforce-apk.yml"
CERTIFICATE = "e830639c52687806231566842bfff436f37f09580b0a7b651ee3570982e03ae3"
APK_LIMIT = 128 * 1024**2
REPORT_LIMIT = 1024**2
SIGNING_ENTRY = re.compile(r"META-INF/(?:MANIFEST\.MF|SIG-[^/]+|[^/]+\.(?:SF|RSA|DSA|EC))", re.I)


def require(condition, message):
    if not condition:
        raise ValueError(message)


def git(repo, *args):
    return subprocess.check_output(("git", "-C", repo, *args), text=True)


def gh_command(endpoint):
    return ("gh", "api", "--hostname", "github.com", f"repos/{REPOSITORY}/{endpoint}")


def github_json(endpoint):
    return json.loads(subprocess.check_output(gh_command(endpoint)))


def sha256(file):
    with file.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def verify_run(run, run_id, attempt, workflow_sha, source_sha):
    fields = {
        "id": run_id, "run_attempt": attempt, "path": WORKFLOW, "event": "workflow_dispatch",
        "head_branch": "main", "head_sha": workflow_sha, "status": "completed", "conclusion": "success",
        "display_title": f"Unsigned APK for {source_sha}",
    }
    for key, value in fields.items():
        require(run.get(key) == value, f"Unexpected workflow run field: {key}")
    for key in ("repository", "head_repository"):
        require(run[key]["full_name"].casefold() == REPOSITORY.casefold(), f"Unexpected workflow {key}")


def artifact_of(run_id, attempt, workflow_sha):
    name = f"tagforce-duo-unsigned-{run_id}-{attempt}"
    listing = github_json(f"actions/runs/{run_id}/artifacts?name={name}&per_page=100")
    matches = [item for item in listing["artifacts"] if item.get("name") == name]
    require(len(matches) == 1, "The selected run attempt must have exactly one matching artifact")
    artifact = matches[0]
    run = artifact["workflow_run"]
    require(run["id"] == run_id and run["head_sha"] == workflow_sha and run["head_branch"] == "main",
            "Artifact does not belong to the selected workflow run")
    require(artifact["expired"] is False, "The selected artifact has expired")
    require(type(artifact["id"]) is int and artifact["id"] > 0, "Invalid GitHub artifact ID")
    require(type(artifact["size_in_bytes"]) is int and 0 < artifact["size_in_bytes"] <= APK_LIMIT + 8 * REPORT_LIMIT,
            "Unexpected GitHub artifact size")
    require(re.fullmatch(r"sha256:[0-9a-f]{64}", artifact.get("digest") or ""), "GitHub artifact digest is missing")
    return artifact


def download_artifact(artifact, archive):
    size = 0
    with archive.open("xb") as target, subprocess.Popen(
        gh_command(f"actions/artifacts/{artifact['id']}/zip"), stdout=subprocess.PIPE
    ) as process:
        for chunk in iter(lambda: process.stdout.read(1024**2), b""):
            size += len(chunk)
            if size > artifact["size_in_bytes"]:
                process.kill()
                raise ValueError("Artifact exceeds the size reported by GitHub")
            target.write(chunk)
        require(process.wait() == 0, "GitHub artifact download failed")
    require(size == artifact["size_in_bytes"] and "sha256:" + sha256(archive) == artifact["digest"],
            "Artifact bytes differ from GitHub's size or SHA-256 digest")


def unpack_artifact(archive, directory, apk_name):
    allowed = {apk_name, apk_name + ".sha256", "source.json", "submodules.txt",
               "toolchain.txt", "tagforce-duo-build.json", "apk-checks.txt"}
    with ZipFile(archive) as zipped:
        entries = zipped.infolist()
        require(len(entries) == len(allowed) and {entry.filename for entry in entries} == allowed,
                "Artifact must contain exactly the expected APK and reports")
        for entry in entries:
            limit = APK_LIMIT if entry.filename == apk_name else REPORT_LIMIT
            mode = stat.S_IFMT(entry.external_attr >> 16)
            require(mode in (0, stat.S_IFREG) and 0 < entry.file_size <= limit,
                    f"Unexpected artifact entry type or size: {entry.filename}")
            with zipped.open(entry) as source, (directory / entry.filename).open("xb") as target:
                shutil.copyfileobj(source, target)


def workflow_pins(checkout, workflow_sha):
    """Read the Android pins and submodule allowlist from the reviewed workflow."""
    text = git(checkout, "show", f"{workflow_sha}:{WORKFLOW}")
    pins = {}
    for key in ("SDK_VERSION", "BUILD_TOOLS_VERSION", "NDK_VERSION", "CMAKE_VERSION", "GRADLE_VERSION", "AGP_VERSION"):
        found = re.findall(rf"(?m)^      {key}: '([0-9.]+)'$", text)
        require(len(found) == 1, f"Expected a single {key} pin in the reviewed workflow")
        pins[key] = found[0]
    modules = re.findall(r"(?m)^          modules=\(([^)]+)\)$", text)
    require(len(modules) == 1, "Expected the Android submodule list in the reviewed workflow")
    paths = modules[0].split()
    require(paths and len(paths) == len(set(paths))
            and all(re.fullmatch(r"[a-zA-Z0-9._/-]+", path) for path in paths),
            "Invalid Android submodule list in the reviewed workflow")
    return pins, set(paths)


def verify_build_reports(directory, source, pins, modules, checkout):
    reported = json.loads((directory / "tagforce-duo-build.json").read_text())["toolchain"]
    expected = {field: pins[key] for field, key in (
        ("sdk", "SDK_VERSION"), ("ndk", "NDK_VERSION"), ("cmake", "CMAKE_VERSION"),
        ("gradle", "GRADLE_VERSION"), ("agp", "AGP_VERSION"),
    )}
    require(set(reported) == set(expected) | {"jdk"} and all(reported[k] == v for k, v in expected.items())
            and re.fullmatch(r"Temurin 17(?:\.[0-9]+)+\+[0-9]+(?:-LTS)?", reported["jdk"]),
            "Build toolchain differs from the reviewed workflow")
    evidence = (directory / "toolchain.txt").read_text().splitlines()
    require(len(evidence) >= 5 and re.fullmatch(rf"Android SDK platform {re.escape(expected['sdk'])}, revision [0-9]+",
                                               evidence[0])
            and evidence[1] == f"Android Build Tools {pins['BUILD_TOOLS_VERSION']}"
            and all(re.fullmatch(rf"android/\.cxx/[^:]+/arm64-v8a/CMakeCache\.txt: "
                                 rf"NDK {re.escape(expected['ndk'])}, CMake {re.escape(expected['cmake'])}", line)
                    for line in evidence[2:-2])
            and evidence[-2] == f"cmake version {expected['cmake']}"
            and "clang version " in evidence[-1], "Missing or inconsistent native toolchain evidence")

    links = {}
    for line in git(checkout, "ls-tree", "-r", "--full-tree", source["source_commit"], "--", *sorted(modules)).splitlines():
        match = re.fullmatch(r"160000 commit ([0-9a-f]{40})\t(\S+)", line)
        if match:
            links[match[2]] = match[1]
    require(links.keys() == modules, "Reviewed source is missing an Android gitlink")
    seen = set()
    for line in (directory / "submodules.txt").read_text().splitlines():
        row = re.fullmatch(r" ([0-9a-f]{40}) (\S+)(?: \(.+\))?", line)
        require(row and row[2] not in seen and ".." not in PurePosixPath(row[2]).parts,
                "Invalid or unpinned submodule status")
        path = row[2]
        if path in links:
            require(row[1] == links[path], f"Submodule commit differs: {path}")
        else:
            require(any(str(parent) in seen for parent in PurePosixPath(path).parents),
                    f"Unexpected nested submodule: {path}")
        seen.add(path)
    require(modules <= seen, "Submodule report omits an Android gitlink")


def verify_application_payload(unsigned, signed):
    with ZipFile(unsigned) as original, ZipFile(signed) as result:
        names = result.namelist()
        require(len(set(names)) == len(names), "Duplicate entries after signing")
        payload = {name for name in names if not SIGNING_ENTRY.fullmatch(name)}
        require(payload == set(original.namelist()), "Signing changed the APK entry list")
        for name in payload:
            with original.open(name) as before, result.open(name) as after:
                require(hashlib.file_digest(before, "sha256").digest() == hashlib.file_digest(after, "sha256").digest(),
                        f"Signing changed APK contents: {name}")


def verify_signing_certificate(report):
    """Check all APK signer records in the successful apksigner verification report."""
    counts = []
    digests = {}
    for line in report.splitlines():
        line = line.strip()
        if line.startswith("Number of signers:"):
            counts.append(line.partition(":")[2].strip())
        label, separator, digest = line.partition(" certificate SHA-256 digest:")
        if not separator or label == "Source Stamp Signer":
            continue
        # Build Tools 37 prints scheme-specific labels even for a single signer.
        require(re.fullmatch(r"Signer #1|V[1-9][0-9]*(?:\.[0-9]+)? Signer:", label)
                and label not in digests and re.fullmatch(r"[0-9a-fA-F]{64}", digest.strip()),
                "apksigner reported an unexpected, repeated or malformed APK signer record")
        digests[label] = digest.strip().lower()
    require(counts == ["1"], "apksigner must report exactly one APK signer")
    require(digests, "apksigner did not report an APK signer certificate SHA-256")
    require(set(digests.values()) == {CERTIFICATE},
            "An APK signer certificate differs from the TagForce-Duo release certificate")


def java_environment(project, requested):
    env = {key: value for key, value in os.environ.items()
           if key not in {"JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS", "JAVACMD"}}
    system_java = shutil.which("java")
    configured = os.environ.get("JAVA_HOME")
    candidates = [requested] if requested else [
        Path(configured) if configured else None,
        *sorted((project / ".local").glob("jdk-17*")),
        *sorted((project / ".local/toolchain").glob("jdk-17*")),
        Path(system_java).resolve().parents[1] if system_java else None,
        *sorted(Path("/usr/lib/jvm").glob("*")),
        *sorted((Path.home() / ".jdks").glob("*")),
        *sorted(Path("/opt").glob("*17*")),
    ]
    for candidate in candidates:
        if candidate is None:
            continue
        java_home = candidate.resolve()
        java = java_home / "bin/java"
        if not all(os.access(java_home / "bin" / tool, os.X_OK) for tool in ("java", "keytool")):
            continue
        result = subprocess.run((java, "-XshowSettings:properties", "-version"), env=env, capture_output=True)
        if result.returncode == 0 and re.search(rb"(?m)^[ \t]*java\.specification\.version = 17[ \t]*\r?$",
                                                 result.stderr):
            env.update(JAVA_HOME=str(java_home), PATH=f"{java_home}/bin:{env.get('PATH', os.defpath)}")
            return java_home, env
    raise ValueError("A local Java 17 JDK is required. Set --java-home to its installation directory.")


def read_passphrase():
    with warnings.catch_warnings():
        warnings.simplefilter("error", getpass.GetPassWarning)
        try:
            secret = getpass.getpass("Local PKCS#12 passphrase: ")
        except (getpass.GetPassWarning, EOFError):
            raise ValueError("An interactive terminal with password echo disabled is required for signing") from None
    require(not any(character in secret for character in ("\r", "\n", "\0")),
            "The PKCS#12 passphrase cannot be supplied on one line")
    return bytearray(secret, "utf-8")


def run_key_command(command, data, env, failure):
    # Keep both the secret input and any diagnostics from tools reading it out of logs.
    result = subprocess.run(command, input=data, env=env, capture_output=True)
    require(result.returncode == 0, failure)
    return result.stdout


def sign_apk(unsigned, signed, sdk_tools, keystore, alias, java_home, env):
    apksigner = (java_home / "bin/java", "-Dfile.encoding=UTF-8", "-jar", sdk_tools / "lib/apksigner.jar")
    with tempfile.TemporaryDirectory(dir=signed.parent, prefix="alignment-") as work:
        aligned = Path(work) / "aligned.apk"
        subprocess.run((sdk_tools / "zipalign", "-P", "16", "-f", "4", unsigned, aligned), env=env, check=True)
        secret = read_passphrase()
        secret.append(10)
        try:
            certificate = run_key_command((
                java_home / "bin/keytool", "-J-Dfile.encoding=UTF-8", "-exportcert", "-keystore", keystore,
                "-storetype", "PKCS12", "-alias", alias, "-storepass:file", "/dev/stdin",
            ), secret, env, "Could not read the PKCS#12 certificate. Check the key path, alias and passphrase.")
            require(hashlib.sha256(certificate).hexdigest() == CERTIFICATE,
                    "The local key's certificate does not match the TagForce-Duo release certificate")
            secret *= 2  # apksigner reads the keystore and key passphrases as two lines from its pipe.
            run_key_command((*apksigner, "sign", "--ks", keystore, "--ks-type", "PKCS12",
                             "--ks-key-alias", alias, "--ks-pass", "stdin", "--key-pass", "stdin",
                             "--pass-encoding", "utf-8", "--out", signed, aligned), secret, env,
                            "apksigner could not use the local key. Check that the alias has the PKCS#12 passphrase.")
        finally:
            secret[:] = bytes(len(secret))
    signature = subprocess.check_output((*apksigner, "verify", "--verbose", "--print-certs", signed),
                                        env=env, encoding="utf-8")
    verify_signing_certificate(signature)
    subprocess.run((sdk_tools / "zipalign", "-c", "-P", "16", "4", signed), env=env, check=True)
    verify_application_payload(unsigned, signed)
    (signed.parent / "signature.txt").write_text(signature)
    signed.with_suffix(".apk.sha256").write_text(f"{sha256(signed)}  {signed.name}\n")


def main():
    project = Path(__file__).resolve().parents[1]
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("run_id", type=int)
    parser.add_argument("attempt", type=int)
    parser.add_argument("workflow_commit", help="full locally reviewed commit SHA of the workflow")
    parser.add_argument("source_commit", help="full approved release source commit SHA")
    parser.add_argument("--workspace", type=Path, default=project, help="local project for the APK output and SDK")
    parser.add_argument("--checkout", type=Path)
    parser.add_argument("--patches", type=Path, default=project / "patches")
    parser.add_argument("--sdk", type=Path)
    parser.add_argument("--java-home", type=Path, help="local Java 17 JDK")
    parser.add_argument("--keystore", type=Path)
    parser.add_argument("--alias", default="tagforce-duo")
    parser.add_argument("--verify-only", action="store_true", help="download and check the unsigned build")
    args = parser.parse_args()
    helper = project / "publish/tagforce/tools/github-apk.py"
    if not helper.is_file():
        helper = Path(__file__).with_name("github-apk.py")  # Public checkout layout
    try:
        workspace = args.workspace.resolve()
        args.checkout = args.checkout or workspace / "github/PPSSPP-Duo-TagForce"
        local_sdk = workspace / ".local/android-sdk"
        args.sdk = args.sdk or Path(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
                                   or (local_sdk if local_sdk.is_dir() else Path.home() / "Android/Sdk"))
        args.keystore = args.keystore or Path(os.environ.get("TAGFORCE_KEYSTORE")
                                              or workspace / ".local/signing/tagforce-duo.p12")
        verify_and_sign(args, workspace, helper)
    except KeyboardInterrupt:
        parser.exit(130, "Signing cancelled.\n")
    except (ValueError, KeyError, TypeError, OSError, subprocess.CalledProcessError, BadZipFile) as error:
        parser.exit(1, f"{error}\n")


def verify_and_sign(args, project, helper):
    require(args.run_id > 0 and args.attempt > 0, "Expected a positive run ID and attempt")
    for sha in (args.workflow_commit, args.source_commit):
        require(re.fullmatch(r"[0-9a-f]{40}", sha), "Expected full lowercase Git commit SHAs")
    require(shutil.which("gh"), "GitHub CLI (gh) is required on the local host")
    pins, modules = workflow_pins(args.checkout, args.workflow_commit)
    java_home, java_env = java_environment(project, args.java_home)
    sdk_tools = args.sdk.resolve() / "build-tools" / pins["BUILD_TOOLS_VERSION"]
    tools = ("aapt2",) if args.verify_only else ("aapt2", "zipalign")
    for tool in tools:
        require(os.access(sdk_tools / tool, os.X_OK), f"Missing Android SDK tool: {sdk_tools / tool}")
    if not args.verify_only:
        require(platform.freedesktop_os_release().get("ID") == "fedora", "Run release signing locally on Fedora")
        require(args.keystore.is_file(), "The existing local TagForce-Duo PKCS#12 key is required")
        require((sdk_tools / "lib/apksigner.jar").is_file(), "Missing apksigner.jar in Android SDK build tools")

    output = project / ".local/github-apk"
    output.mkdir(parents=True, exist_ok=True, mode=0o700)
    suffix = "verified" if args.verify_only else "signed"
    final = output / f"{args.run_id}-{args.attempt}-{suffix}"
    require(not final.exists(), f"Output already exists: {final}")
    with tempfile.TemporaryDirectory(dir=output, prefix=".work-") as scratch:
        work = Path(scratch)
        env = dict(java_env, TMPDIR=scratch)
        source = json.loads(subprocess.check_output((
            sys.executable, helper, "source", args.checkout, args.source_commit, args.workflow_commit,
            "--patches", args.patches,
        ), env=env))
        subprocess.run((sys.executable, helper.with_name("check-publication.py"), args.checkout,
                        "--tree", args.source_commit, "--patches", args.patches), env=env, check=True)
        run = github_json(f"actions/runs/{args.run_id}/attempts/{args.attempt}")
        verify_run(run, args.run_id, args.attempt, args.workflow_commit, args.source_commit)
        artifact = artifact_of(args.run_id, args.attempt, args.workflow_commit)
        archive = work / "artifact.zip"
        download_artifact(artifact, archive)

        result = work / "result"
        result.mkdir(mode=0o700)
        unsigned = result / f"TagForce-Duo-{source['version']}-{args.source_commit[:12]}-arm64-unsigned.apk"
        unpack_artifact(archive, result, unsigned.name)
        require(json.loads((result / "source.json").read_text()) == source,
                "Artifact source report differs from the locally verified release source")
        require(unsigned.with_suffix(".apk.sha256").read_text() == f"{sha256(unsigned)}  {unsigned.name}\n",
                "Unsigned APK SHA-256 differs from its checksum file")
        verify_build_reports(result, source, pins, modules, args.checkout)
        apk_checks = subprocess.check_output((
            sys.executable, helper, "apk", unsigned, result / "source.json",
            result / "tagforce-duo-build.json", sdk_tools / "aapt2",
        ), env=env, text=True)
        require(apk_checks == (result / "apk-checks.txt").read_text(), "APK checks differ from the build report")
        (result / "github-artifact.json").write_text(json.dumps({
            "run_id": args.run_id, "run_attempt": args.attempt, "workflow_commit": args.workflow_commit,
            "artifact_id": artifact["id"], "artifact_name": artifact["name"], "digest": artifact["digest"],
        }, indent=2) + "\n")

        if not args.verify_only:
            signed = result / f"TagForce-Duo-{source['version']}-arm64.apk"
            sign_apk(unsigned, signed, sdk_tools, args.keystore.resolve(), args.alias, java_home, env)
        result.rename(final)
    print(final)


if __name__ == "__main__":
    main()
