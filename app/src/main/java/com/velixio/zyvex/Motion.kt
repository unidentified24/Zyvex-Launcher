package com.velixio.zyvex

import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator

/** Small press-down animation. Never consumes the touch, so clicks and long presses still work. */
internal fun View.pressFeedback(): View {
    setOnTouchListener { view, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> view.animate().setStartDelay(0).scaleX(.94f).scaleY(.94f)
                .setInterpolator(DecelerateInterpolator()).setDuration(90).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().setStartDelay(0).scaleX(1f).scaleY(1f)
                .setInterpolator(OvershootInterpolator(2.2f)).setDuration(180).start()
        }
        false
    }
    return this
}

/** Children fade and rise in one after another. */
internal fun ViewGroup.staggerIn(startDelay: Long = 0, step: Long = 28, maxSteps: Int = 14) {
    val rise = 18f * resources.displayMetrics.density
    for (i in 0 until childCount) {
        val child = getChildAt(i)
        child.alpha = 0f
        child.translationY = rise
        child.animate().alpha(1f).translationY(0f)
            .setStartDelay(startDelay + step * minOf(i, maxSteps))
            .setDuration(260).setInterpolator(DecelerateInterpolator(1.6f)).start()
    }
}

/** A whole screen slides and fades in from an offset. */
internal fun View.enter(fromX: Float, fromY: Float) {
    alpha = 0f
    translationX = fromX
    translationY = fromY
    animate().alpha(1f).translationX(0f).translationY(0f).setStartDelay(0)
        .setDuration(240).setInterpolator(DecelerateInterpolator(1.8f)).start()
}
