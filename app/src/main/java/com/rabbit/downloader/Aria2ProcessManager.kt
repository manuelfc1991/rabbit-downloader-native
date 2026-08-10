package com.rabbit.downloader

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import com.rabbit.downloader.util.AppLog
import com.rabbit.downloader.util.TorrentNetworkDefaults
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class Aria2ProcessManager(private val context: Context) {

    companion object {
        private var process: Process? = null
        private var lastStartedRemoteEnabled: Boolean? = null
    }

    private data class StartupSettings(
        val remoteEnabled: Boolean,
        val maxConcurrent: Int,
        val downloadLimit: Int,
        val uploadLimit: Int,
        val userAgent: String,
        val seedRatio: String,
        val seedingEnabled: Boolean,
        val rpcToken: String,
        val debugMode: Boolean
    )

    private val scope = CoroutineScope(Dispatchers.IO)
    
    private val bundledBinPath: String
        get() = File(context.applicationInfo.nativeLibraryDir, "libaria2c.so").absolutePath

    @Suppress("DEPRECATION")
    private val dataDir: File
        get() = File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "Rabbit").apply { mkdirs() }

    private fun getWorkingBinPath(): String {
        // Dynamic execution of downloaded binaries is blocked by W^X security on many Android 10+ devices.
        // To update the engine, the user should replace 'libaria2c.so' in the project's jniLibs folder.
        // This bundled binary is extracted by the system and guaranteed to have execution permissions.
        Log.i("Aria2", "Using system-verified bundled engine: $bundledBinPath")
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
        // Load performance settings from database early to check remote settings
        val db = com.rabbit.downloader.data.AppDatabase.getDatabase(context)
        val repository = com.rabbit.downloader.data.DownloadRepository(db.appDao(), context)

        val settings = kotlinx.coroutines.runBlocking {
            StartupSettings(
                remoteEnabled = repository.getSetting("remote_enabled", "false")?.toBoolean() ?: false,
                maxConcurrent = repository.getSetting("max_concurrent_downloads", "3")?.toIntOrNull() ?: 3,
                downloadLimit = repository.getSetting("download_limit", "0")?.toIntOrNull() ?: 0,
                uploadLimit = repository.getSetting("upload_limit", "0")?.toIntOrNull() ?: 0,
                userAgent = repository.getSetting("user_agent", "Rabbit/1.0") ?: "Rabbit/1.0",
                seedRatio = repository.getSetting("seed_ratio", "1.0") ?: "1.0",
                seedingEnabled = repository.getSetting("seeding_enabled", "false")?.toBoolean() ?: false,
                rpcToken = repository.getRpcToken(),
                debugMode = repository.getSetting("debug_mode", "false")?.toBoolean() ?: false
            )
        }
        val remoteEnabled = settings.remoteEnabled
        val debugMode = settings.debugMode
        val mobileCompatMode = kotlinx.coroutines.runBlocking {
            repository.getSetting("mobile_torrent_compat_mode", "false")?.toBoolean() ?: false
        }
        val cellularActive = isCellularNetworkActive()
        val useMobileCompat = mobileCompatMode && cellularActive

        if (process != null && isAria2Running()) {
            if (lastStartedRemoteEnabled == remoteEnabled) {
                AppLog.d("Aria2", "Process already running with correct settings", debugMode)
                return true
            } else {
                Log.i("Aria2", "Process running with WRONG remote settings. Restarting...")
                stopAria2()
            }
        }

        val binToUse = getWorkingBinPath()
        val binFile = File(binToUse)
        
        if (!binFile.exists()) {
            // Expected on non-arm64 ABIs (e.g. an x86_64 emulator built with -Prabbit.abis=x86_64):
            // the aria2 engine is only bundled for arm64-v8a. yt-dlp downloads still work.
            Log.e(
                "Aria2",
                "Binary NOT FOUND at $binToUse " +
                    "(abi=${android.os.Build.SUPPORTED_ABIS.firstOrNull()}). " +
                    "aria2/torrent downloads are unavailable on this ABI."
            )
            return false
        }

        if (!sessionFile.exists()) {
            sessionFile.createNewFile()
        }

        // Setup aria2.conf in app's files directory
        val configFile = File(context.filesDir, "aria2.conf")
        if (!configFile.exists()) {
            try {
                // Try to copy from assets if it exists
                context.assets.open("aria2.conf").use { input ->
                    configFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                Log.i("Aria2", "Copied aria2.conf from assets to ${configFile.absolutePath}")
            } catch (e: Exception) {
                // If no config in assets, create a minimal one
                AppLog.d("Aria2", "No aria2.conf in assets, will use command-line args only", debugMode)
            }
        }

        val maxConcurrent = settings.maxConcurrent
        val downloadLimit = settings.downloadLimit
        val uploadLimit = settings.uploadLimit
        val userAgent = settings.userAgent
        val seedRatio = settings.seedRatio
        val seedingEnabled = settings.seedingEnabled
        val rpcToken = settings.rpcToken
        
        lastStartedRemoteEnabled = remoteEnabled
        
        try {
            // Dynamic DNS Discovery (Official README recommendation)
            val dns1 = getSystemProp("net.dns1")
            val dns2 = getSystemProp("net.dns2")
            val dnsServers = listOfNotNull(dns1.takeIf { it.isNotEmpty() }, dns2.takeIf { it.isNotEmpty() }).joinToString(",")

            val cmd = mutableListOf(
                binToUse
            )
            
            // Add config file if it exists (command-line args will override config file settings)
            if (configFile.exists()) {
                cmd.add("--conf-path=${configFile.absolutePath}")
                AppLog.d("Aria2", "Using config file: ${configFile.absolutePath}", debugMode)
            }
            
            cmd.addAll(listOf(
                "--enable-rpc",
                "--rpc-listen-all=$remoteEnabled",
                "--rpc-allow-origin-all=true",
                "--rpc-secret=$rpcToken",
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
                "--timeout=20",
                "--connect-timeout=20",
                "--http-no-cache=true",
                "--enable-dht=true",
                "--enable-dht6=true",
                "--dht-file-path=${File(context.getExternalFilesDir(null), "dht.dat").absolutePath}",
                "--dht-file-path6=${File(context.getExternalFilesDir(null), "dht6.dat").absolutePath}",
                "--bt-enable-lpd=${if (useMobileCompat) "false" else "true"}",
                "--enable-peer-exchange=true",
                "--bt-save-metadata=true",
                "--bt-tracker=${if (useMobileCompat) TorrentNetworkDefaults.mobileCompatTrackerCsv() else TorrentNetworkDefaults.trackerCsv()}",
                "--bt-tracker-connect-timeout=${if (useMobileCompat) "90" else "60"}",
                "--bt-tracker-timeout=${if (useMobileCompat) "90" else "60"}",
                "--bt-max-peers=${if (useMobileCompat) "96" else "256"}",
                "--bt-require-crypto=false",
                "--bt-request-peer-speed-limit=256K",
                "--user-agent=$userAgent",
                "--peer-agent=Rabbit/1.0",
                "--peer-id-prefix=-RD1000-",
                "--seed-ratio=$seedRatio",
                "--seed-time=${if (seedingEnabled) "525600" else "0"}",
                "--rpc-listen-port=6800",
                "--max-concurrent-downloads=$maxConcurrent"
            ))

            // DNS strategy:
            // 1) Prefer system DNS from Android properties.
            // 2) If unavailable, avoid forcing public DNS; fall back to system resolver path.
            // This prevents hard failures on networks that block 8.8.8.8/1.1.1.1.
            val systemDns = dnsServers
            if (systemDns.isNotEmpty()) {
                cmd.add("--async-dns=true")
                cmd.add("--async-dns-server=$systemDns")
                AppLog.d("Aria2", "Using DNS Servers (system): $systemDns", debugMode)
            } else {
                cmd.add("--async-dns=false")
                Log.w("Aria2", "System DNS not found via getprop; falling back to system resolver (no forced public DNS).")
            }
            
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
            AppLog.d("Aria2", "Started with PID: $pid using LD_LIBRARY_PATH=${context.applicationInfo.nativeLibraryDir}", debugMode)

            scope.launch {
                try {
                    process?.inputStream?.bufferedReader()?.use { reader ->
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            AppLog.d("Aria2-Native", line ?: "", debugMode)
                        }
                    }
                } catch (_: java.io.IOException) {
                    // Stream closed or interrupted, ignore as it's expected on shutdown
                }
            }
            
            scope.launch {
                try {
                    process?.errorStream?.bufferedReader()?.use { reader ->
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            Log.e("Aria2-Native-Err", line ?: "")
                        }
                    }
                } catch (_: java.io.IOException) {
                    // Stream closed or interrupted, ignore
                }
            }
            
            return true

        } catch (e: Exception) {
            Log.e("Aria2", "Failed to start aria2", e)
            return false
        }
    }

    private fun isCellularNetworkActive(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        } catch (_: Exception) {
            false
        }
    }
    
    @Suppress("unused")
    fun stopAria2() {
        Log.d("Aria2", "Stopping Aria2 process...")
        val current = process ?: return
        current.destroy()
        val exitedGracefully = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                current.waitFor(1, TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                false
            }
        } else {
            // API < 26 has no timed waitFor; poll exit state for up to 1 second.
            var done = false
            repeat(10) {
                try {
                    current.exitValue()
                    done = true
                    return@repeat
                } catch (_: IllegalThreadStateException) {
                    try {
                        Thread.sleep(100)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return@repeat
                    }
                }
            }
            done
        }

        if (!exitedGracefully && isAria2Running()) {
            Log.w("Aria2", "Process didn't stop, forcing...")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                current.destroyForcibly()
            } else {
                current.destroy() // Fallback for older APIs
            }
        }
        process = null
        lastStartedRemoteEnabled = null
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
        } catch (_: Exception) {
            ""
        }
    }
}
