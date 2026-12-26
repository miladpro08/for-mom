package com.formom.app.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.util.Log

/**
 * Reads only visible text nodes from the YouTube app's caption area.
 * The user must explicitly enable this accessibility service and turn YouTube captions on.
 */
class YoutubeCaptionAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var pending = ""
    private var lastSent = ""
    private val sendStable = Runnable {
        val text = pending.trim()
        if (text.isNotEmpty() && text != lastSent) {
            lastSent = text
            YoutubeCaptionDubbingService.submitCaption(this, text)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.packageName?.toString() != YOUTUBE_PACKAGE) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        val root = rootInActiveWindow ?: return
        val candidate = try { findCaptionText(root) } finally { root.recycle() }
        if (candidate.isBlank() || candidate == pending) return
        pending = candidate
        handler.removeCallbacks(sendStable)
        // Caption renderers often emit several accessibility events per phrase.
        handler.postDelayed(sendStable, STABILITY_MS)
    }

    private fun findCaptionText(root: AccessibilityNodeInfo): String {
        val screenHeight = resources.displayMetrics.heightPixels
        val candidates = ArrayList<Pair<Int, String>>()
        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > 24) return
            val raw = node.text?.toString()?.trim().orEmpty()
            if (raw.isNotEmpty() && raw.length in 3..220 && !isUiLabel(raw)) {
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                val id = node.viewIdResourceName.orEmpty().lowercase()
                val captionId = id.contains("caption") || id.contains("subtitle")
                val inCaptionZone = bounds.top >= screenHeight * 0.52
                if (captionId || inCaptionZone) {
                    val score = (if (captionId) 1000 else 0) + bounds.top
                    candidates.add(score to raw)
                }
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                try { visit(child, depth + 1) } finally { child.recycle() }
            }
        }
        visit(root, 0)
        if (candidates.isEmpty()) return ""
        val captionNamed = candidates.filter { it.first >= 1000 }
        val selected = if (captionNamed.isNotEmpty()) captionNamed else candidates
        return selected.sortedBy { it.first }.map { it.second }.distinct().joinToString(" ")
            .replace(Regex("\\s+"), " ").trim()
    }

    private fun isUiLabel(value: String): Boolean {
        val s = value.lowercase().trim()
        return s in setOf("play", "pause", "settings", "more options", "captions", "subtitles",
            "next", "previous", "skip ads", "subscribe", "like", "dislike", "share",
            "search", "home", "shorts", "library", "cast", "fullscreen")
    }

    override fun onInterrupt() {
        handler.removeCallbacks(sendStable)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        private const val YOUTUBE_PACKAGE = "com.google.android.youtube"
        private const val STABILITY_MS = 450L
        private const val TAG = "YouTubeCaptionAccess"
    }
}
