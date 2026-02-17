package com.rabbit.downloader.ui.navigation

import java.util.concurrent.ConcurrentHashMap

object PlayerHeaderCache {
    private val cache = ConcurrentHashMap<String, Map<String, String>>()

    fun put(key: String, headers: Map<String, String>) {
        cache[key] = headers
    }

    fun take(key: String): Map<String, String>? {
        return cache.remove(key)
    }
}
