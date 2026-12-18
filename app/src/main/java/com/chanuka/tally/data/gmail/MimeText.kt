package com.chanuka.tally.data.gmail

import java.util.Base64

/** Turns Gmail message parts into plain text that the receipt readers can scan. */
object MimeText {
    data class Part(
        val mimeType: String, val data: String?, val parts: List<Part> = emptyList(),
        val filename: String = "", val attachmentId: String? = null, val size: Int = 0,
    )

    /** PDF attachments anywhere in the email. */
    fun pdfs(root: Part): List<com.chanuka.tally.domain.parse.PdfRef> {
        val out = mutableListOf<com.chanuka.tally.domain.parse.PdfRef>()
        fun walk(p: Part) {
            val isPdf = p.mimeType.equals("application/pdf", true) || p.filename.endsWith(".pdf", true)
            if (isPdf && p.attachmentId != null) out += com.chanuka.tally.domain.parse.PdfRef(p.attachmentId, p.filename, p.size)
            p.parts.forEach(::walk)
        }
        walk(root)
        return out
    }

    /** Gmail sends bodies as base64url without padding. */
    fun decode(data: String): String = try {
        String(Base64.getUrlDecoder().decode(data.trim().replace("=", "")), Charsets.UTF_8)
    } catch (_: IllegalArgumentException) {
        ""
    }

    /** Prefers text/plain; falls back to text/html with tags removed. */
    fun extract(root: Part): String {
        val plain = mutableListOf<String>()
        val html = mutableListOf<String>()
        fun walk(p: Part) {
            when {
                p.mimeType.startsWith("text/plain") && p.data != null -> plain += decode(p.data)
                p.mimeType.startsWith("text/html") && p.data != null -> html += decode(p.data)
            }
            p.parts.forEach(::walk)
        }
        walk(root)
        val text = if (plain.any { it.isNotBlank() }) plain.joinToString("\n") else html.joinToString("\n") { htmlToText(it) }
        return text.replace(Regex("[ \\t\\u00A0]+"), " ").replace(Regex("\\n\\s*\\n+"), "\n").trim()
    }

    fun htmlToText(html: String): String = html
        .replace(Regex("(?is)<(script|style|head)[^>]*>.*?</\\1>"), " ")
        .replace(Regex("(?i)<br\\s*/?>|</(p|div|tr|li|h\\d)>"), "\n")
        .replace(Regex("<[^>]+>"), " ")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&#39;", "'").replace("&quot;", "\"")
}
