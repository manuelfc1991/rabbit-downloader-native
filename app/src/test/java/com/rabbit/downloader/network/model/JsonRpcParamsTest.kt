package com.rabbit.downloader.network.model

import org.junit.Assert.assertEquals
import org.junit.Test

class JsonRpcParamsTest {

    @Test
    fun `token returns single token param`() {
        val params = JsonRpcParams.token("token:abc")
        assertEquals(listOf("token:abc"), params)
    }

    @Test
    fun `token gid returns token and gid`() {
        val params = JsonRpcParams.tokenGid("token:abc", "gid123")
        assertEquals(listOf("token:abc", "gid123"), params)
    }

    @Test
    fun `token with appends all args`() {
        val params = JsonRpcParams.tokenWith("token:abc", "gid123", 0, 50)
        assertEquals(listOf("token:abc", "gid123", 0, 50), params)
    }

    @Test
    fun `token offset limit returns expected triplet`() {
        val params = JsonRpcParams.tokenOffsetLimit("token:abc", 0, 1000)
        assertEquals(listOf("token:abc", 0, 1000), params)
    }
}

