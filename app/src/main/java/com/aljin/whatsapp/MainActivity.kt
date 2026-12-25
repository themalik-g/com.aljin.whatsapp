package com.aljin.whatsapp

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.filled.Groups
import androidx.compose.ui.unit.sp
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

    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0=Chats, 1=Updates, 2=Groups, 3=Jin
    var showShell by rememberSaveable { mutableStateOf(false) }
    var activeChatJid by rememberSaveable { mutableStateOf<String?>(null) }
    var showBatteryPrompt by remember { mutableStateOf(!batteryIgnored) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(notice) {
        notice?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearNotice()
        }
    }

    BackHandler(enabled = activeChatJid != null || showShell || selectedTab != 0) {
        when {
            showShell -> showShell = false
            activeChatJid != null -> activeChatJid = null
            else -> selectedTab = 0
        }
    }

    if (activeChatJid != null && !showShell) {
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
        val navColors = NavigationBarItemDefaults.colors(
            selectedIconColor = WaColors.TextPrimary,
            selectedTextColor = WaColors.TextPrimary,
            unselectedIconColor = WaColors.TextSecondary,
            unselectedTextColor = WaColors.TextSecondary,
            indicatorColor = WaColors.EmeraldDark
        )
        Scaffold(
            containerColor = WaColors.Bg,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!showShell) NavigationBar(containerColor = WaColors.Bg) {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = { Icon(Icons.AutoMirrored.Filled.Chat, null) },
                        label = { Text("Chats") },
                        colors = navColors
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        icon = { Icon(Icons.Default.Update, null) },
                        label = { Text("Updates") },
                        colors = navColors
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        icon = { Icon(Icons.Default.Groups, null) },
                        label = { Text("Groups") },
                        colors = navColors
                    )
                    NavigationBarItem(
                        selected = selectedTab == 3,
                        onClick = { selectedTab = 3 },
                        icon = { Text("🧞", fontSize = 20.sp) },
                        label = { Text("Jin") },
                        colors = navColors
                    )
                }
            }
        ) { padding ->
            Box(modifier = Modifier.padding(padding).consumeWindowInsets(padding)) {
                when (if (showShell) 4 else selectedTab) {
                    0, 2 -> {
                        if (selectedTab == 0 && bridgeState.connection != "open" && chats.isEmpty()) {
                            LinkDeviceScreen(
                                bridgeState = bridgeState,
                                shizukuState = shizukuState,
                                batteryIgnored = batteryIgnored,
                                botRunning = botRunning,
                                onRequestPairCode = viewModel::requestPairingCode,
                                onRestoreSessionId = viewModel::restoreSessionId,
                                onForceBattery = onForceBattery,
                                onRequestShizuku = viewModel::requestShizukuPermission,
                                onOpenShell = { showShell = true }
                            )
                        } else {
                            ChatsScreen(
                                chats = chats,
                                groupsOnly = selectedTab == 2,
                                bridgeState = bridgeState,
                                batteryIgnored = batteryIgnored,
                                onOpenChat = { jid -> activeChatJid = jid },
                                onStartNewChat = { input ->
                                    viewModel.openNewChat(input) { jid -> activeChatJid = jid }
                                },
                                onForceBattery = onForceBattery,
                                onOpenShell = { showShell = true }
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
                    3 -> BotControlScreen(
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
                    4 -> TerminalScreen(
                        onBack = { showShell = false },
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
