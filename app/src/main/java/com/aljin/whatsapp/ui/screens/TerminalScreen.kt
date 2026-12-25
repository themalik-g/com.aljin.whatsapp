package com.aljin.whatsapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aljin.whatsapp.shizuku.ShizukuUiState
import com.aljin.whatsapp.ui.theme.WaColors
import androidx.compose.material.icons.automirrored.filled.ArrowBack

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalScreen(
    botLogs: List<String>,
    shellOutput: String,
    botRunning: Boolean,
    shellRunning: Boolean,
    shizukuState: ShizukuUiState,
    onStartShell: () -> Unit,
    onSendShellCmd: (String) -> Unit,
    onSendCtrlC: () -> Unit,
    onClearShell: () -> Unit,
    onClearLogs: () -> Unit,
    onRestartBot: () -> Unit,
    onRunShizukuCmd: (String, (String) -> Unit) -> Unit,
    onBack: () -> Unit
) {
    var tabIdx by remember { mutableIntStateOf(0) } // 0 = Termux Shell, 1 = Bot Console
    var cmdInput by remember { mutableStateOf("") }
    var shizukuMode by remember { mutableStateOf(false) }
    var shizukuConsoleLog by remember { mutableStateOf("Shizuku Superuser Shell ready (uid=${shizukuState.privilegedUid}).\n") }

    LaunchedEffect(tabIdx) {
        if (tabIdx == 0 && !shellRunning) {
            onStartShell()
        }
    }

    Scaffold(
        containerColor = Color(0xFF070C10),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = WaColors.Bg),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = WaColors.TextPrimary)
                    }
                },
                title = {
                    Column {
                        Text("Al-Jin Shell", color = WaColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(
                            if (shizukuMode && shizukuState.serviceBound) "Shizuku SU (uid=${shizukuState.privilegedUid})"
                            else "Embedded Termux POSIX + Node.js 24",
                            color = if (shizukuMode) WaColors.PeekBadge else WaColors.Emerald,
                            fontSize = 11.sp
                        )
                    }
                },
                actions = {
                    if (shizukuState.serviceBound) {
                        FilterChip(
                            selected = shizukuMode,
                            onClick = { shizukuMode = !shizukuMode },
                            label = { Text("SU", fontSize = 11.sp) }
                        )
                    }
                    IconButton(onClick = {
                        if (tabIdx == 0) {
                            if (shizukuMode) shizukuConsoleLog = "" else onClearShell()
                        } else {
                            onClearLogs()
                        }
                    }) {
                        Icon(Icons.Default.DeleteSweep, null, tint = WaColors.TextPrimary)
                    }
                    IconButton(onClick = onRestartBot) {
                        Icon(Icons.Default.Refresh, null, tint = WaColors.Emerald)
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            TabRow(
                selectedTabIndex = tabIdx,
                containerColor = WaColors.Surface,
                contentColor = WaColors.Emerald
            ) {
                Tab(selected = tabIdx == 0, onClick = { tabIdx = 0 }, text = { Text("Termux Shell") })
                Tab(selected = tabIdx == 1, onClick = { tabIdx = 1 }, text = { Text("Baileys Logs (${botLogs.size})") })
            }

            if (tabIdx == 0) {
                val scroll = rememberScrollState()
                val textToShow = if (shizukuMode) shizukuConsoleLog else shellOutput
                LaunchedEffect(textToShow.length) {
                    scroll.animateScrollTo(scroll.maxValue)
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color(0xFF05080B))
                        .verticalScroll(scroll)
                        .padding(10.dp)
                ) {
                    Text(
                        text = textToShow,
                        color = Color(0xFFCFD8DC),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }

                // Quick Termux Toolbar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(WaColors.Surface)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!shizukuMode) {
                        AssistChip(onClick = onSendCtrlC, label = { Text("Ctrl+C", fontSize = 11.sp) })
                        listOf("node -v", "ls -la", "ps", "cat state/ghost.json", "free -m").forEach { quick ->
                            AssistChip(onClick = { onSendShellCmd(quick) }, label = { Text(quick, fontSize = 11.sp) })
                        }
                    } else {
                        listOf("id", "dumpsys deviceidle whitelist", "device_config get activity_manager max_phantom_processes").forEach { quick ->
                            AssistChip(
                                onClick = {
                                    shizukuConsoleLog += "\n# $quick\n"
                                    onRunShizukuCmd(quick) { out -> shizukuConsoleLog += "$out\n" }
                                },
                                label = { Text(quick, fontSize = 11.sp) }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(WaColors.SurfaceVariant)
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (shizukuMode) "# " else "$ ",
                        color = if (shizukuMode) WaColors.PeekBadge else WaColors.Emerald,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                    TextField(
                        value = cmdInput,
                        onValueChange = { cmdInput = it },
                        placeholder = { Text(if (shizukuMode) "Run privileged sh command…" else "Run bash / node command…", fontSize = 12.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = {
                            if (cmdInput.isNotBlank()) {
                                val cmd = cmdInput
                                cmdInput = ""
                                if (shizukuMode) {
                                    shizukuConsoleLog += "\n# $cmd\n"
                                    onRunShizukuCmd(cmd) { out -> shizukuConsoleLog += "$out\n" }
                                } else {
                                    onSendShellCmd(cmd)
                                }
                            }
                        }),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = {
                        if (cmdInput.isNotBlank()) {
                            val cmd = cmdInput
                            cmdInput = ""
                            if (shizukuMode) {
                                shizukuConsoleLog += "\n# $cmd\n"
                                onRunShizukuCmd(cmd) { out -> shizukuConsoleLog += "$out\n" }
                            } else {
                                onSendShellCmd(cmd)
                            }
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Filled.Send, null, tint = WaColors.Emerald)
                    }
                }
            } else {
                val listState = rememberLazyListState()
                LaunchedEffect(botLogs.size) {
                    if (botLogs.isNotEmpty()) listState.animateScrollToItem(botLogs.lastIndex)
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF05080B))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(botLogs) { line ->
                        Text(
                            text = line,
                            color = if (line.contains("error", true) || line.contains("fatal", true)) WaColors.Danger else Color(0xFFB0BEC5),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                }
            }
        }
    }
}
