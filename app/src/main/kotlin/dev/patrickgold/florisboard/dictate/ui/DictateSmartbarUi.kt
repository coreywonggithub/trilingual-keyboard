/*
 * Copyright (C) 2026 DevEmperor (Dictate)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.dictate.ui

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Adjust
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Delete
import androidx.compose.animation.core.Animatable
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState as collectFlowAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.dictate.DictateController
import dev.patrickgold.florisboard.dictate.DictateLanguages
import dev.patrickgold.florisboard.dictate.provider.DictateApiException
import dev.patrickgold.florisboard.ime.theme.FlorisImeUi
import dev.patrickgold.florisboard.ime.theme.keyboardAccent
import dev.patrickgold.jetpref.datastore.model.collectAsState
import kotlinx.coroutines.delay
import org.florisboard.lib.compose.stringRes
import org.florisboard.lib.snygg.ui.SnyggIcon
import org.florisboard.lib.snygg.ui.SnyggIconButton
import org.florisboard.lib.snygg.ui.SnyggRow
import org.florisboard.lib.snygg.ui.SnyggText
import org.florisboard.lib.snygg.ui.rememberSnyggThemeQuery

/**
 * Gboard-style in-Smartbar dictation indicator. Rendered in the Smartbar's center area (left of the
 * sticky mic button) while [DictateController] is recording or transcribing, so the keyboard itself
 * stays fully visible instead of being replaced by a separate panel.
 *
 * - Recording: a cancel button, a voice-reactive red dot + an elapsed `m:ss` timer, and a pause/resume
 *   button. The sticky mic (rendered by the Smartbar) stops the recording and starts transcribing.
 * - Transcribing: a morphing blob + label (blob only on a narrow bar), with a cloud icon while a failure is retried.
 * - Error: the error message, auto-cleared after a few seconds.
 *
 * @param showLight false when the living light in the tool bar is on screen too: the dot and the blob then only
 *  stand in where the words do not fit.
 */
@Composable
fun DictateSmartbarUi(state: DictateController.UiState, modifier: Modifier = Modifier, showLight: Boolean = true) {
    val arrangement = when {
        state is DictateController.UiState.Recording -> Arrangement.SpaceBetween
        state is DictateController.UiState.Error &&
            state.action != DictateController.ErrorAction.NONE -> Arrangement.SpaceBetween
        // The interrupted-recording chip always carries send/dismiss buttons on the right.
        state is DictateController.UiState.Interrupted -> Arrangement.SpaceBetween
        else -> Arrangement.Center
    }
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val compact = isCompactDictationBar(maxWidth, LocalDensity.current.fontScale)
        SnyggRow(
            elementName = FlorisImeUi.SmartbarSharedActionsRow.elementName,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp),
            horizontalArrangement = arrangement,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (state) {
                is DictateController.UiState.Recording -> RecordingContent(state, compact, showLight)
                is DictateController.UiState.Transcribing -> TranscribingContent(state, compact, showLight)
                is DictateController.UiState.Rewording -> RewordingContent(state, compact, showLight)
                is DictateController.UiState.Error -> ErrorContent(state, compact)
                is DictateController.UiState.Interrupted -> InterruptedContent(state, compact)
                is DictateController.UiState.Promo -> PromoContent(state.kind, state.message)
                else -> {}
            }
        }
    }
}

/**
 * Whether the dictation bar has too little room for words. With the mode badges (EN/國/粵) beside it, a folded
 * phone leaves about 120 dp, less than "Transcribing…" alone needs, so the text was
 * squeezed. Below the width that delete, dot, timer, language and pause need together, the bar shows a
 * red dot or blob and plain buttons instead. One limit for every state, so the bar does not switch between
 * words and shapes halfway through a dictation.
 */
internal fun isCompactDictationBar(width: Dp, fontScale: Float): Boolean =
    width < 210.dp * fontScale.coerceAtLeast(1f)

