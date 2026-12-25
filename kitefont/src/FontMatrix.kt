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
    return g.takeUnless { same }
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
