package com.rabbit.downloader.ui.navigation

sealed class Screen(val route: String) {
    object Onboarding : Screen("onboarding")
    object Dashboard : Screen("dashboard")
    object Settings : Screen("settings")
    object AddDownload : Screen("add_download?url={url}") {
        fun createRoute(url: String? = null) = if (url != null) {
            "add_download?url=${java.net.URLEncoder.encode(url, "UTF-8")}"
        } else "add_download"
    }
    object DownloadDetails : Screen("download_details/{id}") {
        fun createRoute(id: Int) = "download_details/$id"
    }
    object AriaNg : Screen("ariang")
}
