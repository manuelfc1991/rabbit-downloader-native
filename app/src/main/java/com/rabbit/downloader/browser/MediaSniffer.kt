package com.rabbit.downloader.browser

import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Finds every playable stream on an arbitrary web page.
 *
 * yt-dlp already handles ~1800 known sites, and its generic extractor follows
 * <iframe> embeds. What it cannot do is watch a page actually play. This class
 * does that instead: it loads the page in a WebView and inspects every network
 * request the page makes, so the real manifest or media file is captured
 * together with the cookies and Referer that made it work.
 *
 * That is what catches the cases the extractor misses — iframe players on
 * unknown hosts, login-gated video, and URLs signed at runtime by JavaScript.
 *
 * It cannot defeat DRM. Widevine content (Netflix, Prime, Disney+) is decrypted
 * inside a secure module and will never be downloadable; those streams are
 * reported with [FoundMedia.drmProtected] set so the UI can say so plainly
 * rather than failing later with a confusing error.
 */
class MediaSniffer {

    private val found = ConcurrentHashMap<String, FoundMedia>()

    private val _media = MutableStateFlow<List<FoundMedia>>(emptyList())

    /** Everything worth downloading on the current page, best candidates first. */
    val media: StateFlow<List<FoundMedia>> = _media.asStateFlow()

    @Volatile
    private var pageUrl: String = ""

    @Volatile
    private var pageTitle: String? = null

    @Volatile
    private var userAgent: String? = null

    // ---------------------------------------------------------------- lifecycle

    fun onPageStarted(url: String, ua: String?) {
        // A new document means the old streams are gone; keep results honest.
        if (normalizeForPage(url) != normalizeForPage(pageUrl)) {
            found.clear()
            publish()
        }
        pageUrl = url
        userAgent = ua
    }

    fun onPageFinished(view: WebView) {
        pageTitle = view.title
        scanDom(view)
    }

    fun clear() {
        found.clear()
        publish()
    }

    // ------------------------------------------------------- network inspection

    /**
     * Call from [WebViewClient.shouldInterceptRequest]. Always returns null:
     * we observe the request, we never consume it.
     */
    fun inspect(request: WebResourceRequest?): WebResourceResponse? {
        val url = request?.url?.toString() ?: return null
        val kind = classify(url) ?: return null

        if (kind == MediaKind.SEGMENT) {
            // Individual HLS/DASH chunks are noise — the manifest that lists them
            // is what we want, and the page always requests that too.
            return null
        }
        if (isNoise(url)) return null

        val headers = request.requestHeaders ?: emptyMap()
        remember(
            FoundMedia(
                url = url,
                kind = kind,
                label = labelFor(url, kind),
                pageUrl = pageUrl,
                pageTitle = pageTitle,
                referer = headers["Referer"] ?: headers["referer"] ?: pageUrl.ifBlank { null },
                cookies = cookiesFor(url),
                userAgent = headers["User-Agent"] ?: userAgent
            )
        )
        return null
    }

    // ------------------------------------------------------------- DOM scanning

