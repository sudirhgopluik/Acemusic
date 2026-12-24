package com.acemusic.studio.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.acemusic.studio.data.AppSettings
import com.acemusic.studio.data.AudioFormat
import com.acemusic.studio.data.BackendMode
import com.acemusic.studio.data.ExecutionMode
import com.acemusic.studio.data.KaggleAccelerator
import com.acemusic.studio.data.KaggleScriptGenerator
import com.acemusic.studio.data.LiveServerStartConfig
import com.acemusic.studio.data.LiveServerStatus
import com.acemusic.studio.data.MusicPresets
import com.acemusic.studio.data.PrecisionMode
import com.acemusic.studio.data.SongRequest
import com.acemusic.studio.ui.components.LiveServerControlCard
import com.acemusic.studio.ui.theme.StudioAmber
import com.acemusic.studio.ui.theme.StudioCyan
import com.acemusic.studio.ui.theme.StudioRose
import com.acemusic.studio.ui.theme.StudioSurfaceHigh
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateScreen(
    settings: AppSettings,
    liveServerStatus: LiveServerStatus,
    isLiveServerBusy: Boolean,
    isSubmitting: Boolean,
    previewScriptText: String?,
    onSelectExecutionMode: (ExecutionMode) -> Unit,
    onStartLiveServer: (LiveServerStartConfig) -> Unit,
    onStopLiveServer: () -> Unit,
    onRefreshLiveServer: () -> Unit,
    onShowScriptPreview: (SongRequest) -> Unit,
    onDismissScriptPreview: () -> Unit,
    onSubmit: (SongRequest) -> Unit,
    onOpenSettings: () -> Unit
) {
    var title by rememberSaveable { mutableStateOf("Midnight Lo-Fi Beat") }
    var description by rememberSaveable { mutableStateOf(MusicPresets.all.first().description) }
    var lyrics by rememberSaveable { mutableStateOf("") }
    var autoDuration by rememberSaveable { mutableStateOf(true) }
    var durationSlider by rememberSaveable { mutableFloatStateOf(90f) }
    var seedText by rememberSaveable { mutableStateOf("") }
    var audioFormatName by rememberSaveable { mutableStateOf(AudioFormat.MP3.name) }
    var generateAbc by rememberSaveable { mutableStateOf(false) }
    var showProOptions by rememberSaveable { mutableStateOf(false) }
    var bpmText by rememberSaveable { mutableStateOf("") }
    var keyScale by rememberSaveable { mutableStateOf("") }
    var timeSigText by rememberSaveable { mutableStateOf("") }
    var language by rememberSaveable { mutableStateOf("") }
    var acceleratorName by rememberSaveable { mutableStateOf(settings.defaultAccelerator.name) }
    var precisionName by rememberSaveable { mutableStateOf(PrecisionMode.AUTO.name) }
    var stagedLowVram by rememberSaveable { mutableStateOf(false) }
    var loopDepth by rememberSaveable { mutableIntStateOf(2) }
    var wholeSong by rememberSaveable { mutableStateOf(false) }
    var customSlug by rememberSaveable { mutableStateOf("") }

    val selectedFormat = AudioFormat.valueOf(audioFormatName)
    val selectedAcc = KaggleAccelerator.valueOf(acceleratorName)
    val selectedPrecision = PrecisionMode.valueOf(precisionName)

    val combinedChars = description.length + lyrics.length
    val isOverLimit = combinedChars > 4096

    fun buildRequest(): SongRequest = SongRequest(
        title = title,
        description = description,
        lyrics = lyrics,
        durationSeconds = if (autoDuration) null else durationSlider.roundToInt(),
        seed = seedText.trim().toIntOrNull(),
        audioFormat = selectedFormat,
        generateAbcScore = generateAbc,
        bpm = bpmText.trim().toIntOrNull(),
        keyScale = keyScale.trim().ifEmpty { null },
        timeSignature = timeSigText.trim().toIntOrNull(),
        language = language.trim().ifEmpty { null },
        accelerator = selectedAcc,
        precision = selectedPrecision,
        stagedLowVram = stagedLowVram,
        loopDepth = loopDepth,
        wholeSong = wholeSong,
        customKernelSlug = customSlug.trim()
    )

    fun buildLiveStartConfig(): LiveServerStartConfig = LiveServerStartConfig(
        accelerator = selectedAcc,
        precision = selectedPrecision,
        stagedLowVram = stagedLowVram,
        loopDepth = loopDepth,
        idleTimeoutMinutes = settings.liveIdleTimeoutMinutes
    )

    val credentialsConfigured = when (settings.backendMode) {
        BackendMode.DIRECT_KAGGLE_API -> settings.kaggleUsername.isNotBlank() &&
            (settings.kaggleApiToken.isNotBlank() || settings.kaggleLegacyKey.isNotBlank())
        BackendMode.KAGGLE_CLI_BRIDGE -> settings.bridgeBaseUrl.isNotBlank()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Studio Header Banner
        Card(
            colors = CardDefaults.cardColors(containerColor = StudioSurfaceHigh),
            shape = RoundedCornerShape(18.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = StudioAmber,
                    modifier = Modifier.size(34.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ACE-Music V1 Flash",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = if (settings.backendMode == BackendMode.DIRECT_KAGGLE_API) {
                            "Kaggle API • ${selectedAcc.apiName}"
                        } else {
                            "Kaggle CLI Server • ${selectedAcc.apiName}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = StudioCyan
                    )
                }
            }
        }

        // Execution Mode Switcher: Live Server (Zero-Tunnel) vs Single Batch Kernel
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = settings.executionMode == ExecutionMode.LIVE_SERVER,
                onClick = { onSelectExecutionMode(ExecutionMode.LIVE_SERVER) },
                label = { Text("Live Server (Tanpa Tunnel)") },
                modifier = Modifier.weight(1f)
            )
            FilterChip(
                selected = settings.executionMode == ExecutionMode.BATCH_KERNEL,
                onClick = { onSelectExecutionMode(ExecutionMode.BATCH_KERNEL) },
                label = { Text("Batch 1 Lagu") },
                modifier = Modifier.weight(1f)
            )
        }

        if (settings.executionMode == ExecutionMode.LIVE_SERVER) {
            LiveServerControlCard(
                status = liveServerStatus,
                isBusy = isLiveServerBusy,
                idleTimeoutMinutes = settings.liveIdleTimeoutMinutes,
                onStartServer = { onStartLiveServer(buildLiveStartConfig()) },
                onStopServer = onStopLiveServer,
                onRefreshStatus = onRefreshLiveServer
            )
        }

        if (!credentialsConfigured) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                shape = RoundedCornerShape(14.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Konfigurasi Kaggle API / Bridge dulu di Settings sebelum generate.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onOpenSettings) {
                        Text("Settings")
                    }
                }
            }
        }

        // Preset Style Chips
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = StudioAmber,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("Preset Gaya Cepat", style = MaterialTheme.typography.titleMedium)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MusicPresets.all.forEach { preset ->
                    AssistChip(
                        onClick = {
                            title = "${preset.name} Session"
                            description = preset.description
                            lyrics = preset.sampleLyrics
                        },
                        label = { Text(preset.name) },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.MusicNote,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }
            }
        }

        // Song Title
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("Judul Lagu / Kaggle Kernel (min. 5 karakter)") },
            supportingText = {
                val slugPreview = KaggleScriptGenerator.slugify(customSlug.ifBlank { title })
                val owner = settings.kaggleUsername.ifBlank { "<username>" }
                Text("Slug Kaggle: $owner/$slugPreview")
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        // Description / Prompt
        OutlinedTextField(
            value = description,
            onValueChange = { description = it },
            label = { Text("Deskripsi Musik (Genre, Instrumen, Vokal, Mood, Tempo)") },
            placeholder = { Text("Contoh: Warm indie folk, fingerpicked acoustic guitar, soft female vocal, 96 BPM") },
            minLines = 3,
            maxLines = 6,
            modifier = Modifier.fillMaxWidth()
        )

        // Lyrics Editor + Section Tags
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Lirik (Kosongkan untuk Instrumental)", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "$combinedChars / 4096",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isOverLimit) StudioRose else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MusicPresets.lyricSectionTags.forEach { tag ->
                    AssistChip(
                        onClick = {
                            lyrics = if (lyrics.isBlank()) "$tag\n" else "$lyrics\n\n$tag\n"
                        },
                        label = { Text(tag, fontSize = 12.sp) }
                    )
                }
            }
            OutlinedTextField(
                value = lyrics,
                onValueChange = { lyrics = it },
                placeholder = { Text("[Verse 1]\nTulis lirik di sini...\n\n[Chorus]\n...") },
                minLines = 4,
                maxLines = 10,
                isError = isOverLimit,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Format & Duration Card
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
                Text("Format & Durasi", style = MaterialTheme.typography.titleMedium)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AudioFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = selectedFormat == fmt,
                            onClick = { audioFormatName = fmt.name },
                            label = { Text(fmt.label) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (autoDuration) "Durasi: Otomatis (model menentukan)"
                        else "Target Durasi: ${durationSlider.roundToInt()} detik",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Switch(checked = !autoDuration, onCheckedChange = { autoDuration = !it })
                }

                AnimatedVisibility(visible = !autoDuration) {
                    Slider(
                        value = durationSlider,
                        onValueChange = { durationSlider = it },
                        valueRange = 15f..300f,
                        steps = 18
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Buat Partitur ABC (--abc)", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Menyusun notasi melodi & chord ABC sebelum merender audio",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = generateAbc, onCheckedChange = { generateAbc = it })
                }
            }
        }

        // Expandable Pro / Kaggle Runtime Settings
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = StudioCyan)
                        Spacer(Modifier.width(8.dp))
                        Text("Opsi Pro & Runtime Kaggle GPU", style = MaterialTheme.typography.titleMedium)
                    }
                    TextButton(onClick = { showProOptions = !showProOptions }) {
                        Icon(
                            if (showProOptions) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null
                        )
                    }
                }

                AnimatedVisibility(visible = showProOptions) {
                    Column(
                        modifier = Modifier.padding(top = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Kaggle GPU Accelerator", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            KaggleAccelerator.entries.forEach { acc ->
                                FilterChip(
                                    selected = selectedAcc == acc,
                                    onClick = { acceleratorName = acc.name },
                                    label = { Text(acc.displayName) }
                                )
                            }
                        }

                        Text("Presisi Model LM", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrecisionMode.entries.forEach { prec ->
                                FilterChip(
                                    selected = selectedPrecision == prec,
                                    onClick = { precisionName = prec.name },
                                    label = { Text(prec.displayName) }
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = bpmText,
                                onValueChange = { bpmText = it.filter(Char::isDigit) },
                                label = { Text("BPM") },
                                placeholder = { Text("118") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = keyScale,
                                onValueChange = { keyScale = it },
                                label = { Text("Key / Scale") },
                                placeholder = { Text("C major") },
                                singleLine = true,
                                modifier = Modifier.weight(1.3f)
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = timeSigText,
                                onValueChange = { timeSigText = it.filter(Char::isDigit) },
                                label = { Text("Birama (3/4/6)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = language,
                                onValueChange = { language = it },
                                label = { Text("Bahasa (en/id/ja)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = seedText,
                                onValueChange = { seedText = it.filter(Char::isDigit) },
                                label = { Text("Seed") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Text(
                            "Looped Transformer Depth: $loopDepth pass (default 2)",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1, 2, 3).forEach { depth ->
                                FilterChip(
                                    selected = loopDepth == depth,
                                    onClick = { loopDepth = depth },
                                    label = { Text("$depth Pass") }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Mode Hemat VRAM (--staged)", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = stagedLowVram, onCheckedChange = { stagedLowVram = it })
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Render Sekaligus (--whole-song)", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = wholeSong, onCheckedChange = { wholeSong = it })
                        }

                        OutlinedTextField(
                            value = customSlug,
                            onValueChange = { customSlug = it },
                            label = { Text("Custom Kernel Slug (opsional)") },
                            placeholder = { Text("acemusic-project-1") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // Action Buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = { onShowScriptPreview(buildRequest()) },
                modifier = Modifier.height(52.dp)
            ) {
                Icon(Icons.Rounded.Code, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Skrip")
            }

            Button(
                onClick = { onSubmit(buildRequest()) },
                enabled = !isSubmitting && !isOverLimit,
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Mengirim ke Kaggle...", fontWeight = FontWeight.Bold)
                } else {
                    Icon(Icons.Rounded.RocketLaunch, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (settings.executionMode == ExecutionMode.LIVE_SERVER) {
                            "Kirim ke Live Server"
                        } else {
                            "Generate di Kaggle GPU"
                        },
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }

    if (previewScriptText != null) {
        AlertDialog(
            onDismissRequest = onDismissScriptPreview,
            title = { Text("Pratinjau Skrip Kaggle GPU") },
            text = {
                Column(
                    modifier = Modifier
                        .height(380.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = previewScriptText,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissScriptPreview) {
                    Text("Tutup")
                }
            }
        )
    }
}
