# Changelog

All notable MusicTube changes, grouped by release. Versions follow the project's
`0.x` scheme. Earlier entries are consolidated where several builds were part of
one UI/storage push.

## 0.34 - stable

- Fixed media playback failing with `media HTTP 302`: the transport now
  preserves the `Location` header and `RangeFetcher` follows up to five media
  redirects while keeping the Range offset.
- Replaced Home's native `ListField` with a custom `TrackListView` that owns
  `selected`/`topRow` and explicitly scrolls the viewport when focus moves.
- Up from the first row leaves the list; down at the last row no longer traps
  focus. Touch outside the list is passed back to the parent.
- Chips now search real queries (`trending music 2026`, `lofi music`, etc.)
  instead of the literal chip label.
- Stable release on `http://musictube.surge.sh/`.

## 0.33 - test build

- First custom `TrackListView` implementation with explicit viewport scrolling,
  touch row selection and a thin scrollbar.
- Deployed to the test mirror for device verification.

## 0.32 - test build (superseded)

- Attempted to fix Home list scrolling by passing the capped height into
  `ListField.layout()`; this did not fix the native viewport behavior and was
  replaced by the custom list in 0.33/0.34.

## 0.31 - stable

- Removed the BBOS 7.1-only `RotationListener` diagnostic, making a BBOS 6.0
  build possible.
- Promoted the BB6-safe build as stable.
- Public plain-HTTP hosting moved to Surge.sh (`http://musictube.surge.sh/`).
- Added the compatibility matrix: BBOS 7.1 supported, BBOS 6.0 experimental,
  other resolutions/OS unsupported.
- GitHub release `v0.31` with JAD, 12 sibling CODs, OTA ZIP and HTTP hosting ZIP.

## 0.30

- New transparent metallic note logo; 80/48/32 RGBA launcher icons.
- Player transport reordered: prev, -10 s, play/pause, +10 s, next, stop.
- D-pad seek mode: Up activates the progress bar, Left/Right seeks +/-10 s, Down
  returns to transport.
- Tap/drag progress-bar seeking.
- Square `SCALE_TO_FILL` artwork instead of a copied crop.
- 32x32 transport/search icons; Next keeps its bar and all glyphs are centered.
- Home list capped so the screen no longer scrolls or draws a white scrollbar.
- Search row centered; placeholder inset; duplicate left magnifier removed.
- No launch auto-search; cached first screen is stable.
- Status text cleaned up (`Playing`, `Paused`, `Loading...`, `Finished`).
- Hardware volume keys left to BBOS; no forced `setLevel(100)`.
- Added GitHub Pages download mirror and release assets.

## 0.25

- Single-session prefetch limit; BBOS rejects a third concurrent media session.
- Seek within the current part and across produced parts.
- Six-button transport prototype and D-pad selection.

## 0.9

- Dark main manager; History list stretched to fill the viewport.
- Status/spinner moved above the list so loading is visible.
- Player view clamped to 480x360, fixing the blank-player height bug.
- One-session prefetch and deferred failure retries; no `Null Streaming Session`
  retry storm.
- User-facing status strings instead of part numbers.

## 0.6-0.8 - storage, UI and diagnostics

- Replaced `.aac` cache parts with hidden `.mta` files and a content-type-aware
  `PartDataSource`, preventing native music-library listings.
- Delete-after-play, two-back cleanup, startup cleanup of both `store` and
  `SDCard`, and legacy `.aac` removal.
- One next Player prefetched; producer downloads/converts further parts ahead.
- Added playback generation guards, stale-producer checks, failed-part cleanup
  and prefetch leak fixes.
- Added 30-song RMS play history and tap-to-play History screen.
- Added cached suggestions, SearchInput, dark Home/History screens, native-style
  player, cover cache, status/spinner and auto-uploaded diagnostic reports.
- Added background playback and reopening directly into Now Playing.

## 0.1-0.5 - foundation

- First end-to-end VISIONOS direct AAC playback (`itag 140`, `139` fallback).
- Fragmented MP4 to ADTS conversion on-device; chunked playback below 1 MiB.
- Custom RetroTLS transport with DoH (`1.1.1.1`) and host allowlist.
- Dark UI iterations, exact logo source, progress bar, auto-next and click-to-play.
- Suggestion cache, custom dark search input, icon controls and full-bleed player.
- Report uploads for start, search, player, play, UI, failure and completion.

## Known limitations

- BBOS 7.1 at 480x360 is the supported target (tested on the 9720).
- BBOS 6.0 at 480x360 is experimental; other resolutions are unsupported.
- One next Player can be prefetched; more causes
  `Null Streaming Session Returned`.
- Backward seeking may fail after a part is deleted by cleanup.
- The app is unsigned and does not integrate with the native Now Playing menu.
- SABR/poToken streams are not supported.
