package com.saintorphan.switchboard

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Tabbed live-log viewer. Each tab = one active LogStreamManager stream.
 * Tap a tab to switch the visible buffer. The "Stop stream" button kills
 * the active tab's stream.
 */
class LogsActivity : Activity() {
    companion object {
        const val EXTRA_FOCUS_SERVICE_ID = "focus_service_id"
    }

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var tabBar: LinearLayout
    private lateinit var emptyHint: TextView
    private lateinit var logText: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var btnClose: Button

    private var activeServiceId: String? = null
    private var unsubscribe: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_logs)
        tabBar = findViewById(R.id.tab_bar)
        emptyHint = findViewById(R.id.empty_hint)
        logText = findViewById(R.id.log_text)
        logScroll = findViewById(R.id.log_scroll)
        btnClose = findViewById(R.id.btn_close_stream)

        btnClose.setOnClickListener {
            val id = activeServiceId ?: return@setOnClickListener
            LogStreamManager.stop(id)
            renderTabs()
        }

        val focus = intent.getStringExtra(EXTRA_FOCUS_SERVICE_ID)
        renderTabs(preferId = focus)
    }

    override fun onResume() {
        super.onResume()
        renderTabs(preferId = activeServiceId)
    }

    override fun onPause() {
        super.onPause()
        unsubscribe?.invoke()
        unsubscribe = null
    }

    private fun renderTabs(preferId: String? = null) {
        val streams = LogStreamManager.activeStreams()
        tabBar.removeAllViews()

        if (streams.isEmpty()) {
            emptyHint.visibility = View.VISIBLE
            logScroll.visibility = View.GONE
            btnClose.visibility = View.GONE
            activeServiceId = null
            unsubscribe?.invoke()
            unsubscribe = null
            return
        }

        emptyHint.visibility = View.GONE
        logScroll.visibility = View.VISIBLE
        btnClose.visibility = View.VISIBLE

        val targetId = when {
            preferId != null && streams.any { it.serviceId == preferId } -> preferId
            activeServiceId != null && streams.any { it.serviceId == activeServiceId } -> activeServiceId!!
            else -> streams.first().serviceId
        }

        streams.forEach { cfg ->
            val b = Button(this)
            b.text = cfg.displayName + if (cfg.serviceId == targetId) "  •" else ""
            b.setOnClickListener { switchTo(cfg.serviceId) }
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.marginEnd = dp(4)
            b.layoutParams = lp
            tabBar.addView(b)
        }
        switchTo(targetId)
    }

    private fun switchTo(serviceId: String) {
        unsubscribe?.invoke()
        activeServiceId = serviceId
        logText.text = LogStreamManager.snapshot(serviceId)
        scrollToBottom()
        unsubscribe = LogStreamManager.subscribe(serviceId) { updatedBuffer ->
            ui.post {
                if (activeServiceId == serviceId) {
                    logText.text = updatedBuffer
                    scrollToBottom()
                }
            }
        }
        renderTabHighlight(serviceId)
    }

    private fun renderTabHighlight(serviceId: String) {
        val streams = LogStreamManager.activeStreams()
        for (i in 0 until tabBar.childCount) {
            val b = tabBar.getChildAt(i) as? Button ?: continue
            val cfg = streams.getOrNull(i) ?: continue
            b.text = cfg.displayName + if (cfg.serviceId == serviceId) "  •" else ""
        }
    }

    private fun scrollToBottom() {
        logScroll.post { logScroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
}
