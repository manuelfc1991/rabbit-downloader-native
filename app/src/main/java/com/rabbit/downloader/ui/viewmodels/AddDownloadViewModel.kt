package com.rabbit.downloader.ui.viewmodels

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.rabbit.downloader.data.AppDatabase
import com.rabbit.downloader.data.Download
import com.rabbit.downloader.data.DownloadRepository
import com.rabbit.downloader.YoutubeDLManager
import com.rabbit.downloader.VideoMetadata
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.*
import com.rabbit.downloader.util.PolicyValidator
import com.rabbit.downloader.network.Aria2Client
import com.rabbit.downloader.network.model.Aria2File
import com.rabbit.downloader.network.model.JsonRpcRequest
import android.net.Uri
import android.content.Intent
import android.widget.Toast

class AddDownloadViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: DownloadRepository
    private val youtubeDLManager: YoutubeDLManager
    private val aria2Manager: com.rabbit.downloader.Aria2ProcessManager

    data class TorrentMetadata(
        val name: String,
        val totalSize: Long,
        val fileCount: Int
    )

    private val _torrentMetadata = MutableStateFlow<TorrentMetadata?>(null)
    val torrentMetadata: StateFlow<TorrentMetadata?> = _torrentMetadata.asStateFlow()

    private val _torrentFiles = MutableStateFlow<List<Aria2File>>(emptyList())
    val torrentFiles: StateFlow<List<Aria2File>> = _torrentFiles.asStateFlow()

    private val _metadata = MutableStateFlow<VideoMetadata?>(null)
    val metadata: StateFlow<VideoMetadata?> = _metadata.asStateFlow()

    private val _isFetching = MutableStateFlow(false)
    val isFetching: StateFlow<Boolean> = _isFetching.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _isSequential = MutableStateFlow(false)
    val isSequential: StateFlow<Boolean> = _isSequential.asStateFlow()

    private val _selectedFormatType = MutableStateFlow("Video") // "Video" or "Audio"
    val selectedFormatType: StateFlow<String> = _selectedFormatType.asStateFlow()

    private val _startImmediately = MutableStateFlow(true)
    val startImmediately: StateFlow<Boolean> = _startImmediately.asStateFlow()

    private val _selectedFormatId = MutableStateFlow<String?>(null)
    val selectedFormatId: StateFlow<String?> = _selectedFormatId.asStateFlow()

    private val _hideQualityPreview = MutableStateFlow(false)
    val hideQualityPreview: StateFlow<Boolean> = _hideQualityPreview.asStateFlow()

    init {
        val database = AppDatabase.getDatabase(application)
        repository = DownloadRepository(database.appDao(), application)
        youtubeDLManager = YoutubeDLManager(application)
        aria2Manager = com.rabbit.downloader.Aria2ProcessManager(application)
        
        refreshSettings()
    }

    fun refreshSettings() {
        viewModelScope.launch {
            val hide = repository.getSetting("hide_quality_preview", "false")?.toBoolean() ?: false
            _hideQualityPreview.value = hide
        }
    }

    fun updateSequential(enabled: Boolean) {
        _isSequential.value = enabled
    }

    fun updateFormatType(type: String) {
        _selectedFormatType.value = type
    }

    fun updateStartImmediately(enabled: Boolean) {
        _startImmediately.value = enabled
    }

    fun updateSelectedFormatId(formatId: String?) {
        _selectedFormatId.value = formatId
    }

    private val _extractedName = MutableStateFlow<String?>(null)
    val extractedName: StateFlow<String?> = _extractedName.asStateFlow()

    fun onUrlChanged(url: String) {
        // Clear any previous error/metadata state when user starts typing something new
        _error.value = null
        _metadata.value = null
        _selectedFormatId.value = null
        _torrentMetadata.value = null
        _torrentFiles.value = emptyList()
        
        val trimmed = url.trim()
        if (trimmed.isBlank()) {
            _extractedName.value = null
            return
        }

        // Proactively check for restrictions to show/hide error instantly
        if (PolicyValidator.isRestricted(trimmed)) {
            _error.value = PolicyValidator.getRestrictedMessage()
        }

        // Try to extract filename from URL
        var name: String? = null
        if (url.startsWith("magnet:")) {
             try {
                val uri = Uri.parse(url)
                name = uri.getQueryParameter("dn") ?: "Magnet Download"
            } catch (_: Exception) { /* Ignore parsing errors */ }
        } else {
             try {
                 val uri = Uri.parse(url)
                 name = uri.lastPathSegment
                 if (name.isNullOrBlank()) {
                     name = android.webkit.URLUtil.guessFileName(url, null, null)
                 }
             } catch (_: Exception) { /* Ignore parsing errors */ }
        }
        _extractedName.value = name
    }

    private var fetchJob: kotlinx.coroutines.Job? = null

    fun fetchMetadata(url: String) {
        fetchJob?.cancel()
        fetchJob = viewModelScope.launch {
            try {
                _isFetching.value = true
                _error.value = null
                _metadata.value = null
                _torrentMetadata.value = null
                _torrentFiles.value = emptyList()
                // Small delay to debounce rapid typing
                kotlinx.coroutines.delay(300)

                if (PolicyValidator.isRestricted(url)) {
                    _error.value = PolicyValidator.getRestrictedMessage()
                    _isFetching.value = false
                    return@launch
                }
                
                if (url.startsWith("magnet:") || 
                    (url.startsWith("http") && url.contains(".torrent", ignoreCase = true)) ||
                    url.startsWith("content://") ||
                    url.startsWith("file://")) {
                    _isFetching.value = true
                    fetchTorrentMetadata(url)
                    return@launch
                }

                val userAgent = repository.getSetting("user_agent", "Rabbit/1.0") ?: "Rabbit/1.0"
                val result = youtubeDLManager.getMetadata(url, userAgent)
                // Don't show error for generic files if result is null, just rely on extracted name
                if (isActive) {
                    _metadata.value = result
                    // Default to best format if metadata exists
                    if (result != null) {
                        _selectedFormatId.value = if (_selectedFormatType.value == "Audio") "bestaudio" else "best"
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("AddDownloadVM", "Error fetching metadata for $url", e)
                _error.value = "Metadata fetch failed: ${e.message}"
            } finally {
                _isFetching.value = false
            }
        }
    }

    fun streamVideo() {
        val formats = _metadata.value?.formats
        val selectedId = _selectedFormatId.value
        
        var streamUrl: String? = null
        if (formats != null && selectedId != null) {
            streamUrl = formats.find { it.formatId == selectedId }?.url
        }
        
        if (streamUrl.isNullOrBlank() && !formats.isNullOrEmpty()) {
             streamUrl = formats.firstOrNull { !it.url.isNullOrBlank() }?.url
        }

        if (!streamUrl.isNullOrBlank()) {
             try {
                viewModelScope.launch {
                    val userAgent = repository.getSetting("user_agent", "Rabbit/1.0") ?: "Rabbit/1.0"
                    
                    val intent = Intent(Intent.ACTION_VIEW)
                    intent.setDataAndType(Uri.parse(streamUrl), "video/*")
                    
                    // Pass headers for players that support them (VLC, MX Player)
                    intent.putExtra("http-user-agent", userAgent)
                    // Some players use headers map
                    val headers = android.os.Bundle()
                    headers.putString("User-Agent", userAgent)
                    intent.putExtra("headers", headers)
                    
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    getApplication<Application>().startActivity(intent)
                }
             } catch (e: Exception) {
                 Toast.makeText(getApplication(), "No video player found", Toast.LENGTH_SHORT).show()
             }
        } else {
             Toast.makeText(getApplication(), "Stream URL not available", Toast.LENGTH_SHORT).show()
        }
    }

    private suspend fun fetchTorrentMetadata(url: String) {
        withContext(Dispatchers.IO) {
            try {
                Log.d("AddDownloadVM", "Start fetchTorrentMetadata for $url")
                _error.value = null
                _torrentMetadata.value = null
                _torrentFiles.value = emptyList()

                // 0. Ensure engine is running
                if (!aria2Manager.isAria2Running()) {
                    Log.i("AddDownloadVM", "Aria2 not running, starting it...")
                    aria2Manager.startAria2()
                    delay(500) // Brief wait for RPC port to bind
                } else {
                    Log.d("AddDownloadVM", "Aria2 already running")
                }

                val token = "token:${repository.getRpcToken()}"
                
                // Add magnet/torrent paused to get metadata
                val options = mutableMapOf<String, String>()
                options["bt-save-metadata"] = "true"
                options["pause"] = "false" // Force start metadata fetching
                
                // Base download directory logic
                val baseDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                val rabbitDir = java.io.File(baseDir, "Rabbit")
                if (!rabbitDir.exists()) rabbitDir.mkdirs()
                options["dir"] = rabbitDir.absolutePath

                var gid: String? = null
                
                if (url.startsWith("content://") || url.startsWith("file://")) {
                    val uri = Uri.parse(url)
                    val content = withContext(Dispatchers.IO) {
                         try {
                             getApplication<android.app.Application>().contentResolver.openInputStream(uri)?.use { it.readBytes() }
                         } catch (_: Exception) { null }
                    }
                    if (content != null) {
                        val base64 = android.util.Base64.encodeToString(content, android.util.Base64.NO_WRAP)
                        val addTorrentReq = JsonRpcRequest(
                            id = java.util.UUID.randomUUID().toString(),
                            method = "aria2.addTorrent",
                            params = listOf(token, base64, emptyList<String>(), options)
                        )
                        val addResp = Aria2Client.service.executeStringResult(addTorrentReq)
                        if (addResp.isSuccessful) gid = addResp.body()?.result
                    }
                } else {
                    val addReq = JsonRpcRequest(
                        id = java.util.UUID.randomUUID().toString(),
                        method = "aria2.addUri",
                        params = listOf(token, listOf(url), options)
                    )
                    Log.d("AddDownloadVM", "Adding magnet/torrent to Aria2...")
                    val addResp = Aria2Client.service.executeStringResult(addReq)
                    Log.d("AddDownloadVM", "Aria2 add response code: ${addResp.code()}")
                    if (addResp.isSuccessful) {
                        gid = addResp.body()?.result
                        Log.d("AddDownloadVM", "Aria2 add success, GID: $gid")
                    } else {
                        Log.e("AddDownloadVM", "Aria2 add failed: ${addResp.errorBody()?.string()}")
                    }
                }

                if (gid == null) {
                    _error.value = "Failed to add torrent metadata task"
                    _isFetching.value = false
                    return@withContext
                }
                
                var metadataFound = false
                var attempts = 0
                val maxAttempts = 60 // 60 seconds for magnet metadata
                
                while (!metadataFound && attempts < maxAttempts && isActive) {
                    delay(2000) // 2 second delay for magnet metadata
                    attempts += 2
                    
                    val statusReq = JsonRpcRequest(
                        id = java.util.UUID.randomUUID().toString(),
                        method = "aria2.tellStatus",
                        params = listOf(token, gid)
                    )
                    
                    val statusResp = Aria2Client.service.tellStatus(statusReq)
                    if (!statusResp.isSuccessful) {
                        Log.e("AddDownloadVM", "tellStatus failed for $gid: ${statusResp.errorBody()?.string()}")
                        continue
                    }
                    val task = statusResp.body()?.result ?: continue
                    
                    // Force unpause if it somehow got paused (engine global state or worker interference)
                    if (task.status == "paused") {
                        Log.i("AddDownloadVM", "Discovery task $gid is paused. Unpausing...")
                        try {
                            val unpauseReq = JsonRpcRequest(id = java.util.UUID.randomUUID().toString(), method = "aria2.unpause", params = listOf(token, gid))
                            Aria2Client.service.executeStringResult(unpauseReq)
                        } catch (_: Exception) { /* Ignore unpause errors */ }
                    }
                    
                    Log.d("AddDownloadVM", "Metadata-Task status for $gid: ${task.status}, followedBy: ${task.followedBy}")
                    
                    val followedBy = task.followedBy
                    if (!followedBy.isNullOrEmpty()) {
                        val childGid = followedBy.first()
                        val childStatusReq = JsonRpcRequest(
                            id = java.util.UUID.randomUUID().toString(),
                            method = "aria2.tellStatus",
                            params = listOf(token, childGid)
                        )
                        val childStatusResp = Aria2Client.service.tellStatus(childStatusReq)
                        val childTask = childStatusResp.body()?.result
                        
                        // Ensure we actually have file info before stopping
                        if (childTask != null && !childTask.files.isNullOrEmpty()) {
                            val files = childTask.files
                            val length = childTask.totalLength.toLongOrNull() ?: 0L
                            
                            if (length > 0 || !childTask.bittorrent?.info?.name.isNullOrBlank()) {
                                Log.i("AddDownloadVM", "Successfully discovered magnet metadata from child $childGid")
                                _torrentFiles.value = files
                                _torrentMetadata.value = TorrentMetadata(
                                    name = childTask.bittorrent?.info?.name ?: "Torrent Download",
                                    totalSize = length,
                                    fileCount = files.size
                                )
                                metadataFound = true
                                
                                // Cleanup child task
                                try {
                                    val removeChildReq = JsonRpcRequest(id = java.util.UUID.randomUUID().toString(), method = "aria2.remove", params = listOf(token, childGid))
                                    Aria2Client.service.executeStringResult(removeChildReq)
                                    val removeChildResReq = JsonRpcRequest(id = java.util.UUID.randomUUID().toString(), method = "aria2.removeDownloadResult", params = listOf(token, childGid))
                                    Aria2Client.service.executeStringResult(removeChildResReq)
                                } catch (_: Exception) { /* Ignore cleanup errors */ }
                            }
                        }
                    } else if (!task.bittorrent?.info?.name.isNullOrBlank() && (task.totalLength.toLongOrNull() ?: 0L) > 0) {
                         // Magnet metadata found in the same task (less common but possible)
                         Log.i("AddDownloadVM", "Successfully discovered magnet metadata in original task $gid")
                         val files = task.files ?: emptyList()
                         _torrentFiles.value = files
                         _torrentMetadata.value = TorrentMetadata(
                             name = task.bittorrent?.info?.name ?: "Torrent Download",
                             totalSize = task.totalLength.toLongOrNull() ?: 0L,
                             fileCount = files.size
                         )
                         metadataFound = true
                    }
                }
                
                // Cleanup temp task
                val removeReq = JsonRpcRequest(
                    id = java.util.UUID.randomUUID().toString(),
                    method = "aria2.remove",
                    params = listOf(token, gid)
                )
                Aria2Client.service.executeStringResult(removeReq)
                val removeResReq = JsonRpcRequest(
                    id = java.util.UUID.randomUUID().toString(),
                    method = "aria2.removeDownloadResult",
                    params = listOf(token, gid)
                )
                Aria2Client.service.executeStringResult(removeResReq)

                if (!metadataFound) {
                    _error.value = "Metadata discovery timed out. Ensure peers are available."
                }

            } catch (e: Exception) {
                _error.value = "Torrent error: ${e.message}"
            } finally {
                _isFetching.value = false
            }
        }
    }

    fun addDownload(url: String, isVideo: Boolean = false, selectedFormat: String? = null, selectedFormatId: String? = null, selectedQuality: String? = null, isSequential: Boolean = false, startImmediately: Boolean = true) {
        android.util.Log.d("AddDownloadVM", "addDownload() called for $url (isVideo=$isVideo, startImmediately=$startImmediately)")
        viewModelScope.launch {
            if (PolicyValidator.isRestricted(url)) {
                _error.value = PolicyValidator.getRestrictedMessage()
                return@launch
            }
            try {
                withContext(NonCancellable) {
                    // Check for duplicates
                    val existing = repository.getDownloadsByStatusSync(listOf("Pending", "Downloading", "Waiting", "Paused", "Completed"))
                    
                    // Handle local torrent file URI
                    if (url.startsWith("content://") || url.startsWith("file://")) {
                        val uri = Uri.parse(url)
                        val type = getApplication<android.app.Application>().contentResolver.getType(uri)
                        val isTorrentFile = type == "application/x-bittorrent" || 
                                           uri.path?.endsWith(".torrent", ignoreCase = true) == true
                        
                        if (isTorrentFile) {
                            val content = withContext(Dispatchers.IO) {
                                try {
                                    getApplication<android.app.Application>().contentResolver.openInputStream(uri)?.use { it.readBytes() }
                                } catch (_: Exception) { null }
                            }
                            if (content != null) {
                                val base64 = android.util.Base64.encodeToString(content, android.util.Base64.NO_WRAP)
                                if (existing.any { it.torrentData == base64 }) {
                                    withContext(Dispatchers.Main) {
                                        android.widget.Toast.makeText(getApplication(), "Download already exists", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                    return@withContext
                                }
                                
                                repository.insertDownload(
                                    Download(
                                        url = url,
                                        title = "Torrent File",
                                        status = if (startImmediately) "Pending" else "Paused",
                                        engine = "aria2",
                                        torrentData = base64,
                                        isSequential = isSequential,
                                        source = "App"
                                    )
                                )
                                repository.enqueueDownloadWork()
                                return@withContext
                            }
                        }
                    }

                    if (existing.any { it.url == url }) {
                         Log.d("AddDownloadVM", "Duplicate URL ignored: $url")
                         withContext(Dispatchers.Main) {
                             android.widget.Toast.makeText(getApplication(), "Download already exists", android.widget.Toast.LENGTH_SHORT).show()
                         }
                         return@withContext
                    }

                    // Pre-check for existing files in the download directory
                    val baseDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                    val rabbitDir = java.io.File(baseDir, "Rabbit")
                    
                    if (isVideo) {
                        val meta = _metadata.value
                        val title = meta?.title ?: "Video Download"
                        
                        // Check main dir and common subfolders
                        val possibleFiles = listOf(
                            java.io.File(rabbitDir, title),
                            java.io.File(rabbitDir, "$title.mp4"),
                            java.io.File(rabbitDir, "$title.mkv"),
                            java.io.File(java.io.File(rabbitDir, "Video"), title),
                            java.io.File(java.io.File(rabbitDir, "Video"), "$title.mp4")
                        )

                        if (possibleFiles.any { it.exists() }) {
                            withContext(Dispatchers.Main) {
                                android.widget.Toast.makeText(getApplication(), "File exists. Delete file to start download. Rabbit cannot overwrite files due to system permissions.", android.widget.Toast.LENGTH_LONG).show()
                            }
                            return@withContext
                        }

                        Log.d("AddDownloadVM", "Inserting video download: ${meta?.title}")
                        repository.insertDownload(
                            Download(
                                url = url,
                                title = meta?.title ?: "Video Download",
                                status = if (startImmediately) "Pending" else "Paused",
                                gid = "youtubedl_${System.currentTimeMillis()}",
                                engine = "yt-dlp",
                                filePath = null,
                                thumbnailUrl = meta?.thumbnail,
                                format = selectedFormatId ?: selectedFormat ?: "best",
                                quality = selectedQuality ?: "best",
                                isSequential = isSequential,
                                source = "App"
                            )
                        )
                        Log.d("AddDownloadVM", "Video inserted, triggering worker")
                        repository.enqueueDownloadWork()
                    } else {
                        // Check if it's a known video domain or direct video extension even if metadata failed
                        val isLikelyVideo = url.contains("youtube") || url.contains("youtu.be") || 
                                           url.contains("vimeo") || url.contains("tiktok") || url.contains("x.com") || url.contains("twitter") ||
                                           url.contains("dailymotion") || url.contains("instagram") || url.contains("facebook") ||
                                           url.contains("pinterest") || url.contains("reddit") ||
                                           url.contains("video") || url.contains("movie") || 
                                           url.endsWith(".m3u8", ignoreCase = true) || url.endsWith(".mp4", ignoreCase = true) ||
                                           url.endsWith(".webm", ignoreCase = true) || url.endsWith(".mkv", ignoreCase = true) ||
                                           url.endsWith(".avi", ignoreCase = true) || url.endsWith(".mov", ignoreCase = true) ||
                                           url.endsWith(".mp3", ignoreCase = true) || url.endsWith(".m4a", ignoreCase = true)

                        // Use cached extracted name if available, otherwise try to parse
                        var extractedTitle = _extractedName.value
                        if (extractedTitle.isNullOrBlank()) {
                              if (!url.startsWith("magnet:")) {
                                 try {
                                     val uri = Uri.parse(url)
                                     extractedTitle = uri.lastPathSegment
                                     if (extractedTitle.isNullOrBlank()) {
                                         extractedTitle = android.webkit.URLUtil.guessFileName(url, null, null)
                                     }
                                 } catch (_: Exception) { /* Ignore parsing errors */ }
                            } else {
                                try {
                                    val uri = Uri.parse(url)
                                    extractedTitle = uri.getQueryParameter("dn")
                                } catch (_: Exception) { /* Ignore parsing errors */ }
                            }
                        }

                        val finalTitle = if (!extractedTitle.isNullOrBlank()) {
                            extractedTitle
                        } else if (isLikelyVideo) {
                            "Video Download (Pending)"
                        } else if (url.startsWith("magnet:")) {
                            "Magnet Download: Fetching Metadata..."
                        } else {
                            "File Download"
                        }

                        // Pre-check for real filenames (excluding placeholders)
                        if (finalTitle != "Video Download (Pending)" && 
                            finalTitle != "Magnet Download: Fetching Metadata..." && 
                            finalTitle != "File Download") {
                            
                            val possibleFiles = listOf(
                                java.io.File(rabbitDir, finalTitle),
                                java.io.File(java.io.File(rabbitDir, "Torrent"), finalTitle),
                                java.io.File(java.io.File(rabbitDir, "Compressed"), finalTitle),
                                java.io.File(java.io.File(rabbitDir, "Software"), finalTitle),
                                java.io.File(java.io.File(rabbitDir, "Video"), finalTitle),
                                java.io.File(java.io.File(rabbitDir, "Documents"), finalTitle),
                                java.io.File(java.io.File(rabbitDir, "Music"), finalTitle)
                            )

                            if (possibleFiles.any { it.exists() }) {
                                withContext(Dispatchers.Main) {
                                    android.widget.Toast.makeText(getApplication(), "File exists. Delete file to start download. Rabbit cannot overwrite files due to system permissions.", android.widget.Toast.LENGTH_LONG).show()
                                }
                                return@withContext
                            }
                        }
                        
                        // If it looks like a direct file link (has extension), prefer Aria2 unless it's strictly a video site
                        val hasExtension = extractedTitle?.contains(".") == true
                        val forceAria = hasExtension && !isLikelyVideo

                        val useYtDlp = isLikelyVideo && !forceAria
                        Log.d("AddDownloadVM", "Inserting general download: $finalTitle (engine=${if (useYtDlp) "yt-dlp" else "aria2"})")
                        repository.insertDownload(
                            Download(
                                url = url,
                                title = finalTitle,
                                status = if (startImmediately) "Pending" else "Paused",
                                gid = if (useYtDlp) "youtubedl_${System.currentTimeMillis()}" else null,
                                engine = if (useYtDlp) "yt-dlp" else "aria2",
                                format = if (useYtDlp) (selectedFormatId ?: selectedFormat ?: if (_selectedFormatType.value == "Audio") "bestaudio" else "best") else "best",
                                quality = selectedQuality ?: "best",
                                filePath = null,
                                isSequential = isSequential,
                                source = "App"
                            )
                        )
                        Log.d("AddDownloadVM", "General download inserted, triggering worker")
                        repository.enqueueDownloadWork()
                    }
                }
            } catch (e: Exception) {
                Log.e("AddDownloadVM", "FAILED to add download", e)
            }
        }
    }

    fun addTorrentDownload(url: String, isSequential: Boolean = false, startImmediately: Boolean = true) {
        Log.d("AddDownloadVM", "addTorrentDownload() called for $url with metadata already loaded")
        viewModelScope.launch {
            try {
                withContext(NonCancellable) {
                    val metadata = _torrentMetadata.value
                    if (metadata == null) {
                        Log.e("AddDownloadVM", "addTorrentDownload called but metadata is null")
                        return@withContext
                    }

                    // Check for duplicates
                    val existing = repository.getDownloadsByStatusSync(listOf("Pending", "Downloading", "Waiting", "Paused", "Completed"))
                    if (existing.any { it.url == url }) {
                        Log.d("AddDownloadVM", "Duplicate torrent URL ignored: $url")
                        withContext(Dispatchers.Main) {
                            android.widget.Toast.makeText(getApplication(), "Download already exists", android.widget.Toast.LENGTH_SHORT).show()
                        }
                        return@withContext
                    }

                    Log.d("AddDownloadVM", "Inserting torrent download: ${metadata.name}")
                    repository.insertDownload(
                        Download(
                            url = url,
                            title = metadata.name,
                            status = if (startImmediately) "Pending" else "Paused",
                            engine = "aria2",
                            isSequential = isSequential,
                            source = "App"
                        )
                    )
                    Log.d("AddDownloadVM", "Torrent inserted, triggering worker")
                    repository.enqueueDownloadWork()
                }
            } catch (e: Exception) {
                Log.e("AddDownloadVM", "FAILED to add torrent download", e)
            }
        }
    }

    class Factory(private val application: Application) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(AddDownloadViewModel::class.java)) {
                @Suppress("UNCHECKED_CAST")
                return AddDownloadViewModel(application) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }
}
