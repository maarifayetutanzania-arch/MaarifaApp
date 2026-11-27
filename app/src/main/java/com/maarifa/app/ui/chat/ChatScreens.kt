package com.maarifa.app.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.maarifa.app.data.model.ChatMessage
import com.maarifa.app.data.model.Conversation
import com.maarifa.app.data.model.TeacherDirectoryEntry
import com.maarifa.app.di.maarifaContainer

@Composable
private fun rememberChatViewModel(): ChatViewModel {
    val container = maarifaContainer()
    return viewModel(
        factory = ChatViewModelFactory(container.chatRepository, container.authRepository)
    )
}

@Composable
fun TeacherDirectoryScreen(
    onOpenConversation: (String) -> Unit,
    onNeedsPremium: () -> Unit
) {
    val vm = rememberChatViewModel()
    val state by vm.state.collectAsState()
    LaunchedEffect(Unit) { vm.loadTeachers() }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Verified teachers", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            "Premium students can start a private conversation with an approved teacher.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
        )
        if (state.isLoadingTeachers) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
        } else if (state.teachers.isEmpty() && state.errorMessage == null) {
            Text("No verified teachers are available yet.", modifier = Modifier.padding(top = 16.dp))
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(state.teachers, key = { it.teacherId }) { teacher ->
                    TeacherCard(
                        teacher = teacher,
                        onChat = { vm.startConversation(teacher.teacherId, onOpenConversation) }
                    )
                }
            }
        }
        state.errorMessage?.let { ChatError(it) }
    }

    if (state.premiumRequired) {
        PremiumRequiredDialog(
            onDismiss = vm::dismissPremiumPrompt,
            onUpgrade = {
                vm.dismissPremiumPrompt()
                onNeedsPremium()
            }
        )
    }
}

@Composable
private fun TeacherCard(teacher: TeacherDirectoryEntry, onChat: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    teacher.fullName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                if (teacher.isVerifiedTeacher) {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = "Verified teacher",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 6.dp).size(18.dp)
                    )
                    Text(
                        "Verified",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 3.dp)
                    )
                }
            }
            if (teacher.region.isNotBlank()) {
                Text(teacher.region, style = MaterialTheme.typography.bodySmall)
            }
            if (teacher.subjectsTaught.isNotEmpty()) {
                Text(
                    teacher.subjectsTaught.joinToString(" • "),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            if (teacher.bio.isNotBlank()) {
                Text(teacher.bio, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
            }
            Button(onClick = onChat, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Text("Chat with Teacher")
            }
        }
    }
}

@Composable
fun ConversationListScreen(onOpenConversation: (String) -> Unit) {
    val vm = rememberChatViewModel()
    val state by vm.state.collectAsState()

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Chats", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        when {
            state.isLoading -> CircularProgressIndicator(modifier = Modifier.padding(top = 16.dp))
            state.userRole == "TEACHER" &&
                state.errorMessage?.contains("PERMISSION_DENIED", ignoreCase = true) == true ->
                Text("Teacher chat is available after your verification is approved.")
            state.conversations.isEmpty() ->
                Text("Your conversations will appear here.", modifier = Modifier.padding(top = 16.dp))
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.conversations, key = { it.conversationId }) { conversation ->
                    ConversationRow(
                        conversation = conversation,
                        currentUserId = vmUserId(),
                        onClick = { onOpenConversation(conversation.conversationId) }
                    )
                }
            }
        }
        state.errorMessage?.takeIf { !it.contains("PERMISSION_DENIED", ignoreCase = true) }?.let {
            ChatError(it)
        }
    }
}

@Composable
private fun vmUserId(): String = maarifaContainer().authRepository.currentUserId.orEmpty()

@Composable
private fun ConversationRow(
    conversation: Conversation,
    currentUserId: String,
    onClick: () -> Unit
) {
    val title = if (currentUserId == conversation.studentId) conversation.teacherName else conversation.studentName
    val unread = conversation.unreadCount[currentUserId] ?: 0L
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text(title.ifBlank { "Conversation" }, fontWeight = FontWeight.SemiBold)
                if (unread > 0) Text(unread.toString(), color = MaterialTheme.colorScheme.primary)
            }
            Text(
                conversation.lastMessage.ifBlank { "Start the conversation" },
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    conversationId: String,
    onBack: () -> Unit,
    onNeedsPremium: () -> Unit
) {
    val vm = rememberChatViewModel()
    val state by vm.state.collectAsState()
    var draft by remember(conversationId) { mutableStateOf("") }
    val currentUserId = vmUserId()
    val conversation = state.conversations.firstOrNull { it.conversationId == conversationId }
    val contactName = if (conversation != null && currentUserId == conversation.studentId) {
        conversation.teacherName
    } else {
        conversation?.studentName.orEmpty()
    }
    val title = contactName.ifBlank { "Conversation" }
    val messageListState = rememberLazyListState()
    LaunchedEffect(conversationId) { vm.openConversation(conversationId) }
    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) messageListState.animateScrollToItem(state.messages.lastIndex)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).imePadding()
        ) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
                state = messageListState,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(state.messages, key = { it.messageId }) { message ->
                    MessageBubble(message, isMine = message.senderId == currentUserId)
                }
            }
            state.errorMessage?.let { ChatError(it) }
            Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Write a message") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    maxLines = 4
                )
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = {
                        vm.sendMessage(conversationId, draft) { draft = "" }
                    },
                    enabled = !state.isSending && draft.isNotBlank()
                ) {
                    if (state.isSending) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp))
                    } else {
                        Icon(Icons.Default.Send, contentDescription = "Send message")
                    }
                }
            }
        }
    }

    if (state.premiumRequired) {
        PremiumRequiredDialog(
            onDismiss = vm::dismissPremiumPrompt,
            onUpgrade = {
                vm.dismissPremiumPrompt()
                onNeedsPremium()
            }
        )
    }
}

@Composable
private fun MessageBubble(message: ChatMessage, isMine: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start
    ) {
        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (isMine) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Text(message.text, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
        }
    }
}

@Composable
private fun PremiumRequiredDialog(onDismiss: () -> Unit, onUpgrade: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Premium required") },
        text = { Text("An active Premium plan is required to start a conversation or send a message.") },
        confirmButton = { Button(onClick = onUpgrade) { Text("View Premium plans") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } }
    )
}

@Composable
private fun ChatError(message: String) {
    Text(
        text = message,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(12.dp)
    )
}
