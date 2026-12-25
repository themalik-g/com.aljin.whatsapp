package com.aljin.whatsapp

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aljin.whatsapp.power.BatteryOptimizationHelper
import com.aljin.whatsapp.ui.MainViewModel
import com.aljin.whatsapp.ui.screens.*
import com.aljin.whatsapp.ui.theme.AlJinTheme
import com.aljin.whatsapp.ui.theme.WaColors

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        viewModel.ensureServiceRunning()

        setContent {
            AlJinTheme {
                AlJinMainRoot(
                    viewModel = viewModel,
                    onForceBattery = { BatteryOptimizationHelper.launchForceBatteryExclusion(this) },
                    onOpenOemAutostart = { BatteryOptimizationHelper.launchOemAutostartSettings(this) }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshBatteryStatus()
        viewModel.shizuku.refreshAndBind()
    }
}

@Composable
private fun AlJinMainRoot(
    viewModel: MainViewModel,
    onForceBattery: () -> Unit,
    onOpenOemAutostart: () -> Unit
) {
    val bridgeState by viewModel.bridgeState.collectAsStateWithLifecycle()
    val shizukuState by viewModel.shizukuState.collectAsStateWithLifecycle()
    val batteryIgnored by viewModel.batteryIgnored.collectAsStateWithLifecycle()
    val botRunning by viewModel.botRunning.collectAsStateWithLifecycle()
    val botLogs by viewModel.botLogs.collectAsStateWithLifecycle()
    val shellOutput by viewModel.shellOutput.collectAsStateWithLifecycle()
    val shellRunning by viewModel.shellRunning.collectAsStateWithLifecycle()
    val chats by viewModel.chats.collectAsStateWithLifecycle()
    val statuses by viewModel.statuses.collectAsStateWithLifecycle()
    val notice by viewModel.uiNotice.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) } // 0=Chats, 1=Updates, 2=Bot, 3=Shell
    var activeChatJid by remember { mutableStateOf<String?>(null) }
    var showBatteryPrompt by remember { mutableStateOf(!batteryIgnored) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(notice) {
        notice?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearNotice()
        }
    }

    if (activeChatJid != null) {
        val jid = activeChatJid!!
        val messages by viewModel.messagesFor(jid).collectAsStateWithLifecycle(initialValue = emptyList())
        val chat = chats.firstOrNull { it.jid == jid }
        ChatDetailScreen(
            jid = jid,
            chat = chat,
            messages = messages,
            botPrefix = bridgeState.settings.prefix,
            onBack = { activeChatJid = null },
            onSendText = { txt, quoted -> viewModel.sendMessage(jid, txt, quoted) },
            onSendMedia = { uri, type -> viewModel.sendMediaUri(jid, uri, type) },
            onDownloadMedia = { msg -> viewModel.downloadMedia(msg) },
            onMarkRead = { msgs -> viewModel.markRead(jid, msgs) }
        )
    } else {
        Scaffold(
            containerColor = WaColors.Bg,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                NavigationBar(containerColor = WaColors.Surface) {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = { Icon(Icons.AutoMirrored.Filled.Chat, null) },
                        label = { Text("Chats") },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = WaColors.Emerald,
                            selectedTextColor = WaColors.Emerald,
                            indicatorColor = WaColors.Emerald.copy(alpha = 0.2f)
                        )
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        icon = { Icon(Icons.Default.Update, null) },
                        label = { Text("Updates") },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = WaColors.Emerald,
                            selectedTextColor = WaColors.Emerald,
                            indicatorColor = WaColors.Emerald.copy(alpha = 0.2f)
                        )
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        icon = { Icon(Icons.Default.SmartToy, null) },
                        label = { Text("Bot") },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = WaColors.Emerald,
                            selectedTextColor = WaColors.Emerald,
                            indicatorColor = WaColors.Emerald.copy(alpha = 0.2f)
                        )
                    )
                    NavigationBarItem(
                        selected = selectedTab == 3,
                        onClick = { selectedTab = 3 },
                        icon = { Icon(Icons.Default.Terminal, null) },
                        label = { Text("Shell") },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = WaColors.Emerald,
                            selectedTextColor = WaColors.Emerald,
                            indicatorColor = WaColors.Emerald.copy(alpha = 0.2f)
                        )
                    )
                }
            }
        ) { padding ->
            Box(modifier = Modifier.padding(padding)) {
                when (selectedTab) {
                    0 -> {
                        if (bridgeState.connection != "open" && chats.isEmpty()) {
                            LinkDeviceScreen(
                                bridgeState = bridgeState,
                                shizukuState = shizukuState,
                                batteryIgnored = batteryIgnored,
                                botRunning = botRunning,
                                onRequestPairCode = viewModel::requestPairingCode,
                                onRestoreSessionId = viewModel::restoreSessionId,
                                onForceBattery = onForceBattery,
                                onRequestShizuku = viewModel::requestShizukuPermission,
                                onOpenShell = { selectedTab = 3 }
                            )
                        } else {
                            ChatsScreen(
                                chats = chats,
                                bridgeState = bridgeState,
                                batteryIgnored = batteryIgnored,
                                onOpenChat = { jid -> activeChatJid = jid },
                                onStartNewChat = { input ->
                                    viewModel.openNewChat(input) { jid -> activeChatJid = jid }
                                },
                                onForceBattery = onForceBattery,
                                onOpenShell = { selectedTab = 3 }
                            )
                        }
                    }
                    1 -> UpdatesScreen(
                        statuses = statuses,
                        lurkEnabled = bridgeState.settings.lurkOn,
                        onToggleLurk = { v ->
                            viewModel.updateSetting { put("lurk", org.json.JSONObject().put("on", v)) }
                        },
                        onDownloadStatus = viewModel::downloadStatusMedia
                    )
                    2 -> BotControlScreen(
                        bridgeState = bridgeState,
                        shizukuState = shizukuState,
                        batteryIgnored = batteryIgnored,
                        botRunning = botRunning,
                        onUpdateSetting = viewModel::updateSetting,
                        onForceBattery = onForceBattery,
                        onOpenOemAutostart = onOpenOemAutostart,
                        onRequestShizuku = viewModel::requestShizukuPermission,
                        onShizukuWhitelist = viewModel::shizukuWhitelistBattery,
                        onShizukuDisablePhantom = viewModel::shizukuDisablePhantomKiller,
                        onRestartBot = viewModel::restartBot,
                        onLogout = viewModel::logoutWhatsApp
                    )
                    3 -> TerminalScreen(
                        botLogs = botLogs,
                        shellOutput = shellOutput,
                        botRunning = botRunning,
                        shellRunning = shellRunning,
                        shizukuState = shizukuState,
                        onStartShell = viewModel::startShell,
                        onSendShellCmd = viewModel::sendShellCommand,
                        onSendCtrlC = viewModel::sendShellCtrlC,
                        onClearShell = viewModel::clearShell,
                        onClearLogs = viewModel::clearBotLogs,
                        onRestartBot = viewModel::restartBot,
                        onRunShizukuCmd = viewModel::shizukuRunCommand
                    )
                }
            }
        }
    }

    if (showBatteryPrompt && !batteryIgnored) {
        AlertDialog(
            onDismissRequest = { showBatteryPrompt = false },
            title = { Text("Exclude Battery Optimization") },
            text = {
                Text(
                    "Al-Jin runs WhatsApp Baileys locally on your phone in the foreground. " +
                    "Exclude battery optimization so Android does not suspend your WhatsApp session in the background."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showBatteryPrompt = false
                        onForceBattery()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WaColors.Emerald)
                ) {
                    Text("Allow Unrestricted")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatteryPrompt = false }) { Text("Later") }
            }
        )
    }
}
