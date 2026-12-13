package com.sudocodyk.buddylist.domain

/** Original hand-drawn smileys (see ui/art/Smileys.kt); text codes are the classic emoticons. */
enum class Smiley(val code: String, val label: String, val aliases: List<String> = emptyList()) {
    SMILE(":-)", "Smile", listOf(":)")),
    WINK(";-)", "Wink", listOf(";)")),
    FROWN(":-(", "Frown", listOf(":(")),
    TONGUE(":-P", "Sticking out tongue", listOf(":P", ":-p", ":p")),
    GRIN(":-D", "Laughing", listOf(":D")),
    SURPRISED("=-O", "Surprised", listOf(":-O", ":-o", ":O")),
    COOL("8-)", "Cool", listOf("B-)")),
    CRY(":'(", "Crying"),
    ANGRY(">:o", "Yelling", listOf(">:-(", ">:(")),
    KISS(":-*", "Kiss", listOf(":*")),
    UNDECIDED(":-\\", "Undecided", listOf(":-/")),
    EMBARRASSED(":-[", "Embarrassed"),
    INNOCENT("O:-)", "Innocent", listOf("O:)")),
    SEALED(":-X", "Lips are sealed", listOf(":-x")),
    FOOT(":-!", "Foot in mouth"),
    MONEY(":-$", "Money mouth");

    companion object {
        /** Every code, longest first so "O:-)" wins over ":-)". */
        val lookup: List<Pair<String, Smiley>> =
            entries.flatMap { s -> (listOf(s.code) + s.aliases).map { it to s } }.sortedByDescending { it.first.length }
    }
}

sealed class TextPiece {
    data class Plain(val text: String) : TextPiece()
    data class Face(val smiley: Smiley, val code: String) : TextPiece()
}

object Emoticons {
    private fun isBoundary(c: Char?): Boolean = c == null || c.isWhitespace() || c in ".,!?;\"')(]"

    /** Splits text into plain runs and smileys. A code only counts when it stands alone (not inside URLs). */
    fun parse(text: String): List<TextPiece> {
        val out = ArrayList<TextPiece>()
        val sb = StringBuilder()
        var i = 0
        while (i < text.length) {
            val prev = if (i == 0) null else text[i - 1]
            var matched: Pair<String, Smiley>? = null
            if (prev == null || prev.isWhitespace()) {
                for (entry in Smiley.lookup) {
                    val code = entry.first
                    if (text.startsWith(code, i)) {
                        val next = text.getOrNull(i + code.length)
                        if (isBoundary(next)) { matched = entry; break }
                    }
                }
            }
            if (matched != null) {
                if (sb.isNotEmpty()) { out += TextPiece.Plain(sb.toString()); sb.clear() }
                out += TextPiece.Face(matched.second, matched.first)
                i += matched.first.length
            } else {
                sb.append(text[i]); i++
            }
        }
        if (sb.isNotEmpty()) out += TextPiece.Plain(sb.toString())
        return out
    }
}
