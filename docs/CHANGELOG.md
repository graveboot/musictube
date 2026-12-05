# Changelog

## 0.31

- Removed the BBOS 7.1-only `RotationListener` diagnostic for BBOS 6.0
  compatibility.
- Promoted the BB6-safe build as the stable release.
- Surge.sh is now the public plain-HTTP install host.

## 0.30

- New transparent metallic note logo; 80/48/32 RGBA launcher icons.
- Player transport reordered: prev, −10 s, play/pause, +10 s, next, stop.
- D-pad seek mode: Up activates the progress bar, Left/Right seeks ±10 s, Down
  returns to transport.
- Tap/drag progress-bar seeking.
- Square `SCALE_TO_FILL` artwork instead of a copied crop.
- 32x32 transport/search icons; Next keeps its bar and all glyphs are centered.
- Home list capped so the screen no longer scrolls or draws a white scrollbar.
- Search row centered; placeholder inset; duplicate left magnifier removed.
- No launch auto-search; cached first screen is stable.
- Status text cleaned up (`Playing`, `Paused`, `Loading...`, `Finished`).
- Hardware volume keys left to BBOS; no forced `setLevel(100)`.
- Version scheme remains 0.x at owner request.

## 0.25

- Single-session prefetch limit (BBOS rejects a third media session).
- Seek within/current and across produced parts.
- Six-button transport prototype and D-pad selection.

## 0.9

- Dark main manager; History list stretch; status/spinner above list.
- Player view clamped to 480x360 (fixed blank player).
- `prefetch: one session only`; no retry storm.
- User-facing status strings.

## Earlier 0.x

- 0.1 first end-to-end VISIONOS AAC playback.
- Chunked ADTS playback, auto-next, background playback, history, cache and
  report uploads.
- Metallic logo and dark UI iterations.
