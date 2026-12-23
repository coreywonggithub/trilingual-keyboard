/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package dev.patrickgold.florisboard.ime.text.keyboard

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class AdaptiveTouchModelTest : FunSpec({
    afterTest {
        AdaptiveTouchModel.clear()
    }

    test("clearing a language distribution disables geometric key flipping") {
        AdaptiveTouchModel.publish(true, mapOf('e'.code to 1.0))
        AdaptiveTouchModel.enabled shouldBe true

        AdaptiveTouchModel.clear()

        AdaptiveTouchModel.enabled shouldBe false
        AdaptiveTouchModel.nextKeyWeights shouldBe emptyMap()
    }

    test("an empty distribution can never leave the resolver enabled") {
        AdaptiveTouchModel.publish(true, emptyMap())

        AdaptiveTouchModel.enabled shouldBe false
    }
})
