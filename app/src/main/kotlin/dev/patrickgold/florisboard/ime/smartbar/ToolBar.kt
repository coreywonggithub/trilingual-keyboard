/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.ime.smartbar

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.dictate.DictatePromptsLayout
import dev.patrickgold.florisboard.dictate.provider.ModelJob
import dev.patrickgold.florisboard.dictate.ui.CornerLight
import dev.patrickgold.florisboard.dictate.ui.ModelMenu
import dev.patrickgold.florisboard.dictate.ui.modelJobName
import dev.patrickgold.florisboard.editorInstance
import dev.patrickgold.florisboard.ime.keyboard.FlorisImeSizing
import dev.patrickgold.florisboard.ime.smartbar.quickaction.QuickAction
import dev.patrickgold.florisboard.ime.smartbar.quickaction.QuickActionArrangement
import dev.patrickgold.florisboard.ime.smartbar.quickaction.computeDisplayName
import dev.patrickgold.florisboard.ime.smartbar.quickaction.filterDictateHidden
import dev.patrickgold.florisboard.ime.smartbar.quickaction.keyData
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import dev.patrickgold.florisboard.ime.theme.FlorisImeUi
import dev.patrickgold.florisboard.keyboardManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.florisboard.lib.compose.stringRes
import org.florisboard.lib.snygg.ui.rememberSnyggThemeQuery

/** The tools of the bar, in their order. [key] is null for the two model lists. */
internal enum class BarTool(val key: TextKeyData?, val models: ModelJob? = null) {
    GIF(TextKeyData.IME_UI_MODE_GIF),
    EMOJI(TextKeyData.IME_UI_MODE_MEDIA),
    COPY(TextKeyData.CLIPBOARD_COPY),
    PASTE(TextKeyData.CLIPBOARD_PASTE),
    SETTINGS(TextKeyData.SETTINGS),
    VOICE_MODEL(null, ModelJob.VOICE),
    REWORDING_MODEL(null, ModelJob.REWORDING),
    UNDO(TextKeyData.UNDO),
    REDO(TextKeyData.REDO),
    CUT(TextKeyData.CLIPBOARD_CUT),
    SELECT_ALL(TextKeyData.CLIPBOARD_SELECT_ALL),
    /** Opens everything that is not in the bar. */
    MORE(TextKeyData.TOGGLE_ACTIONS_OVERFLOW);

    val icon: ImageVector
        get() = when (this) {
            GIF -> ToolIcons.Gif
            EMOJI -> ToolIcons.Emoji
            COPY -> ToolIcons.Copy
            PASTE -> ToolIcons.Paste
            SETTINGS -> ToolIcons.Settings
            VOICE_MODEL -> ToolIcons.Wave
            REWORDING_MODEL -> ToolIcons.Polish
            UNDO -> ToolIcons.Undo
            REDO -> ToolIcons.Redo
            CUT -> ToolIcons.Cut
            SELECT_ALL -> ToolIcons.SelectAll
            MORE -> ToolIcons.More
        }

    companion object {
        /** A folded phone has room for four; the dots have the rest. */
        fun forWidth(wide: Boolean): List<BarTool> = if (wide) entries else listOf(GIF, EMOJI, PASTE, SETTINGS, MORE)
    }
}

/** Where everything in the bar sits: the light, then the tools, then the languages at the right end. */
internal data class ToolBarLayout(val light: Dp, val tool: Dp, val languages: Dp) {
    /** The middle of tool [index], from the left edge of the bar. */
    fun toolCenter(index: Int): Dp = light + tool * index + tool / 2

    companion object {
        /** @param languages how many the bar has to show; 0 when they run down the right edge instead. */
        fun of(width: Dp, wide: Boolean, tools: Int, languages: Int): ToolBarLayout {
            val light = if (wide) 56.dp else 50.dp
            val capsule = if (languages < 2) 0.dp else (if (wide) 50.dp else 38.dp) * languages + 4.dp
            val room = (width - light - capsule - EDGE).coerceAtLeast(0.dp)
            val tool = (room / tools.coerceAtLeast(1)).coerceAtMost(if (wide) 52.dp else 44.dp)
            return ToolBarLayout(light, tool, capsule)
        }

        val EDGE = 3.dp
    }
}

/**
 * What the three dots open: every tool that is not already in the bar, the magic wand
 * with the rewording prompts included. Tools the user has hidden stay hidden.
 */
internal fun toolsBehindTheDots(
    arrangement: QuickActionArrangement,
    promptsLayout: DictatePromptsLayout,
    inTheBar: List<BarTool>,
): List<QuickAction> {
    val shown = inTheBar.mapNotNull { it.key?.code }.toSet() +
        setOf(KeyCode.IME_UI_MODE_DICTATE, KeyCode.TOGGLE_ACTIONS_OVERFLOW)
    return (listOfNotNull(arrangement.stickyAction) + arrangement.dynamicActions)
        .filterDictateHidden(promptsLayout)
        .filter { it.keyData().code !in shown }
}

/**
 * The bar right above the keys: the living light that is the dictation button, the tools, and, unless they run
 * down the right edge, the languages. While a word is typed the words take the tools' place, and so do the
 * dictation, the password manager and the emoji search (see [BarUse]). It never changes its height.
 */
