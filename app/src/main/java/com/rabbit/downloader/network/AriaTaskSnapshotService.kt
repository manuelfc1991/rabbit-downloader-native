package com.rabbit.downloader.network

import com.rabbit.downloader.network.model.Aria2Task

data class AriaTaskSnapshot(
    val active: List<Aria2Task>,
    val waiting: List<Aria2Task>,
    val stopped: List<Aria2Task>
)

class AriaTaskSnapshotService(private val ariaRpc: AriaRpcService = AriaRpcService()) {
    suspend fun fetch(
        token: String,
        waitingLimit: Int = 300,
        stoppedLimit: Int = 300
    ): AriaTaskSnapshot {
        val active = try {
            ariaRpc.tellActive(token).body()?.result ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        val waiting = try {
            ariaRpc.tellWaiting(token, 0, waitingLimit).body()?.result ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        val stopped = try {
            ariaRpc.tellStopped(token, 0, stoppedLimit).body()?.result ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        return AriaTaskSnapshot(active, waiting, stopped)
    }
}

