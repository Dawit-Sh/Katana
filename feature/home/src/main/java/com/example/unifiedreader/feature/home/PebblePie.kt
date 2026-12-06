package com.example.unifiedreader.feature.home

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** One kind on the pie: its real share of the space (the label), and what the legend says about it. */
data class PebbleSlice(val name: String, val share: Double, val bytes: Long, val count: Long, val detail: String)

/** How the pie came out: the board's pebble, the pebble without its calibration and cap side, or plain wedges. */
enum class PebbleMode { Pebble, PebblePlain, Wedges }

data class PebblePiece(val slice: PebbleSlice, val shape: PebbleShape)

data class PebblePieLayout(val pieces: List<PebblePiece>, val mode: PebbleMode)

/**
 * What fills the desk's books folder, drawn as the board's pebble pie, with the plan's robustness rules: kinds big
 * to small, top three and Other; areas follow the shares eased (share^0.8, the smallest at least 11.5%) while the
 * labels keep the real percent. Every piece must come out non-empty, the drawn areas in the data's order and no two
 * pieces closer than the gap; if not, the pebble again without its calibration or cap side; if still not, plain
 * rounded wedges from the centre with the same gap. One to three kinds are always wedges.
 */
object PebblePie {
    /** The kinds, biggest first, the fourth and on folded into Other. Empty kinds are left out. */
    fun slices(formats: List<HomeFormatShare>): List<PebbleSlice> {
        val kinds = formats.filter { it.bytes > 0L }.sortedByDescending(HomeFormatShare::bytes)
        val total = kinds.sumOf(HomeFormatShare::bytes).toDouble()
        if (total <= 0.0) return emptyList()
        val shown = if (kinds.size > MAX_PIECES) kinds.take(MAX_PIECES - 1) else kinds
        val slices = shown.map { kind ->
            PebbleSlice(kind.name, kind.bytes / total, kind.bytes, kind.count, "${formatCount(kind.count)} ${kind.name}")
        }
        if (kinds.size <= MAX_PIECES) return slices
        val rest = kinds.drop(MAX_PIECES - 1)
        val bytes = rest.sumOf(HomeFormatShare::bytes)
        val count = rest.sumOf(HomeFormatShare::count)
        val detail = "${formatCount(count)} others: " + rest.joinToString { "${it.name} ${formatCount(it.count)}" }
        return slices + PebbleSlice("Other", bytes / total, bytes, count, detail)
    }

    /**
     * The kinds of book (Fiction, Non-fiction, Comics, Unsorted...) by how many books each has, most first, the fourth
     * and on folded into Other: the pie's Books side.
     */
    fun kindSlices(kinds: List<HomeFormatShare>): List<PebbleSlice> {
        val list = kinds.filter { it.count > 0L }.sortedByDescending(HomeFormatShare::count)
        val total = list.sumOf(HomeFormatShare::count).toDouble()
        if (total <= 0.0) return emptyList()
        fun detail(name: String, count: Long) = "${formatCount(count)} ${name.lowercase()} ${if (count == 1L) "book" else "books"}"
        val shown = if (list.size > MAX_PIECES) list.take(MAX_PIECES - 1) else list
        val slices = shown.map { kind -> PebbleSlice(kind.name, kind.count / total, kind.bytes, kind.count, detail(kind.name, kind.count)) }
        if (list.size <= MAX_PIECES) return slices
        val rest = list.drop(MAX_PIECES - 1)
        val count = rest.sumOf(HomeFormatShare::count)
        return slices + PebbleSlice("Other", count / total, rest.sumOf(HomeFormatShare::bytes), count, "${formatCount(count)} others: " + rest.joinToString { "${it.name} ${formatCount(it.count)}" })
    }

    /** The areas the pieces get: share^0.8, the smallest at least 11.5%, summing to 1. */
    fun easedAreas(shares: List<Double>): DoubleArray {
        val e0 = shares.map { it.coerceAtLeast(0.0).pow(EASE) }
        val s0 = e0.sum().takeIf { it > 0.0 } ?: return DoubleArray(shares.size) { 1.0 / shares.size }
        val e1 = e0.map { max(MIN_AREA, it / s0) }
        val s1 = e1.sum()
        return DoubleArray(e1.size) { e1[it] / s1 }
    }

