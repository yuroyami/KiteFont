package io.github.yuroyami.kitefont

import io.github.yuroyami.kitecanvas.vector.KiteMatrix
import io.github.yuroyami.kitecanvas.vector.KitePath
import kotlin.math.abs

/**
 * A Type 1 or CFF `FontMatrix` from its six numbers, or null when it is absent or
 * unusable: fewer than six numbers, a number that is not finite, or no area.
 * A null matrix means the default, `[0.001 0 0 0.001 0 0]`.
 */
internal fun fontMatrixOf(values: List<Double>?): KiteMatrix? {
    if (values == null || values.size < 6) return null
    if (values.take(6).any { !it.isFinite() }) return null
    val m = KiteMatrix(values[0], values[1], values[2], values[3], values[4], values[5])
    return m.takeIf { it.a * it.d - it.b * it.c != 0.0 }
}

/**
 * The map from the units of a FontDict to [unitsPerEm] units an em, or null when they are the
 * same. Fonts write their matrix with few digits, so a difference below a ten thousandth counts as none.
 */
internal fun unitMatrix(fontMatrix: KiteMatrix?, unitsPerEm: Int): KiteMatrix? {
    val m = fontMatrix ?: return null
    val u = unitsPerEm.toDouble()
    val g = KiteMatrix(m.a * u, m.b * u, m.c * u, m.d * u, m.e * u, m.f * u)
    val same = abs(g.a - 1) < 1e-4 && abs(g.d - 1) < 1e-4 && abs(g.b) < 1e-4 && abs(g.c) < 1e-4 && abs(g.e) < 1e-2 && abs(g.f) < 1e-2
    // Numbers near the limits of a Double can overflow here.
    return g.takeUnless { same || !(g.a + g.b + g.c + g.d + g.e + g.f).isFinite() }
}

/** This path with every point mapped through [m]. */
internal fun KitePath.mappedBy(m: KiteMatrix): KitePath = KitePath(
    segments.map { s ->
        when (s) {
            is KitePath.Segment.MoveTo -> KitePath.Segment.MoveTo(m.transformX(s.x, s.y), m.transformY(s.x, s.y))
            is KitePath.Segment.LineTo -> KitePath.Segment.LineTo(m.transformX(s.x, s.y), m.transformY(s.x, s.y))
            is KitePath.Segment.CurveTo -> KitePath.Segment.CurveTo(
                m.transformX(s.x1, s.y1), m.transformY(s.x1, s.y1),
                m.transformX(s.x2, s.y2), m.transformY(s.x2, s.y2),
                m.transformX(s.x3, s.y3), m.transformY(s.x3, s.y3),
            )
            is KitePath.Segment.QuadTo -> KitePath.Segment.QuadTo(
                m.transformX(s.x1, s.y1), m.transformY(s.x1, s.y1),
                m.transformX(s.x2, s.y2), m.transformY(s.x2, s.y2),
            )
            KitePath.Segment.Close -> s
        }
    },
)

/**
 * Twice the area inside the lines between the points of this path. Its sign tells the way that the outer contours turn, as the
 * holes in them turn the other way and are smaller.
 */
internal fun KitePath.turn(): Double {
    var sum = 0.0
    var startX = 0.0; var startY = 0.0; var x = 0.0; var y = 0.0
    fun line(toX: Double, toY: Double) { sum += x * toY - toX * y; x = toX; y = toY }
    for (s in segments) when (s) {
        is KitePath.Segment.MoveTo -> { line(startX, startY); startX = s.x; startY = s.y; x = s.x; y = s.y }
        is KitePath.Segment.LineTo -> line(s.x, s.y)
        is KitePath.Segment.QuadTo -> { line(s.x1, s.y1); line(s.x2, s.y2) }
        is KitePath.Segment.CurveTo -> { line(s.x1, s.y1); line(s.x2, s.y2); line(s.x3, s.y3) }
        KitePath.Segment.Close -> line(startX, startY)
    }
    line(startX, startY)
    return sum
}

/** This path with every contour drawn the other way round, which turns its winding numbers into their negatives. */
internal fun KitePath.reversed(): KitePath {
    val out = ArrayList<KitePath.Segment>(segments.size)
    // The segments of a contour after its first point, each with the point where it starts.
    val contour = ArrayList<Triple<KitePath.Segment, Double, Double>>()
    var x = 0.0
    var y = 0.0
    fun flush(close: Boolean) {
        if (contour.isNotEmpty()) out += KitePath.Segment.MoveTo(x, y)
        for ((s, fromX, fromY) in contour.asReversed()) out += when (s) {
            is KitePath.Segment.QuadTo -> KitePath.Segment.QuadTo(s.x1, s.y1, fromX, fromY)
            is KitePath.Segment.CurveTo -> KitePath.Segment.CurveTo(s.x2, s.y2, s.x1, s.y1, fromX, fromY)
            else -> KitePath.Segment.LineTo(fromX, fromY)
        }
        if (close && contour.isNotEmpty()) out += KitePath.Segment.Close
        contour.clear()
    }
    for (s in segments) {
        if (s is KitePath.Segment.MoveTo) flush(close = false)
        if (s == KitePath.Segment.Close) { flush(close = true); continue }
        if (s !is KitePath.Segment.MoveTo) contour += Triple(s, x, y)
        when (s) {
            is KitePath.Segment.MoveTo -> { x = s.x; y = s.y }
            is KitePath.Segment.LineTo -> { x = s.x; y = s.y }
            is KitePath.Segment.QuadTo -> { x = s.x2; y = s.y2 }
            is KitePath.Segment.CurveTo -> { x = s.x3; y = s.y3 }
            KitePath.Segment.Close -> {}
        }
    }
    flush(close = false)
    return KitePath(out)
}
