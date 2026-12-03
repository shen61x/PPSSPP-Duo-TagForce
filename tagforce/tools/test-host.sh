#!/usr/bin/env bash
set -euo pipefail
project=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd -P)
source_path="$project/emulator/android/src/org/ppsspp/ppsspp/duo/games/tagforce"
save_source="$project/emulator/android/duo/src/org/ppsspp/ppsspp/savedata"
work="$project/.local/host-tests-phase2"
mkdir -p -- "$work/classes" "$work/tmp"
if [[ $# -gt 3 && ! -d ${3:-} ]]; then printf 'Aufruf: %s [JDK-17-Verzeichnis [lokaler-Test-SAVEDATA-Ordner [ISO-Dateien-Ordner [Test-RAM-Abbilder …]]]]\n' "${0##*/}" >&2; exit 2; fi
java=java
javac=javac
if [[ $# -ge 1 ]]; then java="$1/bin/java"; javac="$1/bin/javac"; fi
"$javac" --release 17 -Xlint:all -d "$work/classes" "$source_path/TagForce3Data.java" \
    "$source_path/TagForce3Profile.java" "$source_path/TagForce3Save.java" "$source_path/TagForce3Read.java" "$source_path/TagForce3Terms.java" "$source_path/TagForce3Decks.java" \
    "$project/tests/TagForce3Test.java" "$project/tests/TagForce3SaveTest.java" "$project/tests/TagForce3DeckTest.java" "$project/tools/TagForce3Extract.java" \
    "$save_source/TagForceSaveArchive.java" "$project/tests/TagForceSaveArchiveTest.java"
"$java" -Xmx128m "-Djava.io.tmpdir=$work/tmp" -cp "$work/classes" org.ppsspp.ppsspp.duo.games.tagforce.TagForce3Test "${@:3:1}"
"$java" -Xmx256m "-Djava.io.tmpdir=$work/tmp" -cp "$work/classes" org.ppsspp.ppsspp.duo.games.tagforce.TagForce3SaveTest "${@:3}"
"$java" -Xmx128m "-Djava.io.tmpdir=$work/tmp" -cp "$work/classes" org.ppsspp.ppsspp.savedata.TagForceSaveArchiveTest "${@:2:1}"
# Deck database: real recipes with the ISO files folder, the current deck from test RAM dumps.
"$java" -Xmx256m "-Djava.io.tmpdir=$work/tmp" -cp "$work/classes" org.ppsspp.ppsspp.duo.games.tagforce.TagForce3DeckTest "${@:3}"
# APK updater (0.5.0): rules and downloads without Android; GitHub's real 0.4.0 answer as fixture, and the
# released APK when apk/TagForce-Duo-0.4.0-arm64.apk exists (lab: TagForce3UpdateTest --live FOLDER).
"$javac" --release 17 -Xlint:all -d "$work/classes" "$source_path/TagForce3Update.java" "$source_path/TagForce3Download.java" \
    "$project/tests/TagForce3UpdateTest.java"
update_args=("$project/tests")
[[ -r $project/apk/TagForce-Duo-0.4.0-arm64.apk ]] && update_args+=(--apk "$project/apk/TagForce-Duo-0.4.0-arm64.apk")
"$java" -Xmx128m "-Djava.io.tmpdir=$work/tmp" -cp "$work/classes" org.ppsspp.ppsspp.duo.games.tagforce.TagForce3UpdateTest "${update_args[@]}"
# Updater wiring: the status says when a PSP utility dialog runs, the release manifest keeps only the updater's
# network permission, the test feed exists only in the test source folder.
# Updater test builds: the local release folder of tools/tf3_updatetest.py passes the same Java rules as GitHub's answer.
PYTHONPYCACHEPREFIX="$work/pycache" python3 "$project/tests/test-updatetest.py" 2>&1 | tail -1
rm -rf -- "$work/updatetest"
mkdir -p -- "$work/updatetest"
python3 -c 'import sys, zipfile; z = zipfile.ZipFile(sys.argv[1], "w"); z.writestr("lib/arm64-v8a/libppsspp_jni.so", b"x" * 4096); z.close()' \
    "$work/updatetest/test.apk"
python3 "$project/tools/tf3_updatetest.py" write "$work/updatetest/test.apk" 0.5.1 "$work/updatetest/feed" > /dev/null
"$java" -cp "$work/classes" org.ppsspp.ppsspp.duo.games.tagforce.TagForce3UpdateTest "$project/tests" --feed "$work/updatetest/feed" | tail -1
grep -q 's.utilityDialog = __UtilityDialogActive();' "$project/emulator/android/jni/DuoBridge.cpp"
grep -q 'REQUEST_INSTALL_PACKAGES' "$project/emulator/android/duo/AndroidManifest.xml"
grep -q 'TagForce3UpdateReceiver' "$project/emulator/android/duo/AndroidManifest.xml"
! grep -rq 'TagForce-Duo-Updatertest-Feed' "$project/emulator/android/src" "$project/emulator/android/duo/src"
grep -q 'TagForce-Duo-Updatertest-Feed' "$project/emulator/android/duo/updatetest/src/org/ppsspp/ppsspp/duo/games/tagforce/TagForce3UpdateTestFeed.java"
traces=()
for trace in "$project"/.local/probe/claude-qol/trace-{ei_end,e_before_zero,duelstart,bft}.csv; do
    [[ -r $trace ]] && traces+=("$trace")
done
# Emulator changes of 0.3.2: the bridge refuses memory patches while a PSP utility dialog (savedata) runs,
# and the changed files compile (syntax with the host compiler, JNI headers from the JDK when given).
grep -q 'r.patch && __UtilityDialogActive()' "$project/emulator/android/jni/DuoBridge.cpp"
grep -q 'bool __UtilityDialogActive()' "$project/emulator/Core/HLE/sceUtility.cpp"
if [[ $# -ge 1 && -r "$1/include/jni.h" ]]; then
    for file in Core/HLE/sceUtility.cpp Core/Dialog/PSPSaveDialog.cpp android/jni/DuoBridge.cpp; do
        g++ -std=c++17 -fsyntax-only -w -I "$project/emulator" -I "$project/emulator/Common" -I "$project/emulator/ext" \
            -I "$project/emulator/ext/native" -I "$1/include" -I "$1/include/linux" "$project/emulator/$file"
    done
    echo "Emulator-Syntax: Brücke und Savedata-Sperre übersetzbar"
fi
# Cocoon platform file against the manifest and the Duo package (static).
python3 "$project/tests/test-cocoon.py"
# UI texts: the same keys, plural forms and format arguments in all five languages (en, de, fr, it, es).
python3 "$project/tools/tf3_strings.py" check "$project/emulator/android/res"
PYTHONPYCACHEPREFIX="$work/pycache" python3 "$project/tests/test-strings.py" 2>&1 | tail -1
g++ -std=c++17 -Wall -Wextra -I "$project/emulator" "$project/tests/DuoCropTest.cpp" -o "$work/duocrop"
"$work/duocrop" "${traces[@]}"
g++ -std=c++17 -Wall -Wextra -I "$project/emulator" "$project/tests/DuoPatchTest.cpp" -o "$work/duopatch"
"$work/duopatch"
PYTHONPYCACHEPREFIX="$work/pycache" python3 -m py_compile "$project/tools/tf3_disc.py" "$project/tools/tf3_ram.py" "$project/tools/runtime_probe.py" "$project/tools/tf3_trace.py" "$project/tools/tf3_crop_replay.py" "$project/tools/duo_field_preview.py"
PYTHONPYCACHEPREFIX="$work/pycache" python3 -m py_compile "$project/tools/tf3_wide.py" "$project/tools/tf3_ge.py" "$project/tools/tf3_gelist.py" "$project/tools/tf3_strings.py" "$project/tools/tf3_updatetest.py"
# 16:9 table: every site matches rel_duel_draw.prx and TagForce3Profile holds exactly the tool's table.
draw="$project/.local/disc/rel_duel_draw.prx"
if [[ -r $draw ]]; then
    python3 "$project/tools/tf3_wide.py" check --draw "$draw" | grep -E "Stellen geprüft|Ergebnisbanner"
    python3 "$project/tools/tf3_wide.py" java --draw "$draw" > "$work/wide-table.txt"
    sed -n '/BEGIN tools\/tf3_wide.py java/,/END tools\/tf3_wide.py java/p' "$source_path/TagForce3Profile.java" | cmp - "$work/wide-table.txt"
    echo "16:9-Tabelle in TagForce3Profile stimmt mit rel_duel_draw.prx überein"
fi
# Duel speed: originals are BOOT.BIN relocated to 0x08804000, local RAM dumps (if present) hold them,
# and TagForce3Profile holds exactly the tool's table.
PYTHONPYCACHEPREFIX="$work/pycache" python3 -m py_compile "$project/tools/tf3_speed.py" "$project/tools/tf3_speed_lab.py"
boot="$project/.local/disc/BOOT.BIN"
if [[ -r $boot ]]; then
    dumps=()
    for dump in "$project"/.local/probe/claude-qol/{fm1d,hud_a,bp0,e2e0,lb0}.ram; do
        [[ -r $dump ]] && dumps+=("$dump")
    done
    python3 "$project/tools/tf3_speed.py" check --boot "$boot" "${dumps[@]}" | grep -E "Speed-Tabelle geprüft|Original stimmt" | sort | uniq -c
    python3 "$project/tools/tf3_speed.py" java --boot "$boot" > "$work/speed-table.txt"
    sed -n '/BEGIN tools\/tf3_speed.py java/,/END tools\/tf3_speed.py java/p' "$source_path/TagForce3Profile.java" | cmp - "$work/speed-table.txt"
    echo "Speed-Tabelle in TagForce3Profile stimmt mit BOOT.BIN überein"
fi
