package com.rabbit.downloader.network.model

object JsonRpcParams {
    fun token(token: String): List<Any> = listOf(token)

    fun tokenGid(token: String, gid: String): List<Any> = listOf(token, gid)

    fun tokenWith(token: String, vararg values: Any): List<Any> = listOf(token, *values)

    fun tokenOffsetLimit(token: String, offset: Int, limit: Int): List<Any> {
        return listOf(token, offset, limit)
    }
}
