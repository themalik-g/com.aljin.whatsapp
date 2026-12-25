package com.aljin.whatsapp.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aljin.whatsapp.data.bridge.BridgeConnectionState
import com.aljin.whatsapp.power.BatteryOptimizationHelper
import com.aljin.whatsapp.shizuku.ShizukuUiState
import com.aljin.whatsapp.ui.theme.WaColors
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

@Composable
fun LinkDeviceScreen(
    bridgeState: BridgeConnectionState,
    shizukuState: ShizukuUiState,
    batteryIgnored: Boolean,
    botRunning: Boolean,
    onRequestPairCode: (String) -> Unit,
    onRestoreSessionId: (String) -> Unit,
    onForceBattery: () -> Unit,
    onRequestShizuku: () -> Unit,
    onOpenShell: () -> Unit
) {
    val context = LocalContext.current
    var modeTab by remember { mutableIntStateOf(0) }
    var phoneInput by remember { mutableStateOf("") }
    var sessionIdInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WaColors.Bg)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(12.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.Chat,
            contentDescription = null,
            tint = WaColors.Emerald,
            modifier = Modifier.size(56.dp)
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Al-Jin WhatsApp",
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = WaColors.TextPrimary
        )
        Text(
            "Local Linked-Device Baileys Client + Bot",
            fontSize = 13.sp,
            color = WaColors.TextSecondary
        )
        Spacer(Modifier.height(8.dp))

        AssistChip(
            onClick = onOpenShell,
            leadingIcon = { Icon(Icons.Default.Terminal, null, modifier = Modifier.size(16.dp)) },
            label = {
                Text(
                    if (!botRunning) "Starting local Node.js runtime…"
                    else if (!bridgeState.bridgeReachable) "Booting Baileys bridge…"
                    else "Local Engine Ready · Open Shell"
                )
            }
        )

        Spacer(Modifier.height(16.dp))

        TabRow(
            selectedTabIndex = modeTab,
            containerColor = WaColors.Surface,
            contentColor = WaColors.Emerald
        ) {
            Tab(selected = modeTab == 0, onClick = { modeTab = 0 }, text = { Text("Phone Code") })
            Tab(selected = modeTab == 1, onClick = { modeTab = 1 }, text = { Text("QR Code") })
            Tab(selected = modeTab == 2, onClick = { modeTab = 2 }, text = { Text("Session ID") })
        }

        Spacer(Modifier.height(16.dp))

        Card(
            colors = CardDefaults.cardColors(containerColor = WaColors.Surface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                when (modeTab) {
                    0 -> {
                        Text(
                            "Link with Phone Number",
                            fontWeight = FontWeight.SemiBold,
                            color = WaColors.TextPrimary
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Enter your WhatsApp number with country code (digits only, e.g. 923001234567).",
                            fontSize = 12.sp,
                            color = WaColors.TextSecondary
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = phoneInput,
                            onValueChange = { phoneInput = it.filter { ch -> ch.isDigit() || ch == '+' } },
                            label = { Text("WhatsApp Number") },
                            placeholder = { Text("923001234567") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { onRequestPairCode(phoneInput) },
                            enabled = bridgeState.bridgeReachable,
                            colors = ButtonDefaults.buttonColors(containerColor = WaColors.Emerald),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Key, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Generate Pairing Code")
                        }

                        val code = bridgeState.pairingCode
                        if (!code.isNullOrBlank()) {
                            Spacer(Modifier.height(16.dp))
                            Surface(
                                color = WaColors.Bg,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text("Your Pairing Code", fontSize = 12.sp, color = WaColors.TextSecondary)
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = code,
                                        fontSize = 30.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        color = WaColors.Emerald,
                                        letterSpacing = 3.sp
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        "WhatsApp → Linked Devices → Link a Device → Link with phone number instead",
                                        fontSize = 12.sp,
                                        color = WaColors.TextSecondary,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("Pairing Code", code.replace("-", "")))
                                            Toast.makeText(context, "Code copied", Toast.LENGTH_SHORT).show()
                                        }) {
                                            Icon(Icons.Default.ContentCopy, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Copy")
                                        }
                                        OutlinedButton(onClick = {
                                            val launch = context.packageManager.getLaunchIntentForPackage("com.whatsapp")
                                                ?: context.packageManager.getLaunchIntentForPackage("com.whatsapp.w4b")
                                            if (launch != null) {
                                                context.startActivity(launch)
                                            } else {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me")))
                                            }
                                        }) {
                                            Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Open WhatsApp")
                                        }
                                    }
                                }
                            }
                        }

                        val pairErr = bridgeState.pairingError
                        if (!pairErr.isNullOrBlank()) {
                            Spacer(Modifier.height(12.dp))
                            Surface(
                                color = WaColors.Danger.copy(alpha = 0.15f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Pairing failed: $pairErr",
                                    color = WaColors.Danger,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }

                    1 -> {
                        Text(
                            "Scan QR from Another Phone",
                            fontWeight = FontWeight.SemiBold,
                            color = WaColors.TextPrimary
                        )
                        Spacer(Modifier.height(12.dp))
                        val qrText = bridgeState.qr
                        if (qrText.isNullOrBlank()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(220.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator(color = WaColors.Emerald)
                                    Spacer(Modifier.height(8.dp))
                                    Text("Waiting for WhatsApp QR…", color = WaColors.TextSecondary, fontSize = 12.sp)
                                }
                            }
                        } else {
                            val bmp = remember(qrText) { renderQrBitmap(qrText, 512) }
                            if (bmp != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Surface(color = Color.White, shape = RoundedCornerShape(12.dp)) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "WhatsApp QR",
                                            modifier = Modifier
                                                .size(220.dp)
                                                .padding(12.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    2 -> {
                        Text(
                            "Restore Existing Session ID",
                            fontWeight = FontWeight.SemiBold,
                            color = WaColors.TextPrimary
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = sessionIdInput,
                            onValueChange = { sessionIdInput = it },
                            label = { Text("SESSION_ID (Aljin...)") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { onRestoreSessionId(sessionIdInput) },
                            enabled = bridgeState.bridgeReachable && sessionIdInput.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = WaColors.Emerald),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Restore & Connect")
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // Keep-Alive & Shizuku Readiness Card
        Card(
            colors = CardDefaults.cardColors(containerColor = WaColors.Surface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    "Android Keep-Alive & Superuser",
                    fontWeight = FontWeight.SemiBold,
                    color = WaColors.TextPrimary
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (batteryIgnored) "Battery Optimization: Excluded ✅"
                            else "Battery Optimization: Restricted ⚠",
                            color = if (batteryIgnored) WaColors.Emerald else WaColors.GhostBadge,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            BatteryOptimizationHelper.manufacturerHint(),
                            color = WaColors.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    if (!batteryIgnored) {
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = onForceBattery,
                            colors = ButtonDefaults.buttonColors(containerColor = WaColors.GhostBadge, contentColor = Color.Black)
                        ) {
                            Text("Allow")
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = WaColors.Divider)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            when {
                                shizukuState.serviceBound -> "Shizuku Superuser: Active (uid=${shizukuState.privilegedUid}) ✅"
                                shizukuState.binderAlive -> "Shizuku Detected · Permission Needed"
                                else -> "Shizuku Superuser: Not Running"
                            },
                            color = if (shizukuState.serviceBound) WaColors.Emerald else WaColors.TextPrimary,
                            fontSize = 13.sp
                        )
                        Text(
                            "Optional: defeats Android 12–16 Phantom Process Killer & forces Doze whitelist.",
                            color = WaColors.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    if (!shizukuState.serviceBound) {
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = onRequestShizuku) {
                            Text("Grant")
                        }
                    }
                }
            }
        }
    }
}

private fun renderQrBitmap(content: String, size: Int): Bitmap? {
    return try {
        val bitMatrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
        for (x in 0 until size) {
            for (y in 0 until size) {
                bmp.setPixel(x, y, if (bitMatrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
            }
        }
        bmp
    } catch (_: Exception) {
        null
    }
}
