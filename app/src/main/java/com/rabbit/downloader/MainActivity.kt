package com.rabbit.downloader

import android.content.Intent
import android.app.KeyguardManager
import com.rabbit.downloader.R
import android.os.Bundle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.IntentCompat
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.compose.rememberNavController
import com.rabbit.downloader.ui.navigation.NavGraph
import com.rabbit.downloader.ui.theme.RabbitDownloaderTheme
import com.rabbit.downloader.ui.viewmodels.AppViewModel
import com.rabbit.downloader.ui.navigation.Screen

import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var appUnlocked = false
    private var authInProgress = false

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        
        val appViewModel: AppViewModel by lazy {
             ViewModelProvider(this, AppViewModel.Factory(application))[AppViewModel::class.java]
        }
        
        handleIntent(intent, appViewModel)
        
        checkNotificationPermission()
        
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
                
                LaunchedEffect(pendingUrl) {
                    pendingUrl?.let { url ->
                        navController.navigate(Screen.AddDownload.createRoute(url))
                        appViewModel.clearPendingUrl()
                    }
                }

                val pendingDownloadId by appViewModel.pendingDownloadId.collectAsState()
                LaunchedEffect(pendingDownloadId) {
                    pendingDownloadId?.let { id ->
                        navController.navigate(Screen.DownloadDetails.createRoute(id))
                        appViewModel.clearPendingDownloadId()
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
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

    override fun onResume() {
        super.onResume()
        maybeRequireAppLock()
    }

    override fun onStop() {
        super.onStop()
        // Require auth when app is reopened from background.
        appUnlocked = false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val appViewModel = ViewModelProvider(this, AppViewModel.Factory(application))[AppViewModel::class.java]
        handleIntent(intent, appViewModel)
    }

    private fun handleIntent(intent: Intent?, viewModel: AppViewModel) {
        if (intent == null) return
        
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
                } else if (intent.type == "application/x-bittorrent" || intent.type == "application/octet-stream") {
                    IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, android.net.Uri::class.java)?.let { uri ->
                        viewModel.addTorrentFile(uri)
                    }
                }
            }
            Intent.ACTION_VIEW -> {
                intent.data?.let { uri ->
                    val type = intent.type ?: contentResolver.getType(uri)
                    val isTorrent = type == "application/x-bittorrent" || 
                                   type == "application/x-torrent" ||
                                   type == "application/torrent" ||
                                   uri.toString().endsWith(".torrent", ignoreCase = true)
                    
                    if (isTorrent) {
                        viewModel.addTorrentFile(uri)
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

    private fun maybeRequireAppLock() {
        if (authInProgress || appUnlocked) return
        lifecycleScope.launch {
            val (onboardingCompleted, appLockEnabled) = withContext(Dispatchers.IO) {
                val dao = com.rabbit.downloader.data.AppDatabase.getDatabase(applicationContext).appDao()
                val onboardingDone = (dao.getSetting("onboarding_completed") ?: "false").toBoolean()
                val lockEnabled = (dao.getSetting("app_lock_enabled") ?: "false").toBoolean()
                onboardingDone to lockEnabled
            }
            if (!onboardingCompleted || !appLockEnabled) return@launch
            promptForAppUnlock()
        }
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
        } else {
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
}
