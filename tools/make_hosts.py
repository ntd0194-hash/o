#!/usr/bin/env python3
"""Nén danh sách hostsVN thành app/src/main/assets/hostsvn.bin.

Mỗi tên miền thành 8 byte (FNV-1a 64 bit), sắp xếp theo số có dấu để Java tìm nhị phân.
Cách cập nhật:  git clone --depth 1 https://github.com/bigdargon/hostsVN
                python3 tools/make_hosts.py hostsVN/hosts
"""
import os
import struct
import sys


def fnv1a(s):
    h = 0xcbf29ce484222325
    for b in s.encode("utf-8"):
        h = ((h ^ b) * 0x100000001b3) & 0xFFFFFFFFFFFFFFFF
    return h - (1 << 64) if h >= (1 << 63) else h


def main(src):
    hosts = set()
    with open(src, encoding="utf-8") as f:
        for line in f:
            p = line.split("#", 1)[0].split()
            if len(p) >= 2 and p[0] in ("0.0.0.0", "127.0.0.1"):
                h = p[1].lower().rstrip(".")
                if "." in h and h not in ("0.0.0.0", "127.0.0.1", "localhost.localdomain"):
                    hosts.add(h)
    if len(hosts) < 1000:
        sys.exit("Danh sách quá ngắn, kiểm tra lại file nguồn")
    values = sorted({fnv1a(h) for h in hosts})
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                       "..", "app", "src", "main", "assets", "hostsvn.bin")
    with open(out, "wb") as f:
        f.write(struct.pack(">%dq" % len(values), *values))
    print("%d tên miền -> %d byte" % (len(hosts), 8 * len(values)))


if __name__ == "__main__":
    main(sys.argv[1])
