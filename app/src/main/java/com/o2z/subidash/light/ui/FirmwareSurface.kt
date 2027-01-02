package com.o2z.subidash.light.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.o2z.subidash.light.rom.RomPart
import com.o2z.subidash.light.rom.RomSheet
import kg.forester.sg.rom.RomSurface

@Composable
internal fun FirmwareSurface(page: RomSheet, pick: FirmwarePick?, select: (Int) -> Unit) {
    val info = page.view.info
    val surface = remember(page) {
        val values = page.fields.getValue(RomPart.CELLS).values!!
        // Keep heat normalization finite even if the distance between two finite extremes overflows.
        val safe = if ((values.max() - values.min()).isFinite()) values else DoubleArray(values.size) { values[it] / 2 }
        RomSurface(info.cols, info.rows, safe)
    }
    var look by remember { mutableStateOf(RomSurface.Look()) }
    val onSelect by rememberUpdatedState(select)
    val dense = surface.heat.size > 4096
    val order = remember(surface, look.turn) { if (dense) emptyList() else surface.order(look) }
    Canvas(Modifier.fillMaxSize().background(C.Card)
        .pointerInput(surface) {
            detectDragGestures { event, delta ->
                event.consume()
                look = look.drawn(delta.x / density, delta.y / density)
            }
        }
        .pointerInput(surface) {
            detectTapGestures { tap ->
                val points = surface.spots(look, size.width.toFloat(), size.height.toFloat())
                surface.at(points, tap.x, tap.y, 20.dp.toPx())?.let(onSelect)
            }
        }) {
        val points = surface.spots(look, size.width, size.height)
        fun point(i: Int) = Offset(points.x[i], points.y[i])
        val edge = C.Text.copy(alpha = .42f)
        val low = C.Violet
        val high = C.Orange
        // Keep all points selectable on dense grids, without sorting tens of thousands of faces per frame.
        if (dense) {
            for (i in surface.heat.indices) {
                val ink = lerp(low, high, surface.heat[i])
                if (i % info.cols != 0) drawLine(ink, point(i - 1), point(i))
                if (i >= info.cols) drawLine(ink, point(i - info.cols), point(i))
            }
        } else {
            val path = Path()
            for (i in order) {
                val j = i + info.cols
                path.reset()
                path.moveTo(points.x[i], points.y[i])
                path.lineTo(points.x[i + 1], points.y[i + 1])
                path.lineTo(points.x[j + 1], points.y[j + 1])
                path.lineTo(points.x[j], points.y[j])
                path.close()
                val heat = surface.heat
                drawPath(path, lerp(low, high, (heat[i] + heat[i + 1] + heat[j] + heat[j + 1]) / 4f))
                drawPath(path, edge, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
            }
        }
        if (pick?.part == RomPart.CELLS) for (i in surface.heat.indices) {
            if (pick.contains(i, info.cols)) {
                drawCircle(C.Card, 6.dp.toPx(), point(i))
                drawCircle(C.Text, 4.dp.toPx(), point(i))
            }
        }
    }
}
