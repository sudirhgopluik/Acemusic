package com.acemusic.studio.ui.screens

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.acemusic.studio.data.JobStatus
import com.acemusic.studio.data.LiveServerStatus
import com.acemusic.studio.data.MusicJob
import com.acemusic.studio.ui.components.LiveServerControlCard
import com.acemusic.studio.ui.theme.StudioAmber
import com.acemusic.studio.ui.theme.StudioCyan
import com.acemusic.studio.ui.theme.StudioEmerald
import com.acemusic.studio.ui.theme.StudioRose
import com.acemusic.studio.ui.theme.StudioSurfaceHigh
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun JobsScreen(
    jobs: List<MusicJob>,
    liveServerStatus: LiveServerStatus,
    isLiveServerBusy: Boolean,
    idleTimeoutMinutes: Int,
    refreshingIds: Set<String>,
    downloadingIds: Set<String>,
    autoPollingEnabled: Boolean,
    onToggleAutoPolling: (Boolean) -> Unit,
    onStartLiveServer: () -> Unit,
    onStopLiveServer: () -> Unit,
    onRefreshLiveServer: () -> Unit,
    onRefreshStatus: (MusicJob) -> Unit,
    onDownloadOutput: (MusicJob) -> Unit,
    onPlaySong: (MusicJob) -> Unit,
    onDeleteJob: (MusicJob) -> Unit
) {
    val context = LocalContext.current
    var logDialogJob by remember { mutableStateOf<MusicJob?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("Monitor Kaggle GPU", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "${jobs.size} riwayat lagu",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Auto-poll", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.width(6.dp))
                Switch(checked = autoPollingEnabled, onCheckedChange = onToggleAutoPolling)
            }
        }

        Spacer(Modifier.height(10.dp))

        LiveServerControlCard(
            status = liveServerStatus,
            isBusy = isLiveServerBusy,
            idleTimeoutMinutes = idleTimeoutMinutes,
            onStartServer = onStartLiveServer,
            onStopServer = onStopLiveServer,
            onRefreshStatus = onRefreshLiveServer
        )

        Spacer(Modifier.height(12.dp))

        if (jobs.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Belum ada job Kaggle.\nBuat lagu pertamamu di tab Studio!",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(jobs, key = { it.id }) { job ->
                    JobCard(
                        job = job,
                        isRefreshing = job.id in refreshingIds,
                        isDownloading = job.id in downloadingIds,
                        onRefresh = { onRefreshStatus(job) },
                        onDownload = { onDownloadOutput(job) },
                        onPlay = { onPlaySong(job) },
                        onViewLogs = { logDialogJob = job },
                        onOpenKaggle = {
                            if (job.kernelUrl.isNotBlank()) {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(job.kernelUrl))
                                context.startActivity(intent)
                            }
                        },
                        onDelete = { onDeleteJob(job) }
                    )
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }

    logDialogJob?.let { job ->
        AlertDialog(
            onDismissRequest = { logDialogJob = null },
            title = { Text("Log Kernel: ${job.title}") },
            text = {
                Column(
                    modifier = Modifier
                        .height(360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = job.lastLogPreview
                            ?: job.failureMessage
                            ?: "Belum ada log tersimpan. Tekan 'Unduh Output / Log' setelah kernel selesai.",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { logDialogJob = null }) {
                    Text("Tutup")
                }
            }
        )
    }
}

@Composable
private fun JobCard(
    job: MusicJob,
    isRefreshing: Boolean,
    isDownloading: Boolean,
    onRefresh: () -> Unit,
    onDownload: () -> Unit,
    onPlay: () -> Unit,
    onViewLogs: () -> Unit,
    onOpenKaggle: () -> Unit,
    onDelete: () -> Unit
) {
    val badgeColor = when (job.status) {
        JobStatus.COMPLETE -> StudioEmerald
        JobStatus.RUNNING -> StudioCyan
        JobStatus.QUEUED -> StudioAmber
        JobStatus.ERROR, JobStatus.CANCELLED -> StudioRose
        JobStatus.UNKNOWN -> Color.Gray
    }
    val formatter = remember { SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = job.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (job.isLiveServerJob) {
                            "LIVE QUEUE • ${job.id} • ${job.accelerator}"
                        } else {
                            "BATCH • ${job.kernelRef} • ${job.accelerator}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(badgeColor.copy(alpha = 0.18f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = job.status.name,
                        color = badgeColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
            }

            Text(
                text = job.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (!job.failureMessage.isNullOrBlank()) {
                Text(
                    text = "Error: ${job.failureMessage}",
                    style = MaterialTheme.typography.labelMedium,
                    color = StudioRose,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Text(
                text = "Dibuat: ${formatter.format(Date(job.createdAtMillis))} • Format: ${job.audioFormat.label}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onRefresh,
                    enabled = !isRefreshing,
                    modifier = Modifier.weight(1f)
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("Cek Status")
                }

                if (job.localAudioPath != null) {
                    Button(
                        onClick = onPlay,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Putar")
                    }
                } else {
                    Button(
                        onClick = onDownload,
                        enabled = !isDownloading,
                        modifier = Modifier.weight(1f)
                    ) {
                        if (isDownloading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("Unduh Output")
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(StudioSurfaceHigh)
                    .padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onViewLogs) {
                    Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Log", fontSize = 12.sp)
                }
                TextButton(onClick = onOpenKaggle) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Kaggle Web", fontSize = 12.sp)
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "Hapus",
                        tint = StudioRose,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
