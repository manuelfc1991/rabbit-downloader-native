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

    private val manifestUrl = "https://raw.githubusercontent.com/manuelfc1991/rabbit-downloader-native/main/engines/manifest.json"

    /**
     * Checks if an update is available and downloads it if newer
     */
    suspend fun checkAndDownloadUpdate(onProgress: (Float) -> Unit): Boolean = withContext(Dispatchers.IO) {
        try {
            // 1. Fetch and parse manifest
            val manifest = fetchManifest()
            Log.i("EngineUpdate", "Remote version: ${manifest.version}, Current: ${getEngineVersion()}")
            
            // 2. Compare versions
            if (!isNewerVersion(manifest.version, getEngineVersion())) {
                Log.i("EngineUpdate", "Already on latest version")
                return@withContext false
            }
            
            // 3. Download and extract
            Log.i("EngineUpdate", "Downloading engine ${manifest.version} from ${manifest.download_url}")
            downloadAndExtractZip(manifest.download_url, onProgress)
            
            // 4. Save version info
            saveVersionInfo(manifest.version)
            
            return@withContext true
        } catch (e: Exception) {
            Log.e("EngineUpdate", "Update failed", e)
            false
        }
    }

    /**
     * Fetches the latest manifest from GitHub
     */
    private fun fetchManifest(): EngineManifest {
        val connection = URL(manifestUrl).openConnection()
        val json = connection.getInputStream().bufferedReader().use { it.readText() }
        return parseManifest(json)
    }

    /**
     * Simple JSON parser for manifest (avoids adding Kotlin Serialization dependency)
     */
    private fun parseManifest(json: String): EngineManifest {
        val jsonObj = org.json.JSONObject(json)
        val changelogArray = jsonObj.getJSONArray("changelog")
        val changelog = mutableListOf<String>()
        for (i in 0 until changelogArray.length()) {
            changelog.add(changelogArray.getString(i))
        }
        
        return EngineManifest(
            version = jsonObj.getString("version"),
            build = jsonObj.getString("build"),
            architecture = jsonObj.getString("architecture"),
            download_url = jsonObj.getString("download_url"),
            checksum = jsonObj.getString("checksum"),
            changelog = changelog,
            min_app_version = jsonObj.getString("min_app_version"),
            size_bytes = jsonObj.getLong("size_bytes")
        )
    }

    /**
     * Compares two version strings (e.g., "1.37.0" vs "1.36.0")
     */
    private fun isNewerVersion(remote: String, current: String): Boolean {
        if (current == "Bundled") return true // Always update from bundled
        
        val remoteParts = remote.split(".").map { it.toIntOrNull() ?: 0 }
        val currentParts = current.split(".").map { it.toIntOrNull() ?: 0 }
        
        for (i in 0 until maxOf(remoteParts.size, currentParts.size)) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    /**
     * Saves the version info after successful update
     */
    private fun saveVersionInfo(version: String) {
        val versionFile = File(enginesDir, "version.txt")
        versionFile.writeText(version)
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
