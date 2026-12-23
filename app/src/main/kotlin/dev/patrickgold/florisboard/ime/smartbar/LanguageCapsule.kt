/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.ime.smartbar

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState as collectFlowAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.ime.core.InputProfile
import dev.patrickgold.florisboard.ime.core.parseEnabledInputProfiles
import dev.patrickgold.florisboard.ime.theme.LanguageColors
import dev.patrickgold.florisboard.ime.theme.keyboardAccent
import dev.patrickgold.florisboard.subtypeManager
import dev.patrickgold.jetpref.datastore.model.collectAsState

/** What the languages down the right edge take from the keys of an open keyboard. */
internal val LanguageRailWidth = 54.dp

/** The languages the switcher offers, in their fixed order. */
@Composable
internal fun enabledLanguages(): List<InputProfile> {
    val prefs by FlorisPreferenceStore
    val raw by prefs.localization.enabledInputProfiles.collectAsState()
    return remember(raw) { parseEnabledInputProfiles(raw).toList() }
}

/**
 * The language switcher: one glass capsule in every language's color, with a lit glass pill on the one being
 * typed. One tap per
 * language, no cycling and no holding. [vertical] runs down the right edge of an open keyboard, otherwise it
 * sits at the right end of the tool bar. The space around the glass belongs to its buttons too, so a thumb at
 * the very edge of the screen still lands.
 */
@Composable
internal fun LanguageCapsule(vertical: Boolean, modifier: Modifier = Modifier) {
    val prefs by FlorisPreferenceStore
    val subtypeManager by LocalContext.current.subtypeManager()
    val subtype by subtypeManager.activeSubtypeFlow.collectFlowAsState()
    val subtypes by subtypeManager.subtypesFlow.collectFlowAsState()
    val colorByLanguage by prefs.theme.colorByLanguage.collectAsState()
    val accent = keyboardAccent()
    val languages = enabledLanguages()
    val active = languages.indexOf(InputProfile.from(subtype))
    val tints = remember(languages, colorByLanguage) {
        if (colorByLanguage) languages.map { LanguageColors.of(it).accent } else emptyList()
    }

    // The pill slides to the language that was tapped. Read while drawing only, so nothing recomposes for it.
    val position = remember { Animatable(active.coerceAtLeast(0).toFloat()) }
    LaunchedEffect(active) {
        if (active >= 0) position.animateTo(active.toFloat(), tween(PILL_SLIDE_MS))
    }

    val glass = Modifier.drawWithCache {
        val gap = 3.dp.toPx()
        val outside = if (vertical) Offset(4.dp.toPx(), 2.dp.toPx()) else Offset(1.dp.toPx(), 2.dp.toPx())
        val body = Size(size.width - 2 * outside.x, size.height - 2 * outside.y)
        val radius = 14.dp.toPx()
        val back = when {
            tints.size < 2 -> Brush.linearGradient(listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.10f)))
            vertical -> Brush.verticalGradient(tints.map { it.copy(alpha = CAPSULE_TINT) })
            else -> Brush.horizontalGradient(tints.map { it.copy(alpha = CAPSULE_TINT) })
        }
        val sheen = Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.10f), 0.3f to Color.Transparent,
            0.75f to Color.Transparent, 1f to Color.White.copy(alpha = 0.07f),
        )
        val rim = glassRim(size.height, top = 0.40f, sides = 0.18f)
        val along = if (vertical) size.height else size.width
        val cell = along / languages.size.coerceAtLeast(1)
        onDrawBehind {
            drawRoundRect(back, outside, body, CornerRadius(radius))
            drawRoundRect(sheen, outside, body, CornerRadius(radius))
            drawRim(rim, outside, body, radius)
            if (active < 0) return@onDrawBehind
            val at = position.value
            val from = at.toInt().coerceIn(0, languages.lastIndex)
            val color = if (tints.isEmpty()) accent else {
                lerp(tints[from], tints[(from + 1).coerceAtMost(tints.lastIndex)], (at - from).coerceIn(0f, 1f))
            }
            // The first and last pill keep the same distance to the capsule's end as to its sides.
            val start = (at * cell).coerceAtLeast(if (vertical) outside.y else outside.x) + gap
            val end = ((at + 1) * cell).coerceAtMost(along - (if (vertical) outside.y else outside.x)) - gap
            if (vertical) {
                drawGlassPill(color, Offset(outside.x + gap, start), Size(body.width - 2 * gap, end - start), radius - gap)
            } else {
                drawGlassPill(color, Offset(start, outside.y + gap), Size(end - start, body.height - 2 * gap), radius - gap)
            }
        }
    }

    @Composable
    fun Language(index: Int, cellModifier: Modifier) {
        val profile = languages[index]
        val available = subtypes.any(profile::matches)
        Box(
            modifier = cellModifier
                .semantics { selected = index == active }
                .barPress(label = profile.spokenName, enabled = available) { subtypeManager.switchToProfile(profile) },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = profile.badge,
                color = Color.White.copy(alpha = if (available) 1f else 0.38f),
                fontWeight = if (index == active) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                style = TextStyle(
                    fontSize = 17.sp,
                    lineHeight = 21.sp,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                ),
            )
        }
    }

    if (vertical) {
        Column(modifier.then(glass)) {
            for (i in languages.indices) Language(i, Modifier.weight(1f).fillMaxWidth())
        }
    } else {
        Row(modifier.then(glass)) {
            for (i in languages.indices) Language(i, Modifier.weight(1f).fillMaxHeight())
        }
    }
}

