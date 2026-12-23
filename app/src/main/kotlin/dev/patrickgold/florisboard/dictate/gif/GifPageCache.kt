/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package dev.patrickgold.florisboard.dictate.gif

/**
 * A small in-memory cache of first result pages, per API key and query, so reopening the GIF panel, erasing a
 * letter or going back to the trending GIFs costs no request. Nothing is written to storage. Keeps the
 * [maxEntries] most recently used pages for at most [maxAgeMs]; empty pages are not kept.
 */
internal class GifPageCache(
    private val maxEntries: Int = 24,
    private val maxAgeMs: Long = 15 * 60 * 1000L,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Entry(val page: GifPage, val storedAt: Long)

    private val entries = LinkedHashMap<Pair<String, String>, Entry>(16, 0.75f, true)

    @Synchronized
    operator fun get(apiKey: String, query: String): GifPage? {
        val key = apiKey to normalize(query)
        val entry = entries[key] ?: return null
        if (now() - entry.storedAt > maxAgeMs) {
            entries.remove(key)
            return null
        }
        return entry.page
    }

    @Synchronized
    operator fun set(apiKey: String, query: String, page: GifPage) {
        if (page.items.isEmpty()) return
        entries[apiKey to normalize(query)] = Entry(page, now())
        while (entries.size > maxEntries) entries.remove(entries.keys.first())
    }

    private fun normalize(query: String) = query.trim().lowercase()
}
