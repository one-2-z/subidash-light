package com.o2z.subidash.light.ui

import android.graphics.Bitmap

/** [text] as a black on white QR code bitmap, [size] px square; null if it could not be made. */
internal fun qrBitmap(text: String, size: Int): Bitmap? = runCatching {
    val m = com.google.zxing.qrcode.QRCodeWriter().encode(
        text, com.google.zxing.BarcodeFormat.QR_CODE, size, size, mapOf(com.google.zxing.EncodeHintType.MARGIN to 0),
    )
    val px = IntArray(size * size) { i -> if (m[i % size, i / size]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
}.getOrNull()
