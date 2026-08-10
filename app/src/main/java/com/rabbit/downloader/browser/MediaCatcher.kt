package com.rabbit.downloader.browser

import com.rabbit.downloader.data.Download
import com.rabbit.downloader.data.DownloadRepository

/**
 * Turns what [MediaSniffer] found into rows in the existing download queue.
 *
 * Engine choice is the only real decision here:
 *  - a plain file goes to aria2, which can open many connections to it;
 *  - a manifest or an embed goes to yt-dlp, which knows how to join segments
 *    and how to resolve a player page.
 */
class MediaCatcher(private val repository: DownloadRepository) {

    /**
     * Queues one item.
     *
     * @return the new row id, or null when the item cannot be fetched or is
     *         already in the queue.
     */
    suspend fun download(item: FoundMedia): Long? {
        if (item.drmProtected) return null
        if (repository.findDuplicateDownload(url = item.url, title = item.label) != null) return null

        val id = repository.insertDownload(
            Download(
                url = item.url,
                title = item.label,
                status = "Pending",
                engine = if (item.needsExtractor) "yt-dlp" else "aria2",
                format = if (item.kind == MediaKind.AUDIO) "audio" else "best",
                quality = "best",
                fileSize = item.sizeBytes?.let(::humanSize),
                source = "App"
            )
        )
        repository.enqueueDownloadWork()
        return id
    }

    /**
     * Queues everything found on the page.
     *
     * @return a summary the UI can report directly, rather than a bare count
     *         that hides why some items were left out.
     */
    suspend fun downloadAll(items: List<FoundMedia>): CatchResult {
        var queued = 0
        var duplicates = 0
        var blocked = 0
        items.forEach { item ->
            when {
                item.drmProtected -> blocked++
                download(item) != null -> queued++
                else -> duplicates++
            }
        }
        return CatchResult(queued = queued, duplicates = duplicates, blocked = blocked)
    }

    private fun humanSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble() / 1024
        var unit = 0
        while (value >= 1024 && unit < units.lastIndex) {
            value /= 1024
            unit++
        }
        return String.format(java.util.Locale.US, "%.1f %s", value, units[unit])
    }
}

/** Outcome of a bulk catch, phrased so the UI can explain itself. */
data class CatchResult(
    val queued: Int,
    val duplicates: Int,
    val blocked: Int
) {
    val total: Int get() = queued + duplicates + blocked

    /** A sentence a person can act on. */
    fun message(): String = when {
        total == 0 -> "No video found on this page"
        queued == 0 && blocked > 0 -> "This video is protected and cannot be downloaded"
        queued == 0 -> "Already in your downloads"
        blocked > 0 -> "Queued $queued · $blocked protected and skipped"
        duplicates > 0 -> "Queued $queued · $duplicates already in your downloads"
        else -> "Queued $queued"
    }
}
