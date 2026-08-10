package com.rabbit.downloader

import android.content.Intent
import android.app.KeyguardManager
import android.net.Uri
import android.provider.OpenableColumns
import com.rabbit.downloader.R
import android.os.Bundle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.IntentCompat
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.navigation.compose.rememberNavController
import com.rabbit.downloader.ui.navigation.NavGraph
import com.rabbit.downloader.ui.theme.RabbitDownloaderTheme
import com.rabbit.downloader.ui.viewmodels.AppViewModel
import com.rabbit.downloader.ui.navigation.Screen
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    companion object {
        private const val DEFAULT_APP_LOCK_TIMEOUT_SECONDS = 60L
    }

    private var appUnlocked = false
    private var authInProgress = false
    private var lastBackgroundAtMs: Long = 0L
    private var skipLockPromptOnce = false
    private val _hideAppContentForLock = MutableStateFlow(false)
    private val hideAppContentForLock: StateFlow<Boolean> = _hideAppContentForLock.asStateFlow()

    fun suppressNextLockPromptOnce() {
        android.util.Log.d("TorrentImportTrace", "Suppress next app-lock prompt once")
        skipLockPromptOnce = true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        // Android 15+ (API 35) enforces edge-to-edge with no opt-out; opting in explicitly keeps
        // layout identical on older releases instead of only changing on new devices.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        
        val appViewModel: AppViewModel by lazy {
             ViewModelProvider(this, AppViewModel.Factory(application))[AppViewModel::class.java]
        }
        
        handleIntent(intent, appViewModel)
        
        checkNotificationPermission()

        lifecycleScope.launch {
            refreshAppLockState(promptIfNeeded = false)
        }
        
        // Initialize worker on startup if there's anything to do
        appViewModel.enqueueDownloadWork()

        setContent {
            val isDarkMode by appViewModel.isDarkMode.collectAsState()
            val useSystemTheme by appViewModel.useSystemTheme.collectAsState()
            
            RabbitDownloaderTheme(
                darkTheme = if (useSystemTheme) androidx.compose.foundation.isSystemInDarkTheme() else isDarkMode
            ) {
                val navController = rememberNavController()
                val pendingUrl by appViewModel.pendingUrl.collectAsState()
                val hideContent by hideAppContentForLock.collectAsState()
                
                LaunchedEffect(pendingUrl, hideContent) {
                    if (hideContent) return@LaunchedEffect
                    pendingUrl?.let { url ->
                        navController.navigate(Screen.AddDownload.createRoute(url))
                        appViewModel.clearPendingUrl()
                    }
                }

                val pendingDownloadId by appViewModel.pendingDownloadId.collectAsState()
                LaunchedEffect(pendingDownloadId, hideContent) {
                    if (hideContent) return@LaunchedEffect
                    pendingDownloadId?.let { id ->
                        navController.navigate(Screen.DownloadDetails.createRoute(id))
                        appViewModel.clearPendingDownloadId()
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    if (hideContent) {
                        LockedContentOverlay(onUnlockClicked = { maybeRequireAppLock(forcePrompt = true) })
                    } else {
                        val seedingEnabled = false
                        val onboardingCompleted by appViewModel.onboardingCompleted.collectAsState()
                        NavGraph(
                            navController = navController,
                            startDestination = if (onboardingCompleted) Screen.Dashboard.route else Screen.Onboarding.route,
                            appViewModel = appViewModel,
                            seedingEnabled = seedingEnabled
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        maybeRequireAppLock(forcePrompt = false)
    }

    override fun onStop() {
        super.onStop()
        // Track when app goes to background; re-locking is evaluated on resume based on timeout.
        // Keep content tree mounted so in-screen ActivityResult callbacks (torrent picker) survive.
        lastBackgroundAtMs = System.currentTimeMillis()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val appViewModel = ViewModelProvider(this, AppViewModel.Factory(application))[AppViewModel::class.java]
        handleIntent(intent, appViewModel)
    }

    private fun handleIntent(intent: Intent?, viewModel: AppViewModel) {
        if (intent == null) return
        android.util.Log.d("TorrentImportTrace", "handleIntent action=${intent.action} type=${intent.type} data=${intent.data}")
        
        when (intent.action) {
            Intent.ACTION_SEND -> {
                if ("text/plain" == intent.type) {
                    intent.getStringExtra(Intent.EXTRA_TEXT)?.let { text ->
                        if (text.startsWith("magnet:")) {
                             viewModel.setPendingUrl(text)
                        } else {
                             viewModel.setPendingUrl(text)
                        }
                    }
                } else {
                    IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, android.net.Uri::class.java)?.let { uri ->
                        if (isTorrentUri(intent, uri)) {
                            queueTorrentUriForAddDownload(uri, viewModel)
                        } else {
                            viewModel.setPendingUrl(uri.toString())
                        }
                    }
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = IntentCompat.getParcelableArrayListExtra(
                    intent,
                    Intent.EXTRA_STREAM,
                    android.net.Uri::class.java
                ).orEmpty()
                uris.forEach { uri ->
                    if (isTorrentUri(intent, uri)) {
                        queueTorrentUriForAddDownload(uri, viewModel)
                    }
                }
            }
            Intent.ACTION_VIEW -> {
                intent.data?.let { uri ->
                    if (isTorrentUri(intent, uri)) {
                        queueTorrentUriForAddDownload(uri, viewModel)
                    } else {
                        viewModel.setPendingUrl(uri.toString())
                    }
                }
            }
            "com.rabbit.downloader.ADD_DOWNLOAD" -> {
                intent.getStringExtra("url")?.let { url ->
                    viewModel.setPendingUrl(url)
                }
            }
            "com.rabbit.downloader.OPEN_ADD" -> {
                viewModel.setPendingUrl("")
            }
        }
        
        // Handle widget item clicks
        val widgetId = intent.getIntExtra("id", -1)
        if (widgetId != -1) {
            viewModel.setPendingDownloadId(widgetId)
        }
    }

    private fun queueTorrentUriForAddDownload(uri: android.net.Uri, viewModel: AppViewModel) {
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            android.util.Log.d("TorrentImportTrace", "queueTorrentUriForAddDownload: persistable grant ok uri=$uri")
        } catch (_: SecurityException) {
            // Some content providers do not support persistable grants.
            android.util.Log.w("TorrentImportTrace", "queueTorrentUriForAddDownload: persistable grant denied uri=$uri")
        } catch (_: Exception) {
            // Best effort only.
            android.util.Log.w("TorrentImportTrace", "queueTorrentUriForAddDownload: persistable grant failed uri=$uri")
        }
        android.util.Log.d("TorrentImportTrace", "queueTorrentUriForAddDownload: setPendingUrl uri=$uri")
        viewModel.setPendingUrl(uri.toString())
    }

    private fun isTorrentUri(intent: Intent, uri: Uri): Boolean {
        val type = intent.type ?: contentResolver.getType(uri)
        val uriText = uri.toString()
        val fromUri = uriText.endsWith(".torrent", ignoreCase = true) ||
            uri.lastPathSegment?.endsWith(".torrent", ignoreCase = true) == true
        if (fromUri) return true
        val fromDisplayName = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && cursor.moveToFirst()) {
                    cursor.getString(nameIndex)?.endsWith(".torrent", ignoreCase = true) == true
                } else {
                    false
                }
            } ?: false
        }.getOrDefault(false)
        val result = type == "application/x-bittorrent" ||
            type == "application/x-torrent" ||
            type == "application/torrent" ||
            type == "application/octet-stream" ||
            type == "application/x-download" ||
            fromDisplayName
        android.util.Log.d(
            "TorrentImportTrace",
            "isTorrentUri result=$result type=$type fromUri=$fromUri fromDisplayName=$fromDisplayName uri=$uriText"
        )
        return result
    }

    private fun checkNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissionsLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                requestPermissionsLauncher.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE))
            }
        }
    }

    private fun maybeRequireAppLock(forcePrompt: Boolean) {
        if (authInProgress) return
        if (skipLockPromptOnce && !forcePrompt) {
            skipLockPromptOnce = false
            _hideAppContentForLock.value = false
            android.util.Log.d("TorrentImportTrace", "maybeRequireAppLock: skipped once (picker return)")
            return
        }
        lifecycleScope.launch {
            val requiresLock = refreshAppLockState(promptIfNeeded = false)
            if (!requiresLock) return@launch
            val shouldPrompt = forcePrompt || shouldPromptForAppLock()
            android.util.Log.d("TorrentImportTrace", "maybeRequireAppLock requiresLock=$requiresLock shouldPrompt=$shouldPrompt appUnlocked=$appUnlocked")
            if (shouldPrompt) {
                appUnlocked = false
                _hideAppContentForLock.value = true
                promptForAppUnlock()
            } else {
                _hideAppContentForLock.value = false
            }
        }
    }

    private suspend fun shouldPromptForAppLock(): Boolean {
        if (!appUnlocked) return true
        if (lastBackgroundAtMs <= 0L) return false
        val timeoutMs = getAppLockTimeoutMs()
        val elapsedMs = System.currentTimeMillis() - lastBackgroundAtMs
        return elapsedMs >= timeoutMs
    }

    private suspend fun getAppLockTimeoutMs(): Long = withContext(Dispatchers.IO) {
        val dao = com.rabbit.downloader.data.AppDatabase.getDatabase(applicationContext).appDao()
        val timeoutSeconds = dao.getSetting("app_lock_timeout_seconds")
            ?.toLongOrNull()
            ?: DEFAULT_APP_LOCK_TIMEOUT_SECONDS
        timeoutSeconds.coerceAtLeast(0L) * 1000L
    }

    private suspend fun refreshAppLockState(promptIfNeeded: Boolean): Boolean {
        val (onboardingCompleted, appLockEnabled) = withContext(Dispatchers.IO) {
            val dao = com.rabbit.downloader.data.AppDatabase.getDatabase(applicationContext).appDao()
            val onboardingDone = (dao.getSetting("onboarding_completed") ?: "false").toBoolean()
            val lockEnabled = (dao.getSetting("app_lock_enabled") ?: "false").toBoolean()
            onboardingDone to lockEnabled
        }
        val requiresLock = onboardingCompleted && appLockEnabled
        _hideAppContentForLock.value = requiresLock && !appUnlocked
        if (promptIfNeeded && requiresLock && !appUnlocked) {
            promptForAppUnlock()
        }
        return requiresLock
    }

    @Suppress("DEPRECATION")
    private fun promptForAppUnlock() {
        if (authInProgress || appUnlocked) return
        val keyguardManager = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        val intent = keyguardManager.createConfirmDeviceCredentialIntent(
            "Unlock Rabbit",
            "Authenticate to continue"
        )
        if (intent == null) {
            appUnlocked = true
            return
        }
        authInProgress = true
        appLockLauncher.launch(intent)
    }

    private val appLockLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        authInProgress = false
        if (result.resultCode == RESULT_OK) {
            appUnlocked = true
            lastBackgroundAtMs = 0L
            _hideAppContentForLock.value = false
        } else {
            _hideAppContentForLock.value = true
            moveTaskToBack(true)
        }
    }

    private val requestPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        results.forEach { (permission, isGranted) ->
            if (isGranted) {
                android.util.Log.d("MainActivity", "Permission $permission granted")
            } else {
                android.util.Log.w("MainActivity", "Permission $permission denied")
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun LockedContentOverlay(onUnlockClicked: () -> Unit) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "App locked",
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = "Unlock your device to view Rabbit Downloader.",
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
                Button(onClick = onUnlockClicked) {
                    Text("Unlock")
                }
            }
        }
    }
}
