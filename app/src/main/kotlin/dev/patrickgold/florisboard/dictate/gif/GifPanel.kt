/*
 * Copyright (C) 2026 DevEmperor (Dictate)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.dictate.gif

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import coil3.compose.AsyncImage
import dev.patrickgold.florisboard.FlorisImeService
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.dictate.ui.LegacyLayoutState
import dev.patrickgold.florisboard.ime.ImeUiMode
import dev.patrickgold.florisboard.ime.editor.EditorInstance
import dev.patrickgold.florisboard.ime.keyboard.FlorisImeSizing
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyboardLayout
import dev.patrickgold.florisboard.ime.theme.FlorisImeUi
import dev.patrickgold.florisboard.ime.window.LocalWindowController
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.florisboard.ime.theme.keyboardAccent
import dev.patrickgold.jetpref.datastore.model.collectAsState as collectPrefAsState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.florisboard.lib.android.showShortToast
import org.florisboard.lib.compose.stringRes
import org.florisboard.lib.snygg.ui.SnyggBox
import org.florisboard.lib.snygg.ui.SnyggColumn
import org.florisboard.lib.snygg.ui.SnyggIconButton
import org.florisboard.lib.snygg.ui.SnyggRow
import org.florisboard.lib.snygg.ui.SnyggText

/** How long typing has to pause before a search runs on its own. Enter searches at once. */
private const val SEARCH_DEBOUNCE_MS = 600L

/**
 * The GIF panel, its own [ImeUiMode.GIF] next to the typing keyboard (opened via the GIF QuickAction).
 * Three states, one layout:
 *  - **Home** (no query): recently used GIFs, then trending.
 *  - **Typing a search** ([dev.patrickgold.florisboard.ime.keyboard.KeyboardManager.gifSearchQuery] is set):
 *    the typing keyboard comes up inside the panel, over its lower part. The panel keeps its height, so the
 *    search bar and the GIFs under it stay exactly where they were; the GIFs change only when results for
 *    the typed query have arrived. Results load after a short pause in typing, or at once on Enter.
 *  - **Results** (after Enter): the keyboard goes away and the same grid gets the whole panel.
 *
 * Until v178 a search replaced the panel by the keyboard with a search row in the Smartbar's place: the
 * window changed height, the GIFs vanished until Enter, and with recent searches to offer the row did not
 * even show a search field.
 *
 * GIFs are shown large (unlike emojis they'd be unreadable small). Tapping a GIF inserts it; long-pressing
 * a recently used GIF removes it from history. Requires a free KLIPY API key (Settings → Emojis & GIFs);
 * without one an onboarding empty-state is shown. Attribution per KLIPY's terms.
 */
