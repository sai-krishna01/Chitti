package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.LocationCity
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.ChittiMood
import com.example.data.ChittiPresets
import com.example.data.WeatherSnapshot
import com.example.data.local.ChittiSettings
import com.example.ui.theme.NotoSansTeluguFontFamily
import com.example.voice.GeminiAudioPlayer
import com.example.voice.GeminiAudioPlayer

@Composable
fun StudioScreen(
    settings: ChittiSettings,
    weather: WeatherSnapshot?,
    teluguVoiceAvailable: Boolean,
    activeVoiceEngine: String,
    onUpdateSettings: ((ChittiSettings) -> ChittiSettings) -> Unit,
    onPreviewMood: (ChittiMood) -> Unit,
    onTestVoice: () -> Unit,
    onRefreshWeather: (String) -> Unit,
    onResetAllMemory: () -> Unit,
    appCheckMode: String = "reCAPTCHA Enterprise",
    onSaveDebugToken: (String) -> Unit = {},
    onClearDebugToken: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var cityDraft by remember(settings.city) { mutableStateOf(settings.city) }
    var useWordsDraft by remember(settings.useWords) { mutableStateOf(settings.useWords) }
    var avoidWordsDraft by remember(settings.avoidWords) { mutableStateOf(settings.avoidWords) }
    var customDialectDraft by remember(settings.customDialect) { mutableStateOf(settings.customDialect) }
    var debugTokenDraft by remember { mutableStateOf("") }
    var showResetDialog by remember { mutableStateOf(false) }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Reset All Memory?") },
            text = { Text("This clears all chats, learned facts, and reminders from your phone. Your personality and dialect stay saved.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onResetAllMemory()
                        showResetDialog = false
                    }
                ) {
                    Text("Reset", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) { Text("Cancel") }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column {
                    Text(
                        text = "Chitti Studio",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Customize personality, Telugu slang, voice & weather city.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 1. Personalities (4)
            item {
                SectionLabel("Personality")
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChittiPresets.PERSONALITIES.forEach { p ->
                        val selected = settings.personalityId == p.id
                        Card(
                            onClick = { onUpdateSettings { it.copy(personalityId = p.id) } },
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainer
                            ),
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("personality_${p.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = p.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                        else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = p.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "“${p.sampleRoast}”",
                                        fontFamily = NotoSansTeluguFontFamily,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = "Selected",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. Telugu Regional Dialects (7)
            item {
                SectionLabel("Telugu Dialect (${ChittiPresets.DIALECTS.size} regions)")
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChittiPresets.DIALECTS.forEach { d ->
                        val selected = settings.dialectId == d.id && settings.customDialect.isBlank()
                        Card(
                            onClick = {
                                customDialectDraft = ""
                                onUpdateSettings { it.copy(dialectId = d.id, customDialect = "") }
                            },
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainer
                            ),
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("dialect_${d.id}")
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = d.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                        else MaterialTheme.colorScheme.onSurface
                                    )
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = "Selected",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = d.badge,
                                    fontFamily = NotoSansTeluguFontFamily,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = d.sampleLine,
                                    fontFamily = NotoSansTeluguFontFamily,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // 3. Word Choices & Custom Slang
            item {
                SectionLabel("Your Word Choices")
                Spacer(Modifier.height(8.dp))
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = useWordsDraft,
                            onValueChange = { useWordsDraft = it },
                            label = { Text("Call me with these words") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = avoidWordsDraft,
                            onValueChange = { avoidWordsDraft = it },
                            label = { Text("Never use these words") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = customDialectDraft,
                            onValueChange = { customDialectDraft = it },
                            label = { Text("Optional custom style override") },
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                onUpdateSettings {
                                    it.copy(
                                        useWords = useWordsDraft,
                                        avoidWords = avoidWordsDraft,
                                        customDialect = customDialectDraft
                                    )
                                }
                            },
                            modifier = Modifier
                                .align(Alignment.End)
                                .testTag("save_words_button")
                        ) {
                            Text("Save Style")
                        }
                    }
                }
            }

            // 4. Mood Preview Strip
            item {
                SectionLabel("Preview Chitti’s Face Moods")
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ChittiMood.entries.forEach { m ->
                        Surface(
                            onClick = { onPreviewMood(m) },
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, m.glowColor.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = "${m.emoji} ${m.label}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }

            // 5. Voice & Weather
            item {
                SectionLabel("Voice & Weather")
                Spacer(Modifier.height(8.dp))
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Auto-speak replies", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "Engine: $activeVoiceEngine",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Switch(
                                checked = settings.autoSpeak,
                                onCheckedChange = { checked -> onUpdateSettings { it.copy(autoSpeak = checked) } }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Natural Telugu AI Voice", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = if (settings.useCloudVoice) "Uses Gemini TTS (works without voice pack)"
                                    else if (teluguVoiceAvailable) "Uses installed device Telugu TTS"
                                    else "Uses device fallback TTS",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = settings.useCloudVoice,
                                onCheckedChange = { checked -> onUpdateSettings { it.copy(useCloudVoice = checked) } },
                                modifier = Modifier.testTag("cloud_voice_switch")
                            )
                        }

                        if (settings.useCloudVoice) {
                            Text("Human AI Voice", style = MaterialTheme.typography.labelLarge)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                GeminiAudioPlayer.VOICE_OPTIONS.forEach { opt ->
                                    FilterChip(
                                        selected = settings.voiceName == opt.id,
                                        onClick = { onUpdateSettings { it.copy(voiceName = opt.id) } },
                                        label = {
                                            Text("${opt.label} · ${opt.vibe}")
                                        },
                                        modifier = Modifier.testTag("voice_${opt.id.lowercase()}")
                                    )
                                }
                            }
                        }

                        if (settings.useCloudVoice) {
                            Text("Human AI Voice", style = MaterialTheme.typography.labelLarge)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                GeminiAudioPlayer.VOICE_OPTIONS.forEach { opt ->
                                    FilterChip(
                                        selected = settings.voiceName == opt.id,
                                        onClick = { onUpdateSettings { it.copy(voiceName = opt.id) } },
                                        label = {
                                            Text("${opt.label} · ${opt.vibe}")
                                        },
                                        modifier = Modifier.testTag("voice_${opt.id.lowercase()}")
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Direct Mic Mode", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = if (settings.useDirectMic) "Best for Telugu/Telgish on all phones"
                                    else "Uses Android SpeechRecognizer",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = settings.useDirectMic,
                                onCheckedChange = { checked -> onUpdateSettings { it.copy(useDirectMic = checked) } },
                                modifier = Modifier.testTag("direct_mic_switch")
                            )
                        }

                        Text("Mic language", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = settings.speechLangTag == "te-IN",
                                onClick = { onUpdateSettings { it.copy(speechLangTag = "te-IN") } },
                                label = { Text("Telugu (te-IN)") }
                            )
                            FilterChip(
                                selected = settings.speechLangTag == "en-IN",
                                onClick = { onUpdateSettings { it.copy(speechLangTag = "en-IN") } },
                                label = { Text("English (en-IN)") }
                            )
                        }

                        Text(
                            text = "Voice speed: ${"%.1f".format(settings.voiceRate)}x",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Slider(
                            value = settings.voiceRate,
                            onValueChange = { r -> onUpdateSettings { it.copy(voiceRate = r) } },
                            valueRange = 0.7f..1.4f
                        )

                        Text(
                            text = "Voice pitch: ${"%.2f".format(settings.voicePitch)}",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Slider(
                            value = settings.voicePitch,
                            onValueChange = { p -> onUpdateSettings { it.copy(voicePitch = p) } },
                            valueRange = 0.8f..1.35f
                        )

                        OutlinedButton(
                            onClick = onTestVoice,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("test_voice_button")
                        ) {
                            Icon(Icons.Filled.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Test Chitti’s Voice")
                        }

                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = cityDraft,
                                onValueChange = { cityDraft = it },
                                label = { Text("Weather city") },
                                leadingIcon = { Icon(Icons.Filled.LocationCity, contentDescription = null) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    onUpdateSettings { it.copy(city = cityDraft.trim()) }
                                    onRefreshWeather(cityDraft.trim())
                                },
                                modifier = Modifier.testTag("save_city_button")
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = "Refresh weather", modifier = Modifier.size(18.dp))
                            }
                        }
                        weather?.let {
                            Text(
                                text = it.summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // 5b. Internet & Phone Actions
            item {
                SectionLabel("Internet & Phone Powers")
                Spacer(Modifier.height(8.dp))
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Public,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text("Live Internet Search & URLs", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "Google Search grounding for live news, scores & links",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = settings.webSearchEnabled,
                                onCheckedChange = { checked -> onUpdateSettings { it.copy(webSearchEnabled = checked) } },
                                modifier = Modifier.testTag("web_search_switch")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Phone & App Actions", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "Open YouTube, WhatsApp, Maps, dialer, alarms, timers, settings & volume",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = settings.phoneActionsEnabled,
                                onCheckedChange = { checked -> onUpdateSettings { it.copy(phoneActionsEnabled = checked) } },
                                modifier = Modifier.testTag("phone_actions_switch")
                            )
                        }
                    }
                }
            }

            // 5c. Security / App Check (advanced sideload helper)
            item {
                SectionLabel("Security (App Check)")
                Spacer(Modifier.height(8.dp))
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Security,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Active: $appCheckMode",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = "Real-phone APKs automatically use reCAPTCHA Enterprise. Only paste a Firebase Console debug token below if you want to override it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = debugTokenDraft,
                            onValueChange = { debugTokenDraft = it },
                            label = { Text("Optional App Check debug token") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    onSaveDebugToken(debugTokenDraft)
                                    debugTokenDraft = ""
                                },
                                enabled = debugTokenDraft.isNotBlank(),
                                modifier = Modifier.testTag("save_debug_token_button")
                            ) {
                                Text("Save Token")
                            }
                            OutlinedButton(
                                onClick = onClearDebugToken,
                                modifier = Modifier.testTag("clear_debug_token_button")
                            ) {
                                Text("Use reCAPTCHA")
                            }
                        }
                    }
                }
            }

            // 6. Theme & Danger Zone
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onUpdateSettings { it.copy(darkTheme = !it.darkTheme) } }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (settings.darkTheme) Icons.Filled.DarkMode else Icons.Filled.LightMode,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = if (settings.darkTheme) "AMOLED Dark Mode" else "Light Mode",
                                style = MaterialTheme.typography.titleSmall
                            )
                        }
                        Switch(
                            checked = settings.darkTheme,
                            onCheckedChange = { dark -> onUpdateSettings { it.copy(darkTheme = dark) } }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                OutlinedButton(
                    onClick = { showResetDialog = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reset_memory_button")
                ) {
                    Icon(Icons.Filled.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Reset All Local Memory")
                }
            }

            // 7. Credits
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Original Chitti Project",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Created by Chaitanya Eshwar Prasad • MIT License",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "github.com/chaitanyaeshwarprasad/Chitti",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold
    )
}
