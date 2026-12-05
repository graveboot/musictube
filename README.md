<p align="center">
  <img src="docs/images/logo.png" width="110" alt="MusicTube metallic note logo">
</p>

<h1 align="center">MusicTube</h1>

<p align="center">
  <b>Stream music on your BlackBerry OS 7 phone.</b><br>
  For BBOS 7.1 devices. Tested on the BlackBerry 9720.
</p>

<table align="center">
  <tr>
    <td align="center"><img src="docs/images/home.jpeg" width="360" alt="MusicTube home screen"><br><sub>Home</sub></td>
    <td align="center"><img src="docs/images/player.jpeg" width="360" alt="MusicTube now playing screen"><br><sub>Now Playing</sub></td>
  </tr>
</table>

MusicTube searches YouTube Music, streams direct AAC audio, and plays it through
the BlackBerry media engine.

**Release 0.39** | **BBOS 7.1** | **BBOS 6.0 experimental** | **480x360**

<p align="center">
  <a href="http://musictube.surge.sh/"><b>Install MusicTube 0.39</b></a><br>
  <sub>Open this on your phone in the native BlackBerry Browser - not Opera Mini.</sub><br>
  <sub>Hosted by <a href="https://surge.sh">Surge.sh</a> - thank you!</sub>
</p>

---

## Highlights

- **Search-first home** with four suggestion chips.
- **Direct AAC playback** via the InnerTube client (`itag 140`, `139` fallback).
- **Custom TLS 1.2 + DoH** with a strict host allowlist.
- **Chunked download, one continuous player** over all parts, so part
  boundaries are not audible.
- **Native-style player** with artwork, progress, touch and D-pad seeking.
- **D-pad and touch volume panel** with `-`/`+` and a level bar.
- **Last 30 songs** stored on-device.
- **Background playback**; reopening the app returns to Now Playing.

## Player controls

| Input | Action |
|---|---|
| Tap a list row | Play that song |
| Tap/drag the progress bar | Seek |
| Tap transport buttons | `prev` / `-10s` / `play/pause` / `+10s` / `next` / `stop` |
| Trackpad Left/Right | Move the selection across the six buttons |
| Trackpad Enter/click | Activate the selected button |
| Trackpad Up | Focus the seek bar |
| Trackpad Up again | Focus the volume panel |
| Left/Right in seek mode | Seek -10s / +10s |
| Left/Right in volume mode | Volume -10% / +10% |
| Trackpad Down | Leave seek or volume mode |
| `-` / `+` in the top bar | Volume -10% / +10% |
| `R` / `F` | Seek -10s / +10s |
| `S` | Toggle seek mode |
| Space | Pause/resume |
| Hardware volume keys | Consumed by BBOS; not delivered to unsigned apps |

## Install

**Open this on the phone in the native BlackBerry Browser - not Opera Mini:**

**http://musictube.surge.sh/**

Direct JAD:

**http://musictube.surge.sh/MusicTube.jad**

