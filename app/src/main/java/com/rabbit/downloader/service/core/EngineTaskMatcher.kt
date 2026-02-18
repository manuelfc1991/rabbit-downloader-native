package com.rabbit.downloader.service.core

import com.rabbit.downloader.data.Download
import com.rabbit.downloader.network.model.Aria2Task

object EngineTaskMatcher {
    fun isRepresentedInDb(
        task: Aria2Task,
        dbTasks: List<Download>,
        dbGids: Set<String>,
        dbInfoHashes: Set<String>,
        dbUrls: Set<String>
    ): Boolean {
        if (dbGids.contains(task.gid)) return true

        val infoHash = task.infoHash?.lowercase()
        if (!infoHash.isNullOrBlank() && dbInfoHashes.contains(infoHash)) return true

        val taskUris = task.files.orEmpty().flatMap { it.uris.map { uri -> uri.uri.trim() } }
        if (taskUris.any { dbUrls.contains(it) }) return true

        val engineName = task.bittorrent?.info?.name?.trim()
            ?: task.files?.firstOrNull()?.path?.substringAfterLast("\\")?.substringAfterLast("/")?.trim()
        if (!engineName.isNullOrBlank()) {
            if (dbTasks.any { (it.title ?: "").trim().equals(engineName, ignoreCase = true) }) return true
        }

        return false
    }
}

