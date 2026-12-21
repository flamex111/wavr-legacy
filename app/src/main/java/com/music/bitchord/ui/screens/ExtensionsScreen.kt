package com.music.bitchord.ui.screens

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.sources.SourceKind
import com.music.bitchord.data.sources.SourceRegistry

/**
 * Extensions, the Spotishit way: a Discover / Lossless / Search / Installed
 * catalogue of every extension, with the important ones already installed.
 *
 * Honest wiring, no fake rows:
 * - The important ones (Qobuz, Tidal, Monochrome, NoteBurner, JioSaavn,
 *   FLAC Bridge Multi, Lossless FLAC, SpotiFLAC, Ak1ra, Cyan, LRCLIB
 *   Lyrics, YouTube & Alternative, Home Server WebDAV) are built into wavr
 *   already, so they show as Installed and their switch is the real source
 *   switch from the Sources screen.
 * - Music-source extensions wavr does not bundle (SoundCloud, Sidify,
 *   Melzo, Culture and friends) install through wavr's addon protocol:
 *   Install opens the add-source editor with the name filled in, the user
 *   pastes the extension/addon server link they downloaded, and once saved
 *   the row here reads Installed. Their signed packages are not in wavr,
 *   so nothing here pretends a tap alone fetched one.
 * - A couple have no wavr equivalent yet (Lyrics Romanizer, Never Play);
 *   they say so instead of showing a dead Install button.
 */
private enum class ExtAction { SOURCE, SOURCES_PAGE, ADDON_INSTALL, LYRICS, WEBDAV, SETTINGS, RADIO, DOWNLOADS, UNAVAILABLE }

private data class ExtensionEntry(
    val name: String,
    val category: String,
    val size: String,
    val lossless: Boolean = false,
    val action: ExtAction,
    val kind: SourceKind? = null,
    val note: String,
)

private val CATALOG = listOf(
    ExtensionEntry("NoteBurner", "Music source", "0.8 MB", action = ExtAction.SOURCE, kind = SourceKind.NOTEBURNER, note = "AAC 256 kbps. Needs its server link in Sources."),
    ExtensionEntry("YouTube & Alternative", "Music source", "3.2 MB", action = ExtAction.SOURCE, kind = SourceKind.YOUTUBE, note = "Built in: official video and audio fallback."),
    ExtensionEntry("Sidify", "Music source", "0.8 MB", action = ExtAction.ADDON_INSTALL, note = "Install with its addon server link."),
    ExtensionEntry("Monochrome", "Lossless audio", "89 KB", lossless = true, action = ExtAction.SOURCE, kind = SourceKind.MONOCHROME, note = "Built in and on. Lossless FLAC, no verification."),
    ExtensionEntry("SpotiFLAC", "Lossless audio", "75 KB", lossless = true, action = ExtAction.SOURCES_PAGE, note = "Built into wavr lossless sources."),
    ExtensionEntry("Ak1ra", "Lossless audio", "0.1 MB", lossless = true, action = ExtAction.SOURCES_PAGE, note = "Built into wavr lossless sources."),
    ExtensionEntry("Cyan", "Lossless audio", "0.1 MB", lossless = true, action = ExtAction.SOURCES_PAGE, note = "Built into wavr lossless sources."),
    ExtensionEntry("FLAC Bridge Multi", "Lossless audio", "54 KB", lossless = true, action = ExtAction.SOURCES_PAGE, note = "Built in: your addon/multi sources, tried first."),
    ExtensionEntry("Lossless FLAC", "Lossless audio", "54 KB", lossless = true, action = ExtAction.SOURCES_PAGE, note = "Built in: Qobuz, Tidal and Monochrome FLAC."),
    ExtensionEntry("Qobuz", "Lossless audio", "65 KB", lossless = true, action = ExtAction.SOURCE, kind = SourceKind.QOBUZ, note = "Built in and on. Lossless Hi-Res FLAC."),
    ExtensionEntry("Tidal", "Lossless audio", "59 KB", lossless = true, action = ExtAction.SOURCE, kind = SourceKind.TIDAL, note = "Built in and on. Lossless Hi-Res FLAC."),
    ExtensionEntry("LRCLIB Lyrics", "Lyrics", "0.7 MB", action = ExtAction.LYRICS, note = "Built in: synced lyrics for your songs."),
    ExtensionEntry("Blocks Demo", "Player", "0.7 MB", action = ExtAction.SETTINGS, note = "Player looks live in Settings, Appearance."),
    ExtensionEntry("Sunset Look", "Look", "0.7 MB", action = ExtAction.SETTINGS, note = "Looks live in Settings, Appearance."),
    ExtensionEntry("Lyrics Romanizer", "Lyrics", "0.5 MB", action = ExtAction.UNAVAILABLE, note = "Not available in wavr yet."),
    ExtensionEntry("JioSaavn", "Music source", "45 KB", action = ExtAction.SOURCE, kind = SourceKind.JIOSAAVN, note = "Built in. Turn it on in Sources."),
    ExtensionEntry("SoundCloud", "Music source", "10 KB", action = ExtAction.ADDON_INSTALL, note = "Install with its addon server link."),
    ExtensionEntry("YouTube Music Personal", "Music source", "60 KB", action = ExtAction.ADDON_INSTALL, note = "Install with its addon server link."),
    ExtensionEntry("Home Server (WebDAV)", "Your library", "54 KB", action = ExtAction.WEBDAV, note = "Built in: your own files over WebDAV."),
    ExtensionEntry("Melzo — Spotify Pro", "Music source", "0.2 MB", action = ExtAction.ADDON_INSTALL, note = "Install with its addon server link."),
    ExtensionEntry("Melzo Upgrade", "Music source", "0.1 MB", action = ExtAction.ADDON_INSTALL, note = "Install with its addon server link."),
    ExtensionEntry("Culture", "Music source", "0.2 MB", action = ExtAction.ADDON_INSTALL, note = "Install with its addon server link."),
    ExtensionEntry("Fresh Home", "Home", "42 KB", action = ExtAction.SETTINGS, note = "Home options live in Settings."),
    ExtensionEntry("Melzo — JioSaavn", "Music source", "100 KB", action = ExtAction.ADDON_INSTALL, note = "Install with its addon server link."),
    ExtensionEntry("YouTube Music Downloads", "Downloads", "0.1 MB", action = ExtAction.DOWNLOADS, note = "Built in: downloads, only when you press download."),
    ExtensionEntry("Live Radio", "Radio", "0.8 MB", action = ExtAction.RADIO, note = "Built in: the Radio tab."),
    ExtensionEntry("SoundCloud for Search", "Music source", "35 KB", action = ExtAction.ADDON_INSTALL, note = "Install with its addon server link."),
    ExtensionEntry("Never Play", "Blocklist", "32 KB", action = ExtAction.UNAVAILABLE, note = "Not available in wavr yet."),
)

