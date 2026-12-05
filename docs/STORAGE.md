# Storage and data

## Audio cache

Preferred roots, in order:

```
file:///store/home/user/musictube/cache/
file:///SDCard/musictube/cache/
```

- Parts: `<videoId>.pN.mta` (non-media extension).
- The `cache/` directory and files are marked hidden where supported.
- `.mta` avoids the native media library, which indexes known audio extensions
  (`.aac`, `.mp3`, ...).
- `PartDataSource` tells MMAPI the content is `audio/aac`; the extension is not
  used for decoding.

## Cleanup lifecycle

- After a part has finished and the player has moved on, the part two positions
  back is deleted.
- On `stopPlayback`/track change/end of queue, all parts for the track are
  deleted.
- At launch, both store and SDCard `musictube/` roots are cleaned, including the
  old leaked `<id>.pN.aac` files.
- `ensureDir()` also cleans the selected cache before a new producer starts.
- The producer may be two or more parts ahead; exactly one next part is held as
  a prefetched Player.

Deleting parts two-back keeps storage bounded but makes backward seeking across
deleted parts impossible. See [PLAYBACK.md](PLAYBACK.md).

## RMS stores

| Store | Contents | Limit |
|---|---|---|
| `musictube.suggestions` | last search results for the first screen | 20 tracks |
| `musictube.history` | last played tracks, newest first, deduped by video ID | 30 tracks |
| visitor cache | InnerTube `visitorData` | one record |
| RmsSeedStore | entropy seed material | implementation-defined |

History stores text metadata and image URLs only; it never stores audio files.
Clearing History deletes the history record store, not the audio cache.

## First launch

- `SuggestionCache.load()` returns up to 20 cached tracks. If the store is
  empty, four built-in suggestions are returned so the first screen is not
  blank. These are placeholders, not history.
- No network search starts automatically. The list stays stable until the user
  acts.
- The audio cache is created lazily on the first playback.

## Storage errors

BBOS reports free-space failures as:

```
java.io.IOException: net.rim.device.api.io.file.FileIOException:
There is not enough free memory on the file system to complete this action
```

Causes and fixes:

- leaked old `.aac` parts -> launch cleanup and `.mta` conversion
- too many parts alive -> two-back deletion and one prefetched Player
- SD card removed/full -> the app falls back to `store`; free space or reinsert
- failed cleanup of a missing root -> logged as `cleanup failed`, harmless

## Media library visibility

If the native music player shows `<id>.p1`, an old `.aac` file is still present.
Install the current build once and let it launch; the startup cleanup removes
legacy files from both roots. New parts never use `.aac`.
