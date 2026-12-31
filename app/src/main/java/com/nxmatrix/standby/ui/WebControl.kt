package com.nxmatrix.standby.ui

import android.webkit.WebView
import com.nxmatrix.standby.logic.WebAction

/** Scroll the visible document only. No DOM or JavaScript access for the model. */
class WebControl {
    private var view: WebView? = null
    private var pending: WebAction? = null
    private var ready = false
    private val tick = object : Runnable {
        override fun run() {
            val page = view ?: return
            if (!page.isShown || !page.canScrollVertically(1)) return
            page.scrollBy(0, (page.resources.displayMetrics.density * 1.5f).toInt().coerceAtLeast(1))
            page.postDelayed(this, 32)
        }
    }

    fun attach(page: WebView) {
        view = page
        ready = false
    }
    fun loaded(page: WebView) {
        if (page !== view) return
        ready = true
        pending?.let { perform(it) }
    }
    fun detach(page: WebView) {
        page.removeCallbacks(tick)
        if (page === view) {
            view = null
            ready = false
            pending = null
        }
    }
    fun perform(action: WebAction): String {
        val page = view
        page?.removeCallbacks(tick)
        pending = null
        if (action == WebAction.STOP) return "Scrolling stopped"
        if (page == null || !ready) {
            pending = action
            return "Waiting for the page to load"
        }
        return when (action) {
            WebAction.AUTO -> { page.post(tick); "Auto scroll requested" }
            WebAction.UP, WebAction.TOP -> if (page.pageUp(action == WebAction.TOP)) "Scrolled up" else "At top"
            else -> if (page.pageDown(action == WebAction.BOTTOM)) "Scrolled down" else "At bottom"
        }
    }
}
