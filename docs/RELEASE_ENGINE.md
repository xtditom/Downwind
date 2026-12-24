# Release build and engine

First assessed in Phase 1.2E.24. Updated in 1.2E.25, in 1.2E.26, when the `release` build gained the engine, and in 1.2E.27 (all on December 11, 2026). Nothing here is a release approval. The first public Alpha was published on December 18, 2026 and the second on December 24 ([STATUS](STATUS.md)).

## State

`release` is now the downloader: ARM64 only, app-wide R8, the engine from [src/engine](../app/src/engine) and the UI and manifest from [src/release](../app/src/release). It packages no JavaScript engine, probe, fixture or diagnostic mode. `:app:assembleRelease` produces an **unsigned** APK. The `internal` build type is the same build signed with the local debug key, for test devices.

Debug keeps the placeholder UI, the probes and the reference runtimes.

## Open blockers

Status, priority and target of each row are tracked in the [BACKLOG](BACKLOG.md#rb--release-blockers) (`RB-01` to `RB-10`). This table keeps the technical wording.

| Blocker | State |
| --- | --- |
| Release signing | The permanent key exists (created by the owner, December 18, 2026; [RELEASE_SIGNING](RELEASE_SIGNING.md)). The first release APK was signed and verified on December 18, 2026 ([closed](BACKLOG.md#closed): RB-01). |
| Licenses and notices | GPL-3.0-or-later chosen, `LICENSE` added, notices bundled (the libraries built into CPython added December 18, 2026) and a desk review written ([THIRD_PARTY_NOTICES](../THIRD_PARTY_NOTICES.md)); it is not legal advice. FFmpeg source ships as a release asset and the full GPL-3.0 text ships in the APK and beside it. The owner approved the review, this arrangement, the Licenses page wording and the logo wording on December 18, 2026 ([closed](BACKLOG.md#closed): RB-02, RB-03). Re-run the review after any dependency or pin change. |
| Android 10 with the real engine | Static API-29 check only; never run on an ARM64 Android 10 device. Accepted for the Alpha, required before Beta (RB-04). |
| 16 KB page size | Static check and a translated emulator with emulated 16 KB pages; no real 16 KB run. Accepted for the Alpha, required before Beta (RB-05, [December 18 results](#alpha-compatibility-verification-december-18-2026)). |
| Android 14 and later | Passed on a translated Android 17 emulator. Android 14 to 16 and physical devices not run (RB-06). |
| Android 17 (the target SDK) | CPython's writable extension modules loaded on a translated Android 17 emulator. A physical ARM64 device not run (RB-07). Android's [read-only rule](https://developer.android.com/about/versions/17/behavior-changes-17) names only `System.load()`. |
| Product UI | The experience structure with system, light and dark themes (1.2E.30A, [design system](DESIGN_SYSTEM.md)). 1.2E.30C added the AeroFlow identity, OLED and accessibility basics as the **UI/UX foundation**; it is not a final visual design. Open: owner-led visual refinement, a TalkBack pass, the Realme run and the rest of the accessibility pass (roadmap 1.4). |
| Reproducibility | Two clean release builds were not compared. It was [scheduled](ROADMAP.md) before public release and is still open: the first public Alpha was published without it. Rebuilds of the four CI archives are not proven byte-identical either. |
| Build inputs | The pinned archives, wheels and fixtures under `.native-work/` are untracked, inventoried with digests and provenance ([build inputs](BUILD_INPUTS.md)) and checked and restored by a tool. The owner reports a copy in Google Drive. **Still open:** a restore from that copy has not been checked (VG-25), no fresh-clone build has run, the four CI archives cannot be rebuilt identically, public builders have no path to them yet, and CI does not build the APK. It was [scheduled](ROADMAP.md) before public release and is still open. |

Smaller known items:
- The Python files are copied over the earlier copy on first use, and nothing is deleted. Files removed by an app update stay, and a CPython version change would leave the old directory behind.
- `libdownwind_python_probe.so` is the production JNI bridge despite its name.
- R8 keeps names but drops nesting information, so log labels read `DownloadOutcome$Saved` instead of `Saved`.

## Versioning

Owner-approved December 15, 2026. A release has one **name** for people and one **code** for Android, both set in [gradle.properties](../gradle.properties) (`downwindVersionName`, `downwindVersionCode`) and read by `app/build.gradle.kts`. Nothing else restates them.

- **Name:** `YY.MM.DD-stage.revision`. The year is decimal (two digits), the month and day are two-digit lowercase **hexadecimal**, the stage is `alpha`, `beta`, `rc` or `stable`, and the revision is decimal and starts at 1 for each date and stage. December 15, 2026 is `26.0c.0f-alpha.1`. The first public Alpha uses the real release date, set on the day of release; the value in `gradle.properties` is a candidate until then. [`ReleaseVersion`](../app/src/engine/kotlin/me/ditom/downwind/presentation/ReleaseVersion.kt) writes and reads the name; a JVM test pins the examples and checks that the build's own name parses.
- **Code:** a plain integer that only increases. Never lower it and never reuse a value, because Android installs an update only when the code is higher and **compares nothing else**. The code is 2 for the first public Alpha, above the 1 of every earlier internal build, and 3 for the second, `26.0c.18-alpha.1`. Increase it by one for every build that leaves the machine.
- **Never order releases by name:** hexadecimal months and days do not sort like decimals (`0a` is October, `0c` December), and the stage word is not ordered by text. The name is also not SemVer.
- **Where it appears:** the About page (name, code, stage and the release date read from the name, in the person's own date format), the Support report, the APK file name `Downwind-<name>-arm64-v8a.apk`, the Git tag `v<name>`, the release notes and the CHANGELOG heading. The `internal` build adds the suffix `-internal` to the name (the date still parses).
- **Update check** ([app updates](ARCHITECTURE.md#app-updates)): each release attaches `release-manifest.json` (schema 2: name, code, date, stage, APK name, size and SHA-256, signer certificate SHA-256, minimum Android version, ABI and the notes the app shows), written by [New-ReleaseManifest.ps1](../tools/release/New-ReleaseManifest.ps1). The app compares **codes** only. `26.0c.12-alpha.1` published the earlier format and does not check, so its users install the next version by hand.

## Bundled icons

Material Symbols, outlined, 24 px: `home`, `download`, `content_paste` and `close`. Source: `symbols/android/` in [google/material-design-icons](https://github.com/google/material-design-icons) at `10ecc14790612ca8fd164e3f4ffe9c16fc50d5b7`, Copyright Google LLC, Apache License 2.0. The only change is the removed `android:tint` attribute. They are in [app/src/release/res/drawable](../app/src/release/res/drawable) and were added in 1.2E.29; 1.2E.30A removed `history` and `settings`.

The logo is supplied by the project owner; the originals are kept untouched in [branding/source](../branding/source) and the derived launcher and Extras resources, with digests, come from [tools/branding](../tools/branding/README.md). The artwork is not redrawn. **Provenance (owner statement):** the logo was generated with an AI image tool from the owner's own concept. The owner keeps the details of the design process privately; they are deliberately **not published** here. **Usage rights, checked December 16, 2026 against the provider's current published terms:** the provider states that it does not claim ownership of content generated for the user (the owner holds the reference to the terms that applied; the provider is not named here), and its prohibited-use policy only forbids deceptively claiming that generated content was made solely by a person, which the project does not do. **Copyright caveat:** purely AI-generated material may not be protected by copyright; the US Copyright Office's January 29, 2025 report (Part 2, [copyright.gov/ai](https://www.copyright.gov/ai/)) finds that prompts alone do not give authorship. The project therefore makes **no copyright or license claim** for the logo and keeps the name and logo **separate from the GPL-3.0-or-later software license**. This separation must never restrict the GPL: modifying, building and redistributing the software and its source stay fully permitted, and a fork may simply replace the logo files. The files carry no embedded generator metadata (no PNG text, EXIF or content-credential chunks). The owner approved the final wording on December 18, 2026 ([RB-03](BACKLOG.md#closed)); a decision on how forks may use the name and logo is a later, separate step.

The other drawables there (`ic_back`, `ic_expand`, `ic_extras` and the four `ic_status_*`) are provisional shapes drawn for Downwind in 1.2E.30A.

## Manrope font

Bundled in 1.2E.30C Stage 2 for headings, the wordmark and labels; the body text uses the system font.

| Item | Record |
| --- | --- |
| Source | [google/fonts](https://github.com/google/fonts), commit `b31870aff700ab7a1d74fa0c6887d95beb9e0037`, `ofl/manrope/Manrope[wght].ttf` (git blob `75274da5…` matches the GitHub listing), SHA-256 `3ae11c49db0455a3cc33e37d380f20fdb8c7f8b41dc07625c177e3d87a9d6ae6`. METADATA.pb names the designer Mikhail Sharanda, upstream [googlefonts/manrope](https://github.com/googlefonts/manrope), weight axis 200 to 800. |
| Licence | SIL Open Font License 1.1, "Copyright 2018 The Manrope Project Authors". The text declares **no Reserved Font Name**, so a subset may keep the name. SHA-256 of OFL.txt `58172e0c0fac2cda8a37b348164bb55e44b0e69051e557e92b1d3f6910141f7b`; the unchanged text is in the APK at `assets/licenses/Manrope-OFL.txt`. The font is not sold on its own. |
| Modification | Subset with fonttools to Basic Latin, Latin-1 and a few punctuation marks; weight axis and the name table (copyright, licence) kept. 57,292 bytes, SHA-256 `cc8eadb5554dc68f1b67deac6ee65305311fa0b5f2d5fd960412b595c8b618c9`, reproducible with [prepare_font.py](../tools/branding/prepare_font.py). |
| Gap | The authenticity of the upstream file rests on the repository commit and the hashes above; no signature exists. The in-app Licenses page (Stage 4) shows this notice. This is a review of the terms as read, not legal advice. |

## Size

ARM64, same sources and assets, Infinix X6837. "Unoptimized" is the same build with R8 turned off.

| Measure | Unoptimized | Release | Change |
| --- | --- | --- | --- |
| APK, unsigned | 39,616,893 B | 18,010,441 B | −54.5% |
| APK, debug-key signed | 39,688,428 B | 18,079,772 B | −54.4% |
| Installed code directory (`du -sk`) | 57,727 KiB | 36,607 KiB | −36.6% |
| — `lib/arm64` | 18,920 KiB | 18,920 KiB | 0 |
| Dex in APK | 23,463,440 B | 2,263,004 B | −90% |

- Native code is about 7.7 MB and assets about 7.8 MB of the release APK.
- On first use the app also writes 28,221,177 B of Python files into private storage. This is not part of the code directory.
- Before this phase the `release` build optimized only `androidx` and `kotlin` packages. With the engine added, that setting measured 20,571,872 B (before the test modules below were removed).
- R8 does not rename (`-dontobfuscate`). Renaming saved about 0.28 MB and made logs and stack traces unreadable, in a public project with no crash reporting.
- 14 CPython test extension modules were removed from engine builds: −297,770 B.
- Alpha stabilization (December 15, 2026, [IMP-33](BACKLOG.md#closed)): the OpenSSL libraries are packaged without their symbol table in `release` and `internal` (debug keeps the verified bytes), and `pydoc_data` and `config-3.14-*` are not packaged. Release APK 19,511,279 B to 19,015,056 B; installed `lib/arm64` 18,920 to 17,852 KiB; first-run Python data 28.22 to 27.33 MB. The packaged OpenSSL files therefore differ in hash from the pinned input by design; their loaded image is identical (only the ELF header's section-table fields differ) and the dynamic symbols, SONAME, NEEDED, RELRO and BIND_NOW match. The importable standard library and every extension module stay in place: an engine update may import more.

## R8 and JNI

[Keep rules](../app/src/main/keepRules/rules.keep). The first app-wide R8 build succeeded and had **no** `evaluate` or `poll` method: only native code calls them, so R8 removed both. Rules for implementing classes alone did not help; the interface methods need their own. Run this on every release candidate:

```powershell
python tools/diagnostics/check_release_apk.py app/build/outputs/apk/release/app-release-unsigned.apk <sdk>\build-tools\36.0.0\dexdump.exe
pwsh tools/native-build/Test-ApkAlignment.ps1 app/build/outputs/apk/release/app-release-unsigned.apk
```

## 16 KB page size (static)

[`Test-ApkAlignment.ps1`](../tools/native-build/Test-ApkAlignment.ps1) passed on the release APK: `zipalign -c -P 16` and 67 ELF files with 16 KB-compatible LOAD segments. Earlier runs checked only `lib/`. It now also checks the CPython extension modules under `assets/`, which the app loads at runtime. WebView's own libraries are not covered.

## Dependency verification

Gradle now verifies every plugin and library it resolves ([metadata](../gradle/verification-metadata.xml), [keyring](../gradle/verification-keyring.keys)).

- Signed artifacts, including `javascriptengine` 1.1.1, must be signed by a key committed for their group. Key servers are disabled.
- 87 unsigned artifacts are pinned by SHA-256. All matched a second download: 80 from Google Maven, 6 from Google's mirror of Maven Central and 1 from the plugin portal.
- A tamper test, with one checksum changed and the `javascriptengine` key trust removed, failed the build.
- The Gradle distribution checksum matches the published value. The wrapper JAR is the unmodified, published Gradle 9.1.0 wrapper, kept from project creation.

**Limits.** The keys came from public key servers when the metadata was generated; their ownership was not confirmed with publishers. A second Google Maven download is the same channel as the first. Only Windows builds were resolved. `connectedAndroidTest` tooling and IDE-only artifacts, other than sources and Javadoc, are not recorded and would fail until added.

**After changing a dependency:**

```powershell
.\gradlew.bat --write-verification-metadata pgp,sha256 --export-keys :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease :app:assembleInternal :app:testDebugUnitTest :app:lintDebug :app:lintRelease
python tools/diagnostics/check_dependency_checksums.py gradle/verification-metadata.xml
```

Review the diff, especially new trusted keys, and delete the binary `verification-keyring.gpg` that Gradle also writes.

## Android compatibility (Phase 1.2E.26)

| Environment | What ran | Result |
| --- | --- | --- |
| Infinix X6837, API 33, ARM64, 4 KiB, WebView 160 | The release APK, signed with the debug key | **Runtime verified.** See below. |
| Official AOSP emulator, API 29, x86_64, WebView 74.0.3729.185 | The release APK with its ARM64 libraries removed, signed with the debug key | **Real refusal verified.** A listing failed in 8 ms with "Downwind needs an up-to-date Android System WebView", and an engine update was refused with "Update Android System WebView, then try again. Nothing changed." No crash. |
| ARM64 engine on API 29 | — | **Not run.** The x86_64 host cannot run ARM64 images, API 29 images have no ARM translation, and no API 29 phone was available. |
| 16 KB device | — | **Not run.** Static alignment only. |

The emulator test shows the Java and Kotlin code, the manifest and the WebView check on Android 10. It says nothing about the native libraries there.

**Live release run** with the approved reference `FaX-uawBMJw`:
- Listing (reviewed player record), ten options.
- 720p downloaded while the app was in the background with its foreground notification: 18,829,201 B, byte-identical to the earlier verified export.
- Force-stop mid-download, **Resume**: 5,636,064 B kept; the saved file was byte-identical.
- Cancel mid-download: nothing saved or kept.
- Update to yt-dlp 2026.12.06 through the new [known-answer check](ENGINE_UPDATES.md#engine-updates); the check ran once more after a reinstall and not on the next listing.
- 144p on 2026.12.06: 5,111,115 B, byte-identical. Rollback to the bundled engine. No crash.

Audio-only saving was not run in this phase. Phase 1.2E.27 ran it, and repeated the live checks on a Realme C25s ([results](DOWNLOAD_CAPABILITIES.md#realme-c25s-qualification)). The sizes above predate that phase's 11 KB increase.

## Alpha compatibility verification (December 18, 2026)

Owner-approved plan. Three levels of evidence, never interchangeable: **static** (the files were inspected), **translated ARM64 emulator** (an x86_64 host runs the ARM64 code through Google's translation layer) and **physical ARM64 device**. **This round ran nothing on a physical device.** The results below are for one Android version and one emulator; they say nothing about other versions, devices or vendors.

**Builds.** Release candidate: the debug-signed rehearsal APK `26.0c.0f-alpha.1` (SHA-256 `443cefc9…26ff`, R8; app sources unchanged since commit `0517388`). Device tests: the debug build of the same sources.

**Emulator.** Android 17 (API 37.0) Google APIs x86_64 image with 16 KB page size, revision 8 (`userdebug`), emulator 37.3.10, WebView 145.0.7632.218, 3 GB RAM, 4 cores, `libndk_translation`.

**16 KB setting.** Google's [Android 17 procedure](https://developer.android.com/guide/practices/page-sizes) to force compatibility mode off: `bionic.linker.16kb.app_compat.enabled fatal` and `pm.16kb.app_compat.disabled true`; the app was installed after setting them. The engine process was told 16384 (`AT_PAGESZ`), and every app mapping started on a 16 KB boundary, but every mapping reported `KernelPageSize: 4 kB` and the kernel command line has `page_shift=14`: the image **emulates** 16 KB over a 4 KB x86_64 kernel. This exercises alignment and page-size assumptions; it is not a genuine 16 KB run.

| Check | Level | Result |
| --- | --- | --- |
| [`check_native_api_level.py`](../tools/diagnostics/check_native_api_level.py) on the release APK | Static | 67 ELF files: no library, symbol or symbol version newer than API 29, no `DT_RELR`, ident notes at most 29. Five weak symbols are absent at 29 and resolve to null (four `ZSTD_trace_*`, `memfd_create`). The same check at API 24 fails, as it should |
| Offline lookup, release candidate | Translated, Android 17 | Engine started, sandbox connected, ordinary `network_error`; no linker error or abort |
| `MediaPostprocessingDeviceTest`, `MultistreamDownloadDeviceTest`, `DownloadCoordinatorDeviceTest` | Translated, Android 17 | 5 (one opt-in demo skipped), 6 and 1 passed; no crash or tombstone |
| `BackgroundDownloadDeviceTest` | Translated, Android 17 | Both notification cases passed after the test corrections below; screen-off case not run |
| Android 15 time limit, shortened to 5 s | Translated, Android 17, debug build | Passed: job **interrupted**, data kept, service stopped with no crash, resume from the visible app completed. The resumed stream restarted from zero because the offline fixture reuses only 10 MB checkpoints |
| Live lookup and 144p download of `jNQXAC9IVRw`, release candidate | Translated, Android 17 | Listed, saved 505,929 B; FFprobe decoded every frame (H.264 284, AAC 821, 19.1 s). Playback in a player was not checked |
| CPython extension modules | Translated, Android 17 | Loaded from private storage while writable (`-rw-------`) by the translator's `/system/bin/arm64/linker64`; no warning logged |

**Test corrections.** As first run, `BackgroundDownloadDeviceTest` failed two cases for reasons in the test, shown by recording the notifications: the translated engine takes about 10 s to start, which was the whole wait, and Android adds its own group summary with ID 1, which the test counted ([DEF-13](BACKLOG.md#def--unresolved-defects) records the related app behaviour). The test now ignores group summaries, waits up to 60 s, and has an opt-in time-limit case that waits for data before leaving the app. No production code changed.

**Not run:** the engine on Android 10 to 12, anything on Android 14 to 16, native ARM64 execution on Android 17, a real 16 KB kernel, the screen-off case, the release build's time-limit path, and the V8 tests.

## Component currency

Upstream status was checked on December 11, 2026 (Phase 1.2E.25). No pin changed in 1.2E.26.

| Component | Pin | Upstream status | Provenance and update path |
| --- | --- | --- | --- |
| CPython (official Android build) | 3.14.10 | Latest 3.14 release (October 25, 2026). The unreleased changelog already holds security fixes, so expect 3.14.11. | Archive verified with PSF Sigstore. New APK. [Python probe](PYTHON_PROBE.md) |
| OpenSSL (replaces CPython's bundled 3.5.9) | 3.5.10 | Current for the November and December 3.5 advisories. | PGP signature and digest, CI build. [Native build](NATIVE_BUILD.md#openssl-3510-for-embedded-cpython) |
| FFmpeg / FFprobe | 8.1.4 | Current 8.1 point release. | Signed source, CI build, LGPL-only. [Native build](NATIVE_BUILD.md) |
| certifi | 2026.11.20 | Latest on PyPI. | Pinned wheel. |
| yt-dlp / yt_dlp_ejs | 2026.11.23 / 0.8.0 bundled | 2026.12.06 (EJS 0.9.0) is the latest and installs in the app. | Upstream OpenPGP signature. [Engine updates](ENGINE_UPDATES.md) |
| androidx.javascriptengine | 1.1.1 | Current stable. V8 comes from the installed WebView. | Google Maven, now signature-verified by Gradle. |
| Node.js / V8 (debug reference only) | 24.24.0 | Not shipped. | [Node build](NODE_ANDROID_BUILD.md) |

Only yt-dlp and EJS update inside the app, and V8 updates with WebView. A CPython, OpenSSL, FFmpeg or certifi fix needs a new release.

## JavaScript runtime

AndroidX JavaScriptSandbox is the release runtime ([design, security changes and limitations](JAVASCRIPT_SANDBOX.md)). Downloads need a WebView with isolate termination, a heap limit and unlimited evaluation size; other devices are refused, with no fallback. The minimum such WebView version is not established. The app cannot force JIT off, has no CPU limit and cannot pin the V8 version.

The XT-VM build #10 `libnode.so` is not shipped: Node trusts the code it runs, its V8 fixes need an authenticated rebuild of about 2 hours, Android is not a supported Node platform, the library was about half of the former APK and two builds of the same source differed.

## Android developer verification

**Owner decision, December 24, 2026** ([DEC-29](BACKLOG.md#dec--pending-owner-decisions)): keep distributing Downwind unregistered, through public GitHub releases, for now. The application ID `me.ditom.downwind` and the permanent signing key stay as they are. Full Distribution registration is deferred.

- **Registration limitation** (the owner's report): the owner created a free Limited Distribution account, and Google refused to register the existing package name. No reason is recorded.
- **What Google says** (read December 24, 2026: [announcement](https://developer.android.com/blog/posts/android-developer-verification-2027), [FAQ](https://developer.android.com/developer-verification/guides/faq)): participating stores in Brazil, Indonesia, Singapore and Thailand have been covered since September 30, 2026. A global rollout starts in January 2027 and expands over several months to all countries and installation sources on certified devices (Android 8 and later). There, an unregistered app can be installed or updated only through Android's one-time advanced flow, which includes a one-day wait, or with ADB.
- **For Downwind:** once this reaches a user, a hand install and an in-app update both need that flow or ADB. Not tried on a device ([VG-43](BACKLOG.md#vg--verification-gaps)). The README and release notes say so.
- **For a later registration:** the FAQ says a package name already in use may not be claimable outright, that a request can go to additional review, and that a Limited Distribution account can be converted to a full one but not back. Whether any of this explains the refusal is unknown.

## Open decisions for the owner

1. Any further release: signing, tag and publication, each on its own approval ([RELEASE_SIGNING](RELEASE_SIGNING.md#release-procedure)).
2. When to pick up CPython 3.14.11 once published.
3. Full Distribution registration, deferred ([above](#android-developer-verification)).
