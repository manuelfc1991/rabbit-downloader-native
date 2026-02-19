package com.rabbit.downloader.network

import com.rabbit.downloader.network.model.Aria2Task
import com.rabbit.downloader.network.model.JsonRpcResponse
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class AriaRpcServiceTest {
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
    fun `tellStatus builds aria2 tellStatus request with token gid`() = runBlocking {
        val aria2 = mockk<Aria2Service>()
        coEvery { aria2.tellStatus(any()) } returns Response.success(
            JsonRpcResponse(
                jsonrpc = "2.0",
                id = "1",
                result = task("gid-1"),
                error = null
            )
        )

        val service = AriaRpcService(aria2)
        val response = service.tellStatus("token:abc", "gid-1")

        assertTrue(response.isSuccessful)
        coVerify(exactly = 1) {
            aria2.tellStatus(match {
                it.method == "aria2.tellStatus" && it.params == listOf("token:abc", "gid-1")
            })
        }
    }

    @Test
    fun `executeString builds request with token and args`() = runBlocking {
        val aria2 = mockk<Aria2Service>()
        coEvery { aria2.executeStringResult(any()) } returns Response.success(
            JsonRpcResponse(
                jsonrpc = "2.0",
                id = "1",
                result = "OK",
                error = null
            )
        )

        val service = AriaRpcService(aria2)
        val response = service.executeString("aria2.pause", "token:abc", "gid-9")

        assertTrue(response.isSuccessful)
        coVerify(exactly = 1) {
            aria2.executeStringResult(match {
                it.method == "aria2.pause" && it.params == listOf("token:abc", "gid-9")
            })
        }
    }
}
