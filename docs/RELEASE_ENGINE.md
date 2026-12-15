# Release build and engine

First assessed in Phase 1.2E.24. Updated in 1.2E.25, in 1.2E.26, when the `release` build gained the engine, and in 1.2E.27 (all on December 11, 2026). Nothing here is a release approval, and nothing has been published.

## State

`release` is now the downloader: ARM64 only, app-wide R8, the engine from [src/engine](../app/src/engine) and the UI and manifest from [src/release](../app/src/release). It packages no JavaScript engine, probe, fixture or diagnostic mode. `:app:assembleRelease` produces an **unsigned** APK. The `internal` build type is the same build signed with the local debug key, for test devices.

Debug keeps the placeholder UI, the probes and the reference runtimes.

## Open blockers

Status, priority and target of each row are tracked in the [BACKLOG](BACKLOG.md#rb--release-blockers) (`RB-01` to `RB-10`). This table keeps the technical wording.

| Blocker | State |
| --- | --- |
| Release signing | No key or signing configuration. Key custody and signature schemes are an owner decision. |
| Licenses and notices | Not reviewed. The APK carries the CPython, FFmpeg, OpenSSL, yt-dlp, EJS and certifi license files, and since 1.2E.30C Stage 4 the in-app Licenses page lists these components with their versions and opens the texts the APK carries (the Manrope text too); the page says the review is unfinished. The review itself is not done: no notice was checked for AndroidX, Compose or Guava, and the exact FFmpeg, OpenSSL and wheel texts were read from the bundled files, not compared with upstream again. GPL-3.0 is still a proposal. Four [icons](#bundled-icons) also need their notice. The pictorial logo's licence is **unconfirmed and stays open until the owner confirms it**. |
| Android 10 with the real engine | Not run. Only the refusal path ran on API 29, on x86_64 ([below](#android-compatibility-phase-12e26)). |
| 16 KB page size | Static check only. No 16 KB device or emulator ran the app. |
| Android 14 and later | Foreground-service time limits are untested. The test device is API 33. |
| Android 17 (the target SDK) | Its [read-only rule for native libraries](https://developer.android.com/about/versions/17/behavior-changes-17) names `System.load()`. CPython loads its extension modules with `dlopen` from private writable storage. Whether that is affected was not tested. |
| Product UI | The experience structure with system, light and dark themes (1.2E.30A, [design system](DESIGN_SYSTEM.md)). 1.2E.30C added the AeroFlow identity, OLED and accessibility basics as the **UI/UX foundation**; it is not a final visual design. Open: owner-led visual refinement, a TalkBack pass, the Realme run and the rest of the accessibility pass (roadmap 1.4). |
| Reproducibility | Two clean release builds were not compared. [Scheduled](ROADMAP.md) before public release. Rebuilds of the four CI archives are not proven byte-identical either. |
| Build inputs | The pinned archives, wheels and fixtures under `.native-work/` are untracked. Since 1.2E.31.0 they are inventoried with digests and provenance ([build inputs](BUILD_INPUTS.md)), checked and restored by a tool, and prepared as local archives. **Still open:** no copy exists off this machine, the four CI archives cannot be rebuilt identically, public builders have no path to them yet, and CI does not build the APK. [Scheduled](ROADMAP.md) before public release. |

Smaller known items:
- The Python files are copied over the earlier copy on first use, and nothing is deleted. Files removed by an app update stay, and a CPython version change would leave the old directory behind.
- `libdownwind_python_probe.so` is the production JNI bridge despite its name.
- R8 keeps names but drops nesting information, so log labels read `DownloadOutcome$Saved` instead of `Saved`.

## Versioning

Owner-approved December 15, 2026. A release has one **name** for people and one **code** for Android, both set in [gradle.properties](../gradle.properties) (`downwindVersionName`, `downwindVersionCode`) and read by `app/build.gradle.kts`. Nothing else restates them.

- **Name:** `YY.MM.DD-stage.revision`. The year is decimal (two digits), the month and day are two-digit lowercase **hexadecimal**, the stage is `alpha`, `beta`, `rc` or `stable`, and the revision is decimal and starts at 1 for each date and stage. December 15, 2026 is `26.0c.0f-alpha.1`. The first public Alpha uses the real release date, set on the day of release; the value in `gradle.properties` is a candidate until then. [`ReleaseVersion`](../app/src/engine/kotlin/me/ditom/downwind/presentation/ReleaseVersion.kt) writes and reads the name; a JVM test pins the examples and checks that the build's own name parses.
- **Code:** a plain integer that only increases. Never lower it and never reuse a value, because Android installs an update only when the code is higher and **compares nothing else**. The code is 2 for the first public Alpha, above the 1 of every earlier internal build. Increase it by one for every build that leaves the machine.
- **Never order releases by name:** hexadecimal months and days do not sort like decimals (`0a` is October, `0c` December), and the stage word is not ordered by text. The name is also not SemVer.
- **Where it appears:** the About page (name, code, stage and the release date read from the name, in the person's own date format), the Support report, the APK file name `Downwind-<name>-arm64-v8a.apk`, the Git tag `v<name>`, the release notes and the CHANGELOG heading. The `internal` build adds the suffix `-internal` to the name (the date still parses).
- **Future update check (deferred, [DEC-06](BACKLOG.md#dec--decisions)):** a release manifest asset would carry the name, code, date, APK SHA-256 and signer certificate SHA-256, and an app-update check would compare **codes** only.

## Bundled icons

Material Symbols, outlined, 24 px: `home`, `download`, `content_paste` and `close`. Source: `symbols/android/` in [google/material-design-icons](https://github.com/google/material-design-icons) at `10ecc14790612ca8fd164e3f4ffe9c16fc50d5b7`, Copyright Google LLC, Apache License 2.0. The only change is the removed `android:tint` attribute. They are in [app/src/release/res/drawable](../app/src/release/res/drawable) and were added in 1.2E.29; 1.2E.30A removed `history` and `settings`.

The logo is supplied by the project owner; the originals are kept untouched in [branding/source](../branding/source) and the derived launcher and Extras resources, with digests, come from [tools/branding](../tools/branding/README.md). The artwork is not redrawn. **Provenance (owner statement):** the logo was generated with an AI image tool from the owner's own concept. The owner keeps the details of the design process privately; they are deliberately **not published** here. **Usage rights, checked December 16, 2026 against the provider's current published terms:** the provider states that it does not claim ownership of content generated for the user (the owner holds the reference to the terms that applied; the provider is not named here), and its prohibited-use policy only forbids deceptively claiming that generated content was made solely by a person, which the project does not do. **Copyright caveat:** purely AI-generated material may not be protected by copyright; the US Copyright Office's January 29, 2025 report (Part 2, [copyright.gov/ai](https://www.copyright.gov/ai/)) finds that prompts alone do not give authorship. The project therefore makes **no copyright or license claim** for the logo and keeps the name and logo **separate from the GPL-3.0-or-later software license**. This separation must never restrict the GPL: modifying, building and redistributing the software and its source stay fully permitted, and a fork may simply replace the logo files. The files carry no embedded generator metadata (no PNG text, EXIF or content-credential chunks). [RB-03](BACKLOG.md#rb--release-blockers) closes when the owner confirms this wording; a decision on how forks may use the name and logo is a later, separate step.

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

## Open decisions for the owner

1. Release key custody and signing.
2. The license and notice work above.
3. When to pick up CPython 3.14.11 once published.