private val InputProfile.spokenName: String
    get() = when (this) {
        InputProfile.ENGLISH -> "English"
        InputProfile.MANDARIN -> "國語"
        InputProfile.CANTONESE -> "粵語"
        InputProfile.ZHUYIN -> "注音"
    }

private const val PILL_SLIDE_MS = 180
private const val CAPSULE_TINT = 0.46f

/** A glass edge: brightest along the top, where the light falls on it. */
internal fun glassRim(height: Float, top: Float, sides: Float): Brush = Brush.verticalGradient(
    0f to Color.White.copy(alpha = top), 0.22f to Color.White.copy(alpha = sides), 1f to Color.White.copy(alpha = sides),
    startY = 0f, endY = height,
)

internal fun DrawScope.drawRim(rim: Brush, topLeft: Offset, size: Size, radius: Float) {
    val line = 1.dp.toPx()
    drawRoundRect(
        brush = rim,
        topLeft = topLeft + Offset(line / 2, line / 2),
        size = Size(size.width - line, size.height - line),
        cornerRadius = CornerRadius(radius - line / 2),
        style = Stroke(line),
    )
}

/** A lit pill of colored glass, glowing softly in its own color. */
internal fun DrawScope.drawGlassPill(color: Color, topLeft: Offset, size: Size, radius: Float) {
    if (size.width <= 0f || size.height <= 0f) return
    val reach = PILL_GLOW_REACH.toPx()
    for (i in PILL_GLOW_STEPS downTo 1) {
        val out = reach * i / PILL_GLOW_STEPS
        drawRoundRect(
            // Thin outside, denser toward the pill, so it fades out instead of ending in rings.
            color = color.copy(alpha = PILL_GLOW_STRENGTH * 2f / PILL_GLOW_STEPS * (1f - (i - 0.5f) / PILL_GLOW_STEPS)),
            topLeft = topLeft - Offset(out, out),
            size = Size(size.width + 2 * out, size.height + 2 * out),
            cornerRadius = CornerRadius(radius + out),
        )
    }
    drawRoundRect(color, topLeft, size, CornerRadius(radius))
    val top = topLeft.y
    val bottom = topLeft.y + size.height
    drawRoundRect(
        brush = Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.42f), 0.48f to Color.White.copy(alpha = 0.06f),
            0.60f to Color.White.copy(alpha = 0f), 1f to Color.White.copy(alpha = 0.14f),
            startY = top, endY = bottom,
        ),
        topLeft = topLeft, size = size, cornerRadius = CornerRadius(radius),
    )
    drawRim(
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.60f), 0.25f to Color.White.copy(alpha = 0.18f),
            1f to Color.White.copy(alpha = 0.16f), startY = top, endY = bottom,
        ),
        topLeft, size, radius,
    )
}

private const val PILL_GLOW_STEPS = 22
private const val PILL_GLOW_STRENGTH = 0.46f
private val PILL_GLOW_REACH = 12.dp
