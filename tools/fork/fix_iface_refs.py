#!/usr/bin/env python3
"""
fix_iface_refs.py - make interface method references BBOS-linkable.

BBOS 7.1's on-device JAR->COD linker fails (NoClassDefFoundError, no message)
when a class calls an interface method through a SUB-interface that inherits it
rather than declaring it, e.g. TlsHMAC.update where update is declared in TlsMAC.
Standard JVMs resolve this through the interface hierarchy.

This rewrites every such InterfaceMethodref so its owner is the interface that
declares the method. Resolution yields the same method on any JVM, so behaviour
is unchanged. Only the constant pool is touched: new Class entries are appended
(existing indices, bytecode and StackMap attributes stay byte-identical, and
ldc operands are unaffected because appended entries sit at the end).

    python tools/fork/fix_iface_refs.py in.jar out.jar
"""

import struct
import sys
import zipfile


def parse_cp(data):
    n = struct.unpack(">H", data[8:10])[0]
    cp = [None] * n
    i, off = 1, 10
    while i < n:
        t = data[off]
        start = off
        if t == 1:
            ln = struct.unpack(">H", data[off + 1:off + 3])[0]
            cp[i] = (1, data[off + 3:off + 3 + ln].decode("utf-8", "replace"))
            off += 3 + ln
        elif t in (3, 4):
            off += 5
        elif t in (5, 6):
            off += 9
        elif t in (7, 8, 16):
            cp[i] = (t, struct.unpack(">H", data[off + 1:off + 3])[0])
            off += 3
        elif t in (9, 10, 11, 12):
            cp[i] = (t,) + struct.unpack(">HH", data[off + 1:off + 5])
            off += 5
        else:
            raise ValueError("unsupported constant tag %d" % t)
        cp[i] = cp[i] + (start,) if cp[i] else (t, None, start)
        i += 2 if t in (5, 6) else 1
    return cp, off


def class_info(data):
    cp, off = parse_cp(data)
    u = lambda k: cp[k][1]
    cn = lambda k: u(cp[k][1])
    acc, this, sup = struct.unpack(">HHH", data[off:off + 6])
    off += 6
    ni = struct.unpack(">H", data[off:off + 2])[0]
    off += 2
    ifs = [cn(struct.unpack(">H", data[off + 2 * j:off + 2 * j + 2])[0]) for j in range(ni)]
    off += 2 * ni
    for _ in range(2):  # skip fields, then read methods
        cnt = struct.unpack(">H", data[off:off + 2])[0]
        off += 2
        names = set()
        for _ in range(cnt):
            a, nm, ds, ac = struct.unpack(">HHHH", data[off:off + 8])
            off += 8
            for _ in range(ac):
                off += 6 + struct.unpack(">I", data[off + 2:off + 6])[0]
            names.add(u(nm) + u(ds))
    return {"name": cn(this), "iface": bool(acc & 0x200), "public": bool(acc & 0x0001), "ifs": ifs, "methods": names}


def declaring_iface(classes, owner, sig):
    """Breadth-first search of owner's super-interfaces for the declaring one."""
    queue, seen = list(classes[owner]["ifs"]), set()
    while queue:
        i = queue.pop(0)
        if i in seen or i not in classes:
            continue
        seen.add(i)
        if sig in classes[i]["methods"]:
            return i
        queue.extend(classes[i]["ifs"])
    return None


def _package(name):
    return name.rsplit("/", 1)[0] if "/" in name else ""


def rewrite(data, classes):
    cp, cp_end = parse_cp(data)
    u = lambda k: cp[k][1]
    me = class_info(data)["name"]
    extra = []           # appended constants (bytes)
    next_index = len(cp)
    new_class = {}       # interface name -> new Class index
    utf_index = {u: i for i, e in enumerate(cp) if e and e[0] == 1 for u in [e[1]]}
    patches = {}         # cp index -> new class index
    for i, e in enumerate(cp):
        if not e or e[0] != 11:
            continue
        owner = u(cp[e[1]][1])
        nt = cp[e[2]]
        sig = u(nt[1]) + u(nt[2])
        if owner not in classes or sig in classes[owner]["methods"]:
            continue
        target = declaring_iface(classes, owner, sig)
        if target is None:
            continue
        # The new owner must be accessible from this class, or the JVM/linker raises
        # IllegalAccessError (review M-6): public, or same package.
        if not classes[target]["public"] and _package(target) != _package(me):
            continue
        if target not in new_class:
            if target in utf_index:
                name_idx = utf_index[target]
            else:
                b = target.encode("utf-8")
                extra.append(struct.pack(">BH", 1, len(b)) + b)
                name_idx = next_index
                utf_index[target] = name_idx
                next_index += 1
            extra.append(struct.pack(">BH", 7, name_idx))
            new_class[target] = next_index
            next_index += 1
        patches[i] = new_class[target]
    if not patches:
        return data, 0
    out = bytearray(data)
    for i, cls in patches.items():
        start = cp[i][-1]
        out[start + 1:start + 3] = struct.pack(">H", cls)
    out[8:10] = struct.pack(">H", next_index)
    out[cp_end:cp_end] = b"".join(extra)
    return bytes(out), len(patches)


def main():
    src, dst = sys.argv[1], sys.argv[2]
    zin = zipfile.ZipFile(src)
    classes = {}
    for n in zin.namelist():
        if n.endswith(".class"):
            c = class_info(zin.read(n))
            classes[c["name"]] = c
    total = files = 0
    with zipfile.ZipFile(dst, "w", zipfile.ZIP_DEFLATED) as zout:
        for item in zin.infolist():
            data = zin.read(item.filename)
            if item.filename.endswith(".class"):
                data, n = rewrite(data, classes)
                if n:
                    total += n
                    files += 1
            zout.writestr(item, data)
    print("interface refs retargeted: %d in %d classes" % (total, files))


if __name__ == "__main__":
    main()
