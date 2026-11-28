package com.xm.zidonghua.feature.smart.debugging.ui.dialog.live.conditiontry

import android.graphics.Point
import android.graphics.Rect
import android.util.Size

/** Prefer the saved position, then the nearest position with the least overlap with selected pixels. */
internal fun previewMenuPosition(saved: Point, menu: Size, safe: Rect, target: Rect): Point {
    val maxX = (safe.right - menu.width).coerceAtLeast(safe.left)
    val maxY = (safe.bottom - menu.height).coerceAtLeast(safe.top)
    val xs = listOf(saved.x, safe.left, maxX, target.left - menu.width, target.right)
    val ys = listOf(saved.y, safe.top, maxY, target.top - menu.height, target.bottom)
    return xs.flatMap { x -> ys.map { y -> Point(x.coerceIn(safe.left, maxX), y.coerceIn(safe.top, maxY)) } }
        .minWith(compareBy<Point> {
            val bounds = Rect(it.x, it.y, it.x + menu.width, it.y + menu.height)
            if (bounds.intersect(target)) bounds.width().toLong() * bounds.height() else 0L
        }.thenBy { kotlin.math.abs(it.x.toLong() - saved.x) + kotlin.math.abs(it.y.toLong() - saved.y) })
}
