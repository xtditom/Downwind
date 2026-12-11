# Branding assets

The original logo files are the source of truth and are never modified:

| File | Content |
| --- | --- |
| [branding/source/Downwind.png](../../branding/source/Downwind.png) | 2048 x 2048 RGBA, transparent background. Blue and cyan wind curves with a downward arrow. |
| [branding/source/Downwind.jpg](../../branding/source/Downwind.jpg) | 2048 x 2048, the same logo on solid black. Reference only; nothing is derived from it. |

They live outside every Gradle source set, so they are not packaged in the APK. Their SHA-256 digests are in [outputs.sha256](outputs.sha256).

## Regenerating the resources

Needs CPython 3.10 and the pinned packages (Pillow, fonttools), hash-checked. They are development tools only; Gradle never runs them, and the generated resources are committed.

```powershell
python -m venv .native-work\branding-venv
.native-work\branding-venv\Scripts\python.exe -m pip install --require-hashes -r tools\branding\requirements.txt
.native-work\branding-venv\Scripts\python.exe -I tools\branding\prepare_branding.py
```

The script writes, all as lossless WebP:

- `app/src/main/res/mipmap-*dpi/ic_launcher_foreground.webp`: the adaptive icon foreground at 108, 162, 216, 324 and 432 px. The logo is scaled and placed so that its smallest enclosing circle fits the 66 dp safe circle of the 108 dp canvas with a 2 % margin; it measures about 60 % of the canvas.
- `app/src/main/res/mipmap-*dpi/ic_launcher_monochrome.webp`: the Android 13+ themed icon layer, the same placement, a flat white silhouette of the logo's alpha channel. Nothing is redrawn.
- `app/src/release/res/drawable-nodpi/brand_logo.webp`: the logo cropped to its artwork, 288 px on the long side, for the Extras panel (72 dp at xxxhdpi), in its original colours.

The adaptive icon background is plain black (`ic_launcher_background` in `values/colors.xml`), matching the approved black-background version. Rerunning the script reproduces the same bytes with the same Pillow version; compare against [outputs.sha256](outputs.sha256).

## Font

[prepare_font.py](prepare_font.py) subsets the Manrope variable font (Latin, Latin-1 and the interface's punctuation; the weight axis is kept) into `app/src/main/res/font/manrope.ttf` and copies the licence to `app/src/main/assets/licenses/Manrope-OFL.txt`. It refuses input whose SHA-256 differs from the pinned digests, and it writes the same bytes on every run. Provenance and licence terms: [release engine](../../docs/RELEASE_ENGINE.md#manrope-font). The upstream files are kept untracked under `.native-work/phase-1.2E.30C/manrope/`.

```powershell
.native-work\branding-venv\Scripts\python.exe -I tools\branding\prepare_font.py "<Manrope[wght].ttf>" "<OFL.txt>"
```

## Rules

- The logo keeps its original colours. It is never tinted by the accent colour or the theme.
- The logo is shown in the app only in the Extras panel. Home uses the "Downwind" text wordmark.
- Do not redraw, restyle or replace the logo with a generated approximation.
