package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.R
import com.example.data.local.DownloadEngineMode
import com.example.data.local.DownloadEntity
import com.example.data.local.DownloadStatus
import com.example.engine.LiveDownloadMetrics
import com.example.engine.LiveStreamStatus
import com.example.engine.MediaDetector
import com.example.engine.NativeDownloadItem
import java.io.File

private enum class DownloadFilter(val label: String) {
    ALL("Semua"),
    NATIVE("Native"),
    ACTIVE("Aktif"),
    COMPLETED("Selesai"),
    PAUSED("Dijeda")
}

@Composable
fun DownloadsScreen(
    downloads: List<DownloadEntity>,
    nativeDownloads: List<NativeDownloadItem>,
    liveMetrics: Map<String, LiveDownloadMetrics>,
    streamStatuses: Map<String, LiveStreamStatus>,
    aggregateSpeed: Long,
    speedSparkline: List<Long>,
    defaultThreads: Int,
    defaultEngineMode: DownloadEngineMode,
    onAddManualDownload: (url: String, fileName: String, threads: Int, engineMode: DownloadEngineMode) -> Unit,
    onPause: (String) -> Unit,
    onResume: (DownloadEntity) -> Unit,
    onDelete: (DownloadEntity) -> Unit,
    onRemoveNative: (Long) -> Unit,
    onGetNativeUri: (Long) -> android.net.Uri?,
    onClearCompleted: () -> Unit,
    onExportPublic: (DownloadEntity) -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    var filter by remember { mutableStateOf(DownloadFilter.ALL) }
    var showAddDialog by remember { mutableStateOf(false) }

    val filteredNative = remember(nativeDownloads, filter) {
        nativeDownloads.filter { n ->
            when (filter) {
                DownloadFilter.ALL, DownloadFilter.NATIVE -> true
                DownloadFilter.ACTIVE -> n.isActive
                DownloadFilter.COMPLETED -> n.isCompleted
                DownloadFilter.PAUSED -> n.isFailed
            }
        }
    }

    val filteredAccel = remember(downloads, filter) {
        if (filter == DownloadFilter.NATIVE) emptyList()
        else downloads.filter { d ->
            when (filter) {
                DownloadFilter.ALL -> true
                DownloadFilter.NATIVE -> false
                DownloadFilter.ACTIVE -> d.status == DownloadStatus.DOWNLOADING.name ||
                    d.status == DownloadStatus.QUEUED.name || d.status == DownloadStatus.PROBING.name
                DownloadFilter.COMPLETED -> d.status == DownloadStatus.COMPLETED.name
                DownloadFilter.PAUSED -> d.status == DownloadStatus.PAUSED.name || d.status == DownloadStatus.FAILED.name
            }
        }
    }

    val activeCount = downloads.count {
        it.status == DownloadStatus.DOWNLOADING.name || it.status == DownloadStatus.PROBING.name
    } + nativeDownloads.count { it.isActive }
    val completedTotalBytes = downloads.filter { it.status == DownloadStatus.COMPLETED.name }.sumOf { it.downloadedBytes } +
        nativeDownloads.filter { it.isCompleted }.sumOf { it.bytesDownloaded }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Pengelola Unduhan", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = if (activeCount > 0) "$activeCount aktif · ${MediaDetector.formatSpeed(aggregateSpeed)}"
                            else "${downloads.size + nativeDownloads.size} file · ${MediaDetector.formatBytes(completedTotalBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (downloads.any { it.status == DownloadStatus.COMPLETED.name }) {
                        IconButton(onClick = onClearCompleted) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = "Bersihkan selesai")
                        }
                    }
                }
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("add_download_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Tambah URL unduhan")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Live Telemetry Speed Graph Card
            item {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Bolt, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "NATIVE SISTEM + AKSELERATOR",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = MediaDetector.formatSpeed(aggregateSpeed),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        SpeedSparkline(
                            samples = speedSparkline,
                            lineColor = MaterialTheme.colorScheme.primary,
                            fillColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                        )
                    }
                }
            }

            // Filter Chips
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(DownloadFilter.entries) { f ->
                        FilterChip(
                            selected = filter == f,
                            onClick = { filter = f },
                            label = { Text(f.label) }
                        )
                    }
                }
            }

            if (filteredNative.isEmpty() && filteredAccel.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Rounded.Download,
                                null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                "Belum ada unduhan di sini",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                "Unduhan default memakai Native DownloadManager (Download/HediBrowser)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                // Native system DownloadManager items
                items(filteredNative, key = { "native_${it.id}" }) { item ->
                    NativeDownloadCard(
                        item = item,
                        onOpen = {
                            val uri = onGetNativeUri(item.id)
                            if (uri != null) {
                                runCatching {
                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(uri, item.mimeType.ifBlank { "*/*" })
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(intent)
                                }.onFailure {
                                    onShowMessage("Tidak ada aplikasi untuk membuka file ini")
                                }
                            } else {
                                onShowMessage("File belum tersedia")
                            }
                        },
                        onRemove = { onRemoveNative(item.id) }
                    )
                }

                // Multi-thread accelerator items
                items(filteredAccel, key = { "accel_${it.id}" }) { entity ->
                    val metrics = liveMetrics[entity.id]
                    val streamInfo = streamStatuses[entity.id]
                    DownloadItemCard(
                        entity = entity,
                        metrics = metrics,
                        streamInfo = streamInfo,
                        onPause = { onPause(entity.id) },
                        onResume = { onResume(entity) },
                        onDelete = { onDelete(entity) },
                        onExportPublic = { onExportPublic(entity) },
                        onOpenFile = {
                            runCatching {
                                val file = File(entity.localPath)
                                require(file.exists()) { "File tidak ditemukan" }
                                val uri = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    file
                                )
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(uri, entity.mimeType.ifBlank { "*/*" })
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(intent)
                            }.onFailure {
                                onShowMessage("Tidak ada aplikasi untuk membuka file ini")
                            }
                        }
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        var url by remember { mutableStateOf("") }
        var fileName by remember { mutableStateOf("") }
        var threads by remember { mutableIntStateOf(defaultThreads) }
        var engineMode by remember { mutableStateOf(defaultEngineMode) }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Tambah Unduhan Baru") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("URL File (https://...)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = fileName,
                        onValueChange = { fileName = it },
                        label = { Text("Nama File (opsional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Mesin Unduhan", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DownloadEngineMode.entries.forEach { mode ->
                            FilterChip(
                                selected = engineMode == mode,
                                onClick = { engineMode = mode },
                                label = { Text(mode.shortLabel) }
                            )
                        }
                    }
                    if (engineMode == DownloadEngineMode.MULTI_THREAD_ACCELERATOR) {
                        Text("Jumlah Thread Akselerator", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(1, 2, 4, 8).forEach { count ->
                                FilterChip(
                                    selected = threads == count,
                                    onClick = { threads = count },
                                    label = { Text("${count}x") }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (url.isNotBlank()) {
                        onAddManualDownload(url.trim(), fileName.trim(), threads, engineMode)
                        showAddDialog = false
                    }
                }) { Text("Unduh") }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Batal") }
            }
        )
    }
}

@Composable
private fun NativeDownloadCard(
    item: NativeDownloadItem,
    onOpen: () -> Unit,
    onRemove: () -> Unit
) {
    val progress = if (item.bytesTotal > 0) {
        (item.bytesDownloaded.toFloat() / item.bytesTotal.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (item.isActive) MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = when {
                        item.isCompleted -> Icons.Rounded.CheckCircle
                        item.isFailed -> Icons.Rounded.ErrorOutline
                        else -> Icons.Rounded.Download
                    },
                    contentDescription = null,
                    tint = when {
                        item.isCompleted -> MaterialTheme.colorScheme.primary
                        item.isFailed -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.secondary
                    },
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${item.statusLabel} · ${MediaDetector.formatBytes(item.bytesDownloaded)}" +
                            if (item.bytesTotal > 0) " / ${MediaDetector.formatBytes(item.bytesTotal)}" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (item.isFailed) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = "NATIVE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            if (item.isActive) {
                Spacer(modifier = Modifier.height(10.dp))
                if (item.bytesTotal > 0) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (item.isCompleted) {
                    IconButton(onClick = onOpen) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = stringResource(R.string.cd_open_file))
                    }
                }
                IconButton(onClick = onRemove) {
                    Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.cd_delete))
                }
            }
        }
    }
}

