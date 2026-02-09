package com.rabbit.downloader

import android.content.Context
import com.google.gson.Gson
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.YoutubeDLResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class VideoMetadata(
    val title: String?,
    val thumbnail: String?,
    val duration: Int?,
    val formats: List<VideoFormat> = emptyList()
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
    val protocol: String? = null
)

class YoutubeDLManager(private val context: Context) {

    private val gson = Gson()

    suspend fun getMetadata(url: String, userAgent: String? = null): VideoMetadata? {
        return withContext(Dispatchers.IO) {
            try {
                android.util.Log.d("YoutubeDLManager", "Fetching metadata for: $url")
                val request = YoutubeDLRequest(url)
                request.addOption("--dump-json")
                request.addOption("--no-playlist")
                request.addOption("--no-check-certificate")
                request.addOption("--no-cache-dir")
                request.addOption("--force-ipv4")
                if (!userAgent.isNullOrBlank()) {
                    request.addOption("--user-agent", userAgent)
                }
                
                // Optimized clients for metadata extraction (iOS and Android are most stable)
                request.addOption("--extractor-args", "youtube:player-client=ios,android,web_safari")
                
                request.addOption("--retries", 10)
                request.addOption("--geo-bypass")
                
                val response = try {
                    YoutubeDL.getInstance().execute(request)
                } catch (e: Exception) {
                    if (e.message?.contains("ZipImportError", ignoreCase = true) == true || 
                        e.message?.contains("bad local file header", ignoreCase = true) == true) {
                        android.util.Log.e("YoutubeDLManager", "Detected YoutubeDL corruption, attempting emergency update...", e)
                        try {
                            YoutubeDL.getInstance().updateYoutubeDL(context)
                            // Retry once
                            YoutubeDL.getInstance().execute(request)
                        } catch (retryE: Exception) {
                            android.util.Log.e("YoutubeDLManager", "Emergency update or retry failed", retryE)
                            null
                        }
                    } else {
                        android.util.Log.e("YoutubeDLManager", "YoutubeDL execute failed", e)
                        null
                    }
                }

                android.util.Log.d("YoutubeDLManager", "Response code: ${response?.exitCode}")
                
                if (response != null && response.exitCode == 0 && response.out.isNotBlank()) {
                    parseMetadata(response.out)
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

    private fun parseMetadata(json: String): VideoMetadata? {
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

                VideoFormat(
                    formatId = f["format_id"] as? String ?: "",
                    ext = f["ext"] as? String ?: "",
                    resolution = res,
                    filesize = (f["filesize"] as? Double)?.toLong() ?: (f["filesize_approx"] as? Double)?.toLong(),
                    note = f["format_note"] as? String ?: f["format"] as? String,
                    abr = (f["abr"] as? Double)?.toFloat() ?: (f["tbr"] as? Double)?.toFloat(), // Use tbr as fallback for total bitrate
                    url = f["url"] as? String,
                    acodec = f["acodec"] as? String,
                    vcodec = f["vcodec"] as? String,
                    httpHeaders = headersMap,
                    protocol = f["protocol"] as? String
                )
            }?.filter { 
                it.ext != "mhtml" && 
                !(it.note?.contains("storyboard", ignoreCase = true) ?: false)
            } ?: emptyList()
            
            android.util.Log.d("YoutubeDLManager", "Parsed ${formats.size} formats. First few: ${formats.take(3).map { "${it.resolution} (${it.protocol})" }}")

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
        onProgress: (Float, Long, String?, String?, String?) -> Unit // progress, eta, speed, totalSize, downloadedSize
    ): YoutubeDLResponse? {
        return withContext(Dispatchers.IO) {
            try     {
                val request = YoutubeDLRequest(url)
                
                // If it's a specific format ID, we usually want to pair it with bestaudio so yt-dlp 
                // merges it using FFmpeg. Most YT resolutions are DASH (separate video/audio).
                val formatToUse = when {
                    format == "best" -> "b"
                    format == "bestaudio" -> "ba"
                    // If it's a numeric format ID or a specific resolution code, add bestaudio fallback
                    format.any { it.isDigit() } && !format.contains("+") -> "$format+ba/b"
                    else -> format
                }
                
                request.addOption("-f", formatToUse)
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
                request.addOption("--force-ipv4")
                
                // Optimized clients for downloading (iOS, Android and Safari spoofing)
                // We remove manual user-agent/referer to let yt-dlp use the correct ones for each client
                request.addOption("--extractor-args", "youtube:player-client=ios,android,web_safari")
                
                // Retry and bypass options
                request.addOption("--retries", 10)
                request.addOption("--fragment-retries", 10)
                request.addOption("--geo-bypass")
                request.addOption("--geo-bypass-country", "US")
                request.addOption("--extractor-retries", 5)
                
                // Prevent "File name too long" errors (Errno 36) - 80 chars is safer for 3-byte characters
                request.addOption("--trim-filenames", "80")
                
                YoutubeDL.getInstance().execute(request, processId) { progress, etaInSeconds, line -> 
                    if (line.contains("[download]")) {
                        val speed = parseSpeed(line)
                        val totalSize = parseSize(line)
                        val downloadedSize = parseDownloadedSize(line)
                        onProgress(progress, etaInSeconds, speed, totalSize, downloadedSize)
                    }
                }
            } catch (_: YoutubeDL.CanceledException) {
                // Expected when pause/stop is called
                null
            } catch (e: Exception) {
                if (e.message?.contains("ZipImportError", ignoreCase = true) == true || 
                    e.message?.contains("bad local file header", ignoreCase = true) == true) {
                    android.util.Log.e("YoutubeDLManager", "Detected corruption during download, attempting emergency update...", e)
                    try {
                        YoutubeDL.getInstance().updateYoutubeDL(context)
                    } catch (_: Exception) {}
                }
                throw e
            }
        }
    }

    fun stopDownload(processId: String): Boolean {
        return YoutubeDL.getInstance().destroyProcessById(processId)
    }

    private fun parseSpeed(line: String): String? {
        val regex = "at\\s+([\\d.]+[a-zA-Z/]+)".toRegex()
        return regex.find(line)?.groupValues?.get(1)?.trim()
    }

    private fun parseSize(line: String): String? {
        val regex = "of\\s+~?\\s*([\\d.]+[a-zA-Z]+)".toRegex()
        return regex.find(line)?.groupValues?.get(1)?.trim()
    }

    private fun parseDownloadedSize(line: String): String? {
        val ofRegex = "\\[download]\\s+([\\d.]+[a-zA-Z]+)\\s+of".toRegex()
        val ofMatch = ofRegex.find(line)
        if (ofMatch != null) {
            val value = ofMatch.groupValues[1]
            if (!value.contains("%")) return value
        }
        
        val atRegex = "\\[download]\\s+([\\d.]+[a-zA-Z]+)\\s+at".toRegex()
        val atMatch = atRegex.find(line)
        if (atMatch != null) {
            val value = atMatch.groupValues[1]
            if (!value.contains("%")) return value
        }

        return null
    }
}
