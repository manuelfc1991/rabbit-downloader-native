package com.rabbit.downloader.network

import com.rabbit.downloader.network.model.Aria2Task
import com.rabbit.downloader.network.model.JsonRpcResponse
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.Response

class AriaTaskSnapshotServiceTest {
    private fun task(gid: String): Aria2Task {
        return Aria2Task(
            gid = gid,
            status = "active",
            totalLength = "100",
            completedLength = "0",
            uploadLength = "0",
            bitfield = null,
            downloadSpeed = "0",
            uploadSpeed = "0",
            infoHash = null,
            numSeeders = null,
            seeder = null,
            pieceLength = null,
            numPieces = null,
            connections = null,
            errorCode = null,
            errorMessage = null,
            followedBy = null,
            following = null,
            belongsTo = null,
            dir = null,
            files = null,
            bittorrent = null
        )
    }

    @Test
    fun `fetch returns active waiting stopped from rpc service`() = runBlocking {
        val rpc = mockk<AriaRpcService>()
        coEvery { rpc.tellActive("token:abc") } returns Response.success(
            JsonRpcResponse(jsonrpc = "2.0", id = "1", result = listOf(task("a1")), error = null)
        )
        coEvery { rpc.tellWaiting("token:abc", 0, 300) } returns Response.success(
            JsonRpcResponse(jsonrpc = "2.0", id = "2", result = listOf(task("w1")), error = null)
        )
        coEvery { rpc.tellStopped("token:abc", 0, 300) } returns Response.success(
            JsonRpcResponse(jsonrpc = "2.0", id = "3", result = listOf(task("s1")), error = null)
        )

        val service = AriaTaskSnapshotService(rpc)
        val snapshot = service.fetch("token:abc", waitingLimit = 300, stoppedLimit = 300)

        assertEquals(listOf("a1"), snapshot.active.map { it.gid })
        assertEquals(listOf("w1"), snapshot.waiting.map { it.gid })
        assertEquals(listOf("s1"), snapshot.stopped.map { it.gid })
    }
}

