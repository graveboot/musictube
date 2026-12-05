# Architecture

## Layers

```
musictube.bb        RIM UI, player, history, cache, reports, AppConfig
musictube.core      InnerTube resolve/search, range fetch, fMP4->ADTS
retrotls            custom TLS 1.2, DoH, trust anchors, HTTP transport
compat / fork       Java 1.4 compatibility and the BouncyCastle fork
```

The entry point is `musictube.bb.MusicTubeApp.main()`. It creates a
`UiApplication`, builds `HomeScreen`, pushes it and starts a background warm-up
(entropy + DoH + TLS + visitor data).

## Request and playback flow

```
HomeScreen
  -> MusicTubeApp.search(query)
      -> SearchResolver (WEB_REMIX)
  -> MusicTubeApp.playTrack(track, queue, index)
      -> VisionosResolver.resolve(videoId)     (VISIONOS InnerTube client)
      -> ChunkProducer
          -> RangeFetcher.fetchRange(...)      (HTTPS Range via RetroTLS)
          -> Fmp4ToAdts.convertFragments(...)  (ADTS frames)
          -> write part cache (.mta)
      -> PartStream (concatenates parts, music-tube/core)
      -> TrackDataSource (content type audio/aac)
      -> one MMAPI Player for the whole track
      -> PlayerScreen
```

The producer downloads continuously and writes small parts. One Player reads
them in order through PartStream, so a part boundary is just the next read.
Reads block while the producer is behind, which prevents false end-of-media.

## Key classes

| Class | Responsibility |
|---|---|
| `MusicTubeApp` | app lifecycle, TLS setup, resolve/search, producer, playback, seek, volume, reports |
| `HomeScreen` | search input, chips, cached list, status/spinner |
| `PlayerScreen` | native-style dark player, progress, transport, D-pad seek |
| `HistoryScreen` | last-30 list from RMS |
| `PlayHistory` | RMS history add/load/clear |
| `SuggestionCache` | last search results for the stable first screen |
| `VisitorCache` | InnerTube visitor data |
| `RmsSeedStore` | entropy seed persistence |
| `ArtworkLoader` | thumbnail/cover fetch and cache |
| `PartStream` | pure concatenation, boundary waiting and seek over parts |
| `TrackDataSource` | MMAPI `DataSource` binding PartStream to `.mta` files |
| `SeekMath` | maps track time to part, within-part time and byte offset |
| `VisionosResolver` | InnerTube player request, direct AAC URL |
| `SearchResolver` | WEB_REMIX search parsing |
| `RangeFetcher` | HTTP Range fetch loop |
| `Fmp4ToAdts` | fragmented MP4 -> ADTS conversion |

## Threads

- UI/event thread: screens, paint, status, touch/D-pad.
- Playback worker: resolve, producer, player creation.
- Chunk producer thread: network + conversion + writing parts.
- Artwork worker: lowest-priority thumbnails/covers.
- Report thread: HTTPS upload when enabled.
- Player ticker: 500 ms progress refresh.

Do not block the UI thread on network, file cleanup or Player creation. A seek
closes the current player and rebuilds it on a short-lived thread; stop cleanup
also runs off the UI thread.

## Screen model

All three screens are `MainScreen` subclasses (via `DarkScreen` for Home/History).
They use a single dark background on both the screen and its main manager. Rows
are `DarkRow`/`DarkColumn`; controls are custom-painted `Field`s. See
[UI.md](UI.md) for the non-obvious BBOS painting rules.

## Reporting

`build-cod.ps1 -PcHost` bakes the PC address into `AppConfig`. The app uploads
diagnostic reports (`start`, `search`, `player`, `play`, `ui`, `fail`, `done`,
`manual`) to `http://<PC>:port/upload` via `serve.py`. Set `-Report $false` to
disable. Reports contain video IDs, titles, hostnames and timings, never
credentials or cookies.
