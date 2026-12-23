/*
 * Copyright (C) 2026 The FlorisBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License").
 */

package dev.patrickgold.florisboard.dictate

import java.io.File

/**
 * The recording a request was given, and whose it is. Every recording has the same file name, so a request that
 * was stopped but finishes later must not delete it: by then the name may belong to the next recording. A tap on
 * stop therefore takes the file over, and from then on only [DictateController] keeps or deletes it.
 *
 * [mayBeKept] is false where nothing may stay behind (a password or incognito field) and where the recording is in
 * the history already. Used on the main thread only.
 */
internal class RecordingInFlight(
    val file: File,
    val wasLive: Boolean,
    val seconds: Long,
    private val mayBeKept: Boolean,
) {
    private var takenOver = false
    private var delivered = false

    /** The words are on their way into the field: sending the recording again would only write them twice. */
    fun deliver() {
        delivered = true
    }

    /** The user stopped the request. True when the recording is worth keeping. Null when it is not theirs to take. */
    fun takeOver(): Boolean? {
        if (delivered) return null
        takenOver = true
        return mayBeKept && file.exists() && file.length() > 0L
    }

    /** The request has ended, however it did. */
    fun finish(keep: Boolean) {
        if (!keep && !takenOver) file.delete()
    }
}
