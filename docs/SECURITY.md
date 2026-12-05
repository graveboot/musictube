# Security and privacy

## TLS

- TLS 1.2 client implemented in `retrotls`, not the platform TLS.
- Full trust-anchor bundle built from `research/artifacts/cacert.pem` into
  `anchors.bin`; certificate and hostname validation are always on.
- DoH resolver: `1.1.1.1`. The device clock must be correct or certificates are
  rejected.
- Host allowlist: `music.youtube.com`, `www.youtube.com`, `m.youtube.com`, and
  `*.googlevideo.com` on port 443.
- Media URLs are additionally validated by the resolver: HTTPS, port 443,
  `googlevideo` host, `/videoplayback`, no userinfo.
- Request headers are validated; framing headers cannot be overridden.

There is no certificate bypass, no user-supplied trust anchor and no plaintext
fallback.

## No proxy or relay

MusicTube does not route media through a project server, proxy, relay, VPN or
third-party gateway. The phone connects directly to the resolved Google media
host over TLS. DoH (`1.1.1.1`) is used only for DNS resolution, not as a proxy.

The optional `serve.py` on the PC is only for OTA installation and diagnostic
report uploads. It never receives or relays audio.

## Credentials and content

- No YouTube account, cookies, OAuth token or signed URL is stored.
- The visitor data is an anonymous InnerTube value and is cached in RMS.
- Logs/reports contain video IDs, titles, hosts, timings and errors. They do not
  contain credentials or full signed media URLs.
- The app does not download or redistribute media; it streams a public
  progressive audio URL for personal playback.

## Reports

If built with `-Report $true` (default), reports are uploaded over HTTP to the
`PcHost` baked into `AppConfig`. The PC must be reachable on the LAN. Build with
`-Report $false` for a completely local build.

Reports are written by `serve.py` to the configured upload directory on the PC.
Do not publish the upload directory.

## Signing

The COD is unsigned. Do not add APIs that require RIM code signing. If the build
produces a `.csl`, the build fails by design. `MediaKeyListener` is one known
signed API and is intentionally absent; volume keys are handled by BBOS.

## Trademarks

MusicTube is an independent project. YouTube, Google, BlackBerry and RIM are
trademarks of their respective owners. No affiliation or endorsement is implied.
