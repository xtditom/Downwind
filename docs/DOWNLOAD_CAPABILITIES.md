# Download capabilities and cross-device qualification

Phase 1.2E.27, December 11, 2026. Nothing here is a release approval.

## What can be downloaded

Streams are copied, never transcoded. A choice appears only when the listing names the source's exact size and expected codec. Video is SDR 8-bit only.

| Video | Heights | Paired audio | Saved as |
| --- | --- | --- | --- |
| H.264 | 144p to 1080p, including 720p60 and 1080p60 | AAC-LC or HE-AAC | MP4 |
| VP9 | 144p to 2160p, including 60 fps | Opus | WebM |
| AV1 | 144p to 2160p, including 60 fps | AAC-LC or HE-AAC | MP4 |

| Audio only | Saved as |
| --- | --- |
| AAC-LC, HE-AAC | M4A |
| Opus (itag 251) | Ogg Opus, `.opus` |

- The screen shows one choice per resolution and frame rate, the most compatible codec this device lists a decoder for (H.264, then VP9, then AV1), plus AAC-LC and Opus audio. **Show all codecs** lists the rest. Each choice shows its download size.
- **This device may not play it** appears when Android lists no decoder for the picture's size and frame rate. It is advice only; the download still works.
- H.264 and AAC file names are unchanged, so downloads kept by the earlier build still resume.

Not offered: HDR and 10-bit video, 4320p, H.264 above 1080p, the premium-bitrate 1080p variants, Opus itags 249 and 250, and dubbed audio tracks.

