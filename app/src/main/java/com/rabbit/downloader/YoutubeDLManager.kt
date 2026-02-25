package com.rabbit.downloader

import android.content.Context
import com.google.gson.Gson
import com.rabbit.downloader.data.AppDatabase
import com.rabbit.downloader.util.YtdlpUpdatePolicy
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.YoutubeDLResponse
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class VideoMetadata(
    val title: String?,
    val thumbnail: String?,
    val duration: Int?,
    val formats: List<VideoFormat> = emptyList()
)

data class PlaylistEntry(
    val id: String,
    val title: String,
    val url: String
)

data class VideoFormat(
    val formatId: String,
    val ext: String,
    val resolution: String?,
    val filesize: Long?,
    val note: String?,
    val abr: Float? = null, // Audio Bitrate (kbps)
    val url: String? = null,
    val acodec: String? = null,
    val vcodec: String? = null,
    val httpHeaders: Map<String, String>? = null,
    val protocol: String? = null,
    val width: Int? = null,
    val height: Int? = null
)

class YoutubeDLManager(private val context: Context) {

    private val gson = Gson()

    companion object {
        const val DEFAULT_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36"
        private val YOUTUBE_VIDEO_ID_REGEX = Regex("[A-Za-z0-9_-]{11}")
    }

    private suspend fun isYtdlpAutoUpdateEnabled(): Boolean {
        return try {
            YtdlpUpdatePolicy.parseEnabledSetting(
                AppDatabase.getDatabase(context).appDao().getSetting("ytdlp_auto_update")
            )
        } catch (e: Exception) {
            android.util.Log.e("YoutubeDLManager", "Failed to read ytdlp_auto_update setting", e)
            false
        }
    }

