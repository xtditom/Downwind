# Design system

How the app is organised and how it behaves (Phase 1.2E.30A) and the visual identity built in Phase 1.2E.30C. **E30 is the completed UI/UX foundation: a stable structure with a first coherent visual language. It is not a final visual design and not a release-ready application.** Later UI/UX work is incremental and owner-led. Boundaries between UI and engine are in [architecture](ARCHITECTURE.md#application-layer-and-platform-boundary).

Each section is labelled:

| Label | Meaning |
| --- | --- |
| **Approved** | Decided by the owner. Change only with approval. |
| **Implemented** | What the `release` and `internal` builds do today. |
| **Planned** | Approved by the owner for later UI work and **not built**. The implemented sections still describe the app until it is. |
| **Provisional** | A placeholder choice that the visual design may replace freely. |
| **Deferred** | Not built. Needs its own approval. |
| **Undecided** | The project's identity. Nothing here should be read as a decision. |

## Experience profile philosophy

**Permanent and owner-approved.** It applies to every screen that follows a profile. A profile is a depth of reading, not a different app.

- **Simple** is for users with minimal technical knowledge. It puts effortless interaction first: friendly terminology, sensible defaults, recognizable visuals and minimal clutter.
- **Advanced** is for confident everyday technology users. It adds meaningful technical information, more visible control and more informative descriptions.
- **Full** is for technically curious users, enthusiasts and developers. It adds precise specifications, identifiers, operational details and useful technical context, without becoming a developer console.

The intended experience-depth difference is **Simple → 50 % gap → Advanced → 30 % gap → Full**. These are qualitative design targets, **not literal information or feature quotas**. Never add information only to tell the profiles apart.

A profile may change terminology, descriptions, information depth, visual hierarchy and control presentation. It must never remove an essential function, warning, error, privacy disclosure or limitation, and switching profile must not change a selection, a preference, a download or the history. **About, Privacy Policy and Licenses are intentionally the same in every profile.**

[ExperienceRules.kt](../app/src/engine/kotlin/me/ditom/downwind/presentation/ExperienceRules.kt) is the one source of profile behaviour (`details`, `cardFacts`, `forProfile`); screens read it and do not branch on the profile themselves. It is applied to Home (check flow, format results and the active-download strip), the Queue and History cards, Settings (directory and pages), the Status Center and the Download Engine page; [Profile refinement](#profile-refinement) records the latest round. The progress notification follows the profile; other notification text and error messages are the same in every profile ([IMP-19](BACKLOG.md#imp--improvements-and-deferred-features)).

## Approved decisions

- Three experience profiles, **Simple**, **Advanced** and **Full**. They change how much is shown, never what the app can do. They are not paid tiers.
- A first-launch welcome asks for a profile and recommends Simple. Existing installations see it once and lose nothing. The profile can be changed later in Extras and Settings.
- A floating dock of three items: **Home | Downloads | Extras**. Downloads is the downloads center, with Queue and History tabs. Extras opens a panel from the left and leaves the current destination selected.
- Home has centred branding, a status indicator at the top right, one link field, Paste, **Check URL** and tips. Check URL never downloads.
- Switching profile never changes or clears the selected format, including a variant outside the curated list ([selection](#format-selection-and-download-review)). *(Temporary advanced access, part of the original decision, was removed December 13, 2026.)*
- The default selection is provisional. It prefers a format the device can play and never hides a compatibility warning.
- Motion preferences obey Android's accessibility setting, and the app only reduces motion, unless the user picks **Normal** ([owner decision, December 15, 2026](BACKLOG.md#closed)). Follow system is the default.
- Theme, terminology and motion are independent of the profile.
- `ACCESS_NETWORK_STATE` may be used to show the connectivity Android reports, read only when asked for or on return to the app. No polling.

## Refinements approved after E30A (built in E30C)

Approved by the owner on December 11, 2026, after Phase 1.2E.30A, and built in 1.2E.30C. Details are under [Implemented](#implemented-in-stage-2) below.

| Area | E30A (before) | Now |
| --- | --- | --- |
| Settings and About in Extras | Collapsed rows with dropdown arrows. | Always-open branch trees, no arrows. |
| Hierarchy in Extras | A detached list. | A drawn trunk with connectors. |
| Profile switcher | Three radio rows. | A compact segmented control. |
| Settings categories | Appearance, Experience, Engine & Updates (now Download Engine, see [the refinement](#download-engine-and-about-refinement)). | The same three, on one scrolling page. |
| Privacy and licenses | Short sections on the About screen. | Dedicated provisional **Privacy Policy** and **Licenses** pages; links to official documents appear only when they exist (`DocumentLinks` holds the repository only). |
| Home tips | A card with arrows, a counter and **Hide tips**. | One quiet line above the dock, no controls. |
| Tip settings | In Settings. | In Settings only. |
| Pausing tips | Stops while typing, during a lookup, after previous or next, and with motion off. | Pauses while typing, during a lookup or listing, when the screen is not resumed, while pressed, with motion Off, and never rotates while a screen reader's touch exploration is on. |

## Visual identity: AeroFlow Fusion (Phase 1.2E.30C)

Approved by the owner and built in stages, each reviewed before the next. **All five stages are implemented and the milestone is closed as the UI/UX foundation.** Colours, spacing, radii, durations and the look of individual components are provisional and expected to change in owner-led refinement. A passing build is not visual approval: screenshots were reviewed on a device after each visual stage.

### Approved

| Area | Decision |
| --- | --- |
| Language | AeroFlow Fusion: a custom identity on Compose and Material 3 foundations. Material 3 components may stay underneath; their default look does not define the identity. Neutral black, white and graphite dominate, blue is a restrained accent, airflow curves are used selectively, hierarchy comes from typography. |
| Avoid | Heavy or neon gradients, glow, decorative wind lines on every screen, nested cards, oversized rounded containers, glossy effects, heavy shadows, clutter, constant decorative motion, generic AI-dashboard styling. The generated concept images show layout ideas, not specifications. |
| Name | Public name **Downwind Media Downloader**; app label and in-app wordmark **Downwind** ([identity](REQUIREMENTS.md#product-identity)). |
| Logo | The pictorial logo appears in the app only in the Extras panel, untinted, in its original colours. Home shows the text wordmark "Downwind". Not on Home, Welcome, Settings or About. |
| Themes | System, Light, Dark (graphite) and OLED (true black background); System may use OLED black in Android's dark mode ([Alpha Settings Expansion](#alpha-settings-expansion)). Appearance settings are available to every profile. |
| Accent | Aero Blue `#2583F8` (default), Cyan `#06B6D4`, Emerald `#10B981`, Violet `#8B5CF6`, Amber `#F59E0B`, Monochrome and Custom. These are seeds: the app derives theme-aware roles from them. Status colours (success, warning, error, information, unknown) never follow the accent. |
| Dynamic colour | Optional on Android 12+, off by default, accent roles only: the neutrals stay AeroFlow's. Precedence: dynamic colour, then the chosen accent or custom colour, then Aero Blue. Stored choices are never discarded. |
| Gradients | An independent switch, on by default, limited to primary actions and the selected navigation indicator. |
| Typography | **Downwind** (Manrope for the wordmark and headings, system font for body text) or **System**. Font scaling is respected. |
| Density | Compact, Balanced (default) and Spacious change gaps only; targets stay at least 48 dp. Settings pages also take their margin and rhythm from it ([Settings redesign](#settings-redesign)). |
| Surfaces | Lightly translucent static surfaces for the dock, panels and popups. No blur is implemented, and a translucent surface is never described as blur. |
| Motion | AeroFlow Motion with Follow system, Normal, Reduced and Off; all but Normal are bound by Android's animation setting. Plus an independent haptic switch (on by default, subject to Android's own setting). Targets: [Motion.kt](../app/src/main/java/me/ditom/downwind/ui/theme/Motion.kt). |
| Flow | After **Start download** the app stays on Home: the Downloads icon nudges, the badge updates, the strip appears and "Added to queue · View" opens the Queue. |
| Thumbnails | Shown on Home, in the review sheet, Queue and History, with a **Show thumbnails** switch in Experience (on by default, all profiles). The image address is built from the video ID; the host is YouTube's image server (`i.ytimg.com`), stated on the Privacy Policy page and in the setting's hint. |
| Sizes | Merged or remuxed outputs are labelled "about"; "exact" only for a genuinely known, unmodified size. |

### Implemented in Stage 1

- **Branding.** The About heading reads "Downwind Media Downloader"; Home, Extras and the Status Center use the wordmark. The adaptive launcher icon has a black background and the original logo scaled into the 66 dp safe circle (about 60 % of the canvas), with a monochrome layer for themed icons. The Extras header shows the logo at 64 dp with the wordmark and version. The originals are in [branding/source](../branding/source); [tools/branding](../tools/branding/README.md) derives the resources.
- **Theme layer** in [ui/theme](../app/src/main/java/me/ditom/downwind/ui/theme): `Palette` (Light, Dark, OLED neutrals and status colours), `Accent` (seeds, precedence and derived roles that keep 4.5:1 for text, 3:1 for fills and a readable label on the whole gradient), `ColorMath` (pure contrast maths), `Tokens` (spacing by density, radii, borders, elevation), `Motion` (durations, definitions only), `Typography` (system scale) and `DownwindTheme`, which maps all of it onto Material 3 roles. Surfaces are flat: no tonal tint.
- **Preferences** ([Appearance.kt](../app/src/main/java/me/ditom/downwind/Appearance.kt)): `theme` now accepts OLED; `accent`, `accentCustom`, `dynamicColor`, `gradients`, `typography` and `density` are stored in the same backed-up file. Missing or unknown values become defaults, nothing is migrated, and **Reset appearance** (`resetAppearance`) removes only these seven keys. OLED is selectable in Settings now; the other controls have no screen until Stage 2, so none is shown.
- **Window.** The window background and the Android 12+ splash background are neutral, and the activity paints the exact theme background before the first frame.

### Implemented in Stage 2

- **Selection language.** Selected dock items, segments and previews use a neutral lift (the text colour at 9 to 10 % alpha) and a thin accent edge; the label stays the normal text colour. The accent is never a large fill outside the primary button, which keeps the interface black, white and graphite.
- **Surfaces.** The dock and the Extras panel are translucent: the surface colour at 92 % (98.5 % for the panel; faint content behind can still show through it), a hairline, a static sheen of at most 4 % and one soft shadow. OLED uses a solid raised colour. It is alpha only; there is no blur.
- **AeroFlow dock** ([Dock.kt](../app/src/release/kotlin/me/ditom/downwind/ui/Dock.kt)). One body for the bottom dock and the side rail. The marker has two edges on different springs, so it stretches toward the new destination and settles; Reduced motion fades per item and Off snaps. The icon lifts 2 dp, the Downloads icon nudges once when a job is added, labels are hidden at font scale 1.5 or more, the dock hides while the keyboard is open. The active-download strip is hidden on the Queue tab and, in landscape, sits at the bottom of the content.
- **Extras.** Panel width is 85 % of the window up to 360 dp, in any orientation. The pictorial logo (64 dp), wordmark, version and "Unpublished prototype" head it; a segmented control switches the profile and, below it, another switches the theme (System, Dark, Light, each with a small icon; it follows the Appearance setting both ways, and while OLED black is active nothing is selected and "OLED active" is shown, because OLED is chosen in Appearance only). Settings and About are branch trees: a bold, full-opacity parent row on a quiet tonal base with a small icon, and plainer child rows joined by a drawn trunk, always open, no arrows. The child rows keep a 48 dp pitch permanently, with readable labels and full-size touch targets (owner decision, DEC-15, closed). Focus starts inside, cannot leave until the panel closes (the scrim is not focusable) and returns to the dock's Extras item.
- **Settings.** *(Layout superseded by the [Settings redesign](#settings-redesign); the choices below are unchanged.)* One scrolling page (Appearance, Experience, Engine & Updates); a category chosen in Extras scrolls to the top and its heading takes accessibility focus. **Appearance:** theme, accent swatches (ring and check for the selected one; Monochrome and Custom are marked by shape), a Custom dialog (hex field with validation, hue slider; the stored value is never altered, display colours are adjusted for contrast), dynamic colours (Android 12+, accent only, off by default, the stored accent is kept and dimmed), gradients, typography, density, an inert live preview and **Reset appearance** with confirmation. Reset removes only the seven appearance keys; profile, motion, haptics and tips stay. **Experience:** profile, quality names, motion, haptic feedback and tips.
- **Segmented control.** Slides (Follow system), fades (Reduced) or snaps (Off); stacks vertically at font scale 1.5 or more so words never break mid-word.
- **Typography.** Manrope (variable weight; Medium, SemiBold, Bold) for headlines, titles and labels in the **Downwind** choice; **System** uses the system font throughout. Provenance: [release engine](RELEASE_ENGINE.md#manrope-font).
- **Motion and haptics.** [MotionSpec](../app/src/engine/kotlin/me/ditom/downwind/presentation/MotionSpec.kt): Follow system and Normal keep a duration, Reduced scales it to 60 % and removes travel, Off is zero; Android's animation setting still forces Off except under Normal. Haptic feedback has its own switch (on by default); it ticks on selections, toggles on switches and confirms on actions, through the system's haptic feedback so Android's setting applies.
- **Thumbnails.** The bounded store ([architecture](ARCHITECTURE.md#application-layer-and-platform-boundary)); first shown in Stage 3.
- **Theme root.** The theme provides the default content colour, so bare text and icons follow the theme.

### Implemented in Stage 3

*What Stage 3 built. Its format selection, review and size bullets have since been replaced by [Format selection and download review](#format-selection-and-download-review).*

- **Welcome.** Three radio-style cards (name, one sentence, a three-line text comparison), Simple preselected and marked Recommended, one Continue button pinned at the bottom; a short fade and rise on entry. Selecting only selects; Continue commits and keeps any pending shared link.
- **Home.** No top bar: the wordmark and the Status glyph sit on the page background. An outlined link field (transparent fill, accent border while focused), a Paste text button and the primary **Check URL** button, which shows an in-button progress ring and "Checking…" while it works and turns into a quiet neutral button once a result is shown. Cancel is unchanged. After a lookup failure that another try could pass, the same primary button says **Retry**, Paste stays beside it, and there is no second button under the error; changing the link brings **Check URL** back. A tip, when enabled, is the last element: one quiet wrapping line with a thin left bar, height fixed to the longest tip (so every tip is kept short enough for one line on a normal phone, which a JVM test limits), no controls, a crossfade every 8 s. It rotates only while nothing is happening (field unfocused, no lookup or listing, screen resumed, not pressed, motion not Off, touch exploration off), which [tipMayRotate](../app/src/engine/kotlin/me/ditom/downwind/presentation/Shell.kt) decides.
- **Status Center.** The glyph takes the theme's status colours (ready green, attention amber, problem red, unknown grey, checking a blue ring); shape and spoken label still carry the state. The popup is anchored at the top end with a scale-and-fade, translucent like the dock, with a centred title and one tappable row per component ([details](#status-center-refinement)).
- **Media header.** A 16:9 thumbnail (120 dp), the title, "channel · duration" and the number of options. The thumbnail fades in over a neutral placeholder; a failure keeps the placeholder. It is decorative for TalkBack.
- **Format selection.** A Video | Audio only segmented control; groups of rows built with the shared selection language (a neutral lift, an accent hairline and a check disc). Each row shows the quality, container, "About size" and a codec line; **Recommended** appears only where a group offers a choice. Advanced and Full have an animated "Other formats" expander; Simple keeps "More options". A selection bar above the dock names the choice and opens the review.
- **Review download.** A bottom sheet, same facts in every profile (thumbnail, title, channel and duration, quality, format, size, destination); Advanced and Full add codecs and frame rate, Full adds an expandable technical block. Cancel keeps the selection; Start is one tap.
- **After Start.** The app stays on Home; the sheet slides away, the Downloads icon nudges, the badge updates, and a themed "Added to queue · View" message leads to the Queue.
- **Size wording.** "About X" for every offered format (muxing changes the final size); an unknown size is never shown as a number.
- **Show thumbnails.** In Experience, on by default, in every profile, not part of Reset appearance. The hint names the host. Off removes the thumbnail box and cancels in-flight requests.
- **Surfaces.** `frosted` can skip its rounded clip (`clipped = false`) and then draws fill and sheen along the shape. Large panels that animate must not be clipped: the Extras panel's clip cost each frame 7 to 9 ms of render and GPU time on the Infinix (measurement in [STATUS](STATUS.md)).

### Implemented in Stage 4

- **Downloads.** A Queue | History segmented control replaces the tab row; the default-tab logic is unchanged.
- **Queue rows.** A hairline card per job: 96 dp thumbnail (when **Show thumbnails** is on), title, "quality · size" and a state chip (icon plus word; only the icon takes the status colour). Active jobs show the engine's real progress ([Progress](#queue-and-history-cards): a determinate bar and the figures beside it, or an indeterminate bar when the engine reports no total). Stopped jobs show the kept data as a determinate bar and text, the reason and one next step. Advanced and Full add the codec line, Full the stream IDs. The main action (Pause, Resume or Retry) is a visible button; Cancel, Remove, Move up and Move down sit in a labelled **More** menu. Every action keeps its earlier rule and confirmation ([QueueRules](../app/src/engine/kotlin/me/ditom/downwind/presentation/QueueRules.kt), JVM-tested).
- **History rows.** Date groups (Today, Yesterday, Earlier this week, Earlier; calendar days in the device zone, [HistoryGroups](../app/src/engine/kotlin/me/ditom/downwind/presentation/HistoryGroups.kt)), then a card with thumbnail, title, "format · size" and the completion time. A missing file shows a **File missing** chip, a dimmed thumbnail and disables Open and Share; an unverifiable one shows **Could not verify**. Advanced and Full add the codec line and file name, Full the media type. **Remove from history** is in the More menu and still says the file stays.
- **About, Privacy Policy and Licenses** are three pages. Extras opens each directly and Back returns to where it came from (About when opened from About). About shows the product name, version, status, the project license statement and the repository, with rows to the other two. **Privacy Policy** is marked as a provisional summary: no formal policy is published. It states what is on the device, each network destination (YouTube, `i.ytimg.com` only with Show thumbnails on, GitHub only for engine updates) and what is stored and backed up. **Licenses** lists the components in the APK with their versions and license names, and opens the license texts the APK already carries; it states that the notice review is unfinished and lists what is not reviewed (AndroidX and Compose; the logo's authorship and license). Nothing is a legal conclusion. A link to a formal document appears only when [DocumentLinks](../app/src/release/kotlin/me/ditom/downwind/ui/DocumentLinks.kt) holds one; today only the repository.
- **Density** now reaches every screen through the spacing tokens, the new ones included (Home already did).
- **Strings.** The Queue, History, About, Privacy, Licenses and dialog texts are resources. The Home and Engine view-model messages and the notification progress and reason texts moved in Stage 5A (below).
- **Weight.** No clip on animated panels; rows animate placement only (`animateItem`), snapping when motion is reduced.

### Stage 5A: verification and consistency (no visual change)

- **Strings.** The Home and Engine view-model messages and the notification progress labels and stop reasons are resources with unchanged text (`StageFiveTest` pins the moved text to the earlier literals). Left as literals on purpose, because they are Context-free, JVM-tested and feed the notification's final text: `DownloadResult.describe`, `TransferFailure.message`, `notStartedMessage` (in `DownloadManager`), the duration units and the license descriptions in `Notices.kt`. Engine-supplied update failure text is shown as received.
- **Findings of this stage** (all but the last two were fixed in Stage 5B, below): the selection bar kept the earlier video choice after switching to Audio only; the Custom accent slider is a plain slider, not a hue strip (deferred); the Appearance preview was reported to expose navigation labels; rows with identical titles gave identical action descriptions; the keyboard reached the Status glyph after Paste; the dock was reported at about 22 dp of accessibility height; landscape clipped the lower Extras tree; wide windows (about 617 dp) use the rail but do not cap the content width (deferred).

### Stage 5B: corrections (no visual redesign)

- **Selection follows the picker.** Switching Video and Audio only now moves the selection with it: to the choice last made in that kind, otherwise that kind's default (`choiceForKind`). The summary bar, the Review sheet and the queued download read the one selection, so they cannot disagree.
- **Keyboard order.** The top bar (Back or the Status glyph) is placed before the Scaffold in the tree, so Tab meets it first, as the eye does. Home: Status, link field, Paste, then the dock; Settings and the information pages: Back first.
- **Appearance preview.** Its pieces are neither in the accessibility tree (one description for the whole picture, as before) nor reachable by keyboard (`canFocus = false`).
- **Row actions.** History actions say "title, quality, completed time"; Queue actions say "title, quality" ("Open: Me at the zoo, Low 240p · MP4, completed Dec 12, 1:15 PM").
- **Extras in landscape.** A window at least 640 dp wide and under 520 dp high, at font scale below 1.3, shows the panel in three columns (identity and profile, Settings tree, About tree, up to 720 dp wide), so nothing needs scrolling. Larger fonts keep the single scrolling column; its end was reached by scrolling on the device.
- **Dock size.** The cell height is now set before the touch and semantics modifiers, so both cover the whole 56 dp cell. The "22 dp" bounds seen earlier come from `uiautomator`, which clips every node of every window 108 px short of the screen edge (the Extras scrim in landscape ends 108 px before the right edge too); the visual dock, 142 px (55 dp) tall, and the working touch area agree. TalkBack was not run.
- **Left for later milestones:** the Custom accent slider's look; the three-column panel's use of wide space; everything in the owner-led visual stage.

### Not verified and not built

Not verified: a TalkBack pass, the Realme C25s run, real accessibility bounds of the dock, the thumbnail retry counts on a device, haptics, and Reduced or Off motion on screens other than Home, Downloads and Extras. Not built: the owner-led visual refinement (including the Custom accent slider's look and the use of wide windows). Open issues from device testing are in [STATUS](STATUS.md).

### Provisional

Every colour value except the approved accent seeds, plus spacing, radii, elevations, translucency, marker strength, durations, type weights and the primary button gradient. They change freely after device review; the tests pin only the contrast each pair must keep.

### Deferred

Two more visual styles, more fonts, coordinated colour profiles and independent colour properties, cookie management, backup and restore, download presets, filename templates, more yt-dlp options, other platforms, advanced command configuration, a possible Full-profile command console (it needs its own design and security discussion; no shell execution), and better battery guidance.

## Profiles (implemented)

[ExperienceRules.kt](../app/src/engine/kotlin/me/ditom/downwind/presentation/ExperienceRules.kt) is the one place that decides what a profile shows.

| | Simple | Advanced | Full |
| --- | --- | --- | --- |
| Quality, real resolution, container, size | yes | yes | yes |
| Compatibility warnings, errors, download controls | yes | yes | yes |
| Choices listed and how to see the rest, codecs, counts, **Recommended**, review layout | see [Format selection and download review](#format-selection-and-download-review) | | |
| Stream IDs, media type, byte count | no | no | selected format, **Technical details** |
| Queue and History cards: codecs, frame rate, speed, processing note, file name, video and stream IDs, exact size, media type | none, and no **Details**: the card carries only title, kind, quality badge, resolution (1080p60), container, size, time, state, progress and actions | the Simple card plus compact facts inline: the codec pair beside the time (History) or with the streams note (Queue), and the streams note; no **Details** | the clean Simple card with every static technical fact once behind **Details**: codecs, frame rate (where the saved name records it), media type, exact size, file name, video and stream IDs and the streams note. A running job's live figures are not in it: they are on the card, in every profile ([Progress](#queue-and-history-cards)) |
| Quality presentation setting | yes | yes | yes |

- Friendly names carry the real height: Low (below 480p), SD, HD (720p), FHD (1080p), QHD (1440p), 4K (2160p). Home shows no Low badge. Technical names are the height alone. Audio is named by file type or codec, never by a resolution.
- Only formats the listing offers are shown. Sizes, frame rates and combinations are never invented, and an average bitrate appears only when the duration is known.

### Rules for new features

1. A control that starts, stops or removes something, and any warning or error, is shown in every profile.
2. Information that helps choose or diagnose goes in Advanced or Full. Add it to `Details` and read it from there; screens do not branch on the profile name.
3. Nothing may be reachable in one profile only. A simpler profile needs a visible way to the same choice. For formats that way is **Show all available downloads**, and in Advanced also each quality's **Other formats** ([format selection](#format-selection-and-download-review)). *(An owner amendment earlier on December 13, 2026 that made codec and container variants Full-only was superseded the same day.)*
4. A selection stays visible and marked when the profile changes.
5. A tip describes something that exists today, and lists the profiles it is true for.

## Screens (implemented)

**Welcome.** Shown while no profile is stored. A link shared at that moment is kept and appears on Home after the choice.

**Navigation.** The dock floats above the system gesture area. Downloads carries the number of running and waiting jobs. While a job runs, a strip above the dock shows its title and real progress; tapping it opens the queue. Wide (600 dp or more) and landscape windows use a side rail with the same three items and put the strip at the bottom of the content. The strip is hidden on the Queue tab. Back closes Extras, then Settings or About, then returns from Downloads to Home, then leaves.

**Home.** The wordmark, the Status glyph, a link field labelled "Type or paste a YouTube link", a small Paste button and **Check URL** (it never downloads). After a listing: the media header, then the choices under Video | Audio only ([which are listed](#format-selection-and-download-review)). With the [download preferences](#alpha-settings-expansion) at Automatic, the preselected choice is the best recommended, playable video up to 1080p, otherwise the closest ([rule](../app/src/engine/kotlin/me/ditom/downwind/presentation/FormatPresentation.kt)). A bar above the dock names the choice and opens the Review sheet; Start download is one tap there.

**Tips.** One local tip, changing every 8 seconds only while Home is in front and the pause rules above allow it. Tips can be switched off and on in Settings.

**Status Center.** The glyph takes the theme's status colours (ready green, attention amber, problem red, unknown grey, checking a blue ring); shape and spoken label still carry the state. The popup is anchored at the top end with a scale-and-fade, translucent like the dock, with a centred title and one tappable row per component ([details](#status-center-refinement)).

It has five states, each with its own shape and spoken label:

| State | When |
| --- | --- |
| Checking | An engine status or update request is running. |
| Problem | Android reports no network. |
| Attention | The network is not validated, the engine is changing, the last update check failed, or it found a newer engine. |
| Unknown | Android's report could not be read. |
| Ready | No known issue. It does not claim that a download will work or that anything is current. |

See [Status Center refinement](#status-center-refinement) for what the popup shows now. Opening Home or the popup does not start Python or send a request. There is no app update check, so none is claimed.

**Downloads.** Queue and History tabs. Entering without a requested tab shows Queue while it has any entry, otherwise History. A notification opens its own tab, and the tab never changes while the user is on it. Operations and confirmations are those of 1.2E.29.

**Extras.** The logo, wordmark, version, the profile switcher, and the Settings and About trees ([Stage 2](#implemented-in-stage-2)). **Settings** shows Appearance, Preferences, Experience and Files & History; the Settings parent opens the directory, which also has Engine and Support & Diagnostics ([Alpha Settings Expansion](#alpha-settings-expansion)). **About** states the product name, version, prototype status, the license status (none chosen yet) and the source link, which opens only on a tap, with rows to the provisional Privacy Policy and Licenses pages.

## Status Center refinement

Approved by the owner after E31.0 and implemented; the popup keeps its anchor, surface, shape and motion.

- **Rows.** Network, Download Engine and Downwind MD. Each whole row is clickable with the press feedback only (no border or fill; [interaction states](#interaction-states)) and leads to Android's connectivity settings, Settings, Download Engine, and About. The component icon is monochrome on the left; the status icon is at the right edge. The Refresh button stays; **Review issues** appears only while an actionable warning or problem exists. The app row uses a small monochrome wind-and-arrow glyph; the pictorial logo stays in Extras.
- **Network row.** Named and drawn for what carries the traffic: Wi-Fi, Mobile data, Ethernet, VPN (also over Wi-Fi or mobile data, since Android does not say which link lies beneath) or plain Network for anything else, offline or unknown. Details: Working, Limited internet (not validated), No connection, Not known.
- **Status shapes.** Checking (ring), Working (circle and tick), Attention (triangle), Critical (octagon with a cross) and Unknown (diamond with a question mark), in the theme's status colours.
- **Profiles.** Advanced and Full share one layout with the short word under each name (Working, Update available, Update check failed, Changing, Limited internet, No connection, Not known, Not checked). Simple shows names and icons, and adds the word only to a network or engine row that needs a look (attention, problem or not known); healthy and checking rows and the app row stay icon only. A screen reader hears the state in every profile.
- **App row.** Always unknown ("Not checked") and never an issue; app update detection is deferred ([IMP-08](BACKLOG.md#imp--improvements-and-deferred-features)).
- **Review issues.** A centred dialog listing each issue with a short explanation and one action (Open connectivity settings, or Open Download Engine). Back, an outside tap and Done close it; it closes by itself when the last issue clears. Focus returns to the Home status button when either dialog closes without leading elsewhere.
- **Live.** The rows are a polite live region and the popup follows network and engine changes while open.

## Settings redesign

Approved by the owner after the Status Center refinement and implemented; verified as recorded in [STATUS](STATUS.md). Neutral black, white and graphite stay the foundation; the accent appears only on selection marks, the primary button and the ribbons. The full pictorial logo stays in Extras.

- **Structure.** Settings opens a **directory** of rows (monochrome icon, title, one-line description, the current choices, chevron), one per category, in the order Appearance, Preferences, Experience, Files & History, Engine, Support & Diagnostics. Each is a page whose **top app bar shows the category name** instead of "Settings" (there is no second heading below it; the page is a named pane for screen readers). Extras' Settings parent opens the directory; its children (the categories marked `inExtras`: the first four) and the Status Center's engine row open their page directly. Back leaves a directly opened page for the screen below, and a page opened from the directory for the directory. A new category is one entry in `SettingsCategory` plus its page; the directory lists every entry. No empty category or placeholder is shown. Support & Diagnostics began as an owner-approved "In development" page ([DEC-18](BACKLOG.md#closed)) and is now a working page ([below](#support--diagnostics)).
- **Density tokens.** Settings margin, group gap and extra row gap come from `Spacing`: page 12 / 16 / 20 dp, group 12 / 20 / 28 dp, extra row gap 0 / 4 / 8 dp for Compact, Balanced, Spacious. They apply to Settings pages only; the Extras child-row pitch is unchanged. Targets stay at least 48 dp. Content is held to 640 dp and centred on wide windows.
- **Appearance.** A *live preview* pane first: a workspace-style header (three quiet dots, the title, a chevron) that collapses it, over an inset frame holding a small inert Home built from the real tokens and the real button (drawn, not clickable); it is one description for screen readers and has no focusable part. *Theme* is a 2 × 2 grid of compact tiles (6 dp padding, a 52 dp schematic; four across when 560 dp wide) with a schematic screen drawn in each theme's own neutrals and the current accent (System is Light and Dark on a diagonal); the chosen tile has a heavier outline and a check. *Accent* tiles (28 dp ribbon, 4 dp padding; width 64 dp, or as wide as the 58 sp label needs at the current font scale, so "Monochrome" is never cut) show two flowing strokes (a cubic curve and a copy a little lower and 30° along the hue); with gradient accents on each stroke runs into the other's colour, off they are flat; Monochrome uses the theme's ink, an unset Custom shows a faint ribbon with a plus. The chosen tile has an outline and a check badge. *Typography* is a list of compact selector rows: a large "Aa" set in that choice's own typeface, the name, one descriptive line (profile-aware) and the selection mark; there are no sample sentences. A new font is an enum value, a mapping in `typography()` and one `TypefaceOption`. *Density* keeps the segmented control.
- **Custom accent.** The dialog shows the colour as a ribbon beside the exact hex field (validation unchanged; an incomplete entry keeps the last valid colour and disables Use colour), then a **hue strip**: the Material slider (so touch, arrow keys and accessibility actions work) with the full spectrum, drawn at the saturation and lightness the slider applies, as its track and a ringed thumb filled with the current colour. The note "Adjusted for readability." appears when the theme will draw a different lightness.
- **Dynamic colours.** On Android 12 and later, switched on, they override the stored accent; the page says so in words and dims the ribbons, and the stored accent returns when it is switched off.
- **Flow Switch.** A 52 × 30 dp rounded-rectangle track (9 dp corners) and a 22 dp square thumb with 6 dp corners. Off: neutral track with an outline, thumb at the start, a dash. On: accent track, thumb at the end, a check. The slide is `MotionTokens.SWITCH` (120 ms), shortened for Reduced and instant for Off, and drawn without recomposition. The row around it is the switch (role Switch, 48 dp minimum, the existing haptic toggle cue). Settings only for now.
- **Experience.** The three profile cards of the Welcome screen (Simple marked Recommended), then *Motion & feedback* (motion, haptics), *Home & media* (tips, thumbnails) and *Quality presentation* (the [same three options](#format-selection-and-download-review) in every profile). Extras' compact profile selector is unchanged and shares the same state.
- **Profile-aware.** Simple: dynamic colours and gradient accents sit under a collapsed **More options**. Advanced and Full: they follow the accent directly, under an accent line with the colour value (Simple has no accent line; the checked tile says it). No setting is created to tell profiles apart, and none is erased by changing profile.
- **Reset.** A quiet text button at the right of the top app bar on the Appearance and Experience pages only (48 dp minimum height; its description names what it resets), a confirmation with a warning icon and a red heading, and a red confirming button. The two resets are independent ([ARCHITECTURE](ARCHITECTURE.md#application-layer-and-platform-boundary)).
- **Profile-aware descriptions (permanent requirement, owner-approved).** Every Settings option and category has descriptive text that follows the experience profile. **Simple:** concise, plain-language. **Advanced:** more informative, including relevant technical behaviour. **Full:** the same as Advanced, with additional technical detail only where it is genuinely useful. This applies to all future Settings options and categories. When profile-specific wording gives no benefit, reuse one description. Essential warnings, privacy information and limitations are never omitted from any profile. In code: `forProfile` (pure, tested) and the `profileText` composable choose between string resources whose Simple variants end in `_simple`; Advanced falls back to Simple and Full to Advanced when no variant is given.
- **Download Engine** (named Engine & Updates until the [refinement](#download-engine-and-about-refinement)). A page of its own with the same controls and rules.
- **Provisional.** The tile, ribbon and switch dimensions, the compact tile sizes above, the 30° hue shift, the 560 dp breakpoint and the 640 dp content width.

## Download Engine and About refinement

Approved by the owner after the Settings redesign; implemented, verification in [STATUS](STATUS.md). Neutral hairline panels, word pills (never colour alone), the existing typography and density tokens, 48 dp targets, no new motion.

- **Rename.** *Download Engine* replaces *Engine & Updates* in the directory, the category bar, the Extras tree, the Status Center, the Review issues action ("Open Download Engine") and the descriptions. The internal `SettingsCategory.ENGINE` and every destination, direct entry and Back rule are unchanged.
- **Active engine.** A neutral panel with "In use" and the version large. A bundled engine in use is shown once with a "Bundled with the app" pill. An installed update shows an "Installed update" pill in Simple and, in Advanced and Full, a **version rail**: a filled node (the engine in use, the large version itself) joined by a line to an open node (the bundled engine, "the fallback"), so no version is written twice. Until the engine files are read the panel says so and shows no version. One line says an update replaces yt-dlp and its challenge scripts only, and that Python, FFmpeg, OpenSSL and the other components change with an app update (Simple: "An update changes only the download engine, not the rest of the app.").
- **Updates.** One panel: a status line (icon, title, a line of detail; a polite live region), then Install (only for a version found in this session, above Check), Check for update / Check again, a note (installs only on Install). Below the panel, **Check for updates** offers *Only when I ask* (default) or *When opening Downwind* ([Alpha Settings Expansion](#alpha-settings-expansion)). States: Not checked yet; Checking; No newer version found (neutral dash icon, "this is the result of that check only"); Update available (download icon); Update found earlier (found by a past check, Check again to install); Check failed. The time of the check is in the detail line in Simple and in a Last check row in Advanced and Full, which also show the official source (yt-dlp releases on GitHub, as text). Full adds a disclosure, collapsed by default, "What is checked before an update is used": signature, SHA-256 integrity, release version, offline compatibility check, automatic fallback, then the limit (these show an update was signed with the pinned key and passes a built-in test, not that it downloads every video). It is worded as rules and says it does not mean a check has passed.
- **Recovery** (in Simple, left out while the bundled engine is in use; see [Profile refinement](#profile-refinement)). A panel with a 4 dp bar at its edge and a tinted fill, apart from Updates: the title Use earlier engine, a profile-aware explanation, then the button, or a plain reason it is unavailable (the bundled engine is in use; the version has not been read), or the busy hint while a download runs. The button's behaviour, busy rules and the absence of a confirmation are unchanged.
- **About** (identical in every profile). A header panel: "Downwind" in the bold heading face over "Media Downloader" in a lighter, spaced weight, faint wind lines at its right edge (decoration only, not announced), a version pill, a status pill and the responsible-download sentence. The heading reads as "Downwind Media Downloader" to a screen reader. Then **Transparency** (Privacy Policy "Provisional", Licenses "Review in progress", each a row with a monochrome icon tile, a line, a pill and a chevron) and **Project** (a Project license panel with a "Not selected" pill: no final license selected, GPL-3.0 remains proposed; a Source code row with the xtditom/Downwind name and an external-link mark that opens the same repository link). The logo stays in Extras.
- **Privacy Policy and Licenses** (identical in every profile). A status panel with pills (In development, Provisional summary or Review in progress) and one sentence. Privacy: On this device; Network connections (YouTube, i.ytimg.com, GitHub as rows); Storage and backups; Your controls. Licenses: Project license; Bundled components (a card each: name, version, license identifier pill, "License text included" or "Text not bundled", the license wording, and a row that opens the existing text viewer); Not yet reviewed (AndroidX and Compose, the Downwind logo, each "Unresolved"). Pills wrap under a large font.
- **Provisional.** The icon glyphs (privacy, licenses, source, external link, recovery, none-found), the wind lines, the 4 dp recovery bar.

## Home and Downloads refinement

Approved by the owner after the Download Engine and About refinement and implemented; verification in [STATUS](STATUS.md). It applies the [profile philosophy](#experience-profile-philosophy) to the areas below only.

- **Home layout.** The Downwind wordmark moves from the top bar into the content, above the link field and its actions. Until there is a result the top bar keeps only the Status Center at the top right. Until a video is found (idle, checking and a failed check) the middle of that group rests at about a quarter of the available height ([HomePresentation](../app/src/engine/kotlin/me/ditom/downwind/presentation/HomePresentation.kt)); the keyboard lifts it only as far as it needs to stay whole. A found video closes the header up: the wordmark moves into the top bar, centred and level with the Status Center, and the link field, actions and hairline follow directly under it with tighter gaps; clearing the result puts everything back. A window too short to spare the room starts at the top. The move is animated with the screen-transition token and snaps when motion is off. **With a result**, one very faint hairline (the theme's hairline colour at 70 %) closes the link section; the wordmark, link section, video information and the Video | Audio only selector stay put and only the format list below them scrolls, without a scrollbar, with no separator between selector and list; the selected format and **Review download** stay above the dock in a panel of their own: a raised fill with one hairline, in every theme, outside the scrolling area, so nothing scrolls behind it. From a font scale of 1.3 the button sits under the choice. Where the list would get less than 180 dp (times a font scale above 1), as in landscape, on a short window, with large text or on a small screen with the keyboard open, the whole page scrolls as one so that nothing is out of reach. A tip keeps its space, unseen, during a check. (Result arrangement, rest rules and selection panel revised December 13, 2026 at the owner's request; owner-approved.) The explanatory paragraph under the actions is gone; "Download only videos you are allowed to." stays in About and in the download review.
- **Link field and check.** The label is "Type or paste a YouTube link". While a check runs, **Cancel** takes the place of Paste in the same row, beside the existing **Checking…** button; the separate message and Cancel button are gone. The row is a polite live region.
- **Loading skeleton.** Plain shapes that outline the video information and the quality choices while the check runs: no text, no request, announced by nothing (the action row does that). The picture box is left out when thumbnails are off. Full motion adds one slow fade of the whole block as a single layer; reduced motion and none keep it still. It is removed on success, failure and cancellation. A cancelled or replaced check's late result is turned away by `LookupGate` ([tests](../app/src/test/java/me/ditom/downwind/HomeDownloadsRefinementTest.kt)).
- **Passing notice.** "Link check cancelled." appears in the shell above the dock and the active-download strip (above the strip beside a side rail), for 5 seconds or the user's accessibility timeout if longer, with a thin line that runs down (not drawn when animations are off; a Dismiss button always works). An *important* notice has no time and waits for Dismiss; none uses that today, and errors keep their place on the screen ([TransientNotice](../app/src/engine/kotlin/me/ditom/downwind/presentation/TransientNotice.kt)).
- **Queue cards.** Kept: hairline card, thumbnail, title, state chip. New: a media icon (a picture with a play mark for video, a note for audio, both with spoken names), a compact **quality badge** (4K, QHD, FHD, HD, SD, Low) shown only when [Quality presentation](#format-selection-and-download-review) resolves to badges, then the real resolution (video only), container and size. The chip says what the job is doing (Preparing, Downloading, Checking, Merging or Processing, Saving) besides Waiting, Paused, Interrupted, Failed, Cancelled and Stopping, so the progress line does not repeat "Downloading". **Pause, Resume or Retry** is a filled button; **More** is at the trailing edge. Every action, its availability and its confirmation are unchanged.
- **Progress** (revised December 15, 2026 at the owner's request; rule in `progressParts`, [CardPresentation](../app/src/engine/kotlin/me/ditom/downwind/presentation/CardPresentation.kt)). **Every profile** has the same four live figures directly on the card, each a part of its own that wraps whole at narrow widths and large text: the percentage, the *estimated* time left ("About 12 s left"), the bytes received of the total ("229 kB of 545 kB") and the speed. **Advanced and Full are equally deep:** the same figures plus which stream is being fetched ("Video stream", "Audio stream") and, outside a transfer, the stage ("Checking the file", "Merging video and audio", "Saving to Downloads"). Advanced also has one compact line with the codec pair and the streams note (for example "H.264 + AAC-LC · 2 streams, merged on this device"); Full keeps those and its other static facts behind Details, which no longer holds any live figure. Nothing is invented: with no total there is no percentage and the bytes read "received"; before the speed is measured the time left reads "Estimating time left…"; with a speed but no total it reads "Time left unknown"; speed and time left exist only while transferring. The strip above the dock uses the same figures without the stage, which its chip already names.
- **History cards.** The same badge and icon. "Completed" is gone: the card gives the time, with the weekday under "Earlier this week" and the date under "Earlier", because the group heading names the day only for Today and Yesterday. Advanced puts the codec pair beside the time ("11:46 PM · H.264 + AAC-LC") and the line wraps when it must; Simple and Full state the time alone. **Open** is the filled primary action, **Remove** (the record only, same confirmation) is beside it, and **More** holds **Share**, **Copy link** and **Delete from device**. An entry kept after an in-app deletion shows a neutral **File deleted** chip and a sentence saying so; **Redownload** takes the place of Open, and Share and Delete from device are disabled. A file that is merely unavailable (moved, renamed, deleted elsewhere, or not visible to the app) keeps the red **File unavailable** chip, is never called deleted and offers no Redownload.
- **Copy link** copies `https://www.youtube.com/watch?v=<ID>`, rebuilt from the stored video ID; it is disabled for anything that is not an 11-character ID. A media address is never involved.
- **Delete from device** asks with a red heading, naming the title, the file and its size, and saying that the history entry is removed with the file unless the **Keep in history for redownload** box is ticked (unchecked by default; offered only where the entry has a trustworthy video ID). It deletes one MediaStore item by its stored identity and only while the row still has the saved name in `Download/Downwind/` and the file opens at its saved size with the content that was published (SHA-256); a renamed, moved, replaced or rewritten file is not touched. While it is read the card says it is checking the file. For an entry without a recorded SHA-256 (made before it was kept) the menu item opens **Delete this file yourself** instead: the app cannot confirm the file, so it points to a file manager and to Remove. A Redownload that brings back identical content [replaces the File deleted entry](ARCHITECTURE.md#saved-files-and-history-integrity). Since the December 13 file-reliability work such a file is marked before the user tries: a warning-coloured **Changed outside Downwind** chip and one sentence, with Open and Share enabled and Delete from device disabled, the same in all profiles ([states](ARCHITECTURE.md#saved-files-and-history-integrity); owner-approved December 13, 2026). Where Android requires the user's consent it asks through its own request (`createDeleteRequest` from Android 11, the recoverable exception on Android 10); an approval is checked, a refusal changes nothing. No storage permission is added. After a *confirmed* in-app deletion the entry is removed or, with the box ticked, kept and marked deleted (one optional `deleted` key in the entry's file; entries written earlier read as not deleted); every other outcome leaves the entry untouched and the row shows **File unavailable** with Open, Share and Delete from device disabled. A file that someone else removed a moment earlier (**already gone**) is not the app's deletion, so the entry stays too. The outcomes are told apart, and only two of them say the file is not there: **deleted** (the delete removed the item, or Android's approved request did and the item is no longer visible) and **already gone** (this very check saw the item and then found it missing). A file that cannot be seen at all is *not* reported as deleted or gone: under scoped storage an empty MediaStore answer also happens when the file is no longer the app's to see (after a reinstall, for instance), so Downwind says "File unavailable. Downwind cannot find or open it, so nothing was deleted." and deletes nothing. Android refusing the delete or the look-up (Denied), MediaStore not answering (Access unavailable), an error, and a name or folder that no longer matches (not the saved file) each have their own message and change nothing. Rules ([historyAfter](../app/src/main/java/me/ditom/downwind/storage/SavedFileRemoval.kt) decides the entry; removal itself: [SavedFileRemoval](../app/src/main/java/me/ditom/downwind/storage/SavedFileRemoval.kt)).
- **Redownload** (the kept entry's primary action) rebuilds the video link from the stored ID (a media address is never involved), switches to Home, fills the link and runs the ordinary check, so the review and the confirmation that follow are the existing ones and nothing downloads before the user confirms. The saved format is preselected only if the new listing still offers exactly that format (matched by its saved file name); otherwise another is preselected and Home says so in plain words ("The format this file was saved in is not offered for this video now, so another is selected. Check it before adding."). It is disabled without a trustworthy 11-character video ID.
- **Profiles on the cards** are in the table under [Experience profile philosophy](#profiles-implemented): rules in `cardFacts` ([ExperienceRules](../app/src/engine/kotlin/me/ditom/downwind/presentation/ExperienceRules.kt)), card lines in [CardPresentation](../app/src/engine/kotlin/me/ditom/downwind/presentation/CardPresentation.kt). Simple has no technical lines and no Details; Advanced has compact inline facts and no Details; Full has a clean card with one Details disclosure that holds every technical fact once. The frame rate is never repeated: where it is above 30 the resolution notation (1080p60) states it, Advanced's codec line leaves it out and Full's Details give it once; a lower rate is not recorded in the saved name, so none is stated.
- The default state of the **Keep in history for redownload** box is a Files & History setting ([Alpha Settings Expansion](#alpha-settings-expansion)). The owner has also observed further problems with file deletion and externally moved files: [DEF-03](BACKLOG.md#def--unresolved-defects), for a separate investigation.
- **Provisional.** The 25 % rest point, the 5-second notice, the skeleton shapes, the two media icons (drawn for Downwind, not from a third-party set).

## Profile refinement

Approved by the owner on December 13, 2026, after a review of the whole app against the [profile philosophy](#experience-profile-philosophy); implemented, then reviewed on the device and approved by the owner; verification and remaining gaps in [STATUS](STATUS.md). Each rule is a function in [ExperienceRules](../app/src/engine/kotlin/me/ditom/downwind/presentation/ExperienceRules.kt). No preference, selection or download behaviour changed.

| Area | Simple | Advanced | Full |
| --- | --- | --- | --- |
| Settings directory row | one line: theme and accent for Appearance; otherwise what the category is for, or "Update available" for a found engine update | description and current choices | as Advanced |
| Accent in the directory with dynamic colours on | "Wallpaper colours" | "Dynamic colours" | "Dynamic colours" |
| Thumbnails switch | **Show video pictures**: from YouTube, kept on this phone, none loaded when off | **Show thumbnails**: where they appear, YouTube's image server, cached | **Show thumbnails**: i.ytimg.com, at most 10 MiB, clearable by Android |
| Active-download strip | stage, percentage, time left, bytes received, speed | adds the stream | as Advanced |
| Engine Recovery panel | left out only while the bundled engine is in use (nothing to go back from); shown when an update is in use or the engine is not yet read | always | always |
| Density hint | spacing only | and controls stay easy to tap | and targets stay at least 48 dp |

The option count and **Recommended** rules of this round were replaced later the same day by [Format selection and download review](#format-selection-and-download-review). The welcome and Experience profile cards describe what each profile has now, and the Review issues engine text names no engine component in Simple. **Owner decisions:** the **Check URL** label stays; the Queue and History card designs stay (the strip shares their progress line).

## Format selection and download review

Approved by the owner on December 13, 2026 and implemented the same day, then revised the same day after the owner's visual review: how the other choices are reached, and what Automatic means. This text replaces the earlier version (no expanders in any profile, plain text in Advanced under Automatic, codec and container variants Full-only). Verification and gaps are in [STATUS](STATUS.md). This is the one specification for Home's choices, Quality presentation and the review. Rules: [FormatPresentation](../app/src/engine/kotlin/me/ditom/downwind/presentation/FormatPresentation.kt) and [ExperienceRules](../app/src/engine/kotlin/me/ditom/downwind/presentation/ExperienceRules.kt).

| | Simple | Advanced | Full |
| --- | --- | --- | --- |
| Listed at first | one curated choice per resolution and frame rate | the same | every selectable choice |
| Other choices of one quality | no control of their own | that quality's **Other formats** disclosure | already listed |
| **Show all available downloads**, below the choices | yes | yes | not needed |
| Codecs | none (every row in the complete list) | compact, on each row | compact, on each row, with the average bitrate when the duration is known |
| Count above the list | none | listed choices (all of them in the complete list) | all choices and the source format count |
| Recommended | never | never | the engine's recommended choice, only if the device can play it and another playable, non-recommended choice sits beside it |
| Audio | by file type, "M4A audio" (by codec, with bitrate, in the complete list) | codec and file type, with bitrate | as Advanced |
| Review | compact summary | labelled rows | labelled rows and Technical details |

- **Curated choice.** The recommended one, else the first playable one, else the first with its warning, so a quality is never hidden. Audio: M4A and OGG (HE-AAC only without AAC-LC). Order within a quality: recommended, playable, then codec (the order used to choose among equals, see [Download preferences](ARCHITECTURE.md#download-preferences)). No raw source stream is offered.
- **Other formats** (Advanced). One disclosure per resolution and frame rate, and one for audio, only where it holds something: "Other formats for FHD 1080p60 (2)" opens to "Hide other formats for …" (below 480p the label is the resolution alone, as Home has no Low name). While closed, a kept variant sits beside the curated choice; opened, it takes its own place again, so picking a row never moves it. What is open lasts as long as the listing. It uses the expandable motion and none when motion is off.
- **Show all available downloads** (Simple and Advanced). Shows the same choices in the same order as Full, with what tells them apart (codecs on every row, audio named by codec, with bitrate), without per-quality disclosures and without Recommended; **Show fewer downloads**, in the same place, returns. It is a temporary view of this listing, for Video and Audio only alike: the profile, the selection, the presentation preference, warnings and the review do not change, and a new or cleared listing starts curated. The list starts at its top after either tap. It is not offered where there is nothing more to show. Stream IDs and other technical details stay Full's.
- **Frame rates.** Choices are told apart by the rate their name states: 48, 50 and 60 stay separate; rates of 30 and below are one. The engine groups a listing's sources the same way ([how a choice is identified](ARCHITECTURE.md#download-flow-and-files)).
- **Row.** Quality badge, FPS badge, resolution and container, then the codec line, then any warning, with the size at the right, centred on the row (under the name where width is short). Badges: SD and above, none for Low; FPS 48, 50 and 60 only; none on audio, on the selection panel or in the review. The resolution notation keeps the rate (1080p60). Groups have no headings; in a complete list the gap between groups is one step larger than inside one. A screen reader hears the FPS badge as "60 frames per second" and the size as "about 145 MB".
- **Recommended** sits under the size in bold, in the primary text colour, with no badge or colour of its own.
- **Size.** "≈ 145 MB" for an estimate; an unknown size is never a number.
- **Quality presentation** (replaces Quality names, offered in every profile): **Automatic** (default: badges in Simple and Advanced, plain text in Full), **Friendly badges**, **Normal text**. Outside the complete list, Simple names audio by file type under all three. The old setting migrates: never chosen to Automatic, friendly to Friendly badges, technical to Normal text ([storage](ARCHITECTURE.md#application-layer-and-platform-boundary)). Queue and History follow it and keep their Low badge; they get no FPS badge.
- **Save folder.** Every text that names it shows the real path, `Download/Downwind`, taken from the publisher: the review, the saved tip, the finished message, save failures, both Delete from device dialogs and the Privacy summary.
- **Selection.** A profile, presentation or view change never reselects. The last other variant selected per kind stays listed in a curated list, naming its codecs. A confirmed download never changes format.
- **Simple review.** Title and media header, one summary panel (format name and size), the destination `Download/Downwind` with a folder icon, any compatibility warning, the codec line of a kept variant, Cancel and Download. The "allowed to" sentence stays in the Advanced and Full review and in About. Confirmation is unchanged.
- **Provisional.** The 48 dp row height and its padding, the neutral FPS badge, and the width rule that moves the size under the name (row width less 72 dp and an 80 dp size column, scaled by the font, leaves less than 120 dp for the name).

## Alpha Settings Expansion

Approved by the owner as a plan on December 13, 2026 ([DEC-18](BACKLOG.md#closed)); implementation and verification state in [STATUS](STATUS.md). It uses the existing AeroFlow components; the directory and other approved screens were not redesigned. **Every default reproduces the earlier behaviour**, so an upgrade needs no migration. New descriptions follow the profile-aware rule above.

| Category | Settings (default first) | Notes |
| --- | --- | --- |
| Appearance | Dark appearance for System: Dark, OLED black; accents add Rose `#EC4899` and Lime `#84CC16`; Surfaces: Neutral, Tinted; Contrast: Standard, Enhanced; typefaces add Manrope; Text size: Follow system, Larger (×1.15), Extra large (×1.3) | Reset covers all of them |
| Preferences | Default media type: Video, Audio only; Preferred quality: Automatic, 4K (2160p), 1440p, 1080p, 720p, 480p, 360p; Frame rate: Automatic, Standard (30 or lower); Video format: Automatic, MP4, WebM; Audio format: Automatic, M4A, OGG; Avoid unplayable presets: on; Downloads at the same time: 1, 2 (added December 15, 2026, [DEC-24](BACKLOG.md#closed)); Notify when downloads complete: on; link to Android notification settings | Has its own Reset. Simple keeps frame rate and both formats under **More options**, open already when one is set |
| Experience | Navigation: Start on (Home, Downloads, Last used), Downloads opens on (Automatic, Queue, History), After adding to queue (Stay on Home, Open Queue), Navigation labels (Icons and labels, Icons only). Home & media adds Download strip on Home: on | The existing Reset covers them |
| Files & History | Save location (read-only); Delete from device starts with: Remove from History, Keep for redownload; picture cache size and Clear; unfinished downloads with Open Queue; Clear History | No Reset |
| Engine | Check for updates: Only when I ask, When opening Downwind; Components | Renamed from Download Engine |
| Support & Diagnostics | none (the page reads and acts on request only) | Readiness, Recent problems, Troubleshooting, Diagnostic report, Report a problem, Known limitations ([design](#support--diagnostics)) |

**Appearance rules.** Order: theme palette, then tint, then contrast, then the accent is derived from the result ([Palette](../app/src/main/java/me/ditom/downwind/ui/theme/Palette.kt)). Tinted mixes the accent into background, surface, raised and hairline (4, 5, 7, 10 %); OLED background and surface stay black; text and status colours are never mixed; Monochrome has no hue, so the choice is disabled with a reason. Enhanced keeps muted text at 7:1 and control outlines at 4.5:1 on every surface, hairlines at 3:1, and draws selection borders 1 dp heavier. Every accent, theme, surface and contrast combination is checked in [SurfaceContrastTest](../app/src/test/java/me/ditom/downwind/SurfaceContrastTest.kt). Text size only enlarges: `max(system, min(system × factor, 2.0))`. It is applied to the whole activity (sheets and dialogs included) and changing it recreates the activity, keeping the screen, the listing and the selection.

**Preferences rules.** They choose what is selected first, never remove a choice, never change a queued job and never start anything ([policy](ARCHITECTURE.md#download-preferences)). **Quality and Avoid unplayable presets are one rule** (revised December 15, 2026 at the owner's request; the switch sits in the Preferred quality group and its hint says what it does, per profile). Automatic selects the highest quality available, with no 1080p ceiling and no part for the Recommended flag: with the switch on the highest playable one, off the highest whatever its compatibility. A set quality is selected when an eligible choice has it, otherwise the closest lower one; only when nothing is lower does it go to the lowest above, and then one quiet line above **Review download** says so, in every profile: "No 720p or lower option works for this video, so 1080p is selected." Quality is a preference, not a limit, so no label says "Up to". With the switch on, a choice marked unplayable is never selected automatically; when no video is eligible nothing is selected, a note takes the place of the selection panel ("No choice here is known to play on this phone, so none is selected. Pick one yourself, or turn off Avoid unplayable presets in Preferences."), the choices stay listed with their warnings and the kind is not changed to Audio only. Frame rate and file format apply within the chosen quality. Turning completion notifications off silences saved files only; progress and failures are still announced.

**Avoid unplayable presets** (all profiles, profile-aware hint, on by default) is part of that rule. Eligible choices are the playable ones with it on and all of them with it off; within one quality and frame rate a playable variant is still taken first. Audio choices carry no compatibility warning, so it does not affect them. Nothing is hidden, and manual selection (including of an unplayable choice), Redownload and the review are unchanged.

**Navigation rules.** When a download finishes successfully, leaves the queue with no job of any kind in it, and the Queue is on screen, the app moves to History, unless Downloads opens on is Queue. A cancelled, failed, paused, interrupted or waiting entry keeps the Queue, removing entries never navigates, and Home, Settings and other screens are left alone. Start on applies to a fresh start only; a share or a notification tap wins over it. Downloads opens on applies when Downloads is entered without a requested tab; a visit under way keeps its tab. Open Queue keeps the "Added" message without **View**. The strip switch affects Home only; the dock badge and notifications stay. Icons only keeps the spoken labels and target sizes.

**Downloads at the same time** ([DEC-24](BACKLOG.md#closed), [architecture](ARCHITECTURE.md#concurrent-downloads)). A segmented control (1 | 2) in Preferences, in every profile, with the existing hint pattern; only the depth of the hint differs (Simple: one at a time is the most reliable on a slow connection; Advanced adds that changing it never stops a running download; Full adds that each download has its own connection, storage check and merge while video lookups still run one at a time). Raising it starts waiting downloads at once if the queue is running; lowering it stops nothing. Reset preferences restores 1. The Queue header names its state: "Downloading", "Downloading 2", with "· N waiting" when others wait; when a pause has stopped the queue, "Downloading · N on hold" with a line saying waiting downloads stay on hold until Start queue, and **Start queue** appears beside the running job. A pause that leaves another job running while others wait shows one notice with the same words in every profile. Every running job has its own progress on its card. The Home strip shows the job that has run longest and a "+1" (read as "1 more download running") when two run; tapping it opens the Queue. There is no Pause all or Cancel all. Notifications: the first running job has the foreground notification; the other has its own with its own Pause and Cancel.

**Clear History** asks with a red heading and says that saved files stay, and that Redownload, File deleted markers and in-app deletion for them are lost.

**Profile differences added.** Progress notification: Simple reads stage, percentage and time left; Advanced and Full add bytes and speed. Engine components: Simple keeps the list closed; Advanced shows names and versions; Full adds licence identifiers and the Android System WebView version.

## Interaction states

*Implemented, checked on the Infinix and approved by the owner, December 15, 2026 ([DEF-11](BACKLOG.md#closed) closed, [VG-34](BACKLOG.md#vg--verification-gaps) open). Strictly visual: no component, layout, Settings preference or behaviour changed.*

**What was wrong.** Material's ripple, the app-wide default, draws three layers (press, hover, focus) over the whole rectangle of the node it is attached to and knows nothing of a rounded shape. Hand-built rows, tiles, segments and dock items (`clickable`, `selectable`, `toggleable` on a rectangle inside a rounded frame) therefore showed a rectangle: a mouse pointer (scrcpy) lit the whole dock cell, a whole segment of a segmented control or a whole Extras entry, and a keyboard focus did the same. Reproduced on the Infinix before the change. A phone that reports a pointer as hovering after a touch (a vendor behaviour) would leave the same layer behind; that cause is a hypothesis for the owner's Realme, which was not available.

**The rule, for every interactive component** (one place: `Feedback` in [Interaction.kt](../app/src/release/kotlin/me/ditom/downwind/ui/components/Interaction.kt), provided as `LocalIndication`):

| State | What is drawn |
| --- | --- |
| Press | A soft layer of the content colour (10 %, 16 % with Enhanced contrast) in the component's own visible shape, faded in and out at the Motion setting's pace (shorter under Reduced, instant under Off and with Android's animations off). It is the only feedback a pointer gives. |
| Hover | **Nothing.** The state is read and ignored, so a mouse, a stylus or a vendor's hover-after-touch leaves no mark. |
| Focus | A 2 dp ring in the same shape (3 dp with Enhanced contrast), in the content colour, **only while the keyboard or a D-pad is driving** (Compose's input mode is Keyboard). A touch never leaves one. A filled accent button uses its label colour so the ring stays visible on the fill. |
| Selection | Not part of this: the accent border, check mark, marker and neutral lift stay with each component. |

**Shapes follow what the eye sees.** `shapedClickable`, `shapedSelectable` and `shapedToggleable` take the shape (`ControlShapes.small`, `.medium`, `.large`, or a custom one). A segment of a segmented control uses its marker's shape and inset (the frame's corner less 3 dp); a dock item uses the dock marker's (inset 6 dp, `Radii.large`), so neither shows a rectangle. A new interactive row must use these, not a bare `clickable`.

**Material parts** (buttons, icon buttons, menu items, dialogs) clip themselves to their own shape. They get `Feedback` without a shape (the press and focus layers fill their own rounded bounds, so they match) and a ripple configuration with the press and focus alphas unchanged and the hover and drag alphas at zero.

**Not under the app's control:** Android's overscroll stretch and window transitions; the pointer cursor and any cursor-style changes drawn by scrcpy or a launcher; a vendor skin that adds its own touch or focus effect outside the app's window; the on-screen keyboard. The Realme's ColorOS behaviour is unverified.

## Support & Diagnostics

*Implemented, checked on the Infinix in a fixture copy, installed over the owner's app and approved by the owner on December 15, 2026 ([IMP-24](BACKLOG.md#imp--improvements-and-deferred-features) partly addressed, decisions [DEC-21 to DEC-23](BACKLOG.md#closed)). No new permission, dependency, Settings preference or network call; Status Center, Queue, History, storage and the engine are unchanged.*

**Purpose.** One Settings page that says what is checkable on this phone, what recently stopped and why, what to try, and how to report a problem, without collecting, sending or changing anything. Rules are in [SupportRules.kt](../app/src/engine/kotlin/me/ditom/downwind/presentation/SupportRules.kt) (pure, tested); the screen is [SupportSettings.kt](../app/src/release/kotlin/me/ditom/downwind/ui/SupportSettings.kt) and [SupportParts.kt](../app/src/release/kotlin/me/ditom/downwind/ui/SupportParts.kt). It uses the shared Settings parts, the status glyphs and the `shaped*` interaction feedback; each essential statement appears once where it applies.

| Section | What it shows | Source |
| --- | --- | --- |
| Readiness | Network, Engine (the Status Center's own report, so the two never disagree), Notifications, Storage, Background activity, Reaching YouTube (always *Not tested*), App update (always *Not checked*). One action per row opens Android's own screen or an app page; "Check again" re-reads. | Android's answers about this app, read off the main thread when the page opens, comes forward or is asked; no polling |
| Recent problems | Failed and interrupted jobs, newest first (3, 5 or 8 by profile), with a plain cause, the Queue's own next step and an age band; the last failed link check of this session. Empty state says "No failed downloads in the Queue", not that nothing ever failed. | The journal's phase, reason code and time only; the link-check category held in memory ([ARCHITECTURE](ARCHITECTURE.md#support-and-diagnostics)) |
| Troubleshooting | Seven entries (link check fails, stops in the background, slow or interrupted, not enough space, file missing or will not play, engine after YouTube changes, no notifications). Entries matching a current finding show **Applies now**, sort first and, in Full, start open. | `topics()` in the rules |
| Diagnostic report | **Create report** builds the text on request and shows it exactly as it will be copied or shared; Copy (clipboard) and Share (Android's share sheet, text only). A "What is in the report" disclosure, open in Full. | [DiagnosticReport.kt](../app/src/engine/kotlin/me/ditom/downwind/presentation/DiagnosticReport.kt) |
| Report a problem | Opens the repository's GitHub issues in the browser, user-initiated, with one warning that issues are public. Nothing is filled in. | [DocumentLinks](../app/src/release/kotlin/me/ditom/downwind/ui/DocumentLinks.kt) |
| Known limitations | Seven plain statements (register below). | |
| In development | One compact panel listing what is not built. | |

**State vocabulary.** *No problem found* (Android answered and nothing is wrong; never "ready", never a promise that a download will work), *Needs attention*, *Problem*, *Could not tell* (the answer could not be read), *Not available on this Android*, *Not tested*. Unknown, unavailable and untested never read as a pass. The "does not guarantee a download will work" line and the "some phone makers add limits Android cannot report" line appear once, under Readiness.

**Profile depth** (`supportDepth`; the screen does not branch on the profile). The report text is identical in all three.

| | Simple | Advanced | Full |
| --- | --- | --- | --- |
| Readiness line | Plain ("Connected", "Plenty of free space") | Adds the connection kind, the engine version and battery optimisation | Adds "confirmed by Android", the space band's limit, the engine source and the standby bucket |
| Recent problems | 3; cause and next step | 5; adds when it happened | 8; adds the exact code (for example `TRANSFER_TLS`) |
| Troubleshooting | What to do | Adds the likely cause | Adds a technical note; matching entries start open |
| "What is in the report" | Closed | Closed | Open |

**Report privacy: by construction, not by cleaning.** The report is built only from [DiagnosticFacts](../app/src/engine/kotlin/me/ditom/downwind/presentation/DiagnosticReport.kt), a closed list of enums, booleans, bounded numbers and four version strings; there is no free-text field. Stored jobs are reduced in one place (`journalFacts` in [SupportSources.kt](../app/src/release/kotlin/me/ditom/downwind/SupportSources.kt)) to phase, the stored failure code and a time; the code is recognised against the enums that produce it, so stored text never travels on. The rule files import no queue, history, storage or Android type (a test checks it). Version strings and the maker and model must match a short plain alphabet or become "unknown"; the whole text is capped at 3,000 characters. Included: app and Android versions, the phone's maker and model ([DEC-21](BACKLOG.md#closed)), WebView and engine versions, the behaviour-changing settings, Android's answers, queue counts by phase, up to eight problem lines and the last link-check category. Left out: links, titles, file names, folders, History, accounts, cookies, identifiers, logs and stack traces.

**Known limitations register.** Reviewed at every release; a limitation that is no longer true is removed from the page and here.

| Statement | Source | Reviewed |
| --- | --- | --- |
| Unpublished alpha | [STATUS](STATUS.md), [RELEASE_ENGINE](RELEASE_ENGINE.md#open-blockers) | December 15, 2026 |
| Single public YouTube videos only | [REQUIREMENTS](REQUIREMENTS.md#scope-limits-and-open-decisions), [IMP-09](BACKLOG.md#imp--improvements-and-deferred-features), IMP-11 | December 15, 2026 |
| Up to two downloads at a time; one by default | [DEC-24](BACKLOG.md#closed), [AGENTS](../AGENTS.md#engineering), `DownloadManager` | December 15, 2026 |
| YouTube changes can break downloads until the engine is updated; updates are never installed on their own | [ENGINE_UPDATES](ENGINE_UPDATES.md) | December 15, 2026 |
| Background downloads depend on the phone; tested mainly on Android 13, Android 14+ untested (Full says so) | [RB-06](BACKLOG.md#rb--release-blockers), [VG-35](BACKLOG.md#vg--verification-gaps) | December 15, 2026 |
| No check for a newer app version | [IMP-08](BACKLOG.md#imp--improvements-and-deferred-features), Status Center's app row | December 15, 2026 |
| Not every phone plays every format or quality | [Avoid unplayable presets](#alpha-settings-expansion) | December 15, 2026 |

**Left for later, shown only as one line under "In development":** a saved problem history, exportable reviewed logs, a connection self-test, guidance per phone maker and an app-update check ([IMP-25 to IMP-29](BACKLOG.md#imp--improvements-and-deferred-features)).

## Motion and accessibility (implemented)

**Normal** looks as the Follow system column does with Android animations on, whatever Android is set to. It runs Compose's animations on Downwind's own duration scale ([AppMotionScale](../app/src/main/java/me/ditom/downwind/AppMotionScale.kt)); Android's settings are only read. What Android itself draws or moves (overscroll stretch, window transitions, the keyboard) still follows Android, and so does the press layer of the Material parts that keep one ([interaction states](#interaction-states)).

| Transition | Follow system | Reduced | Off, or Android animations off (all but Normal) |
| --- | --- | --- | --- |
| Screen changes | short fade | none | none |
| Extras panel | slide and fade | fade | instant |
| Tips | rotate with a fade | rotate, instant | no rotation |
| Dock and segmented markers | stretch and settle, slide | fade | snap |

Progress indicators for real work still move.

Targets are at least 48 dp, the selected dock item has a shape behind its icon as well as a colour, status states differ by shape, and the content behind the Extras panel is hidden from accessibility services, and the panel keeps keyboard focus inside until it closes. Keyboard order was checked on a device in Stage 5B. A screen reader (TalkBack) has not been run.

## Provisional

Every visual value listed [above](#provisional) and the wording of tips and profile descriptions, the 8 second tip interval and the 600 dp rail threshold.

Text shown by the screens is in [strings.xml](../app/src/release/res/values/strings.xml). A few Context-free texts stay in Kotlin on purpose ([Stage 5A](#stage-5a-verification-and-consistency-no-visual-change)).

## Deferred

Translations, an app update check, Downloads and Advanced tools settings, and anything the [roadmap](ROADMAP.md#later-milestones) lists as later.

## Undecided

Decided in 1.2E.30C: palette, typography, logo and app icon, motion language and the OLED treatment, as a foundation. The final card, button and dock styling, the Custom colour picker's look and the layout on wide windows stay open for owner-led refinement ([design intentions](REQUIREMENTS.md#design-intentions)).
