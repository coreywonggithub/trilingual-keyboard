/* Copyright (C) 2026 The Trilingual Keyboard Contributors */
package dev.patrickgold.florisboard.app.settings.localization

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.ime.core.DefaultInputProfiles
import dev.patrickgold.florisboard.ime.core.ZhuyinInputProfiles
import dev.patrickgold.florisboard.ime.core.InputProfile
import dev.patrickgold.florisboard.ime.core.parseEnabledInputProfiles
import dev.patrickgold.florisboard.ime.core.serializeEnabledInputProfiles
import dev.patrickgold.florisboard.lib.compose.FlorisScreen
import dev.patrickgold.jetpref.datastore.model.collectAsState
import kotlinx.coroutines.launch
import org.florisboard.lib.compose.stringRes

@Composable
fun TypingModesScreen() = FlorisScreen {
    title = stringRes(R.string.trilingual__typing_modes_title)
    previewFieldVisible = true
    iconSpaceReserved = false

    val prefs by FlorisPreferenceStore
    val scope = rememberCoroutineScope()
    val enabledRaw by prefs.localization.enabledInputProfiles.collectAsState()
    val enabled = parseEnabledInputProfiles(enabledRaw)
    val cornerQuotes by prefs.localization.chineseCornerQuotes.collectAsState()

    fun apply(profiles: Set<InputProfile>) {
        scope.launch { prefs.localization.enabledInputProfiles.set(serializeEnabledInputProfiles(profiles)) }
    }

    content {
        Text(
            text = stringRes(R.string.trilingual__typing_modes_intro),
            modifier = Modifier.padding(16.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(onClick = { apply(DefaultInputProfiles) }, modifier = Modifier.weight(1f)) {
                Text(stringRes(R.string.trilingual__typing_modes_preset_pinyin))
            }
            Button(onClick = { apply(ZhuyinInputProfiles) }, modifier = Modifier.weight(1f)) {
                Text(stringRes(R.string.trilingual__typing_modes_preset_zhuyin))
            }
        }
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            InputProfile.entries.forEach { profile ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${profile.badge}  ${profile.displayName()}")
                            if (profile == InputProfile.ZHUYIN) {
                                Text(stringRes(R.string.trilingual__typing_modes_zhuyin_summary))
                            }
                        }
                        Switch(
                            checked = profile in enabled,
                            onCheckedChange = { checked ->
                                val next = enabled.toMutableSet().apply {
                                    if (checked) add(profile) else remove(profile)
                                }
                                if (next.isNotEmpty()) apply(next)
                            },
                        )
                    }
                }
            }
        }
        Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringRes(R.string.trilingual__corner_quotes_title))
                    Text(stringRes(R.string.trilingual__corner_quotes_summary))
                }
                Switch(
                    checked = cornerQuotes,
                    onCheckedChange = { checked ->
                        scope.launch { prefs.localization.chineseCornerQuotes.set(checked) }
                    },
                )
            }
        }
        Text(
            text = stringRes(R.string.trilingual__typing_modes_learning_note),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
}

private fun InputProfile.displayName(): String = when (this) {
    InputProfile.ENGLISH -> "English"
    InputProfile.MANDARIN -> "Mandarin Pinyin"
    InputProfile.CANTONESE -> "Cantonese via Pinyin"
    InputProfile.ZHUYIN -> "注音（大千）"
}
