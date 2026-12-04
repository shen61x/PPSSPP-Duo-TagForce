#!/usr/bin/env python3
"""Verify a TagForce-Duo release source and the evidence for its unsigned APK."""
import argparse
import hashlib
import json
from pathlib import Path, PurePosixPath
import re
import subprocess
from zipfile import BadZipFile, ZipFile

UPSTREAM = "341cf6d64500a5df196d8c36a9f7b8f29e4f7798"
PATCHES = ("ppsspp-duo-tagforce3.patch", "ppsspp-duo-test-apk.patch")
SOURCE_KEYS = ("upstream_commit", "source_tree", "patch_sha256",
               "integration_patch_sha256", "test_apk_patch_sha256")
METADATA = "tagforce-duo-build.json"
PACKAGE = "org.tagforceduo.android"


def run(*command):
    return subprocess.check_output(command, text=True).strip()


def require(condition, message):
    if not condition:
        raise ValueError(message)


def release_source(repo, commit, main, patches=None):
    """Use the exact commit given by the maintainer, on the dispatch snapshot of main."""
    def git(*args):
        return run("git", "-C", repo, *args)

    for sha in (commit, main):
        require(re.fullmatch(r"[0-9a-f]{40}", sha), "Expected a full lowercase Git commit SHA")
    history = git("rev-list", "--first-parent", f"{UPSTREAM}..{main}").splitlines()
    require(commit in history, "Source commit is outside the first-parent history of main")
    git("merge-base", "--is-ancestor", UPSTREAM, commit)

    message = git("show", "-s", "--format=%B", commit)
    title = re.fullmatch(r"TagForce-Duo ([0-9]+\.[0-9]+\.[0-9]+)", message.partition("\n")[0])
    require(title, "Expected a TagForce-Duo release source commit")
    version = title[1]
    header = f"Generated from the released patches of TagForce-Duo {version} on duo-v0.13.0:"
    footer = "\n".join((
        re.escape(header),
        *(rf"  ([0-9a-f]{{64}})  {re.escape(name)}" for name in PATCHES),
        r"  combined ([0-9a-f]{64})",
        r"Source tree \(without tagforce/ and the publication files\): ([0-9a-f]{40})",
    ))
    match = re.search(rf"(?m)^{footer}$", message)
    require(match and message.splitlines().count(header) == 1, "Missing or ambiguous release patch metadata")
    integration, apk_patch, combined, tree = match.groups()
    checker = Path(__file__).with_name("check-publication.py")
    actual_tree = run("python3", checker, repo, "--base", UPSTREAM, "--source-tree", commit)
    require(tree == actual_tree, f"Source tree mismatch: commit has {actual_tree}, release records {tree}")

    if patches is not None:
        patch_data = [(patches / name).read_bytes() for name in PATCHES]
        require([hashlib.sha256(data).hexdigest() for data in patch_data] == [integration, apk_patch]
                and hashlib.sha256(b"".join(patch_data)).hexdigest() == combined,
                "Local patch bytes differ from the release source metadata")

    gradle = git("show", f"{commit}:android/build.gradle.kts")
    name = re.search(r'(?m)^val duoVersionName = "([^"]+)"$', gradle)
    code = re.search(r"(?m)^val duoVersionCode = ([1-9][0-9]*)$", gradle)
    upstream_name = re.search(r'(?m)^val duoUpstreamVersion = "([^"\n]+)"$', gradle)
    require(name and name[1] == version and code and upstream_name,
            "Release version in the commit and Android source disagree")
    return {
        "workflow_commit": main,
        "source_commit": commit,
        "version": version,
        "version_code": int(code[1]),
        "version_name": f"{version} ({upstream_name[1]} / {combined[:12]})",
        "upstream_commit": UPSTREAM,
        "source_tree": actual_tree,
        "patch_sha256": combined,
        "integration_patch_sha256": integration,
        "test_apk_patch_sha256": apk_patch,
    }


def native_evidence(source, sdk, ndk_version, cmake_version):
    ndk_bin = sdk / "ndk" / ndk_version / "toolchains/llvm/prebuilt/linux-x86_64/bin"
    cmake = sdk / "cmake" / cmake_version / "bin/cmake"
    caches = sorted((source / "android/.cxx").glob("**/arm64-v8a/CMakeCache.txt"))
    require(caches, "CMake cache for arm64-v8a is missing")
    for cache in caches:
        contents = cache.read_text()
        compilers = cache.parent / "CMakeFiles" / cmake_version
        for key, executable, compiler_file in (("CMAKE_C_COMPILER", ndk_bin / "clang", "CMakeCCompiler.cmake"),
                                               ("CMAKE_CXX_COMPILER", ndk_bin / "clang++", "CMakeCXXCompiler.cmake"),
                                               ("CMAKE_COMMAND", cmake, None)):
            match = re.search(rf"(?m)^{key}:[^=]+=(.+)$", contents)
            evidence = cache
            # The Android toolchain can set a normal CMake variable outside CMakeCache.txt.
            if compiler_file and (compilers / compiler_file).is_file():
                evidence = compilers / compiler_file
                match = re.search(rf'(?m)^set\({key} "([^"]+)"\)$', evidence.read_text())
            actual = match[1] if match else "(missing)"
            require(match and Path(actual).resolve() == executable.resolve(),
                    f"{evidence.relative_to(source)} does not use pinned {key}: {actual}, expected {executable}")
        print(f"{cache.relative_to(source)}: NDK {ndk_version}, CMake {cmake_version}")
    cmake_version_line = run(cmake, "--version").splitlines()[0]
    require(cmake_version_line == f"cmake version {cmake_version}", "Unexpected CMake executable version")
    print(cmake_version_line)
    print(run(ndk_bin / "clang", "--version").splitlines()[0])


