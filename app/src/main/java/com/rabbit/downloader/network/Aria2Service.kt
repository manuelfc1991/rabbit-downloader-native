package com.rabbit.downloader.network

import com.rabbit.downloader.network.model.Aria2Task
import com.rabbit.downloader.network.model.JsonRpcRequest
import com.rabbit.downloader.network.model.JsonRpcResponse
import com.rabbit.downloader.network.model.Aria2Version
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.POST

interface Aria2Service {

    @POST("jsonrpc")
    suspend fun tellActive(@Body request: JsonRpcRequest): Response<JsonRpcResponse<List<Aria2Task>>>

    @POST("jsonrpc")
    suspend fun tellWaiting(@Body request: JsonRpcRequest): Response<JsonRpcResponse<List<Aria2Task>>>

    @POST("jsonrpc")
    suspend fun tellStopped(@Body request: JsonRpcRequest): Response<JsonRpcResponse<List<Aria2Task>>>

    @POST("jsonrpc")
    suspend fun tellStatus(@Body request: JsonRpcRequest): Response<JsonRpcResponse<Aria2Task>>
    
    // Generic call for simple string/void results (like addUri returning GID, or pause returning GID)
    @POST("jsonrpc")
    suspend fun executeStringResult(@Body request: JsonRpcRequest): Response<JsonRpcResponse<String>>

    @Suppress("unused")
    @POST("jsonrpc")
    suspend fun executeVoidResult(@Body request: JsonRpcRequest): Response<JsonRpcResponse<String?>> // Usually returns OK or GID

    @Suppress("unused")
    @POST("jsonrpc")
    suspend fun getFiles(@Body request: JsonRpcRequest): Response<JsonRpcResponse<List<com.rabbit.downloader.network.model.Aria2File>>>

    @POST("jsonrpc")
    suspend fun changeOption(@Body request: JsonRpcRequest): Response<JsonRpcResponse<String>>

    @Suppress("unused")
    @POST("jsonrpc")
    suspend fun saveSession(@Body request: JsonRpcRequest): Response<JsonRpcResponse<String>>

    @POST("jsonrpc")
    suspend fun getGlobalOption(@Body request: JsonRpcRequest): Response<JsonRpcResponse<Map<String, String>>>

    @POST("jsonrpc")
    suspend fun changeGlobalOption(@Body request: JsonRpcRequest): Response<JsonRpcResponse<String>>

    @POST("jsonrpc")
    suspend fun getVersion(@Body request: JsonRpcRequest): Response<JsonRpcResponse<Aria2Version>>

    @Suppress("unused")
    @POST("jsonrpc")
    suspend fun shutdown(@Body request: JsonRpcRequest): Response<JsonRpcResponse<String>>
}
