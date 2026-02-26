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
import com.rabbit.downloader.PlaylistEntry
import com.rabbit.downloader.VideoMetadata
import com.rabbit.downloader.VideoFormat
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.*
import com.rabbit.downloader.util.PolicyValidator
import com.rabbit.downloader.network.Aria2Client
import com.rabbit.downloader.network.model.Aria2File
import com.rabbit.downloader.network.model.JsonRpcParams
import com.rabbit.downloader.network.model.JsonRpcRequest
import com.rabbit.downloader.util.TorrentNetworkDefaults
import com.rabbit.downloader.ui.viewmodels.core.TorrentDiscoveryPolicy
import com.rabbit.downloader.ui.viewmodels.core.TorrentDiscoveryState
import android.net.Uri
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.content.Intent
import android.widget.Toast
import android.provider.OpenableColumns
import androidx.core.net.toUri
import java.io.File
import retrofit2.Response

class AddDownloadViewModel(application: Application) : AndroidViewModel(application) {
    private companion object {
        const val MIN_YOUTUBE_VIDEO_ID_LENGTH = 11
    }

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
    private val _selectedTorrentFileIndices = MutableStateFlow<Set<String>>(emptySet())
    val selectedTorrentFileIndices: StateFlow<Set<String>> = _selectedTorrentFileIndices.asStateFlow()

    private val _metadata = MutableStateFlow<VideoMetadata?>(null)
    val metadata: StateFlow<VideoMetadata?> = _metadata.asStateFlow()
    private val _playlistEntries = MutableStateFlow<List<PlaylistEntry>>(emptyList())
    val playlistEntries: StateFlow<List<PlaylistEntry>> = _playlistEntries.asStateFlow()
    private val _selectedPlaylistEntryIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedPlaylistEntryIds: StateFlow<Set<String>> = _selectedPlaylistEntryIds.asStateFlow()

    private val _isFetching = MutableStateFlow(false)
    val isFetching: StateFlow<Boolean> = _isFetching.asStateFlow()

    data class StreamInfo(val url: String, val title: String, val headers: Map<String, String>? = null)
    private val _streamInfo = MutableStateFlow<StreamInfo?>(null)
    val streamInfo: StateFlow<StreamInfo?> = _streamInfo.asStateFlow()

    fun clearStreamInfo() { _streamInfo.value = null }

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

    private val _hapticEnabled = MutableStateFlow(true)
    val hapticEnabled: StateFlow<Boolean> = _hapticEnabled.asStateFlow()
    private val _useBuiltinVideoPlayer = MutableStateFlow(true)
    val useBuiltinVideoPlayer: StateFlow<Boolean> = _useBuiltinVideoPlayer.asStateFlow()
    private val _remoteEnabled = MutableStateFlow(false)
    val remoteEnabled: StateFlow<Boolean> = _remoteEnabled.asStateFlow()
    private var metadataDiscoveryGid: String? = null
    private var metadataDiscoveryInfoHash: String? = null
    private var metadataDiscoveryTempDir: File? = null
    private val _torrentDiscoveryState = MutableStateFlow<TorrentDiscoveryState>(TorrentDiscoveryState.Idle)
    val torrentDiscoveryState: StateFlow<TorrentDiscoveryState> = _torrentDiscoveryState.asStateFlow()
    private var discoverySessionCounter: Long = 0L
    private var activeDiscoverySessionId: Long = 0L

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

            val haptic = repository.getSetting("haptic_enabled", "true")?.toBoolean() ?: true
            _hapticEnabled.value = haptic

            val useBuiltinPlayer = repository.getSetting("use_builtin_video_player", "true")?.toBoolean() ?: true
            _useBuiltinVideoPlayer.value = useBuiltinPlayer

            val remoteEnabled = repository.getSetting("remote_enabled", "false")?.toBoolean() ?: false
            _remoteEnabled.value = remoteEnabled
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

    fun togglePlaylistEntrySelection(id: String, selected: Boolean) {
        val updated = _selectedPlaylistEntryIds.value.toMutableSet()
        if (selected) updated.add(id) else updated.remove(id)
        _selectedPlaylistEntryIds.value = updated
    }

    fun selectAllPlaylistEntries() {
        _selectedPlaylistEntryIds.value = _playlistEntries.value.map { it.id }.toSet()
    }

    fun clearAllPlaylistEntries() {
        _selectedPlaylistEntryIds.value = emptySet()
    }

    fun toggleTorrentFileSelection(index: String, selected: Boolean) {
        val current = _selectedTorrentFileIndices.value.toMutableSet()
        if (selected) current.add(index) else current.remove(index)
        _selectedTorrentFileIndices.value = current
    }

    fun selectAllTorrentFiles() {
        _selectedTorrentFileIndices.value = _torrentFiles.value.map { it.index }.toSet()
    }

    fun clearAllTorrentFiles() {
        _selectedTorrentFileIndices.value = emptySet()
    }

    fun selectedTorrentSizeBytes(): Long {
        val selected = _selectedTorrentFileIndices.value
        if (selected.isEmpty()) return 0L
        return _torrentFiles.value
            .filter { it.index in selected }
            .sumOf { it.length.toLongOrNull() ?: 0L }
    }

    private val _extractedName = MutableStateFlow<String?>(null)
    val extractedName: StateFlow<String?> = _extractedName.asStateFlow()

    private val _currentUrl = MutableStateFlow("")
    val currentUrl: StateFlow<String> = _currentUrl.asStateFlow()

