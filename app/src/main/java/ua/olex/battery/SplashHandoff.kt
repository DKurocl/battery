package ua.olex.battery

import android.animation.ValueAnimator
import android.app.Activity
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.PathInterpolator
import android.window.SplashScreenView

object SplashHandoff {
    private const val MAX_HOLD_MS = 700L
    private val decelerate = PathInterpolator(0.05f, 0.7f, 0.1f, 1f) // emphasized decelerate

    fun install(activity: Activity, ready: () -> Boolean) {
        val launched = SystemClock.uptimeMillis()
        val content = activity.findViewById<View>(android.R.id.content)
        // Hold the first frame until Home can draw itself, or the time is up.
        content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (ready() || SystemClock.uptimeMillis() - launched > MAX_HOLD_MS) {
                    content.viewTreeObserver.removeOnPreDrawListener(this)
                    return true
                }
                content.postOnAnimation { content.invalidate() } // look again next frame
                return false
            }
        })
        activity.splashScreen.setOnExitAnimationListener { splash ->
            if (!ValueAnimator.areAnimatorsEnabled()) { splash.remove(); return@setOnExitAnimationListener }
            // Let the mark's own animation end before the exit starts.
            val start = splash.iconAnimationStart?.toEpochMilli()
            val length = splash.iconAnimationDuration?.toMillis() ?: 0L
            val left = if (start == null) 0L else (start + length - System.currentTimeMillis()).coerceIn(0L, 400L)
            splash.postDelayed({ handOver(splash, content) }, left)
        }
    }

    private fun handOver(splash: SplashScreenView, content: View) {
        splash.iconView?.animate()?.apply {
            scaleX(0.92f)
            scaleY(0.92f)
            alpha(0f)
            duration = 130
            start()
        }
        splash.animate().alpha(0f).setDuration(160).withEndAction { splash.remove() }.start()
        content.alpha = 0f
        content.translationY = 16f * content.resources.displayMetrics.density
        content.animate().alpha(1f).translationY(0f).setInterpolator(decelerate)
            .setStartDelay(110).setDuration(270).start()
    }
}
