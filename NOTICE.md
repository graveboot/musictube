# NOTICE

MusicTube is licensed under the GNU General Public License, version 3.
See `LICENSE`.

## Third-party components

- **RetroTLS** - the custom TLS 1.2/DoH/HTTP stack in `api/`, `crypto/`,
  `x509/`, `core/`, `compat/` and `fork/` is part of this project.
- **BouncyCastle** - `fork/src` is a trimmed fork of BouncyCastle sources used
  by RetroTLS. BouncyCastle is distributed under the BouncyCastle license; keep
  its copyright headers.
- **Metrolist / InnerTubeX** - the streaming model (InnerTube client, direct
  AAC itag, fMP4-to-ADTS conversion, part playback) is derived from the
  GPL-3.0 Metrolist/InnerTubeX concepts. Their licenses are GPL-3.0.
- **Mozilla CA bundle** - `research/artifacts/cacert.pem` is the public CA
  bundle used to build `anchors.bin`.
- **Pillow** - icon generation scripts only; not shipped in the COD.

## Hosting

The public download/OTA mirror is hosted by **Surge.sh**. Thank you to Surge
for free static hosting over plain HTTP, which keeps BBOS 7.1 devices reachable.

## Trademarks

YouTube, Google, BlackBerry and RIM are trademarks of their respective owners.
This project is not affiliated with, endorsed by or sponsored by any of them.

## No media redistribution

The app does not bundle music or video. It resolves and streams a public
progressive audio URL for personal playback. Users are responsible for
complying with the terms of the services they use.
