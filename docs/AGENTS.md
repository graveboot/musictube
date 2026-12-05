# Notes for developers and coding agents

Read these first:

1. [ARCHITECTURE.md](ARCHITECTURE.md)
2. [PLAYBACK.md](PLAYBACK.md)
3. [UI.md](UI.md)
4. [STORAGE.md](STORAGE.md)
5. [BUILD.md](BUILD.md)

## Non-negotiable invariants

- **Java 1.4 only.** No generics, for-each, autoboxing, enums, annotations,
  varargs, diamond or multi-catch.
- **Unsigned COD.** Do not add `MediaKeyListener`, `MediaActionHandler`,
  `ApplicationManager` launch APIs or anything that generates `MusicTube.csl`.
- **480x360 target.** The layout is built and tested for the 9720's 480x360
  screen. Other BBOS 7.1 devices/resolutions may need layout changes.
- **One Player per track.** All parts are joined by `PartStream` behind a single
  `TrackDataSource`. Never go back to one Player per part: stopping and starting
  a media session at every part is what caused the audible gaps.
- **`.mta` cache parts.** Never write `.aac` parts back into the media library.
- **Dark every surface.** Screen + main manager + every row/field.
- **No launch auto-search.** Cached rows stay until the user acts.
- **User-facing status only.** Part numbers belong in `line(...)` logs.
- **GPL-3.0.** Keep copyright/license notices.

## File ownership map

| Area | Files |
|---|---|
| App lifecycle/playback | `MusicTubeApp.java` |
| Home/search | `HomeScreen.java`, `SearchBar.java`, `SearchInput.java`, `ChipButton.java` |
| Player | `PlayerScreen.java` |
| History | `HistoryScreen.java`, `PlayHistory.java` |
| Dark helpers | `DarkScreen.java`, `DarkRow.java`, `DarkColumn.java` |
| Images | `ArtworkLoader.java`, `assets/*.png` |
| Media core | `music-tube/core/src/**` (PartStream, SeekMath, RangeFetcher) |
| Tests | `music-tube/tests/src/**` |
| TLS | `api/`, `crypto/`, `x509/`, `core/`, `compat/`, `fork/` |

If a task spans several of these, use separate agents with exclusive file
ownership; do not let two workers edit `MusicTubeApp.java` or `PlayerScreen.java`
at once.

## Common BBOS traps

- `Thread.setDaemon(boolean)` does not exist (CLDC).
- `Screen.onUiEngineDetached` does not exist; only `onUiEngineAttached(boolean)`
  is called (with `false` on detach).
- `FullScreen` has no `addMenuItem`; `MainScreen` does. Keep `DarkScreen`
  extending `MainScreen` if menus are needed.
- `Graphics.drawBitmap(x,y,w,h,bmp,srcX,srcY)` copies a region; it does not
  scale. Use `Bitmap.scaleInto(dst, FILTER_BILINEAR, SCALE_TO_FILL)`.
- A `ListField`'s preferred height does not cap its extent. Override
  `layout()` and `setExtent()`.
- `Manager.setBackground` only covers the manager's extent. Fill and force full
  width.
- `super.paintBackground` can clear to the theme; do not call it after a custom
  fill.
- Custom fields need empty `drawFocus`.
- `Player.getDuration()` may be 0 with a `DataSource`; use the resolver duration.
- `Player.setMediaTime` uses **microseconds**, but BBOS ignores it when the
  stream length is unknown. Seek by rebuilding the player at a part and byte
  offset instead (`SeekMath` + `TrackDataSource`).
- Report uploads are best-effort; never block playback on them.

## Build and verify

```powershell
$env:RETROTLS_JDK = "C:\path\to\jdk-21"
.\music-tube\bbapp\build-cod.ps1 -PcHost 192.168.1.10
```

The build runs `music-tube/tests/run-tests.ps1` before packaging and stops on
any failure. A correct build ends with:

```
tests passed: 90, failed: 0
MusicTube.cod ... OK
CSL ABSENT
MIDlet-Version: 0.x
```

If `rapc` produces `MusicTube.csl`, an API needs RIM signing; remove/replace it.
Check new API signatures with:

```powershell
javap -classpath research\artifacts\bbsdk-7.1\net_rim_api.jar <class>
```

Do not run the build concurrently with another agent editing the same source.

## Device verification

There is no working BBOS simulator for `net.rim.*` apps in this repo. J2ME
emulators cannot load these classes. Test on a BBOS 7.1 device (the 9720 is the
reference device):

1. Build.
2. `python music-tube\device\serve.py 8000 music-tube\bbapp\dist`
3. Install `http://<PC>:8000/cod/MusicTube.jad`.
4. Read the auto-uploaded `ui`/`player`/`play` reports.

Useful evidence lines:

```
ui: home 480x360
ui: list 480x218 ...
player: view 480x360
player ready in 1438 ms
playing continuous stream
seek: 120000 ms -> part 4 +11929 ms, byte 194331
seek ready
```

Do not put device uploads, screenshots, CODs, JARs or the RIM SDK into git.

## Adding a screen

1. Extend `DarkScreen` and set the dark main-manager background.
2. Use `DarkRow`/`DarkColumn` for rows.
3. Custom-paint fields; empty `paintBackground`/`drawFocus`.
4. Keep 44/22/44/32/54 px Home metrics unless you re-check the 360 px budget.
5. Add the menu item only on a `MainScreen` subclass.
6. Add a `uiLine` diagnostic where layout is non-obvious.

## Adding a data store

- Follow the defensive RMS pattern in `PlayHistory`/`SuggestionCache`.
- One record, `\u0001` fields, `\n` rows, max size, catch every exception.
- Never store audio in RMS.
- Document the store in [STORAGE.md](STORAGE.md).

## Versioning

Update `$version` in `music-tube/bbapp/build-cod.ps1` and
[CHANGELOG.md](../CHANGELOG.md). Keep the `0.x` scheme unless the owner asks
otherwise. Current: `0.39`.

## Before committing

- No `build/`, `dist/`, `research/artifacts/*.jar`, `music-tube/device/uploads/`.
- No credentials, signed URLs, device PINs or personal screenshots.
- No changes to generated assets unless `make_icons.py`/`make_controls.py` was
  also updated.
- Update docs when behavior changes.



