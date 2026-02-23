package com.rabbit.downloader.ui.viewmodels.core

import com.rabbit.downloader.network.model.Aria2Bittorrent
import com.rabbit.downloader.network.model.Aria2File
import com.rabbit.downloader.network.model.Aria2Task
import com.rabbit.downloader.network.model.Aria2Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentDiscoveryPolicyTest {

    @Test
    fun metadataPlaceholder_detectsBracketMetadataEvenWithNonZeroSize() {
        val file = ariaFile(path = "/tmp/[METADATA]demo", length = "1234", completed = "1234")
        assertTrue(TorrentDiscoveryPolicy.isMetadataPlaceholder(file))
    }

    @Test
    fun metadataPlaceholder_detectsZeroLengthMetadataTorrent() {
        val file = ariaFile(path = "/tmp/meta.torrent", length = "0", completed = "0")
        assertTrue(TorrentDiscoveryPolicy.isMetadataPlaceholder(file))
    }

    @Test
    fun metadataPlaceholder_allowsRealFile() {
        val file = ariaFile(path = "/tmp/movie/file.mkv", length = "1048576", completed = "100")
        assertFalse(TorrentDiscoveryPolicy.isMetadataPlaceholder(file))
    }

    @Test
    fun buildCandidateGids_combinesFollowedByAndHashResultDistinct() {
        val task = ariaTask(gid = "A", followedBy = listOf("B", "C"))
        val ids = TorrentDiscoveryPolicy.buildCandidateGids(task, byHashGid = "C")
        assertEquals(listOf("B", "C"), ids)
    }

    @Test
    fun resolveTaskWithRealFiles_prefersFirstTaskWithRealFiles() {
        val metadataTask = ariaTask(
            gid = "meta",
            files = listOf(ariaFile(path = "/tmp/[METADATA]x", length = "0", completed = "0"))
        )
        val realTask = ariaTask(
            gid = "real",
            files = listOf(ariaFile(path = "/tmp/show/ep1.mkv", length = "2048", completed = "128"))
        )
        val resolved = TorrentDiscoveryPolicy.resolveTaskWithRealFiles(listOf(metadataTask, realTask))
        assertNotNull(resolved)
        assertEquals("real", resolved?.gid)
    }

    @Test
    fun reuseAndKeepRules_areMagnetOnly() {
        assertTrue(TorrentDiscoveryPolicy.shouldReuseDiscoveryTask("magnet:?xt=urn:btih:abc", "gid1"))
        assertFalse(TorrentDiscoveryPolicy.shouldReuseDiscoveryTask("https://x.com/a.torrent", "gid1"))
        assertTrue(TorrentDiscoveryPolicy.shouldKeepDiscoveryTask("magnet:?xt=urn:btih:abc", metadataFound = true))
        assertFalse(TorrentDiscoveryPolicy.shouldKeepDiscoveryTask("https://x.com/a.torrent", metadataFound = true))
    }

    private fun ariaFile(path: String, length: String, completed: String): Aria2File {
        return Aria2File(
            index = "1",
            path = path,
            length = length,
            completedLength = completed,
            selected = "true",
            uris = listOf(Aria2Uri(uri = "", status = "used"))
        )
    }

    private fun ariaTask(
        gid: String,
        files: List<Aria2File> = emptyList(),
        followedBy: List<String>? = null
    ): Aria2Task {
        return Aria2Task(
            gid = gid,
            status = "active",
            totalLength = "0",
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
            followedBy = followedBy,
            following = null,
            belongsTo = null,
            dir = null,
            files = files,
            bittorrent = Aria2Bittorrent(announceList = null, creationDate = null, mode = null, info = null)
        )
    }
}
