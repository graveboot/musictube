# Troubleshooting

Use the uploaded device reports first. They are written on the PC by
`serve.py`; check the upload directory for:

```
musictube-app-ui-*.txt
musictube-app-player-*.txt
musictube-app-play-*.txt

musictube-app-fail-*.txt
```

## White areas

| Symptom | Cause | Fix |
|---|---|---|
| White strip beside search/chips | parent manager/main manager is white | dark background on screen + `getMainManager()`; full-width `DarkRow` |
| White bottom on History | ListField only as tall as its rows | stretch list to remaining viewport |
| White focus box | stock `drawFocus` | empty `drawFocus` on custom fields |
| White OS scrollbar | list taller than screen (e.g. `480x1080`) | cap `ListField.layout()` with `setExtent` |
| White player strip | spacer manager in old layout | one full-screen painted view; no spacer |

Check the `ui` report for field sizes. `ui: list 480x1080` is the old scrollbar
bug; the capped list should be around 216-218 px.

## Blank player

Check:

```
player: view 480x360
```

If the view height is `1073741823`, the layout was not clamped. `NowPlayingView`
must clamp to `Display.getWidth()/getHeight()`. If it is blank at 480x360, read
the `player paint:` log line emitted by the paint catch.

## No spinner while searching

The status/spinner row must be **above** the list. The old bottom row was below
the 360 px screen. Check `ui: field1` for a ~22 px status row.

## List reloads twice on launch

There must be no automatic `startSearch("top hits 2026")` in `HomeScreen`.
Cached rows are shown synchronously; only a chip/Enter/search button triggers a
network search. The `ui` report should show the cached track count, not a search
immediately after.

## Pause at every part boundary

The app must have exactly one Player for the whole track. If a pause returns at
part boundaries, check that `MusicTubeApp` builds one `TrackDataSource` and
never creates a Player per part. The log should show `playing continuous
stream`, not `playing part N`.

## Not enough file system memory

```
FileIOException: There is not enough free memory on the file system
```

- Ensure the launch cleanup ran (`cleanup: N files`).
- Install the current build so old `.aac` parts are removed.
- Free space on `store` or insert/free the SD card.
- Do not increase the number of live parts/players.

## Certificate rejected / TLS failures

- Fix the device date/time first; a wrong clock rejects valid certificates.
- Check `anchors: 118 loaded 118`; a mismatch means a root was rejected.
- DoH prewarm is slow the first time (~5-10 s); later runs are cached.
- Read the TLS category in the report (`certificate rejected`, `path invalid`,
  `time`, `hostname`).

## No audio

- Check the resolver chose `itag 140`/`139` and a `googlevideo` host.
- Check parts are being written and `playing part N` appears.
- If `TrackDataSource` fails, read the `FAIL` line in the report.
- Streaming SABR/poToken URLs are intentionally unsupported.

## Volume

BBOS consumes the hardware volume keys before an unsigned app sees them, so they
do not change MusicTube audio. Use the player's top-bar `-`/`+` panel by touch,
or press Up twice to focus the panel and use Left/Right. Every change is logged
as `volume: N`.

## Seeking

- Tap/drag the progress bar, or press Up then Left/Right.
- A seek rebuilds the player at the target part and byte offset and logs
  `seek: N ms -> part P +M ms, byte B`. Success adds `seek ready`; failure adds
  `seek failed:`.
- Targets past the downloaded data clamp to the end of the last part.

## Orientation looks sideways in photos

The BBOS 7.1 UI on the 9720 is 480x360. Photos taken while holding the phone
sideways show the UI rotated; this is the same for the native player. The app
does not rotate to a portrait layout.

## Clearing state

- History: Home menu -> History -> Clear history.
- Search cache: clear the `musictube.suggestions` record store (or uninstall).
- Audio cache: launch the app; startup cleanup removes both roots. On the PC,
  remove leftover files manually only when the app is not running.
