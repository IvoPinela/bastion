package dev.bastion.app.data.finance

import android.util.Xml
import dev.bastion.app.domain.finance.FeedItem
import java.io.ByteArrayInputStream
import org.xmlpull.v1.XmlPullParser

/**
 * The items of an RSS feed. Document types and entity declarations are refused: they are
 * how XML entity attacks are written. Zero bytes (UTF-16) would hide them.
 */
internal fun readFeed(data: ByteArray): List<FeedItem> {
    val raw = String(data, Charsets.ISO_8859_1)
    require("<!DOCTYPE" !in raw && "<!ENTITY" !in raw && '\u0000' !in raw) { "Unsafe XML." }

    val parser = Xml.newPullParser()
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
    parser.setInput(ByteArrayInputStream(data), null)

    val items = mutableListOf<FeedItem>()
    var fields: MutableMap<String, StringBuilder>? = null
    var itemDepth = 0
    var field: StringBuilder? = null
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
        when (event) {
            XmlPullParser.START_TAG -> {
                if (fields == null && parser.name == "item" && parser.depth == 3) {
                    fields = mutableMapOf()
                    itemDepth = parser.depth
                } else if (fields != null && parser.depth == itemDepth + 1 &&
                    parser.namespace.isEmpty()
                ) {
                    // Only the first of each tag counts.
                    field = if (parser.name in fields!!) null
                    else StringBuilder().also { fields!![parser.name] = it }
                }
            }
            XmlPullParser.TEXT -> field?.append(parser.text)
            XmlPullParser.END_TAG -> {
                val open = fields
                if (open != null && parser.depth == itemDepth) {
                    fun of(name: String) = open[name]?.toString().orEmpty()
                    items += FeedItem(of("title"), of("link"), of("source"), of("pubDate"),
                        of("description"))
                    fields = null
                } else if (parser.depth == itemDepth + 1) {
                    field = null
                }
            }
        }
        event = parser.next()
    }
    return items
}
