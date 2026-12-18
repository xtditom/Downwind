package me.ditom.downwind.presentation

/** Where the text of a license that the app package carries can be read. */
internal sealed interface NoticeSource {
    /** A file under the app's assets. */
    data class Asset(val path: String) : NoticeSource

    /** A file inside the bundled Python packages (`assets/python-wheels.zip`). */
    data class Wheel(val entry: String) : NoticeSource
}

internal class NoticeText(val label: String, val source: NoticeSource)

/**
 * One bundled component, with the license as the project's own records or the component's bundled files state it. A
 * component with no [texts] has no license text in the app package. This is a record of what is known, not a legal
 * review ([THIRD_PARTY_NOTICES.md]).
 */
internal class Notice(
    val name: String,
    val version: String?,
    /** The short license identifier, as the notice below states it (SPDX style where one exists). */
    val identifier: String,
    /** The license as the project's records or the component's bundled files state it, with any condition. */
    val license: String,
    val texts: List<NoticeText> = emptyList(),
)

/** The facts behind the in-app Licenses page. Versions are the project's pins, checked against the build file by a test. */
internal object Notices {
    /** Downwind's own license, with the full text in the app package. Not counted among the bundled components. */
    val project = Notice(
        "Downwind", null, "GPL-3.0-or-later", "GNU General Public License, version 3 or later",
        listOf(NoticeText("GNU GPL version 3", NoticeSource.Asset("licenses/GPL-3.0.txt"))),
    )

    val bundled: List<Notice> = listOf(
        Notice(
            "Python (CPython)", "3.14.10", "PSF-2.0", "Python Software Foundation License",
            listOf(NoticeText("License", NoticeSource.Asset("python-probe/lib/python3.14/LICENSE.txt"))),
        ),
        Notice(
            "Libraries built into Python", null, "MIT, BSD, bzip2, public domain",
            "libffi (MIT), bzip2 (bzip2 license), liblzma from XZ Utils (public domain), Zstandard (BSD-3-Clause), " +
                "HACL* (MIT), SQLite (public domain), and the code CPython includes, such as Expat and libmpdec, " +
                "as CPython's own license document lists it",
            listOf(
                NoticeText("CPython incorporated software", NoticeSource.Asset("licenses/CPython-incorporated.txt")),
                NoticeText("libffi", NoticeSource.Asset("licenses/libffi-MIT.txt")),
                NoticeText("bzip2", NoticeSource.Asset("licenses/bzip2-LICENSE.txt")),
                NoticeText("XZ Utils", NoticeSource.Asset("licenses/xz-COPYING.txt")),
                NoticeText("Zstandard", NoticeSource.Asset("licenses/zstd-BSD.txt")),
                NoticeText("HACL*", NoticeSource.Asset("licenses/HACL-MIT.txt")),
                NoticeText("SQLite", NoticeSource.Asset("licenses/SQLite.txt")),
            ),
        ),
        Notice(
            "FFmpeg and FFprobe", "8.1.4", "LGPL-2.1-or-later", "LGPL 2.1 or later (the build configuration disables GPL, version 3 and nonfree parts)",
            listOf(
                NoticeText("COPYING.LGPLv2.1", NoticeSource.Asset("ffmpeg-licenses/COPYING.LGPLv2.1")),
                NoticeText("LICENSE.md", NoticeSource.Asset("ffmpeg-licenses/LICENSE.md")),
            ),
        ),
        Notice(
            "OpenSSL", "3.5.10", "Apache-2.0", "Apache License 2.0, with the BeeWare MIT notice for the Android build recipe",
            listOf(
                NoticeText("LICENSE.txt", NoticeSource.Asset("openssl-licenses/LICENSE.txt")),
                NoticeText("BeeWare-LICENSE", NoticeSource.Asset("openssl-licenses/BeeWare-LICENSE")),
                NoticeText("ACKNOWLEDGEMENTS.md", NoticeSource.Asset("openssl-licenses/ACKNOWLEDGEMENTS.md")),
            ),
        ),
        Notice(
            "yt-dlp", "2026.11.23", "Unlicense", "Unlicense, as declared in the bundled package",
            listOf(NoticeText("LICENSE", NoticeSource.Wheel("yt_dlp-2026.11.23.dist-info/licenses/LICENSE"))),
        ),
        Notice(
            "yt-dlp-ejs", "0.8.0", "Unlicense AND MIT AND ISC", "Unlicense AND MIT AND ISC, as declared in the bundled package",
            listOf(NoticeText("LICENSE", NoticeSource.Wheel("yt_dlp_ejs-0.8.0.dist-info/licenses/LICENSE"))),
        ),
        Notice(
            "certifi", "2026.11.20", "MPL-2.0", "MPL-2.0, as declared in the bundled package",
            listOf(
                NoticeText("LICENSE", NoticeSource.Wheel("certifi-2026.11.20.dist-info/licenses/LICENSE")),
                NoticeText("MPL-2.0", NoticeSource.Asset("licenses/MPL-2.0.txt")),
            ),
        ),
        Notice(
            "Manrope (font, Latin subset)", null, "OFL-1.1", "SIL Open Font License 1.1",
            listOf(NoticeText("OFL.txt", NoticeSource.Asset("licenses/Manrope-OFL.txt"))),
        ),
        Notice(
            "AndroidX, Jetpack Compose, Kotlin and Guava", null, "Apache-2.0",
            "Apache License 2.0, as declared in each library's package description; the AndroidX libraries carry the same text in their archives",
            listOf(NoticeText("Apache-2.0", NoticeSource.Asset("licenses/Apache-2.0.txt"))),
        ),
        Notice(
            "Checker Framework annotations", null, "MIT", "MIT License, as carried in the library archive (annotations only)",
            listOf(NoticeText("LICENSE", NoticeSource.Asset("licenses/CheckerFramework-MIT.txt"))),
        ),
        Notice(
            "Material Symbols (four icons)", null, "Apache-2.0", "Apache License 2.0, Copyright Google LLC",
            listOf(NoticeText("Apache-2.0", NoticeSource.Asset("licenses/Apache-2.0.txt"))),
        ),
    )
}
