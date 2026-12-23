/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.ime.smartbar

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.ime.input.LocalInputFeedbackController

/**
 * A press on something in the bars: it buzzes and lights up the moment the finger lands, like a key, and acts
 * when the finger lifts. [onDown] and [onCancel] pass the two halves on to actions that repeat while held (undo).
 * With [onHold], keeping the finger down does that instead of the tap.
 */
@Composable
internal fun Modifier.barPress(
    label: String,
    enabled: Boolean = true,
    onPressed: (Boolean) -> Unit = {},
    onDown: () -> Unit = {},
    onCancel: () -> Unit = {},
    onHold: (() -> Boolean)? = null,
    onTap: () -> Unit,
): Modifier {
    val prefs by FlorisPreferenceStore
    val feedback = LocalInputFeedbackController.current
    val isEnabled by rememberUpdatedState(enabled)
    val pressed by rememberUpdatedState(onPressed)
    val down by rememberUpdatedState(onDown)
    val cancel by rememberUpdatedState(onCancel)
    val hold by rememberUpdatedState(onHold)
    val tap by rememberUpdatedState(onTap)
    // A button that leaves the screen under the finger must not stay held.
    DisposableEffect(Unit) { onDispose { cancel() } }
    return this
        .semantics(mergeDescendants = true) {
            role = Role.Button
            contentDescription = label
            if (!enabled) disabled()
            onClick { if (enabled) { down(); tap() }; enabled }
        }
        // Never restarted by a button turning grey under the finger: the press would then not end.
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown().consume()
                if (!isEnabled) return@awaitEachGesture
                pressed(true)
                feedback.keyPress()
                down()
                val onHeld = hold
                val up = if (onHeld == null) {
                    waitForUpOrCancellation()
                } else {
                    try {
                        withTimeout(prefs.keyboard.longPressDelay.get().toLong()) { waitForUpOrCancellation() }
                    } catch (_: PointerEventTimeoutCancellationException) {
                        val held = onHeld()
                        val lifted = waitForUpOrCancellation()
                        if (held) {
                            lifted?.consume()
                            null
                        } else {
                            lifted
                        }
                    }
                }
                pressed(false)
                if (up != null) {
                    up.consume()
                    tap()
                } else {
                    cancel()
                }
            }
        }
}
