# Releasing

## Version

Current release: **0.34**. Keep the `0.x` scheme unless the owner requests a
different version. Update:

1. `$version` in `music-tube/bbapp/build-cod.ps1`
2. [CHANGELOG.md](../CHANGELOG.md)
3. README version line if the public release changes

## Build

```powershell
$env:RETROTLS_JDK = "C:\path\to\jdk-21"
.\music-tube\bbapp\build-cod.ps1 -PcHost 192.168.1.10
```

Confirm:

- `MusicTube.cod ... OK`
- no `MusicTube.csl` (CSL ABSENT)
- JAD shows the expected `MIDlet-Version`
- sibling COD SHA-1 checks pass

## Device test checklist

1. Delete the old MusicTube on the test device (9720).
2. Install `http://<PC>:8000/cod/MusicTube.jad`.
3. First screen: dark, stable cached list, no double reload, no white scrollbar.
4. Tap a chip: spinner/status visible above the list; results replace the list.
5. Play a track: audio starts; status says `Playing`.
6. Player: square art, centered 32 px icons, elapsed left / total right.
7. D-pad Left/Right moves across prev/-'10/play/+10/next/stop; Up seeks.
8. Tap/drag the progress bar; -+/-10 buttons work.
9. Hardware volume keys change volume (OS-owned).
10. Back while playing keeps audio; reopening lands on Now Playing.
11. History shows the last 30, plays, and clears; bottom is dark.
12. Native music player does not list `.pN` parts.

Read the uploaded `ui`, `player` and `play` reports before tagging.

## Tag and publish

Publish the **JAD plus every sibling COD**. `rapc` splits one app into
`MusicTube.cod` and `MusicTube-1.cod` ... `MusicTube-11.cod`; they are parts of
the same app, not alternative builds. The JAD references each sibling with its
size and SHA-1. Include the OTA ZIP for convenience, but keep the individual
JAD/CODs available for hosting.

```powershell
git tag v0.34
git push origin main --tags
```

Publish the COD/JAD as GitHub release assets if a binary release is wanted.
Do **not** commit `dist/`, `build/`, device uploads, SDK jars or third-party
jars. The RIM SDK is not redistributable.

## Logo/assets

- Master: `music-tube/bbapp/assets/logo-source.png` (transparent metallic note)
- Launcher icons: `icon-80.png`, `icon-48.png`, `icon-32.png`
- Regenerate: `python music-tube\bbapp\make_icons.py`
- Transport icons are 32x32; regenerate with `make_controls.py` only if the
  glyph design changes. `next.png` must keep its bar; otherwise it looks like
  Play.

## Post-release

- Update the changelog with the device-tested result.
- Record known limitations rather than promising them fixed.
- Keep `docs/AGENTS.md` current when architecture or traps change.



