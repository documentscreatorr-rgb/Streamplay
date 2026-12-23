package com.example

import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger

class AdBlocker(private val prefs: PrefsManager) {

    private val sessionBlockedCount = AtomicInteger(0)

    @Volatile
    private var lastRawRules: String = ""

    @Volatile
    private var compiledCustomRules: List<Regex> = emptyList()

    private val blockedHosts = setOf(
        "doubleclick.net",
        "stats.g.doubleclick.net",
        "ad.doubleclick.net",
        "m.doubleclick.net",
        "static.doubleclick.net",
        "googleads.g.doubleclick.net",
        "pubads.g.doubleclick.net",
        "googlesyndication.com",
        "pagead2.googlesyndication.com",
        "tpc.googlesyndication.com",
        "googleadservices.com",
        "www.googleadservices.com",
        "adservice.google.com",
        "google-analytics.com",
        "www.google-analytics.com",
        "ssl.google-analytics.com",
        "googletagmanager.com",
        "www.googletagmanager.com",
        "ads.youtube.com",
        "s0.2mdn.net",
        "adclick.g.doubleclick.net",
        "fundingchoicesmessages.google.com"
    )

    private val blockedUrlPatterns = listOf(
        Regex("""^https?://[^/]*doubleclick\.net/.*""", RegexOption.IGNORE_CASE),
        Regex("""^https?://[^/]*googlesyndication\.com/.*""", RegexOption.IGNORE_CASE),
        Regex("""^https?://[^/]*googleadservices\.com/.*""", RegexOption.IGNORE_CASE),
        Regex("""^https?://adservice\.google\.[^/]+/.*""", RegexOption.IGNORE_CASE),
        Regex("""^https?://[^/]*youtube\.com/pagead/.*""", RegexOption.IGNORE_CASE),
        Regex("""^https?://[^/]*youtube\.com/ptracking.*""", RegexOption.IGNORE_CASE),
        Regex("""^https?://[^/]*youtube\.com/api/stats/ads.*""", RegexOption.IGNORE_CASE),
        Regex("""^https?://[^/]*youtube\.com/api/stats/atr.*""", RegexOption.IGNORE_CASE),
        Regex("""^https?://[^/]*youtube\.com/get_midroll_info.*""", RegexOption.IGNORE_CASE),
        Regex("""^https?://[^/]*youtube\.com/youtubei/v1/log_event.*""", RegexOption.IGNORE_CASE),
        Regex("""^https?://[^/]*youtube\.com/pcs/activeview.*""", RegexOption.IGNORE_CASE),
        Regex("""^https?://[^/]*youtube\.com/error_204\?.*""", RegexOption.IGNORE_CASE),
        Regex("""^https?://play\.google\.com/log.*""", RegexOption.IGNORE_CASE),
        Regex("""^https?://[^/]*googlevideo\.com/videoplayback.*[?&](oad|ctier=L|adformat)=.*""", RegexOption.IGNORE_CASE),
        Regex("""^https?://[^/]+/.*[?&](ad_type|ad_block|adformat|adunit)=.*""", RegexOption.IGNORE_CASE)
    )

    fun getSessionBlockedCount(): Int = sessionBlockedCount.get()

    fun shouldBlock(url: String): Boolean {
        if (!prefs.adBlockEnabled) return false
        if (url.isBlank() || url.startsWith("data:") || url.startsWith("blob:")) return false

        val uri = try {
            Uri.parse(url)
        } catch (_: Exception) {
            return false
        }

        val host = uri.host?.lowercase() ?: return false

        // Never block Google Account auth or core YouTube page/thumbnail hosts
        if (host == "accounts.google.com" || host.endsWith(".ytimg.com") || host == "i.ytimg.com") {
            return false
        }

        if (blockedHosts.any { host == it || host.endsWith(".$it") }) {
            recordBlock()
            return true
        }

        if (blockedUrlPatterns.any { it.containsMatchIn(url) }) {
            recordBlock()
            return true
        }

        val customRules = getCustomRules()
        if (customRules.any { it.containsMatchIn(url) || it.containsMatchIn(host) }) {
            recordBlock()
            return true
        }

        return false
    }

    private fun recordBlock() {
        sessionBlockedCount.incrementAndGet()
        prefs.incrementBlockedAdsCount()
    }

    private fun getCustomRules(): List<Regex> {
        val raw = prefs.customBlockRules
        if (raw == lastRawRules) return compiledCustomRules

        val compiled = raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line ->
                try {
                    if (line.startsWith("/") && line.endsWith("/") && line.length > 2) {
                        Regex(line.substring(1, line.length - 1), RegexOption.IGNORE_CASE)
                    } else {
                        Regex(Regex.escape(line), RegexOption.IGNORE_CASE)
                    }
                } catch (_: Exception) {
                    null
                }
            }
            .toList()

        lastRawRules = raw
        compiledCustomRules = compiled
        return compiled
    }

    fun emptyResponse(): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            204,
            "No Content",
            mapOf("Access-Control-Allow-Origin" to "*"),
            ByteArrayInputStream(ByteArray(0))
        )
    }
}
