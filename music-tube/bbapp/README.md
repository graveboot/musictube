# bbapp - RIM UI and player

Entry point: `src/musictube/bb/MusicTubeApp.java`.

## What lives here

```
src/musictube/bb/       screens, player, cache, history, reports, transport
assets/                 launcher icons, control icons, metallic logo source
build-cod.ps1           compile + ProGuard + rapc
make_anchors.py         cacert.pem -> anchors.bin
make_icons.py           logo-source.png -> 80/48/32 RGBA icons
make_controls.py        transport/search icon generator (32x32 output)
```

Build from the repository root:

```powershell
$env:RETROTLS_JDK = "C:\path\to\jdk-21"
.\music-tube\bbapp\build-cod.ps1 -PcHost 192.168.1.10
```

Outputs go to `build/` and `dist/cod/`. Both are gitignored.

Read before changing UI or playback:

- [../../docs/UI.md](../../docs/UI.md)
- [../../docs/PLAYBACK.md](../../docs/PLAYBACK.md)
- [../../docs/STORAGE.md](../../docs/STORAGE.md)
- [../../docs/AGENTS.md](../../docs/AGENTS.md)

## Traps

- Java 1.4 syntax only.
- No signed APIs (`MediaKeyListener` etc.).
- One prefetched Player maximum.
- `.mta` cache parts only.
- Dark screen + main manager; empty `drawFocus`; cap `ListField` in `layout`.
- Icons must stay 32x32 and be drawn at real size, centered.
