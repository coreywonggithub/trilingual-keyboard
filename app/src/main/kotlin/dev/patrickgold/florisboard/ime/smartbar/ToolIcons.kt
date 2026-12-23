/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.ime.smartbar

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.unit.dp

/**
 * The outline icons of the tool bar (v186), one line weight throughout.
 * The wave chooses the voice-to-text model, the polished text the rewording model.
 */
internal object ToolIcons {
    private const val LINE = 1.9f

    val Gif by lazy {
        icon("gif") {
            line(roundRect(2f, 5.5f, 20f, 13f, 4f), width = 1.7f)
            line("M9.5 10.2a2.5 2.5 0 1 0 .7 1.8H8.3M13 9.5v5M15.9 14.5v-5h3M15.9 12.1h2.5", width = 1.45f)
        }
    }
    val Emoji by lazy { icon("emoji") { line(circle(12f, 12f, 8.6f) + "M8.6 14.2a4.2 4.2 0 0 0 6.8 0M9.2 9.6v.1M14.8 9.6v.1") } }
    val Copy by lazy {
        icon("copy") {
            line(roundRect(8.5f, 8.5f, 11f, 11f, 3f) +
                "M15.5 8.5V7a2.5 2.5 0 0 0-2.5-2.5H7A2.5 2.5 0 0 0 4.5 7v6A2.5 2.5 0 0 0 7 15.5h1.5")
        }
    }
    val Paste by lazy {
        icon("paste") { line(roundRect(5.5f, 5.5f, 13f, 15f, 3f) + "M9.5 5.5a2.5 2 0 0 1 5 0v1.2h-5zM9 12h6M9 16h4") }
    }
    val Settings by lazy {
        icon("settings") {
            group(scaleX = 0.8f, scaleY = 0.8f, translationX = 2.4f, translationY = 2.4f) {
                line(circle(12f, 12f, 3f) + GEAR, width = 2.35f)
            }
        }
    }
    val Wave by lazy { icon("wave") { line("M4 10.5v3M8 7v10M12 4.5v15M16 8v8M20 10.5v3") } }
    /** Lines of text and a sparkle. */
    val Polish by lazy {
        icon("polish") {
            line("M3 8h8M3 12h6M3 16h8M17.5 6.8c.5 3.2 1.5 4.2 4.5 5.2-3 .8-4 2-4.5 5.2-.5-3.2-1.5-4.4-4.5-5.2 3-1 4-2 4.5-5.2z")
        }
    }
    val Undo by lazy { icon("undo") { line("M8.5 5L4.5 9l4 4M4.5 9H14a5 5 0 0 1 0 10h-3.5") } }
    val Redo by lazy { icon("redo") { line("M15.5 5l4 4-4 4M19.5 9H10a5 5 0 0 0 0 10h3.5") } }
    val Cut by lazy {
        icon("cut") { line(circle(7f, 17.5f, 2.7f) + circle(17f, 17.5f, 2.7f) + "M8.5 15.2L16.5 4M15.5 15.2L7.5 4") }
    }
    val SelectAll by lazy { icon("selectAll") { line(DASHED_BOX + roundRect(9f, 9f, 6f, 6f, 1.2f)) } }
    val Deselect by lazy { icon("deselect") { line(DASHED_BOX + "M9.5 9.5l5 5M14.5 9.5l-5 5") } }
    val Down by lazy { icon("down") { line("M7 10l5 5 5-5") } }
    val More by lazy { icon("more") { line("M5.5 12h.01M12 12h.01M18.5 12h.01", width = 3f) } }
    val Up by lazy { icon("up") { line("M12 19V5.5M6 11.2l6-6 6 6") } }

    /** Every icon above, so a test can build them all. */
    internal fun all(): List<ImageVector> =
        listOf(Gif, Emoji, Copy, Paste, Settings, Wave, Polish, Undo, Redo, Cut, SelectAll, Deselect, Down, More, Up)

    private fun icon(name: String, draw: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder("Tool.$name", 24.dp, 24.dp, 24f, 24f).apply(draw).build()

    private fun ImageVector.Builder.line(path: String, width: Float = LINE) {
        addPath(
            pathData = addPathNodes(path),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }

    private fun circle(x: Float, y: Float, r: Float) = "M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z"

    private fun roundRect(x: Float, y: Float, w: Float, h: Float, r: Float): String {
        val across = w - 2 * r
        val down = h - 2 * r
        return "M${x + r} ${y}h${across}a$r $r 0 0 1 $r ${r}v${down}a$r $r 0 0 1 ${-r} ${r}h${-across}" +
            "a$r $r 0 0 1 ${-r} ${-r}v${-down}a$r $r 0 0 1 $r ${-r}z"
    }

    private const val DASHED_BOX = "M4.5 8V7.5a3 3 0 0 1 3-3H8M16 4.5h.5a3 3 0 0 1 3 3V8M19.5 16v.5a3 3 0 0 1-3 3H16" +
        "M8 19.5H7.5a3 3 0 0 1-3-3V16M10.8 4.5h2.4M10.8 19.5h2.4M4.5 10.8v2.4M19.5 10.8v2.4"

    private const val GEAR = "M12.22 2h-.44a2 2 0 0 0-2 2v.18a2 2 0 0 1-1 1.73l-.43.25a2 2 0 0 1-2 0l-.15-.08" +
        "a2 2 0 0 0-2.73.73l-.22.38a2 2 0 0 0 .73 2.73l.15.1a2 2 0 0 1 1 1.72v.51a2 2 0 0 1-1 1.74l-.15.09" +
        "a2 2 0 0 0-.73 2.73l.22.38a2 2 0 0 0 2.73.73l.15-.08a2 2 0 0 1 2 0l.43.25a2 2 0 0 1 1 1.73V20a2 2 0 0 0 2 2h.44" +
        "a2 2 0 0 0 2-2v-.18a2 2 0 0 1 1-1.73l.43-.25a2 2 0 0 1 2 0l.15.08a2 2 0 0 0 2.73-.73l.22-.39a2 2 0 0 0-.73-2.73" +
        "l-.15-.08a2 2 0 0 1-1-1.74v-.5a2 2 0 0 1 1-1.74l.15-.09a2 2 0 0 0 .73-2.73l-.22-.38a2 2 0 0 0-2.73-.73l-.15.08" +
        "a2 2 0 0 1-2 0l-.43-.25a2 2 0 0 1-1-1.73V4a2 2 0 0 0-2-2z"
}
