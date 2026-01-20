package com.rabbit.downloader

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class Aria2ProcessManager(private val context: Context) {

    companion object {
        private var process: Process? = null
        private const val RPC_SECRET = "rabbitD626835"
    }

    private val scope = CoroutineScope(Dispatchers.IO)
    
    // We expect the lib to be in the native lib path
    private val binPath: String
        get() = File(context.applicationInfo.nativeLibraryDir, "libaria2c.so").absolutePath

    private val dataDir: File
        get() = File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "Rabbit").apply { mkdirs() }
        
    private val sessionFile: File
        get() = File(context.getExternalFilesDir(null), "aria2.session")

    fun isAria2Running(): Boolean {
        return try {
            process?.exitValue()
            false
        } catch (_: IllegalThreadStateException) {
            true
        }
    }

    fun startAria2(): Boolean {
        if (process != null && isAria2Running()) {
            Log.d("Aria2", "Process already running")
            return true
        }

        val binFile = File(binPath)
        Log.d("Aria2", "Checking binary: $binPath (exists: ${binFile.exists()}, canExecute: ${binFile.canExecute()})")
        
        val libDir = File(context.applicationInfo.nativeLibraryDir)
        val libs = libDir.listFiles()?.joinToString { it.name } ?: "none"
        Log.d("Aria2", "Available native libs in ${libDir.absolutePath}: $libs")

        if (!binFile.exists()) {
            Log.e("Aria2", "Binary NOT FOUND at $binPath")
            return false
        }

        if (!sessionFile.exists()) {
            sessionFile.createNewFile()
        }

        val shimsMap = mapOf(
            "libz.so.1" to "libz.so",
            "libxml2.so.16" to "libxml2.so",
            "libssl.so.1.1" to "libssl.so",
            "libcrypto.so.1.1" to "libcrypto.so",
            "libexpat.so.1" to "libexpat.so",
            "libgnutls.so" to "libgnutls.so",
            "libgnutls.so.30" to "libgnutls.so"
        )
        val shimPath = ensureShims(shimsMap)
        
        // Load performance settings from database
        val db = com.rabbit.downloader.data.AppDatabase.getDatabase(context)
        val repository = com.rabbit.downloader.data.DownloadRepository(db.appDao(), context)
        
        val maxConcurrent = kotlinx.coroutines.runBlocking {
            repository.getSetting("max_concurrent_downloads", "3")?.toIntOrNull() ?: 3
        }
        val downloadLimit = kotlinx.coroutines.runBlocking {
            repository.getSetting("download_limit", "0")?.toIntOrNull() ?: 0
        }
        val uploadLimit = kotlinx.coroutines.runBlocking {
            repository.getSetting("upload_limit", "0")?.toIntOrNull() ?: 0
        }

        try {
            val cmd = mutableListOf(
                binPath,
                "--enable-rpc",
                "--rpc-listen-all=true",
                "--rpc-allow-origin-all=true",
                "--rpc-secret=$RPC_SECRET",
                "--dir=${dataDir.absolutePath}",
                "--input-file=${sessionFile.absolutePath}",
                "--save-session=${sessionFile.absolutePath}",
                "--save-session-interval=30",
                "--rpc-max-request-size=100M",
                "--console-log-level=warn",
                "--file-allocation=trunc",
                "--listen-port=6881",
                "--dht-listen-port=6881",
                "--allow-overwrite=true",
                "--auto-file-renaming=false",
                "--continue=true",
                "--check-certificate=false",
                "--max-connection-per-server=16",
                "--split=16",
                "--min-split-size=1M",
                "--retry-wait=5",
                "--max-tries=0",
                "--timeout=10",
                "--connect-timeout=10",
                "--http-no-cache=true",
                "--async-dns=false",
                "--enable-dht=true",
                "--dht-file-path=${File(context.getExternalFilesDir(null), "dht.dat").absolutePath}",
                "--dht-file-path6=${File(context.getExternalFilesDir(null), "dht6.dat").absolutePath}",
                "--bt-enable-lpd=true",
                "--enable-peer-exchange=true",
                "--bt-max-peers=50",
                "--bt-request-peer-speed-limit=100K",
                "--bt-tracker-connect-timeout=10",
                "--bt-tracker-timeout=10",
                "--user-agent=Rabbit/1.0",
                "--peer-agent=Rabbit/1.0",
                "--peer-id-prefix=-RD1000-",
                "--seed-time=0",
                "--rpc-listen-port=6800",
                "--max-concurrent-downloads=$maxConcurrent"
            )
            
            // Add download/upload limits if set
            if (downloadLimit > 0) {
                cmd.add("--max-overall-download-limit=${downloadLimit}K")
            }
            if (uploadLimit > 0) {
                cmd.add("--max-overall-upload-limit=${uploadLimit}K")
            }

            // Setup environment
            val isX86 = Build.SUPPORTED_ABIS.any { it.contains("x86") }
            val ldPath = if (shimPath != null) {
                if (isX86) shimPath else "$shimPath:${context.applicationInfo.nativeLibraryDir}"
            } else {
                context.applicationInfo.nativeLibraryDir
            }
            
            val env = mutableMapOf<String, String>(
                "LD_LIBRARY_PATH" to ldPath
            )

            val pb = ProcessBuilder(cmd)
            pb.environment().putAll(env)
            
            // Redirect output to logcat or file? For now just basic stream reading
            
            process = pb.start()
            val pid = getPid(process!!)
            Log.d("Aria2", "Started with PID: $pid using LD_LIBRARY_PATH=$ldPath")

            scope.launch {
                process?.inputStream?.bufferedReader()?.use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        Log.d("Aria2-Native", line ?: "")
                    }
                }
            }
            
            scope.launch {
                process?.errorStream?.bufferedReader()?.use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        Log.e("Aria2-Native-Err", line ?: "")
                    }
                }
            }
            
            return true

        } catch (e: Exception) {
            Log.e("Aria2", "Failed to start aria2", e)
            return false
        }
    }
    
    @Suppress("unused")
    fun stopAria2() {
        process?.destroy()
        process = null
    }

    private fun ensureShims(shims: Map<String, String>): String? {
        val shimDir = File(context.filesDir, "shims").apply { mkdirs() }
        val nativeLibDir = context.applicationInfo.nativeLibraryDir
        val isX86 = Build.SUPPORTED_ABIS.any { it.contains("x86") }
        
        var atLeastOneCreated = false
        
        for ((targetName, sourceName) in shims) {
            val shimFile = File(shimDir, targetName)
            // If it exists, we still want to make sure it's the right one for the current architecture
            // but for performance, we only re-create if missing or if we suspect architecture change.
            // For simplicity, let's keep the exists check.
            if (shimFile.exists()) {
                atLeastOneCreated = true
                continue
            }
            
            // Priority 1: Search in our own native library directory (bundled ARM64 libs)
            val appLib = File(nativeLibDir, sourceName)
            if (appLib.exists()) {
                try {
                    appLib.inputStream().use { input ->
                        shimFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                    Log.d("Aria2", "Created shim $targetName from app lib ${appLib.name}")
                    atLeastOneCreated = true
                    continue
                } catch (e: Exception) {
                    Log.e("Aria2", "Failed to copy app lib to shim", e)
                }
            }
            
            // Priority 2: Try to find system library (ONLY IF NOT X86, to avoid architecture mismatch)
            if (!isX86) {
                val systemLibs = listOf(
                    "/system/lib64/$sourceName", "/system/lib/$sourceName",
                    "/apex/com.android.runtime/lib64/bionic/$sourceName", 
                    "/apex/com.android.runtime/lib/bionic/$sourceName"
                )
                
                for (libPath in systemLibs) {
                    val src = File(libPath)
                    if (src.exists()) {
                        try {
                            src.inputStream().use { input ->
                                shimFile.outputStream().use { output ->
                                    input.copyTo(output)
                                }
                            }
                            Log.d("Aria2", "Created shim $targetName from system $libPath")
                            atLeastOneCreated = true
                            break
                        } catch (e: Exception) {
                            Log.e("Aria2", "Failed to copy system lib to shim", e)
                        }
                    }
                }
            }
            if (!shimFile.exists()) {
                Log.w("Aria2", "Could not find source for shim $targetName (searched for $sourceName)")
            }
        }
        
        return if (atLeastOneCreated) shimDir.absolutePath else null
    }

    private fun getPid(p: Process): Long {
        return try {
            // Use reflection for all versions to avoid 'unresolved reference' at compile time
            val f = p.javaClass.getDeclaredField("pid")
            f.isAccessible = true
            f.getLong(p)
        } catch (_: Exception) {
            try {
                // Alternative for some implementations
                val f = p.javaClass.getDeclaredField("id")
                f.isAccessible = true
                f.getInt(p).toLong()
            } catch (_: Exception) {
                -1L
            }
        }
    }
}
