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

class AddDownloadViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: DownloadRepository
    private val youtubeDLManager: YoutubeDLManager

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

    init {
        val database = AppDatabase.getDatabase(application)
        repository = DownloadRepository(database.appDao(), application)
        youtubeDLManager = YoutubeDLManager(application)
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

    private val _extractedName = MutableStateFlow<String?>(null)
    val extractedName: StateFlow<String?> = _extractedName.asStateFlow()

    fun onUrlChanged(url: String) {
        // Clear any previous error/metadata state when user starts typing something new
        _error.value = null
        _metadata.value = null
        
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
                val uri = android.net.Uri.parse(url)
                name = uri.getQueryParameter("dn") ?: "Magnet Download"
            } catch (e: Exception) { }
        } else {
             try {
                 val uri = android.net.Uri.parse(url)
                 name = uri.lastPathSegment
                 if (name.isNullOrBlank()) {
                     name = android.webkit.URLUtil.guessFileName(url, null, null)
                 }
             } catch (e: Exception) { }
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
                // Small delay to debounce rapid typing
                kotlinx.coroutines.delay(300)

                if (PolicyValidator.isRestricted(url)) {
                    _error.value = PolicyValidator.getRestrictedMessage()
                    _isFetching.value = false
                    return@launch
                }
                
                val result = youtubeDLManager.getMetadata(url)
                if (result == null) {
                    // Don't show error for generic files, just rely on extracted name
                    // _error.value = "Failed to extract video info..." 
                }
                if (isActive) {
                    _metadata.value = result
                }
            } catch (e: Exception) {
                android.util.Log.e("AddDownloadVM", "Error fetching metadata for $url", e)
                _error.value = "Metadata fetch failed: ${e.message}"
            } finally {
                _isFetching.value = false
            }
        }
    }

    fun addDownload(url: String, isVideo: Boolean = false, selectedFormat: String? = null, selectedQuality: String? = null, isSequential: Boolean = false, startImmediately: Boolean = true) {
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
                        val uri = android.net.Uri.parse(url)
                        val type = getApplication<android.app.Application>().contentResolver.getType(uri)
                        val isTorrentFile = type == "application/x-bittorrent" || 
                                           uri.path?.endsWith(".torrent", ignoreCase = true) == true
                        
                        if (isTorrentFile) {
                            val content = withContext(Dispatchers.IO) {
                                try {
                                    getApplication<android.app.Application>().contentResolver.openInputStream(uri)?.use { it.readBytes() }
                                } catch (e: Exception) { null }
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
                                        isSequential = isSequential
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
                                format = selectedFormat ?: "best",
                                quality = selectedQuality ?: "best",
                                isSequential = isSequential
                            )
                        )
                        Log.d("AddDownloadVM", "Video inserted, triggering worker")
                        repository.enqueueDownloadWork()
                    } else {
                        // Check if it's a known video domain even if metadata failed
                        val isLikelyVideo = url.contains("xhamster") || url.contains("youtube") || url.contains("youtu.be") || 
                                           url.contains("vimeo") || url.contains("tiktok") || url.contains("x.com") || url.contains("twitter") ||
                                           url.contains("dailymotion") || url.contains("instagram") || url.contains("facebook") ||
                                           url.contains("video") || url.contains("movie") || url.contains(".m3u8")

                        // Use cached extracted name if available, otherwise try to parse
                        var extractedTitle = _extractedName.value
                        if (extractedTitle.isNullOrBlank()) {
                              if (!url.startsWith("magnet:")) {
                                 try {
                                     val uri = android.net.Uri.parse(url)
                                     extractedTitle = uri.lastPathSegment
                                     if (extractedTitle.isNullOrBlank()) {
                                         extractedTitle = android.webkit.URLUtil.guessFileName(url, null, null)
                                     }
                                 } catch (e: Exception) { }
                            } else {
                                try {
                                    val uri = android.net.Uri.parse(url)
                                    extractedTitle = uri.getQueryParameter("dn")
                                } catch (e: Exception) { }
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

                        Log.d("AddDownloadVM", "Inserting general download: $finalTitle (engine=${if (isLikelyVideo && !forceAria) "yt-dlp" else "aria2"})")
                        repository.insertDownload(
                            Download(
                                url = url,
                                title = finalTitle,
                                status = if (startImmediately) "Pending" else "Paused",
                                gid = if (isLikelyVideo && !forceAria) "youtubedl_${System.currentTimeMillis()}" else null,
                                engine = if (isLikelyVideo && !forceAria) "yt-dlp" else "aria2",
                                format = if (isLikelyVideo && !forceAria) (selectedFormat ?: if (_selectedFormatType.value == "Audio") "bestaudio" else "best") else "best",
                                quality = selectedQuality ?: "best",
                                filePath = null,
                                isSequential = isSequential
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
