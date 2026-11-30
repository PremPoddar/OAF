package com.prempoddar.oaf.pdf

import kotlin.math.max
import kotlin.math.min

/** A rectangle on the page as shown, from 0 to 1 across and down (origin top-left). */
data class Box(val l: Float, val t: Float, val r: Float, val b: Float) {
    val width get() = r - l
    val height get() = b - t
    val cx get() = (l + r) / 2
    val cy get() = (t + b) / 2
    fun contains(x: Float, y: Float, slop: Float = 0f) = x >= l - slop && x <= r + slop && y >= t - slop && y <= b + slop
    fun union(o: Box) = Box(min(l, o.l), min(t, o.t), max(r, o.r), max(b, o.b))
    fun intersects(o: Box) = l < o.r && o.l < r && t < o.b && o.t < b

    companion object {
        fun of(x1: Float, y1: Float, x2: Float, y2: Float) = Box(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2))
    }
}

/**
 * Converts between the engine's page points (origin at the displayed page's top-left, y down,
 * after `/Rotate`) and the 0–1 normalised display box OAF's UI uses.
 */
object PageGeom {
    /** The engine's [x0, y0, x1, y1] rectangle as a display box. */
    fun boxOf(rect: List<Float>, width: Float, height: Float): Box = Box.of(
        rect.getOrElse(0) { 0f } / width,
        rect.getOrElse(1) { 0f } / height,
        rect.getOrElse(2) { 0f } / width,
        rect.getOrElse(3) { 0f } / height,
    )

    /** A display box as the engine's [x0, y0, x1, y1] rectangle in points. */
    fun rect(b: Box, width: Float, height: Float): List<Float> = listOf(
        b.l * width, b.t * height, b.r * width, b.b * height,
    )

    /** A display point as the engine's [x, y] point in page points. */
    fun pt(x: Float, y: Float, width: Float, height: Float): List<Float> = listOf(x * width, y * height)
}