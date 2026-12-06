package com.example.hotstarsuboverlay

import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView

class SubtitleSyncService : NotificationListenerService() {

    private var windowManager: WindowManager? = null
    private var subtitleView: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var mediaSessionManager: MediaSessionManager? = null
    private var hotstarController: MediaController? = null

    private val handler = Handler(Looper.getMainLooper())
    private val hotstarPackages = setOf(
        "in.startv.hotstar",
        "in.startv.hotstar.dplus",
        "in.startv.hotstaronly"
    )

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        attachToHotstar(controllers)
    }

    private val mediaCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            updateSubtitleText()
        }
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            updateOverlayLayout()
            updateSubtitleText()
            handler.postDelayed(this, 100L) // Refresh 10 times per second
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        setupOverlay()
        mediaSessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val component = ComponentName(this, SubtitleSyncService::class.java)

        try {
            mediaSessionManager?.addOnActiveSessionsChangedListener(sessionsListener, component)
            attachToHotstar(mediaSessionManager?.getActiveSessions(component))
        } catch (e: SecurityException) {
            SubtitleRepository.onStatusChanged?.invoke("Notification Access permission missing")
        }

        handler.post(tickRunnable)
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        handler.removeCallbacks(tickRunnable)
        mediaSessionManager?.removeOnActiveSessionsChangedListener(sessionsListener)
        hotstarController?.unregisterCallback(mediaCallback)
        removeOverlay()
    }

    private fun attachToHotstar(controllers: List<MediaController>?) {
        val target = controllers?.firstOrNull { it.packageName in hotstarPackages }
        if (target?.sessionToken != hotstarController?.sessionToken) {
            hotstarController?.unregisterCallback(mediaCallback)
            hotstarController = target
            hotstarController?.registerCallback(mediaCallback)
        }
        val status = if (hotstarController != null) "Connected to JioHotstar" else "Waiting for JioHotstar playback..."
        SubtitleRepository.onStatusChanged?.invoke(status)
    }

    private fun setupOverlay() {
        if (!Settings.canDrawOverlays(this) || subtitleView != null) return

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        subtitleView = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#99000000")) // Semi-transparent black box
            setPadding(24, 10, 24, 10)
            visibility = View.GONE
        }

        layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dpToPx(SubtitleRepository.bottomMarginDp)
        }

        windowManager?.addView(subtitleView, layoutParams)
    }

    private fun updateOverlayLayout() {
        if (subtitleView == null && Settings.canDrawOverlays(this)) {
            setupOverlay()
        }
        val view = subtitleView ?: return
        val params = layoutParams ?: return
        val newY = dpToPx(SubtitleRepository.bottomMarginDp)
        if (params.y != newY) {
            params.y = newY
            windowManager?.updateViewLayout(view, params)
        }
    }

    private fun updateSubtitleText() {
        val view = subtitleView ?: return
        if (!SubtitleRepository.isOverlayEnabled || SubtitleRepository.cues.isEmpty()) {
            view.visibility = View.GONE
            return
        }

        val state = hotstarController?.playbackState
        if (state == null || state.state == PlaybackState.STATE_NONE || state.state == PlaybackState.STATE_STOPPED) {
            view.visibility = View.GONE
            return
        }

        // Calculate exact current playback millisecond (handles play, pause, and 10s skips)
        val elapsedSinceUpdate = if (state.state == PlaybackState.STATE_PLAYING) {
            ((SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * state.playbackSpeed).toLong()
        } else {
            0L
        }
        val currentPositionMs = state.position + elapsedSinceUpdate + SubtitleRepository.timeOffsetMs

        val activeCue = SubtitleRepository.cues.firstOrNull {
            currentPositionMs in it.startMs..it.endMs
        }

        if (activeCue != null) {
            view.text = activeCue.text
            view.visibility = View.VISIBLE
        } else {
            view.visibility = View.GONE
        }
    }

    private fun removeOverlay() {
        subtitleView?.let { windowManager?.removeView(it) }
        subtitleView = null
    }

    private fun dpToPx(dp: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp.toFloat(),
            resources.displayMetrics
        ).toInt()
    }
}