    /** Reads the top document for players the page has not requested yet. */
    private fun scanDom(view: WebView) {
        view.evaluateJavascript(SCAN_JS) { raw ->
            if (raw.isNullOrBlank() || raw == "null") return@evaluateJavascript
            val hits: List<Map<String, String>> = try {
                Gson().fromJson(raw, object : TypeToken<List<Map<String, String>>>() {}.type)
            } catch (_: Exception) {
                return@evaluateJavascript
            }
            hits.forEach { hit ->
                val url = hit["u"] ?: return@forEach
                val kind = when (hit["k"]) {
                    "blob" -> MediaKind.BLOB
                    "embed" -> MediaKind.EMBED
                    else -> classify(url) ?: MediaKind.PROGRESSIVE
                }
                if (kind != MediaKind.BLOB && isNoise(url)) return@forEach
                remember(
                    FoundMedia(
                        url = url,
                        kind = kind,
                        label = hit["l"]?.takeIf { it.isNotBlank() } ?: labelFor(url, kind),
                        pageUrl = pageUrl,
                        pageTitle = pageTitle,
                        referer = pageUrl.ifBlank { null },
                        cookies = cookiesFor(url),
                        userAgent = userAgent
                    )
                )
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun remember(item: FoundMedia) {
        val key = dedupeKey(item.url)
        // A master playlist beats a variant of the same stream; first sighting
        // otherwise wins so the list does not reshuffle while the user reads it.
        val existing = found[key]
        if (existing != null && existing.rank <= item.rank) return
        found[key] = item
        publish()
    }

    private fun publish() {
        _media.value = found.values.sortedWith(
            compareBy<FoundMedia> { it.rank }.thenBy { it.label.lowercase(Locale.ROOT) }
        )
    }

    private fun cookiesFor(url: String): String? = try {
        CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }

    private fun classify(url: String): MediaKind? {
        if (url.startsWith("blob:")) return MediaKind.BLOB
        if (!url.startsWith("http")) return null
        val path = try {
            Uri.parse(url).path.orEmpty().lowercase(Locale.ROOT)
        } catch (_: Exception) {
            return null
        }
        val ext = path.substringAfterLast('.', "")
        return when {
            ext == "m3u8" -> MediaKind.HLS
            ext == "mpd" -> MediaKind.DASH
            ext in SEGMENT_EXT -> MediaKind.SEGMENT
            ext in VIDEO_EXT -> MediaKind.PROGRESSIVE
            ext in AUDIO_EXT -> MediaKind.AUDIO
            else -> null
        }
    }

    private fun isNoise(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return NOISE.any { lower.contains(it) }
    }

    private fun labelFor(url: String, kind: MediaKind): String {
        val name = try {
            Uri.parse(url).lastPathSegment?.substringBeforeLast('.').orEmpty()
        } catch (_: Exception) {
            ""
        }
        val base = name.takeIf { it.isNotBlank() && !it.all { c -> c.isDigit() } }
            ?: pageTitle?.takeIf { it.isNotBlank() }
            ?: try { Uri.parse(url).host.orEmpty() } catch (_: Exception) { "Video" }
        return when (kind) {
            MediaKind.HLS -> "$base (HLS stream)"
            MediaKind.DASH -> "$base (DASH stream)"
            MediaKind.AUDIO -> "$base (audio)"
            MediaKind.EMBED -> "$base (embedded player)"
            MediaKind.BLOB -> "$base (in-page player)"
            else -> base
        }
    }

    /** Strips cache-busting and session query strings so one stream lists once. */
    private fun dedupeKey(url: String): String = url.substringBefore('?')

    private fun normalizeForPage(url: String): String = url.substringBefore('#')

    /**
     * Best-effort size for a plain file, so the UI can show "682 MB" before the
     * user commits. Manifests have no meaningful Content-Length, so they are skipped.
     */
    suspend fun probeSize(item: FoundMedia): Long? {
        if (item.needsExtractor || item.kind == MediaKind.BLOB) return null
        return withContext(Dispatchers.IO) {
            try {
                val builder = Request.Builder().url(item.url).head()
                item.headers.forEach { (k, v) -> builder.header(k, v) }
                httpClient.newCall(builder.build()).execute().use { response ->
                    response.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0 }
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    companion object {
        private val VIDEO_EXT = setOf("mp4", "webm", "m4v", "mov", "mkv", "avi", "flv", "3gp")
        private val AUDIO_EXT = setOf("mp3", "m4a", "aac", "flac", "opus", "ogg", "wav")
        private val SEGMENT_EXT = setOf("ts", "m4s", "cmfv", "cmfa")

        /** Ad, analytics and beacon hosts that serve media-shaped URLs. */
        private val NOISE = listOf(
            "doubleclick.net", "googlesyndication", "google-analytics",
            "/adserver", "/ads/", "adservice.", "scorecardresearch",
            "moatads", "imasdk.googleapis.com", "/beacon", "/pixel"
        )

        /**
         * Runs in the page. Reports players the network log will not show:
         * <video> elements already primed, iframe embeds on known hosts, and
         * Open Graph video tags. Cross-origin iframes cannot be traversed, so
         * their src is reported for yt-dlp to resolve.
         */
        private const val SCAN_JS = """
        (function () {
          var out = [], seen = {};
          function push(u, k, l) {
            if (!u || seen[u]) return;
            seen[u] = 1;
            out.push({ u: u, k: k, l: l || document.title || '' });
          }
          function abs(u) {
            try { return new URL(u, location.href).href; } catch (e) { return u; }
          }
          document.querySelectorAll('video, audio').forEach(function (el) {
            var src = el.currentSrc || el.getAttribute('src');
            if (src) {
              push(src.indexOf('blob:') === 0 ? src : abs(src),
                   src.indexOf('blob:') === 0 ? 'blob' : 'file',
                   el.getAttribute('title') || document.title);
            }
            el.querySelectorAll('source').forEach(function (s) {
              var ss = s.getAttribute('src');
              if (ss) push(abs(ss), 'file', document.title);
            });
          });
          var EMBEDS = ['youtube.com/embed', 'youtube-nocookie.com', 'player.vimeo.com',
                        'dailymotion.com/embed', 'jwplayer', 'streamable.com',
                        'wistia.', 'brightcove', 'kaltura', 'vidyard', 'bitchute',
                        'rumble.com/embed', 'ok.ru/videoembed', 'archive.org/embed'];
          document.querySelectorAll('iframe').forEach(function (f) {
            var s = f.getAttribute('src');
            if (!s) return;
            var a = abs(s);
            for (var i = 0; i < EMBEDS.length; i++) {
              if (a.indexOf(EMBEDS[i]) !== -1) { push(a, 'embed', f.getAttribute('title')); return; }
            }
          });
          ['og:video', 'og:video:url', 'og:video:secure_url', 'twitter:player:stream'].forEach(function (p) {
            var m = document.querySelector('meta[property="' + p + '"], meta[name="' + p + '"]');
            if (m && m.content) push(abs(m.content), 'file', document.title);
          });
          return out;
        })();
        """
    }
}

/** What kind of thing was found. Drives which engine can fetch it. */
enum class MediaKind {
    /** HLS manifest — needs yt-dlp/ffmpeg to join the segments. */
    HLS,

    /** DASH manifest — same. */
    DASH,

    /** A whole file over HTTP. aria2 can pull this with many connections. */
    PROGRESSIVE,

    /** A whole audio file. */
    AUDIO,

    /** An embedded player on a host yt-dlp probably knows. */
    EMBED,

    /** Media Source Extensions playback. Not fetchable from the URL alone. */
    BLOB,

    /** One chunk of a stream. Recorded only to be ignored. */
    SEGMENT
}

/** One downloadable thing, with everything needed to fetch it successfully. */
data class FoundMedia(
    val url: String,
    val kind: MediaKind,
    val label: String,
    val pageUrl: String,
    val pageTitle: String? = null,
    val referer: String? = null,
    val cookies: String? = null,
    val userAgent: String? = null,
    val sizeBytes: Long? = null
) {
    /** Manifests and embeds need an extractor; plain files can go straight to aria2. */
    val needsExtractor: Boolean
        get() = kind == MediaKind.HLS || kind == MediaKind.DASH || kind == MediaKind.EMBED

    /** True when playback is encrypted and no downloader can help. */
    val drmProtected: Boolean
        get() = kind == MediaKind.BLOB && url.startsWith("blob:")

    /** Sort weight — the most useful candidates first. */
    val rank: Int
        get() = when (kind) {
            MediaKind.PROGRESSIVE -> 0
            MediaKind.HLS -> 1
            MediaKind.DASH -> 2
            MediaKind.EMBED -> 3
            MediaKind.AUDIO -> 4
            MediaKind.BLOB -> 5
            MediaKind.SEGMENT -> 6
        }

    /** Headers that make the request succeed off-page. */
    val headers: Map<String, String>
        get() = buildMap {
            referer?.takeIf { it.isNotBlank() }?.let { put("Referer", it) }
            cookies?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
            userAgent?.takeIf { it.isNotBlank() }?.let { put("User-Agent", it) }
        }
}

/**
 * Drop-in client for the in-app browser: finds the video, drops the ads, and
 * refuses navigations the page starts by itself.
 *
 * Pass a [delegate] to keep any behaviour the host screen already relies on.
 */
open class SniffingWebViewClient(
    private val sniffer: MediaSniffer,
    private val adBlocker: AdBlocker? = null,
    private val delegate: WebViewClient? = null
) : WebViewClient() {

    @Volatile
    private var currentUrl: String? = null

    override fun shouldInterceptRequest(
        view: WebView?,
        request: WebResourceRequest?
    ): WebResourceResponse? {
        // Blocking wins: a dropped ad must never be reported as a found video.
        adBlocker?.blockOrNull(request)?.let { return it }
        sniffer.inspect(request)
        return delegate?.shouldInterceptRequest(view, request)
    }

    override fun shouldOverrideUrlLoading(
        view: WebView?,
        request: WebResourceRequest?
    ): Boolean {
        if (adBlocker?.shouldBlockNavigation(request, currentUrl) == true) {
            // Swallow it. Returning true means "handled" — nothing loads.
            return true
        }
        return delegate?.shouldOverrideUrlLoading(view, request)
            ?: super.shouldOverrideUrlLoading(view, request)
    }

    override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
        super.onPageStarted(view, url, favicon)
        if (url != null) {
            currentUrl = url
            adBlocker?.onPageStarted(url)
            sniffer.onPageStarted(url, view?.settings?.userAgentString)
        }
        delegate?.onPageStarted(view, url, favicon)
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        if (url != null) currentUrl = url
        if (view != null) sniffer.onPageFinished(view)
        delegate?.onPageFinished(view, url)
    }
}

/**
 * Applies the settings the browser needs to behave: media detection on, and
 * every route a page uses to open something you did not ask for closed off.
 */
fun WebView.configureForMediaBrowsing() {
    settings.apply {
        javaScriptEnabled = true          // required: players are all JS
        domStorageEnabled = true
        mediaPlaybackRequiresUserGesture = true

        // Pop-up and new-window routes, all shut.
        javaScriptCanOpenWindowsAutomatically = false
        setSupportMultipleWindows(false)

        // Local file access is never needed to watch a video, and leaving it on
        // lets a hostile page read app-private files through file:// URLs.
        allowFileAccess = false
        allowContentAccess = false

        loadsImagesAutomatically = true
        useWideViewPort = true
        loadWithOverviewMode = true
    }
    // No JavaScript bridge is installed anywhere in this package: an untrusted
    // page gets no callable surface into the app.
}

