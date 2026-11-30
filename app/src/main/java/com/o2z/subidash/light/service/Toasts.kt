package com.o2z.subidash.light.service

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow

/** A short message over every screen (see ui.AppToast): what a music service answered, a track that can't play. */
object Toasts {
    val current = MutableStateFlow<Pair<Long, String>?>(null)

    fun show(text: String) { current.value = SystemClock.elapsedRealtime() to text }
}
