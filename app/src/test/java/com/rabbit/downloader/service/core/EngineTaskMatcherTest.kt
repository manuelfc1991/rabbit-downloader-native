package com.rabbit.downloader.service.core

import com.rabbit.downloader.data.Download
import com.rabbit.downloader.network.model.Aria2Bittorrent
import com.rabbit.downloader.network.model.Aria2File
import com.rabbit.downloader.network.model.Aria2Info
import com.rabbit.downloader.network.model.Aria2Task
import com.rabbit.downloader.network.model.Aria2Uri
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class EngineTaskMatcherTest {

    @Test
    fun `matches by infohash even when gid differs`() {
        val db = listOf(
            Download(
                id = 1,
                gid = "db-gid",
                url = "magnet:?xt=urn:btih:ABC",
                infoHash = "ABC",
                title = "My Torrent"
            )
        )
        val task = fakeTask(gid = "engine-gid", infoHash = "abc")

        val represented = EngineTaskMatcher.isRepresentedInDb(
            task = task,
            dbTasks = db,
            dbGids = db.mapNotNull { it.gid }.toSet(),
            dbInfoHashes = db.mapNotNull { it.infoHash?.lowercase() }.toSet(),
            dbUrls = db.map { it.url.trim() }.toSet()
        )

        assertTrue(represented)
    }

    @Test
    fun `does not match by title when strong identity exists and differs`() {
        val db = listOf(
            Download(
                id = 1,
                gid = "db-gid",
                url = "https://example.com/a.mp4",
                title = "My Torrent"
            )
        )
        val task = fakeTask(gid = "engine-gid", infoHash = "HASH_DIFFERENT")

        val represented = EngineTaskMatcher.isRepresentedInDb(
            task = task.copy(
                bittorrent = task.bittorrent?.copy(info = Aria2Info(name = "My Torrent"))
            ),
            dbTasks = db,
            dbGids = db.mapNotNull { it.gid }.toSet(),
            dbInfoHashes = db.mapNotNull { it.infoHash?.lowercase() }.toSet(),
            dbUrls = db.map { it.url.trim() }.toSet()
        )

        assertFalse(represented)
    }

    private fun fakeTask(gid: String, infoHash: String): Aria2Task {
        return Aria2Task(
            gid = gid,
            status = "waiting",
            totalLength = "0",
            completedLength = "0",
            uploadLength = "0",
            bitfield = null,
            downloadSpeed = "0",
            uploadSpeed = "0",
            infoHash = infoHash,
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
            dir = "/tmp",
            files = listOf(
                Aria2File(
                    index = "1",
                    path = "/tmp/file.bin",
                    length = "0",
                    completedLength = "0",
                    selected = "true",
                    uris = listOf(Aria2Uri(uri = "https://example.com/file.bin", status = "used"))
                )
            ),
            bittorrent = Aria2Bittorrent(
                announceList = null,
                creationDate = null,
                mode = null,
                info = Aria2Info(name = "My Torrent")
            )
        )
    }
}
