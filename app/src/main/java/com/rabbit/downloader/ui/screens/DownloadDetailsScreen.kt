@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.rabbit.downloader.ui.screens

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import kotlin.math.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Event
import androidx.compose.material3.*
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.rabbit.downloader.ui.viewmodels.DownloadDetailsViewModel
import com.rabbit.downloader.VideoFormat
import com.rabbit.downloader.network.model.Aria2Task
import com.rabbit.downloader.network.model.Aria2File
import com.rabbit.downloader.data.Download
import com.rabbit.downloader.data.DownloadStatus
import com.rabbit.downloader.data.isWaiting
import java.io.File
import java.util.Locale
import android.os.Environment
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.widget.Toast
import android.content.Context
import android.content.Intent
import android.content.ActivityNotFoundException
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import android.content.ClipData
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.*
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.media3.common.Player
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.runtime.saveable.rememberSaveable
import android.app.Activity
import android.content.ContextWrapper
import android.view.WindowManager
import com.rabbit.downloader.ui.theme.AppShape
import com.rabbit.downloader.ui.theme.AppSpacing
import com.rabbit.downloader.ui.theme.SettingsUiTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadDetailsScreen(
    navController: NavController, 
    id: Int,
    seedingEnabled: Boolean = false,
    viewModel: DownloadDetailsViewModel = viewModel(factory = DownloadDetailsViewModel.Factory(LocalContext.current.applicationContext as android.app.Application))
) {
    val download by viewModel.download.collectAsState()
    val metadata by viewModel.metadata.collectAsState()
    val aria2Task by viewModel.aria2Task.collectAsState()
    val files by viewModel.files.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val error by viewModel.errorMessage.collectAsState()
    val haptic = LocalHapticFeedback.current
    // val hideQualityPreview by viewModel.hideQualityPreview.collectAsState()
    val hapticEnabled by viewModel.hapticEnabled.collectAsState()
    var showDeleteConfirmation by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        viewModel.loadDownload(id)
    }

    val stagedDL by viewModel.stagedDownloadSpeed.collectAsState()
    val stagedUL by viewModel.stagedUploadSpeed.collectAsState()
    val useAria2ForYtdlp by viewModel.useAria2ForYtdlp.collectAsState()
    val taskPriority by viewModel.taskPriority.collectAsState()
    val retryBackoffMinutes by viewModel.retryBackoffMinutes.collectAsState()
    val retryMaxAttempts by viewModel.retryMaxAttempts.collectAsState()
    val hasCustomRetryPolicy by viewModel.hasCustomRetryPolicy.collectAsState()
    val trackerList by viewModel.trackerList.collectAsState()
    var newTrackerUrl by rememberSaveable(id) { mutableStateOf("") }
    val isTorrentDownload = remember(download, aria2Task) {
        val d = download
        d?.engine == "aria2" && (
            aria2Task?.bittorrent != null ||
                !d.torrentData.isNullOrBlank() ||
                !d.infoHash.isNullOrBlank() ||
                d.url.startsWith("magnet:", ignoreCase = true) ||
                d.url.contains(".torrent", ignoreCase = true)
            )
    }
    val detailsTabs = if (isTorrentDownload) {
        listOf("Overview", "Files", "Network", "Advanced")
    } else {
        listOf("Overview", "Network", "Advanced")
    }
    val torrentRootName = aria2Task?.bittorrent?.info?.name ?: download?.title
    val torrentTreeEntries = remember(files, torrentRootName) {
        buildTorrentFileTreeEntries(files, torrentRootName)
    }
    var expandedTorrentDirectoryIds by remember(torrentTreeEntries) {
        mutableStateOf(emptySet<String>())
    }
    val visibleTorrentEntries = remember(torrentTreeEntries, expandedTorrentDirectoryIds) {
        filterVisibleTorrentEntries(
            entries = torrentTreeEntries,
            expandedDirectoryIds = expandedTorrentDirectoryIds
        )
    }
    var selectedTab by rememberSaveable(id) { mutableStateOf("Overview") }
    val showOverview = selectedTab == "Overview"
    val showFiles = selectedTab == "Files"
    val showNetwork = selectedTab == "Network"
    val showAdvanced = selectedTab == "Advanced"
    val status = download?.status
    val isDownloadCompleted = status == "Completed"
    val canEditDownloadControls = !isDownloadCompleted
    LaunchedEffect(selectedTab) {
        if (selectedTab !in detailsTabs) {
            selectedTab = "Overview"
        }
    }

    val context = LocalContext.current

    if (showDeleteConfirmation) {
        var deleteFile by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showDeleteConfirmation = false },
            title = { Text("Delete Download") },
            text = { 
                Column {
                    Text("Are you sure you want to delete this download? This action cannot be undone.")
                    Spacer(modifier = Modifier.height(AppSpacing.lg))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { deleteFile = !deleteFile }
                    ) {
                        Checkbox(
                            checked = deleteFile,
                            onCheckedChange = { deleteFile = it }
                        )
                        Spacer(modifier = Modifier.width(AppSpacing.sm))
                        Text("Also delete file from storage")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val d = download
                        if (d != null) {
                            if (!d.gid.isNullOrBlank()) {
                                if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                viewModel.deleteDownload(d.gid, deleteFile)
                            } else {
                                if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                viewModel.deleteDownloadById(d.id, deleteFile)
                            }
                            navController.popBackStack()
                        }
                        showDeleteConfirmation = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmation = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { 
                    val title = when {
                        isTorrentDownload -> "Torrent Details"
                        download?.engine == "yt-dlp" -> "Media Details"
                        else -> "File Details"
                    }
                    Text(title, fontWeight = FontWeight.Bold) 
                },
                navigationIcon = {
                    Box(modifier = Modifier.padding(start = AppSpacing.sm)) {
                        IconButton(
                            onClick = { navController.popBackStack() },
                            modifier = Modifier
                                .clip(RoundedCornerShape(AppShape.chip))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        ) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = {
                    Row(
                        modifier = Modifier.padding(end = AppSpacing.sm),
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (download?.status == "Completed") {
                            IconButton(
                                onClick = { 
                                    val dl = download ?: return@IconButton
                                    var currentPath = dl.filePath
                                    
                                    // Path Rescue
                                    if (currentPath == null) {
                                        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                                        val rabbitDir = File(dir, "Rabbit")
                                        val title = dl.title ?: ""
                                        val rescuedFile = rabbitDir.listFiles()?.find { 
                                            it.name.contains(title, ignoreCase = true) || (title.length > 5 && it.name.contains(title.take(10), ignoreCase = true))
                                        }
                                        if (rescuedFile != null) {
                                            currentPath = rescuedFile.absolutePath
                                        }
                                    }
                                    
                                    currentPath?.let { path ->
                                        shareFile(context, path)
                                    } ?: run {
                                        Toast.makeText(context, "Cannot share: file path unknown", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier
                                    .clip(RoundedCornerShape(AppShape.chip))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            ) {
                                Icon(Icons.Default.Share, contentDescription = "Share", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        
                        IconButton(
                            onClick = { 
                                val dl = download ?: return@IconButton
                                val shareUrl = if (!aria2Task?.infoHash.isNullOrBlank()) {
                                    "magnet:?xt=urn:btih:${aria2Task?.infoHash}"
                                } else {
                                    dl.url
                                }
                                
                                shareText(context, shareUrl)
                            },
                            modifier = Modifier
                                .clip(RoundedCornerShape(AppShape.chip))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        ) {
                            Icon(Icons.Default.Link, contentDescription = "Share Link", tint = MaterialTheme.colorScheme.primary)
                        }
                        
                        IconButton(
                            onClick = { 
                                showDeleteConfirmation = true
                            },
                            modifier = Modifier
                                .clip(RoundedCornerShape(AppShape.chip))
                                .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f))
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                    actionIconContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            if (isLoading && download == null) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = MaterialTheme.colorScheme.primary
                )
            } else {

                // Main Content Column with Tabs for Aria2
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(detailsTabs, selectedTab) {
                            var totalHorizontalDrag = 0f
                            detectHorizontalDragGestures(
                                onHorizontalDrag = { _, dragAmount ->
                                    totalHorizontalDrag += dragAmount
                                },
                                onDragCancel = {
                                    totalHorizontalDrag = 0f
                                },
                                onDragEnd = {
                                    val swipeThreshold = 120f
                                    val currentIndex = detailsTabs.indexOf(selectedTab).coerceAtLeast(0)
                                    if (totalHorizontalDrag <= -swipeThreshold && currentIndex < detailsTabs.lastIndex) {
                                        selectedTab = detailsTabs[currentIndex + 1]
                                    } else if (totalHorizontalDrag >= swipeThreshold && currentIndex > 0) {
                                        selectedTab = detailsTabs[currentIndex - 1]
                                    }
                                    totalHorizontalDrag = 0f
                                }
                            )
                        }
                ) {
                                        val isVideo = !isTorrentDownload && (download?.engine == "yt-dlp" || 
                                          download?.title?.lowercase()?.let { title ->
                                              title.endsWith(".mp4") || title.endsWith(".mkv") || 
                                              title.endsWith(".webm") || title.endsWith(".mov") ||
                                              title.endsWith(".avi")
                                          } ?: false || download?.resolution != null)

                    DetailsTabBar(
                        tabs = detailsTabs,
                        selectedTab = selectedTab,
                        onSelect = { selectedTab = it }
                    )


                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(
                            top = 0.dp,
                            bottom = 160.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(if (showNetwork) AppSpacing.s14 else AppSpacing.sm)
                    ) {
                        if (isVideo) {
                            val showAriaControls = download?.engine == "aria2" || (download?.engine == "yt-dlp" && useAria2ForYtdlp)
                            if (showOverview) {
                                item {
                                    VideoPlayerPreview(
                                        title = download?.title,
                                        thumbnail = metadata?.thumbnail ?: download?.thumbnailUrl,
                                        videoPath = download?.filePath,
                                        url = download?.url,
                                        isCompleted = download?.status == "Completed"
                                    )
                                }
                                item {
                                    MainProgressBar(download)
                                }
                                item {
                                    VideoInfoSection(
                                        title = download?.title ?: "Video Download", 
                                        url = download?.url ?: "", 
                                        duration = download?.duration ?: metadata?.duration?.let { formatDuration(it) } ?: "--:--", 
                                        res = download?.resolution ?: "Unknown", 
                                        size = download?.fileSize ?: "---",
                                        source = download?.source
                                    )
                                }
                            }

                            if (showNetwork && showAriaControls) {
                                item {
                                    download?.let { dl ->
                                        AriaNetworkControlsSection(
                                            download = dl,
                                            canEdit = canEditDownloadControls,
                                            isCompleted = isDownloadCompleted,
                                            seedingEnabled = seedingEnabled,
                                            stagedDownloadSpeed = stagedDL,
                                            stagedUploadSpeed = stagedUL,
                                            onToggleSequential = { viewModel.toggleSequential(dl.gid ?: dl.url, it) },
                                            onDownloadSpeedChange = { viewModel.setStagedDownloadSpeed(it) },
                                            onUploadSpeedChange = { viewModel.setStagedUploadSpeed(it) }
                                        )
                                    }
                                }
                            }

                            if (showNetwork && download?.engine == "aria2" && aria2Task?.bittorrent != null) {
                                item {
                                    TorrentStatsSection(
                                        task = aria2Task,
                                        download = download,
                                        onOpenNetworkSettings = {
                                            try {
                                                context.startActivity(
                                                    Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
                                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    }
                                                )
                                            } catch (_: Exception) {
                                                Toast.makeText(context, "Cannot open network settings", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        onRetryTorrent = {
                                            val gid = download?.gid
                                            if (!gid.isNullOrBlank()) {
                                                viewModel.startDownload(gid)
                                            } else {
                                                viewModel.loadDownload(id)
                                            }
                                        }
                                    )
                                }
                                item {
                                    TrackerManagementSection(
                                        trackers = trackerList,
                                        newTrackerUrl = newTrackerUrl,
                                        onTrackerInputChange = { newTrackerUrl = it },
                                        onAddTracker = {
                                            if (newTrackerUrl.isNotBlank()) {
                                                viewModel.addTracker(newTrackerUrl)
                                                newTrackerUrl = ""
                                            }
                                        },
                                        onRemoveTracker = { viewModel.removeTracker(it) },
                                        onApplyTrackers = { viewModel.applyTrackers() },
                                        onReannounce = { viewModel.reannounceTrackers() },
                                        enabled = !isDownloadCompleted
                                    )
                                }
                            }

                            if (showOverview) {
                                item {
                                    OverviewControlsSection(
                                        download = download,
                                        priority = taskPriority,
                                        onPriorityChange = { viewModel.updateTaskPriority(it) },
                                        onScheduleChange = { key, time -> viewModel.updateScheduledStartTime(key, time) },
                                        enabled = !isDownloadCompleted
                                    )
                                }
                            }
                            if (showAdvanced) {
                                item {
                                    AdvancedRetryPolicySection(
                                        backoffMinutes = retryBackoffMinutes,
                                        maxAttempts = retryMaxAttempts,
                                        hasCustomPolicy = hasCustomRetryPolicy,
                                        onBackoffChange = { viewModel.updateRetryBackoffMinutes(it) },
                                        onMaxAttemptsChange = { viewModel.updateRetryMaxAttempts(it) },
                                        onSave = { viewModel.saveRetryPolicy() },
                                        enabled = !isDownloadCompleted
                                    )
                                }
                            }
                            if (showNetwork && !(download?.engine == "aria2" && aria2Task?.bittorrent != null) && !showAriaControls) {
                                item { EmptyDetailsTabState("Network tools are available for torrent downloads.") }
                            }
                            
                            /*
                            if (metadata?.formats?.isNotEmpty() == true) {
                                val filteredFormats = metadata?.formats
                                    ?.filter { f -> 
                                        val res = f.resolution ?: ""
                                        val note = f.note ?: ""
                                        // Relaxed filter: show anything with resolution, note, or if it's audio only
                                        val isAudio = res.contains("audio only", ignoreCase = true) || f.abr != null
                                        (res.isNotBlank() || note.isNotBlank() || isAudio) && 
                                        !note.contains("storyboard", ignoreCase = true)
                                    }
                                    ?.let { formats ->
                                        // Separate video and audio formats
                                        val videoFormats = formats.filter { it.resolution != null && !it.resolution.contains("audio only", ignoreCase = true) }
                                            .distinctBy { it.resolution }
                                        
                                        val audioFormats = formats.filter { 
                                            it.resolution?.contains("audio only", ignoreCase = true) == true || 
                                            (it.abr != null && it.resolution == null)
                                        }
                                        
                                        // Group audio by quality tiers: high (>160kbps), medium (128-160kbps), low (<128kbps)
                                        val audioByQuality = audioFormats
                                            .groupBy { 
                                                val bitrate = it.abr ?: 0f
                                                when {
                                                    bitrate >= 160 -> "high"
                                                    bitrate >= 128 -> "medium"
                                                    else -> "low"
                                                }
                                            }
                                            .mapValues { (_, formats) -> 
                                                formats.maxByOrNull { it.abr ?: 0f } 
                                            }
                                            .values
                                            .filterNotNull()
                                        
                                        // Combine and sort: videos by resolution desc, then audio by bitrate desc
                                        videoFormats.sortedByDescending { format -> 
                                            format.resolution?.filter { char -> char.isDigit() }?.toIntOrNull() ?: 0 
                                        } + audioByQuality.sortedByDescending { it.abr ?: 0f }
                                     } ?: emptyList()
                                
                                 if (filteredFormats.isNotEmpty() && !hideQualityPreview) {
                                     item { SectionHeader("Available Resolutions / Formats") }
                                    items(filteredFormats) { format ->
                                        FormatItem(
                                            format = format, 
                                            isSelected = format.formatId == download?.format,
                                            showDownloadButton = true,
                                            onDownloadClick = {
                                                download?.let { dl ->
                                                    viewModel.startDownloadWithFormat(format.formatId, dl.gid ?: "")
                                                }
                                            },
                                            onClick = {
                                                if (download?.status == "Pending") {
                                                    download?.gid?.let { gid ->
                                                        viewModel.updateFormatSelection(gid, format.formatId, format.formatId)
                                                    }
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                            */
                        } else {
                            // FILE / TORRENT LAYOUT
                            val isTorrent = isTorrentDownload
                            if (showOverview) {
                                item {
                                    FileHeader(
                                        title = download?.title ?: "File Download", 
                                        url = if (aria2Task?.infoHash != null) "Info Hash: ${aria2Task?.infoHash}" else download?.url,
                                        source = download?.source
                                    )
                                }
                                
                                item {
                                    MainProgressBar(download)
                                }
                                if (isTorrent) {
                                    item {
                                        TorrentOverviewStatsSection(
                                            task = aria2Task,
                                            download = download
                                        )
                                    }
                                }
                            }

                            if (isTorrent && showNetwork) {
                                if (download?.engine == "aria2") {
                                    item {
                                        download?.let { dl ->
                                            AriaNetworkControlsSection(
                                                download = dl,
                                                canEdit = canEditDownloadControls,
                                                isCompleted = isDownloadCompleted,
                                                seedingEnabled = seedingEnabled,
                                                stagedDownloadSpeed = stagedDL,
                                                stagedUploadSpeed = stagedUL,
                                                onToggleSequential = { viewModel.toggleSequential(dl.gid ?: dl.url, it) },
                                                onDownloadSpeedChange = { viewModel.setStagedDownloadSpeed(it) },
                                                onUploadSpeedChange = { viewModel.setStagedUploadSpeed(it) }
                                            )
                                        }
                                    }
                                }
                                item {
                                    TorrentStatsSection(
                                        task = aria2Task,
                                        download = download,
                                        onOpenNetworkSettings = {
                                            try {
                                                context.startActivity(
                                                    Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
                                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    }
                                                )
                                            } catch (_: Exception) {
                                                Toast.makeText(context, "Cannot open network settings", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        onRetryTorrent = {
                                            val gid = download?.gid
                                            if (!gid.isNullOrBlank()) {
                                                viewModel.startDownload(gid)
                                            } else {
                                                viewModel.loadDownload(id)
                                            }
                                        }
                                    )
                                }
                                item {
                                    TrackerManagementSection(
                                        trackers = trackerList,
                                        newTrackerUrl = newTrackerUrl,
                                        onTrackerInputChange = { newTrackerUrl = it },
                                        onAddTracker = {
                                            if (newTrackerUrl.isNotBlank()) {
                                                viewModel.addTracker(newTrackerUrl)
                                                newTrackerUrl = ""
                                            }
                                        },
                                        onRemoveTracker = { viewModel.removeTracker(it) },
                                        onApplyTrackers = { viewModel.applyTrackers() },
                                        onReannounce = { viewModel.reannounceTrackers() },
                                        enabled = !isDownloadCompleted
                                    )
                                }
                            } else {
                                if (showOverview && !isTorrent) {
                                    item { FileStatsSection(aria2Task, download) }
                                }
                                if (showNetwork && !isTorrent && download?.engine != "aria2") {
                                    item { EmptyDetailsTabState("Network diagnostics are available for torrent downloads.") }
                                }
                            }

                            if (showOverview) {
                                item {
                                    OverviewControlsSection(
                                        download = download,
                                        priority = taskPriority,
                                        onPriorityChange = { viewModel.updateTaskPriority(it) },
                                        onScheduleChange = { key, time -> viewModel.updateScheduledStartTime(key, time) },
                                        enabled = !isDownloadCompleted
                                    )
                                }
                            }
                            if (showAdvanced) {
                                item {
                                    AdvancedRetryPolicySection(
                                        backoffMinutes = retryBackoffMinutes,
                                        maxAttempts = retryMaxAttempts,
                                        hasCustomPolicy = hasCustomRetryPolicy,
                                        onBackoffChange = { viewModel.updateRetryBackoffMinutes(it) },
                                        onMaxAttemptsChange = { viewModel.updateRetryMaxAttempts(it) },
                                        onSave = { viewModel.saveRetryPolicy() },
                                        enabled = !isDownloadCompleted
                                    )
                                }
                            }
                            if (showFiles && isTorrentDownload && download?.engine == "aria2") {
                                if (files.isNotEmpty()) {
                                    item {
                                        TorrentFileProgressMapSection(
                                            files = files,
                                            parentStatus = download?.status
                                        )
                                    }
                                    val selectedCount = files.count { it.selected == "true" }
                                    val selectedBytes = files
                                        .filter { it.selected == "true" }
                                        .sumOf { it.length.toLongOrNull() ?: 0L }

                                    item {
                                        Text(
                                            text = "Content (${files.size} files)",
                                            modifier = Modifier.padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xs),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onBackground,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    item {
                                        Surface(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xs),
                                            shape = RoundedCornerShape(AppShape.mediumPlus),
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.15f))
                                        ) {
                                            Column(modifier = Modifier.padding(AppSpacing.md)) {
                                                Text(
                                                    text = "Selected $selectedCount/${files.size} • ${formatSize(selectedBytes)}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Spacer(modifier = Modifier.height(AppSpacing.sm))
                                                Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                                                    AssistChip(
                                                        enabled = aria2Task != null && !isDownloadCompleted,
                                                        onClick = {
                                                            download?.gid?.let { gid ->
                                                                viewModel.selectAllTorrentFiles(gid)
                                                            }
                                                        },
                                                        label = { Text("Select All") }
                                                    )
                                                    AssistChip(
                                                        enabled = aria2Task != null && !isDownloadCompleted,
                                                        onClick = {
                                                            download?.gid?.let { gid ->
                                                                viewModel.clearAllTorrentFiles(gid)
                                                            }
                                                        },
                                                        label = { Text("Uncheck All") }
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    items(
                                        items = visibleTorrentEntries,
                                        key = { it.id }
                                    ) { entry ->
                                        if (entry.isDirectory) {
                                            TorrentDirectoryItem(
                                                name = entry.name,
                                                depth = entry.depth,
                                                expanded = entry.id in expandedTorrentDirectoryIds,
                                                onClick = {
                                                    expandedTorrentDirectoryIds =
                                                        if (entry.id in expandedTorrentDirectoryIds) {
                                                            expandedTorrentDirectoryIds - entry.id
                                                        } else {
                                                            expandedTorrentDirectoryIds + entry.id
                                                        }
                                                }
                                            )
                                        } else {
                                            val ariaFile = entry.file ?: return@items
                                            val canOpenFromRow = download?.status == "Completed" || download?.status == "Seeding"
                                            val showCheckbox = !canOpenFromRow
                                            SelectableTorrentFileItem(
                                                ariaFile = ariaFile,
                                                parentStatus = download?.status,
                                                isChecked = ariaFile.selected == "true",
                                                displayName = entry.name,
                                                depth = entry.depth,
                                                enabled = aria2Task != null && !isDownloadCompleted,
                                                showCheckbox = showCheckbox,
                                                onFileClick = if (canOpenFromRow) {
                                                    {
                                                        openTorrentFileFromRow(
                                                            navController = navController,
                                                            context = context,
                                                            path = ariaFile.path,
                                                            title = entry.name
                                                        )
                                                    }
                                                } else null,
                                                onToggle = { isChecked ->
                                                    download?.gid?.let { gid ->
                                                        viewModel.toggleFileSelection(gid, ariaFile.index, isChecked)
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                                if (files.isEmpty()) {
                                    item { EmptyDetailsTabState("No file entries available yet.") }
                                }
                            }
                        }
                        
                        if (error != null && metadata == null && aria2Task == null && files.isEmpty()) {
                            item {
                                Box(modifier = Modifier.fillMaxWidth().padding(AppSpacing.xxl), contentAlignment = Alignment.Center) {
                                    Text(error!!, color = Color.LightGray, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                        item { Spacer(modifier = Modifier.height(140.dp)) }
                    }
                }
            }
            
            val hasStagedChanges by viewModel.hasStagedChanges.collectAsState()

            // Bottom Action Bar (Apply/Discard OR Main Button)
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
            ) {
                if (hasStagedChanges) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = AppSpacing.xl, end = AppSpacing.xl, bottom = AppSpacing.xxl, top = AppSpacing.lg),
                        shape = RoundedCornerShape(AppShape.sectionCard),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                        tonalElevation = AppSpacing.sm,
                        shadowElevation = AppSpacing.md,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(AppSpacing.md),
                            horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Discard Button - More subtle
                            FilledTonalButton(
                                onClick = { viewModel.discardChanges() },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                shape = RoundedCornerShape(AppShape.cardCompact),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                                )
                            ) {
                                Icon(Icons.Default.Close, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(AppSpacing.sm))
                                Text("Discard", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }

                            // Apply Button - High Prominence
                            Button(
                                onClick = { viewModel.applyChanges() },
                                modifier = Modifier
                                    .weight(1.5f)
                                    .height(48.dp),
                                shape = RoundedCornerShape(AppShape.cardCompact),
                                elevation = ButtonDefaults.buttonElevation(defaultElevation = AppSpacing.xs),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                )
                            ) {
                                Icon(Icons.Default.Check, null, modifier = Modifier.size(AppSpacing.s20))
                                Spacer(Modifier.width(AppSpacing.sm))
                                Text("Apply Changes", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                        }
                    }
                }
 else {
                    // Normal Padding for the main buttons when no changes staged
                    Spacer(modifier = Modifier.height(AppSpacing.xl))
                }

                val statusForButton = download?.status
                val isCompleted = statusForButton == "Completed"
                val isError = statusForButton == "Error" || statusForButton?.startsWith("Error") == true
                val isRunning = statusForButton == "Downloading" || statusForButton == "Starting" || statusForButton == "Seeding" || statusForButton?.startsWith("Waiting") == true
                val isPaused = statusForButton == "Paused"
                val isPendingYt = statusForButton == "Pending" && download?.engine == "yt-dlp"
                val completedResolvedPath = remember(download?.filePath, download?.title, statusForButton) {
                    if (statusForButton == "Completed") {
                        resolveExistingDownloadPath(download?.filePath, download?.title)
                    } else {
                        null
                    }
                }

                val showMainButton = isCompleted || isError || isRunning || isPaused || isPendingYt
                val isTorrent = isTorrentDownload
                val isCompletedMedia = if (isCompleted) {
                    download?.let { dl ->
                        dl.engine == "yt-dlp" || isPlayableMediaPath(completedResolvedPath)
                    } == true
                } else {
                    false
                }
                val showSeedButton = seedingEnabled && isCompleted && isTorrent
                val showPrimaryButton = !isCompleted || !isTorrent || isCompletedMedia
                val showActionRow = showMainButton && (showSeedButton || showPrimaryButton)

                if (showActionRow) {
                    
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = AppSpacing.xl, end = AppSpacing.xl, bottom = AppSpacing.s28),
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)
                    ) {
                        if (showSeedButton) {
                            Button(
                                onClick = { 
                                    if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    download?.gid?.let { gid ->
                                        viewModel.reseed(gid)
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                ),
                                shape = RoundedCornerShape(AppShape.sectionCard),
                                elevation = ButtonDefaults.buttonElevation(defaultElevation = AppSpacing.xxs)
                            ) {
                                Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(AppSpacing.s20))
                                Spacer(modifier = Modifier.width(AppSpacing.sm))
                                Text("Seed", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                        }

                        if (showPrimaryButton) {
                            Button(
                            onClick = { 
                                val dl = download ?: return@Button
                                if (isCompleted) {
                                    val currentPath = completedResolvedPath ?: resolveExistingDownloadPath(dl.filePath, dl.title)
                                    
                                    currentPath?.let { path ->
                                        val isMedia = isPlayableMediaPath(path) || dl.engine == "yt-dlp"

                                        if (isMedia) {
                                            val uri = if (path.startsWith("/")) "file://$path" else path
                                            navController.navigate(com.rabbit.downloader.ui.navigation.Screen.Player.createRoute(uri, dl.title ?: "Video"))
                                        } else {
                                            openFile(context, path)
                                        }
                                    } ?: run {
                                        Toast.makeText(context, "Cannot open: file path unknown", Toast.LENGTH_SHORT).show()
                                    }
                                } else if (isRunning || isPaused) {
                                    if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    dl.gid?.let { gid ->
                                        viewModel.togglePauseResume(gid)
                                    }
                                } else {
                                    // Error or Pending Start
                                    if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    dl.gid?.let { gid ->
                                        viewModel.startDownload(gid)
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(if (showSeedButton) 1.4f else 1f)
                                .height(48.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            shape = RoundedCornerShape(AppShape.sectionCard),
                            elevation = ButtonDefaults.buttonElevation(defaultElevation = AppSpacing.xxs)
                        ) {
                            val isMedia = isCompletedMedia

                            val icon = when {
                                isCompleted -> if (isMedia) Icons.Default.PlayArrow else Icons.Default.OpenInNew
                                isRunning -> Icons.Default.Pause
                                else -> Icons.Default.PlayArrow
                            }
                            
                            val text = when {
                                isCompleted -> if (isMedia) "Watch Now" else "Open Now"
                                isError -> "Retry Download"
                                isRunning -> "Pause Download"
                                isPaused -> "Resume Download"
                                else -> "Start Download"
                            }

                            Icon(
                                imageVector = icon,
                                contentDescription = null, 
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(AppSpacing.sm))
                            Text(
                                text = text, 
                                color = MaterialTheme.colorScheme.onPrimary, 
                                fontWeight = FontWeight.Bold, 
                                fontSize = 14.sp
                            )
                        }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DetailsTabBar(
    tabs: List<String>,
    selectedTab: String,
    onSelect: (String) -> Unit
) {
    ScrollableTabRow(
        selectedTabIndex = tabs.indexOf(selectedTab).coerceAtLeast(0),
        edgePadding = AppSpacing.md,
        containerColor = MaterialTheme.colorScheme.background
    ) {
        tabs.forEachIndexed { index, label ->
            Tab(
                selected = tabs.getOrNull(index) == selectedTab,
                onClick = { onSelect(label) },
                text = {
                    Text(
                        text = label,
                        fontWeight = if (label == selectedTab) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            )
        }
    }
}

@Composable
fun EmptyDetailsTabState(message: String) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.s10),
        shape = RoundedCornerShape(AppShape.medium),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(AppSpacing.s14)
        )
    }
}

@Composable
fun SectionHeader(text: String) {
    Column(modifier = Modifier.padding(AppSpacing.lg)) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(AppSpacing.md))
    }
}

@Composable
@androidx.annotation.OptIn(UnstableApi::class)
fun VideoPlayerPreview(
    title: String?,
    thumbnail: String?, 
    videoPath: String?, 
    url: String?, 
    isCompleted: Boolean
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = remember(context) { context.findActivity() }
    
    // Determine the source: use local file if it exists, otherwise maybe try URL if it's play-able
    val mediaSource = remember(videoPath, url, isCompleted, title) {
        var finalPath = resolveExistingDownloadPath(videoPath, title)
        
        // Path Rescue: Try to find the file if it's supposed to be finished but path is lost
        if (isCompleted && (finalPath == null || !File(finalPath).exists() || File(finalPath).isDirectory)) {
            finalPath = resolveExistingDownloadPath(finalPath, title)
        }

        // Final check: if it's a directory (like a multi-file torrent), try to pick the largest video file inside
        if (finalPath != null && File(finalPath).exists()) {
            val file = File(finalPath)
            if (file.isDirectory) {
                val largestVideo = file.walkTopDown().filter { 
                    it.isFile && !it.name.contains(".part") && 
                    listOf("mp4", "mkv", "webm", "avi", "mov").any { ext -> it.extension.equals(ext, ignoreCase = true) }
                }.maxByOrNull { it.length() }
                
                if (largestVideo != null) {
                    android.net.Uri.fromFile(largestVideo)
                } else null
            } else {
                val name = file.name.lowercase()
                val isTemp = name.endsWith(".part") || name.endsWith(".aria2") || 
                             name.endsWith(".ytdl") || name.endsWith(".temp") || 
                             name.endsWith(".tmp")
                
                if (!isTemp) android.net.Uri.fromFile(file) else null
            }
        } else if (isCompleted && url != null && (url.startsWith("http") || url.startsWith("https")) && 
                  (url.contains(".mp4") || url.contains(".mkv") || url.contains(".webm"))) {
            url.toUri()
        } else {
            null
        }
    }

    var isPlaying by remember { mutableStateOf(false) }

    DisposableEffect(activity, isPlaying) {
        if (isPlaying) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(240.dp)
            .background(Color.Black)
    ) {
        if (!isPlaying || mediaSource == null) {
            // Static Thumbnail View
            AsyncImage(
                model = thumbnail,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            
            // Play Button Overlay
            if (mediaSource != null) {
                IconButton(
                    onClick = { isPlaying = true },
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(64.dp)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.8f), RoundedCornerShape(AppShape.pillLarge))
                ) {
                    Icon(
                        Icons.Default.PlayArrow, 
                        contentDescription = "Play Preview",
                        modifier = Modifier.size(AppSpacing.s40),
                        tint = Color.White
                    )
                }
            }

            // Gradient Overlay
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, MaterialTheme.colorScheme.background),
                            startY = 300f
                        )
                    )
            )
        } else {
            // Actual ExoPlayer View
            var playbackError by remember { mutableStateOf<String?>(null) }

            val exoPlayer = remember(mediaSource) {
                ExoPlayer.Builder(context).build().apply {
                    val uri = mediaSource
                    val uriText = uri.toString()
                    val dataSourceFactory = androidx.media3.datasource.DefaultDataSource.Factory(context)
                    val mediaItemBuilder = MediaItem.Builder().setUri(uri)
                    val isHlsUrl = uriText.contains("m3u8", ignoreCase = true)
                    if (isHlsUrl) {
                        mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
                    }
                    val mediaItem = mediaItemBuilder.build()
                    val builtSource = if (isHlsUrl) {
                        HlsMediaSource.Factory(dataSourceFactory).createMediaSource(mediaItem)
                    } else {
                        ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(mediaItem)
                    }
                    setMediaSource(builtSource)
                    prepare()
                    playWhenReady = true
                    repeatMode = Player.REPEAT_MODE_ONE
                    
                    addListener(object : Player.Listener {
                        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                            android.util.Log.e("VideoPlayerPreview", "Playback error: ${error.message}", error)
                            playbackError = error.localizedMessage ?: "Playback error"
                        }
                    })
                }
            }

            DisposableEffect(exoPlayer) {
                onDispose {
                    exoPlayer.release()
                }
            }

            // Lifecycle management for ExoPlayer
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_PAUSE -> exoPlayer.pause()
                        Lifecycle.Event.ON_RESUME -> if (isPlaying) exoPlayer.play()
                        else -> {}
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = true
                            setBackgroundColor(android.graphics.Color.BLACK)
                            keepScreenOn = true
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
                
                val error = playbackError
                if (error != null) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(AppSpacing.lg),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = Color.White)
                        Text(error, color = Color.White, textAlign = TextAlign.Center)
                        Button(onClick = { isPlaying = false }) {
                            Text("Go Back")
                        }
                    }
                }
            }
            
            // Close Player Button
            IconButton(
                onClick = { isPlaying = false },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(AppSpacing.sm)
                    .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(AppShape.small))
            ) {
                Icon(Icons.Default.Close, contentDescription = "Close Preview", tint = Color.White)
            }
        }
    }
}

@Composable
fun VideoThumbnailHeader(thumbnail: String?) {
     Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(240.dp)
    ) {
        AsyncImage(
            model = thumbnail,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, MaterialTheme.colorScheme.background),
                        startY = 300f
                    )
                )
        )
    }
}



@Composable
fun VideoInfoSection(title: String, url: String, duration: String, res: String, size: String, source: String? = "App") {
    Column(modifier = Modifier.padding(AppSpacing.lg)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            
            Spacer(modifier = Modifier.width(AppSpacing.sm))
            
            Surface(
                color = if (source == "Remote") MaterialTheme.colorScheme.tertiaryContainer 
                        else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(AppShape.tiny)
            ) {
                Text(
                    text = (source ?: "App").uppercase(),
                    modifier = Modifier.padding(horizontal = AppSpacing.s6, vertical = AppSpacing.xxs),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    color = if (source == "Remote") MaterialTheme.colorScheme.onTertiaryContainer 
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
        Spacer(modifier = Modifier.height(AppSpacing.sm))
        Text(
            text = url,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(AppSpacing.xl))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            InfoItem("Duration", duration)
            InfoItem("Resolution", res)
            InfoItem("Size", size)
        }
    }
}

@Composable
@Suppress("unused")
fun TorrentHeader(title: String, hash: String?) {
    Column(modifier = Modifier.padding(AppSpacing.lg)) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(AppSpacing.sm))
        hash?.let {
            Text(
                text = "Hash: $it",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(AppSpacing.xl))
    }
}

@Composable
fun TorrentStatsSection(
    task: Aria2Task?,
    download: Download?,
    onOpenNetworkSettings: () -> Unit,
    onRetryTorrent: () -> Unit
) {
    Column {
        TorrentDiagnosticsInline(
            task = task,
            download = download,
            onOpenNetworkSettings = onOpenNetworkSettings,
            onRetryTorrent = onRetryTorrent
        )
    }
    Spacer(modifier = Modifier.height(AppSpacing.xl))
}

@Composable
fun TorrentOverviewStatsSection(
    task: Aria2Task?,
    download: Download?
) {
    val eta = stripYtPhase(download?.eta) ?: "--"
    val peers = task?.connections ?: "0"
    val seeds = task?.numSeeders ?: "0"
    val size = formatSize(task?.totalLength?.toLongOrNull() ?: 0L)
    val etaValue = if (download?.status == "Completed") "Done" else eta

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xxs),
        shape = RoundedCornerShape(AppShape.mediumPlus),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.14f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = AppSpacing.lg, vertical = AppSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                    Text(
                        text = "Torrent Overview",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(text = "Live torrent health and size snapshot", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Divider(
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                thickness = 1.dp
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                InfoItem("Peers", peers)
                InfoItem("Seeds", seeds)
                InfoItem("Size", size)
                InfoItem("ETA", etaValue)
            }
        }
    }
}

@Composable
private fun TorrentDiagnosticsInline(
    task: Aria2Task?,
    download: Download?,
    onOpenNetworkSettings: () -> Unit,
    onRetryTorrent: () -> Unit
) {
    val context = LocalContext.current
    val cm = remember(context) { context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager }
    val caps = cm.getNetworkCapabilities(cm.activeNetwork)
    val internetValidated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    val transport = when {
        caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi"
        caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Mobile"
        caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true -> "VPN"
        else -> "Unknown"
    }

    val peers = task?.connections?.toIntOrNull() ?: 0
    val seeders = task?.numSeeders?.toIntOrNull() ?: 0
    val dlSpeed = task?.downloadSpeed?.toLongOrNull() ?: 0L
    val trackers = task?.bittorrent?.announceList
        .orEmpty()
        .flatten()
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .distinct()
        .size
    val isMagnet = download?.url?.startsWith("magnet:", ignoreCase = true) == true
    val isMetadataPending = isMagnet && task?.bittorrent?.info == null
    val activeLike = download?.status == "Downloading" || download?.status == "Starting" || download?.status?.startsWith("Waiting") == true
    val retryEnabled = download?.status != "Completed"

    val hints = buildList<Triple<String, String?, (() -> Unit)?>> {
        if (!internetValidated) {
            add(
                Triple(
                    "Internet not validated. Captive portal/VPN/DNS can block discovery.",
                    "Network settings",
                    onOpenNetworkSettings
                )
            )
        }
        if (trackers == 0) {
            add(
                Triple(
                    "No trackers visible for this torrent task.",
                    "Retry",
                    onRetryTorrent
                )
            )
        }
        if (isMetadataPending && peers == 0) {
            add(
                Triple(
                    "Magnet metadata is not discovered yet. Network may block DHT/tracker traffic.",
                    "Retry",
                    onRetryTorrent
                )
            )
        }
        if (activeLike && peers == 0 && !isMetadataPending) {
            add(
                Triple(
                    "No peer connections. This network may block torrent ports or UDP trackers.",
                    "Network settings",
                    onOpenNetworkSettings
                )
            )
        }
        if (activeLike && peers > 0 && dlSpeed <= 0L) {
            add(
                Triple(
                    "Peers connected but speed is zero. Try more trackers or another swarm.",
                    "Retry",
                    onRetryTorrent
                )
            )
        }
        if (!task?.errorCode.isNullOrBlank() || !task?.errorMessage.isNullOrBlank()) {
            add(
                Triple(
                    "Engine error ${task?.errorCode ?: "-"}: ${task?.errorMessage ?: "Unknown"}",
                    "Retry",
                    onRetryTorrent
                )
            )
        }
        if (isEmpty()) add(Triple("No obvious per-torrent blocker detected.", null, null))
    }

    Spacer(modifier = Modifier.height(AppSpacing.md))
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.lg),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        )
    ) {
        Column(
            modifier = Modifier.padding(AppSpacing.md),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.s6)
        ) {
            Text(
                text = "Torrent Diagnostics",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Network: $transport • Internet: ${if (internetValidated) "OK" else "Not validated"}",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = "Trackers: $trackers • Peers: $peers • Seeders: $seeders • Speed: ${formatRate(dlSpeed)}",
                style = MaterialTheme.typography.bodySmall
            )
            hints.forEach { hint ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "• ${hint.first}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    val hintAction = hint.third
                    if (!hint.second.isNullOrBlank() && hintAction != null) {
                        Spacer(modifier = Modifier.width(AppSpacing.sm))
                        val actionLabel = hint.second ?: ""
                        val isRetryAction = actionLabel.equals("Retry", ignoreCase = true)
                        TextButton(
                            onClick = hintAction,
                            enabled = if (isRetryAction) retryEnabled else true
                        ) {
                            Text(
                                text = actionLabel,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FileHeader(title: String, url: String?, source: String? = "App") {
    Column(modifier = Modifier.padding(AppSpacing.lg)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .clip(RoundedCornerShape(AppShape.medium))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Description, 
                contentDescription = null, 
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(modifier = Modifier.height(AppSpacing.md))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            
            Spacer(modifier = Modifier.width(AppSpacing.sm))
            
            Surface(
                color = if (source == "Remote") MaterialTheme.colorScheme.tertiaryContainer 
                        else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(AppShape.tiny)
            ) {
                Text(
                    text = (source ?: "App").uppercase(),
                    modifier = Modifier.padding(horizontal = AppSpacing.s6, vertical = AppSpacing.xxs),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    color = if (source == "Remote") MaterialTheme.colorScheme.onTertiaryContainer 
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
        Spacer(modifier = Modifier.height(AppSpacing.xs))
        url?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(AppSpacing.sm))
    }
}

@Composable
fun InfoItem(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun FileStatsSection(task: Aria2Task?, download: Download?) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.lg),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            val size = formatSize(task?.totalLength?.toLongOrNull() ?: 0L)
            InfoItem("Size", size)
            InfoItem("Status", download?.status ?: "Unknown")
            
            val eta = stripYtPhase(download?.eta) ?: "--"
            if (download?.status != "Completed" && eta != "--") {
                InfoItem("ETA", eta)
            }
        }
    }
    Spacer(modifier = Modifier.height(AppSpacing.xl))
}

@Composable
fun TrackerManagementSection(
    trackers: List<String>,
    newTrackerUrl: String,
    onTrackerInputChange: (String) -> Unit,
    onAddTracker: () -> Unit,
    onRemoveTracker: (String) -> Unit,
    onApplyTrackers: () -> Unit,
    onReannounce: () -> Unit,
    enabled: Boolean = true
) {
    var showAllTrackers by rememberSaveable(trackers) { mutableStateOf(false) }
    val previewLimit = 6
    val visibleTrackers = if (showAllTrackers) trackers else trackers.take(previewLimit)
    val alpha = if (enabled) 1f else 0.6f

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.sm),
        shape = RoundedCornerShape(AppShape.mediumPlus),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    ) {
        Column(
            modifier = Modifier
                .padding(AppSpacing.md)
                .alpha(alpha),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.s10)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Tracker Management",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold
                )
                if (trackers.isNotEmpty()) {
                    Text(
                        text = "${trackers.size} total",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newTrackerUrl,
                    onValueChange = onTrackerInputChange,
                    label = { Text("Add tracker URL") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    enabled = enabled,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = onAddTracker,
                    enabled = enabled && newTrackerUrl.isNotBlank(),
                    modifier = Modifier.height(56.dp)
                ) {
                    Text("Add")
                }
            }

            if (trackers.isEmpty()) {
                Text(
                    text = "No trackers added yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.s6)) {
                    visibleTrackers.forEach { tracker ->
                        Surface(
                            shape = RoundedCornerShape(AppShape.smPlus),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = AppSpacing.s10, vertical = AppSpacing.sm),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = tracker,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                TextButton(onClick = { onRemoveTracker(tracker) }, enabled = enabled) {
                                    Text("Remove")
                                }
                            }
                        }
                    }
                }
                if (trackers.size > previewLimit) {
                    TextButton(onClick = { showAllTrackers = !showAllTrackers }, enabled = enabled) {
                        Text(
                            if (showAllTrackers) {
                                "Show less"
                            } else {
                                "Show all (${trackers.size})"
                            }
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                OutlinedButton(onClick = onApplyTrackers, enabled = enabled, modifier = Modifier.weight(1f)) {
                    Text("Apply")
                }
                Button(onClick = onReannounce, enabled = enabled, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Autorenew, contentDescription = null, modifier = Modifier.size(AppSpacing.lg))
                    Spacer(modifier = Modifier.width(AppSpacing.s6))
                    Text("Reannounce")
                }
            }
        }
    }
}

@Composable
fun TorrentFileProgressMapSection(files: List<Aria2File>, parentStatus: String?) {
    val selectedFiles = files.filter { it.selected == "true" }
    if (selectedFiles.isEmpty()) return

    fun fileProgress(file: Aria2File): Float {
        if (parentStatus == "Completed" || parentStatus == "Seeding") return 1f
        val total = file.length.toLongOrNull() ?: 0L
        val completed = file.completedLength.toLongOrNull() ?: 0L
        return if (total <= 0L) 0f else (completed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    }

    val progressBlocks = selectedFiles.map { fileProgress(it) }
    val completedCount = progressBlocks.count { it >= 1f }
    val rows = progressBlocks.chunked(20)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xs),
        shape = RoundedCornerShape(AppShape.mediumPlus),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)
        ) {
            Text(
                text = "Torrent File Progress Map",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Completed $completedCount/${selectedFiles.size} selected files",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            rows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                    row.forEach { progress ->
                        val color = when {
                            progress >= 1f -> MaterialTheme.colorScheme.primary
                            progress >= 0.5f -> MaterialTheme.colorScheme.tertiary
                            progress > 0f -> MaterialTheme.colorScheme.secondary
                            else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(AppSpacing.s10)
                                .clip(RoundedCornerShape(3.dp))
                                .background(color)
                        )
                    }
                    if (row.size < 20) {
                        repeat(20 - row.size) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(AppSpacing.s10)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(Color.Transparent)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MediaFileEntry(
    title: String,
    path: String?,
    size: String,
    status: String?,
    onOpen: () -> Unit
) {
    val canOpen = (status == "Completed" || status == "Seeding") && !path.isNullOrBlank()
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xs),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(AppShape.medium)
    ) {
        Column(modifier = Modifier.padding(AppSpacing.s14), verticalArrangement = Arrangement.spacedBy(AppSpacing.s6)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                Icon(
                    imageVector = Icons.Default.Description,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "Size: $size",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Status: ${status ?: "Unknown"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!path.isNullOrBlank()) {
                Text(
                    text = path,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Button(
                onClick = onOpen,
                enabled = canOpen,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(AppShape.smPlus)
            ) {
                Text(if (canOpen) "Open File" else "File Not Ready")
            }
        }
    }
}

@Composable
private fun OverviewControlsSection(
    download: Download?,
    priority: String,
    onPriorityChange: (String) -> Unit,
    onScheduleChange: (String, Long?) -> Unit,
    enabled: Boolean
) {
    PrioritySection(
        current = priority,
        onChange = onPriorityChange,
        enabled = enabled
    )
    ScheduleSection(download = download, onScheduleChange = { time ->
        download?.let { onScheduleChange(it.gid ?: it.url, time) }
    })
}

@Composable
private fun AdvancedRetryPolicySection(
    backoffMinutes: String,
    maxAttempts: String,
    hasCustomPolicy: Boolean,
    onBackoffChange: (String) -> Unit,
    onMaxAttemptsChange: (String) -> Unit,
    onSave: () -> Unit,
    enabled: Boolean
) {
    RetryPolicySection(
        backoffMinutes = backoffMinutes,
        maxAttempts = maxAttempts,
        hasCustomPolicy = hasCustomPolicy,
        onBackoffChange = onBackoffChange,
        onMaxAttemptsChange = onMaxAttemptsChange,
        onSave = onSave,
        enabled = enabled
    )
}

@Composable
private fun AriaNetworkControlsSection(
    download: Download,
    canEdit: Boolean,
    isCompleted: Boolean,
    seedingEnabled: Boolean,
    stagedDownloadSpeed: Long?,
    stagedUploadSpeed: Long?,
    onToggleSequential: (Boolean) -> Unit,
    onDownloadSpeedChange: (Long) -> Unit,
    onUploadSpeedChange: (Long) -> Unit
) {
    val alpha = if (canEdit) 1f else 0.5f

    SequentialDownloadSection(
        download = download,
        canEdit = canEdit,
        isCompleted = isCompleted,
        onToggle = onToggleSequential
    )
    Spacer(modifier = Modifier.height(AppSpacing.sm))
    Column(modifier = Modifier.alpha(alpha)) {
        SpeedLimitSection(
            title = "Download Speed Limit",
            currentValue = stagedDownloadSpeed ?: download.maxDownloadSpeed,
            onValueChange = { if (canEdit) onDownloadSpeedChange(it) },
            enabled = canEdit
        )
        if (seedingEnabled) {
            Spacer(modifier = Modifier.height(AppSpacing.sm))
            SpeedLimitSection(
                title = "Upload Speed Limit",
                currentValue = stagedUploadSpeed ?: download.maxUploadSpeed,
                onValueChange = { if (canEdit) onUploadSpeedChange(it) },
                enabled = canEdit
            )
        }
    }
}

@Composable
fun PrioritySection(current: String, onChange: (String) -> Unit, enabled: Boolean = true) {
    val options = listOf("High", "Normal", "Low")
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.sm),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        shape = RoundedCornerShape(AppShape.mediumPlus)
    ) {
        Column(modifier = Modifier.padding(AppSpacing.md), verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
            Text(
                text = "Queue Priority",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                options.forEach { p ->
                    FilterChip(
                        selected = current == p,
                        enabled = enabled,
                        onClick = { onChange(p) },
                        label = { Text(p) }
                    )
                }
            }
        }
    }
}

@Composable
fun SequentialDownloadSection(
    download: Download,
    canEdit: Boolean,
    isCompleted: Boolean,
    onToggle: (Boolean) -> Unit
) {
    val alpha = if (canEdit) 1f else 0.5f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = SettingsUiTokens.rowPaddingHorizontal, vertical = AppSpacing.sm)
            .clip(RoundedCornerShape(AppShape.chip))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .clickable(enabled = canEdit) { onToggle(!download.isSequential) }
            .padding(SettingsUiTokens.rowPaddingHorizontal),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).alpha(alpha)) {
            Text(
                if (download.engine == "yt-dlp") "Turbo Sequential" else "Sequential Download",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                if (isCompleted) {
                    "Completed downloads are read-only"
                } else if (download.engine == "yt-dlp") {
                    "Download video pieces in order (improves stability)"
                } else {
                    "Download pieces in order (useful for previewing)"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = download.isSequential,
            onCheckedChange = onToggle,
            enabled = canEdit,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.primary,
                checkedTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                uncheckedThumbColor = MaterialTheme.colorScheme.outline,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                disabledCheckedThumbColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                disabledUncheckedThumbColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
            )
        )
    }
}

@Composable
fun TorrentDirectoryItem(
    name: String,
    depth: Int,
    expanded: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppShape.smPlus))
            .clickable(onClick = onClick)
            .padding(
                start = (depth * 16).dp + AppSpacing.xl,
                end = AppSpacing.lg,
                top = AppSpacing.xs,
                bottom = AppSpacing.xs
            ),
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
            text = name,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun SelectableTorrentFileItem(
    ariaFile: Aria2File, 
    parentStatus: String?,
    isChecked: Boolean, 
    displayName: String = File(ariaFile.path).name.ifBlank { "File ${ariaFile.index}" },
    depth: Int = 0,
    enabled: Boolean = true,
    showCheckbox: Boolean = true,
    onFileClick: (() -> Unit)? = null,
    onToggle: (Boolean) -> Unit
) {
    val progress = try {
        if (parentStatus == "Completed" || parentStatus == "Seeding") {
            1.0
        } else {
            val total = ariaFile.length.toDoubleOrNull() ?: 0.0
            val completed = ariaFile.completedLength.toDoubleOrNull() ?: 0.0
            if (total > 0) (completed / total) else 0.0
        }
    } catch(_: Exception) { 0.0 }

    val animatedProgress by animateFloatAsState(
        targetValue = progress.toFloat(),
        animationSpec = ProgressIndicatorDefaults.ProgressAnimationSpec,
        label = "selectableFileProgress"
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = (depth * 16).dp + AppSpacing.lg,
                end = AppSpacing.lg,
                top = AppSpacing.xxs,
                bottom = AppSpacing.xxs
            )
            .then(
                if (onFileClick != null) {
                    Modifier.clickable { onFileClick() }
                } else {
                    Modifier
                }
            ),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(AppShape.medium),
        border = if (isChecked) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)) else null
    ) {
        Column(modifier = Modifier.padding(AppSpacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showCheckbox) {
                    Checkbox(
                        checked = isChecked,
                        onCheckedChange = onToggle,
                        enabled = enabled,
                        colors = CheckboxDefaults.colors(
                            checkedColor = MaterialTheme.colorScheme.primary,
                            uncheckedColor = MaterialTheme.colorScheme.outline
                        )
                    )
                    Spacer(modifier = Modifier.width(AppSpacing.sm))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayName,
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = formatSize(ariaFile.length.toLongOrNull() ?: 0L),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
            if (showCheckbox && isChecked) {
                Spacer(modifier = Modifier.height(AppSpacing.md))
                val fileStatus = when {
                    progress >= 1.0 -> "Completed"
                    parentStatus == "Paused" || parentStatus == "Stopped" -> "Paused"
                    parentStatus == "Error" -> "Error"
                    parentStatus == "Starting" -> "Starting"
                    else -> "Downloading..."
                }
                
                val fileStatusColor = when (fileStatus) {
                    "Completed" -> MaterialTheme.colorScheme.primary
                    "Starting" -> MaterialTheme.colorScheme.primary
                    "Downloading..." -> Color(0xFF1E88E5)
                    "Error" -> Color(0xFFE53935)
                    else -> Color.Gray
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = AppSpacing.s40),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = fileStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = fileStatusColor,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = " • ${String.format(java.util.Locale.US, "%.1f", progress * 100)}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(AppSpacing.sm))
                LinearProgressIndicator(
                    progress = animatedProgress,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = AppSpacing.s40)
                        .height(AppSpacing.sm),
                    color = fileStatusColor,
                    trackColor = fileStatusColor.copy(alpha = 0.2f),
                    strokeCap = StrokeCap.Round
                )
            }
        }
    }
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0) return "0.0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val digitGroups = (kotlin.math.log10(bytes.toDouble()) / kotlin.math.log10(1024.0)).toInt()
    return String.format(Locale.US, "%.2f %s", bytes / (1024.0.pow(digitGroups.toDouble())), units[digitGroups])
}

