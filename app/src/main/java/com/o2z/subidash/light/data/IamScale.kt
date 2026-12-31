package com.o2z.subidash.light.data

import androidx.compose.runtime.mutableStateOf

/** Presentation only. Guard, recorded history, raw sensor values and diagnostic rules all use fractions. */
object IamScale {
    private val use16 = mutableStateOf(false)
    var sixteen: Boolean
        get() = use16.value
        set(value) { use16.value = value }
    val top get() = if (sixteen) 16f else 1f
    val range get() = if (sixteen) "0–16" else "0–1"
    val label get() = "IAM $range"
    fun text(value: Number, decimals: Int = 2) = "%.${decimals}f".format(value.toDouble() * top)
}
