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
indexes known audio extensions. The custom `TrackDataSource` advertises
`audio/aac`, so the player does not need a media extension.

## Player lifecycle

```
parts[] (names) -> PartStream (music-tube/core) -> TrackDataSource -> Player
```

- Every downloaded part is appended to one continuous ADTS byte stream.
- Exactly **one** Player exists for the whole track. A part boundary is just the
  next `read()`, so no media session is stopped or restarted and there is no
  audible gap.
- Reads block while the producer is behind, so a temporary download gap is not
  reported as end-of-media.
- `END_OF_MEDIA` therefore means the whole song finished; the app then advances
  to the next queue entry or stops.
- A generation counter discards resolver/producer work from an older track.

## Duration and progress

`durationMs()` prefers the duration reported by the resolver. `positionMs()` is
`seekBaseMs + Player.getMediaTime()`. `seekBaseMs` is 0 for a normal start and
the requested time for a session rebuilt by a seek.

## Seeking

BBOS ignores `Player.setMediaTime` on a stream whose total length is unknown, so
seeking does not rely on it.

1. `SeekMath.locate()` walks the produced parts and returns the part containing
   the target time, the time already elapsed in that part, and a byte offset
   estimated from that part's size and decoded duration.
2. The current player is closed.
3. `TrackDataSource` opens that part at that byte offset and `PartStream` scans
   forward to the next ADTS syncword, so decoding starts on a frame boundary.
4. The new player reads that part and every later part continuously.
5. `seekBaseMs` is set to the requested time so the progress bar and total
   duration stay track-wide.

Targets beyond the produced data clamp to the end of the last produced part.
Parts are kept until stop or end of track, so backward seeking inside the
current track is always possible.

## User controls

- Tap/drag the progress bar to seek directly.
- `Up` focuses the seek bar; `Up` again focuses the volume panel.
- In seek mode `Left/Right` seek +/-10 s.
- In volume mode `Left/Right` change the volume by 10; `-`/`+` in the top bar
  work by touch.
- `Down` leaves volume, then seek, then returns to the transport row.
- Transport row: prev, -10 s, play/pause, +10 s, next, stop.
- `R`/`F` seek -10/+10 s; `S` toggles seek mode; Space pauses.
- Hardware volume keys are consumed by BBOS and never reach an unsigned app.

## Diagnostics

The uploaded log keeps technical lines such as:

```
part 3: 651184 bytes, 39938 ms, next offset 1617509
player ready in 1438 ms
playing continuous stream
seek: 120000 ms -> part 4 +11929 ms, byte 194331
seek ready
volume: 70
end of media
```

The on-screen status deliberately shows only user wording (`Playing`,
`Paused`, `Seeking...`, `Loading...`, `Finished`, `Playback failed`).