@Composable
private fun RecordingContent(state: DictateController.UiState.Recording, compact: Boolean, showLight: Boolean) {
    val prefs by FlorisPreferenceStore
    val context = LocalContext.current
    val keepScreenAwake by prefs.dictate.keepScreenAwake.collectAsState()
    // Long-form segmented dictation (#170): whether the "Next segment" button is active and how many cut
    // segments are transcribing in the background.
    val segmented by DictateController.segmentedRecording.collectFlowAsState()
    val segmentsInFlight by DictateController.segmentsInFlight.collectFlowAsState()
    // A one-shot flash of the Next button (accent tint + a brief grow) on every segment cut, so the user
    // sees a chunk was sent off (#170).
    val flushCount by DictateController.segmentFlushCount.collectFlowAsState()
    val accent = keyboardAccent()
    val nextFlash = remember { Animatable(0f) }
    LaunchedEffect(flushCount) {
        if (flushCount > 0) {
            nextFlash.snapTo(1f)
            nextFlash.animateTo(0f, tween(550))
        }
    }

    // Keep the screen on while the recording indicator is visible, if the user enabled it.
    val view = LocalView.current
    DisposableEffect(keepScreenAwake) {
        if (keepScreenAwake) view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    // Cancel button (far left) – discards the recording. In long-form it drops only the current (uncut)
    // segment and keeps recording, so you can scrap the last utterance without losing the transcript (#183).
    SnyggIconButton(
        elementName = FlorisImeUi.SmartbarActionKey.elementName,
        onClick = { DictateController.cancelOrDiscardSegment(context) },
        modifier = Modifier.fillMaxHeight().aspectRatio(1f),
    ) {
        SnyggIcon(
            imageVector = Icons.Default.Delete,
            contentDescription = stringRes(R.string.dictate__action_cancel),
        )
    }

    // Center: audio-reactive dot + elapsed timer. The narrow bar has room for the dot only.
    if (compact) {
        RecordingDot(DictateController.audioLevel, paused = state.paused)
    } else Row(verticalAlignment = Alignment.CenterVertically) {
        var elapsedMs by remember { mutableLongStateOf(state.accumulatedMs) }
        LaunchedEffect(state.startedAtMs, state.accumulatedMs, state.paused) {
            if (state.paused) {
                elapsedMs = state.accumulatedMs
            } else {
                while (true) {
                    elapsedMs = state.accumulatedMs + (SystemClock.elapsedRealtime() - state.startedAtMs)
                    delay(200L)
                }
            }
        }
        if (showLight) {
            RecordingDot(DictateController.audioLevel, paused = state.paused)
            // Room for the glow, so it never lies under the timer.
            Spacer(modifier = Modifier.width(16.dp))
        }
        SnyggText(text = formatElapsed(elapsedMs))
        // Segmented mode: how many cut segments are transcribing in the background right now.
        if (segmentsInFlight > 0) {
            Spacer(modifier = Modifier.width(8.dp))
            SnyggIcon(imageVector = Icons.Default.Sync, modifier = Modifier.size(14.dp))
            Spacer(modifier = Modifier.width(2.dp))
            SnyggText(text = "$segmentsInFlight")
        }
    }

    // Right group: the language, if only one is listened for + (in long-form mode) the "Next segment" button, otherwise the
    // pause/resume button — left of the sticky mic. Long-form replaces pause with Next: pausing is
    // redundant there (the Next button / auto-split already handle thought-breaks).
    Row(verticalAlignment = Alignment.CenterVertically) {
        // Listening for every language needs no sign. A single one, chosen in the settings, does: it is why a mixed
        // sentence comes out wrong. Until v190 this was a button, and one stray tap changed every later dictation.
        val language by prefs.dictate.activeInputLanguage.collectAsState()
        if (!compact && language != DictateLanguages.DETECT) SnyggText(text = DictateLanguages.of(language).shortCode)
        if (segmented) {
            SnyggIconButton(
                elementName = FlorisImeUi.SmartbarActionKey.elementName,
                onClick = { DictateController.flushSegment(context) },
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(1f)
                    .scale(1f + nextFlash.value * 0.35f),
            ) {
                Icon(
                    imageVector = Icons.Default.FastForward,
                    contentDescription = stringRes(R.string.dictate__action_next_segment),
                    tint = lerp(LocalContentColor.current, accent, nextFlash.value),
                )
            }
        } else {
            SnyggIconButton(
                elementName = FlorisImeUi.SmartbarActionKey.elementName,
                onClick = { DictateController.togglePause() },
                modifier = Modifier.fillMaxHeight().aspectRatio(1f),
            ) {
                SnyggIcon(
                    imageVector = if (state.paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                    contentDescription = stringRes(
                        if (state.paused) R.string.dictate__action_resume else R.string.dictate__action_pause,
                    ),
                )
            }
        }
    }
}

/** The blob, then the words when the bar has room for them. A retry adds a crossed-out cloud. */
@Composable
private fun TranscribingContent(state: DictateController.UiState.Transcribing, compact: Boolean, showLight: Boolean) {
    val retrying = state.attempt > 1
    val text = if (retrying) {
        stringRes(R.string.dictate__status_retrying, "attempt" to state.attempt)
    } else {
        stringRes(R.string.dictate__status_transcribing)
    }
    if (showLight || compact) DictationBlob(label = text.takeIf { compact })
    if (retrying) SnyggIcon(imageVector = Icons.Default.CloudOff, modifier = Modifier.size(18.dp))
    if (!compact) {
        Spacer(modifier = Modifier.width(8.dp))
        SnyggText(text = text)
    }
}

/**
 * Shown while a rewording/GPT request runs (auto-formatting, auto-apply or live prompt): the same blob, with the
 * active prompt's label when the bar has room for it. Mirrors [TranscribingContent].
 */
@Composable
private fun RewordingContent(state: DictateController.UiState.Rewording, compact: Boolean, showLight: Boolean) {
    val text = state.label.ifBlank { stringRes(R.string.dictate__status_rewording) }
    if (showLight || compact) DictationBlob(label = text.takeIf { compact })
    if (!compact) {
        Spacer(modifier = Modifier.width(8.dp))
        SnyggText(text = text)
    }
}

/**
 * Specific-error variant (roadmap 1.12): a kind-specific icon + a short localized headline, plus the
 * contextual action — resend the kept audio, open the provider settings (e.g. bad API key) or nothing.
 * Tapping the icon/message reveals the full raw provider detail in a popup. Errors that offer an action
 * stay until the user reacts; purely informational ones auto-clear after a few seconds.
 */
@Composable
private fun RowScope.ErrorContent(state: DictateController.UiState.Error, compact: Boolean) {
    val context = LocalContext.current
    var detailOpen by remember(state) { mutableStateOf(false) }
    // The narrow bar cuts or drops the message, so there the popup is always offered and carries it in full.
    val detail = if (compact) listOfNotNull(state.message, state.detail).filter { it.isNotBlank() }.joinToString("\n\n")
        else state.detail.orEmpty()
    val hasDetail = detail.isNotBlank()
    val hasAction = state.action != DictateController.ErrorAction.NONE
    // Real errors are tinted a distinct red so they stand out; informational notices (e.g. "no speech
    // detected", issue #93) use the normal themed Smartbar foreground so they don't look like a failure.
    val rowStyle = rememberSnyggThemeQuery(FlorisImeUi.SmartbarSharedActionsRow.elementName)
    val errorColor = if (state.neutral) rowStyle.foreground() else Color(0xFFE53935)

    // Icon + message. Tappable when a raw provider detail is available, opening the detail popup below.
    Box(modifier = if (hasAction) Modifier.weight(1f) else Modifier) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .clip(RoundedCornerShape(8.dp))
                .then(
                    if (hasDetail) {
                        Modifier.clickable { detailOpen = true }
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = errorIcon(state),
                contentDescription = null,
                tint = errorColor,
                modifier = Modifier.size(18.dp),
            )
            // Narrow and with buttons beside it: icon only, tap it for the message.
            if (!compact || !hasAction) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = state.message,
                    color = errorColor,
                    fontWeight = FontWeight.Medium,
                    fontSize = if (compact) 12.sp else TextUnit.Unspecified,
                    lineHeight = if (compact) 15.sp else TextUnit.Unspecified,
                    maxLines = if (compact) 2 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (detailOpen && hasDetail) {
            ErrorDetailPopup(detail = detail, onDismiss = { detailOpen = false })
        }
    }

    when (state.action) {
        DictateController.ErrorAction.RESEND -> {
            SendButton(onClick = { DictateController.sendRetainedAudio(context) })
            DismissButton()
        }
        DictateController.ErrorAction.OPEN_SETTINGS -> {
            SnyggIconButton(
                elementName = FlorisImeUi.SmartbarActionKey.elementName,
                onClick = { DictateController.openProviderSettings(context) },
                modifier = Modifier.fillMaxHeight().aspectRatio(1f),
            ) {
                SnyggIcon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = stringRes(R.string.dictate__action_settings),
                )
            }
            DismissButton()
        }
        DictateController.ErrorAction.SAVE_AUDIO -> {
            SnyggIconButton(
                elementName = FlorisImeUi.SmartbarActionKey.elementName,
                onClick = { DictateController.saveRetainedAudio(context) },
                modifier = Modifier.fillMaxHeight().aspectRatio(1f),
            ) {
                SnyggIcon(
                    imageVector = Icons.Default.SaveAlt,
                    contentDescription = stringRes(R.string.dictate__action_save_audio),
                )
            }
            DismissButton()
        }
        DictateController.ErrorAction.NONE -> {
            // Purely informational: auto-clear, but pause the timer while the detail popup is open.
            LaunchedEffect(state, detailOpen) {
                if (!detailOpen) {
                    delay(4000L)
                    DictateController.clearError()
                }
            }
        }
    }
}

/**
 * Shared "send the kept audio" (↻) button, used by both the error-resend chip and the interrupted-
 * recording chip (unified resend path). Both route through [DictateController.sendRetainedAudio].
 */
@Composable
private fun SendButton(onClick: () -> Unit, modifier: Modifier = Modifier.fillMaxHeight().aspectRatio(1f)) {
    SnyggIconButton(
        elementName = FlorisImeUi.SmartbarActionKey.elementName,
        onClick = onClick,
        modifier = modifier,
    ) {
        SnyggIcon(
            imageVector = Icons.Default.Refresh,
            contentDescription = stringRes(R.string.dictate__action_resend),
        )
    }
}

/** Shared dismiss (✗) button for the resend chips: drops the kept audio and returns to idle. */
@Composable
private fun DismissButton(modifier: Modifier = Modifier.fillMaxHeight().aspectRatio(1f)) {
    SnyggIconButton(
        elementName = FlorisImeUi.SmartbarActionKey.elementName,
        onClick = { DictateController.dismissRetainedAudio() },
        modifier = modifier,
    ) {
        SnyggIcon(
            imageVector = Icons.Default.Close,
            contentDescription = stringRes(R.string.dictate__action_dismiss),
        )
    }
}

/**
 * Interrupted-recording chip: shown on the next keyboard open after a recording was finalized because
 * the keyboard closed mid-recording. Neutral (not an error): a mic glyph + "recording interrupted"
 * headline with the captured length, then the shared send (↻) and dismiss (✗) buttons. Sending runs
 * the same resend path as the error chip.
 */
@Composable
private fun RowScope.InterruptedContent(state: DictateController.UiState.Interrupted, compact: Boolean) {
    val context = LocalContext.current
    val rowStyle = rememberSnyggThemeQuery(FlorisImeUi.SmartbarSharedActionsRow.elementName)
    // Narrow: the three buttons share the whole width, they are what has to be reachable.
    val button = if (compact) Modifier.weight(1f).fillMaxHeight() else Modifier.fillMaxHeight().aspectRatio(1f)
    if (!compact) Row(
        modifier = Modifier.weight(1f).fillMaxHeight().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Default.GraphicEq,
            contentDescription = null,
            tint = rowStyle.foreground(),
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        // Plain Text (not SnyggText) so we can force a single line + a slightly smaller font: the themed
        // Smartbar font wrapped onto two lines next to the send/dismiss buttons (looked cramped).
        Text(
            text = stringRes(
                R.string.dictate__interrupted_recording,
                "time" to formatElapsed(state.seconds * 1000L),
            ),
            color = rowStyle.foreground(),
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    // Continue (🎙) resumes recording on top of the interrupted audio; send (↻) transcribes it as-is.
    SnyggIconButton(
        elementName = FlorisImeUi.SmartbarActionKey.elementName,
        onClick = { DictateController.continueInterruptedRecording(context) },
        modifier = button,
    ) {
        SnyggIcon(
            imageVector = Icons.Default.Mic,
            contentDescription = stringRes(R.string.dictate__action_continue_recording),
        )
    }
    SendButton(onClick = { DictateController.sendRetainedAudio(context) }, modifier = button)
    DismissButton(modifier = button)
}

/** Popup with the full, unabbreviated provider error text (tap-to-expand from the error chip). */
@Composable
private fun ErrorDetailPopup(detail: String, onDismiss: () -> Unit) {
    DropdownMenu(expanded = true, onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .heightIn(max = 200.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(
                text = stringRes(R.string.dictate__error_details_title),
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.size(6.dp))
            Text(text = detail)
        }
    }
}

/** Kind-specific icon for the error chip; the open-settings action gets a key icon regardless of kind. */
private fun errorIcon(state: DictateController.UiState.Error): ImageVector = when {
    // Stopped, with the recording kept: the sign of the interrupted recording, not a warning.
    state.neutral && state.action == DictateController.ErrorAction.RESEND -> Icons.Default.GraphicEq
    state.action == DictateController.ErrorAction.OPEN_SETTINGS -> Icons.Default.VpnKey
    state.kind == DictateApiException.Kind.QUOTA_EXCEEDED -> Icons.Default.DataUsage
    state.kind == DictateApiException.Kind.CONTENT_SIZE_LIMIT -> Icons.Default.WarningAmber
    state.kind == DictateApiException.Kind.FORMAT_NOT_SUPPORTED -> Icons.Default.GraphicEq
    state.kind == DictateApiException.Kind.TIMEOUT -> Icons.Default.Schedule
    state.kind == DictateApiException.Kind.NETWORK -> Icons.Default.CloudOff
    state.kind == DictateApiException.Kind.SERVER_ERROR -> Icons.Default.CloudOff
    else -> Icons.Default.ErrorOutline
}

/**
 * One-time Smartbar nudge: a tinted icon, a short message and accept (✓) / decline (✗) buttons.
 * Accepting opens the Play Store (rate, 9.7), PayPal (donate, 9.8) or the in-app "What's new" dialog
 * (changelog after an update, 11.9); both buttons mark the nudge as handled so it never reappears.
 * Shown only when idle, replacing the normal Smartbar.
 */
@Composable
private fun PromoContent(kind: DictateController.PromoKind, message: String? = null) {
    val context = LocalContext.current
    val rowStyle = rememberSnyggThemeQuery(FlorisImeUi.SmartbarSharedActionsRow.elementName)
    val accent = keyboardAccent()
    val leadingIcon = when (kind) {
        DictateController.PromoKind.RATE -> Icons.Default.Star
        DictateController.PromoKind.DONATE -> Icons.Default.Favorite
        DictateController.PromoKind.CHANGELOG -> Icons.Default.NewReleases
        DictateController.PromoKind.FLOATING_BUTTON -> Icons.Default.Adjust
        DictateController.PromoKind.MILESTONE -> Icons.Default.EmojiEvents
    }
    // Milestone text is dynamic (which milestone), so it arrives via [message]; the rest map to a res.
    val messageRes = when (kind) {
        DictateController.PromoKind.RATE -> R.string.dictate__promo_rate_message
        DictateController.PromoKind.DONATE -> R.string.dictate__promo_donate_message
        DictateController.PromoKind.CHANGELOG -> R.string.dictate__promo_changelog_message
        DictateController.PromoKind.FLOATING_BUTTON -> R.string.dictate__promo_floating_button_message
        DictateController.PromoKind.MILESTONE -> R.string.dictate__stats_milestone_title
    }
    val actionRes = when (kind) {
        DictateController.PromoKind.RATE -> R.string.dictate__promo_rate_action
        DictateController.PromoKind.DONATE -> R.string.dictate__promo_donate_action
        DictateController.PromoKind.CHANGELOG -> R.string.dictate__promo_changelog_action
        DictateController.PromoKind.FLOATING_BUTTON -> R.string.dictate__promo_floating_button_action
        DictateController.PromoKind.MILESTONE -> R.string.dictate__promo_milestone_action
    }

    // Gentle pop-in (fade + slight scale) on top of the Smartbar's own slide transition.
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val appear by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(220),
        label = "promoAppear",
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxHeight()
            .padding(horizontal = 4.dp)
            .graphicsLayer {
                alpha = appear
                val s = 0.92f + 0.08f * appear
                scaleX = s
                scaleY = s
            },
    ) {
        // Tinted leading icon (star = rate, heart = donate, badge = update/changelog).
        Icon(
            imageVector = leadingIcon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        // Plain Text (not SnyggText) constrained with weight + single line + ellipsis: long localized
        // messages (e.g. German "Dictate unterstützen?") must shrink/ellipsize instead of wrapping and
        // pushing the accept/dismiss controls off-screen, which would leave the nudge un-dismissable.
        // fill = false keeps the row compact and centered for short locales.
        Text(
            text = message ?: stringRes(messageRes),
            color = rowStyle.foreground(),
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(modifier = Modifier.width(10.dp))
        // Filled accent pill = primary action (opens Play Store / PayPal / the in-app changelog).
        Text(
            text = stringRes(actionRes),
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(percent = 50))
                .background(accent)
                .clickable { DictateController.acceptPromo(context) }
                .padding(horizontal = 14.dp, vertical = 6.dp),
        )
        Spacer(modifier = Modifier.width(2.dp))
        // Subtle dismiss.
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .clickable { DictateController.declinePromo() }
                .padding(6.dp),
        ) {
            SnyggIcon(
                imageVector = Icons.Default.Close,
                contentDescription = stringRes(R.string.dictate__action_no),
                modifier = Modifier.size(18.dp).alpha(0.6f),
            )
        }
    }
}

private fun formatElapsed(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(totalSec / 60L, totalSec % 60L)
}
