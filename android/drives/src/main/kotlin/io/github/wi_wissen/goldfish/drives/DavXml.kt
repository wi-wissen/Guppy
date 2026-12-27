// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.drives

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import javax.xml.parsers.ParserConfigurationException
import javax.xml.parsers.SAXParserFactory

/** One `response` of a multistatus answer (RFC 4918). */
internal class DavResponse(
    val href: String,
    val isFolder: Boolean,
    val size: Long,
    val modified: Instant?,
    val etag: String?,
)

/** Reads the answer to PROPFIND. The server may be anyone's: no DTD, no entities, a limit for everything. */
internal object DavXml {
    const val MAX_BYTES = 16 * 1024 * 1024
    private const val MAX_TEXT = 16 * 1024
    private const val MAX_DEPTH = 64

    fun parse(bytes: ByteArray): List<DavResponse> {
        val text = try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
        } catch (error: CharacterCodingException) {
            throw DriveException(DriveProblem.OTHER, "answer is not UTF-8", error)
        }
        // Without a DTD there are no entities to expand and none to load from elsewhere.
        if ("<!" in text.replace("<![CDATA[", "").replace("<!--", "")) throw DriveException(DriveProblem.OTHER, "answer with a DTD")
        val handler = Handler()
        try {
            val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
            factory.newSAXParser().xmlReader.apply {
                contentHandler = handler
                errorHandler = handler
                setEntityResolver { _, _ -> throw SAXException("entity") }
                parse(InputSource(StringReader(text)))
            }
        } catch (error: SAXException) {
            throw DriveException(DriveProblem.OTHER, "answer is not XML", error)
        } catch (error: ParserConfigurationException) {
            throw DriveException(DriveProblem.OTHER, "no XML parser", error)
        }
        return handler.responses
    }

    private class Handler : DefaultHandler() {
        val responses = ArrayList<DavResponse>()
        private val path = ArrayList<String>()
        private val text = StringBuilder()
        private var href = ""

        // The properties of one propstat count only if its status is a success.
        private var found = HashMap<String, String>()
        private var good = HashMap<String, String>()
        private var status = ""
        private var gone = false

        override fun startElement(uri: String?, localName: String, qName: String?, attributes: Attributes?) {
            if (path.size >= MAX_DEPTH) throw SAXException("too deep")
            val name = if (uri == "DAV:") localName else "?"
            path += name
            text.setLength(0)
            when (name) {
                "response" -> { href = ""; good = HashMap(); gone = false }
                "propstat" -> { found = HashMap(); status = "" }
                "collection" -> if (path.getOrNull(path.size - 2) == "resourcetype") found["collection"] = ""
            }
        }

        override fun characters(chars: CharArray, start: Int, length: Int) {
            if (text.length + length > MAX_TEXT) throw SAXException("text too long")
            text.append(chars, start, length)
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            val name = path.removeAt(path.size - 1)
            val parent = path.lastOrNull()
            when {
                name == "href" && parent == "response" -> if (href.isEmpty()) href = text.trim().toString()
                name == "status" && parent == "propstat" -> status = text.trim().toString()
                name == "status" && parent == "response" -> gone = !isSuccess(text.trim().toString())
                parent == "prop" && name != "?" && name != "resourcetype" -> found[name] = text.trim().toString()
                name == "propstat" -> if (status.isEmpty() || isSuccess(status)) good.putAll(found)
                name == "response" -> if (href.isNotEmpty() && !gone) {
                    responses += DavResponse(
                        href, "collection" in good, good["getcontentlength"]?.toLongOrNull()?.takeIf { it >= 0 } ?: -1,
                        good["getlastmodified"]?.let(::date), good["getetag"]?.takeIf(::isTag),
                    )
                }
            }
            text.setLength(0)
        }

        /** "HTTP/1.1 200 OK" */
        private fun isSuccess(line: String) = line.split(' ').getOrNull(1)?.startsWith("2") == true

        /** Goes back into a header: nothing but a tag. */
        private fun isTag(tag: String) = TAG.matches(tag)
    }

    private val TAG = Regex("(W/)?\"[\\x21\\x23-\\x7e]{0,500}\"")
    private val RFC_1123 = DateTimeFormatter.RFC_1123_DATE_TIME.withLocale(Locale.ENGLISH)

    fun date(text: String): Instant? = try {
        ZonedDateTime.parse(text, RFC_1123).toInstant()
    } catch (_: DateTimeParseException) {
        null
    }
}
