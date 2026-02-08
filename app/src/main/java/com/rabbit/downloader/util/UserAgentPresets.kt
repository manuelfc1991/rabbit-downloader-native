package com.rabbit.downloader.util

object UserAgentPresets {
    const val RABBIT_DEFAULT = "Rabbit/1.0"
    
    val PRESETS = mapOf(
        "Rabbit Default" to RABBIT_DEFAULT,
        "Chrome (Windows)" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
        "Chrome (Android)" to "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36",
        "Firefox (Windows)" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:121.0) Gecko/20100101 Firefox/121.0",
        "Safari (macOS)" to "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.2 Safari/605.1.15",
        "Edge (Windows)" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36 Edg/120.0.0.0"
    )
    
    val ORDERED_KEYS = listOf(
        "Rabbit Default",
        "Chrome (Windows)",
        "Chrome (Android)",
        "Firefox (Windows)",
        "Edge (Windows)",
        "Safari (macOS)"
    )
}
