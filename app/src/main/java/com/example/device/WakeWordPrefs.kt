package com.example.device

import android.content.Context
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

data class WakeWordServiceState(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val wakePhrase: String = WakeWordMatcher.DEFAULT_WAKE_PHRASE,
    val statusText: String = "Band hai",
    val lastHeard: String = ""
)

sealed interface WakeWordEvent {
    data class WakeTriggered(val command: String?) : WakeWordEvent
}

object WakeWordEventBus {
    private val _serviceState = MutableStateFlow(WakeWordServiceState())
    val serviceState: StateFlow<WakeWordServiceState> = _serviceState.asStateFlow()

    private val _events = MutableSharedFlow<WakeWordEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<WakeWordEvent> = _events.asSharedFlow()

    fun updateState(transform: (WakeWordServiceState) -> WakeWordServiceState) {
        _serviceState.value = transform(_serviceState.value)
    }

    fun emitWake(command: String?) {
        _events.tryEmit(WakeWordEvent.WakeTriggered(command))
    }
}

class WakeWordPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_ENABLED, value).apply()
        }

    var wakePhrase: String
        get() = prefs.getString(KEY_PHRASE, WakeWordMatcher.DEFAULT_WAKE_PHRASE)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: WakeWordMatcher.DEFAULT_WAKE_PHRASE
        set(value) {
            val cleaned = value.trim().take(40).ifEmpty { WakeWordMatcher.DEFAULT_WAKE_PHRASE }
            prefs.edit().putString(KEY_PHRASE, cleaned).apply()
        }

    var flexibleMatch: Boolean
        get() = prefs.getBoolean(KEY_FLEXIBLE, true)
        set(value) {
            prefs.edit().putBoolean(KEY_FLEXIBLE, value).apply()
        }

    companion object {
        private const val PREFS_NAME = "rj_wake_word_prefs"
        private const val KEY_ENABLED = "wake_enabled"
        private const val KEY_PHRASE = "wake_phrase"
        private const val KEY_FLEXIBLE = "wake_flexible"
    }
}
