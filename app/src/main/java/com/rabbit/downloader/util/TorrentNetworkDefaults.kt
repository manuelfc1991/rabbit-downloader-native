package com.rabbit.downloader.util

object TorrentNetworkDefaults {
    // Mixed transport trackers improve compatibility on networks that block UDP.
    val TRACKERS: List<String> = listOf(
        "udp://tracker.opentrackr.org:1337/announce",
        "udp://open.stealth.si:80/announce",
        "udp://tracker.torrent.eu.org:451/announce",
        "udp://tracker.openbittorrent.com:6969/announce",
        "udp://tracker.internetwarriors.net:1337/announce",
        "udp://exodus.desync.com:6969/announce",
        "https://opentracker.i2p.rocks:443/announce",
        "http://tracker.openbittorrent.com:80/announce",
        "http://tracker.opentrackr.org:1337/announce",
        "http://tracker.bt4g.com:2095/announce"
    )

    // Mobile-friendly list avoids UDP-only trackers where carriers often block/throttle traffic.
    val MOBILE_COMPAT_TRACKERS: List<String> = listOf(
        "https://opentracker.i2p.rocks:443/announce",
        "http://tracker.openbittorrent.com:80/announce",
        "http://tracker.opentrackr.org:1337/announce",
        "http://tracker.bt4g.com:2095/announce"
    )

    fun trackerCsv(): String = TRACKERS.joinToString(",")
    fun mobileCompatTrackerCsv(): String = MOBILE_COMPAT_TRACKERS.joinToString(",")

    fun applyTo(options: MutableMap<String, String>) {
        options["bt-tracker"] = trackerCsv()
        options["bt-tracker-connect-timeout"] = "60"
        options["bt-tracker-timeout"] = "60"
        options["bt-max-peers"] = "256"
    }

    fun applyMobileCompatTo(options: MutableMap<String, String>) {
        options["bt-tracker"] = mobileCompatTrackerCsv()
        options["bt-tracker-connect-timeout"] = "90"
        options["bt-tracker-timeout"] = "90"
        options["bt-max-peers"] = "96"
        options["bt-enable-lpd"] = "false"
    }

    // Generic fallback profile for tracker-unfriendly networks.
    fun applyHttpFallbackTo(options: MutableMap<String, String>) {
        options["bt-tracker"] = mobileCompatTrackerCsv()
        options["bt-tracker-connect-timeout"] = "120"
        options["bt-tracker-timeout"] = "120"
        options["bt-max-peers"] = "80"
        options["bt-enable-lpd"] = "false"
        options["retry-wait"] = "5"
        options["max-tries"] = "5"
    }
}
