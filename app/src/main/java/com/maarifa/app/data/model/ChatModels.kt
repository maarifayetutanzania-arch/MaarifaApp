package com.maarifa.app.data.model

import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.ServerTimestamp
import java.util.Date

data class TeacherDirectoryEntry(
    var teacherId: String = "",
    var fullName: String = "",
    var region: String = "",
    var subjectsTaught: List<String> = emptyList(),
    var bio: String = "",
    var isVerifiedTeacher: Boolean = false
)

data class Conversation(
    @DocumentId var conversationId: String = "",
    var participants: List<String> = emptyList(),
    var studentId: String = "",
    var teacherId: String = "",
    var studentName: String = "",
    var teacherName: String = "",
    var studentPremiumAtStart: Boolean = false,
    var studentPremiumExpiresAt: Date? = null,
    var teacherVerifiedAtStart: Boolean = false,
    var teacherVerificationStatus: String = "",
    var lastMessage: String = "",
    var lastMessageAt: Date? = null,
    var unreadCount: Map<String, Long> = emptyMap(),
    @ServerTimestamp var createdAt: Date? = null,
    @ServerTimestamp var updatedAt: Date? = null
)

data class ChatMessage(
    @DocumentId var messageId: String = "",
    var senderId: String = "",
    var senderRole: String = "",
    var text: String = "",
    @ServerTimestamp var createdAt: Date? = null
)
