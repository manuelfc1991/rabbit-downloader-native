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
import com.rabbit.downloader.ui.screens.DownloadDetailsScreen

@Composable
fun NavGraph(navController: NavHostController) {
    NavHost(
        navController = navController,
        startDestination = Screen.Dashboard.route
    ) {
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
        composable(Screen.DownloadDetails.route) { backStackEntry: NavBackStackEntry ->
             val id = backStackEntry.arguments?.getString("id")?.toIntOrNull() ?: -1
             DownloadDetailsScreen(navController, id)
        }
    }
}
