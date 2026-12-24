package me.ditom.downwind.appupdate

import java.io.IOException
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import javax.xml.parsers.ParserConfigurationException
import javax.xml.parsers.SAXParserFactory
import me.ditom.downwind.presentation.ReleaseVersion
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

/*
 * The public releases feed of the repository (Atom). It is untrusted input, so it is bounded, decoded strictly and
 * refused when it declares a document type or an entity, which leaves no way to define an internal or external entity.
 * External entities are also switched off in the parser and resolving one always fails.
 */

internal const val RELEASE_FEED_URL = "$REPOSITORY/releases.atom"
internal const val MAX_FEED_BYTES = 1024L * 1024

/** GitHub lists at most this many releases in the feed, so a full one may not show every release. */
internal const val FEED_ENTRIES = 10

private const val ATOM = "http://www.w3.org/2005/Atom"
private const val TAG_PREFIX = "$REPOSITORY/releases/tag/"

/** The tags in a feed that are version names, newest entry first, and how many entries the feed had. */
internal data class ReleaseFeed(val tags: List<String>, val entries: Int) {
    companion object {
        /** Null for anything that is not a well-formed, safe Atom feed. */
        fun parse(bytes: ByteArray): ReleaseFeed? {
            if (bytes.isEmpty() || bytes.size > MAX_FEED_BYTES) return null
            val text = try {
                Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
            } catch (_: CharacterCodingException) {
                return null
            }
            // Release notes in the feed are escaped text, so these can only be real declarations.
            if ('\u0000' in text || text.contains("<!DOCTYPE", ignoreCase = true) ||
                text.contains("<!ENTITY", ignoreCase = true)
            ) return null
            val handler = FeedHandler()
            try {
                val factory = SAXParserFactory.newInstance()
                factory.isNamespaceAware = true
                // Not every parser knows these; the refusal above and the resolver below do not depend on them.
                for (feature in listOf("external-general-entities", "external-parameter-entities")) {
                    try {
                        factory.setFeature("http://xml.org/sax/features/$feature", false)
                    } catch (_: SAXException) {
                    } catch (_: ParserConfigurationException) {
                    }
                }
                factory.newSAXParser().parse(InputSource(StringReader(text)), handler)
            } catch (_: SAXException) {
                return null
            } catch (_: IOException) {
                return null
            } catch (_: ParserConfigurationException) {
                return null
            }
            return ReleaseFeed(handler.tags.distinct(), handler.entries)
        }
    }

    private class FeedHandler : DefaultHandler() {
        val tags = ArrayList<String>()
        var entries = 0
            private set
        private var depth = 0
        private var inEntry = false

        override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
            depth++
            when {
                depth == 1 -> if (uri != ATOM || localName != "feed") throw SAXException("Not an Atom feed")
                depth == 2 && uri == ATOM && localName == "entry" -> {
                    inEntry = true
                    entries++
                }
                depth == 3 && inEntry && entries <= FEED_ENTRIES && uri == ATOM && localName == "link" &&
                    attributes.getValue("rel") == "alternate" -> attributes.getValue("href")?.let(::take)
            }
        }

        override fun endElement(uri: String, localName: String, qName: String) {
            if (depth == 2) inEntry = false
            depth--
        }

        override fun resolveEntity(publicId: String?, systemId: String?): InputSource =
            throw SAXException("External entities are refused")

        /** Only this repository's own tag pages, and only tags that are a version name exactly. */
        private fun take(href: String) {
            val tag = href.takeIf { it.startsWith(TAG_PREFIX) }?.removePrefix(TAG_PREFIX) ?: return
            val name = tag.takeIf { it.startsWith("v") }?.drop(1) ?: return
            if (ReleaseVersion.parse(name)?.name == name) tags += tag
        }
    }
}
