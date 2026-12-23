/*
 * Copyright (C) 2026 The FlorisBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License").
 */

package dev.patrickgold.florisboard.dictate

import dev.patrickgold.florisboard.dictate.provider.takesLanguageList

/**
 * What the speech model is told about the recordings. OpenAI's guide asks for a description of the recording and
 * names the writing system of a language as one use of it. Until v190 only live dictation sent one; a normal
 * dictation sent the English sample sentence, and not a word about Chinese, and rare
 * Chinese words came out as nonsense.
 */
internal object SpeechContext {
    private const val OPENING = "A personal dictation recording that may contain"

    const val LANGUAGE_MIX = "$OPENING English, Mandarin Chinese normally written in Taiwan Traditional Chinese, " +
        "and colloquial Cantonese normally written in Hong Kong Traditional Chinese, with frequent English " +
        "code-switching, names, and acronyms."

    /**
     * The prompt for a recorded file: [style] (the sample sentence and the custom words), behind the description for
     * a model that reads one. Not once a single [language] is chosen, and not for Whisper and the like, which take a
     * prompt for the words spoken just before.
     */
    fun forFile(model: String, language: String?, style: String?): String? =
        if (language != null || !takesLanguageList(model)) style
        else listOfNotNull(LANGUAGE_MIX, style?.takeIf { it.isNotBlank() }).joinToString("\n\n")

    /** [text] without the description, should a model hand it back when it hears nothing. */
    fun withoutEcho(text: String): String {
        val at = text.indexOf(OPENING, ignoreCase = true)
        if (at < 0) return text
        val rest = text.substring(at)
        val after = if (rest.startsWith(LANGUAGE_MIX, ignoreCase = true)) rest.substring(LANGUAGE_MIX.length) else ""
        return (text.substring(0, at).trimEnd() + " " + after.trimStart()).trim()
    }
}
