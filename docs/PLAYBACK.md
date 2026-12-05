# Playback pipeline

## Source selection

MusicTube asks the VISIONOS InnerTube client for a direct progressive audio URL:

1. `itag 140` - AAC-LC, `audio/mp4; codecs="mp4a.40.2"`, preferred.
2. `itag 139` - lower-bitrate AAC fallback.

SABR/poToken URLs are not used. The BBOS media engine (tested on the 9720)
rejects fragmented MP4 in its media engine, and SABR requires a JavaScript/poToken path that this client does not
implement.

The resolver validates the media URL: HTTPS, port 443, a `*.googlevideo.com`
host, `/videoplayback`, no userinfo. Hosts are also limited by the TLS layer.

## Parts

The response is fetched with HTTP Range requests. `Fmp4ToAdts` parses the MP4
`moof`/`mdat` fragments and writes ADTS frames. Each cache part is capped below
1 MiB because the native player fails on larger inputs.

Parts are written as:

```
file:///store/home/user/musictube/cache/<videoId>.pN.mta
file:///SDCard/musictube/cache/<videoId>.pN.mta   (if store is unavailable)
```

The extension is intentionally **`.mta`**, not `.aac`: the native media library
indexes known audio extensions. The custom `PartDataSource` advertises
`audio/aac`, so the player does not need a media extension.

## Player lifecycle

```
parts[] (paths)  ->  PartDataSource  ->  Player.realize/prefetch/start
```

- The producer runs ahead of playback and keeps at least two parts ready.
- Exactly **one** next part is prefetched as a Player. BBOS supports one extra
  media session; a third concurrent session returns
  `Null Streaming Session Returned`. Do not raise this limit.
- At `END_OF_MEDIA`, the prefetched Player is started; otherwise the next part
  is created.
- `ERROR` is treated as an advance event and logged.
- A generation counter discards resolver/producer work from an older track.

## Duration and progress

`Player.getDuration()` is used when it is non-zero. If the engine reports 0, the
producer counts ADTS frames and computes:

```
durationMs = frames * 1024 * 1000 / sampleRate
```

`positionMs()` = accumulated duration of finished parts + current media time.
The progress bar is track-wide; it never resets per part.

## Seeking

`MusicTubeApp.seekTo(ms)` maps a global track position to a produced part using
the per-part duration table.

- Same part: `Player.setMediaTime(withinMs * 1000)`.
- Different produced part: stops the current/prefetched players, sets
  `playIndex`/`partOffsetMs`, and starts that part with `pendingSeekMs`.
- Past the last produced part: clamps to the end of the last produced part.

Backward seeking can fail if the target part has already been deleted by the
two-back cleanup. Parts are deleted aggressively to keep storage free and to
remove them from the media library. If full-track backward seeking becomes a
requirement, change the deletion policy deliberately and update
[STORAGE.md](STORAGE.md).

## User controls

- Tap/drag the progress bar to seek directly.
- `Up` activates seek mode; `Left/Right` seek +/-10 s; `Down` returns.
- Transport row: prev, -10 s, play/pause, +10 s, next, stop.
- `R`/`F` seek -10/+10 s; `S` toggles seek mode; Space pauses.
- Hardware volume keys are handled by BBOS, not the app.

## Diagnostics

The uploaded log keeps technical lines such as:

```
part 3: 651184 bytes, next offset 1617509
prefetch part 2
playing part 2 (prefetched)
prefetch: one session only (BBOS limit)
```

The on-screen status deliberately shows only user wording (`Playing`,
`Paused`, `Loading...`, `Finished`, `Playback failed`).
