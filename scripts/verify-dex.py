#!/usr/bin/env python3
"""Fail if any defined class extends a class missing from the APK.

Catches manual-build omissions like androidx.versionedparcelable (superclass
of IconCompat), which crashed connect: 'Failed resolution of IconCompat'.
Pure-python DEX class_defs parser, no dexdump needed.
Usage: verify-dex.py <apk>
"""
import re, struct, sys, zipfile

def u32(b, o): return struct.unpack_from('<I', b, o)[0]
def u16(b, o): return struct.unpack_from('<H', b, o)[0]

def parse_dex(data):
    string_ids_size, string_ids_off = u32(data, 0x38), u32(data, 0x3C)
    type_ids_size, type_ids_off = u32(data, 0x40), u32(data, 0x44)
    class_defs_size, class_defs_off = u32(data, 0x60), u32(data, 0x64)
    def string_at(idx):
        off = u32(data, string_ids_off + idx * 4)
        # uleb128 length then utf8 bytes
        p = off
        while data[p] & 0x80: p += 1
        p += 1
        end = data.index(b'\x00', p)
        return data[p:end].decode('utf-8', 'replace')
    types = [string_at(u32(data, type_ids_off + i * 4)) for i in range(type_ids_size)]
    defined, supers = set(), {}
    for i in range(class_defs_size):
        o = class_defs_off + i * 32
        cls = types[u32(data, o)]
        sup_idx = u32(data, o + 8)
        defined.add(cls)
        if sup_idx != 0xFFFFFFFF:
            supers[cls] = types[sup_idx]
    return defined, supers

defined, supers = set(), {}
with zipfile.ZipFile(sys.argv[1]) as z:
    for name in z.namelist():
        if re.fullmatch(r'classes\d*\.dex', name):
            d, s = parse_dex(z.read(name))
            defined |= d; supers.update(s)
missing = {}
for cls, sup in supers.items():
    if sup not in defined and not sup.startswith(('Ljava/', 'Landroid/', 'Lsun/', 'Ljdk/')):
        missing.setdefault(sup, []).append(cls)
if missing:
    print('MISSING superclasses:')
    for sup, users in sorted(missing.items()):
        print(f'  {sup}  (needed by {len(users)}: {users[0]})')
    sys.exit(1)
print(f'verify-dex OK: {len(defined)} classes, no missing superclasses')
