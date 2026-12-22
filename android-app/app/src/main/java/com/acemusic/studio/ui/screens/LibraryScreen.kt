package com.acemusic.studio.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.acemusic.studio.data.MusicJob
import com.acemusic.studio.player.AudioPlayerState
import com.acemusic.studio.ui.theme.StudioAmber
import com.acemusic.studio.ui.theme.StudioCyan
import com.acemusic.studio.ui.theme.StudioSurfaceHigh
import java.io.File

@Composable
fun LibraryScreen(
    jobs: List<MusicJob>,
    playerState: AudioPlayerState,
    onPlayOrToggle: (MusicJob) -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleLoop: () -> Unit
) {
    val context = LocalContext.current
    val downloadedSongs = remember(jobs) {
        jobs.filter { !it.localAudioPath.isNullOrBlank() && File(it.localAudioPath).exists() }
    }
    var abcScorePreview by remember { mutableStateOf<Pair<String, String>?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text("Library Audio", style = MaterialTheme.typography.headlineSmall)
        Text(
            "${downloadedSongs.size} lagu tersimpan di perangkat",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(12.dp))

        if (playerState.activeJobId != null) {
            ActivePlayerCard(
                playerState = playerState,
                onTogglePlay = {
                    downloadedSongs.firstOrNull { it.id == playerState.activeJobId }?.let(onPlayOrToggle)
                },
                onSeekTo = onSeekTo,
                onToggleLoop = onToggleLoop
            )
            Spacer(Modifier.height(12.dp))
        }

        if (downloadedSongs.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Rounded.LibraryMusic,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Belum ada audio terunduh.\nSelesaikan job di Kaggle lalu tekan 'Unduh Output' di tab Monitor.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(downloadedSongs, key = { it.id }) { song ->
                    val isCurrent = playerState.activeJobId == song.id
                    val isPlaying = isCurrent && playerState.isPlaying

                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (isCurrent) StudioSurfaceHigh else MaterialTheme.colorScheme.surface
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { onPlayOrToggle(song) },
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(StudioAmber)
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    tint = MaterialTheme.colorScheme.onPrimary
                                )
                            }

                            Spacer(Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = song.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val metaParts = buildList {
                                    add(song.audioFormat.label)
                                    song.bpm?.let { add("$it BPM") }
                                    song.keyScale?.let { add(it) }
                                    song.durationSeconds?.let { add("${it}s") }
                                }
                                Text(
                                    text = metaParts.joinToString(" • "),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = StudioCyan
                                )
                            }

                            if (!song.localAbcScorePath.isNullOrBlank() && File(song.localAbcScorePath).exists()) {
                                IconButton(
                                    onClick = {
                                        val text = runCatching { File(song.localAbcScorePath).readText() }
                                            .getOrDefault("Gagal membaca partitur ABC.")
                                        abcScorePreview = song.title to text
                                    }
                                ) {
                                    Icon(Icons.Rounded.Description, contentDescription = "Partitur ABC")
                                }
                            }

                            IconButton(
                                onClick = {
                                    val file = File(song.localAudioPath ?: return@IconButton)
                                    if (file.exists()) {
                                        val uri = FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            file
                                        )
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = song.audioFormat.mimeType
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            putExtra(Intent.EXTRA_SUBJECT, song.title)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(shareIntent, "Bagikan ${song.title}"))
                                    }
                                }
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = "Bagikan Audio")
                            }
                        }
                    }
                }
            }
        }
    }

    abcScorePreview?.let { (title, abcContent) ->
        AlertDialog(
            onDismissRequest = { abcScorePreview = null },
            title = { Text("Partitur ABC: $title") },
            text = {
                Column(
                    modifier = Modifier
                        .height(340.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = abcContent,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { abcScorePreview = null }) {
                    Text("Tutup")
                }
            }
        )
    }
}

@Composable
private fun ActivePlayerCard(
    playerState: AudioPlayerState,
    onTogglePlay: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleLoop: () -> Unit
) {
    val maxDuration = playerState.durationMs.coerceAtLeast(1L)
    Card(
        colors = CardDefaults.cardColors(containerColor = StudioSurfaceHigh),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Sedang Diputar",
                        style = MaterialTheme.typography.labelMedium,
                        color = StudioAmber
                    )
                    Text(
                        text = playerState.activeTitle,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onToggleLoop) {
                    Icon(
                        Icons.Rounded.Repeat,
                        contentDescription = "Loop",
                        tint = if (playerState.isLooping) StudioAmber else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onTogglePlay) {
                    Icon(
                        if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = "Play/Pause",
                        tint = StudioAmber
                    )
                }
            }

            Slider(
                value = playerState.positionMs.coerceIn(0L, maxDuration).toFloat(),
                onValueChange = { onSeekTo(it.toLong()) },
                valueRange = 0f..maxDuration.toFloat()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(formatMillis(playerState.positionMs), style = MaterialTheme.typography.labelMedium)
                Text(formatMillis(playerState.durationMs), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

private fun formatMillis(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSeconds / 60
    val secs = totalSeconds % 60
    return "%d:%02d".format(mins, secs)
}
