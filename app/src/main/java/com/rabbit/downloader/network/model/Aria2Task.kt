package com.rabbit.downloader.network.model

data class Aria2Task(
    val gid: String,
    val status: String, // active, waiting, paused, error, complete, removed
    val totalLength: String,
    val completedLength: String,
    val uploadLength: String,
    val bitfield: String?,
    val downloadSpeed: String,
    val uploadSpeed: String,
    val infoHash: String?,
    val numSeeders: String?,
    val seeder: String?,
    val pieceLength: String?,
    val numPieces: String?,
    val connections: String?,
    val errorCode: String?,
    val errorMessage: String?,
    val followedBy: List<String>?,
    val following: String?,
    val belongsTo: String?,
    val dir: String?,
    val files: List<Aria2File>?,
    val bittorrent: Aria2Bittorrent?
)

data class Aria2File(
    val index: String,
    val path: String,
    val length: String,
    val completedLength: String,
    val selected: String,
    val uris: List<Aria2Uri>
)

data class Aria2Uri(
    val uri: String,
    val status: String
)

data class Aria2Bittorrent(
    val announceList: List<List<String>>?,
    val creationDate: Long?,
    val mode: String?,
    val info: Aria2Info?
)

data class Aria2Info(
    val name: String?
)
