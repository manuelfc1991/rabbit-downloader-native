package com.rabbit.downloader.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.dialog
import com.rabbit.downloader.ui.screens.DashboardScreen
import com.rabbit.downloader.ui.screens.SettingsScreen
import com.rabbit.downloader.ui.screens.AddDownloadScreen
import com.rabbit.downloader.ui.screens.OnboardingScreen
import com.rabbit.downloader.ui.screens.DownloadDetailsScreen
import com.rabbit.downloader.ui.screens.DebugTasksScreen
import com.rabbit.downloader.ui.screens.TorrentDiagnosticsScreen
import com.rabbit.downloader.ui.screens.NetworkTransparencyScreen
import com.rabbit.downloader.ui.viewmodels.AppViewModel

@Composable
fun NavGraph(
    navController: NavHostController,
    startDestination: String,
    appViewModel: AppViewModel,
    seedingEnabled: Boolean
) {
    NavHost(
        navController = navController,
        startDestination = startDestination
    ) {
        composable(Screen.Onboarding.route) {
            OnboardingScreen(onFinished = {
                appViewModel.completeOnboarding()
                navController.navigate(Screen.Dashboard.route) {
                    popUpTo(Screen.Onboarding.route) { inclusive = true }
                }
            })
        }
        composable(Screen.Dashboard.route) {
            DashboardScreen(navController)
        }
        composable(Screen.Settings.route) {
            SettingsScreen(
                navController = navController,
                seedingEnabled = seedingEnabled
            )
        }
        composable(Screen.DebugTasks.route) {
            DebugTasksScreen(navController)
        }
        composable(Screen.TorrentDiagnostics.route) {
            TorrentDiagnosticsScreen(navController)
        }
        composable(Screen.NetworkTransparency.route) {
            NetworkTransparencyScreen(navController)
        }
        dialog(
            route = Screen.AddDownload.route,
            dialogProperties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) { backStackEntry ->
            val url = backStackEntry.arguments?.getString("url")
            AddDownloadScreen(navController, url)
        }
        composable(Screen.DownloadDetails.route) { backStackEntry ->
             val id = backStackEntry.arguments?.getString("id")?.toIntOrNull() ?: -1
             DownloadDetailsScreen(
                 navController = navController,
                 id = id,
                 seedingEnabled = seedingEnabled
             )
        }
        composable(Screen.AriaNg.route) {
            val context = androidx.compose.ui.platform.LocalContext.current
            val app = context.applicationContext as android.app.Application
            val repo = remember(context, app) {
                val db = com.rabbit.downloader.data.AppDatabase.getDatabase(context)
                com.rabbit.downloader.data.DownloadRepository(db.appDao(), app)
            }
            val token by produceState(initialValue = "") {
                value = repo.getRpcToken()
            }
            
            // Get Local IP
            val ip = "127.0.0.1" // Localhost is fine for internal WebView
            
            com.rabbit.downloader.ui.screens.AriaNgScreen(navController, token, ip)
        }
        composable(Screen.Player.route) { backStackEntry ->
            val url = backStackEntry.arguments?.getString("url") ?: ""
            val title = backStackEntry.arguments?.getString("title") ?: ""
            val headersJson = backStackEntry.arguments?.getString("headers")
            
            val headers = try {
                if (headersJson != null) {
                    if (headersJson.startsWith("__cache__:")) {
                        val key = headersJson.removePrefix("__cache__:")
                        PlayerHeaderCache.take(key)
                    } else {
                        val mapType = object : com.google.gson.reflect.TypeToken<Map<String, String>>() {}.type
                        com.google.gson.Gson().fromJson<Map<String, String>>(headersJson, mapType)
                    }
                } else null
            } catch(_: Exception) { null }

            com.rabbit.downloader.ui.screens.VideoPlayerScreen(navController, url, title, headers)
        }
    }
}
