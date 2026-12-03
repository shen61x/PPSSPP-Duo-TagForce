#!/usr/bin/env bash
set -euo pipefail

project=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd -P)
state="$project/.local/fedora-build"
upstream=https://github.com/mkaflowski/PPSSPP-Duo.git
base=341cf6d64500a5df196d8c36a9f7b8f29e4f7798
native_patch="$project/patches/ppsspp-duo-tagforce3.patch"
apk_patch="$project/patches/ppsspp-duo-test-apk.patch"
ndk=29.0.14206865
cmake=3.31.6
jdk=17.0.21.1+2
android_submodules=(
    assets/debugger ext/OpenXR-SDK ext/SPIRV-Cross ext/aemu_postoffice ext/armips ext/cpu_features
    ext/discord-rpc ext/freetype ext/glslang ext/libadrenotools ext/libchdr ext/lua ext/miniupnp
    ext/nanosvg ext/rapidjson ext/rcheevos ext/zstd ffmpeg
)

usage() {
    printf 'Aufruf: %s ANDROID_SDK KEYSPEICHER.p12 [ALIAS]\n' "${0##*/}"
    printf '        %s --auto [KEYSPEICHER.p12] [ALIAS]\n' "${0##*/}"
    printf '        %s --prepare [LOKALER_UPSTREAM_KLON]\n' "${0##*/}"
    printf '        %s --cleanup VERSION SICHERUNGSORDNER [--preview]\n' "${0##*/}"
    printf '        %s --updater-test VERSION CODE (ANDROID_SDK KEYSPEICHER.p12 [ALIAS] | --auto [KEYSPEICHER.p12] [ALIAS])\n' "${0##*/}"
    printf 'Build benötigt Fedora x86-64, Android-SDK 37 und JAVA_HOME mit Temurin %s.\n' "$jdk"
    printf -- '--auto: SDK aus ANDROID_HOME, ANDROID_SDK_ROOT oder ~/Android/Sdk, JDK aus JAVA_HOME oder /usr/lib/jvm,\n'
    printf '        ~/.jdks, /opt; Schlüssel aus dem Argument, TAGFORCE_KEYSTORE oder .local/signing/tagforce-duo.p12.\n'
    printf '        TAGFORCE_PATCHES_FROM=ORDNER übernimmt vorher die freigegebenen Patches (Projekt- oder\n'
    printf '        patches-Ordner, z. B. einer lokalen Kopie).\n'
    printf 'Die fertige APK landet zusätzlich in TAGFORCE_DOWNLOADS (Standard ~/Downloads; leer: keine Kopie).\n'
    printf -- '--cleanup: erst nach der Geräteabnahme. VERSION ist die auf dem Thor bestätigte Version der neuesten\n'
    printf '        gebauten APK, SICHERUNGSORDNER (außerhalb des Build-Ordners) muss eine bytegleiche Kopie enthalten. Entfernt\n'
    printf '        ältere Quellbäume und Build-Berichte, temporäre APKs und ältere TagForce-Duo-APKs in .local/fedora-build,\n'
    printf '        TAGFORCE_DOWNLOADS und apk/. Bleiben: diese APK, der aktuelle Quellbaum, Gradle-Cache, SDK, NDK, JDK,\n'
    printf '        Schlüssel, Patches, Rückfallstände, Testbelege, ISO und Spielstände. --preview zeigt nur die Liste.\n'
    printf -- '--updater-test: nur für den Updater-Test auf dem Gerät, nie veröffentlichen. Eigenes Paket\n'
    printf '        org.tagforceduo.android.updatetest („PPSSPP-Duo Updatertest“), Version VERSION mit versionCode CODE,\n'
    printf '        lokale Release-Quelle (TagForce3UpdateTestFeed), gleicher Schlüssel. Ergebnis\n'
    printf '        TagForce-Duo-VERSION-updatertest-arm64.apk; Release-APKs enthalten die Testquelle nie.\n'
}

# BEGIN release
# Released patches carry SHA256SUMS.txt; a build only uses patches that match it.
check_patch_sums() {
    local dir=$1
    [[ -f $dir/SHA256SUMS.txt ]] || { printf 'Prüfsummen fehlen: %s\n' "$dir/SHA256SUMS.txt" >&2; return 1; }
    grep -q ' ppsspp-duo-tagforce3.patch$' "$dir/SHA256SUMS.txt" && grep -q ' ppsspp-duo-test-apk.patch$' "$dir/SHA256SUMS.txt" ||
        { printf 'SHA256SUMS.txt nennt nicht beide Patches: %s\n' "$dir" >&2; return 1; }
    (cd -- "$dir" && sha256sum --quiet --strict -c SHA256SUMS.txt) ||
        { printf 'Patch-Prüfsummen stimmen nicht: %s\n' "$dir" >&2; return 1; }
}

