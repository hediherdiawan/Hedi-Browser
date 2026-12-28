package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Hd
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.DownloadEngineMode
import com.example.data.local.SiteShieldEntity
import com.example.engine.DetectedMedia
import com.example.engine.EncryptionType
import com.example.engine.ManifestProbeResult
import com.example.engine.MediaDetector
import com.example.engine.MediaKind
import com.example.engine.StreamType
import com.example.engine.StreamVariant

private enum class MediaSheetTab(val label: String) {
    ALL("Semua"),
    VIDEO("Video"),
    STREAMS("Stream"),
    AUDIO("Audio"),
    ENCRYPTED("Enkripsi/DRM"),
    OTHER("Lainnya")
}

/**
 * Floating Vidmate-style notification pill appearing above the bottom toolbar
 * whenever downloadable video/audio/stream media is detected on the webpage.
 */
@Composable
fun FloatingMediaNotification(
    visible: Boolean,
    mediaCount: Int,
    summaryText: String,
    onQuickDownloadClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible && mediaCount > 0,
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
        modifier = modifier
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)),
            shadowElevation = 12.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp)
                .testTag("floating_media_notification")
        ) {
            Row(
                modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    MediaRadarPulse(active = true, modifier = Modifier.size(40.dp))
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$mediaCount Media Terdeteksi",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1
                    )
                    Text(
                        text = summaryText.ifBlank { "Ketuk untuk pilih kualitas video/audio" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Button(
                    onClick = onQuickDownloadClick,
                    shape = RoundedCornerShape(18.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("quick_download_button")
                ) {
                    Text("Unduh", style = MaterialTheme.typography.labelLarge)
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Tutup notifikasi media",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetectedMediaSheet(
    items: List<DetectedMedia>,
    probedVariants: Map<String, ManifestProbeResult>,
    probingUrls: Set<String>,
    defaultThreads: Int,
    defaultEngineMode: DownloadEngineMode,
    onDismiss: () -> Unit,
    onRescan: () -> Unit,
    onProbeVariants: (DetectedMedia) -> Unit,
    onAddManualUrl: (String) -> Unit,
    onOpenEmbedTab: (String) -> Unit,
    onDownloadOne: (DetectedMedia, Int, DownloadEngineMode) -> Unit,
    onDownloadVariant: (DetectedMedia, StreamVariant, Int, DownloadEngineMode) -> Unit,
    onDownloadAll: (List<DetectedMedia>, Int, DownloadEngineMode) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current
    var selectedTab by remember { mutableStateOf(MediaSheetTab.ALL) }
    var threadCount by remember { mutableIntStateOf(defaultThreads) }
    var engineMode by remember { mutableStateOf(defaultEngineMode) }
    var showManualBar by remember { mutableStateOf(false) }
    var manualUrl by remember { mutableStateOf("") }
    var expandedUrls by remember { mutableStateOf(setOf<String>()) }

    val filtered = remember(items, selectedTab) {
        when (selectedTab) {
            MediaSheetTab.ALL -> items
            MediaSheetTab.VIDEO -> items.filter { it.kind == MediaKind.VIDEO && it.streamType != StreamType.DRM_PROTECTED }
            MediaSheetTab.STREAMS -> items.filter { it.isPlaylistOrManifest || it.streamType == StreamType.EMBED_IFRAME }
            MediaSheetTab.AUDIO -> items.filter { it.kind == MediaKind.AUDIO }
            MediaSheetTab.ENCRYPTED -> items.filter { it.isEncrypted || it.streamType == StreamType.DRM_PROTECTED }
            MediaSheetTab.OTHER -> items.filter { it.kind == MediaKind.DOCUMENT || it.kind == MediaKind.IMAGE }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Pemindai Media Vidmate (${items.size})",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "Video, Embed, HLS AES-128, DASH & Audio",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { showManualBar = !showManualBar }) {
                    Icon(Icons.Rounded.AddLink, contentDescription = "Tambah URL stream manual")
                }
                IconButton(onClick = onRescan) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Pindai ulang media")
                }
            }

            AnimatedVisibility(visible = showManualBar) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = manualUrl,
                        onValueChange = { manualUrl = it },
                        placeholder = { Text("Tempel URL video / .m3u8 / .mp3...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(
                        onClick = {
                            if (manualUrl.isNotBlank()) {
                                onAddManualUrl(manualUrl.trim())
                                manualUrl = ""
                                showManualBar = false
                            }
                        }
                    ) { Text("Cek") }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Download engine mode & thread selector
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                items(DownloadEngineMode.entries) { mode ->
                    FilterChip(
                        selected = engineMode == mode,
                        onClick = { engineMode = mode },
                        label = { Text(mode.shortLabel) }
                    )
                }
                if (engineMode == DownloadEngineMode.MULTI_THREAD_ACCELERATOR || items.any { it.isPlaylistOrManifest }) {
                    items(listOf(2, 4, 8)) { count ->
                        FilterChip(
                            selected = threadCount == count,
                            onClick = { threadCount = count },
                            leadingIcon = { Icon(Icons.Rounded.Bolt, null, Modifier.size(14.dp)) },
                            label = { Text("${count}x") }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Category filter tabs
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(MediaSheetTab.entries) { tab ->
                    val count = when (tab) {
                        MediaSheetTab.ALL -> items.size
                        MediaSheetTab.VIDEO -> items.count { it.kind == MediaKind.VIDEO && it.streamType != StreamType.DRM_PROTECTED }
                        MediaSheetTab.STREAMS -> items.count { it.isPlaylistOrManifest || it.streamType == StreamType.EMBED_IFRAME }
                        MediaSheetTab.AUDIO -> items.count { it.kind == MediaKind.AUDIO }
                        MediaSheetTab.ENCRYPTED -> items.count { it.isEncrypted || it.streamType == StreamType.DRM_PROTECTED }
                        MediaSheetTab.OTHER -> items.count { it.kind == MediaKind.DOCUMENT || it.kind == MediaKind.IMAGE }
                    }
                    if (count > 0 || tab == MediaSheetTab.ALL) {
                        FilterChip(
                            selected = selectedTab == tab,
                            onClick = { selectedTab = tab },
                            label = { Text("${tab.label} ($count)") }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Belum ada media pada kategori ini.\nPutar video terlebih dahulu lalu ketuk Pindai Ulang.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filtered, key = { it.url }) { media ->
                        val isExpanded = media.url in expandedUrls
                        val isProbing = media.url in probingUrls
                        val probeResult = probedVariants[media.url]

                        DetectedMediaCard(
                            media = media,
                            isExpanded = isExpanded,
                            isProbing = isProbing,
                            probeResult = probeResult,
                            onToggleExpand = {
                                if (!isExpanded) {
                                    expandedUrls = expandedUrls + media.url
                                    if (media.isPlaylistOrManifest && probeResult == null) {
                                        onProbeVariants(media)
                                    }
                                } else {
                                    expandedUrls = expandedUrls - media.url
                                }
                            },
                            onCopyUrl = {
                                clipboard.setText(AnnotatedString(media.url))
                                onShowMessage("URL media disalin")
                            },
                            onOpenEmbed = { onOpenEmbedTab(media.url) },
                            onDownloadDirect = { onDownloadOne(media, threadCount, engineMode) },
                            onDownloadVariant = { variant ->
                                onDownloadVariant(media, variant, threadCount, engineMode)
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                val downloadableCount = filtered.count { it.isDownloadable && it.streamType != StreamType.EMBED_IFRAME }
                if (downloadableCount > 0) {
                    Button(
                        onClick = { onDownloadAll(filtered, threadCount, engineMode) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(
                            if (engineMode == DownloadEngineMode.NATIVE_SYSTEM) Icons.Rounded.Download else Icons.Rounded.Bolt,
                            null
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Unduh Semua yang Siap ($downloadableCount)")
                    }
                }
            }
        }
    }
}

@Composable
private fun DetectedMediaCard(
    media: DetectedMedia,
    isExpanded: Boolean,
    isProbing: Boolean,
    probeResult: ManifestProbeResult?,
    onToggleExpand: () -> Unit,
    onCopyUrl: () -> Unit,
    onOpenEmbed: () -> Unit,
    onDownloadDirect: () -> Unit,
    onDownloadVariant: (StreamVariant) -> Unit
) {
    val isDrm = !media.isDownloadable || media.streamType == StreamType.DRM_PROTECTED
    val isAes = media.encryptionType == EncryptionType.AES_128_HLS

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (isDrm) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.28f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(
            1.dp,
            when {
                isDrm -> MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                isAes -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f)
                media.isPlaylistOrManifest -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (media.kind == MediaKind.IMAGE) {
                    AsyncImage(
                        model = media.url,
                        contentDescription = media.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.outlineVariant)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                when {
                                    isDrm -> MaterialTheme.colorScheme.errorContainer
                                    media.kind == MediaKind.AUDIO -> MaterialTheme.colorScheme.secondaryContainer
                                    else -> MaterialTheme.colorScheme.primaryContainer
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        val icon = when {
                            isDrm -> Icons.Rounded.Lock
                            media.streamType == StreamType.EMBED_IFRAME -> Icons.AutoMirrored.Rounded.OpenInNew
                            media.isPlaylistOrManifest -> Icons.Rounded.Hd
                            media.kind == MediaKind.VIDEO -> Icons.Rounded.Movie
                            media.kind == MediaKind.AUDIO -> Icons.Rounded.AudioFile
                            media.kind == MediaKind.DOCUMENT -> Icons.Rounded.Description
                            else -> Icons.Rounded.Image
                        }
                        val tint = when {
                            isDrm -> MaterialTheme.colorScheme.error
                            media.kind == MediaKind.AUDIO -> MaterialTheme.colorScheme.secondary
                            else -> MaterialTheme.colorScheme.primary
                        }
                        Icon(icon, null, tint = tint)
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (media.isPlaylistOrManifest || media.streamType == StreamType.EMBED_IFRAME || isDrm)
                            media.title else media.fileName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MiniBadge(
                            text = media.extensionBadge,
                            isError = isDrm,
                            isHighlight = media.isPlaylistOrManifest
                        )
                        if (isAes) {
                            MiniBadge(text = "AES-128", isHighlight = true)
                        } else if (isDrm) {
                            MiniBadge(text = media.encryptionType.label.ifBlank { "DRM" }, isError = true)
                        }
                        if (media.resolution.isNotBlank() && !isDrm) {
                            Text(
                                text = media.resolution,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (media.durationSec > 0) {
                            Text(
                                text = "· ${MediaDetector.formatDuration(media.durationSec)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (!isDrm) {
                    IconButton(onClick = onCopyUrl) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Salin URL", modifier = Modifier.size(18.dp))
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            when {
                isDrm -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Lock, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Dilindungi ${media.encryptionType.label.ifBlank { "DRM hardware" }} (Widevine/PlayReady/FairPlay). Sistem DRM tidak dapat didekripsi. Hanya HLS AES-128 non-DRM yang dapat diunduh.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
                media.streamType == StreamType.EMBED_IFRAME -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = onOpenEmbed,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Buka Embed & Pindai Video")
                        }
                    }
                }
                media.isPlaylistOrManifest -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onToggleExpand,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Tune, null, Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isExpanded) "Tutup Kualitas" else "Pilih Kualitas")
                        }
                        FilledTonalButton(
                            onClick = onDownloadDirect,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Download, null, Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Terbaik")
                        }
                    }
                }
                else -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        FilledTonalButton(
                            onClick = onDownloadDirect,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Download, null, Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (media.kind == MediaKind.AUDIO) "Unduh Audio" else "Unduh")
                        }
                    }
                }
            }

            // Expandable Vidmate-style quality variants list
            AnimatedVisibility(visible = isExpanded && media.isPlaylistOrManifest) {
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(8.dp))
                    when {
                        isProbing -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text("Menganalisis resolusi, audio & enkripsi...", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        probeResult != null -> {
                            if (probeResult.message.isNotBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (probeResult.encryption == EncryptionType.AES_128_HLS) Icons.Rounded.LockOpen
                                        else if (!probeResult.encryption.isDownloadable) Icons.Rounded.Lock
                                        else Icons.Rounded.Hd,
                                        contentDescription = null,
                                        tint = if (!probeResult.encryption.isDownloadable) MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = probeResult.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (!probeResult.encryption.isDownloadable) MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                            }
                            probeResult.variants.forEach { variant ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 3.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = if (variant.isAudioOnly) Icons.Rounded.AudioFile else Icons.Rounded.Movie,
                                            contentDescription = null,
                                            tint = if (variant.isAudioOnly) MaterialTheme.colorScheme.secondary
                                            else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = variant.label,
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val meta = buildList {
                                                if (variant.bitrateLabel.isNotBlank()) add(variant.bitrateLabel)
                                                if (variant.estimatedSizeBytes > 0) add("~${MediaDetector.formatBytes(variant.estimatedSizeBytes)}")
                                                if (variant.encryption == EncryptionType.AES_128_HLS) add("AES-128")
                                            }.joinToString(" · ")
                                            if (meta.isNotBlank()) {
                                                Text(
                                                    text = meta,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        if (variant.encryption.isDownloadable) {
                                            FilledTonalButton(
                                                onClick = { onDownloadVariant(variant) },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                            ) {
                                                Text("Unduh", style = MaterialTheme.typography.labelMedium)
                                            }
                                        } else {
                                            Icon(Icons.Rounded.Lock, contentDescription = "DRM", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniBadge(
    text: String,
    isError: Boolean = false,
    isHighlight: Boolean = false
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = when {
            isError -> MaterialTheme.colorScheme.errorContainer
            isHighlight -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surface
        }
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = when {
                isError -> MaterialTheme.colorScheme.error
                isHighlight -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShieldsBottomSheet(
    host: String,
    blockedOnPage: Int,
    totalActiveRules: Int,
    shield: SiteShieldEntity,
    onUpdate: (SiteShieldEntity) -> Unit,
    onOpenFilterManager: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(
                            if (shield.shieldsEnabled) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = if (shield.shieldsEnabled) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Perisai Titanium + Brave", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = host.ifBlank { "Perlindungan Global · $totalActiveRules aturan" },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = shield.shieldsEnabled,
                    onCheckedChange = { onUpdate(shield.copy(shieldsEnabled = it)) },
                    modifier = Modifier.testTag("shields_master_switch")
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = blockedOnPage.toString(),
                        style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column {
                        Text("Iklan & Pelacak Diblokir", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (shield.shieldsEnabled) "$totalActiveRules aturan filter Titanium + Brave aktif"
                            else "Perisai dimatikan untuk situs ini",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            ShieldToggleRow(
                title = "Blokir Iklan & Pelacak",
                subtitle = "Filter Titanium Core + EasyList/EasyPrivacy + ABPindo",
                checked = shield.blockAds && shield.shieldsEnabled,
                enabled = shield.shieldsEnabled,
                onCheckedChange = { onUpdate(shield.copy(blockAds = it)) }
            )
            ShieldToggleRow(
                title = "Paksa Koneksi HTTPS",
                subtitle = "Tingkatkan HTTP menjadi HTTPS terenkripsi",
                checked = shield.upgradeHttps && shield.shieldsEnabled,
                enabled = shield.shieldsEnabled,
                onCheckedChange = { onUpdate(shield.copy(upgradeHttps = it)) }
            )
            ShieldToggleRow(
                title = "Blokir Skrip Pihak Ketiga",
                subtitle = "Mode ketat untuk menghemat CPU & data",
                checked = shield.blockScripts && shield.shieldsEnabled,
                enabled = shield.shieldsEnabled,
                onCheckedChange = { onUpdate(shield.copy(blockScripts = it)) }
            )
            ShieldToggleRow(
                title = "Blokir Cookie Pihak Ketiga",
                subtitle = "Cegah pelacakan lintas situs",
                checked = shield.blockThirdPartyCookies && shield.shieldsEnabled,
                enabled = shield.shieldsEnabled,
                onCheckedChange = { onUpdate(shield.copy(blockThirdPartyCookies = it)) }
            )

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedButton(
                onClick = {
                    onDismiss()
                    onOpenFilterManager()
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.FilterList, null, Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Kelola Daftar Filter Titanium + Brave")
            }
        }
    }
}

@Composable
private fun ShieldToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = if (enabled) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}
