package com.acemusic.studio.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.acemusic.studio.data.AppSettings
import com.acemusic.studio.data.BackendMode
import com.acemusic.studio.data.KaggleAuthType
import com.acemusic.studio.network.ConnectionCheckResult
import com.acemusic.studio.ui.theme.StudioCyan
import com.acemusic.studio.ui.theme.StudioEmerald
import com.acemusic.studio.ui.theme.StudioRose
import com.acemusic.studio.ui.theme.StudioSurfaceHigh
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Composable
fun SettingsScreen(
    settings: AppSettings,
    isTestingConnection: Boolean,
    lastConnectionCheck: ConnectionCheckResult?,
    onSaveSettings: (AppSettings) -> Unit,
    onTestConnection: (AppSettings) -> Unit
) {
    var backendMode by remember { mutableStateOf(settings.backendMode) }
    var bridgeBaseUrl by remember { mutableStateOf(settings.bridgeBaseUrl) }
    var authType by remember { mutableStateOf(settings.authType) }
    var kaggleUsername by remember { mutableStateOf(settings.kaggleUsername) }
    var kaggleApiToken by remember { mutableStateOf(settings.kaggleApiToken) }
    var kaggleLegacyKey by remember { mutableStateOf(settings.kaggleLegacyKey) }
    var isPrivateKernel by remember { mutableStateOf(settings.isPrivateKernel) }
    var cachedDatasetSlug by remember { mutableStateOf(settings.cachedModelDatasetSlug) }
    var liveIdleTimeout by remember { mutableStateOf(settings.liveIdleTimeoutMinutes) }
    var kaggleJsonPaste by remember { mutableStateOf("") }
    var pasteFeedback by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(settings) {
        backendMode = settings.backendMode
        bridgeBaseUrl = settings.bridgeBaseUrl
        authType = settings.authType
        kaggleUsername = settings.kaggleUsername
        kaggleApiToken = settings.kaggleApiToken
        kaggleLegacyKey = settings.kaggleLegacyKey
        isPrivateKernel = settings.isPrivateKernel
        cachedDatasetSlug = settings.cachedModelDatasetSlug
        liveIdleTimeout = settings.liveIdleTimeoutMinutes
    }

    fun currentDraft(): AppSettings = settings.copy(
        backendMode = backendMode,
        bridgeBaseUrl = bridgeBaseUrl.trim(),
        authType = authType,
        kaggleUsername = kaggleUsername.trim(),
        kaggleApiToken = kaggleApiToken.trim(),
        kaggleLegacyKey = kaggleLegacyKey.trim(),
        isPrivateKernel = isPrivateKernel,
        cachedModelDatasetSlug = cachedDatasetSlug.trim(),
        liveIdleTimeoutMinutes = liveIdleTimeout
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Pengaturan Backend Kaggle", style = MaterialTheme.typography.headlineSmall)

        // Backend Mode Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Mode Koneksi Backend", style = MaterialTheme.typography.titleMedium)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = backendMode == BackendMode.DIRECT_KAGGLE_API,
                        onClick = { backendMode = BackendMode.DIRECT_KAGGLE_API },
                        label = { Text("Direct Kaggle API") }
                    )
                    FilterChip(
                        selected = backendMode == BackendMode.KAGGLE_CLI_BRIDGE,
                        onClick = { backendMode = BackendMode.KAGGLE_CLI_BRIDGE },
                        label = { Text("Kaggle CLI Server") }
                    )
                }

                Text(
                    text = if (backendMode == BackendMode.DIRECT_KAGGLE_API) {
                        "Tanpa server tambahan! Aplikasi langsung memanggil endpoint RPC resmi Kaggle (protokol kagglesdk / kaggle-cli) dari Android."
                    } else {
                        "Menghubungkan Android ke backend Python FastAPI (`backend/`) yang menjalankan perintah `kaggle kernels push/status/output` dari Kaggle/kaggle-cli."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (backendMode == BackendMode.KAGGLE_CLI_BRIDGE) {
                    OutlinedTextField(
                        value = bridgeBaseUrl,
                        onValueChange = { bridgeBaseUrl = it },
                        label = { Text("URL Backend Kaggle CLI") },
                        placeholder = { Text("http://192.168.1.10:8000 atau http://10.0.2.2:8000") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Credentials Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Key, contentDescription = null, tint = StudioCyan)
                    Spacer(Modifier.width(8.dp))
                    Text("Autentikasi Kaggle", style = MaterialTheme.typography.titleMedium)
                }

                Text(
                    text = "Dapatkan token di https://www.kaggle.com/settings/api (Generate New Token -> KGAT_... atau Legacy kaggle.json).",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = authType == KaggleAuthType.API_TOKEN,
                        onClick = { authType = KaggleAuthType.API_TOKEN },
                        label = { Text("API Token (KGAT_)") }
                    )
                    FilterChip(
                        selected = authType == KaggleAuthType.LEGACY_KEY,
                        onClick = { authType = KaggleAuthType.LEGACY_KEY },
                        label = { Text("Legacy kaggle.json") }
                    )
                }

                OutlinedTextField(
                    value = kaggleUsername,
                    onValueChange = { kaggleUsername = it },
                    label = { Text("Kaggle Username") },
                    placeholder = { Text("contoh: sudirhgopluik") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (authType == KaggleAuthType.API_TOKEN) {
                    OutlinedTextField(
                        value = kaggleApiToken,
                        onValueChange = { kaggleApiToken = it },
                        label = { Text("KAGGLE_API_TOKEN (KGAT_...)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = kaggleLegacyKey,
                        onValueChange = { kaggleLegacyKey = it },
                        label = { Text("Kaggle Legacy API Key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = kaggleJsonPaste,
                        onValueChange = { raw ->
                            kaggleJsonPaste = raw
                            runCatching {
                                val obj = Json.parseToJsonElement(raw).jsonObject
                                val u = obj["username"]?.jsonPrimitive?.contentOrNull
                                val k = obj["key"]?.jsonPrimitive?.contentOrNull
                                if (!u.isNullOrBlank() && !k.isNullOrBlank()) {
                                    kaggleUsername = u
                                    kaggleLegacyKey = k
                                    pasteFeedback = "Berhasil impor username '$u' dan key dari kaggle.json!"
                                }
                            }
                        },
                        label = { Text("Tempel isi kaggle.json (opsional)") },
                        placeholder = { Text("{\"username\":\"...\",\"key\":\"...\"}") },
                        minLines = 2,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    pasteFeedback?.let { msg ->
                        Text(msg, style = MaterialTheme.typography.labelMedium, color = StudioEmerald)
                    }
                }
            }
        }

        // Kernel Options Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Pengaturan Kernel Kaggle", style = MaterialTheme.typography.titleMedium)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Buat Kernel Private (is_private = true)", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = isPrivateKernel, onCheckedChange = { isPrivateKernel = it })
                }

                OutlinedTextField(
                    value = cachedDatasetSlug,
                    onValueChange = { cachedDatasetSlug = it },
                    label = { Text("Dataset Cache Bobot Model (opsional)") },
                    placeholder = { Text("username/acemusic-v1-flash-models") },
                    supportingText = {
                        Text("Opsional: pasang Kaggle Dataset berisi folder model agar tidak mengunduh ulang setiap run.")
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Auto-Stop Live Server jika idle (hemat kuota GPU): $liveIdleTimeout menit",
                    style = MaterialTheme.typography.labelMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(15, 30, 60).forEach { mins ->
                        FilterChip(
                            selected = liveIdleTimeout == mins,
                            onClick = { liveIdleTimeout = mins },
                            label = { Text("$mins mnt") }
                        )
                    }
                }
            }
        }

        // Connection status banner
        lastConnectionCheck?.let { result ->
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (result.ok) StudioEmerald.copy(alpha = 0.14f) else StudioRose.copy(alpha = 0.14f)
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (result.ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = if (result.ok) StudioEmerald else StudioRose
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = result.message,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = { onSaveSettings(currentDraft()) },
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
            ) {
                Icon(Icons.Rounded.Save, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Simpan")
            }

            Button(
                onClick = { onTestConnection(currentDraft()) },
                enabled = !isTestingConnection,
                modifier = Modifier
                    .weight(1.2f)
                    .height(50.dp)
            ) {
                if (isTestingConnection) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Menguji...")
                } else {
                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Simpan & Tes")
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}