private fun shareText(context: Context, text: String) {
    try {
        val intent = Intent(Intent.ACTION_SEND).apply {
            this.type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, "Share Link via"))
    } catch (e: Exception) {
        Toast.makeText(context, "Error sharing link: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}

private fun shareFile(context: Context, path: String) {
    val file = File(path)
    if (!file.exists()) {
        Toast.makeText(context, "File not found: ${file.name}", Toast.LENGTH_SHORT).show()
        return
    }
    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val ext = file.extension.lowercase()
        val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
        val intent = Intent(Intent.ACTION_SEND).apply {
            this.type = type
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share via"))
    } catch (e: Exception) { 
        e.printStackTrace()
        Toast.makeText(context, "Error sharing: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}

private fun openFile(context: Context, path: String) {
    val file = File(path)
    if (!file.exists()) {
        Toast.makeText(context, "File not found: ${file.name}", Toast.LENGTH_SHORT).show()
        return
    }
    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val ext = file.extension.lowercase()
        val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, type)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(Intent.createChooser(intent, "Open with"))
        } catch (_: ActivityNotFoundException) {
            val fallbackIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(fallbackIntent, "Open with"))
        }
    } catch (_: SecurityException) {
        showMediaPermissionSettingsHint(context)
    } catch (e: Exception) { 
        e.printStackTrace()
        Toast.makeText(context, "Error opening file: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}

private fun showMediaPermissionSettingsHint(context: Context) {
    Toast.makeText(
        context,
        "Media permission required for this action. Grant Photos/Videos access in App Settings.",
        Toast.LENGTH_LONG
    ).show()
    try {
        val intent = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = "package:${context.packageName}".toUri()
        }
        context.startActivity(intent)
    } catch (_: Exception) {
    }
}

private fun resolveExistingDownloadPath(filePath: String?, title: String?): String? {
    if (!filePath.isNullOrBlank()) {
        val direct = File(filePath)
        if (direct.exists()) return direct.absolutePath
    }

    val dir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
    val rabbitDir = File(dir, "Rabbit")
    if (!rabbitDir.exists()) return null

    val searchTitle = (title ?: "").trim().lowercase()
    val candidates = rabbitDir.walkTopDown()
        .maxDepth(4)
        .filter { it.isFile }
        .filterNot { it.name.lowercase().endsWith(".part") || it.name.lowercase().endsWith(".aria2") || it.name.lowercase().endsWith(".ytdl") || it.name.lowercase().endsWith(".temp") || it.name.lowercase().endsWith(".tmp") }
        .toList()

    if (searchTitle.isBlank()) return candidates.maxByOrNull { it.lastModified() }?.absolutePath

    val exact = candidates.firstOrNull { it.name.equals(searchTitle, ignoreCase = true) }
    if (exact != null) return exact.absolutePath

    val loose = candidates
        .filter { file ->
            val n = file.name.lowercase()
            n.contains(searchTitle) || (searchTitle.length > 5 && n.contains(searchTitle.take(10)))
        }
        .maxByOrNull { it.lastModified() }

    return loose?.absolutePath
}

private fun isPlayableMediaPath(path: String?): Boolean {
    if (path.isNullOrBlank()) return false
    val ext = File(path).extension.lowercase()
    return ext in setOf("mp4", "mkv", "webm", "avi", "mov", "mp3", "m4a", "wav", "flac", "ogg", "opus")
}


@Composable
fun FormatItem(
    format: VideoFormat, 
    isSelected: Boolean = false, 
    showDownloadButton: Boolean = false,
    onDownloadClick: () -> Unit = {},
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xs)
            .clickable { onClick() },
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(AppShape.medium),
        border = if (isSelected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null
    ) {
        Row(
            modifier = Modifier.padding(AppSpacing.lg),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${format.ext.uppercase()} - ${format.note ?: "No Note"}",
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold
                )
                val isAudio = format.resolution == null || format.resolution.contains("audio only", ignoreCase = true)
                val subText = if (isAudio) {
                    val bitrate = format.abr?.let { " • ${it.toInt()}kbps" } ?: ""
                    "Audio Quality$bitrate • ID: ${format.formatId}"
                } else {
                    "Resolution: ${format.resolution ?: "N/A"} • ID: ${format.formatId}"
                }

                Text(
                    text = subText,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            
            format.filesize?.let {
                val sizeStr = if (it > 1024 * 1024 * 1024) String.format(Locale.US, "%.2f GB", it / (1024.0 * 1024 * 1024))
                              else String.format(Locale.US, "%.2f MB", it / (1024.0 * 1024))
                
                Text(
                    text = sizeStr,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            
            if (showDownloadButton) {
                Spacer(modifier = Modifier.width(AppSpacing.md))
                Button(
                    onClick = onDownloadClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    shape = RoundedCornerShape(AppShape.small),
                    contentPadding = PaddingValues(horizontal = AppSpacing.md, vertical = AppSpacing.s6)
                ) {
                    Text("Download", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

private fun formatDuration(seconds: Int): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}

@Composable
fun MainProgressBar(download: Download?) {
    if (download == null || download.status == "Pending") return
    
    val progress = download.progress
    
    Column(modifier = Modifier.padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xs)) {
        val normalizedStatus = DownloadStatus.fromRaw(download.status)
        val statusColor = when {
            normalizedStatus.isWaiting() -> Color(0xFFFB8C00) // Orange
            normalizedStatus == DownloadStatus.COMPLETED -> MaterialTheme.colorScheme.primary
            normalizedStatus == DownloadStatus.SEEDING -> Color(0xFF4CAF50)
            normalizedStatus == DownloadStatus.STARTING -> MaterialTheme.colorScheme.primary
            normalizedStatus == DownloadStatus.DOWNLOADING -> Color(0xFF1E88E5)
            normalizedStatus == DownloadStatus.ERROR -> Color(0xFFE53935)
            else -> Color.Gray
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = download.status ?: "Pending",
                style = MaterialTheme.typography.bodySmall,
                color = statusColor,
                fontWeight = FontWeight.Bold
            )
            val ytPhase = extractYtPhase(download.eta)
            if (download.engine == "yt-dlp" && ytPhase != null) {
                Spacer(modifier = Modifier.width(AppSpacing.s6))
                Icon(
                    imageVector = when (ytPhase) {
                        "audio" -> Icons.Default.Audiotrack
                        "merging" -> Icons.Default.Autorenew
                        "merged" -> Icons.Default.DoneAll
                        else -> Icons.Default.Movie
                    },
                    contentDescription = ytPhase,
                    modifier = Modifier.size(AppSpacing.s14),
                    tint = statusColor
                )
            }
            Text(
                text = " • ${String.format(Locale.US, "%.1f", progress)}%",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (download.status != "Completed" && download.status != "Paused") {
                val dlSpeed = download.downloadSpeed ?: "0.00 B/s"
                val upSpeed = download.uploadSpeed ?: "0.00 B/s"
                
                if (download.status == "Seeding") {
                    Text(
                        text = " • ↑ $upSpeed",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else if (dlSpeed != "0.00 B/s" && dlSpeed != "0.00 KB/s" && dlSpeed != "0.00 MB/s") {
                    Text(
                        text = " • ↓ $dlSpeed",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    // Show upload too if it's significant
                    if (upSpeed != "0.00 B/s" && upSpeed != "0.00 KB/s" && upSpeed != "0.00 MB/s") {
                        Text(
                            text = " ↑ $upSpeed",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(AppSpacing.xs))
        
        val animatedProgress by animateFloatAsState(
            targetValue = progress / 100f,
            animationSpec = ProgressIndicatorDefaults.ProgressAnimationSpec,
            label = "progress"
        )

        // statusColor defined above

        LinearProgressIndicator(
            progress = animatedProgress,
            modifier = Modifier
                .fillMaxWidth()
                .height(AppSpacing.sm),
            color = statusColor,
            trackColor = statusColor.copy(alpha = 0.2f),
            strokeCap = StrokeCap.Round
        )
        Spacer(modifier = Modifier.height(AppSpacing.sm))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeedLimitSection(
    title: String,
    currentValue: Long,
    onValueChange: (Long) -> Unit,
    enabled: Boolean = true
) {
    val isDownload = title.contains("Download", ignoreCase = true)
    val icon = if (isDownload) "↓" else "↑"
    val accentColor = if (isDownload) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    val alpha = if (enabled) 1f else 0.5f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.sm)
            .clip(RoundedCornerShape(AppShape.sectionCard))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
            .padding(AppSpacing.lg)
            .alpha(alpha)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(AppSpacing.xxl)
                        .clip(RoundedCornerShape(AppShape.small))
                        .background(accentColor.copy(alpha = 0.1f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = icon,
                        color = accentColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                }
                Spacer(modifier = Modifier.width(AppSpacing.md))
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold
                )
            }
            
            Text(
                text = if (currentValue <= 0L) "Unlimited" else formatSpeedBytes(currentValue),
                style = MaterialTheme.typography.bodyMedium,
                color = if (currentValue <= 0L) accentColor else MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.ExtraBold
            )
        }
        
        Spacer(modifier = Modifier.height(AppSpacing.sm))
        
        val sliderValue = remember(currentValue) {
            if (currentValue <= 0L) 0f
            else {
                val min = 10.0 * 1024.0
                val max = 100.0 * 1024 * 1024.0
                val logMin = ln(min)
                val logMax = ln(max)
                val logVal = ln(currentValue.toDouble().coerceIn(min, max))
                (1f + 99f * (logVal - logMin) / (logMax - logMin)).toFloat()
            }
        }

        Slider(
            value = sliderValue,
            onValueChange = { v ->
                if (v < 0.5f) {
                    onValueChange(0)
                } else {
                    val min = 10.0 * 1024.0
                    val max = 100.0 * 1024 * 1024.0
                    val logMin = ln(min)
                    val logMax = ln(max)
                    val logVal = logMin + (logMax - logMin) * ((v - 1f) / 99f)
                    onValueChange(exp(logVal).toLong())
                }
            },
            valueRange = 0f..100f,
            enabled = enabled,
            thumb = {
                // Vertical bar thumb as seen in modern M3 sliders
                Box(
                    modifier = Modifier
                        .size(width = AppSpacing.xs, height = AppSpacing.xxl)
                        .clip(RoundedCornerShape(AppSpacing.xxs))
                        .background(if (enabled) accentColor else accentColor.copy(alpha = 0.5f))
                )
            },
            track = { _ ->
                val fraction = (sliderValue - 0f) / (100f - 0f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(18.dp) // Thick track
                        .clip(RoundedCornerShape(9.dp))
                        .background(accentColor.copy(alpha = 0.2f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .fillMaxHeight()
                            .background(if (enabled) accentColor else accentColor.copy(alpha = 0.5f))
                    )
                }
            },
            colors = SliderDefaults.colors(
                activeTrackColor = Color.Transparent,
                inactiveTrackColor = Color.Transparent,
                disabledThumbColor = accentColor.copy(alpha = 0.5f),
                disabledActiveTrackColor = Color.Transparent,
                disabledInactiveTrackColor = Color.Transparent
            )
        )

        // Presets
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)
        ) {
            val presets = listOf(
                Pair("Unlimited", 0L),
                Pair("500 KB", 500L * 1024),
                Pair("2 MB", 2L * 1024 * 1024),
                Pair("5 MB", 5L * 1024 * 1024)
            )
            
            presets.forEach { (label, value) ->
                val isSelected = (value == 0L && currentValue <= 0L) || (value > 0L && abs(currentValue - value) < (value * 0.1).toLong())
                
                Surface(
                    modifier = Modifier.clickable(enabled = enabled) { onValueChange(value) },
                    shape = RoundedCornerShape(AppShape.medium),
                    color = if (isSelected) accentColor else Color.Transparent,
                    border = if (isSelected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                ) {
                    Text(
                        text = label,
                        modifier = Modifier.padding(horizontal = AppSpacing.s10, vertical = AppSpacing.s6),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }
        }
    }
}

private fun formatSpeedBytes(bytes: Long): String {
    if (bytes <= 0) return "Unlimited"
    val kb = bytes / 1024.0
    return if (kb < 1024) String.format(Locale.US, "%.0f KB/s", kb)
    else String.format(Locale.US, "%.1f MB/s", kb / 1024.0)
}

@Composable
fun ScheduleSection(
    download: Download?,
    onScheduleChange: (Long?) -> Unit
) {
    if (download == null || download.status == "Completed") return

    val scheduledTimeFormatted = remember(download.scheduledStartTime) {
        val time = download.scheduledStartTime
        if (time != null && time > 0) {
            SimpleDateFormat("MMM dd, hh:mm a", Locale.getDefault()).format(Date(time))
        } else {
            null
        }
    }

    var showPicker by remember { mutableStateOf(false) }
    
    if (showPicker) {
        val calendar = Calendar.getInstance()
        val timeState = rememberTimePickerState(
            initialHour = calendar.get(Calendar.HOUR_OF_DAY),
            initialMinute = calendar.get(Calendar.MINUTE),
            is24Hour = false
        )
        
        var isInputMode by remember { mutableStateOf(false) }

        M3TimePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val target = Calendar.getInstance()
                    target.set(Calendar.HOUR_OF_DAY, timeState.hour)
                    target.set(Calendar.MINUTE, timeState.minute)
                    target.set(Calendar.SECOND, 0)
                    target.set(Calendar.MILLISECOND, 0)
                    if (target.before(Calendar.getInstance())) target.add(Calendar.DATE, 1)
                    onScheduleChange(target.timeInMillis)
                    showPicker = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text("Cancel") }
            }
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (isInputMode) {
                    TimeInput(state = timeState)
                } else {
                    TimePicker(state = timeState)
                }
                
                Spacer(modifier = Modifier.height(AppSpacing.sm))
                
                IconButton(
                    onClick = { isInputMode = !isInputMode },
                    modifier = Modifier.align(Alignment.Start)
                ) {
                    Icon(
                        imageVector = if (isInputMode) Icons.Default.AccessTime else Icons.Default.Keyboard,
                        contentDescription = "Switch Input Mode"
                    )
                }
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.sm),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
        shape = RoundedCornerShape(AppShape.cardCompact),
        border = if (download.scheduledStartTime != null) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)) else null
    ) {
        Column(modifier = Modifier.padding(AppSpacing.lg)) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(AppSpacing.s40)
                        .clip(RoundedCornerShape(AppShape.medium))
                        .background(
                            if (download.scheduledStartTime != null) MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Schedule,
                        contentDescription = null,
                        tint = if (download.scheduledStartTime != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(AppSpacing.s20)
                    )
                }
                Spacer(modifier = Modifier.width(AppSpacing.md))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Delayed Start",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        scheduledTimeFormatted ?: "Start download at a specific time",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (scheduledTimeFormatted != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                
                if (download.scheduledStartTime != null) {
                    IconButton(
                        onClick = { onScheduleChange(null) },
                        modifier = Modifier
                            .size(AppSpacing.xxl)
                            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.2f), RoundedCornerShape(AppShape.small))
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Clear", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(AppSpacing.lg))
                    }
                }
            }

            Spacer(modifier = Modifier.height(AppSpacing.lg))

            // Quick Presets
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)
            ) {
                val presets = listOf(
                    Triple("+1 Hour", { 
                        Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, 1) }.timeInMillis 
                    }, Icons.Default.Schedule),
                    Triple("Tonight", { 
                        Calendar.getInstance().apply { 
                            if (get(Calendar.HOUR_OF_DAY) >= 2) add(Calendar.DATE, 1)
                            set(Calendar.HOUR_OF_DAY, 2); set(Calendar.MINUTE, 0) 
                        }.timeInMillis 
                    }, Icons.Default.Event),
                    Triple("Morning", { 
                        Calendar.getInstance().apply { 
                            if (get(Calendar.HOUR_OF_DAY) >= 9) add(Calendar.DATE, 1)
                            set(Calendar.HOUR_OF_DAY, 9); set(Calendar.MINUTE, 0) 
                        }.timeInMillis 
                    }, Icons.Default.Event)
                )

                presets.forEach { (label, timeCalc, icon) ->
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onScheduleChange(timeCalc()) },
                        shape = RoundedCornerShape(AppShape.medium),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.1f))
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = AppSpacing.sm),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(icon, contentDescription = null, modifier = Modifier.size(AppSpacing.s14), tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.height(AppSpacing.xs))
                            Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(AppSpacing.md))

            // Custom Button
            Button(
                onClick = { showPicker = true },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(AppShape.medium),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                ),
                contentPadding = PaddingValues(AppSpacing.md)
            ) {
                Icon(Icons.Default.Event, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(AppSpacing.sm))
                Text("Pick Custom Time", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

@Composable
fun M3TimePickerDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        dismissButton = dismissButton,
        text = { content() }
    )
}

private fun extractYtPhase(eta: String?): String? {
    if (eta.isNullOrBlank()) return null
    val regex = Regex("^\\[ytphase:(video|audio|merging|merged)]")
    return regex.find(eta)?.groupValues?.get(1)
}

private fun stripYtPhase(eta: String?): String? {
    if (eta.isNullOrBlank()) return eta
    return eta.replace(Regex("^\\[ytphase:(video|audio|merging|merged)]"), "")
}

@Composable
fun RetryPolicySection(
    backoffMinutes: String,
    maxAttempts: String,
    hasCustomPolicy: Boolean,
    onBackoffChange: (String) -> Unit,
    onMaxAttemptsChange: (String) -> Unit,
    onSave: () -> Unit,
    enabled: Boolean = true
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.sm),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
        shape = RoundedCornerShape(AppShape.cardCompact)
    ) {
        Column(modifier = Modifier.padding(AppSpacing.lg), verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Retry Policy",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold
                )
                if (hasCustomPolicy) {
                    Surface(
                        shape = RoundedCornerShape(AppShape.small),
                        color = MaterialTheme.colorScheme.tertiaryContainer
                    ) {
                        Text(
                            text = "CUSTOM",
                            modifier = Modifier.padding(horizontal = AppSpacing.sm, vertical = AppSpacing.xs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            Text(
                text = "Overrides global retry behavior for this download only.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = backoffMinutes,
                onValueChange = {
                    if (it.all { ch -> ch.isDigit() || ch == ',' || ch == ' ' }) {
                        onBackoffChange(it)
                    }
                },
                label = { Text("Backoff Minutes (CSV)") },
                supportingText = { Text("Example: 1,3,5,10") },
                singleLine = true,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )

            OutlinedTextField(
                value = maxAttempts,
                onValueChange = {
                    if (it.all { ch -> ch.isDigit() }) {
                        onMaxAttemptsChange(it)
                    }
                },
                label = { Text("Max Attempts") },
                supportingText = { Text("0 disables auto-retry for this download") },
                singleLine = true,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )

            Button(
                onClick = onSave,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(AppShape.medium)
            ) {
                Text("Save Retry Policy")
            }
        }
    }
}

private fun openTorrentFileFromRow(
    navController: NavController,
    context: Context,
    path: String,
    title: String
) {
    val file = File(path)
    if (!file.exists()) {
        Toast.makeText(context, "File not found: ${file.name}", Toast.LENGTH_SHORT).show()
        return
    }

    if (isPlayableMediaPath(path)) {
        val uri = if (path.startsWith("/")) "file://$path" else path
        navController.navigate(com.rabbit.downloader.ui.navigation.Screen.Player.createRoute(uri, title))
        return
    }

    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val ext = file.extension.lowercase()
        val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, type)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(Intent.createChooser(intent, "Open with"))
        } catch (_: ActivityNotFoundException) {
            val fallbackIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(fallbackIntent, "Open with"))
        }
    } catch (_: SecurityException) {
        showMediaPermissionSettingsHint(context)
    } catch (e: Exception) {
        e.printStackTrace()
        Toast.makeText(context, "No app found to open this file", Toast.LENGTH_SHORT).show()
    }
}

private fun formatRate(bytesPerSecond: Long): String {
    if (bytesPerSecond <= 0L) return "0 B/s"
    val kb = 1024.0
    val mb = kb * 1024.0
    return when {
        bytesPerSecond >= mb -> String.format(Locale.US, "%.2f MB/s", bytesPerSecond / mb)
        bytesPerSecond >= kb -> String.format(Locale.US, "%.1f KB/s", bytesPerSecond / kb)
        else -> "$bytesPerSecond B/s"
    }
}


private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}


