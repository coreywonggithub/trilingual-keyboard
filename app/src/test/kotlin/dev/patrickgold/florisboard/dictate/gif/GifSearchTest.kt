/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.dictate.gif

import androidx.compose.ui.unit.dp
import dev.patrickgold.florisboard.ime.ImeUiMode
import dev.patrickgold.florisboard.ime.window.showsGifPanel
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

private fun page(id: String) = GifPage(listOf(GifItem(id, null, "p", "f", 1, 1)), hasNext = true)

class GifSearchTest : FunSpec({
    test("the GIF panel stays up while its search is typed, and only then") {
        showsGifPanel(ImeUiMode.GIF, gifSearchActive = false) shouldBe true
        showsGifPanel(ImeUiMode.GIF, gifSearchActive = true) shouldBe true
        showsGifPanel(ImeUiMode.TEXT, gifSearchActive = true) shouldBe true
        showsGifPanel(ImeUiMode.TEXT, gifSearchActive = false) shouldBe false
        // Another panel opened from the search keyboard wins.
        showsGifPanel(ImeUiMode.MEDIA, gifSearchActive = true) shouldBe false
        showsGifPanel(ImeUiMode.CLIPBOARD, gifSearchActive = true) shouldBe false
    }

    test("opening the search keeps the trending GIFs, or the results already showing") {
        wantedGifQuery(typed = null, submitted = null) shouldBe ""
        wantedGifQuery(typed = "", submitted = null) shouldBe ""
        wantedGifQuery(typed = null, submitted = "cat") shouldBe "cat"
        wantedGifQuery(typed = "cat", submitted = "cat") shouldBe "cat"
    }

    test("typing searches from two letters or one Chinese character; one letter keeps the grid as it is") {
        wantedGifQuery("c", null) shouldBe null
        wantedGifQuery("ca", null) shouldBe "ca"
        wantedGifQuery("cat ", null) shouldBe "cat"
        wantedGifQuery("貓", null) shouldBe "貓"
        // Erasing everything goes back to trending, even if an older search was submitted.
        wantedGifQuery("", "cat") shouldBe ""
    }

    test("the strip above the keyboard is two to three key rows and leaves the app room") {
        // N6 folded (804 dp tall) and open (763 dp), 50 dp rows, 242 dp keyboard: three rows.
        gifPanelExtraHeight(50.dp, 242.dp, 804.dp) shouldBe 150.dp
        gifPanelExtraHeight(50.dp, 242.dp, 763.dp) shouldBe 150.dp
        // Short screens (landscape): two rows, as before v179.
        gifPanelExtraHeight(50.dp, 242.dp, 360.dp) shouldBe 100.dp
        (gifPanelExtraHeight(50.dp, 300.dp, 763.dp) < 150.dp) shouldBe true
    }

    test("the page cache answers per key and query, forgets after its time, and keeps the newest") {
        var time = 0L
        val cache = GifPageCache(maxEntries = 2, maxAgeMs = 100) { time }
        cache["k", "Cat "] = page("cat")
        cache["k", "cat"] shouldBe page("cat")
        cache["other", "cat"] shouldBe null
        cache["k", "none"] = GifPage.Empty
        cache["k", "none"] shouldBe null
        cache["k", "dog"] = page("dog")
        cache["k", "cat"] shouldBe page("cat") // used again, so "dog" is now the oldest
        cache["k", "fox"] = page("fox")
        cache["k", "dog"] shouldBe null
        cache["k", "cat"] shouldBe page("cat")
        time = 101
        cache["k", "cat"] shouldBe null
    }
})
