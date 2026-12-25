package com.aljin.whatsapp.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aljin.whatsapp.data.bridge.BridgeConnectionState
import com.aljin.whatsapp.power.BatteryOptimizationHelper
import com.aljin.whatsapp.shizuku.ShizukuUiState
import com.aljin.whatsapp.ui.theme.WaColors
import org.json.JSONObject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BotControlScreen(
    bridgeState: BridgeConnectionState,
    shizukuState: ShizukuUiState,
    batteryIgnored: Boolean,
    botRunning: Boolean,
    onUpdateSetting: (JSONObject.() -> Unit) -> Unit,
    onForceBattery: () -> Unit,
    onOpenOemAutostart: () -> Unit,
    onRequestShizuku: () -> Unit,
    onShizukuWhitelist: () -> Unit,
    onShizukuDisablePhantom: () -> Unit,
    onRestartBot: () -> Unit,
    onLogout: () -> Unit
) {
    val s = bridgeState.settings
    val context = LocalContext.current

    Scaffold(
        containerColor = WaColors.Bg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = WaColors.Surface),
                title = { Text("Al-Jin Bot & System", color = WaColors.TextPrimary, fontWeight = FontWeight.Bold) }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Connection & Telemetry Card
            Card(colors = CardDefaults.cardColors(containerColor = WaColors.Surface), shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Engine Telemetry", fontWeight = FontWeight.SemiBold, color = WaColors.Emerald)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Status: ${bridgeState.connection.uppercase()} · Node: ${if (botRunning) "Running" else "Stopped"}",
                        color = WaColors.TextPrimary,
                        fontSize = 13.sp
                    )
                    Text(
                        "RAM RSS: ${bridgeState.memRssMb} MB · Uptime: ${bridgeState.uptimeSec}s · Number: ${bridgeState.number ?: "Unlinked"}",
                        color = WaColors.TextSecondary,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onRestartBot) {
                            Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Restart Engine")
                        }
                        if (bridgeState.connection == "open") {
                            OutlinedButton(
                                onClick = onLogout,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = WaColors.Danger)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Logout, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Unlink Device")
                            }
                        }
                    }
                }
            }

            // Al-Jin Lite Modules
            Card(colors = CardDefaults.cardColors(containerColor = WaColors.Surface), shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Al-Jin Lite Features", fontWeight = FontWeight.SemiBold, color = WaColors.Emerald)
                    Spacer(Modifier.height(4.dp))
                    ToggleRow("Ghost Anti-Delete (.ghost)", "Recover deleted messages & relay media", s.ghostOn) { v ->
                        onUpdateSetting { put("ghost", JSONObject().put("on", v)) }
                    }
                    ToggleRow("Ghost Anti-Edit", "Reveal edited original text", s.ghostEdit) { v ->
                        onUpdateSetting { put("ghost", JSONObject().put("edit", v)) }
                    }
                    ToggleRow("Auto-Peek View-Once (.peek)", "Automatically capture view-once media", s.peekAuto) { v ->
                        onUpdateSetting { put("peek", JSONObject().put("auto", v)) }
                    }
                    ToggleRow("Lurk Status Watcher (.lurk)", "Auto-view incoming WhatsApp statuses", s.lurkOn) { v ->
                        onUpdateSetting { put("lurk", JSONObject().put("on", v)) }
                    }
                    ToggleRow("Lurk Auto-React", "React with ${s.lurkEmoji} on statuses", s.lurkReact) { v ->
                        onUpdateSetting { put("lurk", JSONObject().put("react", v)) }
                    }
                    ToggleRow("Always Online", "Off = Stealth mode (recommended)", s.alwaysOnline) { v ->
                        onUpdateSetting { put("presence", JSONObject().put("alwaysOnline", v)) }
                    }
                    ToggleRow("Android Companion Patch", "Receive real view-once media (restart engine)", s.androidUa) { v ->
                        onUpdateSetting { put("android", JSONObject().put("androidUa", v)) }
                    }
                    ToggleRow("Sync Full Chat History", "Fetch older chats on link (uses more RAM)", s.syncFullHistory) { v ->
                        onUpdateSetting { put("android", JSONObject().put("syncFullHistory", v)) }
                    }
                    ToggleRow("Auto-Join Al-Jin Community", "Join official group & channel on connect", s.autoJoinCommunity) { v ->
                        onUpdateSetting { put("android", JSONObject().put("autoJoinCommunity", v)) }
                    }
                }
            }

            // Battery Optimization Guard
            Card(colors = CardDefaults.cardColors(containerColor = WaColors.Surface), shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Foreground & Battery Keep-Alive", fontWeight = FontWeight.SemiBold, color = WaColors.Emerald)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (batteryIgnored) "Battery Optimization: Excluded ✅" else "Battery Optimization: Restricted ⚠ (Android may kill socket)",
                        color = if (batteryIgnored) WaColors.Emerald else WaColors.GhostBadge,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(BatteryOptimizationHelper.manufacturerHint(), color = WaColors.TextSecondary, fontSize = 12.sp)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onForceBattery,
                            colors = ButtonDefaults.buttonColors(containerColor = WaColors.Emerald)
                        ) {
                            Text("Force Exclude Battery")
                        }
                        OutlinedButton(onClick = onOpenOemAutostart) {
                            Text("OEM Autostart")
                        }
                    }
                }
            }

            // Shizuku Superuser Mode
            Card(colors = CardDefaults.cardColors(containerColor = WaColors.Surface), shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Superuser Mode (Shizuku API)", fontWeight = FontWeight.SemiBold, color = WaColors.PeekBadge)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when {
                            shizukuState.serviceBound -> "Connected · Privileged UID=${shizukuState.privilegedUid} (${if (shizukuState.privilegedUid == 0) "ROOT" else "ADB Shell"}) ✅"
                            shizukuState.binderAlive -> "Shizuku running · Grant permission to enable Superuser Mode"
                            else -> "Shizuku not detected. Start Shizuku app (ADB/Root/Wireless Debugging) to unlock Superuser Mode."
                        },
                        color = WaColors.TextPrimary,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    if (!shizukuState.serviceBound) {
                        Button(onClick = onRequestShizuku) {
                            Icon(Icons.Default.AdminPanelSettings, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Connect & Grant Shizuku")
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onShizukuWhitelist,
                                colors = ButtonDefaults.buttonColors(containerColor = WaColors.Emerald),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Force Battery & Background Whitelist")
                            }
                            Button(
                                onClick = onShizukuDisablePhantom,
                                colors = ButtonDefaults.buttonColors(containerColor = WaColors.PeekBadge, contentColor = Color.Black),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Disable Android 12–16 Phantom Process Killer")
                            }
                        }
                    }
                    if (shizukuState.lastResult.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Surface(color = WaColors.Bg, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(
                                shizukuState.lastResult,
                                color = WaColors.TextSecondary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = WaColors.TextPrimary, fontSize = 14.sp)
            Text(subtitle, color = WaColors.TextSecondary, fontSize = 11.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
