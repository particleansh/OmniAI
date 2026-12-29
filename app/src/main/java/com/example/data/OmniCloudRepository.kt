package com.example.data

import android.content.Context
import com.example.R
import com.example.core.OperationType
import com.example.core.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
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

class OmniCloudRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Please sign in with Google to access cloud sync.")
    }

    fun observeConversations(uid: String): Flow<List<ConversationRecord>> = flow {
        require(uid.isNotBlank()) { "User ID must not be blank." }
        val path = "users/$uid/conversations"
        emitAll(
            db.collection("users").document(uid).collection("conversations")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ConversationRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observePrompts(uid: String): Flow<List<SavedPromptRecord>> = flow {
        require(uid.isNotBlank()) { "User ID must not be blank." }
        val path = "users/$uid/prompts"
        emitAll(
            db.collection("users").document(uid).collection("prompts")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SavedPromptRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun loadMessages(conversationId: String): Result<List<ChatMessageRecord>> {
        var path = "users/${auth.currentUser?.uid ?: "unauth"}/conversations/$conversationId/messages"
        return try {
            val uid = requireUserId()
            require(conversationId.isNotBlank()) { "Conversation ID cannot be blank." }
            val colRef = db.collection("users").document(uid)
                .collection("conversations").document(conversationId)
                .collection("messages")
            path = colRef.path
            val snapshot = colRef.orderBy("createdAt", Query.Direction.ASCENDING).get().await()
            val messages = snapshot.toObjects(
                ChatMessageRecord::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
            )
            Result.success(messages)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun createConversation(
        title: String,
        modelName: String,
        personaName: String,
        firstPreview: String,
    ): Result<String> {
        var path = "users/${auth.currentUser?.uid ?: "unauth"}/conversations"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("conversations").document()
            path = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "title" to title.trim().ifEmpty { "New Chat" }.take(120),
                "modelName" to modelName.take(80),
                "personaName" to personaName.take(60),
                "lastPreview" to firstPreview.trim().take(280),
                "messageCount" to 0L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateConversationMeta(
        conversationId: String,
        modelName: String,
        personaName: String,
        lastPreview: String,
        messageCount: Long,
    ): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauth"}/conversations/$conversationId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("conversations").document(conversationId)
            path = docRef.path
            docRef.update(
                mapOf(
                    "modelName" to modelName.take(80),
                    "personaName" to personaName.take(60),
                    "lastPreview" to lastPreview.trim().take(280),
                    "messageCount" to messageCount.coerceIn(0L, 10000L),
                    "updatedAt" to FieldValue.serverTimestamp(),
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

    suspend fun appendMessage(
        conversationId: String,
        role: String,
        text: String,
        modelUsed: String?,
        hasAttachment: Boolean,
    ): Result<String> {
        var path = "users/${auth.currentUser?.uid ?: "unauth"}/conversations/$conversationId/messages"
        return try {
            val uid = requireUserId()
            val safeRole = if (role == "model") "model" else "user"
            val safeText = text.trim().take(20000).ifEmpty { return Result.failure(IllegalArgumentException("Message text is empty.")) }
            val docRef = db.collection("users").document(uid)
                .collection("conversations").document(conversationId)
                .collection("messages").document()
            path = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "role" to safeRole,
                "text" to safeText,
                "modelUsed" to modelUsed?.take(80),
                "hasAttachment" to hasAttachment,
                "createdAt" to FieldValue.serverTimestamp(),
            ).filterValues { it != null }
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteConversation(conversationId: String): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauth"}/conversations/$conversationId"
        return try {
            val uid = requireUserId()
            val convRef = db.collection("users").document(uid)
                .collection("conversations").document(conversationId)
            path = convRef.path
            val msgSnapshot = convRef.collection("messages").get().await()
            for (doc in msgSnapshot.documents) {
                doc.reference.delete().await()
            }
            convRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun savePrompt(
        title: String,
        promptText: String,
        category: String,
        systemInstruction: String? = null,
    ): Result<String> {
        var path = "users/${auth.currentUser?.uid ?: "unauth"}/prompts"
        return try {
            val uid = requireUserId()
            val cleanTitle = title.trim().take(100)
            val cleanPrompt = promptText.trim().take(4000)
            require(cleanTitle.isNotEmpty()) { "Prompt title is required." }
            require(cleanPrompt.isNotEmpty()) { "Prompt text is required." }
            val safeCategory = if (category in PROMPT_CATEGORIES) category else "General"
            val docRef = db.collection("users").document(uid).collection("prompts").document()
            path = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "title" to cleanTitle,
                "promptText" to cleanPrompt,
                "category" to safeCategory,
                "systemInstruction" to systemInstruction?.trim()?.take(1000)?.ifEmpty { null },
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            ).filterValues { it != null }
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deletePrompt(promptId: String): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauth"}/prompts/$promptId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("prompts").document(promptId)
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
}
