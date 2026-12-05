#!/usr/bin/env python3
"""Serve the music-tube media probe over the LAN, with correct JAD/COD MIME types.

Adapted from tools/device_serve.py. Uploads land in music-tube/device/uploads.

Usage: python music-tube/device/serve.py [port]
"""

import functools
import http.server
import os
import socket
import sys

JAD = "text/vnd.sun.j2me.app-descriptor"
JAR = "application/java-archive"


class Handler(http.server.SimpleHTTPRequestHandler):
    extensions_map = dict(http.server.SimpleHTTPRequestHandler.extensions_map)
    extensions_map[".jad"] = JAD
    extensions_map[".jar"] = JAR

    def guess_type(self, path):
        lower = str(path).lower()
        if lower.endswith(".jad"):
            return JAD
        if lower.endswith(".jar"):
            return JAR
        if lower.endswith(".cod"):
            return "application/vnd.rim.cod"
        return super().guess_type(path)

    def do_POST(self):
        if not self.path.startswith("/upload"):
            self.send_error(404, "not found")
            return
        try:
            length = int(self.headers.get("Content-Length", "0"))
            data = self.rfile.read(length) if length > 0 else b""
            name = os.path.basename(self.headers.get("X-Filename", "upload.bin")) or "upload.bin"
            outdir = getattr(self.server, "upload_dir", None)
            os.makedirs(outdir, exist_ok=True)
            path = os.path.join(outdir, name)
            with open(path, "wb") as handle:
                handle.write(data)
            print("UPLOAD %s (%d bytes) -> %s" % (name, len(data), path), flush=True)
            self.send_response(200)
            self.send_header("Content-Length", "2")
            self.end_headers()
            self.wfile.write(b"ok")
        except Exception as exc:  # noqa: BLE001
            self.send_error(500, "upload failed: %s" % exc)

    def log_message(self, fmt, *args):
        sys.stderr.write("%s - %s\n" % (self.address_string(), fmt % args))


def lan_addresses():
    found = []
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            ip = info[4][0]
            if not ip.startswith("127.") and ip not in found:
                found.append(ip)
    except Exception:  # noqa: BLE001
        pass
    try:
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        try:
            sock.connect(("8.8.8.8", 80))
            ip = sock.getsockname()[0]
            if not ip.startswith("127.") and ip not in found:
                found.insert(0, ip)
        finally:
            sock.close()
    except Exception:  # noqa: BLE001
        pass
    return found


def main():
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8000
    here = os.path.dirname(os.path.abspath(__file__))
    if len(sys.argv) > 2:
        root = os.path.abspath(sys.argv[2])
    else:
        root = os.path.join(here, "mediaprobe", "dist")
    if not os.path.isdir(root):
        print("missing %s - run the matching build script first" % root)
        return 1

    jad = "MediaProbe.jad"
    cod_dir = os.path.join(root, "cod")
    if os.path.isdir(cod_dir):
        for name in sorted(os.listdir(cod_dir)):
            if name.endswith(".jad"):
                jad = name

    handler = functools.partial(Handler, directory=root)
    server = http.server.ThreadingHTTPServer(("0.0.0.0", port), handler)
    server.upload_dir = os.path.join(here, "uploads")

    print("serving %s" % root)
    for ip in lan_addresses():
        print("  install: http://%s:%d/cod/%s" % (ip, port, jad))
    if not lan_addresses():
        print("  (no LAN address detected; check Wi-Fi)")
    print("uploads -> %s" % server.upload_dir)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("stopped")
    return 0


if __name__ == "__main__":
    sys.exit(main())
