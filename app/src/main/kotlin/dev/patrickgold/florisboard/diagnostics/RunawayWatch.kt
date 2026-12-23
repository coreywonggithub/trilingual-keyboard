/*
 * Copyright (C) 2026 The FlorisBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License").
 */

package dev.patrickgold.florisboard.diagnostics

/**
 * Notices when one thing goes on for too long: a dictation that never finishes, an animation nobody asked for.
 * Each of the [limitsMs] is reported once per run, so a thing that never ends leaves a few lines and not a
 * flood. Plain Kotlin with the clock passed in, so it is tested without a phone.
 */
internal class RunawayWatch(private vararg val limitsMs: Long) {
    var running: String? = null
        private set
    private var sinceMs = 0L
    private var reported = 0

    /** [name] is what goes on from now, null when nothing does. Returns how long the previous thing took. */
    fun switchTo(name: String?, nowMs: Long): Long? {
        if (name == running) return null
        val took = running?.let { nowMs - sinceMs }
        running = name
        sinceMs = nowMs
        reported = 0
        return took
    }

    fun ageMs(nowMs: Long): Long = if (running == null) 0L else nowMs - sinceMs

    /** The age, once for each limit that has been passed; null when there is nothing new to say. */
    fun overdue(nowMs: Long): Long? {
        if (running == null) return null
        val age = nowMs - sinceMs
        val passed = limitsMs.count { age >= it }
        if (passed <= reported) return null
        reported = passed
        return age
    }
}

/**
 * Watches the frames of the dictation animations. A drawing that goes on although dictation is idle is exactly
 * a bug this keyboard once had, and nothing showed it then. A pause between frames ends a run.
 */
internal class FrameWatch(vararg limitsMs: Long, private val gapMs: Long = 1_000L) {
    private val watch = RunawayWatch(*limitsMs)
    private var lastMs = 0L
    var frames = 0
        private set

    /** One frame of [name] was drawn. Returns how long it has been drawing for nothing, once per limit. */
    fun frame(name: String, wanted: Boolean, nowMs: Long): Long? {
        if (wanted || nowMs - lastMs > gapMs) {
            watch.switchTo(null, nowMs)
            frames = 0
        }
        lastMs = nowMs
        if (wanted) return null
        frames++
        watch.switchTo(name, nowMs)
        return watch.overdue(nowMs)
    }
}
