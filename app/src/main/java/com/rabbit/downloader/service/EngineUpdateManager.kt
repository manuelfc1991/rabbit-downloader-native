package com.rabbit.downloader.service

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Manages the discovery and downloading of external binary engines (aria2c + patched libs).
 * This implements the logic of fetching pre-patched Termux binaries.
 */
class EngineUpdateManager(private val context: Context) {

    // Private app directory for engine storage (secure, no public access)
    private val enginesDir: File
        get() = File(context.filesDir, "engines").apply { mkdirs() }

    private val manifestUrl = "https://raw.githubusercontent.com/manuelfc1991/rabbit-downloader/main/engines/manifest.json"

    suspend fun checkAndDownloadUpdate(onProgress: (Float) -> Unit): Boolean = withContext(Dispatchers.IO) {
        try {
            // 1. Fetch manifest (Contains version and zip URL)
            // In a real scenario, compare versions here. For now, we assume we want to download.
            val zipUrl = "https://github.com/manuelfc1991/rabbit-downloader/releases/latest/download/rabbit-engine-aarch64.zip"
            
            Log.i("EngineUpdate", "Downloading engine from $zipUrl")
            downloadAndExtractZip(zipUrl, onProgress)
            return@withContext true
        } catch (e: Exception) {
            Log.e("EngineUpdate", "Update failed", e)
            false
        }
    }

    private fun downloadAndExtractZip(url: String, onProgress: (Float) -> Unit) {
        val connection = URL(url).openConnection()
        val totalSize = connection.contentLength.toLong()
        var downloadedSize = 0L

        connection.getInputStream().use { input ->
            ZipInputStream(input).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val outFile = File(enginesDir, entry.name)
                    
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos ->
                            val buffer = ByteArray(8192)
                            var bytesRead: Int
                            while (zis.read(buffer).also { bytesRead = it } != -1) {
                                fos.write(buffer, 0, bytesRead)
                                downloadedSize += bytesRead
                                if (totalSize > 0) {
                                    onProgress(downloadedSize.toFloat() / totalSize)
                                }
                            }
                        }
                        // If it's the main binary, ensure it's hidden from Android's "Lib" scanner but accessible
                        if (entry.name == "aria2c") {
                            outFile.setExecutable(true)
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
        Log.i("EngineUpdate", "Extraction complete to ${enginesDir.absolutePath}")
    }
    
    fun getEngineVersion(): String {
        val versionFile = File(enginesDir, "version.txt")
        return if (versionFile.exists()) versionFile.readText().trim() else "Bundled"
    }
}
