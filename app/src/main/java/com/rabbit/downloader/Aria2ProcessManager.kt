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
    
    private val bundledBinPath: String
        get() = File(context.applicationInfo.nativeLibraryDir, "libaria2c.so").absolutePath

    // Private app directory for external engine updates (matches EngineUpdateManager)
    private val externalEngineBin: File
        get() = File(context.filesDir, "engines/aria2c")

    private val dataDir: File
        get() = File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "Rabbit").apply { mkdirs() }

    private fun getWorkingBinPath(): String {
        // 1. Check for updated engine in private app storage
        if (externalEngineBin.exists() && externalEngineBin.isFile) {
            try {
                externalEngineBin.setExecutable(true)
                Log.i("Aria2", "Using EXTERNAL engine: ${externalEngineBin.absolutePath}")
                return externalEngineBin.absolutePath
            } catch (e: Exception) {
                Log.e("Aria2", "Failed to prepare external engine, falling back...", e)
            }
        }

        // 2. Fallback to the binary bundled in the APK
        Log.d("Aria2", "Using bundled engine: $bundledBinPath")
        return bundledBinPath
    }
        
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

        val binToUse = getWorkingBinPath()
        val binFile = File(binToUse)
        
        if (!binFile.exists()) {
            Log.e("Aria2", "Binary NOT FOUND at $binToUse")
            return false
        }

        if (!sessionFile.exists()) {
            sessionFile.createNewFile()
        }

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
            // Dynamic DNS Discovery (Official README recommendation)
            val dns1 = getSystemProp("net.dns1")
            val dns2 = getSystemProp("net.dns2")
            val dnsServers = listOfNotNull(dns1.takeIf { it.isNotEmpty() }, dns2.takeIf { it.isNotEmpty() }).joinToString(",")

            val cmd = mutableListOf(
                binToUse,
                "--enable-rpc",
                "--rpc-listen-all=true",
                "--rpc-allow-origin-all=true",
                "--rpc-secret=$RPC_SECRET",
                "--dir=${dataDir.absolutePath}",
                "--input-file=${sessionFile.absolutePath}",
                "--save-session=${sessionFile.absolutePath}",
                "--save-session-interval=1",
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
                "--async-dns=true",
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

            // Add DNS servers if found, with fallbacks
            val systemDns = dnsServers
            val fallbackDns = "8.8.8.8,1.1.1.1" // Google & Cloudflare as backup
            val finalDns = if (systemDns.isNotEmpty()) "$systemDns,$fallbackDns" else fallbackDns
            
            cmd.add("--async-dns-server=$finalDns")
            Log.d("Aria2", "Using DNS Servers: $finalDns")
            
            // Note: This Termux build uses GnuTLS (not OpenSSL)
            // --capath is not supported in GnuTLS builds
            // We use --check-certificate=false for maximum compatibility
            
            // Add download/upload limits if set
            if (downloadLimit > 0) {
                cmd.add("--max-overall-download-limit=${downloadLimit}K")
            }
            if (uploadLimit > 0) {
                cmd.add("--max-overall-upload-limit=${uploadLimit}K")
            }

            // Setup environment - NO SHIMS NEEDED for static binaries
            val env = mutableMapOf<String, String>(
                "LD_LIBRARY_PATH" to context.applicationInfo.nativeLibraryDir
            )

            val pb = ProcessBuilder(cmd)
            pb.environment().putAll(env)
            
            // Redirect output to logcat or file? For now just basic stream reading
            
            process = pb.start()
            val pid = getPid(process!!)
            Log.d("Aria2", "Started with PID: $pid using LD_LIBRARY_PATH=${context.applicationInfo.nativeLibraryDir}")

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

    private fun getSystemProp(propName: String): String {
        return try {
            val process = Runtime.getRuntime().exec("getprop $propName")
            process.inputStream.bufferedReader().use { it.readLine() ?: "" }
        } catch (e: Exception) {
            ""
        }
    }
}
