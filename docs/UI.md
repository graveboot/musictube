# UI and rendering

## Target

- BBOS 7.1 devices; `480x360`, tested on the BlackBerry 9720
- Fixed natural orientation; the display reports `480x360 orientation=16`
- Java 1.4 / CLDC 1.1 UI APIs
- No native theme library for a full dark app; everything is custom-painted

## Colors

| Token | Value |
|---|---|
| `DarkScreen.DARK` / background | `0x0B0B10` |
| Player background | `0x141418` |
| Top strip | `0x101014` |
| Panel / button | `0x1A1A24` |
| Border | `0x33333F` |
| Accent / selected | `0xE50914` |
| Primary text | `0xFFFFFF` |
| Muted text | `0xA8A8B4` |
| Dim text | `0x8A8A96` |
| Progress track | `0x2A2A36` |

## BBOS painting rules (important)

1. A `Screen` has a **main manager**. Set both the screen background and
   `getMainManager().setBackground(...)` to dark. This removes white margins and
   the History bottom strip.
2. `Manager.setBackground` covers only the manager's own extent. If a row is
   narrower than the screen, the parent shows through. `DarkRow`/`DarkColumn`
   override `getPreferredWidth()` to the display and fill their full bounds.
3. Do **not** call `super.paintBackground(g)` after a custom fill; the theme can
   clear back to white.
4. Override `paintBackground` (and optionally `paint` with a full fill before
   `super.paint`) on custom screens/managers. Never fill after `super.paint` or
   children are covered.
5. Custom fields must override `paintBackground()` as empty and `drawFocus()` as
   empty, or the theme draws white/blue focus boxes.
6. `ListField.getPreferredHeight()` alone does **not** cap a list. Override
   `layout()`, call `super.layout()`, then `setExtent(width, maxHeight)`. The
   Home list is capped to 218 px so the screen never scrolls and no white OS
   scrollbar appears.
7. `Graphics.drawBitmap(x,y,w,h,bitmap,srcX,srcY)` **copies** a `w x h` region;
   it does not scale. Use `Bitmap.scaleInto(dst, FILTER_BILINEAR, SCALE_TO_FILL)`
   for artwork. Transport icons are 32x32 and are drawn at their real size,
   centered.
8. `Thread.setDaemon` does not exist on CLDC. `Screen.onUiEngineDetached` does
   not exist either; use `onUiEngineAttached(false)`.

## Home screen

Order, top to bottom:

1. Header: 44 px, MusicTube wordmark + red underline.
2. Status row: 22 px, spinner + user-facing status. It must stay here; putting
   it below the list pushed it off the 360 px screen.
3. Search row: 44 px, centered. Input 410 px + search button 44 px.
4. Chips: 32 px, four equal chips (`Top hits`, `Trending`, `Lo-fi`, `Chill`).
5. List: 54 px rows, capped to 218 px.

The first frame is filled synchronously from `SuggestionCache`. There is **no
launch auto-search**; a chip, Enter or the search button starts a search. This
avoids the old cached-list -> network-list double reload.

## Search input

`SearchInput` is a custom `Field`, not an `EditField`:

- no "Empty" label, no stock caret/blue focus block
- placeholder at x=12, tail-scrolls for long text
- Enter submits
- click/touch consumes the event and focuses the field instead of opening the
  options menu

## Player screen

At `480x360`:

| Element | Geometry |
|---|---|
| Top strip | y 0..29, MusicTube + accent |
| Artwork | 210x210 at x=20, y=75 (square `SCALE_TO_FILL` crop) |
| Metadata | x=250: title, artist, `Track X of Y` |
| Progress | x=250..460, y=244, 5 px + elapsed left / total right |
| Seek hint | y~266 |
| Transport | six 40 px buttons, x=100..380, y=288 |

Transport order:

```
prev  -10  play/pause  +10  next  stop
```

- Left/Right moves the red selection across the six.
- Enter/trackball click activates it.
- Up enters seek mode: the bar gets a white outline + red thumb; Left/Right seek
  +/-10 s.
- Down leaves seek mode.
- Tap/drag the bar seeks directly.
- The cover is cached per URL as a 210x210 bitmap.

## History screen

- Header 36 px, optional empty-state 100 px, stretched dark list, status 22 px.
- The list claims the full remaining viewport even with one row, so the bottom
  is never white.
- Rows: 46x46 thumbnail, title, artist, duration; red left bar when selected.
- Last 30 songs, newest first, RMS-backed.

## Text and status

On-screen status is user-facing only: `Playing`, `Paused`, `Loading...`,
`Finished`, `Playback failed`, `Stopped`, `Volume N%`. Part numbers and timing
details stay in the uploaded log.
