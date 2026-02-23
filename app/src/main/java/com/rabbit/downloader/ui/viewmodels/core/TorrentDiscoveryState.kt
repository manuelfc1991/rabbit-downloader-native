package com.rabbit.downloader.ui.viewmodels.core

sealed interface TorrentDiscoveryState {
    data object Idle : TorrentDiscoveryState
    data class Discovering(val sessionId: Long, val url: String) : TorrentDiscoveryState
    data class MetadataResolved(
        val sessionId: Long,
        val gid: String?,
        val infoHash: String?,
        val fileCount: Int,
        val totalSize: Long
    ) : TorrentDiscoveryState
    data class Adding(val sessionId: Long, val url: String) : TorrentDiscoveryState
    data class Failed(val sessionId: Long, val message: String) : TorrentDiscoveryState
}
