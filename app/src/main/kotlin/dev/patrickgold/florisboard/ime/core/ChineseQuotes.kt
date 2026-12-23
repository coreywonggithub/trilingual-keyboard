/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.patrickgold.florisboard.ime.core

/**
 * Corner quotes 「」 for Chinese input.
 *
 * Traditional Chinese as written in Taiwan and Hong Kong quotes with 「…」, not "…". So
 * every Chinese input puts a double quote into corner brackets: a quote typed under 國,
 * 粵 or 注, and a double-quoted span in dictated Chinese. English input is untouched.
 *
 * The apostrophe is deliberately left alone. Under Pinyin it is the syllable separator (xi'an), and
 * 『』 is rare enough to stay on the symbols page.
 */
object ChineseQuotes {
    const val OPEN = '「'
    const val CLOSE = '」'

    private val DOUBLE_QUOTES = setOf('"', '“', '”', '＂')
    private val CJK_PUNCTUATION = setOf(
        '，', '。', '？', '！', '、', '；', '：', '「', '」', '『', '』', '（', '）', '《', '》', '…',
    )

    fun isDoubleQuote(text: String): Boolean = text.length == 1 && text[0] in DOUBLE_QUOTES

    /**
     * What a quote key reads under 國/粵/注, so it shows what it types. The straight and full-width quote type 「 or 」 by context, so they read
     * 「」; the curly ones keep their side. Null for every other key code.
     */
    fun keyLabel(code: Int): String? = when (code) {
        '"'.code, '＂'.code -> "$OPEN$CLOSE"
        '“'.code -> OPEN.toString()
        '”'.code -> CLOSE.toString()
        else -> null
    }

    /**
     * The bracket a typed double quote becomes. A curly quote keeps the side it names; a straight one
     * closes when the nearest corner bracket before the cursor is an unclosed 「, and opens otherwise.
     */
    fun forTypedQuote(quote: Char, textBeforeCursor: CharSequence): Char = when (quote) {
        '“' -> OPEN
        '”' -> CLOSE
        else -> if (isInsideQuote(textBeforeCursor)) CLOSE else OPEN
    }

    internal fun isInsideQuote(textBeforeCursor: CharSequence): Boolean {
        for (i in textBeforeCursor.indices.reversed()) {
            when (textBeforeCursor[i]) {
                OPEN -> return true
                CLOSE -> return false
            }
        }
        return false
    }

    /**
     * Puts the double-quoted spans of dictated text into corner brackets.
     *
     * Marks pair in order, the first opening and the second closing. A pair becomes 「…」 only when
     * Chinese is involved: Han inside it, or Han right outside it. An English quotation inside a mixed
     * dictation, or a dictation with no Han at all, keeps its "…". Spaces between a converted bracket and
     * Chinese are dropped, since Chinese is written without them.
     *
     * A last, unpaired mark opens. In a live preview it is the start of a quote still being spoken, and
     * the next preview, run over the longer text, pairs it the same way, so the preview never flickers.
     */
    fun convertDictated(text: String): String {
        if (text.none { it in DOUBLE_QUOTES } || !containsHan(text)) return text
        val marks = text.indices.filter { text[it] in DOUBLE_QUOTES }
        val replacement = HashMap<Int, Char>()
        var k = 0
        while (k < marks.size) {
            val open = marks[k]
            val close = marks.getOrNull(k + 1)
            val inside = text.substring(open + 1, close ?: text.length)
            val chinese = containsHan(inside) ||
                hanBefore(text, open) ||
                (close != null && hanAfter(text, close))
            if (chinese) {
                replacement[open] = OPEN
                if (close != null) replacement[close] = CLOSE
            }
            k += 2
        }
        if (replacement.isEmpty()) return text
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == ' ') {
                var end = i
                while (end < text.length && text[end] == ' ') end++
                if (!isDroppableSpaceRun(text, i, end, replacement)) out.append(text, i, end)
                i = end
                continue
            }
            out.append(replacement[i] ?: c)
            i++
        }
        return out.toString()
    }

    /** Spaces in [start, end) go when they sit inside a converted pair, or between one and Chinese. */
    private fun isDroppableSpaceRun(text: String, start: Int, end: Int, replacement: Map<Int, Char>): Boolean {
        val left = start - 1
        val right = end
        val leftBracket = replacement[left]
        val rightBracket = replacement[right]
        if (leftBracket == OPEN || rightBracket == CLOSE) return true
        if (leftBracket != null && rightBracket != null) return true
        if (leftBracket == CLOSE && right < text.length && isChineseAt(text, right)) return true
        if (rightBracket == OPEN && left >= 0 && isChineseBefore(text, left + 1)) return true
        return false
    }

    private fun isChineseAt(text: String, index: Int): Boolean =
        text[index] in CJK_PUNCTUATION || isHan(Character.codePointAt(text, index))

    private fun isChineseBefore(text: String, index: Int): Boolean =
        text[index - 1] in CJK_PUNCTUATION || isHan(Character.codePointBefore(text, index))

    private fun hanBefore(text: String, index: Int): Boolean {
        var i = index
        while (i > 0 && text[i - 1] == ' ') i--
        return i > 0 && isHan(Character.codePointBefore(text, i))
    }

    private fun hanAfter(text: String, index: Int): Boolean {
        var i = index + 1
        while (i < text.length && text[i] == ' ') i++
        return i < text.length && isHan(Character.codePointAt(text, i))
    }

    private fun containsHan(text: CharSequence): Boolean = text.codePoints().anyMatch(::isHan)

    private fun isHan(codePoint: Int): Boolean =
        Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN
}
