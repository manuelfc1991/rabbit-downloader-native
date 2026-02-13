package com.rabbit.downloader.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.dialog
import androidx.navigation.NavBackStackEntry
import com.rabbit.downloader.ui.screens.DashboardScreen
import com.rabbit.downloader.ui.screens.SettingsScreen
import com.rabbit.downloader.ui.screens.AddDownloadScreen
import com.rabbit.downloader.ui.screens.OnboardingScreen
import com.rabbit.downloader.ui.screens.DownloadDetailsScreen
import com.rabbit.downloader.ui.viewmodels.AppViewModel

@Composable
fun NavGraph(
    navController: NavHostController,
    startDestination: String,
    appViewModel: AppViewModel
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
            SettingsScreen(navController)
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
             DownloadDetailsScreen(navController, id)
        }
        composable(Screen.AriaNg.route) {
            // Fetch token and IP from ViewModel or Prefs (NavGraph might not have direct VM, but we can pass arguments or initiate a VM here)
            // Ideally we need SettingsUiState or similar.
            // Simplified: The screen handles fetching or we pass it here. 
            // Better: Let the Screen fetch from its own VM or a shared one.
            // For now, let's create a temporary VM instance or pass empty and let the screen handle it?
            // Actually, best to fetch from AppViewModel or simple prefs.
            
            val context = androidx.compose.ui.platform.LocalContext.current
            val app = context.applicationContext as android.app.Application
            val db = com.rabbit.downloader.data.AppDatabase.getDatabase(context)
            val repo = com.rabbit.downloader.data.DownloadRepository(db.appDao(), app)
            
            // We need RPC token for auto-login.
            // This is a blocking call in composition, not ideal, but acceptable for this "Pro" screen setup.
            val token = kotlinx.coroutines.runBlocking { repo.getRpcToken() }
            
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
                    val mapType = object : com.google.gson.reflect.TypeToken<Map<String, String>>() {}.type
                    com.google.gson.Gson().fromJson<Map<String, String>>(headersJson, mapType)
                } else null
            } catch(_: Exception) { null }

            com.rabbit.downloader.ui.screens.VideoPlayerScreen(navController, url, title, headers)
        }
    }
}
