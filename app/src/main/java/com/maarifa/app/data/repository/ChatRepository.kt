package com.maarifa.app.data.repository

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.functions.FirebaseFunctions
import com.maarifa.app.data.model.ChatMessage
import com.maarifa.app.data.model.Conversation
import com.maarifa.app.data.model.TeacherDirectoryEntry
import com.maarifa.app.util.Resource
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

class ChatRepository(
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance(),
    private val functions: FirebaseFunctions = FirebaseFunctions.getInstance()
) {
    fun observeConversations(userId: String): Flow<Resource<List<Conversation>>> = callbackFlow {
        val registration = firestore.collection("conversations")
            .whereArrayContains("participants", userId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(Resource.Error(error.message ?: "Failed to load conversations"))
                    return@addSnapshotListener
                }
                val conversations = snapshot?.documents.orEmpty()
                    .mapNotNull { document ->
                        document.toObject(Conversation::class.java)?.copy(conversationId = document.id)
                    }
                    .sortedByDescending { it.lastMessageAt?.time ?: 0L }
                trySend(Resource.Success(conversations))
            }
        awaitClose { registration.remove() }
    }

    fun observeMessages(conversationId: String): Flow<Resource<List<ChatMessage>>> = callbackFlow {
        val registration = firestore.collection("conversations")
            .document(conversationId)
            .collection("messages")
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(Resource.Error(error.message ?: "Failed to load messages"))
                    return@addSnapshotListener
                }
                val messages = snapshot?.documents.orEmpty().mapNotNull { document ->
                    document.toObject(ChatMessage::class.java)?.copy(messageId = document.id)
                }
                trySend(Resource.Success(messages))
            }
        awaitClose { registration.remove() }
    }

    fun observeOwnProfile(userId: String) = callbackFlow {
        val registration = firestore.collection("users").document(userId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(Resource.Error(error.message ?: "Failed to load account status"))
                    return@addSnapshotListener
                }
                trySend(Resource.Success(snapshot?.data))
            }
        awaitClose { registration.remove() }
    }

    suspend fun listVerifiedTeachers(): Resource<List<TeacherDirectoryEntry>> = try {
        val result = functions.getHttpsCallable("listVerifiedTeachers").call().await()
        val data = result.data as? Map<*, *>
        if (data == null) {
            Resource.Error("Invalid teacher directory response")
        } else {
            val teachers = (data["teachers"] as? List<*>).orEmpty().mapNotNull { item ->
                val fields = item as? Map<*, *> ?: return@mapNotNull null
                TeacherDirectoryEntry(
                    teacherId = fields["teacherId"] as? String ?: return@mapNotNull null,
                    fullName = fields["fullName"] as? String ?: "Teacher",
                    region = fields["region"] as? String ?: "",
                    subjectsTaught = (fields["subjectsTaught"] as? List<*>)?.filterIsInstance<String>().orEmpty(),
                    bio = fields["bio"] as? String ?: "",
                    isVerifiedTeacher = fields["isVerifiedTeacher"] as? Boolean == true
                )
            }
            Resource.Success(teachers)
        }
    } catch (e: Exception) {
        Resource.Error(e.message ?: "Failed to load verified teachers", e)
    }

    suspend fun startConversation(teacherId: String): Resource<String> = callableIdResult(
        "startTeacherConversation",
        mapOf("teacherId" to teacherId),
        "conversationId"
    )

    suspend fun sendMessage(conversationId: String, text: String): Resource<Unit> = try {
        functions.getHttpsCallable("sendChatMessage")
            .call(mapOf("conversationId" to conversationId, "text" to text))
            .await()
        Resource.Success(Unit)
    } catch (e: Exception) {
        Resource.Error(e.message ?: "Failed to send message", e)
    }

    suspend fun markRead(conversationId: String): Resource<Unit> = try {
        functions.getHttpsCallable("markConversationRead")
            .call(mapOf("conversationId" to conversationId))
            .await()
        Resource.Success(Unit)
    } catch (e: Exception) {
        Resource.Error(e.message ?: "Failed to update unread messages", e)
    }

    private suspend fun callableIdResult(
        functionName: String,
        payload: Map<String, String>,
        idKey: String
    ): Resource<String> = try {
        val result = functions.getHttpsCallable(functionName).call(payload).await()
        val data = result.data as? Map<*, *>
        if (data == null) {
            Resource.Error("Invalid response from $functionName")
        } else {
            val id = data[idKey] as? String
            if (id == null) {
                Resource.Error("Response from $functionName is missing $idKey")
            } else {
                Resource.Success(id)
            }
        }
    } catch (e: Exception) {
        Resource.Error(e.message ?: "Request failed: $functionName", e)
    }
}
