package com.rabbit.downloader.ui.screens

import android.app.Application
import android.content.Intent
import com.rabbit.downloader.R
import androidx.compose.foundation.clickable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.FileDownload
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.core.net.toUri
import androidx.navigation.NavController
import com.rabbit.downloader.data.Download
import com.rabbit.downloader.data.DownloadStatus
import com.rabbit.downloader.data.isWaiting
import com.rabbit.downloader.ui.navigation.Screen
import com.rabbit.downloader.ui.theme.AppShape
import com.rabbit.downloader.ui.theme.AppSpacing
import com.rabbit.downloader.ui.theme.SettingsUiTokens
import androidx.compose.ui.viewinterop.AndroidView
import android.widget.ImageView
import androidx.compose.ui.window.DialogProperties
import com.rabbit.downloader.ui.viewmodels.DashboardViewModel
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.launch
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import android.provider.DocumentsContract
import android.provider.MediaStore

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(navController: NavController) {
    val context = LocalContext.current
    val application = context.applicationContext as Application
    val viewModel: DashboardViewModel = viewModel(
        factory = DashboardViewModel.Factory(application)
    )

    val activeDownloads by viewModel.activeDownloads.collectAsState()
    val finishedDownloads by viewModel.finishedDownloads.collectAsState()
    val selectedTabIndex by viewModel.selectedTabIndex.collectAsState()
    val showDisclaimer by viewModel.showDisclaimer.collectAsState()
    val advancedDashboardEnabled by viewModel.advancedDashboardEnabled.collectAsState()
    val hapticEnabled by viewModel.hapticEnabled.collectAsState()
    val useBuiltinVideoPlayer by viewModel.useBuiltinVideoPlayer.collectAsState()
    val customRetryPolicyDownloadIds by viewModel.customRetryPolicyDownloadIds.collectAsState()
    
    var showMenu by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }

    if (showDisclaimer) {
        AlertDialog(
            modifier = Modifier.fillMaxWidth(0.95f),
            properties = DialogProperties(usePlatformDefaultWidth = false),
            onDismissRequest = { /* Prevent dismissal without action */ },
            icon = { 
                AndroidView(
                    factory = { ctx ->
                        ImageView(ctx).apply {
                            setImageResource(R.mipmap.ic_launcher)
                        }
                    },
                    modifier = Modifier.size(48.dp)
                )
            },
            title = { Text("Terms & Conditions") },
            text = {
                Column(modifier = Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    Text("Welcome to Rabbit Downloader!", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(AppSpacing.sm))
                    Text("IMPORTANT LEGAL NOTICE:", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    Text("This app is a general-purpose download manager tool. By using this app, you agree to:")
                    Text("1. Only download content you have legal rights to access")
                    Text("2. Comply with all applicable copyright laws")
                    Text("3. Respect the terms of service of content providers")
                    Text("4. Not use this app for piracy or illegal activities")
                    Spacer(modifier = Modifier.height(AppSpacing.sm))
                    Text("Rabbit Downloader is designed for legitimate uses such as:")
                    Text("• Downloading open-source software")
                    Text("• Downloading Linux distributions")
                    Text("• Downloading public domain content")
                    Text("• Downloading your own content from various platforms")
                    Spacer(modifier = Modifier.height(AppSpacing.sm))
                    Text("DISCLAIMER: The developers of Rabbit Downloader are not responsible for how you use this tool. Downloading copyrighted material without permission is illegal.", color = MaterialTheme.colorScheme.error)
                    Spacer(modifier = Modifier.height(AppSpacing.sm))
                    Text("By proceeding, you acknowledge that you have read, understood, and agree to be bound by these terms.")
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.acceptDisclaimer() }) {
                    Text("I Agree")
                }
            },
            dismissButton = {
                TextButton(onClick = { (context as? android.app.Activity)?.finish() }) {
                    Text("Decline")
                }
            }
        )
    }
    var downloadToDelete by remember { mutableStateOf<Download?>(null) }

    val torrentFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
        onResult = { result ->
            val uri = result.data?.data
            android.util.Log.d("TorrentImportTrace", "OpenDocument resultCode=${result.resultCode} uri=$uri")
            uri?.let {
                try {
                    context.contentResolver.takePersistableUriPermission(
                        it,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                    android.util.Log.d("TorrentImportTrace", "Persistable read permission granted for uri=$it")
                } catch (_: Exception) {
                    // Some providers do not grant persistable permissions; continue with temporary access.
                    android.util.Log.w("TorrentImportTrace", "Persistable read permission NOT granted for uri=$it")
                }
                val type = try { context.contentResolver.getType(it) } catch (_: Exception) { null }
                android.util.Log.d("TorrentImportTrace", "Picker uri mime=$type uri=$it -> navigate AddDownload")
                navController.navigate(Screen.AddDownload.createRoute(it.toString()))
            }
        }
    )
    val launchTorrentPicker = {
        android.util.Log.d("TorrentImportTrace", "Launching OpenDocument picker from dashboard")
        (context as? com.rabbit.downloader.MainActivity)?.suppressNextLockPromptOnce()
        val pickIntent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf(
                    "application/x-bittorrent",
                    "application/x-torrent",
                    "application/torrent",
                    "application/octet-stream"
                )
            )
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            // Best effort: open picker in Downloads first.
            putExtra(DocumentsContract.EXTRA_INITIAL_URI, MediaStore.Downloads.EXTERNAL_CONTENT_URI)
        }
        torrentFilePicker.launch(pickIntent)
    }

    val haptic = LocalHapticFeedback.current
    val tabs = listOf("Active", "Finished")
    val pagerState = rememberPagerState(pageCount = { 2 })
    val coroutineScope = rememberCoroutineScope()

    // Sync ViewModel -> Pager (one-time or on manual change if needed)
    // However, usually we want Pager -> ViewModel or click -> Pager.
    
    // Sync Pager -> ViewModel
    LaunchedEffect(pagerState.currentPage) {
        viewModel.onTabSelected(pagerState.currentPage)
    }

    // Sync ViewModel -> Pager (when selectedTabIndex changes externally or via click)
    LaunchedEffect(selectedTabIndex) {
        if (selectedTabIndex != pagerState.currentPage) {
            pagerState.animateScrollToPage(selectedTabIndex)
        }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            "Rabbit Downloader"
                        )
                    },
                    navigationIcon = {},
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                        actionIconContentColor = MaterialTheme.colorScheme.onBackground
                    ),
                    actions = {
                        IconButton(onClick = { navController.navigate(Screen.AddDownload.route) }) {
                            Icon(Icons.Default.AddLink, contentDescription = "Add Link")
                        }
                        IconButton(onClick = { viewModel.refreshEngine() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                        }
                        
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "More")
                        }
                        
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false },
                            modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                        ) {
                            DropdownMenuItem(
                                text = { Text("Pause All", color = MaterialTheme.colorScheme.onSurface) },
                                onClick = { 
                                    viewModel.pauseAll()
                                    showMenu = false 
                                },
                                leadingIcon = { Icon(Icons.Default.PauseCircleOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                            )
                            DropdownMenuItem(
                                text = { Text("Resume All", color = MaterialTheme.colorScheme.onSurface) },
                                onClick = { 
                                    viewModel.resumeAll()
                                    showMenu = false 
                                },
                                leadingIcon = { Icon(Icons.Default.PlayCircleOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                            )
                            if (advancedDashboardEnabled) {
                                DropdownMenuItem(
                                    text = { Text("Console", color = MaterialTheme.colorScheme.onSurface) },
                                    onClick = { 
                                        navController.navigate(Screen.AriaNg.route)
                                        showMenu = false 
                                    },
                                    leadingIcon = { 
                                        // Use a relevant icon, e.g. PlayArrow (Console)
                                        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.primary) 
                                    }
                                )
                            }
                            Divider(color = MaterialTheme.colorScheme.outlineVariant)
                            DropdownMenuItem(
                                text = { Text("Settings", color = MaterialTheme.colorScheme.onSurface) },
                                onClick = { 
                                    navController.navigate(Screen.Settings.route)
                                    showMenu = false 
                                },
                                leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                            )
                            DropdownMenuItem(
                                text = { Text("About", color = MaterialTheme.colorScheme.onSurface) },
                                onClick = { 
                                    showAboutDialog = true
                                    showMenu = false 
                                },
                                leadingIcon = { Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                            )
                            Divider(color = MaterialTheme.colorScheme.outlineVariant)
                            DropdownMenuItem(
                                text = { Text("Exit", color = MaterialTheme.colorScheme.onSurface) },
                                onClick = { 
                                    (context as? android.app.Activity)?.finish()
                                    showMenu = false 
                                },
                                leadingIcon = { Icon(Icons.Default.ExitToApp, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                            )
                        }
                    }
                )

                if (showAboutDialog) {
                    val uriHandler = LocalUriHandler.current
                    AlertDialog(
                        onDismissRequest = { showAboutDialog = false },
                        containerColor = MaterialTheme.colorScheme.surface,
                        title = { 
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(AppSpacing.md))
                                Text("About Rabbit", color = MaterialTheme.colorScheme.onSurface) 
                            }
                        },
                        text = {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                                AndroidView(
                                    factory = { ctx ->
                                        ImageView(ctx).apply {
                                            setImageResource(R.mipmap.ic_launcher)
                                        }
                                    },
                                    modifier = Modifier.size(64.dp)
                                )
                                Spacer(modifier = Modifier.height(AppSpacing.lg))
                                Text("Rabbit Downloader", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                                val versionName = try {
                                    context.packageManager.getPackageInfo(context.packageName, 0).versionName
                                } catch (_: Exception) { "Unknown" }
                                Text("Version $versionName", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(modifier = Modifier.height(AppSpacing.lg))
                                
                                Text("Rabbit is a premium, native interface for high-performance downloading. It is powered by independent, world-class open-source engines:", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth())
                                
                                Spacer(modifier = Modifier.height(AppSpacing.lg))
                                
                                OutlinedCard(
                                    modifier = Modifier.fillMaxWidth().clickable { uriHandler.openUri("https://github.com/aria2/aria2") },
                                    shape = RoundedCornerShape(AppShape.chip)
                                ) {
                                    Column(modifier = Modifier.padding(AppSpacing.md)) {
                                        Text("aria2 Engine", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                        Text("License: GPLv2", style = MaterialTheme.typography.bodySmall)
                                        Text("Tap to view source code", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                    }
                                }
                                
                                Spacer(modifier = Modifier.height(AppSpacing.sm))
                                
                                OutlinedCard(
                                    modifier = Modifier.fillMaxWidth().clickable { uriHandler.openUri("https://github.com/yt-dlp/yt-dlp") },
                                    shape = RoundedCornerShape(AppShape.chip)
                                ) {
                                    Column(modifier = Modifier.padding(AppSpacing.md)) {
                                        Text("yt-dlp Engine", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                        Text("License: The Unlicense", style = MaterialTheme.typography.bodySmall)
                                        Text("Tap to view source code", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                    }
                                }

                                Spacer(modifier = Modifier.height(AppSpacing.lg))
                                
                                Text(
                                    "Rabbit Downloader is an aggregate work. Engines are used via isolated RPC calls and are not part of the proprietary UI codebase.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(AppSpacing.lg))
                                Text("© 2026 Rabbit", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { showAboutDialog = false }) {
                                Text("CLOSE", color = MaterialTheme.colorScheme.primary, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                            }
                        }
                    )
                }

                if (downloadToDelete != null) {
                    var deleteFile by remember { mutableStateOf(false) }
                    AlertDialog(
                        onDismissRequest = { downloadToDelete = null },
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
                                    downloadToDelete?.let { download ->
                                    if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    viewModel.deleteDownload(download, deleteFile)
                                    }
                                    downloadToDelete = null
                                },
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                            ) {
                                Text("Delete")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { downloadToDelete = null }) {
                                Text("Cancel")
                            }
                        }
                    )
                }

                TabRow(
                    selectedTabIndex = selectedTabIndex,
                    containerColor = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.primary,
                    indicator = { tabPositions ->
                        TabRowDefaults.Indicator(
                            Modifier.tabIndicatorOffset(tabPositions[selectedTabIndex]),
                            color = MaterialTheme.colorScheme.primary
                        )
                    },
                    divider = {}
                ) {
                    tabs.forEachIndexed { index, title ->
                        Tab(
                            selected = selectedTabIndex == index,
                            onClick = { 
                                coroutineScope.launch {
                                    pagerState.animateScrollToPage(index)
                                }
                            },
                            text = { 
                                Text(
                                    title, 
                                    color = if (selectedTabIndex == index) MaterialTheme.colorScheme.primary 
                                            else Color.Gray
                                ) 
                            }
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = launchTorrentPicker,
                containerColor = MaterialTheme.colorScheme.primary,
                shape = CircleShape
            ) {
                Icon(Icons.Default.Add, contentDescription = "Select Torrent File", tint = MaterialTheme.colorScheme.onPrimary)
            }
        },
        bottomBar = {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f), // Slightly transparent surface
                tonalElevation = 0.dp
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = AppSpacing.s14),
                    contentAlignment = Alignment.Center
                ) {
                    val statusText = if (selectedTabIndex == 0) {
                        if (activeDownloads.isEmpty()) "Engine: Idle"
                        else "Engine: ${activeDownloads.size} Task${if (activeDownloads.size > 1) "s" else ""}"
                    } else {
                        "Finished: ${finishedDownloads.size} Task${if (finishedDownloads.size != 1) "s" else ""}"
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    ) { innerPadding ->
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            verticalAlignment = Alignment.Top
        ) { page ->
            val list = if (page == 0) activeDownloads else finishedDownloads
            DownloadListContent(
                downloads = list,
                pageIndex = page,
                onPause = { viewModel.pauseDownload(it) },
                onResume = { viewModel.resumeDownload(it) },
                onDelete = { downloadToDelete = it },
                onAddLink = { navController.navigate(Screen.AddDownload.route) },
                onImportTorrent = launchTorrentPicker,
                onGoToActive = {
                    viewModel.onTabSelected(0)
                    coroutineScope.launch { pagerState.animateScrollToPage(0) }
                },
                onNavigateDetails = { id ->
                    navController.navigate(Screen.DownloadDetails.createRoute(id))
                },
                onPlayVideo = { path, title ->
                    val uri = if (path.startsWith("/")) "file://$path" else path
                    navController.navigate(Screen.Player.createRoute(uri, title))
                },
                useBuiltinVideoPlayer = useBuiltinVideoPlayer,
                hapticEnabled = hapticEnabled,
                customRetryPolicyDownloadIds = customRetryPolicyDownloadIds
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DownloadListContent(
    downloads: List<Download>,
    pageIndex: Int,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onDelete: (Download) -> Unit,
    onAddLink: () -> Unit,
    onImportTorrent: () -> Unit,
    onGoToActive: () -> Unit,
    onNavigateDetails: (Int) -> Unit,
    onPlayVideo: (String, String) -> Unit,
    useBuiltinVideoPlayer: Boolean,
    hapticEnabled: Boolean,
    customRetryPolicyDownloadIds: Set<Int>
) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val context = LocalContext.current
    
    if (downloads.isEmpty()) {
        val isActiveTab = pageIndex == 0
        val title = if (isActiveTab) "No active downloads" else "Nothing completed yet"
        val subtitle = if (isActiveTab) {
            "Add a link to start downloading."
        } else {
            "Completed downloads will appear here."
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
            .padding(
                start = SettingsUiTokens.listHorizontalPadding,
                end = SettingsUiTokens.listHorizontalPadding,
                top = SettingsUiTokens.listBottomPadding,
                bottom = SettingsUiTokens.sectionSpacing
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Top
        ) {
            Box(
                modifier = Modifier
                    .size(164.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.empty_state),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(102.dp)
                )
            }

            Spacer(modifier = Modifier.height(AppSpacing.xl))

            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(AppSpacing.s10))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(26.dp))

            if (isActiveTab) {
                Button(
                    onClick = onAddLink,
                    modifier = Modifier
                        .fillMaxWidth(0.62f)
                        .height(AppSpacing.s40),
                    shape = RoundedCornerShape(50)
                ) {
                    Icon(Icons.Default.AddLink, contentDescription = null, modifier = Modifier.size(AppSpacing.lg))
                    Spacer(modifier = Modifier.width(AppSpacing.s6))
                    Text("Add Link", fontSize = 14.sp)
                }
                Spacer(modifier = Modifier.height(AppSpacing.sm))
                TextButton(onClick = onImportTorrent) { Text("Import .torrent file") }
            } else {
                Button(
                    onClick = onGoToActive,
                    modifier = Modifier
                        .fillMaxWidth(0.62f)
                        .height(AppSpacing.s40),
                    shape = RoundedCornerShape(50)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(AppSpacing.lg))
                    Spacer(modifier = Modifier.width(AppSpacing.s6))
                    Text("Go to Active", fontSize = 14.sp)
                }
            }
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 80.dp) // Space for FAB
        ) {
            items(downloads, key = { it.id }) { download ->
                DownloadItemCard(
                    download = download,
                    hasCustomRetryPolicy = customRetryPolicyDownloadIds.contains(download.id),
                    onActionClick = { action ->
                        when (action) {
                            "Pause" -> {
                                if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onPause(download.gid ?: "")
                            }
                            "Resume" -> {
                                if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onResume(download.url)
                            }
                            "Delete" -> onDelete(download)
                            "Open" -> {
                                android.util.Log.d("RabbitOpen", "Open clicked for GID: ${download.gid}, Title: ${download.title}, Path: ${download.filePath}")
                                
                                // Path Rescue
                                var currentPath = download.filePath
                                if (currentPath == null && download.status == "Completed") {
                                    val dir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                                    val rabbitDir = java.io.File(dir, "Rabbit")
                                    val title = download.title ?: ""
                                    val rescuedFile = rabbitDir.listFiles()?.find { 
                                        it.name.contains(title, ignoreCase = true) || (title.length > 5 && it.name.contains(title.take(10), ignoreCase = true))
                                    }
                                    if (rescuedFile != null) {
                                        currentPath = rescuedFile.absolutePath
                                    }
                                }

                                currentPath?.let { path ->
                                    val file = java.io.File(path)
                                    if (file.exists()) {
                                        try {
                                            if (useBuiltinVideoPlayer && isPlayableMediaPath(path)) {
                                                onPlayVideo(path, download.title ?: "Video")
                                            } else {
                                                val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                                val ext = android.webkit.MimeTypeMap.getFileExtensionFromUrl(android.net.Uri.fromFile(file).toString())
                                                val type = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"

                                                val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                                    setDataAndType(uri, type)
                                                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                try {
                                                    context.startActivity(android.content.Intent.createChooser(intent, "Open with"))
                                                } catch (_: android.content.ActivityNotFoundException) {
                                                    val fallbackIntent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                                        setDataAndType(uri, "*/*")
                                                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                    }
                                                    context.startActivity(android.content.Intent.createChooser(fallbackIntent, "Open with"))
                                                }
                                            }
                                        } catch (e: SecurityException) {
                                            showMediaPermissionSettingsHint(context)
                                        } catch (e: Exception) { 
                                            android.widget.Toast.makeText(context, "Error opening file: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
                                        }
                                    } else {
                                        android.widget.Toast.makeText(context, "File not found: $path", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                } ?: run {
                                    android.widget.Toast.makeText(context, "Cannot open: file path is unknown", android.widget.Toast.LENGTH_SHORT).show()
                                }
                            }
                            "Share" -> {
                                android.util.Log.d("RabbitShare", "Share clicked for GID: ${download.gid}")
                                var currentPath = download.filePath

                                if (currentPath == null && download.status == "Completed") {
                                    val dir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                                    val rabbitDir = java.io.File(dir, "Rabbit")
                                    val title = download.title ?: ""
                                    val rescuedFile = rabbitDir.listFiles()?.find { 
                                        it.name.contains(title, ignoreCase = true) || (title.length > 5 && it.name.contains(title.take(10), ignoreCase = true))
                                    }
                                    if (rescuedFile != null) {
                                        currentPath = rescuedFile.absolutePath
                                    }
                                }

                                currentPath?.let { path ->
                                    val file = java.io.File(path)
                                    if (file.exists()) {
                                        try {
                                            val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                            val ext = file.extension.lowercase()
                                            val type = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"

                                            val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                                this.type = type
                                                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                                                clipData = android.content.ClipData.newRawUri(null, uri)
                                                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(android.content.Intent.createChooser(shareIntent, "Share via"))
                                        } catch (e: SecurityException) {
                                            showMediaPermissionSettingsHint(context)
                                        } catch (e: Exception) { 
                                            android.widget.Toast.makeText(context, "Error sharing: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
                                        }
                                    } else {
                                        android.widget.Toast.makeText(context, "File not found: $path", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                } ?: run {
                                    android.widget.Toast.makeText(context, "Cannot share: file path is unknown", android.widget.Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    },
                    onClick = { onNavigateDetails(download.id) }
                )
            }
        }
    }
}

private fun showMediaPermissionSettingsHint(context: android.content.Context) {
    android.widget.Toast.makeText(
        context,
        "Media permission required for this action. Grant Photos/Videos access in App Settings.",
        android.widget.Toast.LENGTH_LONG
    ).show()
    try {
        val intent = android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = "package:${context.packageName}".toUri()
        }
        context.startActivity(intent)
    } catch (_: Exception) {
    }
}

private fun isPlayableMediaPath(path: String): Boolean {
    val lower = path.lowercase()
    return lower.endsWith(".mp4") ||
        lower.endsWith(".mkv") ||
        lower.endsWith(".webm") ||
        lower.endsWith(".mov") ||
        lower.endsWith(".avi") ||
        lower.endsWith(".m4v")
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun DownloadItemCard(
    download: Download,
    hasCustomRetryPolicy: Boolean = false,
    onActionClick: (String) -> Unit,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.sm)
            .clickable(onClick = onClick),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(AppShape.large),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(start = AppSpacing.lg, top = AppSpacing.lg, end = AppSpacing.lg, bottom = AppSpacing.s10)) {
            Text(
                text = download.title ?: "Fetching Metadata...",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            
            Spacer(modifier = Modifier.height(AppSpacing.s6))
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

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.s6),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)
            ) {
                Text(
                    text = download.status ?: "Pending",
                    style = MaterialTheme.typography.bodySmall,
                    color = statusColor,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                )
                if (hasCustomRetryPolicy) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(AppShape.tiny)
                    ) {
                        Text(
                            text = "RETRY CUSTOM",
                            modifier = Modifier.padding(horizontal = AppSpacing.xs, vertical = AppSpacing.xxs),
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 8.sp,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold
                        )
                    }
                }

                val ytPhase = extractYtPhase(download.eta)
                if (download.engine == "yt-dlp" && ytPhase != null) {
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
                    text = "${String.format(java.util.Locale.US, "%.1f", download.progress)}%",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                
                if (download.status != "Completed" && download.status != "Paused") {
                    val dlSpeed = download.downloadSpeed ?: "0.00 B/s"
                    val upSpeed = download.uploadSpeed ?: "0.00 B/s"
                    
                    if (download.status == "Seeding") {
                        Text(
                            text = "↑ $upSpeed",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else if (dlSpeed != "0.00 B/s" && dlSpeed != "0.00 KB/s" && dlSpeed != "0.00 MB/s") {
                        Text(
                            text = "↓ $dlSpeed",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        // Show upload too if it's significant
                        if (upSpeed != "0.00 B/s" && upSpeed != "0.00 KB/s" && upSpeed != "0.00 MB/s") {
                            Text(
                                text = "↑ $upSpeed",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
                
                if (download.isSequential) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(AppShape.tiny)
                    ) {
                        Text(
                            text = "SEQUENTIAL",
                            modifier = Modifier.padding(horizontal = AppSpacing.xs, vertical = AppSpacing.xxs),
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 8.sp,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold
                        )
                    }
                }

                // Source Tag
                Surface(
                    color = if (download.source == "Remote") MaterialTheme.colorScheme.tertiaryContainer 
                            else MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(AppShape.tiny)
                ) {
                    Text(
                        text = (download.source ?: "App").uppercase(),
                        modifier = Modifier.padding(horizontal = AppSpacing.xs, vertical = AppSpacing.xxs),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 8.sp,
                        color = if (download.source == "Remote") MaterialTheme.colorScheme.onTertiaryContainer 
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold
                    )
                }
            }

                Spacer(modifier = Modifier.height(AppSpacing.md))
            
            val animatedProgress by animateFloatAsState(
                targetValue = download.progress / 100f,
                animationSpec = ProgressIndicatorDefaults.ProgressAnimationSpec,
                label = "progress"
            )

            LinearProgressIndicator(
                progress = animatedProgress,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(AppSpacing.xs),
                color = statusColor,
                trackColor = statusColor.copy(alpha = 0.2f),
                strokeCap = StrokeCap.Round
            )

            Spacer(modifier = Modifier.height(AppSpacing.sm))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Info Section
                val infoText = buildString {
                    val downloaded = download.downloadedSize ?: "0.0 B"
                    val total = download.fileSize ?: "0.0 B"
                    append("$downloaded / $total")
                    
                    val cleanEta = stripYtPhase(download.eta)
                    if (download.status != "Completed" && !cleanEta.isNullOrBlank() && cleanEta != "--") {
                        append(" • $cleanEta")
                    }
                }
                
                Text(
                    text = infoText,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray,
                    modifier = Modifier.weight(1f)
                )

                // Actions
                Row(verticalAlignment = Alignment.CenterVertically) {
                    /*
                    // Hidden as per request
                    IconButton(
                        onClick = { onActionClick("Delete") },
                        modifier = Modifier.size(AppSpacing.xxl)
                    ) {
                        Icon(
                            Icons.Default.Delete, 
                            contentDescription = "Delete", 
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(AppSpacing.s20)
                        )
                    }
                    
                    Spacer(modifier = Modifier.width(AppSpacing.lg))
                    */

                    if (download.status == "Completed") {
                        IconButton(
                            onClick = { onActionClick("Share") },
                            modifier = Modifier.size(AppSpacing.xxl)
                        ) {
                            Icon(
                                Icons.Default.Share, 
                                contentDescription = "Share", 
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(AppSpacing.lg))

                        IconButton(
                            onClick = { onActionClick("Open") },
                            modifier = Modifier.size(AppSpacing.xxl)
                        ) {
                            Icon(
                                Icons.Default.OpenInNew, 
                                contentDescription = "Open", 
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(AppSpacing.xl)
                            )
                        }
                    } else {
                        val isPaused = download.status == "Paused" || download.status == "Stopped" || download.status == "Error"
                        
                        // Improved Start/Pause Button Design
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .clickable { if (isPaused) onActionClick("Resume") else onActionClick("Pause") },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = if (isPaused) "Resume" else "Pause",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(AppSpacing.s20)
                            )
                        }
                    }
                }
            }
        }
    }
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
