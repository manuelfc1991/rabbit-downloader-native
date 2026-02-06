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
    val abr: Float? = null // Audio Bitrate (kbps)
)

class YoutubeDLManager(private val context: Context) {

    private val gson = Gson()

    suspend fun getMetadata(url: String): VideoMetadata? {
        return withContext(Dispatchers.IO) {
            try {
                android.util.Log.d("YoutubeDLManager", "Fetching metadata for: $url")
                val request = YoutubeDLRequest(url)
                request.addOption("--dump-json")
                request.addOption("--no-playlist")
                request.addOption("--no-check-certificate")
                
                // Advanced bypass headers - Using Chrome Mobile User Agent
                request.addOption("--user-agent", "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Mobile Safari/537.36")
                request.addOption("--add-header", "Accept:text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,*/*;q=0.8")
                request.addOption("--add-header", "Accept-Language:en-US,en;q=0.9")
                request.addOption("--add-header", "DNT:1")
                request.addOption("--add-header", "Connection:keep-alive")
                request.addOption("--add-header", "Upgrade-Insecure-Requests:1")
                request.addOption("--add-header", "Sec-Fetch-Dest:document")
                request.addOption("--add-header", "Sec-Fetch-Mode:navigate")
                request.addOption("--add-header", "Sec-Fetch-Site:none")
                request.addOption("--add-header", "Sec-Fetch-User:?1")
                request.addOption("--referer", url)

                request.addOption("--retries", 10)
                request.addOption("--geo-bypass")
                request.addOption("--geo-bypass-country", "US")
                request.addOption("--extractor-retries", 5)
                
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
                
                VideoFormat(
                    formatId = f["format_id"] as? String ?: "",
                    ext = f["ext"] as? String ?: "",
                    resolution = res,
                    filesize = (f["filesize"] as? Double)?.toLong() ?: (f["filesize_approx"] as? Double)?.toLong(),
                    note = f["format_note"] as? String ?: f["format"] as? String,
                    abr = (f["abr"] as? Double)?.toFloat() ?: (f["tbr"] as? Double)?.toFloat() // Use tbr as fallback for total bitrate
                )
            } ?: emptyList()
            
            android.util.Log.d("YoutubeDLManager", "Parsed ${formats.size} formats. First few resolutions: ${formats.take(3).map { it.resolution }}")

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
                request.addOption("-f", format)
                if (extractAudio) {
                    request.addOption("--extract-audio")
                    request.addOption("--audio-format", "mp3")
                    request.addOption("--audio-quality", audioQuality)
                }
                
                if (speedLimit != "0" && speedLimit.isNotBlank()) {
                    val limit = if (speedLimit.all { it.isDigit() } && speedLimit.toLong() < 100000) {
                        "${speedLimit}K"
                    } else {
                        speedLimit
                    }
                    request.addOption("-r", limit)
                }

                request.addOption("-o", File(dir, filename ?: "%(title).80s.%(ext)s").absolutePath)
                request.addOption("--no-mtime")
                request.addOption("--no-playlist")
                request.addOption("--no-check-certificate")
                
                // Advanced bypass options - Using Chrome Mobile User Agent
                request.addOption("--user-agent", "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Mobile Safari/537.36")
                request.addOption("--add-header", "Accept:text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,*/*;q=0.8")
                request.addOption("--add-header", "Accept-Language:en-US,en;q=0.9")
                request.addOption("--add-header", "DNT:1")
                request.addOption("--add-header", "Connection:keep-alive")
                request.addOption("--add-header", "Upgrade-Insecure-Requests:1")
                request.addOption("--add-header", "Sec-Fetch-Dest:document")
                request.addOption("--add-header", "Sec-Fetch-Mode:navigate")
                request.addOption("--add-header", "Sec-Fetch-Site:none")
                request.addOption("--add-header", "Sec-Fetch-User:?1")
                request.addOption("--referer", url)
                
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
