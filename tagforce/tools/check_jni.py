#!/usr/bin/env python3
"""Compare DuoNative's native methods with the JNI exports and parameter counts in DuoBridge.cpp."""
import re
import sys
from pathlib import Path

root = Path(__file__).resolve().parents[1] / 'emulator/android'
java = (root / 'src/org/ppsspp/ppsspp/duo/DuoNative.java').read_text(encoding='utf-8')
cpp = (root / 'jni/DuoBridge.cpp').read_text(encoding='utf-8')
JTYPES = {'boolean': 'jboolean', 'int': 'jint', 'long': 'jlong', 'float': 'jfloat', 'void': 'void', 'String': 'jstring',
          'byte[]': 'jbyteArray', 'int[]': 'jintArray', 'String[]': 'jobjectArray'}
declared = {}
for ret, name, params in re.findall(r'public static native ([\w\[\]]+) (\w+)\(([^)]*)\)', java):
    types = [p.strip().rsplit(' ', 1)[0] for p in params.replace('\n', ' ').split(',') if p.strip()]
    declared[name] = (JTYPES[ret], [JTYPES[t] for t in types])
exported = {}
for ret, name, params in re.findall(r'JNIEXPORT (\w+) JNICALL Java_org_ppsspp_ppsspp_duo_DuoNative_(\w+)\(([^)]*)\)', cpp):
    types = [p.strip().split()[0] for p in params.split(',')][2:]
    exported[name] = (ret, types)
errors = []
for name, signature in declared.items():
    if name not in exported:
        errors.append(f'fehlt in C++: {name}')
    elif exported[name] != signature:
        errors.append(f'Signatur {name}: Java {signature} / C++ {exported[name]}')
errors += [f'nur in C++: {n}' for n in exported if n not in declared]
print('\n'.join(errors) if errors else f'{len(declared)} JNI-Methoden stimmen überein')
sys.exit(1 if errors else 0)