Hosted by [Surge.sh](https://surge.sh) over plain HTTP, with the correct
`text/vnd.sun.j2me.app-descriptor` and `application/vnd.rim.cod` MIME types.
Do not switch the URL to HTTPS: BBOS 7.1 cannot negotiate modern TLS.

1. Delete any older MusicTube from the phone.
2. Open the install page or direct JAD link in the native browser.
3. Accept the unsigned-app prompt; the installer fetches all siblings.
4. Launch MusicTube.

The COD files are **not alternatives**. `rapc` splits one app into a main COD
and sibling CODs; the JAD lists every sibling with its size and SHA-1. You need
all of them.

- **USB:** load all `MusicTube*.cod` files with JavaLoader.
- **Archive:** [GitHub release v0.39](https://github.com/graveboot/musictube/releases/tag/v0.39)
  with `MusicTube-0.39-ota.zip` and `MusicTube-0.39-http-hosting.zip`.
- **Local fallback:** serve the unzipped files from a PC:

  ```powershell
  python music-tube\device\serve.py 8000 music-tube\bbapp\dist
  ```

  Phone: `http://<PC-LAN-IP>:8000/cod/MusicTube.jad`.

See [docs/HOSTING.md](docs/HOSTING.md) for why plain HTTP and Surge are used.

## Direct streaming, no middleman

MusicTube streams directly from the phone to the media host. There is **no
remote proxy, relay, VPN, account service or streaming server**. The optional
local `serve.py` is only for OTA installation and diagnostic reports; it never
carries audio.

## How it works

```
Search -> InnerTube resolve -> HTTPS Range fetch
       -> fMP4 to ADTS -> .mta cache parts -> BBOS Player
```

The BBOS media engine does not reliably decode fragmented MP4, so the app
converts to ADTS and writes it as downloaded parts. A single `Player` reads all
parts through one `TrackDataSource`, so crossing a part boundary is just the next
read: no session is stopped or restarted and there is no audible gap. Reads
block while the downloader is behind instead of reporting end-of-media. The
cache is cleaned at stop or end of track.

## Compatibility

| OS | Screen | Status |
|---|---|---|
| **BBOS 7.1** | 480x360 | **Supported** - tested on BlackBerry 9720 |
| **BBOS 6.0** | 480x360 | **Experimental** - shares the 0.38 build; not verified on a BB6 device |
| BBOS 5, BB10, PlayBook, other resolutions | - | Not supported |

The UI is designed for 480x360. Other screen sizes may install but will be
clipped or misaligned.

## Known limitations

- The app is **unsigned** and does not integrate with the native Now Playing
  quick menu. Reopening the app returns to the player.
- The hardware volume keys are consumed by BBOS, so volume is changed from the
  player's top-bar panel or with D-pad focus.
- Seeking works within the parts downloaded so far; a target that has not been
  downloaded yet waits for the producer.
- SABR/poToken streams are not supported; the app uses direct progressive AAC.
- First launch is slower (entropy + DoH + TLS).

## Build

Requirements: JDK 21 (compiler runner), PowerShell, Python 3 + Pillow for icons,
and the BlackBerry Java SDK 7.1. Third-party jars are not committed.

```powershell
$env:RETROTLS_JDK = "C:\path\to\jdk-21"
.\music-tube\bbapp\build-cod.ps1 -PcHost 192.168.1.10
```

Output:

```
music-tube/bbapp/dist/cod/MusicTube.jad
music-tube/bbapp/dist/cod/MusicTube.cod + siblings
```

Full instructions: [docs/BUILD.md](docs/BUILD.md).

## Repository layout

```
music-tube/bbapp/      RIM UI, player, history, assets, build script
music-tube/core/       search, resolve, range fetch, fMP4 -> ADTS
music-tube/device/     OTA serve helper
compat/ fork/          Java 1.4 compatibility + BouncyCastle fork
api/ crypto/ x509/     RetroTLS
core/                  TLS engine / HTTP
tools/fork/            interface-reference fixer
research/artifacts/    third-party jars/SDK go here (not committed)
docs/                  developer and agent documentation
```

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Build](docs/BUILD.md)
- [Playback pipeline](docs/PLAYBACK.md)
- [Testing](docs/TESTING.md)
- [UI and rendering](docs/UI.md)
- [Storage and data](docs/STORAGE.md)
- [Hosting for BBOS OTA](docs/HOSTING.md)
- [Security/TLS](docs/SECURITY.md)
- [Troubleshooting](docs/TROUBLESHOOTING.md)
- [Releasing](docs/RELEASING.md)
- [Notes for developers and coding agents](docs/AGENTS.md)
- [Changelog](CHANGELOG.md)

## Privacy

No account, cookies or OAuth. Diagnostics are optional and go only to the PC
address baked into the build (`-PcHost`); use `-Report $false` for a fully local
build. Reports contain track IDs/titles, hostnames, timings and errors - never
credentials.

## License and credits

GPL-3.0. See [LICENSE](LICENSE) and [NOTICE.md](NOTICE.md).

The streaming model is derived from the GPL-3.0 Metrolist/InnerTubeX concepts.
RetroTLS and the BouncyCastle fork live in this repository.

> The TLS stack is being prepared as a standalone project:
> **graveboot/retrotls** (coming soon).

MusicTube is not affiliated with YouTube, Google, BlackBerry or RIM. All
trademarks belong to their respective owners.



