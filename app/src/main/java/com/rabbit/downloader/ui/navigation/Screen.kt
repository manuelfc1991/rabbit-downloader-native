package com.rabbit.downloader.ui.navigation

sealed class Screen(val route: String) {
    object Dashboard : Screen("dashboard")
    object Settings : Screen("settings")
    object AddDownload : Screen("add_download?url={url}") {
        fun createRoute(url: String? = null) = if (url != null) {
            "add_download?url=${java.net.URLEncoder.encode(url, "UTF-8")}"
        } else "add_download"
    }
    object DownloadDetails : Screen("download_details/{gid}") {
        fun createRoute(gid: String) = "download_details/$gid"
    }
}
