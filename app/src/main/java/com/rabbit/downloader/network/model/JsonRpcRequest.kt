package com.rabbit.downloader.network.model

data class JsonRpcRequest(
    val jsonrpc: String = "2.0",
    val id: String,
    val method: String,
    val params: List<Any>
)