@Composable
fun GifPanel(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val keyboardManager by context.keyboardManager()
    val prefs by FlorisPreferenceStore
    val accent = keyboardAccent()
    val apiKey by prefs.gif.klipyApiKey.collectPrefAsState()
    val history by prefs.gif.history.collectPrefAsState()
    val submittedQuery by keyboardManager.gifSearchSubmit.collectAsState()
    val typedQuery by keyboardManager.gifSearchQuery.collectAsState()
    val scope = rememberCoroutineScope()
    val hasKey = apiKey.isNotBlank()
    val searching = typedQuery != null

    // What the grid should show ("" = trending) and what it does show (null = nothing loaded yet).
    val wantedQuery = wantedGifQuery(typedQuery, submittedQuery)
    var shownQuery by remember { mutableStateOf<String?>(null) }
    var gifs by remember { mutableStateOf<List<GifItem>>(emptyList()) }
    var page by remember { mutableStateOf(1) }
    var hasNext by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf(false) }
    val gridState = rememberLazyStaggeredGridState()

    // First page whenever the key or the wanted query changes. What is on screen stays until the new page is
    // there, so the panel never blanks while a query is being typed.
    LaunchedEffect(apiKey, wantedQuery) {
        val query = wantedQuery // null: one letter typed, not worth a search yet
        if (!hasKey || query == null || (query == shownQuery && !loadError)) {
            loading = false
            return@LaunchedEffect
        }
        try {
            val cached = GifManager.cachedFirstPage(query)
            if (cached == null) {
                if (searching && query.isNotEmpty()) delay(SEARCH_DEBOUNCE_MS)
                loading = true
                GifManager.ensureCustomerId()
            }
            val first = cached ?: GifManager.firstPage(query)
            gifs = appendUnseenGifs(emptyList(), first.items)
            page = 1
            hasNext = first.hasNext
            loadError = false
            shownQuery = query
            gridState.scrollToItem(0)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = true
            gifs = emptyList()
            hasNext = false
            shownQuery = query
        }
        loading = false
    }

    // Remember a submitted term, so it is offered as a recent search next time.
    LaunchedEffect(submittedQuery) {
        submittedQuery?.takeIf { it.isNotBlank() }?.let { GifHistoryHelper.addSearch(prefs, it) }
    }

    // Infinite scroll: fetch the next page as the user nears the end of the grid.
    LaunchedEffect(gridState, shownQuery, apiKey) {
        val query = shownQuery ?: return@LaunchedEffect
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { lastVisible ->
                if (hasKey && hasNext && gifs.isNotEmpty() && lastVisible >= gifs.size - 6) {
                    try {
                        val next = GifManager.page(query, page + 1)
                        gifs = appendUnseenGifs(gifs, next.items)
                        page += 1
                        hasNext = next.hasNext
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        hasNext = false
                    }
                }
            }
    }

    fun insert(item: GifItem) {
        // A GIF picked straight from the as-you-type results counts as a search worth remembering.
        val searchedFor = shownQuery?.takeIf { searching && it.isNotEmpty() }
        scope.launch {
            val result = GifManager.insertGif(context, item)
            if (result == EditorInstance.MediaCommitResult.FAILED) {
                context.showShortToast(R.string.gif__insert_failed)
                return@launch
            }
            if (result == EditorInstance.MediaCommitResult.COPIED_TO_CLIPBOARD) {
                context.showShortToast(R.string.gif__copied_to_clipboard)
            }
            searchedFor?.let { GifHistoryHelper.addSearch(prefs, it) }
            keyboardManager.closeGifSearch(returnToPanel = false)
            keyboardManager.activeState.imeUiMode = ImeUiMode.TEXT
        }
    }

    SnyggColumn(
        elementName = FlorisImeUi.Media.elementName,
        modifier = modifier
            .fillMaxWidth()
            .height(gifPanelHeight()),
    ) {
        // Header: back, search field, settings (or clear, while typing). Same place and size in every state.
        SnyggRow(
            elementName = FlorisImeUi.MediaBottomRow.elementName,
            modifier = Modifier
                .fillMaxWidth()
                .height(FlorisImeSizing.smartbarHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GifHeaderButton(Icons.AutoMirrored.Filled.ArrowBack) {
                when {
                    searching -> keyboardManager.closeGifSearch()
                    !submittedQuery.isNullOrBlank() -> keyboardManager.gifSearchSubmit.value = null // home view
                    else -> keyboardManager.activeState.imeUiMode = ImeUiMode.TEXT
                }
            }
            GifSearchField(
                typedQuery = typedQuery,
                submittedQuery = submittedQuery,
                recentSearches = history.recentSearches,
                loading = loading && gifs.isNotEmpty(),
                accent = accent,
                enabled = hasKey,
                onActivate = { keyboardManager.activateGifSearch() },
                onPickRecent = { keyboardManager.submitGifSearch(it) },
                onRemoveRecent = { scope.launch { GifHistoryHelper.removeSearch(prefs, it) } },
                modifier = Modifier.weight(1f),
            )
            if (searching) {
                GifHeaderButton(Icons.Default.Close) {
                    if (typedQuery.isNullOrEmpty()) keyboardManager.closeGifSearch()
                    else keyboardManager.gifSearchQuery.value = ""
                }
            } else {
                GifHeaderButton(Icons.Default.Settings) { FlorisImeService.launchSettings("settings/media") }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clipToBounds(),
        ) {
            when {
                !hasKey -> GifSetupNeeded { FlorisImeService.launchSettings("settings/media") }
                loadError -> GifCentered {
                    SnyggText(FlorisImeUi.MediaEmojiSubheader.elementName, text = stringRes(R.string.gif__error))
                }
                shownQuery == null -> GifCentered { CircularProgressIndicator(color = accent) }
                else -> GifGrid(
                    gifs = gifs,
                    recentGifs = if (shownQuery.isNullOrEmpty()) history.recentGifs else emptyList(),
                    gridState = gridState,
                    onInsert = ::insert,
                    onRemoveRecent = { scope.launch { GifHistoryHelper.removeGif(prefs, it.id) } },
                )
            }
            if (hasKey) {
                SnyggText(
                    elementName = FlorisImeUi.SmartbarCandidateWordSecondaryText.elementName,
                    text = stringRes(R.string.gif__powered_by),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp),
                )
            }
        }

        if (searching) {
            // A glide would type its word into the app behind the search, not into the search.
            DisposableEffect(Unit) {
                LegacyLayoutState.suppressGlide.value = true
                onDispose { LegacyLayoutState.suppressGlide.value = false }
            }
            val evaluator by keyboardManager.activeEvaluator.collectAsState()
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                TextKeyboardLayout(evaluator = evaluator)
            }
        }
    }
}