def verify_apk(apk, source_file, metadata_file, aapt2):
    source = json.loads(source_file.read_text())
    metadata_bytes = metadata_file.read_bytes()
    metadata = json.loads(metadata_bytes)
    require(set(metadata) == set(SOURCE_KEYS) | {"toolchain"}
            and all(metadata[key] == source[key] for key in SOURCE_KEYS),
            "Build metadata differs from verified release source")
    libraries = {"lib/arm64-v8a/libppsspp_jni.so", "lib/arm64-v8a/libc++_shared.so"}
    with ZipFile(apk) as package, apk.open("rb") as raw:
        # APK Signature Schemes v2 and later place this magic immediately before the ZIP directory.
        if package.start_dir >= 16:
            raw.seek(package.start_dir - 16)
            require(raw.read(16) != b"APK Sig Block 42", "APK contains a signing block")
        filenames = package.namelist()
        entries = set(filenames)
        require(len(filenames) == len(entries), "Duplicate APK entries")
        require(all(not re.fullmatch(r"META-INF/(?:MANIFEST\.MF|SIG-[^/]+|[^/]+\.(?:SF|RSA|DSA|EC))",
                                     name, re.IGNORECASE) for name in entries),
                "APK contains JAR signing entries")
        native = {name for name in entries if name.startswith("lib/") and name.endswith(".so")}
        require(libraries <= native and all(name.startswith("lib/arm64-v8a/") for name in native),
                "Expected arm64-v8a libraries only")
        require(package.read(f"assets/{METADATA}") == metadata_bytes, "Embedded build metadata differs")
        for entry in entries:
            path = PurePosixPath(entry.lower())
            require(not (path.suffix in {".iso", ".cso", ".chd", ".ram", ".ppst", ".state", ".cip", ".ehp",
                                         ".prx", ".p12", ".pfx", ".jks", ".keystore", ".pem", ".key"}
                         or path.name in {"data0", "param.sfo", "karten-de.tsv", "karten-en.tsv"}
                         or "savedata" in path.parts), f"Private or game data in the APK: {entry}")
            if re.fullmatch(r"classes\d*\.dex", entry):
                require(b"TagForce-Duo-Updatertest-Feed" not in package.read(entry), "APK contains the updater test feed")
        require(package.testzip() is None, "Damaged APK ZIP entries")

    badging = run(aapt2, "dump", "badging", apk)
    expected = (f"package: name='{PACKAGE}' versionCode='{source['version_code']}' "
                f"versionName='{source['version_name']}'")
    require(badging.startswith((expected + " ", expected + "\n")), "Unexpected APK package or version")
    require(re.search(r"(?m)^(?:minSdkVersion|sdkVersion):'26'$", badging), "Expected APK minSdk 26")
    require("application-debuggable" not in badging, "APK is debuggable")
    permissions = run(aapt2, "dump", "permissions", apk)
    uses = set(re.findall(r"""(?m)^uses-permission[^:]*: name=['"]([^'"]+)['"]""", permissions))
    uses.discard(f"{PACKAGE}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")  # AndroidX app-scoped permission
    expected_permissions = {"android.permission.INTERNET", "android.permission.REQUEST_INSTALL_PACKAGES"}
    if tuple(map(int, source["version"].split("."))) < (0, 5, 0):
        expected_permissions = set()
    require(uses == expected_permissions, "Unexpected APK permissions")
    print(expected)
    print("minSdk=26, ABI=arm64-v8a, unsigned, embedded build metadata verified")
    print("Permissions:", ", ".join(sorted(uses)) or "none")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    source = commands.add_parser("source")
    source.add_argument("repo", type=Path)
    source.add_argument("commit")
    source.add_argument("main", help="full SHA of the trusted main snapshot")
    source.add_argument("--patches", type=Path)
    native = commands.add_parser("native")
    native.add_argument("source", type=Path)
    native.add_argument("sdk", type=Path)
    native.add_argument("ndk_version")
    native.add_argument("cmake_version")
    apk = commands.add_parser("apk")
    apk.add_argument("file", type=Path)
    apk.add_argument("source", type=Path)
    apk.add_argument("metadata", type=Path)
    apk.add_argument("aapt2", type=Path)
    args = parser.parse_args()
    try:
        if args.command == "source":
            print(json.dumps(release_source(args.repo, args.commit, args.main, args.patches), indent=2))
        elif args.command == "native":
            native_evidence(args.source, args.sdk, args.ndk_version, args.cmake_version)
        else:
            verify_apk(args.file, args.source, args.metadata, args.aapt2)
    except (ValueError, KeyError, OSError, subprocess.CalledProcessError, BadZipFile) as error:
        parser.exit(1, f"{error}\n")


if __name__ == "__main__":
    main()
