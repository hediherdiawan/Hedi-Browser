package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.BrowserSettings
import com.example.data.local.DownloadEngineMode
import com.example.data.local.SearchEngine
import com.example.data.local.ThemeMode
import com.example.engine.InstalledChromiumInfo

@Composable
fun SettingsScreen(
    settings: BrowserSettings,
    chromiumInfo: InstalledChromiumInfo,
    totalActiveFilterRules: Int,
    onSearchEngineChange: (SearchEngine) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDownloadEngineModeChange: (DownloadEngineMode) -> Unit,
    onDefaultThreadsChange: (Int) -> Unit,
    onGlobalBlockAdsChange: (Boolean) -> Unit,
    onGlobalUpgradeHttpsChange: (Boolean) -> Unit,
    onGlobalBlockScriptsChange: (Boolean) -> Unit,
    onGlobalBlock3pCookiesChange: (Boolean) -> Unit,
    onTitaniumAntiFingerprintChange: (Boolean) -> Unit,
    onMediaAutoNotifyChange: (Boolean) -> Unit,
    onOpenFilterManager: () -> Unit,
    onClearCache: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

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
                    Text("Pengaturan", style = MaterialTheme.typography.titleLarge)
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Branding header
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_hedi_logo),
                            contentDescription = stringResource(R.string.cd_hedi_logo),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(16.dp))
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column {
                            Text("Hedi Browser", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "${chromiumInfo.shortEngineLabel} · Filter Titanium + Brave",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Honest Chromium / Titanium Runtime Info
            item {
                SettingsSectionCard(icon = Icons.Rounded.Memory, title = "Mesin Rendering & Status Chromium") {
                    Text(
                        text = "Runtime aktif: ${chromiumInfo.shortEngineLabel}\nPaket sistem: ${chromiumInfo.webViewPackage}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Biner mandiri Chromium/Titanium tidak dapat disematkan lewat Gradle standar (membutuhkan kompilasi C++ chromium/src). Di dalam app, Hedi menggunakan runtime Chromium sistem + Custom Tabs agar Anda dapat membuka situs langsung di browser Chromium/Brave/Titanium perangkat.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (chromiumInfo.availableBrowsers.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Terdeteksi di perangkat: ${chromiumInfo.availableBrowsers.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }

            // Titanium + Brave Filter Lists shortcut
            item {
                SettingsSectionCard(icon = Icons.Rounded.FilterList, title = "Filter Titanium + Daftar Brave") {
                    Text(
                        text = "$totalActiveFilterRules aturan aktif (Titanium Core, EasyList, EasyPrivacy, Cookie Popups, ABPindo)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    FilledTonalButton(
                        onClick = onOpenFilterManager,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.FilterList, null, Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Kelola & Perbarui Daftar Filter")
                    }
                }
            }

            // Download Engine mode selector (Native DownloadManager vs Accelerator)
            item {
                SettingsSectionCard(icon = Icons.Rounded.Bolt, title = "Mesin Unduhan") {
                    Text(
                        "Pilih Native Sistem (DownloadManager Android — setara pipeline native OS) atau Akselerator OkHttp Multi-Thread.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(DownloadEngineMode.entries) { mode ->
                            FilterChip(
                                selected = settings.downloadEngineMode == mode,
                                onClick = { onDownloadEngineModeChange(mode) },
                                label = { Text(mode.shortLabel) }
                            )
                        }
                    }
                    if (settings.downloadEngineMode == DownloadEngineMode.MULTI_THREAD_ACCELERATOR) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1, 2, 4, 8).forEach { count ->
                                FilterChip(
                                    selected = settings.defaultThreads == count,
                                    onClick = { onDefaultThreadsChange(count) },
                                    label = { Text("${count}x") }
                                )
                            }
                        }
                    }
                }
            }

            // Search engine
            item {
                SettingsSectionCard(icon = Icons.Rounded.Search, title = "Mesin Pencari Default") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(SearchEngine.entries) { engine ->
                            FilterChip(
                                selected = settings.searchEngine == engine,
                                onClick = { onSearchEngineChange(engine) },
                                label = { Text(engine.label) }
                            )
                        }
                    }
                }
            }

            // Theme
            item {
                SettingsSectionCard(icon = Icons.Rounded.Palette, title = "Tampilan & Tema") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(ThemeMode.entries) { mode ->
                            FilterChip(
                                selected = settings.themeMode == mode,
                                onClick = { onThemeModeChange(mode) },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                }
            }

            // Shields & Titanium Hardening
            item {
                SettingsSectionCard(icon = Icons.Rounded.Shield, title = "Perisai Titanium + Brave (Global)") {
                    SettingSwitchRow(
                        label = "Blokir Iklan & Pelacak",
                        checked = settings.globalBlockAds,
                        onCheckedChange = onGlobalBlockAdsChange
                    )
                    SettingSwitchRow(
                        label = "Hardening Anti-Fingerprinting Titanium",
                        checked = settings.titaniumAntiFingerprint,
                        onCheckedChange = onTitaniumAntiFingerprintChange
                    )
                    SettingSwitchRow(
                        label = "Paksa Koneksi HTTPS",
                        checked = settings.globalUpgradeHttps,
                        onCheckedChange = onGlobalUpgradeHttpsChange
                    )
                    SettingSwitchRow(
                        label = "Blokir Skrip Pihak Ketiga",
                        checked = settings.globalBlockScripts,
                        onCheckedChange = onGlobalBlockScriptsChange
                    )
                    SettingSwitchRow(
                        label = "Blokir Cookie Pihak Ketiga",
                        checked = settings.globalBlockThirdPartyCookies,
                        onCheckedChange = onGlobalBlock3pCookiesChange
                    )
                }
            }

            // Media Detection notifications
            item {
                SettingsSectionCard(icon = Icons.Rounded.Notifications, title = "Notifikasi Deteksi Media") {
                    SettingSwitchRow(
                        label = "Notifikasi otomatis saat media siap diunduh",
                        checked = settings.mediaAutoNotify,
                        onCheckedChange = onMediaAutoNotifyChange
                    )
                }
            }

            // Clear Data
            item {
                OutlinedButton(
                    onClick = onClearCache,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Rounded.CleaningServices, null, Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Hapus Cache, Cookie & Data Situs")
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun SettingSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
