# Design system

How the app is organised and how it behaves, as of Phase 1.2E.30A. This is the experience architecture, not the visual identity. Boundaries between UI and engine are in [architecture](ARCHITECTURE.md#application-layer-and-platform-boundary).

Each section is labelled:

| Label | Meaning |
| --- | --- |
| **Approved** | Decided by the owner. Change only with approval. |
| **Implemented** | What the `release` and `internal` builds do today. |
| **Planned** | Approved by the owner for later UI work and **not built**. The implemented sections still describe the app until it is. |
| **Provisional** | A placeholder choice that the visual design may replace freely. |
| **Deferred** | Not built. Needs its own approval. |
| **Undecided** | The project's identity. Nothing here should be read as a decision. |

## Approved decisions

- Three experience profiles, **Simple**, **Advanced** and **Full**. They change how much is shown, never what the app can do. They are not paid tiers.
- A first-launch welcome asks for a profile and recommends Simple. Existing installations see it once and lose nothing. The profile can be changed later in Extras and Settings.
- A floating dock of three items: **Home | Downloads | Extras**. Downloads is the downloads center, with Queue and History tabs. Extras opens a panel from the left and leaves the current destination selected.
- Home has centred branding, a status indicator at the top right, one link field, Paste, **Check URL** and tips. Check URL never downloads.
- Switching profile never changes or clears the selected format, including one picked through temporary advanced access.
- The default selection is provisional. It prefers a format the device can play and never hides a compatibility warning.
- Motion preferences obey Android's accessibility setting. The app can only reduce motion.
- Theme, terminology and motion are independent of the profile.
- `ACCESS_NETWORK_STATE` may be used to show the connectivity Android reports, read only when asked for or on return to the app. No polling.

## Approved future refinements (planned, not in E30A)

Approved by the owner on December 11, 2026, after Phase 1.2E.30A. Recording them does not start a milestone: implementation still [needs approval](../AGENTS.md#owner-approval).

| Area | E30A today (implemented) | Approved refinement (planned) |
| --- | --- | --- |
| Settings and About in Extras | Collapsed rows with dropdown arrows that reveal shortcuts. | Permanently expanded, with child entries always visible and no dropdown arrows. |
| Hierarchy in Extras | A detached list. | A visually connected tree: subtle branch lines and consistent indentation, replacing the list layout. |
| Profile switcher in Extras | Three full-width radio rows. | A more compact component, designed in the visual-design milestone. |
| Settings categories | Appearance, Experience, Engine & Updates. | About five or six main categories at most; related future functionality is grouped inside them. |
| Privacy and licenses | Short Privacy and License sections on the About screen. | Dedicated **Privacy Policy** and **Licenses** pages, linking to the relevant official documents on GitHub or a future website when they exist. |
| Home tips | A card in the Home content with previous and next arrows, a counter and **Hide tips**. | A subtle presentation near the bottom, above the dock, with none of those controls. |
| Tip settings | Hidden from Home or Settings; re-enabled in Settings. | Configured only in Settings. Tips still obey the motion and accessibility preferences. |
| Pausing tips | Rotation stops while typing, during a lookup, after previous or next, and with motion off. Touching or focusing a tip does not pause it. | Rotation pauses while the tip is touched or has accessibility focus. |

## Profiles (implemented)

[ExperienceRules.kt](../app/src/engine/kotlin/me/ditom/downwind/presentation/ExperienceRules.kt) is the one place that decides what a profile shows.

| | Simple | Advanced | Full |
| --- | --- | --- | --- |
| Quality, real resolution, container, size | yes | yes | yes |
| Compatibility warnings, errors, download controls | yes | yes | yes |
| Codec and frame rate | after **More options** | yes | yes |
| Other formats of one quality | after **More options** | per group | per group |
| Stream IDs, average bitrate, media type, byte count | no | no | selected format, **Technical details** |
| Stream IDs in Queue, media type in History | no | no | yes |
| Quality names | always friendly | friendly or technical | friendly or technical |

- **More options for this download** gives Simple the Advanced view for the current listing only.
- Friendly names carry the real height: Low (below 480p), SD, HD (720p), FHD (1080p), QHD (1440p), 4K (2160p). Technical names are the height alone. Audio is named by file type or codec, never by a resolution.
- Only formats the listing offers are shown. Sizes, frame rates and combinations are never invented, and an average bitrate appears only when the duration is known.

### Rules for new features

1. A control that starts, stops or removes something, and any warning or error, is shown in every profile.
2. Information that helps choose or diagnose goes in Advanced or Full. Add it to `Details` and read it from there; screens do not branch on the profile name.
3. Nothing may be reachable in one profile only. A simpler profile needs a visible way to the same choice.
4. A selection stays visible and marked when the profile changes.
5. A tip describes something that exists today, and lists the profiles it is true for.

## Screens (implemented)

**Welcome.** Shown while no profile is stored. A link shared at that moment is kept and appears on Home after the choice.

**Navigation.** The dock floats above the system gesture area. Downloads carries the number of running and waiting jobs. While a job runs, a strip above the dock shows its title and real progress; tapping it opens the queue. Wide (600 dp or more) and landscape windows use a side rail with the same three items and put the strip above the content. Back closes Extras, then Settings or About, then returns from Downloads to Home, then leaves.

**Home.** Link field labelled "Type or paste a link", a small Paste button and **Check URL**. After a listing, formats are grouped by quality, video first, then audio, with the recommended choice of each group in front. The preselected choice is the best recommended, playable video up to 1080p, otherwise the closest ([rule](../app/src/engine/kotlin/me/ditom/downwind/presentation/FormatPresentation.kt)). Adding to the queue still asks for confirmation.

**Tips.** One local tip, changing every 8 seconds only while Home is in front and nothing is being typed or looked up. Using previous or next stops rotation until Home is entered again. Tips can be hidden and re-enabled in Settings.

**Status Center.** The Home icon has five states, each with its own shape and spoken label:

| State | When |
| --- | --- |
| Checking | An engine status or update request is running. |
| Problem | Android reports no network. |
| Attention | The network is not validated, the engine is changing, the last update check failed, or it found a newer engine. |
| Unknown | Android's report could not be read. |
| Ready | No known issue. It does not claim that a download will work or that anything is current. |

The popup shows the connectivity Android reports, the engine version and whether it is bundled or updated, the last update check with its time, and the app version. It offers Android's network settings, the existing verified engine update check, engine management and Refresh. Opening Home or the popup does not start Python or send a request. There is no app update check, so none is claimed.

**Downloads.** Queue and History tabs. Entering without a requested tab shows Queue while it has any entry, otherwise History. A notification opens its own tab, and the tab never changes while the user is on it. Operations and confirmations are those of 1.2E.29.

**Extras.** A branding placeholder, the version, the profile switcher, and Settings and About with expandable shortcuts. **Settings** has the categories that have controls: Appearance (theme, motion), Experience (profile, quality names, tips) and Engine & Updates. There is no Downloads or Advanced tools category because there is nothing to put in one. **About** states privacy, the license status (none chosen yet) and the source link, which opens only on a tap.

## Motion and accessibility (implemented)

| Transition | Follow system | Reduced | Off, or Android animations off |
| --- | --- | --- | --- |
| Screen changes | short fade | none | none |
| Extras panel | slide and fade | fade | instant |
| Tips | rotate with a fade | rotate, instant | no rotation |

Progress indicators for real work still move.

Targets are at least 48 dp, the selected dock item has a shape behind its icon as well as a colour, status states differ by shape, and the content behind the Extras panel is hidden from accessibility services. Screen reader and keyboard use have not been tested, and the panel does not trap keyboard focus.

## Provisional

Everything visual: the default Material 3 colour scheme and type, system fonts, card, button and dock shapes and elevation, spacing, transition durations, the status, Extras, back and expand glyphs drawn for this milestone, the "Downwind" text used as branding, the wording of tips and profile descriptions, the 8 second tip interval, the 600 dp rail threshold and the 1080p preselection limit.

Text shown by the new and rewritten composables is in [strings.xml](../app/src/release/res/values/strings.xml). Queue and History labels, view-model messages and notifications are still in Kotlin.

## Deferred

OLED theme, translations, an app update check, Downloads and Advanced tools settings, and anything the [roadmap](ROADMAP.md#later-milestones) lists as later.

## Undecided

Colour palette, typography, logo and app icon, icon style, final card, button and dock styling, motion language and the OLED treatment belong to the [UI/UX design milestone](REQUIREMENTS.md#design-intentions).