    private suspend fun isDebugModeEnabled(): Boolean {
        return try {
            (AppDatabase.getDatabase(context).appDao().getSetting("debug_mode") ?: "false").toBoolean()
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun tryAutomaticEngineUpdate(reason: String): Boolean {
        if (!YtdlpUpdatePolicy.shouldRunAutomaticRecoveryUpdate(isYtdlpAutoUpdateEnabled())) {
            android.util.Log.i("YoutubeDLManager", "Skipping automatic yt-dlp update ($reason): disabled in settings")
            return false
        }

        return try {
            YoutubeDL.getInstance().updateYoutubeDL(context)
            android.util.Log.i("YoutubeDLManager", "Automatic yt-dlp update succeeded ($reason)")
            true
        } catch (e: Exception) {
            android.util.Log.e("YoutubeDLManager", "Automatic yt-dlp update failed ($reason)", e)
            false
        }
    }

    suspend fun getMetadata(url: String, userAgent: String? = null): VideoMetadata? {
        return withContext(Dispatchers.IO) {
            try {
                val debugMode = isDebugModeEnabled()
                if (debugMode) android.util.Log.d("YoutubeDLManager", "Fetching metadata for: $url")
                val request = YoutubeDLRequest(url)
                request.addOption("--dump-json")
                request.addOption("--no-playlist")
                request.addOption("--no-check-certificate")
                request.addOption("--no-cache-dir")
                request.addOption("--force-ipv4")
                request.addOption("--no-update")
                if (!userAgent.isNullOrBlank()) {
                    request.addOption("--user-agent", userAgent)
                } else {
                    request.addOption("--user-agent", DEFAULT_USER_AGENT)
                }
                
                // Removed explicit player-client to restore all resolutions.
                // yt-dlp's default multi-client extraction is more reliable for DASH formats.
                
                request.addOption("--retries", 10)
                request.addOption("--geo-bypass")
                
                val response = try {
                    YoutubeDL.getInstance().execute(request)
                } catch (e: Exception) {
                    if (e.message?.contains("ZipImportError", ignoreCase = true) == true || 
                        e.message?.contains("bad local file header", ignoreCase = true) == true) {
                        android.util.Log.e("YoutubeDLManager", "Detected YoutubeDL corruption, attempting emergency update...", e)
                        try {
                            if (tryAutomaticEngineUpdate("metadata-corruption")) {
                                // Retry once after update.
                                YoutubeDL.getInstance().execute(request)
                            } else {
                                null
                            }
                        } catch (retryE: Exception) {
                            android.util.Log.e("YoutubeDLManager", "Emergency update or retry failed", retryE)
                            null
                        }
                    } else {
                        android.util.Log.e("YoutubeDLManager", "YoutubeDL execute failed", e)
                        null
                    }
                }

                if (debugMode) android.util.Log.d("YoutubeDLManager", "Response code: ${response?.exitCode}")
                
                if (response != null && response.exitCode == 0 && response.out.isNotBlank()) {
                    parseMetadata(response.out, debugMode)
                } else {
                    if (response != null) {
                        android.util.Log.e("YoutubeDLManager", "yt-dlp failed with exit code ${response.exitCode}. Error: ${response.err}")
                    }
                    null
                }
            } catch (e: Exception) {
                android.util.Log.e("YoutubeDLManager", "Exception in getMetadata", e)
                null
            }
        }
    }

    private fun parseMetadata(json: String, debugMode: Boolean = false): VideoMetadata? {
        return try {
            @Suppress("UNCHECKED_CAST")
            val map = gson.fromJson(json, Map::class.java) as Map<String, Any>
            val title = map["title"] as? String
            val thumbnail = map["thumbnail"] as? String
            val duration = (map["duration"] as? Double)?.toInt()
            
            @Suppress("UNCHECKED_CAST")
            val formatsRaw = map["formats"] as? List<Map<String, Any>>
            val formats = formatsRaw?.map { f ->
                val width = (f["width"] as? Double)?.toInt()
                val height = (f["height"] as? Double)?.toInt()
                val res = f["resolution"] as? String 
                    ?: if (width != null && height != null) "${width}x${height}" 
                    else f["format_note"] as? String
                    ?: f["format"] as? String
                
                val rawHeaders = (f["http_headers"] ?: map["http_headers"]) as? Map<*, *>
                val headersMap = mutableMapOf<String, String>()
                rawHeaders?.forEach { (k, v) -> headersMap[k.toString()] = v.toString() }
                
                // YouTube often puts cookies in a root-level 'cookies' or 'cookie' field if not in http_headers
                if (!headersMap.containsKey("Cookie") && !headersMap.containsKey("cookie")) {
                    val rootCookies = (map["cookies"] ?: map["cookie"]) as? String
                    if (!rootCookies.isNullOrBlank()) {
                        headersMap["Cookie"] = rootCookies
                    }
                }

                val durationSec = duration?.toDouble()
                val tbr = (f["tbr"] as? Double) ?: (f["abr"] as? Double) ?: (f["vbr"] as? Double)
                
                var size = (f["filesize"] as? Double)?.toLong() ?: (f["filesize_approx"] as? Double)?.toLong()
                
                // Fallback: estimate size if missing but duration and bitrate (tbr) are present
                if (size == null && durationSec != null && tbr != null && tbr > 0) {
                    // tbr is in kbps, duration in seconds. Size = (tbr * 125) * duration
                    // We also cap the bitrate based on resolution to avoid common yt-dlp estimation 
                    // bugs where low-res streams have absurdly high 'tbr' inherited from root.
                    val h = height ?: res?.filter { it.isDigit() }?.toIntOrNull() ?: 720
                    val maxTbr = when {
                        h <= 144 -> 150.0  // 144p max 150kbps
                        h <= 360 -> 500.0  // 360p max 500kbps
                        h <= 480 -> 1000.0 // 480p max 1Mbps
                        h <= 720 -> 2500.0 // 720p max 2.5Mbps
                        h <= 1080 -> 6000.0 // 1080p max 6Mbps
                        else -> 20000.0     // 4K etc
                    }
                    val realisticTbr = tbr.coerceAtMost(maxTbr)
                    size = (realisticTbr * 125 * durationSec).toLong()
                }

                VideoFormat(
                    formatId = f["format_id"] as? String ?: "",
                    ext = f["ext"] as? String ?: "",
                    resolution = res,
                    filesize = size,
                    note = f["format_note"] as? String ?: f["format"] as? String,
                    abr = (f["abr"] as? Double)?.toFloat() ?: (f["tbr"] as? Double)?.toFloat(),
                    url = f["url"] as? String,
                    acodec = f["acodec"] as? String,
                    vcodec = f["vcodec"] as? String,
                    httpHeaders = headersMap,
                    protocol = f["protocol"] as? String,
                    width = width,
                    height = height
                )
            }?.filter { 
                it.ext != "mhtml" && 
                !(it.note?.contains("storyboard", ignoreCase = true) ?: false)
            } ?: emptyList()
            
            if (debugMode) {
                android.util.Log.d("YoutubeDLManager", "Parsed ${formats.size} formats. First few: ${formats.take(3).map { "${it.resolution} (${it.protocol})" }}")
            }

            VideoMetadata(title, thumbnail, duration, formats)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    suspend fun startDownload(
        url: String, 
        dir: File, 
        format: String = "best",
        extractAudio: Boolean = false,
        audioQuality: String = "192k",
        filename: String? = null,
        processId: String? = null,
        speedLimit: String = "0",
        isSequential: Boolean = false,
        onProgress: (Float, Long, String?, String?, String?, String?) -> Unit // progress, eta, speed, totalSize, downloadedSize, phase
    ): YoutubeDLResponse? {
        return withContext(Dispatchers.IO) {
            try     {
                val request = YoutubeDLRequest(url)
                var currentPhase = "video"
                
                // If it's a specific format ID, we usually want to pair it with bestaudio so yt-dlp 
                // merges it using FFmpeg. Most YT resolutions are DASH (separate video/audio).
                val formatToUse = when {
                    format == "best" -> "b"
                    format == "bestaudio" -> "ba"
                    // If it's a numeric format ID, we pair it with bestaudio but avoid the /b fallback 
                    // which often causes silent jumps to 720p. Instead we fallback to the format itself.
                    format.any { it.isDigit() } && !format.contains("+") -> "$format+ba/$format"
                    else -> format
                }
                
                request.addOption("-f", formatToUse)
                
                // Removed the problematic FFmpeg path detection block
                if (extractAudio) {
                    request.addOption("--extract-audio")
                    request.addOption("--audio-format", "mp3")
                    request.addOption("--audio-quality", audioQuality)
                }
                
                if (speedLimit != "0") {
                    request.addOption("-r", "${speedLimit}K")
                }

                request.addOption("-o", File(dir, filename ?: "%(title).80s.%(ext)s").absolutePath)
                request.addOption("--no-mtime")
                request.addOption("--no-playlist")
                request.addOption("--no-check-certificate")
                request.addOption("--no-cache-dir")
                request.addOption("--no-update")
                request.addOption("--force-ipv4")
                
                // Fetch User-Agent from settings or fallback to default
                val appDao = com.rabbit.downloader.data.AppDatabase.getDatabase(context).appDao()
                val ua = appDao.getSetting("user_agent") ?: DEFAULT_USER_AGENT
                val debugMode = (appDao.getSetting("debug_mode") ?: "false").toBoolean()
                request.addOption("--user-agent", ua)
                
                // Removed explicit player-client to ensure consistency with metadata fetching.
                
                // Turbo Mode: Use aria2c for maximum speed if enabled
                val useAria2 = appDao.getSetting("use_aria2_for_ytdlp")?.toBoolean() ?: true
                if (useAria2) {
                    val aria2Path = File(context.applicationInfo.nativeLibraryDir, "libaria2c.so").absolutePath
                    if (File(aria2Path).exists()) {
                        if (debugMode) android.util.Log.d("YoutubeDLManager", "Turbo Mode enabled: using aria2c at $aria2Path")
                        // Use both legacy and modern options to ensure aria2c is picked up for fragments
                        request.addOption("--external-downloader", aria2Path)
                        request.addOption("--downloader", "dash,m3u8,http,ftp,rtmp,http_dash_segments:$aria2Path")
                        
                        val ariaArgs = mutableListOf<String>()
                        
                        if (isSequential) {
                            // Sequential: Use 1 connection to avoid fragmentation and ensure order.
                            // Note: --is-sequential is NOT a valid aria2c flag.
                            ariaArgs.add("-x"); ariaArgs.add("1")
                            ariaArgs.add("-s"); ariaArgs.add("1")
                            ariaArgs.add("-k"); ariaArgs.add("1M")
                        } else {
                            // Standard Turbo: Max connections
                            ariaArgs.add("-x"); ariaArgs.add("16")
                            ariaArgs.add("-s"); ariaArgs.add("16")
                            ariaArgs.add("-k"); ariaArgs.add("1M")
                        }

                        if (speedLimit != "0") {
                            ariaArgs.add("--max-download-limit=${speedLimit}K")
                        }
                        
                        // Pass args for both standard and modern downloader options
                        val argsString = ariaArgs.joinToString(" ")
                        if (debugMode) android.util.Log.d("YoutubeDLManager", "Aria2 Arguments: $argsString")
                        request.addOption("--downloader-args", "aria2c:$argsString")
                        request.addOption("--external-downloader-args", "aria2c:$argsString")
                    }
                }
                
                // Retry and bypass options
                request.addOption("--retries", 10)
                request.addOption("--fragment-retries", 10)
                request.addOption("--geo-bypass")
                request.addOption("--geo-bypass-country", "US")
                request.addOption("--extractor-retries", 5)
                
                // Prevent "File name too long" errors (Errno 36) - 80 chars is safer for 3-byte characters
                request.addOption("--trim-filenames", "80")
                
                try {
                    YoutubeDL.getInstance().execute(request, processId) { progress, etaInSeconds, line -> 
                        currentPhase = detectPhase(line, currentPhase)
                        if (line.contains("[download]") || line.contains("[aria2c]") || line.contains("SIZE:") || line.contains("[Merger]")) {
                            var finalProgress = progress
                            if (finalProgress <= 0f) {
                                finalProgress = parsePercentage(line) ?: progress
                            }
                            
                            val speed = parseSpeed(line)
                            val totalSize = parseSize(line)
                            val downloadedSize = parseDownloadedSize(line)
                            onProgress(finalProgress, etaInSeconds, speed, totalSize, downloadedSize, currentPhase)
                        }
                    }
                } catch (e: Exception) {
                    val msg = e.message ?: ""
                    if (msg.contains("HTTP Error 403", ignoreCase = true) || 
                        msg.contains("Forbidden", ignoreCase = true) || 
                        msg.contains("Incomplete YouTube response", ignoreCase = true)) {
                        
                        android.util.Log.w("YoutubeDLManager", "Detected 403 or signature error, attempting emergency engine update...")
                        try {
                            if (tryAutomaticEngineUpdate("download-403-or-signature")) {
                                android.util.Log.i("YoutubeDLManager", "Engine updated successfully, retrying download...")
                                
                                // Retry execution once after update.
                                YoutubeDL.getInstance().execute(request, processId) { progress, etaInSeconds, line -> 
                                    currentPhase = detectPhase(line, currentPhase)
                                    if (line.contains("[download]") || line.contains("[aria2c]") || line.contains("SIZE:") || line.contains("[Merger]")) {
                                        var finalProgress = progress
                                        if (finalProgress <= 0f) {
                                            finalProgress = parsePercentage(line) ?: progress
                                        }
                                        
                                        val speed = parseSpeed(line)
                                        val totalSize = parseSize(line)
                                        val downloadedSize = parseDownloadedSize(line)
                                        onProgress(finalProgress, etaInSeconds, speed, totalSize, downloadedSize, currentPhase)
                                    }
                                }
                            } else {
                                throw e
                            }
                        } catch (retryE: Exception) {
                            android.util.Log.e("YoutubeDLManager", "Retry after engine update failed", retryE)
                            throw retryE
                        }
                    } else {
                        throw e
                    }
                }
            } catch (_: YoutubeDL.CanceledException) {
                // Expected when pause/stop is called
                null
            } catch (e: Exception) {
                if (e.message?.contains("ZipImportError", ignoreCase = true) == true || 
                    e.message?.contains("bad local file header", ignoreCase = true) == true) {
                    android.util.Log.e("YoutubeDLManager", "Detected corruption during download, attempting emergency update...", e)
                    tryAutomaticEngineUpdate("download-corruption")
                }
                throw e
            }
        }
    }

    fun stopDownload(processId: String): Boolean {
        return YoutubeDL.getInstance().destroyProcessById(processId)
    }

    private fun parsePercentage(line: String): Float? {
        // [download]  10.5% ... OR [aria2c] (10.5%)
        val regex = "([\\d.]+)%".toRegex()
        return regex.find(line)?.groupValues?.get(1)?.toFloatOrNull()
    }

    private fun parseSpeed(line: String): String? {
        // [download] ... at ~ 1.2 MB/s ... OR [aria2c] ... SPD:1.2MiB ...
        val regex = "(?:at|SPD:)\\s*~?\\s*([\\d.]+\\s*[a-zA-Z/]+)".toRegex(RegexOption.IGNORE_CASE)
        return regex.find(line)?.groupValues?.get(1)?.trim()
    }

    private fun parseSize(line: String): String? {
        // [download] ... of ~ 100 MB ... OR [aria2c] ... SIZE:1.1GiB/3.2GiB ...
        val dlRegex = "of\\s+~?\\s*([\\d.]+\\s*[a-zA-Z]+)".toRegex(RegexOption.IGNORE_CASE)
        val ariaRegex = "SIZE:[^/]+/([\\d.]+\\s*[a-zA-Z]+)".toRegex(RegexOption.IGNORE_CASE)
        
        return (dlRegex.find(line)?.groupValues?.get(1) 
            ?: ariaRegex.find(line)?.groupValues?.get(1))?.trim()
    }

    private fun parseDownloadedSize(line: String): String? {
        // [download] ~ 10 MB of ... OR [aria2c] SIZE:10MiB/ ...
        val dlRegex = "\\[download\\]\\s+~?\\s*([\\d.]+\\s*[a-zA-Z]+)(?!%)".toRegex(RegexOption.IGNORE_CASE)
        val ariaRegex = "SIZE:([\\d.]+\\s*[a-zA-Z]+)/".toRegex(RegexOption.IGNORE_CASE)
        
        return (dlRegex.find(line)?.groupValues?.get(1)
            ?: ariaRegex.find(line)?.groupValues?.get(1))?.trim()
    }

    suspend fun getPlaylistEntries(
        url: String,
        userAgent: String? = null,
        maxEntries: Int = 120
    ): List<PlaylistEntry> {
        return withContext(Dispatchers.IO) {
            try {
                val request = YoutubeDLRequest(normalizeYoutubePlaylistUrl(url))
                request.addOption("--flat-playlist")
                request.addOption("--yes-playlist")
                request.addOption("--ignore-errors")
                request.addOption("--extractor-retries", "3")
                if (maxEntries > 0) {
                    request.addOption("--playlist-end", maxEntries.toString())
                }
                request.addOption("--print", "%(id)s\t%(title)s\t%(webpage_url)s")
                request.addOption("--no-check-certificate")
                request.addOption("--no-cache-dir")
                request.addOption("--force-ipv4")
                request.addOption("--no-update")
                if (!userAgent.isNullOrBlank()) {
                    request.addOption("--user-agent", userAgent)
                } else {
                    request.addOption("--user-agent", DEFAULT_USER_AGENT)
                }

                val response = YoutubeDL.getInstance().execute(request)
                if (response.out.isBlank()) {
                    if (response.exitCode != 0) {
                        android.util.Log.e(
                            "YoutubeDLManager",
                            "Playlist fetch failed (exit ${response.exitCode}): ${response.err}"
                        )
                    }
                    return@withContext emptyList()
                }
                if (response.exitCode != 0) {
                    android.util.Log.w(
                        "YoutubeDLManager",
                        "Playlist fetch returned non-zero exit ${response.exitCode}, attempting partial parse"
                    )
                }

                val compact = parseCompactPlaylistLines(response.out)
                if (compact.isNotEmpty()) return@withContext compact

                // Fallback for extractors that ignore --print format.
                val map = parsePlaylistJsonObject(response.out) ?: return@withContext emptyList()
                mapPlaylistEntriesFromJson(map)
            } catch (e: Exception) {
                android.util.Log.e("YoutubeDLManager", "Failed to fetch playlist metadata", e)
                emptyList()
            }
        }
    }

    private fun mapPlaylistEntriesFromJson(map: Map<String, Any>): List<PlaylistEntry> {
        @Suppress("UNCHECKED_CAST")
        val rawEntries = map["entries"] as? List<Map<String, Any>> ?: emptyList()
        if (rawEntries.isEmpty()) return emptyList()

        return rawEntries.mapNotNull { entry ->
            val id = (entry["id"] as? String).orEmpty()
            val title = (entry["title"] as? String)?.takeIf { it.isNotBlank() } ?: "Playlist item"
            val webpageUrl = (entry["webpage_url"] as? String)
                ?: (entry["webpage_url_url"] as? String)
                ?: (entry["original_url"] as? String)
                ?: (entry["url"] as? String)?.let { raw ->
                    if (raw.startsWith("http")) {
                        raw
                    } else {
                        "https://www.youtube.com/watch?v=$raw"
                    }
                }
            if (webpageUrl.isNullOrBlank()) {
                null
            } else {
                PlaylistEntry(
                    id = id.ifBlank { webpageUrl },
                    title = title,
                    url = webpageUrl
                )
            }
        }
    }

    private fun parseCompactPlaylistLines(rawOut: String): List<PlaylistEntry> {
        return rawOut.lineSequence()
            .map { it.trim() }
            .filter {
                it.isNotBlank() &&
                    !it.startsWith("[") &&
                    !it.startsWith("WARNING", ignoreCase = true) &&
                    !it.startsWith("ERROR", ignoreCase = true)
            }
            .mapNotNull { line ->
                val parts = line.split('\t')
                if (parts.isEmpty()) return@mapNotNull null
                val id = parts.getOrNull(0)?.trim().orEmpty()
                val title = parts.getOrNull(1)?.trim().takeUnless { it.isNullOrBlank() } ?: "[Deleted video]"
                val rawUrl = parts.getOrNull(2)?.trim().orEmpty()
                val url = when {
                    rawUrl.startsWith("http") -> rawUrl
                    YOUTUBE_VIDEO_ID_REGEX.matches(id) -> "https://www.youtube.com/watch?v=$id"
                    id.startsWith("PL") || id.startsWith("RD") -> "https://www.youtube.com/playlist?list=$id"
                    else -> ""
                }
                if (url.isBlank()) {
                    null
                } else {
                    PlaylistEntry(
                        id = id.ifBlank { url },
                        title = title,
                        url = url
                    )
                }
            }
            .distinctBy { it.url }
            .toList()
    }

    private fun parsePlaylistJsonObject(rawOut: String): Map<String, Any>? {
        @Suppress("UNCHECKED_CAST")
        fun asMap(json: String): Map<String, Any>? = gson.fromJson(json, Map::class.java) as? Map<String, Any>

        val direct = try {
            asMap(rawOut)
        } catch (_: Exception) {
            null
        }
        if (direct?.containsKey("entries") == true) {
            return direct
        }

        // Some yt-dlp outputs can include non-JSON lines; pick the last valid JSON object with entries.
        val lines = rawOut.lineSequence().map { it.trim() }.filter { it.startsWith("{") && it.endsWith("}") }.toList()
        var resolved: Map<String, Any>? = null
        for (i in lines.indices.reversed()) {
            val candidate = try {
                asMap(lines[i])
            } catch (_: Exception) {
                null
            }
            if (candidate?.containsKey("entries") == true) {
                resolved = candidate
                break
            }
        }
        return resolved
    }

    private fun normalizeYoutubePlaylistUrl(url: String): String {
        return try {
            val uri = url.trim().toUri()
            val host = (uri.host ?: "").lowercase()
            val listId = uri.getQueryParameter("list")
            val isYoutube = host.contains("youtube.com") || host.contains("youtu.be")
            if (isYoutube && !listId.isNullOrBlank()) {
                "https://www.youtube.com/playlist?list=$listId"
            } else {
                url
            }
        } catch (_: Exception) {
            url
        }
    }

    private fun detectPhase(line: String, previous: String): String {
        val lower = line.lowercase()
        if (lower.contains("[merger]") || lower.contains("merging formats into")) return "merging"
        if (lower.contains("deleting original file")) return "merged"

        if (lower.contains("destination:") || lower.contains("[download]")) {
            // Only classify as audio on unambiguous audio extensions.
            // .webm can be either audio or video; treat it as video by default.
            val audioExtensions = listOf(".m4a", ".mp3", ".aac", ".opus", ".ogg", ".wav", ".flac")
            val videoExtensions = listOf(".mp4", ".mkv", ".mov", ".avi", ".webm")
            if (audioExtensions.any { lower.contains(it) }) {
                return "audio"
            }
            if (videoExtensions.any { lower.contains(it) }) {
                return "video"
            }
        }
        return previous
    }
}
