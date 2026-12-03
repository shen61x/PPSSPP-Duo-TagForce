#!/usr/bin/env bash
# Java-Typprüfung des Duo-Pakets gegen android.jar (SDK 37) und Androids java.*-API ohne Gradle.
# Erzeugt ein R-Stub aus den im Quelltext referenzierten Ressourcen und prüft
# zusätzlich, dass jede referenzierte String-Ressource in allen fünf Sprachen (values, -de, -fr, -it, -es) existiert.
set -euo pipefail
project=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd -P)
emu="$project/emulator/android"
work="$project/.local/typecheck"
jdk=${1:-$project/.local/toolchain/jdk-17.0.21.1+2}
jar=${2:-$project/.local/toolchain/android.jar}
rm -rf -- "$work/stubs" "$work/classes"
mkdir -p -- "$work/stubs/org/ppsspp/ppsspp" "$work/stubs/androidx/annotation" "$work/classes"
mapfile -t sources < <(find "$emu/src/org/ppsspp/ppsspp/duo" "$emu/duo/src" "$emu/duo/updatetest/src" -name '*.java' | sort)
python3 - "$work/stubs/org/ppsspp/ppsspp/R.java" "$emu" "${sources[@]}" <<'PY'
import re, sys, pathlib
out, emu, files = sys.argv[1], pathlib.Path(sys.argv[2]), sys.argv[3:]
refs = {}
for f in files:
    for kind, name in re.findall(r'\bR\.(\w+)\.(\w+)', pathlib.Path(f).read_text(encoding='utf-8')):
        refs.setdefault(kind, set()).add(name)
def names(path):
    return set(re.findall(r'<string name="(\w+)"', path.read_text(encoding='utf-8'))) if path.exists() else set()
missing = []
for name in sorted(refs.get('string', ())):
    if not name.startswith('tagforce_'):
        continue
    for variant in ('values', 'values-de', 'values-fr', 'values-it', 'values-es'):
        found = any(name in names(p) for p in (emu / 'res' / variant).glob('*.xml'))
        if not found:
            missing.append(f'{variant}/{name}')
lines = ['package org.ppsspp.ppsspp;', 'public final class R {']
value = 0x7f000001
for kind in sorted(refs):
    lines.append(f'  public static final class {kind} {{')
    for name in sorted(refs[kind]):
        lines.append(f'    public static final int {name} = {value};'); value += 1
    lines.append('  }')
lines.append('}')
pathlib.Path(out).write_text('\n'.join(lines) + '\n')
if missing:
    print('Fehlende Übersetzungen:', ', '.join(missing)); sys.exit(1)
PY
cat > "$work/stubs/androidx/annotation/RequiresApi.java" <<'JAVA'
package androidx.annotation;
public @interface RequiresApi { int value() default 1; int api() default 1; }
JAVA
# Android's java.* API as javac system image, built like the Android Gradle plugin does (jmod + jlink
# from core-for-system-modules.jar) and kept in .local/typecheck. With --release 17 the JDK's own
# java.nio would hide differences such as Buffer.position() returning Buffer on Android (the 0.3.0
# Fedora build failed on that); this check compiles against the same API as the Gradle build.
core=${3:-}
image="$project/.local/typecheck/android-system/image"
if [[ ! -r $image/lib/modules || ! -r $image/lib/jrt-fs.jar ]]; then
    system="$project/.local/typecheck/android-system"
    rm -rf -- "$system"
    mkdir -p -- "$system/classes" "$system/jmods"
    if [[ -z $core ]]; then
        python3 -c 'import sys, zipfile; open(sys.argv[2], "wb").write(zipfile.ZipFile(sys.argv[1]).read("android-37.0/core-for-system-modules.jar"))' \
            "$project/.local/toolchain/android-platform37.zip" "$system/core.jar"
        core="$system/core.jar"
    fi
    (cd "$system/classes" && unzip -q "$core")
    python3 - "$system" <<'PY'
import os, sys
root = sys.argv[1]
packages = sorted({os.path.relpath(d, root + '/classes').replace('/', '.') for d, _, files in os.walk(root + '/classes')
                   if d != root + '/classes' and any(f.endswith('.class') for f in files)})
open(root + '/module-info.java', 'w').write('module java.base {\n' + ''.join(f'    exports {p};\n' for p in packages) + '}\n')
PY
    "$jdk/bin/javac" --system none --patch-module "java.base=$system/classes" -d "$system/classes" "$system/module-info.java"
    "$jdk/bin/jmod" create --module-version 17 --target-platform LINUX-OTHER --class-path "$system/classes" "$system/jmods/java.base.jmod"
    "$jdk/bin/jlink" --module-path "$system/jmods" --add-modules java.base --output "$image" --disable-plugin system-modules
    cp -- "$jdk/lib/jrt-fs.jar" "$image/lib/"
    rm -rf -- "$system/classes" "$system/jmods" "$system/core.jar" "$system/module-info.java"
fi
# Counter-check: the call chain that broke the 0.3.0 Fedora build must not compile here.
mkdir -p -- "$work/probe"
printf 'class AndroidNio { Object f(java.nio.ByteBuffer b) { return b.duplicate().position(0).limit(1).slice().order(java.nio.ByteOrder.LITTLE_ENDIAN); } }\n' > "$work/probe/AndroidNio.java"
if "$jdk/bin/javac" -source 17 -target 17 --system "$image" -nowarn -Xlint:-options -d "$work/probe" "$work/probe/AndroidNio.java" 2>/dev/null; then
    echo "Typprüfung: Systemabbild entspricht nicht der Android-API" >&2
    exit 1
fi
rm -rf -- "$work/probe"
"$jdk/bin/javac" -source 17 -target 17 --system "$image" -nowarn -Xlint:-options -implicit:none -proc:none \
    -cp "$jar" -sourcepath "$emu/src:$work/stubs" -d "$work/classes" "${sources[@]}"
printf 'Typprüfung bestanden: %d Dateien\n' "${#sources[@]}"
