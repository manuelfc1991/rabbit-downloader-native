@file:Suppress("SpellCheckingInspection")
package com.rabbit.downloader.ui.screens

import android.app.Application
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.rabbit.downloader.ui.viewmodels.AddDownloadViewModel
import com.rabbit.downloader.util.PolicyValidator
import com.rabbit.downloader.VideoFormat
import com.rabbit.downloader.VideoMetadata
import com.rabbit.downloader.PlaylistEntry
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.animation.core.*
import androidx.core.net.toUri
import kotlin.math.log10
import kotlin.math.pow
import com.rabbit.downloader.ui.theme.AppShape
import com.rabbit.downloader.ui.theme.AppSpacing
import com.rabbit.downloader.ui.theme.SettingsUiTokens

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddDownloadScreen(navController: NavController, initialUrl: String? = null) {
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val application = context.applicationContext as Application
    val viewModel: AddDownloadViewModel = viewModel(
        factory = AddDownloadViewModel.Factory(application)
    )

    var text by rememberSaveable { mutableStateOf(initialUrl ?: "") }
    val isFetching by viewModel.isFetching.collectAsState()
    val metadata by viewModel.metadata.collectAsState()
    val extractedName by viewModel.extractedName.collectAsState()
    val isSequential by viewModel.isSequential.collectAsState()
    val startImmediately by viewModel.startImmediately.collectAsState()
    val selectedFormatType by viewModel.selectedFormatType.collectAsState()
    val error by viewModel.error.collectAsState()
    val selectedFormatId by viewModel.selectedFormatId.collectAsState()
    val playlistEntries by viewModel.playlistEntries.collectAsState()
    val selectedPlaylistEntryIds by viewModel.selectedPlaylistEntryIds.collectAsState()
    val torrentMetadata by viewModel.torrentMetadata.collectAsState()
    val torrentFiles by viewModel.torrentFiles.collectAsState()
    val selectedTorrentFileIndices by viewModel.selectedTorrentFileIndices.collectAsState()
    val hideQualityPreview by viewModel.hideQualityPreview.collectAsState()
    val hapticEnabled by viewModel.hapticEnabled.collectAsState()
    val useBuiltinVideoPlayer by viewModel.useBuiltinVideoPlayer.collectAsState()
    val remoteEnabled by viewModel.remoteEnabled.collectAsState()
    val streamInfo by viewModel.streamInfo.collectAsState()

    LaunchedEffect(streamInfo) {
        streamInfo?.let { info ->
            if (useBuiltinVideoPlayer) {
                val headersToken = info.headers?.takeIf { it.isNotEmpty() }?.let { headers ->
                    val key = java.util.UUID.randomUUID().toString()
                    com.rabbit.downloader.ui.navigation.PlayerHeaderCache.put(key, headers)
                    "__cache__:$key"
                }
                navController.navigate(
                    com.rabbit.downloader.ui.navigation.Screen.Player.createRoute(
                        info.url,
                        info.title,
                        headersToken
                    )
                )
            } else {
                try {
                    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                        setDataAndType(info.url.toUri(), "video/*")
                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(android.content.Intent.createChooser(intent, "Open stream with"))
                } catch (e: Exception) {
                    android.widget.Toast.makeText(context, "No app found to open stream", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            viewModel.clearStreamInfo()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshSettings()
    }

    val premiumGradient = Brush.verticalGradient(
        colors = listOf(
            MaterialTheme.colorScheme.surface,
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            MaterialTheme.colorScheme.background
        )
    )
    val pasteFromClipboard: () -> Unit = {
        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.primaryClip?.getItemAt(0)?.text?.let {
            val value = it.toString()
            text = value
            viewModel.onUrlChanged(value)
        }
        Unit
    }

    LaunchedEffect(text) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return@LaunchedEffect
        viewModel.onUrlChanged(trimmed)
        
        if (PolicyValidator.isRestricted(trimmed)) return@LaunchedEffect

        val isPotentialVideo = trimmed.startsWith("http") && 
            !trimmed.contains(".torrent", ignoreCase = true) && 
            !trimmed.startsWith("magnet:")
        val shouldSkipMagnetPreview = remoteEnabled && trimmed.startsWith("magnet:")
            
        if (shouldSkipMagnetPreview) {
            return@LaunchedEffect
        } else if (isPotentialVideo) {
            viewModel.fetchMetadata(trimmed)
        } else if (trimmed.startsWith("magnet:") || 
                   trimmed.contains(".torrent", ignoreCase = true) ||
                   trimmed.startsWith("content://") ||
                   trimmed.startsWith("file://")) {
            viewModel.fetchMetadata(trimmed)
        }
    }

    val mediaExtensions = listOf("mp4", "mkv", "avi", "webm", "mov", "mp3", "m4a", "wav", "flac", "ogg", "opus")
    val isMediaDetected = remember(metadata, extractedName) {
        (metadata?.formats?.any { 
            (it.vcodec != "none" && it.vcodec != null) || 
            (it.acodec != "none" && it.acodec != null) 
        } == true) || (extractedName?.let { name ->
            val lowerName = name.lowercase()
            mediaExtensions.any { lowerName.endsWith(".$it") || lowerName.contains(".$it?") }
        } == true) || playlistEntries.isNotEmpty()
    }


    val isLocalUriInput = remember(text) {
        text.startsWith("content://") || text.startsWith("file://")
    }
    val isTorrentLikeInput = remember(text) {
        val trimmed = text.trim()
        trimmed.startsWith("magnet:", ignoreCase = true) ||
            trimmed.contains(".torrent", ignoreCase = true) ||
            trimmed.startsWith("content://") ||
            trimmed.startsWith("file://")
    }
    val requiresTorrentSelection = torrentMetadata != null && torrentFiles.isNotEmpty()
    val canSubmit = remember(
        text,
        error,
        isTorrentLikeInput,
        requiresTorrentSelection,
        selectedTorrentFileIndices,
        playlistEntries,
        selectedPlaylistEntryIds
    ) {
        text.isNotBlank() &&
            (error == null || isTorrentLikeInput) &&
            (!requiresTorrentSelection || selectedTorrentFileIndices.isNotEmpty()) &&
            (playlistEntries.isEmpty() || selectedPlaylistEntryIds.isNotEmpty())
    }
    val inputDisplayText = remember(text, extractedName, isLocalUriInput) {
        if (isLocalUriInput) extractedName ?: "Selected Local File" else text
    }
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { 
                    Text(
                        "Add Download", 
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp
                        )
                    ) 
                },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = Color.Transparent
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(premiumGradient)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(SettingsUiTokens.rowPaddingHorizontal),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Link Input Section
                // Link Input Section
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = AppSpacing.xs, bottom = AppSpacing.md),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Resource URL",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                    if (!isLocalUriInput) {
                        TextButton(onClick = pasteFromClipboard) {
                            Icon(
                                imageVector = Icons.Default.ContentPaste,
                                contentDescription = "Paste"
                            )
                            Spacer(modifier = Modifier.width(AppSpacing.s6))
                            Text("Paste")
                        }
                    }
                }

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(AppSpacing.sm, RoundedCornerShape(AppShape.card)),
                    shape = RoundedCornerShape(AppShape.card),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(AppSpacing.xxs, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
                ) {
                    OutlinedTextField(
                        value = inputDisplayText,
                        onValueChange = {
                            if (!isLocalUriInput) {
                                text = it
                                viewModel.onUrlChanged(it)
                            }
                        },
                        readOnly = isLocalUriInput,
                        placeholder = { Text("Paste link or magnet here...", color = MaterialTheme.colorScheme.outline) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(AppShape.card),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent
                        )
                    )
                }
                Spacer(modifier = Modifier.height(AppSpacing.xl))

                AnimatedVisibility(
                    visible = metadata != null || torrentMetadata != null || extractedName != null || isFetching,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column {
                        if (torrentMetadata != null) {
                            TorrentPreviewSection(
                                metadata = torrentMetadata!!,
                                files = torrentFiles,
                                selectedFileIndices = selectedTorrentFileIndices,
                                onToggleFile = { index, selected -> viewModel.toggleTorrentFileSelection(index, selected) },
                                onSelectAll = { viewModel.selectAllTorrentFiles() },
                                onClearAll = { viewModel.clearAllTorrentFiles() }
                            )
                        } else {
                            PreviewSection(
                                isFetching = isFetching,
                                metadata = metadata,
                                extractedName = extractedName,
                                error = error
                            )
                        }

                        if (playlistEntries.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(AppSpacing.xl))
                            PlaylistPreviewSection(
                                entries = playlistEntries,
                                selectedIds = selectedPlaylistEntryIds,
                                onToggle = { id, selected -> viewModel.togglePlaylistEntrySelection(id, selected) },
                                onSelectAll = { viewModel.selectAllPlaylistEntries() },
                                onClearAll = { viewModel.clearAllPlaylistEntries() }
                            )
                        }

                        if (metadata != null && !isFetching && !hideQualityPreview && isMediaDetected) {
                            Spacer(modifier = Modifier.height(AppSpacing.xl))
                            
                            Text(
                                "Media Type",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                modifier = Modifier.padding(start = AppSpacing.xs, bottom = AppSpacing.md)
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)
                            ) {
                                MediaTypeChip(
                                    label = "Video",
                                    icon = Icons.Default.Videocam,
                                    isSelected = selectedFormatType == "Video",
                                    onClick = { 
                                        viewModel.updateFormatType("Video")
                                        viewModel.updateSelectedFormatId("best")
                                    }
                                )
                                MediaTypeChip(
                                    label = "Audio Only",
                                    icon = Icons.Default.MusicNote,
                                    isSelected = selectedFormatType == "Audio",
                                    onClick = { 
                                        viewModel.updateFormatType("Audio")
                                        viewModel.updateSelectedFormatId("bestaudio")
                                    }
                                )
                            }

                            Spacer(modifier = Modifier.height(AppSpacing.xl))
                            
                            Text(
                                if (selectedFormatType == "Video") "Resolution" else "Audio Quality",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                modifier = Modifier.padding(start = AppSpacing.xs, bottom = AppSpacing.md)
                            )

                            val formats = metadata?.formats ?: emptyList()
                            val audioExtensions = listOf("mp3", "m4a", "wav", "flac", "ogg", "opus")
                            val filteredFormats = if (selectedFormatType == "Audio") {
                                formats.filter { 
                                    it.vcodec == "none" || 
                                    it.resolution == null || 
                                    it.resolution.contains("audio only", ignoreCase = true) ||
                                    (it.vcodec == null && it.acodec != null && it.acodec != "none") ||
                                    audioExtensions.contains(it.ext.lowercase())
                                }
                                .sortedByDescending { it.abr ?: 0f }
                                .distinctBy { it.abr?.toInt() ?: it.formatId }
                            } else {
                                // For Video, we now allow DASH formats (vcodec only) because yt-dlp 
                                // will automatically merge them with a bestaudio stream.
                                formats.filter { 
                                    it.vcodec != "none" && it.vcodec != null &&
                                    it.resolution != null && 
                                    !it.resolution.contains("audio only", ignoreCase = true)
                                }
                                .sortedWith(
                                    compareByDescending<VideoFormat> { f -> 
                                        f.height ?: f.resolution?.filter { it.isDigit() }?.toIntOrNull() ?: 0 
                                    }.thenByDescending { it.filesize ?: 0L }
                                )
                                .distinctBy { it.resolution }
                            }

                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 280.dp)
                                    .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f)), RoundedCornerShape(AppShape.large)),
                                shape = RoundedCornerShape(AppShape.large),
                                color = Color.Transparent
                            ) {
                                val internalScrollState = rememberScrollState()
                                Column(
                                    modifier = Modifier
                                        .padding(AppSpacing.sm)
                                        .verticalScroll(internalScrollState),
                                    verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)
                                ) {
                                    if (filteredFormats.isEmpty()) {
                                        FormatItem(
                                            format = VideoFormat(
                                                formatId = if (selectedFormatType == "Audio") "bestaudio" else "best",
                                                ext = if (selectedFormatType == "Audio") "m4a" else "mp4",
                                                resolution = if (selectedFormatType == "Audio") "audio only" else "Best quality",
                                                filesize = null,
                                                note = "Auto-selected best"
                                            ),
                                            isSelected = selectedFormatId == null || selectedFormatId == "best" || selectedFormatId == "bestaudio",
                                            onClick = { viewModel.updateSelectedFormatId(if (selectedFormatType == "Audio") "bestaudio" else "best") }
                                        )
                                    } else {
                                        filteredFormats.forEach { format ->
                                            FormatItem(
                                                format = format,
                                                isSelected = selectedFormatId == format.formatId,
                                                onClick = { viewModel.updateSelectedFormatId(format.formatId) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

            Spacer(modifier = Modifier.height(AppSpacing.xxl))

                // Strategy Section
                Text(
                    "Download Settings",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.align(Alignment.Start).padding(start = AppSpacing.xs, bottom = AppSpacing.md)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.lg)
                ) {
                    OptionCard(
                        modifier = Modifier.weight(1f),
                        title = "Execution",
                        subtitle = if (startImmediately) "Instant magic" else "On hold",
                        icon = if (startImmediately) Icons.Default.Bolt else Icons.Default.Timer,
                        isSelected = startImmediately,
                        activeColor = MaterialTheme.colorScheme.primary,
                        onClick = { viewModel.updateStartImmediately(!startImmediately) }
                    )

                    OptionCard(
                        modifier = Modifier.weight(1f),
                        title = "Order",
                        subtitle = if (isSequential) "Smart sequence" else "Parallel burst",
                        icon = Icons.Default.Layers,
                        isSelected = isSequential,
                        activeColor = MaterialTheme.colorScheme.secondary,
                        onClick = { viewModel.updateSequential(!isSequential) }
                    )
                }

                Spacer(modifier = Modifier.height(AppSpacing.s40))

                // Footer Actions
                // Footer Actions
                // Footer Actions
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.lg),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isMediaDetected) {
                        Button(
                            onClick = { viewModel.streamVideo(useInternal = true) },
                            modifier = Modifier
                                .weight(1f)
                                .height(64.dp)
                                .shadow(AppSpacing.sm, RoundedCornerShape(AppShape.pill)),
                            shape = RoundedCornerShape(AppShape.pill),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary
                            )
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(AppSpacing.sm))
                            Text(
                                "STREAM",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.Bold
                                ),
                                maxLines = 1
                            )
                        }
                    }

                    Button(
                        onClick = {
                            val trimmed = text.trim()
                            if (trimmed.isNotBlank()) {
                                if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                if (torrentMetadata != null && torrentFiles.isNotEmpty()) {
                                    viewModel.addTorrentDownload(
                                        url = trimmed,
                                        isSequential = isSequential,
                                        startImmediately = startImmediately,
                                        selectedFileIndices = selectedTorrentFileIndices
                                    )
                                } else if (playlistEntries.isNotEmpty()) {
                                    viewModel.addPlaylistDownloads(
                                        selectedFormat = if (selectedFormatType == "Audio") "bestaudio" else "best",
                                        selectedFormatId = selectedFormatId,
                                        selectedQuality = "best",
                                        isSequential = isSequential,
                                        startImmediately = startImmediately
                                    )
                                } else {
                                    viewModel.addDownload(
                                        url = trimmed,
                                        isVideo = isMediaDetected,
                                        selectedFormat = if (selectedFormatType == "Audio") "bestaudio" else "best",
                                        selectedFormatId = selectedFormatId,
                                        selectedQuality = "best",
                                        isSequential = isSequential,
                                        startImmediately = startImmediately
                                    )
                                }
                                navController.popBackStack()
                            }
                        },
                        enabled = canSubmit,
                        modifier = Modifier
                            .weight(1f)
                            .height(64.dp)
                            .shadow(if (canSubmit) AppSpacing.md else 0.dp, RoundedCornerShape(AppShape.pill)),
                        shape = RoundedCornerShape(AppShape.pill),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                        )
                    ) {
                        Icon(
                            Icons.Default.Download, 
                            contentDescription = null,
                            modifier = Modifier.size(AppSpacing.s20),
                            tint = if (canSubmit) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        )
                        Spacer(modifier = Modifier.width(AppSpacing.s6))
                        Text(
                            if (startImmediately) "DOWNLOAD" else "QUEUE",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.5.sp
                            ),
                            color = if (canSubmit) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                            maxLines = 1
                        )
                    }
                }
                
                Spacer(modifier = Modifier.height(AppSpacing.xl))
            }
        }
    }
}

