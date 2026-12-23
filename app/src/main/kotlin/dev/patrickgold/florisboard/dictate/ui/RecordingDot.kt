/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.dictate.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.patrickgold.florisboard.ime.keyboard.FlorisImeSizing
import dev.patrickgold.florisboard.ime.theme.LanguageColors
import dev.patrickgold.florisboard.ime.theme.activeLanguageColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

/**
 * The recording indicator: a dot in the language's color, in a soft glow that swells with the voice, sending out a ring whenever the
 * voice jumps. [level] is the shared
 * 0..1 microphone level. The glow and the rings are drawn outside the dot's own small space, up to the height
 * of the bar, so the buttons beside it keep their size. While nobody speaks nothing is redrawn.
 */
@Composable
internal fun RecordingDot(level: StateFlow<Float>, paused: Boolean, modifier: Modifier = Modifier) {
    val colors = activeLanguageColors() ?: LanguageColors.English
    val pulse = remember { VoicePulse() }
    val frame = remember { mutableLongStateOf(0L) }
    LaunchedEffect(level) {
        while (true) {
            level.first { it > 0f }
            var last = withFrameNanos { it }
            while (level.value > 0f || !pulse.isAtRest) {
                withFrameNanos { now ->
                    pulse.step(level.value, ((now - last) / 1e9f).coerceIn(0f, 0.05f))
                    last = now
                    frame.longValue = now
                }
            }
        }
    }
    val reach: Dp = FlorisImeSizing.smartbarHeight / 2
    Spacer(
        modifier = modifier
            .size(16.dp)
            .alpha(if (paused) 0.4f else 1f)
            .drawWithCache {
                val center = Offset(size.width / 2f, size.height / 2f)
                val unit = reach.toPx() / DOT_REACH
                fun glow(color: Color) = Brush.radialGradient(
                    0f to color, 0.5f to color.copy(alpha = 0.5f), 1f to color.copy(alpha = 0f),
                    center = center, radius = DOT_REACH * unit,
                )
                val outer = glow(colors.glow)
                val inner = glow(colors.core)
                val outline = Path()
                onDrawBehind {
                    frame.longValue
                    val v = (pulse.level * 1.3f).coerceAtMost(1f)
                    val angle = pulse.turn * 2 * PI.toFloat()
                    scale((12f + 9f * v) / DOT_REACH, center) {
                        drawCircle(outer, DOT_REACH * unit, center, alpha = 0.35f + 0.60f * v)
                    }
                    val drift = Offset(1.5f * unit * cos(angle), 1.5f * unit * sin(angle))
                    translate(drift.x, drift.y) {
                        scale((11f + 8.5f * v) / DOT_REACH, center) {
                            drawCircle(inner, DOT_REACH * unit, center, alpha = 0.50f + 0.50f * v)
                        }
                    }
                    for (i in 0 until VoicePulse.MAX_RINGS) {
                        val progress = pulse.ringProgress(i)
                        if (progress < 0f) continue
                        drawCircle(
                            color = if (i % 2 == 0) colors.core else colors.glow,
                            radius = (8f + 11f * progress) * unit,
                            center = center,
                            alpha = pulse.ringStrength(i) * (1f - progress),
                            style = Stroke((2.2f * (1f - progress) + 0.4f) * unit),
                        )
                    }
                    outline.setToBlob(center, (7f + 3f * v) * unit, pulse.turn, amount = 0.2f + 0.45f * v)
                    drawPath(outline, colors.dot)
                }
            },
    )
}

/** The drawing is laid out on a grid that reaches this far from the middle; [VoicePulse] never needs more. */
private const val DOT_REACH = 21f

/**
 * Turns the microphone level into movement: a smooth [level], a slow [turn] for the wobble, and the rings. A ring
 * leaves when the voice rises above its own recent average, so it marks spoken stress for a quiet voice as well
 * as a loud one, and at a slower beat through steady loud speech. Plain Kotlin, so it is tested without a screen.
 */
internal class VoicePulse {
    var level = 0f
        private set
    var turn = 0f
        private set
    private var average = 0f
    private var sinceRing = RING_GAP
    private var nextRing = 0
    private val ages = FloatArray(MAX_RINGS) { RING_LIFE }
    private val strengths = FloatArray(MAX_RINGS)

    val isAtRest: Boolean
        get() = level == 0f && ages.all { it >= RING_LIFE }

    /** How far ring [i] has travelled, 0 to 1, or -1 when it is not on screen. */
    fun ringProgress(i: Int): Float = if (ages[i] < RING_LIFE) ages[i] / RING_LIFE else -1f

    fun ringStrength(i: Int): Float = strengths[i]

    fun step(target: Float, seconds: Float) {
        level += (target - level) * follow(seconds, if (target > level) 0.05f else 0.16f)
        if (target == 0f && level < 0.005f) level = 0f
        average += (level - average) * follow(seconds, 0.7f)
        turn = (turn + seconds / 2.4f) % 1f
        for (i in ages.indices) ages[i] = (ages[i] + seconds).coerceAtMost(RING_LIFE)
        sinceRing += seconds
        val stress = level > 0.30f && level - average > 0.08f && sinceRing >= RING_GAP
        val steady = level > 0.45f && sinceRing >= STEADY_GAP
        if (stress || steady) {
            ages[nextRing] = 0f
            strengths[nextRing] = (0.45f + 0.55f * level).coerceAtMost(1f)
            nextRing = (nextRing + 1) % MAX_RINGS
            sinceRing = 0f
        }
    }

    private fun follow(seconds: Float, slowness: Float) = 1f - exp(-seconds / slowness)

    companion object {
        const val RING_LIFE = 1.3f
        const val RING_GAP = 0.34f
        const val STEADY_GAP = 0.9f
        /** Enough that a ring has always faded before its place is used again (life / gap, rounded up). */
        const val MAX_RINGS = 4
    }
}