@Composable
private fun DownloadItemCard(
    entity: DownloadEntity,
    metrics: LiveDownloadMetrics?,
    streamInfo: LiveStreamStatus?,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
    onExportPublic: () -> Unit,
    onOpenFile: () -> Unit
) {
    val status = DownloadStatus.entries.firstOrNull { it.name == entity.status } ?: DownloadStatus.QUEUED
    val downloaded = metrics?.downloadedBytes ?: entity.downloadedBytes
    val total = metrics?.totalBytes ?: entity.totalBytes
    val speed = metrics?.speedBytesPerSec ?: 0L
    val progress = if (streamInfo != null && streamInfo.totalSegments > 0) {
        (streamInfo.completedSegments.toFloat() / streamInfo.totalSegments.toFloat()).coerceIn(0f, 1f)
    } else if (total > 0) {
        (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (status == DownloadStatus.DOWNLOADING) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
            else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val icon = when (status) {
                    DownloadStatus.COMPLETED -> Icons.Rounded.CheckCircle
                    DownloadStatus.FAILED -> Icons.Rounded.ErrorOutline
                    else -> Icons.Rounded.Bolt
                }
                val iconTint = when (status) {
                    DownloadStatus.COMPLETED -> MaterialTheme.colorScheme.primary
                    DownloadStatus.FAILED -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.secondary
                }
                Icon(icon, null, tint = iconTint, modifier = Modifier.size(22.dp))
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entity.fileName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val metaText = when (status) {
                        DownloadStatus.DOWNLOADING -> {
                            if (streamInfo != null) {
                                "${streamInfo.label} · ${MediaDetector.formatBytes(downloaded)} · ${MediaDetector.formatSpeed(speed)}"
                            } else {
                                val eta = MediaDetector.formatEta((total - downloaded).coerceAtLeast(0L), speed)
                                "${MediaDetector.formatBytes(downloaded)} / ${MediaDetector.formatBytes(total)} · ${MediaDetector.formatSpeed(speed)} · ETA $eta"
                            }
                        }
                        DownloadStatus.COMPLETED -> "Selesai · ${MediaDetector.formatBytes(downloaded)}"
                        DownloadStatus.PAUSED -> "Dijeda · ${MediaDetector.formatBytes(downloaded)} / ${MediaDetector.formatBytes(total)}"
                        DownloadStatus.FAILED -> entity.errorMessage.ifBlank { "Gagal mengunduh" }
                        DownloadStatus.PROBING -> "Memeriksa manifest / dukungan akselerator..."
                        DownloadStatus.QUEUED -> "Menunggu antrean..."
                    }
                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (status == DownloadStatus.FAILED) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                ) {
                    Text(
                        text = if (entity.supportsRange) "${entity.threadCount}x" else "1x",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            if (status == DownloadStatus.DOWNLOADING || status == DownloadStatus.PAUSED || status == DownloadStatus.PROBING) {
                Spacer(modifier = Modifier.height(10.dp))
                if (total > 0) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                }

                val threadBars = metrics?.threadProgress
                if (!threadBars.isNullOrEmpty() && threadBars.size > 1) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        threadBars.forEach { tp ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(tp.coerceIn(0f, 1f))
                                        .height(5.dp)
                                        .background(MaterialTheme.colorScheme.secondary)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "${threadBars.size} segmen paralel aktif",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (status) {
                    DownloadStatus.DOWNLOADING, DownloadStatus.PROBING -> {
                        IconButton(onClick = onPause) {
                            Icon(Icons.Rounded.Pause, contentDescription = stringResource(R.string.cd_pause))
                        }
                    }
                    DownloadStatus.PAUSED, DownloadStatus.FAILED -> {
                        IconButton(onClick = onResume) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.cd_resume))
                        }
                    }
                    DownloadStatus.COMPLETED -> {
                        IconButton(onClick = onExportPublic) {
                            Icon(Icons.Rounded.SaveAlt, contentDescription = "Simpan ke Unduhan publik")
                        }
                        IconButton(onClick = onOpenFile) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = stringResource(R.string.cd_open_file))
                        }
                    }
                    DownloadStatus.QUEUED -> {}
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.cd_delete))
                }
            }
        }
    }
}

@Composable
private fun SpeedSparkline(
    samples: List<Long>,
    lineColor: Color,
    fillColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val maxVal = (samples.maxOrNull() ?: 1L).coerceAtLeast(10_240L).toFloat()
        val w = size.width
        val h = size.height
        val count = samples.size.coerceAtLeast(2)
        val step = w / (count - 1)

        drawLine(
            color = lineColor.copy(alpha = 0.14f),
            start = Offset(0f, h - 1f),
            end = Offset(w, h - 1f),
            strokeWidth = 1.dp.toPx()
        )
        drawLine(
            color = lineColor.copy(alpha = 0.08f),
            start = Offset(0f, h / 2f),
            end = Offset(w, h / 2f),
            strokeWidth = 1.dp.toPx()
        )

        val linePath = Path()
        val fillPath = Path()
        samples.forEachIndexed { idx, value ->
            val x = idx * step
            val y = h - ((value.toFloat() / maxVal).coerceIn(0f, 1f) * (h - 6.dp.toPx())) - 2.dp.toPx()
            if (idx == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, h)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(w, h)
        fillPath.close()

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(listOf(fillColor, Color.Transparent))
        )
        drawPath(
            path = linePath,
            color = lineColor,
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}
