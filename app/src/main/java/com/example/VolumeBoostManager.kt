package com.example

import android.media.audiofx.LoudnessEnhancer
import android.webkit.WebView

class VolumeBoostManager {

    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var currentBoostPercent: Int = 100

    fun initLoudnessEnhancer(audioSessionId: Int = 0) {
        if (loudnessEnhancer != null) return
        try {
            loudnessEnhancer = LoudnessEnhancer(audioSessionId).apply {
                enabled = false
            }
        } catch (_: Throwable) {
            loudnessEnhancer = null
        }
    }

    fun applyBoost(webView: WebView?, percent: Int) {
        val clamped = percent.coerceIn(0, 200)
        currentBoostPercent = clamped

        // 1. Apply Web Audio API GainNode + DynamicsCompressor inside WebView
        webView?.post {
            webView.evaluateJavascript(
                "if (window.__spSetVolumeBoost) { window.__spSetVolumeBoost($clamped); }",
                null
            )
        }

        // 2. Apply native Android LoudnessEnhancer fallback for boost above 100%
        try {
            if (loudnessEnhancer == null) {
                initLoudnessEnhancer(0)
            }
            val enhancer = loudnessEnhancer
            if (enhancer != null) {
                if (clamped > 100) {
                    val gainMillibels = ((clamped - 100) * 15).coerceIn(0, 1500)
                    enhancer.setTargetGain(gainMillibels)
                    enhancer.enabled = true
                } else {
                    enhancer.setTargetGain(0)
                    enhancer.enabled = false
                }
            }
        } catch (_: Throwable) {
            // Device audio HAL may disallow session 0 LoudnessEnhancer; GainNode remains active
        }
    }

    fun getCurrentBoostPercent(): Int = currentBoostPercent

    fun release() {
        try {
            loudnessEnhancer?.enabled = false
            loudnessEnhancer?.release()
        } catch (_: Throwable) {
        } finally {
            loudnessEnhancer = null
        }
    }
}