@Composable
internal fun ToolBar(
    width: Dp,
    wide: Boolean,
    languages: Int,
    modifier: Modifier = Modifier,
    emojiSearch: Boolean = false,
) {
    val tools = BarTool.forWidth(wide)
    val layout = ToolBarLayout.of(width, wide, tools.size, languages)
    val state = rememberBarState(emojiSearch)
    val light = state.use.keepsLight(wide)
    val capsule = state.use.keepsLanguages(wide, state.picking)
    // They come back right where a word just was: a second tap on that word is not for them.
    var languagesDeaf by remember { mutableStateOf(false) }
    LaunchedEffect(state.picking) {
        if (!state.picking) delay(LANGUAGES_DEAF_MS)
        languagesDeaf = state.picking
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(FlorisImeSizing.smartbarHeight),
    ) {
        // Every part has its fixed place, whatever else comes and goes.
        if (light) CornerLight(Modifier.width(layout.light).fillMaxHeight())
        // Out at once, so nothing lies under the words; back softly.
        AnimatedVisibility(
            visible = state.use == BarUse.TOOLS,
            modifier = Modifier.padding(start = layout.light),
            enter = fadeIn(tween(160)),
            exit = ExitTransition.None,
        ) {
            Row(Modifier.fillMaxHeight()) {
                for (tool in tools) ToolButton(tool, Modifier.width(layout.tool).fillMaxHeight())
            }
        }
        if (state.use != BarUse.TOOLS) {
            BarContent(
                state = state,
                wide = wide,
                modifier = Modifier.padding(
                    start = if (light) layout.light else ToolBarLayout.EDGE,
                    end = ToolBarLayout.EDGE + if (capsule) layout.languages else 0.dp,
                ),
            )
        }
        if (layout.languages > 0.dp) {
            AnimatedVisibility(
                visible = capsule,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = ToolBarLayout.EDGE),
                enter = fadeIn(tween(160)),
                exit = ExitTransition.None,
            ) {
                LanguageCapsule(
                    vertical = false,
                    modifier = Modifier.width(layout.languages).fillMaxHeight().deaf(languagesDeaf),
                )
            }
        }
    }
}

private const val LANGUAGES_DEAF_MS = 200L

private fun Modifier.deaf(on: Boolean): Modifier = if (!on) this else pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}

/** The color of plain icons and words in the bars, from the theme. */
@Composable
internal fun barForeground(): Color {
    val style = rememberSnyggThemeQuery(FlorisImeUi.SmartbarActionKey.elementName)
    return style.foreground().takeIf { it.isSpecified } ?: Color.White
}

@Composable
private fun ToolButton(tool: BarTool, modifier: Modifier) {
    val context = LocalContext.current
    val keyboardManager by context.keyboardManager()
    val evaluator by keyboardManager.activeSmartbarEvaluator.collectAsState()
    val key = tool.key
    if (key == null || tool.models != null) {
        val kind = tool.models ?: return
        BarIconButton(
            icon = tool.icon,
            label = modelJobName(kind),
            modifier = modifier,
            lit = ModelMenu.open == kind,
            onTap = { ModelMenu.open = if (ModelMenu.open == kind) null else kind },
        )
        return
    }
    val action = remember(key) { QuickAction.InsertKey(key) }
    var icon = tool.icon
    if (tool == BarTool.SELECT_ALL) {
        // A second tap takes the selection back, and the icon says so.
        val editorInstance by context.editorInstance()
        val selecting by remember(editorInstance) {
            editorInstance.activeContentFlow.map { it.selection.isSelectionMode }.distinctUntilChanged()
        }.collectAsState(initial = editorInstance.activeContent.selection.isSelectionMode)
        if (selecting) icon = ToolIcons.Deselect
    }
    val keyboardState by keyboardManager.activeState.collectAsState()
    BarIconButton(
        icon = icon,
        label = action.computeDisplayName(evaluator),
        modifier = modifier,
        lit = tool == BarTool.MORE && keyboardState.isActionsOverflowVisible,
        enabled = evaluator.evaluateEnabled(key),
        onDown = {
            ModelMenu.open = null
            action.onPointerDown(context)
        },
        onCancel = { action.onPointerCancel(context) },
        onTap = { action.onPointerUp(context) },
    )
}

@Composable
private fun BarIconButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    lit: Boolean = false,
    turned: Boolean = false,
    onDown: () -> Unit = {},
    onCancel: () -> Unit = {},
    onTap: () -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val color = barForeground()
    Box(
        modifier = modifier.barPress(
            label = label,
            enabled = enabled,
            onPressed = { pressed = it },
            onDown = onDown,
            onCancel = onCancel,
            onTap = onTap,
        ),
        contentAlignment = Alignment.Center,
    ) {
        if (pressed || lit) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 2.dp, vertical = 3.dp)
                    .background(color.copy(alpha = 0.16f), RoundedCornerShape(11.dp)),
            )
        }
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(23.dp).rotate(if (turned) 180f else 0f),
            tint = color.copy(alpha = color.alpha * if (enabled) 0.86f else 0.32f),
        )
    }
}

/** The way back from the words to the tools. In the same place as the dots that open the rest of the tools. */
@Composable
internal fun BarDots(onTap: () -> Unit) {
    BarIconButton(
        icon = ToolIcons.More,
        label = stringRes(R.string.smartbar__show_tools),
        modifier = Modifier.width(40.dp).fillMaxHeight(),
        onTap = onTap,
    )
}

/** The small arrow at the end of the words. Pointing up, it closes again what it opened. */
@Composable
internal fun BarArrow(open: Boolean, label: String, enabled: Boolean = true, onTap: () -> Unit) {
    BarIconButton(
        icon = ToolIcons.Down,
        label = label,
        modifier = Modifier.width(44.dp).fillMaxHeight(),
        enabled = enabled,
        turned = open,
        onTap = onTap,
    )
}
