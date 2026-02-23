package com.rabbit.downloader.ui.viewmodels.core

import com.rabbit.downloader.network.model.Aria2File
import com.rabbit.downloader.network.model.Aria2Task

object TorrentDiscoveryPolicy {

    fun isMetadataPlaceholder(file: Aria2File): Boolean {
        val path = file.path.lowercase()
        val length = file.length.toLongOrNull() ?: 0L
        val completed = file.completedLength.toLongOrNull() ?: 0L
        if (path.contains("[metadata]")) return true
        return length == 0L && completed == 0L &&
            (path.contains("metadata") || path.endsWith(".torrent"))
    }

    fun shouldReuseDiscoveryTask(url: String, discoveryGid: String?): Boolean {
        return url.startsWith("magnet:", ignoreCase = true) && !discoveryGid.isNullOrBlank()
    }

    fun shouldKeepDiscoveryTask(url: String, metadataFound: Boolean): Boolean {
        return metadataFound && url.startsWith("magnet:", ignoreCase = true)
    }

    fun buildCandidateGids(task: Aria2Task, byHashGid: String?): List<String> {
        val ids = linkedSetOf<String>()
        task.followedBy.orEmpty().forEach { ids += it }
        if (!byHashGid.isNullOrBlank()) ids += byHashGid
        ids.remove(task.gid)
        return ids.toList()
    }

    fun hasRealFiles(task: Aria2Task): Boolean {
        return task.files.orEmpty().any { !isMetadataPlaceholder(it) }
    }

    fun filterRealFiles(task: Aria2Task): List<Aria2File> {
        return task.files.orEmpty().filterNot { isMetadataPlaceholder(it) }
    }

    fun resolveTaskWithRealFiles(tasks: List<Aria2Task>): Aria2Task? {
        return tasks.firstOrNull { hasRealFiles(it) }
    }
}