@Composable
fun TorrentPreviewSection(
    metadata: AddDownloadViewModel.TorrentMetadata,
    files: List<com.rabbit.downloader.network.model.Aria2File>,
    selectedFileIndices: Set<String>,
    onToggleFile: (String, Boolean) -> Unit,
    onSelectAll: () -> Unit,
    onClearAll: () -> Unit
) {
    val selectedSize = files.filter { it.index in selectedFileIndices }.sumOf { it.length.toLongOrNull() ?: 0L }
    val treeEntries = remember(files, metadata.name) { buildTorrentFileTreeEntries(files, metadata.name) }
    var expandedFolderIds by rememberSaveable(metadata.name) { mutableStateOf(setOf<String>()) }
    LaunchedEffect(treeEntries) {
        val validIds = treeEntries.asSequence().filter { it.isDirectory }.map { it.id }.toSet()
        expandedFolderIds = expandedFolderIds.intersect(validIds)
    }
    val visibleEntries = remember(treeEntries, expandedFolderIds) {
        filterVisibleTorrentEntries(treeEntries, expandedFolderIds)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppShape.sectionCard),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
    ) {
        Column(modifier = Modifier.padding(AppSpacing.xl)) {
            Text(
                text = metadata.name,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Torrent Content",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(AppSpacing.md))

            Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                AssistChip(
                    onClick = onSelectAll,
                    label = { Text("Select All") }
                )
                AssistChip(
                    onClick = onClearAll,
                    label = { Text("Uncheck All") }
                )
            }

            Spacer(modifier = Modifier.height(AppSpacing.sm))

            Text(
                "Selected ${selectedFileIndices.size}/${files.size} • ${formatBytes(selectedSize)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(AppSpacing.sm))

            Column(
                verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
                modifier = Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())
            ) {
                visibleEntries.forEach { entry ->
                    if (entry.isDirectory) {
                        val expanded = entry.id in expandedFolderIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(AppShape.chip))
                                .clickable {
                                    expandedFolderIds = if (expanded) {
                                        expandedFolderIds - entry.id
                                    } else {
                                        expandedFolderIds + entry.id
                                    }
                                }
                                .padding(start = (entry.depth * 16).dp + AppSpacing.sm, end = AppSpacing.xs, top = 7.dp, bottom = AppSpacing.s6),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (expanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(AppSpacing.lg)
                            )
                            Spacer(modifier = Modifier.width(AppSpacing.xxs))
                            Icon(
                                imageVector = Icons.Default.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(AppSpacing.lg)
                            )
                            Spacer(modifier = Modifier.width(AppSpacing.sm))
                            Text(
                                text = entry.name,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    } else {
                        val file = entry.file ?: return@forEach
                        val checked = file.index in selectedFileIndices
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(AppShape.chip))
                                .clickable { onToggleFile(file.index, !checked) }
                                .padding(start = (entry.depth * 16).dp + AppSpacing.xs, end = AppSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { onToggleFile(file.index, it) }
                            )
                            Icon(
                                imageVector = Icons.Default.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(AppSpacing.lg)
                            )
                            Spacer(modifier = Modifier.width(AppSpacing.sm))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f)
                                )
                                Text(
                                    text = formatBytes(file.length.toLongOrNull() ?: 0L),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(AppSpacing.md))

            val totalSizeStr = formatBytes(metadata.totalSize)
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.3f),
                shape = RoundedCornerShape(AppShape.chip)
            ) {
                Text(
                    text = "Total Size: $totalSizeStr",
                    modifier = Modifier.padding(horizontal = AppSpacing.sm, vertical = AppSpacing.xs),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold),
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }
    }
}

