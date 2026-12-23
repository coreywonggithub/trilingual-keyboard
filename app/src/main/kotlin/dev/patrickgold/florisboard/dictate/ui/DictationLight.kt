/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.dictate.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.diagnostics.FlightLog
import dev.patrickgold.florisboard.dictate.DictateController
import dev.patrickgold.florisboard.ime.smartbar.barPress
import dev.patrickgold.florisboard.ime.theme.LanguageColors
import dev.patrickgold.florisboard.ime.theme.activeLanguageColors
import dev.patrickgold.florisboard.ime.window.LocalWindowController
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import org.florisboard.lib.compose.stringRes

/** What the light is doing. A paused recording rests like an idle one, only dimmer. */
internal enum class LightMode { RESTING, LISTENING, WORKING }

internal fun lightMode(state: DictateController.UiState): LightMode = when (state) {
    is DictateController.UiState.Recording -> if (state.paused) LightMode.RESTING else LightMode.LISTENING
    is DictateController.UiState.Transcribing, is DictateController.UiState.Rewording -> LightMode.WORKING
    else -> LightMode.RESTING
}

/**
 * How the light moves: it breathes for a moment when the keyboard opens or the language changes and then holds
 * still, swells and sends out rings with the voice, and churns while a transcript is on its way. Each state
 * melts into the next. Plain Kotlin, so it is tested without a screen.
 */
internal class LightMotion {
    val voice = VoicePulse()
    /** 0 to 1: how far the light has become the listening one. */
    var listening = 0f
        private set
    /** 0 to 1: how far it has become the working one. */
    var working = 0f
        private set
    /** Where it is in its loop, 0 to 1. */
    var turn = 0f
        private set
    var breath = 0f
        private set
    private var awake = 0f

    fun wake(seconds: Float = AWAKE_SECONDS) {
        awake = maxOf(awake, seconds)
    }

    fun isAtRest(mode: LightMode): Boolean =
        mode == LightMode.RESTING && awake == 0f && listening == 0f && working == 0f && voice.isAtRest

    fun step(mode: LightMode, level: Float, seconds: Float) {
        voice.step(if (mode == LightMode.LISTENING) level else 0f, seconds)
        listening = toward(listening, mode == LightMode.LISTENING, seconds)
        working = toward(working, mode == LightMode.WORKING, seconds)
        awake = (awake - seconds).coerceAtLeast(0f)
        // Slows down over its last second instead of freezing.
        val pace = maxOf(listening, working, (awake / SLOW_DOWN_SECONDS).coerceAtMost(1f))
        val loops = 1f / CALM_LOOP_SECONDS + working * (1f / WORKING_LOOP_SECONDS - 1f / CALM_LOOP_SECONDS)
        turn = (turn + seconds * pace * loops) % 1f
        breath = (breath + seconds * pace / BREATH_SECONDS) % 1f
    }

    private fun toward(value: Float, on: Boolean, seconds: Float): Float {
        val target = if (on) 1f else 0f
        val next = value + (target - value) * (1f - exp(-seconds / MELT_SECONDS))
        return if (kotlin.math.abs(target - next) < 0.01f) target else next
    }

    companion object {
        const val AWAKE_SECONDS = 5f
        const val SLOW_DOWN_SECONDS = 1.5f
        const val CALM_LOOP_SECONDS = 7f
        const val WORKING_LOOP_SECONDS = 3.2f
        const val BREATH_SECONDS = 3.9f
        const val MELT_SECONDS = 0.14f
    }
}

/**
 * The one living light: dictation itself, in the color of the language, and in every color while it works.
 * A contained one also never shines on the app above the tool bar. Draws only while something moves.
 */