private val TABS = listOf("Discover", "Lossless", "Search", "Installed")

@Composable
fun ExtensionsScreen(
    contentPadding: PaddingValues,
    onOpenSources: () -> Unit,
    onInstallAddon: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenRadio: () -> Unit,
    onOpenDownloads: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val configs by SourceRegistry.configs.collectAsState()
    val lyricsSources by AppSettings.lyricsSources.collectAsState()
    val webdavUrl by AppSettings.webdavUrl.collectAsState()
    var tab by remember { mutableStateOf("Discover") }
    var query by remember { mutableStateOf("") }

    fun configFor(entry: ExtensionEntry) = entry.kind?.let { kind -> configs.firstOrNull { it.kind == kind } }

    fun isInstalled(entry: ExtensionEntry): Boolean = when (entry.action) {
        ExtAction.SOURCE -> configFor(entry) != null
        ExtAction.SOURCES_PAGE, ExtAction.RADIO, ExtAction.DOWNLOADS, ExtAction.SETTINGS -> true
        ExtAction.LYRICS -> lyricsSources.any { it.name.contains("LRCLIB", ignoreCase = true) }
        ExtAction.WEBDAV -> webdavUrl.isNotBlank()
        ExtAction.ADDON_INSTALL -> configs.any {
            it.kind.isUserAdded && it.label.equals(entry.name, ignoreCase = true)
        }
        ExtAction.UNAVAILABLE -> false
    }

    val shown = CATALOG.filter { entry ->
        val inTab = when (tab) {
            "Lossless" -> entry.lossless
            "Installed" -> isInstalled(entry)
            else -> true
        }
        inTab && (query.isBlank() ||
            entry.name.contains(query, ignoreCase = true) ||
            entry.category.contains(query, ignoreCase = true))
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = contentPadding,
    ) {
        item {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text(
                    text = "Play and save songs in lossless FLAC",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "The important extensions are already installed. " +
                        "The rest install with their addon server link. " +
                        "Every extension runs in a sandbox.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it; if (it.isNotBlank()) tab = "Search" },
                    singleLine = true,
                    placeholder = { Text("Search extensions") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TABS.forEach { name ->
                        FilterChip(
                            selected = tab == name,
                            onClick = { tab = name },
                            label = { Text(name) },
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = when (tab) {
                        "Lossless" -> "Lossless sources"
                        "Installed" -> "Installed"
                        "Search" -> "Search"
                        else -> "Top charts"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                )
            }
        }
        if (shown.isEmpty()) {
            item {
                Text(
                    text = "No extensions match.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                )
            }
        }
        items(shown, key = { it.name }) { entry ->
            val rank = CATALOG.indexOf(entry) + 1
            val config = configFor(entry)
            val installed = isInstalled(entry)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "$rank",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(28.dp),
                )
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = entry.name.firstOrNull()?.uppercase() ?: "E",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "wavr · ${entry.category}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (entry.lossless) {
                            Text(
                                text = "Lossless",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF1DB954),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color(0xFF1DB954).copy(alpha = 0.15f))
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            text = entry.size,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = entry.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                when {
                    entry.action == ExtAction.UNAVAILABLE -> {
                        OutlinedButton(onClick = {}, enabled = false) { Text("Soon") }
                    }
                    entry.action == ExtAction.SOURCE && config != null &&
                        entry.kind != SourceKind.YOUTUBE -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Switch(
                                checked = config.enabled,
                                onCheckedChange = { enabled ->
                                    // JioSaavn enabling needs its confirm
                                    // dialog, which lives on Sources.
                                    if (entry.kind == SourceKind.JIOSAAVN && enabled && !config.enabled) {
                                        onOpenSources()
                                    } else {
                                        SourceRegistry.setEnabled(config.id, enabled)
                                    }
                                },
                            )
                            Text(
                                text = if (config.enabled) "Installed" else "Off",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    installed -> {
                        OutlinedButton(
                            onClick = {
                                when (entry.action) {
                                    ExtAction.SETTINGS -> onOpenSettings()
                                    ExtAction.RADIO -> onOpenRadio()
                                    ExtAction.DOWNLOADS -> onOpenDownloads()
                                    else -> onOpenSources()
                                }
                            },
                        ) { Text("Open") }
                    }
                    entry.action == ExtAction.ADDON_INSTALL -> {
                        Button(
                            onClick = { onInstallAddon(entry.name) },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1DB954)),
                        ) { Text("Install") }
                    }
                    else -> {
                        Button(
                            onClick = onOpenSources,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1DB954)),
                        ) { Text("Install") }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
