package me.ditom.downwind

import android.content.Context
import android.content.Intent
import android.text.SpannableString
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.ditom.downwind.engine.SharedLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** Share intents as Android delivers them, and the stored theme. Needs no network and starts no job. */
@RunWith(AndroidJUnit4::class)
class IntakeDeviceTest {
    private val link = "https://youtu.be/dQw4w9WgXcQ"
    private val accepted = SharedLink.Accepted("dQw4w9WgXcQ")

    private fun send(type: String? = "text/plain") = Intent(Intent.ACTION_SEND).setType(type)

    @Test
    fun readsPlainTextShares() {
        assertEquals(accepted, SharedLink.fromIntent(send().putExtra(Intent.EXTRA_TEXT, "Look $link")))
        // Apps may send styled text.
        assertEquals(accepted, SharedLink.fromIntent(send().putExtra(Intent.EXTRA_TEXT, SpannableString(link))))
        assertEquals(SharedLink.Empty, SharedLink.fromIntent(send()))
        assertEquals(SharedLink.Empty, SharedLink.fromIntent(send().putExtra(Intent.EXTRA_TEXT, 7)))
        assertEquals(
            SharedLink.Unsupported,
            SharedLink.fromIntent(send().putExtra(Intent.EXTRA_TEXT, "a ".repeat(SharedLink.MAX_LENGTH))),
        )
    }

    @Test
    fun ignoresOtherIntents() {
        assertNull(SharedLink.fromIntent(send("text/html").putExtra(Intent.EXTRA_TEXT, link)))
        assertNull(SharedLink.fromIntent(Intent(Intent.ACTION_VIEW).putExtra(Intent.EXTRA_TEXT, link)))
        assertNull(SharedLink.fromIntent(Intent(Intent.ACTION_MAIN)))
        assertNull(SharedLink.fromIntent(Intent(LaunchRequests.SHOW_QUEUE)))
    }

    @Test
    fun themeChoiceIsStored() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val stored = context.getSharedPreferences("intake-test", Context.MODE_PRIVATE)
        try {
            assertEquals(ThemeChoice.SYSTEM, AppPreferences(stored).theme)
            InstrumentationRegistry.getInstrumentation().runOnMainSync { AppPreferences(stored).theme = ThemeChoice.DARK }
            assertEquals(ThemeChoice.DARK, AppPreferences(stored).theme)
        } finally {
            context.deleteSharedPreferences("intake-test")
        }
    }
}
