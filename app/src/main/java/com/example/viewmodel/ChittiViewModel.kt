package com.example.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ChittiActivity
import com.example.data.ChittiAiService
import com.example.data.ChittiDeviceActions
import com.example.data.ChittiMood
import com.example.data.ParsedChittiReply
import com.example.data.WeatherService
import com.example.data.WeatherSnapshot
import com.example.data.WebSource
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChittiDatabase
import com.example.data.local.ChittiSettings
import com.example.data.local.ChittiSettingsStore
import com.example.data.local.FactEntity
import com.example.data.local.ReminderEntity
import com.example.firebase.clearCustomDebugToken
import com.example.firebase.ensureFirebaseInitialized
import com.example.firebase.getAppCheckMode
import com.example.firebase.saveCustomDebugToken
import com.example.voice.ChittiVoiceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ChittiViewModel(application: Application) : AndroidViewModel(application) {
    companion object {
        private const val TAG = "ChittiViewModel"
        private const val MAX_IMAGE_DIM = 1280
    }

    private val dao = ChittiDatabase.getInstance(application).chittiDao()
    private val settingsStore = ChittiSettingsStore(application)
    private val aiService = ChittiAiService()

    val settings: StateFlow<ChittiSettings> = settingsStore.settings

    val messages: StateFlow<List<ChatMessageEntity>> = dao.observeMessages()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val facts: StateFlow<List<FactEntity>> = dao.observeFacts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val reminders: StateFlow<List<ReminderEntity>> = dao.observeReminders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _mood = MutableStateFlow(ChittiMood.HAPPY)
    val mood: StateFlow<ChittiMood> = _mood.asStateFlow()

    private val _isThinking = MutableStateFlow(false)
    val isThinking: StateFlow<Boolean> = _isThinking.asStateFlow()

    private val _currentTeluguLine = MutableStateFlow("ఒరేయ్, వచ్చేశావా! ఏంటి రా సీన్ ఈరోజు?")
    val currentTeluguLine: StateFlow<String> = _currentTeluguLine.asStateFlow()

    private val _currentEnglishSubtitle = MutableStateFlow("Hey, you're here! What's the scene today?")
    val currentEnglishSubtitle: StateFlow<String> = _currentEnglishSubtitle.asStateFlow()

    private val _webSources = MutableStateFlow<List<WebSource>>(emptyList())
    val webSources: StateFlow<List<WebSource>> = _webSources.asStateFlow()

    private val _appCheckMode = MutableStateFlow(getAppCheckMode(application))
    val appCheckMode: StateFlow<String> = _appCheckMode.asStateFlow()

    private val _errorBanner = MutableStateFlow<String?>(null)
    val errorBanner: StateFlow<String?> = _errorBanner.asStateFlow()

    private val _toastBanner = MutableStateFlow<String?>(null)
    val toastBanner: StateFlow<String?> = _toastBanner.asStateFlow()

    private val _weather = MutableStateFlow<WeatherSnapshot?>(null)
    val weather: StateFlow<WeatherSnapshot?> = _weather.asStateFlow()

    private val _isWeatherLoading = MutableStateFlow(false)
    val isWeatherLoading: StateFlow<Boolean> = _isWeatherLoading.asStateFlow()

    private val _activeDueReminder = MutableStateFlow<ReminderEntity?>(null)
    val activeDueReminder: StateFlow<ReminderEntity?> = _activeDueReminder.asStateFlow()

    val voiceManager = ChittiVoiceManager(
        context = application,
        onSpeechResult = { transcript ->
            sendMessage(transcript)
        },
        onAudioClipReady = { wavBytes ->
            sendAudioMessage(wavBytes)
        },
        onSpeechError = { msg ->
            _errorBanner.value = msg
        }
    )

    val isListening: StateFlow<Boolean> = voiceManager.isListening
    val isSpeaking: StateFlow<Boolean> = voiceManager.isSpeaking
    val isSynthesizing: StateFlow<Boolean> = voiceManager.isSynthesizing
    val rmsLevel: StateFlow<Float> = voiceManager.rmsLevel
    val partialTranscript: StateFlow<String> = voiceManager.partialTranscript
    val teluguVoiceAvailable: StateFlow<Boolean> = voiceManager.teluguVoiceAvailable
    val activeVoiceEngine: StateFlow<String> = voiceManager.activeVoiceEngine

    val activity: StateFlow<ChittiActivity> = combine(
        isListening,
        _isThinking,
        isSpeaking
    ) { listening, thinking, speaking ->
        when {
            listening -> ChittiActivity.LISTENING
            thinking -> ChittiActivity.THINKING
            speaking -> ChittiActivity.SPEAKING
            else -> ChittiActivity.IDLE
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ChittiActivity.IDLE)

    private var pokeIndex = 0
    private val pokeReactions = listOf(
        Triple(ChittiMood.LAUGHING, "హహ! ఆగు రా, చక్కిలిగింతలు!", "Haha! Stop, that tickles!"),
        Triple(ChittiMood.PLAYFUL, "ఏంటి రా, అలా పొడుస్తున్నావ్?", "Hey, why are you poking me?"),
        Triple(ChittiMood.SURPRISED, "ఓయ్! నన్ను ఉలిక్కిపడేలా చేశావ్!", "Whoa! You startled me!"),
        Triple(ChittiMood.EXCITED, "సెప్పు మామా! ఏం కావాలి?", "Tell me buddy! What's up?"),
        Triple(ChittiMood.ANGRY, "ఇంకోసారి టచ్ చేస్తే రోస్ట్ చేస్తా!", "Touch me again and I'll roast you!")
    )

    init {
        ensureFirebaseInitialized(application)
        _appCheckMode.value = getAppCheckMode(application)
        viewModelScope.launch {
            settings.collect { s ->
                voiceManager.updateVoiceConfig(
                    langTag = s.speechLangTag,
                    rate = s.voiceRate,
                    pitch = s.voicePitch,
                    cloudVoiceEnabled = s.useCloudVoice,
                    voiceName = s.voiceName,
                    personalityId = s.personalityId
                )
            }
        }
        refreshWeather()
        seedLastLineIfHistoryExists()
        startReminderLoop()
    }

    private fun seedLastLineIfHistoryExists() {
        viewModelScope.launch {
            val existing = dao.observeMessages().first()
            val lastBot = existing.lastOrNull { !it.isUser }
            if (lastBot != null) {
                _currentTeluguLine.value = lastBot.teluguText
                _currentEnglishSubtitle.value = lastBot.englishSubtitle
                _mood.value = ChittiMood.fromTag(lastBot.moodKey)
            }
        }
    }

    private fun startReminderLoop() {
        viewModelScope.launch {
            while (isActive) {
                val dueList = dao.getDueReminders(System.currentTimeMillis())
                for (rem in dueList) {
                    dao.markReminderTriggered(rem.id)
                    _activeDueReminder.value = rem
                    _mood.value = ChittiMood.EXCITED
                    _currentTeluguLine.value = rem.teluguMessage
                    _currentEnglishSubtitle.value = "Reminder: ${rem.englishLabel}"
                    if (settings.value.autoSpeak) {
                        voiceManager.speak(rem.teluguMessage, rem.englishLabel, ChittiMood.EXCITED)
                    }
                }
                delay(10_000L)
            }
        }
    }

    fun dismissDueReminder() {
        _activeDueReminder.value = null
    }

    fun clearError() {
        _errorBanner.value = null
    }

    fun clearToast() {
        _toastBanner.value = null
    }

    fun saveDebugToken(rawToken: String) {
        val ok = saveCustomDebugToken(getApplication(), rawToken)
        _appCheckMode.value = if (ok) "Debug Token (Restart app)" else getAppCheckMode(getApplication())
        _toastBanner.value = if (ok) {
            "Debug token saved — close & reopen Chitti to activate."
        } else {
            "Enter a valid non-empty debug token."
        }
    }

    fun clearDebugToken() {
        clearCustomDebugToken(getApplication())
        _appCheckMode.value = "reCAPTCHA Enterprise (Restart app)"
        _toastBanner.value = "Custom token cleared — reopen Chitti to use reCAPTCHA."
    }

    fun openWebSource(url: String) {
        val res = ChittiDeviceActions.openUrl(getApplication(), url)
        if (!res.success) {
            _toastBanner.value = res.label
        }
    }

    fun onPokeFace() {
        if (_isThinking.value || isListening.value) return
        val reaction = pokeReactions[pokeIndex % pokeReactions.size]
        pokeIndex++
        _mood.value = reaction.first
        _currentTeluguLine.value = reaction.second
        _currentEnglishSubtitle.value = reaction.third
        if (settings.value.autoSpeak) {
            voiceManager.speak(reaction.second, reaction.third, reaction.first)
        }
    }

    fun setMoodPreview(mood: ChittiMood) {
        _mood.value = mood
    }

    fun toggleListening() {
        if (isListening.value) {
            voiceManager.stopListening(cancelRecording = false)
        } else {
            _errorBanner.value = null
            voiceManager.startListening(
                langTag = settings.value.speechLangTag,
                useDirectMic = settings.value.useDirectMic
            )
        }
    }

    fun stopSpeaking() {
        voiceManager.stopSpeaking()
    }

    fun toggleAutoSpeak() {
        val next = !settings.value.autoSpeak
        settingsStore.update { it.copy(autoSpeak = next) }
        if (!next) voiceManager.stopSpeaking()
    }

    fun speakCurrentLine() {
        voiceManager.speak(_currentTeluguLine.value, _currentEnglishSubtitle.value, _mood.value)
    }

    fun testVoice() {
        _errorBanner.value = null
        val line = "హాయ్ రా! నేను చిట్టి, నీ తెలుగు ఏఐ ఫ్రెండ్! ఇప్పుడు నా వాయిస్ మనిషిలా ఉందా?"
        val en = "Hi! I'm Chitti, your Telugu AI friend! Does my voice sound human now?"
        _mood.value = ChittiMood.HAPPY
        _currentTeluguLine.value = line
        _currentEnglishSubtitle.value = en
        voiceManager.speak(line, en, ChittiMood.HAPPY)
        _toastBanner.value = "Playing ${activeVoiceEngine.value}"
    }

    fun refreshWeather(overrideCity: String? = null) {
        val targetCity = overrideCity ?: settings.value.city
        if (targetCity.isBlank()) return
        viewModelScope.launch {
            _isWeatherLoading.value = true
            val result = WeatherService.fetchWeather(targetCity)
            _weather.value = result
            _isWeatherLoading.value = false
        }
    }

    private fun formatAiError(e: Exception): String {
        val raw = e.localizedMessage ?: e.message ?: "Couldn't reach Chitti right now."
        return if (raw.contains("App Check", ignoreCase = true)) {
            "$raw (Re-open app after installing latest APK, or add a debug token in Studio -> Security.)"
        } else {
            raw
        }
    }

    private suspend fun handleParsedReply(
        parsed: ParsedChittiReply,
        factList: List<String>,
        curSettings: ChittiSettings
    ) {
        _mood.value = parsed.mood
        _currentTeluguLine.value = parsed.teluguText
        _currentEnglishSubtitle.value = parsed.englishSubtitle
        _webSources.value = parsed.webSources

        dao.insertMessage(
            ChatMessageEntity(
                isUser = false,
                teluguText = parsed.teluguText,
                englishSubtitle = parsed.englishSubtitle,
                moodKey = parsed.mood.key
            )
        )

        for (fact in parsed.facts) {
            if (factList.none { it.equals(fact, ignoreCase = true) }) {
                dao.insertFact(FactEntity(text = fact))
                _toastBanner.value = "Remembered: $fact"
            }
        }

        for (rem in parsed.reminders) {
            val due = System.currentTimeMillis() + (rem.minutesFromNow * 60_000L).toLong()
            dao.insertReminder(
                ReminderEntity(
                    teluguMessage = rem.teluguMessage,
                    englishLabel = rem.englishLabel,
                    dueAtMillis = due
                )
            )
            _toastBanner.value = "Reminder set: ${rem.englishLabel}"
        }

        if (curSettings.phoneActionsEnabled) {
            for (action in parsed.actions) {
                val res = ChittiDeviceActions.execute(getApplication(), action)
                _toastBanner.value = res.label
            }
        }

        if (curSettings.autoSpeak) {
            voiceManager.speak(parsed.teluguText, parsed.englishSubtitle, parsed.mood)
        }
    }

    fun sendAudioMessage(wavBytes: ByteArray) {
        if (_isThinking.value) return
        voiceManager.stopSpeaking()
        _errorBanner.value = null
        _webSources.value = emptyList()
        _isThinking.value = true
        _mood.value = ChittiMood.THINKING
        _currentTeluguLine.value = "వింటున్నాను రా…"
        _currentEnglishSubtitle.value = "Processing your voice message…"

        viewModelScope.launch {
            ensureFirebaseInitialized(getApplication())
            val historyBefore = messages.value
            try {
                val curSettings = settings.value
                val factList = dao.getRecentFactTexts()
                val weatherCtx = _weather.value?.summary

                val parsed = aiService.streamReplyFromAudio(
                    wavBytes = wavBytes,
                    recentHistory = historyBefore,
                    settings = curSettings,
                    facts = factList,
                    weatherContext = weatherCtx,
                    onPartialUpdate = { partial ->
                        _mood.value = partial.mood
                        _currentTeluguLine.value = partial.teluguText
                        _currentEnglishSubtitle.value = partial.englishSubtitle
                        if (partial.webSources.isNotEmpty()) {
                            _webSources.value = partial.webSources
                        }
                    }
                )

                val heardLabel = parsed.heardTranscript.ifBlank { "🎤 Voice message" }
                dao.insertMessage(ChatMessageEntity(isUser = true, teluguText = heardLabel))
                handleParsedReply(parsed, factList, curSettings)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Audio AI reply timed out", e)
                _mood.value = ChittiMood.SAD
                _currentTeluguLine.value = "అయ్యో రా, టైమ్ అవుట్ అయింది."
                _currentEnglishSubtitle.value = "Timed out. Please tap mic and try again."
                _errorBanner.value = "Chitti took too long to process your voice. Please try again."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Audio AI reply failed", e)
                _mood.value = ChittiMood.SURPRISED
                _currentTeluguLine.value = "అయ్యో రా, చిన్న ఎర్రర్ వచ్చింది."
                _currentEnglishSubtitle.value = "Tap mic or try sending a text message."
                _errorBanner.value = formatAiError(e)
            } finally {
                _isThinking.value = false
            }
        }
    }

    fun analyzeScreenImage(uri: Uri, userQuestion: String = "") {
        if (_isThinking.value) return
        voiceManager.stopSpeaking()
        _errorBanner.value = null
        _webSources.value = emptyList()
        _isThinking.value = true
        _mood.value = ChittiMood.THINKING
        _currentTeluguLine.value = "స్క్రీన్ చూస్తున్నా రా…"
        _currentEnglishSubtitle.value = "Reading your screenshot / photo…"

        viewModelScope.launch {
            ensureFirebaseInitialized(getApplication())
            val historyBefore = messages.value
            try {
                val bitmap = withContext(Dispatchers.IO) { decodeScaledBitmap(uri) }
                if (bitmap == null) {
                    _mood.value = ChittiMood.SAD
                    _currentTeluguLine.value = "ఆ ఫోటో ఓపెన్ అవ్వలేదు రా."
                    _currentEnglishSubtitle.value = "Could not load that image. Please pick another."
                    _errorBanner.value = "Couldn't read the selected screenshot/photo."
                    return@launch
                }

                dao.insertMessage(
                    ChatMessageEntity(
                        isUser = true,
                        teluguText = if (userQuestion.isNotBlank()) "📷 $userQuestion" else "📷 Shared screenshot / photo"
                    )
                )

                val curSettings = settings.value
                val factList = dao.getRecentFactTexts()
                val weatherCtx = _weather.value?.summary

                val parsed = aiService.streamReplyFromImage(
                    bitmap = bitmap,
                    userQuestion = userQuestion,
                    recentHistory = historyBefore,
                    settings = curSettings,
                    facts = factList,
                    weatherContext = weatherCtx,
                    onPartialUpdate = { partial ->
                        _mood.value = partial.mood
                        _currentTeluguLine.value = partial.teluguText
                        _currentEnglishSubtitle.value = partial.englishSubtitle
                        if (partial.webSources.isNotEmpty()) {
                            _webSources.value = partial.webSources
                        }
                    }
                )
                handleParsedReply(parsed, factList, curSettings)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Image analysis timed out", e)
                _mood.value = ChittiMood.SAD
                _currentTeluguLine.value = "అయ్యో రా, టైమ్ అవుట్ అయింది."
                _currentEnglishSubtitle.value = "Timed out reading that screen. Try again."
                _errorBanner.value = "Chitti took too long analyzing the screenshot."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Image analysis failed", e)
                _mood.value = ChittiMood.SURPRISED
                _currentTeluguLine.value = "అయ్యో రా, చిన్న ఎర్రర్ వచ్చింది."
                _currentEnglishSubtitle.value = "Try picking that screenshot again."
                _errorBanner.value = formatAiError(e)
            } finally {
                _isThinking.value = false
            }
        }
    }

    private fun decodeScaledBitmap(uri: Uri): Bitmap? {
        val resolver = getApplication<Application>().contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        } ?: return null

        var sampleSize = 1
        while (bounds.outWidth / sampleSize > MAX_IMAGE_DIM || bounds.outHeight / sampleSize > MAX_IMAGE_DIM) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        }
    }

    fun sendMessage(rawInput: String) {
        val text = rawInput.trim()
        if (text.isEmpty() || _isThinking.value) return

        voiceManager.stopSpeaking()
        _errorBanner.value = null
        _webSources.value = emptyList()
        _isThinking.value = true
        _mood.value = ChittiMood.THINKING

        viewModelScope.launch {
            ensureFirebaseInitialized(getApplication())
            val historyBefore = messages.value
            dao.insertMessage(ChatMessageEntity(isUser = true, teluguText = text))

            try {
                val curSettings = settings.value
                val factList = dao.getRecentFactTexts()
                val weatherCtx = if (WeatherService.WEATHER_TRIGGER_REGEX.containsMatchIn(text)) {
                    val snap = WeatherService.fetchWeather(curSettings.city)
                    if (snap != null) {
                        _weather.value = snap
                        snap.summary
                    } else null
                } else {
                    _weather.value?.summary
                }

                val parsed = aiService.streamReply(
                    userMessage = text,
                    recentHistory = historyBefore,
                    settings = curSettings,
                    facts = factList,
                    weatherContext = weatherCtx,
                    onPartialUpdate = { partial ->
                        _mood.value = partial.mood
                        _currentTeluguLine.value = partial.teluguText
                        _currentEnglishSubtitle.value = partial.englishSubtitle
                        if (partial.webSources.isNotEmpty()) {
                            _webSources.value = partial.webSources
                        }
                    }
                )

                handleParsedReply(parsed, factList, curSettings)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI reply timed out", e)
                _mood.value = ChittiMood.SAD
                _currentTeluguLine.value = "అయ్యో రా, టైమ్ అవుట్ అయింది."
                _currentEnglishSubtitle.value = "Timed out. Check your internet and try again."
                _errorBanner.value = "Chitti took too long to reply. Check your internet and try again."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI reply failed", e)
                _mood.value = ChittiMood.SURPRISED
                _currentTeluguLine.value = "అయ్యో రా, చిన్న ఎర్రర్ వచ్చింది."
                _currentEnglishSubtitle.value = "Tap mic or try sending your message again."
                _errorBanner.value = formatAiError(e)
            } finally {
                _isThinking.value = false
            }
        }
    }

    fun updateSettings(transform: (ChittiSettings) -> ChittiSettings) {
        val oldCity = settings.value.city
        settingsStore.update(transform)
        val newCity = settings.value.city
        if (newCity != oldCity && newCity.isNotBlank()) {
            refreshWeather(newCity)
        }
    }

    fun addFact(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            dao.insertFact(FactEntity(text = clean))
            _toastBanner.value = "Fact saved"
        }
    }

    fun deleteFact(id: Long) {
        viewModelScope.launch { dao.deleteFact(id) }
    }

    fun addManualReminder(label: String, minutesFromNow: Int) {
        val clean = label.trim()
        if (clean.isEmpty() || minutesFromNow <= 0) return
        viewModelScope.launch {
            dao.insertReminder(
                ReminderEntity(
                    teluguMessage = "ఒరేయ్, గుర్తు చేస్తున్నా! $clean",
                    englishLabel = clean,
                    dueAtMillis = System.currentTimeMillis() + minutesFromNow * 60_000L
                )
            )
            _toastBanner.value = "Reminder set for ${minutesFromNow}m"
        }
    }

    fun markReminderDone(id: Long) {
        viewModelScope.launch { dao.markReminderTriggered(id) }
    }

    fun deleteReminder(id: Long) {
        viewModelScope.launch { dao.deleteReminder(id) }
    }

    fun clearChats() {
        viewModelScope.launch {
            dao.clearMessages()
            _webSources.value = emptyList()
            _toastBanner.value = "Chat history cleared"
        }
    }

    fun resetAllMemory() {
        viewModelScope.launch {
            dao.clearMessages()
            dao.clearFacts()
            dao.clearReminders()
            _webSources.value = emptyList()
            _mood.value = ChittiMood.HAPPY
            _currentTeluguLine.value = "ఫ్రెష్ స్టార్ట్ మామా! మళ్ళీ మొదటి నుండి మొదలుపెడదాం!"
            _currentEnglishSubtitle.value = "Fresh start buddy! Let's begin anew!"
            _toastBanner.value = "All local memory reset"
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceManager.release()
    }
}
