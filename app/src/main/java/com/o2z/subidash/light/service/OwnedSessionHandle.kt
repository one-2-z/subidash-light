package com.o2z.subidash.light.service

/** An older session may clear a shared handle only while both its handle and owner still match by identity. */
internal fun <T : Any, O : Any> ownsSessionHandle(
    current: T?,
    currentOwner: O?,
    expected: T,
    expectedOwner: O,
): Boolean = current === expected && currentOwner === expectedOwner