**Several audio tracks** (owner decision [DEC-26](BACKLOG.md#closed), December 22, 2026). YouTube lists the original and each dub under the same itags. Downwind takes one language for every audio choice: the track marked original, else the default. If neither is marked it offers nothing rather than guess. An audio itag that only another language has is left out. The mark comes from yt-dlp, which reads "original" from the track's English name, so a change in that wording would fall back to the default, which can be a dub. `26.0c.12-alpha.1` offers nothing for such videos ([DEF-14](BACKLOG.md#def--unresolved-defects)).

## Limits

| Limit | Before | Now |
| --- | --- | --- |
| One stream, and the combined inputs | 96 MiB and 112 MiB | 4 GiB |
| Time for one stream | 15 minutes | 2 hours; an unfinished job is kept for Resume |
| Processing and publication | 60 s and 120 s fixed | Grow with size, up to 45 minutes together |
| Wake lock | 45 minutes | 5 hours |
| Free space needed before starting | merge or copy, plus 32 MiB | what remains to download, plus twice the output, plus 64 MiB |

A job needs about three times the file size free at its peak: the kept source streams, the merged file and the copy in Downloads. The old check counted two.

Changes needed for large files:
- FFmpeg progress was capped at 128 KiB in total, which a copy of about a minute would have exceeded. The cap is 32 MiB.
- FFmpeg and FFprobe's largest allocation is 128 MiB, from 32 MiB, because a muxer's packet index grows with duration.
- Progress reaching the screen is limited to ten updates a second, and the publication copy buffer grows with the file (8 to 256 KiB).

The FFmpeg, CPython and OpenSSL builds are unchanged. No dependency was added.

## Realme C25s qualification

RMX3195, Android 13 / API 33, MediaTek Helio G85 (mt6768), `arm64-v8a`, 4 KiB pages, 3.6 GiB RAM, 47 GB free, Android System WebView 160.0.8195.35. The sandbox features the engine requires (isolate termination, heap limit, unlimited evaluation size) are present. Hardware decoders: H.264, HEVC and VP9 up to 3840×2160 at 30 fps; no hardware AV1, software AV1 up to 1080p.

All runs used the `internal` build through the app, except the instrumented tests.

**Committed build (`b70bacb`)**
- Listing of `FaX-uawBMJw`: ten choices through dynamic admission.
- 720p downloaded with the app in the background, with the foreground service and wake lock held.
- `eRsGyueVLvQ` 720p force-stopped with 23,199,568 B kept, then resumed from that offset; 73,564,448 B saved, the size of the earlier export.
- Signed update to yt-dlp 2026.12.06, 144p download and rollback. The 144p file has the same SHA-256 as the Infinix export.
- Audio-only AAC-LC saved on the optimized build (3,560,021 B), which Phase 1.2E.26 had not run.

**This phase's build**, approved videos `aqz-KE-bpKQ` and `eRsGyueVLvQ`

| Run | Result |
| --- | --- |
| `aqz-KE-bpKQ` listing | 42 choices from 40 formats on both engines; Sintel reaches 1440p |
| 2160p60 VP9 + Opus, force-stop, Resume, then Home | Resumed from 206,043,616 B; 1,479,062,209 B saved. Full host decode passed. |
| 1440p60 VP9 + Opus, force-stop during merge, Resume with Wi-Fi off | Finished offline in 13.5 s, 532,088,304 B, no pending entry left. Played in the system video app. |
| 2160p60 again, screen off, locked, forced deep Doze | Saved in 441 s; wake lock released afterwards |
| 1080p60 H.264, 720p60 AV1, Opus | 292,871,119, 80,134,300 and 10,061,450 B saved; the AV1 and Opus files passed a full host decode |
| 2160p60 cancelled after about 24 s | Nothing saved or kept; the space came back |

The screen-off copy of the 2160p60 file had the same size as the first but another SHA-256. WebM output is not byte-reproducible: FFmpeg's muxer writes random track IDs, and two host remuxes of the same fixtures differed in 32 bytes. That copy was removed without being decoded. *(Changed December 13, 2026: muxing is now [bit-exact](ARCHITECTURE.md#saved-files-and-history-integrity).)*

**Offline checks:** 34 JVM tests; `lintDebug` and `lintRelease` each report the same 21 findings; release build, APK content check and 16 KB static check passed. Device tests passed for postprocessing (including new VP9/Opus WebM, AV1/AAC MP4 and Ogg Opus fixtures), publication, coordinator, multistream, progressive transfer and the offline transport and metadata policies. Multistream and the two policy tests ran before the final change to the publication buffer.

**Differences from the Infinix X6837**

| Measure | Infinix | Realme |
| --- | --- | --- |
| Player evaluation, reference video | 1.2 to 1.4 s | 2.3 s, one sample |
| Installed code, `b70bacb` | 36,607 KiB | 36,547 KiB |
| Cold start, `b70bacb` | not measured | 0.46 s, two samples |
| App PSS | not measured | 39 MB idle, 92 to 136 MB during the large download |

- Listings took 7 to 22 s and media arrived at about 4 to 6.5 MB/s. The networks and times differ from the Infinix runs, so these are not a device comparison.
- The ColorOS shell cannot grant runtime permissions or write protected settings. `BackgroundDownloadDeviceTest` therefore fails before it starts, and download throttling was not available.
- One progressive-transfer fixture run hit its 15 s limit on the first Python start after an install, and passed twice when rerun.
- No vendor freezing was seen in the screen-off run. No manufacturer workaround was added.
- YouTube's playability check refused two listings after many in a short time; a later retry succeeded.

**Release APK:** 18,021,753 B unsigned, 11,312 B more than `b70bacb`.

## Infinix regression (Phase 1.2E.28)

`internal` build with the download queue, approved videos.
- `aqz-KE-bpKQ`: 42 choices from 40 formats, as on the Realme. Android lists no decoder here for 1080p60 or 1440p60 AV1, or for 2160p60 VP9 or AV1.
- 1440p60 VP9 + Opus, paused and force-stopped, resumed to 532,088,304 B; 720p60 AV1 saved 80,134,300 B and played in the system video app; Opus saved 10,061,450 B. All three sizes match the Realme.

## Not verified

- A live signature challenge: every admitted player this phase carried `n` only. The log now records the challenge kinds.
- A download over 1.5 GB or one running longer than 8 minutes, an expired media URL during a long job, and the Android 15 time limit on a physical device (it passed on a [translated emulator](RELEASE_ENGINE.md#alpha-compatibility-verification-december-18-2026), December 18, 2026).
- The low-storage refusal on a device.
- Playback of 2160p and Opus files, and AV1 above 720p, in a player on the phone.
- Downloading AV1 above 720p, offline Resume of an Opus audio job, and a 2160p download on the Infinix.
