#!/usr/bin/env bash
# Host tests of TagForce-Duo without any game data, the same locally and in GitHub Actions. The tests
# expect the development layout (emulator/, tools/, tests/, cocoon/); this builds it in a temporary
# folder: emulator/ points to this repository, the rest is copied from tagforce/.
# Needs: JAVA_HOME with a JDK 17, g++, python3 (with PyYAML optional), git with commit 341cf6d6 present.
set -euo pipefail
repo=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)
jdk=${JAVA_HOME:?Set JAVA_HOME to a JDK 17}
git -C "$repo" cat-file -e 341cf6d64500a5df196d8c36a9f7b8f29e4f7798^{commit} ||
    { echo "Base commit 341cf6d6 (duo-v0.13.0) missing: git fetch origin 341cf6d64500a5df196d8c36a9f7b8f29e4f7798" >&2; exit 2; }
work=$(mktemp -d "${TMPDIR:-/tmp}/tagforce-ci.XXXXXX")
trap 'rm -rf -- "$work"' EXIT
mkdir -p -- "$work/project/.local"
ln -s -- "$repo" "$work/project/emulator"
cp -R -- "$repo/tagforce/tools" "$repo/tagforce/tests" "$repo/tagforce/cocoon" "$work/project/"
cd -- "$work/project"
echo "== Host tests (Java, C++, Cocoon, emulator syntax)"
tools/test-host.sh "$jdk"
echo "== JNI signatures"
python3 tools/check_jni.py
echo "== Fedora build script"
python3 tests/test-build-fedora.py
echo "== Unsigned GitHub APK build checks"
python3 tests/test-github-apk.py
echo "== Fedora GitHub artifact handoff"
python3 tests/test-sign-github-apk.py
echo "== Publication check"
python3 "$repo/tagforce/tools/check-publication.py" "$repo" --skip-commits
echo "All TagForce-Duo host tests passed."
