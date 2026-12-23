package com.example.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class RjRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
) {
    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("Google se Sign in karna zaroori hai.")
        }
        return uid
    }

    private fun userDoc(uid: String) = db.collection("users").document(uid)

    fun observeProfile(): Flow<UserProfile?> = flow {
        val uid = requireUserId()
        val path = "users/$uid"
        emitAll(
            userDoc(uid)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            UserProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else null
                }
                .catch { error -> logFlowError(error, uid, OperationType.GET, path) }
        )
    }

    fun observeMemories(): Flow<List<MemoryItem>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/memories"
        emitAll(
            userDoc(uid).collection("memories")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        MemoryItem::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error -> logFlowError(error, uid, OperationType.LIST, path) }
        )
    }

    fun observeReminders(): Flow<List<ReminderItem>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/reminders"
        emitAll(
            userDoc(uid).collection("reminders")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        ReminderItem::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error -> logFlowError(error, uid, OperationType.LIST, path) }
        )
    }

    fun observeMessages(): Flow<List<ChatMessage>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/messages"
        emitAll(
            userDoc(uid).collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        ChatMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error -> logFlowError(error, uid, OperationType.LIST, path) }
        )
    }

    private fun logFlowError(
        error: Throwable,
        uid: String,
        op: OperationType,
        path: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, op, path)
        }
        throw error
    }

    suspend fun ensureProfile(defaultDisplayName: String): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val docRef = userDoc(uid)
            path = docRef.path
            val snap = docRef.get().await()
            if (!snap.exists()) {
                val cleanName = defaultDisplayName.trim().take(100)
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to cleanName,
                    "preferredLanguage" to PreferredLanguage.AUTO.name,
                    "voiceEnabled" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateProfilePreferences(
        preferredLanguage: PreferredLanguage? = null,
        voiceEnabled: Boolean? = null,
        displayName: String? = null
    ): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val docRef = userDoc(uid)
            path = docRef.path
            val updates = mutableMapOf<String, Any>(
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (preferredLanguage != null) updates["preferredLanguage"] = preferredLanguage.name
            if (voiceEnabled != null) updates["voiceEnabled"] = voiceEnabled
            if (displayName != null) updates["displayName"] = displayName.trim().take(100)
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun addMemory(
        category: MemoryCategory,
        key: String,
        value: String
    ): Result<Unit> {
        val cleanKey = key.trim().take(80)
        val cleanValue = value.trim().take(400)
        if (cleanKey.isBlank() || cleanValue.isBlank()) {
            return Result.failure(IllegalArgumentException("Key aur value dono zaroori hain."))
        }
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/memories"
        return try {
            val uid = requireUserId()
            val docRef = userDoc(uid).collection("memories").document()
            path = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "category" to category.name,
                "key" to cleanKey,
                "value" to cleanValue,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateMemory(
        memoryId: String,
        category: MemoryCategory,
        key: String,
        value: String
    ): Result<Unit> {
        val cleanKey = key.trim().take(80)
        val cleanValue = value.trim().take(400)
        if (memoryId.isBlank() || cleanKey.isBlank() || cleanValue.isBlank()) {
            return Result.failure(IllegalArgumentException("Sahi memory details daalein."))
        }
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/memories/$memoryId"
        return try {
            val uid = requireUserId()
            val docRef = userDoc(uid).collection("memories").document(memoryId)
            path = docRef.path
            docRef.update(
                mapOf(
                    "category" to category.name,
                    "key" to cleanKey,
                    "value" to cleanValue,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteMemory(memoryId: String): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/memories/$memoryId"
        return try {
            val uid = requireUserId()
            require(memoryId.isNotBlank())
            val docRef = userDoc(uid).collection("memories").document(memoryId)
            path = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun addReminder(
        title: String,
        details: String? = null,
        dueText: String? = null,
        dueEpochMs: Long? = null
    ): Result<Unit> {
        val cleanTitle = title.trim().take(200)
        if (cleanTitle.isBlank()) {
            return Result.failure(IllegalArgumentException("Reminder ka naam daalein."))
        }
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/reminders"
        return try {
            val uid = requireUserId()
            val docRef = userDoc(uid).collection("reminders").document()
            path = docRef.path
            val payload = mapOf<String, Any?>(
                "userId" to uid,
                "title" to cleanTitle,
                "details" to details?.trim()?.take(500)?.takeIf { it.isNotEmpty() },
                "dueText" to dueText?.trim()?.take(100)?.takeIf { it.isNotEmpty() },
                "dueEpochMs" to dueEpochMs?.takeIf { it >= 0L },
                "completed" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleReminder(reminderId: String, completed: Boolean): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/reminders/$reminderId"
        return try {
            val uid = requireUserId()
            require(reminderId.isNotBlank())
            val docRef = userDoc(uid).collection("reminders").document(reminderId)
            path = docRef.path
            docRef.update(
                mapOf(
                    "completed" to completed,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteReminder(reminderId: String): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/reminders/$reminderId"
        return try {
            val uid = requireUserId()
            require(reminderId.isNotBlank())
            val docRef = userDoc(uid).collection("reminders").document(reminderId)
            path = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun addMessage(
        role: MessageRole,
        text: String,
        language: String? = null,
        actionSummary: String? = null,
        attachmentLabel: String? = null,
        attachmentType: AttachmentType? = null,
        sourceTitle: String? = null,
        sourceUrls: List<String>? = null,
        safetyFlag: Boolean = false
    ): Result<Unit> {
        val cleanText = text.trim().take(8000)
        if (cleanText.isBlank()) return Result.success(Unit)
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/messages"
        return try {
            val uid = requireUserId()
            val docRef = userDoc(uid).collection("messages").document()
            path = docRef.path
            val payload = mapOf<String, Any?>(
                "userId" to uid,
                "role" to role.name,
                "text" to cleanText,
                "language" to language?.trim()?.take(20)?.takeIf { it.isNotEmpty() },
                "actionSummary" to actionSummary?.trim()?.take(300)?.takeIf { it.isNotEmpty() },
                "attachmentLabel" to attachmentLabel?.trim()?.take(160)?.takeIf { it.isNotEmpty() },
                "attachmentType" to attachmentType?.name,
                "sourceTitle" to sourceTitle?.trim()?.take(200)?.takeIf { it.isNotEmpty() },
                "sourceUrls" to sourceUrls?.filter { it.isNotBlank() }?.take(8)?.takeIf { it.isNotEmpty() },
                "safetyFlag" to safetyFlag,
                "createdAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun clearChatHistory(): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/messages"
        return try {
            val uid = requireUserId()
            val col = userDoc(uid).collection("messages")
            path = col.path
            val snapshot = col.get().await()
            val batch = db.batch()
            snapshot.documents.forEach { doc -> batch.delete(doc.reference) }
            if (snapshot.documents.isNotEmpty()) {
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}