@Composable
private fun LivingLight(
    state: DictateController.UiState,
    light: LightSize,
    modifier: Modifier = Modifier,
    grown: () -> Float = { 1f },
) {
    val colors = activeLanguageColors() ?: LanguageColors.English
    val mode = lightMode(state)
    val dimmed = state is DictateController.UiState.Recording && state.paused
    val motion = remember { LightMotion() }
    val frame = remember { mutableLongStateOf(0L) }
    val windowController = LocalWindowController.current
    var openings by remember { mutableIntStateOf(0) }
    LaunchedEffect(windowController) {
        windowController.isWindowShown.collect { shown -> if (shown) openings++ }
    }
    LaunchedEffect(mode, colors, openings) {
        motion.wake()
        var last = withFrameNanos { it }
        while (!motion.isAtRest(mode)) {
            withFrameNanos { now ->
                FlightLog.frame("light", wanted = lightMode(DictateController.state.value) != LightMode.RESTING)
                motion.step(mode, DictateController.audioLevel.value, ((now - last) / 1e9f).coerceIn(0f, 0.05f))
                last = now
                frame.longValue = now
            }
        }
    }
    Spacer(
        modifier = modifier.drawWithCache {
            val center = Offset(size.width / 2f, size.height / 2f)
            val r = light.resting.dp.toPx()
            val far = light.reach.dp.toPx()
            val space = size.minDimension / 2f
            val room = if (light.contained) space else far
            val ringStart = light.ringStart.dp.toPx()
            val ringEnd = room - (if (light.contained) 0.5f else 2f).dp.toPx()
            fun glow(color: Color) = Brush.radialGradient(
                0f to color, 0.5f to color.copy(alpha = 0.5f), 1f to color.copy(alpha = 0f),
                center = center, radius = far,
            )
            val outer = glow(colors.glow)
            val inner = glow(colors.core)
            val skin = Brush.linearGradient(
                0f to colors.warm, 0.45f to colors.core, 1f to colors.deep,
                start = center - Offset(r, r * 0.4f), end = center + Offset(r, r * 0.4f),
            )
            val shine = Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.5f), Color.White.copy(alpha = 0f)),
                center = center - Offset(r * 0.35f, r * 0.35f), radius = r * 0.95f,
            )
            fun spot(color: Color) = Brush.radialGradient(
                0f to color, 0.5f to color.copy(alpha = 0.5f), 1f to color.copy(alpha = 0f),
                center = center, radius = r,
            )
            val spots = WorkingColors.around.map(::spot)
            val heart = spot(WorkingColors.heart)
            val wheel = Brush.sweepGradient(WorkingColors.around + WorkingColors.around.first(), center)
            val outline = Path()
            onDrawBehind {
                frame.longValue
                val grow = grown()
                if (grow <= 0f) return@onDrawBehind
                val fade = (grow * 1.6f).coerceAtMost(1f) * if (dimmed) 0.45f else 1f
                val listening = motion.listening
                val working = motion.working
                val resting = (1f - listening - working).coerceAtLeast(0f)
                val v = (motion.voice.level * 1.3f).coerceAtMost(1f) * listening
                val angle = motion.turn * 2 * PI.toFloat()
                val breath = 0.5f + 0.5f * sin(motion.breath * 2 * PI.toFloat())
                val wobble = light.wobble(resting, listening, working, v)
                val body = light.body(resting, listening, working, breath, v, space.toDp().value).dp.toPx()
                val swell = body / r
                val glowRoom = far * resting + room * (1f - resting)
                val glowReach = (body * (1.65f + 0.6f * v)).coerceAtMost(glowRoom)
                val innerShift = body * 0.22f
                val innerReach = (body * 1.6f).coerceAtMost(glowRoom - innerShift).coerceAtMost(far * 0.9f)
                val oneColor = fade * (1f - working)
                clipRect(left = -far, top = if (light.contained) 0f else -far, right = size.width + far, bottom = size.height + far) {
                    scale(0.25f + 0.75f * grow, center) {
                        scale(glowReach / far, center) {
                            drawCircle(outer, far, center, alpha = oneColor * (resting * (0.40f + 0.15f * breath) + (1f - resting) * (0.55f + 0.35f * v)))
                        }
                        translate(innerShift * cos(angle), innerShift * sin(angle)) {
                            scale(innerReach / far, center) {
                                drawCircle(inner, far, center, alpha = oneColor * (0.40f + 0.20f * (1f - resting)))
                            }
                        }
                        for (i in 0 until VoicePulse.MAX_RINGS) {
                            val progress = motion.voice.ringProgress(i)
                            if (progress < 0f) continue
                            drawCircle(
                                color = if (i % 2 == 0) colors.core else colors.glow,
                                radius = ringStart + (ringEnd - ringStart) * progress,
                                center = center,
                                alpha = fade * motion.voice.ringStrength(i) * (1f - progress),
                                style = Stroke(minOf(ringStart, ringEnd - ringStart) * 0.13f * (1f - progress) + 0.5.dp.toPx()),
                            )
                        }
                        outline.setToBlob(center, r, motion.turn, amount = wobble)
                        scale(swell, center) {
                            rotate(degrees = motion.turn * 360f, pivot = center) {
                                if (working > 0f) {
                                    drawSpots(spots, r, motion.turn, alpha = fade * working * 0.8f) { out ->
                                        (room / body).coerceAtMost(1.6f) - out
                                    }
                                }
                                drawPath(outline, skin, alpha = fade)
                                drawPath(outline, shine, alpha = oneColor)
                                if (working > 0f) {
                                    clipPath(outline) {
                                        drawCircle(wheel, r * 1.3f, center, alpha = fade * working)
                                        drawSpots(spots, r, motion.turn, alpha = fade * working * 0.95f) { WorkingColors.SPOT }
                                        scale(WorkingColors.HEART, center) {
                                            drawCircle(heart, r, center, alpha = fade * working)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
    )
}

/** Draws every working color at its place, [size] times the radius [r] big for one that far out from the middle. */
private inline fun DrawScope.drawSpots(spots: List<Brush>, r: Float, turn: Float, alpha: Float, size: (out: Float) -> Float) {
    for (i in WorkingColors.order) {
        val at = WorkingColors.spot(i, turn)
        translate(at.x * r, at.y * r) {
            scale(size(at.getDistance()), center) { drawCircle(spots[i], r, center, alpha = alpha) }
        }
    }
}

/** Tap to talk, tap again to finish or stop. Holding the resting light picks a recording to transcribe instead. */
@Composable
private fun Modifier.dictationPress(): Modifier {
    val context = LocalContext.current
    return barPress(
        label = stringRes(R.string.quick_action__ime_ui_mode_dictate__tooltip),
        onHold = {
            val idle = DictateController.state.value is DictateController.UiState.Idle
            if (idle) DictateController.startFileTranscription(context)
            idle
        },
        onTap = {
            ModelMenu.open = null
            DictateController.onMicClick(context.applicationContext)
        },
    )
}

/**
 * How big the light's body is in each state, in dp. [quiet] and [loud] are the ends it moves between while listening.
 * A [contained] light keeps its glow and rings inside its own space while it works, whatever the voice does.
 */
internal class LightSize(
    val resting: Float,
    val quiet: Float,
    val loud: Float,
    val working: Float,
    val reach: Float,
    val contained: Boolean,
    private val voiceWobble: Float,
) {
    /** Where a ring leaves the light. */
    val ringStart: Float = minOf(loud, resting)

    fun wobble(resting: Float, listening: Float, working: Float, voice: Float): Float =
        resting * 0.35f + listening * (0.25f + voiceWobble * voice) + working

    /** The radius of the body; its outline, with the wobble at its widest, never passes [room]. */
    fun body(resting: Float, listening: Float, working: Float, breath: Float, voice: Float, room: Float): Float =
        (resting * this.resting * (0.86f + 0.05f * breath) +
            listening * (quiet + (loud - quiet) * voice) +
            working * this.working)
            .coerceAtMost(room / (1f + (BLOB_MAX_RADIUS - 1f) * wobble(resting, listening, working, voice)))

    companion object {
        /**
         * In the tool bar: at rest as tall as the glass pill on the active language, smaller while listening so the
         * rings have room inside the bar, and big again while it works.
         */
        val Corner = LightSize(18.5f, quiet = 11.6f, loud = 13f, working = 16.3f, reach = 38f, contained = true, voiceWobble = 0.25f)
        /** In the open middle of a split keyboard, where there is room to shine. */
        val Middle = LightSize(22f, quiet = 20.2f, loud = 26.8f, working = 22f, reach = 62f, contained = false, voiceWobble = 0.45f)
    }
}

/**
 * The colors of the working light, the same in every language: one color means it listens, all of them mean it
 * works. In the order of the rainbow, so neighbors mix cleanly.
 */
internal object WorkingColors {
    val around = listOf(
        Color(0xFFFF3B4E), Color(0xFFFFB02E), Color(0xFF25CF8A), Color(0xFF22B8FF), Color(0xFF7A5CFF), Color(0xFFFF4FC8),
    )
    val heart = Color(0xFFF3E9FF)
    /** Every other one first, so no color lies on top of all the others. */
    val order = intArrayOf(0, 2, 4, 1, 3, 5)
    const val SPOT = 0.62f
    const val HEART = 0.8f

    /** Where color [i] floats, 1 being the edge of the body. [turn] runs 0 to 1 without a seam. */
    fun spot(i: Int, turn: Float): Offset {
        val tau = 2 * PI.toFloat()
        val angle = tau * i / around.size + 0.3f * sin(2 * tau * turn + i * 2.1f)
        val out = 0.66f + 0.1f * sin(2 * tau * turn + i * 1.7f)
        return Offset(out * cos(angle), out * sin(angle))
    }
}

/** The dictation button at the left end of the tool bar, the same folded and open. */
@Composable
internal fun CornerLight(modifier: Modifier = Modifier) {
    val state by DictateController.state.collectAsState()
    Box(modifier.dictationPress()) {
        LivingLight(state, LightSize.Corner, Modifier.fillMaxSize())
    }
}

/**
 * The big light in the open middle of a split keyboard. Nothing is there until dictation starts; then it grows
 * out of the gap, and shrinks away when the words have arrived.
 */
@Composable
internal fun MiddleLight(modifier: Modifier = Modifier) {
    val state by DictateController.state.collectAsState()
    val dictating = state is DictateController.UiState.Recording ||
        state is DictateController.UiState.Transcribing || state is DictateController.UiState.Rewording
    val grown = remember { Animatable(0f) }
    LaunchedEffect(dictating) {
        grown.animateTo(if (dictating) 1f else 0f, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow))
    }
    val present by remember { derivedStateOf { grown.value > 0.01f } }
    if (!dictating && !present) return
    Box(
        modifier = modifier
            .size(MiddleLightTouchSize)
            .then(if (dictating) Modifier.dictationPress() else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        LivingLight(state, LightSize.Middle, Modifier.fillMaxSize(), grown = { grown.value })
    }
}

/** Small enough to stay clear of the keys on either side of the gap. */
internal val MiddleLightTouchSize = 64.dp
