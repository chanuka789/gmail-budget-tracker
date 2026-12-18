package com.chanuka.tally.domain.chat

/**
 * Turns DeepSeek's answer into clean pieces the chat can draw: paragraphs, list lines and bold
 * words. Markdown that a chat bubble can't show (headings, tables, code, links) becomes plain text,
 * and any JSON or code that slipped into the answer is left out.
 */
object ChatText {
    data class Span(val text: String, val bold: Boolean = false)

    sealed interface Block {
        data class Para(val spans: List<Span>) : Block
        data class Bullet(val spans: List<Span>, val number: Int? = null) : Block
    }

    fun parse(raw: String): List<Block> {
        val cleaned = raw
            .replace(Regex("(?s)```.*?```"), "")           // code and JSON blocks
            .replace(Regex("(?s)\\{\\s*\"[a-z_]+\"\\s*:.*?\\}\\s*$"), "") // a JSON object left at the end
            .replace("\r", "")
        // A table's header row (the one above |---|---|) is left out; its rows stay as list lines.
        val lines = cleaned.lines()
        val kept = lines.filterIndexed { i, l ->
            !(l.trim().startsWith("|") && lines.getOrNull(i + 1)?.trim()?.matches(Regex("^[|\\-: ]{3,}$")) == true)
        }
        val blocks = mutableListOf<Block>()
        val para = StringBuilder()
        fun endPara() {
            if (para.isNotBlank()) blocks += Block.Para(spans(para.toString().trim()))
            para.clear()
        }
        for (rawLine in kept) {
            val line = rawLine.trim()
            when {
                line.isEmpty() -> endPara()
                // Table rules and lines of dashes add nothing in a chat.
                line.matches(Regex("^[|\\-: ]{3,}$")) || line.matches(Regex("^[-*_]{3,}$")) -> endPara()
                line.matches(Regex("^[-*•]\\s+.*")) -> { endPara(); blocks += Block.Bullet(spans(line.replace(Regex("^[-*•]\\s+"), ""))) }
                line.matches(Regex("^\\d{1,2}[.)]\\s+.*")) -> {
                    endPara()
                    val n = line.takeWhile(Char::isDigit).toInt()
                    blocks += Block.Bullet(spans(line.replace(Regex("^\\d{1,2}[.)]\\s+"), "")), n)
                }
                line.startsWith("|") -> { endPara(); blocks += Block.Bullet(spans(line.trim('|').split("|").map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" · "))) }
                line.startsWith("#") -> { endPara(); blocks += Block.Para(listOf(Span(plain(line.trimStart('#').trim()), bold = true))) }
                else -> { if (para.isNotEmpty()) para.append(' '); para.append(line) }
            }
        }
        endPara()
        return blocks
    }

    /** The answer as plain text, for copying and for screen readers. */
    fun plainText(raw: String): String = parse(raw).joinToString("\n") { b ->
        when (b) {
            is Block.Para -> b.spans.joinToString("") { it.text }
            is Block.Bullet -> (b.number?.let { "$it. " } ?: "• ") + b.spans.joinToString("") { it.text }
        }
    }

    private fun spans(text: String): List<Span> {
        val out = mutableListOf<Span>()
        val bold = Regex("\\*\\*(.+?)\\*\\*|__(.+?)__")
        var i = 0
        for (m in bold.findAll(text)) {
            if (m.range.first > i) out += Span(plain(text.substring(i, m.range.first)))
            out += Span(plain(m.groupValues[1].ifEmpty { m.groupValues[2] }), bold = true)
            i = m.range.last + 1
        }
        if (i < text.length) out += Span(plain(text.substring(i)))
        return out.filter { it.text.isNotEmpty() }
    }

    /** Removes the markdown marks a bubble can't show: links keep their words, code keeps its text. */
    private fun plain(s: String): String = s
        .replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
        .replace(Regex("`([^`]*)`"), "$1")
        .replace(Regex("(?<![*\\w])\\*(?!\\s)([^*]+?)\\*(?!\\w)"), "$1")
        .replace("**", "")
        .replace(Regex("\\s{2,}"), " ")
}
