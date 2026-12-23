/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.dictate.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.patrickgold.florisboard.diagnostics.FlightLog
import dev.patrickgold.florisboard.dictate.DictateController
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The dictation bar's "working on it": a small blob in every color that keeps changing its outline while the colors
 * turn, like the living light while it works. Recording is a plain red dot that follows the voice, so the two read
 * apart at a glance. [label] is read aloud; leave it
 * null where the words stand beside it. Drawn in the draw phase only, so it never recomposes the bar.
 */
@Composable
internal fun DictationBlob(label: String?, modifier: Modifier = Modifier) {
    val turn = rememberInfiniteTransition(label = "dictationBlob").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(BLOB_LOOP_MS, easing = LinearEasing)),
        label = "turn",
    )
    Spacer(
        modifier = modifier
            .size(36.dp)
            .then(if (label == null) Modifier else Modifier.semantics { contentDescription = label })
            .drawWithCache {
                val center = Offset(size.width / 2f, size.height / 2f)
                val half = size.minDimension / 2f
                val core = half * 0.62f
                val halo = half * 0.80f
                val wheel = Brush.sweepGradient(WorkingColors.around + WorkingColors.around.first(), center)
                val heart = Brush.radialGradient(
                    0f to WorkingColors.heart,
                    0.5f to WorkingColors.heart.copy(alpha = 0.5f),
                    1f to WorkingColors.heart.copy(alpha = 0f),
                    center = center,
                    radius = core * WorkingColors.HEART,
                )
                val corePath = Path()
                val haloPath = Path()
                onDrawBehind {
                    FlightLog.frame("blob", wanted = DictateController.state.value !is DictateController.UiState.Idle)
                    val t = turn.value
                    haloPath.setToBlob(center, halo, t, HALO_OFFSET)
                    corePath.setToBlob(center, core, t)
                    rotate(degrees = t * 360f, pivot = center) {
                        drawPath(haloPath, wheel, alpha = 0.34f)
                        drawPath(corePath, wheel)
                        drawPath(corePath, heart)
                    }
                }
            },
    )
}

private const val BLOB_LOOP_MS = 4800
private const val BLOB_POINTS = 28
private const val HALO_OFFSET = 2.1f
private const val TAU = (2 * PI).toFloat()

/** The furthest [blobRadius] ever gets from the middle, so the drawing can be sized never to be cut off. */
internal const val BLOB_MAX_RADIUS = 1.24f

/**
 * How far the outline is from the middle at [angle] (radians), around 1. [turn] runs 0 to 1 over one loop. Every
 * wave moves a whole number of times per loop and per circle, so neither the outline nor the loop has a seam.
 */
internal fun blobRadius(angle: Float, turn: Float, offset: Float = 0f): Float {
    val t = turn * TAU
    return 1f +
        0.11f * sin(2 * angle + t + offset) +
        0.08f * sin(3 * angle - 2 * t + 1.3f + offset) +
        0.05f * sin(2 * angle - 3 * t + 0.6f)
}

/** Shapes this path into the blob's outline; [amount] 0 is a plain circle, 1 the full wobble. */
internal fun Path.setToBlob(center: Offset, radius: Float, turn: Float, offset: Float = 0f, amount: Float = 1f) {
    fun point(i: Int): Offset {
        val angle = TAU * (i % BLOB_POINTS) / BLOB_POINTS
        val r = radius * (1f + amount * (blobRadius(angle, turn, offset) - 1f))
        return Offset(center.x + r * cos(angle), center.y + r * sin(angle))
    }
    rewind()
    var from = point(0)
    var next = point(1)
    moveTo((from.x + next.x) / 2f, (from.y + next.y) / 2f)
    for (i in 1..BLOB_POINTS) {
        from = next
        next = point(i + 1)
        quadraticTo(from.x, from.y, (from.x + next.x) / 2f, (from.y + next.y) / 2f)
    }
    close()
}
