package com.o2z.subidash.light.data

/**
 * What the record button of the «Лог» screen says about this run: the file is written as the engine runs ([AUTO]),
 * held with the file left open ([PAUSED]), or closed until the driver starts again ([STOPPED]). Back to [AUTO] when
 * the engine stops, so the next drive is recorded as usual.
 */
enum class LogCtl { AUTO, PAUSED, STOPPED }
