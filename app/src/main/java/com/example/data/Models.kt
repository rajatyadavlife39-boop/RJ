package com.example.data

import android.net.Uri
import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class PreferredLanguage(val label: String, val speechLocale: String) {
    AUTO("Auto", "hi-IN"),
    HINDI("हिंदी", "hi-IN"),
    HINGLISH("Hinglish", "en-IN"),
    ENGLISH("English", "en-IN");

    companion object {
        fun fromRaw(raw: String?): PreferredLanguage =
            entries.firstOrNull { it.name == raw } ?: AUTO
    }
}

enum class MemoryCategory(val label: String) {
    NAME("Naam"),
    LANGUAGE("Bhasha"),
    HABIT("Aadat"),
    PREFERENCE("Pasand"),
    CONTACT_ALIAS("Contact"),
    OTHER("Dusra");

    companion object {
        fun fromRaw(raw: String?): MemoryCategory =
            entries.firstOrNull { it.name == raw } ?: OTHER
    }
}

enum class MessageRole {
    USER,
    ASSISTANT;

    companion object {
        fun fromRaw(raw: String?): MessageRole =
            entries.firstOrNull { it.name == raw } ?: ASSISTANT
    }
}

enum class AttachmentType {
    IMAGE,
    PDF,
    TEXT,
    NONE;

    companion object {
        fun fromRaw(raw: String?): AttachmentType =
            entries.firstOrNull { it.name == raw } ?: NONE
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val preferredLanguage: String = PreferredLanguage.AUTO.name,
    val voiceEnabled: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MemoryItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val category: String = MemoryCategory.PREFERENCE.name,
    val key: String = "",
    val value: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ReminderItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val details: String? = null,
    val dueText: String? = null,
    val dueEpochMs: Long? = null,
    val completed: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = MessageRole.USER.name,
    val text: String = "",
    val language: String? = null,
    val actionSummary: String? = null,
    val attachmentLabel: String? = null,
    val attachmentType: String? = null,
    val sourceTitle: String? = null,
    val sourceUrls: List<String>? = null,
    val safetyFlag: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null
)

data class PendingAttachment(
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val type: AttachmentType,
    val sizeBytes: Long
)

data class ContactOption(
    val name: String,
    val phoneNumber: String
)

enum class ConfirmationKind {
    CALL,
    SMS,
    MONEY,
    DELETE,
    SHARE,
    DISAMBIGUATE_CONTACT
}

data class PendingConfirmation(
    val id: String,
    val kind: ConfirmationKind,
    val title: String,
    val summary: String,
    val targetName: String? = null,
    val targetPhone: String? = null,
    val messageBody: String? = null,
    val amount: String? = null,
    val reminderIdToDelete: String? = null,
    val contactOptions: List<ContactOption> = emptyList(),
    val originalAction: String = ""
)

enum class VoicePhase {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING
}

data class WebSource(
    val title: String,
    val url: String
)

sealed interface StreamUiState<out T> {
    data object Loading : StreamUiState<Nothing>
    data class Success<T>(val data: T) : StreamUiState<T>
    data class Error(val message: String) : StreamUiState<Nothing>
}