@Composable
fun PlaylistPreviewSection(
    entries: List<PlaylistEntry>,
    selectedIds: Set<String>,
    onToggle: (String, Boolean) -> Unit,
    onSelectAll: () -> Unit,
    onClearAll: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppShape.card),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
    ) {
        Column(modifier = Modifier.padding(AppSpacing.lg), verticalArrangement = Arrangement.spacedBy(AppSpacing.s10)) {
            Text(
                text = "Playlist (${entries.size} items)",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
            Text(
                text = "Selected ${selectedIds.size}/${entries.size}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                AssistChip(onClick = onSelectAll, label = { Text("Select All") })
                AssistChip(onClick = onClearAll, label = { Text("Clear") })
            }
            Surface(
                modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                shape = RoundedCornerShape(AppShape.chip),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(AppSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)
                ) {
                    entries.forEach { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(AppShape.chip))
                                .clickable { onToggle(entry.id, entry.id !in selectedIds) }
                                .padding(horizontal = AppSpacing.sm, vertical = AppSpacing.s6),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = entry.id in selectedIds,
                                onCheckedChange = { checked -> onToggle(entry.id, checked) }
                            )
                            Spacer(modifier = Modifier.width(AppSpacing.sm))
                            Text(
                                text = entry.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt()
    return String.format(java.util.Locale.US, "%.2f %s", bytes / 1024.0.pow(digitGroups.toDouble()), units[digitGroups])
}

@Composable
fun PreviewSection(
    isFetching: Boolean,
    metadata: VideoMetadata?,
    extractedName: String?,
    error: String?
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppShape.sectionCard),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f))
    ) {
        Column(modifier = Modifier.padding(AppSpacing.lg)) {
            if (isFetching) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(AppSpacing.s20), strokeWidth = AppSpacing.xxs)
                    Spacer(modifier = Modifier.width(AppSpacing.md))
                    Text("Fetching resource details...", style = MaterialTheme.typography.bodyMedium)
                }
            } else if (error != null) {
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            } else {
                Column {
                    metadata?.thumbnail?.let { url ->
                        AsyncImage(
                            model = url,
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp)
                                .clip(RoundedCornerShape(AppShape.chip)),
                            contentScale = ContentScale.Crop
                        )
                        Spacer(modifier = Modifier.height(AppSpacing.lg))
                    }
                    
                    Column(modifier = Modifier.padding(horizontal = AppSpacing.xs)) {
                        Text(
                            metadata?.title ?: extractedName ?: "Unknown Resource",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(AppSpacing.xs))
                        Text(
                            metadata?.duration?.let { 
                                val mins = it / 60
                                val secs = it % 60
                                "Duration: ${mins}m ${secs}s"
                            } ?: "Generic Resource",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun OptionCard(
    modifier: Modifier = Modifier,
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isSelected: Boolean,
    activeColor: Color,
    onClick: () -> Unit
) {
    val scale by animateFloatAsState(if (isSelected) 1.05f else 1f)
    
    Surface(
        modifier = modifier
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(AppShape.card),
        color = if (isSelected) activeColor.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp, 
            if (isSelected) activeColor.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f)
        )
    ) {
        Column(
            modifier = Modifier.padding(AppSpacing.lg),
            horizontalAlignment = Alignment.Start
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isSelected) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(AppSpacing.xl)
            )
            Spacer(modifier = Modifier.height(AppSpacing.md))
            Text(
                title, 
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = if (isSelected) activeColor else MaterialTheme.colorScheme.onSurface
            )
            Text(
                subtitle, 
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun MediaTypeChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val backgroundColor = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
    val contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    
    Surface(
        modifier = Modifier
            .clickable(onClick = onClick)
            .height(56.dp),
        shape = RoundedCornerShape(AppShape.chip),
        color = backgroundColor,
        border = if (isSelected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = AppSpacing.s20),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(AppSpacing.s20),
                tint = contentColor.copy(alpha = if (isSelected) 1f else 0.7f)
            )
            Spacer(modifier = Modifier.width(AppSpacing.s10))
            Text(
                label,
                style = MaterialTheme.typography.titleSmall,
                color = contentColor,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun FormatItem(
    format: VideoFormat,
    isSelected: Boolean = false,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .animateContentSize(),
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else Color.Transparent,
        shape = RoundedCornerShape(AppShape.card),
        border = BorderStroke(
            if (isSelected) AppSpacing.xxs else 1.dp,
            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f)
        )
    ) {
        Row(
            modifier = Modifier.padding(AppSpacing.lg),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Extension Badge
            Surface(
                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(AppShape.chip)
            ) {
                Text(
                    text = format.ext.uppercase(),
                    modifier = Modifier.padding(horizontal = AppSpacing.sm, vertical = AppSpacing.xs),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Black),
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            
            Spacer(modifier = Modifier.width(AppSpacing.lg))
            
            Column(modifier = Modifier.weight(1f)) {
                val isAudio = format.resolution == null || format.resolution.contains("audio only", ignoreCase = true)
                val mainText = if (isAudio) {
                    format.abr?.let { "${it.toInt()}kbps" } ?: format.note ?: "Audio"
                } else {
                    format.resolution ?: format.note ?: "Video"
                }

                Text(
                    text = mainText,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold
                )
                
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val noteText = format.note?.takeIf { it.isNotBlank() && it != mainText } ?: ""
                    val sizeText = format.filesize?.let { size ->
                        if (size > 0) formatBytes(size) else null
                    }
                    val isDASHVideo = !isAudio && (format.acodec == "none" || format.acodec == null)
                    
                    Text(
                        text = buildString {
                            if (noteText.isNotEmpty()) append(noteText)
                            if (sizeText != null) {
                                if (isNotEmpty()) append(" • ")
                                append(sizeText)
                                if (isDASHVideo) append(" (+ audio)")
                            }
                            if (isEmpty()) append(if (isAudio) "High Quality Audio" else "Standard Stream")
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            
            if (isSelected) {
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    shape = CircleShape,
                    modifier = Modifier.size(AppSpacing.s28)
                ) {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(AppSpacing.xs)
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(AppSpacing.xl)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), CircleShape)
                )
            }
        }
    }
}





