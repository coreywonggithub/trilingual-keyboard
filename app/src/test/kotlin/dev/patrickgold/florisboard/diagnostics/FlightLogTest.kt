package dev.patrickgold.florisboard.diagnostics

import io.kotest.assertions.nondeterministic.eventually
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlin.io.path.createTempDirectory
import kotlin.time.Duration.Companion.seconds

class FlightLogTest : FunSpec({
    test("what is noted before the log is open is written once it is") {
        val dir = createTempDirectory("flight").toFile()
        FlightLog.enabled = true // off unless the user turns it on
        FlightLog.note("too-early", "n" to 1)
        FlightLog.open(dir) { null }
        FlightLog.note("in-time")
        eventually(3.seconds) {
            val events = dir.listFiles().orEmpty().flatMap { it.readLines() }.map { it.substringAfter("\"ev\":\"").substringBefore('"') }
            events.filter { it in listOf("start", "too-early", "in-time") } shouldBe listOf("start", "too-early", "in-time")
        }
        dir.deleteRecursively()
    }
})