    fun layout(slices: List<PebbleSlice>): PebblePieLayout? {
        if (slices.isEmpty()) return null
        val areas = easedAreas(slices.map(PebbleSlice::share))
        fun pieces(shapes: List<PebbleShape>) = slices.zip(shapes) { slice, shape -> PebblePiece(slice, shape) }
        if (slices.size == MAX_PIECES) {
            attempt { pebbleGeom(areas).pieces }?.takeIf(::isSound)?.let { return PebblePieLayout(pieces(it), PebbleMode.Pebble) }
            attempt { pebbleGeom(areas, calibration = DoubleArray(3), base = PebbleReference.copy(capL = null)).pieces }
                ?.takeIf(::isSound)?.let { return PebblePieLayout(pieces(it), PebbleMode.PebblePlain) }
        }
        return PebblePieLayout(pieces(wedges(areas)), PebbleMode.Wedges)
    }

    /**
     * Plain wedges from the centre, clockwise from the top, each side [gap] / 2 off its cut and every outer corner
     * rounded like the pebble's ([ro] at the rim, [ri] where the cuts meet). A wedge over half the disk keeps its
     * inner corner sharp: rounding it would reach into the gap. One kind is the whole disk.
     */
    fun wedges(areas: DoubleArray, gap: Double = PEBBLE_GAP, ri: Double = PebbleReference.ri, ro: Double = PebbleReference.ro): List<PebbleShape> {
        val centre = PebbleCentre
        if (areas.size == 1) {
            val disk = diskPolygon()
            return listOf(PebbleShape(disk, centre, PI * PEBBLE_RADIUS * PEBBLE_RADIUS, centre))
        }
        var start = -PI / 2
        return areas.map { share ->
            val a0 = start
            val a1 = start + share * TAU
            start = a1
            wedge(a0, a1, gap, ri, ro)
        }
    }

    private fun wedge(a0: Double, a1: Double, gap: Double, ri: Double, ro: Double): PebbleShape {
        val centre = PebbleCentre
        val theta = a1 - a0
        val apex = centre + dir((a0 + a1) / 2) * (gap / 2 / sin(theta / 2))
        val u0 = dir(a0)
        val u1 = dir(a1)
        val side0 = HalfPlane(PebblePoint(-u0.y, u0.x), (PebblePoint(-u0.y, u0.x) dot centre) + gap / 2, ray = true)
        val side1 = HalfPlane(PebblePoint(u1.y, -u1.x), (PebblePoint(u1.y, -u1.x) dot centre) + gap / 2, ray = true)
        val rim0 = rimPoint(side0, u0)
        val rim1 = rimPoint(side1, u1)
        val sharp = mutableListOf(apex, rim0).also { appendRim(it, rim0, rim1) }
        val cut = shoelace(sharp)
        val rimLength = PEBBLE_RADIUS * ((angle(rim1) - angle(rim0) + TAU) % TAU)
        val in0 = (rim0 - apex).length
        val in1 = (apex - rim1).length
        val f0 = rimFillet(side0, rim0, ro, min(in0, rimLength)) ?: Fillet(0.0, rim0, rim0)
        val f1 = rimFillet(side1, rim1, ro, min(in1, rimLength))?.let { Fillet(it.r, it.to, it.ti) } ?: Fillet(0.0, rim1, rim1)
        val fa = if (theta < PI - STRAIGHT) cornerFillet(rim1, apex, rim0, ri, in1, in0) else Fillet(0.0, apex, apex)
        val outline = mutableListOf(fa.to)
        outline += f0.ti
        appendFillet(outline, f0.ti, f0.to, f0.r)
        appendRim(outline, f0.to, f1.ti)
        appendFillet(outline, f1.ti, f1.to, f1.r)
        outline += fa.ti
        appendFillet(outline, fa.ti, fa.to, fa.r)
        return PebbleShape(outline.dropLast(1), cut.centroid, cut.area, centre)
    }

    // Where the side, parallel to direction [u], leaves the disk on the far side.
    private fun rimPoint(side: HalfPlane, u: PebblePoint): PebblePoint {
        val dd = side.c - (side.n dot PebbleCentre)
        val s = kotlin.math.sqrt(max(0.0, PEBBLE_RADIUS * PEBBLE_RADIUS - dd * dd))
        return PebbleCentre + side.n * dd + u * s
    }