/**
 * The query the grid should show: what is being typed, else what was submitted, else "" for trending. Null
 * while a single Latin letter is typed: too short to search for, so the grid keeps what it has. One Chinese
 * character is a word and does search.
 */
internal fun wantedGifQuery(typed: String?, submitted: String?): String? {
    if (typed == null) return submitted.orEmpty().trim()
    val query = typed.trim()
    return if (query.length == 1 && query[0].code < 0x2E80) null else query
}

/**
 * How much taller than the typing keyboard the GIF panel is: this strip is what stays visible of the GIFs
 * while the keyboard is up. Three key rows where that leaves the app behind it 45% of the screen, never less
 * than two.
 */
internal fun gifPanelExtraHeight(rowHeight: Dp, keyboardHeight: Dp, screenHeight: Dp): Dp =
    (screenHeight * 0.55f - keyboardHeight).coerceIn(rowHeight * 2, rowHeight * 3)

@Composable
private fun gifPanelHeight(): Dp {
    val rootInsets by LocalWindowController.current.activeRootInsets.collectAsState()
    val keyboardHeight = FlorisImeSizing.imeUiHeight()
    return keyboardHeight +
        gifPanelExtraHeight(FlorisImeSizing.keyboardRowBaseHeight, keyboardHeight, rootInsets.boundsDp.height)
}

@Composable
private fun GifHeaderButton(icon: ImageVector, onClick: () -> Unit) {
    SnyggIconButton(
        elementName = FlorisImeUi.MediaBottomRowButton.elementName,
        onClick = onClick,
        modifier = Modifier.size(FlorisImeSizing.smartbarHeight),
    ) {
        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(30.dp))
    }
}

/**
 * The search field of the panel header. Not a real text field: the keyboard cannot type into itself, so the
 * keys are folded into the query by KeyboardManager and shown here with a caret. With nothing typed yet, the
 * recent searches follow the placeholder inside the field (tap to search, long-press to delete).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GifSearchField(
    typedQuery: String?,
    submittedQuery: String?,
    recentSearches: List<String>,
    loading: Boolean,
    accent: Color,
    enabled: Boolean,
    onActivate: () -> Unit,
    onPickRecent: (String) -> Unit,
    onRemoveRecent: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val searching = typedQuery != null
    val text = if (searching) typedQuery else submittedQuery.orEmpty()
    var confirmDeleteTerm by remember { mutableStateOf<String?>(null) }
    Row(
        modifier = modifier
            .fillMaxHeight()
            .padding(vertical = 7.dp)
            .clip(RoundedCornerShape(50))
            .background(Color(0x22808080))
            .clickable(enabled = enabled && !searching) { onActivate() }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.padding(end = 8.dp).size(18.dp), contentAlignment = Alignment.Center) {
            if (loading) {
                CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
            } else {
                Icon(imageVector = Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }
        if (text.isEmpty()) {
            if (searching) GifCaret(accent)
            SnyggText(
                elementName = FlorisImeUi.SmartbarCandidateWordText.elementName,
                text = stringRes(R.string.gif__search_placeholder),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (searching) {
                LazyRow(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentPadding = PaddingValues(start = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items(recentSearches, key = { it }) { term ->
                        Box {
                            SnyggText(
                                elementName = FlorisImeUi.SmartbarCandidateWordText.elementName,
                                text = term,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .padding(horizontal = 3.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color(0x33808080))
                                    .combinedClickable(
                                        onClick = { onPickRecent(term) },
                                        onLongClick = { confirmDeleteTerm = term },
                                    )
                                    .padding(horizontal = 10.dp, vertical = 3.dp),
                            )
                            DeleteMenu(confirmDeleteTerm == term, { confirmDeleteTerm = null }) { onRemoveRecent(term) }
                        }
                    }
                }
            }
        } else {
            SnyggText(
                elementName = FlorisImeUi.SmartbarCandidateWordText.elementName,
                text = text,
                maxLines = 1,
                // The end of a long query is the part being typed.
                overflow = if (searching) TextOverflow.StartEllipsis else TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (searching) GifCaret(accent)
        }
    }
}

@Composable
private fun GifCaret(color: Color) {
    Box(
        modifier = Modifier
            .padding(horizontal = 1.dp)
            .size(width = 2.dp, height = 18.dp)
            .background(color),
    )
}

@Composable
private fun DeleteMenu(expanded: Boolean, onDismiss: () -> Unit, onDelete: () -> Unit) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(stringRes(R.string.action__delete)) },
            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
            onClick = {
                onDelete()
                onDismiss()
            },
        )
    }
}

/**
 * The GIFs. The recently used ones are the grid's first, full-width item rather than a row above it, so they
 * scroll away with the rest and the strip left over a typing keyboard is not all recents.
 * Staggered so GIFs keep their own aspect ratio and pack tightly (no fixed cell height leaving gaps under
 * shorter GIFs).
 */
