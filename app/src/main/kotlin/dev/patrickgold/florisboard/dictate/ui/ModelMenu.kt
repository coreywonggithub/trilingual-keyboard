/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.dictate.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState as collectFlowAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.dictate.DictateController
import dev.patrickgold.florisboard.dictate.provider.LocalModelManager
import dev.patrickgold.florisboard.dictate.provider.ModelChoice
import dev.patrickgold.florisboard.dictate.provider.ModelChoices
import dev.patrickgold.florisboard.dictate.provider.ModelJob
import dev.patrickgold.florisboard.ime.smartbar.barPress
import dev.patrickgold.florisboard.ime.smartbar.drawGlassPill
import dev.patrickgold.florisboard.ime.theme.keyboardAccent
import dev.patrickgold.florisboard.ime.window.LocalWindowController
import dev.patrickgold.jetpref.datastore.model.collectAsState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.florisboard.lib.compose.stringRes

/** Which model list is open. The icons are in the tool bar and the list lies over the keys, so both read this. */
internal object ModelMenu {
    var open by mutableStateOf<ModelJob?>(null)
}

@Composable
internal fun modelJobName(kind: ModelJob): String = stringRes(
    when (kind) {
        ModelJob.VOICE -> R.string.dictate__model_menu_voice
        ModelJob.REWORDING -> R.string.dictate__model_menu_rewording
    },
)

/**
 * The short glass list under the wave or the polished text, with the model in use lit up. One tap changes it and closes the
 * list; a tap anywhere else only closes it. Drawn inside the keyboard rather than in a window of its own, so it
 * can never take the focus from the app being typed into.
 *
 * @param anchor the middle of the icon, from the left edge.
 */
@Composable
internal fun ModelMenuOverlay(barHeight: Dp, width: Dp, height: Dp, anchor: (ModelJob) -> Dp?, modifier: Modifier = Modifier) {
    val windowController = LocalWindowController.current
    DisposableEffect(Unit) { onDispose { ModelMenu.open = null } }
    LaunchedEffect(windowController) {
        windowController.isWindowShown.collectClosing()
    }
    val kind = ModelMenu.open ?: return
    val center = anchor(kind) ?: return
    val menuWidth = 252.dp.coerceAtMost(width - 12.dp)
    val left = (center - 34.dp).coerceIn(6.dp, (width - menuWidth - 6.dp).coerceAtLeast(6.dp))
    Box(modifier) {
        // From the keys down: the tools stay live, so the other icon opens its own list right away.
        Box(
            Modifier
                .fillMaxSize()
                .padding(top = barHeight)
                .pointerInput(Unit) { detectTapGestures { ModelMenu.open = null } },
        )
        ModelList(
            kind = kind,
            modifier = Modifier
                .offset(x = left, y = barHeight + 2.dp)
                .width(menuWidth)
                .heightIn(max = (height - barHeight - 8.dp).coerceAtLeast(0.dp)),
        )
    }
}

private suspend fun kotlinx.coroutines.flow.StateFlow<Boolean>.collectClosing(): Nothing =
    collect { shown -> if (!shown) ModelMenu.open = null }

@Composable
private fun ModelList(kind: ModelJob, modifier: Modifier) {
    val prefs by FlorisPreferenceStore
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accounts by prefs.dictate.providerAccounts.collectAsState()
    val voiceProvider by prefs.dictate.transcriptionProviderId.collectAsState()
    val rewordingProvider by prefs.dictate.rewordingProviderId.collectAsState()
    val realtime by prefs.dictate.realtimeTranscription.collectAsState()
    val downloaded = remember(kind) {
        if (kind == ModelJob.VOICE) LocalModelManager.installedIds(context) else emptyList()
    }
    val activeProvider = if (kind == ModelJob.VOICE) voiceProvider else rewordingProvider
    val choices = remember(kind, accounts, activeProvider, realtime, downloaded) {
        ModelChoices.list(kind, accounts, activeProvider, realtime, downloaded)
    }
    val singleCall = kind == ModelJob.REWORDING && accounts.getOrEmpty(voiceProvider).transcriptionViaChat

    fun choose(choice: ModelChoice) {
        scope.launch {
            if (!choice.selected) {
                prefs.dictate.providerAccounts.set(ModelChoices.choose(kind, accounts, choice, realtime))
                val active = if (kind == ModelJob.VOICE) prefs.dictate.transcriptionProviderId else prefs.dictate.rewordingProviderId
                active.set(choice.providerId)
                // Long enough to see the light move to it.
                delay(260L)
            }
            if (ModelMenu.open == kind) ModelMenu.open = null
        }
    }

    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .shadow(12.dp, shape)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFA464850), Color(0xFC222328))))
            .border(
                1.dp,
                Brush.verticalGradient(0f to Color.White.copy(alpha = 0.38f), 0.2f to Color.White.copy(alpha = 0.14f)),
                shape,
            )
            // Taps between the lines belong to the list, not to the keys beneath it.
            .pointerInput(Unit) { detectTapGestures { } }
            .verticalScroll(rememberScrollState())
            .padding(6.dp),
    ) {
        MenuHeading(modelJobName(kind), strong = true)
        if (singleCall) MenuHeading(stringRes(R.string.dictate__providers_rewording_single_call_note))
        var provider = ""
        for (choice in choices) {
            if (choice.providerId != provider) {
                provider = choice.providerId
                MenuHeading(choice.providerName)
            }
            MenuLine(ModelChoices.shortName(choice.model), lit = choice.selected) { choose(choice) }
        }
        MenuLine(stringRes(R.string.dictate__model_menu_more), lit = false, quiet = true) {
            ModelMenu.open = null
            DictateController.openProviderSettings(context)
        }
    }
}

@Composable
private fun MenuHeading(text: String, strong: Boolean = false) {
    Text(
        text = text,
        modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 3.dp),
        color = Color.White.copy(alpha = if (strong) 0.95f else 0.62f),
        fontSize = if (strong) 14.sp else 12.sp,
        lineHeight = if (strong) 18.sp else 16.sp,
        fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal,
    )
}

@Composable
private fun MenuLine(text: String, lit: Boolean, quiet: Boolean = false, onTap: () -> Unit) {
    val accent = keyboardAccent()
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { selected = lit }
            .barPress(label = text, onPressed = { pressed = it }, onTap = onTap)
            .drawBehind {
                val gap = 2.dp.toPx()
                val at = Offset(gap, gap)
                val pill = Size(size.width - 2 * gap, size.height - 2 * gap)
                if (lit) {
                    drawGlassPill(accent, at, pill, 11.dp.toPx())
                } else if (pressed) {
                    drawRoundRect(
                        Color.White.copy(alpha = 0.12f), at, pill,
                        androidx.compose.ui.geometry.CornerRadius(11.dp.toPx()),
                    )
                }
            }
            .padding(horizontal = 12.dp, vertical = 11.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = text,
            color = Color.White.copy(alpha = if (quiet) 0.75f else 0.96f),
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = if (lit) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
