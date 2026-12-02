#!/usr/bin/env python3
"""Read module info, exports and import stubs of staged TF3 PSP modules (research only)."""
import struct
import sys


class Module:
    def __init__(self, path):
        self.data = open(path, 'rb').read()
        b = self.data
        phoff, = struct.unpack_from('<I', b, 0x1C)
        phnum, = struct.unpack_from('<H', b, 0x2C)
        self.segments = [struct.unpack_from('<8I', b, phoff + 32 * i) for i in range(phnum)]
        seg = self.segments[0]
        self.text_offset = seg[1]  # file offset of vaddr 0
        info = seg[3] & 0x7FFFFFFF  # p_paddr: module info vaddr for PRX
        shoff, = struct.unpack_from('<I', b, 0x20)
        shnum, shstr = struct.unpack_from('<HH', b, 0x30)
        if shoff and shnum:
            sh = [struct.unpack_from('<10I', b, shoff + 40 * i) for i in range(shnum)]
            names = sh[shstr][4]
            for s in sh:
                name = b[names + s[0]:b.index(b'\0', names + s[0])]
                if name == b'.rodata.sceModuleInfo':
                    info = s[3]
        self.info = info
        attr, ver = struct.unpack_from('<HH', b, self.off(info))
        self.name = b[self.off(info) + 4:self.off(info) + 32].split(b'\0')[0].decode()
        self.gp, self.ent, self.ent_end, self.stub, self.stub_end = struct.unpack_from('<5I', b, self.off(info) + 32)

    def off(self, vaddr):
        return vaddr + self.text_offset

    def u32(self, vaddr):
        return struct.unpack_from('<I', self.data, self.off(vaddr))[0]

    def cstr(self, vaddr):
        o = self.off(vaddr)
        return self.data[o:self.data.index(b'\0', o)].decode()

    def exports(self):
        result = {}
        p = self.ent
        while p < self.ent_end:
            name_ptr, ver, attr, size, nvars, nfuncs = struct.unpack_from('<IHHBBH', self.data, self.off(p))
            table, = struct.unpack_from('<I', self.data, self.off(p) + 12)
            lib = self.cstr(name_ptr) if name_ptr else '(syslib)'
            count = nfuncs + nvars
            for i in range(nfuncs):
                result[self.u32(table + 4 * i)] = (lib, self.u32(table + 4 * (count + i)))
            p += size * 4
        return result

    def imports(self):
        result = {}
        p = self.stub
        while p < self.stub_end:
            name_ptr, ver, attr, size, nvars, nfuncs = struct.unpack_from('<IHHBBH', self.data, self.off(p))
            nids, funcs = struct.unpack_from('<II', self.data, self.off(p) + 12)
            lib = self.cstr(name_ptr)
            for i in range(nfuncs):
                result[funcs + 8 * i] = (lib, self.u32(nids + 4 * i))
            p += size * 4
        return result


def main():
    boot = Module(sys.argv[1])
    exported = boot.exports()
    for path in sys.argv[2:]:
        module = Module(path)
        print(f'== {path}: {module.name}')
        for stub, (lib, nid) in sorted(module.imports().items()):
            target = exported.get(nid)
            where = f'{target[1]:#x}' if target else '-'
            print(f'  stub {stub:#x} {lib} {nid:08x} -> BOOT {where}')


if __name__ == '__main__':
    main()
