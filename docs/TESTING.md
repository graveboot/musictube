# Testing

Two layers protect a build.

## Off-device suite (runs on every build)

`music-tube/tests` compiles with the desktop JDK against the classes produced
from `music-tube/core` and runs without a device or emulator. `build-cod.ps1`
calls it after the core modules compile and aborts the build when any assertion
fails.

Run it alone:

```powershell
$env:RETROTLS_JDK = "C:\path\to\jdk-21"
.\music-tube\bbapp\build-cod.ps1 -Report $false
```

The build prints `tests passed: N, failed: 0` before packaging.

What is covered:

| Area | Assertions |
|---|---|
| `PartStream` concatenation | parts are read back byte-for-byte in order, reads never return 0, EOF is -1 |
| `PartStream` seek | seeking into any part, seeking to 0, clamping past the end |
| ADTS alignment | a session started mid-frame advances to the next syncword |
| Download frontier | a read blocks at a part boundary and resumes when the part appears |
| `SeekMath` | part selection at boundaries, byte offsets, clamping, empty and sparse parts |
| `RangeFetcher` | HTTPS 302 follow with the Range header preserved, plain-HTTP redirect refused, 403 maps to `ExpiredUrlException`, a 200 for a non-zero Range is rejected |

The suite is plain Java with a small built-in runner: no JUnit jar, no network,
no device. Each test is a method in `music-tube/tests/src/musictube/tests/TestRunner.java`.

Add a test by writing a static method and calling it from `main`. Use
`check`, `eq(long, long, ...)` and `eq(String, String, ...)`.

## Device checklist (cannot be automated here)

These depend on BBOS media and radio behaviour and still need a real 9720:

1. Install the build and open it. The first screen must be populated with no
   auto-search and no white flash.
2. Play a song through at least three parts. Listen for a pause at each part
   boundary; there must be none.
3. Drag the progress bar to a later point and confirm playback jumps there.
   Repeat with `+10` / `-10`.
4. Tap `-`/`+` in the player top bar and confirm loudness changes. Press Up
   twice, then Left/Right, and confirm the same.
5. Let a song finish and confirm the next queue entry starts, or `Finished`
   appears for the last one.
6. Check the uploaded report for `player ready`, `playing continuous stream`,
   `seek: ... -> part`, `seek ready` and `volume: N`.

The device report is still the fastest way to diagnose a failure: it records
the exact part, byte offset and exception.
