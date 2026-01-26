package com.rabbit.downloader.service

/**
 * Represents the engine manifest JSON structure
 */
data class EngineManifest(
    val version: String,
    val build: String,
    val architecture: String,
    val download_url: String,
    val checksum: String,
    val changelog: List<String>,
    val min_app_version: String,
    val size_bytes: Long
)
