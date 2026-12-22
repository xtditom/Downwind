# Development status

**Current checkpoint: post-Alpha engine compatibility, complete** (December 22, 2026; owner-approved investigation and fix; **verified on the Infinix, committed and pushed; not released**). The previous checkpoint (first public Alpha) is in the [status history](STATUS_HISTORY.md).

- **Reported:** three videos offered "no formats supported by this build". Videos with dubbed audio tracks lost all audio in Downwind's own filter; all three have several tracks ([DEF-14](BACKLOG.md#def--unresolved-defects), [evidence](LIVE_YOUTUBE_COMPATIBILITY.md#post-alpha-videos-with-several-audio-tracks)).
- **Fix:** one audio track per listing, the original, else the default ([DEC-26](BACKLOG.md#closed)). An engine update cannot deliver it; Alpha users need a new APK.
- **Checks on the PC:** `check_listing_rules.py` passes its 13 shapes, all of which failed before the change; 403 JVM tests, 0 failures; debug and release builds and lint (0 errors, 15 warnings each); `check_release_apk.py` passes.
- **Checks on the Infinix (December 22):** the offline preflight passed; in a separate `internal` copy the three videos listed with the original track (2, 20 and 9 tracks) and the control `aqz-KE-bpKQ` still gave 42 choices. The owner's installation and files were unchanged and the copy was removed.
- **Saved audio:** a 144p download of a Creative Commons video with 21 audio tracks holds the original track, all 6,193 reference packets identical ([evidence](LIVE_YOUTUBE_COMPATIBILITY.md#post-alpha-videos-with-several-audio-tracks)). Limits: [VG-41](BACKLOG.md#vg--verification-gaps).
- **Open:** the Short needed three attempts, the first refused for a redirect ([VG-39](BACKLOG.md#vg--verification-gaps)); a possible false playback warning on vertical video ([VG-40](BACKLOG.md#vg--verification-gaps)).
- **Next:** no milestone is approved. By owner decision (December 22) no new Alpha is published yet; users of `26.0c.12-alpha.1` keep the defect until a release carries the fix.

---

**The app today** — `arm64-v8a`, Android 10+. The public Alpha is [`26.0c.12-alpha.1`](https://github.com/xtditom/Downwind/releases/tag/v26.0c.12-alpha.1). Up to two downloads can run at once by preference (one by default). Earlier behaviour is otherwise unchanged.