# Takes the released patches from a project or patches folder (e.g. a local copy) after checking them there.
import_patches() {
    local from=$1 to=$2 name
    [[ -f $from/SHA256SUMS.txt ]] || from=$from/patches
    check_patch_sums "$from" || return 1
    mkdir -p -- "$to"
    for name in ppsspp-duo-tagforce3.patch ppsspp-duo-test-apk.patch SHA256SUMS.txt; do
        cp -- "$from/$name" "$to/$name.new"
    done
    for name in ppsspp-duo-tagforce3.patch ppsspp-duo-test-apk.patch SHA256SUMS.txt; do
        mv -f -- "$to/$name.new" "$to/$name"
    done
    check_patch_sums "$to" || return 1
    printf 'Patches übernommen aus %s\n' "$from"
}

find_sdk() {
    local dir
    for dir in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$HOME/Android/Sdk"; do
        [[ -n $dir && -d $dir/platforms && -d $dir/build-tools ]] && { printf '%s' "$dir"; return 0; }
    done
    return 1
}

find_jdk() {
    local dir
    for dir in "${JAVA_HOME:-}" /usr/lib/jvm/* "$HOME"/.jdks/* /opt/*; do
        [[ -n $dir && -x $dir/bin/java && -x $dir/bin/javac ]] || continue
        "$dir/bin/java" -version 2>&1 | grep -qF "Temurin-$jdk (build $jdk)" && { printf '%s' "$dir"; return 0; }
    done
    return 1
}

# SHA-256 of the signing certificate from `apksigner verify --print-certs` output on stdin. Build tools
# print "Signer #1 certificate SHA-256 digest: …" or, per scheme, "V3.0 Signer: certificate SHA-256
# digest: …". Every line must name the same certificate; none or two different ones fail.
certificate_digest() {
    local digests
    digests=$(sed -nE 's/^(Signer #[0-9]+|V[0-9.]+ Signer:) certificate SHA-256 digest: ([0-9a-f]{64})$/\2/p' | sort -u)
    [[ -n $digests && $digests != *$'\n'* ]] || return 1
    printf '%s\n' "$digests"
}

# Updater test build: VERSION like 0.5.1 and a positive versionCode.
updater_test_valid() {
    [[ ${1:-} =~ ^[0-9]{1,4}\.[0-9]{1,4}\.[0-9]{1,4}$ && ${2:-} =~ ^[1-9][0-9]{0,8}$ ]] ||
        { printf 'Updater-Test: Version wie 0.5.1 und versionCode als positive Zahl angeben.\n' >&2; return 1; }
}

# Copies the checked APK under its version name; an existing copy is replaced only as a whole.
copy_release() {
    local apk=$1 version=$2 dir=$3 target
    [[ -n $dir ]] || return 0
    mkdir -p -- "$dir"
    target="$dir/TagForce-Duo-$version-arm64.apk"
    cp -- "$apk" "$target.part"
    mv -f -- "$target.part" "$target"
    printf 'APK kopiert: %s\n' "$target"
}
# END release

# BEGIN cleanup
# What --cleanup removes, one path per line. Only fixed name patterns inside the build folder, plus
# TagForce-Duo APKs in the downloads and the project's apk folder that differ from the kept APK.
cleanup_candidates() {
    local state=$1 hash=$2 keep=$3 downloads=$4 apks=$5 keep_sha path name dir
    keep_sha=$(sha256sum -- "$keep") || return 1
    keep_sha=${keep_sha%% *}
    for path in "$state"/source-* "$state"/metadata-*; do
        [[ -e $path ]] || continue
        name=${path##*/}
        [[ $name == "source-$hash" || $name == "metadata-$hash" ]] && continue
        [[ $name =~ ^(source|metadata)-[0-9a-f]{64}$ || $name =~ ^source-stage\.[A-Za-z0-9]+$ ]] && printf '%s\n' "$path"
    done
    for path in "$state"/apk/*; do
        [[ -f $path ]] || continue
        name=${path##*/}
        case $name in
            certificate.sha256 | "build-$hash".* | "TagForce-Duo-${hash:0:12}-arm64.apk") ;;
            build-*.* | TagForce-Duo-*-arm64.apk) printf '%s\n' "$path" ;;
        esac
    done
    for path in "$state"/tmp/*; do
        [[ -e $path ]] && printf '%s\n' "$path"
    done
    for dir in "$downloads" "$apks"; do
        [[ -n $dir && -d $dir ]] || continue
        for path in "$dir"/TagForce-Duo-*.apk; do
            [[ -f $path ]] || continue
            [[ $(sha256sum -- "$path") == "$keep_sha "* ]] || printf '%s\n' "$path"
        done
    done
}

# The kept APK must have a byte-identical copy in the backup folder, which lies outside the build folder.
backup_verified() {
    local keep=$1 backup=$2 state=$3 sha path real
    [[ -d $backup ]] || { printf 'Sicherungsordner fehlt: %s\n' "$backup" >&2; return 1; }
    real=$(realpath -- "$backup")
    [[ $real/ != "$(realpath -m -- "$state")/"* ]] || { printf 'Der Sicherungsordner darf nicht im Build-Ordner liegen.\n' >&2; return 1; }
    sha=$(sha256sum -- "$keep")
    sha=${sha%% *}
    for path in "$real"/*.apk; do
        [[ -f $path && $(sha256sum -- "$path") == "$sha "* ]] && { printf 'Sicherung bestätigt: %s\n' "$path"; return 0; }
    done
    printf 'Keine bytegleiche Sicherung der APK (SHA-256 %s) in %s.\n' "$sha" "$backup" >&2
    return 1
}

# Lists (preview) or removes the candidates; prints the space before and after.
cleanup_run() {
    local preview=$1 state=$2 hash=$3 keep=$4 downloads=$5 apks=$6 path total=0 size before after
    local -a paths=()
    mapfile -t paths < <(cleanup_candidates "$state" "$hash" "$keep" "$downloads" "$apks")
    for path in "${paths[@]}"; do
        size=$(du -sk -- "$path" | cut -f1)
        total=$((total + size))
        printf '%8d KB  %s\n' "$size" "$path"
    done
    printf '%d Einträge, %d MB\n' "${#paths[@]}" "$((total / 1024))"
    if [[ $preview == true || ${#paths[@]} -eq 0 ]]; then
        [[ $preview == true ]] && printf 'Vorschau: nichts gelöscht.\n'
        return 0
    fi
    before=$(du -sk -- "$state" | cut -f1)
    for path in "${paths[@]}"; do
        rm -rf -- "$path"
    done
    after=$(du -sk -- "$state" | cut -f1)
    printf 'Bereinigt. Build-Ordner %d MB -> %d MB. Behalten: %s\n' "$((before / 1024))" "$((after / 1024))" "$keep"
}
# END cleanup

if [[ ${1:-} == --help ]]; then usage; exit 0; fi
if [[ ${1:-} == --cleanup ]]; then
    shift
    preview=false
    cleanup_args=()
    for argument in "$@"; do
        if [[ $argument == --preview ]]; then preview=true; else cleanup_args+=("$argument"); fi
    done
    [[ ${#cleanup_args[@]} -eq 2 && -n ${cleanup_args[0]} ]] || { usage >&2; exit 2; }
    accepted=${cleanup_args[0]}
    check_patch_sums "$project/patches" || exit 2
    patch_hash=$(cat -- "$native_patch" "$apk_patch" | sha256sum)
    patch_hash=${patch_hash%% *}
    keep="$state/apk/TagForce-Duo-${patch_hash:0:12}-arm64.apk"
    [[ -f $keep ]] || { printf 'Keine gebaute APK zu den aktuellen Patches: %s\n' "$keep" >&2; exit 2; }
    grep -q "versionName='$accepted (" "$state/apk/build-$patch_hash.badging.txt" 2>/dev/null ||
        { printf 'Die neueste APK ist nicht Version %s; nichts gelöscht.\n' "$accepted" >&2; exit 2; }
    backup_verified "$keep" "${cleanup_args[1]}" "$state" || exit 2
    printf 'Geräteabnahme von %s laut Aufruf bestätigt.\n' "$accepted"
    cleanup_run "$preview" "$state" "$patch_hash" "$keep" "${TAGFORCE_DOWNLOADS-$HOME/Downloads}" "$project/apk"
    exit 0
fi
prepare=false
updater_test=false
test_version=
test_code=
if [[ ${1:-} == --updater-test ]]; then
    updater_test_valid "${2:-}" "${3:-}" || exit 2
    updater_test=true
    test_version=$2
    test_code=$3
    shift 3
    [[ ${1:-} != --prepare && ${1:-} != --cleanup ]] || { usage >&2; exit 2; }
    printf 'Updater-Test-Build %s (versionCode %s), Paket org.tagforceduo.android.updatetest – nicht veröffentlichen.\n' \
        "$test_version" "$test_code"
fi
if [[ ${1:-} == --auto && $# -le 3 ]]; then
    shift
    if [[ -n ${TAGFORCE_PATCHES_FROM:-} ]]; then
        import_patches "$TAGFORCE_PATCHES_FROM" "$project/patches" || exit 2
    fi
    auto_sdk=$(find_sdk) || { printf 'Android-SDK nicht gefunden (ANDROID_HOME, ANDROID_SDK_ROOT, ~/Android/Sdk).\n' >&2; exit 2; }
    JAVA_HOME=$(find_jdk) || { printf 'Temurin-JDK %s nicht gefunden (JAVA_HOME, /usr/lib/jvm, ~/.jdks, /opt).\n' "$jdk" >&2; exit 2; }
    export JAVA_HOME
    auto_keystore=${1:-${TAGFORCE_KEYSTORE:-}}
    if [[ -z $auto_keystore && -f $project/.local/signing/tagforce-duo.p12 ]]; then
        auto_keystore=$project/.local/signing/tagforce-duo.p12
    fi
    [[ -n $auto_keystore ]] ||
        { printf 'Schlüsselspeicher als Argument, in TAGFORCE_KEYSTORE oder unter .local/signing/tagforce-duo.p12 ablegen.\n' >&2; exit 2; }
    set -- "$auto_sdk" "$auto_keystore" ${2:+"$2"}
    printf 'SDK %s, JDK %s, Schlüssel %s\n' "$auto_sdk" "$JAVA_HOME" "$auto_keystore"
fi
if [[ ${1:-} == --prepare && $# -le 2 ]]; then
    prepare=true
    if [[ $# -eq 2 ]]; then
        upstream=$(cd -- "$2" && pwd -P)
    fi
elif [[ $# -lt 2 || $# -gt 3 ]]; then
    usage >&2
    exit 2
fi

if ! "$prepare"; then
    if [[ $(uname -s) != Linux || $(uname -m) != x86_64 ]]; then
        printf 'Die gepinnte Android-NDK-Host-Toolchain benötigt Linux x86-64.\n' >&2
        exit 2
    fi
    sdk=$(cd -- "$1" && pwd -P)
    keystore=$(realpath -- "$2")
    alias=${3:-tagforce-duo}
    [[ -f $keystore ]] || { printf 'Schlüsselspeicher fehlt: %s\n' "$keystore" >&2; exit 2; }
    for exe in git python3 unzip; do command -v "$exe" >/dev/null || { printf '%s fehlt.\n' "$exe" >&2; exit 2; }; done
    [[ -n ${JAVA_HOME:-} && -x $JAVA_HOME/bin/java && -x $JAVA_HOME/bin/javac ]] ||
        { printf 'JAVA_HOME auf das Temurin-JDK %s setzen.\n' "$jdk" >&2; exit 2; }
    jdk_version=$("$JAVA_HOME/bin/java" -version 2>&1)
    [[ $jdk_version == *"Temurin-$jdk (build $jdk)"* ]] ||
        { printf 'Erwartet wird Temurin %s, gefunden:\n%s\n' "$jdk" "$jdk_version" >&2; exit 2; }
    export PATH="$JAVA_HOME/bin:$PATH"
    build_tools="$sdk/build-tools/37.0.0"
    ndk_path="$sdk/ndk/$ndk"
    ndk_bin="$ndk_path/toolchains/llvm/prebuilt/linux-x86_64/bin"
    for path in "$build_tools/"{apksigner,aapt2,zipalign} "$ndk_bin/"{clang,llvm-nm,llvm-readelf} "$sdk/cmake/$cmake/bin/"{cmake,ninja}; do
        [[ -x $path ]] || { printf 'SDK-Werkzeug fehlt: %s\n' "$path" >&2; exit 2; }
    done
    [[ -f $sdk/platforms/android-37.0/android.jar ]] || { printf 'SDK-Plattform android-37.0 fehlt.\n' >&2; exit 2; }
    grep -Eq "^Pkg.Revision[[:space:]]*=[[:space:]]*${ndk//./\\.}[[:space:]]*$" "$ndk_path/source.properties" ||
        { printf 'NDK %s wird benötigt.\n' "$ndk" >&2; exit 2; }
    check_patch_sums "$project/patches" || exit 2
fi

# BEGIN reuse
# Each patch version gets its own checkout. An earlier one holds the same base commit and, once it was
# built, the same pinned submodules (FFmpeg is the largest): take them from there instead of the network.
previous_source() {
    local candidate best="" has best_has=0
    for candidate in "$state"/source-*; do
        [[ $candidate != "$1" && -d $candidate/.git ]] || continue
        git -C "$candidate" cat-file -e "$base^{commit}" 2>/dev/null || continue
        has=0
        [[ -d $candidate/.git/modules ]] && has=1
        # Prefer a checkout with downloaded submodules, then the newest one.
        if [[ -z $best ]] || (( has > best_has )) || { (( has == best_has )) && [[ $candidate -nt $best ]]; }; then
            best=$candidate
            best_has=$has
        fi
    done
    printf '%s' "$best"
}

reuse_submodules() {
    local from=$1 to=$2
    [[ -n $from && -d $from/.git/modules && ! -e $to/.git/modules ]] || return 0
    printf 'Submodule aus %s übernommen (kein erneuter Download).\n' "$from"
    rm -rf -- "$to/.git/modules.copy"
    cp -a -- "$from/.git/modules" "$to/.git/modules.copy"
    mv -T -- "$to/.git/modules.copy" "$to/.git/modules"
}
# END reuse

mkdir -p -- "$state/gradle" "$state/android" "$state/tmp" "$state/apk"
export TMPDIR="$state/tmp"
patch_hash=$(cat -- "$native_patch" "$apk_patch" | sha256sum)
patch_hash=${patch_hash%% *}
source_dir="$state/source-$patch_hash"
previous=$(previous_source "$source_dir")
if [[ ! -d $source_dir ]]; then
    stage=$(mktemp -d "$state/source-stage.XXXXXX")
    git -C "$stage" init --quiet
    if [[ -z $previous ]] || ! git -C "$stage" fetch --quiet --depth 1 --no-tags "$previous" "$base"; then
        GIT_TERMINAL_PROMPT=0 git -C "$stage" fetch --quiet --depth 1 --no-tags "$upstream" "$base"
    fi
    git -C "$stage" checkout --quiet --detach FETCH_HEAD
    git -C "$stage" remote add origin https://github.com/mkaflowski/PPSSPP-Duo.git
    git -C "$stage" apply --index "$native_patch"
    git -C "$stage" apply --index "$apk_patch"
    mv -T -- "$stage" "$source_dir"
fi
if ! head=$(git -C "$source_dir" rev-parse HEAD 2>&1); then
    printf 'Git konnte den Build-Checkout nicht lesen (%s).\n%s\n' "$source_dir" "$head" >&2
    printf 'Bei „dubious ownership“ auf einem lokal beschreibbaren Fedora-Dateisystem mit dem eigenen Benutzer bauen.\n' >&2
    exit 2
fi
[[ $head == "$base" ]] || { printf 'Falsche Basis im Build-Checkout %s.\n' "$source_dir" >&2; exit 2; }
expected=$(mktemp -d "$state/tmp/index.XXXXXX")
(
    export GIT_INDEX_FILE="$expected/index"
    git -C "$source_dir" read-tree "$base"
    git -C "$source_dir" apply --cached "$native_patch"
    git -C "$source_dir" apply --cached "$apk_patch"
    git -C "$source_dir" write-tree > "$expected/tree"
)
source_tree=$(git -C "$source_dir" write-tree)
[[ $source_tree == "$(<"$expected/tree")" ]] ||
    { printf 'Der Index im Build-Checkout weicht von den Patches ab: %s\n' "$source_dir" >&2; exit 2; }
rm -- "$expected/index" "$expected/tree"
rmdir -- "$expected"
if ! git -C "$source_dir" diff --quiet --ignore-submodules=all ||
        [[ -n $(git -C "$source_dir" ls-files --others --exclude-standard) ]]; then
    printf 'Der Build-Checkout enthält zusätzliche Änderungen: %s\n' "$source_dir" >&2
    exit 2
fi
printf 'Quellbaum %s\nPatch-SHA-256 %s\nQuellen %s\n' "$source_tree" "$patch_hash" "$source_dir"
if "$prepare"; then exit 0; fi

reuse_submodules "$previous" "$source_dir"
if ! GIT_TERMINAL_PROMPT=0 git -C "$source_dir" submodule update --init --recursive --depth 1 --jobs 1 -- "${android_submodules[@]}"; then
    printf 'Submodule konnten nicht vollständig geladen werden. Derselbe Aufruf setzt den Download fort: %s\n' "$source_dir" >&2
    printf 'Bei „dubious ownership“ das Projekt auf dem lokalen Fedora-Dateisystem unter dem eigenen Benutzer öffnen.\n' >&2
    exit 2
fi
if ! git -C "$source_dir" submodule foreach --recursive --quiet '
    if test "$(git rev-parse HEAD)" != "$sha1"; then
        printf "Submodul steht nicht auf dem gepinnten Commit: %s\n" "$displaypath" >&2
        exit 2
    fi
    if ! git diff --cached --quiet --ignore-submodules=all --diff-filter=d ||
       ! git diff --quiet --ignore-submodules=all --diff-filter=d; then
        printf "Submodul enthält Änderungen; vorhandene Dateien bleiben erhalten: %s\n" "$displaypath" >&2
        exit 2
    fi
    missing_prefix=$(git rev-parse --git-path tagforce-missing-paths) || exit 2
    missing=$(mktemp "$missing_prefix.XXXXXX") || exit 2
    trap "rm -f -- \"\$missing\"" EXIT
    if ! git diff HEAD --name-only --diff-filter=D --ignore-submodules=all -z > "$missing" ||
       ! python3 -c "import os,sys; from pathlib import Path; paths=Path(sys.argv[1]).read_bytes().split(bytes(1)); sys.exit(any(os.path.lexists(p) for p in paths if p))" "$missing"; then
        printf "Wiederaufnahme würde eine vorhandene Datei berühren: %s\n" "$displaypath" >&2
        exit 2
    fi
    if test -s "$missing"; then
        git --literal-pathspecs restore --source=HEAD --worktree --staged --pathspec-from-file="$missing" \
            --pathspec-file-nul || exit 2
    fi
    git diff HEAD --quiet --ignore-submodules=all
    '; then
    printf 'Submodulprüfung fehlgeschlagen. Pfad und Git-Meldung stehen oben.\n' >&2
    exit 2
fi
if ! submodule_status=$(git -C "$source_dir" submodule status --recursive -- "${android_submodules[@]}") ||
        grep -Eq '^[+-U]' <<< "$submodule_status"; then
    printf 'Submodule fehlen oder weichen vom gepinnten Stand ab:\n%s\n' "$submodule_status" >&2
    exit 2
fi

report="$state/apk/build-$patch_hash"
gradle_test=()
if "$updater_test"; then
    report="$state/apk/build-$patch_hash-updatertest-$test_version"
    gradle_test=(-PtagforceUpdaterTest=true "-PtagforceTestVersionName=$test_version" "-PtagforceTestVersionCode=$test_code")
fi
metadata="$state/metadata-$patch_hash"
mkdir -p -- "$metadata"
native_sha=$(sha256sum -- "$native_patch")
apk_sha=$(sha256sum -- "$apk_patch")
printf '%s\n' "$jdk_version" > "$report.toolchain.txt"
"$ndk_bin/clang" --version >> "$report.toolchain.txt"
"$sdk/cmake/$cmake/bin/cmake" --version >> "$report.toolchain.txt"
git -C "$source_dir" submodule status --recursive > "$report.submodules.txt"
python3 - "$metadata/tagforce-duo-build.json" <<PY
import json
from pathlib import Path
import sys
metadata = {
    "upstream_commit": "$base",
    "source_tree": "$source_tree",
    "patch_sha256": "$patch_hash",
    "integration_patch_sha256": "${native_sha%% *}",
    "test_apk_patch_sha256": "${apk_sha%% *}",
    "toolchain": {"jdk": "Temurin $jdk", "sdk": "37.0", "ndk": "$ndk", "cmake": "$cmake", "gradle": "9.7.1", "agp": "9.4.1"},
}
output = Path(sys.argv[1])
data = json.dumps(metadata, indent=2) + "\n"
if not output.exists() or output.read_text(encoding="utf-8") != data:
    output.write_text(data, encoding="utf-8")
PY

cd -- "$source_dir"
export ANDROID_HOME="$sdk" ANDROID_SDK_ROOT="$sdk" ANDROID_USER_HOME="$state/android"
export GRADLE_USER_HOME="$state/gradle"
export CMAKE_BUILD_PARALLEL_LEVEL="${TAGFORCE_BUILD_JOBS:-2}"
./gradlew --no-daemon --max-workers "$CMAKE_BUILD_PARALLEL_LEVEL" --gradle-user-home "$state/gradle" \
    "-Dorg.gradle.jvmargs=-Xmx2g -Dfile.encoding=UTF-8 \"-Duser.home=$state/android\" \"-Djava.util.prefs.userRoot=$state/java-prefs\" \"-Djava.io.tmpdir=$state/tmp\"" \
    -Pandroid.builder.sdkDownload=false -Porg.gradle.java.installations.auto-download=false \
    "-PtagforceSourceId=${patch_hash:0:12}" "-PtagforceMetadataDir=$metadata" "${gradle_test[@]}" \
    :android:assembleDuoOptimized 2>&1 | tee "$report.gradle.log"

unsigned="android/build/outputs/apk/duo/optimized/android-duo-optimized-unsigned.apk"
[[ -f $unsigned ]] || { printf 'Erwartete unsignierte APK fehlt: %s\n' "$unsigned" >&2; exit 1; }
: > "$report.cmake-ndk.txt"
while IFS= read -r -d '' cache; do
    if grep -q -F -- "$ndk_path/toolchains/llvm/" "$cache"; then
        printf '%s\n' "$cache" >> "$report.cmake-ndk.txt"
    fi
done < <(find android/.cxx -name CMakeCache.txt -path '*/arm64-v8a/*' -print0)
[[ -s $report.cmake-ndk.txt ]] || { printf 'CMake-Nachweis für NDK %s fehlt.\n' "$ndk" >&2; exit 1; }
aligned="$state/tmp/TagForce-Duo-${patch_hash:0:12}-aligned.apk"
signed="$state/tmp/TagForce-Duo-${patch_hash:0:12}-signed.apk"
output="$state/apk/TagForce-Duo-${patch_hash:0:12}-arm64.apk"
"$updater_test" && output="$state/apk/TagForce-Duo-$test_version-updatertest-arm64.apk"
"$build_tools/zipalign" -P 16 -f 4 "$unsigned" "$aligned"
"$build_tools/apksigner" sign --ks "$keystore" --ks-type PKCS12 --ks-key-alias "$alias" --out "$signed" "$aligned"
"$build_tools/apksigner" verify --verbose --print-certs "$signed" > "$report.signature.txt"
"$build_tools/zipalign" -c -P 16 4 "$signed"
"$build_tools/aapt2" dump badging "$signed" > "$report.badging.txt"
"$build_tools/aapt2" dump permissions "$signed" > "$report.permissions.txt"
"$build_tools/aapt2" dump xmltree "$signed" --file AndroidManifest.xml > "$report.manifest.txt"
unzip -p "$signed" lib/arm64-v8a/libppsspp_jni.so > "$state/tmp/libppsspp_jni.so"
"$ndk_bin/llvm-nm" --dynamic --defined-only "$state/tmp/libppsspp_jni.so" > "$report.nm.txt"
"$ndk_bin/llvm-readelf" --string-dump=.comment "$state/tmp/libppsspp_jni.so" > "$report.elf-comment.txt" 2>&1 ||
    printf 'ELF-Kommentar nach Strip nicht verfügbar.\n' >> "$report.elf-comment.txt"
python3 - "$signed" "$report" "$metadata/tagforce-duo-build.json" "${patch_hash:0:12}" "$updater_test" <<'CHECK_APK'
from pathlib import Path, PurePosixPath
import re
from sys import argv
from zipfile import ZipFile

apk, report, metadata = map(Path, argv[1:4])
patch_id = argv[4]
# Updater test builds (--updater-test): own package and label, and the local release feed; release builds never.
updater_test = len(argv) > 5 and argv[5] == "true"
package_name = "org.tagforceduo.android" + (".updatetest" if updater_test else "")
label = "PPSSPP-Duo Updatertest" if updater_test else "PPSSPP-Duo"

def read(suffix):
    return Path(str(report) + "." + suffix).read_text()

badging = read("badging.txt")
for fragment in (f"package: name='{package_name}'", f"application-label:'{label}'", patch_id):
    if fragment not in badging:
        raise SystemExit(f"Unerwartetes APK-Attribut: {fragment}")
if not re.search(r"(?m)^(?:sdkVersion|minSdkVersion):'26'\s*$", badging):
    raise SystemExit("Unerwartetes minSdkVersion-Attribut; erwartet ist API 26")
permissions = read("permissions.txt")
# The updater (0.5.0) needs exactly these two: HTTPS to the project's GitHub releases and Android's installer.
for permission in ("INTERNET", "REQUEST_INSTALL_PACKAGES"):
    if f"android.permission.{permission}'" not in permissions and f'android.permission.{permission}"' not in permissions:
        raise SystemExit(f"APK-Berechtigung des Updaters fehlt: {permission}")
for permission in ("ACCESS_LOCAL_NETWORK", "ACCESS_NETWORK_STATE", "WRITE_EXTERNAL_STORAGE",
                   "READ_EXTERNAL_STORAGE", "CAMERA", "RECORD_AUDIO", "ACCESS_COARSE_LOCATION",
                   "ACCESS_FINE_LOCATION", "TRANSMIT_IR"):
    if f"android.permission.{permission}'" in permissions or f'android.permission.{permission}"' in permissions:
        raise SystemExit(f"Unerwartete APK-Berechtigung: {permission}")
if "archos.permission.FULLSCREEN.FULL" in permissions:
    raise SystemExit("Unerwartete Archos-Berechtigung")
manifest = read("manifest.txt")
if ("AchievementsHostOverrideReceiver" in manifest
    or not re.search(r"android:allowBackup[^\n]*=(?:false|\(type 0x12\)0x0+)(?:\s|$)", manifest)
    or re.search(r"android:debuggable[^\n]*=(?:true|\(type 0x12\)0x[0-9a-f]*[1-9a-f][0-9a-f]*)", manifest)):
    raise SystemExit("Unerwartete Backup-, Debug- oder Receiver-Einstellung")
if "TagForce3UpdateReceiver" not in manifest:
    raise SystemExit("Empfänger des Updaters fehlt im Manifest")
symbols = read("nm.txt")
for method in ("nativeSetModuleWatches", "nativeGetWatchFrame", "nativeIsWatchEpochCurrent", "nativeIsDiscGenerationCurrent"):
    if f"Java_org_ppsspp_ppsspp_duo_DuoNative_{method}" not in symbols:
        raise SystemExit(f"JNI-Symbol fehlt: {method}")
with ZipFile(apk) as package:
    entries = package.namelist()
    libraries = {entry.split("/")[1] for entry in entries if entry.startswith("lib/") and entry.endswith(".so")}
    if libraries != {"arm64-v8a"}:
        raise SystemExit(f"Unerwartete APK-ABIs: {libraries}")
    required = {"lib/arm64-v8a/libppsspp_jni.so", "lib/arm64-v8a/libc++_shared.so"}
    if required.difference(entries) or package.read("assets/tagforce-duo-build.json") != metadata.read_bytes():
        raise SystemExit("Die APK enthält nicht alle erforderlichen Bibliotheken oder die korrekten Build-Daten")
    dex = b"".join(package.read(entry) for entry in entries if re.fullmatch(r"classes\d*\.dex", entry))
    if (b"TagForce-Duo-Updatertest-Feed" in dex) != updater_test:
        raise SystemExit("Testquelle des Updaters: in Release-APKs verboten, in Updater-Test-APKs erforderlich")
    for entry in entries:
        path = PurePosixPath(entry.lower())
        if (path.suffix in {".iso", ".cso", ".chd", ".ram", ".ppst", ".cip", ".ehp", ".prx"}
                or path.name in {"karten-de.tsv", "karten-en.tsv"}):
            raise SystemExit(f"Lokale Spieldaten in der APK: {entry}")
CHECK_APK
# Version from the patched sources, and the same certificate as the APK before (updates install over it).
certificate=$(certificate_digest < "$report.signature.txt") ||
    { printf 'Zertifikat der APK nicht lesbar oder nicht eindeutig (%s).\n' "$report.signature.txt" >&2; exit 1; }
reference="$state/apk/certificate.sha256"
if [[ ! -s $reference ]]; then
    for previous_apk in "$project"/apk/*.apk; do
        [[ -f $previous_apk ]] || continue
        "$build_tools/apksigner" verify --print-certs "$previous_apk" | certificate_digest > "$reference" ||
            { rm -f -- "$reference"; printf 'Zertifikat der bisherigen APK nicht lesbar: %s\n' "$previous_apk" >&2; exit 1; }
        break
    done
fi
if [[ -s $reference ]]; then
    [[ $certificate == "$(<"$reference")" ]] ||
        { printf 'Anderer Signaturschlüssel als bisher; die APK ließe sich nicht als Update installieren.\n' >&2; exit 1; }
else
    printf '%s\n' "$certificate" > "$reference"
fi
version_name=$(sed -n 's/^val duoVersionName = "\(.*\)"$/\1/p' android/build.gradle.kts)
version_code=$(sed -n 's/^val duoVersionCode = \([0-9]*\)$/\1/p' android/build.gradle.kts)
package_name=org.tagforceduo.android
if "$updater_test"; then
    version_name=$test_version
    version_code=$test_code
    package_name=org.tagforceduo.android.updatetest
fi
grep -q "versionCode='$version_code' versionName='$version_name (" "$report.badging.txt" ||
    { printf 'Versionsangaben der APK passen nicht zu %s / %s.\n' "$version_name" "$version_code" >&2; exit 1; }
printf 'Paket %s, Version %s (%s), arm64-v8a, Zertifikat %s\n' "$package_name" "$version_name" "$version_code" "$certificate"
cp -- "$signed" "$output"
cp -- "$metadata/tagforce-duo-build.json" "$report.json"
sha256sum -- "$output" | tee "$report.sha256.txt"
if "$updater_test"; then
    copy_release "$output" "$version_name-updatertest" "${TAGFORCE_DOWNLOADS-$HOME/Downloads}"
    printf 'Nur für den Updater-Test: nicht veröffentlichen. Weiter mit tools/tf3_updatetest.py (TEST.md).\n'
else
    copy_release "$output" "$version_name" "${TAGFORCE_DOWNLOADS-$HOME/Downloads}"
fi
