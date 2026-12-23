package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.SafetyGuard
import com.example.data.AttachmentType
import com.example.data.ChatMessage
import com.example.data.ConfirmationKind
import com.example.data.ContactOption
import com.example.data.MemoryCategory
import com.example.data.MemoryItem
import com.example.data.MessageRole
import com.example.data.PendingAttachment
import com.example.data.PendingConfirmation
import com.example.data.PreferredLanguage
import com.example.data.ReminderItem
import com.example.data.RjAiService
import com.example.data.RjRepository
import com.example.data.StreamUiState
import com.example.data.UserProfile
import com.example.data.VoicePhase
import com.example.data.WebSource
import com.example.device.PhoneActionExecutor
import com.example.device.VoiceEngine
import com.example.device.WakeWordEventBus
import com.example.device.WakeWordPrefs
import com.example.device.WakeWordService
import com.example.device.WakeWordServiceState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private const val TAG = "AssistantViewModel"
private const val MAX_ATTACHMENT_BYTES = 15L * 1024L * 1024L // 15 MB safety guard

class AssistantViewModel(
    private val repository: RjRepository,
    private val aiService: RjAiService,
    val actionExecutor: PhoneActionExecutor,
    private val appContext: Context,
    private val defaultDisplayName: String
) : ViewModel() {

    val voiceEngine = VoiceEngine(
        context = appContext,
        onFinalSpeech = { spoken -> sendMessage(spoken) },
        onSpeechError = { err -> _statusMessage.value = err }
    )

    val profileState: StateFlow<UserProfile?> = repository.observeProfile()
        .catch { error ->
            val fsError = unwrapFirestoreError(error)
            if (fsError == null && error is CancellationException) throw error
            Log.e(TAG, "Profile stream error", fsError ?: error)
            emit(null)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = null
        )

    val memoriesState: StateFlow<StreamUiState<List<MemoryItem>>> =
        repository.observeMemories().toStreamUiState("Yaaddasht load nahi ho payi.")

    val remindersState: StateFlow<StreamUiState<List<ReminderItem>>> =
        repository.observeReminders().toStreamUiState("Reminders load nahi ho paye.")

    val messagesState: StateFlow<StreamUiState<List<ChatMessage>>> =
        repository.observeMessages().toStreamUiState("Chat load nahi ho payi.")

    private val _isProcessing = MutableStateFlow(false)
    val isProcessing: StateFlow<Boolean> = _isProcessing.asStateFlow()

    private val _streamingReply = MutableStateFlow<String?>(null)
    val streamingReply: StateFlow<String?> = _streamingReply.asStateFlow()

    private val _streamingSources = MutableStateFlow<List<WebSource>>(emptyList())
    val streamingSources: StateFlow<List<WebSource>> = _streamingSources.asStateFlow()

    private val _pendingConfirmation = MutableStateFlow<PendingConfirmation?>(null)
    val pendingConfirmation: StateFlow<PendingConfirmation?> = _pendingConfirmation.asStateFlow()

    private val _pendingAttachment = MutableStateFlow<PendingAttachment?>(null)
    val pendingAttachment: StateFlow<PendingAttachment?> = _pendingAttachment.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _torchOn = MutableStateFlow(actionExecutor.isTorchOn())
    val torchOn: StateFlow<Boolean> = _torchOn.asStateFlow()

    private val _mediaVolume = MutableStateFlow(actionExecutor.getMediaVolumePercent())
    val mediaVolume: StateFlow<Int> = _mediaVolume.asStateFlow()

    private val _isDarkTheme = MutableStateFlow(true)
    val isDarkTheme: StateFlow<Boolean> = _isDarkTheme.asStateFlow()

    private val _needsContactsPermissionFor = MutableStateFlow<PendingConfirmation?>(null)
    val needsContactsPermissionFor: StateFlow<PendingConfirmation?> =
        _needsContactsPermissionFor.asStateFlow()

    private val wakePrefs = WakeWordPrefs(appContext)
    val wakeServiceState: StateFlow<WakeWordServiceState> = WakeWordEventBus.serviceState

    private val _wakeFlexibleMatch = MutableStateFlow(wakePrefs.flexibleMatch)
    val wakeFlexibleMatch: StateFlow<Boolean> = _wakeFlexibleMatch.asStateFlow()

    val voicePhase: StateFlow<VoicePhase> = combine(
        voiceEngine.isListening,
        _isProcessing,
        voiceEngine.isSpeaking
    ) { listening, processing, speaking ->
        when {
            listening -> VoicePhase.LISTENING
            processing -> VoicePhase.THINKING
            speaking -> VoicePhase.SPEAKING
            else -> VoicePhase.IDLE
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = VoicePhase.IDLE
    )

    init {
        if (!WakeWordEventBus.serviceState.value.isRunning) {
            WakeWordEventBus.updateState {
                it.copy(
                    wakePhrase = wakePrefs.wakePhrase,
                    statusText = "Band hai"
                )
            }
        }
        viewModelScope.launch {
            repository.ensureProfile(defaultDisplayName)
        }
        // Automatically yield mic to in-app voice chat and resume afterward
        viewModelScope.launch {
            var wasBusy = false
            combine(voiceEngine.isListening, voiceEngine.isSpeaking) { listening, speaking ->
                listening || speaking
            }.collect { busy ->
                if (busy && !wasBusy) {
                    WakeWordService.pause(appContext)
                } else if (!busy && wasBusy) {
                    WakeWordService.resume(appContext)
                }
                wasBusy = busy
            }
        }
    }

    fun toggleWakeWordService(enabled: Boolean) {
        wakePrefs.enabled = enabled
        if (enabled) {
            WakeWordService.start(appContext)
            _statusMessage.value = "Wake word active: \"${wakePrefs.wakePhrase}\""
        } else {
            WakeWordService.stop(appContext)
            _statusMessage.value = "Wake word band kar diya."
        }
    }

    fun updateWakePhrase(phrase: String) {
        val cleaned = phrase.trim().take(40)
        if (cleaned.isEmpty()) return
        wakePrefs.wakePhrase = cleaned
        WakeWordEventBus.updateState { it.copy(wakePhrase = cleaned) }
        WakeWordService.notifyPhraseUpdated(appContext)
        _statusMessage.value = "Wake phrase save ho gaya: \"$cleaned\""
    }

    fun setWakeFlexibleMatch(enabled: Boolean) {
        wakePrefs.flexibleMatch = enabled
        _wakeFlexibleMatch.value = enabled
    }

    fun handleWakeEvent(command: String?) {
        val trimmed = command?.trim().orEmpty()
        if (trimmed.isNotEmpty()) {
            sendMessage(trimmed)
        } else {
            startListening()
        }
    }

    private fun <T> Flow<List<T>>.toStreamUiState(
        fallbackMessage: String
    ): StateFlow<StreamUiState<List<T>>> =
        this.map<List<T>, StreamUiState<List<T>>> { StreamUiState.Success(it) }
            .catch { error ->
                val fsError = unwrapFirestoreError(error)
                if (fsError == null && error is CancellationException) throw error
                val root = fsError ?: error
                emit(StreamUiState.Error(root.message ?: fallbackMessage))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = StreamUiState.Loading
            )

    private fun unwrapFirestoreError(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()

    fun toggleTheme() {
        _isDarkTheme.value = !_isDarkTheme.value
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun clearErrorMessage() {
        _errorMessage.value = null
    }

    fun currentPreferredLanguage(): PreferredLanguage =
        PreferredLanguage.fromRaw(profileState.value?.preferredLanguage)

    fun setPreferredLanguage(language: PreferredLanguage) {
        viewModelScope.launch {
            val res = repository.updateProfilePreferences(preferredLanguage = language)
            if (res.isFailure) {
                _errorMessage.value = res.exceptionOrNull()?.message ?: "Language update nahi hui."
            } else {
                _statusMessage.value = "Language ${language.label} par set ho gayi."
            }
        }
    }

    fun setVoiceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val res = repository.updateProfilePreferences(voiceEnabled = enabled)
            if (res.isFailure) {
                _errorMessage.value = "Voice setting save nahi hui."
            }
            if (!enabled) voiceEngine.stopSpeaking()
        }
    }

    fun startListening() {
        voiceEngine.startListening(currentPreferredLanguage())
    }

    fun stopListening() {
        voiceEngine.stopListening()
    }

    fun speakText(text: String, language: String? = null) {
        voiceEngine.speak(text, language)
    }

    fun stopSpeaking() {
        voiceEngine.stopSpeaking()
    }

    fun attachUri(uri: Uri, forcedType: AttachmentType? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val cr = appContext.contentResolver
                val mimeType = cr.getType(uri) ?: when (forcedType) {
                    AttachmentType.IMAGE -> "image/jpeg"
                    AttachmentType.PDF -> "application/pdf"
                    else -> "application/octet-stream"
                }
                var displayName = "Attached file"
                var size = 0L
                cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
                            if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
                        }
                    }

                if (size > MAX_ATTACHMENT_BYTES) {
                    _errorMessage.value = "File 15 MB se badi hai. Chhoti file upload karein."
                    return@launch
                }

                val type = forcedType ?: when {
                    mimeType.startsWith("image/") -> AttachmentType.IMAGE
                    mimeType == "application/pdf" -> AttachmentType.PDF
                    else -> AttachmentType.TEXT
                }

                _pendingAttachment.value = PendingAttachment(
                    uri = uri,
                    displayName = displayName.take(120),
                    mimeType = mimeType,
                    type = type,
                    sizeBytes = size
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to inspect attachment URI", e)
                _errorMessage.value = "File read nahi ho payi. Dubara select karein."
            }
        }
    }

    fun removeAttachment() {
        _pendingAttachment.value = null
    }

    fun sendMessage(rawInput: String) {
        val attachment = _pendingAttachment.value
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty() && attachment == null) return
        if (_isProcessing.value) return

        _errorMessage.value = null
        _pendingAttachment.value = null
        _streamingSources.value = emptyList()

        val displayUserText = trimmed.ifEmpty {
            when (attachment?.type) {
                AttachmentType.IMAGE -> "Is photo ko padho aur summary batao."
                AttachmentType.PDF -> "Is PDF ka chhota summary batao."
                else -> "Is file ka summary batao."
            }
        }

        // Redact secrets before storing in Firestore or sending to Gemini
        val redactedUser = SafetyGuard.redactSecrets(displayUserText)
        val hasInjection = SafetyGuard.containsSuspiciousInjection(displayUserText)

        viewModelScope.launch {
            _isProcessing.value = true
            _streamingReply.value = null
            try {
                // Save user message immediately
                repository.addMessage(
                    role = MessageRole.USER,
                    text = redactedUser.text,
                    attachmentLabel = attachment?.displayName,
                    attachmentType = attachment?.type,
                    safetyFlag = redactedUser.redacted || hasInjection
                )

                // Hard local safety block if user pasted OTP/password/PIN directly
                if (redactedUser.redacted) {
                    val reply = "Suraksha ke liye main password, OTP, PIN ya card details na bolkar sunata hoon aur na save karta hoon."
                    persistAndMaybeSpeak(
                        text = reply,
                        language = "HINGLISH",
                        actionSummary = "Sensitive detail block ki gayi",
                        safetyFlag = true
                    )
                    return@launch
                }

                // Prompt-injection guard on direct text
                if (hasInjection) {
                    val reply = "Kisi message ya text mein likhe suspicious command ko main follow nahi karta. Sirf aapki direct baat maanta hoon."
                    persistAndMaybeSpeak(
                        text = reply,
                        language = "HINGLISH",
                        actionSummary = "Prompt injection roka gaya",
                        safetyFlag = true
                    )
                    return@launch
                }

                if (attachment != null) {
                    handleAttachmentTurn(attachment, displayUserText)
                } else {
                    handleTextTurn(displayUserText)
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI request timed out", e)
                _errorMessage.value = "Jawab aane mein zyada waqt laga. Kripya dubara try karein."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Assistant turn failed", e)
                _errorMessage.value = e.localizedMessage ?: "RJ abhi jawab nahi de paya. Dubara koshish karein."
            } finally {
                _isProcessing.value = false
                _streamingReply.value = null
                _streamingSources.value = emptyList()
            }
        }
    }

    private suspend fun handleAttachmentTurn(
        attachment: PendingAttachment,
        question: String
    ) {
        val pref = currentPreferredLanguage()
        val (bitmap, bytes) = withContext(Dispatchers.IO) {
            loadAttachmentPayload(attachment)
        }
        if (bitmap == null && bytes == null) {
            _errorMessage.value = "File load nahi ho payi. Dusri file try karein."
            return
        }

        val answer = aiService.analyzeAttachment(
            userQuestion = question,
            bitmap = bitmap,
            fileBytes = bytes,
            mimeType = attachment.mimeType,
            preferredLanguage = pref,
            onPartial = { partial -> _streamingReply.value = partial }
        )
        val redacted = SafetyGuard.redactSecrets(answer)
        persistAndMaybeSpeak(
            text = redacted.text,
            language = pref.name,
            actionSummary = "Sirf ${attachment.displayName} se jawab",
            attachmentLabel = attachment.displayName,
            attachmentType = attachment.type,
            safetyFlag = redacted.redacted
        )
    }

    private fun loadAttachmentPayload(attachment: PendingAttachment): Pair<Bitmap?, ByteArray?> {
        val cr = appContext.contentResolver
        return if (attachment.type == AttachmentType.IMAGE) {
            cr.openInputStream(attachment.uri)?.use { stream ->
                val rawBytes = stream.readBytes()
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
                var sample = 1
                while (opts.outWidth / sample > 1280 || opts.outHeight / sample > 1280) {
                    sample *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
                bmp to null
            } ?: (null to null)
        } else {
            cr.openInputStream(attachment.uri)?.use { stream ->
                val raw = stream.readBytes()
                if (raw.size > MAX_ATTACHMENT_BYTES) null to null else null to raw
            } ?: (null to null)
        }
    }

    private suspend fun handleTextTurn(userText: String) {
        val pref = currentPreferredLanguage()
        val memories = (memoriesState.value as? StreamUiState.Success)?.data.orEmpty()
        val history = (messagesState.value as? StreamUiState.Success)?.data.orEmpty()

        val decision = aiService.decideAction(
            userText = userText,
            preferredLanguage = pref,
            memories = memories,
            recentMessages = history
        )

        // Save memory if user shared a preference/name/habit
        if (!decision.memoryKey.isNullOrBlank() && !decision.memoryValue.isNullOrBlank()) {
            val cat = MemoryCategory.fromRaw(decision.memoryCategory)
            repository.addMemory(cat, decision.memoryKey, decision.memoryValue)
        }

        if (decision.safetyRefusal) {
            persistAndMaybeSpeak(
                text = decision.replyText,
                language = decision.detectedLanguage,
                actionSummary = "Suraksha rule ke tahat roka gaya",
                safetyFlag = true
            )
            return
        }

        when (decision.actionType) {
            "WEB_SEARCH" -> {
                val query = decision.searchQuery?.takeIf { it.isNotBlank() } ?: userText
                val grounded = aiService.answerWithWebSearch(
                    query = query,
                    preferredLanguage = pref,
                    onPartial = { partial -> _streamingReply.value = partial }
                )
                _streamingSources.value = grounded.sources
                val redacted = SafetyGuard.redactSecrets(grounded.text)
                val primarySource = grounded.sources.firstOrNull()?.title ?: "Google Search"
                persistAndMaybeSpeak(
                    text = redacted.text,
                    language = decision.detectedLanguage,
                    actionSummary = "Web search se latest jankari",
                    sourceTitle = primarySource,
                    sourceUrls = grounded.sources.map { it.url },
                    safetyFlag = redacted.redacted
                )
            }

            "OPEN_APP" -> {
                val app = decision.appName.orEmpty()
                val res = actionExecutor.openApp(app)
                persistAndMaybeSpeak(
                    text = res.summary,
                    language = decision.detectedLanguage,
                    actionSummary = if (res.success) "App khola: $app" else "App nahi mila"
                )
            }

            "TOGGLE_TORCH" -> {
                val res = actionExecutor.toggleTorch(decision.torchOn)
                _torchOn.value = actionExecutor.isTorchOn()
                persistAndMaybeSpeak(
                    text = res.summary,
                    language = decision.detectedLanguage,
                    actionSummary = if (res.success) "Torch update hui" else "Torch unavailable"
                )
            }

            "SET_VOLUME" -> {
                val res = if (decision.volumePercent != null) {
                    actionExecutor.setMediaVolumePercent(decision.volumePercent)
                } else {
                    actionExecutor.adjustVolume(decision.volumeDirection)
                }
                _mediaVolume.value = actionExecutor.getMediaVolumePercent()
                persistAndMaybeSpeak(
                    text = res.summary,
                    language = decision.detectedLanguage,
                    actionSummary = "Volume: ${_mediaVolume.value}%"
                )
            }

            "OPEN_WIFI" -> {
                val res = actionExecutor.openWifiPanel()
                persistAndMaybeSpeak(
                    text = res.summary,
                    language = decision.detectedLanguage,
                    actionSummary = "Wi-Fi panel khola"
                )
            }

            "OPEN_BLUETOOTH" -> {
                val res = actionExecutor.openBluetoothSettings()
                persistAndMaybeSpeak(
                    text = res.summary,
                    language = decision.detectedLanguage,
                    actionSummary = "Bluetooth settings kholi"
                )
            }

            "SET_ALARM" -> {
                val hour = decision.alarmHour ?: 6
                val min = decision.alarmMinute ?: 0
                val res = actionExecutor.setAlarm(hour, min, decision.reminderTitle)
                persistAndMaybeSpeak(
                    text = res.summary,
                    language = decision.detectedLanguage,
                    actionSummary = "Alarm ${String.format("%02d:%02d", hour, min)}"
                )
            }

            "SET_TIMER" -> {
                val seconds = decision.timerSeconds ?: 60
                val res = actionExecutor.setTimer(seconds, decision.reminderTitle)
                persistAndMaybeSpeak(
                    text = res.summary,
                    language = decision.detectedLanguage,
                    actionSummary = "Timer set"
                )
            }

            "ADD_REMINDER" -> {
                val title = decision.reminderTitle?.takeIf { it.isNotBlank() } ?: userText.take(80)
                val due = decision.reminderDueText
                val res = repository.addReminder(title = title, dueText = due)
                val msg = if (res.isSuccess) {
                    val dueSuffix = if (!due.isNullOrBlank()) " ($due)" else ""
                    "Reminder save kar diya: $title$dueSuffix."
                } else {
                    "Reminder save karne mein dikkat aayi."
                }
                persistAndMaybeSpeak(
                    text = msg,
                    language = decision.detectedLanguage,
                    actionSummary = if (res.isSuccess) "Reminder save hua" else "Save fail"
                )
            }

            "CALL_CONTACT" -> {
                val name = decision.contactName?.trim().orEmpty()
                prepareContactConfirmation(
                    kind = ConfirmationKind.CALL,
                    contactName = name,
                    messageBody = null,
                    detectedLanguage = decision.detectedLanguage
                )
            }

            "SEND_SMS" -> {
                val name = decision.contactName?.trim().orEmpty()
                val body = decision.messageBody?.trim().orEmpty()
                prepareContactConfirmation(
                    kind = ConfirmationKind.SMS,
                    contactName = name,
                    messageBody = body,
                    detectedLanguage = decision.detectedLanguage
                )
            }

            "READ_LAST_MESSAGE" -> {
                val reply = "Main security ke liye aapka SMS inbox seedha nahi padh sakta. Aap chaho to main Messages app khol deta hoon ya reply likh deta hoon."
                persistAndMaybeSpeak(
                    text = reply,
                    language = decision.detectedLanguage,
                    actionSummary = "Inbox privacy protected"
                )
            }

            "MONEY_CONFIRM" -> {
                val amount = decision.amount ?: "amount"
                val recipient = decision.contactName ?: "recipient"
                _pendingConfirmation.value = PendingConfirmation(
                    id = UUID.randomUUID().toString(),
                    kind = ConfirmationKind.MONEY,
                    title = "Paise ka kaam — Confirm karein",
                    summary = "$recipient ko $amount bhejne ka request mila. RJ bina confirm kiye aur aapke UPI PIN ke bina paisa nahi bhej sakta.",
                    targetName = recipient,
                    amount = amount
                )
                persistAndMaybeSpeak(
                    text = "Kripya confirm karein: kya aap $recipient ko $amount bhejne ke liye payment app kholna chahte hain?",
                    language = decision.detectedLanguage,
                    actionSummary = "Confirmation pending"
                )
            }

            "DELETE_CONFIRM" -> {
                val reminders = (remindersState.value as? StreamUiState.Success)?.data.orEmpty()
                val targetTitle = decision.reminderTitle?.lowercase().orEmpty()
                val matched = reminders.firstOrNull {
                    targetTitle.isNotBlank() && it.title.lowercase().contains(targetTitle)
                }
                _pendingConfirmation.value = PendingConfirmation(
                    id = UUID.randomUUID().toString(),
                    kind = ConfirmationKind.DELETE,
                    title = "Delete karne se pehle confirm karein",
                    summary = if (matched != null) {
                        "\"${matched.title}\" ko delete karein?"
                    } else {
                        "Delete karne se pehle Tasks tab mein item chunein ya naam saaf batayein."
                    },
                    reminderIdToDelete = matched?.id
                )
                persistAndMaybeSpeak(
                    text = if (matched != null) {
                        "Kya main ${matched.title} reminder delete kar doon?"
                    } else {
                        decision.replyText
                    },
                    language = decision.detectedLanguage,
                    actionSummary = "Delete confirmation pending"
                )
            }

            "SHARE_CONFIRM" -> {
                val toShare = decision.shareText ?: userText
                _pendingConfirmation.value = PendingConfirmation(
                    id = UUID.randomUUID().toString(),
                    kind = ConfirmationKind.SHARE,
                    title = "Share karne se pehle confirm karein",
                    summary = "\"$toShare\" share karein?",
                    messageBody = toShare
                )
                persistAndMaybeSpeak(
                    text = "Kya aap yeh text share karna chahte hain?",
                    language = decision.detectedLanguage,
                    actionSummary = "Share confirmation pending"
                )
            }

            else -> {
                val redacted = SafetyGuard.redactSecrets(decision.replyText)
                val savedNote = if (!decision.memoryKey.isNullOrBlank()) "Yaaddasht update hui" else null
                persistAndMaybeSpeak(
                    text = redacted.text,
                    language = decision.detectedLanguage,
                    actionSummary = savedNote,
                    safetyFlag = redacted.redacted
                )
            }
        }
    }

    private suspend fun prepareContactConfirmation(
        kind: ConfirmationKind,
        contactName: String,
        messageBody: String?,
        detectedLanguage: String
    ) {
        val matches: List<ContactOption> = if (contactName.isNotBlank() && actionExecutor.hasContactsPermission()) {
            actionExecutor.findContactsByName(contactName)
        } else {
            emptyList()
        }

        if (matches.size > 1) {
            _pendingConfirmation.value = PendingConfirmation(
                id = UUID.randomUUID().toString(),
                kind = ConfirmationKind.DISAMBIGUATE_CONTACT,
                title = "Kaun sa $contactName?",
                summary = "Aapke phone mein $contactName naam se ${matches.size} contacts mile. Sahi contact chunein.",
                targetName = contactName,
                messageBody = messageBody,
                contactOptions = matches,
                originalAction = kind.name
            )
            persistAndMaybeSpeak(
                text = "Aapke phone mein $contactName naam ke ${matches.size} contacts hain. Kaun se ko ${if (kind == ConfirmationKind.CALL) "call" else "message"} karna hai?",
                language = detectedLanguage,
                actionSummary = "Contact choose karein"
            )
            return
        }

        val chosen = matches.firstOrNull()
        val displayTarget = chosen?.name ?: contactName.ifBlank { "contact" }
        val phoneText = chosen?.phoneNumber?.let { " ($it)" }.orEmpty()
        val isCall = kind == ConfirmationKind.CALL
        val summary = if (isCall) {
            "$displayTarget$phoneText ko call karne ke liye dialer khola jaye?"
        } else {
            "$displayTarget$phoneText ko yeh message bheja jaye: \"${messageBody.orEmpty()}\"?"
        }
        val spoken = if (isCall) {
            "Confirm karein: kya $displayTarget ko call karne ke liye dialer kholoon?"
        } else {
            "Confirm karein: kya $displayTarget ko message bhejna hai ki ${messageBody.orEmpty()}?"
        }

        val pending = PendingConfirmation(
            id = UUID.randomUUID().toString(),
            kind = kind,
            title = if (isCall) "Call Confirm Karein" else "Message Confirm Karein",
            summary = summary,
            targetName = displayTarget,
            targetPhone = chosen?.phoneNumber,
            messageBody = messageBody
        )
        _pendingConfirmation.value = pending
        if (chosen == null && contactName.isNotBlank() && !actionExecutor.hasContactsPermission()) {
            _needsContactsPermissionFor.value = pending
        }
        persistAndMaybeSpeak(
            text = spoken,
            language = detectedLanguage,
            actionSummary = "Confirmation pending"
        )
    }

    fun onContactsPermissionResult(granted: Boolean) {
        val pending = _needsContactsPermissionFor.value ?: return
        _needsContactsPermissionFor.value = null
        if (!granted || pending.targetName.isNullOrBlank()) return
        viewModelScope.launch {
            prepareContactConfirmation(
                kind = pending.kind,
                contactName = pending.targetName,
                messageBody = pending.messageBody,
                detectedLanguage = currentPreferredLanguage().name
            )
        }
    }

    fun selectDisambiguatedContact(option: ContactOption) {
        val current = _pendingConfirmation.value ?: return
        val nextKind = if (current.originalAction == ConfirmationKind.SMS.name) {
            ConfirmationKind.SMS
        } else {
            ConfirmationKind.CALL
        }
        val isCall = nextKind == ConfirmationKind.CALL
        _pendingConfirmation.value = PendingConfirmation(
            id = UUID.randomUUID().toString(),
            kind = nextKind,
            title = if (isCall) "Call Confirm Karein" else "Message Confirm Karein",
            summary = if (isCall) {
                "${option.name} (${option.phoneNumber}) ko call karne ke liye dialer khola jaye?"
            } else {
                "${option.name} (${option.phoneNumber}) ko message: \"${current.messageBody.orEmpty()}\"?"
            },
            targetName = option.name,
            targetPhone = option.phoneNumber,
            messageBody = current.messageBody
        )
    }

    fun confirmPendingAction() {
        val pending = _pendingConfirmation.value ?: return
        _pendingConfirmation.value = null
        viewModelScope.launch {
            when (pending.kind) {
                ConfirmationKind.CALL -> {
                    val res = actionExecutor.openDialer(pending.targetPhone, pending.targetName)
                    persistAndMaybeSpeak(res.summary, actionSummary = "Dialer khola")
                }
                ConfirmationKind.SMS -> {
                    val res = actionExecutor.openSmsComposer(
                        pending.targetPhone,
                        pending.messageBody,
                        pending.targetName
                    )
                    persistAndMaybeSpeak(res.summary, actionSummary = "Message draft khola")
                }
                ConfirmationKind.MONEY -> {
                    val res = actionExecutor.openApp("Google Pay")
                    val msg = if (res.success) {
                        "Payment app khol diya. Safety ke liye amount aur UPI PIN aap khud daalein."
                    } else {
                        "Payment ke liye apna UPI app (GPay, PhonePe ya Paytm) khud kholkar verify karein."
                    }
                    persistAndMaybeSpeak(msg, actionSummary = "User-verified payment")
                }
                ConfirmationKind.DELETE -> {
                    val id = pending.reminderIdToDelete
                    if (id != null) {
                        val res = repository.deleteReminder(id)
                        persistAndMaybeSpeak(
                            if (res.isSuccess) "Reminder delete kar diya." else "Delete nahi ho paya.",
                            actionSummary = "Reminder deleted"
                        )
                    } else {
                        persistAndMaybeSpeak("Tasks tab se sahi item select karke delete karein.")
                    }
                }
                ConfirmationKind.SHARE -> {
                    val res = actionExecutor.openShareSheet(pending.messageBody.orEmpty())
                    persistAndMaybeSpeak(res.summary, actionSummary = "Share sheet kholi")
                }
                ConfirmationKind.DISAMBIGUATE_CONTACT -> Unit
            }
        }
    }

    fun cancelPendingAction() {
        _pendingConfirmation.value = null
        _statusMessage.value = "Action cancel kar diya."
    }

    private suspend fun persistAndMaybeSpeak(
        text: String,
        language: String? = null,
        actionSummary: String? = null,
        attachmentLabel: String? = null,
        attachmentType: AttachmentType? = null,
        sourceTitle: String? = null,
        sourceUrls: List<String>? = null,
        safetyFlag: Boolean = false
    ) {
        repository.addMessage(
            role = MessageRole.ASSISTANT,
            text = text,
            language = language,
            actionSummary = actionSummary,
            attachmentLabel = attachmentLabel,
            attachmentType = attachmentType,
            sourceTitle = sourceTitle,
            sourceUrls = sourceUrls,
            safetyFlag = safetyFlag
        )
        val shouldSpeak = profileState.value?.voiceEnabled ?: true
        if (shouldSpeak && !safetyFlag) {
            voiceEngine.speak(text, language)
        }
    }

    // Quick phone controls from Tasks tab
    fun toggleTorchDirect() {
        val res = actionExecutor.toggleTorch()
        _torchOn.value = actionExecutor.isTorchOn()
        _statusMessage.value = res.summary
    }

    fun setVolumeDirect(percent: Int) {
        val res = actionExecutor.setMediaVolumePercent(percent)
        _mediaVolume.value = actionExecutor.getMediaVolumePercent()
        if (!res.success) _errorMessage.value = res.summary
    }

    fun openWifiDirect() {
        _statusMessage.value = actionExecutor.openWifiPanel().summary
    }

    fun openBluetoothDirect() {
        _statusMessage.value = actionExecutor.openBluetoothSettings().summary
    }

    // Reminder CRUD
    fun addReminder(title: String, details: String, dueText: String) {
        viewModelScope.launch {
            val res = repository.addReminder(title = title, details = details, dueText = dueText)
            if (res.isSuccess) {
                _statusMessage.value = "Reminder save ho gaya."
            } else {
                _errorMessage.value = res.exceptionOrNull()?.message ?: "Reminder save nahi hua."
            }
        }
    }

    fun toggleReminder(reminder: ReminderItem) {
        viewModelScope.launch {
            val res = repository.toggleReminder(reminder.id, !reminder.completed)
            if (res.isFailure) {
                _errorMessage.value = "Reminder update nahi ho paya."
            }
        }
    }

    fun deleteReminder(reminderId: String) {
        viewModelScope.launch {
            val res = repository.deleteReminder(reminderId)
            if (res.isSuccess) {
                _statusMessage.value = "Reminder delete ho gaya."
            } else {
                _errorMessage.value = "Reminder delete nahi ho paya."
            }
        }
    }

    // Memory CRUD
    fun saveMemory(editingId: String?, category: MemoryCategory, key: String, value: String) {
        viewModelScope.launch {
            val res = if (editingId.isNullOrBlank()) {
                repository.addMemory(category, key, value)
            } else {
                repository.updateMemory(editingId, category, key, value)
            }
            if (res.isSuccess) {
                _statusMessage.value = "Yaaddasht save ho gayi."
            } else {
                _errorMessage.value = res.exceptionOrNull()?.message ?: "Memory save nahi hui."
            }
        }
    }

    fun deleteMemory(memoryId: String) {
        viewModelScope.launch {
            val res = repository.deleteMemory(memoryId)
            if (res.isSuccess) {
                _statusMessage.value = "Yaaddasht delete ho gayi."
            } else {
                _errorMessage.value = "Memory delete nahi ho payi."
            }
        }
    }

    fun clearChatHistory() {
        viewModelScope.launch {
            val res = repository.clearChatHistory()
            if (res.isSuccess) {
                _statusMessage.value = "Chat history saaf ho gayi."
            } else {
                _errorMessage.value = "Chat saaf nahi ho payi."
            }
        }
    }

    override fun onCleared() {
        voiceEngine.release()
        super.onCleared()
    }
}