    private fun angle(p: PebblePoint) = kotlin.math.atan2(p.y - PebbleCentre.y, p.x - PebbleCentre.x)

    /**
     * The plan's checks on a drawn pie: every piece non-empty, the drawn areas in the data's order (big to small,
     * equal eased areas may swap by a hair), and no two pieces closer than the gap or one inside another.
     */
    fun isSound(shapes: List<PebbleShape>, gap: Double = PEBBLE_GAP): Boolean {
        val disk = PI * PEBBLE_RADIUS * PEBBLE_RADIUS
        if (shapes.any { !it.isFinite() || it.outline.size < 3 || it.area < disk * MIN_DRAWN }) return false
        if (shapes.zipWithNext().any { (a, b) -> a.area < b.area - disk * ORDER_SLACK }) return false
        for (i in shapes.indices) {
            for (j in i + 1 until shapes.size) {
                if (closest(shapes[i].outline, shapes[j].outline) < gap - GAP_SLACK) return false
                if (inside(shapes[i].outline[0], shapes[j].outline) || inside(shapes[j].outline[0], shapes[i].outline)) return false
            }
        }
        return true
    }

    /** The shortest distance between two outlines (their edges), boxes far apart skipped. */
    fun closest(a: List<PebblePoint>, b: List<PebblePoint>): Double {
        var best = Double.MAX_VALUE
        for (i in a.indices) {
            val p = a[i]
            val q = a[(i + 1) % a.size]
            for (j in b.indices) {
                val s = b[j]
                val t = b[(j + 1) % b.size]
                val dx = max(0.0, max(min(s.x, t.x) - max(p.x, q.x), min(p.x, q.x) - max(s.x, t.x)))
                val dy = max(0.0, max(min(s.y, t.y) - max(p.y, q.y), min(p.y, q.y) - max(s.y, t.y)))
                if (dx * dx + dy * dy >= best * best) continue
                best = min(best, segmentDistance(p, q, s, t))
            }
        }
        return best
    }

    private fun segmentDistance(p: PebblePoint, q: PebblePoint, s: PebblePoint, t: PebblePoint): Double {
        if (crosses(p, q, s, t)) return 0.0
        return min(min(pointToSegment(p, s, t), pointToSegment(q, s, t)), min(pointToSegment(s, p, q), pointToSegment(t, p, q)))
    }

    private fun crosses(p: PebblePoint, q: PebblePoint, s: PebblePoint, t: PebblePoint): Boolean {
        fun side(a: PebblePoint, b: PebblePoint, c: PebblePoint) = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
        val d1 = side(s, t, p)
        val d2 = side(s, t, q)
        val d3 = side(p, q, s)
        val d4 = side(p, q, t)
        return d1 * d2 < 0 && d3 * d4 < 0
    }

    private fun pointToSegment(p: PebblePoint, a: PebblePoint, b: PebblePoint): Double {
        val ab = b - a
        val len2 = ab dot ab
        val t = if (len2 == 0.0) 0.0 else (((p - a) dot ab) / len2).coerceIn(0.0, 1.0)
        return (p - (a + ab * t)).length
    }

    /** Whether [p] lies inside [poly] (even-odd). */
    fun inside(p: PebblePoint, poly: List<PebblePoint>): Boolean {
        var hit = false
        var j = poly.size - 1
        for (i in poly.indices) {
            val a = poly[i]
            val b = poly[j]
            if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) hit = !hit
            j = i
        }
        return hit
    }

    private inline fun <T> attempt(block: () -> T): T? = try {
        block()
    } catch (_: IllegalStateException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: ArithmeticException) {
        null
    }

    // A coordinate gone NaN (a cut that missed the disk): the board's script would have drawn nothing there.
    private fun PebbleShape.isFinite(): Boolean =
        outline.all { it.x.isFinite() && it.y.isFinite() } && area.isFinite() && centroid.x.isFinite() && centroid.y.isFinite()

    private const val MAX_PIECES = 4
    private const val EASE = 0.8
    private const val MIN_AREA = 0.115
    private const val MIN_DRAWN = 0.01
    private const val ORDER_SLACK = 0.01
    private const val GAP_SLACK = 0.05
    private const val STRAIGHT = 1e-6
}
