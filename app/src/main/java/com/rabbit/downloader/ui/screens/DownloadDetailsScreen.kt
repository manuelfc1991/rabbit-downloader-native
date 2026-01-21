package com.rabbit.downloader.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import kotlin.math.pow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadDetailsScreen(
    navController: NavController, 
    id: Int,
    viewModel: DownloadDetailsViewModel = viewModel(factory = DownloadDetailsViewModel.Factory(LocalContext.current.applicationContext as android.app.Application))
) {
    val download by viewModel.download.collectAsState()
    val metadata by viewModel.metadata.collectAsState()
    val aria2Task by viewModel.aria2Task.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val error by viewModel.errorMessage.collectAsState()
    var showDeleteConfirmation by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        viewModel.loadDownload(id)
    }

    val context = LocalContext.current

    if (showDeleteConfirmation) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmation = false },
            title = { Text("Delete Download") },
            text = { Text("Are you sure you want to delete this download? This action cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val d = download
                        if (d != null) {
                            if (!d.gid.isNullOrBlank()) {
                                viewModel.deleteDownload(d.gid)
                            } else {
                                viewModel.deleteDownloadById(d.id)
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
                    val title = if (download?.engine == "yt-dlp") "Video Details" else "File Details"
                    Text(title, fontWeight = FontWeight.Bold) 
                },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (download?.status == "Completed") {
                        IconButton(onClick = { 
                            download?.filePath?.let { path ->
                                shareFile(context, path)
                            }
                        }) {
                            Icon(Icons.Default.Share, contentDescription = "Share", tint = Color.White)
                        }
                    }
                    IconButton(onClick = { 
                        showDeleteConfirmation = true
                    }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color.White)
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
                Column(modifier = Modifier.fillMaxSize()) {
                    
                    val isVideo = download?.engine == "yt-dlp" && 
                        (download?.title?.lowercase()?.let { title ->
                            !title.endsWith(".zip") && !title.endsWith(".rar") && 
                            !title.endsWith(".7z") && !title.endsWith(".iso") && 
                            !title.endsWith(".exe") && !title.endsWith(".apk")
                        } ?: true)

                    var selectedTabIndex by remember { mutableStateOf(0) }
                    val tabs = listOf("Details", "Files")

                    if (!isVideo && download?.engine == "aria2") {
                        TabRow(
                            selectedTabIndex = selectedTabIndex,
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.primary
                        ) {
                            tabs.forEachIndexed { index, title ->
                                Tab(
                                    selected = selectedTabIndex == index,
                                    onClick = { selectedTabIndex = index },
                                    text = { Text(title) }
                                )
                            }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(bottom = 88.dp)
                    ) {
                        if (isVideo) {
                             // VIDEO LAYOUT
                            item {
                                VideoThumbnailHeader(metadata?.thumbnail ?: download?.thumbnailUrl, download?.status)
                            }
                            item {
                                MainProgressBar(download)
                            }
                            item {
                                VideoInfoSection(download?.title ?: "Video Download", download?.url ?: "", download?.duration ?: metadata?.duration?.let { formatDuration(it) } ?: "--:--", download?.resolution ?: "Unknown", download?.fileSize ?: "---")
                            }
                            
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
                                
                                if (filteredFormats.isNotEmpty()) {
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
                        } else {
                            // FILE / TORRENT LAYOUT
                            if (selectedTabIndex == 0) {
                                // Details Tab
                                item {
                                    FileHeader(
                                        title = download?.title ?: "File Download", 
                                        url = if (aria2Task?.infoHash != null) "Info Hash: ${aria2Task?.infoHash}" else download?.url
                                    )
                                }
                                
                                item {
                                    MainProgressBar(download)
                                }
                                
                                item {
                                    FileStatsSection(aria2Task)
                                }
                                
                                // If not showing tabs (e.g. standard file download), show content here
                                if (download?.engine != "aria2") {
                                     val files = aria2Task?.files ?: emptyList()
                                     if (files.isNotEmpty()) {
                                         item { SectionHeader("Content (${files.size} files)") }
                                         items(files) { ariaFile ->
                                             TorrentFileItem(ariaFile)
                                         }
                                     }
                                }
                            } else {
                                // Files Tab (Aria2 only)
                                val files = aria2Task?.files ?: emptyList()
                                if (files.isEmpty()) {
                                    item {
                                        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                            Text("No files or loading metadata...", color = Color.Gray)
                                        }
                                    }
                                } else {
                                    items(files) { ariaFile ->
                                        SelectableTorrentFileItem(
                                            ariaFile = ariaFile,
                                            isChecked = ariaFile.selected == "true",
                                            onToggle = { isChecked ->
                                                download?.gid?.let { gid ->
                                                    viewModel.toggleFileSelection(gid, ariaFile.index, isChecked)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        
                        if (error != null && metadata == null && aria2Task == null) {
                            item {
                                Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                    Text(error!!, color = Color.LightGray, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
            }
            
            // Bottom Action Button
            val showButton = download?.status == "Completed" || download?.status == "Error" || (download?.status == "Pending" && download?.engine == "yt-dlp")
            if (showButton) {
                Button(
                    onClick = { 
                        if (download?.status == "Completed") {
                            download?.filePath?.let { path ->
                                openFile(context, path)
                            }
                        } else {
                            download?.gid?.let { gid ->
                                viewModel.startDownload(gid)
                            }
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(24.dp)
                        .fillMaxWidth()
                        .height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    shape = RoundedCornerShape(28.dp)
                ) {
                    Icon(
                        imageVector = if (download?.status == "Completed") Icons.Default.PlayArrow else Icons.Default.PlayArrow,
                        contentDescription = null, 
                        tint = Color.Black
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (download?.status == "Completed") "Watch Now" else if (download?.status == "Error") "Retry Download" else "Start Download", 
                        color = Color.Black, 
                        fontWeight = FontWeight.Bold, 
                        fontSize = 16.sp
                    )
                }
            }
        }
    }
}

@Composable
fun SectionHeader(text: String) {
    Column(modifier = Modifier.padding(16.dp)) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
fun VideoThumbnailHeader(thumbnail: String?, status: String?) {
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
        StatusBadge(status, Modifier.align(Alignment.TopEnd))
    }
}

@Composable
fun StatusBadge(status: String?, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.padding(16.dp),
        color = when(status) {
            "Completed" -> Color(0xFF43A047)
            "Starting" -> Color(0xFFFFB300) // Amber/Yellow
            "Downloading" -> Color(0xFF1E88E5)
            "Error" -> Color(0xFFE53935)
            else -> Color(0xFF757575)
        },
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text = status ?: "Pending",
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium
        )
    }
}

@Composable
fun VideoInfoSection(title: String, url: String, duration: String, res: String, size: String) {
    Column(modifier = Modifier.padding(16.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = url,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(24.dp))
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
    Column(modifier = Modifier.padding(16.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        hash?.let {
            Text(
                text = "Hash: $it",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
@Suppress("unused")
fun TorrentStatsSection(task: Aria2Task?) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        InfoItem("Peers", task?.connections ?: "0")
        InfoItem("Seeds", task?.numSeeders ?: "0")
        InfoItem("Size", formatSize(task?.totalLength?.toLongOrNull() ?: 0L))
    }
    Spacer(modifier = Modifier.height(24.dp))
}

@Composable
fun FileHeader(title: String, url: String?) {
    Column(modifier = Modifier.padding(16.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .clip(RoundedCornerShape(12.dp))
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
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        url?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(24.dp))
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
fun FileStatsSection(task: Aria2Task?) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        val size = formatSize(task?.totalLength?.toLongOrNull() ?: 0L)
        InfoItem("Total Size", size)
        InfoItem("Status", task?.status?.replaceFirstChar { it.uppercase() } ?: "Unknown")
    }
    Spacer(modifier = Modifier.height(24.dp))
}

@Composable
fun TorrentFileItem(ariaFile: Aria2File) {
    val name = File(ariaFile.path).name.ifBlank { "File ${ariaFile.index}" }
    val progress = try {
        val total = ariaFile.length.toLong()
        val completed = ariaFile.completedLength.toLong()
        if (total > 0) {
            val percentage = (completed.toDouble() / total.toDouble()) * 100
             if (completed > 0) percentage.toInt().coerceAtLeast(1) else 0
        } else 0
    } catch(_: Exception) { 0 }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = name,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = formatSize(ariaFile.length.toLongOrNull() ?: 0L),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = progress / 100f,
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = Color(0xFF333333)
            )
        }
    }
}

@Composable
fun SelectableTorrentFileItem(ariaFile: Aria2File, isChecked: Boolean, onToggle: (Boolean) -> Unit) {
    val name = File(ariaFile.path).name.ifBlank { "File ${ariaFile.index}" }
    val progress = try {
        val total = ariaFile.length.toLong()
        val completed = ariaFile.completedLength.toLong()
        if (total > 0) {
            val percentage = (completed.toDouble() / total.toDouble()) * 100
            if (completed > 0) percentage.toInt().coerceAtLeast(1) else 0
        } else 0
    } catch(_: Exception) { 0 }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clickable { onToggle(!isChecked) },
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        border = if (isChecked) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)) else null
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = isChecked,
                    onCheckedChange = onToggle,
                    colors = CheckboxDefaults.colors(
                        checkedColor = MaterialTheme.colorScheme.primary,
                        uncheckedColor = MaterialTheme.colorScheme.outline
                    )
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = name,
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
            if (isChecked) {
                Spacer(modifier = Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = progress / 100f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 40.dp) // Align with text
                        .height(2.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = Color(0xFF333333)
                )
            }
        }
    }
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0) return "0.0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val digitGroups = (kotlin.math.log10(bytes.toDouble()) / kotlin.math.log10(1024.0)).toInt()
    return String.format("%.2f %s", bytes / (1024.0.pow(digitGroups.toDouble())), units[digitGroups])
}

private fun shareFile(context: android.content.Context, path: String) {
    val file = File(path)
    if (!file.exists()) return
    try {
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val ext = file.extension.lowercase()
        val type = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            this.type = type
            putExtra(android.content.Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newRawUri(null, uri)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(android.content.Intent.createChooser(intent, "Share via"))
    } catch (e: Exception) { e.printStackTrace() }
}

private fun openFile(context: android.content.Context, path: String) {
    val file = File(path)
    if (!file.exists()) return
    try {
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val ext = android.webkit.MimeTypeMap.getFileExtensionFromUrl(android.net.Uri.fromFile(file).toString())
        val type = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
            setDataAndType(uri, type)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    } catch (e: Exception) { e.printStackTrace() }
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
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clickable { onClick() },
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        border = if (isSelected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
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
                val sizeStr = if (it > 1024 * 1024 * 1024) String.format("%.2f GB", it / (1024.0 * 1024 * 1024))
                              else String.format("%.2f MB", it / (1024.0 * 1024))
                
                Text(
                    text = sizeStr,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            
            if (showDownloadButton) {
                Spacer(modifier = Modifier.width(12.dp))
                Button(
                    onClick = onDownloadClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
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
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%d:%02d", m, s)
}

@Composable
fun MainProgressBar(download: com.rabbit.downloader.data.Download?) {
    if (download == null || download.status == "Pending" || download.status == "Starting") return
    
    val progress = download.progress
    val isCompleted = download.status == "Completed"
    
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isCompleted) "Completed" else "Downloading...",
                style = MaterialTheme.typography.labelMedium,
                color = if (isCompleted) Color(0xFF43A047) else MaterialTheme.colorScheme.primary
            )
            Text(
                text = "${String.format(java.util.Locale.US, "%.1f", progress)}%",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        
        val animatedProgress by animateFloatAsState(
            targetValue = progress / 100f,
            animationSpec = ProgressIndicatorDefaults.ProgressAnimationSpec,
            label = "progress"
        )

        LinearProgressIndicator(
            progress = animatedProgress,
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp)),
            color = if (isCompleted) Color(0xFF43A047) else MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant
        )
        Spacer(modifier = Modifier.height(16.dp))
    }
}
