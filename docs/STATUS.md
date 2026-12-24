# Development status

**Current checkpoint: refused link checks, complete** (December 22 to 24, 2026; owner-approved investigation, fix and decisions; **verified, committed and pushed; not signed or released**). The previous checkpoint (audio tracks, committed as `34da4bf`) is in the [status history](STATUS_HISTORY.md).

- **Reported:** the three videos still failed in the test copy of `34da4bf`, with "This video is not available here". YouTube had refused the look-ups; the app blamed the video and dropped the reason. The audio-track fix was not involved ([evidence](LIVE_YOUTUBE_COMPATIBILITY.md#post-alpha-refusals-of-public-videos)). **Reliability is not established.**
- **Fixed** ([DEF-15, DEF-16, DEF-17](BACKLOG.md#def--unresolved-defects), [IMP-38](BACKLOG.md#closed), [design](ARCHITECTURE.md#refusals-by-youtube)): a refusal has its own message and code; a refused job or Home link check holds the queue until the user starts or resumes it, and running downloads finish; the latest failure code is kept across restarts ([DEC-27](BACKLOG.md#closed)); the app no longer calls itself unpublished. It still stops at a refusal, including an explicit sign-in demand ([DEC-28](BACKLOG.md#closed)), and does not retry.
- **Checks on the PC:** `check_listing_rules.py` 33 shapes; 425 JVM tests, 0 failures; debug and release builds and lint (0 errors, 15 warnings each); `check_release_apk.py` passes.
- **Checks on the Infinix, December 22:** offline preflight and multistream replay; one real refusal (`watch.login_required`), shown and kept as designed; live checks stopped there.
- **Checks on the Infinix, December 24, offline:** `ConcurrentDownloadsDeviceTest` (8 ran and passed, including the hold; 4 opt-in process-death cases skipped); a throwaway copy with a stand-in listing showed the kept failure and the later-success mark across restarts. Throwaway copies removed; `Download/Downwind` unchanged.
- **Not verified:** the hold set off from the Home screen beside a live queue on a phone (the call is checked in source, the queue's behaviour by the device test), and against a real refusal.
- **Open:** the cause and frequency of refusals ([VG-42](BACKLOG.md#vg--verification-gaps)); temporary rate limiting is not confirmed. The owner saw the Short fail once and succeed on an immediate retry.
- **The installed test copy** holds the December 22 build: it has no Home queue hold and no new wording.
- **Next:** stop before the app updater milestone, which waits for the owner's approval. DEF-14 to DEF-17 and IMP-38 reach Alpha users only with a new release, which is not approved.

---

**The app today** — `arm64-v8a`, Android 10+. The public Alpha is [`26.0c.12-alpha.1`](https://github.com/xtditom/Downwind/releases/tag/v26.0c.12-alpha.1). Up to two downloads can run at once by preference (one by default). Earlier behaviour is otherwise unchanged.
