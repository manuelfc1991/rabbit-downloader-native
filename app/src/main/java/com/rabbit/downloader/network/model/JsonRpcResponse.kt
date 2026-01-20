package com.rabbit.downloader.network.model

data class JsonRpcResponse<T>(
    val jsonrpc: String,
    val id: String?,
    val result: T?,
    val error: JsonRpcError?
)

data class JsonRpcError(
    val code: Int,
    val message: String
)
