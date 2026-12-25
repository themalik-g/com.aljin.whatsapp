package com.aljin.whatsapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aljin.whatsapp.data.bridge.BridgeConnectionState
import com.aljin.whatsapp.data.db.ChatEntity
import com.aljin.whatsapp.ui.theme.WaColors
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatsScreen(
    chats: List<ChatEntity>,
    bridgeState: BridgeConnectionState,
    batteryIgnored: Boolean,
    onOpenChat: (String) -> Unit,
    onStartNewChat: (String) -> Unit,
    onForceBattery: () -> Unit,
    onOpenShell: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var filterTab by remember { mutableIntStateOf(0) } // 0=All, 1=Unread, 2=Groups
    var showNewChatDialog by remember { mutableStateOf(false) }

    val filtered = remember(chats, searchQuery, filterTab) {
        chats.filter { c ->
            val matchesQuery = searchQuery.isBlank() ||
                c.name.contains(searchQuery, ignoreCase = true) ||
                c.jid.contains(searchQuery, ignoreCase = true) ||
                c.lastMessagePreview.contains(searchQuery, ignoreCase = true)
            val matchesTab = when (filterTab) {
                1 -> c.unreadCount > 0
                2 -> c.isGroup
                else -> true
            }
            matchesQuery && matchesTab
        }
    }

    Scaffold(
        containerColor = WaColors.Bg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = WaColors.Surface),
                title = {
                    if (searching) {
                        TextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search chats…") },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Column {
                            Text("Al-Jin WhatsApp", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = WaColors.TextPrimary)
                            val subtitle = when (bridgeState.connection) {
                                "open" -> "Online · +${bridgeState.number ?: "Linked"}"
                                "connecting" -> "Connecting…"
                                else -> "Local Engine (${bridgeState.connection})"
                            }
                            Text(subtitle, fontSize = 11.sp, color = if (bridgeState.connection == "open") WaColors.Emerald else WaColors.TextSecondary)
                        }
                    }
                },
                actions = {
                    IconButton(onClick = {
                        searching = !searching
                        if (!searching) searchQuery = ""
                    }) {
                        Icon(if (searching) Icons.Default.Close else Icons.Default.Search, null, tint = WaColors.TextPrimary)
                    }
                    bridgeState.jid?.let { selfJid ->
                        val normalized = selfJid.substringBefore(":") + "@s.whatsapp.net"
                        IconButton(onClick = { onStartNewChat(normalized) }) {
                            Icon(Icons.Default.Person, contentDescription = "Self Chat", tint = WaColors.Emerald)
                        }
                    }
                    IconButton(onClick = onOpenShell) {
                        Icon(Icons.Default.Terminal, contentDescription = "Shell", tint = WaColors.TextPrimary)
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showNewChatDialog = true },
                containerColor = WaColors.Emerald,
                contentColor = Color.Black
            ) {
                Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = "New Chat")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (!batteryIgnored) {
                Surface(
                    color = WaColors.GhostBadge.copy(alpha = 0.16f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onForceBattery)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.BatteryAlert, null, tint = WaColors.GhostBadge, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Battery optimization is active. Tap to exclude Al-Jin so WhatsApp stays online.",
                            color = WaColors.TextPrimary,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("All", "Unread", "Groups").forEachIndexed { idx, label ->
                    FilterChip(
                        selected = filterTab == idx,
                        onClick = { filterTab = idx },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = WaColors.Emerald.copy(alpha = 0.25f),
                            selectedLabelColor = WaColors.Emerald
                        )
                    )
                }
            }

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                        Icon(Icons.Default.Forum, null, tint = WaColors.TextSecondary, modifier = Modifier.size(48.dp))
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "No chats synced yet",
                            color = WaColors.TextPrimary,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "New incoming/outgoing WhatsApp chats appear here in real time, or tap + to message any number.",
                            color = WaColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(filtered, key = { it.jid }) { chat ->
                        ChatRow(chat = chat, onClick = { onOpenChat(chat.jid) })
                    }
                }
            }
        }
    }

    if (showNewChatDialog) {
        var number by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewChatDialog = false },
            title = { Text("Start WhatsApp Chat") },
            text = {
                OutlinedTextField(
                    value = number,
                    onValueChange = { number = it },
                    label = { Text("Phone number or JID") },
                    placeholder = { Text("923001234567") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (number.isNotBlank()) {
                        onStartNewChat(number)
                        showNewChatDialog = false
                    }
                }) { Text("Open", color = WaColors.Emerald) }
            },
            dismissButton = {
                TextButton(onClick = { showNewChatDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ChatRow(chat: ChatEntity, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(if (chat.isGroup) WaColors.EmeraldDark else WaColors.SurfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            if (chat.isGroup) {
                Icon(Icons.Default.Group, null, tint = WaColors.TextPrimary)
            } else {
                Text(
                    text = chat.name.take(2).uppercase(),
                    color = WaColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = chat.name,
                    color = WaColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (chat.lastMessageTime > 0L) {
                    Text(
                        text = formatChatTime(chat.lastMessageTime),
                        color = if (chat.unreadCount > 0) WaColors.Emerald else WaColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = chat.lastMessagePreview.ifBlank { chat.jid },
                    color = WaColors.TextSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (chat.unreadCount > 0) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 22.dp, minHeight = 22.dp)
                            .clip(CircleShape)
                            .background(WaColors.Emerald)
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = chat.unreadCount.toString(),
                            color = Color.Black,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

private fun formatChatTime(ms: Long): String {
    val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
    return sdf.format(Date(ms))
}
