package com.cerniera.schedario

import android.view.View
import android.view.ViewConfiguration

/**
 * A finger held still. When the phone falls behind, the timer can come round before the finger's own moves have
 * been read, and a swipe would be taken for a hold. So once the time is up, two frames are let by for any move
 * still waiting; only if none came was it really a hold.
 */
class Hold(private val v: View, private val then: () -> Unit) : Runnable {
    private var frames = 0
    fun start() { stop(); frames = 0; v.postDelayed(this, ViewConfiguration.getLongPressTimeout() - 32L) }
    fun stop() { v.removeCallbacks(this) }
    override fun run() { if (frames++ < 2) v.postOnAnimation(this) else then() }
}