@Composable
private fun GifGrid(
    gifs: List<GifItem>,
    recentGifs: List<GifItem>,
    gridState: LazyStaggeredGridState,
    onInsert: (GifItem) -> Unit,
    onRemoveRecent: (GifItem) -> Unit,
) {
    if (gifs.isEmpty() && recentGifs.isEmpty()) {
        GifCentered {
            SnyggText(FlorisImeUi.MediaEmojiSubheader.elementName, text = stringRes(R.string.gif__no_results))
        }
        return
    }
    var confirmDeleteGifId by remember { mutableStateOf<String?>(null) }
    LazyVerticalStaggeredGrid(
        state = gridState,
        columns = StaggeredGridCells.Adaptive(minSize = 128.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalItemSpacing = 4.dp,
    ) {
        if (recentGifs.isNotEmpty()) {
            item(key = "recents", span = StaggeredGridItemSpan.FullLine) {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(84.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items(recentGifs, key = { "recent-${it.id}" }) { item ->
                        Box {
                            GifThumb(
                                item = item,
                                fixedHeight = true,
                                onClick = { onInsert(item) },
                                onLongClick = { confirmDeleteGifId = item.id },
                            )
                            DeleteMenu(confirmDeleteGifId == item.id, { confirmDeleteGifId = null }) {
                                onRemoveRecent(item)
                            }
                        }
                    }
                }
            }
        }
        items(gifs, key = { it.id }) { item ->
            GifThumb(item = item, onClick = { onInsert(item) })
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GifThumb(
    item: GifItem,
    onClick: () -> Unit,
    fixedHeight: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    val ratio = if (item.width > 0 && item.height > 0) {
        (item.width.toFloat() / item.height.toFloat()).coerceIn(0.6f, 2.2f)
    } else 1f
    val base = if (fixedHeight) Modifier.fillMaxHeight() else Modifier.fillMaxWidth()
    val clickMod = if (onLongClick != null) {
        Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
    } else {
        Modifier.clickable { onClick() }
    }
    AsyncImage(
        model = item.previewUrl,
        contentDescription = item.title,
        contentScale = ContentScale.Crop,
        modifier = base
            .then(if (fixedHeight) Modifier.padding(horizontal = 3.dp) else Modifier)
            .aspectRatio(ratio)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0x22808080))
            .then(clickMod),
    )
}

@Composable
private fun GifCentered(content: @Composable () -> Unit) {
    SnyggBox(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
    ) { content() }
}

@Composable
private fun GifSetupNeeded(onSetup: () -> Unit) {
    SnyggBox(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SnyggText(FlorisImeUi.MediaEmojiSubheader.elementName, text = stringRes(R.string.gif__setup_needed))
            SnyggText(
                elementName = FlorisImeUi.SmartbarCandidateWordText.elementName,
                text = stringRes(R.string.gif__setup_needed_action),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { onSetup() }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}
