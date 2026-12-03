# Proposed architecture

Keep one Gradle module, `:app`. Start with Kotlin packages inside it. Package boundaries are enough to keep the code understandable while the app is small.

| Area | Responsibility |
| --- | --- |
| UI | Compose renders the screen and observes state from a screen ViewModel. User actions such as start and cancel go to the download coordinator. |
| Download management | Validate requests for the supported source. Own the single active job, dispatch work off the UI thread, translate events into user-visible states and coordinate cancellation, file publication and cleanup. |
| Engine management | Initialize the bundled stack on first use. Own version and capability checks, execution, engine-specific output parsing and the stop mechanism. Expose progress, results and failures to the coordinator. |
| Storage | Own private job directories, safe filenames, final export and cleanup. Keep Android storage APIs out of the engine integration. |

Use simple constructor wiring for these components. Introduce persistent job state only once the product needs it. Start the proof of concept without a background service. Before promising that downloads survive leaving the app or process termination, test the chosen Android background mechanism, notifications and recovery behavior across supported versions. [Android data transfer options](https://developer.android.com/develop/background-work/background-tasks/data-transfer-options)

## Download flow and files

The UI sends a request to the coordinator. The coordinator claims the active job and gives the engine a private working directory. The engine reports progress and writes its result locally. The coordinator asks storage to publish the finished file and then reports success. Use an unknown-progress state when the engine cannot provide a reliable percentage. Keep cancellation and failure distinct, and define cancellation behavior at the point where the finished file becomes visible.

Treat URLs and titles as untrusted input. Validate URL schemes and supported hosts, pass structured arguments if using a subprocess, and construct file paths within the job directory. Terminate engine work before deleting its files. Handle interrupted publication and stale temporary files without removing user exports.

Proposed default output is the Android Downloads collection through `MediaStore.Downloads`. Use a pending entry during the copy, publish it after the write succeeds and remove incomplete entries. Review cloud backup and device-transfer behavior before saving URLs, history or job state. [Android shared media storage](https://developer.android.com/training/data-storage/shared/media) · [Android Auto Backup](https://developer.android.com/identity/data/autobackup)

## Engine packaging and updates

The first functional release bundles the verified engines. CPython and yt-dlp remain in the app, and JavaScript evaluation moves to a minimal QuickJS-NG library in an Android isolated service. Keep the existing QuickJS CLI for trusted offline diagnostics. The first release uses one runtime. Downloader lifecycle and update practices will be adopted in later milestones, with modular APKs deferred. [Evaluator plan](QUICKJS_EVALUATOR.md)

- **First proof of concept.** Pin a compatible set of yt-dlp, Python, FFmpeg, FFprobe, a JavaScript runtime and EJS scripts. Keep EJS bundled. Record the source of each artifact and use the [verification rules](../AGENTS.md) before packaging it. Recheck licenses, build options and transitive components, then prove the stack in the app on the target device. [yt-dlp dependencies](https://github.com/yt-dlp/yt-dlp#dependencies) · [Upstream EJS guide](https://github.com/yt-dlp/yt-dlp/wiki/EJS) · [FFmpeg licensing](https://ffmpeg.org/legal.html)
- **Android execution.** Evaluate ways to ship executable code inside the APK and call it from the app. Android restricts direct execution from the app's writable home directory. A successful run from an ADB shell alone cannot verify the same path in the app sandbox. Include alignment and memory page size when choosing native builds. [Android 10 behavior changes](https://developer.android.com/about/versions/10/behavior-changes-10) · [16 KB support](https://developer.android.com/guide/practices/page-sizes)
- **Later updates.** Start with whole-app updates through signed APKs, a matching signing identity and Android's confirmation UI. Decide how the app will access release metadata and APKs without embedding credentials while the repository is private. If Android permits independent engine updates, stage each pinned candidate and authenticate it before activation, for example through signed release metadata verified against a trusted key. Verify the digest and compatibility, activate between jobs and keep a known working version available for rollback. If authenticity cannot be established, keep using the working version. [Android app signing](https://developer.android.com/studio/publish/app-signing) · [Android guidance on dynamic code loading](https://developer.android.com/privacy-and-security/risks/dynamic-code-loading)