    fun onUrlChanged(url: String) {
        _currentUrl.value = url
        activeDiscoverySessionId = 0L
        _torrentDiscoveryState.value = TorrentDiscoveryState.Idle
        // Clear any previous error/metadata state when user starts typing something new
        _error.value = null
        _metadata.value = null
        _playlistEntries.value = emptyList()
        _selectedPlaylistEntryIds.value = emptySet()
        _selectedFormatId.value = null
        _torrentMetadata.value = null
        _torrentFiles.value = emptyList()
                _selectedTorrentFileIndices.value = emptySet()
        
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
                val uri = url.toUri()
                name = uri.getQueryParameter("dn") ?: "Magnet Download"
            } catch (_: Exception) { /* Ignore parsing errors */ }
        } else if (url.startsWith("content://")) {
            name = resolveDisplayNameFromUri(url) ?: "Selected Local File"
        } else if (url.startsWith("file://")) {
            name = try {
                File(url.toUri().path ?: "").name.ifBlank { "Selected Local File" }
            } catch (_: Exception) {
                "Selected Local File"
            }
        } else {
             try {
                 val uri = url.toUri()
                 name = uri.lastPathSegment
                 if (name.isNullOrBlank()) {
                     name = android.webkit.URLUtil.guessFileName(url, null, null)
                 }
             } catch (_: Exception) { /* Ignore parsing errors */ }
        }
        _extractedName.value = name
    }

    
    private fun resolveDisplayNameFromUri(uriString: String): String? {
        return try {
            val uri = uriString.toUri()
            getApplication<Application>().contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && cursor.moveToFirst()) {
                    cursor.getString(index)
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }
    private var fetchJob: kotlinx.coroutines.Job? = null

    private fun beginDiscoverySession(url: String): Long {
        discoverySessionCounter += 1L
        activeDiscoverySessionId = discoverySessionCounter
        _torrentDiscoveryState.value = TorrentDiscoveryState.Discovering(activeDiscoverySessionId, url)
        return activeDiscoverySessionId
    }

    private fun isDiscoverySessionActive(sessionId: Long): Boolean {
        return activeDiscoverySessionId == sessionId
    }

    private fun logDiscovery(sessionId: Long, message: String) {
        Log.d("AddDownloadVM", "[session=$sessionId] $message")
    }

    fun fetchMetadata(url: String) {
        fetchJob?.cancel()
        fetchJob = viewModelScope.launch {
            try {
                _isFetching.value = true
                _error.value = null
                _metadata.value = null
                _playlistEntries.value = emptyList()
                _selectedPlaylistEntryIds.value = emptySet()
                _torrentMetadata.value = null
                _torrentFiles.value = emptyList()
                _selectedTorrentFileIndices.value = emptySet()
                // Small delay to debounce rapid typing
                kotlinx.coroutines.delay(300)

                if (PolicyValidator.isRestricted(url)) {
                    _error.value = PolicyValidator.getRestrictedMessage()
                    _isFetching.value = false
                    return@launch
                }

                val remoteAccessEnabled = repository.getSetting("remote_enabled", "false")?.toBoolean() ?: false
                if (url.startsWith("magnet:") && remoteAccessEnabled) {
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
                val isPlaylistUrl = isPotentialPlaylist(url)
                if (isPlaylistUrl) {
                    // Playlist/Mix URLs can hang when fetched as single-video metadata first.
                    // Resolve playlist entries first so UI can render selectable items quickly.
                    val playlistCandidates = youtubeDLManager.getPlaylistEntries(url, userAgent)
                    val mixFallbackEntry = if (playlistCandidates.isEmpty()) buildYoutubeMixFallbackEntry(url) else null
                    if (isActive) {
                        val finalEntries = if (playlistCandidates.isNotEmpty()) playlistCandidates else listOfNotNull(mixFallbackEntry)
                        _playlistEntries.value = finalEntries
                        _selectedPlaylistEntryIds.value = finalEntries.map { it.id }.toSet()
                        _metadata.value = null
                        _selectedFormatId.value = if (_selectedFormatType.value == "Audio") "bestaudio" else "best"
                        if (finalEntries.isEmpty()) {
                            _error.value = buildPlaylistFetchError(url)
                        } else {
                            _error.value = null
                        }
                    }
                    return@launch
                }

                val result = youtubeDLManager.getMetadata(url, userAgent)
                // Don't show error for generic files if result is null, just rely on extracted name
                if (isActive) {
                    _metadata.value = result
                    _playlistEntries.value = emptyList()
                    _selectedPlaylistEntryIds.value = emptySet()
                    // Default to best format if metadata exists
                    if (result != null) {
                        _selectedFormatId.value = if (_selectedFormatType.value == "Audio") "bestaudio" else "best"
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                android.util.Log.e("AddDownloadVM", "Error fetching metadata for $url", e)
                _error.value = "Metadata fetch failed: ${e.message}"
            } finally {
                _isFetching.value = false
                if (_torrentDiscoveryState.value is TorrentDiscoveryState.Discovering) {
                    _torrentDiscoveryState.value = TorrentDiscoveryState.Idle
                }
            }
        }
    }

    fun streamVideo(useInternal: Boolean = false) {
        val formats = _metadata.value?.formats
        val selectedId = _selectedFormatId.value
        
        var selectedFormat: VideoFormat? = null
        if (formats != null && selectedId != null) {
            selectedFormat = formats.find { it.formatId == selectedId }
        }
        
        if (selectedFormat == null && !formats.isNullOrEmpty()) {
             val isAudioOnlySelected = _selectedFormatType.value == "Audio"
             selectedFormat = if (isAudioOnlySelected) {
                 // Try to find the best audio-only stream
                 formats.filter { (it.vcodec == "none" || it.vcodec == null) && !it.url.isNullOrBlank() }
                        .sortedByDescending { it.abr ?: 0f }
                        .firstOrNull()
             } else {
                 // For YouTube/Video, we MUST prioritize combined streams (video + audio).
                 // We prefer progressive MP4s (protocol == 'https' and ext == 'mp4') over HLS manifests
                 // because they are much more stable in external players and don't require segment auth.
                 val combined = formats.filter { 
                     it.vcodec != "none" && it.vcodec != null && 
                     it.acodec != "none" && it.acodec != null && 
                     !it.url.isNullOrBlank()
                 }
                 
                 // Progressive streams usually have protocol 'https' or 'http' in yt-dlp, 
                 // while manifests are 'm3u8_native', 'm3u8', 'dash', etc.
                 val progressive = combined.filter { 
                     val p = it.protocol?.lowercase() ?: ""
                     p == "https" || p == "http"
                 }.sortedByDescending { it.resolution?.filter { c -> c.isDigit() }?.toIntOrNull() ?: 0 }
                 
                 // If we have a progressive MP4 (like itag 22 or 18), use it even if it's lower res than HLS
                 // because it's much more likely to work in VLC.
                 val bestProgressive = progressive.firstOrNull()
                 
                 // If the user manually selected something that is HLS/DASH, we might want to warn or override
                 // but for now, if NOT selected, we pick the best progressive.
                 bestProgressive ?: combined.sortedByDescending { 
                     it.resolution?.filter { c -> c.isDigit() }?.toIntOrNull() ?: 0 
                 }.firstOrNull() ?: formats.firstOrNull { it.vcodec != "none" && !it.url.isNullOrBlank() }
             } ?: formats.firstOrNull { !it.url.isNullOrBlank() }
        }
        
        // Final sanity check for YouTube: if the selected format is clearly HLS manifest (itab 301, etc.)
        // and a progressive one is available, we override it for STREAMING to ensure it works.
        if (selectedFormat != null && _currentUrl.value.contains("youtube.com|youtu.be".toRegex())) {
            val p = selectedFormat.protocol?.lowercase() ?: ""
            if (p.contains("m3u8") || p.contains("dash")) {
                val alternative = formats?.filter { 
                    it.vcodec != "none" && it.acodec != "none" && 
                    (it.protocol == "https" || it.protocol == "http") 
                }?.sortedByDescending { it.resolution?.filter { c -> c.isDigit() }?.toIntOrNull() ?: 0 }
                ?.firstOrNull()
                
                if (alternative != null) {
                    Log.d("AddDownloadVM", "Overriding HLS format ${selectedFormat.formatId} with stable progressive ${alternative.formatId} for streaming")
                    selectedFormat = alternative
                }
            }
        }

        var streamUrl = selectedFormat?.url
        val extractedHeaders = selectedFormat?.httpHeaders

        // Fallback for direct links if metadata failed or it's a direct resource
        if (streamUrl.isNullOrBlank()) {
            val url = _currentUrl.value.trim()
            val mediaExtensions = listOf("mp4", "mkv", "avi", "webm", "mov", "mp3", "m4a", "wav", "flac", "ogg", "opus")
            val isMedia = mediaExtensions.any { url.lowercase().endsWith(".$it") } || 
                          mediaExtensions.any { url.lowercase().contains(".$it?") }
            
            if (isMedia) {
                streamUrl = url
            }
        }

        if (!streamUrl.isNullOrBlank()) {
             try {
                viewModelScope.launch {
                    val fallbackUserAgent = repository.getSetting("user_agent", "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Mobile Safari/537.36") ?: "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Mobile Safari/537.36"
                    
                    Log.d("AddDownloadVM", "Streaming URL: $streamUrl")
                    Log.d("AddDownloadVM", "Selected Format: ${selectedFormat?.formatId} (${selectedFormat?.resolution})")
                    
                    val intent = Intent(Intent.ACTION_VIEW)
                    val mimeType = if (selectedFormat?.vcodec == "none" || _selectedFormatType.value == "Audio") "audio/*" else "video/*"
                    intent.setDataAndType(streamUrl.toUri(), mimeType)
                    
                    // Bundle headers for VLC/MX Player
                    val headersBundle = android.os.Bundle()
                    
                    // 1. Apply headers from yt-dlp (highest priority)
                    var cookies: String? = null
                    extractedHeaders?.let { headers ->
                        Log.d("AddDownloadVM", "Applying extracted headers: ${headers.keys}")
                        for ((key, value) in headers) {
                            headersBundle.putString(key, value)
                            
                            val lowerKey = key.lowercase()
                            if (lowerKey == "user-agent") {
                                intent.putExtra("http-user-agent", value)
                            } else if (lowerKey == "referer") {
                                intent.putExtra("Referer", value)
                                intent.putExtra("http-referrer", value)
                            } else if (lowerKey == "cookie") {
                                cookies = value
                                intent.putExtra("cookies", value)
                                intent.putExtra("http-cookie", value) // VLC specific fallback
                            }
                        }
                    }
                    
                    // 2. Fallbacks if specific headers are missing
                    if (!headersBundle.containsKey("User-Agent")) {
                        headersBundle.putString("User-Agent", fallbackUserAgent)
                        intent.putExtra("http-user-agent", fallbackUserAgent)
                    }
                    
                    if (streamUrl.contains("googlevideo.com")) {
                        Log.d("AddDownloadVM", "Applying YouTube specific fixes")
                        if (!headersBundle.containsKey("Referer")) {
                            headersBundle.putString("Referer", "https://www.youtube.com/")
                            intent.putExtra("Referer", "https://www.youtube.com/")
                            intent.putExtra("http-referrer", "https://www.youtube.com/")
                        }
                        // Ensure we have a cookie extra if found in headers
                        if (cookies != null) {
                            intent.putExtra("cookies", cookies)
                            intent.putExtra("http-cookie", cookies)
                        }
                    }

                    // Standard Android extra for headers
                    intent.putExtra("headers", headersBundle)
                    intent.putExtra("android.media.intent.extra.HTTP_HEADERS", headersBundle)
                    
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    
                    if (useInternal) {
                        _streamInfo.value = StreamInfo(
                            url = streamUrl,
                            title = metadata.value?.title ?: _extractedName.value ?: "Stream",
                            headers = extractedHeaders
                        )
                    } else {
                        Log.d("AddDownloadVM", "Launching intent for MIME: $mimeType")
                        getApplication<Application>().startActivity(intent)
                    }
                }
             } catch (e: Exception) {
                 Log.e("AddDownloadVM", "Streaming launch failed", e)
                 Toast.makeText(getApplication(), "No compatible video player found", Toast.LENGTH_SHORT).show()
             }
        } else {
             Toast.makeText(getApplication(), "Stream URL not available", Toast.LENGTH_SHORT).show()
        }
    }

    private fun String.equalsIgnoreCase(other: String): Boolean = this.equals(other, ignoreCase = true)

    private suspend fun fetchTorrentMetadata(url: String) {
        withContext(Dispatchers.IO) {
            var cleanupToken: String? = null
            var keepDiscoveryTask = false
            val sessionId = beginDiscoverySession(url)
            try {
                logDiscovery(sessionId, "Start fetchTorrentMetadata for $url")
                _error.value = null
                DownloadRepository.clearDiscoveryReserved(metadataDiscoveryGid)
                metadataDiscoveryGid = null
                metadataDiscoveryInfoHash = null
                metadataDiscoveryTempDir = null
                _torrentMetadata.value = null
                _torrentFiles.value = emptyList()
                _selectedTorrentFileIndices.value = emptySet()

                // 0. Ensure engine is running
                if (!aria2Manager.isAria2Running()) {
                    Log.i("AddDownloadVM", "Aria2 not running, starting it...")
                    aria2Manager.startAria2()
                    delay(500) // Brief wait for RPC port to bind
                } else {
                    Log.d("AddDownloadVM", "Aria2 already running")
                }

                val token = "token:${repository.getRpcToken()}"
                cleanupToken = token
                
                val mobileCompat = (repository.getSetting("mobile_torrent_compat_mode", "false") ?: "false").toBoolean()
                val autoFallback = (repository.getSetting("auto_torrent_fallback_mode", "true") ?: "true").toBoolean()
                val canFallback = autoFallback && !url.startsWith("content://") && !url.startsWith("file://")

                // Base download directory logic
                val baseDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                val rabbitDir = java.io.File(baseDir, "Rabbit")
                if (!rabbitDir.exists()) rabbitDir.mkdirs()
                val tempRoot = File(rabbitDir, ".metadata_discovery")
                if (!tempRoot.exists()) tempRoot.mkdirs()

                var metadataFound = false
                var usedFallback = false
                var lastError: String? = null

                val attempts = if (canFallback) listOf(false, true) else listOf(false)
                for (useFallbackProfile in attempts) {
                    if (metadataFound || !isActive || !isDiscoverySessionActive(sessionId)) break
                    usedFallback = useFallbackProfile

                    val options = mutableMapOf<String, String>()
                    options["bt-save-metadata"] = "true"
                    options["allow-overwrite"] = "true"
                    options["remove-control-file"] = "true"
                    options["auto-file-renaming"] = "false"
                    options["pause"] = "false"

                    if (useFallbackProfile) {
                        TorrentNetworkDefaults.applyHttpFallbackTo(options)
                    } else if (mobileCompat && isCellularNetworkActive()) {
                        TorrentNetworkDefaults.applyMobileCompatTo(options)
                    } else {
                        TorrentNetworkDefaults.applyTo(options)
                    }

                    val tempDir = File(tempRoot, java.util.UUID.randomUUID().toString())
                    if (!tempDir.exists()) tempDir.mkdirs()
                    metadataDiscoveryTempDir = tempDir
                    options["dir"] = tempDir.absolutePath

                    var gid: String? = null
                    if (url.startsWith("content://") || url.startsWith("file://")) {
                        options["pause"] = "true"
                        val uri = url.toUri()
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
                                params = JsonRpcParams.tokenWith(token, base64, emptyList<String>(), options)
                            )
                            val addResp = Aria2Client.service.executeStringResult(addTorrentReq)
                            if (addResp.isSuccessful) gid = addResp.body()?.result
                        }
                    } else {
                        val addReq = JsonRpcRequest(
                            id = java.util.UUID.randomUUID().toString(),
                            method = "aria2.addUri",
                            params = JsonRpcParams.tokenWith(token, listOf(url), options)
                        )
                        logDiscovery(sessionId, "Adding magnet/torrent to Aria2 (fallback=$useFallbackProfile)")
                        val addResp = Aria2Client.service.executeStringResult(addReq)
                        if (addResp.isSuccessful) {
                            gid = addResp.body()?.result
                        } else {
                            lastError = "Failed to add metadata task"
                            try { lastError = addResp.errorBody()?.string() ?: lastError } catch (_: Exception) {}
                        }
                    }

                    if (gid == null) {
                        cleanupDiscoveryTask(token, gid)
                        if (tempDir.exists()) tempDir.deleteRecursively()
                        metadataDiscoveryTempDir = null
                        if (!useFallbackProfile && canFallback) continue
                        break
                    }

                    metadataDiscoveryGid = gid
                    DownloadRepository.markDiscoveryReserved(gid)
                    var elapsed = 0
                    val maxSeconds = if (useFallbackProfile) 210 else 90
                    while (!metadataFound && elapsed < maxSeconds && isActive && isDiscoverySessionActive(sessionId)) {
                        delay(2000)
                        elapsed += 2
                        val currentGid = gid ?: break

                        val statusReq = JsonRpcRequest(
                            id = java.util.UUID.randomUUID().toString(),
                            method = "aria2.tellStatus",
                            params = JsonRpcParams.tokenGid(token, currentGid)
                        )
                        val statusResp = Aria2Client.service.tellStatus(statusReq)
                        if (!statusResp.isSuccessful) {
                            continue
                        }
                        val task = statusResp.body()?.result ?: continue

                        if (task.status == "error") {
                            if (task.errorCode == "12") {
                                val infoHash = task.infoHash
                                if (!infoHash.isNullOrBlank()) {
                                    val existingGid = findExistingTaskGidByInfoHash(token, infoHash)
                                    if (!existingGid.isNullOrBlank()) {
                                        gid = existingGid
                                        metadataDiscoveryInfoHash = infoHash
                                        metadataDiscoveryGid = existingGid
                                        DownloadRepository.markDiscoveryReserved(existingGid)
                                        continue
                                    }
                                }
                            }
                            lastError = task.errorMessage ?: "Metadata discovery failed"
                            break
                        }

                        if (task.status == "paused") {
                            try {
                                val unpauseReq = JsonRpcRequest(
                                    id = java.util.UUID.randomUUID().toString(),
                                    method = "aria2.unpause",
                                    params = JsonRpcParams.tokenGid(token, currentGid)
                                )
                                Aria2Client.service.executeStringResult(unpauseReq)
                            } catch (_: Exception) { }
                        }

                        // Magnet metadata -> real content task mapping is not always exposed via followedBy.
                        // Build candidate task list from followedBy + infoHash scan and use first with real files.
                        val byHashGid = task.infoHash?.takeIf { it.isNotBlank() }?.let { hash ->
                            findExistingTaskGidByInfoHash(token, hash)
                        }
                        val candidateGids = TorrentDiscoveryPolicy.buildCandidateGids(task, byHashGid)

                        val candidateTasks = mutableListOf<com.rabbit.downloader.network.model.Aria2Task>()
                        candidateTasks.add(task)
                        candidateGids.forEach { candidateGid ->
                            if (candidateGid == task.gid) return@forEach
                            val childStatusReq = JsonRpcRequest(
                                id = java.util.UUID.randomUUID().toString(),
                                method = "aria2.tellStatus",
                                params = JsonRpcParams.tokenGid(token, candidateGid)
                            )
                            val candidateTask = Aria2Client.service.tellStatus(childStatusReq).body()?.result
                            if (candidateTask != null) candidateTasks.add(candidateTask)
                        }

                        val resolvedTask = TorrentDiscoveryPolicy.resolveTaskWithRealFiles(candidateTasks)

                        if (resolvedTask != null) {
                            val realFiles = TorrentDiscoveryPolicy.filterRealFiles(resolvedTask)
                            if (realFiles.isNotEmpty()) {
                                val totalLength = resolvedTask.totalLength.toLongOrNull()
                                    ?.takeIf { it > 0L }
                                    ?: realFiles.sumOf { it.length.toLongOrNull() ?: 0L }
                                val infoName = resolvedTask.bittorrent?.info?.name ?: task.bittorrent?.info?.name
                                val taskName = infoName ?: _extractedName.value ?: "Torrent Download"

                                metadataDiscoveryInfoHash = resolvedTask.infoHash ?: task.infoHash
                                metadataDiscoveryGid = resolvedTask.gid
                                DownloadRepository.markDiscoveryReserved(resolvedTask.gid)
                                _torrentFiles.value = realFiles
                                _selectedTorrentFileIndices.value = realFiles.map { it.index }.toSet()
                                _torrentMetadata.value = TorrentMetadata(
                                    name = taskName,
                                    totalSize = totalLength,
                                    fileCount = realFiles.size
                                )
                                metadataFound = true
                                keepDiscoveryTask = TorrentDiscoveryPolicy.shouldKeepDiscoveryTask(url, metadataFound)
                                _torrentDiscoveryState.value = TorrentDiscoveryState.MetadataResolved(
                                    sessionId = sessionId,
                                    gid = resolvedTask.gid,
                                    infoHash = metadataDiscoveryInfoHash,
                                    fileCount = realFiles.size,
                                    totalSize = totalLength
                                )
                                logDiscovery(sessionId, "Metadata resolved: files=${realFiles.size}, gid=${resolvedTask.gid}")
                            }
                        }
                    }

                    if (!metadataFound) {
                        cleanupDiscoveryTask(token, gid)
                        DownloadRepository.clearDiscoveryReserved(metadataDiscoveryGid)
                        metadataDiscoveryGid = null
                        if (tempDir.exists()) tempDir.deleteRecursively()
                        metadataDiscoveryTempDir = null
                    }
                }

                if (!metadataFound) {
                    val message = if (usedFallback) {
                        "Metadata discovery failed after fallback retry. ${lastError ?: "Ensure peers/trackers are available."}"
                    } else {
                        "Metadata discovery timed out. Network may block torrent traffic (UDP/DHT/trackers)."
                    }
                    _error.value = message
                    _torrentDiscoveryState.value = TorrentDiscoveryState.Failed(sessionId, message)
                }

            } catch (e: Exception) {
                if (e is CancellationException) throw e
                val message = "Torrent error: ${e.message}"
                _error.value = message
                _torrentDiscoveryState.value = TorrentDiscoveryState.Failed(sessionId, message)
            } finally {
                val tokenForCleanup = cleanupToken
                val gidForCleanup = metadataDiscoveryGid
                if (!keepDiscoveryTask && !tokenForCleanup.isNullOrBlank() && !gidForCleanup.isNullOrBlank()) {
                    withContext(NonCancellable) {
                        cleanupDiscoveryTask(tokenForCleanup, gidForCleanup)
                    }
                    DownloadRepository.clearDiscoveryReserved(metadataDiscoveryGid)
                    metadataDiscoveryGid = null
                }
                val tempDir = metadataDiscoveryTempDir
                if (tempDir != null) {
                    withContext(NonCancellable) {
                        try {
                            if (tempDir.exists()) tempDir.deleteRecursively()
                            val parent = tempDir.parentFile
                            if (parent != null && parent.exists() && parent.listFiles().isNullOrEmpty()) {
                                parent.delete()
                            }
                        } catch (_: Exception) { }
                    }
                    metadataDiscoveryTempDir = null
                }
                _isFetching.value = false
                if (isDiscoverySessionActive(sessionId) && _torrentDiscoveryState.value !is TorrentDiscoveryState.MetadataResolved && _torrentDiscoveryState.value !is TorrentDiscoveryState.Failed) {
                    _torrentDiscoveryState.value = TorrentDiscoveryState.Idle
                }
            }
        }
    }

    private fun isCellularNetworkActive(): Boolean {
        return try {
            val cm = getApplication<Application>()
                .getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        } catch (_: Exception) {
            false
        }
    }

    private fun isPotentialPlaylist(url: String): Boolean {
        val computed = try {
            val uri = url.toUri()
            val host = (uri.host ?: "").lowercase()
            val path = (uri.path ?: "").lowercase()
            val listId = uri.getQueryParameter("list")
            val videoId = uri.getQueryParameter("v")

            val isYoutube = host.contains("youtube.com") || host.contains("youtu.be")
            if (!isYoutube) {
                path.contains("/playlist") || !listId.isNullOrBlank()
            } else if (path.contains("/playlist")) {
                // Treat explicit /playlist URLs as playlist.
                true
            } else if (!videoId.isNullOrBlank() && !listId.isNullOrBlank()) {
                // For regular watch links with both v= and list=, prefer single-video flow.
                false
            } else {
                !listId.isNullOrBlank()
            }
        } catch (_: Exception) {
            val lower = url.lowercase()
            lower.contains("/playlist") || lower.contains("list=")
        }
        return computed
    }

    private fun buildYoutubeMixFallbackEntry(url: String): PlaylistEntry? {
        val candidate = try {
            val uri = url.toUri()
            val host = (uri.host ?: "").lowercase()
            val isYoutube = host.contains("youtube.com") || host.contains("youtu.be")
            val listId = uri.getQueryParameter("list")
            val seedVideoId = listId
                // Only fallback for watch-style mixes where list id is exactly "RD" + 11-char video id.
                // Example: RD7aY6x-ztDSA -> seed video id 7aY6x-ztDSA
                ?.takeIf { it.matches(Regex("^RD[a-zA-Z0-9_-]{11}$")) }
                ?.removePrefix("RD")
                ?.takeIf { it.length >= MIN_YOUTUBE_VIDEO_ID_LENGTH }

            if (isYoutube && !seedVideoId.isNullOrBlank()) {
                PlaylistEntry(
                    id = seedVideoId,
                    title = "YouTube Mix Seed Video",
                    url = "https://www.youtube.com/watch?v=$seedVideoId"
                )
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
        return candidate
    }

    private fun buildPlaylistFetchError(url: String): String {
        return try {
            val listId = url.toUri().getQueryParameter("list").orEmpty()
            if (listId.startsWith("RDCLAK")) {
                "This is an auto-generated YouTube Music mix (RDCLAK). It is often unviewable to yt-dlp. " +
                    "Use a regular playlist URL (PL...) or save songs to your own playlist first."
            } else {
                "No playlist items found. Try a standard playlist URL or update yt-dlp engine."
            }
        } catch (_: Exception) {
            "No playlist items found. Try a standard playlist URL or update yt-dlp engine."
        }
    }

    fun addPlaylistDownloads(
        selectedFormat: String? = null,
        selectedFormatId: String? = null,
        selectedQuality: String? = null,
        isSequential: Boolean = false,
        startImmediately: Boolean = true
    ) {
        viewModelScope.launch {
            val entries = _playlistEntries.value
            val selectedIds = _selectedPlaylistEntryIds.value
            if (entries.isEmpty() || selectedIds.isEmpty()) return@launch

            val selectedEntries = entries.filter { it.id in selectedIds }
            withContext(NonCancellable) {
                var inserted = 0
                selectedEntries.forEachIndexed { index, entry ->
                    if (PolicyValidator.isRestricted(entry.url)) return@forEachIndexed
                    if (repository.findDuplicateDownload(url = entry.url, title = entry.title) != null) {
                        return@forEachIndexed
                    }
                    repository.insertDownload(
                        Download(
                            url = entry.url,
                            title = entry.title,
                            status = if (startImmediately) "Pending" else "Paused",
                            gid = "youtubedl_${System.currentTimeMillis()}_$index",
                            engine = "yt-dlp",
                            filePath = null,
                            format = selectedFormatId
                                ?: selectedFormat
                                ?: if (_selectedFormatType.value == "Audio") "bestaudio" else "best",
                            quality = selectedQuality ?: "best",
                            isSequential = isSequential,
                            source = "App"
                        )
                    )
                    inserted += 1
                }
                if (inserted > 0) {
                    repository.enqueueDownloadWork()
                    withContext(Dispatchers.Main) {
                        Toast.makeText(getApplication(), "Queued $inserted playlist items", Toast.LENGTH_SHORT).show()
                    }
                }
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
                    val isTorrentLike = url.startsWith("magnet:", ignoreCase = true) ||
                        url.contains(".torrent", ignoreCase = true) ||
                        url.startsWith("content://", ignoreCase = true) ||
                        url.startsWith("file://", ignoreCase = true)
                    val treatAsVideo = isVideo && !isTorrentLike

                    // Handle local torrent file URI
                    if (url.startsWith("content://") || url.startsWith("file://")) {
                        val uri = url.toUri()
                        val type = getApplication<android.app.Application>().contentResolver.getType(uri)
                        val displayName = resolveDisplayNameFromUri(url)
                        val isTorrentMime =
                            type == "application/x-bittorrent" ||
                                type == "application/x-torrent" ||
                                type == "application/torrent" ||
                                type == "application/octet-stream" ||
                                type == "application/x-download"
                        val isTorrentFile = isTorrentMime ||
                            uri.path?.endsWith(".torrent", ignoreCase = true) == true ||
                            displayName?.endsWith(".torrent", ignoreCase = true) == true
                        Log.d(
                            "TorrentImportTrace",
                            "AddDownload local uri classification isTorrent=$isTorrentFile mime=$type displayName=$displayName uri=$url"
                        )
                        
                        if (isTorrentFile) {
                            val content = withContext(Dispatchers.IO) {
                                try {
                                    getApplication<android.app.Application>().contentResolver.openInputStream(uri)?.use { it.readBytes() }
                                } catch (_: Exception) { null }
                            }
                            Log.d(
                                "TorrentImportTrace",
                                "AddDownload local uri read bytes=${content?.size ?: -1} uri=$url"
                            )
                            if (content != null) {
                                val base64 = android.util.Base64.encodeToString(content, android.util.Base64.NO_WRAP)
                                if (repository.findDuplicateDownload(url = url, title = "Torrent File", torrentData = base64) != null) {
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
                                Log.d("TorrentImportTrace", "AddDownload inserted local torrent and enqueued uri=$url")
                                return@withContext
                            } else {
                                Log.w("TorrentImportTrace", "AddDownload failed to read local torrent uri=$url")
                            }
                        }
                    }

                    if (repository.findDuplicateDownload(url = url) != null) {
                         Log.d("AddDownloadVM", "Duplicate URL ignored: $url")
                         withContext(Dispatchers.Main) {
                             android.widget.Toast.makeText(getApplication(), "Download already exists", android.widget.Toast.LENGTH_SHORT).show()
                         }
                         return@withContext
                    }

                    // Pre-check for existing files in the download directory
                    val baseDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                    val rabbitDir = java.io.File(baseDir, "Rabbit")
                    
                    if (treatAsVideo) {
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
                        if (repository.findDuplicateDownload(url = url, title = meta?.title ?: "Video Download") != null) {
                            withContext(Dispatchers.Main) {
                                android.widget.Toast.makeText(getApplication(), "Download already exists", android.widget.Toast.LENGTH_SHORT).show()
                            }
                            return@withContext
                        }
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
                                     val uri = url.toUri()
                                     extractedTitle = uri.lastPathSegment
                                     if (extractedTitle.isNullOrBlank()) {
                                         extractedTitle = android.webkit.URLUtil.guessFileName(url, null, null)
                                     }
                                 } catch (_: Exception) { /* Ignore parsing errors */ }
                            } else {
                                try {
                                    val uri = url.toUri()
                                    extractedTitle = uri.getQueryParameter("dn")
                                } catch (_: Exception) { /* Ignore parsing errors */ }
                            }
                        }

                        val finalTitle = if (!extractedTitle.isNullOrBlank()) {
                            extractedTitle
                        } else if (isTorrentLike || url.startsWith("magnet:")) {
                            "Magnet Download: Fetching Metadata..."
                        } else if (isLikelyVideo) {
                            "Video Download (Pending)"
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

                        val useYtDlp = !isTorrentLike && isLikelyVideo && !forceAria
                        Log.d("AddDownloadVM", "Inserting general download: $finalTitle (engine=${if (useYtDlp) "yt-dlp" else "aria2"})")
                        if (repository.findDuplicateDownload(url = url, title = finalTitle) != null) {
                            withContext(Dispatchers.Main) {
                                android.widget.Toast.makeText(getApplication(), "Download already exists", android.widget.Toast.LENGTH_SHORT).show()
                            }
                            return@withContext
                        }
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

    fun addTorrentDownload(
        url: String,
        isSequential: Boolean = false,
        startImmediately: Boolean = true,
        selectedFileIndices: Set<String> = _selectedTorrentFileIndices.value
    ) {
        Log.d("AddDownloadVM", "addTorrentDownload() called for $url with metadata already loaded")
        viewModelScope.launch {
            val sessionId = when (val s = _torrentDiscoveryState.value) {
                is TorrentDiscoveryState.MetadataResolved -> s.sessionId
                is TorrentDiscoveryState.Discovering -> s.sessionId
                is TorrentDiscoveryState.Failed -> s.sessionId
                else -> activeDiscoverySessionId
            }
            _torrentDiscoveryState.value = TorrentDiscoveryState.Adding(sessionId, url)
            try {
                withContext(NonCancellable) {
                    val metadata = _torrentMetadata.value
                    if (metadata == null) {
                        Log.e("AddDownloadVM", "addTorrentDownload called but metadata is null")
                        return@withContext
                    }

                    if (selectedFileIndices.isEmpty()) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(getApplication(), "Select at least one file", Toast.LENGTH_SHORT).show()
                        }
                        return@withContext
                    }

                    val selectionValue = buildTorrentSelectionValue(selectedFileIndices)
                    val persistedSelection = "torrent_select:$selectionValue"

                    val duplicate = repository.findDuplicateDownload(url = url, title = metadata.name)
                    if (duplicate != null) {
                        val canAdoptRemoteDuplicate =
                            duplicate.engine == "aria2" &&
                                duplicate.source == "Remote"
                        if (!canAdoptRemoteDuplicate) {
                            Log.d("AddDownloadVM", "Duplicate torrent URL ignored: $url")
                            withContext(Dispatchers.Main) {
                                Toast.makeText(getApplication(), "Download already exists", Toast.LENGTH_SHORT).show()
                            }
                            return@withContext
                        }
                        Log.i(
                            "AddDownloadVM",
                            "Duplicate matched a remote-imported row. Continuing add flow to adopt it as App."
                        )
                    }

                    if (!aria2Manager.isAria2Running()) {
                        aria2Manager.startAria2()
                        delay(300)
                    }

                    val token = "token:${repository.getRpcToken()}"
                    val forceCleanStart = repository.getSetting("force_clean_start", "false")?.toBoolean() ?: false

                    if (forceCleanStart) {
                        Log.i("AddDownloadVM", "Force clean start enabled. Cleaning matching torrent tasks/files before add.")
                        forceCleanStartForTorrent(token, metadata.name, metadataDiscoveryInfoHash)
                    }

                    val canReuseDiscoveryTaskEarly =
                        TorrentDiscoveryPolicy.shouldReuseDiscoveryTask(url, metadataDiscoveryGid)
                    if (!canReuseDiscoveryTaskEarly) {
                        cleanupStaleMetadataDiscoveryTasks(token)
                    }
                    val stub = Download(
                        url = url,
                        title = metadata.name,
                        status = if (startImmediately) "Pending" else "Paused",
                        engine = "aria2",
                        isSequential = isSequential,
                        quality = persistedSelection,
                        source = "App"
                    )
                    val options = repository.getAria2Options(stub)
                    options["select-file"] = selectionValue
                    if (!startImmediately) {
                        options["pause"] = "true"
                    }

                    var gid: String? = null
                    val canReuseDiscoveryTask =
                        TorrentDiscoveryPolicy.shouldReuseDiscoveryTask(url, metadataDiscoveryGid)
                    if (canReuseDiscoveryTask) {
                        val discoveryGid = checkNotNull(metadataDiscoveryGid)
                        try {
                            val statusReq = JsonRpcRequest(
                                id = java.util.UUID.randomUUID().toString(),
                                method = "aria2.tellStatus",
                                params = JsonRpcParams.tokenGid(token, discoveryGid)
                            )
                            val discoveredTask = Aria2Client.service.tellStatus(statusReq).body()?.result
                            val hasRealFiles = discoveredTask?.let { TorrentDiscoveryPolicy.hasRealFiles(it) } == true
                            val healthy = discoveredTask != null &&
                                discoveredTask.status != "error" &&
                                discoveredTask.status != "removed"
                            if (healthy && hasRealFiles) {
                                val changeOptionReq = JsonRpcRequest(
                                    id = java.util.UUID.randomUUID().toString(),
                                    method = "aria2.changeOption",
                                    params = JsonRpcParams.tokenWith(
                                        token,
                                        discoveryGid,
                                        mapOf("select-file" to selectionValue)
                                    )
                                )
                                Aria2Client.service.changeOption(changeOptionReq)

                                if (startImmediately) {
                                    try {
                                        val unpauseReq = JsonRpcRequest(
                                            id = java.util.UUID.randomUUID().toString(),
                                            method = "aria2.unpause",
                                            params = JsonRpcParams.tokenGid(token, discoveryGid)
                                        )
                                        Aria2Client.service.executeStringResult(unpauseReq)
                                    } catch (_: Exception) { }
                                } else {
                                    try {
                                        val pauseReq = JsonRpcRequest(
                                            id = java.util.UUID.randomUUID().toString(),
                                            method = "aria2.pause",
                                            params = JsonRpcParams.tokenGid(token, discoveryGid)
                                        )
                                        Aria2Client.service.executeStringResult(pauseReq)
                                    } catch (_: Exception) { }
                                }

                                gid = discoveryGid
                                metadataDiscoveryInfoHash = discoveredTask?.infoHash ?: metadataDiscoveryInfoHash
                            }
                        } catch (e: Exception) {
                            Log.w("AddDownloadVM", "Failed to reuse metadata discovery task. Falling back to add flow.", e)
                        }
                    }

                    var base64Data: String? = null
                    suspend fun makeAddRequest(): Response<com.rabbit.downloader.network.model.JsonRpcResponse<String>> {
                        return if (url.startsWith("content://") || url.startsWith("file://")) {
                            val uri = url.toUri()
                            val content = try {
                                getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            } catch (_: Exception) {
                                null
                            }
                            if (content == null) {
                                throw IllegalStateException("Cannot read torrent file")
                            }
                            base64Data = android.util.Base64.encodeToString(content, android.util.Base64.NO_WRAP)
                            val payload = base64Data ?: throw IllegalStateException("Cannot encode torrent file")
                            val req = JsonRpcRequest(
                                id = java.util.UUID.randomUUID().toString(),
                                method = "aria2.addTorrent",
                                params = JsonRpcParams.tokenWith(token, payload, emptyList<String>(), options)
                            )
                            Aria2Client.service.executeStringResult(req)
                        } else {
                            val req = JsonRpcRequest(
                                id = java.util.UUID.randomUUID().toString(),
                                method = "aria2.addUri",
                                params = JsonRpcParams.tokenWith(token, listOf(url), options)
                            )
                            Aria2Client.service.executeStringResult(req)
                        }
                    }

                    if (gid.isNullOrBlank()) {
                        val response = try {
                            makeAddRequest()
                        } catch (e: IllegalStateException) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(getApplication(), e.message ?: "Cannot read torrent file", Toast.LENGTH_SHORT).show()
                            }
                            return@withContext
                        }

                        if (!response.isSuccessful) {
                            val code = response.code()
                            val errorText = try { response.errorBody()?.string() } catch (_: Exception) { null }
                            Log.e("AddDownloadVM", "Failed to add torrent to engine: HTTP $code $errorText")
                            withContext(Dispatchers.Main) {
                                Toast.makeText(getApplication(), "Failed to add torrent (HTTP $code)", Toast.LENGTH_SHORT).show()
                            }
                            return@withContext
                        }

                        gid = response.body()?.result
                        if (gid.isNullOrBlank()) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(getApplication(), "Engine returned no task id", Toast.LENGTH_SHORT).show()
                            }
                            return@withContext
                        }
                    }

                    // If add() produced a duplicate infohash error task, clean stale/orphan task and retry once.
                    val initialTask = try {
                        if (gid.isNullOrBlank()) {
                            null
                        } else {
                            val requestGid = checkNotNull(gid)
                            val statusReq = JsonRpcRequest(
                                id = java.util.UUID.randomUUID().toString(),
                                method = "aria2.tellStatus",
                                params = JsonRpcParams.tokenGid(token, requestGid)
                            )
                            Aria2Client.service.tellStatus(statusReq).body()?.result
                        }
                    } catch (_: Exception) { null }
                    val duplicateInfoHash = initialTask?.infoHash
                    val duplicateDetected =
                        initialTask?.errorCode == "12" ||
                        (initialTask?.errorMessage?.contains("already registered", ignoreCase = true) == true)

                    if (duplicateDetected) {
                        Log.w("AddDownloadVM", "Duplicate infohash detected for $gid. Cleaning stale tasks and retrying add once.")
                        cleanupStaleMetadataDiscoveryTasks(token)
                        if (!duplicateInfoHash.isNullOrBlank()) {
                            cleanupOrphanTasksByInfoHash(token, duplicateInfoHash)
                        }
                        cleanupDiscoveryTask(token, gid)
                        delay(300)

                        val retry = try {
                            makeAddRequest()
                        } catch (e: IllegalStateException) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(getApplication(), e.message ?: "Cannot read torrent file", Toast.LENGTH_SHORT).show()
                            }
                            return@withContext
                        }

                        if (retry.isSuccessful) {
                            val retriedGid = retry.body()?.result
                            if (!retriedGid.isNullOrBlank()) {
                                gid = retriedGid
                            }
                        }

                        // Last fallback: if retry still collides, bind to the existing healthy task by infohash.
                        if (!duplicateInfoHash.isNullOrBlank()) {
                            val existingGid = findExistingTaskGidByInfoHash(token, duplicateInfoHash)
                            if (!existingGid.isNullOrBlank()) gid = existingGid
                        }
                    }

                    // Canonicalize to one healthy GID per infohash and clear siblings to avoid split-brain states.
                    val finalInfoHash = run {
                        val fromMetadataDiscovery = metadataDiscoveryInfoHash
                        if (!fromMetadataDiscovery.isNullOrBlank()) {
                            fromMetadataDiscovery
                        } else if (!duplicateInfoHash.isNullOrBlank()) {
                            duplicateInfoHash
                        } else {
                            gid?.let { gidValue ->
                                try {
                                    val statusReq = JsonRpcRequest(
                                        id = java.util.UUID.randomUUID().toString(),
                                        method = "aria2.tellStatus",
                                        params = JsonRpcParams.tokenWith(token, gidValue)
                                    )
                                    Aria2Client.service.tellStatus(statusReq).body()?.result?.infoHash
                                } catch (_: Exception) {
                                    null
                                }
                            }
                        }
                    }
                    if (!finalInfoHash.isNullOrBlank()) {
                        val healthyGid = findExistingTaskGidByInfoHash(token, finalInfoHash)
                        if (!healthyGid.isNullOrBlank()) gid = healthyGid
                        cleanupSiblingTasksByInfoHash(token, finalInfoHash, keepGid = gid)
                    }

                    if (gid.isNullOrBlank()) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(getApplication(), "Failed to resolve torrent task id", Toast.LENGTH_SHORT).show()
                        }
                        return@withContext
                    }

                    Log.d("AddDownloadVM", "Inserting torrent download with GID $gid and file selection: $selectionValue")
                    repository.insertDownload(
                        Download(
                            gid = gid,
                            url = url,
                            title = metadata.name,
                            status = if (startImmediately) "Waiting" else "Paused",
                            engine = "aria2",
                            torrentData = base64Data,
                            isSequential = isSequential,
                            quality = persistedSelection,
                            source = "App"
                        )
                    )
                    DownloadRepository.clearDiscoveryReserved(gid)
                    repository.enqueueDownloadWork()

                    // Final dedupe pass after DB insert: keep the chosen task and remove non-DB siblings.
                    if (!finalInfoHash.isNullOrBlank()) {
                        cleanupSiblingTasksByInfoHash(token, finalInfoHash, keepGid = gid)
                    }
                }
            } catch (e: Exception) {
                Log.e("AddDownloadVM", "FAILED to add torrent download", e)
                _torrentDiscoveryState.value = TorrentDiscoveryState.Failed(
                    sessionId = sessionId,
                    message = e.message ?: "Failed to add torrent"
                )
                return@launch
            }
            _torrentDiscoveryState.value = TorrentDiscoveryState.Idle
        }
    }

    private suspend fun cleanupDiscoveryTask(token: String, gid: String?) {
        if (gid.isNullOrBlank()) return
        DownloadRepository.clearDiscoveryReserved(gid)
        try {
            val removeReq = JsonRpcRequest(
                id = java.util.UUID.randomUUID().toString(),
                method = "aria2.remove",
                params = JsonRpcParams.tokenGid(token, gid)
            )
            Aria2Client.service.executeStringResult(removeReq)
        } catch (_: Exception) { }
        try {
            val removeResReq = JsonRpcRequest(
                id = java.util.UUID.randomUUID().toString(),
                method = "aria2.removeDownloadResult",
                params = JsonRpcParams.tokenGid(token, gid)
            )
            Aria2Client.service.executeStringResult(removeResReq)
        } catch (_: Exception) { }
    }

    private suspend fun listKnownAriaTasks(token: String): List<com.rabbit.downloader.network.model.Aria2Task> {
        val tasks = mutableListOf<com.rabbit.downloader.network.model.Aria2Task>()
        try {
            val activeReq = JsonRpcRequest(
                id = java.util.UUID.randomUUID().toString(),
                method = "aria2.tellActive",
                params = JsonRpcParams.token(token)
            )
            tasks += (Aria2Client.service.tellActive(activeReq).body()?.result ?: emptyList())
        } catch (_: Exception) { }
        try {
            val waitingReq = JsonRpcRequest(
                id = java.util.UUID.randomUUID().toString(),
                method = "aria2.tellWaiting",
                params = JsonRpcParams.tokenWith(token, 0, 1000)
            )
            tasks += (Aria2Client.service.tellWaiting(waitingReq).body()?.result ?: emptyList())
        } catch (_: Exception) { }
        try {
            val stoppedReq = JsonRpcRequest(
                id = java.util.UUID.randomUUID().toString(),
                method = "aria2.tellStopped",
                params = JsonRpcParams.tokenWith(token, 0, 1000)
            )
            tasks += (Aria2Client.service.tellStopped(stoppedReq).body()?.result ?: emptyList())
        } catch (_: Exception) { }
        return tasks
    }

    private suspend fun cleanupStaleMetadataDiscoveryTasks(token: String) {
        val tasks = listKnownAriaTasks(token)

        val gidsToRemove = linkedSetOf<String>()
        metadataDiscoveryGid?.let { gidsToRemove.add(it) }
        val trackedInfoHash = metadataDiscoveryInfoHash
        if (!trackedInfoHash.isNullOrBlank()) {
            tasks.filter { it.infoHash == trackedInfoHash }.forEach { task ->
                val inDb = repository.getDownloadByGid(task.gid) != null
                if (!inDb) gidsToRemove.add(task.gid)
            }
        }

        gidsToRemove.forEach { gid ->
            cleanupDiscoveryTask(token, gid)
        }
    }

    private suspend fun cleanupOrphanTasksByInfoHash(token: String, infoHash: String) {
        val tasks = listKnownAriaTasks(token)

        tasks.filter { it.infoHash.equals(infoHash, ignoreCase = true) }.forEach { task ->
            val inDb = repository.getDownloadByGid(task.gid) != null
            if (!inDb) cleanupDiscoveryTask(token, task.gid)
        }
    }

    private suspend fun forceCleanStartForTorrent(token: String, metadataName: String, infoHashHint: String?) {
        if (!infoHashHint.isNullOrBlank()) {
            forceRemoveTasksByInfoHash(token, infoHashHint)
        }

        val baseDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
        val rabbitDir = File(baseDir, "Rabbit")
        if (!rabbitDir.exists()) return

        val candidates = linkedSetOf<File>()
        val safeName = metadataName.trim()
        if (safeName.isNotBlank()) {
            candidates.add(File(rabbitDir, safeName))
            candidates.add(File(rabbitDir, "$safeName.aria2"))
            candidates.add(File(rabbitDir, "$safeName.torrent"))
        }
        if (!infoHashHint.isNullOrBlank()) {
            candidates.add(File(rabbitDir, "${infoHashHint.lowercase()}.torrent"))
            candidates.add(File(rabbitDir, "${infoHashHint.uppercase()}.torrent"))
        }
        _torrentFiles.value.forEach { f ->
            val path = f.path
            if (path.isNotBlank()) {
                candidates.add(File(path))
                candidates.add(File("$path.aria2"))
            }
        }

        candidates.forEach { file ->
            try {
                if (file.exists()) {
                    if (file.isDirectory) file.deleteRecursively() else file.delete()
                }
            } catch (_: Exception) { }
        }
    }

    private suspend fun forceRemoveTasksByInfoHash(token: String, infoHash: String) {
        val tasks = listKnownAriaTasks(token)

        tasks.filter { it.infoHash.equals(infoHash, ignoreCase = true) }.forEach { task ->
            cleanupDiscoveryTask(token, task.gid)
        }
    }

    private suspend fun cleanupSiblingTasksByInfoHash(token: String, infoHash: String, keepGid: String?) {
        if (keepGid.isNullOrBlank()) return
        val tasks = listKnownAriaTasks(token)

        tasks.filter {
            it.infoHash.equals(infoHash, ignoreCase = true) &&
                it.gid != keepGid
        }.forEach { sibling ->
            val inDb = repository.getDownloadByGid(sibling.gid) != null
            if (!inDb) {
                cleanupDiscoveryTask(token, sibling.gid)
            }
        }
    }

    private suspend fun findExistingTaskGidByInfoHash(token: String, infoHash: String): String? {
        val healthy = listKnownAriaTasks(token).firstOrNull {
            it.infoHash.equals(infoHash, ignoreCase = true) &&
                it.status != "error" &&
                it.status != "removed"
        }
        return healthy?.gid
    }

    private fun buildTorrentSelectionValue(selected: Set<String>): String {
        return selected.sortedWith(compareBy { it.toIntOrNull() ?: Int.MAX_VALUE }).joinToString(",")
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





