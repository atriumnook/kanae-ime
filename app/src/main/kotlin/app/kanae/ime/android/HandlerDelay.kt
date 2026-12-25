package app.kanae.ime.android

import android.os.Handler
import android.os.Looper
import app.kanae.ime.Delay

internal class HandlerDelay : Delay {
    private val handler = Handler(Looper.getMainLooper())

    override fun start(ms: Long, block: () -> Unit) {
        cancel()
        handler.postDelayed(block, ms)
    }

    override fun cancel() = handler.removeCallbacksAndMessages(null)
}
