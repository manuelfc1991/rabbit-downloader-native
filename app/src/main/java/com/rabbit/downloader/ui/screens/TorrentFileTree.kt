package com.rabbit.downloader.ui.screens

import com.rabbit.downloader.network.model.Aria2File
import java.util.Locale

internal data class TorrentFileTreeEntry(
    val id: String,
    val name: String,
    val depth: Int,
    val file: Aria2File?
) {
    val isDirectory: Boolean get() = file == null
}

private data class MutableTreeNode(
    val name: String,
    var file: Aria2File? = null,
    val children: MutableMap<String, MutableTreeNode> = linkedMapOf()
)

internal fun buildTorrentFileTreeEntries(
    files: List<Aria2File>,
    rootName: String? = null
): List<TorrentFileTreeEntry> {
    if (files.isEmpty()) return emptyList()

    val normalizedPaths = files.map { file ->
        val segments = file.path.replace('\\', '/').split('/').filter { it.isNotBlank() }
        if (segments.isEmpty()) listOf("File ${file.index}") else segments
    }

    val dirSegments = normalizedPaths.map { segments ->
        if (segments.size > 1) segments.dropLast(1) else emptyList()
    }
    val commonDirPrefixSize = commonPrefixSize(dirSegments)

    val normalizedRoot = rootName
        ?.trim()
        ?.trim('/', '\\')
        ?.takeIf { it.isNotBlank() }

    val displayPaths = normalizedPaths.map { segments ->
        var relative = segments.drop(commonDirPrefixSize).ifEmpty { listOf(segments.last()) }
        if (files.size > 1 && normalizedRoot != null) {
            val first = relative.firstOrNull()
            if (!first.equals(normalizedRoot, ignoreCase = true)) {
                relative = listOf(normalizedRoot) + relative
            }
        }
        relative
    }

    val root = MutableTreeNode(name = "")
    files.forEachIndexed { index, file ->
        var current = root
        val path = displayPaths[index]
        path.forEachIndexed { segmentIndex, segment ->
            val child = current.children.getOrPut(segment) { MutableTreeNode(name = segment) }
            if (segmentIndex == path.lastIndex) child.file = file
            current = child
        }
    }

    val output = mutableListOf<TorrentFileTreeEntry>()
    flattenTree(node = root, depth = -1, currentPath = "", output = output)
    return output
}

internal fun filterVisibleTorrentEntries(
    entries: List<TorrentFileTreeEntry>,
    expandedDirectoryIds: Set<String>
): List<TorrentFileTreeEntry> {
    if (entries.isEmpty()) return emptyList()
    return entries.filter { entry ->
        val parentIds = getParentDirectoryIds(entry.id)
        parentIds.all { it in expandedDirectoryIds }
    }
}

private fun getParentDirectoryIds(id: String): List<String> {
    val parts = id.split('/').filter { it.isNotBlank() }
    if (parts.size <= 1) return emptyList()
    val parents = mutableListOf<String>()
    for (i in 1 until parts.size) {
        parents += parts.take(i).joinToString("/")
    }
    return parents
}

private fun commonPrefixSize(paths: List<List<String>>): Int {
    if (paths.isEmpty()) return 0
    var prefix = paths.first()
    for (path in paths.drop(1)) {
        val max = minOf(prefix.size, path.size)
        var idx = 0
        while (idx < max && prefix[idx].equals(path[idx], ignoreCase = true)) idx++
        prefix = prefix.take(idx)
        if (prefix.isEmpty()) break
    }
    return prefix.size
}

private fun flattenTree(
    node: MutableTreeNode,
    depth: Int,
    currentPath: String,
    output: MutableList<TorrentFileTreeEntry>
) {
    if (depth >= 0) {
        output += TorrentFileTreeEntry(
            id = currentPath,
            name = node.name,
            depth = depth,
            file = node.file
        )
    }

    val sortedChildren = node.children.values.sortedWith(
        compareBy<MutableTreeNode>({ it.file != null }, { it.name.lowercase(Locale.US) })
    )
    for (child in sortedChildren) {
        val nextPath = if (currentPath.isEmpty()) child.name else "$currentPath/${child.name}"
        flattenTree(child, depth + 1, nextPath, output)
    }
}
