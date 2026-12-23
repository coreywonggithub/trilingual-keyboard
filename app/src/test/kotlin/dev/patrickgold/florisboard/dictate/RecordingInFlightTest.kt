/*
 * Copyright (C) 2026 The FlorisBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License").
 */

package dev.patrickgold.florisboard.dictate

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.io.File
import kotlin.io.path.createTempFile

class RecordingInFlightTest : FunSpec({
    fun recording(text: String = "sound"): File = createTempFile(suffix = ".wav").toFile().apply { writeText(text) }
    fun request(file: File, mayBeKept: Boolean = true) = RecordingInFlight(file, wasLive = false, seconds = 7, mayBeKept)

    test("a request that ends by itself deletes its recording, unless it is to be kept") {
        val done = recording()
        request(done).finish(keep = false)
        done.exists() shouldBe false
        val failed = recording()
        request(failed).finish(keep = true)
        failed.exists() shouldBe true
        failed.delete()
    }

    test("a stopped request leaves the recording alone, however late it ends") {
        val file = recording()
        val stopped = request(file)
        stopped.takeOver() shouldBe true
        // Every recording has the same name, so by the time the request has unwound this is the next one.
        file.writeText("the next dictation")
        stopped.finish(keep = false)
        file.readText() shouldBe "the next dictation"
        file.delete()
    }

    test("nothing is offered from a password field, or when nothing was recorded") {
        val secret = recording()
        request(secret, mayBeKept = false).takeOver() shouldBe false
        val empty = recording("")
        request(empty).takeOver() shouldBe false
        secret.delete()
        empty.delete()
    }

    test("once the words are in the field a stop does not offer to write them again") {
        val file = recording()
        val written = request(file)
        written.deliver()
        written.takeOver() shouldBe null
        written.finish(keep = false)
        file.exists() shouldBe false
    }
})
