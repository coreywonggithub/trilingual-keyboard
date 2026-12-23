/* Copyright (C) 2026 The Trilingual Keyboard Contributors */
package dev.patrickgold.florisboard.app.settings.localization

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.ime.core.InputProfile
import dev.patrickgold.florisboard.ime.nlp.pinyin.PersonalPhrases
import dev.patrickgold.florisboard.lib.compose.FlorisScreen
import dev.patrickgold.jetpref.datastore.model.collectAsState
import kotlinx.coroutines.launch

/**
 * Self-service vocabulary. English/Latin words are stored in a pref the Latin corrector treats as known (so
 * they are never autocorrected and surface as candidates). Chinese words go to the pinyin personal-phrase
 * store the keyboard already loads AND syncs, so they appear instantly and propagate to other devices — they
 * need a Hanyu-pinyin reading (which also drives Zhuyin input, since that is bridged through pinyin).
 */
@Composable
fun CustomWordsScreen() = FlorisScreen {
    title = "Custom Words"
    previewFieldVisible = true
    iconSpaceReserved = false

    val prefs by FlorisPreferenceStore
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    content {
        var profile by remember { mutableStateOf(InputProfile.ENGLISH) }
        var word by remember { mutableStateOf("") }
        var reading by remember { mutableStateOf("") }
        var refresh by remember { mutableIntStateOf(0) }
        var editingRow by remember { mutableStateOf<Pair<String, String?>?>(null) }
        val isEnglish = profile == InputProfile.ENGLISH

        val enRaw by prefs.localization.customEnglishWords.collectAsState()
        val englishWords = remember(enRaw) {
            enRaw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        }
        // Re-read the SharedPreferences-backed Chinese phrases whenever we add/remove (refresh tick) or switch.
        val chineseWords = remember(profile, refresh) {
            if (isEnglish) emptyList() else PersonalPhrases.list(context, profile)
        }

        fun addEnglish(w: String) {
            val next = (englishWords + w.trim()).map { it }.distinct().joinToString("\n")
            scope.launch { prefs.localization.customEnglishWords.set(next) }
        }
        fun removeEnglish(w: String) {
            val next = englishWords.filterNot { it.equals(w, ignoreCase = true) }.joinToString("\n")
            scope.launch { prefs.localization.customEnglishWords.set(next) }
        }
        fun editEnglish(old: String, replacement: String) {
            val next = englishWords
                .map { if (it == old) replacement.trim() else it }
                .filter(String::isNotEmpty)
                .distinct()
                .joinToString("\n")
            scope.launch { prefs.localization.customEnglishWords.set(next) }
        }

        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "Add words the keyboard should never autocorrect and should offer as candidates — brand names, " +
                    "jargon, product names. English words work everywhere; Chinese words need a pinyin reading.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(InputProfile.ENGLISH, InputProfile.MANDARIN, InputProfile.CANTONESE).forEach { p ->
                    FilterChip(
                        selected = profile == p,
                        onClick = { profile = p; word = ""; reading = "" },
                        label = { Text(if (p == InputProfile.MANDARIN) "國 / 注" else p.badge) },
                    )
                }
            }

            OutlinedTextField(
                value = word,
                onValueChange = { word = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(if (isEnglish) "Word (e.g. FlorisBoard)" else "Word (e.g. 臺灣大學)") },
                singleLine = true,
            )
            if (!isEnglish) {
                OutlinedTextField(
                    value = reading,
                    onValueChange = { reading = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Reading — Hanyu pinyin (e.g. taiwandaxue)") },
                    singleLine = true,
                )
            }
            Button(
                enabled = word.isNotBlank() && (isEnglish || reading.isNotBlank()),
                onClick = {
                    if (isEnglish) {
                        addEnglish(word)
                    } else if (PersonalPhrases.add(context, profile, reading, word)) {
                        refresh++
                    }
                    word = ""; reading = ""
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Add")
            }
        }

        val rows: List<Pair<String, String?>> =
            if (isEnglish) englishWords.map { it to null }
            else chineseWords.map { it.second to it.first }

        if (rows.isEmpty()) {
            Text(
                "No custom words yet for ${if (profile == InputProfile.MANDARIN) "國 / 注" else profile.badge}.",
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                rows.forEach { (text, reading2) ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(text, style = MaterialTheme.typography.bodyLarge)
                                if (reading2 != null) {
                                    Text(
                                        reading2,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            IconButton(onClick = { editingRow = text to reading2 }) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit")
                            }
                            IconButton(onClick = {
                                if (isEnglish) {
                                    removeEnglish(text)
                                } else {
                                    PersonalPhrases.remove(context, profile, reading2 ?: "", text)
                                    refresh++
                                }
                            }) {
                                Icon(Icons.Default.Close, contentDescription = "Remove")
                            }
                        }
                    }
                }
            }
        }

        editingRow?.let { (oldText, oldReading) ->
            var replacementText by remember(editingRow) { mutableStateOf(oldText) }
            var replacementReading by remember(editingRow) { mutableStateOf(oldReading.orEmpty()) }
            AlertDialog(
                onDismissRequest = { editingRow = null },
                title = { Text("Edit custom word") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = replacementText,
                            onValueChange = { replacementText = it },
                            label = { Text("Word") },
                            singleLine = true,
                        )
                        if (oldReading != null) {
                            OutlinedTextField(
                                value = replacementReading,
                                onValueChange = { replacementReading = it },
                                label = { Text("Hanyu pinyin reading") },
                                singleLine = true,
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = replacementText.isNotBlank() &&
                            (oldReading == null || replacementReading.isNotBlank()),
                        onClick = {
                            if (oldReading == null) {
                                editEnglish(oldText, replacementText)
                            } else if (
                                PersonalPhrases.edit(
                                    context = context,
                                    profile = profile,
                                    oldReading = oldReading,
                                    oldText = oldText,
                                    newReading = replacementReading,
                                    newText = replacementText,
                                )
                            ) {
                                refresh++
                            }
                            editingRow = null
                        },
                    ) {
                        Text("Save")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { editingRow = null }) {
                        Text("Cancel")
                    }
                },
            )
        }
    }
}
