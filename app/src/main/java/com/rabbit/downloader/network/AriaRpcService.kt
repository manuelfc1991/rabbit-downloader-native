package com.rabbit.downloader.network

import com.rabbit.downloader.network.model.Aria2Task
import com.rabbit.downloader.network.model.Aria2Version
import com.rabbit.downloader.network.model.JsonRpcParams
import com.rabbit.downloader.network.model.JsonRpcRequest
import com.rabbit.downloader.network.model.JsonRpcResponse
import retrofit2.Response
import java.util.UUID

class AriaRpcService(private val aria2: Aria2Service = Aria2Client.service) {
    // Compatibility passthroughs for gradual migrations from Aria2Client.service.
    suspend fun tellActive(request: JsonRpcRequest): Response<JsonRpcResponse<List<Aria2Task>>> = aria2.tellActive(request)

    suspend fun tellWaiting(request: JsonRpcRequest): Response<JsonRpcResponse<List<Aria2Task>>> = aria2.tellWaiting(request)

    suspend fun tellStopped(request: JsonRpcRequest): Response<JsonRpcResponse<List<Aria2Task>>> = aria2.tellStopped(request)

    suspend fun tellStatus(request: JsonRpcRequest): Response<JsonRpcResponse<Aria2Task>> = aria2.tellStatus(request)

    suspend fun executeStringResult(request: JsonRpcRequest): Response<JsonRpcResponse<String>> = aria2.executeStringResult(request)

    suspend fun changeOption(request: JsonRpcRequest): Response<JsonRpcResponse<String>> = aria2.changeOption(request)

    suspend fun getGlobalOption(request: JsonRpcRequest): Response<JsonRpcResponse<Map<String, String>>> = aria2.getGlobalOption(request)

    suspend fun changeGlobalOption(request: JsonRpcRequest): Response<JsonRpcResponse<String>> = aria2.changeGlobalOption(request)

    suspend fun getVersion(request: JsonRpcRequest): Response<JsonRpcResponse<Aria2Version>> = aria2.getVersion(request)

    suspend fun tellActive(token: String): Response<JsonRpcResponse<List<Aria2Task>>> {
        return aria2.tellActive(
            JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.tellActive", params = JsonRpcParams.token(token))
        )
    }

    suspend fun tellWaiting(token: String, offset: Int = 0, limit: Int = 1000): Response<JsonRpcResponse<List<Aria2Task>>> {
        return aria2.tellWaiting(
            JsonRpcRequest(
                id = UUID.randomUUID().toString(),
                method = "aria2.tellWaiting",
                params = JsonRpcParams.tokenOffsetLimit(token, offset, limit)
            )
        )
    }

    suspend fun tellStopped(token: String, offset: Int = 0, limit: Int = 1000): Response<JsonRpcResponse<List<Aria2Task>>> {
        return aria2.tellStopped(
            JsonRpcRequest(
                id = UUID.randomUUID().toString(),
                method = "aria2.tellStopped",
                params = JsonRpcParams.tokenOffsetLimit(token, offset, limit)
            )
        )
    }

    suspend fun tellStatus(token: String, gid: String): Response<JsonRpcResponse<Aria2Task>> {
        return aria2.tellStatus(
            JsonRpcRequest(
                id = UUID.randomUUID().toString(),
                method = "aria2.tellStatus",
                params = JsonRpcParams.tokenGid(token, gid)
            )
        )
    }

    suspend fun getVersion(token: String): Response<JsonRpcResponse<Aria2Version>> {
        return aria2.getVersion(
            JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.getVersion", params = JsonRpcParams.token(token))
        )
    }

    suspend fun executeString(method: String, token: String, vararg args: Any): Response<JsonRpcResponse<String>> {
        return aria2.executeStringResult(
            JsonRpcRequest(
                id = UUID.randomUUID().toString(),
                method = method,
                params = JsonRpcParams.tokenWith(token, *args)
            )
        )
    }

    suspend fun getGlobalOption(token: String): Response<JsonRpcResponse<Map<String, String>>> {
        return aria2.getGlobalOption(
            JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.getGlobalOption", params = JsonRpcParams.token(token))
        )
    }

    suspend fun changeGlobalOption(token: String, options: Map<String, String>): Response<JsonRpcResponse<String>> {
        return aria2.changeGlobalOption(
            JsonRpcRequest(
                id = UUID.randomUUID().toString(),
                method = "aria2.changeGlobalOption",
                params = JsonRpcParams.tokenWith(token, options)
            )
        )
    }
}
