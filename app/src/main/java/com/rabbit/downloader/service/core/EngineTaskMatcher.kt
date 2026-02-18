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

        // Heuristic fallback: only match by name when we have no stronger identity signals.
        val canUseNameFallback = infoHash.isNullOrBlank() && taskUris.isEmpty()
        if (canUseNameFallback) {
            val engineName = task.bittorrent?.info?.name?.trim()
                ?: task.files?.firstOrNull()?.path?.substringAfterLast("\\")?.substringAfterLast("/")?.trim()
            val normalizedEngineName = normalizeName(engineName)
            if (!normalizedEngineName.isNullOrBlank()) {
                if (dbTasks.any {
                        normalizeName(it.title) == normalizedEngineName ||
                            normalizeName(it.filePath?.substringAfterLast("\\")?.substringAfterLast("/")) == normalizedEngineName
                    }
                ) return true
            }
        }

        return false
    }

    private fun normalizeName(value: String?): String? {
        if (value.isNullOrBlank()) return null
        return value.trim().lowercase().replace(Regex("\\s+"), " ")
    }
}
