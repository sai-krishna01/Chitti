package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.firebase.configureAppCheck
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.CompanionScreen
import com.example.ui.screens.MemoryScreen
import com.example.ui.screens.StudioScreen
import com.example.ui.theme.ChittiTheme
import com.example.ui.theme.NotoSansTeluguFontFamily
import com.example.viewmodel.ChittiViewModel

enum class ChittiTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    COMPANION("companion", "Chitti", Icons.Filled.Face, Icons.Outlined.Face),
    CHAT("chat", "Chat", Icons.Filled.ChatBubble, Icons.Outlined.ChatBubbleOutline),
    MEMORY("memory", "Memory", Icons.Filled.Psychology, Icons.Outlined.Psychology),
    STUDIO("studio", "Studio", Icons.Filled.Tune, Icons.Outlined.Tune)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // REQUIRED: Configure Firebase App Check with launch intent before setContent/ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            ChittiAppRoot()
        }
    }
}

@Composable
fun ChittiAppRoot(vm: ChittiViewModel = viewModel()) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val messages by vm.messages.collectAsStateWithLifecycle()
    val facts by vm.facts.collectAsStateWithLifecycle()
    val reminders by vm.reminders.collectAsStateWithLifecycle()
    val mood by vm.mood.collectAsStateWithLifecycle()
    val activity by vm.activity.collectAsStateWithLifecycle()
    val isSynthesizing by vm.isSynthesizing.collectAsStateWithLifecycle()
    val rmsLevel by vm.rmsLevel.collectAsStateWithLifecycle()
    val teluguLine by vm.currentTeluguLine.collectAsStateWithLifecycle()
    val englishSubtitle by vm.currentEnglishSubtitle.collectAsStateWithLifecycle()
    val partialTranscript by vm.partialTranscript.collectAsStateWithLifecycle()
    val weather by vm.weather.collectAsStateWithLifecycle()
    val isWeatherLoading by vm.isWeatherLoading.collectAsStateWithLifecycle()
    val errorBanner by vm.errorBanner.collectAsStateWithLifecycle()
    val toastBanner by vm.toastBanner.collectAsStateWithLifecycle()
    val teluguVoiceAvailable by vm.teluguVoiceAvailable.collectAsStateWithLifecycle()
    val activeVoiceEngine by vm.activeVoiceEngine.collectAsStateWithLifecycle()
    val webSources by vm.webSources.collectAsStateWithLifecycle()
    val appCheckMode by vm.appCheckMode.collectAsStateWithLifecycle()
    val dueReminder by vm.activeDueReminder.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(ChittiTab.COMPANION) }
    val snackbarHostState = remember { SnackbarHostState() }

    val audioPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            vm.toggleListening()
        } else {
            vm.clearError()
            android.widget.Toast.makeText(
                context,
                "Allow microphone permission to talk to Chitti",
                android.widget.Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun requestMicAndListen() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            vm.toggleListening()
        } else {
            audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val screenPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            vm.analyzeScreenImage(uri)
        }
    }

    fun pickScreenOrPhoto() {
        screenPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    val screenPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            vm.analyzeScreenImage(uri)
        }
    }

    fun pickScreenOrPhoto() {
        screenPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    LaunchedEffect(toastBanner) {
        toastBanner?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            vm.clearToast()
        }
    }

    LaunchedEffect(errorBanner, currentTab) {
        if (currentTab != ChittiTab.COMPANION && errorBanner != null) {
            snackbarHostState.showSnackbar(errorBanner!!)
            vm.clearError()
        }
    }

    if (currentTab != ChittiTab.COMPANION) {
        BackHandler { currentTab = ChittiTab.COMPANION }
    }

    ChittiTheme(darkTheme = settings.darkTheme) {
        // Live Due Reminder Dialog
        dueReminder?.let { rem ->
            AlertDialog(
                onDismissRequest = { vm.dismissDueReminder() },
                title = { Text("⏰ Chitti Reminder!") },
                text = {
                    androidx.compose.foundation.layout.Column {
                        Text(
                            text = rem.teluguMessage,
                            fontFamily = NotoSansTeluguFontFamily,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = rem.englishLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = { vm.dismissDueReminder() }) { Text("Got it!") }
                }
            )
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (!useRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            ChittiTab.entries.forEach { tab ->
                                val selected = currentTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { currentTab = tab },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = { Text(tab.label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                    ),
                                    modifier = Modifier.testTag("nav_${tab.route}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxHeight()
                                .windowInsetsPadding(WindowInsets(0, 0, 0, 0))
                        ) {
                            ChittiTab.entries.forEach { tab ->
                                val selected = currentTab == tab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { currentTab = tab },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = { Text(tab.label) },
                                    modifier = Modifier.testTag("rail_${tab.route}")
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        when (currentTab) {
                            ChittiTab.COMPANION -> CompanionScreen(
                                mood = mood,
                                activity = activity,
                                isSynthesizing = isSynthesizing,
                                rmsLevel = rmsLevel,
                                teluguLine = teluguLine,
                                englishSubtitle = englishSubtitle,
                                partialTranscript = partialTranscript,
                                settings = settings,
                                weather = weather,
                                isWeatherLoading = isWeatherLoading,
                                errorBanner = errorBanner,
                                onDismissError = vm::clearError,
                                onPokeFace = vm::onPokeFace,
                                onMicClick = { requestMicAndListen() },
                                onStopSpeaking = vm::stopSpeaking,
                                onToggleAutoSpeak = vm::toggleAutoSpeak,
                                onSpeakCurrent = vm::speakCurrentLine,
                                onRefreshWeather = { vm.refreshWeather() },
                                onSendMessage = vm::sendMessage,
                                onOpenStudio = { currentTab = ChittiTab.STUDIO },
                                webSources = webSources,
                                onOpenWebSource = vm::openWebSource,
                                onPickScreenImage = { pickScreenOrPhoto() }
                            )

                            ChittiTab.CHAT -> ChatScreen(
                                messages = messages,
                                activity = activity,
                                onSendMessage = vm::sendMessage,
                                onMicClick = { requestMicAndListen() },
                                onSpeakText = { te, en -> vm.voiceManager.speak(te, en, mood) },
                                onClearChats = vm::clearChats,
                                onPickScreenImage = { pickScreenOrPhoto() }
                            )

                            ChittiTab.MEMORY -> MemoryScreen(
                                facts = facts,
                                reminders = reminders,
                                onAddFact = vm::addFact,
                                onDeleteFact = vm::deleteFact,
                                onAddReminder = vm::addManualReminder,
                                onMarkReminderDone = vm::markReminderDone,
                                onDeleteReminder = vm::deleteReminder
                            )

                            ChittiTab.STUDIO -> StudioScreen(
                                settings = settings,
                                weather = weather,
                                teluguVoiceAvailable = teluguVoiceAvailable,
                                activeVoiceEngine = activeVoiceEngine,
                                onUpdateSettings = vm::updateSettings,
                                onPreviewMood = {
                                    vm.setMoodPreview(it)
                                    currentTab = ChittiTab.COMPANION
                                },
                                onTestVoice = vm::testVoice,
                                onRefreshWeather = { vm.refreshWeather(it) },
                                onResetAllMemory = vm::resetAllMemory,
                                appCheckMode = appCheckMode,
                                onSaveDebugToken = vm::saveDebugToken,
                                onClearDebugToken = vm::clearDebugToken
                            )
                        }
                    }
                }
            }
        }
    }
}
