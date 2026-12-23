package dev.patrickgold.florisboard.diagnostics

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class RunawayWatchTest : FunSpec({
    test("a dictation that finishes in time is never reported") {
        val watch = RunawayWatch(60_000, 180_000)
        watch.switchTo("Transcribing", 0)
        watch.overdue(4_000) shouldBe null
        watch.switchTo("Rewording", 5_000) shouldBe 5_000
        watch.overdue(9_000) shouldBe null
        watch.switchTo(null, 9_500) shouldBe 4_500
        watch.overdue(500_000) shouldBe null
    }

    test("one that never ends is reported once per limit, not on every look") {
        val watch = RunawayWatch(60_000, 180_000)
        watch.switchTo("Rewording", 1_000)
        val said = (0L..600_000L step 5_000).mapNotNull { watch.overdue(1_000 + it) }
        said shouldBe listOf(60_000L, 180_000L)
    }

    test("limits that were slept through are reported as one") {
        val watch = RunawayWatch(60_000, 180_000)
        watch.switchTo("Rewording", 0)
        watch.overdue(400_000) shouldBe 400_000
        watch.overdue(405_000) shouldBe null
    }

    test("the same state again keeps its age, a new one starts over") {
        val watch = RunawayWatch(60_000)
        watch.switchTo("Rewording", 0)
        watch.switchTo("Rewording", 50_000) shouldBe null
        watch.ageMs(60_000) shouldBe 60_000
        watch.overdue(60_000) shouldBe 60_000
        watch.switchTo("Transcribing", 61_000)
        watch.overdue(62_000) shouldBe null
    }

    test("an animation drawing while dictation is idle is reported") {
        val watch = FrameWatch(15_000, 60_000)
        val said = (0L..90_000L step 16).mapNotNull { watch.frame("blob", wanted = false, nowMs = 10_000 + it) }
        said.map { it / 100 } shouldBe listOf(150L, 600L)
    }

    test("frames of a running dictation, and short tails after it, are not") {
        val watch = FrameWatch(15_000)
        for (t in 0L..60_000L step 16) watch.frame("blob", wanted = true, nowMs = t) shouldBe null
        for (t in 60_016L..64_000L step 16) watch.frame("blob", wanted = false, nowMs = t) shouldBe null
    }

    test("a pause ends the run: many short wake-ups are not one long one") {
        val watch = FrameWatch(15_000)
        for (opening in 0L until 10L) {
            for (t in 0L..5_000L step 16) watch.frame("light", false, 1_000_000 + opening * 20_000 + t) shouldBe null
        }
    }
})
