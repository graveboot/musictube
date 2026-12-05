#!/usr/bin/env python3
"""Build /anchors.bin for the app: int n, then n x (int len, DER)."""

import base64
import os
import re
import struct
import sys

if len(sys.argv) != 3:
    sys.exit("usage: make_anchors.py <cacert.pem> <anchors.bin>")

pem = open(sys.argv[1], encoding="utf-8", errors="replace").read()
ders = [base64.b64decode(b) for b in re.findall(
    r"-----BEGIN CERTIFICATE-----(.*?)-----END CERTIFICATE-----", pem, re.S)]
with open(sys.argv[2], "wb") as out:
    out.write(struct.pack(">i", len(ders)))
    for der in ders:
        out.write(struct.pack(">i", len(der)))
        out.write(der)
print("anchors: %d -> %s (%d bytes)" % (len(ders), sys.argv[2], os.path.getsize(sys.argv[2])))
