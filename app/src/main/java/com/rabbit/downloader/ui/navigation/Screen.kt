package com.rabbit.downloader.ui.navigation

sealed class Screen(val route: String) {
    object Onboarding : Screen("onboarding")
    object Dashboard : Screen("dashboard")
    object Settings : Screen("settings")
    object NetworkTransparency : Screen("network_transparency")
    object TorrentDiagnostics : Screen("torrent_diagnostics")
    object DebugTasks : Screen("debug_tasks")
    object AddDownload : Screen("add_download?url={url}") {
        fun createRoute(url: String? = null) = if (url != null) {
            "add_download?url=${java.net.URLEncoder.encode(url, "UTF-8")}"
        } else "add_download"
    }
    object DownloadDetails : Screen("download_details/{id}") {
        fun createRoute(id: Int) = "download_details/$id"
    }
    object AriaNg : Screen("ariang")
    object Player : Screen("player?url={url}&title={title}&headers={headers}") {
        fun createRoute(url: String, title: String, headersJson: String? = null) = 
            "player?url=${java.net.URLEncoder.encode(url, "UTF-8").replace("+", "%20")}&title=${java.net.URLEncoder.encode(title, "UTF-8").replace("+", "%20")}${if (headersJson != null) "&headers=${java.net.URLEncoder.encode(headersJson, "UTF-8").replace("+", "%20")}" else ""}"
    }
}
