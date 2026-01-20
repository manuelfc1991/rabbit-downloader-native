package com.rabbit.downloader.util

class PolicyValidator {
    companion object {
        private val RESTRICTED_DOMAINS = listOf(
            "youtube.com",
            "youtu.be",
            "googlevideo.com"
        )

        fun isRestricted(url: String): Boolean {
            if (!com.rabbit.downloader.BuildConfig.ENABLE_POLICY_FILTER) return false
            val lowerUrl = url.lowercase()
            return RESTRICTED_DOMAINS.any { domain -> lowerUrl.contains(domain) }
        }

        fun getRestrictedMessage(): String {
            return "Downloading from this platform is not supported to comply with Google Play Store policies."
        }
    }
}
