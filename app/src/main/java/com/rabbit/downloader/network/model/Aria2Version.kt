package com.rabbit.downloader.network.model

data class Aria2Version(
    val version: String,
    val enabledFeatures: List<String>
)
