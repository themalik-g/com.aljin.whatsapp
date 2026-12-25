package com.aljin.whatsapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.aljin.whatsapp.data.db.StatusEntity
import com.aljin.whatsapp.ui.theme.WaColors
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdatesScreen(
    statuses: List<StatusEntity>,
    lurkEnabled: Boolean,
    onToggleLurk: (Boolean) -> Unit,
    onDownloadStatus: (StatusEntity) -> Unit
) {
    val recent = statuses.filter { System.currentTimeMillis() - it.timestamp < 86_400_000L }
    Scaffold(
        containerColor = WaColors.Bg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = WaColors.Bg),
                title = { Text("Updates", color = WaColors.TextPrimary, fontWeight = FontWeight.Bold) },
                actions = {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 12.dp)) {
                        Text("Lurk", color = WaColors.TextSecondary, fontSize = 12.sp)
                        Spacer(Modifier.width(6.dp))
                        Switch(checked = lurkEnabled, onCheckedChange = onToggleLurk)
                    }
                }
            )
        }
    ) { padding ->
        if (recent.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                    Icon(Icons.Default.Visibility, null, tint = WaColors.TextSecondary, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("No status updates captured yet", color = WaColors.TextPrimary, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Status stories from contacts appear here automatically. Toggle Lurk ON to auto-view & save.",
                        color = WaColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(recent, key = { it.id }) { st ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = WaColors.Bg),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.size(48.dp).border(2.dp, WaColors.Emerald, CircleShape).padding(5.dp)
                                        .clip(CircleShape).background(WaColors.SurfaceVariant),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(st.senderName.take(1).uppercase(), color = WaColors.TextPrimary)
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(st.senderName, color = WaColors.TextPrimary, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                Text(
                                    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(st.timestamp)),
                                    color = WaColors.TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                            if (st.caption.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(st.caption, color = WaColors.TextPrimary, fontSize = 13.sp)
                            }
                            if (!st.localMediaPath.isNullOrBlank() && st.mediaType == "image") {
                                Spacer(Modifier.height(8.dp))
                                AsyncImage(
                                    model = File(st.localMediaPath),
                                    contentDescription = "Status",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(200.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                )
                            } else if (st.rawMediaJson != null) {
                                Spacer(Modifier.height(8.dp))
                                OutlinedButton(onClick = { onDownloadStatus(st) }) {
                                    Icon(Icons.Default.Download, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Load ${st.mediaType ?: "media"}")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
