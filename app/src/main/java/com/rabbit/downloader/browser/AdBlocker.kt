package com.rabbit.downloader.browser

import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayInputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Blocks advertising and tracking requests, and refuses navigations the page
 * starts on its own.
 *
 * Two separate problems, both worth solving here:
 *
 *  - **Ads.** On a streaming page most requests are not the video. Dropping
 *    them makes the page load faster, and it keeps [MediaSniffer] from
 *    reporting a pre-roll advert as if it were the feature.
 *
 *  - **Redirect hijacking.** Video pages routinely turn the first tap anywhere
 *    into a navigation somewhere else. [shouldBlockNavigation] refuses any
 *    cross-site navigation that did not come from a real touch, so tapping the
 *    player cannot throw the user onto another site.
 *
 * The built-in list is deliberately small and host-based: enough to stop the
 * common offenders without the memory cost of a full filter-list engine, and
 * without the false positives that break playback. Call [addHosts] to extend it
 * from a user-supplied list.
 */
class AdBlocker {

    private val blockedHosts = LinkedHashSet(DEFAULT_HOSTS)
    private val blockedPaths = LinkedHashSet(DEFAULT_PATH_MARKERS)

    private val counter = AtomicInteger(0)
    private val _blockedCount = MutableStateFlow(0)

    /** How many requests were dropped on the current page. */
    val blockedCount: StateFlow<Int> = _blockedCount.asStateFlow()

    /** Turned off per-site when a page genuinely breaks without its ad frames. */
    @Volatile
    var enabled: Boolean = true

    @Volatile
    private var currentHost: String? = null

    fun onPageStarted(url: String) {
        currentHost = hostOf(url)
        counter.set(0)
        _blockedCount.value = 0
    }

    fun addHosts(hosts: Collection<String>) {
        blockedHosts += hosts.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }
    }

    /**
     * @return an empty response when the request should be dropped, or null to
     *         let the WebView load it normally.
     */
    fun blockOrNull(request: WebResourceRequest?): WebResourceResponse? {
        if (!enabled) return null
        val url = request?.url?.toString() ?: return null
        if (!shouldBlock(url)) return null
        _blockedCount.value = counter.incrementAndGet()
        return EMPTY_RESPONSE()
    }

    private fun shouldBlock(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        if (!lower.startsWith("http")) return false

        val host = hostOf(lower) ?: return false
        // Never block the site being viewed — its own paths often merely look ad-shaped.
        if (host == currentHost) return false

        if (blockedHosts.any { host == it || host.endsWith(".$it") }) return true
        return blockedPaths.any { lower.contains(it) }
    }

    /**
     * Decides whether a navigation should be refused.
     *
     * @param request the navigation the WebView is about to perform
     * @param currentUrl the page currently displayed
     * @return true when the navigation should be swallowed
     */
    fun shouldBlockNavigation(request: WebResourceRequest?, currentUrl: String?): Boolean {
        if (request == null) return false
        val target = request.url?.toString() ?: return false
        val lower = target.lowercase(Locale.ROOT)

        // Anything that would leave the browser entirely (intent://, market://,
        // tel:, whatsapp:) is how pages force users into apps. Never follow it.
        if (!lower.startsWith("http") && !lower.startsWith("about:")) return true

        // A tap is permission. Without one, the page is moving itself.
        val userTapped = request.hasGesture()
        if (userTapped) return shouldBlock(target)

        val from = hostOf(currentUrl?.lowercase(Locale.ROOT) ?: "")
        val to = hostOf(lower)
        // Same-site navigation without a gesture is ordinary SPA routing.
        if (from != null && to != null && registrable(from) == registrable(to)) return false

        // Cross-site, no gesture: a redirect the user did not ask for.
        return true
    }

    private fun hostOf(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return try {
            Uri.parse(url).host?.lowercase(Locale.ROOT)
        } catch (_: Exception) {
            null
        }
    }

    /** Crude eTLD+1 so "cdn.site.com" and "www.site.com" count as one site. */
    private fun registrable(host: String): String {
        val parts = host.split('.')
        return if (parts.size <= 2) host else parts.takeLast(2).joinToString(".")
    }

    companion object {
        private fun EMPTY_RESPONSE() = WebResourceResponse(
            "text/plain",
            "utf-8",
            ByteArrayInputStream(ByteArray(0))
        )

        /**
         * Ad, tracking and pop-up hosts seen most often on streaming pages.
         * Host-based matching keeps this cheap; extend it with [addHosts].
         */
        private val DEFAULT_HOSTS = setOf(
            "doubleclick.net", "googlesyndication.com", "googleadservices.com",
            "google-analytics.com", "googletagmanager.com", "googletagservices.com",
            "adservice.google.com", "imasdk.googleapis.com",
            "amazon-adsystem.com", "adnxs.com", "rubiconproject.com",
            "pubmatic.com", "openx.net", "criteo.com", "criteo.net",
            "taboola.com", "outbrain.com", "revcontent.com", "mgid.com",
            "propellerads.com", "popads.net", "popcash.net", "adcash.com",
            "exoclick.com", "juicyads.com", "trafficjunky.com", "hilltopads.net",
            "scorecardresearch.com", "quantserve.com", "moatads.com",
            "adsterra.com", "onclickalgo.com", "clickadu.com",
            "zedo.com", "smartadserver.com", "teads.tv", "sharethrough.com",
            "bidswitch.net", "casalemedia.com", "33across.com",
            "hotjar.com", "mixpanel.com", "segment.io", "branch.io",
            "onesignal.com", "pushwoosh.com"
        )

        /** Path fragments that identify ad payloads on otherwise ordinary hosts. */
        private val DEFAULT_PATH_MARKERS = setOf(
            "/adserver", "/ad_server", "/adframe", "/ad-frame",
            "/banners/", "/popunder", "/pop-under", "/prebid",
            "/vast.xml", "/vmap.xml", "/openrtb"
        )
    }
}
