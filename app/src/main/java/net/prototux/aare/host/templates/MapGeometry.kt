package net.prototux.aare.host.templates

/**
 * Pure geometry for SurfaceCallback.onVisibleAreaChanged: the largest axis-aligned rectangle of
 * the map left free by the floating cards and strips.
 */
internal object MapGeometry {
    /** A rectangle in pixels; [right]/[bottom] exclusive like android.graphics.Rect. */
    data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width get() = right - left
        val height get() = bottom - top
        val area get() = if (width <= 0f || height <= 0f) 0f else width * height

        fun intersect(o: Box): Box? {
            val l = maxOf(left, o.left)
            val t = maxOf(top, o.top)
            val r = minOf(right, o.right)
            val b = minOf(bottom, o.bottom)
            return if (r > l && b > t) Box(l, t, r, b) else null
        }
    }

    /** Which axis an obstacle trims the remaining map area along. */
    enum class CutAxis {
        /** Pick whichever of the four slices (left/right/above/below) has the largest area. */
        ANY,
        /** Trim horizontally (left or right): start-column cards and vertical end strips on wide screens. */
        HORIZONTAL,
        /** Trim vertically (above or below): horizontal strips and top/bottom cards on narrow screens. */
        VERTICAL,
    }

    data class Obstacle(val box: Box, val axis: CutAxis = CutAxis.ANY)

    /**
     * Greedy cut: for each obstacle (largest first) keep the biggest allowed slice of the
     * remaining area beside it. Edge-docked obstacles with an explicit [CutAxis] always trim along
     * that axis (so a short turn card in the start column trims the start edge instead of cutting
     * horizontally and leaving the map centered behind the card).
     */
    fun unobstructed(map: Box, obstacles: List<Box>): Box =
        unobstructedObstacles(map, obstacles.map { Obstacle(it) })

    fun unobstructedObstacles(map: Box, obstacles: List<Obstacle>): Box {
        var r = map
        val sorted = obstacles.mapNotNull { o -> o.box.intersect(map)?.let { Obstacle(it, o.axis) } }
            .sortedByDescending { it.box.area }
        for (o in sorted) {
            val i = o.box.intersect(r) ?: continue
            val horizontal = listOf(
                Box(i.right, r.top, r.right, r.bottom), // keep what is right of it
                Box(r.left, r.top, i.left, r.bottom), // left of it
            )
            val vertical = listOf(
                Box(r.left, i.bottom, r.right, r.bottom), // below it
                Box(r.left, r.top, r.right, i.top), // above it
            )
            val candidates = when (o.axis) {
                CutAxis.HORIZONTAL -> horizontal
                CutAxis.VERTICAL -> vertical
                CutAxis.ANY -> horizontal + vertical
            }
            r = candidates.maxBy { it.area }
        }
        return r
    }
}
