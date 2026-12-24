# Release signing and key custody

Status: **the permanent key exists and signed the first release APK on December 18, 2026; that APK is published as the [first public Alpha](https://github.com/xtditom/Downwind/releases/tag/v26.0c.12-alpha.1).** The owner approved permanent local release signing and GitHub pre-release distribution in principle on December 15, 2026 ([DEC-01](BACKLOG.md#dec--decisions)), created the key on **December 18, 2026**, made two encrypted backups and verified a recovery from backup (all reported by the owner; not checked by anyone else, by design). Each later release needs its own approval. On December 24, 2026 the owner signed the second release, `26.0c.18-alpha.1`, with the same key; that APK is [published](https://github.com/xtditom/Downwind/releases/tag/v26.0c.18-alpha.1).

**Public certificate** (`CN=Downwind, O=xtditom`, RSA 4096), SHA-256, read from the signed APK with `apksigner`:

`9c11f56ceb3554d3852d26fa0faf1d5838ae8216d8b48bf6b574acb2fd7f0a42`

**First signed APK:** `Downwind-26.0c.12-alpha.1-arm64-v8a.apk`, 19,072,189 B, built from commit `ea79025`, SHA-256 `c02ff3dd2414c55a94fcc2bece34121bcb02780917fa058a7e5eece2b8e8b60b`.
 Claude never creates, reads or stores the key or its passwords: the owner runs the key command and types the passphrase.

**Second signed APK:** `Downwind-26.0c.18-alpha.1-arm64-v8a.apk`, 19,158,205 B, built from commit `13d0791`, SHA-256 `a557f7c568ab658c23aec03d95ff064706b83f5cd918800042a584983606cc9b`. One signer, the certificate above; v2 and v3 signatures verified. `apksigner verify` reports v2 as `false` unless given `--min-sdk-version 24`, because the app starts at API 29. [Upgrade check](TESTING.md#signed-release-upgrade).

**Interim deviation from the custody rule** (accepted by the owner, December 18, 2026): the two backups are not both offline, so rule 2 below is not yet met. Making the second one offline is tracked as [VG-38](BACKLOG.md#vg--verification-gaps), to be closed before Beta.

## Why this matters

Android accepts an update only when it is signed by the same key as the installed app. Lose the key and nobody can update; leak it and anyone can ship an update that Android accepts. The same key must therefore sign every release for the life of the application ID `me.ditom.downwind`. Builds signed with the debug key (every `internal` build so far) cannot be updated to a release-signed build; that install must be uninstalled first, and its settings and History are lost.

## Scheme

- One **PKCS12** keystore (`.p12`), one key, alias `downwind`.
- **RSA 4096** (widest compatibility with `apksigner` and Android 10 and later), validity 10 000 days (about 27 years), so the certificate does not expire during the life of the project; an expired certificate would force a signer change.
- Signed with APK Signature Scheme **v2 and v3** (v1 off: minSdk is 29; v4 off explicitly, so no `.idsig` file is produced and none is published). v3 records a lineage, so a later key rotation stays possible if the key must ever change.
- The certificate's SHA-256 fingerprint is published in the release notes and in `release-manifest.json` so anyone can check an APK, and so the [app update check](ARCHITECTURE.md#app-updates) can tell before downloading that a release is signed by another key (the installed app's certificate, not the manifest, is what a downloaded file is checked against).

## Creating the key (owner, once, on the owner's machine)

Run this yourself in PowerShell **outside the repository**, for example in `D:\Keys\Downwind\`. It asks for the passphrase and the certificate name fields; nothing is written to the repository.

```powershell
& 'C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe' -genkeypair -v `
  -keystore D:\Keys\Downwind\downwind-release.p12 -storetype PKCS12 `
  -alias downwind -keyalg RSA -keysize 4096 -validity 10000 `
  -dname "CN=Downwind, O=xtditom"
```

Choose a long random passphrase (a password manager's generator, 20+ characters). PKCS12 uses one passphrase for the store and the key. Then print the fingerprint and note it:

```powershell
& 'C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe' -list -v -keystore D:\Keys\Downwind\downwind-release.p12 -alias downwind | Select-String 'SHA256'
```

## Custody

1. **Never** in the repository, `.native-work/`, the synchronized Drive folder in clear form, chat, logs, screenshots or CI. `.gitignore` excludes `*.p12`, `*.pfx`, `*.jks`, `*.keystore`, `*.pem` and `*.key`; the script refuses a keystore inside the repository folder.
2. **Two encrypted offline copies** in different places (for example an encrypted USB drive and an encrypted archive made with `tools/build-inputs/Protect-Archives.ps1`'s GnuPG method, kept apart from the passphrase). One copy on the signing machine is the working copy.
3. **The passphrase** only in the owner's password manager plus one written copy kept apart from the key.
4. **Test the backup** once: restore a copy to a temporary folder and list it with `keytool -list`. Record the date, not the secret.
5. **Never share** the keystore or passphrase with Claude or any service. If either may have leaked: stop releasing, tell users, and rotate with an APK Signature Scheme v3 lineage (needs its own plan).
6. Record the creation date, the certificate SHA-256 and where the two copies are in the owner's private notes, and the **SHA-256 only** in the repository (BUILD_INPUTS and the release notes).

## Release procedure

[`tools/release/Release-Alpha.ps1`](../tools/release/Release-Alpha.ps1) is the only signing path. It is a **dry run unless `-Execute` is given**.

1. Set the real release date and revision in [gradle.properties](../gradle.properties) ([versioning](RELEASE_ENGINE.md#versioning)), rename the CHANGELOG "Unreleased" heading to the version and date, write `docs/releases/<name>.notes.txt` (the notes the app shows: plain text, 1 to 20 lines of at most 300 characters), commit and push (with approval).
2. Dry run: `pwsh tools/release/Release-Alpha.ps1 -Keystore D:\Keys\Downwind\downwind-release.p12`. It checks the version rule and date, the code against the last tag, a clean tree on `main` equal to `origin/main`, the required documents, the tools, the keystore location and the build inputs. Nothing is built or signed.
3. **Rehearsal** (optional, proves the pipeline without the release key): add `-RehearsalWithDebugKey -Execute -SkipBuild -AllowDateMismatch`; the output folder is marked `REHEARSAL`.
4. Real run: add `-Execute`. It prompts for the passphrase (hidden), builds with the tests and lint, aligns for 16 KB pages, signs (v2 and v3; v1 and v4 disabled), copies the engine ZIPs, FFmpeg source and `LICENSE`, verifies the signature, refuses a debug-signed result, runs `check_release_apk.py` and the 16 KB check, and writes `Downwind-<name>-arm64-v8a.apk`, `SHA256SUMS.txt` and `release-manifest.json` ([New-ReleaseManifest.ps1](../tools/release/New-ReleaseManifest.ps1), schema 2) to `build/release/<name>/`.
5. **Test the exact file that will be published.** It must be the signed APK itself, with its own application ID `me.ditom.downwind` and release signature; a fixture or `internal` copy is a different build and shows nothing about this one. First compare its SHA-256 with `SHA256SUMS.txt` and its certificate with `apksigner verify --print-certs`. Android refuses to install it over a build signed with another key, in every user profile of the device, so it needs either a device or emulator with no Downwind installed, or the uninstall of the existing build. Uninstalling loses that build's settings and History (files in `Download/Downwind` stay) and needs the owner's separate approval. From the second release on, also check the upgrade people will make: on a device with the previous published release, install the new file over it and confirm that settings, History and files are kept. On it: install, the first-launch acknowledgement, the version, code and date on About, a lookup and a download. Record the device, Android version, level of evidence (physical or translated emulator) and result in STATUS, and the certificate SHA-256 here.
6. With the owner's approval: tag `v<name>` on the commit in `release-manifest.json`, push the tag, and create the GitHub pre-release **as a draft**, attach every asset and only then publish it (installed apps read a release's manifest as soon as it is public, [app updates](ARCHITECTURE.md#app-updates)). It carries the APK, `SHA256SUMS.txt`, `release-manifest.json`, the two engine ZIPs, the FFmpeg source and `LICENSE` ([source distribution](../THIRD_PARTY_NOTICES.md#source-distribution-requirements)). The text is the file for that version under [releases](releases/), with the certificate and APK SHA-256 filled in.

The local `build/` folder is ignored by Git; keep the release folder for the record, never the keystore with it.
